package com.gmy.exploremanager.feature.storage

import android.os.Environment
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class TreemapNode(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val itemCount: Int,
    val category: StorageCategory,
    val children: List<TreemapNode> = emptyList(),
    val isAggregatedOther: Boolean = false
)

private enum class TreeRowKind {
    FOLDER,
    LOOSE_FILES_GROUP,
    FILE
}

private data class FlattenedTreeRow(
    val id: String,
    val kind: TreeRowKind,
    val displayName: String,
    val sizeBytes: Long,
    val itemCount: Int,
    val parentRatio: Float,
    val depth: Int,
    val isExpanded: Boolean,
    val hasChildren: Boolean,
    val isLastChild: Boolean,
    val ancestorContinues: BooleanArray,
    val node: TreemapNode?,
    val groupFiles: List<TreemapNode> = emptyList()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FlattenedTreeRow) return false
        return id == other.id &&
            isExpanded == other.isExpanded &&
            sizeBytes == other.sizeBytes &&
            parentRatio == other.parentRatio &&
            depth == other.depth &&
            isLastChild == other.isLastChild &&
            ancestorContinues.contentEquals(other.ancestorContinues)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + isExpanded.hashCode()
        result = 31 * result + sizeBytes.hashCode()
        result = 31 * result + parentRatio.hashCode()
        result = 31 * result + depth
        result = 31 * result + isLastChild.hashCode()
        result = 31 * result + ancestorContinues.contentHashCode()
        return result
    }
}

/**
 * 极速可扩展文件树形列表（已移除卡顿的矩形分布视图）：
 * - 虚拟化 LazyColumn 仅渲染可见展开节点，支持 [+]/[-] 原地展开折叠、虚线层级树导轨、
 *   散落直属文件自动归并 [N 文件在 <目录>] 与右侧「父级百分比」比例条；
 * - 全表格共享横向滚动（支持左右平滑拖动），深层嵌套子目录与超长文件名完整可见不被挤压截断；
 * - 支持目录锁定下钻、面包屑回退、预览、文件树定位与删除清理，完整适配白天/黑夜模式。
 */
@Composable
fun FileTreemapScreen(
    onBack: () -> Unit,
    onOpenFolderInTree: (File) -> Unit = {},
    onOpenFile: (FileItem) -> Unit = {},
    onStorageChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalGmyPalette.current

    var isScanning by remember { mutableStateOf(true) }
    var scannedFilesCount by remember { mutableIntStateOf(0) }
    var scannedBytesSum by remember { mutableLongStateOf(0L) }
    var rootNode by remember { mutableStateOf<TreemapNode?>(null) }
    var navStack by remember { mutableStateOf<List<TreemapNode>>(emptyList()) }
    var expandedTreeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedNode by remember { mutableStateOf<TreemapNode?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf<TreemapNode?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    val currentRoot = navStack.lastOrNull() ?: rootNode

    BackHandler {
        if (navStack.size > 1) {
            navStack = navStack.dropLast(1)
            selectedNode = null
        } else {
            onBack()
        }
    }

    LaunchedEffect(reloadTick) {
        isScanning = true
        scannedFilesCount = 0
        scannedBytesSum = 0L
        val built = scanStorageTreemapTree(
            rootDir = Environment.getExternalStorageDirectory(),
            onProgress = { files, bytes ->
                scannedFilesCount = files
                scannedBytesSum = bytes
            }
        )
        rootNode = built
        navStack = if (built != null) listOf(built) else emptyList()
        expandedTreeIds = if (built != null) setOf("dir:${built.path}") else emptySet()
        selectedNode = built?.children?.firstOrNull()
        isScanning = false
    }

    val flattenedRows = remember(currentRoot, expandedTreeIds) {
        val root = currentRoot
        if (root == null) emptyList() else buildFlattenedTreeRows(root, expandedTreeIds)
    }

    // 计算展开节点所需的最宽水平尺寸，确保深层子目录和长文件名能左右拖动看清全貌
    val maxVisibleDepth = remember(flattenedRows) {
        flattenedRows.maxOfOrNull { it.depth } ?: 0
    }
    val maxVisibleNameLen = remember(flattenedRows) {
        flattenedRows.maxOfOrNull { it.displayName.length } ?: 14
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (navStack.size > 1) {
                    navStack = navStack.dropLast(1)
                    selectedNode = null
                } else {
                    onBack()
                }
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("文件树形列表", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (isScanning) {
                        "正在构建空间树：$scannedFilesCount 个文件 · ${Formatter.formatShortFileSize(context, scannedBytesSum)}"
                    } else {
                        "${currentRoot?.name ?: "存储"} · ${Formatter.formatFileSize(context, currentRoot?.sizeBytes ?: 0L)} (${currentRoot?.itemCount ?: 0}项)"
                    },
                    color = GmyColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (currentRoot != null && !isScanning) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = GmyColors.SurfaceElevated,
                    border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val rootKey = "dir:${currentRoot.path}"
                            expandedTreeIds = if (expandedTreeIds.size <= 1) {
                                buildSet {
                                    add(rootKey)
                                    currentRoot.children.filter { it.isDirectory }.take(10).forEach {
                                        add("dir:${it.path}")
                                    }
                                }
                            } else {
                                setOf(rootKey)
                            }
                        }
                ) {
                    Text(
                        text = if (expandedTreeIds.size <= 1) "展开一层" else "收起树",
                        color = GmyColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            IconButton(onClick = { reloadTick++ }) {
                Icon(Icons.Default.Refresh, contentDescription = "重扫", tint = GmyColors.TextPrimary)
            }
        }

        // 2. 面包屑路径导航条
        if (navStack.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                navStack.forEachIndexed { idx, node ->
                    val isLast = idx == navStack.lastIndex
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isLast) GmyColors.ElectricBlue.copy(alpha = 0.16f) else GmyColors.SurfaceElevated,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isLast) {
                                navStack = navStack.take(idx + 1)
                                expandedTreeIds = setOf("dir:${node.path}")
                                selectedNode = null
                            }
                    ) {
                        Text(
                            text = node.name,
                            color = if (isLast) GmyColors.ElectricBlue else GmyColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    if (!isLast) {
                        Text(">", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    }
                }
                if (maxVisibleDepth >= 2 || maxVisibleNameLen > 20) {
                    Spacer(Modifier.width(8.dp))
                    Text("↔ 列表支持左右滑动", color = GmyColors.TextSecondary, fontSize = 10.5.sp)
                }
            }
        }

        statusMsg?.let { msg ->
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .clickable { statusMsg = null }
            ) {
                Text(msg, color = GmyColors.AmberGold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }

        // 3. 主树形列表容器（垂直 LazyColumn + 全表格联动左右横向滚动）
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = GmyColors.SurfaceDark,
            border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            if (isScanning) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = GmyColors.ElectricBlue)
                        Text("正在高速并发扫描空间树...", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("已扫描 $scannedFilesCount 个文件 · ${Formatter.formatShortFileSize(context, scannedBytesSum)}", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    }
                }
            } else if (currentRoot == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(40.dp))
                        Text("当前目录无可展示数据", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    }
                }
            } else {
                val hScrollState = rememberScrollState()
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val minViewportDp = maxWidth
                    // 按当前展开最深层级与最长文件名自适应拓展横向宽度，支持左右自由拖动查看完整目录名
                    val neededWidthDp = (maxVisibleDepth * 16 + 180 + maxVisibleNameLen.coerceIn(14, 42) * 7).dp
                    val tableWidthDp = if (neededWidthDp > minViewportDp) neededWidthDp else minViewportDp

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScrollState)
                    ) {
                        // 表头（跟随表格左右同步移动）
                        Row(
                            modifier = Modifier
                                .width(tableWidthDp)
                                .background(GmyColors.SurfaceElevated.copy(alpha = 0.72f))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "文件夹 / 文件（可左右滑动查看深层子目录）",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .width(0.8.dp)
                                    .height(14.dp)
                                    .background(GmyColors.DividerSubtle)
                            )
                            Text(
                                text = "父级百分比",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .width(114.dp)
                                    .padding(start = 10.dp)
                            )
                        }
                        HorizontalDivider(
                            thickness = 0.7.dp,
                            color = GmyColors.DividerSubtle,
                            modifier = Modifier.width(tableWidthDp)
                        )

                        LazyColumn(
                            modifier = Modifier
                                .width(tableWidthDp)
                                .weight(1f),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(
                                items = flattenedRows,
                                key = { it.id }
                            ) { row ->
                                val isSel = row.node != null && selectedNode?.path == row.node.path
                                TreeSizeRowItem(
                                    row = row,
                                    isSelected = isSel,
                                    isDark = palette.isDark,
                                    rowWidth = tableWidthDp,
                                    onToggleExpand = {
                                        expandedTreeIds = if (row.id in expandedTreeIds) {
                                            expandedTreeIds - row.id
                                        } else {
                                            expandedTreeIds + row.id
                                        }
                                    },
                                    onSelect = {
                                        if (row.node != null) {
                                            selectedNode = row.node
                                        } else if (row.kind == TreeRowKind.LOOSE_FILES_GROUP) {
                                            expandedTreeIds = if (row.id in expandedTreeIds) {
                                                expandedTreeIds - row.id
                                            } else {
                                                expandedTreeIds + row.id
                                            }
                                        }
                                    },
                                    onDoubleActivate = {
                                        when {
                                            row.node != null && row.node.isDirectory -> {
                                                expandedTreeIds = if (row.id in expandedTreeIds) {
                                                    expandedTreeIds - row.id
                                                } else {
                                                    expandedTreeIds + row.id
                                                }
                                            }
                                            row.node != null && !row.node.isDirectory -> {
                                                onOpenFile(
                                                    FileItem(
                                                        path = row.node.path,
                                                        name = row.node.name,
                                                        isDirectory = false,
                                                        sizeBytes = row.node.sizeBytes,
                                                        lastModified = row.node.lastModified,
                                                        extension = File(row.node.path).extension.lowercase(Locale.US),
                                                        category = row.node.category
                                                    )
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 底部详查操作卡
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = GmyColors.SurfaceElevated,
            border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            val sel = selectedNode
            if (sel == null) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.TouchApp, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(20.dp))
                    Text(
                        text = "点左侧 [+] 展开子目录 · 左右滑动看清深层完整名称 · 单击行查看体积与操作",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            } else {
                val parentBytes = (currentRoot?.sizeBytes ?: 1L).coerceAtLeast(1L)
                val pct = (sel.sizeBytes.toDouble() / parentBytes.toDouble() * 100.0).coerceIn(0.0, 100.0)
                val ext = File(sel.path).extension.lowercase(Locale.US)
                val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
                val folderGold = if (palette.isDark) Color(0xFFF5B400) else Color(0xFFF5A623)

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (sel.isDirectory || sel.isAggregatedOther) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(folderGold.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = folderGold,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        } else {
                            DocumentFormatBadge(extension = ext, modifier = Modifier.size(40.dp))
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sel.name,
                                color = GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatReadableBytes(sel.sizeBytes)} · 占当前根 ${String.format(Locale.US, "%.1f", pct)}% · ${
                                    if (sel.isDirectory) "${sel.itemCount} 个子项" else dateFmt.format(Date(sel.lastModified))
                                }",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            if (!sel.isAggregatedOther) {
                                Text(
                                    text = sel.path.replace("/storage/emulated/0", "手机存储"),
                                    color = GmyColors.TextSecondary.copy(alpha = 0.8f),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!sel.isAggregatedOther) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (sel.isDirectory && sel.children.isNotEmpty() && sel.path != currentRoot?.path) {
                                Button(
                                    onClick = {
                                        navStack = navStack + sel
                                        expandedTreeIds = setOf("dir:${sel.path}")
                                        selectedNode = sel.children.firstOrNull()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 8.dp)
                                ) {
                                    Text("只看此目录", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            } else if (!sel.isDirectory) {
                                Button(
                                    onClick = {
                                        onOpenFile(
                                            FileItem(
                                                path = sel.path,
                                                name = sel.name,
                                                isDirectory = false,
                                                sizeBytes = sel.sizeBytes,
                                                lastModified = sel.lastModified,
                                                extension = ext,
                                                category = sel.category
                                            )
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 8.dp)
                                ) {
                                    Text("打开预览", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val targetDir = if (sel.isDirectory) File(sel.path) else (File(sel.path).parentFile ?: File(sel.path))
                                    onOpenFolderInTree(targetDir)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Text("文件列表查看", color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }

                            OutlinedButton(
                                onClick = { showDeleteConfirm = sel },
                                border = BorderStroke(1.dp, GmyColors.DangerRed.copy(alpha = 0.65f)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, null, tint = GmyColors.DangerRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("删除", color = GmyColors.DangerRed, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    showDeleteConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = null },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("确认删除", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "确定将「${target.name}」(${formatReadableBytes(target.sizeBytes)}) 彻底删除吗？" +
                        if (target.isDirectory) "\n该文件夹内包含的所有子文件也会一并清除。" else "",
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.DangerRed),
                    onClick = {
                        showDeleteConfirm = null
                        scope.launch {
                            val freed = withContext(Dispatchers.IO) {
                                val f = File(target.path)
                                val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                                if (ok) target.sizeBytes else -1L
                            }
                            if (freed >= 0L) {
                                statusMsg = "已删除 ${target.name}，释放 ${formatReadableBytes(freed)}"
                                reloadTick++
                                onStorageChanged()
                            } else {
                                statusMsg = "删除失败（目录可能受系统保护或正在使用）"
                            }
                        }
                    }
                ) {
                    Text("确认删除", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = null }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun TreeSizeRowItem(
    row: FlattenedTreeRow,
    isSelected: Boolean,
    isDark: Boolean,
    rowWidth: androidx.compose.ui.unit.Dp,
    onToggleExpand: () -> Unit,
    onSelect: () -> Unit,
    onDoubleActivate: () -> Unit
) {
    val context = LocalContext.current
    val indentWidthDp = 16.dp
    val rowBg = if (isSelected) {
        GmyColors.ElectricBlue.copy(alpha = if (isDark) 0.22f else 0.12f)
    } else {
        Color.Transparent
    }
    val guideColor = if (isDark) Color(0xFF475569) else Color(0xFF94A3B8)
    val barTrackColor = if (isDark) Color(0xFF1E293B) else Color(0xFFEEF2FF)
    val barFillColor = if (isDark) Color(0xFF647BFF) else Color(0xFF6B85FF)
    val folderGold = if (isDark) Color(0xFFF5B400) else Color(0xFFF5A623)

    Row(
        modifier = Modifier
            .width(rowWidth)
            .height(44.dp)
            .background(rowBg)
            .pointerInput(row.id) {
                detectTapGestures(
                    onTap = { onSelect() },
                    onDoubleTap = { onDoubleActivate() }
                )
            }
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (row.depth > 0) {
            Canvas(
                modifier = Modifier
                    .width(indentWidthDp * row.depth)
                    .fillMaxHeight()
            ) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(3f, 4f), 0f)
                val stepW = indentWidthDp.toPx()
                val midY = size.height / 2f
                for (lvl in 0 until row.depth - 1) {
                    if (lvl < row.ancestorContinues.size && row.ancestorContinues[lvl]) {
                        val x = lvl * stepW + stepW * 0.55f
                        drawLine(
                            color = guideColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash
                        )
                    }
                }
                val curX = (row.depth - 1) * stepW + stepW * 0.55f
                val vertEnd = if (row.isLastChild) midY else size.height
                drawLine(
                    color = guideColor,
                    start = Offset(curX, 0f),
                    end = Offset(curX, vertEnd),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash
                )
                drawLine(
                    color = guideColor,
                    start = Offset(curX, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash
                )
            }
        } else {
            Spacer(Modifier.width(6.dp))
        }

        if (row.hasChildren) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clickable(onClick = onToggleExpand),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(GmyColors.SurfaceElevated)
                        .border(0.8.dp, guideColor.copy(alpha = 0.85f), RoundedCornerShape(3.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (row.isExpanded) "−" else "+",
                        color = GmyColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 11.sp
                    )
                }
            }
        } else {
            Spacer(Modifier.width(18.dp))
        }

        Spacer(Modifier.width(3.dp))

        when (row.kind) {
            TreeRowKind.FOLDER -> {
                if (row.depth == 0) {
                    Icon(
                        imageVector = Icons.Default.SdStorage,
                        contentDescription = null,
                        tint = if (isDark) Color(0xFF94A3B8) else Color(0xFF475569),
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = folderGold,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            TreeRowKind.LOOSE_FILES_GROUP -> {
                Icon(
                    imageVector = Icons.Default.Inventory2,
                    contentDescription = null,
                    tint = GmyColors.ElectricBlue,
                    modifier = Modifier.size(17.dp)
                )
            }
            TreeRowKind.FILE -> {
                val ext = File(row.node?.path ?: "").extension.lowercase(Locale.US)
                DocumentFormatBadge(extension = ext, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.width(6.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.displayName,
                color = if (row.kind == TreeRowKind.LOOSE_FILES_GROUP) GmyColors.ElectricBlue else GmyColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (row.depth == 0 || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(Formatter.formatShortFileSize(context, row.sizeBytes))
                    if (row.kind != TreeRowKind.FILE && row.itemCount > 0) {
                        append(" · ${row.itemCount} 项")
                    }
                },
                color = GmyColors.TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .padding(horizontal = 6.dp)
                .width(0.6.dp)
                .fillMaxHeight()
                .background(GmyColors.DividerSubtle.copy(alpha = 0.7f))
        )

        Box(
            modifier = Modifier
                .width(104.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(barTrackColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction = row.parentRatio.coerceIn(0.01f, 1f))
                    .background(barFillColor.copy(alpha = if (isDark) 0.58f else 0.72f))
            )
            Text(
                text = String.format(Locale.US, "%.1f %%", (row.parentRatio * 100f).coerceIn(0f, 100f)),
                color = if (isDark) Color.White else Color(0xFF0F172A),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
            )
        }
    }
}

private sealed class TreeDisplayEntry(val sizeBytes: Long) {
    class FolderEntry(val node: TreemapNode) : TreeDisplayEntry(node.sizeBytes)
    class LooseGroupEntry(
        val parentPath: String,
        val parentName: String,
        val files: List<TreemapNode>,
        val totalBytes: Long
    ) : TreeDisplayEntry(totalBytes)
}

private fun buildFlattenedTreeRows(
    root: TreemapNode,
    expandedIds: Set<String>
): List<FlattenedTreeRow> {
    val out = ArrayList<FlattenedTreeRow>(128)

    fun walkFolder(
        folder: TreemapNode,
        depth: Int,
        parentRatio: Float,
        isLastChild: Boolean,
        ancestorContinues: BooleanArray
    ) {
        val dirId = "dir:${folder.path}"
        val dirChildren = folder.children.filter { it.isDirectory && it.sizeBytes > 0L }
        val fileChildren = folder.children.filter { !it.isDirectory && it.sizeBytes > 0L }
        val hasAnyChildren = dirChildren.isNotEmpty() || fileChildren.isNotEmpty()
        val expanded = dirId in expandedIds

        out.add(
            FlattenedTreeRow(
                id = dirId,
                kind = TreeRowKind.FOLDER,
                displayName = folder.name,
                sizeBytes = folder.sizeBytes,
                itemCount = folder.itemCount,
                parentRatio = parentRatio,
                depth = depth,
                isExpanded = expanded,
                hasChildren = hasAnyChildren,
                isLastChild = isLastChild,
                ancestorContinues = ancestorContinues,
                node = folder
            )
        )

        if (!expanded || !hasAnyChildren) return

        val entries = ArrayList<TreeDisplayEntry>(dirChildren.size + 1)
        dirChildren.forEach { entries.add(TreeDisplayEntry.FolderEntry(it)) }
        if (fileChildren.isNotEmpty()) {
            val looseSum = fileChildren.sumOf { it.sizeBytes }
            entries.add(TreeDisplayEntry.LooseGroupEntry(folder.path, folder.name, fileChildren, looseSum))
        }
        val sortedEntries = entries.sortedByDescending { it.sizeBytes }
        val denom = folder.sizeBytes.coerceAtLeast(1L).toDouble()

        val nextAncestors = if (depth == 0) {
            BooleanArray(0)
        } else {
            ancestorContinues + (!isLastChild)
        }

        sortedEntries.forEachIndexed { idx, entry ->
            val last = idx == sortedEntries.lastIndex
            when (entry) {
                is TreeDisplayEntry.FolderEntry -> {
                    val ratio = (entry.node.sizeBytes.toDouble() / denom).toFloat().coerceIn(0f, 1f)
                    walkFolder(
                        folder = entry.node,
                        depth = depth + 1,
                        parentRatio = ratio,
                        isLastChild = last,
                        ancestorContinues = nextAncestors
                    )
                }
                is TreeDisplayEntry.LooseGroupEntry -> {
                    if (entry.files.size == 1 && dirChildren.isEmpty()) {
                        val single = entry.files[0]
                        val ratio = (single.sizeBytes.toDouble() / denom).toFloat().coerceIn(0f, 1f)
                        out.add(
                            FlattenedTreeRow(
                                id = "file:${single.path}",
                                kind = TreeRowKind.FILE,
                                displayName = single.name,
                                sizeBytes = single.sizeBytes,
                                itemCount = 1,
                                parentRatio = ratio,
                                depth = depth + 1,
                                isExpanded = false,
                                hasChildren = false,
                                isLastChild = last,
                                ancestorContinues = nextAncestors,
                                node = single
                            )
                        )
                    } else {
                        val groupId = "group:${entry.parentPath}"
                        val groupExpanded = groupId in expandedIds
                        val groupRatio = (entry.totalBytes.toDouble() / denom).toFloat().coerceIn(0f, 1f)
                        out.add(
                            FlattenedTreeRow(
                                id = groupId,
                                kind = TreeRowKind.LOOSE_FILES_GROUP,
                                displayName = "[${entry.files.size} 文件在 ${entry.parentName}]",
                                sizeBytes = entry.totalBytes,
                                itemCount = entry.files.size,
                                parentRatio = groupRatio,
                                depth = depth + 1,
                                isExpanded = groupExpanded,
                                hasChildren = true,
                                isLastChild = last,
                                ancestorContinues = nextAncestors,
                                node = null,
                                groupFiles = entry.files
                            )
                        )
                        if (groupExpanded) {
                            val groupAncestors = nextAncestors + (!last)
                            val groupDenom = entry.totalBytes.coerceAtLeast(1L).toDouble()
                            val sortedFiles = entry.files.sortedByDescending { it.sizeBytes }
                            sortedFiles.forEachIndexed { fIdx, fileNode ->
                                val fRatio = (fileNode.sizeBytes.toDouble() / groupDenom).toFloat().coerceIn(0f, 1f)
                                out.add(
                                    FlattenedTreeRow(
                                        id = "file:${fileNode.path}",
                                        kind = TreeRowKind.FILE,
                                        displayName = fileNode.name,
                                        sizeBytes = fileNode.sizeBytes,
                                        itemCount = 1,
                                        parentRatio = fRatio,
                                        depth = depth + 2,
                                        isExpanded = false,
                                        hasChildren = false,
                                        isLastChild = fIdx == sortedFiles.lastIndex,
                                        ancestorContinues = groupAncestors,
                                        node = fileNode
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    walkFolder(
        folder = root,
        depth = 0,
        parentRatio = 1f,
        isLastChild = true,
        ancestorContinues = BooleanArray(0)
    )
    return out
}

private suspend fun scanStorageTreemapTree(
    rootDir: File,
    onProgress: (files: Int, bytes: Long) -> Unit
): TreemapNode? = withContext(Dispatchers.IO) {
    val totalFilesSeen = AtomicInteger(0)
    val totalBytesSeen = AtomicLong(0L)
    val lastEmitMs = AtomicLong(0L)

    fun maybeEmitProgress(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val prev = lastEmitMs.get()
        if (force || now - prev >= 120L) {
            if (force || lastEmitMs.compareAndSet(prev, now)) {
                onProgress(totalFilesSeen.get(), totalBytesSeen.get())
            }
        }
    }

    fun buildNode(dir: File, depth: Int): TreemapNode? {
        if (depth > 8) return null
        val list = dir.listFiles() ?: return null
        val children = ArrayList<TreemapNode>(list.size)
        var sumBytes = 0L
        var sumCount = 0
        var latestMod = dir.lastModified()

        for (child in list) {
            val nLower = child.name.lowercase(Locale.US)
            if (nLower == "proc" || nLower == "sys") continue
            if (child.isDirectory) {
                val sub = buildNode(child, depth + 1)
                if (sub != null && sub.sizeBytes > 0L) {
                    children.add(sub)
                    sumBytes += sub.sizeBytes
                    sumCount += sub.itemCount
                    if (sub.lastModified > latestMod) latestMod = sub.lastModified
                }
            } else {
                val len = child.length()
                if (len > 0L) {
                    val mod = child.lastModified()
                    val cat = StorageCategory.classify(child)
                    children.add(
                        TreemapNode(
                            path = child.absolutePath,
                            name = child.name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModified = mod,
                            itemCount = 1,
                            category = cat
                        )
                    )
                    sumBytes += len
                    sumCount += 1
                    val seen = totalFilesSeen.incrementAndGet()
                    totalBytesSeen.addAndGet(len)
                    if (mod > latestMod) latestMod = mod
                    if (seen and 255 == 0) {
                        maybeEmitProgress()
                    }
                }
            }
        }
        if (sumBytes <= 0L && depth > 0) return null
        return TreemapNode(
            path = dir.absolutePath,
            name = if (depth == 0) "手机存储" else dir.name,
            isDirectory = true,
            sizeBytes = sumBytes,
            lastModified = latestMod,
            itemCount = sumCount,
            category = StorageCategory.OTHER,
            children = children.sortedByDescending { it.sizeBytes }
        )
    }

    val topEntries = rootDir.listFiles() ?: return@withContext null
    val semaphore = Semaphore(6)
    val rootChildren = coroutineScope {
        topEntries.map { entry ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val nLower = entry.name.lowercase(Locale.US)
                    when {
                        nLower == "proc" || nLower == "sys" -> null
                        entry.isDirectory && nLower == "android" -> {
                            val mediaSub = File(entry, "media")
                            if (mediaSub.exists()) buildNode(mediaSub, 1) else null
                        }
                        entry.isDirectory -> buildNode(entry, 1)
                        else -> {
                            val len = entry.length()
                            if (len > 0L) {
                                totalFilesSeen.incrementAndGet()
                                totalBytesSeen.addAndGet(len)
                                TreemapNode(
                                    path = entry.absolutePath,
                                    name = entry.name,
                                    isDirectory = false,
                                    sizeBytes = len,
                                    lastModified = entry.lastModified(),
                                    itemCount = 1,
                                    category = StorageCategory.classify(entry)
                                )
                            } else null
                        }
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    maybeEmitProgress(force = true)
    var sumBytes = 0L
    var sumCount = 0
    var latestMod = rootDir.lastModified()
    for (c in rootChildren) {
        sumBytes += c.sizeBytes
        sumCount += c.itemCount
        if (c.lastModified > latestMod) latestMod = c.lastModified
    }
    TreemapNode(
        path = rootDir.absolutePath,
        name = "手机存储",
        isDirectory = true,
        sizeBytes = sumBytes,
        lastModified = latestMod,
        itemCount = sumCount,
        category = StorageCategory.OTHER,
        children = rootChildren.sortedByDescending { it.sizeBytes }
    )
}

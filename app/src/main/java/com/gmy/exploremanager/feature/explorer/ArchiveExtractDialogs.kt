package com.gmy.exploremanager.feature.explorer

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FolderAmberTint = Color(0xFFF5C43D)

fun formatStorageDisplayPath(dir: File): String {
    val rootPath = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
    val abs = dir.absolutePath
    return when {
        abs == rootPath -> "手机存储"
        abs.startsWith("$rootPath/") -> "手机存储/" + abs.removePrefix("$rootPath/")
        else -> abs
    }
}

/**
 * 「解压文件」配置弹窗（高度还原截图 2 & 5）：
 * - 文件夹名：支持一键清除 (×) 与自定义
 * - 解压到：默认当前/最近目录（如 手机存储/Download），右侧 `>` 打开全屏目录选择器
 * - 底部金边圆角「确定」与「取消」
 */
@Composable
fun ExtractConfigDialog(
    initialFolderName: String,
    destinationParentDir: File,
    entrySummaryLabel: String,
    onDismiss: () -> Unit,
    onPickDestination: () -> Unit,
    onConfirm: (folderName: String) -> Unit
) {
    var folderName by remember(initialFolderName) { mutableStateOf(initialFolderName) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 20.dp, vertical = 28.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "解压文件",
                        color = GmyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (entrySummaryLabel.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = entrySummaryLabel,
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // 文件夹名：
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "文件夹名：",
                            color = GmyColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (folderName.isEmpty()) {
                                    Text(
                                        text = "留空则直接解压到目标目录",
                                        color = GmyColors.TextSecondary.copy(alpha = 0.6f),
                                        fontSize = 15.sp
                                    )
                                }
                                BasicTextField(
                                    value = folderName,
                                    onValueChange = { folderName = it.replace('/', '_').replace('\\', '_') },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = GmyColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(GmyColors.AmberGold),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (folderName.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(GmyColors.TextSecondary.copy(alpha = 0.35f))
                                        .clickable { folderName = "" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清空",
                                        tint = GmyColors.SurfaceElevated,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = GmyColors.DividerSubtle, thickness = 1.dp)
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // 解压到：
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onPickDestination)
                    ) {
                        Text(
                            text = "解压到：",
                            color = GmyColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatStorageDisplayPath(destinationParentDir),
                                color = GmyColors.TextPrimary,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(GmyColors.TextSecondary.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = "选择目录",
                                    tint = GmyColors.SurfaceElevated,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = GmyColors.DividerSubtle, thickness = 1.dp)
                    }

                    Spacer(modifier = Modifier.height(26.dp))

                    OutlinedButton(
                        onClick = { onConfirm(folderName.trim()) },
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.5.dp, GmyColors.AmberGold),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = GmyColors.AmberGold
                        ),
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .height(48.dp)
                    ) {
                        Text(
                            text = "确定",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GmyColors.AmberGold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "取消",
                        color = GmyColors.TextPrimary,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/**
 * 全屏「解压文件到」目录选择器（高度还原截图 3）：
 * 顶部 `<` + 搜索 + 「取消」，「历史路径」+ 垃圾桶清空，「按名称」排序 + 新建文件夹 + 视图切换，
 * 面包屑导航，黄文件夹列表（`N 项 >`），底部金边胶囊「选择此目录」。
 */
@Composable
fun ArchiveDestinationPickerDialog(
    initialDir: File,
    onDismiss: () -> Unit,
    onSelectDir: (File) -> Unit
) {
    val context = LocalContext.current
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    var browsingDir by remember(initialDir) {
        mutableStateOf(if (initialDir.exists() && initialDir.isDirectory) initialDir else storageRoot)
    }
    var historyDirs by remember { mutableStateOf(ArchiveExtractPrefs.getHistoryDirs(context)) }
    var sortAscending by remember { mutableStateOf(true) }
    var isGridView by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    data class PickerDirItem(
        val file: File,
        val childCount: Int,
        val modifiedMillis: Long
    )

    var subDirs by remember { mutableStateOf<List<PickerDirItem>>(emptyList()) }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(browsingDir, sortAscending, searchQuery, refreshTick) {
        subDirs = withContext(Dispatchers.IO) {
            val showHidden = GmyAppSettings.showHiddenFiles
            val raw = browsingDir.listFiles()
                ?.filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) }
                .orEmpty()
                .let { list ->
                    if (searchQuery.isBlank()) list
                    else list.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
                }
                .map { dir ->
                    val count = dir.listFiles()?.count { showHidden || !it.name.startsWith(".") } ?: 0
                    PickerDirItem(dir, count, dir.lastModified())
                }
            if (sortAscending) raw.sortedBy { it.file.name.lowercase() }
            else raw.sortedByDescending { it.file.name.lowercase() }
        }
    }

    val breadcrumbParts = remember(browsingDir) {
        val rootPath = storageRoot.absolutePath.trimEnd('/')
        val curPath = browsingDir.absolutePath
        if (curPath == rootPath || !curPath.startsWith("$rootPath/")) {
            listOf("手机存储" to storageRoot)
        } else {
            val rel = curPath.removePrefix("$rootPath/").split('/').filter { it.isNotEmpty() }
            val result = mutableListOf("手机存储" to storageRoot)
            var acc = storageRoot
            for (seg in rel) {
                acc = File(acc, seg)
                result.add(seg to acc)
            }
            result
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            containerColor = GmyColors.AmoledBlack,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            val parent = browsingDir.parentFile
                            if (browsingDir.absolutePath != storageRoot.absolutePath &&
                                parent != null &&
                                parent.absolutePath.startsWith(storageRoot.absolutePath)
                            ) {
                                browsingDir = parent
                            } else {
                                onDismiss()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = GmyColors.TextPrimary
                            )
                        }
                        if (isSearching) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = GmyColors.TextPrimary, fontSize = 15.sp),
                                cursorBrush = SolidColor(GmyColors.AmberGold),
                                modifier = Modifier
                                    .weight(1f)
                                    .background(GmyColors.SurfaceElevated, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                            IconButton(onClick = {
                                searchQuery = ""
                                isSearching = false
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "关闭搜索", tint = GmyColors.TextSecondary)
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(onClick = { isSearching = true }) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "搜索目录",
                                    tint = GmyColors.TextPrimary
                                )
                            }
                        }
                        Text(
                            text = "取消",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    Text(
                        text = "解压文件到",
                        color = GmyColors.TextPrimary,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
            },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GmyColors.AmoledBlack)
                        .navigationBarsPadding()
                        .padding(horizontal = 36.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = {
                            ArchiveExtractPrefs.recordDestinationDir(context, browsingDir)
                            onSelectDir(browsingDir)
                        },
                        shape = RoundedCornerShape(26.dp),
                        border = BorderStroke(1.5.dp, GmyColors.AmberGold),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = GmyColors.AmberGold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = "选择此目录",
                            color = GmyColors.AmberGold,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // 历史路径区块
                if (historyDirs.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "历史路径",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                ArchiveExtractPrefs.clearHistory(context)
                                historyDirs = emptyList()
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "清空历史路径",
                                tint = GmyColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        historyDirs.take(3).forEach { histDir ->
                            val segments = formatStorageDisplayPath(histDir).split('/')
                            Surface(
                                color = GmyColors.SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { browsingDir = histDir }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    segments.forEachIndexed { idx, seg ->
                                        Text(
                                            text = seg,
                                            color = GmyColors.TextSecondary,
                                            fontSize = 13.sp
                                        )
                                        if (idx < segments.lastIndex) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = GmyColors.TextSecondary.copy(alpha = 0.65f),
                                                modifier = Modifier
                                                    .padding(horizontal = 4.dp)
                                                    .size(11.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                HorizontalDivider(color = GmyColors.DividerSubtle, thickness = 1.dp)

                // 工具行：按名称 v   +   新建文件夹 / 网格切换
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { sortAscending = !sortAscending }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "按名称",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (sortAscending) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = "排序方向",
                            tint = GmyColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    IconButton(
                        onClick = {
                            newFolderName = ""
                            showCreateFolderDialog = true
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreateNewFolder,
                            contentDescription = "新建文件夹",
                            tint = GmyColors.TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = { isGridView = !isGridView },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isGridView) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = "切换视图",
                            tint = GmyColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 当前目录面包屑
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    breadcrumbParts.forEachIndexed { idx, (label, dir) ->
                        val isLast = idx == breadcrumbParts.lastIndex
                        Text(
                            text = label,
                            color = if (isLast) GmyColors.TextPrimary else GmyColors.AmberGold,
                            fontSize = 14.sp,
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { browsingDir = dir }
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                        if (!isLast) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = GmyColors.TextSecondary,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .size(11.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (subDirs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "未找到匹配目录" else "当前目录下暂无子文件夹",
                            color = GmyColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                } else if (isGridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(subDirs, key = { it.file.absolutePath }) { item ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(GmyColors.SurfaceDark)
                                    .clickable { browsingDir = item.file }
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = FolderAmberTint,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = item.file.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.childCount} 项",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(subDirs, key = { it.file.absolutePath }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { browsingDir = item.file }
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = FolderAmberTint,
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.file.name,
                                        color = GmyColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = dateFmt.format(Date(item.modifiedMillis)),
                                        color = GmyColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Text(
                                    text = "${item.childCount} 项",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 13.sp
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("新建文件夹", color = GmyColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it.replace('/', '_') },
                    singleLine = true,
                    placeholder = { Text("输入新文件夹名称", color = GmyColors.TextSecondary) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = newFolderName.trim()
                        if (clean.isNotEmpty()) {
                            val target = File(browsingDir, clean)
                            if (target.mkdirs() || target.exists()) {
                                browsingDir = target
                                refreshTick++
                            }
                        }
                        showCreateFolderDialog = false
                    }
                ) {
                    Text("创建", color = GmyColors.AmberGold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

/** 加密压缩包密码输入弹窗 */
@Composable
fun ArchivePasswordDialog(
    archiveName: String,
    isWrongPassword: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        title = {
            Text(
                text = "输入压缩包密码",
                color = GmyColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isWrongPassword) "密码错误，请重新输入「$archiveName」的密码"
                    else "「$archiveName」已加密，请输入解压密码",
                    color = if (isWrongPassword) GmyColors.DangerRed else GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = pwd,
                    onValueChange = { pwd = it },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    placeholder = { Text("输入解压密码", color = GmyColors.TextSecondary) },
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "显示密码",
                                tint = GmyColors.TextSecondary
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (pwd.isNotEmpty()) onSubmit(pwd) }
            ) {
                Text("确定", color = GmyColors.AmberGold, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

/** 7-Zip 原生高速解压进度弹窗 */
@Composable
fun ArchiveExtractProgressDialog(
    archiveName: String,
    completedBytes: Long,
    totalBytes: Long,
    currentEntryName: String
) {
    val fraction = if (totalBytes > 0L) (completedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = (fraction * 100f).toInt().coerceIn(0, 100)

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            color = GmyColors.SurfaceElevated,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "正在解压 $archiveName",
                    color = GmyColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { fraction },
                    color = GmyColors.AmberGold,
                    trackColor = GmyColors.DividerSubtle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (currentEntryName.isNotEmpty()) currentEntryName else "准备解压内核...",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$pct% (${formatReadableBytes(completedBytes)})",
                        color = GmyColors.AmberGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * 压缩包全局设置弹窗（默认解压密码库、默认解压目录、自动尝试默认密码、解压后动作）：
 * 同时服务于「分类页 -> 压缩包」右上角三点菜单与「压缩包内部浏览」右上角三点菜单。
 */
@Composable
fun ArchiveGlobalSettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var defaultPasswords by remember { mutableStateOf(ArchiveExtractPrefs.getDefaultPasswords(context)) }
    var newPwdDraft by remember { mutableStateOf("") }
    var showPwdText by remember { mutableStateOf(false) }
    var autoTryDefault by remember { mutableStateOf(ArchiveExtractPrefs.isAutoTryDefaultPasswords(context)) }
    var autoOpenDest by remember { mutableStateOf(ArchiveExtractPrefs.isAutoOpenAfterExtract(context)) }
    var deleteSource by remember { mutableStateOf(ArchiveExtractPrefs.isDeleteSourceAfterExtract(context)) }
    var defaultDestDir by remember {
        mutableStateOf(
            ArchiveExtractPrefs.getLastDestinationDir(
                context,
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            )
        )
    }
    var showDestPicker by remember { mutableStateOf(false) }

    if (showDestPicker) {
        ArchiveDestinationPickerDialog(
            initialDir = defaultDestDir,
            onDismiss = { showDestPicker = false },
            onSelectDir = { picked ->
                ArchiveExtractPrefs.setDefaultDestinationDir(context, picked)
                defaultDestDir = picked
                showDestPicker = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.FolderZip, null, tint = GmyColors.AmberGold)
                Text("压缩包设置", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 默认解压密码管理
                Text("默认常用解压密码 (${defaultPasswords.size})", color = GmyColors.AmberGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newPwdDraft,
                        onValueChange = { newPwdDraft = it },
                        placeholder = { Text("输入常用解压密码...", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = if (showPwdText) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPwdText = !showPwdText }) {
                                Icon(
                                    if (showPwdText) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "显示密码",
                                    tint = GmyColors.TextSecondary
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (newPwdDraft.isNotBlank()) {
                                ArchiveExtractPrefs.addDefaultPassword(context, newPwdDraft)
                                defaultPasswords = ArchiveExtractPrefs.getDefaultPasswords(context)
                                newPwdDraft = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("添加", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (defaultPasswords.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(defaultPasswords, key = { it }) { pwd ->
                            Surface(
                                color = GmyColors.SurfaceDark,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (showPwdText) pwd else "•".repeat(pwd.length.coerceIn(4, 12)),
                                        color = GmyColors.TextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            ArchiveExtractPrefs.removeDefaultPassword(context, pwd)
                                            defaultPasswords = ArchiveExtractPrefs.getDefaultPasswords(context)
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Close, "删除", tint = GmyColors.TextSecondary, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. 默认解压目标路径
                Surface(
                    color = GmyColors.SurfaceDark,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().clickable { showDestPicker = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("默认解压输出目录", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            Text(formatStorageDisplayPath(defaultDestDir), color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = GmyColors.TextSecondary)
                    }
                }

                // 3. 开关选项
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        autoTryDefault = !autoTryDefault
                        ArchiveExtractPrefs.setAutoTryDefaultPasswords(context, autoTryDefault)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("自动尝试默认密码解锁", color = GmyColors.TextPrimary, fontSize = 13.sp)
                        Text("遇到加密压缩包时优先按默认密码列表静默试解", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = autoTryDefault,
                        onCheckedChange = {
                            autoTryDefault = it
                            ArchiveExtractPrefs.setAutoTryDefaultPasswords(context, it)
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        autoOpenDest = !autoOpenDest
                        ArchiveExtractPrefs.setAutoOpenAfterExtract(context, autoOpenDest)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("解压完成后自动打开目标目录", color = GmyColors.TextPrimary, fontSize = 13.sp)
                        Text("解压结束立即跳转到输出文件夹", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = autoOpenDest,
                        onCheckedChange = {
                            autoOpenDest = it
                            ArchiveExtractPrefs.setAutoOpenAfterExtract(context, it)
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        deleteSource = !deleteSource
                        ArchiveExtractPrefs.setDeleteSourceAfterExtract(context, deleteSource)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("解压成功后自动删除原压缩包", color = GmyColors.TextPrimary, fontSize = 13.sp)
                        Text("仅在完整解压成功无误后自动清理源文件", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = deleteSource,
                        onCheckedChange = {
                            deleteSource = it
                            ArchiveExtractPrefs.setDeleteSourceAfterExtract(context, it)
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
            }
        }
    )
}

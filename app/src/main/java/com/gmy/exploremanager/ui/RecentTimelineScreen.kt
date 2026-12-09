package com.gmy.exploremanager.ui

import com.gmy.exploremanager.R

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.gmy.exploremanager.BuildConfig
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.ClipboardOperation
import com.gmy.exploremanager.feature.explorer.GmyGlobalFileClipboard
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 120Hz 零卡顿极速版“最近”动态时间轴页 (RecentTimelineScreen.kt)
 *
 * 性能优化要点：
 * 1. 彻底移除导致二次测量的 `IntrinsicSize.Min`，改用零布局开销的 `Modifier.drawBehind` 绘制左侧连续时间轴与圆环节点；
 * 2. 将 `TimelineDayGroup` 扁平化拆分为独立的 `LazyColumn` 条目（日期头 + 独立来源簇），实现真正的按需视口懒加载；
 * 3. 为相机大图与截屏缩略图强制指定 `ImageRequest.Builder.size(220, 220)` 与内存缓存 Key，避免 1200 万像素原图直接解码阻塞主线程；
 * 4. 直接复用 `MainActivity` 预加载的时间轴数据，切换底栏时零磁盘 I/O 停顿。
 */
data class TimelineDayGroup(
    val dateLabel: String,
    val isToday: Boolean,
    val clusters: List<TimelineSourceCluster>
)

data class TimelineSourceCluster(
    val id: String,
    val sourceAppTitle: String,
    val mediaTypeLabel: String,
    val accentColor: Color,
    val isPhotoGrid: Boolean,
    val files: List<FileItem>
)

@Composable
fun RecentTimelineScreen(
    groups: List<TimelineDayGroup> = emptyList(),
    onSearchClick: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSendViaLocalSend: (List<FileItem>) -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val expandedClusters = remember { mutableStateMapOf<String, Boolean>() }
    var localFallbackGroups by remember { mutableStateOf<List<TimelineDayGroup>>(emptyList()) }
    var filterQuery by remember { mutableStateOf("") }
    var showSearchBarInput by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deletedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // 仅当外部尚未预加载完成时，才在后台协程执行一次轻量扫描
    LaunchedEffect(groups.isEmpty()) {
        if (groups.isEmpty() && localFallbackGroups.isEmpty()) {
            localFallbackGroups = withContext(Dispatchers.IO) {
                scanRecent30DaysTimelineGroups()
            }
        }
    }

    val displayGroups = remember(groups, localFallbackGroups, filterQuery, deletedPaths) {
        val base = if (groups.isNotEmpty()) groups else localFallbackGroups
        base.mapNotNull { day ->
            val filteredClusters = day.clusters.mapNotNull { cluster ->
                val matched = cluster.files.filter { item ->
                    item.path !in deletedPaths &&
                        (filterQuery.isBlank() || item.name.contains(filterQuery, ignoreCase = true))
                }
                if (matched.isEmpty()) null else cluster.copy(files = matched)
            }
            if (filteredClusters.isEmpty()) null else day.copy(clusters = filteredClusters)
        }
    }

    val allVisibleFiles = remember(displayGroups) {
        displayGroups.flatMap { d -> d.clusters.flatMap { it.files } }.distinctBy { it.path }
    }
    val selectedItems = remember(allVisibleFiles, selectedPaths) {
        allVisibleFiles.filter { it.path in selectedPaths }
    }
    val inSelectMode = selectedPaths.isNotEmpty()

    BackHandler(enabled = inSelectMode) {
        selectedPaths = emptySet()
    }

    fun toggleSelect(file: FileItem) {
        selectedPaths = if (file.path in selectedPaths) {
            selectedPaths - file.path
        } else {
            selectedPaths + file.path
        }
    }

    val lineColor = Color(0xFF2C2C30)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = if (inSelectMode) 88.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            // 1. 顶部操作栏（多选模式下展示已选数与全选；普通模式下展示搜索胶囊）
            item(key = "top_search_bar", contentType = "search_bar") {
                Spacer(modifier = Modifier.height(8.dp))
                if (inSelectMode) {
                    val allSelected = allVisibleFiles.isNotEmpty() && selectedPaths.size >= allVisibleFiles.size
                    Surface(
                        color = GmyColors.SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { selectedPaths = emptySet() }) {
                                    Icon(Icons.Default.Close, contentDescription = "取消选择", tint = GmyColors.TextPrimary)
                                }
                                Text(
                                    text = "已选 ${selectedPaths.size} 项",
                                    color = GmyColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            TextButton(
                                onClick = {
                                    selectedPaths = if (allSelected) emptySet()
                                    else allVisibleFiles.map { it.path }.toSet()
                                }
                            ) {
                                Text(
                                    text = if (allSelected) "取消全选" else "全选",
                                    color = GmyColors.AmberGold,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .clickable {
                                    showSearchBarInput = !showSearchBarInput
                                    onSearchClick()
                                },
                            color = GmyColors.SurfaceDark
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = GmyColors.TextSecondary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = if (filterQuery.isEmpty()) "搜索" else "正在筛选: $filterQuery",
                                    color = if (filterQuery.isEmpty()) GmyColors.TextSecondary else GmyColors.AmberGold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                        IconButton(onClick = { showSearchBarInput = !showSearchBarInput }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = GmyColors.TextPrimary)
                        }
                    }
                }

                if (!inSelectMode && showSearchBarInput) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("筛选最近 30 天内的截图、照片或文档...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (filterQuery.isNotEmpty()) {
                                IconButton(onClick = { filterQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "清空", tint = GmyColors.TextPrimary)
                                }
                            }
                        }
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // 2. 扁平化时间轴流：日期节点头与每个同源聚合簇作为独立 LazyColumn Item，彻底消除大节点卡顿
            displayGroups.forEach { dayGroup ->
                item(
                    key = "day_header_${dayGroup.dateLabel}",
                    contentType = "day_header"
                ) {
                    val nodeColor = if (dayGroup.isToday) Color.White else GmyColors.TextSecondary
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val centerX = 14.dp.toPx()
                                val circleY = 13.dp.toPx()
                                // 竖向时间线（从圆环底部向下延伸）
                                drawLine(
                                    color = lineColor,
                                    start = Offset(centerX, circleY + 7.dp.toPx()),
                                    end = Offset(centerX, size.height),
                                    strokeWidth = 2.dp.toPx()
                                )
                                // 日期节点外环
                                drawCircle(
                                    color = nodeColor,
                                    radius = 6.dp.toPx(),
                                    center = Offset(centerX, circleY),
                                    style = Stroke(width = if (dayGroup.isToday) 3.2.dp.toPx() else 2.4.dp.toPx())
                                )
                            }
                            .padding(start = 34.dp, bottom = 10.dp)
                    ) {
                        Text(
                            text = dayGroup.dateLabel,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = GmyColors.TextPrimary
                        )
                    }
                }

                items(
                    items = dayGroup.clusters,
                    key = { it.id },
                    contentType = { if (it.isPhotoGrid) "photo_cluster" else "doc_cluster" }
                ) { cluster ->
                    val isExpanded = expandedClusters[cluster.id] == true
                    TimelineClusterBlock(
                        cluster = cluster,
                        isExpanded = isExpanded,
                        lineColor = lineColor,
                        selectedPaths = selectedPaths,
                        inSelectMode = inSelectMode,
                        onToggleExpand = { expandedClusters[cluster.id] = !isExpanded },
                        onOpenFile = { file ->
                            if (inSelectMode) toggleSelect(file) else onOpenFile(file)
                        },
                        onLongClickFile = { file ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            toggleSelect(file)
                        }
                    )
                }
            }
        }

        // 多选底部操作栏（快传 / 分享 / 复制 / 删除）
        if (inSelectMode) {
            Surface(
                color = Color(0xFF1C1C20),
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TimelineActionButton(
                        icon = Icons.AutoMirrored.Filled.Send,
                        label = "快传",
                        tint = GmyColors.AmberGold
                    ) {
                        val toSend = selectedItems
                        selectedPaths = emptySet()
                        onSendViaLocalSend(toSend)
                    }
                    TimelineActionButton(
                        icon = Icons.Default.Share,
                        label = "分享",
                        tint = GmyColors.TextPrimary
                    ) {
                        val uris = selectedItems.mapNotNull { item ->
                            runCatching {
                                FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, File(item.path))
                            }.getOrNull()
                        }
                        if (uris.isEmpty()) {
                            Toast.makeText(context, "未找到可分享的文件", Toast.LENGTH_SHORT).show()
                        } else {
                            val shareIntent = if (uris.size == 1) {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "*/*"
                                    putExtra(Intent.EXTRA_STREAM, uris.first())
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            } else {
                                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "*/*"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "分享 ${uris.size} 个文件"))
                        }
                    }
                    TimelineActionButton(
                        icon = Icons.Default.ContentCopy,
                        label = "复制",
                        tint = GmyColors.TextPrimary
                    ) {
                        val paths = selectedItems.map { it.path }
                        GmyGlobalFileClipboard.set(paths, ClipboardOperation.COPY)
                        selectedPaths = emptySet()
                        Toast.makeText(context, "已复制 ${paths.size} 个文件，可在手机存储中粘贴", Toast.LENGTH_SHORT).show()
                    }
                    TimelineActionButton(
                        icon = Icons.Default.Delete,
                        label = "删除",
                        tint = Color(0xFFEF4444)
                    ) {
                        showDeleteConfirm = true
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确认删除") },
            text = { Text("确定要删除选中的 ${selectedItems.size} 个文件吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        var count = 0
                        val removed = HashSet<String>()
                        selectedItems.forEach { item ->
                            val f = File(item.path)
                            if (!f.exists() || f.delete()) {
                                removed.add(item.path)
                                count++
                            }
                        }
                        deletedPaths = deletedPaths + removed
                        selectedPaths = emptySet()
                        showDeleteConfirm = false
                        Toast.makeText(context, "已删除 $count 个文件", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("删除", color = Color(0xFFEF4444))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun TimelineActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(text = label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineClusterBlock(
    cluster: TimelineSourceCluster,
    isExpanded: Boolean,
    lineColor: Color,
    selectedPaths: Set<String>,
    inSelectMode: Boolean,
    onToggleExpand: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onLongClickFile: (FileItem) -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val centerX = 14.dp.toPx()
                drawLine(
                    color = lineColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }
            .padding(start = 34.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 来源标签行（如：截屏 | 图片、相机 | 图片、手机存储 | 文档）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cluster.accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        cluster.sourceAppTitle.contains("截屏") -> Icons.Default.Crop
                        cluster.isPhotoGrid -> Icons.Default.PhotoCamera
                        else -> Icons.Default.Folder
                    },
                    contentDescription = null,
                    tint = GmyColors.TextPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(cluster.sourceAppTitle, color = GmyColors.TextSecondary, fontSize = 14.sp)
            Text("|", color = GmyColors.DividerSubtle, fontSize = 13.sp)
            Text(cluster.mediaTypeLabel, color = GmyColors.TextSecondary, fontSize = 14.sp)
        }

        if (cluster.isPhotoGrid) {
            val visibleItems = if (isExpanded) cluster.files else cluster.files.take(8)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleItems.chunked(4).forEach { rowFiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rowFiles.forEach { fileItem ->
                            // 强制缩略图采样至 220x220，杜绝 4000x3000 相机原图解码引发掉帧
                            val thumbRequest = remember(fileItem.path) {
                                ImageRequest.Builder(context)
                                    .data(File(fileItem.path))
                                    .size(220, 220)
                                    .memoryCacheKey("timeline_thumb_${fileItem.path}")
                                    .diskCacheKey("timeline_thumb_${fileItem.path}")
                                    .crossfade(false)
                                    .build()
                            }
                            val isSelected = fileItem.path in selectedPaths
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GmyColors.SurfaceElevated)
                                    .combinedClickable(
                                        onClick = { onOpenFile(fileItem) },
                                        onLongClick = { onLongClickFile(fileItem) }
                                    )
                            ) {
                                AsyncImage(
                                    model = thumbRequest,
                                    contentDescription = fileItem.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.32f))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = fileItem.name,
                                        color = GmyColors.TextPrimary,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (inSelectMode) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) GmyColors.AmberGold
                                                else Color.Black.copy(alpha = 0.45f)
                                            )
                                            .border(
                                                width = 1.2.dp,
                                                color = if (isSelected) GmyColors.AmberGold else Color.White.copy(alpha = 0.85f),
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "已选",
                                                tint = Color.Black,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        repeat(4 - rowFiles.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (cluster.files.size > 8) {
                    val extraCount = cluster.files.size - 8
                    TextButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = if (isExpanded) "收起 ^" else "更多 (+$extraCount) v",
                            color = GmyColors.TextPrimary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else {
            cluster.files.take(if (isExpanded) 50 else 6).forEach { docFile ->
                TimelineDocumentRow(
                    file = docFile,
                    isSelected = docFile.path in selectedPaths,
                    inSelectMode = inSelectMode,
                    onClick = { onOpenFile(docFile) },
                    onLongClick = { onLongClickFile(docFile) }
                )
            }
            if (cluster.files.size > 6) {
                val extraDocCount = cluster.files.size - 6
                TextButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = if (isExpanded) "收起 ^" else "更多文档 (+$extraDocCount) v",
                        color = GmyColors.TextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/**
 * 步骤 06：扫描 /storage/emulated/0 下最近 30 天内修改过的文件并按日期与父目录来源聚类
 */
fun scanRecent30DaysTimelineGroups(
    rootDir: File = Environment.getExternalStorageDirectory(),
    fallbackFiles: List<FileItem> = emptyList()
): List<TimelineDayGroup> {
    val now = System.currentTimeMillis()
    val cutoffMs = now - 30L * 24 * 3600 * 1000L
    val recentFiles = mutableListOf<FileItem>()

    if (fallbackFiles.isNotEmpty()) {
        recentFiles.addAll(fallbackFiles.filter { it.lastModified >= cutoffMs })
    } else {
        val targetDirs = listOf(
            File(rootDir, "DCIM/Screenshots"),
            File(rootDir, "Pictures/Screenshots"),
            File(rootDir, "DCIM/Camera"),
            File(rootDir, "Pictures/WeiXin"),
            File(rootDir, "Download"),
            File(rootDir, "Documents"),
            File(rootDir, "Tencent/QQfile_recv")
        )

        fun collectFromDir(dir: File, depth: Int = 0) {
            if (!dir.exists() || depth > 2) return
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    collectFromDir(f, depth + 1)
                } else if (f.lastModified() >= cutoffMs) {
                    recentFiles.add(
                        FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = f.length(),
                            lastModified = f.lastModified(),
                            category = StorageCategory.classify(f)
                        )
                    )
                }
            }
        }

        targetDirs.forEach { collectFromDir(it) }
    }

    val sorted = recentFiles.distinctBy { it.path }.sortedByDescending { it.lastModified }.take(300)
    val calNow = Calendar.getInstance()
    val todayYear = calNow.get(Calendar.YEAR)
    val todayDayOfYear = calNow.get(Calendar.DAY_OF_YEAR)
    val sdf = SimpleDateFormat("MM月dd日", Locale.CHINA)

    val byDayLabel = sorted.groupBy { item ->
        val cal = Calendar.getInstance().apply { timeInMillis = item.lastModified }
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        when {
            y == todayYear && d == todayDayOfYear -> "今天"
            y == todayYear && d == todayDayOfYear - 1 -> "昨天"
            else -> sdf.format(Date(item.lastModified))
        }
    }

    return byDayLabel.entries.map { (dayLabel, dayItems) ->
        val clusterMap = dayItems.groupBy { item ->
            val p = item.path.lowercase()
            val isVisual = item.category == StorageCategory.IMAGE || item.category == StorageCategory.VIDEO
            when {
                p.contains("screenshots") || item.name.startsWith("Screenshot", ignoreCase = true) ->
                    Triple("截屏", "图片", true)
                p.contains("/camera/") ->
                    Triple("相机", if (item.category == StorageCategory.VIDEO) "视频" else "图片", true)
                p.contains("weixin") || p.contains("micromsg") ->
                    Triple("微信", if (isVisual) "图片" else "文档", isVisual)
                else ->
                    Triple("手机存储", if (isVisual) "图片" else "文档", isVisual)
            }
        }

        val clusters = clusterMap.entries.mapIndexed { idx, (keyTriple, clusterFiles) ->
            val (srcTitle, mediaLabel, isGrid) = keyTriple
            val accent = when (srcTitle) {
                "截屏" -> Color(0xFF3B82F6)
                "相机" -> Color(0xFFF59E0B)
                "微信" -> Color(0xFF22C55E)
                else -> GmyColors.EmeraldGreen
            }
            TimelineSourceCluster(
                id = "${dayLabel}_${srcTitle}_${mediaLabel}_$idx",
                sourceAppTitle = srcTitle,
                mediaTypeLabel = mediaLabel,
                accentColor = accent,
                isPhotoGrid = isGrid,
                files = clusterFiles
            )
        }

        TimelineDayGroup(
            dateLabel = dayLabel,
            isToday = dayLabel == "今天",
            clusters = clusters
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineDocumentRow(
    file: FileItem,
    isSelected: Boolean = false,
    inSelectMode: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GmyUnifiedFileThumbnail(file = file)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = formatReadableBytes(file.sizeBytes),
                color = GmyColors.TextSecondary,
                fontSize = 12.sp
            )
        }
        if (inSelectMode) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) GmyColors.AmberGold else Color.Transparent)
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) GmyColors.AmberGold else GmyColors.TextSecondary,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "已选",
                        tint = Color.Black,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DocumentFormatBadge(extension: String, modifier: Modifier = Modifier.size(GmyAppSettings.fileIconSizeDp.dp)) {
    val ext = extension.lowercase()
    val drawableRes = when (ext) {
        "xls", "xlsx", "csv" -> R.drawable.ic_doc_xls
        "doc", "docx" -> R.drawable.ic_doc_doc
        "html", "htm", "xml", "svg" -> R.drawable.ic_doc_html
        "md", "markdown" -> R.drawable.ic_doc_md
        "pdf" -> R.drawable.ic_doc_pdf
        "ppt", "pptx" -> R.drawable.ic_doc_ppt
        "txt", "log", "ini", "conf", "cfg" -> R.drawable.ic_doc_txt
        "java" -> R.drawable.ic_doc_java
        "kt", "kts" -> R.drawable.ic_doc_kt
        "py" -> R.drawable.ic_doc_python
        "sh", "bash", "zsh" -> R.drawable.ic_doc_sh
        "exe", "msi", "dll" -> R.drawable.ic_doc_exe
        "bin", "so", "dex", "db" -> R.drawable.ic_doc_bin
        "c", "h", "cpp", "cc", "hpp" -> R.drawable.ic_doc_c
        "json", "js", "ts", "tsx", "jsx", "yaml", "yml" -> R.drawable.ic_doc_json
        "zip", "rar", "7z", "jar", "tar", "gz", "tgz", "tbz2", "txz", "xz", "bz2", "cab", "iso", "z" -> R.drawable.ic_cat_archive
        "apk", "apks", "xapk" -> R.drawable.ic_cat_apk
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng" -> R.drawable.ic_cat_image
        "mp3", "m4a", "awb", "amr", "flac", "wav", "aac", "ogg", "opus", "ape", "wma" -> R.drawable.ic_doc_audio
        "mp4", "mkv", "mov", "avi", "flv", "wmv", "webm", "ts", "m4v", "3gp" -> R.drawable.ic_cat_video
        "gmyenc" -> R.drawable.ic_cat_privacy
        else -> R.drawable.ic_doc_unknown
    }
    Image(
        painter = painterResource(id = drawableRes),
        contentDescription = ext,
        modifier = modifier
    )
}

fun formatReadableBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.2f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

package com.gmy.exploremanager.ui

import com.gmy.exploremanager.R

import android.os.Environment
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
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
    onOpenFile: (FileItem) -> Unit
) {
    val expandedClusters = remember { mutableStateMapOf<String, Boolean>() }
    var localFallbackGroups by remember { mutableStateOf<List<TimelineDayGroup>>(emptyList()) }
    var filterQuery by remember { mutableStateOf("") }
    var showSearchBarInput by remember { mutableStateOf(false) }

    // 仅当外部尚未预加载完成时，才在后台协程执行一次轻量扫描
    LaunchedEffect(groups.isEmpty()) {
        if (groups.isEmpty() && localFallbackGroups.isEmpty()) {
            localFallbackGroups = withContext(Dispatchers.IO) {
                scanRecent30DaysTimelineGroups()
            }
        }
    }

    val displayGroups = remember(groups, localFallbackGroups, filterQuery) {
        val base = if (groups.isNotEmpty()) groups else localFallbackGroups
        if (filterQuery.isBlank()) base
        else base.mapNotNull { day ->
            val filteredClusters = day.clusters.mapNotNull { cluster ->
                val matched = cluster.files.filter { it.name.contains(filterQuery, ignoreCase = true) }
                if (matched.isEmpty()) null else cluster.copy(files = matched)
            }
            if (filteredClusters.isEmpty()) null else day.copy(clusters = filteredClusters)
        }
    }

    val lineColor = Color(0xFF2C2C30)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // 1. 顶部 #141416 圆角胶囊搜索栏
        item(key = "top_search_bar", contentType = "search_bar") {
            Spacer(modifier = Modifier.height(8.dp))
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

            if (showSearchBarInput) {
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
                    onToggleExpand = { expandedClusters[cluster.id] = !isExpanded },
                    onOpenFile = onOpenFile
                )
            }
        }
    }
}

@Composable
private fun TimelineClusterBlock(
    cluster: TimelineSourceCluster,
    isExpanded: Boolean,
    lineColor: Color,
    onToggleExpand: () -> Unit,
    onOpenFile: (FileItem) -> Unit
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
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GmyColors.SurfaceElevated)
                                    .clickable { onOpenFile(fileItem) }
                            ) {
                                AsyncImage(
                                    model = thumbRequest,
                                    contentDescription = fileItem.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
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
                TimelineDocumentRow(file = docFile, onClick = { onOpenFile(docFile) })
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

@Composable
fun TimelineDocumentRow(file: FileItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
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

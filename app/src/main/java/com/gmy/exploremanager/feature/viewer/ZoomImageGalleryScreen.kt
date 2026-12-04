package com.gmy.exploremanager.feature.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.gmy.exploremanager.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.panpf.zoomimage.CoilZoomAsyncImage
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class LocalPhotoAlbum(
    val title: String,
    val dir: File,
    val coverFile: File?
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ZoomImageGalleryScreen(
    initialFileItem: FileItem,
    onBack: () -> Unit,
    onOpenPhotoEditor: (FileItem) -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imageExts = remember { setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "dng") }

    var deletedPaths by remember { mutableStateOf(setOf<String>()) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showGalleryChrome by remember { mutableStateOf(true) }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            kotlinx.coroutines.delay(2200L)
            statusBanner = null
        }
    }

    // 后台 IO 异步扫描同目录下的所有图片，避免打开大图时在主线程阻塞 `listFiles()`！
    val filterSmall = GmyAppSettings.filterSmallImages
    var siblingImages by remember(initialFileItem.path) { mutableStateOf(listOf(initialFileItem)) }
    LaunchedEffect(initialFileItem.path, deletedPaths, refreshTrigger, filterSmall) {
        val scanned = withContext(Dispatchers.IO) {
            val currentFile = File(initialFileItem.path)
            val parent = currentFile.parentFile
            val rawList = parent?.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in imageExts && it.absolutePath !in deletedPaths && (!filterSmall || it.length() >= 30L * 1024L || it.absolutePath == initialFileItem.path) }
                ?.sortedByDescending { it.lastModified() }
                ?.map { f ->
                    FileItem(
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = f.extension.lowercase(),
                        category = StorageCategory.IMAGE
                    )
                }.orEmpty()
            if (rawList.isNotEmpty()) rawList else listOf(initialFileItem)
        }
        siblingImages = scanned
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { siblingImages.size }
    )
    var syncedInitialTarget by remember(initialFileItem.path) { mutableStateOf(false) }
    LaunchedEffect(siblingImages, initialFileItem.path) {
        if (!syncedInitialTarget && siblingImages.size > 1) {
            val targetIdx = siblingImages.indexOfFirst { it.path == initialFileItem.path }.coerceAtLeast(0)
            if (targetIdx > 0) {
                pagerState.scrollToPage(targetIdx)
            }
            syncedInitialTarget = true
        }
    }
    val filmstripState = rememberLazyListState()

    val currentItem = siblingImages.getOrNull(pagerState.currentPage) ?: initialFileItem
    val rotationByPath = remember { mutableStateMapOf<String, Float>() }
    val currentRotation = rotationByPath[currentItem.path] ?: 0f

    // 弹窗与二级全屏面板状态
    var showInfoDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showCompressSheet by remember { mutableStateOf(false) }
    var showAddToAlbumScreen by remember { mutableStateOf(false) }
    var showPdfExportScreen by remember { mutableStateOf(false) }

    // 胶片缩略图条跟随当前页自动居中滚动
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage in siblingImages.indices) {
            filmstripState.animateScrollToItem((pagerState.currentPage - 2).coerceAtLeast(0))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 主图浏览区：轻点图片任意位置立即隐藏/显示上下两栏，提供沉浸式纯享看图体验
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val pageItem = siblingImages.getOrNull(pageIdx) ?: return@HorizontalPager
                val pageRot = rotationByPath[pageItem.path] ?: 0f

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = pageRot },
                    contentAlignment = Alignment.Center
                ) {
                    val zoomReq = remember(pageItem.path, pageItem.lastModified, pageItem.sizeBytes) {
                        ImageRequest.Builder(context)
                            .data(File(pageItem.path))
                            .memoryCacheKey("zoom_${pageItem.path}_${pageItem.lastModified}_${pageItem.sizeBytes}")
                            .build()
                    }
                    CoilZoomAsyncImage(
                        model = zoomReq,
                        contentDescription = pageItem.name,
                        contentScale = ContentScale.Fit,
                        onTap = { showGalleryChrome = !showGalleryChrome },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // 顶部栏：已移除“收藏”按钮，仅保留 返回 | 日期时间 | 详情；单击图片可平滑隐藏
            AnimatedVisibility(
                visible = showGalleryChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                val (dayLabel, timeLabel) = remember(currentItem.lastModified) {
                    formatGalleryDateAndTime(currentItem.lastModified)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(GmyColors.AmoledBlack.copy(alpha = 0.90f), GmyColors.AmoledBlack.copy(alpha = 0.65f))
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dayLabel,
                            color = GmyColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = timeLabel,
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(Icons.Outlined.Info, contentDescription = "详情", tint = GmyColors.TextPrimary)
                    }
                }
            }

            // 底部栏（缩略图条 + 统一矢量风格四键：分享 / 编辑 / 删除 / 更多），单击图片同步隐藏
            AnimatedVisibility(
                visible = showGalleryChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GmyColors.AmoledBlack.copy(alpha = 0.92f))
                ) {
                    if (siblingImages.size > 1) {
                        LazyRow(
                            state = filmstripState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            itemsIndexed(siblingImages, key = { _, item -> item.path }) { idx, imgItem ->
                                val selected = idx == pagerState.currentPage
                                val stripReq = remember(imgItem.path, imgItem.lastModified, imgItem.sizeBytes) {
                                    ImageRequest.Builder(context)
                                        .data(File(imgItem.path))
                                        .size(120, 120)
                                        .memoryCacheKey("strip_${imgItem.path}_${imgItem.lastModified}_${imgItem.sizeBytes}")
                                        .build()
                                }
                                Box(
                                    modifier = Modifier
                                        .size(if (selected) 48.dp else 44.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .then(
                                            if (selected) Modifier.border(2.dp, GmyColors.AmberGold, RoundedCornerShape(4.dp))
                                            else Modifier
                                        )
                                        .clickable {
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        }
                                ) {
                                    AsyncImage(
                                        model = stripReq,
                                        contentDescription = imgItem.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GalleryBottomButton("分享", GalleryActionIconKind.SHARE) {
                            onShareViaLocalSend(currentItem)
                        }
                        GalleryBottomButton("编辑", GalleryActionIconKind.EDIT) {
                            onOpenPhotoEditor(currentItem)
                        }
                        GalleryBottomButton("删除", GalleryActionIconKind.DELETE) {
                            showDeleteDialog = true
                        }
                        GalleryBottomButton("更多", GalleryActionIconKind.MORE) {
                            showMoreSheet = true
                        }
                    }
                }
            }

            statusBanner?.let { msg ->
                Surface(
                    color = GmyColors.SurfaceElevated.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 68.dp)
                        .clickable { statusBanner = null }
                ) {
                    Text(
                        text = msg,
                        color = GmyColors.AmberGold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // 弹窗 1：更多操作面板（对标截图 2，已按要求排除不需要的 7 项，仅保留：添加到、重命名、压缩大小、旋转、复制到剪贴板、PDF/PPT）
        if (showMoreSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { showMoreSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = GmyColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("更多", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { showMoreSheet = false }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextPrimary)
                            }
                        }

                        // 第一行 4 格：添加到、重命名、压缩大小、旋转
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            GalleryMoreGridItem("添加到", R.drawable.ic_gallery_add_to, Modifier.weight(1f)) {
                                showMoreSheet = false
                                showAddToAlbumScreen = true
                            }
                            GalleryMoreGridItem("重命名", R.drawable.ic_gallery_rename, Modifier.weight(1f)) {
                                showMoreSheet = false
                                showRenameDialog = true
                            }
                            GalleryMoreGridItem("压缩大小", R.drawable.ic_gallery_compress, Modifier.weight(1f)) {
                                showMoreSheet = false
                                showCompressSheet = true
                            }
                            GalleryMoreGridItem("旋转", R.drawable.ic_gallery_rotate, Modifier.weight(1f)) {
                                rotationByPath[currentItem.path] = (currentRotation + 90f) % 360f
                                showMoreSheet = false
                            }
                        }

                        // 第二行：复制到剪贴板、PDF/PPT
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            GalleryMoreGridItem("复制到剪贴板", R.drawable.ic_gallery_clipboard, Modifier.weight(1f)) {
                                showMoreSheet = false
                                val copied = copyImageToSystemClipboard(context, File(currentItem.path))
                                statusBanner = if (copied) "已复制图片到系统剪贴板" else "复制到剪贴板失败"
                            }
                            GalleryMoreGridItem("PDF/PPT", R.drawable.ic_gallery_pdf_ppt, Modifier.weight(1f)) {
                                showMoreSheet = false
                                showPdfExportScreen = true
                            }
                            Spacer(modifier = Modifier.weight(2f))
                        }
                    }
                }
            }
        }

        // 弹窗 2：压缩大小调节面板（对标截图 3）
        if (showCompressSheet) {
            CompressImageSheet(
                imageFile = File(currentItem.path),
                onDismiss = { showCompressSheet = false },
                onCompressed = { outFile ->
                    showCompressSheet = false
                    refreshTrigger++
                    statusBanner = "压缩完成：${outFile.name} (${formatReadableBytes(outFile.length())})"
                }
            )
        }

        // 全屏视图 3：添加到相册（对标截图 4）
        if (showAddToAlbumScreen) {
            AddToAlbumOverlay(
                sourceImage = File(currentItem.path),
                onDismiss = { showAddToAlbumScreen = false },
                onCopiedToAlbum = { albumTitle ->
                    showAddToAlbumScreen = false
                    refreshTrigger++
                    statusBanner = "已添加到「$albumTitle」"
                }
            )
        }

        // 全屏视图 4：PDF/PPT 导出（对标截图 5）
        if (showPdfExportScreen) {
            PdfPptExportOverlay(
                initialImage = currentItem,
                siblingImages = siblingImages,
                onDismiss = { showPdfExportScreen = false },
                onOpenEditor = {
                    showPdfExportScreen = false
                    onOpenPhotoEditor(currentItem)
                },
                onExportSuccess = { outPdf ->
                    showPdfExportScreen = false
                    statusBanner = "已保存：${outPdf.absolutePath}"
                }
            )
        }
    }

    // 详情弹窗
    if (showInfoDialog) {
        val dims = remember(currentItem.path) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(currentItem.path, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight}" else "未知"
        }
        val fullTime = remember(currentItem.lastModified) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(currentItem.lastModified))
        }
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("图片详细信息", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("名称：${currentItem.name}", color = GmyColors.TextPrimary, fontSize = 13.sp)
                    Text("分辨率：$dims", color = GmyColors.AmberGold, fontSize = 13.sp)
                    Text("大小：${formatReadableBytes(currentItem.sizeBytes)}", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    Text("时间：$fullTime", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    Text("路径：${currentItem.path}", color = GmyColors.TextSecondary, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("关闭", color = GmyColors.AmberGold)
                }
            }
        )
    }

    // 重命名弹窗
    if (showRenameDialog) {
        val targetFile = File(currentItem.path)
        var newName by remember(currentItem.path) { mutableStateOf(targetFile.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("重命名图片", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty() && trimmed != targetFile.name) {
                            val dest = File(targetFile.parentFile, trimmed)
                            if (targetFile.renameTo(dest)) {
                                refreshTrigger++
                                statusBanner = "已重命名为 $trimmed"
                            } else {
                                statusBanner = "重命名失败"
                            }
                        }
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("确认", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 删除确认弹窗
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("删除图片", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = { Text("将「${currentItem.name}」移入最近删除或彻底删除？", color = GmyColors.TextSecondary, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        val target = File(currentItem.path)
                        val trashDir = File(Environment.getExternalStorageDirectory(), ".gmy_trash").apply { mkdirs() }
                        val dest = File(trashDir, "${System.currentTimeMillis()}_${target.name}")
                        val ok = target.renameTo(dest) || target.delete()
                        showDeleteDialog = false
                        if (ok) {
                            deletedPaths = deletedPaths + currentItem.path
                            if (siblingImages.size <= 1) onBack()
                            else statusBanner = "已移入最近删除"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("移入回收站", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val target = File(currentItem.path)
                        showDeleteDialog = false
                        if (target.delete()) {
                            deletedPaths = deletedPaths + currentItem.path
                            if (siblingImages.size <= 1) onBack()
                        }
                    }
                ) {
                    Text("彻底删除", color = GmyColors.DangerRed)
                }
            }
        )
    }
}

private enum class GalleryActionIconKind {
    SHARE,
    EDIT,
    DELETE,
    MORE
}

@Composable
private fun GalleryUnifiedCrispIcon(
    kind: GalleryActionIconKind,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokeW = 1.85.dp.toPx()
        val strokeStyle = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            GalleryActionIconKind.SHARE -> {
                val boxPath = Path().apply {
                    moveTo(w * 0.52f, h * 0.18f)
                    lineTo(w * 0.22f, h * 0.18f)
                    lineTo(w * 0.22f, h * 0.80f)
                    lineTo(w * 0.80f, h * 0.80f)
                    lineTo(w * 0.80f, h * 0.48f)
                }
                drawPath(boxPath, color = tint, style = strokeStyle)
                drawLine(tint, Offset(w * 0.52f, h * 0.48f), Offset(w * 0.84f, h * 0.16f), strokeW, StrokeCap.Round)
                val headPath = Path().apply {
                    moveTo(w * 0.62f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.38f)
                }
                drawPath(headPath, color = tint, style = strokeStyle)
            }
            GalleryActionIconKind.EDIT -> {
                val boxPath = Path().apply {
                    moveTo(w * 0.54f, h * 0.18f)
                    lineTo(w * 0.20f, h * 0.18f)
                    lineTo(w * 0.20f, h * 0.82f)
                    lineTo(w * 0.82f, h * 0.82f)
                    lineTo(w * 0.82f, h * 0.48f)
                }
                drawPath(boxPath, color = tint, style = strokeStyle)
                drawLine(tint, Offset(w * 0.84f, h * 0.16f), Offset(w * 0.48f, h * 0.52f), strokeW, StrokeCap.Round)
            }
            GalleryActionIconKind.DELETE -> {
                drawLine(tint, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.30f), Offset(w * 0.80f, h * 0.30f), strokeW, StrokeCap.Round)
                val binPath = Path().apply {
                    moveTo(w * 0.28f, h * 0.30f)
                    lineTo(w * 0.28f, h * 0.82f)
                    lineTo(w * 0.72f, h * 0.82f)
                    lineTo(w * 0.72f, h * 0.30f)
                }
                drawPath(binPath, color = tint, style = strokeStyle)
            }
            GalleryActionIconKind.MORE -> {
                val r = w * 0.095f
                drawCircle(color = tint, radius = r, center = Offset(w * 0.50f, h * 0.33f), style = Stroke(width = strokeW))
                drawCircle(color = tint, radius = r, center = Offset(w * 0.50f, h * 0.67f), style = Stroke(width = strokeW))
            }
        }
    }
}

@Composable
private fun GalleryBottomButton(label: String, kind: GalleryActionIconKind, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        GalleryUnifiedCrispIcon(kind = kind, tint = GmyColors.TextPrimary)
        Text(text = label, color = GmyColors.TextPrimary, fontSize = 11.sp)
    }
}

@Composable
private fun GalleryBottomButton(label: String, iconRes: Int, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(painter = painterResource(id = iconRes), contentDescription = label, tint = GmyColors.TextPrimary, modifier = Modifier.size(22.dp))
        Text(text = label, color = GmyColors.TextPrimary, fontSize = 11.sp)
    }
}

@Composable
private fun GalleryMoreGridItem(
    label: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(painter = painterResource(id = iconRes), contentDescription = label, tint = GmyColors.TextPrimary, modifier = Modifier.size(26.dp))
        Text(
            text = label,
            color = GmyColors.TextPrimary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 压缩大小调节面板（对标截图 3：1000001316.jpg）
 */
@Composable
private fun CompressImageSheet(
    imageFile: File,
    onDismiss: () -> Unit,
    onCompressed: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    val originalSize = remember(imageFile.path) { imageFile.length() }
    val dims = remember(imageFile.path) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.path, opts)
        Pair(opts.outWidth.coerceAtLeast(100), opts.outHeight.coerceAtLeast(100))
    }

    var resolutionRatio by remember { mutableFloatStateOf(1.0f) } // 0.2f ~ 1.0f
    var qualityRatio by remember { mutableFloatStateOf(1.0f) }    // 0.1f ~ 1.0f
    var isCompressing by remember { mutableStateOf(false) }

    val scaledW = (dims.first * resolutionRatio).toInt().coerceAtLeast(1)
    val scaledH = (dims.second * resolutionRatio).toInt().coerceAtLeast(1)
    val estimatedBytes = (originalSize * resolutionRatio * resolutionRatio * (0.25f + 0.75f * qualityRatio)).toLong().coerceAtLeast(1024L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { if (!isCompressing) onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GmyColors.SurfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(28.dp))
                    Text("压缩大小", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { if (!isCompressing) onDismiss() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextPrimary)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("图片大小", color = GmyColors.TextPrimary, fontSize = 15.sp)
                    Text("约 ${formatReadableBytes(estimatedBytes)}", color = GmyColors.TextSecondary, fontSize = 14.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("分辨率", color = GmyColors.TextPrimary, fontSize = 15.sp)
                        Text("$scaledW × $scaledH", color = GmyColors.TextSecondary, fontSize = 14.sp)
                    }
                    Slider(
                        value = resolutionRatio,
                        onValueChange = { resolutionRatio = it },
                        valueRange = 0.2f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = GmyColors.AmberGold,
                            activeTrackColor = GmyColors.AmberGold,
                            inactiveTrackColor = GmyColors.DividerSubtle
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("20%", "40%", "60%", "80%", "100%").forEach { pct ->
                            Text(pct, color = GmyColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("图片质量", color = GmyColors.TextPrimary, fontSize = 15.sp)
                    Slider(
                        value = qualityRatio,
                        onValueChange = { qualityRatio = it },
                        valueRange = 0.1f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = GmyColors.AmberGold,
                            activeTrackColor = GmyColors.AmberGold,
                            inactiveTrackColor = GmyColors.DividerSubtle
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("最低", color = GmyColors.TextSecondary, fontSize = 11.sp)
                        Text("最高", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    }
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        enabled = !isCompressing,
                        onClick = {
                            isCompressing = true
                            scope.launch {
                                val outFile = withContext(Dispatchers.IO) {
                                    compressBitmapFile(imageFile, scaledW, scaledH, (qualityRatio * 100).toInt().coerceIn(10, 100))
                                }
                                isCompressing = false
                                if (outFile != null) onCompressed(outFile) else onDismiss()
                            }
                        }
                    ) {
                        Text(
                            text = if (isCompressing) "压缩中..." else "压缩",
                            color = GmyColors.AmberGold,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * 添加到相册页面（对标截图 4：1000001318.jpg）
 */
@Composable
private fun AddToAlbumOverlay(
    sourceImage: File,
    onDismiss: () -> Unit,
    onCopiedToAlbum: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showNewAlbumDialog by remember { mutableStateOf(false) }

    val albums = remember {
        scanLocalPhotoAlbums()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.width(36.dp))
            Text("添加到", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "取消",
                color = GmyColors.AmberGold,
                fontSize = 15.sp,
                modifier = Modifier.clickable { onDismiss() }
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showNewAlbumDialog = true }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GmyColors.SurfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "新建相册", tint = GmyColors.TextSecondary, modifier = Modifier.size(28.dp))
                    }
                    Text("新建相册", color = GmyColors.TextPrimary, fontSize = 16.sp)
                }
            }

            items(albums, key = { it.dir.absolutePath }) { album ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        album.dir.mkdirs()
                                        val dest = File(album.dir, sourceImage.name)
                                        sourceImage.copyTo(dest, overwrite = true)
                                        true
                                    }.getOrDefault(false)
                                }
                                if (ok) onCopiedToAlbum(album.title) else onDismiss()
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (album.coverFile != null) {
                        val coverReq = remember(album.coverFile.path) {
                            ImageRequest.Builder(context)
                                .data(album.coverFile)
                                .size(140, 140)
                                .build()
                        }
                        AsyncImage(
                            model = coverReq,
                            contentDescription = album.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(GmyColors.SurfaceElevated)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(GmyColors.SurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = GmyColors.TextSecondary)
                        }
                    }
                    Text(album.title, color = GmyColors.TextPrimary, fontSize = 16.sp)
                }
            }
        }
    }

    if (showNewAlbumDialog) {
        var albumName by remember { mutableStateOf("新建相册") }
        AlertDialog(
            onDismissRequest = { showNewAlbumDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("新建相册", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = albumName,
                    onValueChange = { albumName = it },
                    label = { Text("相册名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = albumName.trim().ifEmpty { "新建相册" }
                        showNewAlbumDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val newDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), clean).apply { mkdirs() }
                                sourceImage.copyTo(File(newDir, sourceImage.name), overwrite = true)
                            }
                            onCopiedToAlbum(clean)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("创建并添加", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewAlbumDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

/**
 * PDF/PPT 导出预览页面（对标截图 5：1000001317.jpg）
 */
@Composable
private fun PdfPptExportOverlay(
    initialImage: FileItem,
    siblingImages: List<FileItem>,
    onDismiss: () -> Unit,
    onOpenEditor: () -> Unit,
    onExportSuccess: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectedImages = remember { mutableStateListOf(initialImage) }
    var exportMode by remember { mutableStateOf("生成PDF") }
    var showModeMenu by remember { mutableStateOf(false) }
    var showAddImagesDialog by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(pageCount = { selectedImages.size.coerceAtLeast(1) })

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        // 顶部栏：< PDF/PPT  分享  保存
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Text("PDF/PPT", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(
                enabled = !isExporting,
                onClick = {
                    isExporting = true
                    scope.launch {
                        val outFile = withContext(Dispatchers.IO) {
                            exportImagesAsPdf(selectedImages.map { it.path }, exportMode == "生成PPT")
                        }
                        isExporting = false
                        if (outFile != null) {
                            shareExportedFile(context, outFile)
                        }
                    }
                }
            ) {
                Icon(Icons.Outlined.Share, contentDescription = "分享", tint = GmyColors.TextPrimary)
            }
            IconButton(
                enabled = !isExporting,
                onClick = {
                    isExporting = true
                    scope.launch {
                        val outFile = withContext(Dispatchers.IO) {
                            exportImagesAsPdf(selectedImages.map { it.path }, exportMode == "生成PPT")
                        }
                        isExporting = false
                        if (outFile != null) onExportSuccess(outFile)
                    }
                }
            ) {
                Icon(Icons.Outlined.Save, contentDescription = "保存", tint = GmyColors.TextPrimary)
            }
        }

        // 次级栏：生成PDF v   +
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showModeMenu = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(exportMode, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = GmyColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showModeMenu,
                    onDismissRequest = { showModeMenu = false },
                    containerColor = GmyColors.SurfaceElevated
                ) {
                    DropdownMenuItem(
                        text = { Text("生成PDF (A4 纵向)", color = GmyColors.TextPrimary) },
                        onClick = { exportMode = "生成PDF"; showModeMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text("生成PPT (16:9 横版演示页)", color = GmyColors.TextPrimary) },
                        onClick = { exportMode = "生成PPT"; showModeMenu = false }
                    )
                }
            }

            IconButton(
                onClick = { showAddImagesDialog = true },
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(GmyColors.SurfaceElevated)
            ) {
                Icon(Icons.Default.Add, contentDescription = "添加图片", tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
            }
        }

        // 中央预览区与页码
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { idx ->
                val img = selectedImages[idx]
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = File(img.path),
                        contentDescription = img.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(if (exportMode == "生成PPT") 16f / 9f else 0.78f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(GmyColors.SurfaceDark)
                    )
                }
            }
        }

        Text(
            text = "${pagerState.currentPage + 1}/${selectedImages.size}",
            color = GmyColors.TextPrimary,
            fontSize = 14.sp,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 16.dp)
        )

        // 底部悬浮胶囊：查看文档 | 调整图片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GmyColors.SurfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GalleryBottomButton("查看文档", R.drawable.ic_gallery_view_doc) {
                    if (!isExporting) {
                        isExporting = true
                        scope.launch {
                            val outFile = withContext(Dispatchers.IO) {
                                exportImagesAsPdf(selectedImages.map { it.path }, exportMode == "生成PPT")
                            }
                            isExporting = false
                            if (outFile != null) onExportSuccess(outFile)
                        }
                    }
                }
                GalleryBottomButton("调整图片", R.drawable.ic_gallery_adjust_img) {
                    onOpenEditor()
                }
            }
        }
    }

    if (showAddImagesDialog) {
        AlertDialog(
            onDismissRequest = { showAddImagesDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("添加更多图片页面", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(siblingImages.take(40), key = { it.path }) { img ->
                        val picked = selectedImages.any { it.path == img.path }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (picked && selectedImages.size > 1) selectedImages.removeAll { it.path == img.path }
                                    else if (!picked) selectedImages.add(img)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AsyncImage(
                                model = File(img.path),
                                contentDescription = img.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Text(img.name, color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Checkbox(
                                checked = picked,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddImagesDialog = false }) {
                    Text("完成", color = GmyColors.AmberGold)
                }
            }
        )
    }
}

private fun formatGalleryDateAndTime(timestamp: Long): Pair<String, String> {
    val safeTs = if (timestamp > 0L) timestamp else System.currentTimeMillis()
    val cal = Calendar.getInstance()
    val todayYear = cal.get(Calendar.YEAR)
    val todayDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = safeTs
    val dayStr = when {
        cal.get(Calendar.YEAR) == todayYear && cal.get(Calendar.DAY_OF_YEAR) == todayDay -> "今天"
        cal.get(Calendar.YEAR) == todayYear && cal.get(Calendar.DAY_OF_YEAR) == todayDay - 1 -> "昨天"
        else -> SimpleDateFormat("MM月dd日", Locale.CHINA).format(Date(safeTs))
    }
    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(safeTs))
    return Pair(dayStr, timeStr)
}

private fun copyImageToSystemClipboard(context: Context, imageFile: File): Boolean {
    return runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", imageFile)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newUri(context.contentResolver, imageFile.name, uri))
        true
    }.getOrDefault(false)
}

private fun compressBitmapFile(src: File, targetW: Int, targetH: Int, quality: Int): File? {
    return runCatching {
        val decoded = BitmapFactory.decodeFile(src.absolutePath) ?: return null
        val scaled = if (decoded.width != targetW || decoded.height != targetH) {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        } else {
            decoded
        }
        val outFile = File(src.parentFile, "${src.nameWithoutExtension}_压缩_${System.currentTimeMillis() % 10000}.jpg")
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        }
        if (scaled != decoded) scaled.recycle()
        decoded.recycle()
        outFile
    }.getOrNull()
}

private fun scanLocalPhotoAlbums(): List<LocalPhotoAlbum> {
    val root = Environment.getExternalStorageDirectory()
    val imgExts = setOf("jpg", "jpeg", "png", "webp")
    val candidates = listOf(
        "相机" to File(root, "DCIM/Camera"),
        "QQ" to File(root, "Pictures/QQ"),
        "微信" to File(root, "Pictures/WeiXin"),
        "截屏" to File(root, "Pictures/Screenshots"),
        "其他相册" to File(root, "Pictures")
    )
    return candidates.map { (title, dir) ->
        val cover = dir.listFiles()?.firstOrNull { it.isFile && it.extension.lowercase() in imgExts }
        LocalPhotoAlbum(title = title, dir = dir, coverFile = cover)
    }
}

private fun exportImagesAsPdf(imagePaths: List<String>, landscape16x9: Boolean): File? {
    return runCatching {
        val pdf = PdfDocument()
        val pageW = if (landscape16x9) 960 else 595
        val pageH = if (landscape16x9) 540 else 842
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        imagePaths.forEachIndexed { idx, path ->
            val bmp = BitmapFactory.decodeFile(path) ?: return@forEachIndexed
            val info = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
            val page = pdf.startPage(info)
            page.canvas.drawColor(if (landscape16x9) AndroidColor.BLACK else AndroidColor.WHITE)
            val scale = minOf((pageW - 32f) / bmp.width.coerceAtLeast(1), (pageH - 32f) / bmp.height.coerceAtLeast(1))
            val dstW = (bmp.width * scale).toInt().coerceAtLeast(1)
            val dstH = (bmp.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
            page.canvas.drawBitmap(scaled, (pageW - dstW) / 2f, (pageH - dstH) / 2f, paint)
            pdf.finishPage(page)
            if (scaled != bmp) scaled.recycle()
            bmp.recycle()
        }
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
        val prefix = if (landscape16x9) "GMY_幻灯片" else "GMY_PDF文档"
        val outFile = File(docsDir, "${prefix}_${System.currentTimeMillis() % 100000}.pdf")
        FileOutputStream(outFile).use { pdf.writeTo(it) }
        pdf.close()
        outFile
    }.getOrNull()
}

private fun shareExportedFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "分享导出文件").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

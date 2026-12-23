package com.gmy.exploremanager.feature.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.music.GmyMusicPlayerScreenHost
import com.gmy.exploremanager.feature.vault.GmyEncCipherAccessScreen
import com.gmy.exploremanager.feature.vault.SafeVaultCryptoEngine
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.GmyUnifiedFileCache
import com.gmy.exploremanager.ui.ShareChoiceBottomSheet
import com.gmy.exploremanager.ui.UnifiedApkMetadata
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import java.io.File

/**
 * 步骤 34 (Prompt 34) 完整实现：全格式零跳转内建预览与编辑总路由器 (UniversalViewerRouter.kt)
 *
 * 将文件管理器及外部系统 `ACTION_VIEW` 传入的任意文件精准分发至 4 大内建引擎组件：
 * 1. [GanderDocumentViewerScreen] -> PDF（MJ PDF 原生矢量渲染）、Office/ODF（[OpenDocumentOfficeViewerScreen] / odr-core-android）、MD/TXT/代码（MT 编辑器）
 * 2. [NextPlayerMediaScreen]      -> MP4、MKV、AVI、MOV、WEBM、MP3、FLAC、WAV、M4A、OGG 等音视频
 * 3. [ZoomImageGalleryScreen]     -> JPG、PNG、WEBP、GIF、HEIC、DNG 超清分块采样看图与同目录左右滑动切图
 * 4. [PhotoEditorCanvasScreen]    -> VIVO 官方级构图裁剪、涂鸦、文字样式与橡皮擦工作台
 */
object UniversalViewerRouter {

    enum class ViewerTarget {
        GANDER_OFFLINE_DOC_VIEWER,
        NEXTPLAYER_MEDIA_ENGINE,
        GMY_MUSIC_PLAYER,
        ZOOMIMAGE_PHOTO_VIEWER,
        PHOTO_EDITOR_CANVAS,
        ARCHIVE_INTERNAL_BROWSER,
        APK_PACKAGE_INSPECTOR,
        GMY_VAULT_CIPHER_HANDLER
    }

    fun resolveViewerTarget(item: FileItem, preferEditMode: Boolean = false): ViewerTarget {
        val ext = item.extension.lowercase()
        if (preferEditMode && ext in IMAGE_EXTENSIONS) {
            return ViewerTarget.PHOTO_EDITOR_CANVAS
        }
        return when (ext) {
            SafeVaultCryptoEngine.VAULT_EXTENSION -> ViewerTarget.GMY_VAULT_CIPHER_HANDLER
            in IMAGE_EXTENSIONS -> ViewerTarget.ZOOMIMAGE_PHOTO_VIEWER
            in AUDIO_EXTENSIONS -> ViewerTarget.GMY_MUSIC_PLAYER
            in VIDEO_EXTENSIONS -> ViewerTarget.NEXTPLAYER_MEDIA_ENGINE
            in ARCHIVE_EXTENSIONS -> ViewerTarget.ARCHIVE_INTERNAL_BROWSER
            "apk", "apks", "xapk" -> ViewerTarget.APK_PACKAGE_INSPECTOR
            else -> ViewerTarget.GANDER_OFFLINE_DOC_VIEWER
        }
    }

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "svg"
    )

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "awb", "amr", "flac", "wav", "aac", "ogg", "opus", "ape", "wma"
    )

    private val VIDEO_EXTENSIONS = StorageCategory.VIDEO.extensions

    private val ARCHIVE_EXTENSIONS = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz",
        "cab", "iso", "jar", "arj", "chm", "cpio", "deb", "lzh", "lzma", "wim", "rpm", "udf", "z"
    )
}

@Composable
fun UniversalViewerScreenHost(
    fileItem: FileItem?,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit,
    onOpenArchiveInTree: (File) -> Unit = {},
    onLocateInFolder: (File) -> Unit = onOpenArchiveInTree,
    onVaultChanged: () -> Unit = {},
    isNestedPreview: Boolean = false,
    initialVideoPosMs: Long = 0L,
    initialVideoSpeed: Float = 1.0f,
    onConsumeVideoResume: () -> Unit = {}
) {
    if (fileItem == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val hostContext = LocalContext.current
    if (!isNestedPreview) {
        DisposableEffect(Unit) {
            onDispose {
                SafeVaultCryptoEngine.clearPreviewCache(hostContext)
            }
        }
    }

    var activeFileItem by remember(fileItem.path) { mutableStateOf(fileItem) }
    var isPhotoEditMode by remember(fileItem.path) { mutableStateOf(false) }
    var isVideoAsMusicMode by remember(fileItem.path) { mutableStateOf(false) }
    DisposableEffect(isVideoAsMusicMode, isNestedPreview) {
        if (!isNestedPreview) {
            GmyTextEditorSessionManager.isVideoAsMusicModeActive = isVideoAsMusicMode
        }
        onDispose {
            if (!isNestedPreview) {
                GmyTextEditorSessionManager.isVideoAsMusicModeActive = false
            }
        }
    }
    var videoMusicSeedPlaylist by remember(fileItem.path) { mutableStateOf<List<FileItem>>(emptyList()) }
    var resumeMediaPosMs by remember(fileItem.path) { mutableLongStateOf(initialVideoPosMs) }
    var resumeMediaSpeed by remember(fileItem.path) { mutableFloatStateOf(initialVideoSpeed) }
    LaunchedEffect(fileItem.path, initialVideoPosMs, initialVideoSpeed) {
        if (initialVideoPosMs > 0L || initialVideoSpeed != 1.0f) {
            resumeMediaPosMs = initialVideoPosMs
            resumeMediaSpeed = initialVideoSpeed
            onConsumeVideoResume()
        }
    }
    var pendingUnifiedShareFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    val target = remember(activeFileItem, isPhotoEditMode, isVideoAsMusicMode) {
        if (isVideoAsMusicMode) {
            UniversalViewerRouter.ViewerTarget.GMY_MUSIC_PLAYER
        } else {
            UniversalViewerRouter.resolveViewerTarget(activeFileItem, preferEditMode = isPhotoEditMode)
        }
    }
    val unifiedShareTrigger: (FileItem) -> Unit = { item ->
        val f = File(item.path)
        if (f.exists()) {
            pendingUnifiedShareFiles = listOf(f)
        } else {
            onShareViaLocalSend(item)
        }
    }

    when (target) {
        UniversalViewerRouter.ViewerTarget.ZOOMIMAGE_PHOTO_VIEWER -> {
            ZoomImageGalleryScreen(
                initialFileItem = activeFileItem,
                onBack = onBack,
                onOpenPhotoEditor = { selectedItem ->
                    activeFileItem = selectedItem
                    isPhotoEditMode = true
                },
                onShareViaLocalSend = unifiedShareTrigger
            )
        }
        UniversalViewerRouter.ViewerTarget.PHOTO_EDITOR_CANVAS -> {
            PhotoEditorCanvasScreen(
                fileItem = activeFileItem,
                onBack = { isPhotoEditMode = false },
                onSavedSuccess = { savedFile ->
                    activeFileItem = FileItem(
                        path = savedFile.absolutePath,
                        name = savedFile.name,
                        isDirectory = false,
                        sizeBytes = savedFile.length(),
                        lastModified = savedFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                        extension = savedFile.extension.lowercase(),
                        category = StorageCategory.IMAGE
                    )
                    isPhotoEditMode = false
                }
            )
        }
        UniversalViewerRouter.ViewerTarget.GMY_MUSIC_PLAYER -> {
            GmyMusicPlayerScreenHost(
                fileItem = activeFileItem,
                onBack = onBack,
                onShareViaLocalSend = unifiedShareTrigger,
                onLocateInFolder = onOpenArchiveInTree,
                seedPlaylist = videoMusicSeedPlaylist,
                initialPositionMs = resumeMediaPosMs,
                initialPlaybackSpeed = resumeMediaSpeed,
                onSwitchToVideo = { videoItem, posMs, speed ->
                    activeFileItem = videoItem
                    resumeMediaPosMs = posMs
                    resumeMediaSpeed = speed
                    isVideoAsMusicMode = false
                }
            )
        }
        UniversalViewerRouter.ViewerTarget.NEXTPLAYER_MEDIA_ENGINE -> {
            NextPlayerMediaScreen(
                fileItem = activeFileItem,
                onBack = onBack,
                onShareViaLocalSend = unifiedShareTrigger,
                initialPositionMs = resumeMediaPosMs,
                initialPlaybackSpeed = resumeMediaSpeed,
                onSwitchToMusicMode = { item, siblings, posMs, speed ->
                    activeFileItem = item
                    videoMusicSeedPlaylist = siblings
                    resumeMediaPosMs = posMs
                    resumeMediaSpeed = speed
                    isVideoAsMusicMode = true
                }
            )
        }
        UniversalViewerRouter.ViewerTarget.ARCHIVE_INTERNAL_BROWSER -> {
            LaunchedEffect(activeFileItem.path) {
                onOpenArchiveInTree(File(activeFileItem.path))
            }
        }
        UniversalViewerRouter.ViewerTarget.APK_PACKAGE_INSPECTOR -> {
            GmyApkPackageInspectorScreen(
                fileItem = activeFileItem,
                onBack = onBack,
                onShare = { unifiedShareTrigger(activeFileItem) }
            )
        }
        UniversalViewerRouter.ViewerTarget.GMY_VAULT_CIPHER_HANDLER -> {
            GmyEncCipherAccessScreen(
                cipherFileItem = activeFileItem,
                onBack = onBack,
                onPreviewDecryptedSingleFile = { decryptedItem ->
                    val nextTarget = UniversalViewerRouter.resolveViewerTarget(decryptedItem)
                    if (nextTarget == UniversalViewerRouter.ViewerTarget.ARCHIVE_INTERNAL_BROWSER) {
                        onOpenArchiveInTree(File(decryptedItem.path))
                    } else {
                        activeFileItem = decryptedItem
                    }
                },
                renderNestedFileViewer = { childItem, onCloseChild ->
                    val nextTarget = UniversalViewerRouter.resolveViewerTarget(childItem)
                    if (nextTarget == UniversalViewerRouter.ViewerTarget.ARCHIVE_INTERNAL_BROWSER) {
                        LaunchedEffect(childItem.path) {
                            onOpenArchiveInTree(File(childItem.path))
                        }
                    } else {
                        UniversalViewerScreenHost(
                            fileItem = childItem,
                            onBack = onCloseChild,
                            onShareViaLocalSend = unifiedShareTrigger,
                            onOpenArchiveInTree = onOpenArchiveInTree,
                            onLocateInFolder = onLocateInFolder,
                            onVaultChanged = onVaultChanged,
                            isNestedPreview = true
                        )
                    }
                },
                onLocateInFolder = onLocateInFolder,
                onVaultChanged = onVaultChanged
            )
        }
        else -> {
            GanderDocumentViewerScreen(
                fileItem = activeFileItem,
                onBack = onBack,
                onShareViaLocalSend = unifiedShareTrigger
            )
        }
    }

    if (pendingUnifiedShareFiles.isNotEmpty()) {
        ShareChoiceBottomSheet(
            files = pendingUnifiedShareFiles,
            onDismiss = { pendingUnifiedShareFiles = emptyList() },
            onSendViaLocalSend = { files ->
                pendingUnifiedShareFiles = emptyList()
                val f = files.firstOrNull() ?: return@ShareChoiceBottomSheet
                onShareViaLocalSend(
                    FileItem(
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = f.extension.lowercase(),
                        category = activeFileItem.category
                    )
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GmyApkPackageInspectorScreen(
    fileItem: FileItem,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    var apkMeta by remember(fileItem.path) {
        mutableStateOf<UnifiedApkMetadata?>(
            GmyUnifiedFileCache.peekApkMetadata(fileItem.path, fileItem.sizeBytes, fileItem.lastModified)
        )
    }
    var isLoading by remember(fileItem.path) { mutableStateOf(apkMeta == null) }
    var installError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(fileItem.path) {
        if (apkMeta == null) {
            isLoading = true
            apkMeta = GmyUnifiedFileCache.loadApkMetadata(
                context,
                fileItem.path,
                fileItem.sizeBytes,
                fileItem.lastModified
            )
            isLoading = false
        }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = GmyColors.AmoledBlack),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                    }
                },
                title = {
                    Text(
                        text = "安装包详情",
                        color = GmyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(onClick = onShare) {
                        Icon(Icons.Default.Share, contentDescription = "分享", tint = GmyColors.TextPrimary)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            val iconBmp = apkMeta?.iconBitmap
            if (iconBmp != null) {
                Image(
                    bitmap = iconBmp,
                    contentDescription = apkMeta?.appName ?: fileItem.name,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(20.dp))
                )
            } else {
                DocumentFormatBadge(extension = "apk", modifier = Modifier.size(84.dp))
            }

            Text(
                text = apkMeta?.appName ?: fileItem.name.substringBeforeLast('.'),
                color = GmyColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val meta = apkMeta
            if (meta != null) {
                Surface(
                    color = Color(meta.status.colorHex).copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "${meta.status.label} · v${meta.versionName} (${meta.versionCode})",
                        color = Color(meta.status.colorHex),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            } else if (isLoading) {
                CircularProgressIndicator(color = GmyColors.AmberGold, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }

            Surface(
                color = GmyColors.SurfaceDark,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ApkInfoLine("文件名", fileItem.name)
                    if (!meta?.packageName.isNullOrBlank()) {
                        ApkInfoLine("应用包名", meta!!.packageName)
                    }
                    ApkInfoLine("文件大小", formatReadableBytes(fileItem.sizeBytes))
                    ApkInfoLine("存储路径", fileItem.path)
                }
            }

            installError?.let { err ->
                Text(err, color = GmyColors.DangerRed, fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("分享 / 快传")
                }
                Button(
                    onClick = {
                        GmyUnifiedFileCache.installApk(context, File(fileItem.path)) { err ->
                            installError = err
                        }
                    },
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold, contentColor = Color.Black)
                ) {
                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("立即安装", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ApkInfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = GmyColors.TextSecondary, fontSize = 11.sp)
        Text(value, color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

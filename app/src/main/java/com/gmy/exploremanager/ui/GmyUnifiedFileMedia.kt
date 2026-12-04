package com.gmy.exploremanager.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

enum class UnifiedApkInstallStatus(val label: String, val colorHex: Long) {
    NOT_INSTALLED("未安装", 0xFF3186FF),
    INSTALLED_SAME("已安装", 0xFF64748B),
    NEWER_UPDATE("可升级", 0xFF22C55E),
    OLDER_REDUNDANT("旧版本", 0xFFF59E0B)
}

data class UnifiedApkMetadata(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val status: UnifiedApkInstallStatus,
    val iconBitmap: ImageBitmap?
)

/**
 * 全局统一文件缩略图、APK 图标元数据解析与安装中心：
 * 保证「手机存储」「分类浏览」「快捷访问」「最近时间线」「全局搜索」共用同一套渲染源。
 */
object GmyUnifiedFileCache {
    private val apkMemCache = LruCache<String, UnifiedApkMetadata>(180)
    private val videoThumbMemCache = LruCache<String, ImageBitmap>(180)
    private val pdfThumbMemCache = LruCache<String, ImageBitmap>(180)
    private val renderSemaphore = Semaphore(3)

    private fun cacheKey(path: String, sizeBytes: Long, lastModified: Long): String {
        return "${path}_${sizeBytes}_${lastModified}"
    }

    fun peekApkMetadata(path: String, sizeBytes: Long = 0L, lastModified: Long = 0L): UnifiedApkMetadata? {
        return apkMemCache.get(cacheKey(path, sizeBytes, lastModified))
            ?: apkMemCache.get(path)
    }

    fun peekVideoThumbnail(path: String, sizeBytes: Long = 0L, lastModified: Long = 0L): ImageBitmap? {
        return videoThumbMemCache.get(cacheKey(path, sizeBytes, lastModified))
    }

    fun peekPdfThumbnail(path: String, sizeBytes: Long = 0L, lastModified: Long = 0L): ImageBitmap? {
        return pdfThumbMemCache.get(cacheKey(path, sizeBytes, lastModified))
    }

    @Suppress("DEPRECATION")
    suspend fun loadApkMetadata(
        context: Context,
        path: String,
        sizeBytes: Long = 0L,
        lastModified: Long = 0L
    ): UnifiedApkMetadata? = withContext(Dispatchers.IO) {
        val key = cacheKey(path, sizeBytes, lastModified)
        apkMemCache.get(key)?.let { return@withContext it }

        val resolved = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(path), context)
        if (!resolved.exists() || !resolved.canRead()) return@withContext null

        val parsed = runCatching {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(resolved.absolutePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageArchiveInfo(resolved.absolutePath, 0)
            } ?: return@runCatching null

            val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
            appInfo.sourceDir = resolved.absolutePath
            appInfo.publicSourceDir = resolved.absolutePath

            val appLabel = pm.getApplicationLabel(appInfo)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() } ?: resolved.nameWithoutExtension
            val pkgName = pkgInfo.packageName ?: ""
            val verName = pkgInfo.versionName ?: "1.0"
            val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                pkgInfo.versionCode.toLong()
            }

            val iconDir = File(context.cacheDir, "unified_apk_icons").apply { mkdirs() }
            val iconFile = File(iconDir, "${key.hashCode()}.png")
            val iconBmp = if (iconFile.exists() && iconFile.length() > 0L) {
                BitmapFactory.decodeFile(iconFile.absolutePath)?.asImageBitmap()
            } else {
                runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()?.let { d ->
                    drawableToBitmapCached(d, iconFile)
                }
            }

            val status = if (pkgName.isBlank()) {
                UnifiedApkInstallStatus.NOT_INSTALLED
            } else {
                runCatching {
                    val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        pm.getPackageInfo(pkgName, 0)
                    }
                    val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        installed.longVersionCode
                    } else {
                        installed.versionCode.toLong()
                    }
                    when {
                        verCode > installedCode -> UnifiedApkInstallStatus.NEWER_UPDATE
                        verCode == installedCode -> UnifiedApkInstallStatus.INSTALLED_SAME
                        else -> UnifiedApkInstallStatus.OLDER_REDUNDANT
                    }
                }.getOrDefault(UnifiedApkInstallStatus.NOT_INSTALLED)
            }

            UnifiedApkMetadata(
                appName = appLabel,
                packageName = pkgName,
                versionName = verName,
                versionCode = verCode,
                status = status,
                iconBitmap = iconBmp
            )
        }.getOrNull()

        if (parsed != null) {
            apkMemCache.put(key, parsed)
            apkMemCache.put(path, parsed)
        }
        parsed
    }

    suspend fun loadVideoThumbnail(
        context: Context,
        path: String,
        sizeBytes: Long = 0L,
        lastModified: Long = 0L
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = cacheKey(path, sizeBytes, lastModified)
        videoThumbMemCache.get(key)?.let { return@withContext it }

        val thumbDir = File(context.cacheDir, "unified_video_thumbs").apply { mkdirs() }
        val thumbFile = File(thumbDir, "${key.hashCode()}.jpg")
        if (thumbFile.exists() && thumbFile.length() > 0L) {
            BitmapFactory.decodeFile(thumbFile.absolutePath)?.asImageBitmap()?.let {
                videoThumbMemCache.put(key, it)
                return@withContext it
            }
        }

        val resolved = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(path), context)
        if (!resolved.exists() || !resolved.canRead()) return@withContext null

        renderSemaphore.withPermit {
            videoThumbMemCache.get(key)?.let { return@withPermit it }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(resolved.absolutePath)
                val raw = runCatching {
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L)
                }.getOrNull() ?: return@withPermit null
                val dstW = 160
                val dstH = (raw.height * (160f / raw.width.coerceAtLeast(1))).toInt().coerceIn(90, 220)
                val scaled = Bitmap.createScaledBitmap(raw, dstW, dstH, true)
                if (scaled !== raw) raw.recycle()
                runCatching {
                    FileOutputStream(thumbFile).use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                }
                scaled.asImageBitmap().also { videoThumbMemCache.put(key, it) }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    suspend fun loadPdfThumbnail(
        context: Context,
        path: String,
        sizeBytes: Long = 0L,
        lastModified: Long = 0L
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = cacheKey(path, sizeBytes, lastModified)
        pdfThumbMemCache.get(key)?.let { return@withContext it }

        val thumbDir = File(context.cacheDir, "unified_pdf_thumbs").apply { mkdirs() }
        val thumbFile = File(thumbDir, "${key.hashCode()}.jpg")
        if (thumbFile.exists() && thumbFile.length() > 0L) {
            BitmapFactory.decodeFile(thumbFile.absolutePath)?.asImageBitmap()?.let {
                pdfThumbMemCache.put(key, it)
                return@withContext it
            }
        }

        val resolved = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(path), context)
        if (!resolved.exists() || !resolved.canRead()) return@withContext null

        renderSemaphore.withPermit {
            pdfThumbMemCache.get(key)?.let { return@withPermit it }
            runCatching {
                ParcelFileDescriptor.open(resolved, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@runCatching null
                        renderer.openPage(0).use { page ->
                            val targetW = 144
                            val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val targetH = (targetW * aspect).toInt().coerceIn(100, 220)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            runCatching {
                                FileOutputStream(thumbFile).use { out ->
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
                                }
                            }
                            bmp.asImageBitmap().also { pdfThumbMemCache.put(key, it) }
                        }
                    }
                }
            }.getOrNull()
        }
    }

    private fun drawableToBitmapCached(drawable: Drawable, cacheFile: File): ImageBitmap? {
        return runCatching {
            val size = 108
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            runCatching {
                FileOutputStream(cacheFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                }
            }
            bitmap.asImageBitmap()
        }.getOrNull()
    }

    fun installApk(context: Context, apkFile: File, onError: (String) -> Unit = {}) {
        runCatching {
            val accessible = NioPrivilegeArchiveProvider.resolveAccessibleFile(apkFile, context)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", accessible)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { e ->
            onError("无法调起系统安装器：${e.message ?: "请检查安装未知应用权限"}")
        }
    }
}

private val UNIFIED_IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "svg")
private val UNIFIED_VIDEO_EXTS = setOf("mp4", "mkv", "mov", "avi", "flv", "wmv", "webm", "ts", "m4v")
private val UNIFIED_APK_EXTS = setOf("apk", "apks", "xapk")

/**
 * 全应用唯一文件缩略图组件：
 * - 图片 -> Coil3 高清缩略图
 * - 视频 -> 真实视频帧缩略图 + 播放角标
 * - APK -> 提取真实安装包应用图标（与「分类 -> 安装包」完全一致）
 * - PDF -> 真实首页文档预览缩略图 + PDF 角标（与打开文档所见一致）
 * - 其余文档/音频/压缩包 -> 统一 DocumentFormatBadge
 */
@Composable
fun GmyUnifiedFileThumbnail(
    file: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = GmyAppSettings.fileIconSizeDp.dp
) {
    val context = LocalContext.current
    val ext = remember(file.extension, file.name) {
        file.extension.lowercase().ifBlank { file.name.substringAfterLast('.', "").lowercase() }
    }

    when {
        ext in UNIFIED_IMAGE_EXTS -> {
            val thumbReq = remember(file.path, file.lastModified, file.sizeBytes) {
                ImageRequest.Builder(context)
                    .data(File(file.path))
                    .size(160, 160)
                    .memoryCacheKey("u_img_${file.path}_${file.lastModified}_${file.sizeBytes}")
                    .build()
            }
            AsyncImage(
                model = thumbReq,
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GmyColors.SurfaceElevated)
            )
        }

        ext in UNIFIED_VIDEO_EXTS -> {
            var frameBmp by remember(file.path, file.lastModified) {
                mutableStateOf(GmyUnifiedFileCache.peekVideoThumbnail(file.path, file.sizeBytes, file.lastModified))
            }
            LaunchedEffect(file.path, file.lastModified, file.sizeBytes) {
                if (frameBmp == null) {
                    delay(40)
                    frameBmp = GmyUnifiedFileCache.loadVideoThumbnail(context, file.path, file.sizeBytes, file.lastModified)
                }
            }
            Box(
                modifier = modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GmyColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                val bmp = frameBmp
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = file.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DocumentFormatBadge(extension = ext, modifier = Modifier.size(size))
                }
                Box(
                    modifier = Modifier
                        .size((size.value * 0.40f).coerceIn(12f, 22f).dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size((size.value * 0.26f).coerceIn(8f, 14f).dp)
                    )
                }
            }
        }

        ext in UNIFIED_APK_EXTS -> {
            var apkMeta by remember(file.path, file.lastModified) {
                mutableStateOf(GmyUnifiedFileCache.peekApkMetadata(file.path, file.sizeBytes, file.lastModified))
            }
            LaunchedEffect(file.path, file.lastModified, file.sizeBytes) {
                if (apkMeta == null) {
                    delay(35)
                    apkMeta = GmyUnifiedFileCache.loadApkMetadata(context, file.path, file.sizeBytes, file.lastModified)
                }
            }
            val iconBmp = apkMeta?.iconBitmap
            if (iconBmp != null) {
                Image(
                    bitmap = iconBmp,
                    contentDescription = apkMeta?.appName ?: file.name,
                    modifier = modifier
                        .size(size)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                DocumentFormatBadge(extension = "apk", modifier = modifier.size(size))
            }
        }

        ext == "pdf" -> {
            var pdfBmp by remember(file.path, file.lastModified) {
                mutableStateOf(GmyUnifiedFileCache.peekPdfThumbnail(file.path, file.sizeBytes, file.lastModified))
            }
            LaunchedEffect(file.path, file.lastModified, file.sizeBytes) {
                if (pdfBmp == null) {
                    delay(45)
                    pdfBmp = GmyUnifiedFileCache.loadPdfThumbnail(context, file.path, file.sizeBytes, file.lastModified)
                }
            }
            val bmp = pdfBmp
            if (bmp != null) {
                Box(
                    modifier = modifier
                        .size(size)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(0.8.dp, Color(0x33999999), RoundedCornerShape(8.dp))
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = file.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color(0xFFE53935),
                        shape = RoundedCornerShape(topStart = 4.dp),
                        modifier = Modifier.align(Alignment.BottomEnd)
                    ) {
                        Text(
                            text = "PDF",
                            color = Color.White,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 0.5.dp)
                        )
                    }
                }
            } else {
                DocumentFormatBadge(extension = "pdf", modifier = modifier.size(size))
            }
        }

        else -> {
            DocumentFormatBadge(extension = ext, modifier = modifier.size(size))
        }
    }
}

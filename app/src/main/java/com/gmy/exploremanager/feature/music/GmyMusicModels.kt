package com.gmy.exploremanager.feature.music

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val VIDEO_MEDIA_EXTENSIONS = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "ts", "m4v", "3gp"
)

fun isVideoMediaFile(pathOrName: String): Boolean {
    val ext = File(pathOrName).extension.lowercase(Locale.US)
    return ext in VIDEO_MEDIA_EXTENSIONS
}

/** 本地音频文件完整信息模型（100% 单机本地元数据） */
data class GmySongItem(
    val id: Long = 0L,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumId: Long = 0L,
    val dateAdded: Long = 0L,
    val year: String = "",
    val composer: String = "",
    val lyricist: String = "",
    val genre: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val formatLabel: String = "",
    val fileSizeBytes: Long = 0L,
    val lastModified: Long = 0L
)

/** 从单个 FileItem 快速构造歌曲基础信息并提取本地完整标签 */
suspend fun resolveSongDetails(context: Context, fileItem: FileItem): GmySongItem = withContext(Dispatchers.IO) {
    val f = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(fileItem.path), context)
    val extUpper = f.extension.uppercase(Locale.US).ifBlank { "AUDIO" }
    val fallbackTitle = f.nameWithoutExtension.ifBlank { fileItem.name }

    var title = fallbackTitle
    var artist = "未知歌手"
    var album = "未知专辑"
    var durationMs = 0L
    var year = ""
    var composer = ""
    var lyricist = ""
    var genre = ""
    var bitrateKbps = 0
    var sampleRateHz = 0
    var albumId = 0L

    // 1. 先从 MediaMetadataRetriever 读取本地内嵌标签
    val mmr = MediaMetadataRetriever()
    runCatching {
        mmr.setDataSource(f.absolutePath)
        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }?.let { artist = it }
        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }?.let { album = it }
        durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.trim()
            ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.trim().orEmpty()
        composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.trim().orEmpty()
        lyricist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_WRITER)?.trim().orEmpty()
        genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim().orEmpty()
        val br = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
        if (br > 0) bitrateKbps = br / 1000
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            sampleRateHz = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
        }
    }
    runCatching { mmr.release() }

    // 2. 如采样率未读到，用 MediaExtractor 补充
    if (sampleRateHz == 0) {
        val extractor = MediaExtractor()
        runCatching {
            extractor.setDataSource(f.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRateHz = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    break
                }
            }
        }
        runCatching { extractor.release() }
    }

    // 3. 从系统 MediaStore 反查 albumId，以便取系统专辑封面
    runCatching {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION),
            "${MediaStore.Audio.Media.DATA}=?",
            arrayOf(fileItem.path),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                albumId = cursor.getLong(0)
                if (durationMs <= 0L) durationMs = cursor.getLong(1)
            }
        }
    }

    GmySongItem(
        id = fileItem.path.hashCode().toLong(),
        path = fileItem.path,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs.coerceAtLeast(1L),
        albumId = albumId,
        dateAdded = fileItem.lastModified,
        year = year,
        composer = composer,
        lyricist = lyricist,
        genre = genre,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        formatLabel = extUpper,
        fileSizeBytes = fileItem.sizeBytes.takeIf { it > 0L } ?: f.length(),
        lastModified = fileItem.lastModified.takeIf { it > 0L } ?: f.lastModified()
    )
}

/** 轻量构造同目录/全部音频文件队列项（不做重解析，切歌后再加载完整标签） */
fun FileItem.toQuickSongItem(): GmySongItem {
    val f = File(path)
    return GmySongItem(
        id = path.hashCode().toLong(),
        path = path,
        title = f.nameWithoutExtension.ifBlank { name },
        artist = "未知歌手",
        album = f.parentFile?.name ?: "本地音乐",
        durationMs = 0L,
        formatLabel = extension.uppercase(Locale.US).ifBlank { "AUDIO" },
        fileSizeBytes = sizeBytes,
        lastModified = lastModified
    )
}

/** 收集同目录下其他音视频文件形成默认本地播放队列 */
suspend fun collectLocalPlaylist(
    context: Context,
    anchor: FileItem,
    seedFiles: List<FileItem> = emptyList()
): List<GmySongItem> = withContext(Dispatchers.IO) {
    if (isVideoMediaFile(anchor.path) || anchor.extension.lowercase(Locale.US) in VIDEO_MEDIA_EXTENSIONS) {
        if (seedFiles.isNotEmpty()) {
            return@withContext seedFiles.map { it.toQuickSongItem() }
        }
        val anchorFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(anchor.path), context)
        val parent = anchorFile.parentFile
        val dirVideos = if (parent != null && parent.exists() && parent.isDirectory) {
            parent.listFiles()?.asSequence()
                ?.filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase(Locale.US) in VIDEO_MEDIA_EXTENSIONS }
                ?.sortedByDescending { it.lastModified() }
                ?.map { f ->
                    FileItem(
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = f.extension.lowercase(Locale.US),
                        category = StorageCategory.VIDEO
                    ).toQuickSongItem()
                }
                ?.toList()
                ?: emptyList()
        } else emptyList()
        return@withContext dirVideos.ifEmpty { listOf(anchor.toQuickSongItem()) }
    }

    val anchorFile = File(anchor.path)
    val parent = anchorFile.parentFile
    val audExts = StorageCategory.AUDIO.extensions
    val dirSongs = if (parent != null && parent.exists() && parent.isDirectory) {
        parent.listFiles()?.asSequence()
            ?.filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in audExts }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                FileItem(
                    path = f.absolutePath,
                    name = f.name,
                    isDirectory = false,
                    sizeBytes = f.length(),
                    lastModified = f.lastModified(),
                    extension = f.extension.lowercase(),
                    category = StorageCategory.AUDIO
                ).toQuickSongItem()
            }
            ?.toList()
            ?: emptyList()
    } else emptyList()

    if (dirSongs.size > 1) return@withContext dirSongs

    val mediaStoreSongs = scanDeviceAudio(context)
    if (mediaStoreSongs.any { it.path == anchor.path }) {
        return@withContext mediaStoreSongs
    }
    listOf(anchor.toQuickSongItem()) + mediaStoreSongs.filter { it.path != anchor.path }
}

/** 从 MediaStore 扫描全设备音频文件 */
suspend fun scanDeviceAudio(context: Context): List<GmySongItem> = withContext(Dispatchers.IO) {
    val songs = mutableListOf<GmySongItem>()
    val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    } else {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }

    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.SIZE
    )
    val selection = "${MediaStore.Audio.Media.DURATION} >= 3000"
    val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

    runCatching {
        context.contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            while (cursor.moveToNext()) {
                val path = cursor.getString(dataCol) ?: continue
                if (!File(path).exists()) continue
                val ext = File(path).extension.uppercase(Locale.US).ifBlank { "AUDIO" }
                songs.add(
                    GmySongItem(
                        id = cursor.getLong(idCol),
                        path = path,
                        title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: File(path).nameWithoutExtension,
                        artist = cursor.getString(artistCol).let { if (it.isNullOrBlank() || it == "<unknown>") "未知歌手" else it },
                        album = cursor.getString(albumCol).let { if (it.isNullOrBlank() || it == "<unknown>") "未知专辑" else it },
                        durationMs = cursor.getLong(durCol),
                        albumId = cursor.getLong(albumIdCol),
                        dateAdded = cursor.getLong(dateCol) * 1000L,
                        formatLabel = ext,
                        fileSizeBytes = cursor.getLong(sizeCol)
                    )
                )
            }
        }
    }
    songs
}

/** 仅当存在真实内嵌封面或 MediaStore 专辑封面时返回 Bitmap，否则返回 null（绝不假装有封面） */
fun loadAlbumArtBitmap(context: Context, albumId: Long): Bitmap? {
    if (albumId <= 0L) return null
    return runCatching {
        val artUri = ContentUris.withAppendedId(
            android.net.Uri.parse("content://media/external/audio/albumart"),
            albumId
        )
        context.contentResolver.openInputStream(artUri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()
}

fun loadEmbeddedArtBitmap(path: String): Bitmap? {
    return runCatching {
        val resolved = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(path)).absolutePath
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(resolved)
            val bytes = mmr.embeddedPicture
            if (bytes != null) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } else if (isVideoMediaFile(resolved)) {
                mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(-1L)
            } else {
                null
            }
        } finally {
            runCatching { mmr.release() }
        }
    }.getOrNull()
}

/**
 * 自动裁除封面四周透明边或纯黑/纯色信箱黑边（如 16:9 横屏视频封面被上下垫成正方形时），
 * 使封面主图可以 100% 饱满铺满专辑方框与胶片圆心！
 */
fun trimCoverLetterbox(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w < 32 || h < 32) return src
    return runCatching {
        val stepX = (w / 64).coerceAtLeast(1)
        val stepY = (h / 64).coerceAtLeast(1)

        fun isEmptyOrDarkBarPixel(px: Int): Boolean {
            val a = (px ushr 24) and 0xFF
            if (a < 28) return true
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            return r < 14 && g < 14 && b < 14
        }

        fun isRowBlank(y: Int): Boolean {
            var nonBlank = 0
            var samples = 0
            var x = 0
            while (x < w) {
                samples++
                if (!isEmptyOrDarkBarPixel(src.getPixel(x, y))) nonBlank++
                x += stepX
            }
            return nonBlank * 10 <= samples // <= 10% 内容视为空白黑边
        }

        fun isColBlank(x: Int, topY: Int, botY: Int): Boolean {
            var nonBlank = 0
            var samples = 0
            var y = topY
            while (y <= botY) {
                samples++
                if (!isEmptyOrDarkBarPixel(src.getPixel(x, y))) nonBlank++
                y += stepY
            }
            return nonBlank * 10 <= samples
        }

        var top = 0
        while (top < h / 3 && isRowBlank(top)) top++
        var bottom = h - 1
        while (bottom > (h * 2) / 3 && isRowBlank(bottom)) bottom--
        var left = 0
        while (left < w / 3 && isColBlank(left, top, bottom)) left++
        var right = w - 1
        while (right > (w * 2) / 3 && isColBlank(right, top, bottom)) right--

        val cropW = right - left + 1
        val cropH = bottom - top + 1
        if (cropW < w / 3 || cropH < h / 3 || (top == 0 && bottom == h - 1 && left == 0 && right == w - 1)) {
            src
        } else {
            Bitmap.createBitmap(src, left, top, cropW, cropH)
        }
    }.getOrDefault(src)
}

/**
 * 生成保留真实空间色彩分布的高斯/盒式模糊背景图：
 * 例如左蓝右红的封面，会自动渲染为左半边沉稳深蓝、右半边沉稳深红的自然柔和虚化底色（低饱和度、不过曝也不死黑）。
 */
fun createSpatialBlurredBackdrop(src: Bitmap): Bitmap {
    return runCatching {
        val smallW = 44
        val smallH = 44
        val tiny = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val pixels = IntArray(smallW * smallH)
        tiny.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
        val out = IntArray(smallW * smallH)
        var cur = pixels
        var dst = out
        // 纯平滑模糊（不在循环内叠乘压暗！）
        repeat(4) {
            for (y in 0 until smallH) {
                for (x in 0 until smallW) {
                    var rSum = 0; var gSum = 0; var bSum = 0; var cnt = 0
                    for (dy in -2..2) {
                        val ny = (y + dy).coerceIn(0, smallH - 1)
                        for (dx in -2..2) {
                            val nx = (x + dx).coerceIn(0, smallW - 1)
                            val c = cur[ny * smallW + nx]
                            rSum += (c ushr 16) and 0xFF
                            gSum += (c ushr 8) and 0xFF
                            bSum += c and 0xFF
                            cnt++
                        }
                    }
                    dst[y * smallW + x] = (0xFF shl 24) or
                        ((rSum / cnt) shl 16) or
                        ((gSum / cnt) shl 8) or
                        (bSum / cnt)
                }
            }
            val tmp = cur; cur = dst; dst = tmp
        }
        // 循环结束后统一做一次柔降饱和度 + 适度压暗（避免色彩过于刺眼，也保留清晰的蓝/红空间分布）
        for (i in cur.indices) {
            val c = cur[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val luma = (0.299f * r + 0.587f * g + 0.114f * b)
            // 降低 26% 饱和度使色调高级耐看，并适度压暗到 58% + 12 基础氛围灰底
            val mutedR = ((r * 0.74f + luma * 0.26f) * 0.58f + 12f).toInt().coerceIn(10, 175)
            val mutedG = ((g * 0.74f + luma * 0.26f) * 0.58f + 12f).toInt().coerceIn(10, 175)
            val mutedB = ((b * 0.74f + luma * 0.26f) * 0.58f + 12f).toInt().coerceIn(10, 175)
            cur[i] = (0xFF shl 24) or (mutedR shl 16) or (mutedG shl 8) or mutedB
        }
        val blurred = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
        blurred.setPixels(cur, 0, smallW, 0, 0, smallW, smallH)
        if (tiny !== src) tiny.recycle()
        Bitmap.createScaledBitmap(blurred, 256, 256, true).also { blurred.recycle() }
    }.getOrDefault(src)
}

data class MusicBackdropColors(
    val topColor: Color,
    val bottomColor: Color,
    val accentColor: Color
)

/** 使用 AndroidX Palette 从封面提取莫奈氛围色调，无封面时使用质感深古铜暖黑梯度 */
fun extractBackdropColors(bitmap: Bitmap?): MusicBackdropColors {
    if (bitmap == null) {
        return MusicBackdropColors(
            topColor = Color(0xFF3E2920),
            bottomColor = Color(0xFF140E0C),
            accentColor = Color(0xFFE08D55)
        )
    }
    return runCatching {
        val palette = Palette.from(bitmap).generate()
        val darkVibrant = palette.getDarkVibrantColor(0xFF3B241C.toInt())
        val darkMuted = palette.getDarkMutedColor(0xFF1B1412.toInt())
        val vibrant = palette.getVibrantColor(palette.getLightVibrantColor(0xFFF5B400.toInt()))
        MusicBackdropColors(
            topColor = Color(darkVibrant),
            bottomColor = Color(darkMuted).copy(alpha = 0.96f),
            accentColor = Color(vibrant)
        )
    }.getOrDefault(
        MusicBackdropColors(
            topColor = Color(0xFF3B241C),
            bottomColor = Color(0xFF16100E),
            accentColor = Color(0xFFF5B400)
        )
    )
}

/**
 * 纯本地个人收听统计中心（100% 离线，仅记录用户本机听歌数据，不涉及任何联网或全站排名）
 */
object GmyPlayStatsStore {
    private const val PREFS = "gmy_music_local_stats_v2"
    private const val KEY_FAVORITES = "favorite_paths"
    private const val KEY_RECENT_QUEUE = "recent_played_paths"

    fun getPlayCount(context: Context, path: String): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("count_${path.hashCode()}", 0)

    fun getLastPlayedMs(context: Context, path: String): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("last_${path.hashCode()}", 0L)

    fun getFirstPlayedMs(context: Context, path: String): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("first_${path.hashCode()}", 0L)

    fun recordPlay(context: Context, path: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keyHash = path.hashCode()
        val now = System.currentTimeMillis()
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val prevCount = prefs.getInt("count_$keyHash", 0)
        val firstMs = prefs.getLong("first_$keyHash", 0L).let { if (it <= 0L) now else it }
        val dayKey = "day_${keyHash}_$todayStr"
        val dayCount = prefs.getInt(dayKey, 0)

        val recent = prefs.getString(KEY_RECENT_QUEUE, "").orEmpty()
            .split("||")
            .filter { it.isNotBlank() && it != path }
            .toMutableList()
        recent.add(0, path)

        prefs.edit()
            .putInt("count_$keyHash", prevCount + 1)
            .putLong("first_$keyHash", firstMs)
            .putLong("last_$keyHash", now)
            .putInt(dayKey, dayCount + 1)
            .putString(KEY_RECENT_QUEUE, recent.take(40).joinToString("||"))
            .apply()
    }

    /** 返回最近 7 天本机收听次数趋势（MM-dd -> 播放次数） */
    fun getLast7DaysTrend(context: Context, path: String): List<Pair<String, Int>> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keyHash = path.hashCode()
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)
        val result = ArrayList<Pair<String, Int>>(7)
        repeat(7) {
            val date = cal.time
            val full = keyFmt.format(date)
            val label = labelFmt.format(date)
            val cnt = prefs.getInt("day_${keyHash}_$full", 0)
            result.add(label to cnt)
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    fun isFavorite(context: Context, path: String): Boolean {
        val set = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
        return path in set
    }

    fun toggleFavorite(context: Context, path: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = (prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()).toMutableSet()
        val nowFav = if (path in set) {
            set.remove(path)
            false
        } else {
            set.add(path)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, set).apply()
        return nowFav
    }

    fun getRecentPlayedPaths(context: Context): List<String> {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECENT_QUEUE, "")
            .orEmpty()
            .split("||")
            .filter { it.isNotBlank() && File(it).exists() }
    }
}

/**
 * 真实本地离线音效管理器：绑定 ExoPlayer AudioSessionId 控制 5 段均衡器与重低音增强
 */
object GmyAudioEffectsManager {
    private const val PREFS = "gmy_music_audio_fx"

    enum class EqPreset(val label: String, val bandLevelsMb: ShortArray) {
        ORIGINAL("原声", shortArrayOf(0, 0, 0, 0, 0)),
        BASS_BOOST("重低音", shortArrayOf(650, 450, 100, 0, 150)),
        VOCAL("人声清澈", shortArrayOf(-150, 100, 500, 450, 200)),
        POP("流行", shortArrayOf(-100, 250, 450, 200, -100)),
        ROCK("摇滚", shortArrayOf(500, 250, -100, 300, 550)),
        CLASSICAL("古典", shortArrayOf(400, 250, -150, 300, 450)),
        JAZZ("爵士", shortArrayOf(350, 150, -150, 250, 400))
    }

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var boundSessionId: Int = 0

    var currentPreset: EqPreset = EqPreset.ORIGINAL
        private set
    var bassStrength: Int = 0 // 0..1000
        private set

    fun initPrefs(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString("eq_preset", EqPreset.ORIGINAL.name) ?: EqPreset.ORIGINAL.name
        currentPreset = runCatching { EqPreset.valueOf(name) }.getOrDefault(EqPreset.ORIGINAL)
        bassStrength = prefs.getInt("bass_strength", 0).coerceIn(0, 1000)
    }

    fun attachAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == boundSessionId) return
        releaseEffects()
        boundSessionId = audioSessionId
        runCatching {
            val active = this@GmyAudioEffectsManager.currentPreset
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = active != EqPreset.ORIGINAL
            }
            applyPresetToEngine(active)
        }
        runCatching {
            bassBoost = BassBoost(0, audioSessionId).apply {
                enabled = bassStrength > 0
                if (strengthSupported) setStrength(bassStrength.toShort())
            }
        }
    }

    fun setPreset(context: Context, preset: EqPreset) {
        currentPreset = preset
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("eq_preset", preset.name).apply()
        applyPresetToEngine(preset)
    }

    fun setBassStrength(context: Context, strength: Int) {
        bassStrength = strength.coerceIn(0, 1000)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("bass_strength", bassStrength).apply()
        runCatching {
            bassBoost?.apply {
                enabled = bassStrength > 0
                if (strengthSupported) setStrength(bassStrength.toShort())
            }
        }
    }

    private fun applyPresetToEngine(preset: EqPreset) {
        runCatching {
            val eq = equalizer ?: return
            eq.enabled = preset != EqPreset.ORIGINAL
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minLv = range[0]
            val maxLv = range[1]
            for (b in 0 until bands) {
                val target = preset.bandLevelsMb.getOrElse(b) { 0 }.toInt()
                    .coerceIn(minLv.toInt(), maxLv.toInt()).toShort()
                eq.setBandLevel(b.toShort(), target)
            }
        }
    }

    fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        boundSessionId = 0
    }
}

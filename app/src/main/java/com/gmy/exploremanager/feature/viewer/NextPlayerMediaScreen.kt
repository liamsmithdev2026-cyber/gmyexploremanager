package com.gmy.exploremanager.feature.viewer

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Rational
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitFirstDown
import com.gmy.exploremanager.feature.music.ChapterProgressCapsule
import com.gmy.exploremanager.feature.music.GmyLyricMountStore
import com.gmy.exploremanager.feature.music.GmyLyricParser
import com.gmy.exploremanager.feature.music.GmyMediaLyricEmbedder
import com.gmy.exploremanager.feature.music.GmySlrcSettings
import com.gmy.exploremanager.feature.music.LyricLine
import com.gmy.exploremanager.feature.music.LyricMeta
import com.gmy.exploremanager.feature.music.PasteLyricDialog
import com.gmy.exploremanager.feature.music.SlrcChapterJumpEvaluator
import com.gmy.exploremanager.feature.music.SlrcChapterManagerBottomSheet
import com.gmy.exploremanager.feature.music.SlrcChapterPrefsStore
import com.gmy.exploremanager.feature.music.SlrcChapterUiConfig
import com.gmy.exploremanager.feature.music.SlrcDocument
import com.gmy.exploremanager.feature.music.SlrcPodcastTranscriptView
import com.gmy.exploremanager.feature.music.SlrcTranslationMode
import com.gmy.exploremanager.feature.music.buildProgressChapterCapsules
import com.gmy.exploremanager.feature.music.buildVisibleSegmentCopyText
import com.gmy.exploremanager.feature.music.computeDimmedSegmentIds
import com.gmy.exploremanager.feature.music.computeEffectiveIntervals
import com.gmy.exploremanager.feature.music.findActiveSegmentIndex
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.feature.music.GmyMusicController
import kotlin.math.hypot
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 1:1 复刻参考播放器 (1000001519 / 1526 / 1527 / 1528 / 1529 / 1530.jpg) 的全能内建视频播放器 (NextPlayerMediaScreen.kt)
 *
 * 核心修复与特性：
 * 1. 【退出必恢复竖屏】：无论在播放器内手动旋转到横屏还是系统感应横屏，点击返回或手势返回时立即强制恢复 `SCREEN_ORIENTATION_PORTRAIT`，绝不把文件管理器主界面卡在横屏！
 * 2. 【自适应可缩放纯净小窗模式 (1000001527.jpg) + 修复系统桌面画中画重叠 (1000001523.jpg)】：
 *    - 点击右下角小窗按钮进入应用内悬浮小窗模式：自动根据视频真实宽高比（如 9:16 竖屏或 16:9 横屏）自适应窗口比例；
 *    - 支持双指捏合缩放、右下角拖拽无级调整小窗大小，以及单指任意拖动小窗位置；
 *    - 小窗内支持拖动进度条、上一集/播放暂停/下一集、左上角展开全屏、右上角关闭；再次轻触小窗即可一键隐藏小窗上所有 UI 控件，只保留最纯粹的视频画面！
 *    - 当进入系统级桌面画中画 (PiP) 时自动隐藏全部全屏控件，彻底解决桌面小窗图标挤成一团的 Bug。
 * 3. 【1:1 复刻进度条与播放控制栏 (1000001519.jpg + 1000001526.jpg)】：
 *    - 纤薄渐变顶底栏（彻底告别厚重黑上下巴），单击视频中央立即隐藏全部 UI 进入纯享全屏；
 *    - 进度条：左侧当前时间 `00:01` + 蓝白细轨圆点进度条 + 右侧总时长 `00:06`；
 *    - 底栏按键：左下角【锁定模式】 | 中间五键【上一集 `|◀` · 回退10秒 `↺10` · 播放/暂停 `▶` · 前进15秒 `↻15` · 下一集 `▶|`】 | 右下角【小窗模式】。
 * 4. 【1:1 复刻顶栏与快捷行 (1000001526.jpg + 1000001529.jpg)】：
 *    - 第一行：`←` 返回 + 视频标题 + 右上角 `⋮` 三点菜单（已按要求移除硬解/软解按钮）；
 *    - 第二行（已按要求移除均衡器）：`1X` 倍速（点开弹出 `1000001529.jpg` 同款 `- [1.00x ✎] +` 与 `0.25x~4.0x` 节点滑杆面板） | `截图` | `后台听音频`（纯音频模式） | `旋转`（横竖屏切换）。
 * 5. 【右上角三点菜单 (1000001530.jpg + 1000001528.jpg)】：
 *    - 严格只保留并真实实现用户指定的 7 项核心功能：`音轨`、`字幕`、`播放列表`（带 `3840P`/`1080P` 分辨率角标与动态音柱，对标 `1000001528.jpg`）、`长宽比`、`播放设置`、`信息`、`分享`。
 * 6. 【全套手势交互】：
 *    - 左侧双击后退 10 秒，右侧双击前进 15 秒；
 *    - 持续长按开启 3.0x 倍速快进，松手自动恢复原倍速；
 *    - 左侧上下滑动调节屏幕亮度，右侧上下滑动调节媒体音量，横竖屏全面自适应。
 */

private enum class VideoAspectOption(val label: String, val resizeMode: Int, val fixedRatio: Float? = null) {
    FIT("适应屏幕 (默认)", AspectRatioFrameLayout.RESIZE_MODE_FIT, null),
    FILL_STRETCH("拉伸铺满", AspectRatioFrameLayout.RESIZE_MODE_FILL, null),
    CENTER_CROP("居中裁剪", AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null),
    RATIO_16_9("16 : 9", AspectRatioFrameLayout.RESIZE_MODE_FIT, 16f / 9f),
    RATIO_4_3("4 : 3", AspectRatioFrameLayout.RESIZE_MODE_FIT, 4f / 3f),
    ORIGINAL_100("100% 原始比例", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH, null)
}

private enum class RepeatPlayMode(val label: String) {
    AUTO_NEXT("播完自动下一集"),
    LOOP_ONE("单集循环播放"),
    PAUSE_AT_END("播完自动暂停")
}

private data class AudioTrackChoice(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

private data class SubtitleTrackChoice(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

private data class DetailedMediaInfo(
    val fileName: String,
    val filePath: String,
    val fileSizeStr: String,
    val durationStr: String,
    val resolutionStr: String,
    val resolutionBadge: String,
    val videoCodec: String,
    val frameRateStr: String,
    val bitrateStr: String,
    val audioInfoStr: String
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun NextPlayerMediaScreen(
    fileItem: FileItem,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit,
    initialPositionMs: Long = 0L,
    initialPlaybackSpeed: Float = 1.0f,
    onSwitchToMusicMode: ((FileItem, List<FileItem>, Long, Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val playerPrefs = remember { context.getSharedPreferences("gmy_nextplayer_prefs", Context.MODE_PRIVATE) }

    // 播放设置持久化项
    var rewindSeconds by remember { mutableIntStateOf(playerPrefs.getInt("rewind_sec", 10)) }
    var forwardSeconds by remember { mutableIntStateOf(playerPrefs.getInt("forward_sec", 15)) }
    var longPressSpeed by remember { mutableFloatStateOf(playerPrefs.getFloat("long_press_speed", 3.0f)) }
    var rememberPositionEnabled by remember { mutableStateOf(playerPrefs.getBoolean("remember_pos", true)) }
    var repeatPlayMode by remember {
        val saved = playerPrefs.getString("repeat_mode", RepeatPlayMode.AUTO_NEXT.name) ?: RepeatPlayMode.AUTO_NEXT.name
        mutableStateOf(runCatching { RepeatPlayMode.valueOf(saved) }.getOrDefault(RepeatPlayMode.AUTO_NEXT))
    }

    val videoExts = remember { StorageCategory.VIDEO.extensions }
    val playlist = remember(fileItem.path) {
        val current = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(fileItem.path))
        val siblings = current.parentFile?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in videoExts }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                FileItem(
                    path = f.absolutePath,
                    name = NioPrivilegeArchiveProvider.cleanDisplayPath(f.name),
                    isDirectory = false,
                    sizeBytes = f.length(),
                    lastModified = f.lastModified(),
                    extension = f.extension.lowercase(),
                    category = StorageCategory.VIDEO
                )
            }.orEmpty()
        if (siblings.isNotEmpty()) siblings else listOf(fileItem)
    }

    var currentIndex by remember(fileItem.path) {
        val cleanTarget = NioPrivilegeArchiveProvider.cleanDisplayPath(fileItem.path)
        mutableIntStateOf(
            playlist.indexOfFirst { NioPrivilegeArchiveProvider.cleanDisplayPath(it.path) == cleanTarget }.coerceAtLeast(0)
        )
    }
    val activeItem = playlist.getOrNull(currentIndex) ?: fileItem

    var playbackSpeed by remember(fileItem.path, initialPlaybackSpeed) { mutableFloatStateOf(initialPlaybackSpeed) }
    var isLongPressActive by remember { mutableStateOf(false) }
    var aspectOption by remember { mutableStateOf(VideoAspectOption.FIT) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var backgroundAudioOnly by remember { mutableStateOf(false) }

    // 小窗模式状态（对标 PDF 44dp 猛推收起 + MP3 应用内圆形悬浮球后台听音）
    var isMiniWindowMode by remember { mutableStateOf(false) }
    var isMiniBubbleCollapsed by remember { mutableStateOf(false) }
    var miniBubbleDockLeft by remember { mutableStateOf(false) }
    var miniBubbleYFrac by remember { mutableFloatStateOf(0.56f) }
    var showMiniBubbleMenu by remember { mutableStateOf(false) }
    var showMiniWindowUi by remember { mutableStateOf(true) }
    var miniWindowWidthDp by remember { mutableFloatStateOf(210f) }
    var miniWindowOffsetX by remember { mutableFloatStateOf(0f) }
    var miniWindowOffsetY by remember { mutableFloatStateOf(0f) }
    var isMiniOffsetInitialized by remember { mutableStateOf(false) }
    var isInSystemPip by remember { mutableStateOf(false) }

    // 弹窗与抽屉状态
    var showSpeedSheet by remember { mutableStateOf(false) }
    var isMuteLocked by remember(fileItem.path) { mutableStateOf(GmyTextEditorSessionManager.isVideoMuteLocked) }
    var handingOffToDesktopOverlay by remember { mutableStateOf(false) }
    var showCustomSpeedDialog by remember { mutableStateOf(false) }
    var customSpeedInput by remember { mutableStateOf("1.00") }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAspectRatioDialog by remember { mutableStateOf(false) }
    var showPlaybackSettingsDialog by remember { mutableStateOf(false) }
    var showMediaInfoDialog by remember { mutableStateOf(false) }
    GmySlrcSettings.init(context)
    var showSuperLrcPanel by remember { mutableStateOf(false) }
    var showVideoPasteLrcDialog by remember { mutableStateOf(false) }
    var videoSlrcDocument by remember { mutableStateOf<SlrcDocument?>(null) }
    var videoSlrcTrMode by remember { mutableStateOf(GmySlrcSettings.translationMode) }
    var videoPeekExpandedIds by remember(activeItem.path) { mutableStateOf<Set<Int>>(emptySet()) }
    var videoAbStartMs by remember(activeItem.path) { mutableStateOf<Long?>(null) }
    var videoAbEndMs by remember(activeItem.path) { mutableStateOf<Long?>(null) }
    var abRecord by remember(activeItem.path) {
        mutableStateOf(VideoListeningAbStore.load(context, activeItem.path))
    }
    var showAbListeningSheet by remember { mutableStateOf(false) }
    var showAbLiveMarkerBar by remember { mutableStateOf(false) }
    var pendingAbMarkerStartMs by remember(activeItem.path) { mutableStateOf<Long?>(null) }
    fun updateAbRecord(next: VideoAbMemoryRecord) {
        abRecord = next
        VideoListeningAbStore.save(context, activeItem.path, next)
        ActiveVideoAbPlaybackBridge.syncFromRecord(activeItem.path, next)
    }
    LaunchedEffect(activeItem.path, abRecord) {
        ActiveVideoAbPlaybackBridge.syncFromRecord(activeItem.path, abRecord)
    }
    var videoLyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var videoLyricMeta by remember { mutableStateOf(LyricMeta()) }
    var videoLyricFlashIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var videoLyricFlashNonce by remember { mutableIntStateOf(0) }

    // 播放实时状态
    var isPlaying by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(1L) }
    var videoWidth by remember { mutableIntStateOf(1080) }
    var videoHeight by remember { mutableIntStateOf(1920) }
    var isAudioMuted by remember { mutableStateOf(false) }
    var isAudioOnlyMode by remember { mutableStateOf(false) }
    var subtitlesEnabled by remember { mutableStateOf(true) }

    var showVideoChapterManagerSheet by remember { mutableStateOf(false) }
    val videoChapterJumpEvaluator = remember { SlrcChapterJumpEvaluator() }
    var videoChapterConfig by remember(activeItem.path, videoSlrcDocument?.chapters?.size) {
        val chapters = videoSlrcDocument?.chapters.orEmpty()
        val keyDur = (videoSlrcDocument?.meta?.durationMs ?: 0L).takeIf { it > 0L } ?: 0L
        mutableStateOf(
            if (chapters.isNotEmpty()) {
                SlrcChapterPrefsStore.load(context, activeItem.path, keyDur, chapters)
            } else {
                SlrcChapterUiConfig(isChapterLoopEnabled = false)
            }
        )
    }
    val videoEffectiveChapterIntervals = remember(videoSlrcDocument, videoChapterConfig) {
        val chapters = videoSlrcDocument?.chapters.orEmpty()
        if (chapters.isEmpty() || !videoChapterConfig.isChapterLoopEnabled) emptyList()
        else computeEffectiveIntervals(chapters, videoChapterConfig.selectedChapterIds, videoChapterConfig.preRollOffsetMs)
    }
    val videoDimmedSegmentIds = remember(videoSlrcDocument, videoChapterConfig) {
        computeDimmedSegmentIds(videoSlrcDocument, videoChapterConfig)
    }
    fun updateVideoChapterConfig(next: SlrcChapterUiConfig) {
        videoChapterConfig = next
        videoChapterJumpEvaluator.reset()
        val chapters = videoSlrcDocument?.chapters.orEmpty()
        if (chapters.isNotEmpty()) {
            val keyDur = (videoSlrcDocument?.meta?.durationMs ?: 0L).takeIf { it > 0L } ?: totalDurationMs
            SlrcChapterPrefsStore.save(context, activeItem.path, keyDur, next)
        }
    }

    var hudOverlayText by remember { mutableStateOf<String?>(null) }
    var brightnessLevel by remember {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (cur in 0.01f..1.0f) cur else 0.65f)
    }
    var volumeFraction by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat())
    }
    var containerSize by remember { mutableStateOf(IntSize(1080, 1920)) }

    // 扫描同目录下所有外挂字幕文件 (.srt / .ass / .ssa / .vtt)
    val externalSubtitleFiles = remember(activeItem.path) {
        val videoFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(activeItem.path))
        val parent = videoFile.parentFile
        val stem = videoFile.nameWithoutExtension
        val subExts = setOf("srt", "ass", "ssa", "vtt")
        parent?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in subExts }
            ?.sortedByDescending { it.nameWithoutExtension.startsWith(stem, ignoreCase = true) }
            .orEmpty()
    }
    var selectedExternalSubPath by remember(activeItem.path) {
        val stem = File(activeItem.path).nameWithoutExtension
        val matched = externalSubtitleFiles.firstOrNull { it.nameWithoutExtension.equals(stem, ignoreCase = true) }
        mutableStateOf(matched?.absolutePath)
    }

    // 统一退出并强制恢复竖屏函数（彻底解决横屏返回后把主界面变成横屏的 Bug）
    fun exitPlayerAndRestorePortrait() {
        GmyTextEditorSessionManager.isVideoSessionActive = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            win.attributes = lp
        }
        onBack()
    }

    BackHandler {
        when {
            showVideoPasteLrcDialog -> showVideoPasteLrcDialog = false
            showVideoChapterManagerSheet -> showVideoChapterManagerSheet = false
            showAbListeningSheet -> showAbListeningSheet = false
            showAbLiveMarkerBar -> showAbLiveMarkerBar = false
            showSuperLrcPanel -> showSuperLrcPanel = false
            showSpeedSheet -> showSpeedSheet = false
            showMoreSheet -> showMoreSheet = false
            showPlaylistSheet -> showPlaylistSheet = false
            showAudioTrackDialog -> showAudioTrackDialog = false
            showSubtitleDialog -> showSubtitleDialog = false
            showAspectRatioDialog -> showAspectRatioDialog = false
            showPlaybackSettingsDialog -> showPlaybackSettingsDialog = false
            showMediaInfoDialog -> showMediaInfoDialog = false
            isMiniBubbleCollapsed -> isMiniBubbleCollapsed = false
            isMiniWindowMode -> isMiniWindowMode = false
            isLandscape -> {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            else -> {
                exitPlayerAndRestorePortrait()
            }
        }
    }

    // 进入全屏播放器时先关闭已存在的桌面悬浮小窗及音乐后台播放，避免双声音叠加
    LaunchedEffect(Unit) {
        GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
        GmyMusicController.controller?.pause()
        GmyMusicController.isMiniBarVisible = false
    }

    // 实时同步当前视频状态：无论播放中或暂停中，均标记视频会话活跃（任何状态都可切入小窗模式）
    LaunchedEffect(activeItem, currentIndex, isPlaying, isAudioOnlyMode, currentPositionMs, totalDurationMs, videoWidth, videoHeight, isMuteLocked) {
        GmyTextEditorSessionManager.isVideoSessionActive = true
        GmyTextEditorSessionManager.isVideoActivelyPlaying = isPlaying
        GmyTextEditorSessionManager.isVideoMuteLocked = isMuteLocked
        GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = isAudioOnlyMode
        GmyTextEditorSessionManager.activeVideoFileItem = activeItem
        GmyTextEditorSessionManager.activeVideoPlaylist = playlist
        GmyTextEditorSessionManager.activeVideoIndex = currentIndex
        GmyTextEditorSessionManager.activeVideoPositionMs = currentPositionMs
        GmyTextEditorSessionManager.activeVideoDurationMs = totalDurationMs.coerceAtLeast(0L)
        val w = videoWidth.coerceIn(100, 3840)
        val h = videoHeight.coerceIn(100, 3840)
        val ratio = Rational(w, h).let { r -> if (r.toFloat() in 0.42f..2.38f) r else Rational(16, 9) }
        GmyTextEditorSessionManager.activeVideoAspectRatio = ratio
        // 开启纯音频后台听音时，同步启动通知栏媒体控制器（支持通知栏切歌与暂停，绝不弹视频小窗）
        if (isAudioOnlyMode) {
            GmyDesktopFloatingService.startOverlayService(context, GmyDesktopFloatingService.ACTION_START_AUDIO_NOTIFICATION)
        }
    }

    // 沉浸式全屏与横屏状态栏/导航栏管理：彻底消除横屏四周白色上下巴与侧边白条！
    DisposableEffect(activity, isLandscape, isMiniWindowMode) {
        val win = activity?.window
        if (win != null) {
            win.setBackgroundDrawable(ColorDrawable(AndroidColor.BLACK))
            @Suppress("DEPRECATION")
            win.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            win.navigationBarColor = AndroidColor.TRANSPARENT
            val controller = WindowInsetsControllerCompat(win, win.decorView)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lp = win.attributes
                lp.layoutInDisplayCutoutMode = if (isLandscape && !isMiniWindowMode) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
                win.attributes = lp
            }
            if (isLandscape && !isMiniWindowMode) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (win != null) {
                WindowInsetsControllerCompat(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 组件销毁时兜底强制恢复竖屏并清理回调
    DisposableEffect(Unit) {
        onDispose {
            GmyTextEditorSessionManager.isVideoSessionActive = false
            GmyTextEditorSessionManager.isVideoActivelyPlaying = false
            GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
            if (!handingOffToDesktopOverlay && !GmyDesktopFloatingWindowController.isShowingOverlay) {
                GmyTextEditorSessionManager.isVideoMuteLocked = false
            }
            GmyTextEditorSessionManager.onPauseInAppVideoPlayer = null
            GmyTextEditorSessionManager.onInAppMediaAction = null
            GmyTextEditorSessionManager.onInAppMediaSeekTo = null
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    val exoPlayer = remember(activeItem.path, selectedExternalSubPath) {
        val actualVideoFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(activeItem.path))
        ExoPlayer.Builder(context).build().apply {
            val mediaUri = Uri.fromFile(actualVideoFile)
            val builder = MediaItem.Builder().setUri(mediaUri)
            val subPath = selectedExternalSubPath
            if (subPath != null && File(subPath).exists()) {
                val subFile = File(subPath)
                val subMime = when (subFile.extension.lowercase()) {
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    "vtt" -> MimeTypes.TEXT_VTT
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                    .setMimeType(subMime)
                    .setLanguage("zh")
                    .setLabel(subFile.name)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                builder.setSubtitleConfigurations(listOf(subConfig))
            }
            setMediaItem(builder.build())
            prepare()
            if (initialPositionMs > 0L && NioPrivilegeArchiveProvider.cleanDisplayPath(activeItem.path) == NioPrivilegeArchiveProvider.cleanDisplayPath(fileItem.path)) {
                seekTo(initialPositionMs)
            } else if (rememberPositionEnabled) {
                val savedPos = playerPrefs.getLong("pos_${activeItem.path.hashCode()}", 0L)
                if (savedPos > 1500L) {
                    seekTo(savedPos)
                }
            }
            volume = if (isMuteLocked) 0f else 1f
            setPlaybackSpeed(playbackSpeed)
            playWhenReady = true
        }
    }

    // 强制静音锁：无论如何调节系统音量、实体按键或手势音量，只要未手动关闭静音模式，播放器始终保持 volume = 0f！
    LaunchedEffect(exoPlayer, isMuteLocked) {
        exoPlayer.volume = if (isMuteLocked) 0f else 1f
    }
    DisposableEffect(context, exoPlayer, isMuteLocked) {
        val volObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (isMuteLocked) {
                    runCatching { exoPlayer.volume = 0f }
                }
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volObserver)
        }
        onDispose {
            runCatching { context.contentResolver.unregisterContentObserver(volObserver) }
        }
    }

    // 监听来自桌面悬浮窗/轮盘「全屏」的恢复请求，立即退出小窗模式并同步进度继续全屏观看
    LaunchedEffect(GmyTextEditorSessionManager.restoreViewerNonce) {
        if (GmyTextEditorSessionManager.restoreViewerNonce > 0) {
            isMiniWindowMode = false
            isMiniBubbleCollapsed = false
            isAudioOnlyMode = false
            backgroundAudioOnly = false
            isScreenLocked = false
            showControls = true
            val resumeMs = GmyTextEditorSessionManager.activeVideoPositionMs
            if (resumeMs > 0L) {
                runCatching { exoPlayer.seekTo(resumeMs) }
                currentPositionMs = resumeMs
            }
            if (GmyTextEditorSessionManager.isVideoActivelyPlaying) {
                runCatching { exoPlayer.play() }
            }
        }
    }

    // 监听播放进度与系统 PiP 状态
    LaunchedEffect(exoPlayer, activeItem.path, isMuteLocked) {
        while (true) {
            if (isMuteLocked && exoPlayer.volume != 0f) {
                exoPlayer.volume = 0f
            }
            isPlaying = exoPlayer.isPlaying
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            totalDurationMs = exoPlayer.duration.coerceAtLeast(1L)
            if (rememberPositionEnabled && currentPositionMs > 1000L && totalDurationMs > 3000L) {
                if (currentPositionMs < totalDurationMs - 1500L) {
                    playerPrefs.edit().putLong("pos_${activeItem.path.hashCode()}", currentPositionMs).apply()
                } else {
                    playerPrefs.edit().remove("pos_${activeItem.path.hashCode()}").apply()
                }
            }
            val pipNow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true
            if (pipNow != isInSystemPip) {
                isInSystemPip = pipNow
                if (pipNow) {
                    showControls = false
                }
            }
            val isManualAbRunning = (ActiveVideoAbPlaybackBridge.videoPath == activeItem.path &&
                ActiveVideoAbPlaybackBridge.activeSegments.isNotEmpty()) ||
                (videoAbStartMs != null && videoAbEndMs != null && videoAbEndMs!! > videoAbStartMs!! + 300L)
            if (ActiveVideoAbPlaybackBridge.videoPath == activeItem.path &&
                ActiveVideoAbPlaybackBridge.activeSegments.isNotEmpty()
            ) {
                val jumpMs = ActiveVideoAbPlaybackBridge.evaluateNextJumpMs(currentPositionMs, isPlaying)
                if (jumpMs != null) {
                    if (jumpMs < 0L) {
                        exoPlayer.pause()
                    } else {
                        exoPlayer.seekTo(jumpMs)
                        currentPositionMs = jumpMs
                    }
                }
            } else if (videoAbStartMs != null && videoAbEndMs != null &&
                videoAbEndMs!! > videoAbStartMs!! + 300L && currentPositionMs >= videoAbEndMs!! && isPlaying
            ) {
                val abA = videoAbStartMs!!
                exoPlayer.seekTo(abA)
                currentPositionMs = abA
            } else if (videoChapterConfig.isChapterLoopEnabled && videoEffectiveChapterIntervals.isNotEmpty() && isPlaying) {
                val jumpMs = videoChapterJumpEvaluator.evaluateJumpMs(
                    currentPosMs = currentPositionMs,
                    isPlaying = true,
                    isManualAbActive = isManualAbRunning,
                    intervals = videoEffectiveChapterIntervals
                )
                if (jumpMs != null) {
                    exoPlayer.seekTo(jumpMs)
                    currentPositionMs = jumpMs
                }
            }
            val fastPoll = (videoChapterConfig.isChapterLoopEnabled && videoEffectiveChapterIntervals.isNotEmpty() && isPlaying) ||
                (showSuperLrcPanel && isPlaying)
            delay(if (fastPoll) 50L else 180L)
        }
    }

    // 后台自动按 SLRC v1.0 (MP4 ----:com.slrc:data / sidecar .slrc.json) -> 增强/普通 .lrc 优先级静默加载
    LaunchedEffect(activeItem.path) {
        val loaded = withContext(Dispatchers.IO) {
            GmyLyricParser.loadUnifiedTranscript(context, activeItem.path, File(activeItem.path).nameWithoutExtension)
        }
        videoSlrcDocument = loaded.first
        videoLyrics = loaded.second
        videoLyricMeta = loaded.third
    }

    // 临时手势 HUD 自动消失
    LaunchedEffect(hudOverlayText, isLongPressActive) {
        if (hudOverlayText != null && !isLongPressActive) {
            delay(1200)
            hudOverlayText = null
        }
    }

    LaunchedEffect(exoPlayer, repeatPlayMode) {
        runCatching {
            exoPlayer.repeatMode = if (repeatPlayMode == RepeatPlayMode.LOOP_ONE) {
                Player.REPEAT_MODE_ONE
            } else {
                Player.REPEAT_MODE_OFF
            }
        }
    }

    // 注册应用内播放器暂停与通知栏控制回调，并监听退后台生命周期：非纯音频模式下退后台立即暂停应用内 ExoPlayer，彻底消灭漏音！
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(exoPlayer, lifecycleOwner, isAudioOnlyMode, currentIndex, playlist) {
        GmyTextEditorSessionManager.onPauseInAppVideoPlayer = {
            runCatching { exoPlayer.pause() }
        }
        GmyTextEditorSessionManager.onInAppMediaSeekTo = { posMs ->
            runCatching {
                exoPlayer.seekTo(posMs.coerceAtLeast(0L))
                currentPositionMs = posMs.coerceAtLeast(0L)
            }
        }
        GmyTextEditorSessionManager.onInAppMediaAction = { action ->
            when (action) {
                GmyDesktopFloatingService.ACTION_MEDIA_PREV -> {
                    if (currentIndex > 0) currentIndex--
                }
                GmyDesktopFloatingService.ACTION_MEDIA_NEXT -> {
                    if (currentIndex < playlist.lastIndex) currentIndex++
                }
                GmyDesktopFloatingService.ACTION_MEDIA_PLAY_PAUSE -> {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                }
            }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (!isAudioOnlyMode && !isMiniBubbleCollapsed && !GmyTextEditorSessionManager.isAudioOnlyBackgroundMode) {
                    runCatching { exoPlayer.pause() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && repeatPlayMode == RepeatPlayMode.AUTO_NEXT) {
                    if (currentIndex < playlist.lastIndex) {
                        currentIndex++
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 异步提取视频真实分辨率与编码元数据（供播放列表 `3840P` 角标与「信息」弹窗使用）
    var detailedMediaInfo by remember(activeItem.path, videoWidth, videoHeight, totalDurationMs) {
        mutableStateOf<DetailedMediaInfo?>(null)
    }
    LaunchedEffect(activeItem.path, videoWidth, videoHeight, totalDurationMs) {
        // 核心修复：ExoPlayer 所有属性（videoFormat / audioFormat）必须在 Main 主线程读取，
        // 严禁在 Dispatchers.IO 后台线程访问 exoPlayer，否则 Media3 会直接抛出
        // IllegalStateException: Player is accessed on the wrong thread 导致点开视频瞬间闪退！
        val vCodecMain = runCatching { exoPlayer.videoFormat?.sampleMimeType }.getOrNull() ?: "H.264 / AVC"
        val fpsMain = runCatching { exoPlayer.videoFormat?.frameRate ?: 0f }.getOrDefault(0f)
        val aInfoMain = runCatching {
            exoPlayer.audioFormat?.let { af ->
                buildString {
                    append(af.sampleMimeType ?: "AAC")
                    if (af.channelCount > 0) append(" · ${af.channelCount}声道")
                    if (af.sampleRate > 0) append(" · ${af.sampleRate}Hz")
                }
            }
        }.getOrNull() ?: "立体声"

        withContext(Dispatchers.IO) {
            detailedMediaInfo = extractDetailedMediaInfo(
                item = activeItem,
                fallbackW = videoWidth,
                fallbackH = videoHeight,
                fallbackDurMs = totalDurationMs,
                vCodecFromPlayer = vCodecMain,
                fpsFromPlayer = fpsMain,
                aInfoFromPlayer = aInfoMain
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { sz ->
                containerSize = sz
                if (!isMiniOffsetInitialized && sz.width > 100 && sz.height > 100) {
                    miniWindowOffsetX = (sz.width * 0.36f)
                    miniWindowOffsetY = (sz.height * 0.28f)
                    isMiniOffsetInitialized = true
                }
            }
    ) {
        if (isMiniWindowMode && !isInSystemPip) {
            // =========================================================================
            // 应用内可自由调整大小、44dp猛推贴边缩球、中央⏸/▶按钮与 MP3 同款悬浮球后台听音模式
            // =========================================================================
            val haptic = LocalHapticFeedback.current
            val isPortraitVideo = videoHeight > videoWidth
            val videoAspect = (videoWidth.toFloat() / videoHeight.toFloat().coerceAtLeast(1f)).coerceIn(0.45f, 2.35f)
            val maxMiniW = with(density) { (containerSize.width * 0.90f).toDp().value }.coerceAtLeast(220f)
            val minMiniW = if (isPortraitVideo) 150f else 210f
            val clampedW = miniWindowWidthDp.coerceIn(minMiniW, maxMiniW)
            val computedH = (clampedW / videoAspect).coerceIn(120f, with(density) { (containerSize.height * 0.82f).toDp().value })
            val miniWidthPx = with(density) { clampedW.dp.toPx() }
            val miniHeightPx = with(density) { computedH.dp.toPx() }
            val pushTriggerPx = with(density) { 44.dp.toPx() }
            var miniPushCollapseSide by remember { mutableIntStateOf(0) }
            var rawMiniPushOvershoot by remember { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0A0E))
            ) {
                if (isMiniBubbleCollapsed) {
                    // 【后台听音频背景状态卡片 + 1:1 MP3 同款边缘圆形悬浮球】
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = GmyColors.AmberGold,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = activeItem.name,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "后台纯音频播放中 · 点侧边悬浮球暂停/播放，长按可恢复小窗",
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                    // 统一「小小模式」圆形悬浮球 + 5秒变小小线 + 无隙半透明轮滑盘
                    GmyInAppLittleBall(
                        kind = LittleBallMediaKind.VIDEO,
                        fileExt = "mp4",
                        screenWidthPx = containerSize.width.toFloat(),
                        screenHeightPx = containerSize.height.toFloat(),
                        dockLeft = miniBubbleDockLeft,
                        yFraction = miniBubbleYFrac,
                        sideActionLabel = "恢复\n小窗",
                        isPlaying = isPlaying,
                        onDockChanged = { left, frac ->
                            miniBubbleDockLeft = left
                            miniBubbleYFrac = frac
                        },
                        onTapBall = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        onCloseAction = {
                            isMiniBubbleCollapsed = false
                            GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                            exitPlayerAndRestorePortrait()
                        },
                        onRestoreSideAction = {
                            isMiniBubbleCollapsed = false
                            GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                        },
                        onFullscreenAction = {
                            isMiniBubbleCollapsed = false
                            isMiniWindowMode = false
                            GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                        }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "小窗播放中 · 猛推左右边缘可切为悬浮球后台听音",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp
                        )
                        Text(
                            text = "轻靠边不缩小 · 轻触小窗中央可暂停/播放或隐藏界面",
                            color = Color.White.copy(alpha = 0.48f),
                            fontSize = 11.sp
                        )
                    }

                    // 悬浮小窗主体（支持图片 2 圆角小窗 + 猛推边缘收起为图片 1「只露出一截视频 + 播/停按钮」形态）
                    var isMiniEdgeTucked by remember { mutableStateOf(false) }
                    var miniEdgeDockLeft by remember { mutableStateOf(false) }
                    val maxX = (containerSize.width - miniWidthPx).coerceAtLeast(0f)
                    val maxY = (containerSize.height - miniHeightPx).coerceAtLeast(0f)
                    val peekDp = 42f
                    val activeMiniShape = when {
                        !isMiniEdgeTucked -> RoundedCornerShape(18.dp)
                        miniEdgeDockLeft -> RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
                        else -> RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)
                    }
                    Box(
                        modifier = Modifier
                            .offset {
                                val xPx = when {
                                    !isMiniEdgeTucked -> miniWindowOffsetX.roundToInt().coerceIn(0, maxX.roundToInt())
                                    miniEdgeDockLeft -> 0
                                    else -> (containerSize.width - with(density) { peekDp.dp.toPx() }).roundToInt().coerceAtLeast(0)
                                }
                                IntOffset(
                                    x = xPx,
                                    y = miniWindowOffsetY.roundToInt().coerceIn(0, maxY.roundToInt())
                                )
                            }
                            .size(width = if (isMiniEdgeTucked) peekDp.dp else clampedW.dp, height = computedH.dp)
                            .clip(activeMiniShape)
                            .background(Color.Black)
                            .border(
                                width = if (miniPushCollapseSide != 0) 2.dp else 0.dp,
                                color = if (miniPushCollapseSide != 0) GmyColors.AmberGold else Color.Transparent,
                                shape = activeMiniShape
                            )
                            .pointerInput(isMiniEdgeTucked) {
                                detectTapGestures(
                                    onTap = {
                                        if (isMiniEdgeTucked) {
                                            isMiniEdgeTucked = false
                                        } else {
                                            showMiniWindowUi = !showMiniWindowUi
                                        }
                                    },
                                    onDoubleTap = {
                                        if (isMiniEdgeTucked) {
                                            isMiniEdgeTucked = false
                                        } else {
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        }
                                    }
                                )
                            }
                            .pointerInput(containerSize, minMiniW, maxMiniW, maxX, maxY, isMiniEdgeTucked, miniEdgeDockLeft) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    if (isMiniEdgeTucked) {
                                        miniWindowOffsetY = (miniWindowOffsetY + pan.y).coerceIn(0f, maxY)
                                        val pulledIn = if (miniEdgeDockLeft) pan.x > 14f else pan.x < -14f
                                        if (pulledIn) {
                                            isMiniEdgeTucked = false
                                            miniWindowOffsetX = if (miniEdgeDockLeft) 16f else (maxX - 16f).coerceAtLeast(0f)
                                        }
                                        return@detectTransformGestures
                                    }
                                    if (abs(zoom - 1f) > 0.005f) {
                                        miniWindowWidthDp = (miniWindowWidthDp * zoom).coerceIn(minMiniW, maxMiniW)
                                    }
                                    val candidateX = miniWindowOffsetX + pan.x
                                    miniWindowOffsetX = candidateX.coerceIn(0f, maxX)
                                    miniWindowOffsetY = (miniWindowOffsetY + pan.y).coerceIn(0f, maxY)

                                    // 轻靠边保持原样；只有持续猛推超过 44dp 才准备收起为图片 1「只露出一截视频」形态
                                    if (candidateX <= 0f && pan.x < 0f) {
                                        rawMiniPushOvershoot = (rawMiniPushOvershoot - pan.x).coerceAtLeast(0f)
                                    } else if (candidateX >= maxX && pan.x > 0f) {
                                        rawMiniPushOvershoot = (rawMiniPushOvershoot + pan.x).coerceAtLeast(0f)
                                    } else if (candidateX in 4f..(maxX - 4f)) {
                                        rawMiniPushOvershoot = 0f
                                    }
                                    val newSide = when {
                                        candidateX <= 0f && rawMiniPushOvershoot >= pushTriggerPx -> -1
                                        candidateX >= maxX && rawMiniPushOvershoot >= pushTriggerPx -> 1
                                        else -> 0
                                    }
                                    if (newSide != miniPushCollapseSide) {
                                        miniPushCollapseSide = newSide
                                        if (newSide != 0) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    }
                                }
                            }
                            .pointerInput(containerSize) {
                                awaitEachGesture {
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Final)
                                        if (ev.changes.all { !it.pressed }) {
                                            val side = miniPushCollapseSide
                                            rawMiniPushOvershoot = 0f
                                            miniPushCollapseSide = 0
                                            if (side != 0) {
                                                miniEdgeDockLeft = side < 0
                                                isMiniEdgeTucked = true
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { ctx ->
                                    createRoundedTexturePlayerView(ctx).apply {
                                        useController = false
                                        layoutParams = FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    }
                                },
                                update = { pv ->
                                    pv.player = exoPlayer
                                    pv.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                },
                                modifier = Modifier
                                    .requiredWidth(clampedW.dp)
                                    .requiredHeight(computedH.dp)
                                    .align(if (isMiniEdgeTucked && miniEdgeDockLeft) Alignment.CenterEnd else Alignment.CenterStart)
                            )
                        }

                        if (miniPushCollapseSide != 0 && !isMiniEdgeTucked) {
                            Surface(
                                color = GmyColors.AmberGold,
                                shape = RoundedCornerShape(999.dp),
                                shadowElevation = 6.dp,
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Text(
                                    text = if (miniPushCollapseSide < 0) "◀ 松手贴边收起" else "松手贴边收起 ▶",
                                    color = Color.Black,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        // 小窗 UI 覆盖层（与全屏一致：去掉画面正中多余的暂停按钮，仅保留底部控制栏 + 顶部纯白矢量按钮）
                        AnimatedVisibility(
                            visible = !isMiniEdgeTucked && showMiniWindowUi && miniPushCollapseSide == 0,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                // 顶部栏：全屏 | 静音 | 🎧 后台听音 | 桌面小窗 | 关闭 `✕`
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                                            )
                                        )
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { isMiniWindowMode = false },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Fullscreen,
                                            contentDescription = "恢复全屏",
                                            tint = Color.White,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                isMuteLocked = !isMuteLocked
                                                GmyTextEditorSessionManager.isVideoMuteLocked = isMuteLocked
                                                exoPlayer.volume = if (isMuteLocked) 0f else 1f
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isMuteLocked) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                                contentDescription = if (isMuteLocked) "已开启静音" else "静音模式",
                                                tint = if (isMuteLocked) Color(0xFFEF4444) else Color.White,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = true
                                                isMiniBubbleCollapsed = true
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Headphones,
                                                contentDescription = "后台听音频",
                                                tint = Color.White,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (!GmyDesktopFloatingWindowController.canDrawSystemOverlays(context)) {
                                                    GmyDesktopFloatingWindowController.requestOverlayPermission(context)
                                                } else {
                                                    val pos = exoPlayer.currentPosition
                                                    val playingNow = exoPlayer.isPlaying
                                                    handingOffToDesktopOverlay = true
                                                    GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
                                                    GmyTextEditorSessionManager.isVideoActivelyPlaying = playingNow
                                                    GmyTextEditorSessionManager.activeVideoFileItem = playlist.getOrNull(currentIndex)
                                                    GmyTextEditorSessionManager.activeVideoPlaylist = playlist
                                                    GmyTextEditorSessionManager.activeVideoIndex = currentIndex
                                                    GmyTextEditorSessionManager.activeVideoPositionMs = pos
                                                    GmyTextEditorSessionManager.activeVideoAspectRatio = Rational(videoWidth.coerceAtLeast(1), videoHeight.coerceAtLeast(1))
                                                    exoPlayer.pause()
                                                    GmyDesktopFloatingService.startOverlayService(
                                                        context,
                                                        GmyDesktopFloatingService.ACTION_SHOW_VIDEO
                                                    )
                                                    exitPlayerAndRestorePortrait()
                                                }
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PictureInPictureAlt,
                                                contentDescription = "悬浮桌面",
                                                tint = Color.White,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = { exitPlayerAndRestorePortrait() },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "关闭小窗",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                            // 底部栏：可拉动迷你进度条 + `|◀` `▶` `▶|` 三键 + 右下角缩放拖拽柄 (1000001527.jpg)
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                        )
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SlimVideoProgressBar(
                                    fraction = (currentPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f),
                                    onSeekFraction = { frac ->
                                        val target = (frac * totalDurationMs).toLong()
                                        currentPositionMs = target
                                        exoPlayer.seekTo(target)
                                    },
                                    thumbRadiusDp = 5.5f,
                                    trackHeightDp = 2.5f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(16.dp)
                                )

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = {
                                                if (currentIndex > 0) currentIndex--
                                                else exoPlayer.seekTo((currentPositionMs - rewindSeconds * 1000L).coerceAtLeast(0L))
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipPrevious,
                                                contentDescription = "上一集/快退",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = "播放/暂停",
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (currentIndex < playlist.lastIndex) currentIndex++
                                                else exoPlayer.seekTo((currentPositionMs + forwardSeconds * 1000L).coerceAtMost(totalDurationMs))
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = "下一集/快进",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }

                                    // 右下角无级缩放拖拽角标
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(22.dp)
                                            .pointerInput(minMiniW, maxMiniW) {
                                                detectDragGestures { change, dragAmount ->
                                                    change.consume()
                                                    val deltaDp = dragAmount.x / density.density
                                                    miniWindowWidthDp = (miniWindowWidthDp + deltaDp).coerceIn(minMiniW, maxMiniW)
                                                }
                                            },
                                        contentAlignment = Alignment.BottomEnd
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.OpenInFull,
                                            contentDescription = "拖拽调整小窗大小",
                                            tint = Color.White.copy(alpha = 0.7f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        } else {
            // =========================================================================
            // 全屏播放模式（支持单击隐藏全部 UI 只看纯净视频、无厚重上下巴、完整手势）
            // =========================================================================
            if (!backgroundAudioOnly) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val fixedRatio = aspectOption.fixedRatio
                    val videoMod = if (fixedRatio != null) {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(fixedRatio, matchHeightConstraintsFirst = isLandscape)
                    } else {
                        Modifier.fillMaxSize()
                    }
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { pv ->
                            pv.player = exoPlayer
                            pv.resizeMode = aspectOption.resizeMode
                            pv.subtitleView?.alpha = if (subtitlesEnabled) 1f else 0f
                        },
                        modifier = videoMod
                    )
                }
            } else {
                // 后台纯音频播放界面
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF1E293B),
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = "后台音频模式",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                    Text(
                        text = "后台纯音频播放已开启",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = File(activeItem.path).nameWithoutExtension,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedButton(
                        onClick = { backgroundAudioOnly = false },
                        shape = RoundedCornerShape(20.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38BDF8))
                    ) {
                        Text("恢复视频画面", color = Color(0xFF38BDF8), fontSize = 13.sp)
                    }
                    if (videoSlrcDocument != null) {
                        OutlinedButton(
                            onClick = { showSuperLrcPanel = true },
                            shape = RoundedCornerShape(20.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.35f))
                        ) {
                            Text("展开文稿", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 全屏手势热区：
            // - 单击：隐藏/显示全部 UI（无上下巴纯净看片）
            // - 左半屏双击：后退 10 秒 (-10s)
            // - 右半屏双击：前进 15 秒 (+15s)
            // - 持续长按：3.0x 倍速播放，松手恢复
            // - 左半屏上下滑动：无级调节屏幕亮度
            // - 右半屏上下滑动：无级调节媒体音量
            if (!isInSystemPip) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(isScreenLocked, playbackSpeed, rewindSeconds, forwardSeconds, longPressSpeed) {
                            detectTapGestures(
                                onTap = {
                                    showControls = !showControls
                                },
                                onDoubleTap = { offset ->
                                    if (isScreenLocked) return@detectTapGestures
                                    val isRight = offset.x > size.width * 0.5f
                                    if (isRight) {
                                        val target = (exoPlayer.currentPosition + forwardSeconds * 1000L).coerceAtMost(totalDurationMs)
                                        exoPlayer.seekTo(target)
                                        currentPositionMs = target
                                        hudOverlayText = "快进 +${forwardSeconds}秒 ⏩"
                                    } else {
                                        val target = (exoPlayer.currentPosition - rewindSeconds * 1000L).coerceAtLeast(0L)
                                        exoPlayer.seekTo(target)
                                        currentPositionMs = target
                                        hudOverlayText = "⏪ 后退 -${rewindSeconds}秒"
                                    }
                                },
                                onLongPress = {
                                    if (isScreenLocked) return@detectTapGestures
                                    isLongPressActive = true
                                    exoPlayer.setPlaybackSpeed(longPressSpeed)
                                    hudOverlayText = String.format(Locale.US, "%.1fx 倍速播放中 ⏩", longPressSpeed)
                                },
                                onPress = {
                                    tryAwaitRelease()
                                    if (isLongPressActive) {
                                        isLongPressActive = false
                                        exoPlayer.setPlaybackSpeed(playbackSpeed)
                                        hudOverlayText = null
                                    }
                                }
                            )
                        }
                        .pointerInput(isScreenLocked, isMuteLocked) {
                            if (isScreenLocked) return@pointerInput
                            detectVerticalDragGestures { change, dragAmount ->
                                change.consume()
                                val deltaFraction = -dragAmount / size.height.toFloat().coerceAtLeast(400f) * 1.15f
                                val isLeft = change.position.x < size.width * 0.5f
                                if (isLeft) {
                                    brightnessLevel = (brightnessLevel + deltaFraction).coerceIn(0.02f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightnessLevel
                                        win.attributes = lp
                                    }
                                    hudOverlayText = "☀ 亮度 ${(brightnessLevel * 100).roundToInt()}%"
                                } else {
                                    volumeFraction = (volumeFraction + deltaFraction).coerceIn(0f, 1f)
                                    val targetVol = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    if (isMuteLocked) {
                                        exoPlayer.volume = 0f
                                        hudOverlayText = "🔇 静音模式已锁定（关闭「静音」后才恢复声音）"
                                    } else {
                                        hudOverlayText = "🔊 音量 ${(volumeFraction * 100).roundToInt()}%"
                                    }
                                }
                            }
                        }
                        .pointerInput(isScreenLocked, totalDurationMs) {
                            if (isScreenLocked) return@pointerInput
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                val seekDeltaMs = (dragAmount * 55f).toLong()
                                val target = (exoPlayer.currentPosition + seekDeltaMs).coerceIn(0L, totalDurationMs)
                                exoPlayer.seekTo(target)
                                currentPositionMs = target
                                hudOverlayText = "${formatPlayerTime(target)} / ${formatPlayerTime(totalDurationMs)}"
                            }
                        }
                )
            }

            // 手势反馈悬浮胶囊（亮度 / 音量 / +15s / -10s / 3.0x 倍速）
            if (!isInSystemPip && hudOverlayText != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 74.dp)
                ) {
                    Text(
                        text = hudOverlayText.orEmpty(),
                        color = if (isLongPressActive) Color(0xFF38BDF8) else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            }

            // 1. 顶部控制栏（1:1 对标 1000001526.jpg：已去掉均衡器与硬解/软解按钮，采用轻薄渐变消除“上巴”）
            AnimatedVisibility(
                visible = showControls && !isScreenLocked && !isInSystemPip &&
                    !showSpeedSheet && !showMoreSheet && !showPlaylistSheet,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .then(if (!isLandscape) Modifier.statusBarsPadding() else Modifier.displayCutoutPadding())
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    // 第一行：`←` 返回 | 视频名称 (`VID_20261117_010755`) | 右上角 `⋮` 三点按钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { exitPlayerAndRestorePortrait() },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                        }
                        Text(
                            text = File(activeItem.path).nameWithoutExtension,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                        )
                        IconButton(
                            onClick = { showMoreSheet = true },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多菜单", tint = Color.White)
                        }
                    }

                    // 第二行快捷图标栏（已移除均衡器，保留：1X倍速 | 截图 | 后台听音频 | 旋转，对标 1000001526.jpg）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1X 倍速按钮 -> 点击打开 1000001529.jpg 同款精细倍速调节面板
                        val speedLabel = if (abs(playbackSpeed - playbackSpeed.roundToInt()) < 0.01f) {
                            "${playbackSpeed.roundToInt()}X"
                        } else {
                            String.format(Locale.US, "%.2fX", playbackSpeed).trimEnd('0').trimEnd('.')
                        }
                        Text(
                            text = speedLabel,
                            color = if (abs(playbackSpeed - 1.0f) > 0.01f) Color(0xFF5CA8FF) else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showSpeedSheet = true }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )

                        // 视频截图按钮 (`[📷]`)
                        IconButton(
                            onClick = {
                                val posUs = exoPlayer.currentPosition * 1000L
                                scope.launch {
                                    val saved = withContext(Dispatchers.IO) {
                                        captureVideoFrameToGallery(context, activeItem.path, posUs)
                                    }
                                    hudOverlayText = if (saved != null) "已保存视频截图：${saved.name}" else "截图失败"
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            PlayerViewfinderCameraIcon()
                        }

                        // 后台听音频按钮 (`🎧`) -> 一键切入真正完整的酷狗风音乐播放器（UI + 功能全量复用）
                        IconButton(
                            onClick = {
                                if (onSwitchToMusicMode != null) {
                                    val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                    val curSpd = playbackSpeed
                                    runCatching { exoPlayer.pause() }
                                    GmyTextEditorSessionManager.isVideoActivelyPlaying = false
                                    GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                        win.attributes = lp
                                    }
                                    onSwitchToMusicMode(activeItem, playlist, curPos, curSpd)
                                } else {
                                    backgroundAudioOnly = !backgroundAudioOnly
                                    hudOverlayText = if (backgroundAudioOnly) "已切换为纯音频模式（省电听音）" else "已恢复视频画面"
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = "后台听音频",
                                tint = if (backgroundAudioOnly) Color(0xFF5CA8FF) else Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // 静音模式开关（开启后无论怎么调整系统或媒体音量都保持绝对静音，直到手动关闭）
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isMuteLocked) Color(0xFFEF4444).copy(alpha = 0.24f) else Color.Transparent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    isMuteLocked = !isMuteLocked
                                    GmyTextEditorSessionManager.isVideoMuteLocked = isMuteLocked
                                    exoPlayer.volume = if (isMuteLocked) 0f else 1f
                                    hudOverlayText = if (isMuteLocked) {
                                        "🔇 静音模式已开启（调音量无效，关闭后才恢复声音）"
                                    } else {
                                        "🔊 静音模式已关闭，恢复有声播放"
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMuteLocked) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "静音模式",
                                    tint = if (isMuteLocked) Color(0xFFEF4444) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isMuteLocked) "已静音" else "静音",
                                    color = if (isMuteLocked) Color(0xFFEF4444) else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        // 屏幕旋转按钮 (`🔄`)
                        IconButton(
                            onClick = {
                                activity?.let { act ->
                                    act.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ScreenRotation,
                                contentDescription = "旋转横竖屏",
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }

            // 2. 屏幕锁定态：仅在左下角显示解锁图标
            if (isScreenLocked && showControls && !isInSystemPip) {
                IconButton(
                    onClick = {
                        isScreenLocked = false
                        hudOverlayText = "已解锁屏幕控制"
                    },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 18.dp, bottom = 22.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "点击解锁", tint = Color(0xFF5CA8FF))
                }
            }

            // 3. 底部控制栏（1:1 融合 1000001519.jpg 进度条+回退10秒/前进15秒 与 1000001526.jpg 左下锁屏+右下小窗）
            AnimatedVisibility(
                visible = showControls && !isScreenLocked && !isInSystemPip &&
                    !showSpeedSheet && !showMoreSheet && !showPlaylistSheet,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                        .then(if (!isLandscape) Modifier.navigationBarsPadding() else Modifier)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 第一行：`00:01`  [ 蓝轨白圆点进度条 ]  `00:06` (1000001519.jpg)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = formatPlayerTime(currentPositionMs),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        val activeAbSegs = remember(abRecord, totalDurationMs) {
                            val grp = abRecord.groups.firstOrNull { it.id == abRecord.activeGroupId }
                                ?: abRecord.groups.firstOrNull()
                            val safeDur = totalDurationMs.coerceAtLeast(1L).toFloat()
                            grp?.segments.orEmpty()
                                .filter { it.enabled && it.endMs > it.startMs + 250L }
                                .map { seg ->
                                    (seg.startMs.toFloat() / safeDur).coerceIn(0f, 1f) to
                                        (seg.endMs.toFloat() / safeDur).coerceIn(0f, 1f)
                                }
                        }
                        val videoChapterCapsules = remember(videoSlrcDocument, videoChapterConfig, totalDurationMs) {
                            val chapters = videoSlrcDocument?.chapters.orEmpty()
                            val totalDur = totalDurationMs.takeIf { it > 100L } ?: (videoSlrcDocument?.meta?.durationMs ?: 0L)
                            if (chapters.isEmpty() || !videoChapterConfig.isChapterLoopEnabled || totalDur <= 0L) emptyList()
                            else buildProgressChapterCapsules(chapters, videoChapterConfig.selectedChapterIds, totalDur)
                        }
                        SlimVideoProgressBar(
                            fraction = (currentPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f),
                            onSeekFraction = { frac ->
                                val target = (frac * totalDurationMs).toLong()
                                currentPositionMs = target
                                exoPlayer.seekTo(target)
                            },
                            highlightRanges = activeAbSegs,
                            chapterCapsules = videoChapterCapsules,
                            isChapterLoopActive = videoChapterConfig.isChapterLoopEnabled && videoChapterCapsules.isNotEmpty(),
                            thumbRadiusDp = 7.5f,
                            trackHeightDp = 3.2f,
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                        )
                        Text(
                            text = formatPlayerTime(totalDurationMs),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // 第二行：左下角【锁定】 | 中间【`|◀`  `↺10`  `▶`  `↻15`  `▶|`】 | 右下角【小窗】 (1000001519.jpg + 1000001526.jpg)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // 左下角锁定按钮
                        IconButton(
                            onClick = {
                                isScreenLocked = true
                                hudOverlayText = "屏幕已锁定"
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = "锁定控制栏",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // 中央五键控制区 (1000001519.jpg)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 26.dp else 16.dp)
                        ) {
                            // 上一集 `|◀`
                            IconButton(
                                enabled = currentIndex > 0,
                                onClick = { if (currentIndex > 0) currentIndex-- },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = "上一集",
                                    tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            // 回退 10 秒 `↺10` (1:1 复刻 1000001519.jpg 圆弧左箭头 + 10)
                            IconButton(
                                onClick = {
                                    val target = (exoPlayer.currentPosition - rewindSeconds * 1000L).coerceAtLeast(0L)
                                    exoPlayer.seekTo(target)
                                    currentPositionMs = target
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                SeekCircularStepIcon(seconds = rewindSeconds, isForward = false)
                            }

                            // 播放 / 暂停大图标 `▶` (1000001519.jpg)
                            IconButton(
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "播放/暂停",
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            // 前进 15 秒 `↻15` (1:1 复刻 1000001519.jpg 圆弧右箭头 + 15)
                            IconButton(
                                onClick = {
                                    val target = (exoPlayer.currentPosition + forwardSeconds * 1000L).coerceAtMost(totalDurationMs)
                                    exoPlayer.seekTo(target)
                                    currentPositionMs = target
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                SeekCircularStepIcon(seconds = forwardSeconds, isForward = true)
                            }

                            // 下一集 `▶|`
                            IconButton(
                                enabled = currentIndex < playlist.lastIndex,
                                onClick = { if (currentIndex < playlist.lastIndex) currentIndex++ },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "下一集",
                                    tint = if (currentIndex < playlist.lastIndex) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        // 右下角小窗模式按钮：无论是播放中还是暂停中，任何状态下都可随时进入小窗模式！
                        IconButton(
                            onClick = {
                                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                val playingNow = exoPlayer.isPlaying
                                GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                                GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
                                GmyTextEditorSessionManager.isVideoActivelyPlaying = playingNow
                                GmyTextEditorSessionManager.activeVideoFileItem = activeItem
                                GmyTextEditorSessionManager.activeVideoPlaylist = playlist
                                GmyTextEditorSessionManager.activeVideoIndex = currentIndex
                                GmyTextEditorSessionManager.activeVideoPositionMs = pos
                                GmyTextEditorSessionManager.activeVideoAspectRatio = Rational(
                                    videoWidth.coerceIn(100, 3840),
                                    videoHeight.coerceIn(100, 3840)
                                )
                                if (!GmyDesktopFloatingWindowController.canDrawSystemOverlays(context)) {
                                    isMiniWindowMode = true
                                } else {
                                    handingOffToDesktopOverlay = true
                                    exoPlayer.pause()
                                    GmyDesktopFloatingService.startOverlayService(
                                        context,
                                        GmyDesktopFloatingService.ACTION_SHOW_VIDEO
                                    )
                                    exitPlayerAndRestorePortrait()
                                }
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "小小模式",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        // =========================================================================
        // 4. 底部倍速调节面板（1:1 复刻 1000001529.jpg：`-`  `[1.00x ✎]`  `+` + 节点滑杆 + `↺×` 重置）
        // =========================================================================
        if (showSpeedSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { showSpeedSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    color = Color(0xFF0E0E11).copy(alpha = 0.94f),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        // 第一行：左侧圆形 `−` | 中间圆角矩形 `1.00x ✎` | 右侧圆形 `+`
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF222227),
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = ((playbackSpeed - 0.05f) * 20f).roundToInt() / 20f
                                        playbackSpeed = next.coerceIn(0.25f, 4.0f)
                                        exoPlayer.setPlaybackSpeed(playbackSpeed)
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Remove, contentDescription = "减速", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF222227),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        customSpeedInput = String.format(Locale.US, "%.2f", playbackSpeed)
                                        showCustomSpeedDialog = true
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.2fx", playbackSpeed),
                                        color = Color.White,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "输入自定义倍速",
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF222227),
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = ((playbackSpeed + 0.05f) * 20f).roundToInt() / 20f
                                        playbackSpeed = next.coerceIn(0.25f, 4.0f)
                                        exoPlayer.setPlaybackSpeed(playbackSpeed)
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Add, contentDescription = "加速", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }

                        // 第二行：带白色刻度点的 0.25x ~ 4.0x 倍速滑杆 + 右侧 `↺×` 重置为 1.0x 按钮 (1000001529.jpg)
                        val speedStops = remember { listOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 3.5f, 4.0f) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SteppedSpeedSlider(
                                    speed = playbackSpeed,
                                    stops = speedStops,
                                    onSpeedChanged = { s ->
                                        playbackSpeed = s
                                        exoPlayer.setPlaybackSpeed(s)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(28.dp)
                                )

                                IconButton(
                                    onClick = {
                                        playbackSpeed = 1.0f
                                        exoPlayer.setPlaybackSpeed(1.0f)
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Replay,
                                        contentDescription = "重置为 1.0x",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 40.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                listOf("0.25x" to 0.25f, "1.0x" to 1.0f, "2.0x" to 2.0f, "3.0x" to 3.0f, "4.0x" to 4.0f).forEach { (lbl, v) ->
                                    Text(
                                        text = lbl,
                                        color = if (abs(playbackSpeed - v) < 0.04f) Color.White else Color.White.copy(alpha = 0.65f),
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            playbackSpeed = v
                                            exoPlayer.setPlaybackSpeed(v)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // =========================================================================
        // 5. 右上角 `⋮` 三点菜单面板（1:1 复刻 1000001530.jpg 圆形线框按钮，严格仅保留并真实实现用户指定的 7 项：
        //    音轨 | 字幕 | 播放列表 | 长宽比 | 播放设置 | 信息 | 分享）
        // =========================================================================
        if (showMoreSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { showMoreSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    color = Color(0xFF0A0A0D).copy(alpha = 0.96f),
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        // 第一行 4 格：音轨 | 字幕 | 播放列表 | 长宽比 (1000001530.jpg)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PlayerMoreCircleItem(
                                label = "音轨",
                                icon = Icons.Default.MusicNote,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showAudioTrackDialog = true
                            }
                            PlayerMoreCircleItem(
                                label = "字幕",
                                icon = Icons.Default.Subtitles,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showSubtitleDialog = true
                            }
                            PlayerMoreCircleItem(
                                label = "播放列表",
                                icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showPlaylistSheet = true
                            }
                            PlayerMoreCircleItem(
                                label = "长宽比",
                                icon = Icons.Default.AspectRatio,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showAspectRatioDialog = true
                            }
                        }

                        // 第二行 4 格：播放设置 | 信息 | 分享 | 展开字幕
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PlayerMoreCircleItem(
                                label = "播放设置",
                                icon = Icons.Default.Tune,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showPlaybackSettingsDialog = true
                            }
                            PlayerMoreCircleItem(
                                label = "信息",
                                icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showMediaInfoDialog = true
                            }
                            PlayerMoreCircleItem(
                                label = "分享",
                                icon = Icons.AutoMirrored.Filled.Redo,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                onShareViaLocalSend(activeItem)
                            }
                            PlayerMoreCircleItem(
                                label = if (showSuperLrcPanel) "收起字幕" else "展开字幕",
                                icon = Icons.AutoMirrored.Filled.Article,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showSuperLrcPanel = !showSuperLrcPanel
                            }
                        }

                        // 第三行：AB分段精听（分组分段无缝拼接磨耳朵 + 自动记忆）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            val activeGroupSegCount = remember(abRecord) {
                                val g = abRecord.groups.firstOrNull { it.id == abRecord.activeGroupId }
                                    ?: abRecord.groups.firstOrNull()
                                g?.segments?.count { it.enabled } ?: 0
                            }
                            PlayerMoreCircleItem(
                                label = if (abRecord.isStitchedPlayActive && activeGroupSegCount > 0) "精听连播中" else "AB分段精听",
                                icon = Icons.Default.Repeat,
                                highlighted = abRecord.isStitchedPlayActive && activeGroupSegCount > 0,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                showAbListeningSheet = true
                            }
                            if (videoSlrcDocument?.chapters?.isNotEmpty() == true) {
                                PlayerMoreCircleItem(
                                    label = if (videoChapterConfig.isChapterLoopEnabled) "章节管理" else "章节(关)",
                                    icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    highlighted = videoChapterConfig.isChapterLoopEnabled,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    showMoreSheet = false
                                    showVideoChapterManagerSheet = true
                                }
                                Spacer(modifier = Modifier.weight(2f))
                            } else {
                                Spacer(modifier = Modifier.weight(3f))
                            }
                        }
                    }
                }
            }
        }

        // =========================================================================
        // 6. 「正在播放 (N)」播放列表面板（1:1 复刻 1000001528.jpg：`=` + 缩略图音柱 + 蓝字标题 + `3840P` 分辨率标签）
        // =========================================================================
        if (showPlaylistSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { showPlaylistSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    color = Color(0xFF08090C),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (isLandscape) 0.78f else 0.52f)
                        .clickable(enabled = false) {}
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showPlaylistSheet = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                            }
                            Text(
                                text = "正在播放 (${playlist.size})",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(playlist, key = { _, item -> item.path }) { idx, vid ->
                                val isCurrent = idx == currentIndex
                                val badgeText = if (isCurrent) {
                                    detailedMediaInfo?.resolutionBadge ?: "${max(videoWidth, videoHeight)}P"
                                } else {
                                    formatReadableBytes(vid.sizeBytes)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isCurrent) Color(0xFF102238) else Color.Transparent)
                                        .clickable {
                                            currentIndex = idx
                                            showPlaylistSheet = false
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    // 左侧双横线拖拽图标 `=` (1000001528.jpg)
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(20.dp)
                                    )

                                    // 16:9 缩略图 + 右下角蓝色音柱角标 (1000001528.jpg)
                                    Box(
                                        modifier = Modifier
                                            .size(width = 100.dp, height = 58.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black)
                                    ) {
                                        AsyncImage(
                                            model = File(vid.path),
                                            contentDescription = vid.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (isCurrent) {
                                            Surface(
                                                color = Color(0xFF1E293B).copy(alpha = 0.85f),
                                                shape = RoundedCornerShape(4.dp),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                    verticalAlignment = Alignment.Bottom
                                                ) {
                                                    Box(Modifier.width(2.dp).height(4.dp).background(Color(0xFF5CA8FF)))
                                                    Box(Modifier.width(2.dp).height(8.dp).background(Color(0xFF5CA8FF)))
                                                    Box(Modifier.width(2.dp).height(6.dp).background(Color(0xFF5CA8FF)))
                                                }
                                            }
                                        }
                                    }

                                    // 右侧标题 + `3840P` 分辨率灰标 (1000001528.jpg)
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = File(vid.path).nameWithoutExtension,
                                            color = if (isCurrent) Color(0xFF5CA8FF) else Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Surface(
                                            color = Color(0xFF283546),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = badgeText,
                                                color = Color(0xFF94A3B8),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6.5 活跃「AB分段精听」状态悬浮胶囊（提醒当前组别与分段，点按一键管理或停止）
        val curActiveAbGroup = remember(abRecord) {
            abRecord.groups.firstOrNull { it.id == abRecord.activeGroupId } ?: abRecord.groups.firstOrNull()
        }
        val curEnabledAbSegs = remember(curActiveAbGroup) {
            curActiveAbGroup?.segments.orEmpty()
                .filter { it.enabled && it.endMs > it.startMs + 250L }
                .sortedBy { it.startMs }
        }
        if (abRecord.isStitchedPlayActive && curEnabledAbSegs.isNotEmpty() &&
            !showAbLiveMarkerBar && !showAbListeningSheet && !showMoreSheet &&
            !showSpeedSheet && !showPlaylistSheet && !isInSystemPip && !isMiniWindowMode
        ) {
            val segIdxDisplay = ActiveVideoAbPlaybackBridge.currentSegmentIndex.coerceIn(0, curEnabledAbSegs.lastIndex)
            val segNow = curEnabledAbSegs[segIdxDisplay]
            Surface(
                color = Color(0xFF0E1320).copy(alpha = 0.88f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.55f)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .then(if (!isLandscape) Modifier.navigationBarsPadding() else Modifier)
                    .padding(start = 14.dp, bottom = if (showControls && !isScreenLocked) 108.dp else 18.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showAbListeningSheet = true }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Repeat, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(14.dp))
                    Text(
                        text = "${curActiveAbGroup?.name ?: "精听"} · ${segIdxDisplay + 1}/${curEnabledAbSegs.size} · ${segNow.label}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "停止",
                        color = Color(0xFFF87171),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { updateAbRecord(abRecord.copy(isStitchedPlayActive = false)) }
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        // 6.6 「边看边打点」精听打点条（可在观看与拖动进度时随手标定 A/B 点并写入分组）
        if (showAbLiveMarkerBar && !isInSystemPip && !isMiniWindowMode) {
            val activeGrp = curActiveAbGroup ?: VideoAbGroup(id = "sec_1", name = "Section 1")
            VideoAbLiveMarkerBar(
                groupName = activeGrp.name,
                segmentCount = activeGrp.segments.size,
                currentPosMs = currentPositionMs,
                pendingStartMs = pendingAbMarkerStartMs,
                isPlaying = isPlaying,
                onRewind5s = {
                    val target = (exoPlayer.currentPosition - 5000L).coerceAtLeast(0L)
                    exoPlayer.seekTo(target)
                    currentPositionMs = target
                },
                onTogglePlayPause = {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
                onForward5s = {
                    val target = (exoPlayer.currentPosition + 5000L).coerceAtMost(totalDurationMs)
                    exoPlayer.seekTo(target)
                    currentPositionMs = target
                },
                onSetPointA = {
                    pendingAbMarkerStartMs = currentPositionMs
                    hudOverlayText = "已设 A 点：${formatAbPreciseTime(currentPositionMs)}"
                },
                onSavePointB = {
                    val aMs = pendingAbMarkerStartMs
                    val bMs = currentPositionMs
                    if (aMs != null && bMs > aMs + 300L) {
                        val nextNum = activeGrp.segments.size + 1
                        val newSeg = VideoAbSegment(
                            label = "第${nextNum}段",
                            startMs = aMs,
                            endMs = bMs,
                            enabled = true
                        )
                        val updatedGroups = if (abRecord.groups.any { it.id == activeGrp.id }) {
                            abRecord.groups.map { grp ->
                                if (grp.id == activeGrp.id) grp.copy(segments = grp.segments + newSeg) else grp
                            }
                        } else {
                            abRecord.groups + activeGrp.copy(segments = listOf(newSeg))
                        }
                        updateAbRecord(
                            abRecord.copy(
                                groups = updatedGroups,
                                activeGroupId = activeGrp.id
                            )
                        )
                        pendingAbMarkerStartMs = null
                        hudOverlayText = "已加入「${activeGrp.name}」：${newSeg.label}"
                    }
                },
                onClearPendingA = { pendingAbMarkerStartMs = null },
                onOpenSheet = {
                    showAbLiveMarkerBar = false
                    showAbListeningSheet = true
                },
                onCloseBar = {
                    showAbLiveMarkerBar = false
                    pendingAbMarkerStartMs = null
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (!isLandscape) Modifier.navigationBarsPadding() else Modifier)
                    .padding(bottom = if (showControls && !isScreenLocked) 108.dp else 18.dp)
            )
        }

        // 6.7 「AB 分段精听」分组管理与拼接连播抽屉
        if (showAbListeningSheet) {
            VideoAbListeningSheet(
                record = abRecord,
                currentPosMs = currentPositionMs,
                totalDurationMs = totalDurationMs,
                isLandscape = isLandscape,
                onUpdateRecord = { next -> updateAbRecord(next) },
                onSeekAndPlay = { targetMs ->
                    exoPlayer.seekTo(targetMs)
                    currentPositionMs = targetMs
                    exoPlayer.play()
                },
                onStartLiveMarkerMode = {
                    showAbListeningSheet = false
                    showAbLiveMarkerBar = true
                },
                onDismiss = { showAbListeningSheet = false }
            )
        }

        if (showVideoChapterManagerSheet && videoSlrcDocument?.chapters?.isNotEmpty() == true) {
            SlrcChapterManagerBottomSheet(
                chapters = videoSlrcDocument!!.chapters,
                config = videoChapterConfig,
                onUpdateConfig = { next -> updateVideoChapterConfig(next) },
                onSeekToChapter = { targetMs ->
                    exoPlayer.seekTo(targetMs)
                    currentPositionMs = targetMs
                    exoPlayer.play()
                },
                onDismiss = { showVideoChapterManagerSheet = false }
            )
        }
    }

    // =========================================================================
    // 7. 真实「音轨」选择对话框（解析 Media3 ExoPlayer 真实内封音轨 + 支持静音切换）
    // =========================================================================
    if (showAudioTrackDialog) {
        val audioTracks = remember(exoPlayer.currentTracks, isAudioMuted) {
            val list = mutableListOf<AudioTrackChoice>()
            val groups = exoPlayer.currentTracks.groups
            groups.forEachIndexed { gIdx, group ->
                if (group.type == C.TRACK_TYPE_AUDIO) {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" } ?: "默认音轨 #${list.size + 1}"
                        val label = buildString {
                            append(fmt.label ?: lang)
                            if (fmt.channelCount > 0) append(" · ${fmt.channelCount}声道")
                            if (fmt.sampleRate > 0) append(" · ${fmt.sampleRate / 1000}kHz")
                        }
                        list.add(
                            AudioTrackChoice(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                selected = !isAudioMuted && group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }
            }
            list
        }

        AlertDialog(
            onDismissRequest = { showAudioTrackDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("选择音轨", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (audioTracks.isEmpty()) {
                        Text("当前视频仅包含默认单音轨", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                    } else {
                        audioTracks.forEach { choice ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        isAudioMuted = false
                                        exoPlayer.volume = 1f
                                        val group = exoPlayer.currentTracks.groups.getOrNull(choice.groupIndex)
                                        if (group != null) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, choice.trackIndex))
                                                .build()
                                        }
                                        hudOverlayText = "已切换音轨：${choice.label}"
                                        showAudioTrackDialog = false
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = choice.selected,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(choice.label, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                isAudioMuted = !isAudioMuted
                                exoPlayer.volume = if (isAudioMuted) 0f else 1f
                                hudOverlayText = if (isAudioMuted) "已关闭音频 (静音)" else "已开启音频"
                                showAudioTrackDialog = false
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isAudioMuted,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("静音 (关闭音轨输出)", color = Color.White, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioTrackDialog = false }) {
                    Text("关闭", color = Color(0xFF5CA8FF))
                }
            }
        )
    }

    // =========================================================================
    // 8. 真实「字幕」选择对话框（内嵌字幕轨道 + 同目录外挂 `.srt/.ass/.vtt` 自动扫描切换）
    // =========================================================================
    if (showSubtitleDialog) {
        val embeddedSubs = remember(exoPlayer.currentTracks, subtitlesEnabled) {
            val list = mutableListOf<SubtitleTrackChoice>()
            exoPlayer.currentTracks.groups.forEachIndexed { gIdx, group ->
                if (group.type == C.TRACK_TYPE_TEXT) {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lbl = fmt.label ?: fmt.language ?: "内嵌字幕 #${list.size + 1}"
                        list.add(
                            SubtitleTrackChoice(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = lbl,
                                selected = subtitlesEnabled && group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }
            }
            list
        }

        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("字幕轨道与外挂字幕", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                subtitlesEnabled = false
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                hudOverlayText = "已关闭字幕显示"
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = !subtitlesEnabled,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("关闭字幕", color = Color.White, fontSize = 14.sp)
                    }

                    if (embeddedSubs.isNotEmpty()) {
                        Text("内嵌字幕轨道", color = Color(0xFF94A3B8), fontSize = 12.sp)
                        embeddedSubs.forEach { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        subtitlesEnabled = true
                                        val group = exoPlayer.currentTracks.groups.getOrNull(sub.groupIndex)
                                        if (group != null) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, sub.trackIndex))
                                                .build()
                                        }
                                        hudOverlayText = "已启用字幕：${sub.label}"
                                        showSubtitleDialog = false
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = sub.selected,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(sub.label, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }

                    Text("同目录外挂字幕 (.srt / .ass / .vtt)", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    if (externalSubtitleFiles.isEmpty()) {
                        Text("当前文件夹未发现外挂字幕文件", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
                    } else {
                        externalSubtitleFiles.forEach { f ->
                            val isSel = subtitlesEnabled && selectedExternalSubPath == f.absolutePath
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        subtitlesEnabled = true
                                        selectedExternalSubPath = f.absolutePath
                                        hudOverlayText = "已挂载外挂字幕：${f.name}"
                                        showSubtitleDialog = false
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSel,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(f.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showSubtitleDialog = false
                                showSuperLrcPanel = true
                            },
                            modifier = Modifier.weight(1f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF5CA8FF).copy(alpha = 0.55f))
                        ) {
                            Text("展开互动文稿", color = Color.White, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                showSubtitleDialog = false
                                showVideoPasteLrcDialog = true
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                        ) {
                            Text("导入文本", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text("完成", color = Color(0xFF5CA8FF))
                }
            }
        )
    }

    // =========================================================================
    // 8.5 视频 Spotify 播客文稿风格「SLRC v1.0 互动字幕」面板（自适应浅/深主题）
    // =========================================================================
    if (showSuperLrcPanel) {
        val gmyPalette = LocalGmyPalette.current
        val sheetBg = if (gmyPalette.isDark) Color(0xF512141B) else Color(0xF7FAFAFC)
        val inkMain = if (gmyPalette.isDark) Color.White else Color(0xFF111827)
        val inkSub = if (gmyPalette.isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF6B7280)
        val pillBg = if (gmyPalette.isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFEFF2F7)
        val doc = videoSlrcDocument
        val hasTr = remember(doc) { doc?.segments?.any { !it.tr.isNullOrBlank() } == true }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable { showSuperLrcPanel = false }
        ) {
            Surface(
                color = sheetBg,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(if (isLandscape) 0.80f else 0.64f)
                    .clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = doc?.meta?.title?.ifBlank { File(activeItem.path).nameWithoutExtension }
                                    ?: File(activeItem.path).nameWithoutExtension,
                                color = inkMain,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (videoAbStartMs != null && videoAbEndMs != null) {
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = Color(0xFF3B82F6).copy(alpha = 0.16f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable {
                                            videoAbStartMs = null
                                            videoAbEndMs = null
                                        }
                                ) {
                                    Text(
                                        text = "AB 循环中",
                                        color = Color(0xFF3B82F6),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (hasTr) {
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = pillBg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable {
                                            videoSlrcTrMode = GmySlrcSettings.cycleTranslationMode(context)
                                        }
                                ) {
                                    Text(
                                        text = videoSlrcTrMode.label,
                                        color = inkMain,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showVideoPasteLrcDialog = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "导入", tint = inkSub, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { showSuperLrcPanel = false }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "关闭", tint = inkSub, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    HorizontalDivider(color = inkSub.copy(alpha = 0.15f), modifier = Modifier.padding(vertical = 8.dp))

                    if (doc == null || doc.segments.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Default.Subtitles, null, tint = inkSub.copy(alpha = 0.6f), modifier = Modifier.size(40.dp))
                                Text("暂无匹配文稿或字幕", color = inkSub, fontSize = 14.sp)
                                Button(
                                    onClick = { showVideoPasteLrcDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                                ) {
                                    Text("导入文本", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        SlrcPodcastTranscriptView(
                            document = doc,
                            positionMs = currentPositionMs,
                            fontSp = 16,
                            translationMode = videoSlrcTrMode,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                            forceDarkSurface = false,
                            showTimestamp = GmySlrcSettings.showTimestamp,
                            showSpeaker = GmySlrcSettings.showSpeaker,
                            showVocabHighlight = GmySlrcSettings.showVocabHighlight,
                            showPhraseUnderline = GmySlrcSettings.showPhraseUnderline,
                            showGrammarPrompt = GmySlrcSettings.showGrammarPrompt,
                            peekExpandedIds = videoPeekExpandedIds,
                            onTogglePeekSegmentId = { segId ->
                                videoPeekExpandedIds = if (segId in videoPeekExpandedIds) {
                                    videoPeekExpandedIds - segId
                                } else {
                                    videoPeekExpandedIds + segId
                                }
                            },
                            dimmedSegmentIds = videoDimmedSegmentIds,
                            flashIndices = videoLyricFlashIndices,
                            flashNonce = videoLyricFlashNonce,
                            onLongPressCopySegment = { idx, nextPeekIds ->
                                val seg = doc.segments.getOrNull(idx) ?: return@SlrcPodcastTranscriptView
                                val copyText = buildVisibleSegmentCopyText(seg, videoSlrcTrMode, nextPeekIds)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("GMY_VIDEO_SLRC", copyText))
                                videoLyricFlashIndices = setOf(idx)
                                videoLyricFlashNonce++
                            },
                            onSeekTo = { ms ->
                                exoPlayer.seekTo(ms)
                                currentPositionMs = ms
                            },
                            onStartSegmentAbLoop = { aMs, bMs ->
                                videoAbStartMs = aMs
                                videoAbEndMs = bMs
                                exoPlayer.seekTo(aMs)
                                currentPositionMs = aMs
                            }
                        )
                    }
                }
            }
        }
    }

    if (showVideoPasteLrcDialog) {
        val currentRaw = GmyLyricMountStore.getPastedText(context, activeItem.path).orEmpty()
        PasteLyricDialog(
            initialText = currentRaw,
            onConfirm = { pasted ->
                showVideoPasteLrcDialog = false
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        GmyLyricMountStore.savePastedText(context, activeItem.path, pasted)
                        GmyMediaLyricEmbedder.embedLyricsIntoMediaFile(activeItem.path, pasted)
                        GmyLyricParser.loadUnifiedTranscript(context, activeItem.path, File(activeItem.path).nameWithoutExtension)
                    }
                    videoSlrcDocument = loaded.first
                    videoLyrics = loaded.second
                    videoLyricMeta = loaded.third
                    showSuperLrcPanel = true
                }
            },
            onDismiss = { showVideoPasteLrcDialog = false }
        )
    }

    // =========================================================================
    // 9. 「长宽比」设置弹窗
    // =========================================================================
    if (showAspectRatioDialog) {
        AlertDialog(
            onDismissRequest = { showAspectRatioDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("长宽比与画面缩放", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    VideoAspectOption.entries.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    aspectOption = opt
                                    hudOverlayText = "长宽比：${opt.label}"
                                    showAspectRatioDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = aspectOption == opt,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(opt.label, color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAspectRatioDialog = false }) {
                    Text("关闭", color = Color(0xFF5CA8FF))
                }
            }
        )
    }

    // =========================================================================
    // 10. 「播放设置」真实配置弹窗（双击快进退秒数、长按倍速、连播方式、进度记忆）
    // =========================================================================
    if (showPlaybackSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showPlaybackSettingsDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("播放设置", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("列表连播方式", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    RepeatPlayMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    repeatPlayMode = mode
                                    playerPrefs.edit().putString("repeat_mode", mode.name).apply()
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = repeatPlayMode == mode,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF5CA8FF))
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(mode.label, color = Color.White, fontSize = 14.sp)
                        }
                    }

                    HorizontalDivider(color = Color(0xFF2E2E36))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("自动记忆上次播放进度", color = Color.White, fontSize = 14.sp)
                            Text("再次打开同一视频时自动续播", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                        }
                        Switch(
                            checked = rememberPositionEnabled,
                            onCheckedChange = {
                                rememberPositionEnabled = it
                                playerPrefs.edit().putBoolean("remember_pos", it).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF5CA8FF))
                        )
                    }

                    Text(
                        text = "手势规则：左双击后退 ${rewindSeconds}s · 右双击前进 ${forwardSeconds}s · 长按 ${longPressSpeed}x 加速 · 左滑亮度 · 右滑音量",
                        color = Color(0xFF5CA8FF),
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaybackSettingsDialog = false }) {
                    Text("完成", color = Color(0xFF5CA8FF))
                }
            }
        )
    }

    // =========================================================================
    // 11. 真实「信息」媒体详情弹窗（展示分辨率、编码、帧率、码率、音轨、路径）
    // =========================================================================
    if (showMediaInfoDialog) {
        val info = detailedMediaInfo
        AlertDialog(
            onDismissRequest = { showMediaInfoDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("视频属性信息", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("文件名称：${info?.fileName ?: activeItem.name}", color = Color.White, fontSize = 13.sp)
                    Text("分辨率：${info?.resolutionStr ?: "${videoWidth} × ${videoHeight}"}", color = Color(0xFF5CA8FF), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("文件大小：${info?.fileSizeStr ?: formatReadableBytes(activeItem.sizeBytes)}", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    Text("视频时长：${info?.durationStr ?: formatPlayerTime(totalDurationMs)}", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    Text("视频编码：${info?.videoCodec ?: "H.264 / HEVC"} · ${info?.frameRateStr ?: "自适应帧率"}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Text("视频码率：${info?.bitrateStr ?: "动态码率"}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Text("音频信息：${info?.audioInfoStr ?: "立体声"}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Text("存储路径：${info?.filePath ?: activeItem.path}", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showMediaInfoDialog = false }) {
                    Text("关闭", color = Color(0xFF5CA8FF))
                }
            }
        )
    }

    // 自定义倍速输入弹窗（点击 `1.00x ✎` 时触发）
    if (showCustomSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showCustomSpeedDialog = false },
            containerColor = Color(0xFF1C1C20),
            title = { Text("输入自定义播放倍速 (0.25 ~ 4.0)", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = customSpeedInput,
                    onValueChange = { customSpeedInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = customSpeedInput.trim().removeSuffix("x").removeSuffix("X").toFloatOrNull()
                        if (parsed != null) {
                            playbackSpeed = parsed.coerceIn(0.25f, 4.0f)
                            exoPlayer.setPlaybackSpeed(playbackSpeed)
                        }
                        showCustomSpeedDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5CA8FF))
                ) {
                    Text("应用", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomSpeedDialog = false }) {
                    Text("取消", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }
}

/**
 * 1:1 复刻 `1000001519.jpg` 的纤薄蓝轨白圆点进度条（无臃肿上下内边距，彻底消除“下巴”）
 */
@Composable
private fun SlimVideoProgressBar(
    fraction: Float,
    onSeekFraction: (Float) -> Unit,
    highlightRanges: List<Pair<Float, Float>> = emptyList(),
    chapterCapsules: List<ChapterProgressCapsule> = emptyList(),
    isChapterLoopActive: Boolean = false,
    thumbRadiusDp: Float = 7.5f,
    trackHeightDp: Float = 3.2f,
    modifier: Modifier = Modifier
) {
    val currentOnSeekFraction by rememberUpdatedState(onSeekFraction)
    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    currentOnSeekFraction(f)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val f = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    currentOnSeekFraction(f)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rPx = thumbRadiusDp.dp.toPx()
            val thPx = trackHeightDp.dp.toPx()
            val startX = rPx
            val endX = (size.width - rPx).coerceAtLeast(startX + 1f)
            val trackLen = endX - startX
            val cy = size.height * 0.5f
            val curX = startX + fraction.coerceIn(0f, 1f) * trackLen

            if (isChapterLoopActive && chapterCapsules.isNotEmpty()) {
                val capsuleH = 7.dp.toPx()
                val topY = cy - capsuleH / 2f
                val radius = CornerRadius(capsuleH / 2f, capsuleH / 2f)
                val gapPx = 2.dp.toPx()
                chapterCapsules.forEachIndexed { idx, cap ->
                    val rawLeft = startX + cap.startFrac * trackLen
                    val rawRight = startX + cap.endFrac * trackLen
                    val left = (rawLeft + if (idx == 0) 0f else gapPx * 0.5f).coerceIn(startX, endX)
                    val right = (rawRight - if (idx == chapterCapsules.lastIndex) 0f else gapPx * 0.5f).coerceIn(left, endX)
                    val w = (right - left).coerceAtLeast(2.dp.toPx())
                    if (!cap.isSelected) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.20f),
                            topLeft = Offset(left, topY),
                            size = Size(w, capsuleH),
                            cornerRadius = radius
                        )
                    } else {
                        drawRoundRect(
                            color = cap.color.copy(alpha = 0.58f),
                            topLeft = Offset(left, topY),
                            size = Size(w, capsuleH),
                            cornerRadius = radius
                        )
                        if (curX > left) {
                            val playedW = (curX - left).coerceIn(0f, w)
                            drawRoundRect(
                                color = cap.color,
                                topLeft = Offset(left, topY),
                                size = Size(playedW, capsuleH),
                                cornerRadius = radius
                            )
                        }
                    }
                }
            } else {
                // 未播放灰色底轨
                drawLine(
                    color = Color(0xFF787C85),
                    start = Offset(startX, cy),
                    end = Offset(endX, cy),
                    strokeWidth = thPx,
                    cap = StrokeCap.Round
                )
                // 已播放蓝色高亮轨 (`1000001519.jpg`)
                drawLine(
                    color = Color(0xFF2882FF),
                    start = Offset(startX, cy),
                    end = Offset(curX, cy),
                    strokeWidth = thPx,
                    cap = StrokeCap.Round
                )
                // AB 精听保留片段区间标亮（橙绿高亮条，清晰区分保留段与跳过段）
                highlightRanges.forEach { (sFrac, eFrac) ->
                    if (eFrac > sFrac) {
                        val sx = startX + sFrac.coerceIn(0f, 1f) * trackLen
                        val ex = startX + eFrac.coerceIn(0f, 1f) * trackLen
                        drawLine(
                            color = Color(0xFF10B981).copy(alpha = 0.85f),
                            start = Offset(sx, cy),
                            end = Offset(ex, cy),
                            strokeWidth = thPx + 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            // 白色实心圆点拖拽头 (`1000001519.jpg`)
            drawCircle(
                color = Color.White,
                radius = rPx,
                center = Offset(curX, cy)
            )
        }
    }
}

/**
 * 1:1 复刻 `1000001519.jpg` 的圆弧箭头 + 中央数字（`↺10` 回退 10 秒 / `↻15` 前进 15 秒）矢量控件
 */
@Composable
private fun SeekCircularStepIcon(
    seconds: Int,
    isForward: Boolean
) {
    val density = LocalDensity.current
    Canvas(modifier = Modifier.size(30.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.4.dp.toPx()
        val arcPad = 3.5.dp.toPx()
        val arcSize = Size(w - arcPad * 2f, h - arcPad * 2f)

        if (!isForward) {
            // 逆时针圆弧 + 顶部朝左三角形箭头 (`↺10`)
            drawArc(
                color = Color.White,
                startAngle = -75f,
                sweepAngle = -295f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad + 1.dp.toPx()),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            val headPath = Path().apply {
                val tx = w * 0.44f
                val ty = arcPad + 1.dp.toPx()
                moveTo(tx - 5.dp.toPx(), ty)
                lineTo(tx + 2.5.dp.toPx(), ty - 4.2.dp.toPx())
                lineTo(tx + 2.5.dp.toPx(), ty + 4.2.dp.toPx())
                close()
            }
            drawPath(headPath, color = Color.White)
        } else {
            // 顺时针圆弧 + 顶部朝右三角形箭头 (`↻15`)
            drawArc(
                color = Color.White,
                startAngle = -105f,
                sweepAngle = 295f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad + 1.dp.toPx()),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            val headPath = Path().apply {
                val tx = w * 0.56f
                val ty = arcPad + 1.dp.toPx()
                moveTo(tx + 5.dp.toPx(), ty)
                lineTo(tx - 2.5.dp.toPx(), ty - 4.2.dp.toPx())
                lineTo(tx - 2.5.dp.toPx(), ty + 4.2.dp.toPx())
                close()
            }
            drawPath(headPath, color = Color.White)
        }

        // 中央白色数字 (`10` / `15`)
        drawContext.canvas.nativeCanvas.apply {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 9.5f * density.density
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                textAlign = android.graphics.Paint.Align.CENTER
            }
            drawText(seconds.toString(), w * 0.5f, h * 0.64f, paint)
        }
    }
}

/**
 * 1:1 复刻 `1000001526.jpg` 的取景框相机截图图标
 */
@Composable
private fun PlayerViewfinderCameraIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        val cLen = w * 0.22f
        val col = Color.White

        // 四角取景框
        drawLine(col, Offset(0f, 0f), Offset(cLen, 0f), sw, StrokeCap.Round)
        drawLine(col, Offset(0f, 0f), Offset(0f, cLen), sw, StrokeCap.Round)
        drawLine(col, Offset(w, 0f), Offset(w - cLen, 0f), sw, StrokeCap.Round)
        drawLine(col, Offset(w, 0f), Offset(w, cLen), sw, StrokeCap.Round)
        drawLine(col, Offset(0f, h), Offset(cLen, h), sw, StrokeCap.Round)
        drawLine(col, Offset(0f, h), Offset(0f, h - cLen), sw, StrokeCap.Round)
        drawLine(col, Offset(w, h), Offset(w - cLen, h), sw, StrokeCap.Round)
        drawLine(col, Offset(w, h), Offset(w, h - cLen), sw, StrokeCap.Round)

        // 中央相机轮廓与镜头圆
        drawRoundRect(
            color = col,
            topLeft = Offset(w * 0.22f, h * 0.28f),
            size = Size(w * 0.56f, h * 0.46f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = sw * 0.9f)
        )
        drawCircle(
            color = col,
            radius = w * 0.12f,
            center = Offset(w * 0.5f, h * 0.51f),
            style = Stroke(width = sw * 0.85f)
        )
    }
}

/**
 * 1:1 复刻 `1000001529.jpg` 的带节点白点倍速滑杆 (`0.25x ~ 4.0x`)
 */
@Composable
private fun SteppedSpeedSlider(
    speed: Float,
    stops: List<Float>,
    onSpeedChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    fun speedToFraction(s: Float): Float {
        return ((s - 0.25f) / (4.0f - 0.25f)).coerceIn(0f, 1f)
    }

    fun fractionToSpeed(f: Float): Float {
        val raw = 0.25f + f.coerceIn(0f, 1f) * (4.0f - 0.25f)
        val nearestStop = stops.minByOrNull { abs(it - raw) } ?: raw
        return if (abs(nearestStop - raw) < 0.08f) {
            nearestStop
        } else {
            ((raw * 20f).roundToInt() / 20f).coerceIn(0.25f, 4.0f)
        }
    }

    val currentOnSpeedChanged by rememberUpdatedState(onSpeedChanged)
    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = offset.x / size.width.toFloat().coerceAtLeast(1f)
                    currentOnSpeedChanged(fractionToSpeed(f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val f = change.position.x / size.width.toFloat().coerceAtLeast(1f)
                    currentOnSpeedChanged(fractionToSpeed(f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 10.dp.toPx()
            val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
            val cy = size.height * 0.5f

            drawLine(
                color = Color(0xFF42434A),
                start = Offset(pad, cy),
                end = Offset(pad + trackW, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )

            // 绘制每个节点白点
            stops.forEach { stopVal ->
                val sx = pad + speedToFraction(stopVal) * trackW
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 2.4.dp.toPx(),
                    center = Offset(sx, cy)
                )
            }

            // 当前倍速大白球
            val thumbX = pad + speedToFraction(speed) * trackW
            drawCircle(
                color = Color.White,
                radius = 8.5.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}

/**
 * 1:1 复刻 `1000001530.jpg` 的圆形线框菜单项
 */
@Composable
private fun PlayerMoreCircleItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (highlighted) Color(0xFF3B82F6).copy(alpha = 0.2f) else Color.Transparent)
                .border(1.dp, if (highlighted) Color(0xFF60A5FA) else Color(0xFF383842), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) Color(0xFF60A5FA) else Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            color = if (highlighted) Color(0xFF93C5FD) else Color.White,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun extractDetailedMediaInfo(
    item: FileItem,
    fallbackW: Int,
    fallbackH: Int,
    fallbackDurMs: Long,
    vCodecFromPlayer: String,
    fpsFromPlayer: Float,
    aInfoFromPlayer: String
): DetailedMediaInfo {
    val actualFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(item.path))
    var w = fallbackW
    var h = fallbackH
    var durMs = fallbackDurMs
    var bitrateBps = 0L
    val vCodec = vCodecFromPlayer
    var fps = fpsFromPlayer
    val aInfo = aInfoFromPlayer

    val retriever = MediaMetadataRetriever()
    runCatching {
        retriever.setDataSource(actualFile.absolutePath)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.let { if (it > 0) w = it }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.let { if (it > 0) h = it }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { if (it > 0) durMs = it }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { if (it > 0) bitrateBps = it }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()?.let { if (it > 0f && fps <= 0f) fps = it }
    }
    runCatching { retriever.release() }

    val maxDim = max(w, h)
    val badge = when {
        maxDim >= 3800 -> "${maxDim}P"
        maxDim >= 2500 -> "2160P"
        maxDim >= 1900 -> "1080P"
        maxDim >= 1200 -> "720P"
        else -> "${maxDim}P"
    }
    val bitrateStr = if (bitrateBps > 0) {
        String.format(Locale.US, "%.2f Mbps", bitrateBps / 1_000_000f)
    } else "自适应码率"
    val fpsStr = if (fps > 0f) String.format(Locale.US, "%.1f fps", fps) else "标准帧率"

    return DetailedMediaInfo(
        fileName = NioPrivilegeArchiveProvider.cleanDisplayPath(item.name),
        filePath = NioPrivilegeArchiveProvider.cleanDisplayPath(item.path),
        fileSizeStr = formatReadableBytes(actualFile.length().takeIf { it > 0L } ?: item.sizeBytes),
        durationStr = formatPlayerTime(durMs),
        resolutionStr = "$w × $h ($badge)",
        resolutionBadge = badge,
        videoCodec = vCodec,
        frameRateStr = fpsStr,
        bitrateStr = bitrateStr,
        audioInfoStr = aInfo
    )
}

private fun captureVideoFrameToGallery(context: Context, videoPath: String, timeUs: Long): File? {
    val actualFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(videoPath))
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(actualFile.absolutePath)
        val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots").apply { mkdirs() }
        val out = File(dir, "GMY_视频截图_${System.currentTimeMillis() % 100000}.png")
        FileOutputStream(out).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }
        bmp.recycle()
        MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf("image/png"), null)
        out
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

package com.gmy.exploremanager.feature.music

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.ui.ShareChoiceBottomSheet
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

internal data class QuickToolConfig(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val customMinutes: Int = 0
)

private data class MusicPlayerInkPalette(
    val isDark: Boolean,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val spectrumColor: Color,
    val accentBlue: Color
)

private val DarkMusicInkPalette = MusicPlayerInkPalette(
    isDark = true,
    inkPrimary = Color.White,
    inkSecondary = Color.White.copy(alpha = 0.65f),
    cardBg = Color.White.copy(alpha = 0.08f),
    cardBorder = Color.White.copy(alpha = 0.12f),
    spectrumColor = Color.White,
    accentBlue = Color(0xFF3B82F6)
)

private val LightMusicInkPalette = MusicPlayerInkPalette(
    isDark = false,
    inkPrimary = Color(0xFF141824),
    inkSecondary = Color(0xFF5A6478),
    cardBg = Color.White.copy(alpha = 0.78f),
    cardBorder = Color(0x18141824),
    spectrumColor = Color(0xFF2E5490),
    accentBlue = Color(0xFF2563EB)
)

private val LocalMusicPlayerInk = staticCompositionLocalOf { DarkMusicInkPalette }

private object QuickToolsPrefs {
    private const val PREFS = "gmy_music_quick_tools_v2"
    private const val KEY_IDS = "enabled_ids"

    val builtInTools = listOf(
        QuickToolConfig("sleep_timer", "定时关闭", Icons.Default.Timer),
        QuickToolConfig("audio_fx", "音效均衡", Icons.Default.Equalizer),
        QuickToolConfig("speed_pitch", "倍速/音调", Icons.Default.Speed),
        QuickToolConfig("dir_lyrics", "搜本目录歌词", Icons.Default.Lyrics),
        QuickToolConfig("paste_lyrics", "粘贴挂载歌词", Icons.Default.ContentPaste),
        QuickToolConfig("vinyl_style", "播放器样式", Icons.Default.Album),
        QuickToolConfig("locate_file", "文件位置", Icons.Default.FolderOpen),
        QuickToolConfig("share_audio", "分享音频", Icons.Default.Share)
    )

    val defaultIds = listOf(
        "sleep_timer", "audio_fx", "speed_pitch", "dir_lyrics",
        "paste_lyrics", "vinyl_style", "locate_file", "share_audio"
    )

    fun loadIds(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_IDS, null)
            ?: return defaultIds
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { defaultIds }
    }

    fun saveIds(context: Context, ids: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_IDS, ids.joinToString(",")).apply()
    }
}

@Composable
fun GmyMusicPlayerScreenHost(
    fileItem: FileItem,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit,
    onLocateInFolder: (File) -> Unit = {},
    seedPlaylist: List<FileItem> = emptyList(),
    initialPositionMs: Long = 0L,
    initialPlaybackSpeed: Float = 1.0f,
    onSwitchToVideo: ((FileItem, Long, Float) -> Unit)? = null
) {
    val context = LocalContext.current
    var resolvedInitialSong by remember(fileItem.path) { mutableStateOf(fileItem.toQuickSongItem()) }
    var resolvedPlaylist by remember(fileItem.path) {
        mutableStateOf(
            if (seedPlaylist.isNotEmpty()) seedPlaylist.map { it.toQuickSongItem() }
            else listOf(fileItem.toQuickSongItem())
        )
    }

    LaunchedEffect(fileItem.path) {
        val fullSong = resolveSongDetails(context, fileItem)
        val queue = collectLocalPlaylist(context, fileItem, seedPlaylist).map { item ->
            if (item.path == fullSong.path) fullSong else item
        }
        resolvedInitialSong = fullSong
        resolvedPlaylist = queue.ifEmpty { listOf(fullSong) }
    }

    GmyMusicPlayerScreen(
        initialSong = resolvedInitialSong,
        playlist = resolvedPlaylist,
        onBack = onBack,
        onShareViaLocalSend = onShareViaLocalSend,
        onLocateInFolder = onLocateInFolder,
        initialPositionMs = initialPositionMs,
        initialPlaybackSpeed = initialPlaybackSpeed,
        onSwitchToVideo = onSwitchToVideo
    )
}

/**
 * 100% 单机离线 4 层酷狗风音乐播放器：
 * - 第 1 层：半露抽屉式常用工具面板 + 自定义编辑
 * - 第 2 层（默认）：缩小版方形封套 + 右侧半露旋转胶片（>=50% 露出）+ 白色频谱动画 + A-B 复读 + 互斥播放模式 + 右下角纯图标队列
 * - 第 3 层：多格式同步歌词（同目录搜索 / 粘贴挂载 / 字号调节）
 * - 第 4 层：歌曲相关详细信息 + 纯本机我的播放统计
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GmyMusicPlayerScreen(
    initialSong: GmySongItem?,
    playlist: List<GmySongItem>,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit = {},
    onLocateInFolder: (File) -> Unit = {},
    initialPositionMs: Long = 0L,
    initialPlaybackSpeed: Float = 1.0f,
    onSwitchToVideo: ((FileItem, Long, Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val queueState = remember { mutableStateListOf<GmySongItem>() }
    LaunchedEffect(playlist, initialSong?.path) {
        val merged = if (playlist.isNotEmpty()) playlist else listOfNotNull(initialSong)
        if (merged.isNotEmpty()) {
            queueState.clear()
            queueState.addAll(merged)
        }
    }

    var currentSong by remember(initialSong?.path) { mutableStateOf(initialSong ?: playlist.firstOrNull()) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf((initialSong?.durationMs ?: 1L).coerceAtLeast(1L)) }
    var unifiedPlayMode by remember { mutableIntStateOf(GmyMusicController.unifiedPlayMode) }

    var albumBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var spatialBlurBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var backdropColors by remember { mutableStateOf(extractBackdropColors(null)) }
    val animAccent by animateColorAsState(backdropColors.accentColor, tween(450), label = "vinyl_accent")

    GmySlrcSettings.init(context)
    var slrcDocument by remember { mutableStateOf<SlrcDocument?>(null) }
    var slrcTrMode by remember { mutableStateOf(GmySlrcSettings.translationMode) }
    var slrcShowTimestamp by remember { mutableStateOf(GmySlrcSettings.showTimestamp) }
    var slrcShowSpeaker by remember { mutableStateOf(GmySlrcSettings.showSpeaker) }
    var slrcShowVocab by remember { mutableStateOf(GmySlrcSettings.showVocabHighlight) }
    var slrcShowPhrase by remember { mutableStateOf(GmySlrcSettings.showPhraseUnderline) }
    var slrcShowGrammar by remember { mutableStateOf(GmySlrcSettings.showGrammarPrompt) }
    var peekExpandedIds by remember(currentSong?.path) { mutableStateOf<Set<Int>>(emptySet()) }
    var lyricLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricMeta by remember { mutableStateOf(LyricMeta()) }
    var lyricFontSp by remember { mutableIntStateOf(17) }
    var dirLyricCandidates by remember { mutableStateOf<List<DirectoryLyricCandidate>>(emptyList()) }

    var showDirLyricsSheet by remember { mutableStateOf(false) }
    var showPasteLyricDialog by remember { mutableStateOf(false) }
    var showMoreMenuSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showPlayerStyleSheet by remember { mutableStateOf(false) }
    var showLyricSettingsSheet by remember { mutableStateOf(false) }
    var showAudioFxSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showToolsEditorSheet by remember { mutableStateOf(false) }
    var showChapterManagerSheet by remember { mutableStateOf(false) }

    var chapterConfig by remember(currentSong?.path, slrcDocument?.chapters?.size) {
        val chapters = slrcDocument?.chapters.orEmpty()
        val songPath = currentSong?.path.orEmpty()
        val keyDur = (slrcDocument?.meta?.durationMs ?: 0L).takeIf { it > 0L } ?: durationMs
        mutableStateOf(
            if (songPath.isNotBlank() && chapters.isNotEmpty()) {
                SlrcChapterPrefsStore.load(context, songPath, keyDur, chapters)
            } else {
                SlrcChapterUiConfig(isChapterLoopEnabled = false)
            }
        )
    }

    val effectiveChapterIntervals = remember(slrcDocument, chapterConfig) {
        val chapters = slrcDocument?.chapters.orEmpty()
        if (chapters.isEmpty() || !chapterConfig.isChapterLoopEnabled) emptyList()
        else computeEffectiveIntervals(chapters, chapterConfig.selectedChapterIds, chapterConfig.preRollOffsetMs)
    }
    val chapterCapsules = remember(slrcDocument, chapterConfig, durationMs) {
        val chapters = slrcDocument?.chapters.orEmpty()
        val totalDur = durationMs.takeIf { it > 100L } ?: (slrcDocument?.meta?.durationMs ?: 0L)
        if (chapters.isEmpty() || !chapterConfig.isChapterLoopEnabled || totalDur <= 0L) emptyList()
        else buildProgressChapterCapsules(chapters, chapterConfig.selectedChapterIds, totalDur)
    }
    val dimmedSegmentIds = remember(slrcDocument, chapterConfig) {
        computeDimmedSegmentIds(slrcDocument, chapterConfig)
    }

    fun updateChapterConfig(next: SlrcChapterUiConfig) {
        chapterConfig = next
        val songPath = currentSong?.path.orEmpty()
        val chapters = slrcDocument?.chapters.orEmpty()
        if (songPath.isNotBlank() && chapters.isNotEmpty()) {
            val keyDur = (slrcDocument?.meta?.durationMs ?: 0L).takeIf { it > 0L } ?: durationMs
            SlrcChapterPrefsStore.save(context, songPath, keyDur, next)
        }
    }

    LaunchedEffect(chapterConfig, effectiveChapterIntervals) {
        val hasChapters = slrcDocument?.chapters?.isNotEmpty() == true
        GmyMusicController.updateActiveChapters(
            enabled = hasChapters && chapterConfig.isChapterLoopEnabled,
            intervals = effectiveChapterIntervals
        )
    }

    var isLyricsMultiSelect by remember { mutableStateOf(false) }
    var selectedLyricIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var lyricFlashIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var lyricFlashNonce by remember { mutableIntStateOf(0) }

    val currentLyricIndex by remember {
        derivedStateOf {
            if (lyricLines.isEmpty()) -1
            else lyricLines.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
        }
    }

    var playCount by remember { mutableIntStateOf(0) }
    var firstPlayedMs by remember { mutableLongStateOf(0L) }
    var lastPlayedMs by remember { mutableLongStateOf(0L) }
    var trend7Days by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var recentPlayedSongs by remember { mutableStateOf<List<GmySongItem>>(emptyList()) }

    var activeEqPreset by remember { mutableStateOf(GmyAudioEffectsManager.currentPreset) }
    var bassStrength by remember { mutableIntStateOf(GmyAudioEffectsManager.bassStrength) }
    var playbackSpeed by remember(initialSong?.path, initialPlaybackSpeed) {
        mutableFloatStateOf(initialPlaybackSpeed)
    }
    var playbackPitch by remember { mutableFloatStateOf(1.0f) }

    val enabledToolIds = remember { mutableStateListOf<String>().apply { addAll(QuickToolsPrefs.loadIds(context)) } }
    var pendingShareFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            GmyMusicController.statusBarLyricsEnabled = true
            GmyMusicController.updateLiveLyricOverlays(context, positionMs)
            toastMsg = "已开启状态栏歌词"
        } else {
            toastMsg = "需要通知权限才能在状态栏显示歌词"
        }
    }

    val pagerState = rememberPagerState(initialPage = 1) { 4 }

    LaunchedEffect(pagerState.currentPage, currentSong?.path, lyricLines.size) {
        if (pagerState.currentPage != 2 || lyricLines.isEmpty()) {
            isLyricsMultiSelect = false
            selectedLyricIndices = emptySet()
        }
    }

    BackHandler(enabled = isLyricsMultiSelect && pagerState.currentPage == 2) {
        isLyricsMultiSelect = false
        selectedLyricIndices = emptySet()
    }

    fun copyLyricIndicesSilently(
        indices: Set<Int>,
        effectivePeekIds: Set<Int> = peekExpandedIds
    ) {
        val segs = slrcDocument?.segments
        val text = if (!segs.isNullOrEmpty()) {
            indices.sorted().mapNotNull { segs.getOrNull(it) }.joinToString("\n") { seg ->
                buildVisibleSegmentCopyText(seg, slrcTrMode, effectivePeekIds)
            }.trim()
        } else {
            indices.sorted().mapNotNull { lyricLines.getOrNull(it) }.joinToString("\n") { line ->
                val main = line.text.trim()
                val trans = line.translation.trim()
                val showTr = when (slrcTrMode) {
                    SlrcTranslationMode.PURE_EN -> false
                    SlrcTranslationMode.BILINGUAL -> true
                    SlrcTranslationMode.PEEK -> false
                }
                if (showTr && trans.isNotEmpty()) "$main\n$trans" else main
            }.trim()
        }
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("GMY_LYRICS", text))
        lyricFlashIndices = indices
        lyricFlashNonce++
    }

    // 胶片旋转与真实音频 FFT 频谱律动时钟
    var discRotation by remember { mutableFloatStateOf(0f) }
    val spectrumFrontBands = remember { FloatArray(GmyMusicSpectrumAnalyzer.BAND_COUNT) }
    val spectrumBackBands = remember { FloatArray(GmyMusicSpectrumAnalyzer.BAND_COUNT) }
    var spectrumFrameTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPlaying) {
        var lastNanos = System.nanoTime()
        while (isActive) {
            var keepRunning = isPlaying
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                if (isPlaying) {
                    discRotation = (discRotation + 22f * dt) % 360f
                }
                val activeSpectrum = GmyMusicSpectrumAnalyzer.sampleSpectrumFrame(
                    isPlaying = isPlaying,
                    dtSec = dt,
                    outFront = spectrumFrontBands,
                    outBack = spectrumBackBands
                )
                spectrumFrameTick++
                keepRunning = isPlaying || activeSpectrum
            }
            if (!keepRunning) break
        }
    }

    // 加载封面、空间分色模糊背景、ID3标签、歌词与本机统计
    LaunchedEffect(currentSong?.path) {
        val song = currentSong ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val full = if (song.bitrateKbps == 0 && song.year.isEmpty()) {
                resolveSongDetails(context, FileItem(song.path, File(song.path).name, false, song.fileSizeBytes, song.lastModified))
            } else song
            currentSong = full

            val rawBmp = loadEmbeddedArtBitmap(full.path) ?: loadAlbumArtBitmap(context, full.albumId)
            val trimmedBmp = rawBmp?.let { trimCoverLetterbox(it) }
            val blurBmp = trimmedBmp?.let { createSpatialBlurredBackdrop(it) }

            albumBitmap = trimmedBmp
            spatialBlurBitmap = blurBmp
            backdropColors = extractBackdropColors(trimmedBmp)
            GmyMusicController.activeSongState = full
            GmyMusicController.activeAlbumBitmapState = trimmedBmp

            dirLyricCandidates = GmyLyricParser.findDirectoryLyricCandidates(full.path)
            val loaded = GmyLyricParser.loadUnifiedTranscript(context, full.path, full.title)
            slrcDocument = loaded.first
            lyricLines = loaded.second
            lyricMeta = loaded.third
            GmyMusicController.activeLyricsState = loaded.second

            playCount = GmyPlayStatsStore.getPlayCount(context, full.path)
            firstPlayedMs = GmyPlayStatsStore.getFirstPlayedMs(context, full.path)
            lastPlayedMs = GmyPlayStatsStore.getLastPlayedMs(context, full.path)
            trend7Days = GmyPlayStatsStore.getLast7DaysTrend(context, full.path)
            recentPlayedSongs = GmyPlayStatsStore.getRecentPlayedPaths(context).map { p ->
                val f = File(p)
                queueState.firstOrNull { it.path == p } ?: FileItem(p, f.name, false, f.length(), f.lastModified()).toQuickSongItem()
            }
        }
    }

    LaunchedEffect(Unit) {
        GmyMusicController.connect(context) { ctrl ->
            val targetList = queueState.toList()
            val idx = targetList.indexOfFirst { it.path == currentSong?.path }.coerceAtLeast(0)
            if (targetList.isNotEmpty()) {
                val switched = GmyMusicController.setPlaylistOrFocus(
                    songs = targetList,
                    startIndex = idx,
                    initialPositionMs = initialPositionMs,
                    forceSeekInitialPos = initialPositionMs > 0L
                )
                if (initialPlaybackSpeed != 1.0f) {
                    playbackSpeed = initialPlaybackSpeed
                    GmyMusicController.setPlaybackSpeedAndPitch(initialPlaybackSpeed, playbackPitch)
                }
                if (switched) {
                    val activePath = targetList[idx].path
                    GmyPlayStatsStore.recordPlay(context, activePath)
                    playCount = GmyPlayStatsStore.getPlayCount(context, activePath)
                    trend7Days = GmyPlayStatsStore.getLast7DaysTrend(context, activePath)
                }
            }
            isPlaying = ctrl.isPlaying
            unifiedPlayMode = GmyMusicController.unifiedPlayMode
            positionMs = ctrl.currentPosition.coerceAtLeast(0L)
            if (ctrl.duration > 0L) durationMs = ctrl.duration
        }

        while (isActive) {
            val ctrl = GmyMusicController.controller
            if (ctrl != null) {
                isPlaying = ctrl.isPlaying
                positionMs = ctrl.currentPosition.coerceAtLeast(0L)
                if (ctrl.duration > 0L) durationMs = ctrl.duration
                GmyMusicController.currentPosMsState = positionMs
                GmyMusicController.durationMsState = durationMs

                // A-B 复读跳转（手动 AB 复读激活时临时挂起章节跳播，关闭 AB 后自动恢复）
                val a = GmyMusicController.abStartMs
                val b = GmyMusicController.abEndMs
                val isManualAbActive = a != null && b != null && b > a + 300L
                if (isManualAbActive && positionMs >= b!! && isPlaying) {
                    ctrl.seekTo(a!!)
                    positionMs = a
                } else if (GmyMusicController.activeChapterLoopEnabled &&
                    GmyMusicController.activeEffectiveIntervals.isNotEmpty() &&
                    isPlaying
                ) {
                    val jumpMs = GmyMusicController.chapterJumpEvaluator.evaluateJumpMs(
                        currentPosMs = positionMs,
                        isPlaying = true,
                        isManualAbActive = isManualAbActive,
                        intervals = GmyMusicController.activeEffectiveIntervals
                    )
                    if (jumpMs != null) {
                        ctrl.seekTo(jumpMs)
                        positionMs = jumpMs
                    }
                }

                val mediaId = ctrl.currentMediaItem?.mediaId
                if (!mediaId.isNullOrBlank() && mediaId != currentSong?.path) {
                    val matched = queueState.firstOrNull { it.path == mediaId }
                    if (matched != null) {
                        currentSong = matched
                        GmyMusicController.clearAbRepeat(closePanel = false)
                        GmyPlayStatsStore.recordPlay(context, matched.path)
                    }
                }
            }
            val isChapterActiveNow = GmyMusicController.activeChapterLoopEnabled &&
                GmyMusicController.activeEffectiveIntervals.isNotEmpty() &&
                isPlaying
            delay(if (isChapterActiveNow || (pagerState.currentPage == 2 && isPlaying)) 50L else 180L)
        }
    }

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(2200)
            toastMsg = null
        }
    }

    val openShareSheet: () -> Unit = {
        currentSong?.path?.let { p ->
            val f = File(p)
            if (f.exists()) pendingShareFiles = listOf(f)
        }
    }

    val toggleDesktopLyrics: () -> Unit = {
        if (GmyMusicController.desktopLyricsEnabled) {
            GmyMusicController.desktopLyricsEnabled = false
            GmyMusicLyricsOverlayManager.hideDesktopLyrics(context)
            toastMsg = "已关闭桌面歌词"
        } else if (!GmyMusicLyricsOverlayManager.canDrawOverlay(context)) {
            toastMsg = "请先授予悬浮窗权限以开启桌面歌词"
            GmyMusicLyricsOverlayManager.openOverlayPermissionSettings(context)
        } else {
            GmyMusicController.desktopLyricsEnabled = true
            GmyMusicController.updateLiveLyricOverlays(context, positionMs)
            toastMsg = "已开启桌面歌词（可拖动位置）"
        }
    }

    val toggleStatusBarLyrics: () -> Unit = {
        if (GmyMusicController.statusBarLyricsEnabled) {
            GmyMusicController.statusBarLyricsEnabled = false
            GmyMusicLyricsOverlayManager.hideStatusBarLyrics(context)
            toastMsg = "已关闭状态栏歌词"
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !GmyMusicLyricsOverlayManager.hasPostNotificationPermission(context)) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            GmyMusicController.statusBarLyricsEnabled = true
            GmyMusicController.updateLiveLyricOverlays(context, positionMs)
            toastMsg = "已开启状态栏实时歌词"
        }
    }

    val handleQuickTool: (QuickToolConfig) -> Unit = { tool ->
        when {
            tool.id == "sleep_timer" -> showSleepTimerSheet = true
            tool.id == "audio_fx" || tool.id == "speed_pitch" -> showAudioFxSheet = true
            tool.id == "dir_lyrics" -> showDirLyricsSheet = true
            tool.id == "paste_lyrics" -> showPasteLyricDialog = true
            tool.id == "vinyl_style" -> showPlayerStyleSheet = true
            tool.id == "locate_file" -> {
                currentSong?.path?.let { p -> File(p).parentFile?.let { onLocateInFolder(it) } }
            }
            tool.id == "share_audio" -> openShareSheet()
            tool.id.startsWith("custom_timer_") -> {
                GmyMusicController.setSleepTimer(tool.customMinutes)
                toastMsg = "已设置 ${tool.customMinutes} 分钟后定时关闭"
            }
        }
    }

    val gmyPalette = LocalGmyPalette.current
    val playerInk = remember(gmyPalette.isDark) {
        if (gmyPalette.isDark) DarkMusicInkPalette else LightMusicInkPalette
    }

    CompositionLocalProvider(LocalMusicPlayerInk provides playerInk) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (gmyPalette.isDark) Color(0xFF0E0D0F) else Color(0xFFF6F8FC))
    ) {
        // 空间分色模糊背景（白天模式采用明亮通透磨砂玻璃，黑夜模式维持深邃暗角光影）
        val bgBlur = spatialBlurBitmap
        if (bgBlur != null) {
            Image(
                bitmap = bgBlur.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (gmyPalette.isDark) {
                                listOf(
                                    Color.Black.copy(alpha = 0.10f),
                                    Color.Black.copy(alpha = 0.14f),
                                    Color.Black.copy(alpha = 0.46f)
                                )
                            } else {
                                listOf(
                                    Color(0xFFF6F8FC).copy(alpha = 0.78f),
                                    Color(0xFFF2F5FB).copy(alpha = 0.72f),
                                    Color(0xFFEDF1F8).copy(alpha = 0.88f)
                                )
                            }
                        )
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            if (gmyPalette.isDark) listOf(Color(0xFF282226), Color(0xFF141215))
                            else listOf(Color(0xFFF7F9FD), Color(0xFFEAEFF8))
                        )
                    )
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // ── 顶部栏（歌词页进入多选时原位变为：全选 | 已选X句 | 复制 | 取消） ──
            if (pagerState.currentPage == 2 && isLyricsMultiSelect && lyricLines.isNotEmpty()) {
                val allSelected = selectedLyricIndices.size == lyricLines.size
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = playerInk.cardBg,
                        border = BorderStroke(0.8.dp, playerInk.cardBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                selectedLyricIndices = if (allSelected) emptySet() else lyricLines.indices.toSet()
                            }
                    ) {
                        Text(
                            text = if (allSelected) "取消全选" else "全选",
                            color = playerInk.inkPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }

                    Text(
                        text = "已选 ${selectedLyricIndices.size} 句",
                        color = playerInk.inkPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val hasSelected = selectedLyricIndices.isNotEmpty()
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (hasSelected) playerInk.accentBlue else playerInk.cardBg,
                            border = BorderStroke(0.8.dp, if (hasSelected) playerInk.accentBlue else playerInk.cardBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(enabled = hasSelected) {
                                    val copied = selectedLyricIndices
                                    isLyricsMultiSelect = false
                                    selectedLyricIndices = emptySet()
                                    copyLyricIndicesSilently(copied)
                                }
                        ) {
                            Text(
                                text = "复制",
                                color = if (hasSelected) Color.White else playerInk.inkSecondary.copy(alpha = 0.5f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = playerInk.cardBg,
                            border = BorderStroke(0.8.dp, playerInk.cardBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    isLyricsMultiSelect = false
                                    selectedLyricIndices = emptySet()
                                }
                        ) {
                            Text(
                                text = "取消",
                                color = playerInk.inkPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    IconButton(
                        onClick = {
                            GmyMusicController.isMiniBarVisible = true
                            onBack()
                        },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, "收起", tint = playerInk.inkPrimary, modifier = Modifier.size(30.dp))
                    }

                    if (pagerState.currentPage == 3) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Text("歌曲相关", color = playerInk.inkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            FourDotsIndicator(currentPage = 3, onDotClick = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } })
                        }
                    } else {
                        Box(modifier = Modifier.align(Alignment.Center)) {
                            FourDotsIndicator(
                                currentPage = pagerState.currentPage,
                                onDotClick = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        val activeIsVideo = currentSong?.path?.let { isVideoMediaFile(it) } == true
                        if (activeIsVideo && onSwitchToVideo != null) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = playerInk.cardBg,
                                border = BorderStroke(0.8.dp, playerInk.cardBorder),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        val song = currentSong ?: return@clickable
                                        val curPos = GmyMusicController.controller?.currentPosition?.coerceAtLeast(0L) ?: positionMs
                                        val curSpd = playbackSpeed
                                        GmyMusicController.dismissMiniPlayer(context)
                                        val f = File(song.path)
                                        onSwitchToVideo(
                                            FileItem(
                                                path = song.path,
                                                name = f.name,
                                                isDirectory = false,
                                                sizeBytes = song.fileSizeBytes.takeIf { it > 0L } ?: f.length(),
                                                lastModified = song.lastModified.takeIf { it > 0L } ?: f.lastModified(),
                                                extension = f.extension.lowercase(),
                                                category = com.gmy.exploremanager.core.model.StorageCategory.VIDEO
                                            ),
                                            curPos,
                                            curSpd
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OndemandVideo,
                                        contentDescription = "切回视频",
                                        tint = playerInk.inkPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("视频", color = playerInk.inkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        if (pagerState.currentPage == 2 && lyricLines.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = playerInk.cardBg,
                                border = BorderStroke(0.8.dp, playerInk.cardBorder),
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        isLyricsMultiSelect = true
                                        selectedLyricIndices = emptySet()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Checklist,
                                        contentDescription = "多选歌词",
                                        tint = playerInk.inkPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "多选",
                                        color = playerInk.inkPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        IconButton(onClick = openShareSheet) {
                            Icon(Icons.Default.Share, "本地分享", tint = playerInk.inkPrimary.copy(alpha = 0.9f), modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }

            toastMsg?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (gmyPalette.isDark) Color.Black.copy(alpha = 0.58f) else Color.White.copy(alpha = 0.92f),
                    border = if (!gmyPalette.isDark) BorderStroke(0.6.dp, playerInk.cardBorder) else null,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp)
                ) {
                    Text(msg, color = Color(0xFFD97706), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp))
                }
            }

            // ── 4 层分页区 ───────────────────────────────────────────────────
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> QuickToolsDrawerPage(
                        song = currentSong,
                        albumBitmap = albumBitmap,
                        enabledToolIds = enabledToolIds,
                        sleepTimerMin = GmyMusicController.sleepTimerMinutes,
                        activeEqPreset = activeEqPreset,
                        playbackSpeed = playbackSpeed,
                        onToolClick = handleQuickTool,
                        onRemoveTool = { id ->
                            if (enabledToolIds.size > 1) {
                                enabledToolIds.remove(id)
                                QuickToolsPrefs.saveIds(context, enabledToolIds)
                            }
                        },
                        onOpenEditor = { showToolsEditorSheet = true },
                        onPeekTap = { scope.launch { pagerState.animateScrollToPage(1) } }
                    )
                    1 -> VinylMainPlayerPage(
                        song = currentSong,
                        albumBitmap = albumBitmap,
                        discRotation = discRotation,
                        spectrumFrontBands = spectrumFrontBands,
                        spectrumBackBands = spectrumBackBands,
                        spectrumFrameTick = spectrumFrameTick,
                        vinylAccent = animAccent,
                        visualStyle = GmyMusicController.visualStyle,
                        showSpectrumAnim = GmyMusicController.showSpectrumAnim,
                        lyricLines = lyricLines,
                        currentLyricIndex = currentLyricIndex,
                        eqActive = activeEqPreset != GmyAudioEffectsManager.EqPreset.ORIGINAL || bassStrength > 0,
                        playbackSpeed = playbackSpeed,
                        abActive = GmyMusicController.abStartMs != null || GmyMusicController.abEndMs != null,
                        abStartMs = GmyMusicController.abStartMs,
                        abEndMs = GmyMusicController.abEndMs,
                        onJumpToLyrics = { scope.launch { pagerState.animateScrollToPage(2) } }
                    )
                    2 -> LyricsFullPage(
                        song = currentSong,
                        slrcDocument = slrcDocument,
                        lyricLines = lyricLines,
                        lyricMeta = lyricMeta,
                        currentIndex = currentLyricIndex,
                        positionMs = positionMs,
                        lyricFontSp = lyricFontSp,
                        translationMode = slrcTrMode,
                        showTimestamp = slrcShowTimestamp,
                        showSpeaker = slrcShowSpeaker,
                        showVocabHighlight = slrcShowVocab,
                        showPhraseUnderline = slrcShowPhrase,
                        showGrammarPrompt = slrcShowGrammar,
                        peekExpandedIds = peekExpandedIds,
                        dimmedSegmentIds = dimmedSegmentIds,
                        eqActive = activeEqPreset != GmyAudioEffectsManager.EqPreset.ORIGINAL,
                        isMultiSelectMode = isLyricsMultiSelect,
                        selectedIndices = selectedLyricIndices,
                        flashIndices = lyricFlashIndices,
                        flashNonce = lyricFlashNonce,
                        onCycleTranslationMode = { slrcTrMode = GmySlrcSettings.cycleTranslationMode(context) },
                        onTogglePeekSegmentId = { segId ->
                            peekExpandedIds = if (segId in peekExpandedIds) {
                                peekExpandedIds - segId
                            } else {
                                peekExpandedIds + segId
                            }
                        },
                        onStartSegmentAbLoop = { aMs, bMs ->
                            GmyMusicController.abStartMs = aMs
                            GmyMusicController.abEndMs = bMs
                            GmyMusicController.seekTo(aMs)
                            toastMsg = "单句 AB 精听 (${GmyLyricParser.formatMs(aMs)} → ${GmyLyricParser.formatMs(bMs)})"
                        },
                        onToggleSelect = { idx ->
                            selectedLyricIndices = if (idx in selectedLyricIndices) {
                                selectedLyricIndices - idx
                            } else {
                                selectedLyricIndices + idx
                            }
                        },
                        onLongPressCopyLine = { idx, nextPeekIds -> copyLyricIndicesSilently(setOf(idx), nextPeekIds) },
                        onSeekTo = { ms -> GmyMusicController.seekTo(ms) },
                        onOpenDirSearch = { showDirLyricsSheet = true },
                        onOpenPasteDialog = { showPasteLyricDialog = true }
                    )
                    3 -> SongDetailsOfflinePage(
                        song = currentSong,
                        albumBitmap = albumBitmap,
                        lyricMeta = lyricMeta,
                        playCount = playCount,
                        firstPlayedMs = firstPlayedMs,
                        lastPlayedMs = lastPlayedMs,
                        trend7Days = trend7Days,
                        onLocateFile = {
                            currentSong?.path?.let { p -> File(p).parentFile?.let { onLocateInFolder(it) } }
                        }
                    )
                }
            }

            // ── 下移后的精简底部控制区（无下方多余「歌词 | 播放队列」文字行，左侧单一循环/随机切换，最右仅放队列图标） ──
            if (pagerState.currentPage != 3) {
                Spacer(Modifier.height(6.dp))
                PlayerTransportControlsV3(
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    unifiedPlayMode = unifiedPlayMode,
                    eqActive = activeEqPreset != GmyAudioEffectsManager.EqPreset.ORIGINAL || bassStrength > 0,
                    speedActive = playbackSpeed != 1.0f || playbackPitch != 1.0f,
                    sleepTimerActive = GmyMusicController.sleepTimerRemainingSec > 0 || GmyMusicController.waitingCurrentSongFinishToStop,
                    isAbOpen = GmyMusicController.isAbPanelOpen,
                    abStartMs = GmyMusicController.abStartMs,
                    abEndMs = GmyMusicController.abEndMs,
                    chapterCapsules = chapterCapsules,
                    isChapterLoopActive = chapterConfig.isChapterLoopEnabled && chapterCapsules.isNotEmpty(),
                    onOpenEq = { showAudioFxSheet = true },
                    onToggleAbPanel = { GmyMusicController.isAbPanelOpen = !GmyMusicController.isAbPanelOpen },
                    onSetPointA = {
                        val cur = positionMs
                        GmyMusicController.abStartMs = cur
                        val curB = GmyMusicController.abEndMs
                        if (curB != null && curB <= cur + 300L) GmyMusicController.abEndMs = null
                        toastMsg = "已设置复读起点 A (${GmyLyricParser.formatMs(cur)})"
                    },
                    onSetPointB = {
                        val cur = positionMs
                        val a = GmyMusicController.abStartMs ?: 0L
                        if (GmyMusicController.abStartMs == null) GmyMusicController.abStartMs = 0L
                        if (cur <= a + 300L) {
                            toastMsg = "终点 B 必须晚于起点 A"
                        } else {
                            GmyMusicController.abEndMs = cur
                            GmyMusicController.seekTo(a)
                            GmyMusicController.isAbPanelOpen = false
                            toastMsg = "开始 A-B 复读 (${GmyLyricParser.formatMs(a)} → ${GmyLyricParser.formatMs(cur)})"
                        }
                    },
                    onCancelAb = {
                        GmyMusicController.clearAbRepeat(closePanel = true)
                        toastMsg = "已取消 A-B 复读"
                    },
                    onOpenSpeed = { showAudioFxSheet = true },
                    onOpenSleepTimer = { showSleepTimerSheet = true },
                    onOpenMoreMenu = { showMoreMenuSheet = true },
                    onSeek = { ms -> GmyMusicController.seekTo(ms) },
                    onCycleUnifiedMode = {
                        unifiedPlayMode = GmyMusicController.cycleUnifiedPlayMode()
                        toastMsg = when (unifiedPlayMode) {
                            1 -> "单曲循环"
                            2 -> "随机播放"
                            else -> "列表循环"
                        }
                    },
                    onPrev = {
                        GmyMusicController.skipPrev()
                        val idx = GmyMusicController.controller?.currentMediaItemIndex ?: -1
                        if (idx in queueState.indices) currentSong = queueState[idx]
                    },
                    onPlayPause = { GmyMusicController.togglePlayPause() },
                    onNext = {
                        GmyMusicController.skipNext()
                        val idx = GmyMusicController.controller?.currentMediaItemIndex ?: -1
                        if (idx in queueState.indices) currentSong = queueState[idx]
                    },
                    onQueueClick = { showQueueSheet = true }
                )
            }
            Spacer(Modifier.navigationBarsPadding().height(6.dp))
        }
    }
    }

    // ── 9 项功能「更多」弹窗 ──────────────────────────────────────────────────
    if (showMoreMenuSheet) {
        MoreActionsBottomSheet(
            context = context,
            isLyricsPage = pagerState.currentPage == 2,
            song = currentSong,
            albumBitmap = albumBitmap,
            sleepTimerRemainingSec = GmyMusicController.sleepTimerRemainingSec,
            visualStyle = GmyMusicController.visualStyle,
            playbackSpeed = playbackSpeed,
            eqActive = activeEqPreset != GmyAudioEffectsManager.EqPreset.ORIGINAL || bassStrength > 0,
            desktopLyricsOn = GmyMusicController.desktopLyricsEnabled,
            statusBarLyricsOn = GmyMusicController.statusBarLyricsEnabled,
            transcriptExpanded = pagerState.currentPage == 2,
            lyricFontSp = lyricFontSp,
            translationMode = slrcTrMode,
            showTimestamp = slrcShowTimestamp,
            showSpeaker = slrcShowSpeaker,
            showVocabHighlight = slrcShowVocab,
            showPhraseUnderline = slrcShowPhrase,
            showGrammarPrompt = slrcShowGrammar,
            onSelectTranslationMode = { mode ->
                slrcTrMode = mode
                GmySlrcSettings.setTranslationMode(context, mode)
            },
            onToggleShowTimestamp = {
                slrcShowTimestamp = !slrcShowTimestamp
                GmySlrcSettings.setShowTimestamp(context, slrcShowTimestamp)
            },
            onToggleShowSpeaker = {
                slrcShowSpeaker = !slrcShowSpeaker
                GmySlrcSettings.setShowSpeaker(context, slrcShowSpeaker)
            },
            onToggleShowVocab = {
                slrcShowVocab = !slrcShowVocab
                GmySlrcSettings.setShowVocabHighlight(context, slrcShowVocab)
            },
            onToggleShowPhrase = {
                slrcShowPhrase = !slrcShowPhrase
                GmySlrcSettings.setShowPhraseUnderline(context, slrcShowPhrase)
            },
            onToggleShowGrammar = {
                slrcShowGrammar = !slrcShowGrammar
                GmySlrcSettings.setShowGrammarPrompt(context, slrcShowGrammar)
            },
            onChangeLyricFontSp = { lyricFontSp = it.coerceIn(10, 22) },
            onOpenDirSearch = { showDirLyricsSheet = true },
            onOpenPasteLyric = { showPasteLyricDialog = true },
            onOpenSleepTimer = { showSleepTimerSheet = true },
            onOpenPlayerStyle = { showPlayerStyleSheet = true },
            onOpenSpeed = { showAudioFxSheet = true },
            onOpenEq = { showAudioFxSheet = true },
            onShare = openShareSheet,
            onOpenSongDetails = { scope.launch { pagerState.animateScrollToPage(3) } },
            onOpenLyricSettings = { showLyricSettingsSheet = true },
            onToggleDesktopLyrics = toggleDesktopLyrics,
            onToggleStatusBarLyrics = toggleStatusBarLyrics,
            onToggleTranscriptExpanded = {
                val targetPage = if (pagerState.currentPage == 2) 1 else 2
                scope.launch { pagerState.animateScrollToPage(targetPage) }
            },
            hasChapters = slrcDocument?.chapters?.isNotEmpty() == true,
            selectedChapterCount = chapterConfig.selectedChapterIds.size,
            totalChapterCount = slrcDocument?.chapters?.size ?: 0,
            isChapterLoopEnabled = chapterConfig.isChapterLoopEnabled,
            onToggleChapterLoop = { enabled ->
                updateChapterConfig(chapterConfig.copy(isChapterLoopEnabled = enabled))
            },
            onOpenChapterManager = { showChapterManagerSheet = true },
            onDismiss = { showMoreMenuSheet = false }
        )
    }

    if (showChapterManagerSheet && slrcDocument?.chapters?.isNotEmpty() == true) {
        SlrcChapterManagerBottomSheet(
            chapters = slrcDocument!!.chapters,
            config = chapterConfig,
            onUpdateConfig = { next -> updateChapterConfig(next) },
            onSeekToChapter = { targetMs ->
                GmyMusicController.seekTo(targetMs)
                positionMs = targetMs
            },
            onDismiss = { showChapterManagerSheet = false }
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerBottomSheet(
            selectedPresetMinutes = GmyMusicController.sleepTimerMinutes,
            remainingSec = GmyMusicController.sleepTimerRemainingSec,
            closeAppOnEnd = GmyMusicController.closeAppOnSleepEnd,
            finishSongBeforeStop = GmyMusicController.finishSongBeforeSleepStop,
            onSelectMinutes = { min ->
                GmyMusicController.setSleepTimer(min)
                toastMsg = if (min > 0) "已设置 $min 分钟后定时关闭" else "已关闭定时停止"
            },
            onToggleCloseApp = { GmyMusicController.closeAppOnSleepEnd = it },
            onToggleFinishSong = { GmyMusicController.finishSongBeforeSleepStop = it },
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showPlayerStyleSheet) {
        PlayerStyleSheet(
            currentStyle = GmyMusicController.visualStyle,
            showSpectrum = GmyMusicController.showSpectrumAnim,
            onSelectStyle = { GmyMusicController.visualStyle = it },
            onToggleSpectrum = { GmyMusicController.showSpectrumAnim = it },
            onDismiss = { showPlayerStyleSheet = false }
        )
    }

    if (showLyricSettingsSheet) {
        LyricSettingsSheet(
            lyricFontSp = lyricFontSp,
            lufsLevelingEnabled = GmySlrcSettings.lufsLevelingEnabled,
            onToggleLufsLeveling = { enabled ->
                GmySlrcSettings.setLufsLeveling(context, enabled)
            },
            onChangeFontSp = { lyricFontSp = it.coerceIn(10, 22) },
            onOpenDirSearch = { showDirLyricsSheet = true },
            onOpenPasteDialog = { showPasteLyricDialog = true },
            onDismiss = { showLyricSettingsSheet = false }
        )
    }

    if (showQueueSheet) {
        PlayQueueSheet(
            playlist = queueState,
            recentSongs = recentPlayedSongs,
            currentSong = currentSong,
            onSelectSong = { target ->
                val idx = queueState.indexOfFirst { it.path == target.path }
                if (idx >= 0) {
                    currentSong = queueState[idx]
                    GmyMusicController.setPlaylistOrFocus(queueState, idx)
                    GmyPlayStatsStore.recordPlay(context, target.path)
                } else {
                    queueState.add(0, target)
                    currentSong = target
                    GmyMusicController.setPlaylistOrFocus(queueState, 0)
                    GmyPlayStatsStore.recordPlay(context, target.path)
                }
                showQueueSheet = false
            },
            onRemoveFromQueue = { target -> queueState.remove(target) },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showAudioFxSheet) {
        AudioEffectsSheet(
            context = context,
            activePreset = activeEqPreset,
            bassStrength = bassStrength,
            playbackSpeed = playbackSpeed,
            playbackPitch = playbackPitch,
            onPresetSelected = { activeEqPreset = it },
            onBassChanged = { bassStrength = it },
            onSpeedPitchChanged = { spd, pch ->
                playbackSpeed = spd
                playbackPitch = pch
                GmyMusicController.setPlaybackSpeedAndPitch(spd, pch)
            },
            onDismiss = { showAudioFxSheet = false }
        )
    }

    if (showDirLyricsSheet && currentSong != null) {
        DirectoryLyricsPickerSheet(
            audioPath = currentSong!!.path,
            candidates = dirLyricCandidates,
            onPickCandidate = { lyricFile ->
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        GmyLyricMountStore.saveMountedFile(context, currentSong!!.path, lyricFile.absolutePath)
                        GmyLyricParser.loadUnifiedTranscript(context, currentSong!!.path, currentSong?.title.orEmpty())
                    }
                    slrcDocument = loaded.first
                    lyricLines = loaded.second
                    lyricMeta = loaded.third
                    GmyMusicController.activeLyricsState = loaded.second
                    showDirLyricsSheet = false
                }
            },
            onOpenPasteDialog = { showPasteLyricDialog = true },
            onDismiss = { showDirLyricsSheet = false }
        )
    }

    if (showPasteLyricDialog && currentSong != null) {
        val song = currentSong!!
        val targetPath = song.path
        val currentRaw = GmyLyricMountStore.getPastedText(context, targetPath).orEmpty()
        PasteLyricDialog(
            initialText = currentRaw,
            onConfirm = { pasted ->
                showPasteLyricDialog = false
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        GmyLyricMountStore.savePastedText(context, targetPath, pasted)
                        GmyMediaLyricEmbedder.embedLyricsIntoMediaFile(targetPath, pasted)
                        GmyLyricParser.loadUnifiedTranscript(context, targetPath, song.title)
                    }
                    slrcDocument = loaded.first
                    lyricLines = loaded.second
                    lyricMeta = loaded.third
                    GmyMusicController.activeLyricsState = loaded.second
                }
            },
            onDismiss = { showPasteLyricDialog = false }
        )
    }

    if (showToolsEditorSheet) {
        QuickToolsEditorSheet(
            allBuiltInTools = QuickToolsPrefs.builtInTools,
            enabledToolIds = enabledToolIds,
            onToggleTool = { id ->
                if (id in enabledToolIds) {
                    if (enabledToolIds.size > 1) enabledToolIds.remove(id)
                } else {
                    enabledToolIds.add(id)
                }
                QuickToolsPrefs.saveIds(context, enabledToolIds)
            },
            onAddCustomTimerTool = { min ->
                val id = "custom_timer_$min"
                if (id !in enabledToolIds) {
                    enabledToolIds.add(id)
                    QuickToolsPrefs.saveIds(context, enabledToolIds)
                }
                toastMsg = "已添加「定时 ${min}分」快捷工具"
            },
            onResetDefaults = {
                enabledToolIds.clear()
                enabledToolIds.addAll(QuickToolsPrefs.defaultIds)
                QuickToolsPrefs.saveIds(context, enabledToolIds)
            },
            onDismiss = { showToolsEditorSheet = false }
        )
    }

    if (pendingShareFiles.isNotEmpty()) {
        ShareChoiceBottomSheet(
            files = pendingShareFiles,
            onDismiss = { pendingShareFiles = emptyList() },
            onSendViaLocalSend = { files ->
                pendingShareFiles = emptyList()
                val f = files.firstOrNull() ?: return@ShareChoiceBottomSheet
                onShareViaLocalSend(
                    FileItem(
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = f.extension.lowercase()
                    )
                )
            }
        )
    }
}

@Composable
private fun FourDotsIndicator(currentPage: Int, onDotClick: (Int) -> Unit) {
    val ink = LocalMusicPlayerInk.current
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(4) { i ->
            val selected = currentPage == i
            val w by animateDpAsState(if (selected) 16.dp else 6.dp, label = "dot_w")
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(w)
                    .clip(CircleShape)
                    .background(if (selected) ink.inkPrimary else ink.inkPrimary.copy(alpha = 0.28f))
                    .clickable { onDotClick(i) }
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  第 1 层（Page 0）：左滑半露抽屉式常用工具面板
// ═══════════════════════════════════════════════════════════════════════════════
@Composable
private fun QuickToolsDrawerPage(
    song: GmySongItem?,
    albumBitmap: Bitmap?,
    enabledToolIds: List<String>,
    sleepTimerMin: Int,
    activeEqPreset: GmyAudioEffectsManager.EqPreset,
    playbackSpeed: Float,
    onToolClick: (QuickToolConfig) -> Unit,
    onRemoveTool: (String) -> Unit,
    onOpenEditor: () -> Unit,
    onPeekTap: () -> Unit
) {
    val ink = LocalMusicPlayerInk.current
    val activeTools = remember(enabledToolIds.toList()) {
        enabledToolIds.mapNotNull { id ->
            if (id.startsWith("custom_timer_")) {
                val mins = id.removePrefix("custom_timer_").toIntOrNull() ?: 20
                QuickToolConfig(id, "定时 ${mins}分", Icons.Default.Alarm, customMinutes = mins)
            } else {
                QuickToolsPrefs.builtInTools.firstOrNull { it.id == id }
            }
        }
    }

    Row(modifier = Modifier.fillMaxSize().padding(top = 6.dp, bottom = 8.dp)) {
        Surface(
            shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            color = if (ink.isDark) Color(0xFF1A181B).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
            border = BorderStroke(0.8.dp, ink.cardBorder),
            modifier = Modifier.weight(0.86f).fillMaxHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(ink.cardBg),
                        contentAlignment = Alignment.Center
                    ) {
                        if (albumBitmap != null) {
                            Image(bitmap = albumBitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Default.MusicNote, null, tint = Color(0xFFD97706), modifier = Modifier.size(22.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(song?.title ?: "本地音频", color = ink.inkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${song?.artist ?: "未知歌手"} · ${song?.formatLabel ?: "AUDIO"}", color = ink.inkSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(color = ink.cardBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("常用功能（长按可移除）", color = ink.inkSecondary, fontSize = 12.sp)
                    Text("编辑 >", color = Color(0xFFD97706), fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { onOpenEditor() })
                }

                val allCells = activeTools.map<QuickToolConfig, QuickToolConfig?> { it } + listOf(null)
                allCells.chunked(3).forEach { rowItems ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { cell ->
                            if (cell == null) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f).height(82.dp).clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, ink.cardBorder, RoundedCornerShape(14.dp))
                                        .background(ink.inkPrimary.copy(alpha = 0.04f))
                                        .clickable { onOpenEditor() },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Default.Add, "添加或编辑", tint = Color(0xFFD97706), modifier = Modifier.size(26.dp))
                                    Spacer(Modifier.height(5.dp))
                                    Text("自定义", color = ink.inkSecondary, fontSize = 11.sp)
                                }
                            } else {
                                val dynamicSub = when (cell.id) {
                                    "sleep_timer" -> if (sleepTimerMin > 0) "${sleepTimerMin}分钟" else null
                                    "audio_fx" -> if (activeEqPreset != GmyAudioEffectsManager.EqPreset.ORIGINAL) activeEqPreset.label else null
                                    "speed_pitch" -> if (playbackSpeed != 1.0f) String.format(Locale.US, "%.2fx", playbackSpeed) else null
                                    else -> null
                                }
                                val isHighlighted = dynamicSub != null
                                Column(
                                    modifier = Modifier
                                        .weight(1f).height(82.dp).clip(RoundedCornerShape(14.dp))
                                        .background(if (isHighlighted) Color(0xFFF5B400).copy(alpha = 0.16f) else ink.inkPrimary.copy(alpha = 0.06f))
                                        .pointerInput(cell.id) {
                                            detectTapGestures(onTap = { onToolClick(cell) }, onLongPress = { onRemoveTool(cell.id) })
                                        }
                                        .padding(horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = cell.icon,
                                        contentDescription = cell.label,
                                        tint = if (isHighlighted) Color(0xFFD97706) else ink.inkPrimary.copy(alpha = 0.9f),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = dynamicSub ?: cell.label,
                                        color = if (isHighlighted) Color(0xFFD97706) else ink.inkPrimary.copy(alpha = 0.88f),
                                        fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Box(
            modifier = Modifier.weight(0.14f).fillMaxHeight().clickable { onPeekTap() },
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.width(4.dp).height(48.dp).clip(RoundedCornerShape(2.dp)).background(ink.inkPrimary.copy(alpha = 0.30f)))
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  第 2 层（Page 1，默认）：缩小版封套 + 半露旋转胶片 (>=50%) + 白色频谱动画
// ═══════════════════════════════════════════════════════════════════════════════
@Composable
private fun VinylMainPlayerPage(
    song: GmySongItem?,
    albumBitmap: Bitmap?,
    discRotation: Float,
    spectrumFrontBands: FloatArray,
    spectrumBackBands: FloatArray,
    spectrumFrameTick: Int,
    vinylAccent: Color,
    visualStyle: MusicPlayerVisualStyle,
    showSpectrumAnim: Boolean,
    lyricLines: List<LyricLine>,
    currentLyricIndex: Int,
    eqActive: Boolean,
    playbackSpeed: Float,
    abActive: Boolean,
    abStartMs: Long?,
    abEndMs: Long?,
    onJumpToLyrics: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        // 1. 胶片 + 封面英雄区 + 底部白色频谱波纹叠加层
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when (visualStyle) {
                    MusicPlayerVisualStyle.PURE_COVER -> {
                        Box(
                            modifier = Modifier
                                .size(228.dp)
                                .shadow(24.dp, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1A1D)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (albumBitmap != null) {
                                Image(albumBitmap.asImageBitmap(), "专辑封面", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Default.MusicNote, null, tint = Color(0xFFF5B400), modifier = Modifier.size(72.dp))
                            }
                        }
                    }

                    MusicPlayerVisualStyle.OPTICAL_CD -> {
                        SpinningVinylDisc(
                            albumBitmap = albumBitmap,
                            rotation = discRotation,
                            vinylAccent = vinylAccent,
                            size = 236.dp,
                            isOpticalCdStyle = true
                        )
                    }

                    MusicPlayerVisualStyle.CLASSIC_VINYL -> {
                        if (albumBitmap != null) {
                            // 缩小方框(184dp, x=-42dp) + 右偏胶片(174dp, x=+46dp) -> 右侧露出 ~88dp (>= 50% 一半胶片！)
                            SpinningVinylDisc(
                                albumBitmap = albumBitmap,
                                rotation = discRotation,
                                vinylAccent = vinylAccent,
                                size = 174.dp,
                                isOpticalCdStyle = false,
                                modifier = Modifier
                                    .offset(x = 46.dp)
                                    .zIndex(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .offset(x = (-42).dp)
                                    .zIndex(2f)
                                    .size(184.dp)
                                    .shadow(22.dp, RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF1A1A1D))
                            ) {
                                Image(
                                    bitmap = albumBitmap.asImageBitmap(),
                                    contentDescription = "专辑封面",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            // 无封面默认居中旋转大光盘
                            SpinningVinylDisc(
                                albumBitmap = null,
                                rotation = discRotation,
                                vinylAccent = vinylAccent,
                                size = 232.dp,
                                isOpticalCdStyle = true
                            )
                        }
                    }
                }

                // 真实音频 FFT 频谱分析波形：紧贴封套与黑胶底部边缘，含双层声学残影与底部白色渐变线
                if (showSpectrumAnim) {
                    WhiteAudioSpectrumBar(
                        frontBands = spectrumFrontBands,
                        backBands = spectrumBackBands,
                        frameTick = spectrumFrameTick,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 8.dp)
                            .zIndex(3f)
                            .width(322.dp)
                            .height(54.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 2. 双行同步歌词预览
        val ink = LocalMusicPlayerInk.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onJumpToLyrics() }
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val activeLine = lyricLines.getOrNull(currentLyricIndex)?.text
            val nextLine = lyricLines.getOrNull(currentLyricIndex + 1)?.text
            if (activeLine != null) {
                Text(activeLine, color = ink.inkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(3.dp))
                Text(nextLine ?: "", color = ink.inkSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            } else {
                Text("点击搜索或挂载本地歌词", color = ink.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
        }

        Spacer(Modifier.height(12.dp))

        // 3. 歌名、歌手与本地格式标签
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(song?.title ?: "未知音频", color = ink.inkPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(song?.artist ?: "未知歌手", color = ink.inkSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                LocalTinyBadge(song?.formatLabel?.ifBlank { "LOCAL" } ?: "LOCAL")
                if (eqActive) LocalTinyBadge("音效", highlight = true)
                if (playbackSpeed != 1.0f) LocalTinyBadge(String.format(Locale.US, "%.1fx", playbackSpeed), highlight = true)
                if (abActive) {
                    val abLabel = if (abStartMs != null && abEndMs != null) {
                        "复读 ${GmyLyricParser.formatMs(abStartMs)}-${GmyLyricParser.formatMs(abEndMs)}"
                    } else "复读设定中"
                    LocalTinyBadge(abLabel, highlight = true)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * 真实音频 FFT 丝滑频谱波形（46 段人耳对数频带 45Hz~14kHz）：
 * 1. 基于当前解码 PCM + 5点空间高斯平滑 + 物理起落阻尼实时流式渲染；
 * 2. 使用 Catmull-Rom 三次样条构造丝滑无折角波浪线 + 底部渐隐渐变阴影填充 + 圆角圆润声柱；
 * 3. 自动适配白天模式与黑夜模式前景色。
 */
@Composable
private fun WhiteAudioSpectrumBar(
    frontBands: FloatArray,
    backBands: FloatArray,
    frameTick: Int,
    modifier: Modifier = Modifier
) {
    val ink = LocalMusicPlayerInk.current
    val waveColor = ink.spectrumColor
    val backWaveColor = if (ink.isDark) Color.White else ink.accentBlue

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        val barCount = minOf(GmyMusicSpectrumAnalyzer.BAND_COUNT, frontBands.size, backBands.size)
        if (barCount <= 1) return@Canvas
        val w = size.width
        val h = size.height
        val baseY = h - 6.dp.toPx()
        val step = w / barCount.toFloat()
        val barW = (step * 0.34f).coerceIn(1.5.dp.toPx(), 2.4.dp.toPx())

        val backPts = ArrayList<Offset>(barCount)
        val frontPts = ArrayList<Offset>(barCount)

        fun buildCatmullRomPath(pts: List<Offset>): Path {
            return Path().apply {
                moveTo(pts.first().x, pts.first().y)
                val tension = 0.20f
                for (i in 0 until pts.lastIndex) {
                    val p0 = pts[(i - 1).coerceAtLeast(0)]
                    val p1 = pts[i]
                    val p2 = pts[i + 1]
                    val p3 = pts[(i + 2).coerceAtMost(pts.lastIndex)]
                    val c1x = p1.x + (p2.x - p0.x) * tension
                    val c1y = (p1.y + (p2.y - p0.y) * tension).coerceAtMost(baseY)
                    val c2x = p2.x - (p3.x - p1.x) * tension
                    val c2y = (p2.y - (p3.y - p1.y) * tension).coerceAtMost(baseY)
                    cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
                }
            }
        }

        // 1. 底缘柔和氛围微光
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    waveColor.copy(alpha = if (ink.isDark) 0.14f else 0.08f),
                    Color.Transparent
                ),
                startY = baseY - 20.dp.toPx(),
                endY = baseY + 6.dp.toPx()
            ),
            topLeft = Offset(0f, baseY - 20.dp.toPx()),
            size = Size(w, 26.dp.toPx())
        )

        // 2. 后景平滑残影波（圆角竖柱 + Catmull-Rom 柔光曲线与填充）
        for (i in 0 until barCount) {
            val nx = i.toFloat() / (barCount - 1).toFloat()
            val edgeFade = sin(nx * PI.toFloat()).coerceIn(0f, 1f).pow(0.60f)
            val backRatio = backBands[i].coerceIn(0f, 0.94f)
            val barH = (h * 0.78f) * backRatio
            val x = i * step + (step - barW) / 2f + 1.8.dp.toPx()
            val topY = baseY - barH
            val alpha = ((0.14f + 0.18f * backRatio) * (0.35f + 0.65f * edgeFade)).coerceIn(0f, 0.28f)

            if (barH > 1.0f) {
                drawLine(
                    color = backWaveColor.copy(alpha = alpha),
                    start = Offset(x + barW / 2f, topY),
                    end = Offset(x + barW / 2f, baseY),
                    strokeWidth = barW * 0.85f,
                    cap = StrokeCap.Round
                )
            }
            backPts.add(Offset(x + barW / 2f, topY))
        }
        if (backPts.size >= 2) {
            val backPath = buildCatmullRomPath(backPts)
            drawPath(
                path = backPath,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        backWaveColor.copy(alpha = 0.24f),
                        backWaveColor.copy(alpha = 0.34f),
                        backWaveColor.copy(alpha = 0.24f),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // 3. 前景实时圆角频谱柱 + 光滑主波浪线与渐变填充
        for (i in 0 until barCount) {
            val nx = i.toFloat() / (barCount - 1).toFloat()
            val edgeFade = sin(nx * PI.toFloat()).coerceIn(0f, 1f).pow(0.60f)
            val frontRatio = frontBands[i].coerceIn(0f, 0.96f)
            val barH = (h * 0.82f) * frontRatio
            val x = i * step + (step - barW) / 2f
            val topY = baseY - barH
            val alpha = (0.78f * (0.32f + 0.68f * edgeFade)).coerceIn(0f, 0.84f)

            if (barH > 1.0f) {
                drawLine(
                    color = waveColor.copy(alpha = alpha),
                    start = Offset(x + barW / 2f, topY),
                    end = Offset(x + barW / 2f, baseY),
                    strokeWidth = barW,
                    cap = StrokeCap.Round
                )
            }
            frontPts.add(Offset(x + barW / 2f, topY))
        }

        if (frontPts.size >= 2) {
            val frontPath = buildCatmullRomPath(frontPts)
            val fillPath = Path().apply {
                addPath(frontPath)
                lineTo(frontPts.last().x, baseY)
                lineTo(frontPts.first().x, baseY)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        waveColor.copy(alpha = if (ink.isDark) 0.26f else 0.18f),
                        Color.Transparent
                    ),
                    startY = baseY - h * 0.82f,
                    endY = baseY
                )
            )
            drawPath(
                path = frontPath,
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, waveColor.copy(alpha = 0.85f), waveColor, waveColor.copy(alpha = 0.85f), Color.Transparent)
                ),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // 4. 底部左右淡出光滑基准条
        drawLine(
            brush = Brush.horizontalGradient(
                listOf(
                    Color.Transparent,
                    waveColor.copy(alpha = 0.45f),
                    waveColor.copy(alpha = 0.88f),
                    waveColor.copy(alpha = 0.45f),
                    Color.Transparent
                )
            ),
            start = Offset(0f, baseY),
            end = Offset(w, baseY),
            strokeWidth = 2.0.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun LocalTinyBadge(text: String, highlight: Boolean = false) {
    val ink = LocalMusicPlayerInk.current
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = if (highlight) ink.accentBlue.copy(alpha = 0.18f) else ink.inkPrimary.copy(alpha = 0.10f)
    ) {
        Text(
            text = text,
            color = if (highlight) ink.accentBlue else ink.inkPrimary.copy(alpha = 0.82f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

/** 旋转黑胶唱片 / 光学大光盘组件 */
@Composable
private fun SpinningVinylDisc(
    albumBitmap: Bitmap?,
    rotation: Float,
    vinylAccent: Color,
    size: Dp,
    isOpticalCdStyle: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(size).rotate(rotation),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)

            if (isOpticalCdStyle) {
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xFF454850), Color(0xFF202227), Color(0xFF353840), Color(0xFF15161A))),
                    radius = radius, center = center
                )
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color.Transparent, Color(0x44FFFFFF), Color(0x337DD3FC), Color(0x33F9A8D4),
                            Color.Transparent, Color(0x3DFFFFFF), Color(0x2EFDE047), Color.Transparent
                        ),
                        center = center
                    ),
                    radius = radius * 0.98f, center = center
                )
                for (f in listOf(0.50f, 0.64f, 0.77f, 0.88f, 0.97f)) {
                    drawCircle(
                        color = Color.White.copy(alpha = if (f > 0.9f) 0.26f else 0.10f),
                        radius = radius * f, center = center,
                        style = Stroke(width = if (f > 0.9f) 2.5f else 1.2f)
                    )
                }
            } else {
                // 纯正经典黑胶唱片外环（深邃曜黑纹理 + 银白斜向光泽反光）
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF141417), Color(0xFF0B0B0D), Color(0xFF1D1D22), Color(0xFF08080A))
                    ),
                    radius = radius, center = center
                )
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent,
                            Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent
                        ),
                        center = center
                    ),
                    radius = radius * 0.97f, center = center
                )
                for (f in listOf(0.62f, 0.72f, 0.82f, 0.91f)) {
                    drawCircle(color = Color.White.copy(alpha = 0.11f), radius = radius * f, center = center, style = Stroke(width = 1.1f))
                }
            }
        }

        // 圆心图片放大铺满整个圆心（占比 56%）
        Box(
            modifier = Modifier
                .size(size * 0.56f)
                .clip(CircleShape)
                .background(Color(0xFF201D1C)),
            contentAlignment = Alignment.Center
        ) {
            if (albumBitmap != null) {
                Image(bitmap = albumBitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(
                    modifier = Modifier
                        .size(size * 0.22f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFF5B400).copy(alpha = 0.18f))
                        .border(1.dp, Color(0xFFF5B400).copy(alpha = 0.65f), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MusicNote, null, tint = Color(0xFFF5B400), modifier = Modifier.size(size * 0.11f))
                }
            }
        }

        Box(
            modifier = Modifier
                .size(size * 0.08f)
                .clip(CircleShape)
                .background(Color(0xFF141416).copy(alpha = 0.85f))
                .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape)
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  第 3 层（Page 2）：多格式同步歌词页
// ═══════════════════════════════════════════════════════════════════════════════
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LyricsFullPage(
    song: GmySongItem?,
    slrcDocument: SlrcDocument?,
    lyricLines: List<LyricLine>,
    lyricMeta: LyricMeta,
    currentIndex: Int,
    positionMs: Long,
    lyricFontSp: Int,
    translationMode: SlrcTranslationMode,
    showTimestamp: Boolean,
    showSpeaker: Boolean,
    showVocabHighlight: Boolean,
    showPhraseUnderline: Boolean,
    showGrammarPrompt: Boolean,
    peekExpandedIds: Set<Int>,
    dimmedSegmentIds: Set<Int> = emptySet(),
    eqActive: Boolean,
    isMultiSelectMode: Boolean,
    selectedIndices: Set<Int>,
    flashIndices: Set<Int>,
    flashNonce: Int,
    onCycleTranslationMode: () -> Unit,
    onTogglePeekSegmentId: (Int) -> Unit,
    onStartSegmentAbLoop: (Long, Long) -> Unit,
    onToggleSelect: (Int) -> Unit,
    onLongPressCopyLine: (Int, Set<Int>) -> Unit,
    onSeekTo: (Long) -> Unit,
    onOpenDirSearch: () -> Unit,
    onOpenPasteDialog: () -> Unit
) {
    val ink = LocalMusicPlayerInk.current
    val listState = rememberLazyListState()
    val hasTranslations = remember(slrcDocument, lyricLines) {
        slrcDocument?.segments?.any { !it.tr.isNullOrBlank() } == true ||
            lyricLines.any { it.translation.isNotBlank() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                song?.title ?: "未知音频",
                color = ink.inkPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = song?.artist ?: "未知歌手",
                        color = ink.inkSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    LocalTinyBadge(song?.formatLabel?.ifBlank { "LOCAL" } ?: "LOCAL")
                    if (eqActive) LocalTinyBadge("音效", highlight = true)
                }
                if (hasTranslations) {
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = ink.cardBg,
                        border = BorderStroke(0.8.dp, ink.cardBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .clickable { onCycleTranslationMode() }
                    ) {
                        Text(
                            text = translationMode.label,
                            color = ink.inkPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val doc = slrcDocument
            if (doc == null || doc.segments.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.Lyrics, null, tint = ink.inkSecondary.copy(alpha = 0.5f), modifier = Modifier.size(52.dp))
                    Text("当前歌曲暂无歌词", color = ink.inkSecondary, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onOpenDirSearch, border = BorderStroke(1.dp, ink.inkSecondary.copy(alpha = 0.4f))) {
                            Icon(Icons.Default.FolderOpen, null, tint = ink.inkPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("搜本目录", color = ink.inkPrimary, fontSize = 13.sp)
                        }
                        Button(onClick = onOpenPasteDialog, colors = ButtonDefaults.buttonColors(containerColor = ink.accentBlue)) {
                            Icon(Icons.Default.ContentPaste, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入文本", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                SlrcPodcastTranscriptView(
                    document = doc,
                    positionMs = positionMs,
                    fontSp = lyricFontSp,
                    translationMode = translationMode,
                    listState = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 116.dp),
                    forceDarkSurface = false,
                    showTimestamp = showTimestamp,
                    showSpeaker = showSpeaker,
                    showVocabHighlight = showVocabHighlight,
                    showPhraseUnderline = showPhraseUnderline,
                    showGrammarPrompt = showGrammarPrompt,
                    peekExpandedIds = peekExpandedIds,
                    onTogglePeekSegmentId = onTogglePeekSegmentId,
                    dimmedSegmentIds = dimmedSegmentIds,
                    isMultiSelectMode = isMultiSelectMode,
                    selectedIndices = selectedIndices,
                    flashIndices = flashIndices,
                    flashNonce = flashNonce,
                    onToggleSelect = onToggleSelect,
                    onLongPressCopySegment = onLongPressCopyLine,
                    onSeekTo = onSeekTo,
                    onStartSegmentAbLoop = onStartSegmentAbLoop
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  第 4 层（Page 3）：歌曲相关详细信息 + 纯本机我的收听统计
// ═══════════════════════════════════════════════════════════════════════════════
@Composable
private fun SongDetailsOfflinePage(
    song: GmySongItem?,
    albumBitmap: Bitmap?,
    lyricMeta: LyricMeta,
    playCount: Int,
    firstPlayedMs: Long,
    lastPlayedMs: Long,
    trend7Days: List<Pair<String, Int>>,
    onLocateFile: () -> Unit
) {
    val ink = LocalMusicPlayerInk.current
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
    val cardColor = ink.cardBg

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
    ) {
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = cardColor, border = BorderStroke(0.6.dp, ink.cardBorder), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(song?.title ?: "未知音频", color = ink.inkPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (!song?.year.isNullOrBlank()) Text("${song!!.year} 发行", color = ink.inkSecondary, fontSize = 12.sp)
                    HorizontalDivider(color = ink.cardBorder)
                    DetailMetaRow("歌手", song?.artist ?: "未知歌手", albumBitmap)
                    DetailMetaRow("专辑", song?.album ?: "未知专辑", albumBitmap)
                    val credits = buildList {
                        if (!song?.lyricist.isNullOrBlank()) add("作词: ${song!!.lyricist}")
                        else if (lyricMeta.lyricBy.isNotBlank()) add("词/编: ${lyricMeta.lyricBy}")
                        if (!song?.composer.isNullOrBlank()) add("作曲: ${song!!.composer}")
                    }.joinToString(" · ")
                    if (credits.isNotBlank()) DetailMetaRow("制作", credits, null)
                    val specText = buildString {
                        append(song?.formatLabel?.ifBlank { "AUDIO" } ?: "AUDIO")
                        if ((song?.bitrateKbps ?: 0) > 0) append(" · ${song!!.bitrateKbps} kbps")
                        if ((song?.sampleRateHz ?: 0) > 0) append(" · ${String.format(Locale.US, "%.1f", song!!.sampleRateHz / 1000f)} kHz")
                        append(" · ${GmyLyricParser.formatMs(song?.durationMs ?: 0L)}")
                    }
                    DetailMetaRow("规格", specText, null)
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = cardColor, border = BorderStroke(0.6.dp, ink.cardBorder), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("我的收听数据", color = ink.inkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("$playCount", color = ink.inkPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text("我听过次数", color = ink.inkSecondary, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (lastPlayedMs > 0L) dateFmt.format(Date(lastPlayedMs)) else "首次收听", color = ink.inkPrimary.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("最近收听时间", color = ink.inkSecondary, fontSize = 12.sp)
                        }
                    }
                    HorizontalDivider(color = ink.cardBorder)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("我的收听趋势", color = ink.inkSecondary, fontSize = 12.sp)
                        Text("近 7 天", color = ink.inkSecondary, fontSize = 12.sp)
                    }
                    PersonalPlayTrendChart(points = trend7Days.ifEmpty { listOf("近7天" to playCount) }, modifier = Modifier.fillMaxWidth().height(124.dp))
                    if (firstPlayedMs > 0L) {
                        Text("首次在本机播放：${dateFmt.format(Date(firstPlayedMs))}", color = ink.inkSecondary, fontSize = 11.sp)
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = cardColor, border = BorderStroke(0.6.dp, ink.cardBorder), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("本地文件", color = ink.inkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = onLocateFile) { Text("所在目录 >", color = ink.accentBlue, fontSize = 12.sp) }
                    }
                    val displayPath = (song?.path ?: "").replace("/storage/emulated/0", "手机存储").replace("/sdcard", "手机存储")
                    Text(displayPath, color = ink.inkSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                    Text("文件大小：${formatReadableBytes(song?.fileSizeBytes ?: 0L)}", color = ink.inkSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String, thumb: Bitmap?) {
    val ink = LocalMusicPlayerInk.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(22.dp).clip(if (label == "歌手") CircleShape else RoundedCornerShape(4.dp))
            )
        }
        Text("$label：", color = ink.inkSecondary, fontSize = 13.sp)
        Text(value, color = ink.inkPrimary.copy(alpha = 0.92f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PersonalPlayTrendChart(points: List<Pair<String, Int>>, modifier: Modifier = Modifier) {
    val ink = LocalMusicPlayerInk.current
    val maxVal = (points.maxOfOrNull { it.second } ?: 1).coerceAtLeast(3)
    Column(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val w = size.width; val h = size.height
            for (i in 0..2) {
                val y = h * (i / 2f)
                drawLine(ink.inkPrimary.copy(alpha = 0.12f), Offset(0f, y), Offset(w, y), 1f)
            }
            if (points.size >= 2) {
                val stepX = w / (points.size - 1).coerceAtLeast(1)
                val coords = points.mapIndexed { idx, p -> Offset(idx * stepX, h - (p.second.toFloat() / maxVal.toFloat()) * (h * 0.85f) - h * 0.05f) }
                val linePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 0 until coords.lastIndex) {
                        val p0 = coords[i]; val p1 = coords[i + 1]; val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }
                val fillPath = Path().apply { addPath(linePath); lineTo(coords.last().x, h); lineTo(coords.first().x, h); close() }
                drawPath(fillPath, Brush.verticalGradient(listOf(ink.accentBlue.copy(alpha = 0.24f), Color.Transparent)))
                drawPath(linePath, ink.accentBlue.copy(alpha = 0.88f), style = Stroke(width = 3f, cap = StrokeCap.Round))
                coords.forEach { c -> drawCircle(ink.accentBlue, 4f, c) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            points.forEach { (label, _) -> Text(label, color = ink.inkSecondary, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun PlayerTransportControlsV3(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    unifiedPlayMode: Int,
    eqActive: Boolean,
    speedActive: Boolean,
    sleepTimerActive: Boolean,
    isAbOpen: Boolean,
    abStartMs: Long?,
    abEndMs: Long?,
    chapterCapsules: List<ChapterProgressCapsule> = emptyList(),
    isChapterLoopActive: Boolean = false,
    onOpenEq: () -> Unit,
    onToggleAbPanel: () -> Unit,
    onSetPointA: () -> Unit,
    onSetPointB: () -> Unit,
    onCancelAb: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleUnifiedMode: () -> Unit,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onQueueClick: () -> Unit
) {
    val ink = LocalMusicPlayerInk.current
    var dragging by remember { mutableStateOf(false) }
    var dragRatio by remember { mutableFloatStateOf(0f) }
    val safeDur = durationMs.coerceAtLeast(1L)
    val ratio = if (dragging) dragRatio else (positionMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
    val blueAccent = ink.accentBlue
    val abOrange = Color(0xFFFF9800)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp)
    ) {
        if (isAbOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AbCircleButton("A", abStartMs?.let { GmyLyricParser.formatMs(it) }, abStartMs != null, abOrange, onSetPointA)
                AbCircleButton("B", abEndMs?.let { GmyLyricParser.formatMs(it) }, abEndMs != null, abOrange, onSetPointB)
                IconButton(onClick = onCancelAb, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Close, "取消 A-B 复读", tint = ink.inkPrimary, modifier = Modifier.size(26.dp))
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenEq) {
                    Icon(Icons.Default.Tune, "音效均衡", tint = if (eqActive) blueAccent else ink.inkPrimary.copy(alpha = 0.88f), modifier = Modifier.size(23.dp))
                }
                AbModeIconButton(active = abStartMs != null || abEndMs != null, accent = abOrange, onClick = onToggleAbPanel)
                IconButton(onClick = onOpenSpeed) {
                    Icon(Icons.Default.Speed, "倍速调节", tint = if (speedActive) blueAccent else ink.inkPrimary.copy(alpha = 0.88f), modifier = Modifier.size(23.dp))
                }
                IconButton(onClick = onOpenSleepTimer) {
                    Icon(Icons.Default.Timer, "定时关闭", tint = if (sleepTimerActive) blueAccent else ink.inkPrimary.copy(alpha = 0.88f), modifier = Modifier.size(23.dp))
                }
                IconButton(onClick = onOpenMoreMenu) {
                    Icon(Icons.Default.MoreVert, "更多", tint = ink.inkPrimary.copy(alpha = 0.88f), modifier = Modifier.size(23.dp))
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                GmyLyricParser.formatMs(if (dragging) (dragRatio * safeDur).toLong() else positionMs),
                color = ink.inkPrimary.copy(alpha = 0.88f), fontSize = 12.sp, fontWeight = FontWeight.Medium
            )
            Text(GmyLyricParser.formatMs(safeDur), color = ink.inkSecondary, fontSize = 12.sp)
        }

        var trackWidthPx by remember { mutableFloatStateOf(1f) }
        val aRatio = abStartMs?.let { (it.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f) }
        val bRatio = abEndMs?.let { (it.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDur) {
                    detectTapGestures { offset -> onSeek(((offset.x / trackWidthPx).coerceIn(0f, 1f) * safeDur).toLong()) }
                }
                .pointerInput(safeDur) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragging = true; dragRatio = (offset.x / trackWidthPx).coerceIn(0f, 1f) },
                        onHorizontalDrag = { change, _ -> change.consume(); dragRatio = (change.position.x / trackWidthPx).coerceIn(0f, 1f) },
                        onDragEnd = { onSeek((dragRatio * safeDur).toLong()); dragging = false },
                        onDragCancel = { dragging = false }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(20.dp)) {
                val cy = size.height / 2f
                val thumbR = if (dragging) 8.dp.toPx() else 6.5.dp.toPx()
                val activeX = (size.width * ratio).coerceIn(0f, size.width)

                if (isChapterLoopActive && chapterCapsules.isNotEmpty()) {
                    val capsuleH = 7.5.dp.toPx()
                    val topY = cy - capsuleH / 2f
                    val radius = CornerRadius(capsuleH / 2f, capsuleH / 2f)
                    val gapPx = 2.dp.toPx()
                    chapterCapsules.forEachIndexed { idx, cap ->
                        val rawLeft = size.width * cap.startFrac
                        val rawRight = size.width * cap.endFrac
                        val left = (rawLeft + if (idx == 0) 0f else gapPx * 0.5f).coerceIn(0f, size.width)
                        val right = (rawRight - if (idx == chapterCapsules.lastIndex) 0f else gapPx * 0.5f).coerceIn(left, size.width)
                        val w = (right - left).coerceAtLeast(2.dp.toPx())
                        if (!cap.isSelected) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.18f),
                                topLeft = Offset(left, topY),
                                size = Size(w, capsuleH),
                                cornerRadius = radius
                            )
                        } else {
                            // 未播到部分保持柔和主题色胶囊，已播过部分高亮饱和
                            drawRoundRect(
                                color = cap.color.copy(alpha = 0.58f),
                                topLeft = Offset(left, topY),
                                size = Size(w, capsuleH),
                                cornerRadius = radius
                            )
                            if (activeX > left) {
                                val playedW = (activeX - left).coerceIn(0f, w)
                                drawRoundRect(
                                    color = cap.color,
                                    topLeft = Offset(left, topY),
                                    size = Size(playedW, capsuleH),
                                    cornerRadius = radius
                                )
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.28f),
                                    topLeft = Offset(left + 1.dp.toPx(), topY + 1.dp.toPx()),
                                    size = Size((playedW - 2.dp.toPx()).coerceAtLeast(0f), (capsuleH - 2.dp.toPx()).coerceAtLeast(1f)),
                                    cornerRadius = radius
                                )
                            }
                        }
                    }
                    if (aRatio != null && bRatio != null && bRatio > aRatio) {
                        drawLine(abOrange.copy(alpha = 0.85f), Offset(size.width * aRatio, cy), Offset(size.width * bRatio, cy), 3.dp.toPx(), StrokeCap.Round)
                    }
                    aRatio?.let { ar ->
                        val ax = size.width * ar
                        drawLine(abOrange, Offset(ax, cy - 6.dp.toPx()), Offset(ax, cy + 6.dp.toPx()), 2.dp.toPx())
                    }
                    bRatio?.let { br ->
                        val bx = size.width * br
                        drawLine(abOrange, Offset(bx, cy - 6.dp.toPx()), Offset(bx, cy + 6.dp.toPx()), 2.dp.toPx())
                    }
                    drawCircle(Color.White, thumbR, Offset(activeX, cy))
                } else {
                    val trackH = 3.dp.toPx()
                    drawLine(ink.inkPrimary.copy(alpha = 0.22f), Offset(0f, cy), Offset(size.width, cy), trackH, StrokeCap.Round)
                    if (aRatio != null && bRatio != null && bRatio > aRatio) {
                        drawLine(abOrange.copy(alpha = 0.65f), Offset(size.width * aRatio, cy), Offset(size.width * bRatio, cy), trackH + 1.dp.toPx(), StrokeCap.Round)
                    }
                    drawLine(blueAccent, Offset(0f, cy), Offset(activeX, cy), trackH, StrokeCap.Round)
                    aRatio?.let { ar ->
                        val ax = size.width * ar
                        drawLine(abOrange, Offset(ax, cy - 6.dp.toPx()), Offset(ax, cy + 6.dp.toPx()), 2.dp.toPx())
                    }
                    bRatio?.let { br ->
                        val bx = size.width * br
                        drawLine(abOrange, Offset(bx, cy - 6.dp.toPx()), Offset(bx, cy + 6.dp.toPx()), 2.dp.toPx())
                    }
                    drawCircle(blueAccent, thumbR, Offset(activeX, cy))
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCycleUnifiedMode) {
                Icon(
                    imageVector = when (unifiedPlayMode) {
                        1 -> Icons.Default.RepeatOne
                        2 -> Icons.Default.Shuffle
                        else -> Icons.Default.Repeat
                    },
                    contentDescription = "播放模式切换",
                    tint = ink.inkPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.size(23.dp)
                )
            }
            IconButton(onClick = onPrev, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipPrevious, "上一首", tint = ink.inkPrimary, modifier = Modifier.size(32.dp))
            }
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .border(2.dp, ink.inkPrimary, CircleShape)
                    .background(ink.inkPrimary.copy(alpha = 0.06f))
                    .clickable { onPlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = ink.inkPrimary,
                    modifier = Modifier.size(32.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipNext, "下一首", tint = ink.inkPrimary, modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = onQueueClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = "播放队列",
                    tint = ink.inkPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun AbModeIconButton(active: Boolean, accent: Color, onClick: () -> Unit) {
    val ink = LocalMusicPlayerInk.current
    val tint = if (active) accent else ink.inkPrimary.copy(alpha = 0.88f)
    Column(
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("A→", color = tint, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
        Text("←B", color = tint, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AbCircleButton(letter: String, timeLabel: String?, isSet: Boolean, accent: Color, onClick: () -> Unit) {
    val ink = LocalMusicPlayerInk.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onClick() }.padding(horizontal = 10.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp).clip(CircleShape)
                .border(1.8.dp, if (isSet) accent else ink.inkPrimary.copy(alpha = 0.85f), CircleShape)
                .background(if (isSet) accent.copy(alpha = 0.22f) else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Text(letter, color = if (isSet) accent else ink.inkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        if (timeLabel != null) {
            Spacer(Modifier.height(2.dp))
            Text(timeLabel, color = accent, fontSize = 10.sp)
        }
    }
}

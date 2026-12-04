package com.gmy.exploremanager.feature.music

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import java.lang.ref.WeakReference

enum class MusicPlayerVisualStyle(val label: String, val desc: String) {
    CLASSIC_VINYL("经典黑胶", "左框封面 + 右侧半露旋转胶片"),
    OPTICAL_CD("光学大光盘", "居中大唱片与虹彩光盘纹理"),
    PURE_COVER("纯净封面", "大图沉浸封套展示")
}

/**
 * 单例 MediaController 连接与全局音乐播放状态中心：
 * - 单一互斥播放模式（顺序/列表循环 -> 单曲循环 -> 随机播放）
 * - A-B 区间复读
 * - 定时关闭 / 定时结束后关闭软件 / 播完整首歌再停止
 * - 播放器样式 / 白色频谱动效 / 桌面歌词 / 状态栏歌词
 */
object GmyMusicController {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    var controller: MediaController? = null
        private set

    var activityRef: WeakReference<Activity>? = null

    var activeSongState by mutableStateOf<GmySongItem?>(null)
    var activeAlbumBitmapState by mutableStateOf<Bitmap?>(null)
    var activePlaylistState by mutableStateOf<List<GmySongItem>>(emptyList())
    var isMiniBarVisible by mutableStateOf(false)
    var isMiniBarFloatingMode by mutableStateOf(false)
    var floatingBubbleDockLeft by mutableStateOf(false)
    var floatingBubbleYFrac by mutableFloatStateOf(0.72f)

    // 统一播放模式: 0=列表循环, 1=单曲循环, 2=随机播放
    var unifiedPlayMode by mutableIntStateOf(0)

    // A-B 区间复读状态
    var isAbPanelOpen by mutableStateOf(false)
    var abStartMs by mutableStateOf<Long?>(null)
    var abEndMs by mutableStateOf<Long?>(null)
    var currentPosMsState by mutableLongStateOf(0L)
    var durationMsState by mutableLongStateOf(1L)

    // SLRC v1.1 章节跳播循环共享状态（前台界面与后台 Service 同步执行）
    var activeChapterLoopEnabled by mutableStateOf(false)
    var activeEffectiveIntervals by mutableStateOf<List<EffectiveChapterInterval>>(emptyList())
    val chapterJumpEvaluator = SlrcChapterJumpEvaluator()

    fun updateActiveChapters(enabled: Boolean, intervals: List<EffectiveChapterInterval>) {
        activeChapterLoopEnabled = enabled
        activeEffectiveIntervals = intervals
        chapterJumpEvaluator.reset()
    }

    // 定时关闭状态（后台服务与 UI 共享）
    var sleepTimerMinutes by mutableIntStateOf(0)
    var sleepTimerRemainingSec by mutableIntStateOf(0)
    var closeAppOnSleepEnd by mutableStateOf(false)
    var finishSongBeforeSleepStop by mutableStateOf(false)
    var waitingCurrentSongFinishToStop by mutableStateOf(false)

    // 样式与歌词设置
    var visualStyle by mutableStateOf(MusicPlayerVisualStyle.CLASSIC_VINYL)
    var showSpectrumAnim by mutableStateOf(true)
    var desktopLyricsEnabled by mutableStateOf(false)
    var statusBarLyricsEnabled by mutableStateOf(false)
    var activeLyricsState by mutableStateOf<List<LyricLine>>(emptyList())

    fun clearAbRepeat(closePanel: Boolean = true) {
        abStartMs = null
        abEndMs = null
        if (closePanel) isAbPanelOpen = false
    }

    fun dismissMiniPlayer(context: Context? = null) {
        clearAbRepeat(closePanel = true)
        controller?.pause()
        controller?.stop()
        isMiniBarVisible = false
        isMiniBarFloatingMode = false
        activeSongState = null
        context?.let {
            GmyMusicLyricsOverlayManager.hideDesktopLyrics(it)
            GmyMusicLyricsOverlayManager.hideStatusBarLyrics(it)
        }
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerMinutes = minutes.coerceAtLeast(0)
        sleepTimerRemainingSec = if (minutes > 0) minutes * 60 else 0
        waitingCurrentSongFinishToStop = false
    }

    fun executeSleepStop(context: Context) {
        controller?.pause()
        sleepTimerMinutes = 0
        sleepTimerRemainingSec = 0
        waitingCurrentSongFinishToStop = false
        GmyMusicLyricsOverlayManager.hideDesktopLyrics(context)
        GmyMusicLyricsOverlayManager.hideStatusBarLyrics(context)
        if (closeAppOnSleepEnd) {
            isMiniBarVisible = false
            activityRef?.get()?.run {
                runOnUiThread {
                    runCatching { finishAndRemoveTask() }.onFailure { finish() }
                }
            }
        }
    }

    fun updateLiveLyricOverlays(context: Context, posMs: Long) {
        val song = activeSongState ?: return
        val lines = activeLyricsState
        val idx = if (lines.isEmpty()) -1 else lines.indexOfLast { it.startMs <= posMs }.coerceAtLeast(0)
        val lineText = lines.getOrNull(idx)?.text?.takeIf { it.isNotBlank() } ?: song.title
        val subText = "${song.title} · ${song.artist}"
        if (desktopLyricsEnabled) {
            GmyMusicLyricsOverlayManager.showOrUpdateDesktopLyrics(context, lineText, subText)
        } else {
            GmyMusicLyricsOverlayManager.hideDesktopLyrics(context)
        }
        if (statusBarLyricsEnabled) {
            GmyMusicLyricsOverlayManager.showOrUpdateStatusBarLyrics(context, lineText, song.title)
        } else {
            GmyMusicLyricsOverlayManager.hideStatusBarLyrics(context)
        }
    }

    fun connect(context: Context, onReady: (MediaController) -> Unit) {
        val existing = controller
        if (existing != null && existing.isConnected) {
            syncModeFromController(existing)
            onReady(existing)
            return
        }
        val sessionToken = SessionToken(
            context.applicationContext,
            ComponentName(context.applicationContext, GmyMusicPlayerService::class.java)
        )
        controllerFuture = MediaController.Builder(context.applicationContext, sessionToken).buildAsync()
        controllerFuture?.addListener({
            val ctrl = runCatching { controllerFuture?.get() }.getOrNull()
            controller = ctrl
            if (ctrl != null) {
                syncModeFromController(ctrl)
                onReady(ctrl)
            }
        }, MoreExecutors.directExecutor())
    }

    private fun syncModeFromController(ctrl: MediaController) {
        unifiedPlayMode = when {
            ctrl.shuffleModeEnabled -> 2
            ctrl.repeatMode == Player.REPEAT_MODE_ONE -> 1
            else -> 0
        }
    }

    fun setPlaylistOrFocus(
        songs: List<GmySongItem>,
        startIndex: Int = 0,
        initialPositionMs: Long = 0L,
        forceSeekInitialPos: Boolean = false
    ): Boolean {
        val ctrl = controller ?: return false
        val target = songs.getOrNull(startIndex) ?: return false
        activePlaylistState = songs
        activeSongState = target
        isMiniBarVisible = true

        val currentId = ctrl.currentMediaItem?.mediaId
        if (currentId == target.path && ctrl.mediaItemCount > 0 && ctrl.playbackState != Player.STATE_IDLE) {
            if (forceSeekInitialPos) {
                val seekPos = initialPositionMs.coerceAtLeast(0L)
                ctrl.seekTo(seekPos)
                currentPosMsState = seekPos
            }
            if (!ctrl.isPlaying) ctrl.play()
            return false
        }
        clearAbRepeat(closePanel = false)
        val items = songs.map { song ->
            val resolvedFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(song.path))
            MediaItem.Builder()
                .setMediaId(song.path)
                .setUri(Uri.fromFile(resolvedFile))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(song.title)
                        .setArtist(song.artist)
                        .setAlbumTitle(song.album)
                        .build()
                )
                .build()
        }
        val startPos = initialPositionMs.coerceAtLeast(0L)
        ctrl.setMediaItems(items, startIndex, startPos)
        currentPosMsState = startPos
        applyUnifiedPlayMode(ctrl, unifiedPlayMode)
        ctrl.prepare()
        ctrl.play()
        return true
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    fun seekTo(posMs: Long) {
        val clamped = posMs.coerceAtLeast(0L)
        controller?.seekTo(clamped)
        currentPosMsState = clamped
    }

    fun skipNext() {
        val ctrl = controller ?: return
        clearAbRepeat(closePanel = false)
        if (ctrl.hasNextMediaItem()) ctrl.seekToNextMediaItem()
        else if (ctrl.mediaItemCount > 0) ctrl.seekTo(0, 0L)
    }

    fun skipPrev() {
        val ctrl = controller ?: return
        if (ctrl.currentPosition > 3_500L) {
            ctrl.seekTo(0L)
        } else {
            clearAbRepeat(closePanel = false)
            if (ctrl.hasPreviousMediaItem()) ctrl.seekToPreviousMediaItem()
            else if (ctrl.mediaItemCount > 0) ctrl.seekTo(ctrl.mediaItemCount - 1, 0L)
        }
    }

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float = 1.0f) {
        controller?.setPlaybackParameters(
            PlaybackParameters(speed.coerceIn(0.5f, 2.0f), pitch.coerceIn(0.5f, 2.0f))
        )
    }

    /** 单一键循环切换：0=列表循环 -> 1=单曲循环 -> 2=随机播放 */
    fun cycleUnifiedPlayMode(): Int {
        val next = (unifiedPlayMode + 1) % 3
        unifiedPlayMode = next
        controller?.let { applyUnifiedPlayMode(it, next) }
        return next
    }

    private fun applyUnifiedPlayMode(ctrl: MediaController, mode: Int) {
        when (mode) {
            1 -> {
                ctrl.shuffleModeEnabled = false
                ctrl.repeatMode = Player.REPEAT_MODE_ONE
            }
            2 -> {
                ctrl.shuffleModeEnabled = true
                ctrl.repeatMode = Player.REPEAT_MODE_ALL
            }
            else -> {
                ctrl.shuffleModeEnabled = false
                ctrl.repeatMode = Player.REPEAT_MODE_ALL
            }
        }
    }
}

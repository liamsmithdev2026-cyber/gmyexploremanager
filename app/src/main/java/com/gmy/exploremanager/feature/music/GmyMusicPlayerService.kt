package com.gmy.exploremanager.feature.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.gmy.exploremanager.ui.MainActivity
import kotlinx.coroutines.*

/**
 * Media3 MediaSessionService — 离线单机后台音乐播放、定时关闭（含“播完整首歌再停止”及“关闭软件”）与悬浮歌词联动服务
 */
@UnstableApi
class GmyMusicPlayerService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        GmyAudioEffectsManager.initPrefs(this)
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(GmyMusicSpectrumAnalyzer.audioBufferSink)))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                GmyAudioEffectsManager.attachAudioSession(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (GmyMusicController.waitingCurrentSongFinishToStop) {
                    GmyMusicController.executeSleepStop(this@GmyMusicPlayerService)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && GmyMusicController.waitingCurrentSongFinishToStop) {
                    GmyMusicController.executeSleepStop(this@GmyMusicPlayerService)
                }
            }
        })
        GmyAudioEffectsManager.attachAudioSession(player.audioSessionId)

        val activityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(activityIntent)
            .build()

        // 后台精确按真实 1000ms 累加维护定时关闭与桌面/状态栏歌词刷新
        serviceScope.launch {
            var lastSleepTickMs = SystemClock.elapsedRealtime()
            while (isActive) {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (GmyMusicController.sleepTimerRemainingSec > 0 && player.isPlaying) {
                    val deltaMs = (nowElapsed - lastSleepTickMs).coerceAtLeast(0L)
                    if (deltaMs >= 1000L) {
                        val decSec = (deltaMs / 1000L).toInt()
                        lastSleepTickMs += decSec * 1000L
                        GmyMusicController.sleepTimerRemainingSec =
                            (GmyMusicController.sleepTimerRemainingSec - decSec).coerceAtLeast(0)
                        if (GmyMusicController.sleepTimerRemainingSec <= 0) {
                            if (GmyMusicController.finishSongBeforeSleepStop) {
                                GmyMusicController.waitingCurrentSongFinishToStop = true
                            } else {
                                GmyMusicController.executeSleepStop(this@GmyMusicPlayerService)
                            }
                        }
                    }
                } else {
                    lastSleepTickMs = nowElapsed
                }
                if (GmyMusicController.waitingCurrentSongFinishToStop && player.duration > 0L) {
                    val remaining = player.duration - player.currentPosition
                    if (remaining in 0L..450L) {
                        GmyMusicController.executeSleepStop(this@GmyMusicPlayerService)
                    }
                }
                if (GmyMusicController.desktopLyricsEnabled || GmyMusicController.statusBarLyricsEnabled) {
                    GmyMusicController.updateLiveLyricOverlays(this@GmyMusicPlayerService, player.currentPosition)
                }
                val isChapterActiveNow = GmyMusicController.activeChapterLoopEnabled &&
                    GmyMusicController.activeEffectiveIntervals.isNotEmpty()
                if (isChapterActiveNow && player.isPlaying) {
                    val isManualAb = GmyMusicController.abStartMs != null && GmyMusicController.abEndMs != null
                    val jumpMs = GmyMusicController.chapterJumpEvaluator.evaluateJumpMs(
                        currentPosMs = player.currentPosition.coerceAtLeast(0L),
                        isPlaying = true,
                        isManualAbActive = isManualAb,
                        intervals = GmyMusicController.activeEffectiveIntervals
                    )
                    if (jumpMs != null) {
                        player.seekTo(jumpMs)
                    }
                }
                delay(if (isChapterActiveNow && player.isPlaying) 50L else 450L)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        serviceScope.cancel()
        GmyMusicLyricsOverlayManager.hideDesktopLyrics(this)
        GmyMusicLyricsOverlayManager.hideStatusBarLyrics(this)
        GmyAudioEffectsManager.releaseEffects()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}

package com.gmy.exploremanager.feature.viewer

import android.content.Context
import android.view.LayoutInflater
import androidx.media3.ui.PlayerView
import com.gmy.exploremanager.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 膨胀使用 TextureView 的 PlayerView，确保在 WindowManager 悬浮窗与 Compose 圆角裁剪中拥有顺滑圆角，
 * 彻底消除 SurfaceView 打孔导致的直角棱角。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun createRoundedTexturePlayerView(context: Context): PlayerView {
    return LayoutInflater.from(context).inflate(
        R.layout.gmy_overlay_texture_player_view,
        null,
        false
    ) as PlayerView
}

@Serializable
data class VideoAbSegment(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val enabled: Boolean = true
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

@Serializable
data class VideoAbGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val segments: List<VideoAbSegment> = emptyList(),
    val perSegmentRepeat: Int = 1,
    val loopGroup: Boolean = true
)

@Serializable
data class VideoAbMemoryRecord(
    val videoKey: String,
    val groups: List<VideoAbGroup> = emptyList(),
    val activeGroupId: String? = null,
    val isStitchedPlayActive: Boolean = false
)

/**
 * 视频分组分段 AB 精听拼接循环持久化仓库（支持记忆功能，按视频自动保存与恢复）
 */
object VideoListeningAbStore {
    private const val PREF_NAME = "gmy_video_ab_listening_store"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun keyForVideo(videoPath: String): String {
        val f = File(videoPath)
        val raw = "${f.absolutePath}|${f.name}"
        return "ab_rec_${raw.hashCode()}"
    }

    fun load(context: Context, videoPath: String): VideoAbMemoryRecord {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = keyForVideo(videoPath)
        val raw = prefs.getString(key, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val decoded = json.decodeFromString<VideoAbMemoryRecord>(raw)
                if (decoded.groups.isNotEmpty()) return decoded
            }
        }
        val defaultGroup = VideoAbGroup(
            id = "sec_1",
            name = "Section 1",
            segments = emptyList(),
            perSegmentRepeat = 1,
            loopGroup = true
        )
        return VideoAbMemoryRecord(
            videoKey = key,
            groups = listOf(defaultGroup),
            activeGroupId = defaultGroup.id,
            isStitchedPlayActive = false
        )
    }

    fun save(context: Context, videoPath: String, record: VideoAbMemoryRecord) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = keyForVideo(videoPath)
        val normalized = record.copy(videoKey = key)
        runCatching {
            prefs.edit().putString(key, json.encodeToString(normalized)).apply()
        }
    }

    /**
     * 规范化并返回当前启用的、按时间排序的有效精听段列表。
     */
    fun resolveActiveSegments(record: VideoAbMemoryRecord): List<VideoAbSegment> {
        if (!record.isStitchedPlayActive) return emptyList()
        val grp = record.groups.firstOrNull { it.id == record.activeGroupId }
            ?: record.groups.firstOrNull()
            ?: return emptyList()
        return grp.segments
            .filter { it.enabled && it.endMs > it.startMs + 250L }
            .sortedBy { it.startMs }
    }
}

/**
 * 在视频播放器与桌面悬浮小窗间共享的当前活跃精听分段上下文（支持退回桌面继续分段跳播磨耳朵）
 */
object ActiveVideoAbPlaybackBridge {
    @Volatile
    var videoPath: String = ""

    @Volatile
    var activeGroupName: String = ""

    @Volatile
    var activeSegments: List<VideoAbSegment> = emptyList()

    @Volatile
    var perSegmentRepeat: Int = 1

    @Volatile
    var loopGroup: Boolean = true

    @Volatile
    var currentSegmentIndex: Int = 0

    @Volatile
    var currentSegmentPass: Int = 1

    fun syncFromRecord(path: String, record: VideoAbMemoryRecord) {
        videoPath = path
        val grp = record.groups.firstOrNull { it.id == record.activeGroupId } ?: record.groups.firstOrNull()
        activeGroupName = grp?.name.orEmpty()
        perSegmentRepeat = (grp?.perSegmentRepeat ?: 1).coerceIn(1, 5)
        loopGroup = grp?.loopGroup ?: true
        activeSegments = VideoListeningAbStore.resolveActiveSegments(record)
        currentSegmentIndex = 0
        currentSegmentPass = 1
    }

    fun clear() {
        videoPath = ""
        activeGroupName = ""
        activeSegments = emptyList()
        perSegmentRepeat = 1
        loopGroup = true
        currentSegmentIndex = 0
        currentSegmentPass = 1
    }

    /**
     * 根据当前播放进度推进分段状态机：
     * - 如果当前进度超出当前段 endMs，重复本段（若 perSegmentRepeat > 1）或无缝跳入下一段 startMs，
     *   全部播放完毕后按 loopGroup 决定回到第 0 段循环或暂停。
     * - 返回需要 seekTo 的目标毫秒数（null 表示无需跳转）。
     */
    fun evaluateNextJumpMs(currentPosMs: Long, isPlaying: Boolean): Long? {
        val segs = activeSegments
        if (segs.isEmpty() || !isPlaying) return null
        val safeIdx = currentSegmentIndex.coerceIn(0, segs.lastIndex)
        currentSegmentIndex = safeIdx
        val curSeg = segs[safeIdx]

        // 若播放头落在当前段之前（例如刚开启或用户拖到前段），自动对齐到当前段起点
        if (currentPosMs + 350L < curSeg.startMs) {
            return curSeg.startMs
        }

        if (currentPosMs >= curSeg.endMs) {
            if (currentSegmentPass < perSegmentRepeat) {
                currentSegmentPass++
                return curSeg.startMs
            }
            currentSegmentPass = 1
            return if (safeIdx < segs.lastIndex) {
                currentSegmentIndex = safeIdx + 1
                segs[currentSegmentIndex].startMs
            } else if (loopGroup) {
                currentSegmentIndex = 0
                segs[0].startMs
            } else {
                -1L
            }
        }
        return null
    }
}

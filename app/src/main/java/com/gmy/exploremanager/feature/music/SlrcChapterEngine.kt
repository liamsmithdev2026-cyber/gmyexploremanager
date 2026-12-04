package com.gmy.exploremanager.feature.music

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * SLRC v1.1 章节循环色板：天蓝、青绿、浅紫、暖橙
 */
val SlrcChapterPalette = listOf(
    Color(0xFF4DA3FF),
    Color(0xFF2DD4BF),
    Color(0xFFA78BFA),
    Color(0xFFFB923C)
)

@Serializable
data class SlrcChapterUiConfig(
    val isChapterLoopEnabled: Boolean = true,
    val selectedChapterIds: Set<Int> = emptySet(),
    val preRollOffsetMs: Long = -300L
)

data class EffectiveChapterInterval(
    val startMs: Long,
    val endMs: Long
)

data class ChapterProgressCapsule(
    val chapterId: Int,
    val startFrac: Float,
    val endFrac: Float,
    val isSelected: Boolean,
    val color: Color
)

/**
 * 本地记忆持久化仓库：以 `文件名 + durationMs` 作为 mediaKey 记忆每个音频/视频的章节选择与防抢词提前量。
 */
object SlrcChapterPrefsStore {
    private const val PREF_NAME = "gmy_slrc_chapter_prefs_v1"

    fun buildMediaKey(mediaPath: String, durationMs: Long): String {
        val cleanName = File(mediaPath).name
        return "slrc_chap_${cleanName}|${durationMs.coerceAtLeast(0L)}".hashCode().toString()
    }

    fun load(
        context: Context,
        mediaPath: String,
        durationMs: Long,
        chapters: List<SlrcChapter>
    ): SlrcChapterUiConfig {
        if (chapters.isEmpty()) return SlrcChapterUiConfig(isChapterLoopEnabled = false)
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = buildMediaKey(mediaPath, durationMs)
        val raw = prefs.getString(key, null)
            ?: if (durationMs > 0L) prefs.getString(buildMediaKey(mediaPath, 0L), null) else null
        if (!raw.isNullOrBlank()) {
            runCatching {
                val decoded = SlrcJsonConfig.json.decodeFromString<SlrcChapterUiConfig>(raw)
                val validIds = chapters.map { it.id }.toSet()
                return decoded.copy(
                    selectedChapterIds = decoded.selectedChapterIds.intersect(validIds),
                    preRollOffsetMs = decoded.preRollOffsetMs.coerceIn(-1000L, 500L)
                )
            }
        }
        val defaultSelected = chapters.filter { it.defaultPlay }.map { it.id }.toSet()
        return SlrcChapterUiConfig(
            isChapterLoopEnabled = true,
            selectedChapterIds = defaultSelected,
            preRollOffsetMs = -300L
        )
    }

    fun save(
        context: Context,
        mediaPath: String,
        durationMs: Long,
        config: SlrcChapterUiConfig
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val normalized = config.copy(preRollOffsetMs = config.preRollOffsetMs.coerceIn(-1000L, 500L))
        val encoded = runCatching { SlrcJsonConfig.json.encodeToString(normalized) }.getOrNull() ?: return
        val editor = prefs.edit()
        editor.putString(buildMediaKey(mediaPath, durationMs), encoded)
        if (durationMs > 0L) {
            editor.putString(buildMediaKey(mediaPath, 0L), encoded)
        }
        editor.apply()
    }
}

/**
 * 为已勾选的章节分配主题色映射（未勾选返回 null）。
 */
fun assignSelectedChapterColors(
    chapters: List<SlrcChapter>,
    selectedChapterIds: Set<Int>
): Map<Int, Color> {
    val result = linkedMapOf<Int, Color>()
    var colorIdx = 0
    chapters.sortedBy { it.start }.forEach { ch ->
        if (ch.id in selectedChapterIds) {
            result[ch.id] = SlrcChapterPalette[colorIdx % SlrcChapterPalette.size]
            colorIdx++
        }
    }
    return result
}

/**
 * 计算带上防抢词偏移量 `preRollOffsetMs` 并合并相邻无缝衔接区间后的有效播放区间。
 */
fun computeEffectiveIntervals(
    chapters: List<SlrcChapter>,
    selectedChapterIds: Set<Int>,
    preRollOffsetMs: Long
): List<EffectiveChapterInterval> {
    val raw = chapters
        .filter { it.id in selectedChapterIds && it.end > it.start }
        .sortedBy { it.start }
        .map { ch ->
            val effStart = max(0L, ch.start + preRollOffsetMs)
            val effEnd = ch.end.coerceAtLeast(effStart + 80L)
            EffectiveChapterInterval(effStart, effEnd)
        }
    if (raw.isEmpty()) return emptyList()

    val merged = mutableListOf<EffectiveChapterInterval>()
    var cur = raw.first()
    for (i in 1 until raw.size) {
        val next = raw[i]
        if (next.startMs <= cur.endMs + 60L) {
            cur = EffectiveChapterInterval(cur.startMs, max(cur.endMs, next.endMs))
        } else {
            merged.add(cur)
            cur = next
        }
    }
    merged.add(cur)
    return merged
}

/**
 * 计算多色分段胶囊进度条的渲染分段。
 */
fun buildProgressChapterCapsules(
    chapters: List<SlrcChapter>,
    selectedChapterIds: Set<Int>,
    totalDurationMs: Long
): List<ChapterProgressCapsule> {
    if (chapters.isEmpty() || totalDurationMs <= 0L) return emptyList()
    val safeDur = totalDurationMs.toFloat().coerceAtLeast(1f)
    val colorMap = assignSelectedChapterColors(chapters, selectedChapterIds)
    return chapters.sortedBy { it.start }.mapNotNull { ch ->
        if (ch.end <= ch.start) return@mapNotNull null
        val sFrac = (ch.start.toFloat() / safeDur).coerceIn(0f, 1f)
        val eFrac = (ch.end.toFloat() / safeDur).coerceIn(sFrac, 1f)
        val isSel = ch.id in selectedChapterIds
        ChapterProgressCapsule(
            chapterId = ch.id,
            startFrac = sFrac,
            endFrac = eFrac,
            isSelected = isSel,
            color = colorMap[ch.id] ?: Color.White.copy(alpha = 0.22f)
        )
    }
}

/**
 * 计算需要压暗透明度 (`alpha = 0.45f`) 的未勾选章节对应句子 ID 集合。
 */
fun computeDimmedSegmentIds(
    doc: SlrcDocument?,
    config: SlrcChapterUiConfig
): Set<Int> {
    if (doc == null || doc.chapters.isEmpty() || !config.isChapterLoopEnabled) return emptySet()
    val dimmed = hashSetOf<Int>()
    doc.segments.forEach { seg ->
        val matchedChapters = doc.chapters.filter { ch ->
            val rangeMatch = ch.segRange.size >= 2 && seg.id in ch.segRange[0]..ch.segRange[1]
            val timeMatch = seg.start >= ch.start && seg.start < ch.end
            rangeMatch || timeMatch
        }
        if (matchedChapters.isNotEmpty() && matchedChapters.none { it.id in config.selectedChapterIds }) {
            dimmed.add(seg.id)
        }
    }
    return dimmed
}

/**
 * 防抖章节跳播评估器（50ms 轮询安全，避免 ExoPlayer 异步 seek 完成前重复触发跳转）。
 */
class SlrcChapterJumpEvaluator {
    private var lastJumpTargetMs: Long = -1L
    private var lastJumpClockMs: Long = 0L

    fun reset() {
        lastJumpTargetMs = -1L
        lastJumpClockMs = 0L
    }

    fun evaluateJumpMs(
        currentPosMs: Long,
        isPlaying: Boolean,
        isManualAbActive: Boolean,
        intervals: List<EffectiveChapterInterval>
    ): Long? {
        if (!isPlaying || isManualAbActive || intervals.isEmpty()) return null

        val now = SystemClock.elapsedRealtime()
        if (lastJumpTargetMs >= 0L && now - lastJumpClockMs < 220L) {
            return null
        }

        // 若当前进度仍在任一有效区间内部（未越过 endMs - 50ms），继续正常播放
        val insideValid = intervals.any { currentPosMs >= it.startMs && currentPosMs < it.endMs - 50L }
        if (insideValid) return null

        // 若落在废话区 / 章节末尾：跳到下一个有效区间起点；若已过最后一章，则跳回第一章形成无限闭环
        val nextInterval = intervals.firstOrNull { it.startMs > currentPosMs } ?: intervals.first()
        val target = nextInterval.startMs

        // 防止已经在目标附近仍重复跳转
        if (kotlin.math.abs(currentPosMs - target) < 40L) return null

        lastJumpTargetMs = target
        lastJumpClockMs = now
        return target
    }
}

private fun formatChapterClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

private fun cleanChapterLoopShortTitle(raw: String): String {
    val trimmed = raw.trim()
    val colonIdx = trimmed.indexOfAny(charArrayOf(':', '：'))
    val candidate = if (colonIdx in 1..14) trimmed.substring(0, colonIdx).trim() else trimmed
    return if (candidate.length > 14) candidate.take(14) + "…" else candidate
}

/**
 * 「章节管理」二级底部弹窗（1:1 复刻理想效果图：总开关 + 一键去废话/全选 + 同色圆点章节卡片 + 防抢词微调 + 循环顺序预览）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlrcChapterManagerBottomSheet(
    chapters: List<SlrcChapter>,
    config: SlrcChapterUiConfig,
    onUpdateConfig: (SlrcChapterUiConfig) -> Unit,
    onSeekToChapter: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.start } }
    val colorMap = remember(sortedChapters, config.selectedChapterIds) {
        assignSelectedChapterColors(sortedChapters, config.selectedChapterIds)
    }
    val selectedOrdered = remember(sortedChapters, config.selectedChapterIds) {
        sortedChapters.filter { it.id in config.selectedChapterIds }
    }
    val blueAccent = Color(0xFF4DA3FF)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF171921),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.24f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部栏：标题 + 总开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "章节管理",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Switch(
                    checked = config.isChapterLoopEnabled,
                    onCheckedChange = { checked ->
                        onUpdateConfig(config.copy(isChapterLoopEnabled = checked))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = blueAccent,
                        uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                        uncheckedTrackColor = Color(0xFF2B2E3B)
                    )
                )
            }

            // 快捷胶囊按钮：一键去废话 | 全选
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color(0xFF3B82F6),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            val contentIds = sortedChapters
                                .filter { it.type != "filler" && (it.defaultPlay || it.type == "content") }
                                .map { it.id }
                                .toSet()
                                .ifEmpty { sortedChapters.filter { it.defaultPlay }.map { it.id }.toSet() }
                            onUpdateConfig(
                                config.copy(
                                    isChapterLoopEnabled = true,
                                    selectedChapterIds = contentIds
                                )
                            )
                        }
                ) {
                    Text(
                        text = "一键去废话",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                Surface(
                    color = Color(0xFF262934),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            onUpdateConfig(
                                config.copy(
                                    isChapterLoopEnabled = true,
                                    selectedChapterIds = sortedChapters.map { it.id }.toSet()
                                )
                            )
                        }
                ) {
                    Text(
                        text = "全选",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // 章节列表
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(sortedChapters, key = { it.id }) { ch ->
                    val isSelected = ch.id in config.selectedChapterIds
                    val isFiller = ch.type.equals("filler", ignoreCase = true)
                    val dotColor = colorMap[ch.id] ?: Color.White.copy(alpha = 0.18f)
                    val effectiveStart = max(0L, ch.start + config.preRollOffsetMs)

                    Surface(
                        color = if (isSelected) Color(0xFF232632) else Color(0xFF1D202A),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onSeekToChapter(effectiveStart)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // 勾选圆圈
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) blueAccent else Color.Transparent)
                                    .border(
                                        width = if (isSelected) 0.dp else 1.5.dp,
                                        color = if (isSelected) blueAccent else Color.White.copy(alpha = 0.28f),
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        val nextIds = if (isSelected) {
                                            config.selectedChapterIds - ch.id
                                        } else {
                                            config.selectedChapterIds + ch.id
                                        }
                                        onUpdateConfig(config.copy(selectedChapterIds = nextIds))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }

                            // 与进度条同色圆点
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )

                            // 章节标题 + 正文/废话标签
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%02d. %s", ch.id, ch.title),
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.42f),
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    color = when {
                                        isFiller -> Color.White.copy(alpha = 0.08f)
                                        isSelected -> dotColor.copy(alpha = 0.18f)
                                        else -> Color.White.copy(alpha = 0.08f)
                                    },
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (isFiller) "废话" else "正文",
                                        color = when {
                                            isFiller -> Color.White.copy(alpha = 0.45f)
                                            isSelected -> dotColor
                                            else -> Color.White.copy(alpha = 0.45f)
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            // 右侧起止时间
                            Text(
                                text = "${formatChapterClock(ch.start)} - ${formatChapterClock(ch.end)}",
                                color = if (isSelected) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.38f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // 防抢词微调模块（每章开头提前 -1.0s ~ +0.5s，步进 0.1s）
            Surface(
                color = Color(0xFF1F222D),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val offsetTenths = (config.preRollOffsetMs / 100f).roundToInt().coerceIn(-10, 5)
                val formattedOffset = if (offsetTenths > 0) {
                    String.format(Locale.US, "+%.1fs", offsetTenths / 10f)
                } else {
                    String.format(Locale.US, "%.1fs", offsetTenths / 10f)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "防抢词微调（每章开头提前）",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = formattedOffset,
                            color = blueAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = Color(0xFF2B2F3C),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = offsetTenths > -10) {
                                    val nextMs = ((offsetTenths - 1).coerceIn(-10, 5)) * 100L
                                    onUpdateConfig(config.copy(preRollOffsetMs = nextMs))
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Remove,
                                    contentDescription = "提前 0.1 秒",
                                    tint = if (offsetTenths > -10) Color.White else Color.White.copy(alpha = 0.3f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Slider(
                            value = offsetTenths.toFloat(),
                            valueRange = -10f..5f,
                            steps = 14,
                            onValueChange = { raw ->
                                val nextTenths = raw.roundToInt().coerceIn(-10, 5)
                                onUpdateConfig(config.copy(preRollOffsetMs = nextTenths * 100L))
                            },
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = blueAccent,
                                activeTrackColor = blueAccent,
                                inactiveTrackColor = Color(0xFF343846)
                            )
                        )

                        Surface(
                            color = Color(0xFF2B2F3C),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = offsetTenths < 5) {
                                    val nextMs = ((offsetTenths + 1).coerceIn(-10, 5)) * 100L
                                    onUpdateConfig(config.copy(preRollOffsetMs = nextMs))
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "延后 0.1 秒",
                                    tint = if (offsetTenths < 5) Color.White else Color.White.copy(alpha = 0.3f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 42.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("-1.0s", color = Color.White.copy(alpha = 0.48f), fontSize = 11.sp)
                        Text("+0.5s", color = Color.White.copy(alpha = 0.48f), fontSize = 11.sp)
                    }
                }
            }

            // 循环顺序预览
            val loopOrderText = remember(selectedOrdered, config.isChapterLoopEnabled) {
                if (!config.isChapterLoopEnabled) {
                    "章节跳播已关闭 · 按正常顺序播放"
                } else if (selectedOrdered.isEmpty()) {
                    "尚未勾选任何章节"
                } else {
                    val names = selectedOrdered.map { cleanChapterLoopShortTitle(it.title) }
                    "循环顺序：" + (names + names.first()).joinToString(" → ")
                }
            }
            Text(
                text = loopOrderText,
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            // 关闭按钮
            Text(
                text = "关闭",
                color = Color(0xFF7DAEFF),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onDismiss() }
                    .padding(vertical = 8.dp)
            )
        }
    }
}

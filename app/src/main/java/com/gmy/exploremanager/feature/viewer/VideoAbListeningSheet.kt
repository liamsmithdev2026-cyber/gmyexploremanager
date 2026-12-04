package com.gmy.exploremanager.feature.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import java.util.UUID

internal fun formatAbPreciseTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val tenths = (safe % 1000L) / 100L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d.%d", hours, mins, secs, tenths)
    } else {
        String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
    }
}

internal fun formatAbDurationShort(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0L) "${mins}分${secs}秒" else "${secs}秒"
}

/**
 * 播放器「边看边打点」悬浮精听打点条：
 * 用户一边拖动/播放视频，一边按 [设A点] -> [设B点并加入] 即可快速截取多段不连续视频（如雅思 1~5题 + 6~10题），
 * 自动写入分组并持久化记忆。
 */
@Composable
fun VideoAbLiveMarkerBar(
    groupName: String,
    segmentCount: Int,
    currentPosMs: Long,
    pendingStartMs: Long?,
    isPlaying: Boolean,
    onRewind5s: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onForward5s: () -> Unit,
    onSetPointA: () -> Unit,
    onSavePointB: () -> Unit,
    onClearPendingA: () -> Unit,
    onOpenSheet: () -> Unit,
    onCloseBar: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xFF10131C).copy(alpha = 0.92f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.55f)),
        shadowElevation = 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clickable(enabled = false) {}
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
                    Surface(
                        color = Color(0xFF3B82F6).copy(alpha = 0.22f),
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = "打点 · $groupName (${segmentCount}段)",
                            color = Color(0xFF60A5FA),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = formatAbPreciseTime(currentPosMs),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onOpenSheet,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("分组管理", color = Color(0xFF60A5FA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onCloseBar, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭打点条", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 快捷微调播放定位：-5s | 播/停 | +5s
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onRewind5s() }
                ) {
                    Text("-5s", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp))
                }
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onTogglePlayPause() }
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "播放/暂停",
                        tint = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp).size(18.dp)
                    )
                }
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onForward5s() }
                ) {
                    Text("+5s", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp))
                }

                // 设 A 点
                val hasA = pendingStartMs != null
                Button(
                    onClick = if (hasA) onClearPendingA else onSetPointA,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasA) Color(0xFFF59E0B).copy(alpha = 0.22f) else Color(0xFF2563EB)
                    ),
                    border = if (hasA) BorderStroke(1.dp, Color(0xFFF59E0B)) else null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Text(
                        text = if (hasA) "A:${formatAbPreciseTime(pendingStartMs!!)} ✕" else "设 A 点",
                        color = if (hasA) Color(0xFFFBBF24) else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                // 设 B 点并保存进分组
                val canSaveB = pendingStartMs != null && currentPosMs > pendingStartMs + 300L
                Button(
                    enabled = canSaveB,
                    onClick = onSavePointB,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        disabledContainerColor = Color.White.copy(alpha = 0.12f)
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Text(
                        text = "设 B 并保存",
                        color = if (canSaveB) Color.Black else Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * 「AB分段精听」工作台底部抽屉（支持分组分段、拼接连播跳过中间空白、持久化记忆）
 */
@Composable
fun VideoAbListeningSheet(
    record: VideoAbMemoryRecord,
    currentPosMs: Long,
    totalDurationMs: Long,
    isLandscape: Boolean,
    onUpdateRecord: (VideoAbMemoryRecord) -> Unit,
    onSeekAndPlay: (Long) -> Unit,
    onStartLiveMarkerMode: () -> Unit,
    onDismiss: () -> Unit
) {
    val activeGroup = remember(record) {
        record.groups.firstOrNull { it.id == record.activeGroupId } ?: record.groups.firstOrNull()
    }
    val sortedSegments = remember(activeGroup) {
        activeGroup?.segments?.sortedBy { it.startMs }.orEmpty()
    }
    val enabledSegments = remember(sortedSegments) {
        sortedSegments.filter { it.enabled && it.endMs > it.startMs + 250L }
    }
    val netListeningMs = remember(enabledSegments) {
        enabledSegments.sumOf { it.durationMs }
    }
    val skippedGapMs = remember(enabledSegments) {
        if (enabledSegments.size <= 1) 0L
        else {
            val span = (enabledSegments.last().endMs - enabledSegments.first().startMs).coerceAtLeast(0L)
            (span - netListeningMs).coerceAtLeast(0L)
        }
    }

    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var newGroupNameInput by remember { mutableStateOf("") }
    var groupToEdit by remember { mutableStateOf<VideoAbGroup?>(null) }
    var editGroupNameInput by remember { mutableStateOf("") }
    var segmentToEdit by remember { mutableStateOf<VideoAbSegment?>(null) }

    fun updateActiveGroup(transform: (VideoAbGroup) -> VideoAbGroup) {
        val target = activeGroup ?: return
        val updatedGroups = record.groups.map { if (it.id == target.id) transform(it) else it }
        onUpdateRecord(record.copy(groups = updatedGroups))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            color = Color(0xFF0E1016).copy(alpha = 0.97f),
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(if (isLandscape) 0.86f else 0.72f)
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 顶部标题与关闭
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "AB 分段精听 · 拼接连播",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (record.isStitchedPlayActive && enabledSegments.isNotEmpty()) {
                                Surface(
                                    color = Color(0xFF10B981).copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = "精听连播中",
                                        color = Color(0xFF34D399),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "按分组记忆多段精华，自动跳过中间无关片段连贯磨耳朵",
                            color = Color.White.copy(alpha = 0.58f),
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White.copy(alpha = 0.75f))
                    }
                }

                // 2. 分组标签栏（Section 1 / Section 2 / 新建分组）
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(record.groups, key = { it.id }) { grp ->
                        val selected = grp.id == activeGroup?.id
                        Surface(
                            color = if (selected) Color(0xFF3B82F6).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) Color(0xFF5CA8FF) else Color.White.copy(alpha = 0.14f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onUpdateRecord(record.copy(activeGroupId = grp.id))
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${grp.name} (${grp.segments.size})",
                                    color = if (selected) Color(0xFF93C5FD) else Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "编辑分组",
                                        tint = Color(0xFF93C5FD),
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable {
                                                groupToEdit = grp
                                                editGroupNameInput = grp.name
                                            }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    newGroupNameInput = "Section ${record.groups.size + 1}"
                                    showCreateGroupDialog = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(14.dp))
                                Text("新建分组", color = Color(0xFF60A5FA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // 3. 当前分组统计与连播选项卡片
                if (activeGroup != null) {
                    Surface(
                        color = Color.White.copy(alpha = 0.05f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (enabledSegments.isEmpty()) {
                                        "当前分组暂无启用片段"
                                    } else {
                                        "已拼 ${enabledSegments.size} 段 · 净听力 ${formatAbDurationShort(netListeningMs)}" +
                                            if (skippedGapMs > 500L) " · 跳过 ${formatAbDurationShort(skippedGapMs)}" else ""
                                    },
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = onStartLiveMarkerMode,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Icon(Icons.Default.AddLocationAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("边看边打点", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("单段读:", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
                                    listOf(1, 2, 3).forEach { rep ->
                                        val isCurRep = activeGroup.perSegmentRepeat == rep
                                        Surface(
                                            color = if (isCurRep) Color(0xFF3B82F6) else Color.White.copy(alpha = 0.08f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { updateActiveGroup { it.copy(perSegmentRepeat = rep) } }
                                        ) {
                                            Text(
                                                text = "${rep}遍",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = if (isCurRep) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.clickable {
                                        updateActiveGroup { it.copy(loopGroup = !it.loopGroup) }
                                    }
                                ) {
                                    Text("循环整组", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                                    Switch(
                                        checked = activeGroup.loopGroup,
                                        onCheckedChange = { checked -> updateActiveGroup { it.copy(loopGroup = checked) } },
                                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF3B82F6))
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. 分段列表
                if (sortedSegments.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(38.dp))
                            Text(
                                text = "把分散的听力题干（如第1~5题、第6~10题）拼成一段",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "点击「边看边打点」在播放画面中标记 A/B 点，自动保存并记住分组，下次打开无需重新裁剪！",
                                color = Color.White.copy(alpha = 0.58f),
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(sortedSegments, key = { _, seg -> seg.id }) { idx, seg ->
                            Surface(
                                color = if (seg.enabled) Color(0xFF171B26) else Color.White.copy(alpha = 0.04f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (seg.enabled) Color(0xFF3B82F6).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = seg.enabled,
                                        onCheckedChange = { checked ->
                                            updateActiveGroup { grp ->
                                                grp.copy(segments = grp.segments.map { if (it.id == seg.id) it.copy(enabled = checked) else it })
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = Color(0xFF3B82F6),
                                            uncheckedColor = Color.White.copy(alpha = 0.5f)
                                        )
                                    )

                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "#${idx + 1}",
                                                color = Color(0xFF60A5FA),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = seg.label,
                                                color = if (seg.enabled) Color.White else Color.White.copy(alpha = 0.5f),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = "${formatAbPreciseTime(seg.startMs)} → ${formatAbPreciseTime(seg.endMs)}  (${formatAbDurationShort(seg.durationMs)})",
                                            color = Color.White.copy(alpha = 0.65f),
                                            fontSize = 11.sp
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            onSeekAndPlay(seg.startMs)
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "试听该段", tint = Color(0xFF34D399), modifier = Modifier.size(20.dp))
                                    }
                                    IconButton(
                                        onClick = { segmentToEdit = seg },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Tune, contentDescription = "微调片段", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            updateActiveGroup { grp ->
                                                grp.copy(segments = grp.segments.filterNot { it.id == seg.id })
                                            }
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除片段", tint = Color(0xFFF87171), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. 底部主控按钮行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (record.isStitchedPlayActive) {
                        OutlinedButton(
                            onClick = {
                                onUpdateRecord(record.copy(isStitchedPlayActive = false))
                            },
                            border = BorderStroke(1.dp, Color(0xFFF87171)),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("停止精听连播", color = Color(0xFFF87171), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            enabled = enabledSegments.isNotEmpty(),
                            onClick = {
                                val first = enabledSegments.firstOrNull() ?: return@Button
                                ActiveVideoAbPlaybackBridge.currentSegmentIndex = 0
                                ActiveVideoAbPlaybackBridge.currentSegmentPass = 1
                                onSeekAndPlay(first.startMs)
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6)),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("从第1段重播", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            enabled = enabledSegments.isNotEmpty(),
                            onClick = {
                                val first = enabledSegments.firstOrNull() ?: return@Button
                                onUpdateRecord(record.copy(isStitchedPlayActive = true))
                                ActiveVideoAbPlaybackBridge.currentSegmentIndex = 0
                                ActiveVideoAbPlaybackBridge.currentSegmentPass = 1
                                onSeekAndPlay(first.startMs)
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF3B82F6),
                                disabledContainerColor = Color.White.copy(alpha = 0.12f)
                            ),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (enabledSegments.isEmpty()) "请先点击「边看边打点」添加片段"
                                else "开始连播「${activeGroup?.name ?: "本组"}」(${enabledSegments.size}段无缝拼接)",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // 新建分组弹窗
    if (showCreateGroupDialog) {
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            containerColor = Color(0xFF1C1F2A),
            title = { Text("新建听力分组", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newGroupNameInput,
                    onValueChange = { newGroupNameInput = it },
                    singleLine = true,
                    placeholder = { Text("例如：Section 1 / 错题精听") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanName = newGroupNameInput.trim().ifBlank { "Section ${record.groups.size + 1}" }
                        val created = VideoAbGroup(id = UUID.randomUUID().toString(), name = cleanName)
                        onUpdateRecord(
                            record.copy(
                                groups = record.groups + created,
                                activeGroupId = created.id
                            )
                        )
                        showCreateGroupDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                ) {
                    Text("创建", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) {
                    Text("取消", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    // 重命名 / 删除分组弹窗
    val editingGroup = groupToEdit
    if (editingGroup != null) {
        AlertDialog(
            onDismissRequest = { groupToEdit = null },
            containerColor = Color(0xFF1C1F2A),
            title = { Text("编辑分组", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editGroupNameInput,
                        onValueChange = { editGroupNameInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (record.groups.size > 1) {
                        TextButton(
                            onClick = {
                                val remaining = record.groups.filterNot { it.id == editingGroup.id }
                                val nextActive = remaining.firstOrNull()?.id
                                onUpdateRecord(
                                    record.copy(
                                        groups = remaining,
                                        activeGroupId = nextActive,
                                        isStitchedPlayActive = if (record.activeGroupId == editingGroup.id) false else record.isStitchedPlayActive
                                    )
                                )
                                groupToEdit = null
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("删除此分组", color = Color(0xFFF87171))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = editGroupNameInput.trim().ifBlank { editingGroup.name }
                        onUpdateRecord(
                            record.copy(groups = record.groups.map { if (it.id == editingGroup.id) it.copy(name = clean) else it })
                        )
                        groupToEdit = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                ) {
                    Text("保存", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { groupToEdit = null }) {
                    Text("取消", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    // 片段名称与 A/B 毫秒微调弹窗
    val editingSeg = segmentToEdit
    if (editingSeg != null) {
        var labelState by remember(editingSeg.id) { mutableStateOf(editingSeg.label) }
        var startState by remember(editingSeg.id) { mutableLongStateOf(editingSeg.startMs) }
        var endState by remember(editingSeg.id) { mutableLongStateOf(editingSeg.endMs) }

        AlertDialog(
            onDismissRequest = { segmentToEdit = null },
            containerColor = Color(0xFF1C1F2A),
            title = { Text("编辑与微调片段", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = labelState,
                        onValueChange = { labelState = it },
                        label = { Text("片段名称 (如：第1~5题)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    AbTimeNudgeRow(
                        title = "A点起点",
                        timeMs = startState,
                        maxMs = (endState - 300L).coerceAtLeast(0L),
                        currentVideoPosMs = currentPosMs,
                        onChange = { next -> startState = next.coerceIn(0L, (endState - 300L).coerceAtLeast(0L)) }
                    )
                    AbTimeNudgeRow(
                        title = "B点终点",
                        timeMs = endState,
                        maxMs = totalDurationMs.coerceAtLeast(startState + 300L),
                        currentVideoPosMs = currentPosMs,
                        onChange = { next ->
                            endState = next.coerceIn(startState + 300L, totalDurationMs.coerceAtLeast(startState + 300L))
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val finalLabel = labelState.trim().ifBlank { editingSeg.label }
                        updateActiveGroup { grp ->
                            grp.copy(
                                segments = grp.segments.map {
                                    if (it.id == editingSeg.id) {
                                        it.copy(label = finalLabel, startMs = startState, endMs = endState)
                                    } else it
                                }
                            )
                        }
                        segmentToEdit = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                ) {
                    Text("保存修改", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { segmentToEdit = null }) {
                    Text("取消", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }
}

@Composable
private fun AbTimeNudgeRow(
    title: String,
    timeMs: Long,
    maxMs: Long,
    currentVideoPosMs: Long,
    onChange: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$title: ${formatAbPreciseTime(timeMs)}", color = Color(0xFF93C5FD), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "设为当前",
                color = Color(0xFF34D399),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onChange(currentVideoPosMs.coerceAtMost(maxMs)) }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(-2000L to "-2s", -500L to "-0.5s", 500L to "+0.5s", 2000L to "+2s").forEach { (delta, lbl) ->
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { onChange((timeMs + delta).coerceIn(0L, maxMs)) }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 5.dp)) {
                        Text(lbl, color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

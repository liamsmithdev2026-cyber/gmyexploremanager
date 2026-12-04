package com.gmy.exploremanager.feature.music

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.ui.theme.GmyColors
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private data class MoreMenuGridItem(
    val title: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val badge: String? = null,
    val onClick: () -> Unit
)

/**
 * 酷狗风「更多 (⋮)」底部功能弹窗：
 * - 第 2 层主唱片页：保留 6 宫格核心播放与系统功能 + 对齐搜同目录/粘贴挂载 + 音量滑条
 * - 第 3 层歌词文稿页：集中提供歌词设置 / 桌面歌词 / 状态栏歌词 / 字号 + SLRC 阅读模式与 5 项样式开关
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoreActionsBottomSheet(
    context: Context,
    isLyricsPage: Boolean = false,
    song: GmySongItem?,
    albumBitmap: Bitmap?,
    sleepTimerRemainingSec: Int,
    visualStyle: MusicPlayerVisualStyle,
    playbackSpeed: Float,
    eqActive: Boolean,
    desktopLyricsOn: Boolean,
    statusBarLyricsOn: Boolean,
    transcriptExpanded: Boolean = false,
    lyricFontSp: Int,
    translationMode: SlrcTranslationMode = SlrcTranslationMode.PEEK,
    showTimestamp: Boolean = true,
    showSpeaker: Boolean = true,
    showVocabHighlight: Boolean = true,
    showPhraseUnderline: Boolean = true,
    showGrammarPrompt: Boolean = true,
    onSelectTranslationMode: (SlrcTranslationMode) -> Unit = {},
    onToggleShowTimestamp: () -> Unit = {},
    onToggleShowSpeaker: () -> Unit = {},
    onToggleShowVocab: () -> Unit = {},
    onToggleShowPhrase: () -> Unit = {},
    onToggleShowGrammar: () -> Unit = {},
    onChangeLyricFontSp: (Int) -> Unit,
    onOpenDirSearch: () -> Unit,
    onOpenPasteLyric: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenPlayerStyle: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenEq: () -> Unit,
    onShare: () -> Unit,
    onOpenSongDetails: () -> Unit,
    onOpenLyricSettings: () -> Unit,
    onToggleDesktopLyrics: () -> Unit,
    onToggleStatusBarLyrics: () -> Unit,
    onToggleTranscriptExpanded: () -> Unit = {},
    hasChapters: Boolean = false,
    selectedChapterCount: Int = 0,
    totalChapterCount: Int = 0,
    isChapterLoopEnabled: Boolean = false,
    onToggleChapterLoop: (Boolean) -> Unit = {},
    onOpenChapterManager: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val audioMgr = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var curVol by remember { mutableIntStateOf(audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC)) }

    val blueAccent = Color(0xFF3B82F6)

    val mainLayerItems = listOf(
        MoreMenuGridItem(
            title = "定时关闭",
            icon = Icons.Default.Timer,
            active = sleepTimerRemainingSec > 0,
            badge = if (sleepTimerRemainingSec > 0) "${(sleepTimerRemainingSec + 59) / 60}m" else null,
            onClick = { onDismiss(); onOpenSleepTimer() }
        ),
        MoreMenuGridItem(
            title = "播放器样式",
            icon = Icons.Default.Album,
            badge = visualStyle.label,
            onClick = { onDismiss(); onOpenPlayerStyle() }
        ),
        MoreMenuGridItem(
            title = "倍速",
            icon = Icons.Default.Speed,
            active = playbackSpeed != 1.0f,
            badge = if (playbackSpeed != 1.0f) String.format(Locale.US, "%.1fx", playbackSpeed) else null,
            onClick = { onDismiss(); onOpenSpeed() }
        ),
        MoreMenuGridItem(
            title = "音效",
            icon = Icons.Default.Equalizer,
            active = eqActive,
            onClick = { onDismiss(); onOpenEq() }
        ),
        MoreMenuGridItem(
            title = "分享",
            icon = Icons.Default.Share,
            onClick = { onDismiss(); onShare() }
        ),
        MoreMenuGridItem(
            title = "音乐详细信息",
            icon = Icons.Default.Info,
            onClick = { onDismiss(); onOpenSongDetails() }
        )
    )

    val lyricCoreItems = listOf(
        MoreMenuGridItem(
            title = "歌词设置",
            icon = Icons.Default.Lyrics,
            onClick = { onDismiss(); onOpenLyricSettings() }
        ),
        MoreMenuGridItem(
            title = "桌面歌词",
            icon = Icons.Default.PictureInPictureAlt,
            active = desktopLyricsOn,
            badge = if (desktopLyricsOn) "ON" else null,
            onClick = onToggleDesktopLyrics
        ),
        MoreMenuGridItem(
            title = "状态栏歌词",
            icon = Icons.Default.Subtitles,
            active = statusBarLyricsOn,
            badge = if (statusBarLyricsOn) "ON" else null,
            onClick = onToggleStatusBarLyrics
        )
    )

    val lyricRenderToggles = listOf(
        MoreMenuGridItem(
            title = "显示时间",
            icon = Icons.Default.Schedule,
            active = showTimestamp,
            badge = if (showTimestamp) "开" else "关",
            onClick = onToggleShowTimestamp
        ),
        MoreMenuGridItem(
            title = "显示说话人",
            icon = Icons.Default.RecordVoiceOver,
            active = showSpeaker,
            badge = if (showSpeaker) "开" else "关",
            onClick = onToggleShowSpeaker
        ),
        MoreMenuGridItem(
            title = "单词高亮",
            icon = Icons.Default.AutoAwesome,
            active = showVocabHighlight,
            badge = if (showVocabHighlight) "开" else "关",
            onClick = onToggleShowVocab
        ),
        MoreMenuGridItem(
            title = "短语下划线",
            icon = Icons.Default.FormatUnderlined,
            active = showPhraseUnderline,
            badge = if (showPhraseUnderline) "开" else "关",
            onClick = onToggleShowPhrase
        ),
        MoreMenuGridItem(
            title = "语法提示",
            icon = Icons.Default.AccountTree,
            active = showGrammarPrompt,
            badge = if (showGrammarPrompt) "开" else "关",
            onClick = onToggleShowGrammar
        ),
        MoreMenuGridItem(
            title = "展开字幕",
            icon = Icons.Default.Article,
            active = transcriptExpanded,
            badge = if (transcriptExpanded) "已展开" else "收起",
            onClick = { onDismiss(); onToggleTranscriptExpanded() }
        )
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(GmyColors.TextSecondary.copy(alpha = 0.35f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部歌曲缩略信息
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GmyColors.SurfaceCard),
                    contentAlignment = Alignment.Center
                ) {
                    if (albumBitmap != null) {
                        Image(
                            bitmap = albumBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Default.MusicNote, null, tint = GmyColors.AmberGold, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song?.title ?: "未知音频",
                        color = GmyColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song?.artist ?: "未知歌手",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 9 宫格核心功能卡 + 媒体音量滑条
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = GmyColors.SurfaceDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val activeTopItems = if (isLyricsPage) lyricCoreItems else mainLayerItems
                    activeTopItems.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { item ->
                                MoreMenuGridCard(item = item, accentColor = blueAccent, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (isLyricsPage) {
                        HorizontalDivider(color = GmyColors.DividerSubtle)

                        // 阅读模式：偷看模式 | 翻译模式 | 英文模式
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                SlrcTranslationMode.PEEK,
                                SlrcTranslationMode.BILINGUAL,
                                SlrcTranslationMode.PURE_EN
                            ).forEach { mode ->
                                val selected = translationMode == mode
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) blueAccent.copy(alpha = 0.20f) else GmyColors.SurfaceElevated.copy(alpha = 0.7f),
                                    border = if (selected) BorderStroke(1.dp, blueAccent.copy(alpha = 0.7f)) else null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectTranslationMode(mode) }
                                ) {
                                    Text(
                                        text = mode.label,
                                        color = if (selected) blueAccent else GmyColors.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 9.dp)
                                    )
                                }
                            }
                        }

                        // 样式开关 6 宫格（时间、说话人、重点词、短语下划线、语法提示、展开状态）
                        lyricRenderToggles.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { item ->
                                    MoreMenuGridCard(item = item, accentColor = blueAccent, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = GmyColors.DividerSubtle)

                    // 对齐快捷操作（搜同目录 | 粘贴挂载）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(GmyColors.SurfaceElevated.copy(alpha = 0.7f))
                                .clickable { onDismiss(); onOpenDirSearch() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.Search, null, tint = GmyColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("搜同目录", color = GmyColors.TextPrimary, fontSize = 12.sp)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(blueAccent.copy(alpha = 0.16f))
                                .clickable { onDismiss(); onOpenPasteLyric() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.ContentPaste, null, tint = blueAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("粘贴挂载", color = blueAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    if (hasChapters) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GmyColors.SurfaceElevated.copy(alpha = 0.72f),
                            border = BorderStroke(
                                width = if (isChapterLoopEnabled) 1.2.dp else 0.7.dp,
                                color = if (isChapterLoopEnabled) blueAccent.copy(alpha = 0.85f) else GmyColors.DividerSubtle
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenChapterManager()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    contentDescription = "章节管理",
                                    tint = if (isChapterLoopEnabled) Color.White else GmyColors.TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "章节管理",
                                        color = GmyColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (isChapterLoopEnabled) {
                                            "已选 ${selectedChapterCount}/${totalChapterCount} 章 · 自动跳过废话"
                                        } else {
                                            "已关闭章节跳播 · 点击管理章节"
                                        },
                                        color = GmyColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = isChapterLoopEnabled,
                                    onCheckedChange = onToggleChapterLoop,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = blueAccent
                                    )
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "展开章节管理",
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    if (isLyricsPage) {
                        LyricFontSizeControl(
                            lyricFontSp = lyricFontSp,
                            accentColor = blueAccent,
                            onChangeFontSp = onChangeLyricFontSp
                        )
                    }

                    HorizontalDivider(color = GmyColors.DividerSubtle)

                    // 媒体音量滑条
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (curVol == 0) Icons.Default.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "音量",
                            tint = GmyColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Slider(
                            value = curVol.toFloat() / maxVol.toFloat(),
                            onValueChange = { ratio ->
                                val next = (ratio * maxVol).toInt().coerceIn(0, maxVol)
                                curVol = next
                                audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            },
                            modifier = Modifier.weight(1f).height(24.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = blueAccent,
                                activeTrackColor = blueAccent,
                                inactiveTrackColor = GmyColors.DividerSubtle
                            )
                        )
                        Text(
                            text = "$curVol",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.width(24.dp),
                            textAlign = TextAlign.End
                        )
                    }
                }
            }

            // 关闭按钮
            Text(
                text = "关闭",
                color = GmyColors.TextSecondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onDismiss() }
                    .padding(vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun MoreMenuGridCard(
    item: MoreMenuGridItem,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (item.active) accentColor.copy(alpha = 0.16f)
                else GmyColors.SurfaceElevated.copy(alpha = 0.7f)
            )
            .clickable { item.onClick() }
            .padding(vertical = 11.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.title,
            tint = if (item.active) accentColor else GmyColors.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = if (item.active) accentColor else GmyColors.TextPrimary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (item.badge != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.badge,
                color = if (item.active) accentColor else GmyColors.TextSecondary,
                fontSize = 9.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * 1:1 复刻截图的「定时关闭」BottomSheet（无任何 VIP/助眠广告，内置“定时结束后关闭软件”与“播完整首歌再停止”）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimerBottomSheet(
    selectedPresetMinutes: Int,
    remainingSec: Int,
    closeAppOnEnd: Boolean,
    finishSongBeforeStop: Boolean,
    onSelectMinutes: (Int) -> Unit,
    onToggleCloseApp: (Boolean) -> Unit,
    onToggleFinishSong: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var showCustomInput by remember { mutableStateOf(false) }
    var customMinStr by remember { mutableStateOf("45") }
    val blueAccent = Color(0xFF3B82F6)

    val presets = listOf(
        0 to "不开启",
        10 to "10分钟",
        20 to "20分钟",
        30 to "30分钟",
        60 to "1小时"
    )
    val isCustomSelected = selectedPresetMinutes > 0 && presets.none { it.first == selectedPresetMinutes }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "定时关闭",
                color = GmyColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = if (remainingSec > 0) {
                    val m = remainingSec / 60
                    val s = remainingSec % 60
                    String.format(Locale.CHINA, "已开启 · %02d:%02d 后停止播放", m, s)
                } else if (GmyMusicController.waitingCurrentSongFinishToStop) {
                    "等待当前歌曲播放完毕后停止"
                } else {
                    "定时关闭功能未开启"
                },
                color = if (remainingSec > 0) blueAccent else GmyColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GmyColors.SurfaceDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    presets.forEach { (min, label) ->
                        val selected = selectedPresetMinutes == min && !isCustomSelected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectMinutes(min)
                                    if (min == 0) onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = if (selected) blueAccent else GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                            )
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = blueAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCustomInput = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isCustomSelected) "自定义（${selectedPresetMinutes}分钟）" else "自定义",
                            color = if (isCustomSelected) blueAccent else GmyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (isCustomSelected) FontWeight.Medium else FontWeight.Normal
                        )
                        if (isCustomSelected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = blueAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GmyColors.SurfaceDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleCloseApp(!closeAppOnEnd) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("定时结束后关闭软件", color = GmyColors.TextPrimary, fontSize = 14.sp)
                        Switch(
                            checked = closeAppOnEnd,
                            onCheckedChange = onToggleCloseApp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleFinishSong(!finishSongBeforeStop) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("播完整首歌再停止", color = GmyColors.TextPrimary, fontSize = 14.sp)
                        Switch(
                            checked = finishSongBeforeStop,
                            onCheckedChange = onToggleFinishSong
                        )
                    }
                }
            }
        }
    }

    if (showCustomInput) {
        AlertDialog(
            onDismissRequest = { showCustomInput = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("自定义定时关闭时长", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = customMinStr,
                    onValueChange = { v -> customMinStr = v.filter { it.isDigit() }.take(3) },
                    singleLine = true,
                    label = { Text("分钟数 (1 - 300)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = blueAccent,
                        unfocusedBorderColor = GmyColors.DividerSubtle,
                        focusedTextColor = GmyColors.TextPrimary,
                        unfocusedTextColor = GmyColors.TextPrimary
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = customMinStr.toIntOrNull()?.coerceIn(1, 300) ?: 30
                    onSelectMinutes(m)
                    showCustomInput = false
                }) {
                    Text("确定", color = blueAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomInput = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

/** 「播放器样式」选择面板（经典黑胶 / 光学大光盘 / 纯净封面 + 白色频谱动画开关） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerStyleSheet(
    currentStyle: MusicPlayerVisualStyle,
    showSpectrum: Boolean,
    onSelectStyle: (MusicPlayerVisualStyle) -> Unit,
    onToggleSpectrum: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val blueAccent = Color(0xFF3B82F6)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("播放器样式", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            MusicPlayerVisualStyle.entries.forEach { style ->
                val selected = style == currentStyle
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) blueAccent.copy(alpha = 0.14f) else GmyColors.SurfaceDark,
                    border = if (selected) BorderStroke(1.dp, blueAccent) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectStyle(style) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(style.label, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text(style.desc, color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                        if (selected) {
                            Icon(Icons.Default.CheckCircle, null, tint = blueAccent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GmyColors.SurfaceDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleSpectrum(!showSpectrum) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("丝滑频谱动画", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("播放时在胶片下方实时律动显示平滑频谱波纹", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = showSpectrum,
                        onCheckedChange = onToggleSpectrum
                    )
                }
            }
        }
    }
}

/** 「歌词设置」快速面板（同目录搜词 + 粘贴挂载 + 字号调节 + 跳转歌词页） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricSettingsSheet(
    lyricFontSp: Int,
    lufsLevelingEnabled: Boolean = GmySlrcSettings.lufsLevelingEnabled,
    onToggleLufsLeveling: (Boolean) -> Unit = {},
    onChangeFontSp: (Int) -> Unit,
    onOpenDirSearch: () -> Unit,
    onOpenPasteDialog: () -> Unit,
    onDismiss: () -> Unit
) {
    val blueAccent = Color(0xFF3B82F6)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("字幕与歌词设置", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GmyColors.SurfaceDark)
                    .clickable { onToggleLufsLeveling(!lufsLevelingEnabled) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("人声响度平稳（基于字幕响度）", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("跨句时平滑过渡人声电平", color = GmyColors.TextSecondary, fontSize = 11.sp)
                }
                Switch(
                    checked = lufsLevelingEnabled,
                    onCheckedChange = onToggleLufsLeveling
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onDismiss(); onOpenDirSearch() },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.SurfaceDark),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Search, null, tint = GmyColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("同目录匹配", color = GmyColors.TextPrimary, fontSize = 13.sp)
                }
                Button(
                    onClick = { onDismiss(); onOpenPasteDialog() },
                    colors = ButtonDefaults.buttonColors(containerColor = blueAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentPaste, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入文本", color = Color.White, fontSize = 13.sp)
                }
            }
            LyricFontSizeControl(
                lyricFontSp = lyricFontSp,
                accentColor = blueAccent,
                onChangeFontSp = onChangeFontSp
            )
        }
    }
}

@Composable
private fun LyricFontSizeControl(
    lyricFontSp: Int,
    accentColor: Color,
    onChangeFontSp: (Int) -> Unit
) {
    val clampedSp = lyricFontSp.coerceIn(10, 22)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("歌词字号 (10~22)", color = GmyColors.TextSecondary, fontSize = 12.sp)
            Text("${clampedSp}sp", color = accentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { onChangeFontSp((clampedSp - 1).coerceIn(10, 22)) },
                enabled = clampedSp > 10,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Default.Remove,
                    contentDescription = "减小字号",
                    tint = if (clampedSp > 10) GmyColors.TextPrimary else GmyColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Slider(
                value = clampedSp.toFloat(),
                valueRange = 10f..22f,
                steps = 11,
                onValueChange = { onChangeFontSp(it.roundToInt().coerceIn(10, 22)) },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = GmyColors.DividerSubtle
                )
            )
            IconButton(
                onClick = { onChangeFontSp((clampedSp + 1).coerceIn(10, 22)) },
                enabled = clampedSp < 22,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "增大字号",
                    tint = if (clampedSp < 22) GmyColors.TextPrimary else GmyColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** 本地播放队列与最近收听弹窗（100% 离线单机） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayQueueSheet(
    playlist: List<GmySongItem>,
    recentSongs: List<GmySongItem>,
    currentSong: GmySongItem?,
    onSelectSong: (GmySongItem) -> Unit,
    onRemoveFromQueue: (GmySongItem) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(GmyColors.TextSecondary.copy(alpha = 0.35f))
            )
        }
    ) {
        var tab by remember { mutableIntStateOf(0) }
        val activeList = if (tab == 0) playlist else recentSongs

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("正在播放 (${playlist.size})", "最近播放 (${recentSongs.size})").forEachIndexed { idx, label ->
                    val selected = tab == idx
                    Column(
                        modifier = Modifier
                            .clickable { tab = idx }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (selected) GmyColors.TextPrimary else GmyColors.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(if (selected) 24.dp else 0.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(GmyColors.AmberGold)
                        )
                    }
                }
            }
            HorizontalDivider(color = GmyColors.DividerSubtle)

            if (activeList.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (tab == 0) "当前队列暂无歌曲" else "暂无本机最近播放记录",
                        color = GmyColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                ) {
                    itemsIndexed(activeList, key = { idx, s -> "${tab}_${s.path}_$idx" }) { _, song ->
                        val isCurrent = song.path == currentSong?.path
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSong(song) }
                                .background(if (isCurrent) GmyColors.AmberGold.copy(alpha = 0.12f) else Color.Transparent)
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isCurrent) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = GmyColors.AmberGold, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    color = if (isCurrent) GmyColors.AmberGold else GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (song.durationMs > 0L) "${song.artist} · ${GmyLyricParser.formatMs(song.durationMs)}" else song.artist,
                                    color = GmyColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tab == 0 && playlist.size > 1) {
                                IconButton(onClick = { onRemoveFromQueue(song) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Close, "移出队列", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/** 真实本地离线音效均衡器与倍速弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioEffectsSheet(
    context: Context,
    activePreset: GmyAudioEffectsManager.EqPreset,
    bassStrength: Int,
    playbackSpeed: Float,
    playbackPitch: Float,
    onPresetSelected: (GmyAudioEffectsManager.EqPreset) -> Unit,
    onBassChanged: (Int) -> Unit,
    onSpeedPitchChanged: (Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("音效与倍速调节（离线引擎）", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(GmyColors.SurfaceDark)
                        .clickable { GmySlrcSettings.setLufsLeveling(context, !GmySlrcSettings.lufsLevelingEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("人声响度平稳（基于字幕响度）", color = GmyColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Switch(
                        checked = GmySlrcSettings.lufsLevelingEnabled,
                        onCheckedChange = { GmySlrcSettings.setLufsLeveling(context, it) }
                    )
                }
            }

            Text("均衡器预设", color = GmyColors.TextSecondary, fontSize = 13.sp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GmyAudioEffectsManager.EqPreset.entries.chunked(4).forEach { rowPresets ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowPresets.forEach { preset ->
                            val selected = preset == activePreset
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Color(0xFF3B82F6) else GmyColors.SurfaceDark,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        GmyAudioEffectsManager.setPreset(context, preset)
                                        onPresetSelected(preset)
                                    }
                            ) {
                                Text(
                                    text = preset.label,
                                    color = if (selected) Color.White else GmyColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        repeat(4 - rowPresets.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("重低音增强", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text("${bassStrength / 10}%", color = Color(0xFF3B82F6), fontSize = 13.sp)
                }
                Slider(
                    value = bassStrength / 1000f,
                    onValueChange = {
                        val valInt = (it * 1000f).toInt()
                        GmyAudioEffectsManager.setBassStrength(context, valInt)
                        onBassChanged(valInt)
                    },
                    colors = SliderDefaults.colors(thumbColor = Color(0xFF3B82F6), activeTrackColor = Color(0xFF3B82F6))
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                    val sel = kotlin.math.abs(playbackSpeed - spd) < 0.03f
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (sel) Color(0xFF3B82F6) else GmyColors.SurfaceDark,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSpeedPitchChanged(spd, playbackPitch) }
                    ) {
                        Text(
                            text = "${spd}x",
                            color = if (sel) Color.White else GmyColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(vertical = 7.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("精细倍速", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text(String.format(Locale.US, "%.2fx", playbackSpeed), color = Color(0xFF3B82F6), fontSize = 13.sp)
                }
                Slider(
                    value = playbackSpeed,
                    valueRange = 0.5f..2.0f,
                    onValueChange = { spd -> onSpeedPitchChanged(spd, playbackPitch) },
                    colors = SliderDefaults.colors(thumbColor = Color(0xFF3B82F6), activeTrackColor = Color(0xFF3B82F6))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("音调: ${String.format(Locale.US, "%.2fx", playbackPitch)}", color = GmyColors.TextSecondary, fontSize = 13.sp)
                TextButton(onClick = {
                    GmyAudioEffectsManager.setPreset(context, GmyAudioEffectsManager.EqPreset.ORIGINAL)
                    GmyAudioEffectsManager.setBassStrength(context, 0)
                    onPresetSelected(GmyAudioEffectsManager.EqPreset.ORIGINAL)
                    onBassChanged(0)
                    onSpeedPitchChanged(1.0f, 1.0f)
                }) {
                    Text("恢复默认", color = Color(0xFF3B82F6))
                }
            }
            Slider(
                value = playbackPitch,
                valueRange = 0.75f..1.25f,
                onValueChange = { p -> onSpeedPitchChanged(playbackSpeed, p) },
                colors = SliderDefaults.colors(thumbColor = Color(0xFF3B82F6), activeTrackColor = Color(0xFF3B82F6))
            )
        }
    }
}

/** 同目录多格式歌词搜索与挂载弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectoryLyricsPickerSheet(
    audioPath: String,
    candidates: List<DirectoryLyricCandidate>,
    onPickCandidate: (File) -> Unit,
    onOpenPasteDialog: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = GmyColors.SurfaceElevated) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("本目录歌词搜索", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = File(audioPath).parentFile?.name?.let { "目录: $it · 支持 LRC / TTML / SRT / VTT" }
                            ?: "支持 LRC / TTML / SRT",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(
                    onClick = { onDismiss(); onOpenPasteDialog() },
                    border = BorderStroke(1.dp, Color(0xFF3B82F6))
                ) {
                    Text("粘贴文本", color = Color(0xFF3B82F6), fontSize = 12.sp)
                }
            }
            HorizontalDivider(color = GmyColors.DividerSubtle)
            if (candidates.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "当前目录下未发现 .lrc / .ttml / .srt 歌词文件\n可点击右上角“粘贴文本”直接挂载歌词",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(candidates, key = { it.file.absolutePath }) { cand ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GmyColors.SurfaceDark,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPickCandidate(cand.file) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF3B82F6).copy(alpha = 0.16f)) {
                                    Text(
                                        text = cand.formatLabel,
                                        color = Color(0xFF3B82F6),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cand.file.name, color = GmyColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (cand.isExactMatch) Text("同名推荐匹配", color = GmyColors.EmeraldGreen, fontSize = 11.sp)
                                }
                                Icon(Icons.Default.CheckCircleOutline, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 粘贴字幕/歌词弹窗（后台静默持久化并写入媒体容器） */
@Composable
fun PasteLyricDialog(
    initialText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        title = { Text("导入字幕 / 歌词", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(210.dp),
                    placeholder = { Text("粘贴 SLRC JSON、LRC 或 SRT 内容...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF3B82F6),
                        unfocusedBorderColor = GmyColors.DividerSubtle,
                        focusedTextColor = GmyColors.TextPrimary,
                        unfocusedTextColor = GmyColors.TextPrimary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text) }) {
                Text("保存", color = Color(0xFF3B82F6), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

/** 第 1 层「+ 编辑常用功能」自定义弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickToolsEditorSheet(
    allBuiltInTools: List<QuickToolConfig>,
    enabledToolIds: List<String>,
    onToggleTool: (String) -> Unit,
    onAddCustomTimerTool: (Int) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    var customMinInput by remember { mutableStateOf("20") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = GmyColors.SurfaceElevated) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("编辑第 1 层常用功能", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onResetDefaults) { Text("恢复默认", color = GmyColors.AmberGold) }
            }
            Text("勾选展示在左滑抽屉中的离线工具，也可长按图标快捷移除", color = GmyColors.TextSecondary, fontSize = 12.sp)

            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(allBuiltInTools, key = { it.id }) { tool ->
                    val enabled = tool.id in enabledToolIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GmyColors.SurfaceDark)
                            .clickable { onToggleTool(tool.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(tool.icon, null, tint = if (enabled) GmyColors.AmberGold else GmyColors.TextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(tool.label, color = GmyColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = enabled,
                            onCheckedChange = { onToggleTool(tool.id) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = GmyColors.AmberGold)
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = customMinInput,
                    onValueChange = { v -> customMinInput = v.filter { it.isDigit() }.take(3) },
                    singleLine = true,
                    label = { Text("自定义定时(分)", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GmyColors.AmberGold,
                        unfocusedBorderColor = GmyColors.DividerSubtle,
                        focusedTextColor = GmyColors.TextPrimary,
                        unfocusedTextColor = GmyColors.TextPrimary
                    )
                )
                Button(
                    onClick = { onAddCustomTimerTool(customMinInput.toIntOrNull()?.coerceIn(1, 240) ?: 20) },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("+ 添加快捷定时", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

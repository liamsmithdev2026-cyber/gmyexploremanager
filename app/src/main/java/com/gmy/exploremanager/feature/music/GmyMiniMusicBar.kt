package com.gmy.exploremanager.feature.music

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import com.gmy.exploremanager.feature.viewer.GmyInAppLittleBall
import com.gmy.exploremanager.feature.viewer.LittleBallMediaKind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 退出音乐全屏页后的底部迷你播放条：
 * - 短按：回到全屏音乐播放器；右侧按钮可直接播放/暂停与打开队列
 * - 长按：丝滑触发反馈，上方弹出「移除 (Remove)」气泡（仅点击移除才会关闭删除）；
 *   若长按后直接拖向屏幕左/右边缘并松手，即顺滑吸附化为极简播放/暂停边缘悬浮球！
 */
@Composable
fun GmyFloatingMiniMusicBar(
    onOpenFullPlayer: (GmySongItem, List<GmySongItem>) -> Unit,
    onDismissedFeedback: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val song = GmyMusicController.activeSongState ?: return
    if (!GmyMusicController.isMiniBarVisible || GmyMusicController.isMiniBarFloatingMode) return

    var isPlaying by remember { mutableStateOf(GmyMusicController.controller?.isPlaying == true) }
    var posMs by remember { mutableLongStateOf(GmyMusicController.currentPosMsState) }
    var durMs by remember { mutableLongStateOf(GmyMusicController.durationMsState.coerceAtLeast(1L)) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showRemoveMenu by remember { mutableStateOf(false) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var barDragX by remember { mutableFloatStateOf(0f) }
    var barDragY by remember { mutableFloatStateOf(0f) }
    var barCenterYInRoot by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(song.path) {
        while (isActive) {
            val ctrl = GmyMusicController.controller
            if (ctrl != null) {
                isPlaying = ctrl.isPlaying
                posMs = ctrl.currentPosition.coerceAtLeast(0L)
                if (ctrl.duration > 0L) durMs = ctrl.duration
                GmyMusicController.currentPosMsState = posMs
                GmyMusicController.durationMsState = durMs

                val a = GmyMusicController.abStartMs
                val b = GmyMusicController.abEndMs
                if (a != null && b != null && b > a && posMs >= b && isPlaying) {
                    ctrl.seekTo(a)
                }
            }
            delay(300)
        }
    }

    var miniDiscRot by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = System.nanoTime()
        while (isActive && isPlaying) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                miniDiscRot = (miniDiscRot + 34f * dt) % 360f
            }
        }
    }

    val coverBmp = GmyMusicController.activeAlbumBitmapState
    val progress = (posMs.toFloat() / durMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    val palette = LocalGmyPalette.current
    val capsuleBg = if (palette.isDark) Color(0xFF343438).copy(alpha = 0.96f) else Color(0xFFFFFFFF).copy(alpha = 0.96f)
    val inkColor = GmyColors.TextPrimary
    val screenWPx = with(density) { config.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val screenHPx = with(density) { config.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)
    val dragThresholdPx = with(density) { 26.dp.toPx() }

    val animDragOffset by animateIntOffsetAsState(
        targetValue = if (isDraggingBar) IntOffset(barDragX.roundToInt(), barDragY.roundToInt()) else IntOffset.Zero,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mini_bar_drag"
    )

    val currentSongState by rememberUpdatedState(song)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .height(58.dp)
            .onGloballyPositioned { coords ->
                barCenterYInRoot = coords.boundsInRoot().center.y
            }
            .offset { animDragOffset }
            .pointerInput(currentSongState.path) {
                detectTapGestures(
                    onTap = {
                        onOpenFullPlayer(currentSongState, GmyMusicController.activePlaylistState)
                    }
                )
            }
            .pointerInput(currentSongState.path) {
                var movedSignificantly = false
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isDraggingBar = true
                        movedSignificantly = false
                        barDragX = 0f
                        barDragY = 0f
                        showRemoveMenu = true
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        barDragX += dragAmount.x
                        barDragY += dragAmount.y
                        if (hypot(barDragX, barDragY) > dragThresholdPx) {
                            movedSignificantly = true
                            showRemoveMenu = false
                        }
                    },
                    onDragEnd = {
                        if (movedSignificantly) {
                            val targetLeft = barDragX < -dragThresholdPx ||
                                (kotlin.math.abs(barDragX) <= dragThresholdPx && barDragX < 0f)
                            val yFrac = ((barCenterYInRoot + barDragY) / screenHPx).coerceIn(0.12f, 0.85f)
                            GmyMusicController.floatingBubbleDockLeft = if (kotlin.math.abs(barDragX) > dragThresholdPx) targetLeft else false
                            GmyMusicController.floatingBubbleYFrac = yFrac
                            GmyMusicController.isMiniBarFloatingMode = true
                            showRemoveMenu = false
                        }
                        isDraggingBar = false
                        barDragX = 0f
                        barDragY = 0f
                    },
                    onDragCancel = {
                        isDraggingBar = false
                        barDragX = 0f
                        barDragY = 0f
                    }
                )
            }
    ) {
        if (showRemoveMenu && !isDraggingBar) {
            MiniBarRemoveOnlyPopup(
                onRemove = {
                    showRemoveMenu = false
                    GmyMusicController.dismissMiniPlayer(context)
                    onDismissedFeedback()
                },
                onDismiss = { showRemoveMenu = false }
            )
        }

        // 右侧长条胶囊主体
        Surface(
            shape = RoundedCornerShape(29.dp),
            color = capsuleBg,
            shadowElevation = if (isDraggingBar) 14.dp else 8.dp,
            border = if (isDraggingBar) {
                androidx.compose.foundation.BorderStroke(1.2.dp, GmyColors.AmberGold.copy(alpha = 0.8f))
            } else if (!palette.isDark) {
                androidx.compose.foundation.BorderStroke(0.6.dp, GmyColors.DividerSubtle)
            } else null,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp)
                .clip(RoundedCornerShape(29.dp))
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 58.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isDraggingBar) {
                            "拖向屏幕边缘松手可收起为小小模式"
                        } else if (song.artist.isNotBlank() && song.artist != "未知歌手") {
                            "${song.title} - ${song.artist}"
                        } else {
                            song.title
                        },
                        color = if (isDraggingBar) GmyColors.AmberGold else inkColor,
                        fontSize = if (isDraggingBar) 12.sp else 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, inkColor, CircleShape)
                            .clickable { GmyMusicController.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = inkColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = { showQueueSheet = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "播放队列",
                            tint = inkColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // 胶囊底部蓝色播放进度微条
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(inkColor.copy(alpha = 0.08f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(Color(0xFF3B82F6))
                    )
                }
            }
        }

        // 左侧方框背后探出的迷你旋转唱片
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 26.dp)
                .size(44.dp)
                .rotate(miniDiscRot)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF5A5D66), Color(0xFF23252B), Color(0xFF3A3D45))
                    )
                )
        )

        // 最左侧方角封面卡
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(56.dp)
                .shadow(6.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFF3EAFF)),
            contentAlignment = Alignment.Center
        ) {
            if (coverBmp != null) {
                Image(
                    bitmap = coverBmp.asImageBitmap(),
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = Color(0xFF9E5CF6),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }

    if (showQueueSheet) {
        val recentSongs = remember(song.path) {
            GmyPlayStatsStore.getRecentPlayedPaths(context).map { p ->
                val f = java.io.File(p)
                GmyMusicController.activePlaylistState.firstOrNull { it.path == p }
                    ?: com.gmy.exploremanager.core.model.FileItem(p, f.name, false, f.length(), f.lastModified()).toQuickSongItem()
            }
        }
        PlayQueueSheet(
            playlist = GmyMusicController.activePlaylistState,
            recentSongs = recentSongs,
            currentSong = song,
            onSelectSong = { target ->
                val list = GmyMusicController.activePlaylistState.toMutableList()
                var idx = list.indexOfFirst { it.path == target.path }
                if (idx < 0) {
                    list.add(0, target)
                    idx = 0
                }
                GmyMusicController.setPlaylistOrFocus(list, idx)
                GmyPlayStatsStore.recordPlay(context, target.path)
                showQueueSheet = false
            },
            onRemoveFromQueue = { target ->
                val next = GmyMusicController.activePlaylistState.filterNot { it.path == target.path }
                GmyMusicController.activePlaylistState = next
            },
            onDismiss = { showQueueSheet = false }
        )
    }
}

@Composable
private fun MiniBarRemoveOnlyPopup(
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val yOffsetPx = with(density) { (-52).dp.roundToPx() }
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, yOffsetPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = GmyColors.SurfaceElevated,
            shadowElevation = 10.dp,
            border = androidx.compose.foundation.BorderStroke(0.8.dp, GmyColors.DangerRed.copy(alpha = 0.45f)),
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .clickable { onRemove() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = GmyColors.DangerRed, modifier = Modifier.size(16.dp))
                Text("移除 (Remove)", color = GmyColors.DangerRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * 应用内音乐「小小模式」悬浮球：
 * 统一复用 GmyInAppLittleBall（橙色主题、5 秒无操作自动收拢为橙色「小小线」、
 * 首次点线高亮/连点拉出/长按直出无隙半透明三圆弧轮滑盘）。
 */
@Composable
fun GmyFloatingMusicWindowBubble(
    onOpenFullPlayer: (GmySongItem, List<GmySongItem>) -> Unit
) {
    val context = LocalContext.current
    val song = GmyMusicController.activeSongState ?: return
    if (!GmyMusicController.isMiniBarVisible || !GmyMusicController.isMiniBarFloatingMode) return

    var isPlaying by remember { mutableStateOf(GmyMusicController.controller?.isPlaying == true) }
    LaunchedEffect(song.path) {
        while (isActive) {
            isPlaying = GmyMusicController.controller?.isPlaying == true
            delay(300)
        }
    }

    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val screenWPx = with(density) { config.screenWidthDp.dp.toPx() }
    val screenHPx = with(density) { config.screenHeightDp.dp.toPx() }
    val currentSong by rememberUpdatedState(song)
    val coverBmp = GmyMusicController.activeAlbumBitmapState

    GmyInAppLittleBall(
        kind = LittleBallMediaKind.MUSIC,
        fileExt = "mp3",
        screenWidthPx = screenWPx,
        screenHeightPx = screenHPx,
        dockLeft = GmyMusicController.floatingBubbleDockLeft,
        yFraction = GmyMusicController.floatingBubbleYFrac,
        sideActionLabel = "还原\n底栏",
        isPlaying = isPlaying,
        coverBitmap = coverBmp,
        onDockChanged = { left, frac ->
            GmyMusicController.floatingBubbleDockLeft = left
            GmyMusicController.floatingBubbleYFrac = frac
        },
        onTapBall = { GmyMusicController.togglePlayPause() },
        onCloseAction = { GmyMusicController.dismissMiniPlayer(context) },
        onRestoreSideAction = { GmyMusicController.isMiniBarFloatingMode = false },
        onFullscreenAction = { onOpenFullPlayer(currentSong, GmyMusicController.activePlaylistState) }
    )
}

package com.gmy.exploremanager.feature.music

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ═══════════════════════════════════════════════════════════════════════════════
//  GmyMusicLibraryScreen — 音乐库主屏（仿酷狗「我的音乐」）
// ═══════════════════════════════════════════════════════════════════════════════

/**
 * 音乐库：
 * - 顶部沉浸式渐变 Header（封面模糊背景 + "我的音乐"）
 * - 歌曲列表（封面缩略图 + 标题 + 艺人 + 时长）
 * - 长按移出列表（不删除文件，仅从显示列表移除）
 * - 底部 Mini 播放条（点击打开全屏播放器）
 */
@Composable
fun GmyMusicLibraryScreen(
    onBack: () -> Unit,
    onPlaySong: (GmySongItem, List<GmySongItem>) -> Unit
) {
    val context = LocalContext.current
    var allSongs by remember { mutableStateOf<List<GmySongItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val displaySongs: SnapshotStateList<GmySongItem> = remember { mutableStateListOf() }
    var headerBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var headerColor by remember { mutableStateOf(Color(0xFF4A148C)) }

    var currentPlayingSong by remember { mutableStateOf<GmySongItem?>(null) }
    var isPlaying by remember { mutableStateOf(false) }

    // 加载 MediaStore 音频
    LaunchedEffect(Unit) {
        isLoading = true
        val songs = withContext(Dispatchers.IO) { scanDeviceAudio(context) }
        allSongs = songs
        displaySongs.clear()
        displaySongs.addAll(songs)
        isLoading = false

        // 取第一首歌的封面作 header 背景
        val firstSong = songs.firstOrNull()
        if (firstSong != null) {
            val bmp = withContext(Dispatchers.IO) {
                loadAlbumArtBitmap(context, firstSong.albumId)
                    ?: loadEmbeddedArtBitmap(firstSong.path)
            }
            headerBitmap = bmp
            headerColor = withContext(Dispatchers.Default) { extractBackdropColors(bmp).topColor }
        }

        // 连接 MediaController
        GmyMusicController.connect(context) { ctrl ->
            isPlaying = ctrl.isPlaying
        }
    }

    // 轮询播放状态
    LaunchedEffect(Unit) {
        while (true) {
            val ctrl = GmyMusicController.controller
            if (ctrl != null) {
                isPlaying = ctrl.isPlaying
                val idx = ctrl.currentMediaItemIndex
                if (idx in allSongs.indices) {
                    currentPlayingSong = allSongs[idx]
                }
            }
            kotlinx.coroutines.delay(600)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(GmyColors.AmoledBlack)) {
        Column(modifier = Modifier.fillMaxSize()) {

            // ── 沉浸式 Header ─────────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                // 模糊背景
                headerBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().blur(30.dp),
                        contentScale = ContentScale.Crop,
                        alpha = 0.5f
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    headerColor.copy(alpha = 0.7f),
                                    GmyColors.AmoledBlack
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "返回", tint = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "我的音乐",
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${displaySongs.size} 首",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            // ── 歌曲列表 ──────────────────────────────────────────────────────
            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFFFFBF00))
                }
            } else if (displaySongs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.MusicOff, null, tint = Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("暂无音乐文件", color = Color.White.copy(alpha = 0.6f))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = if (currentPlayingSong != null) 80.dp else 16.dp)
                ) {
                    items(displaySongs, key = { it.id }) { song ->
                        SongListItem(
                            song = song,
                            isCurrentPlaying = song == currentPlayingSong,
                            context = context,
                            onClick = {
                                currentPlayingSong = song
                                onPlaySong(song, displaySongs.toList())
                            },
                            onLongPress = {
                                displaySongs.remove(song)
                            }
                        )
                    }
                }
            }
        }

        // ── Mini 播放条（底部悬浮） ────────────────────────────────────────────
        currentPlayingSong?.let { song ->
            MiniPlayerBar(
                song = song,
                isPlaying = isPlaying,
                onPlayPause = { GmyMusicController.togglePlayPause() },
                onExpandPlayer = { onPlaySong(song, allSongs) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  歌曲列表项
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun SongListItem(
    song: GmySongItem,
    isCurrentPlaying: Boolean,
    context: android.content.Context,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    var albumBitmap by remember(song.albumId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(song.albumId) {
        albumBitmap = withContext(Dispatchers.IO) {
            loadAlbumArtBitmap(context, song.albumId)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrentPlaying) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongPress() }
                )
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 封面缩略图
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            if (albumBitmap != null) {
                Image(
                    bitmap = albumBitmap!!.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(Icons.Default.MusicNote, null, tint = Color(0xFFFFBF00), modifier = Modifier.size(24.dp))
            }
            // 正在播放波形指示
            if (isCurrentPlaying) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.VolumeUp, null, tint = Color(0xFFFFBF00), modifier = Modifier.size(20.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.title,
                color = if (isCurrentPlaying) Color(0xFFFFBF00) else Color.White,
                fontSize = 14.sp,
                fontWeight = if (isCurrentPlaying) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${song.artist} · ${song.album}",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            GmyLyricParser.formatMs(song.durationMs),
            color = Color.White.copy(alpha = 0.4f),
            fontSize = 12.sp
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Mini 播放条
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun MiniPlayerBar(
    song: GmySongItem,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onExpandPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var albumBitmap by remember(song.albumId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(song.albumId) {
        albumBitmap = withContext(Dispatchers.IO) { loadAlbumArtBitmap(context, song.albumId) }
    }

    // 旋转动画
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            rotation.animateTo(
                rotation.value + 3600f,
                animationSpec = infiniteRepeatable(tween(30_000, easing = LinearEasing))
            )
        } else rotation.stop()
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onExpandPlayer() },
        color = Color(0xFF242424),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 旋转封面
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .rotate(rotation.value)
                    .clip(CircleShape)
                    .background(Color(0xFF333333)),
                contentAlignment = Alignment.Center
            ) {
                if (albumBitmap != null) {
                    Image(
                        bitmap = albumBitmap!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(Icons.Default.MusicNote, null, tint = Color(0xFFFFBF00), modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(song.artist, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp, maxLines = 1)
            }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(
                onClick = { GmyMusicController.skipNext() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.SkipNext, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(24.dp))
            }
        }
    }
}

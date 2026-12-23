package com.gmy.exploremanager.ui

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import java.util.UUID
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageAnalysisReport
import com.gmy.exploremanager.feature.explorer.ComposeFileTreeScreen
import com.gmy.exploremanager.feature.explorer.prewarmPrimaryStorageTree
import com.gmy.exploremanager.feature.localsend.LocalSendProtocolEngine
import com.gmy.exploremanager.feature.localsend.LocalSendScreen
import com.gmy.exploremanager.feature.organizer.SmartFileOrganizer
import com.gmy.exploremanager.feature.storage.StorageAnalyzerEngine
import com.gmy.exploremanager.feature.storage.StoragePieChartScreen
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.viewer.UniversalViewerRouter
import com.gmy.exploremanager.feature.viewer.GmyMinimizedTextEditorEdgeBubble
import com.gmy.exploremanager.feature.viewer.GmyDesktopFloatingService
import com.gmy.exploremanager.feature.viewer.GmyDesktopFloatingWindowController
import com.gmy.exploremanager.feature.viewer.GmyTextEditorSessionManager
import com.gmy.exploremanager.feature.viewer.UniversalViewerScreenHost
import com.gmy.exploremanager.feature.music.GmyMusicLibraryScreen
import com.gmy.exploremanager.feature.music.GmyMusicPlayerScreen
import com.gmy.exploremanager.feature.music.GmyFloatingMiniMusicBar
import com.gmy.exploremanager.feature.music.GmyFloatingMusicWindowBubble
import com.gmy.exploremanager.feature.music.GmyMusicController
import com.gmy.exploremanager.feature.music.GmySongItem
import com.gmy.exploremanager.feature.vault.AppPrivacyDownloadWatcher
import com.gmy.exploremanager.feature.vault.AppPrivacyVaultEngine
import com.gmy.exploremanager.feature.vault.SafeVaultScreen
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyExploreTheme
import com.gmy.exploremanager.ui.theme.GmyMotion
import com.gmy.exploremanager.ui.theme.gmyBouncyClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileOutputStream

/**
 * 步骤 02 & 步骤 04 完整实现：单 Activity 7 大路由回退栈状态机 + 全盘权限动态引导 + 系统分享直达快传
 *
 * 7 大核心功能视图路由 (GmyRoute)：
 * 1. RECENT_TIMELINE   — “最近”动态时间轴视图
 * 2. HOME_DASHBOARD    — “文件”八宫格主仪表盘视图
 * 3. CATEGORY_BROWSER  — 专项分类筛选浏览器（文档/压缩包/安装包/视频/图片/音频）
 * 4. FILE_TREE_EXPLORER— 纯 Compose 全盘文件树与面包屑导航视图
 * 5. STORAGE_PIE_CHART — 手机存储 7 维环形饼状图与智能整理视图
 * 6. LOCALSEND_RADAR   — LocalSend 跨设备局域网快传雷达视图
 * 7. UNIVERSAL_VIEWER  — 内建全格式零权限离线预览与编辑容器视图
 */
enum class GmyRoute {
    RECENT_TIMELINE,
    HOME_DASHBOARD,
    CATEGORY_BROWSER,
    FILE_TREE_EXPLORER,
    STORAGE_PIE_CHART,
    LOCALSEND_RADAR,
    UNIVERSAL_VIEWER,
    QUICK_ACCESS,
    SETTINGS,
    MUSIC_LIBRARY,
    MUSIC_PLAYER,
    SAFE_VAULT,
    GLOBAL_SEARCH
}

class MainActivity : ComponentActivity() {

    private val storageEngine by lazy(LazyThreadSafetyMode.NONE) { StorageAnalyzerEngine(this) }
    private val organizer by lazy(LazyThreadSafetyMode.NONE) { SmartFileOrganizer(this) }
    private var localSendInitialized = false
    private val localSendEngine by lazy(LazyThreadSafetyMode.NONE) {
        localSendInitialized = true
        LocalSendProtocolEngine(this)
    }

    private val externalSharedFilesState = mutableStateOf<List<File>>(emptyList())
    private val externalViewFileState = mutableStateOf<FileItem?>(null)
    private val restoreMusicModeState = mutableStateOf<String?>(null)
    private val restoreVideoPosMsState = mutableLongStateOf(0L)
    private var pendingViewerDesktopRestore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        GmyAppSettings.init(this)
        GmyMusicController.activityRef = java.lang.ref.WeakReference(this)
        val isNightNow = when (GmyAppSettings.themeMode) {
            com.gmy.exploremanager.ui.theme.GmyThemeMode.DARK -> true
            com.gmy.exploremanager.ui.theme.GmyThemeMode.LIGHT -> false
            com.gmy.exploremanager.ui.theme.GmyThemeMode.SYSTEM ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        window.setBackgroundDrawable(ColorDrawable(if (isNightNow) AndroidColor.BLACK else AndroidColor.parseColor("#F7F8FA")))
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppPrivacyDownloadWatcher.start(applicationContext)

        handleIncomingShareIntent(intent)

        setContent {
            GmyExploreTheme {
                GmyExploreRootApp(
                    storageEngine = storageEngine,
                    organizer = organizer,
                    localSendEngineProvider = { localSendEngine },
                    initialSharedFiles = externalSharedFilesState.value,
                    onConsumeSharedFiles = { externalSharedFilesState.value = emptyList() },
                    initialViewFile = externalViewFileState.value,
                    onConsumeViewFile = { externalViewFileState.value = null },
                    restoreMusicMode = restoreMusicModeState.value,
                    onConsumeRestoreMusic = { restoreMusicModeState.value = null },
                    initialRestorePosMs = restoreVideoPosMsState.longValue,
                    onConsumeRestorePosMs = { restoreVideoPosMsState.longValue = 0L }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    /**
     * 步骤 02 实现：解析外部应用通过系统分享菜单 (ACTION_SEND / ACTION_SEND_MULTIPLE) 传入的文件 Uri
     */
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val musicRestore = intent.getStringExtra("gmy_restore_music_mode")
        if (!musicRestore.isNullOrBlank()) {
            intent.removeExtra("gmy_restore_music_mode")
            restoreMusicModeState.value = musicRestore
            return
        }
        val restorePath = intent.getStringExtra("gmy_restore_viewer_path")
        if (!restorePath.isNullOrBlank()) {
            val restorePosMs = intent.getLongExtra("gmy_restore_viewer_pos_ms", -1L)
            intent.removeExtra("gmy_restore_viewer_path")
            intent.removeExtra("gmy_restore_viewer_pos_ms")
            pendingViewerDesktopRestore = true
            if (restorePosMs >= 0L) {
                restoreVideoPosMsState.longValue = restorePosMs
                GmyTextEditorSessionManager.activeVideoPositionMs = restorePosMs
            }
            GmyTextEditorSessionManager.restoreViewerNonce++
            val f = File(restorePath)
            if (f.exists()) {
                externalViewFileState.value = FileItem(
                    path = f.absolutePath,
                    name = f.name,
                    isDirectory = false,
                    sizeBytes = f.length(),
                    lastModified = f.lastModified(),
                    extension = f.extension.lowercase(),
                    category = StorageCategory.classify(f)
                )
                return
            }
        }
        val action = intent.action
        val uris = mutableListOf<Uri>()
        when (action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { viewUri ->
                    resolveUriToFile(viewUri)?.let { f ->
                        externalViewFileState.value = FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = f.length(),
                            lastModified = f.lastModified(),
                            category = StorageCategory.classify(f)
                        )
                    }
                }
                return
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                }
                if (singleUri != null) {
                    uris.add(singleUri)
                } else {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!sharedText.isNullOrBlank()) {
                        val tempTxt = File(cacheDir, "shared_text_${System.currentTimeMillis()}.txt")
                        tempTxt.writeText(sharedText, Charsets.UTF_8)
                        externalSharedFilesState.value = listOf(tempTxt)
                        return
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val multiUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (multiUris != null) uris.addAll(multiUris)
            }
        }
        if (uris.isNotEmpty()) {
            val resolved = uris.mapNotNull { resolveUriToFile(it) }
            if (resolved.isNotEmpty()) {
                externalSharedFilesState.value = resolved
            }
        }
    }

    private fun resolveUriToFile(uri: Uri): File? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it) }?.takeIf { it.exists() }
        }
        return runCatching {
            val rawName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()
            val inferredExt = contentResolver.getType(uri)
                ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            val baseName = if (!rawName.isNullOrBlank()) rawName else "shared_${UUID.randomUUID().toString().take(8)}"
            val safeName = if (baseName.contains('.') || inferredExt.isNullOrBlank()) baseName else "$baseName.$inferredExt"
            val shareCacheDir = File(File(cacheDir, "localsend_share_staging"), UUID.randomUUID().toString().take(8)).apply { mkdirs() }
            val destFile = File(shareCacheDir, safeName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
            destFile.takeIf { it.exists() }
        }.getOrNull()
    }

    override fun onResume() {
        super.onResume()
        if (localSendInitialized) {
            localSendEngine.autoStartIfAllowed()
        }
        AppPrivacyDownloadWatcher.triggerImmediateSweep(applicationContext)
        // 回到应用前台时：
        // 若桌面悬浮窗是音乐小小模式，交还给应用内音乐小小模式（保持音乐不断播放）；
        // 若是视频小窗或压缩球，继续保留跨屏体验；若是文档桌面浮标，交还应用内文档小小模式
        if (pendingViewerDesktopRestore) {
            pendingViewerDesktopRestore = false
            GmyDesktopFloatingService.stopOverlayService(this)
            GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
        } else if (GmyDesktopFloatingWindowController.isMusicOverlayShowing) {
            GmyDesktopFloatingService.stopOverlayService(this)
            GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = false)
        } else if (GmyDesktopFloatingWindowController.isShowingOverlay &&
            !GmyDesktopFloatingWindowController.hasActiveVideoOverlay &&
            !GmyTextEditorSessionManager.isVideoOverlayCollapsed
        ) {
            GmyDesktopFloatingService.stopOverlayService(this)
            GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 规则 1：若开启了「后台纯音频听音 (🎧)」，退回桌面时绝不弹出视频小窗，仅保持纯粹后台听音 + 通知栏切歌/暂停控制！
        if (GmyTextEditorSessionManager.isAudioOnlyBackgroundMode) {
            GmyDesktopFloatingService.startOverlayService(this, GmyDesktopFloatingService.ACTION_START_AUDIO_NOTIFICATION)
            return
        }
        // 规则 2：只要当前停留在视频播放器（无论正在播放还是已暂停），退回桌面均可直接切为桌面视频小窗！
        if (GmyTextEditorSessionManager.isVideoSessionActive || GmyTextEditorSessionManager.isVideoActivelyPlaying) {
            val playlist = GmyTextEditorSessionManager.activeVideoPlaylist
            val activeVideo = GmyTextEditorSessionManager.activeVideoFileItem
            val listToUse = if (playlist.isNotEmpty()) playlist else listOfNotNull(activeVideo)
            if (listToUse.isNotEmpty()) {
                if (GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                    // 先暂停应用内播放器再启动悬浮窗服务，彻底杜绝双声音叠加
                    GmyTextEditorSessionManager.onPauseInAppVideoPlayer?.invoke()
                    GmyDesktopFloatingService.startOverlayService(this, GmyDesktopFloatingService.ACTION_SHOW_VIDEO)
                } else {
                    android.widget.Toast.makeText(
                        applicationContext,
                        "请先在系统设置中为「GMY文件管理」开启悬浮窗权限，退回桌面后小窗才会常驻显示",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else if (GmyMusicController.isMiniBarVisible &&
            GmyMusicController.activeSongState != null &&
            (GmyMusicController.isMiniBarFloatingMode || GmyMusicController.controller?.isPlaying == true)
        ) {
            // 规则 3：音乐在「小小模式」或后台播放中退回桌面 -> 无缝展示统一的桌面音乐小小模式悬浮球
            if (GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                GmyDesktopFloatingService.startOverlayService(this, GmyDesktopFloatingService.ACTION_SHOW_MUSIC)
            } else {
                android.widget.Toast.makeText(
                    applicationContext,
                    "请先在系统设置中开启悬浮窗权限，退回桌面后音乐小小模式才会显示",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        } else if (GmyTextEditorSessionManager.hasAnyMinimizedOrFloatingItem) {
            val activeSession = GmyTextEditorSessionManager.activeSession
            val targetDoc = GmyTextEditorSessionManager.minimizedCustomFileItem ?: activeSession?.fileItem
            if (targetDoc != null) {
                if (GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                    GmyDesktopFloatingService.startOverlayService(this, GmyDesktopFloatingService.ACTION_SHOW_DOCUMENT)
                } else {
                    android.widget.Toast.makeText(
                        applicationContext,
                        "请先在系统设置中为「GMY文件管理」开启悬浮窗权限，退回桌面后文档小窗才会常驻显示",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        AppPrivacyDownloadWatcher.stop(applicationContext)
        AppPrivacyVaultEngine.clearPreviewCache(applicationContext)
        if (localSendInitialized) localSendEngine.stopDiscovery()
    }
}

@Composable
fun GmyExploreRootApp(
    storageEngine: StorageAnalyzerEngine,
    organizer: SmartFileOrganizer,
    localSendEngineProvider: () -> LocalSendProtocolEngine,
    initialSharedFiles: List<File> = emptyList(),
    onConsumeSharedFiles: () -> Unit = {},
    initialViewFile: FileItem? = null,
    onConsumeViewFile: () -> Unit = {},
    restoreMusicMode: String? = null,
    onConsumeRestoreMusic: () -> Unit = {},
    initialRestorePosMs: Long = 0L,
    onConsumeRestorePosMs: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    // 步骤 02：实时监测 Android 11+ 所有文件访问权状态
    var hasAllFilesAccess by remember {
        mutableStateOf(checkAllFilesPermission())
    }
    var mediaRefreshTick by remember { mutableIntStateOf(0) }

    var hasPausedOnce by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                hasPausedOnce = true
            } else if (event == Lifecycle.Event.ON_RESUME) {
                val latestPerm = checkAllFilesPermission()
                if (latestPerm != hasAllFilesAccess) {
                    hasAllFilesAccess = latestPerm
                }
                // 仅从后台切回前台时刷新，杜绝冷启动首次 ON_RESUME 取消并重复执行 MediaStore 全盘扫描！
                if (hasPausedOnce) {
                    mediaRefreshTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 步骤 04：升级为支持历史回退栈的 SnapshotStateList<GmyRoute> 与正反向转场方向预测
    val backStack: SnapshotStateList<GmyRoute> = remember {
        mutableStateListOf(GmyRoute.HOME_DASHBOARD)
    }
    var isForwardNavigation by remember { mutableStateOf(true) }
    val currentRoute = backStack.lastOrNull() ?: GmyRoute.HOME_DASHBOARD

    fun navigateTo(target: GmyRoute, clearToRoot: Boolean = false) {
        if (target == currentRoute) return
        isForwardNavigation = true
        if (clearToRoot) {
            backStack.clear()
            backStack.add(target)
        } else {
            // 防止同一路由在 backStack 中重复堆叠（如反复从多个入口进入 FILE_TREE_EXPLORER）导致按返回键循环的 bug
            // 若 backStack 中已有该路由，先移除所有已有的同路由条目，再 push 一次
            if (backStack.count { it == target } > 0) {
                backStack.removeAll { it == target }
            }
            backStack.add(target)
        }
    }

    fun popBackStack(): Boolean {
        if (backStack.size > 1) {
            isForwardNavigation = false
            backStack.removeAt(backStack.lastIndex)
            return true
        }
        if (currentRoute != GmyRoute.HOME_DASHBOARD) {
            isForwardNavigation = false
            backStack[0] = GmyRoute.HOME_DASHBOARD
            return true
        }
        return false
    }

    var activeCategory by remember { mutableStateOf("DOCUMENT") }
    var activeTreeRootDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    var searchOpenedFolderBoundary by remember { mutableStateOf<File?>(null) }
    val globalSearchSessionState = remember { GmyGlobalSearchSessionState() }
    var activeArchiveTarget by remember { mutableStateOf<File?>(null) }
    var activeArchiveInternalDir by remember { mutableStateOf("") }
    var archiveOpenedDirectly by remember { mutableStateOf(false) }
    var activeViewingFile by remember { mutableStateOf<FileItem?>(null) }
    var activeQuickAccessEntry by remember { mutableStateOf<QuickAccessEntryConfig?>(null) }
    var activeMusicSong by remember { mutableStateOf<GmySongItem?>(null) }
    var activeMusicPlaylist by remember { mutableStateOf<List<GmySongItem>>(emptyList()) }
    var activeVideoResumePosMs by remember { mutableLongStateOf(0L) }
    var activeVideoResumeSpeed by remember { mutableFloatStateOf(1.0f) }
    // 极速冷启动核心优化：首帧同步内存级 SharedPreferences 秒出上次计数与容量（告别每次从 0 加到 495），明细与增量校对在 IO 协程完成！
    var storageReport by remember {
        mutableStateOf<StorageAnalysisReport?>(storageEngine.peekFastDashboardReportSync())
    }
    var initialSnapshotLoaded by remember { mutableStateOf(false) }
    var cachedTimelineGroups by remember { mutableStateOf<List<TimelineDayGroup>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var toastBanner by remember { mutableStateOf<String?>(null) }
    var pendingLocalSendFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    // 当外部应用通过系统分享菜单传入文件时，自动压栈直达 LocalSend 快传页
    LaunchedEffect(initialSharedFiles) {
        if (initialSharedFiles.isNotEmpty()) {
            pendingLocalSendFiles = initialSharedFiles
            onConsumeSharedFiles()
            localSendEngineProvider().startDiscovery()
            navigateTo(GmyRoute.LOCALSEND_RADAR)
        }
    }

    // 步骤 34 / 桌面全屏恢复：当从微信/QQ打开或从桌面悬浮窗点击「全屏」时，直达内建预览器并同步进度
    LaunchedEffect(initialViewFile, GmyTextEditorSessionManager.restoreViewerNonce) {
        if (initialViewFile != null) {
            activeViewingFile = initialViewFile
            if (initialRestorePosMs > 0L) {
                activeVideoResumePosMs = initialRestorePosMs
                onConsumeRestorePosMs()
            }
            GmyTextEditorSessionManager.isMinimized = false
            GmyTextEditorSessionManager.isFloatingWindowExpanded = false
            GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
            onConsumeViewFile()
            navigateTo(GmyRoute.UNIVERSAL_VIEWER)
        }
    }

    LaunchedEffect(restoreMusicMode) {
        if (restoreMusicMode == "full") {
            val song = GmyMusicController.activeSongState
            if (song != null) {
                activeMusicSong = song
                activeMusicPlaylist = GmyMusicController.activePlaylistState
                GmyMusicController.isMiniBarFloatingMode = false
                navigateTo(GmyRoute.MUSIC_PLAYER)
            }
            onConsumeRestoreMusic()
        } else if (restoreMusicMode == "bar") {
            GmyMusicController.isMiniBarFloatingMode = false
            onConsumeRestoreMusic()
        }
    }

    // 监听系统 MediaStore 媒体库变化：增加防抖合并，避免截屏/下载连续写入时在后台频繁重扫全盘！
    DisposableEffect(context) {
        val handler = Handler(Looper.getMainLooper())
        val bumpRunnable = Runnable { mediaRefreshTick++ }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(bumpRunnable)
                handler.postDelayed(bumpRunnable, 600L)
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                observer
            )
        }
        onDispose {
            handler.removeCallbacks(bumpRunnable)
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
    }

    // 极速冷启动两段式异步加载：
    // 1. 首帧已在上方秒出 SharedPreferences 中的持久化数字（不再从 0 滚动到 495）；
    // 2. IO 线程从本地快照瞬间恢复文件索引明细与时间轴；
    // 3. 随后执行「增量同步」：若 MediaStore 无变化则直接复用快照（0 全盘重扫、0 磁盘写入、0 额外内存），若有少量增删则仅做局部增量修正！
    LaunchedEffect(Unit) {
        val snap = withContext(Dispatchers.IO) {
            loadCachedStorageReportSnapshot(context, storageEngine)
                ?: storageReport
                ?: storageEngine.buildInstantVolumeSnapshot()
        }
        storageReport = snap
        if (cachedTimelineGroups.isEmpty() && snap.allIndexedFiles.isNotEmpty()) {
            cachedTimelineGroups = withContext(Dispatchers.IO) {
                scanRecent30DaysTimelineGroups(fallbackFiles = snap.allIndexedFiles)
            }
        }
        initialSnapshotLoaded = true
        // 后台异步预热「手机存储」根目录与五大分类，不占冷启动首帧时间，点击即 0ms 秒开！
        launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(180)
            prewarmPrimaryStorageTree(context, GmyAppSettings.showHiddenFiles)
            if (snap.allIndexedFiles.isNotEmpty()) {
                prewarmTopCategories(snap.allIndexedFiles, GmyAppSettings.filterSmallImages)
            }
        }
    }

    LaunchedEffect(hasAllFilesAccess, mediaRefreshTick, initialSnapshotLoaded) {
        if (hasAllFilesAccess && initialSnapshotLoaded) {
            kotlinx.coroutines.delay(if (mediaRefreshTick == 0) 140L else 280L)
            val outcome = withContext(Dispatchers.IO) {
                storageEngine.syncMediaStoreIncremental(currentReport = storageReport).also { res ->
                    if (res.changed) {
                        saveCachedStorageReportSnapshot(context, res.report)
                    }
                }
            }
            if (outcome.changed || storageReport == null || storageReport?.allIndexedFiles.isNullOrEmpty()) {
                storageReport = outcome.report
                cachedTimelineGroups = withContext(Dispatchers.IO) {
                    scanRecent30DaysTimelineGroups(fallbackFiles = outcome.report.allIndexedFiles)
                }
                if (outcome.report.allIndexedFiles.isNotEmpty()) {
                    launch(Dispatchers.Default) {
                        prewarmTopCategories(outcome.report.allIndexedFiles, GmyAppSettings.filterSmallImages)
                    }
                }
            } else if (cachedTimelineGroups.isEmpty() && outcome.report.allIndexedFiles.isNotEmpty()) {
                cachedTimelineGroups = withContext(Dispatchers.IO) {
                    scanRecent30DaysTimelineGroups(fallbackFiles = outcome.report.allIndexedFiles)
                }
            }
            // 仅首次启动且本次有实际索引数据时低优先级预热少量未缓存 APK 图标
            if (mediaRefreshTick == 0 && outcome.changed) {
                withContext(Dispatchers.IO) {
                    kotlinx.coroutines.delay(2800)
                    val prefs = context.getSharedPreferences("gmy_apk_meta_cache", android.content.Context.MODE_PRIVATE)
                    val iconDir = File(context.cacheDir, "apk_icons").apply { mkdirs() }
                    val pm = context.packageManager
                    outcome.report.allIndexedFiles
                        .asSequence()
                        .filter { it.extension.lowercase() == "apk" && !prefs.contains(it.path) }
                        .take(10)
                        .forEach { apk ->
                            runCatching {
                                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    pm.getPackageArchiveInfo(apk.path, android.content.pm.PackageManager.PackageInfoFlags.of(0L))
                                } else {
                                    @Suppress("DEPRECATION")
                                    pm.getPackageArchiveInfo(apk.path, 0)
                                } ?: return@forEach
                                val appInfo = pkgInfo.applicationInfo ?: return@forEach
                                appInfo.sourceDir = apk.path
                                appInfo.publicSourceDir = apk.path
                                val label = pm.getApplicationLabel(appInfo)?.toString() ?: apk.name
                                val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
                                prefs.edit().putString(
                                    apk.path,
                                    "${apk.lastModified}|${label.replace("|", " ")}|${pkgInfo.packageName}|${pkgInfo.versionName ?: "1.0"}|$verCode"
                                ).apply()
                                val iconDrawable = pm.getApplicationIcon(appInfo)
                                val bmp = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                                val cvs = android.graphics.Canvas(bmp)
                                iconDrawable.setBounds(0, 0, 96, 96)
                                iconDrawable.draw(cvs)
                                FileOutputStream(File(iconDir, "${apk.path.hashCode()}.png")).use {
                                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
                                }
                                bmp.recycle()
                            }
                        }
                }
            }
        }
    }

    // 步骤 04：挂载全局 BackHandler，支持多层回退栈平滑退回
    BackHandler(enabled = backStack.size > 1 || currentRoute != GmyRoute.HOME_DASHBOARD) {
        popBackStack()
    }

    val isPrimaryRootTab = currentRoute == GmyRoute.HOME_DASHBOARD || currentRoute == GmyRoute.RECENT_TIMELINE
    val activeViewerTarget = remember(activeViewingFile?.path) {
        activeViewingFile?.let { UniversalViewerRouter.resolveViewerTarget(it) }
    }
    val isVideoImmersive = currentRoute == GmyRoute.UNIVERSAL_VIEWER &&
        !GmyTextEditorSessionManager.isVideoAsMusicModeActive &&
        (GmyTextEditorSessionManager.isVideoSessionActive ||
            activeViewerTarget == UniversalViewerRouter.ViewerTarget.NEXTPLAYER_MEDIA_ENGINE)
    val isMusicImmersive = currentRoute == GmyRoute.MUSIC_PLAYER ||
        (currentRoute == GmyRoute.UNIVERSAL_VIEWER &&
            (GmyTextEditorSessionManager.isVideoAsMusicModeActive ||
                activeViewerTarget == UniversalViewerRouter.ViewerTarget.GMY_MUSIC_PLAYER))
    val isImmersiveRoute = isVideoImmersive || isMusicImmersive

    val hostActivity = context as? ComponentActivity
    val isDarkAppTheme = com.gmy.exploremanager.ui.theme.LocalGmyPalette.current.isDark
    LaunchedEffect(isVideoImmersive, isDarkAppTheme, hostActivity) {
        GmyAppSettings.isImmersiveDarkOverride = isVideoImmersive
        val win = hostActivity?.window ?: return@LaunchedEffect
        if (isVideoImmersive) {
            win.setBackgroundDrawable(ColorDrawable(AndroidColor.BLACK))
            @Suppress("DEPRECATION")
            win.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            win.navigationBarColor = AndroidColor.TRANSPARENT
            val ctrl = WindowInsetsControllerCompat(win, win.decorView)
            ctrl.isAppearanceLightStatusBars = false
            ctrl.isAppearanceLightNavigationBars = false
        } else {
            val bg = if (isDarkAppTheme) AndroidColor.BLACK else AndroidColor.parseColor("#F7F8FA")
            win.setBackgroundDrawable(ColorDrawable(bg))
            @Suppress("DEPRECATION")
            win.statusBarColor = bg
            @Suppress("DEPRECATION")
            win.navigationBarColor = bg
            val ctrl = WindowInsetsControllerCompat(win, win.decorView)
            ctrl.isAppearanceLightStatusBars = !isDarkAppTheme
            ctrl.isAppearanceLightNavigationBars = !isDarkAppTheme
        }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = if (isImmersiveRoute) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            AnimatedVisibility(
                visible = isPrimaryRootTab,
                enter = GmyMotion.bottomBarEnter(),
                exit = GmyMotion.bottomBarExit()
            ) {
                Surface(
                    color = GmyColors.AmoledBlack,
                    tonalElevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(64.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BottomTabItem(
                            title = "最近",
                            icon = Icons.Default.AccessTimeFilled,
                            selected = currentRoute == GmyRoute.RECENT_TIMELINE,
                            onClick = { navigateTo(GmyRoute.RECENT_TIMELINE, clearToRoot = true) }
                        )
                        BottomTabItem(
                            title = "文件",
                            icon = Icons.Default.Folder,
                            selected = currentRoute == GmyRoute.HOME_DASHBOARD,
                            onClick = { navigateTo(GmyRoute.HOME_DASHBOARD, clearToRoot = true) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(GmyColors.AmoledBlack)
                .then(
                    if (isImmersiveRoute) Modifier
                    else Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
                )
        ) {
            // 步骤 02：未授予“所有文件访问权限”时显示黑金引导卡片，点击直接跳转系统授权页
            if (!hasAllFilesAccess) {
                AllFilesPermissionGuideCard(
                    onRequestPermission = {
                        requestAllFilesAccessPermission(context)
                    }
                )
            }

            toastBanner?.let { msg ->
                Surface(
                    color = GmyColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toastBanner = null }
                ) {
                    Text(
                        text = msg,
                        color = GmyColors.AmberGold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            // 步骤 04：根据 isForwardNavigation 自动传入正向推入或反向弹出弹簧动画
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            AnimatedContent(
                targetState = currentRoute,
                transitionSpec = {
                    val isRootTabSwitch = (initialState == GmyRoute.HOME_DASHBOARD && targetState == GmyRoute.RECENT_TIMELINE) ||
                        (initialState == GmyRoute.RECENT_TIMELINE && targetState == GmyRoute.HOME_DASHBOARD)
                    val isEnteringSearch = targetState == GmyRoute.GLOBAL_SEARCH &&
                        (initialState == GmyRoute.HOME_DASHBOARD || initialState == GmyRoute.RECENT_TIMELINE)
                    val isExitingSearch = initialState == GmyRoute.GLOBAL_SEARCH &&
                        (targetState == GmyRoute.HOME_DASHBOARD || targetState == GmyRoute.RECENT_TIMELINE)
                    when {
                        isRootTabSwitch -> fadeIn(animationSpec = tween(90)) togetherWith fadeOut(animationSpec = tween(70))
                        isEnteringSearch -> (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 8 }) togetherWith
                            fadeOut(tween(150))
                        isExitingSearch -> fadeIn(tween(180)) togetherWith
                            (fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 8 })
                        else -> GmyMotion.screenSlideTransition(forward = isForwardNavigation)
                    }
                },
                label = "main_route_stack_anim"
            ) { route ->
                when (route) {
                    GmyRoute.HOME_DASHBOARD -> {
                        val usedGb = storageReport?.let { formatReadableBytes(it.usedStorageBytes) } ?: "238.63 GB"
                        val totalGb = storageReport?.let { formatReadableBytes(it.totalStorageBytes) } ?: "512 GB"
                        val freeGb = storageReport?.let { formatReadableBytes(it.freeStorageBytes) } ?: "273.37 GB"
                        val progress = storageReport?.let {
                            (it.usedStorageBytes.toFloat() / it.totalStorageBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        } ?: 0.466f

                        HomeDashboardScreen(
                            report = storageReport,
                            usedGbText = usedGb,
                            totalGbText = totalGb,
                            freeGbText = freeGb,
                            usedProgress = progress,
                            onOpenPieChart = { navigateTo(GmyRoute.STORAGE_PIE_CHART) },
                            onOpenLocalSend = {
                                pendingLocalSendFiles = emptyList()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            },
                            onOpenCategory = { catKey ->
                                if (catKey == "VAULT") {
                                    navigateTo(GmyRoute.SAFE_VAULT)
                                } else {
                                    activeCategory = catKey
                                    navigateTo(GmyRoute.CATEGORY_BROWSER)
                                }
                            },
                            onOpenStorageRoot = { customDir ->
                                activeTreeRootDir = customDir ?: Environment.getExternalStorageDirectory()
                                searchOpenedFolderBoundary = null
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onOpenQuickAccessAll = {
                                activeQuickAccessEntry = null
                                navigateTo(GmyRoute.QUICK_ACCESS)
                            },
                            onOpenQuickAccessEntry = { entry ->
                                activeQuickAccessEntry = entry
                                navigateTo(GmyRoute.QUICK_ACCESS)
                            },
                            onOpenSettings = { navigateTo(GmyRoute.SETTINGS) },
                            onOpenSearch = { navigateTo(GmyRoute.GLOBAL_SEARCH) }
                        )
                    }

                    GmyRoute.RECENT_TIMELINE -> {
                        RecentTimelineScreen(
                            groups = cachedTimelineGroups,
                            onSearchClick = { navigateTo(GmyRoute.GLOBAL_SEARCH) },
                            onOpenFile = { file ->
                                if (!file.isDirectory && file.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(file.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = file
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            },
                            onSendViaLocalSend = { items ->
                                pendingLocalSendFiles = items.map { File(it.path) }
                                localSendEngineProvider().startDiscovery()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            }
                        )
                    }

                    GmyRoute.CATEGORY_BROWSER -> {
                        val candidatePool = remember(storageReport) {
                            val indexed = storageReport?.allIndexedFiles.orEmpty()
                            if (indexed.isNotEmpty()) indexed else storageReport?.largestFiles.orEmpty()
                        }
                        CategoryBrowserScreen(
                            categoryKey = activeCategory,
                            allFiles = candidatePool,
                            onBack = { popBackStack() },
                            onOpenFile = { file ->
                                if (!file.isDirectory && file.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(file.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = file
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            },
                            onSendViaLocalSend = { items ->
                                pendingLocalSendFiles = items.map { File(it.path) }
                                localSendEngineProvider().startDiscovery()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            },
                            onCategoryFilesSynced = { catKey, discovered ->
                                val cur = storageReport
                                if (cur != null) {
                                    if (catKey == "CODE") {
                                        val enabledExts = CodeLanguageManager.getEnabledExtensions(context)
                                        val codeMatchedCount = discovered.count { it.extension.lowercase() in enabledExts }
                                        val merged = (discovered + cur.allIndexedFiles).distinctBy { it.path }
                                        val updatedCounts = cur.dashboardCounts.copy(tagCount = codeMatchedCount)
                                        val updatedReport = cur.copy(
                                            allIndexedFiles = merged,
                                            dashboardCounts = updatedCounts
                                        )
                                        storageReport = updatedReport
                                        saveCachedStorageReportSnapshot(context, updatedReport)
                                        return@CategoryBrowserScreen
                                    }
                                    val targetEnum = when (catKey) {
                                        "IMAGE" -> StorageCategory.IMAGE
                                        "VIDEO" -> StorageCategory.VIDEO
                                        "AUDIO" -> StorageCategory.AUDIO
                                        "DOCUMENT" -> StorageCategory.DOCUMENT
                                        "APK" -> StorageCategory.APK
                                        "ARCHIVE" -> StorageCategory.ARCHIVE
                                        else -> null
                                    }
                                    if (targetEnum != null) {
                                        val otherCatFiles = cur.allIndexedFiles.filter {
                                            it.category != targetEnum && it.extension.lowercase() !in targetEnum.extensions
                                        }
                                        val merged = (discovered + otherCatFiles).distinctBy { it.path }
                                        val updatedCounts = when (catKey) {
                                            "IMAGE" -> cur.dashboardCounts.copy(imageCount = discovered.size)
                                            "VIDEO" -> cur.dashboardCounts.copy(videoCount = discovered.size)
                                            "AUDIO" -> cur.dashboardCounts.copy(audioCount = discovered.size)
                                            "DOCUMENT" -> cur.dashboardCounts.copy(documentCount = discovered.size)
                                            "APK" -> cur.dashboardCounts.copy(apkCount = discovered.size)
                                            "ARCHIVE" -> cur.dashboardCounts.copy(archiveCount = discovered.size)
                                            else -> cur.dashboardCounts
                                        }
                                        val updatedReport = cur.copy(
                                            allIndexedFiles = merged,
                                            dashboardCounts = updatedCounts,
                                            redundantApkCount = updatedCounts.apkCount,
                                            largestFiles = merged.filter { it.sizeBytes >= 10L * 1024 * 1024 }
                                                .sortedByDescending { it.sizeBytes }
                                                .take(50)
                                        )
                                        storageReport = updatedReport
                                        saveCachedStorageReportSnapshot(context, updatedReport)
                                    }
                                }
                            }
                        )
                    }

                    GmyRoute.GLOBAL_SEARCH -> {
                        val candidatePool = remember(storageReport) {
                            val indexed = storageReport?.allIndexedFiles.orEmpty()
                            if (indexed.isNotEmpty()) indexed else storageReport?.largestFiles.orEmpty()
                        }
                        GmyGlobalSearchScreen(
                            searchState = globalSearchSessionState,
                            allIndexedFiles = candidatePool,
                            onCancel = {
                                globalSearchSessionState.query = ""
                                globalSearchSessionState.selectedTab = GlobalSearchTab.ALL
                                globalSearchSessionState.sortMode = GlobalSearchSort.DEFAULT
                                globalSearchSessionState.timeFilter = null
                                globalSearchSessionState.selectedSourceIds = emptySet()
                                globalSearchSessionState.showFilterPanel = false
                                popBackStack()
                            },
                            onOpenFile = { file ->
                                if (!file.isDirectory && file.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(file.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    searchOpenedFolderBoundary = null
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = file
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            },
                            onOpenFolder = { folder ->
                                activeTreeRootDir = folder
                                searchOpenedFolderBoundary = folder
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onShareFiles = { files ->
                                if (files.isNotEmpty()) {
                                    pendingLocalSendFiles = files
                                    localSendEngineProvider().startDiscovery()
                                    navigateTo(GmyRoute.LOCALSEND_RADAR)
                                }
                            }
                        )
                    }

                    GmyRoute.FILE_TREE_EXPLORER -> {
                        ComposeFileTreeScreen(
                            initialRoot = activeTreeRootDir,
                            initialArchiveFile = activeArchiveTarget,
                            initialArchiveInternalDir = activeArchiveInternalDir,
                            exitToCallerOnArchiveRootBack = archiveOpenedDirectly,
                            exitBoundaryDir = searchOpenedFolderBoundary,
                            onExitBoundaryToCaller = {
                                searchOpenedFolderBoundary = null
                                popBackStack()
                            },
                            onArchiveStateChanged = { arc, internalDir ->
                                activeArchiveTarget = arc
                                activeArchiveInternalDir = internalDir
                            },
                            onExitArchiveToCaller = {
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                popBackStack()
                            },
                            onDirectoryChanged = { dir -> activeTreeRootDir = dir },
                            onBackToDashboard = {
                                activeTreeRootDir = Environment.getExternalStorageDirectory()
                                searchOpenedFolderBoundary = null
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                // 弹出所有连续的 FILE_TREE_EXPLORER 层，彻底回到上一页面/主界面，避免多次进入导致的无限循环返回 bug
                                while (backStack.lastOrNull() == GmyRoute.FILE_TREE_EXPLORER && backStack.size > 1) {
                                    backStack.removeAt(backStack.lastIndex)
                                }
                                if (backStack.isEmpty()) backStack.add(GmyRoute.HOME_DASHBOARD)
                            },
                            onOpenFile = { file ->
                                activeViewingFile = file
                                navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                            },
                            onSendSelectedViaLocalSend = { files ->
                                pendingLocalSendFiles = files
                                localSendEngineProvider().startDiscovery()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            }
                        )
                    }

                    GmyRoute.STORAGE_PIE_CHART -> {
                        StoragePieChartScreen(
                            report = storageReport,
                            isScanning = isScanning,
                            organizer = organizer,
                            onBack = { popBackStack() },
                            onStartScan = {
                                scope.launch {
                                    isScanning = true
                                    val fresh = storageEngine.analyzePrimaryStorage(deepPrivilegedScan = true)
                                    storageReport = fresh
                                    withContext(Dispatchers.IO) {
                                        saveCachedStorageReportSnapshot(context, fresh)
                                    }
                                    isScanning = false
                                }
                            },
                            onOpenFolderInTree = { targetFolder ->
                                activeTreeRootDir = targetFolder
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onOpenFile = { fileItem ->
                                if (!fileItem.isDirectory && fileItem.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(fileItem.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = fileItem
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            }
                        )
                    }

                    GmyRoute.LOCALSEND_RADAR -> {
                        LocalSendScreen(
                            engine = localSendEngineProvider(),
                            pendingFilesToSend = pendingLocalSendFiles,
                            allIndexedFiles = storageReport?.allIndexedFiles.orEmpty(),
                            onBack = { popBackStack() },
                            onOpenReceivedFile = { receivedItem ->
                                if (!receivedItem.isDirectory && receivedItem.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(receivedItem.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = receivedItem
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            },
                            onLocateInFolder = { folder ->
                                activeTreeRootDir = folder
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            }
                        )
                    }

                    GmyRoute.UNIVERSAL_VIEWER -> {
                        UniversalViewerScreenHost(
                            fileItem = activeViewingFile,
                            onBack = { popBackStack() },
                            onShareViaLocalSend = { item ->
                                pendingLocalSendFiles = listOf(File(item.path))
                                localSendEngineProvider().startDiscovery()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            },
                            onOpenArchiveInTree = { archiveFile ->
                                popBackStack()
                                activeTreeRootDir = archiveFile.parentFile ?: Environment.getExternalStorageDirectory()
                                activeArchiveTarget = archiveFile
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = true
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onLocateInFolder = { folder ->
                                popBackStack()
                                activeTreeRootDir = folder
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onVaultChanged = {
                                mediaRefreshTick++
                            },
                            initialVideoPosMs = activeVideoResumePosMs,
                            initialVideoSpeed = activeVideoResumeSpeed,
                            onConsumeVideoResume = {
                                activeVideoResumePosMs = 0L
                                activeVideoResumeSpeed = 1.0f
                            }
                        )
                    }

                    GmyRoute.QUICK_ACCESS -> {
                        QuickAccessScreen(
                            counts = storageReport?.dashboardCounts,
                            allIndexedFiles = storageReport?.allIndexedFiles.orEmpty(),
                            initialEntry = activeQuickAccessEntry,
                            onBack = {
                                activeQuickAccessEntry = null
                                popBackStack()
                            },
                            onOpenDirectory = { targetDir ->
                                activeTreeRootDir = targetDir
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onOpenFile = { file ->
                                if (!file.isDirectory && file.extension.lowercase() in com.gmy.exploremanager.feature.explorer.SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS) {
                                    val arc = File(file.path)
                                    activeTreeRootDir = arc.parentFile ?: Environment.getExternalStorageDirectory()
                                    activeArchiveTarget = arc
                                    activeArchiveInternalDir = ""
                                    archiveOpenedDirectly = true
                                    navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                                } else {
                                    activeViewingFile = file
                                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                                }
                            },
                            onShareFiles = { files ->
                                if (files.isNotEmpty()) {
                                    pendingLocalSendFiles = files
                                    localSendEngineProvider().startDiscovery()
                                    navigateTo(GmyRoute.LOCALSEND_RADAR)
                                }
                            }
                        )
                    }

                    GmyRoute.SETTINGS -> {
                        SettingsScreen(onBack = { popBackStack() })
                    }

                    GmyRoute.MUSIC_LIBRARY -> {
                        GmyMusicLibraryScreen(
                            onBack = { popBackStack() },
                            onPlaySong = { song, playlist ->
                                activeMusicSong = song
                                activeMusicPlaylist = playlist
                                navigateTo(GmyRoute.MUSIC_PLAYER)
                            }
                        )
                    }

                    GmyRoute.MUSIC_PLAYER -> {
                        GmyMusicPlayerScreen(
                            initialSong = activeMusicSong,
                            playlist = activeMusicPlaylist,
                            onBack = { popBackStack() },
                            onShareViaLocalSend = { item ->
                                pendingLocalSendFiles = listOf(File(item.path))
                                localSendEngineProvider().startDiscovery()
                                navigateTo(GmyRoute.LOCALSEND_RADAR)
                            },
                            onLocateInFolder = { folder ->
                                activeTreeRootDir = folder
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onSwitchToVideo = { videoItem, posMs, speed ->
                                activeViewingFile = videoItem
                                activeVideoResumePosMs = posMs
                                activeVideoResumeSpeed = speed
                                popBackStack()
                                navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                            }
                        )
                    }

                    GmyRoute.SAFE_VAULT -> {
                        SafeVaultScreen(
                            onBack = { popBackStack() },
                            onOpenFile = { file ->
                                activeViewingFile = file
                                navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                            },
                            onOpenFolderInTree = { targetDir ->
                                activeTreeRootDir = targetDir
                                activeArchiveTarget = null
                                activeArchiveInternalDir = ""
                                archiveOpenedDirectly = false
                                navigateTo(GmyRoute.FILE_TREE_EXPLORER)
                            },
                            onVaultStorageChanged = {
                                mediaRefreshTick++
                            }
                        )
                    }
                }
            }
            }

            // 独立底部播放栏槽位：与上方主页内容（「空间清理」卡片）及各界面彻底分离，互不遮挡干扰
            if (currentRoute != GmyRoute.UNIVERSAL_VIEWER && currentRoute != GmyRoute.MUSIC_PLAYER) {
                GmyFloatingMiniMusicBar(
                    onOpenFullPlayer = { song, queue ->
                        activeMusicSong = song
                        activeMusicPlaylist = queue
                        navigateTo(GmyRoute.MUSIC_PLAYER)
                    },
                    onDismissedFeedback = {},
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 全局挂载：极简可拖拽音频悬浮窗（由底栏长按「变为悬浮窗」切入，保留播放/暂停与点击还原）
        if (currentRoute != GmyRoute.UNIVERSAL_VIEWER && currentRoute != GmyRoute.MUSIC_PLAYER) {
            GmyFloatingMusicWindowBubble(
                onOpenFullPlayer = { song, queue ->
                    activeMusicSong = song
                    activeMusicPlaylist = queue
                    navigateTo(GmyRoute.MUSIC_PLAYER)
                }
            )
        }

        // 全局挂载：支持全格式文档（PDF / Word / Excel / PPT / TXT / MD / 代码）的应用内可无级缩放、可翻页悬浮小窗与右侧边缘格式浮标
        if (currentRoute != GmyRoute.UNIVERSAL_VIEWER) {
            GmyMinimizedTextEditorEdgeBubble(
                onRestoreSession = { restoredFile ->
                    activeViewingFile = restoredFile
                    navigateTo(GmyRoute.UNIVERSAL_VIEWER)
                }
            )
        }

        // 全局挂载跨设备传输服务自动常驻 + 静默接收刷新 + 手动确认弹窗（停留在任意页面都能随时接收电脑传来的文件）
        val globalLsEngine = remember { localSendEngineProvider() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(180L)
            globalLsEngine.autoStartIfAllowed()
        }
        val lastSilentFile by globalLsEngine.lastSilentReceivedFile.collectAsState()
        LaunchedEffect(lastSilentFile?.id) {
            if (lastSilentFile != null) {
                mediaRefreshTick++
            }
        }
        if (currentRoute != GmyRoute.LOCALSEND_RADAR) {
            val globalPendingApproval by globalLsEngine.pendingApprovalRequest.collectAsState()
            val globalSaveDir by globalLsEngine.receiveSaveDir.collectAsState()
            globalPendingApproval?.let { req ->
                com.gmy.exploremanager.feature.localsend.LocalSendIncomingApprovalDialog(
                    req = req,
                    receiveSaveDir = globalSaveDir,
                    onRespond = { accepted, selectedIds, savePath ->
                        globalLsEngine.respondToIncomingApproval(accepted, selectedIds, savePath)
                    }
                )
            }
        }
        }
    }
}

@Composable
private fun AllFilesPermissionGuideCard(onRequestPermission: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = GmyColors.SurfaceElevated
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "需要授予「所有文件访问权限」",
                    color = GmyColors.AmberGold,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "授权后即可全盘扫描存储饼状图、管理文档与压缩包并启用智能文件整理。",
                    color = GmyColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
            ) {
                Text("立即授权", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun BottomTabItem(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (selected) GmyColors.AmberGold else GmyColors.TextSecondary
    Column(
        modifier = Modifier
            .gmyBouncyClick(pressedScale = 0.90f, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(26.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(title, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

private fun checkAllFilesPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}

private fun requestAllFilesAccessPermission(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }
}

private fun buildTimelineGroupsFromReport(report: StorageAnalysisReport?): List<TimelineDayGroup> {
    val files = report?.largestFiles.orEmpty()
    return listOf(
        TimelineDayGroup(
            dateLabel = "今天",
            isToday = true,
            clusters = listOf(
                TimelineSourceCluster(
                    id = "today_docs",
                    sourceAppTitle = "手机存储",
                    mediaTypeLabel = "文档与压缩包",
                    accentColor = GmyColors.EmeraldGreen,
                    isPhotoGrid = false,
                    files = files.take(5)
                )
            )
        )
    )
}

private fun saveCachedStorageReportSnapshot(context: android.content.Context, report: StorageAnalysisReport) {
    runCatching {
        val snapFile = File(context.cacheDir, "gmy_fast_index_snapshot.txt")
        val sb = StringBuilder()
        val nonImages = report.allIndexedFiles.filter { it.category != StorageCategory.IMAGE }
        val images = report.allIndexedFiles.filter { it.category == StorageCategory.IMAGE }.take(9000)
        (nonImages + images).distinctBy { it.path }.forEach { item ->
            sb.append(item.path.replace("|", ""))
                .append('|').append(item.name.replace("|", ""))
                .append('|').append(item.sizeBytes)
                .append('|').append(item.lastModified)
                .append('|').append(item.extension)
                .append('|').append(item.category.name)
                .append('\n')
        }
        snapFile.writeText(sb.toString(), Charsets.UTF_8)
    }
}

private fun loadCachedStorageReportSnapshot(
    context: android.content.Context,
    engine: StorageAnalyzerEngine
): StorageAnalysisReport? {
    return runCatching {
        val snapFile = File(context.cacheDir, "gmy_fast_index_snapshot.txt")
        if (!snapFile.exists()) return null
        val items = mutableListOf<FileItem>()
        snapFile.useLines { lines ->
            lines.forEach { line ->
                val parts = line.split('|')
                if (parts.size >= 6) {
                    val cat = runCatching { StorageCategory.valueOf(parts[5]) }.getOrDefault(StorageCategory.OTHER)
                    items.add(
                        FileItem(
                            path = parts[0],
                            name = parts[1],
                            isDirectory = false,
                            sizeBytes = parts[2].toLongOrNull() ?: 0L,
                            lastModified = parts[3].toLongOrNull() ?: 0L,
                            extension = parts[4],
                            category = cat
                        )
                    )
                }
            }
        }
        val catCached = listOf("VIDEO", "APK", "ARCHIVE", "AUDIO", "DOCUMENT", "IMAGE", "CODE")
            .flatMap { engine.loadCachedCategoryFiles(it) }
        val combined = if (catCached.isNotEmpty()) {
            (catCached + items).distinctBy { it.path }
        } else items
        if (combined.isEmpty()) return null
        val base = engine.buildInstantVolumeSnapshot()
        base.copy(
            allIndexedFiles = combined,
            largestFiles = combined.sortedByDescending { it.sizeBytes }.take(50)
        )
    }.getOrNull()
}

package com.gmy.exploremanager.feature.storage

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.feature.explorer.NativeDirFdReader
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

data class InstalledAppStorageInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val isSystemApp: Boolean,
    val apkPath: String,
    val userDataBytes: Long,
    val apkBytes: Long,
    val cacheBytes: Long,
    val externalCacheBytes: Long,
    val totalBytes: Long
)

data class ExternalAppCacheDetail(
    val totalBytes: Long,
    val items: List<CleanerFoundItem>
)

/**
 * 真实「应用清理 / 应用空间详情」双级页面（对标截图 3 & 4，整合 SD Maid SE Analyzer + AppCleaner 内核）：
 * - 第一级：全手机已安装应用存储排行榜（真实图标 + 真实体积 + 双段比例进度条 + 搜索 + 微信/QQ专清快捷入口）
 * - 第二级：点击任意应用进入四维存储拆解页（返回 | 用户数据 | Apk | 缓存 | 外部缓存），并支持直连 SAF/NativeFd 真删外部缓存与跳转 Android/data 目录！
 */
@Composable
fun RealAppCleanerScreen(
    onBack: () -> Unit,
    onOpenFolderInTree: (File) -> Unit = {},
    onOpenFile: (FileItem) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showWechatQqCleaner by remember { mutableStateOf(false) }
    var selectedApp by remember { mutableStateOf<InstalledAppStorageInfo?>(null) }

    var isLoading by remember { mutableStateOf(true) }
    var hasUsagePerm by remember { mutableStateOf(checkUsageStatsGranted(context)) }
    var appsList by remember { mutableStateOf<List<InstalledAppStorageInfo>>(emptyList()) }
    var showSystemApps by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchVisible by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    // 从系统授权页切回前台时自动检测权限并重算真实数据
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowPerm = checkUsageStatsGranted(context)
                if (nowPerm != hasUsagePerm) {
                    hasUsagePerm = nowPerm
                    reloadTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(reloadTick, showSystemApps) {
        isLoading = true
        appsList = withContext(Dispatchers.IO) {
            scanAllInstalledAppStorage(context, includeSystemApps = showSystemApps)
        }
        isLoading = false
    }

    if (showWechatQqCleaner) {
        BackHandler { showWechatQqCleaner = false }
        AppCacheCleanerScreen(
            onBack = { showWechatQqCleaner = false },
            onOpenFile = onOpenFile
        )
        return
    }

    selectedApp?.let { app ->
        BackHandler { selectedApp = null }
        RealAppStorageDetailScreen(
            app = app,
            onBack = { selectedApp = null },
            onOpenFolderInTree = onOpenFolderInTree,
            onCacheCleanedRefresh = { reloadTick++ }
        )
        return
    }

    BackHandler { onBack() }

    val filteredApps = remember(appsList, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) appsList
        else appsList.filter {
            it.appName.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }
    val maxAppBytes = remember(filteredApps) {
        (filteredApps.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
    }
    val totalAppsBytes = remember(filteredApps) {
        filteredApps.sumOf { it.totalBytes }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    text = "应用清理",
                    color = GmyColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${filteredApps.size} 个应用 · 共占 ${Formatter.formatFileSize(context, totalAppsBytes)}",
                    color = GmyColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
            IconButton(onClick = { isSearchVisible = !isSearchVisible }) {
                Icon(Icons.Default.Search, contentDescription = "搜索应用", tint = GmyColors.TextPrimary)
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GmyColors.ElectricBlue.copy(alpha = 0.14f),
                modifier = Modifier
                    .padding(end = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showWechatQqCleaner = true }
            ) {
                Text(
                    text = "微信/QQ专清",
                    color = GmyColors.ElectricBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        if (isSearchVisible) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("输入应用名或包名筛选...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = GmyColors.TextPrimary,
                    unfocusedTextColor = GmyColors.TextPrimary,
                    focusedBorderColor = GmyColors.ElectricBlue,
                    unfocusedBorderColor = GmyColors.DividerSubtle
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // 未授权 UsageStats 时引导授权，授权后立即得出与截图一致的真实 35.7 GB / 24.5 GB 应用统计
        if (!hasUsagePerm) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GmyColors.ElectricBlue.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clickable {
                        val pkgIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(pkgIntent) }
                            .onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                            }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "需授予「使用情况访问权限」以读取真实用户数据与缓存体积",
                        color = GmyColors.ElectricBlue,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "去授权 >",
                        color = GmyColors.ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            // 已授权时提供一键并发扫描并清理全部应用外部缓存的快捷横幅
            var isBatchCleaningCache by remember { mutableStateOf(false) }
            var cacheBatchNotice by remember { mutableStateOf<String?>(null) }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GmyColors.ElectricBlue.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable(enabled = !isBatchCleaningCache) {
                        scope.launch {
                            isBatchCleaningCache = true
                            val found = SdMaidCleanerEngine.scanAllExternalAppCachesBatch(context)
                            if (found.isEmpty()) {
                                cacheBatchNotice = "全机可直清应用外部缓存已非常干净（若需清内部缓存可点下方具体应用前往系统详情）"
                            } else {
                                val summary = SdMaidCleanerEngine.executeCleanSelected(context, found)
                                cacheBatchNotice = "一键应用缓存清理完成：共清理 ${summary.deletedCount} 个缓存目录，释放 ${formatReadableBytes(summary.freedBytes)}"
                                reloadTick++
                            }
                            isBatchCleaningCache = false
                        }
                    }
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isBatchCleaningCache) "正在并发扫描并清理全机应用外部缓存..." else "已授权使用统计 · 点击一键清理全部应用外部缓存",
                            color = GmyColors.ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (isBatchCleaningCache) {
                            CircularProgressIndicator(color = GmyColors.ElectricBlue, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Text("一键清理 >", color = GmyColors.ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    cacheBatchNotice?.let { note ->
                        Spacer(Modifier.height(4.dp))
                        Text(note, color = GmyColors.AmberGold, fontSize = 11.sp)
                    }
                }
            }
        }

        // 筛选行：常用用户应用 / 显示系统应用
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (showSystemApps) "已显示全部（含系统应用）" else "按空间占用从高到低排序",
                color = GmyColors.TextSecondary,
                fontSize = 11.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showSystemApps = !showSystemApps }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (showSystemApps) "隐藏系统应用" else "包含系统应用",
                    color = GmyColors.ElectricBlue,
                    fontSize = 11.sp
                )
            }
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = GmyColors.ElectricBlue)
                    Text("正在统计各应用的用户数据、Apk 与缓存...", color = GmyColors.TextSecondary, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    AppStorageRankRow(
                        app = app,
                        maxBytes = maxAppBytes,
                        onClick = { selectedApp = app }
                    )
                }
                item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
            }
        }
    }
}

/**
 * 1:1 复刻截图 3 的每一行：圆角应用图标 + 左侧应用名 + 右侧容量 + 下方两段式比例进度条
 */
@Composable
private fun AppStorageRankRow(
    app: InstalledAppStorageInfo,
    maxBytes: Long,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var iconBitmap by remember(app.packageName) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(app.packageName) {
        iconBitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName)
                    .toBitmap(width = 96, height = 96)
                    .asImageBitmap()
            }.getOrNull()
        }
    }

    val ratio = (app.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.02f, 1f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(GmyColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap!!,
                    contentDescription = app.appName,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Default.Android, contentDescription = null, tint = GmyColors.TextSecondary, modifier = Modifier.size(26.dp))
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = app.appName,
                    color = GmyColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Text(
                    text = Formatter.formatFileSize(context, app.totalBytes),
                    color = GmyColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal
                )
            }

            // 分段胶囊进度条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(GmyColors.ElectricBlue)
                )
                if (ratio < 0.96f) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(GmyColors.SurfaceCard)
                    )
                }
            }
        }
    }
}

/**
 * 1:1 复刻截图 4 的单应用 4 项拆解详情页：
 * - 顶部返回 (`← 返回`) + 应用标识
 * - 四行核心项：`用户数据`、`Apk`、`缓存`、`外部缓存`（支持实时探测 Android/data 外部缓存与一键直清）
 */
@Composable
private fun RealAppStorageDetailScreen(
    app: InstalledAppStorageInfo,
    onBack: () -> Unit,
    onOpenFolderInTree: (File) -> Unit,
    onCacheCleanedRefresh: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var extDetail by remember(app.packageName) { mutableStateOf<ExternalAppCacheDetail?>(null) }
    var isScanningExt by remember(app.packageName) { mutableStateOf(true) }
    var showExtItemsDialog by remember { mutableStateOf(false) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }
    var iconBitmap by remember(app.packageName) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(app.packageName) {
        isScanningExt = true
        withContext(Dispatchers.IO) {
            iconBitmap = runCatching {
                context.packageManager.getApplicationIcon(app.packageName)
                    .toBitmap(88, 88)
                    .asImageBitmap()
            }.getOrNull()
            extDetail = scanSingleAppExternalCache(context, app.packageName)
        }
        isScanningExt = false
    }

    val displayedExtBytes = extDetail?.totalBytes ?: app.externalCacheBytes

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 顶部返回行（1:1 复刻截图 4 顶行样式 `← 返回`）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                tint = GmyColors.ElectricBlue,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = "返回",
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // 应用信息卡（轻量展示当前正在查看哪个应用）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(GmyColors.SurfaceDark)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GmyColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (iconBitmap != null) {
                    Image(bitmap = iconBitmap!!, contentDescription = app.appName, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Default.Android, null, tint = GmyColors.ElectricBlue)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(app.appName, color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${app.packageName} · v${app.versionName}", color = GmyColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = Formatter.formatFileSize(context, app.totalBytes),
                color = GmyColors.ElectricBlue,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }

        feedbackMsg?.let { msg ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = GmyColors.ElectricBlue.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth().clickable { feedbackMsg = null }
            ) {
                Text(msg, color = GmyColors.ElectricBlue, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        // 4 项核心指标行（1:1 复刻截图 4：用户数据 | Apk | 缓存 | 外部缓存）
        AppDetailMetricRow(
            icon = Icons.Outlined.AccountCircle,
            title = "用户数据",
            sizeText = Formatter.formatFileSize(context, app.userDataBytes),
            onClick = {
                val pkgDataDir = File(Environment.getExternalStorageDirectory(), "Android/data/${app.packageName}")
                onOpenFolderInTree(pkgDataDir)
            }
        )

        AppDetailMetricRow(
            icon = Icons.Default.Android,
            title = "Apk",
            sizeText = Formatter.formatFileSize(context, app.apkBytes),
            onClick = {
                feedbackMsg = "安装包路径: ${app.apkPath.ifBlank { "系统应用" }}"
            }
        )

        AppDetailMetricRow(
            icon = Icons.Default.Autorenew,
            title = "缓存",
            sizeText = Formatter.formatFileSize(context, app.cacheBytes),
            onClick = {
                // 跳转系统应用详情页一键清理内部缓存
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${app.packageName}")
                        }
                    )
                }
            }
        )

        AppDetailMetricRow(
            icon = Icons.Default.SdStorage,
            title = "外部缓存",
            sizeText = if (isScanningExt) "扫描中..." else Formatter.formatFileSize(context, displayedExtBytes),
            onClick = {
                val items = extDetail?.items.orEmpty()
                if (items.isNotEmpty()) {
                    showExtItemsDialog = true
                } else {
                    feedbackMsg = "该应用在 Android/data/cache 与 media 下暂无可读取外部缓存（或需先在文件树授权 Android 目录 SAF）"
                }
            }
        )

        Spacer(modifier = Modifier.weight(1f))

        // 底部实操按钮区
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val pkgDataDir = File(Environment.getExternalStorageDirectory(), "Android/data/${app.packageName}")
                    onOpenFolderInTree(pkgDataDir)
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("浏览数据目录", color = GmyColors.ElectricBlue, fontSize = 13.sp)
            }
            Button(
                enabled = !isScanningExt && (extDetail?.items?.isNotEmpty() == true),
                onClick = {
                    val items = extDetail?.items.orEmpty()
                    if (items.isEmpty()) return@Button
                    scope.launch {
                        val summary = SdMaidCleanerEngine.executeCleanSelected(context, items)
                        extDetail = scanSingleAppExternalCache(context, app.packageName)
                        feedbackMsg = "已真实清理外部缓存 ${summary.deletedCount} 项，释放 ${formatReadableBytes(summary.freedBytes)}"
                        onCacheCleanedRefresh()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("清理外部缓存", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showExtItemsDialog && extDetail != null) {
        val items = extDetail!!.items
        AlertDialog(
            onDismissRequest = { showExtItemsDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("${app.appName} 外部缓存文件 (${items.size}项)", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(GmyColors.SurfaceDark)
                                .padding(10.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.name, color = GmyColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(formatReadableBytes(item.sizeBytes), color = GmyColors.ElectricBlue, fontSize = 12.sp)
                            }
                            Text(item.path, color = GmyColors.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExtItemsDialog = false
                        scope.launch {
                            val summary = SdMaidCleanerEngine.executeCleanSelected(context, items)
                            extDetail = scanSingleAppExternalCache(context, app.packageName)
                            feedbackMsg = "已清理 ${summary.deletedCount} 项外部缓存，释放 ${formatReadableBytes(summary.freedBytes)}"
                            onCacheCleanedRefresh()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue)
                ) {
                    Text("全部删除", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExtItemsDialog = false }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun AppDetailMetricRow(
    icon: ImageVector,
    title: String,
    sizeText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = GmyColors.ElectricBlue,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(18.dp))
        Text(
            text = title,
            color = GmyColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = sizeText,
            color = GmyColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal
        )
    }
}

@Suppress("DEPRECATION")
private fun checkUsageStatsGranted(context: Context): Boolean {
    val appOpsOk = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
    if (appOpsOk) return true

    return runCatching {
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            ?: return@runCatching false
        val pm = context.packageManager
        val probePkg = listOf("com.android.settings", "com.android.systemui", "android").firstOrNull { pkg ->
            runCatching { pm.getApplicationInfo(pkg, 0) }.isSuccess
        } ?: run {
            val pkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getInstalledPackages(0)
            }
            pkgs.firstOrNull { it.packageName != context.packageName }?.packageName
        } ?: return@runCatching false
        ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, probePkg, Process.myUserHandle())
        true
    }.getOrDefault(false)
}

@Suppress("DEPRECATION")
private suspend fun scanAllInstalledAppStorage(
    context: Context,
    includeSystemApps: Boolean
): List<InstalledAppStorageInfo> = coroutineScope {
    val pm = context.packageManager
    val pkgs = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            pm.getInstalledPackages(0)
        }
    }.getOrDefault(emptyList())

    val usageGranted = checkUsageStatsGranted(context)
    val statsMgr = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
    val userHandle = Process.myUserHandle()
    val sem = Semaphore(10)

    pkgs.map { pkgInfo ->
        async(Dispatchers.IO) {
            sem.withPermit {
                val appInfo = pkgInfo.applicationInfo ?: return@withPermit null
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                if (!includeSystemApps && isSys) return@withPermit null

                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                    .getOrDefault(pkgInfo.packageName)
                val apkPath = appInfo.publicSourceDir ?: appInfo.sourceDir.orEmpty()
                val versionName = pkgInfo.versionName ?: "1.0"

                if (usageGranted && statsMgr != null) {
                    val st = runCatching {
                        statsMgr.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkgInfo.packageName, userHandle)
                    }.getOrNull()
                    if (st != null) {
                        val extCache = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            st.externalCacheBytes.coerceAtLeast(0L)
                        } else 0L
                        val appB = st.appBytes.coerceAtLeast(0L)
                        val cacheB = st.cacheBytes.coerceAtLeast(0L)
                        val dataB = (st.dataBytes - cacheB).coerceAtLeast(0L)
                        val totalB = appB + dataB + cacheB
                        if (totalB <= 0L) return@withPermit null
                        return@withPermit InstalledAppStorageInfo(
                            packageName = pkgInfo.packageName,
                            appName = label,
                            versionName = versionName,
                            isSystemApp = isSys,
                            apkPath = apkPath,
                            userDataBytes = dataB,
                            apkBytes = appB,
                            cacheBytes = cacheB,
                            externalCacheBytes = extCache,
                            totalBytes = totalB
                        )
                    }
                }

                // 未授 UsageStats 时读取 APK 本体 + split APKs 大小
                var apkLen = apkPath.takeIf { it.isNotEmpty() }?.let { File(it).length() } ?: 0L
                appInfo.splitPublicSourceDirs?.forEach { sp -> apkLen += File(sp).length() }
                InstalledAppStorageInfo(
                    packageName = pkgInfo.packageName,
                    appName = label,
                    versionName = versionName,
                    isSystemApp = isSys,
                    apkPath = apkPath,
                    userDataBytes = 0L,
                    apkBytes = apkLen,
                    cacheBytes = 0L,
                    externalCacheBytes = 0L,
                    totalBytes = apkLen
                )
            }
        }
    }.awaitAll().filterNotNull().sortedByDescending { it.totalBytes }
}

/**
 * 扫描单个应用的真实外部缓存（Android/data/<pkg>/cache + files/cache + code_cache + Android/media/<pkg>）：
 * 支持直接文件通路 + 已授权 SAF (`primary:\u200bAndroid` + `NativeDirFdReader`) 实时读取！
 */
private fun scanSingleAppExternalCache(context: Context, packageName: String): ExternalAppCacheDetail {
    val rootDir = Environment.getExternalStorageDirectory()
    val found = mutableListOf<CleanerFoundItem>()
    var sumBytes = 0L

    // 1. 先检查直接文件通路（Android/data/<pkg>/cache 与 Android/media/<pkg>/cache）
    val directCandidates = listOf(
        File(rootDir, "Android/data/$packageName/cache"),
        File(rootDir, "Android/data/$packageName/code_cache"),
        File(rootDir, "Android/data/$packageName/files/cache"),
        File(rootDir, "Android/media/$packageName")
    )
    for (dir in directCandidates) {
        val resolved = NioPrivilegeArchiveProvider.resolveAccessibleFile(dir, context)
        if (resolved.exists() && resolved.canRead()) {
            fun walkExt(cur: File, depth: Int) {
                if (depth > 4 || found.size > 150) return
                val list = cur.listFiles() ?: return
                for (c in list) {
                    if (c.isDirectory) walkExt(c, depth + 1)
                    else if (c.length() > 0L) {
                        sumBytes += c.length()
                        found.add(
                            CleanerFoundItem(
                                id = "ext_${c.absolutePath}",
                                moduleId = CleanerModuleId.APP_CLEAN,
                                name = c.name,
                                path = c.absolutePath,
                                sizeBytes = c.length(),
                                reason = "应用外部缓存"
                            )
                        )
                    }
                }
            }
            walkExt(resolved, 0)
        }
    }

    // 2. 若直读为空且已授权 %E2%80%8BAndroid SAF，通过 NativeDirFdReader 读取 Android/data/<pkg>/cache 真实文件大小
    if (found.isEmpty()) {
        val resolver = context.contentResolver
        val mtTreeUri = runCatching {
            resolver.persistedUriPermissions
                .firstOrNull { it.isReadPermission && it.uri.toString().contains("%E2%80%8BAndroid") }
                ?.uri
        }.getOrNull()

        if (mtTreeUri != null) {
            val safSubPaths = listOf(
                "data/$packageName/cache",
                "data/$packageName/code_cache",
                "data/$packageName/files/cache"
            )
            val metaProj = arrayOf(DocumentsContract.Document.COLUMN_SIZE)
            fun scanSafRecursive(subPath: String, depth: Int) {
                if (depth > 3 || found.size > 120) return
                val docId = "primary:\u200bAndroid/$subPath"
                val uri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, docId)
                runCatching {
                    resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        val entries = NativeDirFdReader.listDir(pfd)
                        for (e in entries) {
                            if (found.size > 120) break
                            val childSub = "$subPath/${e.name}"
                            if (e.isDirectory) {
                                scanSafRecursive(childSub, depth + 1)
                            } else {
                                val childUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "primary:\u200bAndroid/$childSub")
                                val sz = runCatching {
                                    resolver.query(childUri, metaProj, null, null, null)?.use { c ->
                                        if (c.moveToFirst()) c.getLong(0).coerceAtLeast(0L) else 0L
                                    } ?: 0L
                                }.getOrDefault(0L)
                                sumBytes += sz
                                found.add(
                                    CleanerFoundItem(
                                        id = "saf_ext_$childSub",
                                        moduleId = CleanerModuleId.APP_CLEAN,
                                        name = e.name,
                                        path = "${rootDir.absolutePath}/Android/$childSub",
                                        sizeBytes = sz,
                                        reason = "Android/data 外部缓存 (SAF)",
                                        safDocUri = childUri
                                    )
                                )
                            }
                        }
                    }
                }
            }
            safSubPaths.forEach { scanSafRecursive(it, 0) }
        }
    }

    return ExternalAppCacheDetail(
        totalBytes = sumBytes,
        items = found.sortedByDescending { it.sizeBytes }
    )
}

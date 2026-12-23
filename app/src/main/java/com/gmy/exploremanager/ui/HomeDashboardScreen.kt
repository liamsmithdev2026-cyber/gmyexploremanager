package com.gmy.exploremanager.ui

import android.os.Environment
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import com.gmy.exploremanager.R
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.DashboardRealtimeCounts
import com.gmy.exploremanager.core.model.StorageAnalysisReport
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.feature.explorer.LanNasAndFtpService
import com.gmy.exploremanager.feature.explorer.RemoteNasMountConfig
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 步骤 05 (Prompt 05) 完整实现：1:1 复刻截图 001436.jpg 的主文件仪表盘 (HomeDashboardScreen)
 *
 * 核心特性：
 * 1. 第一行（搜索区）：左侧 #141416 胶囊搜索框（圆角 22dp），右侧三点更多菜单按钮；
 * 2. 第二区（八宫格分类）：2 行 × 4 列排布 图片、视频、音频、文档、安装包、压缩包、标签、原子隐私系统，
 *    54x54dp 圆角矩阵（圆角 15dp），按下触发 0.88x 物理弹簧缩放，下方实时绑定 StorageAnalysisReport 真实计数并带数字滚动动画；
 * 3. 第三区（快捷访问）：展示 微信、QQ、截屏、应用集 四个高频入口及各自实时文件计数，点击右上角 “全部 >” 可自定义添加常用目录（Download、百度网盘、Telegram 等）；
 * 4. 第四区（存储与服务）：手机存储、跨设备服务（带红色呼吸脉冲圆点，直达 LocalSendScreen）、最近删除（显示回收站实时项数）；
 * 5. 第五区（底部空间清理卡）：左侧显示已用空间与琥珀金弹簧进度条，右侧 “空间清理 >” 直达存储饼状图分析页。
 */
data class CategoryEntry(
    val title: String,
    val rawCount: Int?,
    val fallbackSubtitle: String = "",
    val icon: ImageVector,
    val drawableResId: Int? = null,
    val badgeBg: Color,
    val onClick: () -> Unit
)

data class QuickShortcutFolder(
    val title: String,
    val relativePath: String,
    val tint: Color,
    val icon: ImageVector,
    val categoryOrPathKey: String
)

@Composable
fun HomeDashboardScreen(
    report: StorageAnalysisReport? = null,
    usedGbText: String = "238.63 GB",
    totalGbText: String = "512 GB",
    freeGbText: String = "273.37 GB",
    usedProgress: Float = 0.466f,
    onOpenPieChart: () -> Unit,
    onOpenLocalSend: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenStorageRoot: (File?) -> Unit,
    onOpenQuickAccessAll: () -> Unit = {},
    onOpenQuickAccessEntry: (QuickAccessEntryConfig) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSearch: () -> Unit = {}
) {
    val counts = report?.dashboardCounts ?: DashboardRealtimeCounts()

    var showShortcutDialog by remember { mutableStateOf(false) }
    var showNasMountDialog by remember { mutableStateOf(false) }
    val isFtpRunning by LanNasAndFtpService.isFtpServerRunning.collectAsState()
    val ftpEndpoint by LanNasAndFtpService.ftpServerEndpoint.collectAsState()
    val mountedShares by LanNasAndFtpService.mountedNasShares.collectAsState()
    var showSearchDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var searchKeyword by remember { mutableStateOf("") }

    // 支持用户通过“全部 >”自定义扩展快捷访问目录
    val customShortcuts = remember {
        mutableStateListOf<QuickShortcutFolder>()
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val codeLangVer = CodeLanguageManager.version
    var liveCodeCount by remember { mutableIntStateOf(counts.tagCount) }
    LaunchedEffect(codeLangVer, report) {
        liveCodeCount = withContext(Dispatchers.IO) {
            val enabledExts = CodeLanguageManager.getEnabledExtensions(context)
            val fromReport = report?.allIndexedFiles.orEmpty()
            val fromCache = com.gmy.exploremanager.feature.storage.StorageAnalyzerEngine(context)
                .loadCachedCategoryFiles("CODE")
            val combined = (fromCache + fromReport).distinctBy { it.path }
            val matched = combined.count { it.extension.lowercase() in enabledExts }
            if (matched > 0 || fromCache.isNotEmpty()) matched else counts.tagCount
        }
    }
    var localVaultCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(com.gmy.exploremanager.feature.vault.SafeVaultCryptoEngine.vaultVersion, report) {
        localVaultCount = withContext(Dispatchers.IO) {
            com.gmy.exploremanager.feature.vault.SafeVaultCryptoEngine.countVaultItems()
        }
    }

    val categories = remember(counts, liveCodeCount, localVaultCount) {
        listOf(
            CategoryEntry("图片", counts.imageCount, "", Icons.Default.Image, R.drawable.ic_cat_image, Color(0xFF4A90E2)) { onOpenCategory("IMAGE") },
            CategoryEntry("视频", counts.videoCount, "", Icons.Default.PlayArrow, R.drawable.ic_cat_video, Color(0xFFE85D5D)) { onOpenCategory("VIDEO") },
            CategoryEntry("音频", counts.audioCount, "", Icons.Default.GraphicEq, R.drawable.ic_cat_audio, Color(0xFF2C2C2E)) { onOpenCategory("AUDIO") },
            CategoryEntry("文档", counts.documentCount, "", Icons.Default.Description, R.drawable.ic_cat_document, Color(0xFFF5B400)) { onOpenCategory("DOCUMENT") },
            CategoryEntry("安装包", counts.apkCount, "", Icons.Default.Android, R.drawable.ic_cat_apk, Color(0xFF34C759)) { onOpenCategory("APK") },
            CategoryEntry("压缩包", counts.archiveCount, "", Icons.Default.FolderZip, R.drawable.ic_cat_archive, Color(0xFFEAB308)) { onOpenCategory("ARCHIVE") },
            CategoryEntry("代码", liveCodeCount, "", Icons.Default.Code, null, Color(0xFF2563EB)) { onOpenCategory("CODE") },
            CategoryEntry(
                title = "安全库",
                rawCount = maxOf(counts.vaultCount, localVaultCount).takeIf { it > 0 },
                fallbackSubtitle = "加解密",
                icon = Icons.Default.Security,
                drawableResId = R.drawable.ic_cat_privacy,
                badgeBg = Color(0xFF22C55E)
            ) { onOpenCategory("VAULT") }
        )
    }

    // 异步加载快捷访问入口 + 应用图标，确保首页首帧 0 磁盘/PM 阻塞
    var pinnedQuickEntries by remember {
        mutableStateOf(
            (QuickAccessRepository.peekEntriesFast() ?: QuickAccessRepository.defaultEntries())
                .filter { it.isPinnedToHome }
        )
    }
    LaunchedEffect(report) {
        pinnedQuickEntries = withContext(Dispatchers.IO) {
            QuickAccessRepository.loadEntries(context).filter { it.isPinnedToHome }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // 1. 第一行（搜索区）：左侧 #141416 胶囊搜索框（圆角 22dp），右侧三点更多菜单按钮
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { onOpenSearch() },
                    shape = RoundedCornerShape(22.dp),
                    color = GmyColors.SurfaceDark
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = GmyColors.TextSecondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("搜索", color = GmyColors.TextSecondary, fontSize = 15.sp)
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.MoreVert, contentDescription = "设置", tint = GmyColors.TextPrimary)
                }
            }
        }

        // 2. 第二区（八宫格分类）：2 行 × 4 列排布，54x54dp 圆角矩阵（圆角 15dp），0.88x 物理弹簧缩放 + 数字滚动动画
        item {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                categories.chunked(4).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        rowItems.forEach { entry ->
                            BouncyCategoryTile(entry = entry)
                        }
                    }
                }
            }
        }

        // 3. 第三区（快捷访问）：展示 微信、QQ、截屏、应用集 四个高频入口及实时文件计数，点击 全部 > 可自定义添加常用目录
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("快捷访问", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text(
                        text = "全部 >",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenQuickAccessAll() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    pinnedQuickEntries.chunked(4).forEach { rowEntries ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            rowEntries.forEach { entry ->
                                val indexed = report?.allIndexedFiles.orEmpty()
                                var itemCount by remember(entry.id, counts, indexed.size) {
                                    mutableIntStateOf(
                                        QuickAccessRepository.resolveCount(
                                            entry = entry,
                                            counts = counts,
                                            allIndexedFiles = indexed,
                                            allowDiskWalk = false
                                        )
                                    )
                                }
                                var appIconBmp by remember(entry.packageName) {
                                    mutableStateOf(QuickAccessRepository.peekAppIconBitmap(entry.packageName))
                                }
                                LaunchedEffect(entry.id, entry.packageName, indexed.size) {
                                    if (appIconBmp == null && entry.packageName.isNotBlank()) {
                                        appIconBmp = withContext(Dispatchers.IO) {
                                            QuickAccessRepository.loadAppIconBitmap(context, entry.packageName)
                                        }
                                    }
                                    if (indexed.isEmpty() && itemCount == 0) {
                                        itemCount = withContext(Dispatchers.IO) {
                                            QuickAccessRepository.resolveCount(
                                                entry = entry,
                                                counts = counts,
                                                allIndexedFiles = indexed,
                                                allowDiskWalk = true
                                            )
                                        }
                                    }
                                }
                                QuickAccessItem(
                                    title = entry.title,
                                    rawCount = itemCount,
                                    tint = Color(entry.tintHex),
                                    icon = QuickAccessRepository.iconForKey(entry.iconKey),
                                    appIconBitmap = appIconBmp
                                ) {
                                    onOpenQuickAccessEntry(entry)
                                }
                            }
                        }
                    }
                }

                // 若用户通过“全部 >”添加了自定义常用目录（如 Download、百度网盘、Telegram），展示扩展快捷行
                if (customShortcuts.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        customShortcuts.forEach { folder ->
                            val targetDir = File(Environment.getExternalStorageDirectory(), folder.relativePath)
                            val itemCount by produceState(initialValue = 0, key1 = targetDir.absolutePath) {
                                value = withContext(Dispatchers.IO) { targetDir.list()?.size ?: 0 }
                            }
                            QuickAccessItem(
                                title = folder.title,
                                rawCount = itemCount,
                                tint = folder.tint,
                                icon = folder.icon
                            ) {
                                targetDir.mkdirs()
                                onOpenStorageRoot(targetDir)
                            }
                        }
                    }
                }
            }
        }

        // 4. 第四区（存储与服务）：手机存储、跨设备服务（带红色呼吸脉冲圆点）、最近删除
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("存储与服务", color = GmyColors.TextSecondary, fontSize = 13.sp)
                ServiceRow(
                    icon = Icons.Default.PieChartOutline,
                    title = "手机存储",
                    trailing = "可用 $freeGbText/$totalGbText",
                    onClick = { onOpenStorageRoot(null) }
                )
                ServiceRow(
                    icon = Icons.Default.Devices,
                    title = "跨设备服务",
                    trailing = "",
                    showPulsingDot = false,
                    onClick = onOpenLocalSend
                )
                val animatedRecycleCount by animateIntAsState(
                    targetValue = counts.recycleBinCount,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                    label = "recycle_count_anim"
                )
                ServiceRow(
                    icon = Icons.Default.DeleteOutline,
                    title = "最近删除",
                    trailing = "${animatedRecycleCount}项",
                    onClick = {
                        val trashDir = File(Environment.getExternalStorageDirectory(), ".gmy_trash").apply { mkdirs() }
                        onOpenStorageRoot(trashDir)
                    }
                )
                // 步骤 26 (Prompt 26)：局域网 SMB/WebDAV 电脑共享盘挂载与本机 FTP 服务端（受主页面设置开关控制）
                if (GmyAppSettings.showSmbNasOnHome) {
                    ServiceRow(
                        icon = Icons.Default.Storage,
                        title = "局域网 SMB/NAS 共享盘",
                        trailing = if (mountedShares.isEmpty()) "点击挂载" else "已挂载 ${mountedShares.size} 个",
                        onClick = { showNasMountDialog = true }
                    )
                }
                if (GmyAppSettings.showFtpServiceOnHome) {
                    ServiceRow(
                        icon = Icons.Default.CloudUpload,
                        title = "本机 FTP 服务 (端口 2121)",
                        trailing = if (isFtpRunning) ftpEndpoint else "已关闭",
                        showPulsingDot = isFtpRunning,
                        onClick = { LanNasAndFtpService.toggleFtpServer() }
                    )
                }
            }
        }

        // 5. 第五区（底部空间清理卡）：左侧显示 已用 238.63 GB 与琥珀金进度条，右侧 空间清理 > 直达存储饼图页
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpenPieChart() },
                color = GmyColors.SurfaceDark
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("已用 $usedGbText", color = GmyColors.TextSecondary, fontSize = 13.sp)
                        Spacer(modifier = Modifier.width(12.dp))
                        val animatedProgress by animateFloatAsState(
                            targetValue = usedProgress,
                            animationSpec = GmyMotion.snappySpring(),
                            label = "storage_bar_spring"
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = GmyColors.AmberGold,
                            trackColor = GmyColors.DividerSubtle
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Text("空间清理 >", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // 自定义快捷访问目录管理弹窗（点击“全部 >”触发）
    if (showShortcutDialog) {
        val presetOptions = listOf(
            QuickShortcutFolder("Download", "Download", GmyColors.AmberGold, Icons.Default.Download, "DOWNLOAD"),
            QuickShortcutFolder("百度网盘", "BaiduNetdisk", Color(0xFF3B82F6), Icons.Default.CloudDownload, "BAIDU"),
            QuickShortcutFolder("Telegram", "Download/Telegram", Color(0xFF38BDF8), Icons.Default.Send, "TELEGRAM"),
            QuickShortcutFolder("Documents", "Documents", Color(0xFF22C55E), Icons.Default.FolderSpecial, "DOCUMENTS")
        )
        AlertDialog(
            onDismissRequest = { showShortcutDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("自定义常用快捷访问目录", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("勾选需要在首页「快捷访问」栏展示的高频目录：", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    presetOptions.forEach { preset ->
                        val added = customShortcuts.any { it.relativePath == preset.relativePath }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GmyColors.SurfaceDark)
                                .clickable {
                                    if (added) {
                                        customShortcuts.removeAll { it.relativePath == preset.relativePath }
                                    } else {
                                        customShortcuts.add(preset)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(preset.title, color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text("/storage/emulated/0/${preset.relativePath}", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                            Checkbox(
                                checked = added,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showShortcutDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("完成", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 全局快速搜索弹窗
    if (showSearchDialog) {
        val matchedFiles = remember(searchKeyword, report) {
            if (searchKeyword.isBlank()) emptyList()
            else report?.allIndexedFiles.orEmpty().filter {
                it.name.contains(searchKeyword, ignoreCase = true)
            }.take(20)
        }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("全盘秒级搜索", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = searchKeyword,
                        onValueChange = { searchKeyword = it },
                        placeholder = { Text("输入文件名、后缀（如 .pdf / .apk）", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (searchKeyword.isNotBlank()) {
                        Text("找到 ${matchedFiles.size} 个匹配项", color = GmyColors.AmberGold, fontSize = 12.sp)
                        matchedFiles.take(6).forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        showSearchDialog = false
                                        onOpenStorageRoot(File(item.path).parentFile)
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = item.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(formatReadableBytes(item.sizeBytes), color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) {
                    Text("关闭", color = GmyColors.AmberGold)
                }
            }
        )
    }

    // 步骤 26 (Prompt 26)：挂载局域网 SMB / WebDAV 电脑共享盘与本机 FTP 控制弹窗
    if (showNasMountDialog) {
        var proto by remember { mutableStateOf("SMB") }
        var hostInput by remember { mutableStateOf("192.168.1.100") }
        var shareInput by remember { mutableStateOf("SharedFolder") }
        var userInput by remember { mutableStateOf("Administrator") }
        var passInput by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showNasMountDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("挂载局域网 SMB / WebDAV 共享盘", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = proto == "SMB", onClick = { proto = "SMB" }, label = { Text("Windows SMB (445)") })
                        FilterChip(selected = proto == "WEBDAV", onClick = { proto = "WEBDAV" }, label = { Text("WebDAV / NAS") })
                    }
                    OutlinedTextField(value = hostInput, onValueChange = { hostInput = it }, label = { Text("服务器 IP 或 WebDAV 地址") }, singleLine = true)
                    OutlinedTextField(value = shareInput, onValueChange = { shareInput = it }, label = { Text("共享文件夹名称") }, singleLine = true)
                    OutlinedTextField(value = userInput, onValueChange = { userInput = it }, label = { Text("用户名") }, singleLine = true)
                    OutlinedTextField(value = passInput, onValueChange = { passInput = it }, label = { Text("密码（可选）") }, singleLine = true)
                    if (mountedShares.isNotEmpty()) {
                        Text("已挂载共享盘 (${mountedShares.size})：", color = GmyColors.AmberGold, fontSize = 12.sp)
                        mountedShares.forEach { m ->
                            Text("• [${m.protocol}] //${m.hostOrUrl}/${m.shareOrPath}", color = GmyColors.TextPrimary, fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        LanNasAndFtpService.addNasMount(
                            RemoteNasMountConfig(
                                id = "${proto}_${hostInput}_${shareInput}",
                                title = "$proto: $shareInput",
                                protocol = proto,
                                hostOrUrl = hostInput,
                                shareOrPath = shareInput,
                                username = userInput,
                                password = passInput
                            )
                        )
                        showNasMountDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("立即挂载", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNasMountDialog = false }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}


@Composable
private fun BouncyCategoryTile(entry: CategoryEntry) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = GmyMotion.bouncySpring(),
        label = "tile_press_scale"
    )
    // 首页图标尺寸独立缩放（默认 36dp 对应 54dp 方块，不与文件夹/列表图标混用）
    val iconScaleFactor = (GmyAppSettings.homeIconSizeDp / GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP)
        .coerceIn(0.67f, 1.30f)
    val tileBoxDp = (54f * iconScaleFactor).dp
    val cornerDp = (15f * iconScaleFactor).dp
    val vectorIconDp = (28f * iconScaleFactor).dp

    Column(
        modifier = Modifier
            .width((76f * iconScaleFactor.coerceAtLeast(1f)).dp)
            .scale(scale)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                        entry.onClick()
                    }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(tileBoxDp)
                .clip(RoundedCornerShape(cornerDp))
                .background(if (entry.drawableResId != null) Color.Transparent else entry.badgeBg),
            contentAlignment = Alignment.Center
        ) {
            if (entry.drawableResId != null) {
                Icon(painter = painterResource(id = entry.drawableResId), contentDescription = entry.title, tint = Color.Unspecified, modifier = Modifier.fillMaxSize())
            } else {
                Icon(entry.icon, contentDescription = entry.title, tint = Color.White, modifier = Modifier.size(vectorIconDp))
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = entry.title,
            color = GmyColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = 16.sp
        )
        val subText = if (entry.rawCount != null) "${entry.rawCount}项" else entry.fallbackSubtitle
        if (subText.isNotEmpty()) {
            Text(
                text = subText,
                color = GmyColors.TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun QuickAccessItem(
    title: String,
    rawCount: Int,
    tint: Color,
    icon: ImageVector,
    appIconBitmap: ImageBitmap? = null,
    onClick: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = GmyMotion.bouncySpring(),
        label = "quick_access_scale"
    )
    val iconScaleFactor = (GmyAppSettings.homeIconSizeDp / GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP)
        .coerceIn(0.67f, 1.32f)
    val bmpSizeDp = (32f * iconScaleFactor).dp
    val vecSizeDp = (30f * iconScaleFactor).dp

    Column(
        modifier = Modifier
            .scale(scale)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                        onClick()
                    }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (appIconBitmap != null) {
            Image(
                bitmap = appIconBitmap,
                contentDescription = title,
                modifier = Modifier
                    .size(bmpSizeDp)
                    .clip(RoundedCornerShape((8f * iconScaleFactor).dp))
            )
        } else {
            Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(vecSizeDp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(title, color = GmyColors.TextPrimary, fontSize = 13.sp)
        Text("${rawCount}项", color = GmyColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun ServiceRow(
    icon: ImageVector,
    title: String,
    trailing: String,
    showPulsingDot: Boolean = false,
    onClick: () -> Unit
) {
    val iconScaleFactor = (GmyAppSettings.homeIconSizeDp / GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP)
        .coerceIn(0.75f, 1.28f)
    val leadingIconDp = (24f * iconScaleFactor).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 13.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = title, tint = GmyColors.TextPrimary, modifier = Modifier.size(leadingIconDp))
            Text(title, color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (showPulsingDot) {
                val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                val dotAlpha by infiniteTransition.animateFloat(
                    initialValue = 0.35f,
                    targetValue = 1.0f,
                    animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                    label = "dot_alpha"
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF3B30).copy(alpha = dotAlpha))
                )
            }
        }
        Text(if (trailing.isEmpty()) ">" else "$trailing  >", color = GmyColors.TextSecondary, fontSize = 13.sp)
    }
}

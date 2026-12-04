package com.gmy.exploremanager.feature.storage

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.core.model.CategoryStat
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.OrganizePreviewPlan
import com.gmy.exploremanager.core.model.StorageAnalysisReport
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.organizer.DuplicateCleanerScreen
import com.gmy.exploremanager.feature.organizer.SmartFileOrganizer
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private enum class SubCleanerPage {
    NONE,
    SETTINGS,
    APP_CLEANER,
    BIG_FILES_CLEANER,
    DUPLICATE_CLEANER,
    FILE_TREEMAP,
    RULE_MANAGER,
    RULE_FACTORY,
    RULE_WORKSHOP,
    EXCLUSIONS
}

private enum class ModuleRunState {
    IDLE,
    SCANNING,
    DONE
}

private data class ZoomPieSlice(
    val id: String,
    val label: String,
    val subLabel: String,
    val sizeBytes: Long,
    val ratio: Float,
    val color: Color,
    val sourceItem: FileItem? = null
)

/**
 * 整合开源项目 SD Maid SE 规则内核的「清浊风」高速空间清理中心：
 * 1. 顶部极简栏：左上角 `←` 返回键 | 标题「空间清理」+ 实时扫描计数 | 右上角 `⋮` 打开整页设置；
 * 2. 扫描中实时跳动「X 个文件 · Y 个文件夹」，每张功能卡片具备独立的顶边流光描边动画 + 右下角彩色旋转加载弧；
 * 3. 最上方保留可交互环形存储饼状图，右侧详细分色图例独立区分「应用与数据」「应用缓存」「系统占用」「安装包 APK」「压缩包」「其他文件」，并支持授权后 ON_RESUME 自动实时刷新；
 * 4. 右上角「⋮」进入整页设置（空文件夹清理、碎片文件清理含 `.tmpt`、应用缓存授权一键清理、大文件清理 + 统一 `DocumentFormatBadge` 清晰图标、主页功能模块自由定制）；
 * 5. 底部正中央大启动按钮（▶）：并发启动所有已启用的清理模块，各模块按实际完成顺序独立停转并亮出数字/体积！
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoragePieChartScreen(
    report: StorageAnalysisReport?,
    isScanning: Boolean,
    organizer: SmartFileOrganizer = remember { SmartFileOrganizer() },
    onBack: () -> Unit = {},
    onStartScan: () -> Unit,
    onRunSmartOrganize: () -> Unit = {},
    onCleanEmptyFolders: () -> Unit = {},
    onRunFstrim: () -> Unit = {},
    onOpenFolderInTree: (File) -> Unit = {},
    onOpenFile: (FileItem) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val analyzerProbe = remember(context) { StorageAnalyzerEngine(context) }

    var activeSubPage by remember { mutableStateOf(SubCleanerPage.NONE) }
    var selectedCategory by remember { mutableStateOf<StorageCategory?>(null) }
    var drilldownCategory by remember { mutableStateOf<StorageCategory?>(null) }
    var dragOutAppsInSystemZoom by remember { mutableStateOf(true) }
    var checkedLargeFilePaths by remember { mutableStateOf(setOf<String>()) }
    var deletedFilePaths by remember { mutableStateOf(setOf<String>()) }

    // 实时监控「使用情况访问权限」，从系统设置页授权返回后立刻自动重算饼图与应用细分数据
    var hasUsageAccessPerm by remember { mutableStateOf(analyzerProbe.hasUsageStatsPermission()) }
    var hasSafAndroidPerm by remember { mutableStateOf(SdMaidCleanerEngine.hasAndroidDataSafGrant(context)) }

    // 用户可在整页「⋮ 设置」中添加/管理展示在首页的功能模块
    var enabledModules by remember { mutableStateOf(CleanerModuleId.loadEnabledModules(context)) }
    var minAgeHours by remember { mutableIntStateOf(CleanerModuleId.loadMinAgeHours(context)) }

    // 实时流式并发清理状态（每张卡片独立转圈与单独亮出数字！）
    var isCleanerRunning by remember { mutableStateOf(false) }
    val moduleRunStates = remember { mutableStateMapOf<CleanerModuleId, ModuleRunState>() }
    val moduleScanResults = remember { mutableStateMapOf<CleanerModuleId, CleanerModuleScanResult>() }
    var scannedFileCounter by remember { mutableIntStateOf(0) }
    var scannedDirCounter by remember { mutableIntStateOf(0) }

    var unifiedScanResult by remember { mutableStateOf<UnifiedCleanScanResult?>(null) }
    var showCleanResultSheet by remember { mutableStateOf(false) }
    var selectedCleanItemIds by remember { mutableStateOf(setOf<String>()) }
    var expandedResultModules by remember { mutableStateOf(setOf<CleanerModuleId>()) }
    var focusedSingleModule by remember { mutableStateOf<CleanerModuleId?>(null) }

    var organizePreviewPlan by remember { mutableStateOf<OrganizePreviewPlan?>(null) }
    var showOrganizeDialog by remember { mutableStateOf(false) }
    var hasUndoAvailable by remember { mutableStateOf(organizer.hasUndoLogAvailable(context)) }
    var actionFeedbackBanner by remember { mutableStateOf<String?>(null) }

    fun openUsageAccessSettingsPage() {
        val pkgIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        runCatching { context.startActivity(pkgIntent) }
            .onFailure {
                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            }
    }

    // 监听从系统授权页面返回前台：只要检测到使用情况权限变化，或者报告中仍带未授权占位提示，立刻重扫饼图！
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowUsage = analyzerProbe.hasUsageStatsPermission()
                val nowSaf = SdMaidCleanerEngine.hasAndroidDataSafGrant(context)
                val usageFlipped = nowUsage != hasUsageAccessPerm
                hasUsageAccessPerm = nowUsage
                hasSafAndroidPerm = nowSaf
                val reportStillHasUnauthHint = report?.categoryTopFiles
                    ?.get(StorageCategory.SYSTEM)
                    ?.any { it.path == "action://grant_usage_stats" } == true
                if (usageFlipped || (nowUsage && reportStillHasUnauthHint)) {
                    onStartScan()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 若首次进入或旧缓存仍合并 APK/压缩包、或无 APPS/SYSTEM 细分项、或权限已授予但报告仍是旧数据，自动刷新一次饼图
    LaunchedEffect(report?.categoryStats?.size, hasUsageAccessPerm) {
        val stats = report?.categoryStats.orEmpty()
        val hasAppOrSystem = stats.any {
            it.category == StorageCategory.APPS || it.category == StorageCategory.SYSTEM
        }
        val hasSplitArchive = stats.any {
            it.category == StorageCategory.APK || it.category == StorageCategory.ARCHIVE
        }
        val reportStillHasUnauthHint = report?.categoryTopFiles
            ?.get(StorageCategory.SYSTEM)
            ?.any { it.path == "action://grant_usage_stats" } == true
        val needsFullDiskWalk = report?.folderRankings.isNullOrEmpty()
        if (!isScanning && (report == null || !hasAppOrSystem || !hasSplitArchive || needsFullDiskWalk || (hasUsageAccessPerm && reportStillHasUnauthHint))) {
            onStartScan()
        }
    }

    fun launchConcurrentClean(
        modulesToScan: Set<CleanerModuleId>,
        singleFocus: CleanerModuleId? = null,
        openSheetOnDone: Boolean = false
    ) {
        if (isCleanerRunning) return
        scope.launch {
            isCleanerRunning = true
            focusedSingleModule = singleFocus
            scannedFileCounter = 0
            scannedDirCounter = 0
            if (singleFocus == null) {
                moduleScanResults.clear()
            }
            modulesToScan.forEach { id ->
                moduleRunStates[id] = ModuleRunState.SCANNING
            }

            val atomicFiles = AtomicInteger(0)
            val atomicDirs = AtomicInteger(0)

            val result = SdMaidCleanerEngine.runUnifiedConcurrentScan(
                context = context,
                enabledModules = modulesToScan,
                minAgeHours = minAgeHours,
                onScanProgressDelta = { df, dd ->
                    val nf = atomicFiles.addAndGet(df)
                    val nd = atomicDirs.addAndGet(dd)
                    if ((nf + nd) % 17 == 0 || nf < 15) {
                        scope.launch(Dispatchers.Main.immediate) {
                            scannedFileCounter = nf
                            scannedDirCounter = nd
                        }
                    }
                },
                onModuleCompleted = { modRes ->
                    scope.launch(Dispatchers.Main.immediate) {
                        moduleScanResults[modRes.moduleId] = modRes
                        moduleRunStates[modRes.moduleId] = ModuleRunState.DONE
                    }
                }
            )

            scannedFileCounter = atomicFiles.get()
            scannedDirCounter = atomicDirs.get()
            modulesToScan.forEach { id ->
                if (moduleRunStates[id] != ModuleRunState.DONE) {
                    moduleRunStates[id] = ModuleRunState.DONE
                }
            }
            unifiedScanResult = result
            selectedCleanItemIds = result.resultsByModule.values
                .flatMap { it.items }
                .filter { it.checkedByDefault }
                .map { it.id }
                .toSet()
            expandedResultModules = if (singleFocus != null) {
                setOf(singleFocus)
            } else {
                result.resultsByModule.filter { it.value.items.isNotEmpty() }.keys.take(2).toSet()
            }
            isCleanerRunning = false
            if (openSheetOnDone) {
                showCleanResultSheet = true
            }
        }
    }

    // ── 子页面路由（全屏整页，非底部弹窗） ──
    when (activeSubPage) {
        SubCleanerPage.SETTINGS -> {
            QingzhuCleanerSettingsScreen(
                hasUsageAccessPerm = hasUsageAccessPerm,
                hasSafAndroidPerm = hasSafAndroidPerm,
                enabledModules = enabledModules,
                minAgeHours = minAgeHours,
                onBack = { activeSubPage = SubCleanerPage.NONE },
                onRequestUsagePerm = { openUsageAccessSettingsPage() },
                onOpenAppCacheCleaner = { activeSubPage = SubCleanerPage.APP_CLEANER },
                onOpenBigFilesCleaner = { activeSubPage = SubCleanerPage.BIG_FILES_CLEANER },
                onOpenRuleManager = { activeSubPage = SubCleanerPage.RULE_MANAGER },
                onOpenRuleFactory = { activeSubPage = SubCleanerPage.RULE_FACTORY },
                onOpenRuleWorkshop = { activeSubPage = SubCleanerPage.RULE_WORKSHOP },
                onOpenExclusions = { activeSubPage = SubCleanerPage.EXCLUSIONS },
                onToggleModule = { mod ->
                    val isEnabled = mod in enabledModules
                    val next = if (isEnabled) {
                        if (enabledModules.size > 1) enabledModules - mod else enabledModules
                    } else {
                        CleanerModuleId.entries.filter { it == mod || it in enabledModules }
                    }
                    enabledModules = next
                    CleanerModuleId.saveEnabledModules(context, next)
                },
                onResetDefaultModules = {
                    enabledModules = CleanerModuleId.resetDefaultModules(context)
                },
                onChangeMinAgeHours = { hrs ->
                    minAgeHours = hrs
                    CleanerModuleId.saveMinAgeHours(context, hrs)
                }
            )
            return
        }
        SubCleanerPage.RULE_MANAGER -> {
            CleanerRuleManagerScreen(onBack = { activeSubPage = SubCleanerPage.SETTINGS })
            return
        }
        SubCleanerPage.RULE_FACTORY -> {
            CleanerRuleFactoryScreen(onBack = { activeSubPage = SubCleanerPage.SETTINGS })
            return
        }
        SubCleanerPage.RULE_WORKSHOP -> {
            CleanerRuleWorkshopScreen(onBack = { activeSubPage = SubCleanerPage.SETTINGS })
            return
        }
        SubCleanerPage.EXCLUSIONS -> {
            CleanerExclusionsScreen(onBack = { activeSubPage = SubCleanerPage.SETTINGS })
            return
        }
        SubCleanerPage.APP_CLEANER -> {
            RealAppCleanerScreen(
                onBack = { activeSubPage = SubCleanerPage.NONE },
                onOpenFolderInTree = onOpenFolderInTree,
                onOpenFile = onOpenFile
            )
            return
        }
        SubCleanerPage.BIG_FILES_CLEANER -> {
            BigFilesCleanerScreen(
                onBack = { activeSubPage = SubCleanerPage.NONE },
                onOpenFile = onOpenFile,
                onFilesDeleted = { onStartScan() }
            )
            return
        }
        SubCleanerPage.DUPLICATE_CLEANER -> {
            DuplicateCleanerScreen(
                organizer = organizer,
                onBack = { activeSubPage = SubCleanerPage.NONE },
                onOpenFile = onOpenFile
            )
            return
        }
        SubCleanerPage.FILE_TREEMAP -> {
            FileTreemapScreen(
                onBack = { activeSubPage = SubCleanerPage.NONE },
                onOpenFolderInTree = onOpenFolderInTree,
                onOpenFile = onOpenFile,
                onStorageChanged = { onStartScan() }
            )
            return
        }
        SubCleanerPage.NONE -> Unit
    }

    // 仅在清浊扫描进行时启用无限循环时钟，且通过 lambda 延后到 Canvas 绘制阶段读取，避免空闲或滚动时整页 60~120fps 重组卡顿
    val borderOrbitProvider: () -> Float
    val spinnerAngleProvider: () -> Float
    if (isCleanerRunning) {
        val infiniteTransition = rememberInfiniteTransition(label = "qingzhu_scan_anim")
        val borderOrbitState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "border_orbit"
        )
        val spinnerState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 820, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "corner_spinner"
        )
        borderOrbitProvider = { borderOrbitState.value }
        spinnerAngleProvider = { spinnerState.value }
    } else {
        borderOrbitProvider = { 0f }
        spinnerAngleProvider = { 0f }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── 1. 顶部栏：左上返回 ← | 标题「空间清理」+ 实时扫描计数 | 右上三点 ⋮ 打开整页设置 ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = GmyColors.TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        text = "空间清理",
                        color = GmyColors.TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val subStatus = when {
                        isCleanerRunning -> "$scannedFileCounter 个文件 · $scannedDirCounter 个文件夹"
                        unifiedScanResult != null -> "$scannedFileCounter 个文件 · $scannedDirCounter 个文件夹 · 发现 ${unifiedScanResult!!.totalItemCount} 项"
                        report != null -> "可用 ${Formatter.formatFileSize(context, report.freeStorageBytes)} · 点击底部按钮并发扫描"
                        else -> "SD Maid SE 多引擎并发内核"
                    }
                    Text(
                        text = subStatus,
                        color = if (isCleanerRunning) GmyColors.ElectricBlue else GmyColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = { activeSubPage = SubCleanerPage.SETTINGS }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "清理设置与功能扩展",
                        tint = GmyColors.TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // ── 2. 可上下滚动主体：最上方饼状图卡 + 中间清浊流光动画双列卡片网格 ──
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 118.dp)
            ) {
                actionFeedbackBanner?.let { msg ->
                    item {
                        Surface(
                            color = GmyColors.SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, GmyColors.AmberGold.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { actionFeedbackBanner = null }
                        ) {
                            Text(
                                text = msg,
                                color = GmyColors.AmberGold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                // 最上方：保留原交互饼状图 + 右侧详细分色图例
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(animationSpec = GmyMotion.bouncySpring()),
                        shape = RoundedCornerShape(20.dp),
                        color = GmyColors.SurfaceDark,
                        border = BorderStroke(0.6.dp, GmyColors.DividerSubtle)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isScanning) "正在高速解析存储分布..." else "存储空间分布",
                                    color = GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = GmyColors.ElectricBlue.copy(alpha = 0.14f),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { activeSubPage = SubCleanerPage.FILE_TREEMAP }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(Icons.Default.AccountTree, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(13.dp))
                                            Text("树形图", color = GmyColors.ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (report != null) {
                                        Text(
                                            text = "${report.scanDurationMs}ms",
                                            color = GmyColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = onStartScan,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        if (isScanning) {
                                            CircularProgressIndicator(
                                                color = GmyColors.ElectricBlue,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "刷新饼图",
                                                tint = GmyColors.TextSecondary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            if (report != null && report.categoryStats.isNotEmpty()) {
                                val zoomPalette = remember {
                                    listOf(
                                        Color(0xFF38BDF8),
                                        Color(0xFF22C55E),
                                        Color(0xFFF59E0B),
                                        Color(0xFFEC4899),
                                        Color(0xFFA855F7),
                                        Color(0xFF14B8A6),
                                        Color(0xFFF97316),
                                        Color(0xFF6366F1)
                                    )
                                }
                                val activeZoomCat = drilldownCategory
                                if (activeZoomCat == null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        InteractiveStorageDonutChart(
                                            stats = report.categoryStats,
                                            usedText = Formatter.formatFileSize(context, report.usedStorageBytes),
                                            totalText = Formatter.formatFileSize(context, report.totalStorageBytes),
                                            selectedCategory = selectedCategory,
                                            onSelectCategory = { cat ->
                                                if (cat != null && cat == selectedCategory) {
                                                    // 点两下（对已选中扇区再次点击）：直接下钻继续放大成子饼图！
                                                    drilldownCategory = cat
                                                } else {
                                                    selectedCategory = cat
                                                    checkedLargeFilePaths = emptySet()
                                                }
                                            },
                                            onDoubleTapCategory = { cat ->
                                                selectedCategory = cat
                                                drilldownCategory = cat
                                            }
                                        )

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            report.categoryStats.forEach { stat ->
                                                val isSel = selectedCategory == stat.category
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (isSel) GmyColors.TextPrimary.copy(alpha = 0.08f) else Color.Transparent)
                                                        .clickable {
                                                            if (isSel) {
                                                                drilldownCategory = stat.category
                                                            } else {
                                                                selectedCategory = stat.category
                                                                checkedLargeFilePaths = emptySet()
                                                            }
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 2.5.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(9.dp)
                                                            .clip(CircleShape)
                                                            .background(stat.category.composeColor)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = stat.category.displayName,
                                                        color = GmyColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = Formatter.formatShortFileSize(context, stat.sizeBytes),
                                                        color = GmyColors.TextSecondary,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = "提示：单击扇区/图例放大看明细 · 再点一次(点两下)直接下钻重绘子饼图",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                } else {
                                    // ── Level 2：下钻放大模式（直接将系统/应用 260GB 明细画成交互式子饼图！） ──
                                    val catStatBytes = report.categoryStats
                                        .firstOrNull { it.category == activeZoomCat }?.sizeBytes ?: 1L
                                    val appItems = report.categoryTopFiles[StorageCategory.APPS].orEmpty()
                                        .filterNot { it.path in deletedFilePaths }
                                    val rawCatItems = report.categoryTopFiles[activeZoomCat].orEmpty()
                                        .ifEmpty { report.largestFiles.filter { it.category == activeZoomCat } }
                                        .filterNot { it.path in deletedFilePaths }
                                    val zoomSourceItems = if (activeZoomCat == StorageCategory.SYSTEM && dragOutAppsInSystemZoom && appItems.isNotEmpty()) {
                                        (appItems + rawCatItems).distinctBy { it.path }.sortedByDescending { it.sizeBytes }
                                    } else {
                                        rawCatItems
                                    }
                                    val zoomDenominator = if (activeZoomCat == StorageCategory.SYSTEM && dragOutAppsInSystemZoom) {
                                        maxOf(catStatBytes, zoomSourceItems.sumOf { it.sizeBytes }).coerceAtLeast(1L)
                                    } else {
                                        maxOf(catStatBytes, zoomSourceItems.sumOf { it.sizeBytes }).coerceAtLeast(1L)
                                    }
                                    val topSlicesRaw = zoomSourceItems.take(7)
                                    val topSum = topSlicesRaw.sumOf { it.sizeBytes }
                                    val remainBytes = (zoomDenominator - topSum).coerceAtLeast(0L)
                                    val slices = buildList {
                                        topSlicesRaw.forEachIndexed { idx, fi ->
                                            add(
                                                ZoomPieSlice(
                                                    id = fi.path,
                                                    label = fi.name.substringBefore(" ("),
                                                    subLabel = Formatter.formatShortFileSize(context, fi.sizeBytes),
                                                    sizeBytes = fi.sizeBytes,
                                                    ratio = (fi.sizeBytes.toDouble() / zoomDenominator.toDouble()).toFloat().coerceIn(0.01f, 1f),
                                                    color = zoomPalette[idx % zoomPalette.size],
                                                    sourceItem = fi
                                                )
                                            )
                                        }
                                        if (remainBytes > 0L || isEmpty()) {
                                            val rem = if (isEmpty()) zoomDenominator else remainBytes
                                            add(
                                                ZoomPieSlice(
                                                    id = "zoom_other_${activeZoomCat.name}",
                                                    label = if (activeZoomCat == StorageCategory.SYSTEM) "其余应用数据与系统核心" else "其余小项汇总",
                                                    subLabel = Formatter.formatShortFileSize(context, rem),
                                                    sizeBytes = rem,
                                                    ratio = (rem.toDouble() / zoomDenominator.toDouble()).toFloat().coerceIn(0.01f, 1f),
                                                    color = Color(0xFF475569),
                                                    sourceItem = null
                                                )
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = GmyColors.SurfaceElevated,
                                            modifier = Modifier.clickable { drilldownCategory = null }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(14.dp))
                                                Text("返回总览饼图", color = GmyColors.ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        if (activeZoomCat == StorageCategory.SYSTEM && appItems.isNotEmpty()) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (dragOutAppsInSystemZoom) GmyColors.ElectricBlue else GmyColors.SurfaceElevated,
                                                modifier = Modifier.clickable { dragOutAppsInSystemZoom = !dragOutAppsInSystemZoom }
                                            ) {
                                                Text(
                                                    text = if (dragOutAppsInSystemZoom) "已拖出应用对比 ✓" else "拖出全部应用饼图",
                                                    color = if (dragOutAppsInSystemZoom) Color.White else GmyColors.TextPrimary,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ZoomedSubDonutChart(
                                            slices = slices,
                                            centerTitle = if (activeZoomCat == StorageCategory.SYSTEM && dragOutAppsInSystemZoom) "拖出占用分布" else activeZoomCat.displayName,
                                            centerBytesText = Formatter.formatShortFileSize(context, zoomDenominator)
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            slices.forEach { sl ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable(enabled = sl.sourceItem != null) {
                                                            val fi = sl.sourceItem ?: return@clickable
                                                            when {
                                                                fi.path == "action://grant_usage_stats" -> openUsageAccessSettingsPage()
                                                                fi.path.startsWith("app://") -> activeSubPage = SubCleanerPage.APP_CLEANER
                                                                fi.isDirectory -> onOpenFolderInTree(File(fi.path))
                                                                else -> onOpenFile(fi)
                                                            }
                                                        }
                                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(sl.color))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = sl.label,
                                                        color = GmyColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = sl.subLabel,
                                                        color = GmyColors.TextSecondary,
                                                        fontSize = 10.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (!hasUsageAccessPerm) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = GmyColors.ElectricBlue.copy(alpha = 0.12f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { openUsageAccessSettingsPage() }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "授权「使用情况访问权限」后自动将应用数据与缓存从系统占用中独立拆出",
                                                color = GmyColors.ElectricBlue,
                                                fontSize = 10.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "去授权 >",
                                                color = GmyColors.ElectricBlue,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = selectedCategory != null) {
                                    val cat = drilldownCategory ?: selectedCategory
                                    if (cat != null) {
                                        val appFallback = report.categoryTopFiles[StorageCategory.APPS].orEmpty()
                                        val topItems = remember(report, cat, drilldownCategory, dragOutAppsInSystemZoom, deletedFilePaths) {
                                            val raw = report.categoryTopFiles[cat]
                                                ?: report.largestFiles.filter { it.category == cat }
                                            val combined = if (cat == StorageCategory.SYSTEM && dragOutAppsInSystemZoom && appFallback.isNotEmpty()) {
                                                (raw + appFallback).distinctBy { it.path }.sortedByDescending { it.sizeBytes }
                                            } else {
                                                raw
                                            }
                                            combined.filterNot { it.path in deletedFilePaths }.take(40)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            HorizontalDivider(color = GmyColors.DividerSubtle)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${cat.displayName} 明细 (${topItems.size}项)",
                                                    color = cat.composeColor,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    if (drilldownCategory != cat) {
                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = GmyColors.ElectricBlue,
                                                            modifier = Modifier.clickable { drilldownCategory = cat }
                                                        ) {
                                                            Text(
                                                                text = "继续放大饼图",
                                                                color = Color.White,
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                            )
                                                        }
                                                    }
                                                    val checkedFiles = topItems.filter {
                                                        it.path in checkedLargeFilePaths &&
                                                            !it.path.startsWith("app://") &&
                                                            !it.path.startsWith("sys://") &&
                                                            !it.path.startsWith("action://")
                                                    }
                                                    if (checkedFiles.isNotEmpty()) {
                                                        Text(
                                                            text = "删除已选(${checkedFiles.size})",
                                                            color = GmyColors.DangerRed,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.clickable {
                                                                val targets = checkedFiles.map { it.path }
                                                                scope.launch {
                                                                    var freed = 0L
                                                                    var cnt = 0
                                                                    withContext(Dispatchers.IO) {
                                                                        targets.forEach { p ->
                                                                            val f = File(p)
                                                                            val len = f.length()
                                                                            if (f.exists() && f.delete()) {
                                                                                freed += len; cnt++
                                                                            }
                                                                        }
                                                                    }
                                                                    deletedFilePaths = deletedFilePaths + targets
                                                                    checkedLargeFilePaths = emptySet()
                                                                    actionFeedbackBanner = "已删除 $cnt 个文件，释放 ${formatReadableBytes(freed)}"
                                                                    onStartScan()
                                                                }
                                                            }
                                                        )
                                                    }
                                                    Text(
                                                        text = "收起",
                                                        color = GmyColors.TextSecondary,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.clickable {
                                                            selectedCategory = null
                                                            drilldownCategory = null
                                                        }
                                                    )
                                                }
                                            }
                                            if (topItems.isEmpty()) {
                                                Text(
                                                    text = if (cat == StorageCategory.SYSTEM) {
                                                        "Android 系统分区与底层运行空间由系统托管"
                                                    } else {
                                                        "该分类下暂无大于 64KB 的独立大文件"
                                                    },
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = 11.sp
                                                )
                                            } else {
                                                val displayLimit = if (drilldownCategory == cat) 24 else 8
                                                topItems.take(displayLimit).forEach { item ->
                                                    val isPseudoApp = item.path.startsWith("app://")
                                                    val isActionAuth = item.path == "action://grant_usage_stats"
                                                    val isSystemVirtual = item.path.startsWith("sys://")
                                                    val isSelectableFile = !isPseudoApp && !isActionAuth && !isSystemVirtual && !item.isDirectory
                                                    val checked = item.path in checkedLargeFilePaths
                                                    val ext = File(item.path).extension.lowercase(Locale.US)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(GmyColors.SurfaceElevated)
                                                            .clickable {
                                                                when {
                                                                    isActionAuth -> openUsageAccessSettingsPage()
                                                                    isPseudoApp -> activeSubPage = SubCleanerPage.APP_CLEANER
                                                                    isSystemVirtual -> Unit
                                                                    item.isDirectory -> onOpenFolderInTree(File(item.path))
                                                                    else -> onOpenFile(item)
                                                                }
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        when {
                                                            isPseudoApp -> Icon(Icons.Default.Apps, null, tint = StorageCategory.APPS.composeColor, modifier = Modifier.size(28.dp))
                                                            isActionAuth -> Icon(Icons.Default.Key, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(26.dp))
                                                            isSystemVirtual -> Icon(Icons.Default.Memory, null, tint = StorageCategory.SYSTEM.composeColor, modifier = Modifier.size(26.dp))
                                                            item.isDirectory -> Icon(Icons.Default.Folder, null, tint = GmyColors.AmberGold, modifier = Modifier.size(26.dp))
                                                            else -> DocumentFormatBadge(extension = ext, modifier = Modifier.size(30.dp))
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = item.name,
                                                                color = GmyColors.TextPrimary,
                                                                fontSize = 12.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = "${formatReadableBytes(item.sizeBytes)} · ${
                                                                    when {
                                                                        isActionAuth -> "点击去授权以独立拆出每个应用占用"
                                                                        isPseudoApp -> "点击进入应用清理详情"
                                                                        isSystemVirtual -> "系统内部核心分区估算"
                                                                        else -> item.path
                                                                    }
                                                                }",
                                                                color = GmyColors.TextSecondary,
                                                                fontSize = 10.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        if (isSelectableFile) {
                                                            Checkbox(
                                                                checked = checked,
                                                                onCheckedChange = {
                                                                    checkedLargeFilePaths = if (checked) {
                                                                        checkedLargeFilePaths - item.path
                                                                    } else {
                                                                        checkedLargeFilePaths + item.path
                                                                    }
                                                                },
                                                                colors = CheckboxDefaults.colors(
                                                                    checkedColor = cat.composeColor,
                                                                    checkmarkColor = Color.Black
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = GmyColors.ElectricBlue)
                                }
                            }
                        }
                    }
                }

                // 清浊风 2 列圆角卡片功能网格（带 1:1 顶边流光扫描 + 右下角彩色圆弧转圈 + 实时完成翻转为数字）
                val rows = enabledModules.chunked(2)
                items(
                    items = rows,
                    key = { row -> row.joinToString(",") { it.name } }
                ) { rowModules ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowModules.forEach { mod ->
                            val runState = moduleRunStates[mod] ?: ModuleRunState.IDLE
                            val scanModResult = moduleScanResults[mod] ?: unifiedScanResult?.resultsByModule?.get(mod)
                            QingzhuModuleCard(
                                module = mod,
                                runState = runState,
                                scanResult = scanModResult,
                                borderOrbitProvider = borderOrbitProvider,
                                spinnerAngleProvider = spinnerAngleProvider,
                                onClick = {
                                    when (mod) {
                                        CleanerModuleId.APP_CLEAN -> {
                                            activeSubPage = SubCleanerPage.APP_CLEANER
                                        }
                                        CleanerModuleId.BIG_FILES -> {
                                            activeSubPage = SubCleanerPage.BIG_FILES_CLEANER
                                        }
                                        CleanerModuleId.DUPLICATE_CLEAN -> {
                                            activeSubPage = SubCleanerPage.DUPLICATE_CLEANER
                                        }
                                        CleanerModuleId.FILE_TREEMAP -> {
                                            activeSubPage = SubCleanerPage.FILE_TREEMAP
                                        }
                                        CleanerModuleId.FILE_TRANSFER_SORT -> {
                                            scope.launch {
                                                val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                                organizePreviewPlan = organizer.buildDirectoryOrganizePlan(dlDir)
                                                hasUndoAvailable = organizer.hasUndoLogAvailable(context)
                                                showOrganizeDialog = true
                                            }
                                        }
                                        CleanerModuleId.FSTRIM_BOOST -> {
                                            scope.launch {
                                                val res = organizer.runRootFstrim()
                                                actionFeedbackBanner = res.getOrElse { it.message ?: "fstrim 执行失败" }
                                                onRunFstrim()
                                            }
                                        }
                                        else -> {
                                            if (scanModResult != null && !isCleanerRunning) {
                                                focusedSingleModule = mod
                                                expandedResultModules = setOf(mod)
                                                showCleanResultSheet = true
                                            } else {
                                                launchConcurrentClean(setOf(mod), singleFocus = mod, openSheetOnDone = true)
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowModules.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // ── 3. 底部正中央清浊同款大启动按钮：未扫描显示 ▶，扫完后立即变为「小刷子」快速清理！ ──
        val readyToQuickBrush = unifiedScanResult != null && !isCleanerRunning && unifiedScanResult!!.totalItemCount > 0
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (unifiedScanResult != null && !isCleanerRunning) {
                val res = unifiedScanResult!!
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF0E4D69),
                    shadowElevation = 8.dp,
                    modifier = Modifier.clickable {
                        focusedSingleModule = null
                        showCleanResultSheet = true
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.List, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        Text(
                            text = if (res.totalItemCount > 0) {
                                "发现 ${res.totalItemCount} 项 · ${formatReadableBytes(res.totalBytes)} · 查看明细或点刷子快清"
                            } else {
                                "扫描完成 (${res.totalDurationMs}ms) · 当前非常干净"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = when {
                    isCleanerRunning -> Color(0xFF145C7B)
                    readyToQuickBrush -> Color(0xFF0D9488)
                    else -> Color(0xFF0E4D69)
                },
                shadowElevation = 12.dp,
                modifier = Modifier
                    .size(76.dp)
                    .shadow(14.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = !isCleanerRunning) {
                        if (readyToQuickBrush) {
                            val targets = unifiedScanResult!!.resultsByModule.values
                                .flatMap { it.items }
                                .filter { it.id in selectedCleanItemIds || it.checkedByDefault }
                            if (targets.isEmpty()) {
                                focusedSingleModule = null
                                showCleanResultSheet = true
                            } else {
                                scope.launch {
                                    isCleanerRunning = true
                                    val summary = SdMaidCleanerEngine.executeCleanSelected(context, targets)
                                    unifiedScanResult = null
                                    moduleRunStates.clear()
                                    moduleScanResults.clear()
                                    isCleanerRunning = false
                                    actionFeedbackBanner = "快速刷子清理完成：已清理 ${summary.deletedCount} 项，释放 ${formatReadableBytes(summary.freedBytes)}"
                                    onCleanEmptyFolders()
                                    onStartScan()
                                }
                            }
                        } else {
                            val scannable = enabledModules.filter { it.isConcurrentScannable }.toSet()
                            val toRun = if (CleanerModuleId.FILE_TRANSFER_SORT in enabledModules) {
                                scannable + CleanerModuleId.FILE_TRANSFER_SORT
                            } else scannable
                            launchConcurrentClean(toRun, singleFocus = null, openSheetOnDone = false)
                        }
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = when {
                            isCleanerRunning -> 1
                            readyToQuickBrush -> 2
                            else -> 0
                        },
                        transitionSpec = {
                            (fadeIn(tween(200)) + scaleIn(initialScale = 0.72f)) togetherWith fadeOut(tween(150))
                        },
                        label = "fab_play_to_brush"
                    ) { state ->
                        when (state) {
                            1 -> CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            2 -> Icon(
                                imageVector = Icons.Default.CleaningServices,
                                contentDescription = "小刷子快速清理",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                            else -> Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "全部并发启动扫描",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 4. 并发扫描结果与一键彻底清理弹窗 ──
    if (showCleanResultSheet && unifiedScanResult != null) {
        val scanResult = unifiedScanResult!!
        val modulesToShow = if (focusedSingleModule != null) {
            listOfNotNull(scanResult.resultsByModule[focusedSingleModule])
        } else {
            scanResult.resultsByModule.values.toList()
        }
        val allDisplayedItems = modulesToShow.flatMap { it.items }
        val checkedItems = allDisplayedItems.filter { it.id in selectedCleanItemIds }
        val checkedBytes = checkedItems.sumOf { it.sizeBytes }

        ModalBottomSheet(
            onDismissRequest = { showCleanResultSheet = false },
            containerColor = GmyColors.SurfaceElevated
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (focusedSingleModule != null) {
                                "${focusedSingleModule!!.title} 扫描结果"
                            } else {
                                "并发清理扫描完成 (${scanResult.totalDurationMs}ms)"
                            },
                            color = GmyColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "已选中 ${checkedItems.size} / ${allDisplayedItems.size} 项 · 预计释放 ${formatReadableBytes(checkedBytes)}",
                            color = GmyColors.ElectricBlue,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(
                        onClick = {
                            selectedCleanItemIds = if (checkedItems.size == allDisplayedItems.size) {
                                emptySet()
                            } else {
                                allDisplayedItems.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            text = if (checkedItems.size == allDisplayedItems.size && allDisplayedItems.isNotEmpty()) "全不选" else "全选",
                            color = GmyColors.ElectricBlue,
                            fontSize = 12.sp
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(modulesToShow, key = { it.moduleId.name }) { modRes ->
                        val isExpanded = modRes.moduleId in expandedResultModules
                        val modCheckedCnt = modRes.items.count { it.id in selectedCleanItemIds }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GmyColors.SurfaceDark,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedResultModules = if (isExpanded) {
                                                expandedResultModules - modRes.moduleId
                                            } else {
                                                expandedResultModules + modRes.moduleId
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = modRes.moduleId.icon,
                                        contentDescription = null,
                                        tint = modRes.moduleId.accentColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${modRes.moduleId.title} (${modRes.items.size} 项)",
                                            color = GmyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (modRes.items.isEmpty()) "非常干净，暂无需清理项"
                                            else "已选 $modCheckedCnt 项 · 共 ${formatReadableBytes(modRes.totalBytes)}",
                                            color = GmyColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (modRes.items.isNotEmpty()) {
                                        Checkbox(
                                            checked = modCheckedCnt == modRes.items.size,
                                            onCheckedChange = { checked ->
                                                val ids = modRes.items.map { it.id }.toSet()
                                                selectedCleanItemIds = if (checked) {
                                                    selectedCleanItemIds + ids
                                                } else {
                                                    selectedCleanItemIds - ids
                                                }
                                            }
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = GmyColors.TextSecondary
                                    )
                                }

                                AnimatedVisibility(visible = isExpanded && modRes.items.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        HorizontalDivider(color = GmyColors.DividerSubtle)
                                        modRes.items.take(60).forEach { entry ->
                                            val itemChecked = entry.id in selectedCleanItemIds
                                            val ext = File(entry.path).extension.lowercase(Locale.US)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(GmyColors.SurfaceElevated)
                                                    .clickable {
                                                        selectedCleanItemIds = if (itemChecked) {
                                                            selectedCleanItemIds - entry.id
                                                        } else {
                                                            selectedCleanItemIds + entry.id
                                                        }
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (entry.isDirectory) {
                                                    Icon(Icons.Default.Folder, contentDescription = null, tint = modRes.moduleId.accentColor, modifier = Modifier.size(26.dp))
                                                } else {
                                                    DocumentFormatBadge(extension = ext, modifier = Modifier.size(28.dp))
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = entry.name,
                                                        color = GmyColors.TextPrimary,
                                                        fontSize = 12.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${formatReadableBytes(entry.sizeBytes)} · ${entry.reason} · ${entry.path}",
                                                        color = GmyColors.TextSecondary,
                                                        fontSize = 10.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Checkbox(
                                                    checked = itemChecked,
                                                    onCheckedChange = { c ->
                                                        selectedCleanItemIds = if (c) {
                                                            selectedCleanItemIds + entry.id
                                                        } else {
                                                            selectedCleanItemIds - entry.id
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                        if (modRes.items.size > 60) {
                                            Text(
                                                text = "其余 ${modRes.items.size - 60} 项已合并勾选，点击下方按钮一并清理",
                                                color = GmyColors.TextSecondary,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    enabled = checkedItems.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            val summary = SdMaidCleanerEngine.executeCleanSelected(context, checkedItems)
                            showCleanResultSheet = false
                            unifiedScanResult = null
                            moduleRunStates.clear()
                            moduleScanResults.clear()
                            actionFeedbackBanner = "并发清理完成：已彻底移除 ${summary.deletedCount} 项，释放 ${formatReadableBytes(summary.freedBytes)}"
                            onCleanEmptyFolders()
                            onStartScan()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (checkedItems.isEmpty()) "请先选择需要清理的条目"
                        else "立即清理 ${checkedItems.size} 项 (释放 ${formatReadableBytes(checkedBytes)})",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // ── 5. 智能文件转移分类预览弹窗 (SmartFileOrganizer) ──
    if (showOrganizeDialog) {
        val plan = organizePreviewPlan
        val groupedByDest = remember(plan) {
            plan?.actions.orEmpty().groupBy { it.reasonCategory }
        }

        AlertDialog(
            onDismissRequest = { showOrganizeDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = "文件转移分类预览",
                    color = GmyColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "目标目录: ${plan?.targetRootDir ?: "/sdcard/Download"}",
                        color = GmyColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    if (plan == null || plan.actions.isEmpty()) {
                        Text(
                            text = "当前 Download 根目录下没有需要转移分类的文件。",
                            color = GmyColors.AmberGold,
                            fontSize = 13.sp
                        )
                    } else {
                        Text(
                            text = "即将自动分类移动 ${plan.actions.size} 个文件（共 ${formatReadableBytes(plan.totalBytesAffected)}）：",
                            color = GmyColors.TextPrimary,
                            fontSize = 12.sp
                        )
                        groupedByDest.forEach { (folderName, actions) ->
                            val sumBytes = actions.sumOf { it.fileSize }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GmyColors.SurfaceDark)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("→ $folderName", color = GmyColors.AmberGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("${actions.size} 项 (${formatReadableBytes(sumBytes)})", color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    if (hasUndoAvailable) {
                        HorizontalDivider(color = GmyColors.DividerSubtle)
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val restored = organizer.undoLastOrganize(context)
                                    hasUndoAvailable = organizer.hasUndoLogAvailable(context)
                                    showOrganizeDialog = false
                                    actionFeedbackBanner = "逆向撤销成功：已将 $restored 个文件恢复至原路径"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = GmyColors.AmberGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("撤销上次整理", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = plan != null && plan.actions.isNotEmpty(),
                    onClick = {
                        val currentPlan = plan ?: return@Button
                        scope.launch {
                            val moved = organizer.executeOrganizePlan(currentPlan, context)
                            hasUndoAvailable = organizer.hasUndoLogAvailable(context)
                            showOrganizeDialog = false
                            actionFeedbackBanner = "文件转移分类完成：已归档 ${moved.size} 个文件（可随时撤销）"
                            onRunSmartOrganize()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("确认转移", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOrganizeDialog = false }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun QingzhuCleanerSettingsScreen(
    hasUsageAccessPerm: Boolean,
    hasSafAndroidPerm: Boolean,
    enabledModules: List<CleanerModuleId>,
    minAgeHours: Int,
    onBack: () -> Unit,
    onRequestUsagePerm: () -> Unit,
    onOpenAppCacheCleaner: () -> Unit,
    onOpenBigFilesCleaner: () -> Unit,
    onOpenRuleManager: () -> Unit,
    onOpenRuleFactory: () -> Unit,
    onOpenRuleWorkshop: () -> Unit,
    onOpenExclusions: () -> Unit,
    onToggleModule: (CleanerModuleId) -> Unit,
    onResetDefaultModules: () -> Unit,
    onChangeMinAgeHours: (Int) -> Unit
) {
    BackHandler { onBack() }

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
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("空间清理设置", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("主页功能开关 · 规则管理 / 工厂 / 工坊 · 排除项", color = GmyColors.TextSecondary, fontSize = 11.sp)
            }
            TextButton(onClick = onResetDefaultModules) {
                Text("恢复默认", color = GmyColors.ElectricBlue, fontSize = 13.sp)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
        ) {
            // 1. 授权状态区（使用情况权限 + SAF Android/data 权限）
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = GmyColors.SurfaceDark,
                    border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("授权与统计精度", color = GmyColors.ElectricBlue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("使用情况访问权限", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (hasUsageAccessPerm) "已授权 · 已精确区分应用数据、缓存与系统占用"
                                    else "未授权 · 授权后返回自动刷新饼图并独立统计应用占用",
                                    color = if (hasUsageAccessPerm) GmyColors.EmeraldGreen else GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            if (!hasUsageAccessPerm) {
                                Button(
                                    onClick = onRequestUsagePerm,
                                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("去授权", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Icon(Icons.Default.Verified, contentDescription = null, tint = GmyColors.EmeraldGreen)
                            }
                        }

                        HorizontalDivider(color = GmyColors.DividerSubtle)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Android/data 外部缓存通道 (SAF)", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (hasSafAndroidPerm) "已授权 · 支持穿透枚举并清理外部缓存"
                                    else "可在手机存储进入 Android 目录完成授权，以清理各应用外部缓存",
                                    color = if (hasSafAndroidPerm) GmyColors.EmeraldGreen else GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // ── 第一大板块：开关（开启后立即显示在空间清理主页面并参与并发扫描） ──
            item {
                Text(
                    text = "主页显示功能开关（打开即在主页面显示，扫完点刷子一键清理）",
                    color = GmyColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            items(CleanerModuleId.entries) { mod ->
                val isEnabled = mod in enabledModules
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(GmyColors.SurfaceDark)
                        .clickable { onToggleModule(mod) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = mod.icon,
                        contentDescription = mod.title,
                        tint = mod.accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mod.title, color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = when (mod) {
                                CleanerModuleId.REGULAR_CLEAN -> "按规则扫描 .tmp 临时文件、.log 日志及已启用规则工坊/管理规则"
                                CleanerModuleId.EMPTY_DIRS -> "扫描空白无效目录并保护 DCIM/Download/Android 等系统目录"
                                CleanerModuleId.FRAGMENT_CLEAN -> "扫描 .tmpt（应用下载残留碎片）、0 字节空文件与 .bak/.part 碎片"
                                CleanerModuleId.APP_CLEAN -> "查看应用四维存储并一键清理 Android/data 外部缓存"
                                CleanerModuleId.BIG_FILES -> "筛选全盘超大文件（ZIP/PDF 等统一高清图标展示）自主删除"
                                else -> mod.subtitle
                            },
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    if (mod == CleanerModuleId.APP_CLEAN || mod == CleanerModuleId.BIG_FILES) {
                        TextButton(
                            onClick = {
                                if (mod == CleanerModuleId.APP_CLEAN) onOpenAppCacheCleaner() else onOpenBigFilesCleaner()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("打开", color = GmyColors.ElectricBlue, fontSize = 12.sp)
                        }
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { onToggleModule(mod) }
                    )
                }
            }

            // ── 横杠分隔 -> 第二大板块：规则（规则管理 / 规则工厂 / 规则工坊 / 排除项） ──
            item {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = GmyColors.DividerSubtle, thickness = 1.dp)
                Text(
                    text = "规则",
                    color = GmyColors.ElectricBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            item {
                SettingsQuickCleanRow(
                    icon = Icons.Default.RuleFolder,
                    tint = Color(0xFFFB923C),
                    title = "规则管理",
                    subtitle = "按应用包名管理清理规则（支持已分类/未分类切换与 + 自建规则）",
                    actionLabel = "管理 >",
                    onClick = onOpenRuleManager
                )
            }

            item {
                SettingsQuickCleanRow(
                    icon = Icons.Default.PrecisionManufacturing,
                    tint = GmyColors.CyanTeal,
                    title = "规则工厂",
                    subtitle = "统计本地快照与已生成的可用常规清理规则（一键分析文件树生产快照）",
                    actionLabel = "查看 >",
                    onClick = onOpenRuleFactory
                )
            }

            item {
                SettingsQuickCleanRow(
                    icon = Icons.Default.AutoFixHigh,
                    tint = GmyColors.ElectricBlue,
                    title = "规则工坊",
                    subtitle = "启用或上传广告、缩略图、QQ/微信补丁与小程序包等社区精细规则",
                    actionLabel = "进入 >",
                    onClick = onOpenRuleWorkshop
                )
            }

            item {
                SettingsQuickCleanRow(
                    icon = Icons.Default.VerifiedUser,
                    tint = GmyColors.EmeraldGreen,
                    title = "排除项",
                    subtitle = "云端保护项与本地自建排除白名单，扫描与刷子清理时自动跳过",
                    actionLabel = "配置 >",
                    onClick = onOpenExclusions
                )
            }

            // 3. 安全保护期
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GmyColors.SurfaceDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("临时文件保护期", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("避免误删刚刚生成的临时文件", color = GmyColors.TextSecondary, fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "实时", 1 to "1小时", 24 to "24小时").forEach { (hrs, label) ->
                                val active = minAgeHours == hrs
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) GmyColors.ElectricBlue else GmyColors.SurfaceElevated,
                                    modifier = Modifier.clickable { onChangeMinAgeHours(hrs) }
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) Color.White else GmyColors.TextSecondary,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsQuickCleanRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GmyColors.SurfaceDark,
        border = BorderStroke(0.5.dp, GmyColors.DividerSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = tint, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = GmyColors.TextSecondary, fontSize = 11.sp)
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = GmyColors.SurfaceElevated
            ) {
                Text(
                    text = actionLabel,
                    color = GmyColors.ElectricBlue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * 1:1 复刻清浊截图（media_1795880640701_b27afd19.jpg / 67af006f.jpg）的高颜值功能卡片：
 * - 扫描态：圆角卡片顶边/拐角彩色流光环绕 + 右下角专属色圆弧极速旋转
 * - 完成态：流光熄灭，右下角弹簧翻转为白色大号扫描结果数字/体积（如 `5` 或 `342 MB`）
 */
@Composable
private fun QingzhuModuleCard(
    module: CleanerModuleId,
    runState: ModuleRunState,
    scanResult: CleanerModuleScanResult?,
    borderOrbitProvider: () -> Float,
    spinnerAngleProvider: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cornerRadius = 18.dp
    val phaseOffset = (module.ordinal * 0.17f) % 1f

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = GmyColors.SurfaceDark,
        border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
        modifier = modifier
            .height(104.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (runState == ModuleRunState.SCANNING) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val localOrbit = (borderOrbitProvider() + phaseOffset) % 1f
                    val strokePx = 1.4.dp.toPx()
                    val rPx = cornerRadius.toPx()
                    val rectPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = strokePx / 2f,
                                top = strokePx / 2f,
                                right = size.width - strokePx / 2f,
                                bottom = size.height - strokePx / 2f,
                                cornerRadius = CornerRadius(rPx, rPx)
                            )
                        )
                    }
                    val pm = PathMeasure()
                    pm.setPath(rectPath, true)
                    val totalLen = pm.length
                    if (totalLen > 1f) {
                        val cometLen = totalLen * 0.24f
                        val startD = localOrbit * totalLen
                        val endD = startD + cometLen
                        val segPath = Path()
                        if (endD <= totalLen) {
                            pm.getSegment(startD, endD, segPath, true)
                        } else {
                            pm.getSegment(startD, totalLen, segPath, true)
                            pm.getSegment(0f, endD - totalLen, segPath, true)
                        }
                        drawPath(
                            path = segPath,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    module.accentColor.copy(alpha = 0.08f),
                                    module.accentColor.copy(alpha = 0.85f),
                                    Color.White.copy(alpha = 0.90f)
                                )
                            ),
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, end = 12.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = module.icon,
                    contentDescription = module.title,
                    tint = module.accentColor,
                    modifier = Modifier.size(21.dp)
                )
                Text(
                    text = module.title,
                    color = GmyColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 12.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                AnimatedContent(
                    targetState = runState,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.72f)) togetherWith fadeOut(tween(150))
                    },
                    label = "card_result_flip"
                ) { state ->
                    when (state) {
                        ModuleRunState.SCANNING -> {
                            Canvas(modifier = Modifier.size(22.dp)) {
                                val localSpinner = (spinnerAngleProvider() + module.ordinal * 55f) % 360f
                                drawArc(
                                    color = module.accentColor,
                                    startAngle = localSpinner,
                                    sweepAngle = 205f,
                                    useCenter = false,
                                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                        }
                        ModuleRunState.DONE -> {
                            val res = scanResult
                            if (res != null) {
                                val bigText = when {
                                    res.items.isEmpty() -> "0"
                                    module == CleanerModuleId.EMPTY_DIRS -> "${res.items.size}"
                                    res.totalBytes > 0L -> Formatter.formatShortFileSize(context, res.totalBytes)
                                    else -> "${res.items.size}"
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = bigText,
                                        color = if (res.items.isEmpty()) GmyColors.TextSecondary else GmyColors.TextPrimary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    if (res.items.isNotEmpty() && module != CleanerModuleId.EMPTY_DIRS && res.totalBytes > 0L) {
                                        Text(
                                            text = "${res.items.size} 项",
                                            color = module.accentColor.copy(alpha = 0.9f),
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                        ModuleRunState.IDLE -> {
                            Text(
                                text = module.subtitle,
                                color = GmyColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 保留并优化后的交互式环形存储饼状图（支持极坐标触摸弹出与右侧图例双向联动）
 */
@Composable
private fun InteractiveStorageDonutChart(
    stats: List<CategoryStat>,
    usedText: String,
    totalText: String,
    selectedCategory: StorageCategory?,
    onSelectCategory: (StorageCategory?) -> Unit,
    onDoubleTapCategory: (StorageCategory) -> Unit = {}
) {
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = GmyMotion.bouncySpring(),
        label = "donut_sweep_spring"
    )

    fun hitTestStat(offset: Offset, width: Int, height: Int): CategoryStat? {
        val center = Offset(width / 2f, height / 2f)
        val dx = offset.x - center.x
        val dy = offset.y - center.y
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (angle < -90f) angle += 360f
        val normalizedAngle = (angle + 90f) % 360f

        var currentStart = 0f
        for (stat in stats) {
            val sweep = stat.ratioOfUsed * 360f
            if (normalizedAngle in currentStart..(currentStart + sweep)) {
                return stat
            }
            currentStart += sweep
        }
        return null
    }

    Box(
        modifier = Modifier.size(164.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .pointerInput(stats, selectedCategory) {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            hitTestStat(offset, size.width, size.height)?.let { st ->
                                onDoubleTapCategory(st.category)
                            }
                        },
                        onTap = { offset ->
                            hitTestStat(offset, size.width, size.height)?.let { st ->
                                onSelectCategory(st.category)
                            }
                        }
                    )
                }
        ) {
            var startAngle = -90f
            val baseStroke = 24.dp.toPx()
            val selectedStroke = 31.dp.toPx()

            for (stat in stats) {
                val sweepAngle = stat.ratioOfUsed * 360f * animProgress
                if (sweepAngle <= 0.4f) continue
                val isSelected = stat.category == selectedCategory

                val midRad = Math.toRadians((startAngle + sweepAngle / 2f).toDouble())
                val explodeShift = if (isSelected) 6.dp.toPx() else 0f
                val topLeftOffset = Offset(
                    x = (cos(midRad) * explodeShift).toFloat(),
                    y = (sin(midRad) * explodeShift).toFloat()
                )

                drawArc(
                    color = stat.category.composeColor,
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = topLeftOffset,
                    style = Stroke(
                        width = if (isSelected) selectedStroke else baseStroke,
                        cap = StrokeCap.Butt
                    ),
                    size = Size(size.width, size.height)
                )
                startAngle += sweepAngle
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = selectedCategory?.displayName ?: "已用空间",
                color = GmyColors.TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = usedText,
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "共 $totalText",
                color = GmyColors.ElectricBlue,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun ZoomedSubDonutChart(
    slices: List<ZoomPieSlice>,
    centerTitle: String,
    centerBytesText: String
) {
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = GmyMotion.bouncySpring(),
        label = "zoomed_donut_spring"
    )
    Box(
        modifier = Modifier.size(164.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            var startAngle = -90f
            val strokePx = 28.dp.toPx()
            for (sl in slices) {
                val sweep = sl.ratio * 360f * animProgress
                if (sweep <= 0.4f) continue
                drawArc(
                    color = sl.color,
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                    size = Size(size.width, size.height)
                )
                startAngle += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerTitle,
                color = GmyColors.TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = centerBytesText,
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "已放大细分",
                color = GmyColors.EmeraldGreen,
                fontSize = 10.sp
            )
        }
    }
}

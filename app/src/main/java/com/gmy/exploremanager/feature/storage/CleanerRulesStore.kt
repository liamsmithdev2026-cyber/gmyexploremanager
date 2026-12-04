package com.gmy.exploremanager.feature.storage

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.widget.Toast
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
import com.google.gson.Gson
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExclusionRuleItem(
    val id: String,
    val path: String,
    val sourceLabel: String, // 云端排除项 / 本地自定义
    val isCloudBuiltIn: Boolean,
    val enabled: Boolean = true
)

data class AppCleanerRule(
    val id: String,
    val packageName: String,
    val appName: String,
    val ruleTitle: String,
    val pathPattern: String,
    val description: String,
    val isCategorized: Boolean = true,
    val isCustom: Boolean = false,
    val enabled: Boolean = true,
    val paths: List<String>? = null,
    val regexPatterns: List<String>? = null,
    val noticeLevel: Int = 0,
    val isAppRule: Boolean = true,
    val isFactoryLearned: Boolean = false
) {
    fun effectivePaths(): List<String> =
        CleanerRuleCodec.normalizePathsList((paths ?: emptyList()) + listOfNotNull(pathPattern.takeIf { it.isNotBlank() }))

    fun effectiveRegexes(): List<String> =
        CleanerRuleCodec.normalizeRegexList(regexPatterns ?: emptyList())

    fun toExternalJson(): ExternalCleanerRuleJson = ExternalCleanerRuleJson(
        Description = description,
        App = isAppRule && packageName.isNotBlank(),
        Name = ruleTitle,
        Notice = noticeLevel.coerceIn(0, 3),
        PackName = packageName,
        Paths = effectivePaths(),
        Regexes = effectiveRegexes()
    )
}

data class WorkshopRuleItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val packageName: String,
    val pathPattern: String,
    val hasRiskWarning: Boolean = false,
    val isCategorized: Boolean = true,
    val isUserUploaded: Boolean = false,
    val enabled: Boolean = true,
    val paths: List<String>? = null,
    val regexPatterns: List<String>? = null,
    val noticeLevel: Int = 0,
    val isAppRule: Boolean = false,
    val isFactoryLearned: Boolean = false
) {
    fun effectivePaths(): List<String> =
        CleanerRuleCodec.normalizePathsList((paths ?: emptyList()) + listOfNotNull(pathPattern.takeIf { it.isNotBlank() }))

    fun effectiveRegexes(): List<String> =
        CleanerRuleCodec.normalizeRegexList(regexPatterns ?: emptyList())

    fun effectiveNotice(): Int = if (noticeLevel > 0) noticeLevel else if (hasRiskWarning) 2 else 0

    fun toExternalJson(): ExternalCleanerRuleJson = ExternalCleanerRuleJson(
        Description = subtitle,
        App = isAppRule || packageName.isNotBlank(),
        Name = title,
        Notice = effectiveNotice().coerceIn(0, 3),
        PackName = packageName,
        Paths = effectivePaths(),
        Regexes = effectiveRegexes()
    )
}

data class RuleFactorySnapshot(
    val snapshotCount: Int = 0,
    val generatedRuleCount: Int = 0,
    val sharedFolderCount: Int = 0,
    val analyzedFileCount: Int = 0,
    val lastRunTimestampMs: Long = 0L
)

object CleanerRulesStore {
    private const val PREFS = "gmy_cleaner_rules_v1"
    private const val KEY_EXCLUSIONS = "exclusions_json"
    private const val KEY_APP_RULES = "app_rules_json"
    private const val KEY_WORKSHOP_RULES = "workshop_rules_json"
    private const val KEY_FACTORY_STATS = "factory_stats_json"

    private val gson by lazy { Gson() }

    private fun defaultExclusions(): List<ExclusionRuleItem> = listOf(
        ExclusionRuleItem(
            id = "ex_baidu_font",
            path = "/storage/emulated/0/baidu/input/files/.font",
            sourceLabel = "云端排除项",
            isCloudBuiltIn = true
        ),
        ExclusionRuleItem(
            id = "ex_eudb_en",
            path = "/storage/emulated/0/.eudb_en",
            sourceLabel = "云端排除项",
            isCloudBuiltIn = true
        ),
        ExclusionRuleItem(
            id = "ex_fooview",
            path = "/storage/emulated/0/.fooview",
            sourceLabel = "云端排除项",
            isCloudBuiltIn = true
        ),
        ExclusionRuleItem(
            id = "ex_gmy_vault",
            path = "/storage/emulated/0/.gmy_vault",
            sourceLabel = "系统隐私保护",
            isCloudBuiltIn = true
        )
    )

    private fun defaultAppRules(): List<AppCleanerRule> = listOf(
        AppCleanerRule("ar_wps_1", "cn.wps.moffice_eng", "WPS Office", "WPS 临时缓存与日志", "/Android/data/cn.wps.moffice_eng/cache", "安全清理临时渲染缓存", true, false, true),
        AppCleanerRule("ar_tap_1", "com.taptap", "TapTap", "TapTap 安装包缓存", "/Android/data/com.taptap/files/Download", "已下载游戏安装包临时缓存", true, false, true),
        AppCleanerRule("ar_tap_2", "com.taptap", "TapTap", "TapTap 启动广告", "/Android/data/com.taptap/cache/splash", "开屏广告图片缓存", true, false, true),
        AppCleanerRule("ar_tap_3", "com.taptap", "TapTap", "TapTap 日志", "/Android/data/com.taptap/files/logs", "运行调试日志", true, false, true),
        AppCleanerRule("ar_tap_4", "com.taptap", "TapTap", "TapTap 图片缓存", "/Android/data/com.taptap/cache/image", "社区浏览缓存", true, false, true),
        AppCleanerRule("ar_dd_1", "com.alibaba.android.rimet", "DingDing", "钉钉开屏缓存", "/Android/data/com.alibaba.android.rimet/cache/splash", "广告资源缓存", true, false, true),
        AppCleanerRule("ar_dd_2", "com.alibaba.android.rimet", "DingDing", "钉钉日志目录", "/Android/data/com.alibaba.android.rimet/files/logs", "历史日志档案", true, false, true),
        AppCleanerRule("ar_dd_3", "com.alibaba.android.rimet", "DingDing", "钉钉网页缓存", "/Android/data/com.alibaba.android.rimet/app_webview", "WebView 临时缓存", true, false, false),
        AppCleanerRule("ar_dd_4", "com.alibaba.android.rimet", "DingDing", "钉钉视频缓存", "/Android/data/com.alibaba.android.rimet/cache/video", "会话短视频缓冲", true, false, true),
        AppCleanerRule("ar_dd_5", "com.alibaba.android.rimet", "DingDing", "钉钉临时文件", "/Android/data/com.alibaba.android.rimet/cache/temp", "过期临时分片", true, false, true),
        AppCleanerRule("ar_kugou_1", "com.kugou.android", "酷狗音乐", "酷狗广告与视听缓存", "/kugou/ad", "广告图集与日志碎片", true, false, true),
        AppCleanerRule("ar_ali_1", "com.eg.android.AlipayGphone", "Alipay", "支付宝日志与崩溃转储", "/Android/data/com.eg.android.AlipayGphone/files/logs", "本地异常日志", true, false, true),
        AppCleanerRule("ar_ali_2", "com.eg.android.AlipayGphone", "Alipay", "支付宝小程序缓存", "/Android/data/com.eg.android.AlipayGphone/files/tinyapp_cache", "过期小程序包", true, false, true),
        AppCleanerRule("ar_ali_3", "com.eg.android.AlipayGphone", "Alipay", "支付宝图片缓存", "/Android/data/com.eg.android.AlipayGphone/cache/fresco", "卡片图片缓冲", true, false, true),
        AppCleanerRule("ar_chrome_1", "com.android.chrome", "Chrome", "Chrome 网页磁盘缓存", "/Android/data/com.android.chrome/cache", "浏览缓存与码流缓存", true, false, true),
        AppCleanerRule("ar_mt_1", "bin.mt.plus", "MT Manager", "MT 管理器临时备份与缓存", "/MT2/.temp", "历史提取临时片段", true, false, true),
        AppCleanerRule("ar_amap_1", "com.autonavi.minimap", "Amap", "高德地图日志与临时缓存", "/autonavi/log", "导航轨迹调试日志", true, false, true),
        AppCleanerRule("ar_amap_2", "com.autonavi.minimap", "Amap", "高德开屏广告缓存", "/Android/data/com.autonavi.minimap/cache/splash", "广告物料缓存", true, false, true),
        AppCleanerRule("ar_wework_1", "com.tencent.wework", "WeCom", "企业微信临时日志", "/Android/data/com.tencent.wework/files/log", "历史会话调试日志", true, false, true),
        AppCleanerRule("ar_rec_1", "com.android.soundrecorder", "Recorder", "录音机临时波形缓存", "/Android/data/com.android.soundrecorder/cache", "波形缩略图缓存", true, false, true),
        AppCleanerRule("ar_wx_1", "com.tencent.mm", "微信", "微信 xlog 运行日志", "/Android/data/com.tencent.mm/MicroMsg/xlog", "日常滚动日志", true, false, true),
        AppCleanerRule("ar_wx_2", "com.tencent.mm", "微信", "微信热修复无用补丁", "/Android/data/com.tencent.mm/files/tinker_temp", "旧版补丁临时包", true, false, true),
        AppCleanerRule("ar_qq_1", "com.tencent.mobileqq", "QQ", "QQ 小程序与额外日志", "/Android/data/com.tencent.mobileqq/Tencent/MobileQQ/log", "多余运行日志", true, false, true)
    )

    private fun defaultWorkshopRules(): List<WorkshopRuleItem> = listOf(
        WorkshopRuleItem("ws_xianyu_ad", "闲鱼 启动页广告", "广告缓存", "com.taobao.idlefish", "/Android/data/com.taobao.idlefish/cache/splash", false, true, false, true),
        WorkshopRuleItem("ws_gallery_thumb", "相册 缩略图", "系统相册加载的缩略图", "com.miui.gallery", "/DCIM/.thumbnails", false, true, false, true),
        WorkshopRuleItem("ws_wps_bak", "WPS备份文档", "WPS编辑文档所自动备份的文件，清理后可能导致文档丢失", "cn.wps.moffice_eng", "/Android/data/cn.wps.moffice_eng/.backup", true, true, false, false),
        WorkshopRuleItem("ws_qq_mini", "腾讯QQ 小程序包", "下载的程序包", "com.tencent.mobileqq", "/Android/data/com.tencent.mobileqq/files/miniapp", false, true, false, true),
        WorkshopRuleItem("ws_wx_patch", "微信无用补丁", "删除后不影响使用，安全释放补丁空间 · 社区贡献", "com.tencent.mm", "/Android/data/com.tencent.mm/tinker", false, true, false, true),
        WorkshopRuleItem("ws_wx_mini", "微信小程序", "小程序缓存（可能重置近期小程序登录态）", "com.tencent.mm", "/Android/data/com.tencent.mm/MicroMsg/appbrand", true, true, false, false),
        WorkshopRuleItem("ws_qq_logs", "腾讯QQ 额外的日志", "不合乎规范的日志目录", "com.tencent.mobileqq", "/Tencent/MobileQQ/log", false, true, false, true),
        WorkshopRuleItem("ws_bili_splash", "哔哩哔哩 开屏与预加载缓存", "广告图集及旧版日志", "tv.danmaku.bili", "/Android/data/tv.danmaku.bili/files/splash", false, true, false, true),
        WorkshopRuleItem("ws_douyin_log", "抖音 运行日志与推送缓存", "Alog / Push 日志碎片", "com.ss.android.ugc.aweme", "/Android/data/com.ss.android.ugc.aweme/files/alog", false, true, false, true),
        WorkshopRuleItem("ws_generic_tmp", "全盘跨应用临时碎片", "未标记应用归属的 .tmp / .tmpt 碎片目录", "", "/.tmpt", false, false, false, true)
    )

    fun loadExclusions(context: Context): List<ExclusionRuleItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EXCLUSIONS, null)
        if (raw.isNullOrBlank()) {
            val defs = defaultExclusions()
            saveExclusions(context, defs)
            return defs
        }
        return runCatching {
            gson.fromJson(raw, Array<ExclusionRuleItem>::class.java).toList()
        }.getOrDefault(defaultExclusions())
    }

    fun saveExclusions(context: Context, list: List<ExclusionRuleItem>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_EXCLUSIONS, gson.toJson(list)).apply()
    }

    fun loadAppRules(context: Context): List<AppCleanerRule> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_APP_RULES, null)
        if (raw.isNullOrBlank()) {
            val defs = defaultAppRules()
            saveAppRules(context, defs)
            return defs
        }
        return runCatching {
            gson.fromJson(raw, Array<AppCleanerRule>::class.java).toList()
        }.getOrDefault(defaultAppRules())
    }

    fun saveAppRules(context: Context, list: List<AppCleanerRule>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_APP_RULES, gson.toJson(list)).apply()
    }

    fun loadWorkshopRules(context: Context): List<WorkshopRuleItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_WORKSHOP_RULES, null)
        if (raw.isNullOrBlank()) {
            val defs = defaultWorkshopRules()
            saveWorkshopRules(context, defs)
            return defs
        }
        return runCatching {
            gson.fromJson(raw, Array<WorkshopRuleItem>::class.java).toList()
        }.getOrDefault(defaultWorkshopRules())
    }

    fun saveWorkshopRules(context: Context, list: List<WorkshopRuleItem>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_WORKSHOP_RULES, gson.toJson(list)).apply()
    }

    fun loadFactorySnapshot(context: Context): RuleFactorySnapshot {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FACTORY_STATS, null)
        if (raw.isNullOrBlank()) {
            val cal = java.util.Calendar.getInstance().apply { set(2026, 10, 8, 16, 55, 0) }
            val def = RuleFactorySnapshot(lastRunTimestampMs = cal.timeInMillis)
            saveFactorySnapshot(context, def)
            return def
        }
        return runCatching {
            gson.fromJson(raw, RuleFactorySnapshot::class.java)
        }.getOrDefault(RuleFactorySnapshot())
    }

    fun saveFactorySnapshot(context: Context, snap: RuleFactorySnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_FACTORY_STATS, gson.toJson(snap)).apply()
    }

    /**
     * 供扫描引擎高效调用：返回所有启用的排除项小写路径前缀/片段
     */
    fun loadActiveExclusionPrefixes(context: Context): List<String> =
        loadExclusions(context)
            .filter { it.enabled && it.path.isNotBlank() }
            .map { it.path.trim().lowercase(Locale.US) }

    /**
     * 供「常规清理」合并加载：规则管理 + 规则工坊 + 规则工厂自动学习中当前启用状态的规则路径特征
     */
    fun loadActivePathMatchRules(context: Context): List<Pair<String, String>> =
        loadActiveCleanerRules(context).flatMap { r ->
            r.paths.map { p -> p.lowercase(Locale.US) to r.name }
        }.distinctBy { it.first }

    /**
     * 供扫描引擎执行多路径 (Paths) + 正则匹配 (Regexes) + 提醒等级 (Notice) 的统一规则列表
     */
    fun loadActiveCleanerRules(context: Context): List<ActiveCleanerRule> {
        val fromApp = loadAppRules(context).filter { it.enabled && it.effectivePaths().isNotEmpty() }.map { r ->
            val src = if (r.isFactoryLearned) "规则工厂自动学习" else "规则管理"
            ActiveCleanerRule(
                id = r.id,
                name = "${r.appName} · ${r.ruleTitle}",
                description = r.description,
                packageName = r.packageName,
                isAppRule = r.isAppRule && r.packageName.isNotBlank(),
                paths = r.effectivePaths(),
                regexPatterns = r.effectiveRegexes(),
                noticeLevel = r.noticeLevel.coerceIn(0, 3),
                sourceLabel = src
            )
        }
        val fromWorkshop = loadWorkshopRules(context).filter { it.enabled && it.effectivePaths().isNotEmpty() }.map { w ->
            val src = if (w.isFactoryLearned) "规则工厂自动学习" else "规则工坊"
            ActiveCleanerRule(
                id = w.id,
                name = "规则工坊 · ${w.title}",
                description = w.subtitle,
                packageName = w.packageName,
                isAppRule = w.isAppRule || w.packageName.isNotBlank(),
                paths = w.effectivePaths(),
                regexPatterns = w.effectiveRegexes(),
                noticeLevel = w.effectiveNotice().coerceIn(0, 3),
                sourceLabel = src
            )
        }
        return fromApp + fromWorkshop
    }

    /**
     * 非破坏性增量合并「规则工厂」自动学习得到的规则（保留用户手动启停与自建修改）
     */
    fun mergeFactoryLearnedRules(
        context: Context,
        learnedAppRules: List<AppCleanerRule>,
        learnedWorkshopRules: List<WorkshopRuleItem>
    ): Pair<Int, Int> {
        var added = 0
        var updated = 0

        val curApps = loadAppRules(context).toMutableList()
        for (item in learnedAppRules) {
            val idx = curApps.indexOfFirst { it.id == item.id }
            if (idx < 0) {
                curApps.add(0, item)
                added++
            } else {
                val existing = curApps[idx]
                if (!existing.isCustom) {
                    val mergedPaths = CleanerRuleCodec.normalizePathsList(existing.effectivePaths() + item.effectivePaths())
                    val mergedRegexes = CleanerRuleCodec.normalizeRegexList(existing.effectiveRegexes() + item.effectiveRegexes())
                    if (mergedPaths != existing.effectivePaths() || mergedRegexes != existing.effectiveRegexes()) {
                        curApps[idx] = existing.copy(
                            pathPattern = mergedPaths.firstOrNull().orEmpty(),
                            paths = mergedPaths,
                            regexPatterns = mergedRegexes,
                            description = item.description,
                            isFactoryLearned = true
                        )
                        updated++
                    }
                }
            }
        }
        saveAppRules(context, curApps)

        val curWork = loadWorkshopRules(context).toMutableList()
        for (item in learnedWorkshopRules) {
            val idx = curWork.indexOfFirst { it.id == item.id }
            if (idx < 0) {
                curWork.add(0, item)
                added++
            } else {
                val existing = curWork[idx]
                if (!existing.isUserUploaded) {
                    val mergedPaths = CleanerRuleCodec.normalizePathsList(existing.effectivePaths() + item.effectivePaths())
                    val mergedRegexes = CleanerRuleCodec.normalizeRegexList(existing.effectiveRegexes() + item.effectiveRegexes())
                    if (mergedPaths != existing.effectivePaths() || mergedRegexes != existing.effectiveRegexes()) {
                        curWork[idx] = existing.copy(
                            pathPattern = mergedPaths.firstOrNull().orEmpty(),
                            paths = mergedPaths,
                            regexPatterns = mergedRegexes,
                            subtitle = item.subtitle,
                            isFactoryLearned = true
                        )
                        updated++
                    }
                }
            }
        }
        saveWorkshopRules(context, curWork)
        return added to updated
    }

    fun importExternalRulesToWorkshop(
        context: Context,
        rules: List<ExternalCleanerRuleJson>,
        isCategorized: Boolean = true
    ): Int {
        val current = loadWorkshopRules(context).toMutableList()
        val now = System.currentTimeMillis()
        rules.forEachIndexed { i, ext ->
            val item = WorkshopRuleItem(
                id = "ws_json_${now}_$i",
                title = ext.Name,
                subtitle = ext.Description.ifBlank { "JSON 导入规则" },
                packageName = ext.PackName,
                pathPattern = ext.Paths.firstOrNull().orEmpty(),
                hasRiskWarning = ext.Notice > 0,
                isCategorized = isCategorized,
                isUserUploaded = true,
                enabled = ext.Notice == 0,
                paths = ext.Paths,
                regexPatterns = ext.Regexes,
                noticeLevel = ext.Notice.coerceIn(0, 3),
                isAppRule = ext.App || ext.PackName.isNotBlank(),
                isFactoryLearned = false
            )
            current.add(0, item)
        }
        saveWorkshopRules(context, current)
        return rules.size
    }

    fun importExternalRulesToAppManager(
        context: Context,
        rules: List<ExternalCleanerRuleJson>,
        isCategorized: Boolean = true
    ): Int {
        val pm = context.packageManager
        val current = loadAppRules(context).toMutableList()
        val now = System.currentTimeMillis()
        rules.forEachIndexed { i, ext ->
            val pkg = ext.PackName.trim()
            val resolvedLabel = if (pkg.isNotBlank()) {
                runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrDefault(pkg)
            } else {
                "通用自定义规则"
            }
            val item = AppCleanerRule(
                id = "ar_json_${now}_$i",
                packageName = pkg,
                appName = resolvedLabel,
                ruleTitle = ext.Name,
                pathPattern = ext.Paths.firstOrNull().orEmpty(),
                description = ext.Description.ifBlank { "JSON 导入规则" },
                isCategorized = isCategorized && pkg.isNotBlank(),
                isCustom = true,
                enabled = ext.Notice == 0,
                paths = ext.Paths,
                regexPatterns = ext.Regexes,
                noticeLevel = ext.Notice.coerceIn(0, 3),
                isAppRule = ext.App || pkg.isNotBlank(),
                isFactoryLearned = false
            )
            current.add(0, item)
        }
        saveAppRules(context, current)
        return rules.size
    }
}

@Composable
private fun rememberPackageIconBitmap(packageName: String): ImageBitmap? {
    val context = LocalContext.current
    var bmp by remember(packageName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(packageName) {
        if (packageName.isBlank()) {
            bmp = null
            return@LaunchedEffect
        }
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }
    return bmp
}

/**
 * 1. 排除项管理页（对标截图：media_1795949227053_35b171ef.jpg）
 */
@Composable
fun CleanerExclusionsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(CleanerRulesStore.loadExclusions(context)) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newPathInput by remember { mutableStateOf("/storage/emulated/0/") }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text("排除项", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
            ) {
                items(items, key = { it.id }) { rule ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = items.map {
                                    if (it.id == rule.id) it.copy(enabled = !it.enabled) else it
                                }
                                items = next
                                CleanerRulesStore.saveExclusions(context, next)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = if (rule.enabled) GmyColors.TextSecondary else GmyColors.TextSecondary.copy(alpha = 0.4f),
                                modifier = Modifier.size(34.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = rule.path,
                                    color = if (rule.enabled) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = GmyColors.SurfaceElevated
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (rule.enabled) Icons.Default.Check else Icons.Default.Close,
                                            contentDescription = null,
                                            tint = if (rule.enabled) GmyColors.ElectricBlue else GmyColors.TextSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (rule.enabled) rule.sourceLabel else "${rule.sourceLabel} (已暂停)",
                                            color = GmyColors.TextPrimary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            if (!rule.isCloudBuiltIn) {
                                IconButton(onClick = {
                                    val next = items.filterNot { it.id == rule.id }
                                    items = next
                                    CleanerRulesStore.saveExclusions(context, next)
                                }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "移除", tint = GmyColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = GmyColors.ElectricBlue,
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
                .size(58.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable {
                    newPathInput = "/storage/emulated/0/"
                    showAddDialog = true
                }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, contentDescription = "添加排除路径", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("添加保护排除项", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("扫描时将自动跳过包含以下路径或目录的条目：", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(
                        value = newPathInput,
                        onValueChange = { newPathInput = it },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = GmyColors.TextPrimary,
                            unfocusedTextColor = GmyColors.TextPrimary
                        )
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newPathInput.trim()
                    if (trimmed.length > 3) {
                        val added = ExclusionRuleItem(
                            id = "ex_user_${System.currentTimeMillis()}",
                            path = trimmed,
                            sourceLabel = "本地排除项",
                            isCloudBuiltIn = false
                        )
                        val next = listOf(added) + items
                        items = next
                        CleanerRulesStore.saveExclusions(context, next)
                    }
                    showAddDialog = false
                }) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 2. 规则工厂页（对标截图：media_1795949227055_226f5214.jpg）
 */
@Composable
fun CleanerRuleFactoryScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf(CleanerRulesStore.loadFactorySnapshot(context)) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var lastReport by remember { mutableStateOf<FactoryLearningReport?>(null) }
    var learnedApps by remember {
        mutableStateOf(CleanerRulesStore.loadAppRules(context).filter { it.isFactoryLearned })
    }
    var learnedGeneric by remember {
        mutableStateOf(CleanerRulesStore.loadWorkshopRules(context).filter { it.isFactoryLearned })
    }
    var editingAppRule by remember { mutableStateOf<AppCleanerRule?>(null) }
    var editingWorkRule by remember { mutableStateOf<WorkshopRuleItem?>(null) }

    fun triggerLearn() {
        if (isAnalyzing) return
        scope.launch {
            isAnalyzing = true
            val report = RuleFactoryLearningEngine.learnFromDevice(context)
            lastReport = report
            stats = CleanerRulesStore.loadFactorySnapshot(context)
            learnedApps = CleanerRulesStore.loadAppRules(context).filter { it.isFactoryLearned }
            learnedGeneric = CleanerRulesStore.loadWorkshopRules(context).filter { it.isFactoryLearned }
            isAnalyzing = false
            Toast.makeText(
                context,
                "学习完成：扫描 ${report.scannedAppCount} 个应用，新增 ${report.newlyAddedCount} 条、更新 ${report.updatedCount} 条规则",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(Unit) {
        if (stats.lastRunTimestampMs == 0L && learnedApps.isEmpty()) {
            triggerLearn()
        }
    }

    if (editingAppRule != null) {
        val target = editingAppRule!!
        CleanerRuleTaskEditorScreen(
            pageTitle = "查看 / 编辑学到的规则",
            initialRule = target.toExternalJson(),
            canDelete = true,
            onDismiss = { editingAppRule = null },
            onSave = { updated ->
                val all = CleanerRulesStore.loadAppRules(context).map { r ->
                    if (r.id == target.id) {
                        r.copy(
                            ruleTitle = updated.Name,
                            description = updated.Description,
                            packageName = updated.PackName,
                            isAppRule = updated.App,
                            pathPattern = updated.Paths.firstOrNull().orEmpty(),
                            paths = updated.Paths,
                            regexPatterns = updated.Regexes,
                            noticeLevel = updated.Notice,
                            isCustom = true
                        )
                    } else r
                }
                CleanerRulesStore.saveAppRules(context, all)
                learnedApps = all.filter { it.isFactoryLearned }
                editingAppRule = null
            },
            onDelete = {
                val all = CleanerRulesStore.loadAppRules(context).filterNot { it.id == target.id }
                CleanerRulesStore.saveAppRules(context, all)
                learnedApps = all.filter { it.isFactoryLearned }
                editingAppRule = null
            }
        )
        return
    }

    if (editingWorkRule != null) {
        val target = editingWorkRule!!
        CleanerRuleTaskEditorScreen(
            pageTitle = "查看 / 编辑通用学习规则",
            initialRule = target.toExternalJson(),
            canDelete = true,
            onDismiss = { editingWorkRule = null },
            onSave = { updated ->
                val all = CleanerRulesStore.loadWorkshopRules(context).map { w ->
                    if (w.id == target.id) {
                        w.copy(
                            title = updated.Name,
                            subtitle = updated.Description,
                            packageName = updated.PackName,
                            isAppRule = updated.App,
                            pathPattern = updated.Paths.firstOrNull().orEmpty(),
                            paths = updated.Paths,
                            regexPatterns = updated.Regexes,
                            noticeLevel = updated.Notice,
                            hasRiskWarning = updated.Notice > 0,
                            isUserUploaded = true
                        )
                    } else w
                }
                CleanerRulesStore.saveWorkshopRules(context, all)
                learnedGeneric = all.filter { it.isFactoryLearned }
                editingWorkRule = null
            },
            onDelete = {
                val all = CleanerRulesStore.loadWorkshopRules(context).filterNot { it.id == target.id }
                CleanerRulesStore.saveWorkshopRules(context, all)
                learnedGeneric = all.filter { it.isFactoryLearned }
                editingWorkRule = null
            }
        )
        return
    }

    BackHandler { onBack() }

    val formattedTime = remember(stats.lastRunTimestampMs) {
        if (stats.lastRunTimestampMs <= 0L) "尚未执行自动学习"
        else SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(stats.lastRunTimestampMs))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Text("规则工厂 · 自动学习", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(
                enabled = !isAnalyzing,
                onClick = { triggerLearn() }
            ) {
                Text(if (isAnalyzing) "学习中..." else "立即学习", color = GmyColors.EmeraldGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GmyColors.SurfaceDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("自动规则学习引擎", color = GmyColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "按 Android 开发目录规范（cache / WebView / 小程序包 / 广告 SDK / Xlog 日志）、文件名扩展规律归纳 Regex、以及双快照体积变化感知，自动为本机应用学习并沉淀可用清理规则。",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "${learnedApps.size + learnedGeneric.size}",
                                color = GmyColors.TextPrimary,
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Light
                            )
                            Text(
                                text = "条自动学习沉淀规则 · 第 ${stats.snapshotCount} 次快照",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(bottom = 9.dp)
                            )
                        }
                        lastReport?.let { rep ->
                            Surface(
                                color = GmyColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "本次扫描 ${rep.scannedAppCount} 个第三方应用 (${rep.durationMs}ms) · " +
                                        (if (rep.safAndroidDataAccessible) "Android/data 可探测" else "公共目录+已安装应用映射"),
                                    color = GmyColors.EmeraldGreen,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            lastReport?.takeIf { it.strategyBreakdown.isNotEmpty() }?.let { rep ->
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("本次学习依据拆解", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            rep.strategyBreakdown.forEach { (strategy, count) ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("• $strategy", color = GmyColors.TextSecondary, fontSize = 12.sp)
                                    Text("${count}组路径特征", color = GmyColors.ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            item {
                RuleFactoryStatCard(
                    icon = Icons.Default.AutoFixHigh,
                    iconTint = GmyColors.CyanTeal,
                    label = "自动学到的可用规则",
                    value = "${learnedApps.size + learnedGeneric.size}条"
                )
            }
            item {
                RuleFactoryStatCard(
                    icon = Icons.Default.Folder,
                    iconTint = GmyColors.AmberGold,
                    label = "扫描分析目录数",
                    value = String.format(Locale.US, "%,d个", stats.sharedFolderCount)
                )
            }
            item {
                RuleFactoryStatCard(
                    icon = Icons.Default.Description,
                    iconTint = GmyColors.ElectricBlue,
                    label = "采样分析文件数",
                    value = String.format(Locale.US, "%,d个", stats.analyzedFileCount)
                )
            }
            item {
                RuleFactoryStatCard(
                    icon = Icons.Default.AccessAlarms,
                    iconTint = GmyColors.PurpleAccent,
                    label = "上一次自动学习",
                    value = formattedTime
                )
            }

            if (learnedApps.isNotEmpty() || learnedGeneric.isNotEmpty()) {
                item {
                    Text(
                        "自动学习沉淀列表（点击可检查/编辑路径、正则或导出 JSON）",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(learnedApps, key = { it.id }) { rule ->
                    val pkgBmp = rememberPackageIconBitmap(rule.packageName)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier.fillMaxWidth().clickable { editingAppRule = rule }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (pkgBmp != null) {
                                Image(pkgBmp, rule.appName, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)))
                            } else {
                                Icon(Icons.Default.Android, null, tint = GmyColors.EmeraldGreen, modifier = Modifier.size(34.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${rule.appName} · ${rule.ruleTitle}", color = GmyColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${rule.effectivePaths().size}条路径 · ${rule.effectiveRegexes().size}条正则 · 提醒=${rule.noticeLevel}",
                                    color = GmyColors.ElectricBlue,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = GmyColors.TextSecondary)
                        }
                    }
                }
                items(learnedGeneric, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier.fillMaxWidth().clickable { editingWorkRule = item }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.AutoFixHigh, null, tint = GmyColors.CyanTeal, modifier = Modifier.size(30.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, color = GmyColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.effectivePaths().size}条路径 · ${item.effectiveRegexes().size}条正则 · 提醒=${item.effectiveNotice()}",
                                    color = GmyColors.ElectricBlue,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = GmyColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleFactoryStatCard(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GmyColors.SurfaceDark,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(30.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, color = GmyColors.TextSecondary, fontSize = 13.sp)
                Text(value, color = GmyColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Normal)
            }
        }
    }
}

/**
 * 3. 规则工坊页（对标截图：media_1795949227056_689d4f04.jpg）
 */
@Composable
fun CleanerRuleWorkshopScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var allRules by remember { mutableStateOf(CleanerRulesStore.loadWorkshopRules(context)) }
    var showUncategorized by remember { mutableStateOf(false) }
    var showJsonUploadDialog by remember { mutableStateOf(false) }
    var editorTargetRule by remember { mutableStateOf<WorkshopRuleItem?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }

    if (isCreatingNew || editorTargetRule != null) {
        val editing = editorTargetRule
        val initial = editing?.toExternalJson() ?: ExternalCleanerRuleJson(
            Description = "",
            App = !showUncategorized,
            Name = "",
            Notice = 0,
            PackName = "",
            Paths = emptyList(),
            Regexes = emptyList()
        )
        CleanerRuleTaskEditorScreen(
            pageTitle = if (editing == null) "添加任务（规则工坊）" else "编辑工坊规则",
            initialRule = initial,
            canDelete = editing != null,
            onDismiss = {
                isCreatingNew = false
                editorTargetRule = null
            },
            onSave = { saved ->
                val next = if (editing == null) {
                    val created = WorkshopRuleItem(
                        id = "ws_custom_${System.currentTimeMillis()}",
                        title = saved.Name,
                        subtitle = saved.Description.ifBlank { "用户自建工坊规则" },
                        packageName = saved.PackName,
                        pathPattern = saved.Paths.firstOrNull().orEmpty(),
                        hasRiskWarning = saved.Notice > 0,
                        isCategorized = saved.App || saved.PackName.isNotBlank() || !showUncategorized,
                        isUserUploaded = true,
                        enabled = saved.Notice == 0,
                        paths = saved.Paths,
                        regexPatterns = saved.Regexes,
                        noticeLevel = saved.Notice,
                        isAppRule = saved.App,
                        isFactoryLearned = false
                    )
                    listOf(created) + allRules
                } else {
                    allRules.map { w ->
                        if (w.id == editing.id) {
                            w.copy(
                                title = saved.Name,
                                subtitle = saved.Description.ifBlank { w.subtitle },
                                packageName = saved.PackName,
                                pathPattern = saved.Paths.firstOrNull().orEmpty(),
                                hasRiskWarning = saved.Notice > 0,
                                isUserUploaded = true,
                                paths = saved.Paths,
                                regexPatterns = saved.Regexes,
                                noticeLevel = saved.Notice,
                                isAppRule = saved.App
                            )
                        } else w
                    }
                }
                allRules = next
                CleanerRulesStore.saveWorkshopRules(context, next)
                isCreatingNew = false
                editorTargetRule = null
                Toast.makeText(context, "工坊规则已保存", Toast.LENGTH_SHORT).show()
            },
            onDelete = if (editing != null) {
                {
                    val next = allRules.filterNot { it.id == editing.id }
                    allRules = next
                    CleanerRulesStore.saveWorkshopRules(context, next)
                    editorTargetRule = null
                    Toast.makeText(context, "已删除规则", Toast.LENGTH_SHORT).show()
                }
            } else null
        )
        return
    }

    BackHandler { onBack() }

    val displayedRules = remember(allRules, showUncategorized) {
        allRules.filter { it.isCategorized == !showUncategorized }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text("规则工坊", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    val exported = CleanerRuleCodec.toExternalJsonList(displayedRules.map { it.toExternalJson() })
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("workshop_rules_json", exported))
                    Toast.makeText(context, "已复制当前 ${displayedRules.size} 条工坊规则 JSON", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "导出JSON", tint = GmyColors.TextSecondary)
                }
                IconButton(onClick = { showJsonUploadDialog = true }) {
                    Icon(Icons.Default.Download, contentDescription = "上传JSON规则", tint = GmyColors.ElectricBlue)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("规则工坊", color = GmyColors.TextPrimary, fontSize = 23.sp)
                            Text(
                                text = "上传标准 JSON 规则（支持单条或批量导入导出），或可视化创建多路径 + 正则清理任务，保存后即刻生效于常规清理。",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${allRules.size}", color = GmyColors.TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Light)
                                    Text("规则", color = GmyColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(bottom = 9.dp))
                                }
                                Icon(
                                    imageVector = Icons.Default.AutoFixHigh,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(58.dp)
                                )
                            }
                        }
                    }
                }

                items(displayedRules, key = { it.id }) { rule ->
                    val pkgBmp = rememberPackageIconBitmap(rule.packageName)
                    val pathCnt = rule.effectivePaths().size
                    val rxCnt = rule.effectiveRegexes().size
                    val notice = rule.effectiveNotice()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editorTargetRule = rule }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (pkgBmp != null) {
                                Image(
                                    bitmap = pkgBmp,
                                    contentDescription = rule.title,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GmyColors.SurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.FolderSpecial, contentDescription = null, tint = GmyColors.ElectricBlue)
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = rule.title,
                                        color = if (rule.enabled) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (notice > 0) {
                                        Surface(
                                            color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                "提醒$notice",
                                                color = Color(0xFFFBBF24),
                                                fontSize = 10.sp,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${rule.subtitle} · ${pathCnt}路径" + if (rxCnt > 0) " · ${rxCnt}正则" else "",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { checked ->
                                    val next = allRules.map {
                                        if (it.id == rule.id) it.copy(enabled = checked) else it
                                    }
                                    allRules = next
                                    CleanerRulesStore.saveWorkshopRules(context, next)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 底部悬浮分类胶囊 + 上传 JSON / 添加任务按钮
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GmyColors.SurfaceElevated.copy(alpha = 0.96f),
                shadowElevation = 6.dp
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (!showUncategorized) GmyColors.ElectricBlue else Color.Transparent,
                        modifier = Modifier.clickable { showUncategorized = false }
                    ) {
                        Text(
                            text = "已分类",
                            color = if (!showUncategorized) Color.White else GmyColors.TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (showUncategorized) GmyColors.ElectricBlue else Color.Transparent,
                        modifier = Modifier.clickable { showUncategorized = true }
                    ) {
                        Text(
                            text = "未分类",
                            color = if (showUncategorized) Color.White else GmyColors.TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GmyColors.SurfaceElevated,
                    shadowElevation = 6.dp,
                    modifier = Modifier.clickable { showJsonUploadDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.DataObject, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(16.dp))
                        Text("上传JSON", color = GmyColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GmyColors.ElectricBlue,
                    shadowElevation = 6.dp,
                    modifier = Modifier.clickable { isCreatingNew = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("添加任务", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (showJsonUploadDialog) {
        JsonRuleUploadDialog(
            title = "上传 JSON 规则到规则工坊",
            onDismiss = { showJsonUploadDialog = false },
            onConfirmImport = { imported ->
                val count = CleanerRulesStore.importExternalRulesToWorkshop(
                    context = context,
                    rules = imported,
                    isCategorized = !showUncategorized
                )
                allRules = CleanerRulesStore.loadWorkshopRules(context)
                showJsonUploadDialog = false
                Toast.makeText(context, "已上传导入 $count 条工坊规则", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

/**
 * 4. 规则管理页（对标截图：media_1795949227057_4341a18f.jpg）
 */
@Composable
fun CleanerRuleManagerScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var allRules by remember { mutableStateOf(CleanerRulesStore.loadAppRules(context)) }
    var showUncategorized by remember { mutableStateOf(false) }
    var selectedAppPkg by remember { mutableStateOf<String?>(null) }
    var showJsonUploadDialog by remember { mutableStateOf(false) }
    var isSyncing by remember { mutableStateOf(false) }

    var editingRule by remember { mutableStateOf<AppCleanerRule?>(null) }
    var creatingForPkg by remember { mutableStateOf<Pair<String, String>?>(null) } // packageName to appName

    if (creatingForPkg != null || editingRule != null) {
        val editing = editingRule
        val prefill = creatingForPkg
        val initial = editing?.toExternalJson() ?: ExternalCleanerRuleJson(
            Description = "",
            App = prefill?.first?.isNotBlank() == true,
            Name = "",
            Notice = 0,
            PackName = prefill?.first.orEmpty(),
            Paths = emptyList(),
            Regexes = emptyList()
        )
        CleanerRuleTaskEditorScreen(
            pageTitle = if (editing == null) "添加任务" else "编辑规则",
            initialRule = initial,
            canDelete = editing != null,
            onDismiss = {
                creatingForPkg = null
                editingRule = null
            },
            onSave = { saved ->
                val pm = context.packageManager
                val resolvedAppName = if (saved.App && saved.PackName.isNotBlank()) {
                    runCatching {
                        val ai = pm.getApplicationInfo(saved.PackName, 0)
                        pm.getApplicationLabel(ai).toString()
                    }.getOrDefault(prefill?.second ?: editing?.appName ?: saved.PackName)
                } else {
                    "通用规则"
                }
                val next = if (editing == null) {
                    val created = AppCleanerRule(
                        id = "ar_user_${System.currentTimeMillis()}",
                        packageName = saved.PackName,
                        appName = resolvedAppName,
                        ruleTitle = saved.Name,
                        pathPattern = saved.Paths.firstOrNull().orEmpty(),
                        description = saved.Description.ifBlank { "用户自建清理规则" },
                        isCategorized = saved.App && saved.PackName.isNotBlank(),
                        isCustom = true,
                        enabled = saved.Notice == 0,
                        paths = saved.Paths,
                        regexPatterns = saved.Regexes,
                        noticeLevel = saved.Notice,
                        isAppRule = saved.App && saved.PackName.isNotBlank(),
                        isFactoryLearned = false
                    )
                    listOf(created) + allRules
                } else {
                    allRules.map { r ->
                        if (r.id == editing.id) {
                            r.copy(
                                packageName = saved.PackName,
                                appName = resolvedAppName,
                                ruleTitle = saved.Name,
                                pathPattern = saved.Paths.firstOrNull().orEmpty(),
                                description = saved.Description.ifBlank { r.description },
                                isCategorized = saved.App && saved.PackName.isNotBlank(),
                                isCustom = true,
                                paths = saved.Paths,
                                regexPatterns = saved.Regexes,
                                noticeLevel = saved.Notice,
                                isAppRule = saved.App && saved.PackName.isNotBlank()
                            )
                        } else r
                    }
                }
                allRules = next
                CleanerRulesStore.saveAppRules(context, next)
                creatingForPkg = null
                editingRule = null
                Toast.makeText(context, "规则已保存并写入规则库", Toast.LENGTH_SHORT).show()
            },
            onDelete = if (editing != null) {
                {
                    val next = allRules.filterNot { it.id == editing.id }
                    allRules = next
                    CleanerRulesStore.saveAppRules(context, next)
                    editingRule = null
                    Toast.makeText(context, "已删除该条规则", Toast.LENGTH_SHORT).show()
                }
            } else null
        )
        return
    }

    BackHandler {
        if (selectedAppPkg != null) selectedAppPkg = null else onBack()
    }

    val filteredByTab = remember(allRules, showUncategorized) {
        allRules.filter { it.isCategorized == !showUncategorized }
    }
    val groupedByApp = remember(filteredByTab) {
        filteredByTab.groupBy { it.packageName }.entries.map { (pkg, rules) ->
            Triple(pkg, rules.first().appName, rules)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text("规则管理", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { showJsonUploadDialog = true }) {
                    Icon(Icons.Default.Download, contentDescription = "导入JSON", tint = GmyColors.ElectricBlue)
                }
                IconButton(
                    enabled = !isSyncing,
                    onClick = {
                        scope.launch {
                            isSyncing = true
                            val report = RuleFactoryLearningEngine.learnFromDevice(context)
                            allRules = CleanerRulesStore.loadAppRules(context)
                            isSyncing = false
                            Toast.makeText(
                                context,
                                "同步并学习新应用：新增 ${report.newlyAddedCount} 条，更新 ${report.updatedCount} 条",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xFFFB923C))
                    } else {
                        Icon(Icons.Default.CloudDownload, contentDescription = "同步并学习规则", tint = Color(0xFFFB923C))
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
            ) {
                if (!showUncategorized) {
                    items(groupedByApp, key = { it.first }) { (pkg, appName, rules) ->
                        val pkgBmp = rememberPackageIconBitmap(pkg)
                        val learnedCnt = rules.count { it.isFactoryLearned }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = GmyColors.SurfaceDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedAppPkg = pkg }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                if (pkgBmp != null) {
                                    Image(
                                        bitmap = pkgBmp,
                                        contentDescription = appName,
                                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(GmyColors.SurfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Android, contentDescription = null, tint = GmyColors.EmeraldGreen)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = appName,
                                            color = GmyColors.TextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (learnedCnt > 0) {
                                            Surface(
                                                color = GmyColors.EmeraldGreen.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    "自动学习$learnedCnt",
                                                    color = GmyColors.EmeraldGreen,
                                                    fontSize = 10.sp,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = pkg,
                                        color = GmyColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${rules.size}项",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                } else {
                    items(filteredByTab, key = { it.id }) { rule ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = GmyColors.SurfaceDark,
                            modifier = Modifier.fillMaxWidth().clickable { editingRule = rule }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Default.RuleFolder, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(32.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(rule.ruleTitle, color = GmyColors.TextPrimary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${rule.description} · ${rule.effectivePaths().size}路径 · ${rule.effectiveRegexes().size}正则",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { c ->
                                        val next = allRules.map { if (it.id == rule.id) it.copy(enabled = c) else it }
                                        allRules = next
                                        CleanerRulesStore.saveAppRules(context, next)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 底部悬浮「已分类 / 未分类」 + 「+ 添加任务」
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GmyColors.SurfaceElevated.copy(alpha = 0.96f),
                shadowElevation = 6.dp
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (!showUncategorized) GmyColors.ElectricBlue else Color.Transparent,
                        modifier = Modifier.clickable { showUncategorized = false }
                    ) {
                        Text(
                            text = "已分类",
                            color = if (!showUncategorized) Color.White else GmyColors.TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (showUncategorized) GmyColors.ElectricBlue else Color.Transparent,
                        modifier = Modifier.clickable { showUncategorized = true }
                    ) {
                        Text(
                            text = "未分类",
                            color = if (showUncategorized) Color.White else GmyColors.TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.ElectricBlue,
                shadowElevation = 6.dp,
                modifier = Modifier.clickable {
                    creatingForPkg = "" to ""
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("添加任务", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    // 某应用下的详细规则弹窗（支持单条点击进入“编辑任务”页修改 Paths / Regexes / Notice）
    selectedAppPkg?.let { pkg ->
        val appRules = allRules.filter { it.packageName == pkg }
        val appTitle = appRules.firstOrNull()?.appName ?: pkg
        AlertDialog(
            onDismissRequest = { selectedAppPkg = null },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$appTitle (${appRules.size}项)",
                        color = GmyColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        val json = CleanerRuleCodec.toExternalJsonList(appRules.map { it.toExternalJson() })
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("app_rules_json", json))
                        Toast.makeText(context, "已复制该应用全部规则 JSON", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ContentCopy, "复制JSON", tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(appRules, key = { it.id }) { rule ->
                        val paths = rule.effectivePaths()
                        val regexes = rule.effectiveRegexes()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = GmyColors.SurfaceDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedAppPkg = null
                                    editingRule = rule
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(rule.ruleTitle, color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        paths.firstOrNull().orEmpty(),
                                        color = GmyColors.ElectricBlue,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${paths.size}条路径 · ${regexes.size}条正则 · 提醒=${rule.noticeLevel}（点按编辑）",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { c ->
                                        val next = allRules.map { if (it.id == rule.id) it.copy(enabled = c) else it }
                                        allRules = next
                                        CleanerRulesStore.saveAppRules(context, next)
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val curPkg = pkg
                    val curTitle = appTitle
                    selectedAppPkg = null
                    creatingForPkg = curPkg to curTitle
                }) {
                    Text("+ 新增任务", color = GmyColors.EmeraldGreen)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedAppPkg = null }) { Text("关闭", color = GmyColors.ElectricBlue) }
            }
        )
    }

    if (showJsonUploadDialog) {
        JsonRuleUploadDialog(
            title = "导入 JSON 规则到规则管理",
            onDismiss = { showJsonUploadDialog = false },
            onConfirmImport = { imported ->
                val count = CleanerRulesStore.importExternalRulesToAppManager(
                    context = context,
                    rules = imported,
                    isCategorized = !showUncategorized
                )
                allRules = CleanerRulesStore.loadAppRules(context)
                showJsonUploadDialog = false
                Toast.makeText(context, "已导入 $count 条规则到规则管理", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

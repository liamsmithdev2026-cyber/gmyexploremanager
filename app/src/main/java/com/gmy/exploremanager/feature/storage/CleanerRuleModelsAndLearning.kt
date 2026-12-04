package com.gmy.exploremanager.feature.storage

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.google.gson.GsonBuilder
import com.gmy.exploremanager.feature.explorer.NativeDirFdReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.Locale

/**
 * 与外部生态 / 用户分享完全兼容的标准清理规则 JSON 结构：
 * {
 *   "Description": "下载的程序包",
 *   "App": true,
 *   "Name": "腾讯QQ 小程序包",
 *   "Notice": 0,
 *   "PackName": "com.tencent.mobileqq",
 *   "Paths": ["/storage/emulated/0/android/data/com.tencent.mobileqq/Tencent/wxminiapp"],
 *   "Regexes": []
 * }
 */
data class ExternalCleanerRuleJson(
    val Description: String = "",
    val App: Boolean = true,
    val Name: String = "",
    val Notice: Int = 0,
    val PackName: String = "",
    val Paths: List<String> = emptyList(),
    val Regexes: List<String> = emptyList()
)

/**
 * 供扫描引擎实时执行的标准化规则对象（合并来自 规则管理 / 规则工坊 / 规则工厂 自动学习的规则）
 */
data class ActiveCleanerRule(
    val id: String,
    val name: String,
    val description: String,
    val packageName: String,
    val isAppRule: Boolean,
    val paths: List<String>,
    val regexPatterns: List<String>,
    val noticeLevel: Int,
    val sourceLabel: String
)

data class FactoryLearningReport(
    val scannedAppCount: Int,
    val scannedDirCount: Int,
    val scannedFileCount: Int,
    val safAndroidDataAccessible: Boolean,
    val learnedAppRules: List<AppCleanerRule>,
    val learnedWorkshopRules: List<WorkshopRuleItem>,
    val newlyAddedCount: Int,
    val updatedCount: Int,
    val strategyBreakdown: Map<String, Int>,
    val durationMs: Long
)

data class PathAnalysisResult(
    val normalizedPaths: List<String>,
    val existingCount: Int,
    val estimatedBytes: Long,
    val matchedFileCount: Int,
    val safUsed: Boolean,
    val suggestedRegexes: List<String>,
    val sampleMatches: List<String>
)

object CleanerRuleCodec {
    private val prettyGson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun normalizeRawPath(path: String): String {
        val cleaned = path.trim()
            .replace('\\', '/')
            .replace(Regex("/+"), "/")
        return if (cleaned.length > 1 && cleaned.endsWith('/')) cleaned.dropLast(1) else cleaned
    }

    fun normalizePathsList(paths: Collection<String>): List<String> =
        paths.map { normalizeRawPath(it) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.US) }

    fun normalizeRegexList(regexes: Collection<String>): List<String> =
        regexes.map { it.trim() }
            .filter { it.isNotBlank() }
            .filter { pattern -> runCatching { Regex(pattern) }.isSuccess }
            .distinct()

    /**
     * 将存储根路径前缀标准化为小写相对后缀 / 绝对匹配键（兼容 /storage/emulated/0、/sdcard、/android/data）
     */
    fun toComparablePathVariants(rawPath: String, storageRootPath: String = "/storage/emulated/0"): List<String> {
        val norm = normalizeRawPath(rawPath)
        if (norm.isBlank()) return emptyList()
        val lower = norm.lowercase(Locale.US)
        val rootLower = normalizeRawPath(storageRootPath).lowercase(Locale.US)
        val variants = linkedSetOf(lower)
        when {
            lower.startsWith("/storage/emulated/0/") -> {
                val rel = "/" + lower.removePrefix("/storage/emulated/0/")
                variants.add(rel)
                if (rootLower.isNotBlank()) variants.add(rootLower + rel)
            }
            lower.startsWith("/sdcard/") -> {
                val rel = "/" + lower.removePrefix("/sdcard/")
                variants.add(rel)
                variants.add("/storage/emulated/0$rel")
                if (rootLower.isNotBlank()) variants.add(rootLower + rel)
            }
            lower.startsWith(rootLower) && rootLower.isNotBlank() -> {
                val rel = lower.removePrefix(rootLower).let { if (it.startsWith("/")) it else "/$it" }
                variants.add(rel)
                variants.add("/storage/emulated/0$rel")
            }
            else -> {
                val rel = if (lower.startsWith("/")) lower else "/$lower"
                variants.add(rel)
                variants.add("/storage/emulated/0$rel")
                if (rootLower.isNotBlank()) variants.add(rootLower + rel)
            }
        }
        return variants.toList()
    }

    fun parseCommaOrNewlinePaths(raw: String): List<String> =
        normalizePathsList(
            raw.split('\n', '\r', ',', '，')
                .map { it.trim() }
                .filter { it.isNotBlank() }
        )

    fun parseRegexLines(raw: String): List<String> =
        normalizeRegexList(
            raw.split('\n', '\r')
                .flatMap { line ->
                    // 若用户没有写 {m,n} 量词，允许逗号分隔多条简单正则；含 {m,n} 则按整行解析
                    if (line.contains("{") && line.contains(",")) listOf(line) else line.split(',', '，')
                }
        )

    fun toExternalJson(rule: ExternalCleanerRuleJson): String = prettyGson.toJson(rule)

    fun toExternalJsonList(rules: List<ExternalCleanerRuleJson>): String =
        if (rules.size == 1) prettyGson.toJson(rules.first()) else prettyGson.toJson(rules)

    /**
     * 解析标准 JSON 文本（兼容单条对象 `{...}`、规则数组 `[{...}]`、或 `{"rules":[...]}` 包裹格式）
     */
    fun parseExternalJsonRules(rawJson: String): Result<List<ExternalCleanerRuleJson>> = runCatching {
        val trimmed = rawJson.trim().removePrefix("\uFEFF")
        require(trimmed.isNotBlank()) { "JSON 内容不能为空" }
        val tokener = JSONTokener(trimmed)
        val parsed = tokener.nextValue()
        val objects = mutableListOf<JSONObject>()
        when (parsed) {
            is JSONObject -> {
                val nested = parsed.optJSONArray("rules") ?: parsed.optJSONArray("data") ?: parsed.optJSONArray("Rules")
                if (nested != null) {
                    for (i in 0 until nested.length()) {
                        nested.optJSONObject(i)?.let { objects.add(it) }
                    }
                } else {
                    objects.add(parsed)
                }
            }
            is JSONArray -> {
                for (i in 0 until parsed.length()) {
                    parsed.optJSONObject(i)?.let { objects.add(it) }
                }
            }
            else -> error("JSON 根结构必须是对象 {...} 或数组 [...]")
        }
        require(objects.isNotEmpty()) { "未解析到有效规则对象" }

        objects.mapIndexed { idx, obj ->
            val name = obj.optString("Name").ifBlank { obj.optString("name") }.trim()
            val desc = obj.optString("Description").ifBlank { obj.optString("description") }.trim()
            val pack = obj.optString("PackName").ifBlank { obj.optString("packageName") }.trim()
            val isApp = if (obj.has("App")) obj.optBoolean("App", pack.isNotBlank()) else pack.isNotBlank()
            val notice = obj.optInt("Notice", 0).coerceIn(0, 3)

            val rawPaths = mutableListOf<String>()
            val pathsArr = obj.optJSONArray("Paths") ?: obj.optJSONArray("paths")
            if (pathsArr != null) {
                for (i in 0 until pathsArr.length()) {
                    pathsArr.optString(i)?.takeIf { it.isNotBlank() }?.let { rawPaths.add(it) }
                }
            } else {
                val single = obj.optString("Paths").ifBlank { obj.optString("pathPattern") }
                if (single.isNotBlank()) rawPaths.addAll(parseCommaOrNewlinePaths(single))
            }

            val rawRegexes = mutableListOf<String>()
            val regexArr = obj.optJSONArray("Regexes") ?: obj.optJSONArray("regexes")
            if (regexArr != null) {
                for (i in 0 until regexArr.length()) {
                    regexArr.optString(i)?.takeIf { it.isNotBlank() }?.let { rawRegexes.add(it) }
                }
            } else {
                val singleRx = obj.optString("Regexes")
                if (singleRx.isNotBlank()) rawRegexes.addAll(parseRegexLines(singleRx))
            }

            val normPaths = normalizePathsList(rawPaths)
            val normRegexes = normalizeRegexList(rawRegexes)
            require(name.isNotBlank() || normPaths.isNotEmpty()) {
                "第 ${idx + 1} 条规则缺少 Name 与 Paths"
            }
            ExternalCleanerRuleJson(
                Description = desc.ifBlank { if (normRegexes.isNotEmpty()) "正则专项清理规则" else "自定义路径清理规则" },
                App = isApp || pack.isNotBlank(),
                Name = name.ifBlank { normPaths.firstOrNull()?.substringAfterLast('/') ?: "导入规则 #${idx + 1}" },
                Notice = notice,
                PackName = pack,
                Paths = normPaths,
                Regexes = normRegexes
            )
        }
    }

    /**
     * 「添加/编辑任务」页里的「分析」按钮能力：实测给定路径与正则在本机上的命中数、体积及可用正则建议
     */
    suspend fun analyzePathsAndRegex(
        context: Context,
        paths: List<String>,
        regexPatterns: List<String>
    ): PathAnalysisResult = withContext(Dispatchers.IO) {
        val normPaths = normalizePathsList(paths)
        val rootDir = Environment.getExternalStorageDirectory()
        val compiled = normalizeRegexList(regexPatterns).mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
        val mtTreeUri = findPersistedAndroidTreeUri(context)

        var existingCount = 0
        var estimatedBytes = 0L
        var matchedFileCount = 0
        var safUsed = false
        val sampleMatches = mutableListOf<String>()
        val extFreq = linkedMapOf<String, Int>()
        val nameSamples = mutableListOf<String>()

        fun mapToLocalFile(raw: String): File {
            val clean = normalizeRawPath(raw)
            return when {
                clean.startsWith("/storage/emulated/0/") -> File(rootDir, clean.removePrefix("/storage/emulated/0/"))
                clean.startsWith("/sdcard/") -> File(rootDir, clean.removePrefix("/sdcard/"))
                clean.startsWith(rootDir.absolutePath) -> File(clean)
                clean.startsWith("/") -> File(rootDir, clean.drop(1))
                else -> File(rootDir, clean)
            }
        }

        for (raw in normPaths) {
            val localFile = mapToLocalFile(raw)
            if (localFile.exists() && localFile.canRead()) {
                existingCount++
                val queue = ArrayDeque<Pair<File, Int>>()
                queue.add(localFile to 0)
                while (queue.isNotEmpty() && matchedFileCount < 2500) {
                    val (cur, d) = queue.removeFirst()
                    if (cur.isFile) {
                        val hit = compiled.isEmpty() || compiled.any { it.containsMatchIn(cur.name) || it.containsMatchIn(cur.absolutePath) }
                        if (hit) {
                            matchedFileCount++
                            estimatedBytes += cur.length().coerceAtLeast(0L)
                            if (sampleMatches.size < 6) sampleMatches.add(cur.name)
                        }
                        val ext = cur.extension.lowercase(Locale.US)
                        if (ext.isNotBlank()) extFreq[ext] = (extFreq[ext] ?: 0) + 1
                        if (nameSamples.size < 60) nameSamples.add(cur.name)
                    } else if (cur.isDirectory && d < 4) {
                        cur.listFiles()?.take(400)?.forEach { child ->
                            queue.add(child to (d + 1))
                        }
                    }
                }
            } else if (mtTreeUri != null) {
                val rel = toRelativeAndroidSubpath(raw, rootDir.absolutePath)
                if (rel != null && rel.lowercase(Locale.US).startsWith("android/")) {
                    val zwRel = "\u200b" + rel
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "primary:$zwRel")
                    runCatching {
                        context.contentResolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                            val entries = NativeDirFdReader.listDir(pfd)
                            safUsed = true
                            existingCount++
                            entries.forEach { entry ->
                                val hit = compiled.isEmpty() || compiled.any { it.containsMatchIn(entry.name) }
                                if (hit) {
                                    matchedFileCount++
                                    if (sampleMatches.size < 6) sampleMatches.add(entry.name)
                                }
                                val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                                if (ext.isNotBlank() && entry.name.contains('.')) {
                                    extFreq[ext] = (extFreq[ext] ?: 0) + 1
                                }
                                if (nameSamples.size < 60) nameSamples.add(entry.name)
                            }
                            // 对前 25 个文件采样真实大小
                            val proj = arrayOf(DocumentsContract.Document.COLUMN_SIZE)
                            entries.filter { !it.isDirectory }.take(25).forEach { entry ->
                                val childUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "primary:$zwRel/${entry.name}")
                                runCatching {
                                    context.contentResolver.query(childUri, proj, null, null, null)?.use { c ->
                                        if (c.moveToFirst()) estimatedBytes += c.getLong(0).coerceAtLeast(0L)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val suggestedRegexes = RuleFactoryLearningEngine.synthesizeRegexesFromFileNames(nameSamples, extFreq)
        PathAnalysisResult(
            normalizedPaths = normPaths,
            existingCount = existingCount,
            estimatedBytes = estimatedBytes,
            matchedFileCount = matchedFileCount,
            safUsed = safUsed,
            suggestedRegexes = suggestedRegexes,
            sampleMatches = sampleMatches
        )
    }

    internal fun findPersistedAndroidTreeUri(context: Context): Uri? = runCatching {
        context.contentResolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && it.uri.toString().contains("%E2%80%8BAndroid") }
            ?.uri
    }.getOrNull()

    internal fun toRelativeAndroidSubpath(rawPath: String, rootPath: String): String? {
        val norm = normalizeRawPath(rawPath)
        val lower = norm.lowercase(Locale.US)
        val rootLower = normalizeRawPath(rootPath).lowercase(Locale.US)
        return when {
            lower.startsWith("/storage/emulated/0/") -> norm.substring("/storage/emulated/0/".length)
            lower.startsWith("/sdcard/") -> norm.substring("/sdcard/".length)
            rootLower.isNotBlank() && lower.startsWith("$rootLower/") -> norm.substring(rootPath.length).trimStart('/')
            else -> norm.trimStart('/')
        }.takeIf { it.isNotBlank() }
    }
}

/**
 * 规则工厂核心「自动规则学习引擎」：
 * 离线遵循 Android 应用开发目录规范、SDK 缓存约定、文件名正则归纳与双快照增长感知，
 * 对新安装应用和全盘目录自动学习并生成可直接投入「规则管理 / 常规清理」的标准规则。
 */
object RuleFactoryLearningEngine {

    private const val TELEMETRY_PREFS = "gmy_cleaner_factory_telemetry_v1"
    private const val KEY_DIR_STATS = "dir_stats_v1"

    private data class DirSpec(
        val keywords: Set<String>,
        val categoryKey: String,
        val ruleTitle: String,
        val description: String,
        val noticeLevel: Int,
        val strategyName: String
    )

    // 1. 遵循 Android 官方开发规范 & 主流国产 SDK 约定的目录特征库
    private val ANDROID_CONVENTION_SPECS = listOf(
        DirSpec(
            keywords = setOf("cache", "code_cache", "disk_cache", "http_cache", "okhttp_cache", "webview", "app_webview", "gpucache", "shadercache"),
            categoryKey = "std_cache",
            ruleTitle = "标准应用与 WebView 缓存",
            description = "依据 Android 开发规范识别的标准可重建缓存目录 (cache / WebView / GPUCache)",
            noticeLevel = 0,
            strategyName = "Android 开发规范缓存"
        ),
        DirSpec(
            keywords = setOf("image_cache", "img_cache", "glide", "fresco", "picasso-cache", "coil_cache", "imagecache"),
            categoryKey = "img_cache",
            ruleTitle = "图片框架磁盘缓存",
            description = "依据 Glide / Fresco / Coil 等图片加载框架规范识别的解码缓存",
            noticeLevel = 0,
            strategyName = "Android 开发规范缓存"
        ),
        DirSpec(
            keywords = setOf("wxminiapp", "miniapp", "miniprogram", "mp_cache", "tinker", "hotfix", "patch", "plugin_cache", "dynamic_apk"),
            categoryKey = "miniapp_plugin",
            ruleTitle = "小程序包与热修复插件",
            description = "识别下载的小程序运行时程序包或热更新差分包，清理后按需重新拉取",
            noticeLevel = 0,
            strategyName = "小程序/插件包规范"
        ),
        DirSpec(
            keywords = setOf("pangle", "csj", "bytedownload", "gdt", "egdt", "mintegral", "sigmob", "ksad", "kuaishou_ad", "splash", "splash_ad", "adcache", "ads", "ad", "unityadsvideocache", "applovin"),
            categoryKey = "ad_sdk",
            ruleTitle = "开屏广告与商业化 SDK 缓存",
            description = "自动识别穿山甲 / 优量汇 / 广点通 / 开屏预加载物料与落地页缓存",
            noticeLevel = 0,
            strategyName = "广告 SDK 特征识别"
        ),
        DirSpec(
            keywords = setOf("log", "logs", "xlog", "alog", "mars", "bugly", "crash", "dump", "tombstone", "feedback_log", "apm", "trace"),
            categoryKey = "log_apm",
            ruleTitle = "运行日志与崩溃诊断转储",
            description = "自动识别 Mars Xlog / Bugly / APM 诊断日志与崩溃转储文件",
            noticeLevel = 0,
            strategyName = "日志与诊断规范"
        ),
        DirSpec(
            keywords = setOf("tmp", "temp", ".tmp", ".temp", "partial", "incomplete"),
            categoryKey = "temp_dir",
            ruleTitle = "临时与断点缓冲目录",
            description = "自动识别未完成下载碎片与临时交换目录",
            noticeLevel = 0,
            strategyName = "临时碎片特征识别"
        ),
        DirSpec(
            keywords = setOf(".thumbnails", "thumb", "thumbs", "preload", "video_cache", "exo", "ijk_cache", "shortvideo_cache"),
            categoryKey = "media_preload",
            ruleTitle = "缩略图与音视频预加载缓存",
            description = "识别短视频 / 播放器预加载分片与图库缩略缓存（Notice=1 提示后清理）",
            noticeLevel = 1,
            strategyName = "媒体预加载规范"
        )
    )

    // 绝对受保护的目录（学习引擎绝不将用户个人文件、聊天原文件、数据库纳入自动清理）
    private val NEVER_LEARN_DIR_NAMES = setOf(
        "dcim", "camera", "pictures", "screenshots", "music", "movies", "documents",
        "download", "downloads", "weixin", "qq_images", "qqfile_recv", "micromsg",
        "databases", "shared_prefs", "mmkv", "keystore", "backup", ".gmy_vault",
        "alarms", "ringtones", "notifications", "recordings", "audiobooks", "podcasts"
    )

    // 用于识别杂合目录内部垃圾文件的可清理扩展名规范
    private val DISPOSABLE_EXTENSIONS = setOf(
        "log", "xlog", "alog", "tlog", "tmp", "temp", "tmpt", "bak", "dmp", "mdmp", "crash", "crdownload", "part", "exo", "vcache"
    )

    private data class CandidatePathFinding(
        val packageName: String,
        val appName: String,
        val isAppRule: Boolean,
        val categoryKey: String,
        val ruleTitle: String,
        val description: String,
        val path: String,
        val regexes: List<String>,
        val noticeLevel: Int,
        val strategyName: String
    )

    suspend fun learnFromDevice(
        context: Context,
        rootDir: File = Environment.getExternalStorageDirectory()
    ): FactoryLearningReport = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val exclusionPrefixes = CleanerRulesStore.loadActiveExclusionPrefixes(context)
        val installedApps = queryInstalledThirdPartyApps(context)
        val findings = mutableListOf<CandidatePathFinding>()
        val strategyCounts = linkedMapOf<String, Int>()
        val telemetryMap = loadTelemetryMap(context)
        val updatedTelemetry = HashMap(telemetryMap)

        var scannedDirs = 0
        var scannedFiles = 0

        fun isProtectedPath(absLower: String, nameLower: String): Boolean {
            if (nameLower in NEVER_LEARN_DIR_NAMES) return true
            if (exclusionPrefixes.any { absLower.startsWith(it) || absLower.contains(it) }) return true
            if (absLower.contains("/.gmy_vault") || absLower.contains("/databases") || absLower.contains("/shared_prefs")) return true
            return false
        }

        fun inspectLocalDirectory(dir: File, pkgName: String, appLabel: String, isApp: Boolean, depth: Int) {
            if (depth > 3 || scannedDirs > 6000) return
            val nameLower = dir.name.lowercase(Locale.US)
            val absLower = dir.absolutePath.lowercase(Locale.US)
            if (isProtectedPath(absLower, nameLower)) return
            scannedDirs++

            val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            val filesHere = children.filter { it.isFile }
            scannedFiles += filesHere.size

            // 记录体积与数量变化，做跨周期行为快照学习
            val localBytes = filesHere.sumOf { it.length().coerceAtLeast(0L) }
            val key = dir.absolutePath.lowercase(Locale.US)
            val prevStat = telemetryMap[key]
            val seenCount = (prevStat?.seenCount ?: 0) + 1
            val grewOverTime = prevStat != null && localBytes > prevStat.bytes + 64 * 1024L && seenCount >= 2
            updatedTelemetry[key] = DirTelemetry(localBytes, filesHere.size, seenCount, startMs)

            // 策略 1: 目录名命中 Android 开发规范 / SDK 约定
            val matchedSpec = matchDirectorySpec(nameLower, absLower)
            if (matchedSpec != null) {
                val extFreq = linkedMapOf<String, Int>()
                val sampleNames = mutableListOf<String>()
                filesHere.take(80).forEach { f ->
                    sampleNames.add(f.name)
                    val ext = f.extension.lowercase(Locale.US)
                    if (ext.isNotBlank()) extFreq[ext] = (extFreq[ext] ?: 0) + 1
                }
                val inducedRegex = if (matchedSpec.categoryKey == "log_apm" || matchedSpec.categoryKey == "temp_dir") {
                    synthesizeRegexesFromFileNames(sampleNames, extFreq).take(2)
                } else emptyList()

                // 若单目录体积过大（> 300MB）且属于非纯日志/临时目录，自动提高提醒等级避免误删
                val autoNotice = if (matchedSpec.noticeLevel == 0 && localBytes > 300L * 1024L * 1024L && matchedSpec.categoryKey != "std_cache") {
                    1
                } else matchedSpec.noticeLevel

                findings.add(
                    CandidatePathFinding(
                        packageName = pkgName,
                        appName = appLabel,
                        isAppRule = isApp,
                        categoryKey = matchedSpec.categoryKey,
                        ruleTitle = matchedSpec.ruleTitle,
                        description = matchedSpec.description,
                        path = CleanerRuleCodec.normalizeRawPath(dir.absolutePath),
                        regexes = inducedRegex,
                        noticeLevel = autoNotice,
                        strategyName = matchedSpec.strategyName
                    )
                )
                return
            }

            // 策略 2: 杂合目录内部分析 —— 若存在>=3个典型可清理扩展名/散列缓存文件，归纳“正则精准匹配规则”
            if (filesHere.size >= 3) {
                val extFreq = linkedMapOf<String, Int>()
                val sampleNames = mutableListOf<String>()
                var disposableFileCount = 0
                filesHere.take(120).forEach { f ->
                    sampleNames.add(f.name)
                    val ext = f.extension.lowercase(Locale.US)
                    if (ext.isNotBlank()) extFreq[ext] = (extFreq[ext] ?: 0) + 1
                    if (ext in DISPOSABLE_EXTENSIONS || f.name.startsWith("thumb_") || f.name.startsWith("tmp_")) {
                        disposableFileCount++
                    }
                }
                val induced = synthesizeRegexesFromFileNames(sampleNames, extFreq)
                if (disposableFileCount >= 3 && induced.isNotEmpty()) {
                    findings.add(
                        CandidatePathFinding(
                            packageName = pkgName,
                            appName = appLabel,
                            isAppRule = isApp,
                            categoryKey = "regex_learned",
                            ruleTitle = "${dir.name} 扩展名/命名正则清理",
                            description = "在混合目录中通过文件名与扩展名聚类自动归纳出 ${induced.size} 条精确正则，仅清垃圾不伤原文件",
                            path = CleanerRuleCodec.normalizeRawPath(dir.absolutePath),
                            regexes = induced,
                            noticeLevel = 0,
                            strategyName = "文件名正则归纳"
                        )
                    )
                } else if (grewOverTime && filesHere.all { it.extension.lowercase(Locale.US) in DISPOSABLE_EXTENSIONS || it.length() < 4096L }) {
                    findings.add(
                        CandidatePathFinding(
                            packageName = pkgName,
                            appName = appLabel,
                            isAppRule = isApp,
                            categoryKey = "snapshot_growth",
                            ruleTitle = "${dir.name} 周期扩容临时目录",
                            description = "多次存储快照对比发现该目录持续累积临时/零散文件（当前 ${(localBytes / 1024).coerceAtLeast(1)} KB）",
                            path = CleanerRuleCodec.normalizeRawPath(dir.absolutePath),
                            regexes = induced,
                            noticeLevel = 1,
                            strategyName = "行为快照扩容识别"
                        )
                    )
                }
            }

            children.filter { it.isDirectory }.take(24).forEach { child ->
                inspectLocalDirectory(child, pkgName, appLabel, isApp, depth + 1)
            }
        }

        // 阶段 A：对已安装第三方应用建立包名映射，探测 Android/data & Android/media & 常见顶层品牌目录
        val dataRoot = File(rootDir, "Android/data")
        val mediaRoot = File(rootDir, "Android/media")
        val directDataReadable = dataRoot.exists() && dataRoot.canRead()
        val mtTreeUri = CleanerRuleCodec.findPersistedAndroidTreeUri(context)
        val safReadable = mtTreeUri != null

        // 快速索引顶层第三方目录，供“无 Android/data 直读时也能映射应用目录”
        val topDirs = runCatching { rootDir.listFiles() }.getOrNull().orEmpty()
            .filter { it.isDirectory && it.name.lowercase(Locale.US) !in NEVER_LEARN_DIR_NAMES && it.name.lowercase(Locale.US) != "android" }

        for (app in installedApps) {
            val directAppData = File(dataRoot, app.packageName)
            if (directDataReadable && directAppData.exists() && directAppData.isDirectory) {
                inspectLocalDirectory(directAppData, app.packageName, app.appName, true, 0)
            } else if (mtTreeUri != null) {
                // 通过 SAF (%E2%80%8BAndroid) + NativeDirFdReader 穿透识别包内部遵循开发规范的子目录（如 cache / Tencent/wxminiapp / logs）
                inspectSafAppDataTree(
                    context = context,
                    treeUri = mtTreeUri,
                    rootDir = rootDir,
                    pkgName = app.packageName,
                    appLabel = app.appName,
                    exclusionPrefixes = exclusionPrefixes,
                    onStats = { d, f ->
                        scannedDirs += d
                        scannedFiles += f
                    },
                    onFinding = { findings.add(it) }
                )
            }

            val mediaPkgDir = File(mediaRoot, app.packageName)
            if (mediaPkgDir.exists() && mediaPkgDir.canRead()) {
                inspectLocalDirectory(mediaPkgDir, app.packageName, app.appName, true, 0)
            }

            // 按包名分段或应用名关联外部公共目录（例如 com.tencent.mobileqq -> Tencent，com.netease.cloudmusic -> netease）
            val aliasTokens = buildAppAliasTokens(app.packageName, app.appName)
            topDirs.filter { top ->
                val tLow = top.name.lowercase(Locale.US)
                aliasTokens.any { token -> tLow == token || (token.length >= 4 && tLow.contains(token)) }
            }.take(2).forEach { matchedTop ->
                inspectLocalDirectory(matchedTop, app.packageName, app.appName, true, 0)
            }
        }

        // 阶段 B：未归属特定 App 的通用第三方顶层目录扫描（例如旧版残留、第三方工具创建目录）
        val matchedTopLower = findings.mapNotNull { f ->
            val rel = CleanerRuleCodec.toRelativeAndroidSubpath(f.path, rootDir.absolutePath) ?: return@mapNotNull null
            rel.substringBefore('/').lowercase(Locale.US)
        }.toSet()

        topDirs.filter { it.name.lowercase(Locale.US) !in matchedTopLower }
            .take(40)
            .forEach { topDir ->
                inspectLocalDirectory(topDir, "", "通用路径规则", false, 0)
            }

        saveTelemetryMap(context, updatedTelemetry)

        // 阶段 C：将相同 (packageName, categoryKey) 的多条命中路径自动合并为一个规范的多路径规则！
        val appGrouped = findings.filter { it.isAppRule && it.packageName.isNotBlank() }
            .groupBy { "${it.packageName}::${it.categoryKey}" }
        val genericGrouped = findings.filter { !it.isAppRule || it.packageName.isBlank() }
            .groupBy { "${it.categoryKey}::${it.ruleTitle}" }

        val newAppRules = appGrouped.entries.map { (_, group) ->
            val first = group.first()
            val mergedPaths = CleanerRuleCodec.normalizePathsList(group.map { it.path })
            val mergedRegexes = CleanerRuleCodec.normalizeRegexList(group.flatMap { it.regexes })
            val worstNotice = group.maxOf { it.noticeLevel }
            strategyCounts[first.strategyName] = (strategyCounts[first.strategyName] ?: 0) + 1
            val stableId = "factory_app_${first.packageName}_${first.categoryKey}"
            AppCleanerRule(
                id = stableId,
                packageName = first.packageName,
                appName = first.appName,
                ruleTitle = first.ruleTitle,
                pathPattern = mergedPaths.firstOrNull().orEmpty(),
                description = "${first.description}（自动学习 · ${mergedPaths.size}条路径）",
                isCategorized = true,
                isCustom = false,
                enabled = worstNotice == 0,
                paths = mergedPaths,
                regexPatterns = mergedRegexes,
                noticeLevel = worstNotice,
                isFactoryLearned = true
            )
        }

        val newWorkshopRules = genericGrouped.entries.map { (_, group) ->
            val first = group.first()
            val mergedPaths = CleanerRuleCodec.normalizePathsList(group.map { it.path })
            val mergedRegexes = CleanerRuleCodec.normalizeRegexList(group.flatMap { it.regexes })
            val worstNotice = group.maxOf { it.noticeLevel }
            strategyCounts[first.strategyName] = (strategyCounts[first.strategyName] ?: 0) + 1
            val stableId = "factory_gen_${first.categoryKey}_${first.ruleTitle.hashCode()}"
            WorkshopRuleItem(
                id = stableId,
                title = first.ruleTitle,
                subtitle = "${first.description}（自动学习）",
                packageName = "",
                pathPattern = mergedPaths.firstOrNull().orEmpty(),
                hasRiskWarning = worstNotice > 0,
                isCategorized = false,
                isUserUploaded = false,
                enabled = worstNotice == 0,
                paths = mergedPaths,
                regexPatterns = mergedRegexes,
                noticeLevel = worstNotice,
                isAppRule = false,
                isFactoryLearned = true
            )
        }

        // 阶段 D：非破坏性增量合并进 CleanerRulesStore（保留用户手工编辑与启停状态，更新新发现路径）
        val (addedCount, updatedCount) = CleanerRulesStore.mergeFactoryLearnedRules(
            context = context,
            learnedAppRules = newAppRules,
            learnedWorkshopRules = newWorkshopRules
        )

        val snapshot = CleanerRulesStore.loadFactorySnapshot(context)
        val allApp = CleanerRulesStore.loadAppRules(context)
        val allWorkshop = CleanerRulesStore.loadWorkshopRules(context)
        CleanerRulesStore.saveFactorySnapshot(
            context,
            snapshot.copy(
                snapshotCount = snapshot.snapshotCount + 1,
                generatedRuleCount = allApp.count { it.isFactoryLearned } + allWorkshop.count { it.isFactoryLearned },
                sharedFolderCount = scannedDirs,
                analyzedFileCount = scannedFiles,
                lastRunTimestampMs = System.currentTimeMillis()
            )
        )

        FactoryLearningReport(
            scannedAppCount = installedApps.size,
            scannedDirCount = scannedDirs,
            scannedFileCount = scannedFiles,
            safAndroidDataAccessible = directDataReadable || safReadable,
            learnedAppRules = newAppRules,
            learnedWorkshopRules = newWorkshopRules,
            newlyAddedCount = addedCount,
            updatedCount = updatedCount,
            strategyBreakdown = strategyCounts,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    private fun inspectSafAppDataTree(
        context: Context,
        treeUri: Uri,
        rootDir: File,
        pkgName: String,
        appLabel: String,
        exclusionPrefixes: List<String>,
        onStats: (Int, Int) -> Unit,
        onFinding: (CandidatePathFinding) -> Unit
    ) {
        val resolver = context.contentResolver
        fun walkSaf(relPathNoZw: String, depth: Int) {
            if (depth > 2) return
            val docId = "primary:\u200b$relPathNoZw"
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val entries = runCatching {
                resolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                    NativeDirFdReader.listDir(pfd)
                }
            }.getOrNull() ?: return

            val fileEntries = entries.filter { !it.isDirectory }
            onStats(1, fileEntries.size)

            val fullPath = "${CleanerRuleCodec.normalizeRawPath(rootDir.absolutePath)}/$relPathNoZw"
            val fullLower = fullPath.lowercase(Locale.US)
            val dirNameLower = relPathNoZw.substringAfterLast('/').lowercase(Locale.US)
            if (dirNameLower in NEVER_LEARN_DIR_NAMES || exclusionPrefixes.any { fullLower.contains(it) }) return

            if (depth >= 1) {
                val matchedSpec = matchDirectorySpec(dirNameLower, fullLower)
                if (matchedSpec != null) {
                    val sampleNames = fileEntries.take(60).map { it.name }
                    val extFreq = linkedMapOf<String, Int>()
                    sampleNames.forEach { n ->
                        val ext = n.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext.isNotBlank() && n.contains('.')) extFreq[ext] = (extFreq[ext] ?: 0) + 1
                    }
                    val inducedRegex = if (matchedSpec.categoryKey == "log_apm" || matchedSpec.categoryKey == "temp_dir") {
                        synthesizeRegexesFromFileNames(sampleNames, extFreq).take(2)
                    } else emptyList()
                    onFinding(
                        CandidatePathFinding(
                            packageName = pkgName,
                            appName = appLabel,
                            isAppRule = true,
                            categoryKey = matchedSpec.categoryKey,
                            ruleTitle = matchedSpec.ruleTitle,
                            description = "${matchedSpec.description} (SAF 穿透学习)",
                            path = fullPath,
                            regexes = inducedRegex,
                            noticeLevel = matchedSpec.noticeLevel,
                            strategyName = matchedSpec.strategyName
                        )
                    )
                    return
                }
            }

            entries.filter { it.isDirectory }.take(12).forEach { sub ->
                val subLower = sub.name.lowercase(Locale.US)
                if (subLower !in NEVER_LEARN_DIR_NAMES && sub.name != "." && sub.name != "..") {
                    walkSaf("$relPathNoZw/${sub.name}", depth + 1)
                }
            }
        }

        walkSaf("Android/data/$pkgName", 0)
    }

    private fun matchDirectorySpec(dirNameLower: String, fullPathLower: String): DirSpec? {
        return ANDROID_CONVENTION_SPECS.firstOrNull { spec ->
            dirNameLower in spec.keywords ||
                spec.keywords.any { kw -> kw.length >= 4 && dirNameLower.endsWith("_$kw") } ||
                (spec.categoryKey == "miniapp_plugin" && (fullPathLower.endsWith("/wxminiapp") || fullPathLower.endsWith("/miniapp")))
        }
    }

    internal fun synthesizeRegexesFromFileNames(
        names: List<String>,
        extFreq: Map<String, Int>
    ): List<String> {
        val out = linkedSetOf<String>()
        val logCount = (extFreq["log"] ?: 0) + (extFreq["xlog"] ?: 0) + (extFreq["alog"] ?: 0) + (extFreq["tlog"] ?: 0)
        if (logCount >= 2) out.add("^.*\\.(log|xlog|alog|tlog)$")

        val tmpCount = (extFreq["tmp"] ?: 0) + (extFreq["temp"] ?: 0) + (extFreq["tmpt"] ?: 0) + (extFreq["bak"] ?: 0) + (extFreq["part"] ?: 0)
        if (tmpCount >= 2) out.add("^.*\\.(tmp|temp|tmpt|bak|part|crdownload)$")

        val crashCount = (extFreq["dmp"] ?: 0) + (extFreq["mdmp"] ?: 0) + (extFreq["crash"] ?: 0)
        if (crashCount >= 1) out.add("^.*\\.(dmp|mdmp|crash)$")

        val exoCount = (extFreq["exo"] ?: 0) + (extFreq["vcache"] ?: 0)
        if (exoCount >= 2) out.add("^.*\\.(exo|vcache)$")

        val hashLikeCount = names.count { n -> n.matches(Regex("^[0-9a-fA-F]{16,64}(\\.[0-9]+)?$")) }
        if (hashLikeCount >= 3) out.add("^[0-9a-fA-F]{16,64}(\\.[0-9]+)?$")

        val thumbPrefixCount = names.count { n ->
            val l = n.lowercase(Locale.US)
            l.startsWith("thumb_") || l.startsWith("tmp_") || l.startsWith("preload_")
        }
        if (thumbPrefixCount >= 2) out.add("^(thumb|tmp|preload)_.*")
        return out.toList()
    }

    private fun buildAppAliasTokens(packageName: String, appName: String): List<String> {
        val tokens = linkedSetOf<String>()
        val cleanName = appName.lowercase(Locale.US).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]"), "")
        if (cleanName.length >= 2) tokens.add(cleanName)
        val pkgParts = packageName.lowercase(Locale.US).split('.')
            .filter { it !in setOf("com", "cn", "org", "net", "io", "app", "android", "mobile", "client") && it.length >= 3 }
        tokens.addAll(pkgParts)
        if (packageName.contains("tencent.mobileqq")) tokens.add("tencent")
        if (packageName.contains("netease")) tokens.add("netease")
        if (packageName.contains("baidu")) tokens.add("baidu")
        return tokens.toList()
    }

    private data class InstalledAppMeta(
        val packageName: String,
        val appName: String,
        val firstInstallTime: Long
    )

    @Suppress("DEPRECATION")
    private fun queryInstalledThirdPartyApps(context: Context): List<InstalledAppMeta> {
        val pm = context.packageManager
        val pkgs = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getInstalledPackages(0)
            }
        }.getOrDefault(emptyList())

        return pkgs.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (isSystem) return@mapNotNull null
            val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(info.packageName)
            InstalledAppMeta(
                packageName = info.packageName,
                appName = label,
                firstInstallTime = info.firstInstallTime
            )
        }.sortedByDescending { it.firstInstallTime } // 优先学习最新安装/更新的应用
    }

    private data class DirTelemetry(
        val bytes: Long,
        val files: Int,
        val seenCount: Int,
        val lastSeenMs: Long
    )

    private fun loadTelemetryMap(context: Context): Map<String, DirTelemetry> {
        val raw = context.getSharedPreferences(TELEMETRY_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DIR_STATS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, DirTelemetry>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optJSONObject(k) ?: continue
                map[k] = DirTelemetry(
                    bytes = v.optLong("b", 0L),
                    files = v.optInt("f", 0),
                    seenCount = v.optInt("c", 1),
                    lastSeenMs = v.optLong("t", 0L)
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun saveTelemetryMap(context: Context, map: Map<String, DirTelemetry>) {
        // 控制持久化体量，只保留最近 600 条最活跃目录遥测
        val trimmed = map.entries.sortedByDescending { it.value.lastSeenMs }.take(600)
        val obj = JSONObject()
        trimmed.forEach { (k, v) ->
            obj.put(
                k,
                JSONObject()
                    .put("b", v.bytes)
                    .put("f", v.files)
                    .put("c", v.seenCount)
                    .put("t", v.lastSeenMs)
            )
        }
        context.getSharedPreferences(TELEMETRY_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DIR_STATS, obj.toString())
            .apply()
    }
}

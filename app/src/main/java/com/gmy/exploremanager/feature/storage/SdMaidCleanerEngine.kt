package com.gmy.exploremanager.feature.storage

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AppBlocking
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.gmy.exploremanager.feature.explorer.NativeDirFdReader
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.feature.organizer.SmartFileOrganizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.Locale

/**
 * 整合开源项目 SD Maid SE (sdmaid-se-main) 核心规则库与本应用原生引擎的「清浊风」高速并发清理引擎：
 * - 单趟并发扫盘：按一级目录多线程并发遍历，一次扫描同时命中所有已启用的清理规则，实现极速响应；
 * - 规则源自 SD Maid SE `app-tool-systemcleaner` / `app-tool-corpsefinder` / `app-tool-appcleaner` / `app-tool-deduplicator`；
 * - 完整支持已授权 SAF (`primary:\u200bAndroid` + `NativeDirFdReader` fd 枚举) 对 `Android/data` 缓存与残留的扫描清理！
 */
enum class CleanerModuleId(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentColor: Color,
    val defaultEnabled: Boolean,
    val isConcurrentScannable: Boolean = true
) {
    REGULAR_CLEAN(
        title = "常规清理",
        subtitle = "临时(.tmp)/.log日志与已启用规则",
        icon = Icons.Default.CleaningServices,
        accentColor = Color(0xFF2196F3),
        defaultEnabled = true
    ),
    APP_CLEAN(
        title = "应用清理",
        subtitle = "微信/QQ/Android/data 缓存",
        icon = Icons.Default.Apps,
        accentColor = Color(0xFFE53935),
        defaultEnabled = true
    ),
    EMPTY_DIRS(
        title = "空文件夹清理",
        subtitle = "系统白名单保护递归剪枝",
        icon = Icons.Default.FolderOpen,
        accentColor = Color(0xFF14B8A6),
        defaultEnabled = true
    ),
    FRAGMENT_CLEAN(
        title = "碎片文件清理",
        subtitle = ".tmpt / 零字节 / 崩溃 / 碎片",
        icon = Icons.Default.Description,
        accentColor = Color(0xFFEF4444),
        defaultEnabled = true
    ),
    APK_CLEAN(
        title = "APK 清理",
        subtitle = "已安装冗余与损坏安装包",
        icon = Icons.Default.Android,
        accentColor = Color(0xFF6366F1),
        defaultEnabled = true
    ),
    ARCHIVE_CLEAN(
        title = "压缩包清理",
        subtitle = "zip / 7z / rar 归档包管理",
        icon = Icons.Default.FolderZip,
        accentColor = Color(0xFFF59E0B),
        defaultEnabled = false
    ),
    BIG_FILES(
        title = "大文件清理",
        subtitle = "全盘超大文件筛选自主删除",
        icon = Icons.Default.Storage,
        accentColor = Color(0xFFF97316),
        defaultEnabled = false
    ),
    FILE_TRANSFER_SORT(
        title = "文件转移分类",
        subtitle = "Download 智能归档与撤销",
        icon = Icons.Default.SwapHoriz,
        accentColor = Color(0xFF94A3B8),
        defaultEnabled = true,
        isConcurrentScannable = false
    ),
    AD_CLEAN(
        title = "广告垃圾清理",
        subtitle = "SD Maid SE 广告 SDK 缓存库",
        icon = Icons.Default.Block,
        accentColor = Color(0xFFFB923C),
        defaultEnabled = false
    ),
    CORPSE_FINDER(
        title = "卸载残留追踪",
        subtitle = "对比本机包名识别孤立残留目录",
        icon = Icons.Default.AppBlocking,
        accentColor = Color(0xFFF43F5E),
        defaultEnabled = false
    ),
    DUPLICATE_CLEAN(
        title = "重复文件去重",
        subtitle = "字节/首尾采样/SHA-256 去重",
        icon = Icons.Default.FileCopy,
        accentColor = Color(0xFFF59E0B),
        defaultEnabled = true
    ),
    FILE_TREEMAP(
        title = "文件树形列表",
        subtitle = "目录层级与父级百分比（支持横滑）",
        icon = Icons.Default.AccountTree,
        accentColor = Color(0xFF06B6D4),
        defaultEnabled = true,
        isConcurrentScannable = false
    ),
    THUMBNAIL_CLEAN(
        title = "缩略图专清",
        subtitle = "全盘 .thumbnails 隐藏缩略图库",
        icon = Icons.Default.PhotoLibrary,
        accentColor = Color(0xFF10B981),
        defaultEnabled = false
    ),
    LOG_CRASH_CLEAN(
        title = "日志与崩溃转储",
        subtitle = ".log / dropbox / anr / tombstone",
        icon = Icons.Default.BugReport,
        accentColor = Color(0xFF38BDF8),
        defaultEnabled = false
    ),
    FSTRIM_BOOST(
        title = "闪存 fstrim 优化",
        subtitle = "Root/Shizuku 闪存块整理加速",
        icon = Icons.Default.Bolt,
        accentColor = Color(0xFFFBBF24),
        defaultEnabled = false,
        isConcurrentScannable = false
    );

    companion object {
        private const val PREFS = "gmy_qingzhu_cleaner_prefs"
        private const val KEY_ENABLED_MODULES = "enabled_modules_v2"
        private const val KEY_MIN_AGE_HOURS = "min_age_hours_v1"

        fun loadEnabledModules(context: Context): List<CleanerModuleId> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ENABLED_MODULES, null)
            if (raw.isNullOrBlank()) {
                return entries.filter { it.defaultEnabled }
            }
            val parsed = raw.split(",").mapNotNull { token ->
                runCatching { valueOf(token.trim()) }.getOrNull()
            }
            return parsed.ifEmpty { entries.filter { it.defaultEnabled } }
        }

        fun saveEnabledModules(context: Context, modules: List<CleanerModuleId>) {
            val ordered = entries.filter { it in modules }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENABLED_MODULES, ordered.joinToString(",") { it.name })
                .apply()
        }

        fun resetDefaultModules(context: Context): List<CleanerModuleId> {
            val defs = entries.filter { it.defaultEnabled }
            saveEnabledModules(context, defs)
            return defs
        }

        fun loadMinAgeHours(context: Context): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_MIN_AGE_HOURS, 0)

        fun saveMinAgeHours(context: Context, hours: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_MIN_AGE_HOURS, hours.coerceAtLeast(0))
                .apply()
        }
    }
}

data class CleanerFoundItem(
    val id: String,
    val moduleId: CleanerModuleId,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean = false,
    val reason: String,
    val checkedByDefault: Boolean = true,
    val safDocUri: Uri? = null
)

data class CleanerModuleScanResult(
    val moduleId: CleanerModuleId,
    val items: List<CleanerFoundItem>,
    val durationMs: Long
) {
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
    val defaultCheckedBytes: Long get() = items.filter { it.checkedByDefault }.sumOf { it.sizeBytes }
}

data class UnifiedCleanScanResult(
    val resultsByModule: Map<CleanerModuleId, CleanerModuleScanResult>,
    val totalDurationMs: Long,
    val organizeReadyCount: Int = 0,
    val organizeReadyBytes: Long = 0L
) {
    val totalItemCount: Int get() = resultsByModule.values.sumOf { it.items.size }
    val totalBytes: Long get() = resultsByModule.values.sumOf { it.totalBytes }
}

data class CleanerDeleteSummary(
    val deletedCount: Int,
    val freedBytes: Long
)

object SdMaidCleanerEngine {

    private data class CompiledCleanerRule(
        val rule: ActiveCleanerRule,
        val pathVariants: List<String>,
        val regexes: List<Regex>
    )

    // 源自 SD Maid SE AdvertisementFilter.kt 与主流国内广告 SDK 路径特征
    private val AD_DIR_NAMES = setOf(
        "ppy_cross", ".mologiq", ".adcenix",
        "applifiervideocache", "burstlyvideocache", "unityadsvideocache",
        "applifierimagecache", "burstlyimagecache", "unityadsimagecache",
        "__chartboost", ".chartboost", "adhub", ".goadsdk", ".goproduct",
        "bytedownload", "pangle_cache", "gdtdownload", "egdt", "mintegral", "sigmob"
    )

    // 源自 SD Maid SE EmptyDirectoryFilter.kt 的系统白名单保护目录（绝不误删）
    private val PROTECTED_DIRS = SmartFileOrganizer.PROTECTED_SYSTEM_DIR_NAMES + setOf(
        "Camera", "Photos", "Recordings", "Video", ".stfolder", ".nomedia",
        "WeiXin", "QQ_Images", "Screenshots", "files", "cache", "databases"
    )

    // 源自 SD Maid SE LogFilesFilter.kt 的数据库/浏览器保护后缀或目录片段
    private val PROTECTED_PATH_FRAGMENTS = listOf(
        ".indexeddb.leveldb", "app_chrome", "app_webview", "leveldb", "shared_proto_db",
        "backup/pending", "cache/recovery", ".gmy_vault"
    )

    private val NON_PACKAGE_TOP_DIRS = setOf(
        "dcim", "download", "downloads", "pictures", "movies", "music", "documents",
        "recordings", "ringtones", "alarms", "notifications", "podcasts", "audiobooks",
        "android", "tencent", "baidu", "baidunetdisk", "miui", "hyperos", "coloros",
        "vivo", "iqoo", "backup", "lost.dir", "documents", "ebooks", "fonts", "snapseed"
    )

    /**
     * 一键并发启动所有已启用的清理扫描模块：
     * 通过“单趟按一级目录多线程并发扫盘 + 并行 Android/data SAF/NativeFd 探测”达到毫秒级极速响应，
     * 并支持流式进度回调：每当某个模块率先扫完或发现文件/目录，实时回调更新对应卡片动画与数字！
     */
    suspend fun runUnifiedConcurrentScan(
        context: Context,
        enabledModules: Set<CleanerModuleId>,
        minAgeHours: Int = 0,
        rootDir: File = Environment.getExternalStorageDirectory(),
        onScanProgressDelta: (filesDelta: Int, dirsDelta: Int) -> Unit = { _, _ -> },
        onModuleCompleted: (CleanerModuleScanResult) -> Unit = {}
    ): UnifiedCleanScanResult = withContext(Dispatchers.IO) {
        val startAllMs = System.currentTimeMillis()
        val cutoffMs = if (minAgeHours > 0) System.currentTimeMillis() - minAgeHours * 3_600_000L else Long.MAX_VALUE

        val regularList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val appCacheList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val emptyDirList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val fragmentList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val apkList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val archiveList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val bigFileList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val adList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val corpseList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val thumbList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val logCrashList = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())

        val needRegular = CleanerModuleId.REGULAR_CLEAN in enabledModules
        val needAppClean = CleanerModuleId.APP_CLEAN in enabledModules
        val needEmptyDirs = CleanerModuleId.EMPTY_DIRS in enabledModules
        val needFragments = CleanerModuleId.FRAGMENT_CLEAN in enabledModules
        val needApk = CleanerModuleId.APK_CLEAN in enabledModules
        val needArchive = CleanerModuleId.ARCHIVE_CLEAN in enabledModules
        val needBigFiles = CleanerModuleId.BIG_FILES in enabledModules
        val needAd = CleanerModuleId.AD_CLEAN in enabledModules
        val needCorpse = CleanerModuleId.CORPSE_FINDER in enabledModules
        val needThumb = CleanerModuleId.THUMBNAIL_CLEAN in enabledModules
        val needLogCrash = CleanerModuleId.LOG_CRASH_CLEAN in enabledModules
        val needOrg = CleanerModuleId.FILE_TRANSFER_SORT in enabledModules

        val installedPkgs: Map<String, Long> = if (needApk || needCorpse || needAppClean) {
            queryInstalledPackageVersionMap(context)
        } else emptyMap()
        val exclusionPrefixes = CleanerRulesStore.loadActiveExclusionPrefixes(context)
        val compiledRules = if (needRegular) {
            CleanerRulesStore.loadActiveCleanerRules(context).map { rule ->
                CompiledCleanerRule(
                    rule = rule,
                    pathVariants = rule.paths.flatMap { p ->
                        CleanerRuleCodec.toComparablePathVariants(p, rootDir.absolutePath)
                    }.distinct(),
                    regexes = rule.regexPatterns.mapNotNull { pat ->
                        runCatching { Regex(pat, RegexOption.IGNORE_CASE) }.getOrNull()
                    }
                )
            }
        } else emptyList()

        val needDiskWalk = needRegular || needAppClean || needEmptyDirs || needFragments ||
            needApk || needArchive || needBigFiles || needAd || needCorpse || needThumb || needLogCrash

        coroutineScope {
            // 1. 独立并发任务 A：Android/data + StorageStatsManager 真实应用缓存与残留（通常比全盘慢/快不一，先完先亮数字）
            val safJob = if (needAppClean || needCorpse) {
                async(Dispatchers.IO) {
                    scanAndroidDataViaSafOrDirect(
                        context = context,
                        rootDir = rootDir,
                        installedPkgs = installedPkgs,
                        needAppClean = needAppClean,
                        needCorpse = needCorpse,
                        appCacheList = appCacheList,
                        corpseList = corpseList
                    )
                    if (needAppClean) {
                        val appRes = CleanerModuleScanResult(
                            moduleId = CleanerModuleId.APP_CLEAN,
                            items = appCacheList.sortedByDescending { it.sizeBytes },
                            durationMs = (System.currentTimeMillis() - startAllMs).coerceAtLeast(1L)
                        )
                        onModuleCompleted(appRes)
                    }
                }
            } else null

            // 1.5 独立并发任务 A2：规则管理/工坊/规则工厂启用规则直达+SAF穿透执行
            val customRuleJob = if (needRegular && compiledRules.isNotEmpty()) {
                async(Dispatchers.IO) {
                    scanCustomRulesViaDirectOrSaf(
                        context = context,
                        rootDir = rootDir,
                        compiledRules = compiledRules,
                        exclusionPrefixes = exclusionPrefixes,
                        regularList = regularList
                    )
                }
            } else null

            // 2. 独立并发任务 B：全盘顶层目录并发扫描（各模块扫描中实时递增文件/目录计数）
            val walkJob = if (needDiskWalk) {
                async(Dispatchers.IO) {
                    val topChildren = rootDir.listFiles().orEmpty().toList()
                    val sem = Semaphore(6)
                    topChildren.map { top ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val topNameLower = top.name.lowercase(Locale.US)
                                if (topNameLower == "proc" || topNameLower == "sys") return@withPermit
                                onScanProgressDelta(if (top.isFile) 1 else 0, if (top.isDirectory) 1 else 0)
                                if (exclusionPrefixes.any { top.absolutePath.lowercase(Locale.US).startsWith(it) || top.absolutePath.lowercase(Locale.US).contains(it) }) {
                                    return@withPermit
                                }
                                if (topNameLower == "android") {
                                    val mediaSub = File(top, "media")
                                    if (mediaSub.exists()) {
                                        scanRecursive(
                                            dir = mediaSub,
                                            rootDir = rootDir,
                                            isTopChild = false,
                                            depth = 1,
                                            cutoffMs = cutoffMs,
                                            context = context,
                                            installedPkgs = installedPkgs,
                                            exclusionPrefixes = exclusionPrefixes,
                                            compiledRules = compiledRules,
                                            needRegular = needRegular,
                                            needAppClean = needAppClean,
                                            needEmptyDirs = false,
                                            needFragments = needFragments,
                                            needApk = needApk,
                                            needArchive = needArchive,
                                            needBigFiles = needBigFiles,
                                            needAd = needAd,
                                            needThumb = needThumb,
                                            needLogCrash = needLogCrash,
                                            regularList = regularList,
                                            appCacheList = appCacheList,
                                            emptyDirList = emptyDirList,
                                            fragmentList = fragmentList,
                                            apkList = apkList,
                                            archiveList = archiveList,
                                            bigFileList = bigFileList,
                                            adList = adList,
                                            thumbList = thumbList,
                                            logCrashList = logCrashList,
                                            onProgressDelta = onScanProgressDelta
                                        )
                                    }
                                    return@withPermit
                                }

                                if (needCorpse && top.isDirectory && looksLikePackageName(top.name) && top.name !in installedPkgs) {
                                    val sz = estimateDirSize(top, maxDepth = 4)
                                    corpseList.add(
                                        CleanerFoundItem(
                                            id = "corpse_${top.absolutePath}",
                                            moduleId = CleanerModuleId.CORPSE_FINDER,
                                            name = top.name,
                                            path = top.absolutePath,
                                            sizeBytes = sz,
                                            isDirectory = true,
                                            reason = "已卸载应用孤立残留目录",
                                            checkedByDefault = true
                                        )
                                    )
                                }

                                if (top.isDirectory) {
                                    scanRecursive(
                                        dir = top,
                                        rootDir = rootDir,
                                        isTopChild = true,
                                        depth = 1,
                                        cutoffMs = cutoffMs,
                                        context = context,
                                        installedPkgs = installedPkgs,
                                        exclusionPrefixes = exclusionPrefixes,
                                        compiledRules = compiledRules,
                                        needRegular = needRegular,
                                        needAppClean = needAppClean,
                                        needEmptyDirs = needEmptyDirs,
                                        needFragments = needFragments,
                                        needApk = needApk,
                                        needArchive = needArchive,
                                        needBigFiles = needBigFiles,
                                        needAd = needAd,
                                        needThumb = needThumb,
                                        needLogCrash = needLogCrash,
                                        regularList = regularList,
                                        appCacheList = appCacheList,
                                        emptyDirList = emptyDirList,
                                        fragmentList = fragmentList,
                                        apkList = apkList,
                                        archiveList = archiveList,
                                        bigFileList = bigFileList,
                                        adList = adList,
                                        thumbList = thumbList,
                                        logCrashList = logCrashList,
                                        onProgressDelta = onScanProgressDelta
                                    )
                                } else {
                                    classifySingleFile(
                                        file = top,
                                        cutoffMs = cutoffMs,
                                        context = context,
                                        installedPkgs = installedPkgs,
                                        exclusionPrefixes = exclusionPrefixes,
                                        needRegular = needRegular,
                                        needFragments = needFragments,
                                        needApk = needApk,
                                        needArchive = needArchive,
                                        needBigFiles = needBigFiles,
                                        needLogCrash = needLogCrash,
                                        regularList = regularList,
                                        fragmentList = fragmentList,
                                        apkList = apkList,
                                        archiveList = archiveList,
                                        bigFileList = bigFileList,
                                        logCrashList = logCrashList
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
            } else null

            // 3. 独立并发任务 C：Download 智能文件转移整理预览（秒完先亮）
            val orgJob = if (needOrg) {
                async(Dispatchers.IO) {
                    val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val plan = SmartFileOrganizer(context).buildDirectoryOrganizePlan(dlDir)
                    val orgItems = plan.actions.map { act ->
                        CleanerFoundItem(
                            id = "org_${act.sourcePath}",
                            moduleId = CleanerModuleId.FILE_TRANSFER_SORT,
                            name = File(act.sourcePath).name,
                            path = act.sourcePath,
                            sizeBytes = act.fileSize,
                            reason = "归档至 ${act.reasonCategory}",
                            checkedByDefault = false
                        )
                    }
                    onModuleCompleted(
                        CleanerModuleScanResult(
                            moduleId = CleanerModuleId.FILE_TRANSFER_SORT,
                            items = orgItems,
                            durationMs = (System.currentTimeMillis() - startAllMs).coerceAtLeast(1L)
                        )
                    )
                    plan
                }
            } else null

            // 4. 独立并发任务 D：重复文件去重（若已启用）
            val dupJob = if (CleanerModuleId.DUPLICATE_CLEAN in enabledModules) {
                async(Dispatchers.IO) {
                    val dups = SmartFileOrganizer(context).findDuplicateFileGroups(rootDir)
                        .flatMap { grp ->
                            val origName = grp.files.firstOrNull()?.name ?: "原文件"
                            grp.files.drop(1).map { dup ->
                                CleanerFoundItem(
                                    id = "dup_${dup.path}",
                                    moduleId = CleanerModuleId.DUPLICATE_CLEAN,
                                    name = dup.name,
                                    path = dup.path,
                                    sizeBytes = dup.sizeBytes,
                                    reason = "重复副本（保留最早原件: $origName）",
                                    checkedByDefault = true
                                )
                            }
                        }
                    onModuleCompleted(
                        CleanerModuleScanResult(
                            moduleId = CleanerModuleId.DUPLICATE_CLEAN,
                            items = dups,
                            durationMs = (System.currentTimeMillis() - startAllMs).coerceAtLeast(1L)
                        )
                    )
                    dups
                }
            } else null

            walkJob?.await()
            safJob?.await()
            customRuleJob?.await()
            val orgPlan = orgJob?.await()
            val dupItems = dupJob?.await().orEmpty()

            val totalMs = (System.currentTimeMillis() - startAllMs).coerceAtLeast(1L)
            val resultMap = linkedMapOf<CleanerModuleId, CleanerModuleScanResult>()

            fun putAndNotify(id: CleanerModuleId, items: List<CleanerFoundItem>, emitNow: Boolean = true) {
                if (id in enabledModules) {
                    val res = CleanerModuleScanResult(
                        moduleId = id,
                        items = items.sortedByDescending { it.sizeBytes },
                        durationMs = totalMs
                    )
                    resultMap[id] = res
                    if (emitNow) onModuleCompleted(res)
                }
            }

            putAndNotify(CleanerModuleId.EMPTY_DIRS, emptyDirList)
            putAndNotify(CleanerModuleId.APK_CLEAN, apkList)
            putAndNotify(CleanerModuleId.ARCHIVE_CLEAN, archiveList)
            putAndNotify(CleanerModuleId.BIG_FILES, bigFileList)
            putAndNotify(CleanerModuleId.REGULAR_CLEAN, regularList.distinctBy { it.path.lowercase(Locale.US) })
            putAndNotify(CleanerModuleId.FRAGMENT_CLEAN, fragmentList)
            putAndNotify(CleanerModuleId.APP_CLEAN, appCacheList, emitNow = true)
            putAndNotify(CleanerModuleId.AD_CLEAN, adList)
            putAndNotify(CleanerModuleId.CORPSE_FINDER, corpseList)
            putAndNotify(CleanerModuleId.DUPLICATE_CLEAN, dupItems, emitNow = false)
            putAndNotify(CleanerModuleId.THUMBNAIL_CLEAN, thumbList)
            putAndNotify(CleanerModuleId.LOG_CRASH_CLEAN, logCrashList)

            UnifiedCleanScanResult(
                resultsByModule = resultMap,
                totalDurationMs = totalMs,
                organizeReadyCount = orgPlan?.actions?.size ?: 0,
                organizeReadyBytes = orgPlan?.totalBytesAffected ?: 0L
            )
        }
    }

    private fun scanRecursive(
        dir: File,
        rootDir: File,
        isTopChild: Boolean,
        depth: Int,
        cutoffMs: Long,
        context: Context,
        installedPkgs: Map<String, Long>,
        exclusionPrefixes: List<String>,
        compiledRules: List<CompiledCleanerRule>,
        needRegular: Boolean,
        needAppClean: Boolean,
        needEmptyDirs: Boolean,
        needFragments: Boolean,
        needApk: Boolean,
        needArchive: Boolean,
        needBigFiles: Boolean,
        needAd: Boolean,
        needThumb: Boolean,
        needLogCrash: Boolean,
        regularList: MutableList<CleanerFoundItem>,
        appCacheList: MutableList<CleanerFoundItem>,
        emptyDirList: MutableList<CleanerFoundItem>,
        fragmentList: MutableList<CleanerFoundItem>,
        apkList: MutableList<CleanerFoundItem>,
        archiveList: MutableList<CleanerFoundItem>,
        bigFileList: MutableList<CleanerFoundItem>,
        adList: MutableList<CleanerFoundItem>,
        thumbList: MutableList<CleanerFoundItem>,
        logCrashList: MutableList<CleanerFoundItem>,
        onProgressDelta: (Int, Int) -> Unit = { _, _ -> }
    ): Boolean {
        if (depth > 12) return false
        val nameLower = dir.name.lowercase(Locale.US)
        val pathLower = dir.absolutePath.lowercase(Locale.US)

        if (PROTECTED_PATH_FRAGMENTS.any { pathLower.contains(it) }) return false
        if (exclusionPrefixes.any { pathLower.startsWith(it) || pathLower.contains(it) }) return false

        // 0. 规则管理 / 规则工坊 / 规则工厂启用多路径+正则规则匹配
        if (needRegular && compiledRules.isNotEmpty()) {
            val matchedRule = compiledRules.firstOrNull { cr ->
                cr.pathVariants.any { variant -> pathLower == variant || pathLower.endsWith(variant) }
            }
            if (matchedRule != null) {
                val noticeTag = if (matchedRule.rule.noticeLevel > 0) " · 提醒Lv.${matchedRule.rule.noticeLevel}" else ""
                val defaultCheck = matchedRule.rule.noticeLevel == 0
                if (matchedRule.regexes.isEmpty()) {
                    val sz = estimateDirSize(dir, maxDepth = 4)
                    if (sz > 0L) {
                        regularList.add(
                            CleanerFoundItem(
                                id = "rule_${matchedRule.rule.id}_${dir.absolutePath}",
                                moduleId = CleanerModuleId.REGULAR_CLEAN,
                                name = dir.name,
                                path = dir.absolutePath,
                                sizeBytes = sz,
                                isDirectory = true,
                                reason = "${matchedRule.rule.name}$noticeTag",
                                checkedByDefault = defaultCheck
                            )
                        )
                    }
                    return false
                } else {
                    collectRegexMatchingFiles(
                        dir = dir,
                        compiledRule = matchedRule,
                        exclusionPrefixes = exclusionPrefixes,
                        regularList = regularList
                    )
                    return false
                }
            }
        }

        // 1. SD Maid SE 广告目录整目录命中
        if (needAd && (nameLower in AD_DIR_NAMES || nameLower.startsWith(".mobvista"))) {
            val sz = estimateDirSize(dir, maxDepth = 4)
            if (sz > 0L) {
                adList.add(
                    CleanerFoundItem(
                        id = "ad_${dir.absolutePath}",
                        moduleId = CleanerModuleId.AD_CLEAN,
                        name = "${dir.name} (广告缓存)",
                        path = dir.absolutePath,
                        sizeBytes = sz,
                        isDirectory = true,
                        reason = "SD Maid SE 广告 SDK 缓存目录"
                    )
                )
            }
            return false
        }

        // 2. 缩略图目录命中 (.thumbnails)
        if (nameLower == ".thumbnails") {
            val sz = estimateDirSize(dir, maxDepth = 4)
            if (sz > 0L) {
                val targetList = if (needThumb) thumbList else if (needFragments) fragmentList else null
                val targetMod = if (needThumb) CleanerModuleId.THUMBNAIL_CLEAN else CleanerModuleId.FRAGMENT_CLEAN
                targetList?.add(
                    CleanerFoundItem(
                        id = "thumb_${dir.absolutePath}",
                        moduleId = targetMod,
                        name = "${dir.parentFile?.name ?: ""}/.thumbnails",
                        path = dir.absolutePath,
                        sizeBytes = sz,
                        isDirectory = true,
                        reason = "系统相册/应用缩略图缓存库"
                    )
                )
            }
            return false
        }

        // 3. LOST.DIR / 回收临时目录命中 (SD Maid SE LostDirFilter / TrashedFilter)
        if (needRegular && (nameLower == "lost.dir" || nameLower == ".trash" || nameLower.startsWith(".trash-"))) {
            val sz = estimateDirSize(dir, maxDepth = 4)
            if (sz > 0L) {
                regularList.add(
                    CleanerFoundItem(
                        id = "reg_${dir.absolutePath}",
                        moduleId = CleanerModuleId.REGULAR_CLEAN,
                        name = dir.name,
                        path = dir.absolutePath,
                        sizeBytes = sz,
                        isDirectory = true,
                        reason = "系统异常恢复/临时回收目录"
                    )
                )
            }
            return false
        }

        // 4. 微信/QQ 公开媒体缓存目录（若启用应用清理）
        if (needAppClean && (nameLower == "cache" || nameLower == "temp" || nameLower == "xlog") &&
            (pathLower.contains("micromsg") || pathLower.contains("tencent") || pathLower.contains("/android/media/"))
        ) {
            val sz = estimateDirSize(dir, maxDepth = 4)
            if (sz > 4096L) {
                appCacheList.add(
                    CleanerFoundItem(
                        id = "app_${dir.absolutePath}",
                        moduleId = CleanerModuleId.APP_CLEAN,
                        name = "${dir.parentFile?.name ?: "应用"}/${dir.name}",
                        path = dir.absolutePath,
                        sizeBytes = sz,
                        isDirectory = true,
                        reason = "应用媒体/日志/聊天缓存目录"
                    )
                )
            }
            return false
        }

        val children = dir.listFiles() ?: return false
        var localFiles = 0
        var localDirs = 0
        for (c in children) {
            if (c.isDirectory) localDirs++ else localFiles++
        }
        if (localFiles > 0 || localDirs > 0) {
            onProgressDelta(localFiles, localDirs)
        }
        if (children.isEmpty()) {
            if (needEmptyDirs && !(isTopChild && dir.name in PROTECTED_DIRS) && dir.name !in PROTECTED_DIRS) {
                emptyDirList.add(
                    CleanerFoundItem(
                        id = "empty_${dir.absolutePath}",
                        moduleId = CleanerModuleId.EMPTY_DIRS,
                        name = dir.name,
                        path = dir.absolutePath,
                        sizeBytes = 0L,
                        isDirectory = true,
                        reason = "无子项空文件夹"
                    )
                )
                return true
            }
            return false
        }

        var allChildrenWereEmptyDirs = true
        for (child in children) {
            if (child.isDirectory) {
                val subWasEmpty = scanRecursive(
                    dir = child,
                    rootDir = rootDir,
                    isTopChild = false,
                    depth = depth + 1,
                    cutoffMs = cutoffMs,
                    context = context,
                    installedPkgs = installedPkgs,
                    exclusionPrefixes = exclusionPrefixes,
                    compiledRules = compiledRules,
                    needRegular = needRegular,
                    needAppClean = needAppClean,
                    needEmptyDirs = needEmptyDirs,
                    needFragments = needFragments,
                    needApk = needApk,
                    needArchive = needArchive,
                    needBigFiles = needBigFiles,
                    needAd = needAd,
                    needThumb = needThumb,
                    needLogCrash = needLogCrash,
                    regularList = regularList,
                    appCacheList = appCacheList,
                    emptyDirList = emptyDirList,
                    fragmentList = fragmentList,
                    apkList = apkList,
                    archiveList = archiveList,
                    bigFileList = bigFileList,
                    adList = adList,
                    thumbList = thumbList,
                    logCrashList = logCrashList,
                    onProgressDelta = onProgressDelta
                )
                if (!subWasEmpty) allChildrenWereEmptyDirs = false
            } else {
                allChildrenWereEmptyDirs = false
                classifySingleFile(
                    file = child,
                    cutoffMs = cutoffMs,
                    context = context,
                    installedPkgs = installedPkgs,
                    exclusionPrefixes = exclusionPrefixes,
                    needRegular = needRegular,
                    needFragments = needFragments,
                    needApk = needApk,
                    needArchive = needArchive,
                    needBigFiles = needBigFiles,
                    needLogCrash = needLogCrash,
                    regularList = regularList,
                    fragmentList = fragmentList,
                    apkList = apkList,
                    archiveList = archiveList,
                    bigFileList = bigFileList,
                    logCrashList = logCrashList
                )
            }
        }

        // 若所有子目录均为空且无文件，则当前目录也可安全归为空文件夹链条
        if (needEmptyDirs && allChildrenWereEmptyDirs && !(isTopChild && dir.name in PROTECTED_DIRS) && dir.name !in PROTECTED_DIRS) {
            emptyDirList.add(
                CleanerFoundItem(
                    id = "empty_${dir.absolutePath}",
                    moduleId = CleanerModuleId.EMPTY_DIRS,
                    name = dir.name,
                    path = dir.absolutePath,
                    sizeBytes = 0L,
                    isDirectory = true,
                    reason = "嵌套空文件夹",
                    checkedByDefault = true
                )
            )
            return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun classifySingleFile(
        file: File,
        cutoffMs: Long,
        context: Context,
        installedPkgs: Map<String, Long>,
        exclusionPrefixes: List<String>,
        needRegular: Boolean,
        needFragments: Boolean,
        needApk: Boolean,
        needArchive: Boolean,
        needBigFiles: Boolean,
        needLogCrash: Boolean,
        regularList: MutableList<CleanerFoundItem>,
        fragmentList: MutableList<CleanerFoundItem>,
        apkList: MutableList<CleanerFoundItem>,
        archiveList: MutableList<CleanerFoundItem>,
        bigFileList: MutableList<CleanerFoundItem>,
        logCrashList: MutableList<CleanerFoundItem>
    ) {
        val lastMod = file.lastModified()
        if (cutoffMs < Long.MAX_VALUE && lastMod > cutoffMs) return

        val name = file.name
        val nameLower = name.lowercase(Locale.US)
        val ext = file.extension.lowercase(Locale.US)
        val len = file.length()
        val pathLower = file.absolutePath.lowercase(Locale.US)
        if (exclusionPrefixes.any { pathLower.startsWith(it) || pathLower.contains(it) }) return

        // 0. 超大体积文件收集 (>= 50MB，不阻止继续归类，默认不勾选防误删)
        if (needBigFiles && len >= 50L * 1024L * 1024L) {
            bigFileList.add(
                CleanerFoundItem(
                    id = "big_${file.absolutePath}",
                    moduleId = CleanerModuleId.BIG_FILES,
                    name = name,
                    path = file.absolutePath,
                    sizeBytes = len,
                    reason = "超大文件 (${ext.uppercase(Locale.US).ifBlank { "FILE" }})",
                    checkedByDefault = false
                )
            )
        }

        // 0.5 压缩包归类检测 (与 APK 完全分离显示)
        if (needArchive && ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "cab", "iso", "jar", "z")) {
            archiveList.add(
                CleanerFoundItem(
                    id = "arc_${file.absolutePath}",
                    moduleId = CleanerModuleId.ARCHIVE_CLEAN,
                    name = name,
                    path = file.absolutePath,
                    sizeBytes = len,
                    reason = "${ext.uppercase(Locale.US)} 压缩包归档文件",
                    checkedByDefault = false
                )
            )
            return
        }

        // 1. APK 安装包检测 (SuperfluousApksFilter)
        if (needApk && ext == "apk") {
            runCatching {
                val pm = context.packageManager
                val pkgInfo = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    pm.getPackageArchiveInfo(file.absolutePath, 0)
                }
                if (pkgInfo == null) {
                    apkList.add(
                        CleanerFoundItem(
                            id = "apk_${file.absolutePath}",
                            moduleId = CleanerModuleId.APK_CLEAN,
                            name = name,
                            path = file.absolutePath,
                            sizeBytes = len,
                            reason = "损坏/无法解析的 APK 安装包",
                            checkedByDefault = true
                        )
                    )
                } else {
                    val apkVer = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                        pkgInfo.longVersionCode
                    } else {
                        pkgInfo.versionCode.toLong()
                    }
                    val installedVer = installedPkgs[pkgInfo.packageName]
                    val redundant = installedVer != null && apkVer <= installedVer
                    apkList.add(
                        CleanerFoundItem(
                            id = "apk_${file.absolutePath}",
                            moduleId = CleanerModuleId.APK_CLEAN,
                            name = name,
                            path = file.absolutePath,
                            sizeBytes = len,
                            reason = when {
                                redundant -> "已安装冗余安装包 (${pkgInfo.versionName ?: "v$apkVer"})"
                                installedVer != null -> "新版安装包 (本地已装旧版，请确认)"
                                else -> "未安装的安装包文件"
                            },
                            checkedByDefault = redundant
                        )
                    )
                }
            }
            return
        }

        // 2. 日志与崩溃转储文件 (LogFilesFilter / AnrFilter / TombstonesFilter)
        val isLogOrCrash = nameLower.endsWith(".log") ||
            nameLower.endsWith(".xlog") ||
            nameLower.endsWith(".hprof") ||
            nameLower.startsWith("tombstone_") ||
            nameLower.startsWith("anr_") ||
            nameLower.startsWith("crash_") ||
            (pathLower.contains("dropbox") && (nameLower.endsWith(".txt") || nameLower.endsWith(".gz")))
        if (isLogCrashMatch(isLogOrCrash, needLogCrash, needRegular)) {
            val targetMod = if (needLogCrash) CleanerModuleId.LOG_CRASH_CLEAN else CleanerModuleId.REGULAR_CLEAN
            val targetList = if (needLogCrash) logCrashList else regularList
            targetList.add(
                CleanerFoundItem(
                    id = "log_${file.absolutePath}",
                    moduleId = targetMod,
                    name = name,
                    path = file.absolutePath,
                    sizeBytes = len,
                    reason = if (nameLower.endsWith(".hprof") || nameLower.startsWith("tombstone_")) "崩溃转储/堆栈文件" else "运行日志文件"
                )
            )
            return
        }

        // 3. 常规清理：SD Maid SE TempFiles / MacFiles / WindowsFiles / Cache 临时文件
        val isRegularJunk = nameLower.endsWith(".tmp") ||
            nameLower.endsWith(".temp") ||
            nameLower == ".mmsyscache" ||
            nameLower == ".ds_store" ||
            nameLower == "thumbs.db" ||
            nameLower == "desktop.ini" ||
            nameLower.startsWith("._") ||
            nameLower.startsWith("sdm_write_test-")
        if (needRegular && isRegularJunk) {
            regularList.add(
                CleanerFoundItem(
                    id = "reg_${file.absolutePath}",
                    moduleId = CleanerModuleId.REGULAR_CLEAN,
                    name = name,
                    path = file.absolutePath,
                    sizeBytes = len,
                    reason = "临时缓存 / 跨平台残留索引文件"
                )
            )
            return
        }

        // 4. 碎片文件：.tmpt（应用/下载遗留临时数据文件）/ 0 字节废文件（避开 .nomedia）/ .bak / .chk / .dmp / 断传下载碎片
        if (needFragments) {
            val isTmpt = nameLower.endsWith(".tmpt")
            val isFrag = isTmpt ||
                (len == 0L && nameLower != ".nomedia" && !name.startsWith(".")) ||
                nameLower.endsWith(".chk") ||
                nameLower.endsWith(".dmp") ||
                nameLower.endsWith(".bak") ||
                nameLower.endsWith(".crdownload") ||
                nameLower.endsWith(".part") ||
                nameLower.endsWith(".downloading")
            if (isFrag) {
                fragmentList.add(
                    CleanerFoundItem(
                        id = "frag_${file.absolutePath}",
                        moduleId = CleanerModuleId.FRAGMENT_CLEAN,
                        name = name,
                        path = file.absolutePath,
                        sizeBytes = len,
                        reason = when {
                            isTmpt -> "应用/下载遗留临时碎片 (.tmpt)"
                            len == 0L -> "0 字节空碎片文件"
                            else -> "未完成下载/备份碎片"
                        }
                    )
                )
            }
        }
    }

    private fun isLogCrashMatch(matched: Boolean, needLogCrash: Boolean, needRegular: Boolean): Boolean =
        matched && (needLogCrash || needRegular)

    private fun collectRegexMatchingFiles(
        dir: File,
        compiledRule: CompiledCleanerRule,
        exclusionPrefixes: List<String>,
        regularList: MutableList<CleanerFoundItem>,
        depth: Int = 0
    ) {
        if (depth > 4) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        val noticeTag = if (compiledRule.rule.noticeLevel > 0) " · 提醒Lv.${compiledRule.rule.noticeLevel}" else ""
        val defaultCheck = compiledRule.rule.noticeLevel == 0
        for (child in children) {
            val childLower = child.absolutePath.lowercase(Locale.US)
            if (exclusionPrefixes.any { childLower.startsWith(it) || childLower.contains(it) }) continue
            if (child.isDirectory) {
                collectRegexMatchingFiles(child, compiledRule, exclusionPrefixes, regularList, depth + 1)
            } else {
                val hit = compiledRule.regexes.any { rx ->
                    rx.containsMatchIn(child.name) || rx.containsMatchIn(child.absolutePath)
                }
                if (hit) {
                    regularList.add(
                        CleanerFoundItem(
                            id = "rule_rx_${compiledRule.rule.id}_${child.absolutePath}",
                            moduleId = CleanerModuleId.REGULAR_CLEAN,
                            name = child.name,
                            path = child.absolutePath,
                            sizeBytes = child.length().coerceAtLeast(0L),
                            isDirectory = false,
                            reason = "${compiledRule.rule.name} (正则匹配)$noticeTag",
                            checkedByDefault = defaultCheck
                        )
                    )
                }
            }
        }
    }

    /**
     * 显式执行规则管理/规则工坊/规则工厂中配置的规则（覆盖 /Android/data 等跳过目录及直达绝对路径+正则规则）
     */
    private fun scanCustomRulesViaDirectOrSaf(
        context: Context,
        rootDir: File,
        compiledRules: List<CompiledCleanerRule>,
        exclusionPrefixes: List<String>,
        regularList: MutableList<CleanerFoundItem>
    ) {
        val resolver = context.contentResolver
        val mtTreeUri = CleanerRuleCodec.findPersistedAndroidTreeUri(context)
        val seenPaths = HashSet<String>()

        fun mapLocalFile(raw: String): File {
            val clean = CleanerRuleCodec.normalizeRawPath(raw)
            return when {
                clean.startsWith("/storage/emulated/0/") -> File(rootDir, clean.removePrefix("/storage/emulated/0/"))
                clean.startsWith("/sdcard/") -> File(rootDir, clean.removePrefix("/sdcard/"))
                clean.startsWith(rootDir.absolutePath) -> File(clean)
                clean.startsWith("/") -> File(rootDir, clean.drop(1))
                else -> File(rootDir, clean)
            }
        }

        for (cr in compiledRules) {
            val noticeTag = if (cr.rule.noticeLevel > 0) " · 提醒Lv.${cr.rule.noticeLevel}" else ""
            val defaultCheck = cr.rule.noticeLevel == 0
            for (rawPath in cr.rule.paths) {
                val normKey = rawPath.lowercase(Locale.US)
                if (!seenPaths.add(normKey)) continue
                if (exclusionPrefixes.any { normKey.startsWith(it) || normKey.contains(it) }) continue

                val localFile = mapLocalFile(rawPath)
                if (localFile.exists() && localFile.canRead()) {
                    if (localFile.isFile) {
                        val hit = cr.regexes.isEmpty() || cr.regexes.any {
                            it.containsMatchIn(localFile.name) || it.containsMatchIn(localFile.absolutePath)
                        }
                        if (hit) {
                            regularList.add(
                                CleanerFoundItem(
                                    id = "rule_direct_${cr.rule.id}_${localFile.absolutePath}",
                                    moduleId = CleanerModuleId.REGULAR_CLEAN,
                                    name = localFile.name,
                                    path = localFile.absolutePath,
                                    sizeBytes = localFile.length().coerceAtLeast(0L),
                                    isDirectory = false,
                                    reason = "${cr.rule.name}$noticeTag",
                                    checkedByDefault = defaultCheck
                                )
                            )
                        }
                    } else if (cr.regexes.isEmpty()) {
                        val sz = estimateDirSize(localFile, maxDepth = 4)
                        if (sz > 0L) {
                            regularList.add(
                                CleanerFoundItem(
                                    id = "rule_direct_${cr.rule.id}_${localFile.absolutePath}",
                                    moduleId = CleanerModuleId.REGULAR_CLEAN,
                                    name = localFile.name,
                                    path = localFile.absolutePath,
                                    sizeBytes = sz,
                                    isDirectory = true,
                                    reason = "${cr.rule.name}$noticeTag",
                                    checkedByDefault = defaultCheck
                                )
                            )
                        }
                    } else {
                        collectRegexMatchingFiles(localFile, cr, exclusionPrefixes, regularList)
                    }
                } else if (mtTreeUri != null) {
                    val rel = CleanerRuleCodec.toRelativeAndroidSubpath(rawPath, rootDir.absolutePath)
                    if (rel != null && rel.lowercase(Locale.US).startsWith("android/")) {
                        val zwRel = "\u200b$rel"
                        val docId = "primary:$zwRel"
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, docId)
                        runCatching {
                            resolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                                val entries = NativeDirFdReader.listDir(pfd)
                                if (entries.isNotEmpty()) {
                                    val metaProj = arrayOf(DocumentsContract.Document.COLUMN_SIZE)
                                    if (cr.regexes.isEmpty()) {
                                        var sampleBytes = 0L
                                        entries.filter { !it.isDirectory }.take(20).forEach { e ->
                                            val cUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "$docId/${e.name}")
                                            runCatching {
                                                resolver.query(cUri, metaProj, null, null, null)?.use { c ->
                                                    if (c.moveToFirst()) sampleBytes += c.getLong(0).coerceAtLeast(0L)
                                                }
                                            }
                                        }
                                        regularList.add(
                                            CleanerFoundItem(
                                                id = "rule_saf_${cr.rule.id}_$rawPath",
                                                moduleId = CleanerModuleId.REGULAR_CLEAN,
                                                name = "${localFile.name} (${entries.size}项)",
                                                path = localFile.absolutePath,
                                                sizeBytes = sampleBytes,
                                                isDirectory = true,
                                                reason = "${cr.rule.name} (SAF 穿透)$noticeTag",
                                                checkedByDefault = defaultCheck,
                                                safDocUri = docUri
                                            )
                                        )
                                    } else {
                                        entries.filter { !it.isDirectory }.forEach { e ->
                                            if (cr.regexes.any { it.containsMatchIn(e.name) }) {
                                                val cUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "$docId/${e.name}")
                                                var sz = 0L
                                                runCatching {
                                                    resolver.query(cUri, metaProj, null, null, null)?.use { c ->
                                                        if (c.moveToFirst()) sz = c.getLong(0).coerceAtLeast(0L)
                                                    }
                                                }
                                                regularList.add(
                                                    CleanerFoundItem(
                                                        id = "rule_saf_rx_${cr.rule.id}_${e.name}",
                                                        moduleId = CleanerModuleId.REGULAR_CLEAN,
                                                        name = e.name,
                                                        path = "${localFile.absolutePath}/${e.name}",
                                                        sizeBytes = sz,
                                                        isDirectory = false,
                                                        reason = "${cr.rule.name} (SAF正则)$noticeTag",
                                                        checkedByDefault = defaultCheck,
                                                        safDocUri = cUri
                                                    )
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
        }
    }

    /**
     * 结合直接访问与已授权 SAF (`primary:\u200bAndroid` + `NativeDirFdReader`)，扫描 `Android/data` 下应用缓存与卸载残留。
     */
    private fun scanAndroidDataViaSafOrDirect(
        context: Context,
        rootDir: File,
        installedPkgs: Map<String, Long>,
        needAppClean: Boolean,
        needCorpse: Boolean,
        appCacheList: MutableList<CleanerFoundItem>,
        corpseList: MutableList<CleanerFoundItem>
    ) {
        val resolver = context.contentResolver
        val mtTreeUri = runCatching {
            resolver.persistedUriPermissions
                .firstOrNull { it.isReadPermission && it.uri.toString().contains("%E2%80%8BAndroid") }
                ?.uri
        }.getOrNull()

        val dataRoot = File(rootDir, "Android/data")
        val obbRoot = File(rootDir, "Android/obb")

        // A. 直接文件可读通道（Android 10 / Root / Shizuku 挂载等场景）
        if (dataRoot.exists() && dataRoot.canRead()) {
            dataRoot.listFiles()?.forEach { pkgDir ->
                if (!pkgDir.isDirectory || !looksLikePackageName(pkgDir.name)) return@forEach
                if (needCorpse && pkgDir.name !in installedPkgs) {
                    val sz = estimateDirSize(pkgDir, maxDepth = 4)
                    corpseList.add(
                        CleanerFoundItem(
                            id = "corpse_data_${pkgDir.name}",
                            moduleId = CleanerModuleId.CORPSE_FINDER,
                            name = "Android/data/${pkgDir.name}",
                            path = pkgDir.absolutePath,
                            sizeBytes = sz,
                            isDirectory = true,
                            reason = "已卸载应用的 Android/data 残留"
                        )
                    )
                } else if (needAppClean) {
                    val cacheDir = File(pkgDir, "cache")
                    if (cacheDir.exists() && cacheDir.isDirectory) {
                        val sz = estimateDirSize(cacheDir, maxDepth = 4)
                        if (sz > 8192L) {
                            appCacheList.add(
                                CleanerFoundItem(
                                    id = "app_cache_${pkgDir.name}",
                                    moduleId = CleanerModuleId.APP_CLEAN,
                                    name = "${pkgDir.name}/cache",
                                    path = cacheDir.absolutePath,
                                    sizeBytes = sz,
                                    isDirectory = true,
                                    reason = "应用私有外部缓存目录"
                                )
                            )
                        }
                    }
                }
            }
        } else if (mtTreeUri != null && needAppClean) {
            // B. 已授权 SAF (%E2%80%8BAndroid) + NativeDirFdReader 零弹窗直读各包 cache 顶层大块缓存文件
            val candidatePkgs = installedPkgs.keys.take(40)
            for (pkg in candidatePkgs) {
                val cacheDocId = "primary:\u200bAndroid/data/$pkg/cache"
                val cacheUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, cacheDocId)
                runCatching {
                    resolver.openFileDescriptor(cacheUri, "r")?.use { pfd ->
                        val entries = NativeDirFdReader.listDir(pfd)
                        if (entries.isNotEmpty()) {
                            // 取前几个子节点测算大小（快速采样，不阻塞 UI）
                            var sampleBytes = 0L
                            val metaProj = arrayOf(DocumentsContract.Document.COLUMN_SIZE)
                            entries.take(15).forEach { e ->
                                if (!e.isDirectory) {
                                    val cUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "$cacheDocId/${e.name}")
                                    runCatching {
                                        resolver.query(cUri, metaProj, null, null, null)?.use { c ->
                                            if (c.moveToFirst()) sampleBytes += c.getLong(0).coerceAtLeast(0L)
                                        }
                                    }
                                }
                            }
                            if (sampleBytes > 16 * 1024L) {
                                appCacheList.add(
                                    CleanerFoundItem(
                                        id = "saf_cache_$pkg",
                                        moduleId = CleanerModuleId.APP_CLEAN,
                                        name = "$pkg/cache (${entries.size}项)",
                                        path = "${rootDir.absolutePath}/Android/data/$pkg/cache",
                                        sizeBytes = sampleBytes,
                                        isDirectory = true,
                                        reason = "SAF 穿透探测 · 应用外置缓存",
                                        safDocUri = cacheUri
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        if (needCorpse && obbRoot.exists() && obbRoot.canRead()) {
            obbRoot.listFiles()?.forEach { pkgDir ->
                if (pkgDir.isDirectory && looksLikePackageName(pkgDir.name) && pkgDir.name !in installedPkgs) {
                    val sz = estimateDirSize(pkgDir, maxDepth = 3)
                    corpseList.add(
                        CleanerFoundItem(
                            id = "corpse_obb_${pkgDir.name}",
                            moduleId = CleanerModuleId.CORPSE_FINDER,
                            name = "Android/obb/${pkgDir.name}",
                            path = pkgDir.absolutePath,
                            sizeBytes = sz,
                            isDirectory = true,
                            reason = "已卸载游戏/应用数据包 (OBB)"
                        )
                    )
                }
            }
        }
    }

    /**
     * 并发执行清理所有勾选条目（含文件、递归目录及 SAF 授权目录）
     */
    suspend fun executeCleanSelected(
        context: Context,
        itemsToClean: List<CleanerFoundItem>
    ): CleanerDeleteSummary = withContext(Dispatchers.IO) {
        if (itemsToClean.isEmpty()) return@withContext CleanerDeleteSummary(0, 0L)
        var deletedCount = 0
        var freedBytes = 0L

        // 先删文件和非空垃圾目录，最后按路径深度倒序删空文件夹
        val nonEmptyItems = itemsToClean.filter { it.moduleId != CleanerModuleId.EMPTY_DIRS }
        val emptyDirItems = itemsToClean
            .filter { it.moduleId == CleanerModuleId.EMPTY_DIRS }
            .sortedByDescending { it.path.length }

        for (item in nonEmptyItems) {
            val f = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(item.path), context)
            val deleted = when {
                item.safDocUri != null -> runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, item.safDocUri)
                }.getOrDefault(false)
                f.exists() && f.isDirectory -> f.deleteRecursively()
                f.exists() -> f.delete()
                else -> false
            }
            if (deleted) {
                deletedCount++
                freedBytes += item.sizeBytes
            }
        }

        for (item in emptyDirItems) {
            val f = File(item.path)
            if (f.exists() && f.isDirectory && f.listFiles()?.isEmpty() == true) {
                if (f.delete()) deletedCount++
            }
        }

        CleanerDeleteSummary(deletedCount = deletedCount, freedBytes = freedBytes)
    }

    @Suppress("DEPRECATION")
    private fun queryInstalledPackageVersionMap(context: Context): Map<String, Long> {
        val pm = context.packageManager
        val pkgs = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getInstalledPackages(0)
            }
        }.getOrDefault(emptyList())

        val map = HashMap<String, Long>(pkgs.size * 2)
        for (p in pkgs) {
            val ver = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                p.longVersionCode
            } else {
                p.versionCode.toLong()
            }
            map[p.packageName] = ver
        }
        return map
    }

    private fun looksLikePackageName(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        if (lower in NON_PACKAGE_TOP_DIRS || name.startsWith(".")) return false
        val parts = name.split('.')
        return parts.size >= 3 && parts.all { it.isNotEmpty() && it.first().isLetterOrDigit() }
    }

    private fun estimateDirSize(dir: File, maxDepth: Int, depth: Int = 0): Long {
        if (depth > maxDepth) return 0L
        val children = dir.listFiles() ?: return 0L
        var total = 0L
        for (c in children) {
            total += if (c.isDirectory) estimateDirSize(c, maxDepth, depth + 1) else c.length()
        }
        return total
    }

    fun hasAndroidDataSafGrant(context: Context): Boolean {
        return runCatching {
            context.contentResolver.persistedUriPermissions.any {
                it.isReadPermission && (it.uri.toString().contains("%E2%80%8BAndroid") || it.uri.toString().contains("Android"))
            }
        }.getOrDefault(false)
    }

    /**
     * 专供「大文件清理」整页使用：高速并发找出全盘所有大于等于 [minBytes] 的独立大文件并按体积倒序排列
     */
    suspend fun scanBigFiles(
        minBytes: Long = 10L * 1024L * 1024L,
        rootDir: File = Environment.getExternalStorageDirectory()
    ): List<CleanerFoundItem> = withContext(Dispatchers.IO) {
        val out = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())
        val topChildren = rootDir.listFiles().orEmpty().toList()
        val sem = Semaphore(6)
        coroutineScope {
            topChildren.map { top ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val nameLower = top.name.lowercase(Locale.US)
                        if (nameLower == "proc" || nameLower == "sys") return@withPermit
                        fun walkBig(f: File, depth: Int) {
                            if (depth > 10) return
                            if (f.isDirectory) {
                                val dn = f.name.lowercase(Locale.US)
                                if (dn == "android") {
                                    File(f, "media").takeIf { it.exists() }?.let { walkBig(it, depth + 1) }
                                    return
                                }
                                f.listFiles()?.forEach { c -> walkBig(c, depth + 1) }
                            } else {
                                val len = f.length()
                                if (len >= minBytes) {
                                    out.add(
                                        CleanerFoundItem(
                                            id = "big_${f.absolutePath}",
                                            moduleId = CleanerModuleId.BIG_FILES,
                                            name = f.name,
                                            path = f.absolutePath,
                                            sizeBytes = len,
                                            reason = f.parentFile?.name ?: "存储根目录",
                                            checkedByDefault = false
                                        )
                                    )
                                }
                            }
                        }
                        walkBig(top, 1)
                    }
                }
            }.awaitAll()
        }
        out.sortedByDescending { it.sizeBytes }
    }

    /**
     * 授权后一键并发扫描所有应用可直清外部缓存（Android/data/<pkg>/cache + code_cache + files/cache + Android/media）
     */
    suspend fun scanAllExternalAppCachesBatch(context: Context): List<CleanerFoundItem> = withContext(Dispatchers.IO) {
        val rootDir = Environment.getExternalStorageDirectory()
        val installedPkgs = queryInstalledPackageVersionMap(context)
        val out = Collections.synchronizedList(mutableListOf<CleanerFoundItem>())

        // 1. SAF (%E2%80%8BAndroid) 并发探测所有已安装应用缓存
        val resolver = context.contentResolver
        val mtTreeUri = runCatching {
            resolver.persistedUriPermissions
                .firstOrNull { it.isReadPermission && it.uri.toString().contains("%E2%80%8BAndroid") }
                ?.uri
        }.getOrNull()

        val sem = Semaphore(8)
        coroutineScope {
            // A. Direct /Android/media + /Android/data (if direct readable)
            val dataRoot = File(rootDir, "Android/data")
            val mediaRoot = File(rootDir, "Android/media")
            val directJob = async(Dispatchers.IO) {
                listOf(dataRoot, mediaRoot).forEach { base ->
                    if (base.exists() && base.canRead()) {
                        base.listFiles()?.forEach { pkgDir ->
                            if (!pkgDir.isDirectory) return@forEach
                            listOf("cache", "code_cache", "files/cache").forEach { sub ->
                                val cDir = File(pkgDir, sub)
                                if (cDir.exists() && cDir.isDirectory) {
                                    val sz = estimateDirSize(cDir, maxDepth = 4)
                                    if (sz > 8192L) {
                                        out.add(
                                            CleanerFoundItem(
                                                id = "dir_cache_${cDir.absolutePath}",
                                                moduleId = CleanerModuleId.APP_CLEAN,
                                                name = "${pkgDir.name}/$sub",
                                                path = cDir.absolutePath,
                                                sizeBytes = sz,
                                                isDirectory = true,
                                                reason = "应用外部缓存目录"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // B. SAF (%E2%80%8BAndroid) + NativeDirFdReader 并发探测所有已安装包缓存
            val safJob = if (mtTreeUri != null) {
                async(Dispatchers.IO) {
                    val metaProj = arrayOf(DocumentsContract.Document.COLUMN_SIZE)
                    installedPkgs.keys.map { pkg ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val cacheDocId = "primary:\u200bAndroid/data/$pkg/cache"
                                val cacheUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, cacheDocId)
                                runCatching {
                                    resolver.openFileDescriptor(cacheUri, "r")?.use { pfd ->
                                        val entries = NativeDirFdReader.listDir(pfd)
                                        if (entries.isNotEmpty()) {
                                            var bytesSum = 0L
                                            entries.take(30).forEach { e ->
                                                if (!e.isDirectory) {
                                                    val cUri = DocumentsContract.buildDocumentUriUsingTree(mtTreeUri, "$cacheDocId/${e.name}")
                                                    runCatching {
                                                        resolver.query(cUri, metaProj, null, null, null)?.use { c ->
                                                            if (c.moveToFirst()) bytesSum += c.getLong(0).coerceAtLeast(0L)
                                                        }
                                                    }
                                                }
                                            }
                                            if (bytesSum > 4096L || entries.size >= 3) {
                                                out.add(
                                                    CleanerFoundItem(
                                                        id = "saf_batch_cache_$pkg",
                                                        moduleId = CleanerModuleId.APP_CLEAN,
                                                        name = "$pkg/cache (${entries.size}项)",
                                                        path = "${rootDir.absolutePath}/Android/data/$pkg/cache",
                                                        sizeBytes = bytesSum,
                                                        isDirectory = true,
                                                        reason = "Android/data 外部缓存 (SAF)",
                                                        safDocUri = cacheUri
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            } else null

            directJob.await()
            safJob?.await()
        }
        out.distinctBy { it.path }.sortedByDescending { it.sizeBytes }
    }
}

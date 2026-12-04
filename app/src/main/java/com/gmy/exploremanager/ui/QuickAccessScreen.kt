package com.gmy.exploremanager.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Environment
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.core.model.DashboardRealtimeCounts
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.ClipboardOperation
import com.gmy.exploremanager.feature.explorer.GmyGlobalFileClipboard
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 快捷访问配置项（支持按应用包名提取真实图标、区分「公共存储路径」与「Android/data 私有路径」、支持用户自定义增删路径）
 */
data class QuickAccessEntryConfig(
    val id: String,
    val title: String,
    val relativePath: String,
    val iconKey: String,
    val tintHex: Long,
    val isPinnedToHome: Boolean,
    val packageName: String = "",
    val publicPaths: List<String> = emptyList(),
    val androidDataPaths: List<String> = emptyList(),
    val disabledPaths: List<String> = emptyList()
) {
    fun effectivePublicPaths(): List<String> {
        val base = if (publicPaths.isNotEmpty()) publicPaths else listOf(relativePath)
        return base.map { it.trim().trimStart('/') }.filter { it.isNotEmpty() }.distinct()
    }

    fun effectiveAndroidDataPaths(): List<String> {
        val list = mutableListOf<String>()
        list.addAll(androidDataPaths)
        if (list.isEmpty() && packageName.isNotBlank()) {
            list.add("Android/data/$packageName")
        }
        return list.map { it.trim().trimStart('/') }.filter { it.isNotEmpty() }.distinct()
    }

    fun allActiveRelativePaths(): List<String> {
        val disabled = disabledPaths.map { it.trim().trimStart('/').lowercase() }.toSet()
        return (effectivePublicPaths() + effectiveAndroidDataPaths())
            .distinctBy { it.lowercase() }
            .filter { it.lowercase() !in disabled }
    }
}

data class DiscoverableAppEntry(
    val packageName: String,
    val appName: String,
    val publicPaths: List<String>,
    val androidDataPaths: List<String>,
    val itemCount: Int
)

object QuickAccessRepository {
    private const val PREFS_NAME = "gmy_quick_access_prefs"
    private const val KEY_LIST = "quick_access_entries_v2"
    private val gson = Gson()
    private val appIconCache = ConcurrentHashMap<String, ImageBitmap>()
    @Volatile
    private var entriesMemCache: List<QuickAccessEntryConfig>? = null
    private val countMemCache = ConcurrentHashMap<String, Int>()

    /**
     * 常见国内与海外应用包名 -> 公共存储目录 + Android/data 私有目录映射表
     * 严格区分公共存储目录（如 Download/QQ）与 Android/data 目录（如 Android/data/com.tencent.mobileqq/...）
     */
    private val knownAppPathMap: Map<String, Pair<List<String>, List<String>>> = mapOf(
        "com.tencent.mobileqq" to Pair(
            listOf("Download/QQ", "Pictures/QQ", "Movies/QQ", "Tencent/QQfile_recv", "Tencent/QQ_Images"),
            listOf(
                "Android/data/com.tencent.mobileqq/Tencent/QQfile_recv",
                "Android/data/com.tencent.mobileqq/Tencent/QQ_Images",
                "Android/data/com.tencent.mobileqq/Tencent/QQ_Video"
            )
        ),
        "com.tencent.mm" to Pair(
            listOf("Download/WeiXin", "Pictures/WeiXin", "DCIM/WeiXin", "Movies/WeiXin"),
            listOf(
                "Android/data/com.tencent.mm/MicroMsg/Download",
                "Android/data/com.tencent.mm/MicroMsg/WeiXin"
            )
        ),
        "com.twitter.android" to Pair(
            listOf("Pictures/Twitter", "Movies/Twitter", "Download/Twitter"),
            listOf("Android/data/com.twitter.android/files")
        ),
        "tv.danmaku.bili" to Pair(
            listOf("Pictures/bilibili", "Movies/bilibili", "Download/bilibili"),
            listOf("Android/data/tv.danmaku.bili/download", "Android/data/tv.danmaku.bili/files")
        ),
        "com.ss.android.ugc.aweme" to Pair(
            listOf("DCIM/Camera", "Movies/Douyin", "Download/Douyin"),
            listOf("Android/data/com.ss.android.ugc.aweme/files")
        ),
        "com.xingin.xhs" to Pair(
            listOf("Pictures/RedNote", "Pictures/XiaoHongShu", "Download/RedNote"),
            listOf("Android/data/com.xingin.xhs/files")
        ),
        "com.baidu.netdisk" to Pair(
            listOf("BaiduNetdisk", "Download/BaiduNetdisk"),
            listOf("Android/data/com.baidu.netdisk/files")
        ),
        "org.telegram.messenger" to Pair(
            listOf("Download/Telegram", "Pictures/Telegram", "Movies/Telegram", "Documents/Telegram"),
            listOf("Android/data/org.telegram.messenger/files/Telegram")
        ),
        "com.zhihu.android" to Pair(
            listOf("Pictures/Zhihu", "Download/Zhihu"),
            listOf("Android/data/com.zhihu.android/files")
        ),
        "com.sina.weibo" to Pair(
            listOf("Pictures/Weibo", "DCIM/Weibo", "Download/Weibo"),
            listOf("Android/data/com.sina.weibo/files")
        ),
        "com.alibaba.android.rimet" to Pair(
            listOf("DingTalk", "Download/DingTalk", "Pictures/DingTalk"),
            listOf("Android/data/com.alibaba.android.rimet/files")
        ),
        "com.tencent.wework" to Pair(
            listOf("Download/WXWork", "Pictures/WXWork"),
            listOf("Android/data/com.tencent.wework/files")
        ),
        "com.quark.browser" to Pair(
            listOf("Quark/Download", "Download/Quark"),
            listOf("Android/data/com.quark.browser/files")
        ),
        "com.UCMobile" to Pair(
            listOf("UCDownloads", "Download/UCDownloads"),
            listOf("Android/data/com.UCMobile/files")
        ),
        "cn.wps.moffice_eng" to Pair(
            listOf("Documents/WPS", "Download/WPS", "KingsoftOffice"),
            listOf("Android/data/cn.wps.moffice_eng/files")
        ),
        "com.alicloud.databox" to Pair(
            listOf("Download/AliYunPan", "AliYunPan"),
            listOf("Android/data/com.alicloud.databox/files")
        ),
        "com.mfcloud.app" to Pair(
            listOf("Download/123Pan", "123云盘"),
            listOf("Android/data/com.mfcloud.app/files")
        ),
        "com.xunlei.downloadprovider" to Pair(
            listOf("Android/obb/com.xunlei.downloadprovider", "Download/Thunder", "Thunder"),
            listOf("Android/data/com.xunlei.downloadprovider/files")
        ),
        "com.netease.cloudmusic" to Pair(
            listOf("netease/cloudmusic/Music", "Music/Netease", "Download/Netease"),
            listOf("Android/data/com.netease.cloudmusic/files")
        ),
        "com.tencent.qqmusic" to Pair(
            listOf("qqmusic/song", "Music/QQMusic", "Download/QQMusic"),
            listOf("Android/data/com.tencent.qqmusic/files")
        ),
        "com.kugou.android" to Pair(
            listOf("kgmusic/download", "Music/Kugou"),
            listOf("Android/data/com.kugou.android/files")
        ),
        "com.ss.android.lark" to Pair(
            listOf("Download/Feishu", "Download/Lark", "Pictures/Feishu"),
            listOf("Android/data/com.ss.android.lark/files")
        ),
        "com.smile.gifmaker" to Pair(
            listOf("DCIM/Camera", "Movies/Kuaishou", "Download/Kuaishou"),
            listOf("Android/data/com.smile.gifmaker/files")
        ),
        "com.whatsapp" to Pair(
            listOf("WhatsApp/Media", "Android/media/com.whatsapp/WhatsApp/Media"),
            listOf("Android/data/com.whatsapp/files")
        ),
        "com.discord" to Pair(
            listOf("Pictures/Discord", "Download/Discord"),
            listOf("Android/data/com.discord/files")
        ),
        "com.coolapk.market" to Pair(
            listOf("Download/CoolApk", "Pictures/CoolApk"),
            listOf("Android/data/com.coolapk.market/files")
        ),
        "com.tencent.hunyuan.app.chat" to Pair(
            listOf("Download/Yuanbao", "Pictures/Yuanbao"),
            listOf("Android/data/com.tencent.hunyuan.app.chat/files")
        ),
        "com.larus.nova" to Pair(
            listOf("Download/Doubao", "Pictures/Doubao"),
            listOf("Android/data/com.larus.nova/files")
        )
    )

    fun defaultEntries(): List<QuickAccessEntryConfig> = listOf(
        QuickAccessEntryConfig(
            id = "qq",
            title = "QQ",
            relativePath = "Download/QQ",
            iconKey = "FORUM",
            tintHex = 0xFF38BDF8,
            isPinnedToHome = true,
            packageName = "com.tencent.mobileqq",
            publicPaths = knownAppPathMap["com.tencent.mobileqq"]!!.first,
            androidDataPaths = knownAppPathMap["com.tencent.mobileqq"]!!.second
        ),
        QuickAccessEntryConfig(
            id = "wechat",
            title = "微信",
            relativePath = "Download/WeiXin",
            iconKey = "CHAT",
            tintHex = 0xFF22C55E,
            isPinnedToHome = true,
            packageName = "com.tencent.mm",
            publicPaths = knownAppPathMap["com.tencent.mm"]!!.first,
            androidDataPaths = knownAppPathMap["com.tencent.mm"]!!.second
        ),
        QuickAccessEntryConfig(
            id = "screenshot",
            title = "截屏",
            relativePath = "DCIM/Screenshots",
            iconKey = "CROP",
            tintHex = 0xFF3B82F6,
            isPinnedToHome = true,
            publicPaths = listOf("DCIM/Screenshots", "Pictures/Screenshots")
        ),
        QuickAccessEntryConfig(
            id = "download",
            title = "下载",
            relativePath = "Download",
            iconKey = "DOWNLOAD",
            tintHex = 0xFFF5B400,
            isPinnedToHome = true,
            publicPaths = listOf("Download")
        ),
        QuickAccessEntryConfig(
            id = "bluetooth",
            title = "蓝牙",
            relativePath = "bluetooth",
            iconKey = "BLUETOOTH",
            tintHex = 0xFF3B82F6,
            isPinnedToHome = true,
            publicPaths = listOf("bluetooth", "Download/bluetooth")
        ),
        QuickAccessEntryConfig(
            id = "recorder",
            title = "录音机",
            relativePath = "Recordings",
            iconKey = "MIC",
            tintHex = 0xFF64748B,
            isPinnedToHome = false,
            publicPaths = listOf("Recordings", "Music/Recordings", "Recorder")
        )
    )

    private fun isPackageActuallyInstalled(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return runCatching {
            val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(pkg, 0)
            }
            val installed = (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
            installed && info.enabled
        }.getOrDefault(false)
    }

    fun peekEntriesFast(): List<QuickAccessEntryConfig>? = entriesMemCache

    fun peekAppIconBitmap(packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        return appIconCache[packageName]
    }

    fun loadEntries(context: Context): List<QuickAccessEntryConfig> {
        entriesMemCache?.let { return it }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LIST, null) ?: return defaultEntries().also { entriesMemCache = it }
        return runCatching {
            val type = object : TypeToken<List<QuickAccessEntryConfig>>() {}.type
            val parsed = gson.fromJson<List<QuickAccessEntryConfig>>(raw, type)
            val list = if (parsed.isNullOrEmpty()) defaultEntries() else parsed
                .map { upgradeLegacyEntry(it) }
                .filter { entry ->
                    // 用户通过「更多应用」添加的应用若已卸载，则自动过滤不残留
                    if (entry.id.startsWith("app_") && entry.packageName.isNotBlank()) {
                        isPackageActuallyInstalled(context, entry.packageName)
                    } else {
                        true
                    }
                }
            entriesMemCache = list
            list
        }.getOrElse { defaultEntries() }
    }

    private fun upgradeLegacyEntry(entry: QuickAccessEntryConfig): QuickAccessEntryConfig {
        if (entry.id == "qq" && entry.packageName.isBlank()) {
            val paths = knownAppPathMap["com.tencent.mobileqq"]!!
            return entry.copy(
                packageName = "com.tencent.mobileqq",
                publicPaths = paths.first,
                androidDataPaths = paths.second
            )
        }
        if (entry.id == "wechat" && entry.packageName.isBlank()) {
            val paths = knownAppPathMap["com.tencent.mm"]!!
            return entry.copy(
                packageName = "com.tencent.mm",
                publicPaths = paths.first,
                androidDataPaths = paths.second
            )
        }
        return entry
    }

    fun saveEntries(context: Context, entries: List<QuickAccessEntryConfig>) {
        entriesMemCache = entries
        countMemCache.clear()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, gson.toJson(entries))
            .apply()
    }

    fun iconForKey(key: String): ImageVector = when (key) {
        "CHAT" -> Icons.Default.Chat
        "FORUM" -> Icons.Default.Forum
        "CROP" -> Icons.Default.Crop
        "APPS" -> Icons.Default.Apps
        "DOWNLOAD" -> Icons.Default.ArrowDownward
        "MIC" -> Icons.Default.GraphicEq
        "BLUETOOTH" -> Icons.Default.Bluetooth
        "CLOUD" -> Icons.Default.CloudDownload
        "SEND" -> Icons.Default.Send
        "VIDEO" -> Icons.Default.PlayCircleOutline
        else -> Icons.Default.Folder
    }

    /**
     * 按安装包名提取真实系统应用图标（带内存缓存，零卡顿）
     */
    fun loadAppIconBitmap(context: Context, packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        appIconCache[packageName]?.let { return it }
        return runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null) {
                drawable.bitmap
            } else {
                val w = drawable.intrinsicWidth.coerceIn(72, 144)
                val h = drawable.intrinsicHeight.coerceIn(72, 144)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                    val canvas = Canvas(b)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                }
            }
            bmp.asImageBitmap().also { appIconCache[packageName] = it }
        }.getOrNull()
    }

    /**
     * 快速统计快捷入口汇聚文件总数（同时合并公共存储路径 + Android/data 路径）
     */
    fun resolveCount(
        entry: QuickAccessEntryConfig,
        counts: DashboardRealtimeCounts?,
        allIndexedFiles: List<FileItem> = emptyList(),
        allowDiskWalk: Boolean = true
    ): Int {
        val rootPath = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val activePrefixes = entry.allActiveRelativePaths().map { "$rootPath/$it".lowercase() }
        if (allIndexedFiles.isNotEmpty() && activePrefixes.isNotEmpty()) {
            val indexedCount = allIndexedFiles.count { f ->
                val p = f.path.lowercase()
                activePrefixes.any { pref -> p == pref || p.startsWith("$pref/") }
            }
            if (indexedCount > 0) {
                countMemCache[entry.id] = indexedCount
                return indexedCount
            }
        }
        if (allowDiskWalk) {
            var quickCount = 0
            entry.allActiveRelativePaths().forEach { rel ->
                val dir = File(rootPath, rel)
                if (dir.exists() && dir.isDirectory) {
                    quickCount += dir.listFiles()?.count { it.isFile && !it.name.startsWith(".") } ?: 0
                }
            }
            if (quickCount > 0) {
                countMemCache[entry.id] = quickCount
                return quickCount
            }
        }
        countMemCache[entry.id]?.let { return it }
        if (counts != null) {
            return when (entry.id) {
                "wechat" -> counts.wechatCount
                "qq" -> counts.qqCount
                "screenshot" -> counts.screenshotCount
                "apps" -> counts.appCollectionCount
                else -> 0
            }
        }
        return 0
    }

    /**
     * 按配置的多路径（公共目录 + Android/data 私有目录）汇聚该应用的全部文件，自动去重
     */
    suspend fun collectFilesForEntry(
        context: Context,
        entry: QuickAccessEntryConfig,
        allIndexedFiles: List<FileItem>
    ): List<FileItem> {
        val root = Environment.getExternalStorageDirectory()
        val rootPath = root.absolutePath.trimEnd('/')
        val resultMap = LinkedHashMap<String, FileItem>()
        val activeRelPaths = entry.allActiveRelativePaths()

        // 1. 先从全盘 MediaStore 索引极速命中（覆盖公共目录及子目录，0ms）
        val lowerPrefixes = activeRelPaths.map { "$rootPath/$it".lowercase() }
        if (allIndexedFiles.isNotEmpty()) {
            for (item in allIndexedFiles) {
                if (item.isDirectory || item.name.startsWith(".")) continue
                val lp = item.path.lowercase()
                if (lowerPrefixes.any { pref -> lp.startsWith("$pref/") }) {
                    resultMap[item.path] = item
                }
            }
        }

        // 2. 补充直接扫描每个启用路径（覆盖非媒体文件、文档、压缩包、APK 与 Android/data 私有路径）
        for (rel in activeRelPaths) {
            val dir = File(root, rel)
            val isRestricted = NioPrivilegeArchiveProvider.isRestrictedAndroidPath(dir)
            if (!isRestricted) {
                scanDirectoryBounded(dir, depth = 0, maxDepth = 3, out = resultMap)
            } else {
                scanRestrictedDirectoryBounded(context, dir, depth = 0, maxDepth = 2, out = resultMap)
            }
        }
        return resultMap.values.sortedByDescending { it.lastModified }
    }

    private suspend fun scanRestrictedDirectoryBounded(
        context: Context,
        dir: File,
        depth: Int,
        maxDepth: Int,
        out: MutableMap<String, FileItem>
    ) {
        if (depth > maxDepth || out.size >= 2500) return
        val priv = runCatching { NioPrivilegeArchiveProvider.listPrivilegedDirectory(dir, context) }.getOrDefault(emptyList())
        val list = if (priv.isNotEmpty()) {
            priv
        } else {
            runCatching { NioPrivilegeArchiveProvider.listSafDirectory(context, dir) }.getOrNull()
                ?: runCatching { NioPrivilegeArchiveProvider.listViaCasefoldZeroWidthBypass(dir, context) }.getOrNull()
                ?: emptyList()
        }
        if (list.isEmpty() && depth == 0 && dir.exists() && dir.canRead()) {
            scanDirectoryBounded(dir, depth = 0, maxDepth = maxDepth, out = out)
            return
        }
        for (item in list) {
            if (out.size >= 2500) break
            if (item.name.startsWith(".")) continue
            if (item.isDirectory) {
                if (depth < maxDepth) {
                    scanRestrictedDirectoryBounded(context, File(item.path), depth + 1, maxDepth, out)
                }
            } else {
                out.putIfAbsent(item.path, item)
            }
        }
    }

    private fun scanDirectoryBounded(
        dir: File,
        depth: Int,
        maxDepth: Int,
        out: MutableMap<String, FileItem>
    ) {
        if (depth > maxDepth || out.size >= 2500 || !dir.exists() || !dir.isDirectory) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (out.size >= 2500) break
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                scanDirectoryBounded(f, depth + 1, maxDepth, out)
            } else if (f.isFile && f.length() > 0L) {
                out.putIfAbsent(
                    f.absolutePath,
                    FileItem(
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        extension = f.extension.lowercase(),
                        category = StorageCategory.classify(f)
                    )
                )
            }
        }
    }

    /**
     * 扫描本机已真正安装且未卸载的第三方/常用应用：
     * 1. 严格校验 FLAG_INSTALLED + enabled + 桌面可启动（彻底排除已卸载残留与系统空白桩）
     * 2. 对已知应用 + 全部未收录第三方应用开放探测（公共目录 + Android/media + Android/data + 全盘索引匹配）
     * 3. 即使尚未创建专属目录的已安装应用也会完整列出，支持添加到快捷访问后自定义关联目录
     */
    fun discoverInstalledAppsWithFiles(
        context: Context,
        existingPackages: Set<String>,
        allIndexedFiles: List<FileItem>
    ): List<DiscoverableAppEntry> {
        val pm = context.packageManager
        val root = Environment.getExternalStorageDirectory()
        val rootPath = root.absolutePath.trimEnd('/')
        val installed = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }
        }.getOrDefault(emptyList())

        val topDirs = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }.orEmpty()
        val commonParentDirs = listOf("Download", "Pictures", "Movies", "Documents", "Music", "DCIM")
        val subDirsByParent = commonParentDirs.associateWith { parent ->
            File(root, parent).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { "$parent/${it.name}" }.orEmpty()
        }
        val genericTokens = setOf("app", "android", "mobile", "client", "lite", "pro", "free", "hd", "com", "cn", "org", "net")

        val results = mutableListOf<DiscoverableAppEntry>()
        for (app in installed) {
            val pkg = app.packageName ?: continue
            if (pkg in existingPackages || pkg == context.packageName) continue
            val isActuallyInstalled = (app.flags and ApplicationInfo.FLAG_INSTALLED) != 0 && app.enabled
            if (!isActuallyInstalled) continue

            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isKnown = pkg in knownAppPathMap
            val hasLauncher = pm.getLaunchIntentForPackage(pkg) != null
            // 仅收录已安装的用户应用、或既在已知映射表又可桌面启动的常用系统预装应用（彻底过滤已卸载/隐藏系统组件）
            if (isSystem && !(isKnown && hasLauncher)) continue
            if (!isSystem && !hasLauncher && !isKnown) continue

            val label = runCatching { pm.getApplicationLabel(app).toString().trim() }.getOrDefault(pkg)
            val known = knownAppPathMap[pkg]
            val pubPaths = linkedSetOf<String>()
            val dataPaths = linkedSetOf<String>()

            if (known != null) {
                pubPaths.addAll(known.first)
                dataPaths.addAll(known.second)
            }

            // 探测公共目录与一级目录中与应用名/包名尾段相关的目录
            val pkgTail = pkg.substringAfterLast('.')
            val rawTokens = linkedSetOf(label, pkgTail, pkg)
                .map { it.trim() }
                .filter { it.length >= 2 && it.lowercase() !in genericTokens }

            for (token in rawTokens) {
                val tl = token.lowercase()
                topDirs.forEach { dName ->
                    if (dName.equals(token, ignoreCase = true) || (tl.length >= 3 && dName.lowercase().contains(tl))) {
                        pubPaths.add(dName)
                    }
                }
                commonParentDirs.forEach { parent ->
                    subDirsByParent[parent].orEmpty().forEach { rel ->
                        val sub = rel.substringAfterLast('/')
                        if (sub.equals(token, ignoreCase = true) || (tl.length >= 3 && sub.lowercase().contains(tl))) {
                            pubPaths.add(rel)
                        }
                    }
                }
            }

            val mediaDir = File(root, "Android/media/$pkg")
            if (mediaDir.exists() && mediaDir.isDirectory) {
                pubPaths.add("Android/media/$pkg")
            }

            // Android/data 私有目录：同时通过提权解析探测（解决 Android 11+ 普通 File.exists() 返回 false 的问题）
            val appDataDir = File(root, "Android/data/$pkg")
            val accessibleData = NioPrivilegeArchiveProvider.resolveAccessibleFile(appDataDir, context)
            val hasDataDir = accessibleData.exists() ||
                allIndexedFiles.any { it.path.lowercase().startsWith("$rootPath/android/data/${pkg.lowercase()}/") }
            if (hasDataDir || isKnown) {
                if (dataPaths.isEmpty()) {
                    dataPaths.add("Android/data/$pkg/files")
                }
            }

            val allProbePaths = (pubPaths + dataPaths).toList()
            val prefixes = allProbePaths.map { "$rootPath/$it".lowercase() }
            var cnt = if (prefixes.isNotEmpty()) {
                allIndexedFiles.count { f ->
                    val p = f.path.lowercase()
                    prefixes.any { pref -> p.startsWith("$pref/") }
                }
            } else 0
            if (cnt == 0 && pubPaths.isNotEmpty()) {
                pubPaths.forEach { rel ->
                    val d = File(root, rel)
                    if (d.exists() && d.isDirectory) {
                        cnt += d.listFiles()?.count { it.isFile && !it.name.startsWith(".") } ?: 0
                    }
                }
            }

            // 只要是本机真实安装的桌面应用（包含所有未收录第三方应用），全部收录到「更多应用」供自由添加与配置目录
            results.add(
                DiscoverableAppEntry(
                    packageName = pkg,
                    appName = label,
                    publicPaths = pubPaths.toList(),
                    androidDataPaths = dataPaths.toList(),
                    itemCount = cnt
                )
            )
        }
        return results.sortedWith(compareByDescending<DiscoverableAppEntry> { it.itemCount }.thenBy { it.appName.lowercase() })
    }
}

private enum class QuickAppFileTab(val label: String) {
    ALL("全部"),
    IMAGE("图片"),
    VIDEO("视频"),
    DOCUMENT("文档"),
    AUDIO("音频"),
    APK("安装包"),
    ARCHIVE("压缩包"),
    OTHER("其他")
}

private enum class QuickAppSortMode(val label: String) {
    TIME_DESC("按时间降序"),
    TIME_ASC("按时间升序"),
    SIZE_DESC("按大小降序"),
    NAME_ASC("按名称排序")
}

@Composable
fun QuickAccessScreen(
    counts: DashboardRealtimeCounts?,
    allIndexedFiles: List<FileItem> = emptyList(),
    initialEntry: QuickAccessEntryConfig? = null,
    onBack: () -> Unit,
    onOpenDirectory: (File) -> Unit,
    onOpenFile: (FileItem) -> Unit = {},
    onShareFiles: (List<File>) -> Unit = {}
) {
    val context = LocalContext.current
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    var entries by remember { mutableStateOf(QuickAccessRepository.loadEntries(context)) }
    var isEditMode by remember { mutableStateOf(false) }
    var activeDetailEntry by remember(initialEntry?.id) { mutableStateOf(initialEntry) }
    var showMoreAppsScreen by remember { mutableStateOf(false) }
    var showAddFolderDialog by remember { mutableStateOf(false) }

    fun updateEntries(newList: List<QuickAccessEntryConfig>) {
        entries = newList
        QuickAccessRepository.saveEntries(context, newList)
        activeDetailEntry?.let { cur ->
            activeDetailEntry = newList.firstOrNull { it.id == cur.id } ?: cur
        }
    }

    // 1. 子页：某个应用/快捷入口的专属分类汇总视图（1000001936.jpg / 1000001937.jpg）
    val detailTarget = activeDetailEntry
    if (detailTarget != null) {
        QuickAccessAppDetailScreen(
            entry = detailTarget,
            allIndexedFiles = allIndexedFiles,
            onBack = {
                if (initialEntry != null) {
                    onBack()
                } else {
                    activeDetailEntry = null
                }
            },
            onOpenFile = onOpenFile,
            onShareFiles = onShareFiles,
            onUpdateEntry = { updated ->
                val exists = entries.any { it.id == updated.id }
                val next = if (exists) {
                    entries.map { if (it.id == updated.id) updated else it }
                } else {
                    entries + updated
                }
                updateEntries(next)
            }
        )
        return
    }

    // 2. 子页：「更多应用」真实安装包扫描与添加页（1000001938.jpg）
    if (showMoreAppsScreen) {
        MoreAppsPickerScreen(
            existingPackages = entries.mapNotNull { it.packageName.takeIf { p -> p.isNotBlank() } }.toSet(),
            allIndexedFiles = allIndexedFiles,
            onBack = { showMoreAppsScreen = false },
            onAddApp = { app ->
                val resolvedPub = if (app.publicPaths.isNotEmpty()) app.publicPaths else listOf("Download/${app.appName}")
                val resolvedData = if (app.androidDataPaths.isNotEmpty()) app.androidDataPaths else listOf("Android/data/${app.packageName}/files")
                val newEntry = QuickAccessEntryConfig(
                    id = "app_${app.packageName}",
                    title = app.appName,
                    relativePath = app.publicPaths.firstOrNull() ?: app.androidDataPaths.firstOrNull() ?: resolvedPub.first(),
                    iconKey = "APPS",
                    tintHex = 0xFF3B82F6,
                    isPinnedToHome = true,
                    packageName = app.packageName,
                    publicPaths = resolvedPub,
                    androidDataPaths = resolvedData
                )
                if (entries.none { it.packageName == app.packageName }) {
                    updateEntries(entries + newEntry)
                }
                showMoreAppsScreen = false
            }
        )
        return
    }

    // 3. 主管理页：快捷访问网格管理
    val itemCountMap = remember { mutableStateMapOf<String, Int>() }
    LaunchedEffect(entries, counts, allIndexedFiles.size) {
        withContext(Dispatchers.IO) {
            entries.forEach { entry ->
                itemCountMap[entry.id] = QuickAccessRepository.resolveCount(entry, counts, allIndexedFiles)
            }
        }
    }

    val pinnedEntries = entries.filter { it.isPinnedToHome }
    val moreEntries = entries.filter { !it.isPinnedToHome }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GmyColors.AmoledBlack)
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text(
                    text = "快捷访问",
                    color = GmyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { isEditMode = !isEditMode }) {
                    Text(
                        text = if (isEditMode) "完成" else "编辑",
                        color = GmyColors.AmberGold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("快捷访问", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    QuickAccessGridSection(
                        items = pinnedEntries,
                        countMap = itemCountMap,
                        isEditMode = isEditMode,
                        isPinnedSection = true,
                        onCardClick = { entry ->
                            if (isEditMode) {
                                updateEntries(entries.map {
                                    if (it.id == entry.id) it.copy(isPinnedToHome = false) else it
                                })
                            } else {
                                activeDetailEntry = entry
                            }
                        }
                    )
                }
            }

            if (moreEntries.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("更多", color = GmyColors.TextSecondary, fontSize = 13.sp)
                        QuickAccessGridSection(
                            items = moreEntries,
                            countMap = itemCountMap,
                            isEditMode = isEditMode,
                            isPinnedSection = false,
                            onCardClick = { entry ->
                                if (isEditMode) {
                                    updateEntries(entries.map {
                                        if (it.id == entry.id) it.copy(isPinnedToHome = true) else it
                                    })
                                } else {
                                    activeDetailEntry = entry
                                }
                            }
                        )
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(GmyColors.SurfaceDark)
                ) {
                    QuickAccessActionRow(
                        icon = Icons.Default.Apps,
                        title = "添加更多应用",
                        subtitle = "自动提取应用图标并按包名汇总全部文件",
                        onClick = { showMoreAppsScreen = true }
                    )
                    HorizontalDivider(color = GmyColors.DividerSubtle, modifier = Modifier.padding(horizontal = 16.dp))
                    QuickAccessActionRow(
                        icon = Icons.Default.CreateNewFolder,
                        title = "添加手机存储目录",
                        subtitle = "将任意常用目录固定到快捷访问",
                        onClick = { showAddFolderDialog = true }
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    if (showAddFolderDialog) {
        var customName by remember { mutableStateOf("") }
        var customPath by remember { mutableStateOf("Download") }
        AlertDialog(
            onDismissRequest = { showAddFolderDialog = false },
            containerColor = GmyColors.SurfaceDark,
            title = { Text("添加自定义快捷目录", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("显示名称（如：学习资料）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customPath,
                        onValueChange = { customPath = it },
                        label = { Text("相对路径（如：Documents/Study）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val rel = customPath.trim().removePrefix("/storage/emulated/0/").trimStart('/')
                        if (rel.isNotEmpty()) {
                            val title = customName.trim().ifBlank { rel.substringAfterLast('/') }
                            val newEntry = QuickAccessEntryConfig(
                                id = "dir_${System.currentTimeMillis()}",
                                title = title,
                                relativePath = rel,
                                iconKey = "FOLDER",
                                tintHex = 0xFFF5B400,
                                isPinnedToHome = true,
                                publicPaths = listOf(rel)
                            )
                            updateEntries(entries + newEntry)
                            showAddFolderDialog = false
                        }
                    }
                ) {
                    Text("添加", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddFolderDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

/**
 * 专属应用/快捷入口文件汇总视图（1000001936.jpg & 1000001937.jpg）
 * 顶栏右侧严格按用户指定顺序排列：🔍 搜索 -> ☑️ 多选 -> ⚙️ 设置（设置在最右侧！）
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun QuickAccessAppDetailScreen(
    entry: QuickAccessEntryConfig,
    allIndexedFiles: List<FileItem>,
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onShareFiles: (List<File>) -> Unit,
    onUpdateEntry: (QuickAccessEntryConfig) -> Unit
) {
    val context = LocalContext.current
    var allFiles by remember(entry.id) { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember(entry.id) { mutableStateOf(true) }
    var activeTab by remember(entry.id) { mutableStateOf(QuickAppFileTab.ALL) }
    var sortMode by remember { mutableStateOf(QuickAppSortMode.TIME_DESC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchKeyword by remember { mutableStateOf("") }
    var isMultiSelectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var showPathSettingsDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var pendingQuickShareFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(entry, allIndexedFiles.size, refreshTick) {
        isLoading = true
        val collected = withContext(Dispatchers.IO) {
            QuickAccessRepository.collectFilesForEntry(context, entry, allIndexedFiles)
        }
        allFiles = collected
        isLoading = false
    }

    val filteredFiles = remember(allFiles, activeTab, searchKeyword, sortMode) {
        val kw = searchKeyword.trim().lowercase()
        val tabFiltered = allFiles.filter { item ->
            val ext = item.extension.lowercase()
            val matchTab = when (activeTab) {
                QuickAppFileTab.ALL -> true
                QuickAppFileTab.IMAGE -> item.category == StorageCategory.IMAGE || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
                QuickAppFileTab.VIDEO -> item.category == StorageCategory.VIDEO || ext in setOf("mp4", "mkv", "mov", "avi", "flv", "webm")
                QuickAppFileTab.DOCUMENT -> item.category == StorageCategory.DOCUMENT || ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv")
                QuickAppFileTab.AUDIO -> item.category == StorageCategory.AUDIO || ext in setOf("mp3", "m4a", "awb", "amr", "wav", "flac", "aac", "ogg", "opus", "ape", "wma")
                QuickAppFileTab.APK -> ext == "apk" || ext == "apks" || ext == "xapk"
                QuickAppFileTab.ARCHIVE -> ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
                QuickAppFileTab.OTHER -> {
                    val known = setOf(
                        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic",
                        "mp4", "mkv", "mov", "avi", "flv", "webm",
                        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv",
                        "mp3", "m4a", "awb", "amr", "wav", "flac", "aac", "ogg", "opus", "ape", "wma",
                        "apk", "apks", "xapk", "zip", "rar", "7z", "tar", "gz", "bz2", "xz"
                    )
                    ext !in known
                }
            }
            matchTab && (kw.isEmpty() || item.name.lowercase().contains(kw))
        }
        when (sortMode) {
            QuickAppSortMode.TIME_DESC -> tabFiltered.sortedByDescending { it.lastModified }
            QuickAppSortMode.TIME_ASC -> tabFiltered.sortedBy { it.lastModified }
            QuickAppSortMode.SIZE_DESC -> tabFiltered.sortedByDescending { it.sizeBytes }
            QuickAppSortMode.NAME_ASC -> tabFiltered.sortedBy { it.name.lowercase() }
        }
    }

    val groupedByDay = remember(filteredFiles) {
        val todayCal = Calendar.getInstance()
        val fmtDay = SimpleDateFormat("M月d日", Locale.CHINA)
        val map = LinkedHashMap<String, MutableList<FileItem>>()
        filteredFiles.forEach { file ->
            val cal = Calendar.getInstance().apply { timeInMillis = file.lastModified }
            val label = if (
                cal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)
            ) {
                "今天"
            } else {
                fmtDay.format(Date(file.lastModified))
            }
            map.getOrPut(label) { mutableListOf() }.add(file)
        }
        map.toList()
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(GmyColors.AmoledBlack)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (isMultiSelectMode) {
                            isMultiSelectMode = false
                            selectedPaths = emptySet()
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(
                            if (isMultiSelectMode) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = GmyColors.TextPrimary
                        )
                    }
                    Text(
                        text = if (isMultiSelectMode) "已选 ${selectedPaths.size} 项" else entry.title,
                        color = GmyColors.TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    // 严格按用户要求排布：🔍 搜索 -> ☑️ 多选 -> ⚙️ 设置（设置在最右边！）
                    IconButton(onClick = { showSearchBar = !showSearchBar }) {
                        Icon(Icons.Default.Search, contentDescription = "搜索", tint = GmyColors.TextPrimary)
                    }
                    IconButton(onClick = {
                        isMultiSelectMode = !isMultiSelectMode
                        if (!isMultiSelectMode) selectedPaths = emptySet()
                    }) {
                        Icon(
                            Icons.Default.CheckBox,
                            contentDescription = "多选",
                            tint = if (isMultiSelectMode) GmyColors.AmberGold else GmyColors.TextPrimary
                        )
                    }
                    IconButton(onClick = { showPathSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "路径设置", tint = GmyColors.TextPrimary)
                    }
                }

                if (showSearchBar) {
                    OutlinedTextField(
                        value = searchKeyword,
                        onValueChange = { searchKeyword = it },
                        placeholder = { Text("在 ${entry.title} 中搜索文件名...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }

                // 分类标签栏：全部 | 图片 | 视频 | 文档 | 音频 | 安装包 | 压缩包 | 其他
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickAppFileTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable { activeTab = tab }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = tab.label,
                                color = if (selected) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (selected) GmyColors.AmberGold else Color.Transparent)
                            )
                        }
                    }
                }
                HorizontalDivider(color = GmyColors.DividerSubtle)
            }
        },
        bottomBar = {
            if (isMultiSelectMode && selectedPaths.isNotEmpty()) {
                Surface(
                    color = GmyColors.SurfaceDark,
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QuickBottomActionBtn("分享", Icons.Default.Share) {
                            val files = selectedPaths.map { File(it) }.filter { it.exists() }
                            if (files.isNotEmpty()) {
                                pendingQuickShareFiles = files
                            }
                        }
                        QuickBottomActionBtn("复制", Icons.Default.ContentCopy) {
                            val list = selectedPaths.toList()
                            GmyGlobalFileClipboard.set(list, ClipboardOperation.COPY)
                            statusBanner = "已复制 ${list.size} 项，前往「手机存储」任意目录即可粘贴"
                            isMultiSelectMode = false
                            selectedPaths = emptySet()
                        }
                        QuickBottomActionBtn("移动", Icons.Default.DriveFileMove) {
                            val list = selectedPaths.toList()
                            GmyGlobalFileClipboard.set(list, ClipboardOperation.MOVE)
                            statusBanner = "已剪切 ${list.size} 项，前往「手机存储」任意目录即可粘贴"
                            isMultiSelectMode = false
                            selectedPaths = emptySet()
                        }
                        QuickBottomActionBtn("删除", Icons.Default.Delete) {
                            selectedPaths.forEach { runCatching { File(it).delete() } }
                            statusBanner = "已删除 ${selectedPaths.size} 项"
                            selectedPaths = emptySet()
                            isMultiSelectMode = false
                            refreshTick++
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GmyColors.AmberGold, strokeWidth = 2.5.dp)
                }
            } else if (filteredFiles.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = GmyColors.TextSecondary, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("当前分类暂无文件", color = GmyColors.TextSecondary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { showPathSettingsDialog = true }) {
                        Text("点击右上角设置检查或自定义扫描路径", color = GmyColors.AmberGold, fontSize = 13.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (statusBanner != null) {
                        item {
                            Surface(
                                color = GmyColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable { statusBanner = null }
                            ) {
                                Text(
                                    text = statusBanner.orEmpty(),
                                    color = GmyColors.AmberGold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    groupedByDay.forEachIndexed { groupIdx, (dayLabel, dayFiles) ->
                        item(key = "hdr_$dayLabel") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = if (groupIdx == 0) 2.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = dayLabel,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (groupIdx == 0) {
                                    Box {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showSortMenu = true }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(sortMode.label, color = GmyColors.TextSecondary, fontSize = 13.sp)
                                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                                        }
                                        DropdownMenu(
                                            expanded = showSortMenu,
                                            onDismissRequest = { showSortMenu = false }
                                        ) {
                                            QuickAppSortMode.entries.forEach { mode ->
                                                DropdownMenuItem(
                                                    text = { Text(mode.label) },
                                                    onClick = {
                                                        sortMode = mode
                                                        showSortMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        items(dayFiles, key = { it.path }) { file ->
                            val isSelected = file.path in selectedPaths
                            QuickAppFileRow(
                                file = file,
                                isMultiSelect = isMultiSelectMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (isMultiSelectMode) {
                                        selectedPaths = if (isSelected) selectedPaths - file.path else selectedPaths + file.path
                                    } else {
                                        onOpenFile(file)
                                    }
                                },
                                onLongClick = {
                                    isMultiSelectMode = true
                                    selectedPaths = selectedPaths + file.path
                                }
                            )
                        }
                    }
                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }

    // ⚙️ 右上角「设置」：分清「公共存储路径」与「Android/data 私有路径」并允许用户自由开关与自定义添加路径！
    if (showPathSettingsDialog) {
        QuickAccessPathSettingsDialog(
            entry = entry,
            onDismiss = { showPathSettingsDialog = false },
            onSave = { updated ->
                onUpdateEntry(updated)
                showPathSettingsDialog = false
                refreshTick++
            }
        )
    }

    if (pendingQuickShareFiles.isNotEmpty()) {
        ShareChoiceBottomSheet(
            files = pendingQuickShareFiles,
            onDismiss = { pendingQuickShareFiles = emptyList() },
            onSendViaLocalSend = { files ->
                pendingQuickShareFiles = emptyList()
                isMultiSelectMode = false
                selectedPaths = emptySet()
                onShareFiles(files)
            }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun QuickAppFileRow(
    file: FileItem,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val fmtTime = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isMultiSelect) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black),
                modifier = Modifier.size(22.dp)
            )
        }
        GmyUnifiedFileThumbnail(file = file)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = file.name,
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${fmtTime.format(Date(file.lastModified))}   ${formatReadableBytes(file.sizeBytes)}",
                color = GmyColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickAccessPathSettingsDialog(
    entry: QuickAccessEntryConfig,
    onDismiss: () -> Unit,
    onSave: (QuickAccessEntryConfig) -> Unit
) {
    var pubPaths by remember(entry) { mutableStateOf(entry.effectivePublicPaths()) }
    var dataPaths by remember(entry) { mutableStateOf(entry.effectiveAndroidDataPaths()) }
    var disabledSet by remember(entry) { mutableStateOf(entry.disabledPaths.map { it.lowercase() }.toSet()) }
    var newPathInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceDark,
        title = {
            Column {
                Text("${entry.title} 扫描路径设置", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (entry.packageName.isNotBlank()) {
                    Text("包名：${entry.packageName}", color = GmyColors.TextSecondary, fontSize = 11.sp)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("公共存储路径（Download / Pictures 等）", color = GmyColors.AmberGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                pubPaths.forEach { rel ->
                    val enabled = rel.lowercase() !in disabledSet
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = enabled,
                            onCheckedChange = { checked ->
                                disabledSet = if (checked) disabledSet - rel.lowercase() else disabledSet + rel.lowercase()
                            },
                            colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("/$rel", color = GmyColors.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { pubPaths = pubPaths - rel }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "移除", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (dataPaths.isNotEmpty()) {
                    HorizontalDivider(color = GmyColors.DividerSubtle)
                    Text("Android/data 私有路径", color = GmyColors.ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    dataPaths.forEach { rel ->
                        val enabled = rel.lowercase() !in disabledSet
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    disabledSet = if (checked) disabledSet - rel.lowercase() else disabledSet + rel.lowercase()
                                },
                                colors = CheckboxDefaults.colors(checkedColor = GmyColors.ElectricBlue, checkmarkColor = Color.White),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("/$rel", color = GmyColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { dataPaths = dataPaths - rel }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "移除", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                HorizontalDivider(color = GmyColors.DividerSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newPathInput,
                        onValueChange = { newPathInput = it },
                        placeholder = { Text("添加自定义路径如 Download/QQ", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val clean = newPathInput.trim().removePrefix("/storage/emulated/0/").trimStart('/')
                        if (clean.isNotEmpty()) {
                            if (clean.startsWith("Android/data", ignoreCase = true) || clean.startsWith("Android/obb", ignoreCase = true)) {
                                dataPaths = (dataPaths + clean).distinct()
                            } else {
                                pubPaths = (pubPaths + clean).distinct()
                            }
                            newPathInput = ""
                        }
                    }) {
                        Text("添加", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    entry.copy(
                        relativePath = pubPaths.firstOrNull() ?: entry.relativePath,
                        publicPaths = pubPaths,
                        androidDataPaths = dataPaths,
                        disabledPaths = disabledSet.toList()
                    )
                )
            }) {
                Text("保存并刷新", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

/**
 * 1:1 复刻 1000001938.jpg「更多应用」页面：
 * 扫描本机已安装应用，提取真实系统应用图标 + 黄色圆形 + 添加按钮 + 汇聚文件项数
 */
@Composable
private fun MoreAppsPickerScreen(
    existingPackages: Set<String>,
    allIndexedFiles: List<FileItem>,
    onBack: () -> Unit,
    onAddApp: (DiscoverableAppEntry) -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<DiscoverableAppEntry>>(emptyList()) }
    var isScanning by remember { mutableStateOf(true) }
    var filterQuery by remember { mutableStateOf("") }

    LaunchedEffect(existingPackages, allIndexedFiles.size) {
        isScanning = true
        apps = withContext(Dispatchers.IO) {
            QuickAccessRepository.discoverInstalledAppsWithFiles(context, existingPackages, allIndexedFiles)
        }
        isScanning = false
    }

    val displayedApps = remember(apps, filterQuery) {
        val kw = filterQuery.trim().lowercase()
        if (kw.isEmpty()) apps else apps.filter {
            it.appName.lowercase().contains(kw) || it.packageName.lowercase().contains(kw)
        }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(GmyColors.AmoledBlack)) {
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
                        Text(
                            text = "更多应用 (${apps.size})",
                            color = GmyColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "仅显示本机已安装应用，支持未收录应用自定义目录",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("搜索应用名称或包名...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GmyColors.TextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
    ) { innerPadding ->
        if (isScanning) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GmyColors.AmberGold, strokeWidth = 2.5.dp)
            }
        } else if (displayedApps.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text(
                    text = if (filterQuery.isNotBlank()) "未找到匹配「$filterQuery」的已安装应用" else "暂无更多可添加的已安装应用",
                    color = GmyColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(displayedApps, key = { it.packageName }) { app ->
                    val iconBmp = remember(app.packageName) {
                        QuickAccessRepository.loadAppIconBitmap(context, app.packageName)
                    }
                    val pathSummary = (app.publicPaths + app.androidDataPaths).take(2).joinToString(" · ")
                        .ifBlank { "${app.packageName} · 点击添加后可自定义目录" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onAddApp(app) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(GmyColors.AmberGold),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "添加", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        val appIconSizeDp = GmyAppSettings.fileIconSizeDp
                        if (iconBmp != null) {
                            Image(
                                bitmap = iconBmp,
                                contentDescription = app.appName,
                                modifier = Modifier
                                    .size(appIconSizeDp.dp)
                                    .clip(RoundedCornerShape((appIconSizeDp * 0.24f).dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(appIconSizeDp.dp)
                                    .clip(RoundedCornerShape((appIconSizeDp * 0.24f).dp))
                                    .background(GmyColors.SurfaceElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Apps, contentDescription = null, tint = GmyColors.AmberGold, modifier = Modifier.size((appIconSizeDp * 0.6f).dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = pathSummary,
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (app.itemCount > 0) "${app.itemCount}项" else "添加",
                            color = if (app.itemCount > 0) GmyColors.TextSecondary else GmyColors.AmberGold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAccessGridSection(
    items: List<QuickAccessEntryConfig>,
    countMap: Map<String, Int>,
    isEditMode: Boolean,
    isPinnedSection: Boolean,
    onCardClick: (QuickAccessEntryConfig) -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(4).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { entry ->
                    val count = countMap[entry.id] ?: 0
                    val appIconBmp = remember(entry.packageName) {
                        QuickAccessRepository.loadAppIconBitmap(context, entry.packageName)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(GmyColors.SurfaceDark)
                            .clickable { onCardClick(entry) }
                            .padding(vertical = 14.dp, horizontal = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (appIconBmp != null) {
                                Image(
                                    bitmap = appIconBmp,
                                    contentDescription = entry.title,
                                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                                )
                            } else {
                                Icon(
                                    imageVector = QuickAccessRepository.iconForKey(entry.iconKey),
                                    contentDescription = entry.title,
                                    tint = Color(entry.tintHex),
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Text(
                                text = entry.title,
                                color = GmyColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${count}项",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        if (isEditMode) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (isPinnedSection) GmyColors.DangerRed else GmyColors.AmberGold),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPinnedSection) Icons.Default.Remove else Icons.Default.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                repeat(4 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuickAccessActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = GmyColors.AmberGold, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = GmyColors.TextSecondary, fontSize = 12.sp)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = GmyColors.TextSecondary)
    }
}

@Composable
private fun QuickBottomActionBtn(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = GmyColors.TextPrimary, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, color = GmyColors.TextPrimary, fontSize = 11.sp)
    }
}

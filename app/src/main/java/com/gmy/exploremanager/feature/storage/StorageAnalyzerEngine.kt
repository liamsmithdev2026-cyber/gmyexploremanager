package com.gmy.exploremanager.feature.storage

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.UserHandle
import android.os.UserManager
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.google.gson.Gson
import com.gmy.exploremanager.core.model.AppCachePackageStat
import com.gmy.exploremanager.core.model.CategoryStat
import com.gmy.exploremanager.core.model.DashboardRealtimeCounts
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.FolderSizeEntry
import com.gmy.exploremanager.core.model.StorageAnalysisReport
import com.gmy.exploremanager.core.model.StorageCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.util.EnumMap
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap

/**
 * 阶段四（步骤 15 ~ 17 / Prompt 15 ~ 17）完整实现：
 * 手机存储高速扫描、Shizuku/Root 穿透 Android/data 应用专清统计、按分类 Top 50 大文件池与文件夹体积排行榜引擎
 *
 * 核心能力：
 * 1. 步骤 15：通过 StorageStatsManager 锁定物理卷总容量与可用容量，确保 7 大扇区严格 100% 闭合；
 *    当检测到 Shizuku 已授权或设备具有 Root 权限（如 iQOO Neo8 KernelSU）时，自动穿透扫描
 *    `/storage/emulated/0/Android/data` 与 `/Android/media` 下微信、QQ、抖音、B站、酷安等应用的缓存体积并计入 `APP_CACHE` 扇区。
 * 2. 步骤 16：为每个 `StorageCategory` 独立维护一个容量为 50 的小顶堆，点击任意饼图扇区即可秒级展开该分类下体积最大的前 50 个文件。
 * 3. 步骤 17：在单次遍历中同步累加 `/storage/emulated/0` 下各一级与二级目录的总字节数与文件数，生成 Top 30 文件夹体积排行榜。
 */
data class MediaStoreSignature(
    val version: String,
    val rowCount: Int,
    val maxDateSec: Long,
    val maxRowId: Long,
    val trashCount: Int
)

data class IncrementalSyncOutcome(
    val report: StorageAnalysisReport,
    val changed: Boolean
)

class StorageAnalyzerEngine(private val context: Context) {

    private val sharedGson by lazy { Gson() }

    /**
     * 极速冷启动索引：直接查询系统 MediaStore SQLite 数据库获取全盘实时文件与分类计数，
     * 彻底告别冷启动递归 File.listFiles() 扫盘卡顿，且新拍照片/截屏/下载文件立即秒级同步！
     */
    suspend fun queryMediaStoreFastReport(
        rootDir: File = Environment.getExternalStorageDirectory(),
        maxIndexedFiles: Int = 3000
    ): StorageAnalysisReport = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val (totalBytes, freeBytes) = queryVolumeBytes(rootDir)
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(1L)

        val sizeMap = EnumMapCounter()
        val countMap = EnumMapCount()
        val nonVideoIndexed = ArrayList<FileItem>(maxIndexedFiles.coerceAtLeast(4096))
        val videoIndexedMap = LinkedHashMap<String, FileItem>(512)
        val largeFiles = ArrayList<FileItem>(64)
        val categoryHeaps = EnumMap<StorageCategory, PriorityQueue<FileItem>>(StorageCategory::class.java).apply {
            StorageCategory.entries.forEach { cat ->
                put(cat, PriorityQueue(51, compareBy { it.sizeBytes }))
            }
        }

        var imageCount = 0
        var videoCount = 0
        var audioCount = 0
        var documentCount = 0
        var apkCount = 0
        var archiveCount = 0
        var wechatCount = 0
        var qqCount = 0
        var screenshotCount = 0
        var appCollectionCount = 0
        var vaultCount = 0
        var codeCount = 0

        val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "jar")
        val apkExts = setOf("apk", "apks", "xapk")
        val docExts = StorageCategory.DOCUMENT.extensions
        val imgExts = StorageCategory.IMAGE.extensions
        val vidExts = StorageCategory.VIDEO.extensions
        val audExts = StorageCategory.AUDIO.extensions
        val enabledCodeExts = com.gmy.exploremanager.ui.CodeLanguageManager.getEnabledExtensions(context)
        val allCodeExts = com.gmy.exploremanager.ui.CodeLanguageManager.getAllScannableExtensions(context)

        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                sortOrder
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataCol) ?: continue
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val length = cursor.getLong(sizeCol)
                    val modifiedMs = cursor.getLong(dateCol) * 1000L
                    val ext = name.substringAfterLast('.', "").lowercase()
                    val pathLower = path.lowercase()
                    val nameLower = name.lowercase()

                    val isThumbOrCache = pathLower.contains("/.thumbnails") ||
                        pathLower.contains("/cache/") ||
                        pathLower.contains("/adcache") ||
                        pathLower.contains("/splash") ||
                        pathLower.contains("/android/data/")
                    val cat = classifyFastPath(pathLower, nameLower, ext, length)

                    sizeMap.add(cat, length)
                    countMap.increment(cat)

                    if (!isThumbOrCache) {
                        when {
                            ext in imgExts -> imageCount++
                            isEligibleVideoFile(pathLower, nameLower, ext, length) -> videoCount++
                            ext in audExts -> audioCount++
                            ext in docExts -> documentCount++
                            ext in apkExts -> apkCount++
                            ext in archiveExts -> archiveCount++
                        }
                        if (ext in enabledCodeExts) {
                            codeCount++
                        }
                    }

                    if (pathLower.contains("/weixin/") || pathLower.contains("/micromsg/")) wechatCount++
                    if (pathLower.contains("/qqfile_recv/") || pathLower.contains("/tencent/qq") || pathLower.contains("/mobileqq/")) qqCount++
                    if (pathLower.contains("/screenshots/") || name.startsWith("Screenshot", ignoreCase = true)) screenshotCount++
                    if (pathLower.contains("/download/") || pathLower.contains("/documents/")) appCollectionCount++
                    if (pathLower.contains("/.gmy_vault/")) vaultCount++

                    val item = FileItem(
                        path = path,
                        name = name,
                        isDirectory = false,
                        sizeBytes = length,
                        lastModified = modifiedMs,
                        extension = ext,
                        category = cat
                    )

                    if (length >= 64 * 1024L) {
                        categoryHeaps[cat]?.let { heap ->
                            heap.offer(item)
                            if (heap.size > 50) heap.poll()
                        }
                    }

                    // 绝不因单一分类数量过多而截断其他分类的老文件：视频全量保留，文档/APK/压缩包/音频独立放宽，图片保留上限提高
                    if (isEligibleVideoFile(pathLower, nameLower, ext, length)) {
                        videoIndexedMap.putIfAbsent(path, item)
                        if (length >= 50L * 1024 * 1024 && largeFiles.size < 50) {
                            largeFiles.add(item)
                        }
                    } else if (cat != StorageCategory.APP_CACHE && (cat != StorageCategory.OTHER || ext in archiveExts || ext in apkExts || ext in allCodeExts)) {
                        val capLimit = if (cat == StorageCategory.IMAGE) maxIndexedFiles.coerceAtLeast(6000) else 15000
                        if (nonVideoIndexed.size < capLimit) {
                            nonVideoIndexed.add(item)
                        }
                        if (length >= 50L * 1024 * 1024 && largeFiles.size < 50) {
                            largeFiles.add(item)
                        }
                    }
                }
            }
        }

        // 同步直查 MediaStore.Video + 极速直扫 Download 与缓存发现的老视频，彻底解决 MediaStore 延迟和老视频遗漏！
        queryAllMediaStoreVideos().forEach { v ->
            val existing = videoIndexedMap[v.path]
            if (existing == null) {
                videoIndexedMap[v.path] = v
                sizeMap.add(StorageCategory.VIDEO, v.sizeBytes)
                countMap.increment(StorageCategory.VIDEO)
                videoCount++
            }
        }
        loadCachedDiscoveredVideos().forEach { v ->
            if (!videoIndexedMap.containsKey(v.path) && File(v.path).exists()) {
                videoIndexedMap[v.path] = v
                sizeMap.add(StorageCategory.VIDEO, v.sizeBytes)
                countMap.increment(StorageCategory.VIDEO)
                videoCount++
            }
        }
        scanPriorityDownloadAndMediaDirs(rootDir, downloadOnly = false).forEach { fItem ->
            if (fItem.category == StorageCategory.VIDEO) {
                val prev = videoIndexedMap[fItem.path]
                if (prev == null) {
                    videoIndexedMap[fItem.path] = fItem
                    sizeMap.add(StorageCategory.VIDEO, fItem.sizeBytes)
                    countMap.increment(StorageCategory.VIDEO)
                    videoCount++
                    categoryHeaps[StorageCategory.VIDEO]?.let { heap ->
                        if (fItem.sizeBytes >= 64 * 1024L) {
                            heap.offer(fItem)
                            if (heap.size > 50) heap.poll()
                        }
                    }
                } else if (fItem.sizeBytes != prev.sizeBytes || fItem.lastModified > prev.lastModified) {
                    videoIndexedMap[fItem.path] = fItem
                }
            }
        }

        val indexedFiles = ArrayList<FileItem>(videoIndexedMap.size + nonVideoIndexed.size).apply {
            addAll(videoIndexedMap.values.sortedByDescending { it.lastModified })
            addAll(nonVideoIndexed)
        }
        videoCount = maxOf(videoCount, videoIndexedMap.size)

        // 并发采集真实「已安装应用与数据」及「应用缓存」体积，彻底告别全塞进「其他与系统文件」
        val appBreakdown = queryInstalledAppsStorageBreakdown()
        if (appBreakdown.appAndDataBytes > 0L) {
            sizeMap.add(StorageCategory.APPS, appBreakdown.appAndDataBytes)
            countMap.addCount(StorageCategory.APPS, appBreakdown.appCount)
        }
        if (appBreakdown.appCacheBytes > 0L) {
            val mediaCacheBytes = sizeMap.get(StorageCategory.APP_CACHE)
            val extraCache = (appBreakdown.appCacheBytes - mediaCacheBytes).coerceAtLeast(0L)
            if (extraCache > 0L) {
                sizeMap.add(StorageCategory.APP_CACHE, extraCache)
            }
        }

        // 统计真实本应用回收站 (.gmy_trash) 数量
        val trashDir = File(rootDir, ".gmy_trash")
        val recycleBinCount = if (trashDir.exists() && trashDir.isDirectory) {
            trashDir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
        } else 0

        val scannedSum = sizeMap.total()
        val rawResidualBytes = (usedBytes - scannedSum).coerceAtLeast(0L)
        val osFirmwareBytes = computeOsFirmwareBytes(rootDir, totalBytes)
        val actualSystemBytes: Long
        val ungrantedAppBytes: Long
        if (!appBreakdown.exactFromUsageStats && rawResidualBytes > osFirmwareBytes) {
            actualSystemBytes = maxOf(osFirmwareBytes, minOf(rawResidualBytes, 24L * 1024 * 1024 * 1024L))
            ungrantedAppBytes = (rawResidualBytes - actualSystemBytes).coerceAtLeast(0L)
            if (ungrantedAppBytes > 0L) {
                sizeMap.add(StorageCategory.APPS, ungrantedAppBytes)
            }
        } else {
            actualSystemBytes = rawResidualBytes
            ungrantedAppBytes = 0L
        }
        sizeMap.add(StorageCategory.SYSTEM, actualSystemBytes)

        val stats = StorageCategory.entries.map { category ->
            val bytes = sizeMap.get(category)
            CategoryStat(
                category = category,
                sizeBytes = bytes,
                fileCount = countMap.get(category),
                ratioOfUsed = (bytes.toDouble() / usedBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            )
        }.filter { it.sizeBytes > 0L || it.fileCount > 0 }.sortedByDescending { it.sizeBytes }

        val categoryTopFilesMap = categoryHeaps.entries.associate { (cat, heap) ->
            cat to heap.toList().sortedByDescending { it.sizeBytes }
        }.toMutableMap()
        if (appBreakdown.topAppItems.isNotEmpty() || ungrantedAppBytes > 0L) {
            val appList = ArrayList<FileItem>(appBreakdown.topAppItems.size + 1)
            if (ungrantedAppBytes > 0L) {
                appList.add(
                    FileItem(
                        path = "action://grant_usage_stats",
                        name = "未授权「使用情况权限」的应用数据与 Android/data（点此授权后按应用拆分）",
                        isDirectory = false,
                        sizeBytes = ungrantedAppBytes,
                        lastModified = System.currentTimeMillis(),
                        extension = "app",
                        category = StorageCategory.APPS
                    )
                )
            }
            appList.addAll(appBreakdown.topAppItems)
            categoryTopFilesMap[StorageCategory.APPS] = appList
        }
        val sysBreakdownItems = buildSystemBreakdownItems(
            usedBytes = usedBytes,
            unindexedSystemBytes = actualSystemBytes,
            osFirmwareBytes = osFirmwareBytes,
            appBreakdown = appBreakdown,
            folderRankings = emptyList(),
            rootDir = rootDir
        )
        if (sysBreakdownItems.isNotEmpty()) {
            categoryTopFilesMap[StorageCategory.SYSTEM] = sysBreakdownItems
        }

        val counts = DashboardRealtimeCounts(
            imageCount = imageCount,
            videoCount = videoCount,
            audioCount = audioCount,
            documentCount = documentCount,
            apkCount = apkCount,
            archiveCount = archiveCount,
            tagCount = codeCount,
            vaultCount = vaultCount,
            wechatCount = wechatCount,
            qqCount = qqCount,
            screenshotCount = screenshotCount,
            appCollectionCount = appCollectionCount,
            recycleBinCount = recycleBinCount
        )
        saveCachedCounts(counts, totalBytes, freeBytes, stats)
        saveMediaStoreSignature(probeMediaStoreSignature(rootDir))

        StorageAnalysisReport(
            totalStorageBytes = totalBytes,
            usedStorageBytes = usedBytes,
            freeStorageBytes = freeBytes,
            categoryStats = stats,
            largestFiles = largeFiles,
            categoryTopFiles = categoryTopFilesMap,
            appCachePackages = appBreakdown.appCachePackages,
            privilegedScanActive = appBreakdown.exactFromUsageStats,
            allIndexedFiles = indexedFiles,
            dashboardCounts = counts,
            emptyFoldersCount = 0,
            redundantApkCount = apkCount,
            scanDurationMs = System.currentTimeMillis() - startMs
        )
    }

    /**
     * 增量同步引擎：仅耗时 ~2ms 比对 MediaStore 版本、行数与最新修改时间戳。
     * - 无变化：直接复用现有报告，0 全盘重扫、0 内存抖动、0 计数归零！
     * - 少量增删：只清理不存在的路径 + 只查询最后同步时间戳之后新增的文件并增量更新计数！
     * - 首次使用或大批量变动 (>120 项)：回退到快速全量同步。
     */
    suspend fun syncMediaStoreIncremental(
        currentReport: StorageAnalysisReport?,
        rootDir: File = Environment.getExternalStorageDirectory(),
        maxIndexedFiles: Int = 3000
    ): IncrementalSyncOutcome = withContext(Dispatchers.IO) {
        val currentSig = probeMediaStoreSignature(rootDir)
        val savedSig = loadMediaStoreSignature()

        if (currentReport != null &&
            currentReport.allIndexedFiles.isNotEmpty() &&
            savedSig != null &&
            savedSig == currentSig
        ) {
            // 即使 MediaStore 版本未变：
            // 1) 直扫 Download 等高优先级目录（发现新下载与覆盖替换的文件）；
            // 2) 抽检最近文件在磁盘上的真实大小/时间戳，捕捉同路径替换与删除！
            val diskAdded = scanPriorityDownloadAndMediaDirs(rootDir, downloadOnly = true)
            val existingByPath = currentReport.allIndexedFiles.associateBy { it.path }
            val freshDiskHits = diskAdded.filter { candidate ->
                val prev = existingByPath[candidate.path]
                prev == null || candidate.sizeBytes != prev.sizeBytes || candidate.lastModified != prev.lastModified
            }
            var anyRecentChanged = false
            val checkedExisting = ArrayList<FileItem>(currentReport.allIndexedFiles.size)
            currentReport.allIndexedFiles.forEachIndexed { idx, item ->
                if (idx < 350) {
                    val f = File(item.path)
                    if (!f.exists()) {
                        anyRecentChanged = true
                        return@forEachIndexed
                    }
                    val diskLen = f.length()
                    val diskMod = f.lastModified()
                    if (diskLen > 0L && (diskLen != item.sizeBytes || diskMod != item.lastModified)) {
                        anyRecentChanged = true
                        checkedExisting.add(item.copy(sizeBytes = diskLen, lastModified = diskMod))
                    } else {
                        checkedExisting.add(item)
                    }
                } else {
                    checkedExisting.add(item)
                }
            }
            if (freshDiskHits.isEmpty() && !anyRecentChanged) {
                return@withContext IncrementalSyncOutcome(currentReport, changed = false)
            }
            val replacedPaths = freshDiskHits.map { it.path }.toSet()
            val merged = mergePreservingAllVideos(
                freshDiskHits + checkedExisting.filter { it.path !in replacedPaths },
                maxIndexedFiles.coerceAtLeast(8000)
            )
            val addedVideoDelta = freshDiskHits.count { !existingByPath.containsKey(it.path) && it.category == StorageCategory.VIDEO }
            val updatedCounts = currentReport.dashboardCounts.copy(
                videoCount = (currentReport.dashboardCounts.videoCount + addedVideoDelta)
                    .coerceAtLeast(merged.count { it.category == StorageCategory.VIDEO || it.extension.lowercase() in StorageCategory.VIDEO.extensions })
            )
            val updatedLarge = merged.filter { it.sizeBytes >= 50L * 1024 * 1024 }
                .sortedByDescending { it.sizeBytes }.take(50)
            saveCachedCounts(updatedCounts, currentReport.totalStorageBytes, currentReport.freeStorageBytes, currentReport.categoryStats)
            return@withContext IncrementalSyncOutcome(
                report = currentReport.copy(
                    largestFiles = updatedLarge,
                    allIndexedFiles = merged,
                    dashboardCounts = updatedCounts
                ),
                changed = true
            )
        }

        if (currentReport != null &&
            currentReport.allIndexedFiles.isNotEmpty() &&
            savedSig != null &&
            savedSig.maxDateSec > 0L &&
            kotlin.math.abs(currentSig.rowCount - savedSig.rowCount) <= 120
        ) {
            val startMs = System.currentTimeMillis()
            val (totalBytes, freeBytes) = queryVolumeBytes(rootDir)
            val usedBytes = (totalBytes - freeBytes).coerceAtLeast(1L)

            val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "jar")
            val apkExts = setOf("apk", "apks", "xapk")
            val docExts = StorageCategory.DOCUMENT.extensions
            val imgExts = StorageCategory.IMAGE.extensions
            val vidExts = StorageCategory.VIDEO.extensions
            val audExts = StorageCategory.AUDIO.extensions

            val keptMap = LinkedHashMap<String, FileItem>(currentReport.allIndexedFiles.size)
            val removed = ArrayList<FileItem>()
            var anyReplacedInKept = false

            for (item in currentReport.allIndexedFiles) {
                val f = File(item.path)
                if (f.exists()) {
                    val diskLen = f.length()
                    val diskMod = f.lastModified()
                    if (diskLen > 0L && (diskLen != item.sizeBytes || diskMod != item.lastModified)) {
                        anyReplacedInKept = true
                        keptMap[item.path] = item.copy(sizeBytes = diskLen, lastModified = diskMod)
                    } else {
                        keptMap[item.path] = item
                    }
                } else {
                    removed.add(item)
                }
            }

            val added = ArrayList<FileItem>()
            val projection = arrayOf(
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED
            )
            runCatching {
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    "${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?",
                    arrayOf((savedSig.maxDateSec - 2L).coerceAtLeast(0L).toString()),
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataCol) ?: continue
                        val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                        val length = cursor.getLong(sizeCol)
                        val modifiedMs = cursor.getLong(dateCol) * 1000L
                        val prev = keptMap[path]
                        if (prev != null && prev.sizeBytes == length && prev.lastModified == modifiedMs) {
                            continue
                        }
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val pathLower = path.lowercase()
                        val nameLower = name.lowercase()
                        val cat = classifyFastPath(pathLower, nameLower, ext, length)
                        if (cat != StorageCategory.OTHER || ext in archiveExts || ext in apkExts) {
                            val newItem = FileItem(
                                path = path,
                                name = name,
                                isDirectory = false,
                                sizeBytes = length,
                                lastModified = modifiedMs,
                                extension = ext,
                                category = cat
                            )
                            if (prev == null) {
                                added.add(newItem)
                            }
                            keptMap[path] = newItem
                        }
                    }
                }
            }
            // 同时增量探测 Download 等高优先级目录（捕捉新增和同路径替换）
            scanPriorityDownloadAndMediaDirs(rootDir, downloadOnly = true).forEach { fItem ->
                val prev = keptMap[fItem.path]
                if (prev == null) {
                    added.add(fItem)
                    keptMap[fItem.path] = fItem
                } else if (fItem.sizeBytes != prev.sizeBytes || fItem.lastModified != prev.lastModified) {
                    anyReplacedInKept = true
                    keptMap[fItem.path] = fItem
                }
            }

            if (added.isEmpty() && removed.isEmpty() && !anyReplacedInKept && currentSig.trashCount == savedSig.trashCount) {
                saveMediaStoreSignature(currentSig)
                return@withContext IncrementalSyncOutcome(currentReport, changed = false)
            }
            val kept = keptMap.values.toList()

            val baseCounts = currentReport.dashboardCounts
            var imgC = baseCounts.imageCount
            var vidC = baseCounts.videoCount
            var audC = baseCounts.audioCount
            var docC = baseCounts.documentCount
            var apkC = baseCounts.apkCount
            var arcC = baseCounts.archiveCount
            var wxC = baseCounts.wechatCount
            var qqC = baseCounts.qqCount
            var scrC = baseCounts.screenshotCount
            var appColC = baseCounts.appCollectionCount
            var vltC = baseCounts.vaultCount

            fun applyDelta(item: FileItem, delta: Int) {
                val ext = item.extension.lowercase()
                val pathLower = item.path.lowercase()
                when {
                    ext in imgExts -> imgC += delta
                    ext in vidExts -> vidC += delta
                    ext in audExts -> audC += delta
                    ext in docExts -> docC += delta
                    ext in apkExts -> apkC += delta
                    ext in archiveExts -> arcC += delta
                }
                if (pathLower.contains("/weixin/") || pathLower.contains("/micromsg/")) wxC += delta
                if (pathLower.contains("/qqfile_recv/") || pathLower.contains("/tencent/qq") || pathLower.contains("/mobileqq/")) qqC += delta
                if (pathLower.contains("/screenshots/") || item.name.startsWith("Screenshot", ignoreCase = true)) scrC += delta
                if (pathLower.contains("/download/") || pathLower.contains("/documents/")) appColC += delta
                if (pathLower.contains("/.gmy_vault/")) vltC += delta
            }

            removed.forEach { applyDelta(it, -1) }
            added.forEach { applyDelta(it, +1) }

            val updatedCounts = baseCounts.copy(
                imageCount = imgC.coerceAtLeast(0),
                videoCount = vidC.coerceAtLeast(0),
                audioCount = audC.coerceAtLeast(0),
                documentCount = docC.coerceAtLeast(0),
                apkCount = apkC.coerceAtLeast(0),
                archiveCount = arcC.coerceAtLeast(0),
                vaultCount = vltC.coerceAtLeast(0),
                wechatCount = wxC.coerceAtLeast(0),
                qqCount = qqC.coerceAtLeast(0),
                screenshotCount = scrC.coerceAtLeast(0),
                appCollectionCount = appColC.coerceAtLeast(0),
                recycleBinCount = currentSig.trashCount
            )
            val mergedList = mergePreservingAllVideos(added + kept, maxIndexedFiles)
            val updatedLarge = mergedList.filter { it.sizeBytes >= 50L * 1024 * 1024 }
                .sortedByDescending { it.sizeBytes }.take(50)

            saveCachedCounts(updatedCounts, totalBytes, freeBytes, currentReport.categoryStats)
            saveMediaStoreSignature(currentSig)

            return@withContext IncrementalSyncOutcome(
                report = currentReport.copy(
                    totalStorageBytes = totalBytes,
                    usedStorageBytes = usedBytes,
                    freeStorageBytes = freeBytes,
                    largestFiles = updatedLarge,
                    allIndexedFiles = mergedList,
                    dashboardCounts = updatedCounts,
                    redundantApkCount = updatedCounts.apkCount,
                    scanDurationMs = System.currentTimeMillis() - startMs
                ),
                changed = true
            )
        }

        val fullReport = queryMediaStoreFastReport(rootDir, maxIndexedFiles)
        IncrementalSyncOutcome(fullReport, changed = true)
    }

    private fun probeMediaStoreSignature(rootDir: File): MediaStoreSignature {
        val ver = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.getVersion(context)
            }
        }.getOrDefault("v0")
        var count = 0
        var maxDate = 0L
        var maxId = 0L
        runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATE_MODIFIED),
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
            )?.use { c ->
                count = c.count
                if (c.moveToFirst()) {
                    maxId = c.getLong(0)
                    maxDate = c.getLong(1)
                }
            }
        }
        val trashDir = File(rootDir, ".gmy_trash")
        val trashCount = if (trashDir.exists() && trashDir.isDirectory) {
            trashDir.list()?.count { !it.startsWith(".") } ?: 0
        } else 0
        return MediaStoreSignature(ver, count, maxDate, maxId, trashCount)
    }

    fun peekFastDashboardReportSync(): StorageAnalysisReport? {
        val prefs = context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
        val total = prefs.getLong("volume_total_v1", 0L)
        if (total <= 0L) return null
        val free = prefs.getLong("volume_free_v1", 0L)
        val used = (total - free).coerceAtLeast(1L)
        val counts = DashboardRealtimeCounts(
            imageCount = prefs.getInt("p_img", -1).takeIf { it >= 0 } ?: return null,
            videoCount = prefs.getInt("p_vid", 0),
            audioCount = prefs.getInt("p_aud", 0),
            documentCount = prefs.getInt("p_doc", 0),
            apkCount = prefs.getInt("p_apk", 0),
            archiveCount = prefs.getInt("p_arc", 0),
            tagCount = prefs.getInt("p_tag", 0),
            vaultCount = prefs.getInt("p_vlt", 0),
            wechatCount = prefs.getInt("p_wx", 0),
            qqCount = prefs.getInt("p_qq", 0),
            screenshotCount = prefs.getInt("p_scr", 0),
            appCollectionCount = prefs.getInt("p_col", 0),
            recycleBinCount = prefs.getInt("p_rec", 0)
        )
        return StorageAnalysisReport(
            totalStorageBytes = total,
            usedStorageBytes = used,
            freeStorageBytes = free,
            categoryStats = emptyList(),
            largestFiles = emptyList(),
            allIndexedFiles = emptyList(),
            dashboardCounts = counts,
            emptyFoldersCount = 0,
            redundantApkCount = counts.apkCount,
            scanDurationMs = 0L
        )
    }

    fun buildInstantVolumeSnapshot(rootDir: File = Environment.getExternalStorageDirectory()): StorageAnalysisReport {
        val (totalBytes, freeBytes) = queryVolumeBytes(rootDir)
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(1L)
        return StorageAnalysisReport(
            totalStorageBytes = totalBytes,
            usedStorageBytes = usedBytes,
            freeStorageBytes = freeBytes,
            categoryStats = loadCachedCategoryStats(),
            largestFiles = emptyList(),
            allIndexedFiles = emptyList(),
            dashboardCounts = loadCachedCounts(),
            emptyFoldersCount = 0,
            redundantApkCount = 0,
            scanDurationMs = 0L
        )
    }

    private fun saveMediaStoreSignature(sig: MediaStoreSignature) {
        runCatching {
            context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
                .edit()
                .putString("media_sig_v1", sharedGson.toJson(sig))
                .apply()
        }
    }

    private fun loadMediaStoreSignature(): MediaStoreSignature? {
        return runCatching {
            val raw = context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
                .getString("media_sig_v1", null) ?: return null
            sharedGson.fromJson(raw, MediaStoreSignature::class.java)
        }.getOrNull()
    }

    private fun saveCachedCounts(
        counts: DashboardRealtimeCounts,
        totalBytes: Long = 0L,
        freeBytes: Long = 0L,
        stats: List<CategoryStat> = emptyList()
    ) {
        runCatching {
            val editor = context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
                .edit()
                .putString("counts_v1", sharedGson.toJson(counts))
                .putInt("p_img", counts.imageCount)
                .putInt("p_vid", counts.videoCount)
                .putInt("p_aud", counts.audioCount)
                .putInt("p_doc", counts.documentCount)
                .putInt("p_apk", counts.apkCount)
                .putInt("p_arc", counts.archiveCount)
                .putInt("p_tag", counts.tagCount)
                .putInt("p_vlt", counts.vaultCount)
                .putInt("p_wx", counts.wechatCount)
                .putInt("p_qq", counts.qqCount)
                .putInt("p_scr", counts.screenshotCount)
                .putInt("p_col", counts.appCollectionCount)
                .putInt("p_rec", counts.recycleBinCount)
            if (totalBytes > 0L) {
                editor.putLong("volume_total_v1", totalBytes)
                editor.putLong("volume_free_v1", freeBytes)
            }
            if (stats.isNotEmpty()) {
                editor.putString("cat_stats_v3", sharedGson.toJson(stats))
            }
            editor.apply()
        }
    }

    private fun loadCachedCategoryStats(): List<CategoryStat> {
        return runCatching {
            val raw = context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
                .getString("cat_stats_v3", null) ?: return emptyList()
            val arr = sharedGson.fromJson(raw, Array<CategoryStat>::class.java)
            arr?.toList() ?: emptyList()
        }.getOrDefault(emptyList())
    }

    private fun loadCachedCounts(): DashboardRealtimeCounts {
        return runCatching {
            val raw = context.getSharedPreferences("gmy_dashboard_cache", Context.MODE_PRIVATE)
                .getString("counts_v1", null) ?: return DashboardRealtimeCounts()
            sharedGson.fromJson(raw, DashboardRealtimeCounts::class.java) ?: DashboardRealtimeCounts()
        }.getOrDefault(DashboardRealtimeCounts())
    }

    suspend fun analyzePrimaryStorage(
        rootDir: File = Environment.getExternalStorageDirectory(),
        topNLargeFiles: Int = 50,
        maxIndexedFiles: Int = 4000,
        minLargeFileBytes: Long = 10L * 1024 * 1024, // 10 MB 即可进入大文件候选池
        deepPrivilegedScan: Boolean = false
    ): StorageAnalysisReport = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()

        // 1. 获取物理卷总容量与可用容量
        val (totalBytes, freeBytes) = queryVolumeBytes(rootDir)
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(1L)

        // 2. 初始化各大分类计数器与每个分类独立的 Top 50 大文件小顶堆（步骤 16）
        val sizeMap = EnumMapCounter()
        val countMap = EnumMapCount()
        val largeFileHeap = PriorityQueue<FileItem>(topNLargeFiles + 1, compareBy { it.sizeBytes })
        val indexedFilesHeap = PriorityQueue<FileItem>(maxIndexedFiles + 1, compareBy { it.lastModified })
        val allDiscoveredVideos = ArrayList<FileItem>(256)
        val categoryHeaps = EnumMap<StorageCategory, PriorityQueue<FileItem>>(StorageCategory::class.java).apply {
            StorageCategory.entries.forEach { cat ->
                put(cat, PriorityQueue(topNLargeFiles + 1, compareBy { it.sizeBytes }))
            }
        }

        // 步骤 17：一级与二级目录体积累加器 (dirPath -> [sizeBytes, fileCount])
        val folderSizeMap = HashMap<String, LongArray>()
        val rootPath = rootDir.absolutePath

        var emptyFoldersCount = 0
        var imageCount = 0
        var videoCount = 0
        var audioCount = 0
        var documentCount = 0
        var apkCount = 0
        var archiveCount = 0
        var vaultCount = 0
        var wechatCount = 0
        var qqCount = 0
        var screenshotCount = 0
        var appCollectionCount = 0
        var recycleBinCount = 0
        var codeCount = 0

        val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "jar")
        val apkExts = setOf("apk", "apks", "xapk")
        val enabledCodeExts = com.gmy.exploremanager.ui.CodeLanguageManager.getEnabledExtensions(context)

        fun recordFolderBytes(file: File, bytes: Long) {
            val rel = file.absolutePath.removePrefix(rootPath).trimStart('/')
            val parts = rel.split('/')
            if (parts.size >= 2) {
                // 一级目录
                val level1Path = "$rootPath/${parts[0]}"
                val entry1 = folderSizeMap.getOrPut(level1Path) { LongArray(2) }
                entry1[0] += bytes
                entry1[1] += 1L
                // 二级目录
                if (parts.size >= 3) {
                    val level2Path = "$rootPath/${parts[0]}/${parts[1]}"
                    val entry2 = folderSizeMap.getOrPut(level2Path) { LongArray(2) }
                    entry2[0] += bytes
                    entry2[1] += 1L
                }
            }
        }

        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            if (children.isEmpty() && dir != rootDir) {
                emptyFoldersCount++
                return
            }
            for (child in children) {
                if (child.isDirectory) {
                    val dirName = child.name
                    if (dirName != "proc" && dirName != "sys" && dirName != "Android") {
                        walk(child)
                    } else if (dirName == "Android") {
                        val mediaDir = File(child, "media")
                        if (mediaDir.exists()) walk(mediaDir)
                    }
                } else {
                    val length = child.length()
                    val ext = child.extension.lowercase()
                    val pathLower = child.absolutePath.lowercase()
                    val cat = StorageCategory.classify(child)

                    sizeMap.add(cat, length)
                    countMap.increment(cat)
                    recordFolderBytes(child, length)

                    // 八宫格精准分类计数
                    when {
                        cat == StorageCategory.IMAGE -> imageCount++
                        cat == StorageCategory.VIDEO -> videoCount++
                        cat == StorageCategory.AUDIO -> audioCount++
                        cat == StorageCategory.DOCUMENT -> documentCount++
                        ext in apkExts -> apkCount++
                        ext in archiveExts -> archiveCount++
                    }
                    if (ext in enabledCodeExts) {
                        codeCount++
                    }

                    // 快捷访问精准路径匹配计数
                    if (pathLower.contains("/weixin/") || pathLower.contains("/micromsg/")) {
                        wechatCount++
                    }
                    if (pathLower.contains("/qqfile_recv/") || pathLower.contains("/tencent/qq") || pathLower.contains("/mobileqq/")) {
                        qqCount++
                    }
                    if (pathLower.contains("/screenshots/") || child.name.startsWith("Screenshot", ignoreCase = true)) {
                        screenshotCount++
                    }
                    if (pathLower.contains("/download/") || pathLower.contains("/documents/")) {
                        appCollectionCount++
                    }
                    if (pathLower.contains("/.gmy_trash/")) {
                        recycleBinCount++
                    }
                    if (pathLower.contains("/.gmy_vault/")) {
                        vaultCount++
                    }

                    val fileItem = FileItem(
                        path = child.absolutePath,
                        name = child.name,
                        isDirectory = false,
                        sizeBytes = length,
                        lastModified = child.lastModified(),
                        extension = ext,
                        category = cat
                    )

                    // 压入对应分类的 Top 50 小顶堆（步骤 16）
                    if (length >= 64 * 1024L) {
                        categoryHeaps[cat]?.let { heap ->
                            heap.offer(fileItem)
                            if (heap.size > topNLargeFiles) {
                                heap.poll()
                            }
                        }
                    }

                    if (cat == StorageCategory.VIDEO) {
                        allDiscoveredVideos.add(fileItem)
                    } else if (cat != StorageCategory.OTHER || ext in archiveExts || ext in apkExts) {
                        indexedFilesHeap.offer(fileItem)
                        if (indexedFilesHeap.size > maxIndexedFiles) {
                            indexedFilesHeap.poll()
                        }
                    }

                    if (length >= minLargeFileBytes) {
                        largeFileHeap.offer(fileItem)
                        if (largeFileHeap.size > topNLargeFiles) {
                            largeFileHeap.poll()
                        }
                    }
                }
            }
        }

        walk(rootDir)

        // 3. 并发采集「已安装应用与数据」+「应用缓存」（优先 StorageStatsManager 精准统计，并兼容 Android/data 穿透）
        val appBreakdown = queryInstalledAppsStorageBreakdown()
        if (appBreakdown.appAndDataBytes > 0L) {
            sizeMap.add(StorageCategory.APPS, appBreakdown.appAndDataBytes)
            countMap.addCount(StorageCategory.APPS, appBreakdown.appCount)
        }
        val (privilegedOk, privilegedAppCaches) = if (deepPrivilegedScan) {
            scanAndroidDataAppCaches(rootDir)
        } else {
            Pair(false, emptyList())
        }
        val appCachePackages = (privilegedAppCaches + appBreakdown.appCachePackages)
            .distinctBy { it.packageName }
            .sortedByDescending { it.cacheBytes }
        val extraAndroidDataBytes = privilegedAppCaches.sumOf { it.cacheBytes }
        val targetCacheBytes = maxOf(extraAndroidDataBytes, appBreakdown.appCacheBytes)
        val currentCacheBytes = sizeMap.get(StorageCategory.APP_CACHE)
        if (targetCacheBytes > currentCacheBytes) {
            sizeMap.add(StorageCategory.APP_CACHE, targetCacheBytes - currentCacheBytes)
        }
        if (appCachePackages.isNotEmpty()) {
            countMap.addCount(StorageCategory.APP_CACHE, appCachePackages.size)
            val androidDataKey = "$rootPath/Android/data"
            folderSizeMap[androidDataKey] = longArrayOf(targetCacheBytes, appCachePackages.size.toLong())
        }

        // 4. 精准隔离 OS 系统占用与未授权应用私有数据，避免将应用数据错误划入「系统占用」
        val scannedSum = sizeMap.total()
        val rawResidualBytes = (usedBytes - scannedSum).coerceAtLeast(0L)
        val osFirmwareBytes = computeOsFirmwareBytes(rootDir, totalBytes)
        val actualSystemBytes: Long
        val ungrantedAppBytes: Long
        if (!appBreakdown.exactFromUsageStats && rawResidualBytes > osFirmwareBytes) {
            actualSystemBytes = maxOf(osFirmwareBytes, minOf(rawResidualBytes, 24L * 1024 * 1024 * 1024L))
            ungrantedAppBytes = (rawResidualBytes - actualSystemBytes).coerceAtLeast(0L)
            if (ungrantedAppBytes > 0L) {
                sizeMap.add(StorageCategory.APPS, ungrantedAppBytes)
            }
        } else {
            actualSystemBytes = rawResidualBytes
            ungrantedAppBytes = 0L
        }
        sizeMap.add(StorageCategory.SYSTEM, actualSystemBytes)

        val stats = StorageCategory.entries.map { category ->
            val bytes = sizeMap.get(category)
            CategoryStat(
                category = category,
                sizeBytes = bytes,
                fileCount = countMap.get(category),
                ratioOfUsed = (bytes.toDouble() / usedBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            )
        }.filter { it.sizeBytes > 0L || it.fileCount > 0 }.sortedByDescending { it.sizeBytes }

        val topFiles = largeFileHeap.toList().sortedByDescending { it.sizeBytes }
        val allIndexed = (allDiscoveredVideos.sortedByDescending { it.lastModified } + indexedFilesHeap.toList().sortedByDescending { it.lastModified })
            .distinctBy { it.path }

        val categoryTopFilesMap = categoryHeaps.entries.associate { (cat, heap) ->
            cat to heap.toList().sortedByDescending { it.sizeBytes }
        }.toMutableMap()
        if (appBreakdown.topAppItems.isNotEmpty() || ungrantedAppBytes > 0L) {
            val appList = ArrayList<FileItem>(appBreakdown.topAppItems.size + 1)
            if (ungrantedAppBytes > 0L) {
                appList.add(
                    FileItem(
                        path = "action://grant_usage_stats",
                        name = "未授权「使用情况权限」的应用数据与 Android/data（点此授权后按应用拆分）",
                        isDirectory = false,
                        sizeBytes = ungrantedAppBytes,
                        lastModified = System.currentTimeMillis(),
                        extension = "app",
                        category = StorageCategory.APPS
                    )
                )
            }
            appList.addAll(appBreakdown.topAppItems)
            categoryTopFilesMap[StorageCategory.APPS] = appList
        }

        // 步骤 17：生成前 30 个最大的一级/二级目录体积排行榜
        val folderRankings = folderSizeMap.entries
            .map { (path, pair) ->
                val f = File(path)
                val bytes = pair[0]
                val count = pair[1].toInt()
                FolderSizeEntry(
                    path = path,
                    name = f.name,
                    parentPath = f.parentFile?.absolutePath ?: rootPath,
                    sizeBytes = bytes,
                    fileCount = count,
                    ratioOfUsed = (bytes.toDouble() / usedBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                )
            }
            .sortedByDescending { it.sizeBytes }
            .take(40)

        val sysBreakdownItems = buildSystemBreakdownItems(
            usedBytes = usedBytes,
            unindexedSystemBytes = actualSystemBytes,
            osFirmwareBytes = osFirmwareBytes,
            appBreakdown = appBreakdown,
            folderRankings = folderRankings,
            rootDir = rootDir
        )
        if (sysBreakdownItems.isNotEmpty()) {
            categoryTopFilesMap[StorageCategory.SYSTEM] = sysBreakdownItems
        }

        val realtimeCounts = DashboardRealtimeCounts(
            imageCount = imageCount,
            videoCount = videoCount,
            audioCount = audioCount,
            documentCount = documentCount,
            apkCount = apkCount,
            archiveCount = archiveCount,
            tagCount = codeCount,
            vaultCount = vaultCount,
            wechatCount = wechatCount,
            qqCount = qqCount,
            screenshotCount = screenshotCount,
            appCollectionCount = appCollectionCount,
            recycleBinCount = recycleBinCount
        )

        StorageAnalysisReport(
            totalStorageBytes = totalBytes,
            usedStorageBytes = usedBytes,
            freeStorageBytes = freeBytes,
            categoryStats = stats,
            largestFiles = topFiles,
            categoryTopFiles = categoryTopFilesMap,
            folderRankings = folderRankings,
            appCachePackages = appCachePackages,
            privilegedScanActive = privilegedOk,
            allIndexedFiles = allIndexed,
            dashboardCounts = realtimeCounts,
            emptyFoldersCount = emptyFoldersCount,
            redundantApkCount = apkCount,
            scanDurationMs = System.currentTimeMillis() - startMs
        )
    }

    /**
     * 步骤 15 (Prompt 15)：通过 Root (`su -c`) 或 Shizuku (`Shizuku.newProcess`) 穿透扫描 `/storage/emulated/0/Android/data`
     */
    private fun scanAndroidDataAppCaches(rootDir: File): Pair<Boolean, List<AppCachePackageStat>> {
        val targetApps = mapOf(
            "com.tencent.mm" to "微信 (WeChat)",
            "com.tencent.mobileqq" to "QQ",
            "com.ss.android.ugc.aweme" to "抖音 (Douyin)",
            "tv.danmaku.bili" to "哔哩哔哩 (Bilibili)",
            "com.coolapk.market" to "酷安 (Coolapk)",
            "org.telegram.messenger" to "Telegram",
            "com.baidu.netdisk" to "百度网盘"
        )

        val results = mutableListOf<AppCachePackageStat>()
        var privilegedUsed = false

        val shizukuReady = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        for ((pkg, label) in targetApps) {
            val dataDir = File(rootDir, "Android/data/$pkg")
            val mediaDir = File(rootDir, "Android/media/$pkg")
            var totalPkgBytes = 0L

            if (mediaDir.exists() && mediaDir.canRead()) {
                totalPkgBytes += computeDirSizeFast(mediaDir, maxDepth = 4)
            }

            if (dataDir.exists() && dataDir.canRead()) {
                totalPkgBytes += computeDirSizeFast(dataDir, maxDepth = 4)
            } else {
                // 尝试使用 Root 或 Shizuku 执行 `du -sk /storage/emulated/0/Android/data/<pkg>`
                val cmd = "du -sk ${dataDir.absolutePath} 2>/dev/null"
                val kbOutput = runPrivilegedCommand(cmd, shizukuReady)
                if (!kbOutput.isNullOrBlank()) {
                    privilegedUsed = true
                    val kb = kbOutput.trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: 0L
                    totalPkgBytes += kb * 1024L
                }
            }

            if (totalPkgBytes > 0L) {
                results.add(
                    AppCachePackageStat(
                        packageName = pkg,
                        appLabel = label,
                        cacheBytes = totalPkgBytes,
                        dataPath = dataDir.absolutePath
                    )
                )
            }
        }

        return Pair(privilegedUsed || shizukuReady, results.sortedByDescending { it.cacheBytes })
    }

    private fun runPrivilegedCommand(cmd: String, shizukuReady: Boolean): String? {
        // 1. 优先尝试 KernelSU / Magisk Root (`su -c`)
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = proc.inputStream.bufferedReader().readText()
            if (proc.waitFor() == 0 && out.isNotBlank()) {
                return out
            }
        }
        // 2. 回退尝试 Shizuku RemoteProcess
        if (shizukuReady) {
            runCatching {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                method.isAccessible = true
                val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? java.lang.Process
                if (proc != null) {
                    val out = proc.inputStream.bufferedReader().readText()
                    if (proc.waitFor() == 0 && out.isNotBlank()) {
                        return out
                    }
                }
            }
        }
        return null
    }

    private fun computeDirSizeFast(dir: File, maxDepth: Int, currentDepth: Int = 0): Long {
        if (currentDepth > maxDepth) return 0L
        val children = dir.listFiles() ?: return 0L
        var sum = 0L
        for (c in children) {
            sum += if (c.isDirectory) {
                computeDirSizeFast(c, maxDepth, currentDepth + 1)
            } else {
                c.length()
            }
        }
        return sum
    }

    data class AppStorageBreakdownResult(
        val appAndDataBytes: Long,
        val appCacheBytes: Long,
        val appCount: Int,
        val exactFromUsageStats: Boolean,
        val appCachePackages: List<AppCachePackageStat>,
        val topAppItems: List<FileItem>,
        val coreSystemBytes: Long = 0L
    )

    private fun computeOsFirmwareBytes(rootDir: File, ssmTotalBytes: Long): Long {
        val dataPartitionTotal = runCatching { StatFs(rootDir.absolutePath).totalBytes }.getOrDefault(ssmTotalBytes)
        return (ssmTotalBytes - dataPartitionTotal).coerceAtLeast(0L)
    }

    @Suppress("DEPRECATION")
    fun hasUsageStatsPermission(): Boolean {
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

        // 兜底直探 StorageStatsManager：必须查询非本应用的包名（例如 com.android.settings），
        // 因为查询 context.packageName 自身不需要 PACKAGE_USAGE_STATS 权限，会导致误判已授权！
        return runCatching {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
                ?: return@runCatching false
            val pm = context.packageManager
            val candidatePkg = listOf("com.android.settings", "com.android.systemui", "android").firstOrNull { pkg ->
                runCatching { pm.getApplicationInfo(pkg, 0) }.isSuccess
            } ?: run {
                val pkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
                } else {
                    pm.getInstalledPackages(0)
                }
                pkgs.firstOrNull { it.packageName != context.packageName }?.packageName
            } ?: return@runCatching false
            ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, candidatePkg, Process.myUserHandle())
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private suspend fun queryInstalledAppsStorageBreakdown(): AppStorageBreakdownResult = coroutineScope {
        val pm = context.packageManager
        val pkgs = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getInstalledPackages(0)
            }
        }.getOrDefault(emptyList())

        val exactGranted = hasUsageStatsPermission()
        val storageStatsManager = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
        val primaryUser = Process.myUserHandle()
        val allUserProfiles: List<UserHandle> = runCatching {
            val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
            um?.userProfiles?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: listOf(primaryUser)
        val sem = Semaphore(8)

        data class PkgSizeRow(
            val profileKey: Int,
            val isSecondaryProfile: Boolean,
            val uid: Int,
            val pkgName: String,
            val label: String,
            val isCoreSystemUid: Boolean,
            val appDataBytes: Long,
            val cacheBytes: Long,
            val apkPath: String
        )

        val rows = pkgs.flatMap { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@flatMap emptyList()
            val isCoreSys = appInfo.uid < Process.FIRST_APPLICATION_UID ||
                pkgInfo.packageName == "com.android.providers.media" ||
                pkgInfo.packageName == "com.google.android.providers.media.module" ||
                pkgInfo.packageName == "com.android.providers.media.module"
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrDefault(pkgInfo.packageName)
            val apkPath = appInfo.publicSourceDir ?: appInfo.sourceDir.orEmpty()

            if (exactGranted && storageStatsManager != null) {
                allUserProfiles.map { profile ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val st = runCatching {
                                storageStatsManager.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkgInfo.packageName, profile)
                            }.getOrNull() ?: return@withPermit null
                            val isSecondary = profile != primaryUser
                            val appAndData = st.appBytes + (st.dataBytes - st.cacheBytes).coerceAtLeast(0L)
                            PkgSizeRow(
                                profileKey = profile.hashCode(),
                                isSecondaryProfile = isSecondary,
                                uid = appInfo.uid,
                                pkgName = pkgInfo.packageName,
                                label = if (isSecondary) "$label (分身)" else label,
                                isCoreSystemUid = isCoreSys,
                                appDataBytes = appAndData.coerceAtLeast(0L),
                                cacheBytes = st.cacheBytes.coerceAtLeast(0L),
                                apkPath = apkPath
                            )
                        }
                    }
                }
            } else {
                listOf(
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            var apkBytes = if (apkPath.startsWith("/data/")) File(apkPath).length() else 0L
                            appInfo.splitPublicSourceDirs?.forEach { sp ->
                                if (sp.startsWith("/data/")) apkBytes += File(sp).length()
                            }
                            PkgSizeRow(
                                profileKey = primaryUser.hashCode(),
                                isSecondaryProfile = false,
                                uid = appInfo.uid,
                                pkgName = pkgInfo.packageName,
                                label = label,
                                isCoreSystemUid = isCoreSys,
                                appDataBytes = apkBytes,
                                cacheBytes = 0L,
                                apkPath = apkPath
                            )
                        }
                    }
                )
            }
        }.awaitAll().filterNotNull()

        // 按 (用户空间, UID) 去重累加：同时涵盖主空间与双开分身空间的所有独立应用，核心系统 UID 单独归入系统统计
        val seenProfileUids = HashSet<Pair<Int, Int>>()
        val seenSysUids = HashSet<Pair<Int, Int>>()
        var totalAppData = 0L
        var totalCache = 0L
        var totalCoreSys = 0L
        var userAppCount = 0
        for (r in rows) {
            val uidKey = r.profileKey to r.uid
            if (!r.isCoreSystemUid) {
                if (seenProfileUids.add(uidKey)) {
                    totalAppData += r.appDataBytes
                    totalCache += r.cacheBytes
                    if (r.appDataBytes + r.cacheBytes > 0L) userAppCount++
                }
            } else if (
                r.pkgName != "com.android.providers.media" &&
                r.pkgName != "com.google.android.providers.media.module" &&
                r.pkgName != "com.android.providers.media.module" &&
                seenSysUids.add(uidKey)
            ) {
                totalCoreSys += r.appDataBytes + r.cacheBytes
            }
        }

        val topApps = rows
            .filter { !it.isCoreSystemUid && (it.appDataBytes + it.cacheBytes) > 0L }
            .sortedByDescending { it.appDataBytes + it.cacheBytes }
            .take(80)
            .map { r ->
                FileItem(
                    path = "app://${r.pkgName}",
                    name = "${r.label} (${r.pkgName})",
                    isDirectory = false,
                    sizeBytes = r.appDataBytes + r.cacheBytes,
                    lastModified = System.currentTimeMillis(),
                    extension = "app",
                    category = StorageCategory.APPS
                )
            }

        val cachePkgs = rows
            .filter { !it.isCoreSystemUid && it.cacheBytes > 1024L * 1024L }
            .sortedByDescending { it.cacheBytes }
            .take(30)
            .map { r ->
                AppCachePackageStat(
                    packageName = r.pkgName,
                    appLabel = r.label,
                    cacheBytes = r.cacheBytes,
                    dataPath = "/storage/emulated/0/Android/data/${r.pkgName}/cache"
                )
            }

        AppStorageBreakdownResult(
            appAndDataBytes = totalAppData,
            appCacheBytes = totalCache,
            appCount = userAppCount.coerceAtLeast(topApps.size),
            exactFromUsageStats = exactGranted,
            appCachePackages = cachePkgs,
            topAppItems = topApps,
            coreSystemBytes = totalCoreSys
        )
    }

    private fun buildSystemBreakdownItems(
        usedBytes: Long,
        unindexedSystemBytes: Long,
        osFirmwareBytes: Long,
        appBreakdown: AppStorageBreakdownResult,
        folderRankings: List<FolderSizeEntry>,
        rootDir: File
    ): List<FileItem> {
        if (unindexedSystemBytes <= 0L) return emptyList()
        val now = System.currentTimeMillis()
        val out = mutableListOf<FileItem>()

        val firmwareShown = osFirmwareBytes.coerceAtLeast(0L).coerceAtMost(unindexedSystemBytes)
        if (firmwareShown > 0L) {
            out.add(
                FileItem(
                    path = "sys://os_firmware",
                    name = "Android OS 系统固件与只读镜像 (/system /vendor /product)",
                    isDirectory = false,
                    sizeBytes = firmwareShown,
                    lastModified = now,
                    extension = "sys",
                    category = StorageCategory.SYSTEM
                )
            )
        }

        val coreSysShown = appBreakdown.coreSystemBytes.coerceAtMost((unindexedSystemBytes - firmwareShown).coerceAtLeast(0L))
        if (coreSysShown > 0L) {
            out.add(
                FileItem(
                    path = "sys://core_services",
                    name = "系统核心组件与基础服务数据 (UID < 10000)",
                    isDirectory = false,
                    sizeBytes = coreSysShown,
                    lastModified = now,
                    extension = "sys",
                    category = StorageCategory.SYSTEM
                )
            )
        }

        val remainingSys = (unindexedSystemBytes - firmwareShown - coreSysShown).coerceAtLeast(0L)
        if (remainingSys > 0L) {
            out.add(
                FileItem(
                    path = if (!appBreakdown.exactFromUsageStats) "action://grant_usage_stats" else "sys://unindexed_data",
                    name = if (!appBreakdown.exactFromUsageStats) {
                        "未授权「使用情况权限」或文件系统保留空间（点此授权以更精细拆分）"
                    } else {
                        "系统日志/虚拟内存交换区/底层文件系统保留区"
                    },
                    isDirectory = false,
                    sizeBytes = remainingSys,
                    lastModified = now,
                    extension = "sys",
                    category = StorageCategory.SYSTEM
                )
            )
        }

        // 若已知应用列表有大体积包或 OBB 目录，同步附在下方供用户直观对比/跳转
        val obbDir = File(rootDir, "Android/obb")
        if (obbDir.exists() && obbDir.canRead()) {
            obbDir.listFiles()?.filter { it.isDirectory }?.forEach { pkgDir ->
                val sz = computeDirSizeFast(pkgDir, maxDepth = 2)
                if (sz > 50L * 1024 * 1024L) {
                    out.add(
                        FileItem(
                            path = pkgDir.absolutePath,
                            name = "游戏数据包 Android/obb/${pkgDir.name}",
                            isDirectory = true,
                            sizeBytes = sz,
                            lastModified = now,
                            extension = "obb",
                            category = StorageCategory.SYSTEM
                        )
                    )
                }
            }
        }
        if (appBreakdown.topAppItems.isNotEmpty() && !appBreakdown.exactFromUsageStats) {
            out.addAll(appBreakdown.topAppItems.take(12))
        } else if (folderRankings.isNotEmpty()) {
            folderRankings.take(6).forEach { fr ->
                out.add(
                    FileItem(
                        path = fr.path,
                        name = "存储目录 ${fr.name} (用于对照总已用 ${usedBytes / (1024 * 1024 * 1024)}GB)",
                        isDirectory = true,
                        sizeBytes = fr.sizeBytes,
                        lastModified = now,
                        extension = "dir",
                        category = StorageCategory.SYSTEM
                    )
                )
            }
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    private fun isEligibleVideoFile(
        pathLower: String,
        nameLower: String,
        ext: String,
        sizeBytes: Long
    ): Boolean {
        if (ext !in StorageCategory.VIDEO.extensions || sizeBytes <= 0L) return false
        if (nameLower.startsWith(".trashed-")) return false
        if (pathLower.contains("/.thumbnails") ||
            pathLower.contains("/.gmy_trash/") ||
            pathLower.contains("/.gmy_vault/") ||
            pathLower.contains("/cache/") ||
            pathLower.contains("/adcache") ||
            pathLower.contains("/splash") ||
            pathLower.contains("/android/data/")
        ) {
            return false
        }
        if (sizeBytes < 4096L && !pathLower.contains("/download")) return false
        return true
    }

    private fun classifyFastPath(
        pathLower: String,
        nameLower: String,
        ext: String,
        sizeBytes: Long
    ): StorageCategory {
        if (nameLower.startsWith(".trashed-")) return StorageCategory.APP_CACHE
        if (pathLower.contains("/.thumbnails") ||
            pathLower.contains("/cache/") ||
            pathLower.contains("/adcache") ||
            pathLower.contains("/splash") ||
            pathLower.contains("/android/data/")
        ) {
            return StorageCategory.APP_CACHE
        }
        if (isEligibleVideoFile(pathLower, nameLower, ext, sizeBytes)) return StorageCategory.VIDEO
        return when (ext) {
            in StorageCategory.IMAGE.extensions -> StorageCategory.IMAGE
            in StorageCategory.AUDIO.extensions -> StorageCategory.AUDIO
            in StorageCategory.DOCUMENT.extensions -> StorageCategory.DOCUMENT
            in StorageCategory.APK.extensions -> StorageCategory.APK
            in StorageCategory.ARCHIVE.extensions -> StorageCategory.ARCHIVE
            else -> if (pathLower.contains("micromsg") || pathLower.contains("tencent") || pathLower.contains("/android/media/")) {
                StorageCategory.APP_CACHE
            } else {
                StorageCategory.OTHER
            }
        }
    }

    private fun isEligibleCategoryFile(
        categoryKey: String,
        pathLower: String,
        nameLower: String,
        ext: String,
        sizeBytes: Long,
        deepScan: Boolean = false
    ): Boolean {
        if (sizeBytes <= 0L || nameLower.startsWith(".trashed-")) return false
        if (pathLower.contains("/.thumbnails") ||
            pathLower.contains("/.gmy_trash/") ||
            pathLower.contains("/.gmy_vault/")
        ) {
            return false
        }
        val inDownloadOrUser = pathLower.contains("/download") || pathLower.contains("/dcim/") || pathLower.contains("/pictures/")
        if (!deepScan) {
            if (pathLower.contains("/cache/") || pathLower.contains("/adcache") || pathLower.contains("/splash") || pathLower.contains("/android/data/")) {
                return false
            }
        } else {
            // 深度全盘扫描放开更多目录，仅过滤系统 Android/data 私有区和明显缓存碎片
            if (pathLower.contains("/android/data/") || pathLower.contains("/adcache") || pathLower.contains("/splash")) {
                return false
            }
        }
        return when (categoryKey) {
            "VIDEO" -> ext in StorageCategory.VIDEO.extensions && (sizeBytes >= 4096L || inDownloadOrUser || deepScan)
            "IMAGE" -> ext in StorageCategory.IMAGE.extensions && (sizeBytes >= 2048L || inDownloadOrUser || deepScan)
            "AUDIO" -> ext in StorageCategory.AUDIO.extensions && (sizeBytes >= 2048L || inDownloadOrUser || deepScan)
            "DOCUMENT" -> ext in StorageCategory.DOCUMENT.extensions
            "CODE" -> ext in com.gmy.exploremanager.ui.CodeLanguageManager.getAllScannableExtensions(context)
            "APK" -> ext in StorageCategory.APK.extensions
            "ARCHIVE" -> ext in StorageCategory.ARCHIVE.extensions
            else -> false
        }
    }

    private fun targetCategoryEnum(categoryKey: String): StorageCategory = when (categoryKey) {
        "VIDEO" -> StorageCategory.VIDEO
        "IMAGE" -> StorageCategory.IMAGE
        "AUDIO" -> StorageCategory.AUDIO
        "DOCUMENT" -> StorageCategory.DOCUMENT
        "CODE" -> StorageCategory.DOCUMENT
        "APK" -> StorageCategory.APK
        "ARCHIVE" -> StorageCategory.ARCHIVE
        else -> StorageCategory.OTHER
    }

    private fun extensionsForCategory(categoryKey: String): Set<String> = when (categoryKey) {
        "CODE" -> com.gmy.exploremanager.ui.CodeLanguageManager.getAllScannableExtensions(context)
        else -> targetCategoryEnum(categoryKey).extensions
    }

    private fun mergePreservingAllVideos(items: List<FileItem>, maxNonVideoFiles: Int): List<FileItem> {
        val vidExts = StorageCategory.VIDEO.extensions
        val seen = HashSet<String>(items.size * 2)
        val videos = ArrayList<FileItem>()
        val nonVideos = ArrayList<FileItem>()
        for (item in items) {
            if (!seen.add(item.path)) continue
            if (item.category == StorageCategory.VIDEO || item.extension.lowercase() in vidExts) {
                videos.add(item)
            } else if (nonVideos.size < maxNonVideoFiles) {
                nonVideos.add(item)
            }
        }
        return videos.sortedByDescending { it.lastModified } + nonVideos
    }

    /**
     * 直接查询系统 MediaStore.Video 专用表，绕开 MediaStore.Files 全表混排截断，秒级拿回全部历史视频。
     */
    suspend fun queryAllMediaStoreVideos(): List<FileItem> = withContext(Dispatchers.IO) {
        val result = ArrayList<FileItem>(256)
        val projection = arrayOf(
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Video.Media.SIZE} > 0",
                null,
                "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataCol) ?: continue
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val size = cursor.getLong(sizeCol)
                    val modifiedMs = cursor.getLong(dateCol) * 1000L
                    val ext = name.substringAfterLast('.', "").lowercase()
                    val pathLower = path.lowercase()
                    val nameLower = name.lowercase()
                    if (!isEligibleVideoFile(pathLower, nameLower, ext, size)) continue
                    val f = File(path)
                    if (!f.exists() || !f.isFile) continue
                    val diskSize = f.length()
                    val diskMod = f.lastModified()
                    result.add(
                        FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = if (diskSize > 0L) diskSize else size,
                            lastModified = if (diskMod > 0L) diskMod else modifiedMs,
                            extension = ext,
                            category = StorageCategory.VIDEO
                        )
                    )
                }
            }
        }
        result
    }

    private fun walkDirectoryCollectFiles(
        dir: File,
        onlyVideos: Boolean,
        out: MutableList<FileItem>,
        maxDepth: Int = 12,
        depth: Int = 0
    ) {
        if (depth > maxDepth) return
        val children = dir.listFiles() ?: return
        val vidExts = StorageCategory.VIDEO.extensions
        for (child in children) {
            val nameLower = child.name.lowercase()
            if (child.isDirectory) {
                if (nameLower == ".thumbnails" ||
                    nameLower == ".gmy_trash" ||
                    nameLower == ".gmy_vault" ||
                    nameLower == "proc" ||
                    nameLower == "sys"
                ) {
                    continue
                }
                walkDirectoryCollectFiles(child, onlyVideos, out, maxDepth, depth + 1)
            } else if (child.isFile) {
                val len = child.length()
                if (len <= 0L) continue
                val ext = child.extension.lowercase()
                val pathLower = child.absolutePath.lowercase()
                if (onlyVideos) {
                    if (isEligibleVideoFile(pathLower, nameLower, ext, len)) {
                        out.add(
                            FileItem(
                                path = child.absolutePath,
                                name = child.name,
                                isDirectory = false,
                                sizeBytes = len,
                                lastModified = child.lastModified(),
                                extension = ext,
                                category = StorageCategory.VIDEO
                            )
                        )
                    }
                } else if (ext in vidExts ||
                    ext in StorageCategory.APK.extensions ||
                    ext in StorageCategory.ARCHIVE.extensions ||
                    ext in StorageCategory.DOCUMENT.extensions
                ) {
                    val cat = classifyFastPath(pathLower, nameLower, ext, len)
                    if (cat != StorageCategory.OTHER) {
                        out.add(
                            FileItem(
                                path = child.absolutePath,
                                name = child.name,
                                isDirectory = false,
                                sizeBytes = len,
                                lastModified = child.lastModified(),
                                extension = ext,
                                category = cat
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * 高优先级目录并发直扫：优先扫描 Download / Downloads（包含浏览器下载与 .nomedia 子目录），
     * 其次并发扫常用视频/相册/微信/QQ/网盘目录，毫秒级发现刚下载的新视频，彻底摆脱系统 MediaStore 延迟。
     */
    suspend fun scanPriorityDownloadAndMediaDirs(
        rootDir: File = Environment.getExternalStorageDirectory(),
        downloadOnly: Boolean = false
    ): List<FileItem> = coroutineScope {
        val primaryDirs = listOfNotNull(
            File(rootDir, "Download"),
            File(rootDir, "Downloads")
        ).filter { it.exists() && it.isDirectory }.distinctBy { it.absolutePath }

        val secondaryDirs = if (downloadOnly) {
            emptyList()
        } else {
            listOf(
                File(rootDir, "Movies"),
                File(rootDir, "Video"),
                File(rootDir, "Videos"),
                File(rootDir, "DCIM"),
                File(rootDir, "Pictures"),
                File(rootDir, "Documents"),
                File(rootDir, "WeiXin"),
                File(rootDir, "WeChat"),
                File(rootDir, "Tencent/QQfile_recv"),
                File(rootDir, "Tencent/MicroMsg/WeiXin"),
                File(rootDir, "Quark"),
                File(rootDir, "UCBrowser"),
                File(rootDir, "UCDownloads"),
                File(rootDir, "BaiduNetdisk"),
                File(rootDir, "Telegram"),
                File(rootDir, "Bilibili"),
                File(rootDir, "Android/media/com.tencent.mm"),
                File(rootDir, "Android/media/com.tencent.mobileqq")
            ).filter { it.exists() && it.isDirectory }.distinctBy { it.absolutePath }
        }

        val sem = Semaphore(6)
        val targets = ArrayList<File>()
        val collected = ConcurrentHashMap<String, FileItem>()
        primaryDirs.forEach { d ->
            d.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    val lower = child.name.lowercase()
                    if (lower != ".thumbnails" && lower != ".gmy_trash" && lower != ".gmy_vault") {
                        targets.add(child)
                    }
                } else if (child.isFile) {
                    val len = child.length()
                    val ext = child.extension.lowercase()
                    val cat = classifyFastPath(child.absolutePath.lowercase(), child.name.lowercase(), ext, len)
                    if (len > 0L && cat != StorageCategory.OTHER) {
                        collected[child.absolutePath] = FileItem(
                            path = child.absolutePath,
                            name = child.name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModified = child.lastModified(),
                            extension = ext,
                            category = cat
                        )
                    }
                }
            }
        }
        val allWalkDirs = (targets + secondaryDirs).distinctBy { it.absolutePath }
        allWalkDirs.map { dir ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val localList = ArrayList<FileItem>(64)
                    walkDirectoryCollectFiles(dir, onlyVideos = false, out = localList, maxDepth = 10)
                    localList.forEach { collected[it.path] = it }
                }
            }
        }.awaitAll()
        collected.values.sortedByDescending { it.lastModified }
    }

    private fun walkDirectoryCollectCategoryFiles(
        dir: File,
        categoryKey: String,
        deepScan: Boolean,
        out: MutableList<FileItem>,
        maxDepth: Int,
        depth: Int = 0
    ) {
        if (depth > maxDepth) return
        val children = dir.listFiles() ?: return
        val catEnum = targetCategoryEnum(categoryKey)
        for (child in children) {
            val nameLower = child.name.lowercase()
            if (child.isDirectory) {
                if (nameLower == ".thumbnails" ||
                    nameLower == ".gmy_trash" ||
                    nameLower == ".gmy_vault" ||
                    nameLower == "proc" ||
                    nameLower == "sys"
                ) {
                    continue
                }
                walkDirectoryCollectCategoryFiles(child, categoryKey, deepScan, out, maxDepth, depth + 1)
            } else if (child.isFile) {
                val len = child.length()
                if (len <= 0L) continue
                val ext = child.extension.lowercase()
                val pathLower = child.absolutePath.lowercase()
                if (isEligibleCategoryFile(categoryKey, pathLower, nameLower, ext, len, deepScan)) {
                    out.add(
                        FileItem(
                            path = child.absolutePath,
                            name = child.name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModified = child.lastModified(),
                            extension = ext,
                            category = catEnum
                        )
                    )
                }
            }
        }
    }

    suspend fun queryMediaStoreCategoryItems(categoryKey: String): List<FileItem> = withContext(Dispatchers.IO) {
        val catEnum = targetCategoryEnum(categoryKey)
        if (catEnum == StorageCategory.OTHER) return@withContext emptyList()
        val uri = when (categoryKey) {
            "IMAGE" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            "VIDEO" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            "AUDIO" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Files.getContentUri("external")
        }
        val selection = when (categoryKey) {
            "APK" -> "${MediaStore.Files.FileColumns.SIZE} > 0 AND (${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.apk' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.apks' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.xapk')"
            "ARCHIVE" -> "${MediaStore.Files.FileColumns.SIZE} > 0 AND (${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.zip' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.rar' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.7z' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.tar' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.gz' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.bz2' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.xz' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.iso' OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.jar')"
            else -> "${MediaStore.MediaColumns.SIZE} > 0"
        }
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        val result = ArrayList<FileItem>(512)
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataCol) ?: continue
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val size = cursor.getLong(sizeCol)
                    val modifiedMs = cursor.getLong(dateCol) * 1000L
                    val ext = name.substringAfterLast('.', "").lowercase()
                    val pathLower = path.lowercase()
                    val nameLower = name.lowercase()
                    if (!isEligibleCategoryFile(categoryKey, pathLower, nameLower, ext, size, deepScan = false)) continue
                    val f = File(path)
                    if (!f.exists() || !f.isFile) continue
                    val diskSize = f.length()
                    val diskMod = f.lastModified()
                    result.add(
                        FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = if (diskSize > 0L) diskSize else size,
                            lastModified = if (diskMod > 0L) diskMod else modifiedMs,
                            extension = ext,
                            category = catEnum
                        )
                    )
                }
            }
        }
        result
    }

    private fun priorityDirRelativePathsFor(categoryKey: String): List<String> = when (categoryKey) {
        "IMAGE" -> listOf(
            "DCIM", "Pictures", "WeiXin", "WeChat", "Tencent/QQ_Images",
            "Tencent/MicroMsg/WeiXin", "Quark", "UCBrowser", "BaiduNetdisk", "Telegram",
            "Android/media/com.tencent.mm", "Android/media/com.tencent.mobileqq"
        )
        "VIDEO" -> listOf(
            "Movies", "Video", "Videos", "DCIM", "Pictures", "WeiXin", "WeChat",
            "Tencent/QQfile_recv", "Tencent/MicroMsg/WeiXin", "Quark", "UCBrowser",
            "UCDownloads", "BaiduNetdisk", "Telegram", "Bilibili",
            "Android/media/com.tencent.mm", "Android/media/com.tencent.mobileqq"
        )
        "AUDIO" -> listOf(
            "Music", "Recordings", "Ringtones", "Sounds", "Notifications", "Alarms",
            "Podcasts", "Audiobooks", "Documents", "WeiXin", "Tencent/QQfile_recv",
            "Quark", "BaiduNetdisk", "Telegram", "Android/media/com.tencent.mm"
        )
        else -> listOf(
            "Documents", "Document", "Movies", "Music", "WeiXin", "WeChat",
            "Tencent/QQfile_recv", "Tencent/MicroMsg/Download", "Quark", "UCBrowser",
            "UCDownloads", "BaiduNetdisk", "Telegram", "Bilibili",
            "Android/media/com.tencent.mm", "Android/media/com.tencent.mobileqq"
        )
    }

    /**
     * 通用六大分类静默多阶段搜索引擎（图片 / 视频 / 安装包 / 压缩包 / 音频 / 文档）：
     * - 默认轻量扫描（deepScan = false）：0ms 本地缓存 -> 优先并发扫 Download -> 常用热点目录 + MediaStore，极速静默完成；
     * - 用力下拉全盘深扫（deepScan = true）：并发递归全盘所有目录（含隐藏与深层子目录），同步剔除已删文件并刷新一切同路径替换文件。
     */
    suspend fun streamCategoryFilesPriorityFirst(
        categoryKey: String,
        rootDir: File = Environment.getExternalStorageDirectory(),
        deepScan: Boolean = false,
        onBatch: suspend (items: List<FileItem>, finished: Boolean) -> Unit
    ) = withContext(Dispatchers.IO) {
        val catEnum = targetCategoryEnum(categoryKey)
        if (catEnum == StorageCategory.OTHER) {
            onBatch(emptyList(), true)
            return@withContext
        }
        val targetExts = extensionsForCategory(categoryKey)
        val merged = ConcurrentHashMap<String, FileItem>(512)

        fun mergeItems(list: List<FileItem>) {
            for (item in list) {
                val extLower = item.extension.lowercase()
                if (categoryKey == "CODE") {
                    if (extLower !in targetExts) continue
                } else if (item.category != catEnum && extLower !in targetExts) {
                    continue
                }
                val prev = merged[item.path]
                // 使用 != 比较：无论是新建、变大/变小、甚至旧时间戳文件覆盖替换都能即时更新！
                if (prev == null || item.sizeBytes != prev.sizeBytes || item.lastModified != prev.lastModified) {
                    merged[item.path] = item.copy(category = catEnum)
                }
            }
        }

        fun sortedSnapshot(): List<FileItem> = merged.values.sortedByDescending { it.lastModified }

        // 阶段 0：0ms 读取该分类缓存，同时核验磁盘真实状态（删除清理 + 替换更新）
        val cached = loadCachedCategoryFiles(categoryKey).mapNotNull { item ->
            val f = File(item.path)
            if (!f.exists() || !f.isFile) null
            else {
                val diskLen = f.length()
                val diskMod = f.lastModified()
                if (diskLen > 0L && (diskLen != item.sizeBytes || diskMod != item.lastModified)) {
                    item.copy(sizeBytes = diskLen, lastModified = diskMod, category = catEnum)
                } else {
                    item.copy(category = catEnum)
                }
            }
        }
        if (cached.isNotEmpty()) {
            mergeItems(cached)
            onBatch(sortedSnapshot(), false)
        }

        val sem = Semaphore(6)

        // 阶段 1A：最高优先级并发直扫 Download / Downloads（不受 MediaStore 延迟和 .nomedia 影响）
        val downloadRoots = listOf(File(rootDir, "Download"), File(rootDir, "Downloads"))
            .filter { it.exists() && it.isDirectory }
            .distinctBy { it.absolutePath }
        if (downloadRoots.isNotEmpty()) {
            val dlTargets = ArrayList<File>()
            val dlDirect = ArrayList<FileItem>()
            downloadRoots.forEach { dlRoot ->
                dlRoot.listFiles()?.forEach { child ->
                    val lower = child.name.lowercase()
                    if (child.isDirectory) {
                        if (lower != ".thumbnails" && lower != ".gmy_trash" && lower != ".gmy_vault") {
                            dlTargets.add(child)
                        }
                    } else if (child.isFile) {
                        val len = child.length()
                        val ext = child.extension.lowercase()
                        if (isEligibleCategoryFile(categoryKey, child.absolutePath.lowercase(), lower, ext, len, deepScan)) {
                            dlDirect.add(
                                FileItem(
                                    path = child.absolutePath,
                                    name = child.name,
                                    isDirectory = false,
                                    sizeBytes = len,
                                    lastModified = child.lastModified(),
                                    extension = ext,
                                    category = catEnum
                                )
                            )
                        }
                    }
                }
            }
            if (dlDirect.isNotEmpty()) mergeItems(dlDirect)
            coroutineScope {
                dlTargets.map { sub ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val local = ArrayList<FileItem>(64)
                            walkDirectoryCollectCategoryFiles(sub, categoryKey, deepScan, local, maxDepth = if (deepScan) 16 else 10)
                            if (local.isNotEmpty()) mergeItems(local)
                        }
                    }
                }.awaitAll()
            }
            onBatch(sortedSnapshot(), false)
        }

        // 阶段 1B：并发扫描该分类常用高频目录 + 系统 MediaStore 直查
        val priorityDirs = priorityDirRelativePathsFor(categoryKey)
            .map { File(rootDir, it) }
            .filter { it.exists() && it.isDirectory }
            .distinctBy { it.absolutePath }

        coroutineScope {
            val priorityJob = async(Dispatchers.IO) {
                priorityDirs.map { dir ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val local = ArrayList<FileItem>(64)
                            walkDirectoryCollectCategoryFiles(dir, categoryKey, deepScan, local, maxDepth = if (deepScan) 16 else 9)
                            if (local.isNotEmpty()) mergeItems(local)
                        }
                    }
                }.awaitAll()
            }
            val mediaStoreJob = async(Dispatchers.IO) {
                queryMediaStoreCategoryItems(categoryKey)
            }
            priorityJob.await()
            val msHits = mediaStoreJob.await()
            mergeItems(msHits)
        }

        val shouldRunFullScan = deepScan || categoryKey == "CODE"
        if (!shouldRunFullScan) {
            val lightFinal = sortedSnapshot()
            saveCachedCategoryFiles(categoryKey, lightFinal)
            if (categoryKey == "VIDEO") saveCachedDiscoveredVideos(lightFinal)
            onBatch(lightFinal, true)
            return@withContext
        }

        // 普通热点阶段先静默落盘上屏，再进入阶段 2 全盘深度递归
        onBatch(sortedSnapshot(), false)

        // 阶段 2（deepScan == true）：全盘其余所有目录极细致并发递归深扫，剔除已不存在路径并刷新全部老文件/替换文件
        val coveredPaths = (downloadRoots + priorityDirs).map { it.absolutePath.lowercase() }.toSet()
        val remainingTopDirs = ArrayList<File>()
        val rootDirect = ArrayList<FileItem>()
        rootDir.listFiles().orEmpty().forEach { child ->
            val lower = child.name.lowercase()
            if (child.isFile) {
                val len = child.length()
                val ext = child.extension.lowercase()
                if (isEligibleCategoryFile(categoryKey, child.absolutePath.lowercase(), lower, ext, len, deepScan = true)) {
                    rootDirect.add(
                        FileItem(
                            path = child.absolutePath,
                            name = child.name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModified = child.lastModified(),
                            extension = ext,
                            category = catEnum
                        )
                    )
                }
            } else if (child.isDirectory) {
                if (lower == "android") {
                    val mediaRoot = File(child, "media")
                    if (mediaRoot.exists() && mediaRoot.isDirectory) {
                        mediaRoot.listFiles()?.forEach { pkgDir ->
                            if (pkgDir.isDirectory && pkgDir.absolutePath.lowercase() !in coveredPaths) {
                                remainingTopDirs.add(pkgDir)
                            }
                        }
                    }
                } else if (lower !in setOf("proc", "sys", ".gmy_trash", ".gmy_vault", ".thumbnails") &&
                    child.absolutePath.lowercase() !in coveredPaths
                ) {
                    remainingTopDirs.add(child)
                }
            }
        }
        if (rootDirect.isNotEmpty()) mergeItems(rootDirect)

        if (remainingTopDirs.isNotEmpty()) {
            coroutineScope {
                remainingTopDirs.map { dir ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val local = ArrayList<FileItem>(32)
                            walkDirectoryCollectCategoryFiles(dir, categoryKey, deepScan = true, out = local, maxDepth = 16)
                            if (local.isNotEmpty()) mergeItems(local)
                        }
                    }
                }.awaitAll()
            }
        }

        val deepFinal = sortedSnapshot().filter { File(it.path).exists() }
        saveCachedCategoryFiles(categoryKey, deepFinal)
        if (categoryKey == "VIDEO") saveCachedDiscoveredVideos(deepFinal)
        onBatch(deepFinal, true)
    }

    private fun saveCachedCategoryFiles(categoryKey: String, items: List<FileItem>) {
        runCatching {
            val cacheFile = File(context.cacheDir, "gmy_cat_cache_v3_${categoryKey.lowercase()}.txt")
            val sb = StringBuilder(items.size * 96)
            items.forEach { item ->
                sb.append(item.path.replace("|", ""))
                    .append('|').append(item.name.replace("|", ""))
                    .append('|').append(item.sizeBytes)
                    .append('|').append(item.lastModified)
                    .append('|').append(item.extension)
                    .append('\n')
            }
            cacheFile.writeText(sb.toString(), Charsets.UTF_8)
        }
    }

    fun loadCachedCategoryFiles(categoryKey: String): List<FileItem> {
        val catEnum = targetCategoryEnum(categoryKey)
        if (catEnum == StorageCategory.OTHER) return emptyList()
        return runCatching {
            val cacheFile = File(context.cacheDir, "gmy_cat_cache_v3_${categoryKey.lowercase()}.txt")
            if (!cacheFile.exists()) return emptyList()
            val out = ArrayList<FileItem>(256)
            cacheFile.useLines { lines ->
                lines.forEach { line ->
                    val parts = line.split('|')
                    if (parts.size >= 5) {
                        out.add(
                            FileItem(
                                path = parts[0],
                                name = parts[1],
                                isDirectory = false,
                                sizeBytes = parts[2].toLongOrNull() ?: 0L,
                                lastModified = parts[3].toLongOrNull() ?: 0L,
                                extension = parts[4],
                                category = catEnum
                            )
                        )
                    }
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    /**
     * 兼容保留视频专属入口（复用通用多阶段引擎）。
     */
    suspend fun streamAllVideosPriorityFirst(
        rootDir: File = Environment.getExternalStorageDirectory(),
        deepScan: Boolean = true,
        onBatch: suspend (videos: List<FileItem>, phaseLabel: String, finished: Boolean) -> Unit
    ) {
        streamCategoryFilesPriorityFirst("VIDEO", rootDir, deepScan) { items, finished ->
            onBatch(items, "", finished)
        }
    }

    private fun saveCachedDiscoveredVideos(videos: List<FileItem>) {
        runCatching {
            val cacheFile = File(context.cacheDir, "gmy_video_scan_cache_v2.txt")
            val sb = StringBuilder(videos.size * 96)
            videos.forEach { item ->
                sb.append(item.path.replace("|", ""))
                    .append('|').append(item.name.replace("|", ""))
                    .append('|').append(item.sizeBytes)
                    .append('|').append(item.lastModified)
                    .append('|').append(item.extension)
                    .append('\n')
            }
            cacheFile.writeText(sb.toString(), Charsets.UTF_8)
        }
    }

    fun loadCachedDiscoveredVideos(): List<FileItem> {
        return runCatching {
            val cacheFile = File(context.cacheDir, "gmy_video_scan_cache_v2.txt")
            if (!cacheFile.exists()) return emptyList()
            val out = ArrayList<FileItem>(256)
            cacheFile.useLines { lines ->
                lines.forEach { line ->
                    val parts = line.split('|')
                    if (parts.size >= 5) {
                        out.add(
                            FileItem(
                                path = parts[0],
                                name = parts[1],
                                isDirectory = false,
                                sizeBytes = parts[2].toLongOrNull() ?: 0L,
                                lastModified = parts[3].toLongOrNull() ?: 0L,
                                extension = parts[4],
                                category = StorageCategory.VIDEO
                            )
                        )
                    }
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun queryVolumeBytes(rootDir: File): Pair<Long, Long> {
        return try {
            val storageStatsManager = context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            val total = storageStatsManager.getTotalBytes(StorageManager.UUID_DEFAULT)
            val free = storageStatsManager.getFreeBytes(StorageManager.UUID_DEFAULT)
            Pair(total, free)
        } catch (e: Exception) {
            Pair(rootDir.totalSpace, rootDir.usableSpace)
        }
    }

    private class EnumMapCounter {
        private val map = LongArray(StorageCategory.entries.size)
        fun add(cat: StorageCategory, bytes: Long) { map[cat.ordinal] += bytes }
        fun get(cat: StorageCategory): Long = map[cat.ordinal]
        fun total(): Long = map.sum()
    }

    private class EnumMapCount {
        private val map = IntArray(StorageCategory.entries.size)
        fun increment(cat: StorageCategory) { map[cat.ordinal]++ }
        fun addCount(cat: StorageCategory, delta: Int) { map[cat.ordinal] += delta }
        fun get(cat: StorageCategory): Int = map[cat.ordinal]
    }
}

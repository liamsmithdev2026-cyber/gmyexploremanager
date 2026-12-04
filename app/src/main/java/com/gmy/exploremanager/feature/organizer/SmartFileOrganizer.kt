package com.gmy.exploremanager.feature.organizer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.gmy.exploremanager.core.model.DuplicateFileGroup
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.OrganizeMoveAction
import com.gmy.exploremanager.core.model.OrganizePreviewPlan
import com.gmy.exploremanager.core.model.RedundantApkItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.formatReadableBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * 阶段五（步骤 19 ~ 22 / Prompt 19 ~ 22）完整实现：智能文件整理引擎与系统存储维护器 (SmartFileOrganizer)
 *
 * 核心能力：
 * 1. 步骤 19：Download 与杂乱目录一键分类归档（01_视频媒体 ~ 06_压缩归档）+ 逆向撤销栈持久化至 `organize_undo_log.json`，支持 100% 恢复原位。
 * 2. 步骤 20：两级分组 SHA-256 重复文件极速去重器（先按精确字节大小分组 -> 首尾 16KB 采样哈希 -> 全量 SHA-256 校验）。
 * 3. 步骤 21：带系统关键目录白名单保护（保留 DCIM、Download、Pictures、Music、Documents 等）的全盘空文件夹递归剪枝 + 已安装冗余 APK 自动识别与清理 (`cleanInstalledApks`)。
 * 4. 步骤 22：OriginOS / MIUI 闪存 `sm fstrim` 性能优化（支持 KernelSU/Root `su -c sm fstrim` 与 Shizuku `ShizukuRemoteProcess` 双通道自动回退，返回耗时与前后可用空间变化）。
 */
class SmartFileOrganizer(
    private val appContext: Context? = null,
    private val gson: Gson = Gson()
) {

    companion object {
        private const val UNDO_LOG_FILE_NAME = "organize_undo_log.json"

        // 步骤 21 (Prompt 21)：系统关键顶层目录白名单（即使为空也绝不误删）
        val PROTECTED_SYSTEM_DIR_NAMES = setOf(
            "DCIM",
            "Download",
            "Pictures",
            "Music",
            "Movies",
            "Documents",
            "Ringtones",
            "Podcasts",
            "Alarms",
            "Notifications",
            "Android",
            "Audiobooks",
            ".gmy_trash",
            ".gmy_vault"
        )
    }

    /**
     * 步骤 19 (Prompt 19)：第一阶段 —— 生成目录整理预览方案（不直接移动文件，供用户在 OrganizePreviewDialog 中确认）
     */
    suspend fun buildDirectoryOrganizePlan(targetDir: File): OrganizePreviewPlan = withContext(Dispatchers.IO) {
        val actions = mutableListOf<OrganizeMoveAction>()
        var totalBytes = 0L

        val files = targetDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        for (file in files) {
            val ext = file.extension.lowercase()
            val category = StorageCategory.classify(file)
            val folderName = when {
                category == StorageCategory.VIDEO -> "01_视频媒体"
                category == StorageCategory.IMAGE -> "02_图片相册"
                category == StorageCategory.DOCUMENT -> "03_文档资料"
                category == StorageCategory.AUDIO -> "04_音频音乐"
                ext in setOf("apk", "apks", "xapk") -> "05_安装包APK"
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "jar") -> "06_压缩归档"
                else -> "07_其他文件"
            }
            val destFolder = File(targetDir, folderName)
            val destFile = File(destFolder, file.name)
            if (file.absolutePath != destFile.absolutePath) {
                actions.add(
                    OrganizeMoveAction(
                        sourcePath = file.absolutePath,
                        targetPath = destFile.absolutePath,
                        fileSize = file.length(),
                        reasonCategory = folderName
                    )
                )
                totalBytes += file.length()
            }
        }

        OrganizePreviewPlan(
            targetRootDir = targetDir.absolutePath,
            actions = actions,
            totalBytesAffected = totalBytes
        )
    }

    /**
     * 步骤 19 (Prompt 19)：第二阶段 —— 执行整理方案并将逆向恢复路径持久化写入 `organize_undo_log.json`
     */
    suspend fun executeOrganizePlan(plan: OrganizePreviewPlan, context: Context? = appContext): List<OrganizeMoveAction> =
        withContext(Dispatchers.IO) {
            val undoStack = mutableListOf<OrganizeMoveAction>()
            for (action in plan.actions) {
                val src = File(action.sourcePath)
                val dst = File(action.targetPath)
                dst.parentFile?.mkdirs()
                if (src.exists() && src.renameTo(dst)) {
                    undoStack.add(
                        OrganizeMoveAction(
                            sourcePath = dst.absolutePath,
                            targetPath = src.absolutePath,
                            fileSize = action.fileSize,
                            reasonCategory = action.reasonCategory
                        )
                    )
                }
            }
            if (undoStack.isNotEmpty()) {
                saveUndoLogToDisk(undoStack, context)
            }
            undoStack
        }

    /**
     * 步骤 19 (Prompt 19)：读取 `organize_undo_log.json` 并一键将上次整理的文件 100% 恢复原位
     */
    suspend fun undoLastOrganize(context: Context? = appContext): Int = withContext(Dispatchers.IO) {
        val logActions = loadUndoLogFromDisk(context)
        if (logActions.isEmpty()) return@withContext 0
        var restoredCount = 0
        for (inverse in logActions) {
            val currentFile = File(inverse.sourcePath)
            val originalFile = File(inverse.targetPath)
            originalFile.parentFile?.mkdirs()
            if (currentFile.exists() && currentFile.renameTo(originalFile)) {
                restoredCount++
                // 如果归档子目录已变空，顺带清理归档子目录
                currentFile.parentFile?.let { parent ->
                    if (parent.list()?.isEmpty() == true) parent.delete()
                }
            }
        }
        clearUndoLogOnDisk(context)
        restoredCount
    }

    fun hasUndoLogAvailable(context: Context? = appContext): Boolean {
        return loadUndoLogFromDisk(context).isNotEmpty()
    }

    private fun resolveUndoLogFile(context: Context?): File {
        val dir = context?.filesDir ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(dir, UNDO_LOG_FILE_NAME)
    }

    private fun saveUndoLogToDisk(actions: List<OrganizeMoveAction>, context: Context?) {
        runCatching {
            val file = resolveUndoLogFile(context)
            file.writeText(gson.toJson(actions), Charsets.UTF_8)
        }
    }

    fun loadUndoLogFromDisk(context: Context? = appContext): List<OrganizeMoveAction> {
        return runCatching {
            val file = resolveUndoLogFile(context)
            if (!file.exists()) return emptyList()
            val type = object : TypeToken<List<OrganizeMoveAction>>() {}.type
            gson.fromJson<List<OrganizeMoveAction>>(file.readText(Charsets.UTF_8), type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun clearUndoLogOnDisk(context: Context?) {
        runCatching {
            val file = resolveUndoLogFile(context)
            if (file.exists()) file.delete()
        }
    }

    /**
     * 步骤 20 (Prompt 20)：两级分组 SHA-256 重复文件极速去重器
     * 1. 第一级：按精确字节大小 `file.length()` 分组，直接过滤掉 95%+ 大小唯一的文件；
     * 2. 第二级：对大小相同的文件先计算首尾 16KB 采样指纹 (`sha256HeadTail16KB`)；
     * 3. 第三级：对采样指纹一致的文件计算全量 SHA-256，确保 100% 零误判。
     */
    suspend fun findDuplicateFileGroups(
        rootDir: File = Environment.getExternalStorageDirectory(),
        minSizeBytes: Long = 64 * 1024L,
        allowedCategories: Set<StorageCategory>? = null,
        onProgress: (phase: String, examined: Int, candidates: Int) -> Unit = { _, _, _ -> }
    ): List<DuplicateFileGroup> = withContext(Dispatchers.IO) {
        val sizeBuckets = HashMap<Long, MutableList<File>>()
        var examinedCount = 0

        fun collectFiles(dir: File, depth: Int = 0) {
            if (depth > 9) return
            val children = dir.listFiles() ?: return
            for (c in children) {
                if (c.name.startsWith(".")) continue
                if (c.isDirectory) {
                    if (c.name != "proc" && c.name != "sys") {
                        if (c.name == "Android") {
                            val mediaSub = File(c, "media")
                            if (mediaSub.exists()) collectFiles(mediaSub, depth + 1)
                        } else {
                            collectFiles(c, depth + 1)
                        }
                    }
                } else {
                    val len = c.length()
                    if (len >= minSizeBytes) {
                        val cat = StorageCategory.classify(c)
                        if (allowedCategories == null || cat in allowedCategories) {
                            sizeBuckets.getOrPut(len) { mutableListOf() }.add(c)
                        }
                    }
                    examinedCount++
                    if (examinedCount % 300 == 0) {
                        onProgress("正在按大小分桶过滤 ($examinedCount 个文件)...", examinedCount, sizeBuckets.size)
                    }
                }
            }
        }

        collectFiles(rootDir)
        val sameSizeBuckets = sizeBuckets.entries.filter { it.value.size >= 2 }
        val totalSameSizeFiles = sameSizeBuckets.sumOf { it.value.size }
        onProgress("正在计算首尾采样指纹与 SHA-256...", examinedCount, totalSameSizeFiles)

        val resultGroups = mutableListOf<DuplicateFileGroup>()
        var hashedCount = 0
        for ((sizeBytes, sameSizeFiles) in sameSizeBuckets) {
            // 第二级：首尾 16KB 极速采样哈希
            val sampleBuckets = sameSizeFiles.groupBy { file ->
                runCatching { sha256HeadTail16KB(file, sizeBytes) }.getOrDefault("")
            }.filter { it.key.isNotEmpty() && it.value.size > 1 }

            // 第三级：全量 SHA-256 精确哈希
            for ((_, sampleMatchedFiles) in sampleBuckets) {
                val fullHashBuckets = sampleMatchedFiles.groupBy { file ->
                    hashedCount++
                    if (hashedCount % 25 == 0) {
                        onProgress("正在校验 SHA-256 指纹 ($hashedCount/$totalSameSizeFiles)...", examinedCount, totalSameSizeFiles)
                    }
                    runCatching { sha256FullFile(file) }.getOrDefault("")
                }.filter { it.key.isNotEmpty() && it.value.size > 1 }

                for ((fullSha256, identicalFiles) in fullHashBuckets) {
                    // 按修改时间从早到晚排序（最早的作为原文件保留，其余作为副本）
                    val sortedItems = identicalFiles
                        .sortedBy { it.lastModified() }
                        .map { f ->
                            FileItem(
                                path = f.absolutePath,
                                name = f.name,
                                isDirectory = false,
                                sizeBytes = f.length(),
                                lastModified = f.lastModified(),
                                extension = f.extension.lowercase(),
                                category = StorageCategory.classify(f)
                            )
                        }
                    resultGroups.add(
                        DuplicateFileGroup(
                            sha256 = fullSha256,
                            singleFileSizeBytes = sizeBytes,
                            files = sortedItems
                        )
                    )
                }
            }
        }

        resultGroups.sortedByDescending { it.reclaimableBytes }
    }

    /**
     * 兼容旧版返回 Map<String, List<File>> 的签名
     */
    suspend fun findDuplicateFiles(rootDir: File, minSizeBytes: Long = 1024 * 100L): Map<String, List<File>> =
        findDuplicateFileGroups(rootDir, minSizeBytes).associate { group ->
            group.sha256 to group.files.map { File(it.path) }
        }

    /**
     * 步骤 21 (Prompt 21)：带系统关键目录白名单保护的全盘空文件夹递归剪枝
     */
    suspend fun cleanEmptyDirectories(rootDir: File = Environment.getExternalStorageDirectory()): Int =
        withContext(Dispatchers.IO) {
            var deletedCount = 0
            fun cleanRecursive(dir: File, isTopLevelChild: Boolean): Boolean {
                if (dir.name == "Android" || dir.name == "proc" || dir.name == "sys") return false
                val children = dir.listFiles() ?: return false
                for (child in children) {
                    if (child.isDirectory) {
                        if (cleanRecursive(child, isTopLevelChild = dir == rootDir)) {
                            deletedCount++
                        }
                    }
                }
                val remaining = dir.listFiles()
                if (remaining != null && remaining.isEmpty() && dir != rootDir) {
                    // 若是顶层系统白名单目录（如 DCIM、Download、Pictures、Music、Documents），严禁删除
                    if (isTopLevelChild && dir.name in PROTECTED_SYSTEM_DIR_NAMES) {
                        return false
                    }
                    return dir.delete()
                }
                return false
            }
            cleanRecursive(rootDir, isTopLevelChild = false)
            deletedCount
        }

    /**
     * 步骤 21 (Prompt 21)：自动扫描并清理全盘已被系统安装且版本不高于当前已安装版本的冗余 .apk 安装包
     */
    @Suppress("DEPRECATION")
    suspend fun scanRedundantInstalledApks(
        context: Context,
        rootDir: File = Environment.getExternalStorageDirectory()
    ): List<RedundantApkItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val redundantList = mutableListOf<RedundantApkItem>()

        fun walkForApks(dir: File, depth: Int = 0) {
            if (depth > 6) return
            val children = dir.listFiles() ?: return
            for (c in children) {
                if (c.isDirectory) {
                    if (c.name != "Android" && c.name != "proc" && c.name != "sys") {
                        walkForApks(c, depth + 1)
                    }
                } else if (c.extension.equals("apk", ignoreCase = true)) {
                    runCatching {
                        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageArchiveInfo(c.absolutePath, PackageManager.PackageInfoFlags.of(0L))
                        } else {
                            pm.getPackageArchiveInfo(c.absolutePath, 0)
                        } ?: return@runCatching

                        val appInfo = archiveInfo.applicationInfo ?: return@runCatching
                        appInfo.sourceDir = c.absolutePath
                        appInfo.publicSourceDir = c.absolutePath
                        val appLabel = pm.getApplicationLabel(appInfo)?.toString() ?: c.nameWithoutExtension
                        val pkgName = archiveInfo.packageName
                        val apkVerCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            archiveInfo.longVersionCode
                        } else {
                            archiveInfo.versionCode.toLong()
                        }

                        val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
                        } else {
                            pm.getPackageInfo(pkgName, 0)
                        }
                        val installedVerCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            installedInfo.longVersionCode
                        } else {
                            installedInfo.versionCode.toLong()
                        }

                        // 若该 APK 的版本号 <= 本机已安装版本号，则属于已安装冗余安装包
                        if (apkVerCode <= installedVerCode) {
                            redundantList.add(
                                RedundantApkItem(
                                    file = FileItem(
                                        path = c.absolutePath,
                                        name = c.name,
                                        isDirectory = false,
                                        sizeBytes = c.length(),
                                        lastModified = c.lastModified(),
                                        extension = "apk",
                                        category = StorageCategory.APK
                                    ),
                                    appName = appLabel,
                                    packageName = pkgName,
                                    apkVersionName = archiveInfo.versionName ?: "1.0",
                                    apkVersionCode = apkVerCode,
                                    installedVersionCode = installedVerCode
                                )
                            )
                        }
                    }
                }
            }
        }

        walkForApks(rootDir)
        redundantList.sortedByDescending { it.file.sizeBytes }
    }

    suspend fun cleanInstalledApks(context: Context): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val redundant = scanRedundantInstalledApks(context)
        var deletedCount = 0
        var freedBytes = 0L
        for (item in redundant) {
            val f = File(item.file.path)
            val len = f.length()
            if (f.exists() && f.delete()) {
                deletedCount++
                freedBytes += len
            }
        }
        Pair(deletedCount, freedBytes)
    }

    /**
     * 步骤 22 (Prompt 22)：增强 Root (`su -c sm fstrim`) 与 Shizuku (`ShizukuRemoteProcess`) 双通道闪存 fstrim 执行与空间/耗时反馈
     */
    suspend fun runRootFstrim(
        rootDir: File = Environment.getExternalStorageDirectory()
    ): Result<String> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val freeBefore = rootDir.usableSpace

        // 通道 A：优先尝试 KernelSU / Magisk Root (`su -c sm fstrim`)
        val rootResult = runCatching {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "sm fstrim"))
            val output = process.inputStream.bufferedReader().readText().trim()
            val exitCode = process.waitFor()
            if (exitCode == 0) {
                val costMs = System.currentTimeMillis() - startMs
                val deltaBytes = (rootDir.usableSpace - freeBefore).coerceAtLeast(0L)
                "Root 通道 (su -c sm fstrim) 执行成功 · 耗时 ${costMs}ms · 回收闪存块 ${formatReadableBytes(deltaBytes)}" +
                    if (output.isNotEmpty()) " ($output)" else ""
            } else {
                throw IllegalStateException("su exitCode=$exitCode")
            }
        }
        if (rootResult.isSuccess) return@withContext rootResult

        // 通道 B：若未开启 Root 但 Shizuku 处于激活并授权状态，自动回退通过 ShizukuRemoteProcess 执行 `sm fstrim`
        return@withContext runCatching {
            val shizukuReady = Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            if (!shizukuReady) {
                throw IllegalStateException("未检测到 Root 权限且 Shizuku 未授权，请先在 KernelSU 或 Shizuku 中授权 GMY文件管理")
            }
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val proc = method.invoke(null, arrayOf("sh", "-c", "sm fstrim"), null, null) as? Process
                ?: throw IllegalStateException("无法创建 ShizukuRemoteProcess")
            val output = proc.inputStream.bufferedReader().readText().trim()
            val exitCode = proc.waitFor()
            if (exitCode == 0) {
                val costMs = System.currentTimeMillis() - startMs
                val deltaBytes = (rootDir.usableSpace - freeBefore).coerceAtLeast(0L)
                "Shizuku 通道 (sm fstrim) 执行成功 · 耗时 ${costMs}ms · 回收闪存块 ${formatReadableBytes(deltaBytes)}" +
                    if (output.isNotEmpty()) " ($output)" else ""
            } else {
                throw IllegalStateException("Shizuku sm fstrim 退出码: $exitCode")
            }
        }
    }

    /**
     * 首尾 16KB 极速采样哈希（用于重复文件第二级过滤）
     */
    private fun sha256HeadTail16KB(file: File, fileSize: Long): String {
        val sampleSize = 16 * 1024
        if (fileSize <= sampleSize * 2L) {
            return sha256FullFile(file)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(sampleSize)
        RandomAccessFile(file, "r").use { raf ->
            val headRead = raf.read(buffer)
            if (headRead > 0) digest.update(buffer, 0, headRead)
            raf.seek(fileSize - sampleSize)
            val tailRead = raf.read(buffer)
            if (tailRead > 0) digest.update(buffer, 0, tailRead)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256FullFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            var read = input.read(buffer)
            while (read > 0) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

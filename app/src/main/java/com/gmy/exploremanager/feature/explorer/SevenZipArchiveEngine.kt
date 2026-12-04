package com.gmy.exploremanager.feature.explorer

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.IArchiveOpenCallback
import net.sf.sevenzipjbinding.ICryptoGetTextPassword
import net.sf.sevenzipjbinding.IInArchive
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Date

/**
 * 基于 7-Zip-JBinding-4Android 原生 C++/JNI 内核的全格式高速压缩包浏览与解压引擎：
 * 支持 7Z / ZIP / RAR / RAR5 / TAR / GZ / BZ2 / XZ / CAB / ISO / WIM / JAR 等全格式、加密包与部分精准解压。
 */
object SevenZipArchiveEngine {

    val BROWSEABLE_ARCHIVE_EXTS = setOf(
        "zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz",
        "cab", "iso", "jar", "arj", "chm", "cpio", "deb", "lzh", "lzma", "wim", "rpm", "udf", "z"
    )

    data class ArchiveListOutcome(
        val entries: List<ArchiveVirtualEntry>,
        val needsPassword: Boolean = false,
        val wrongPassword: Boolean = false,
        val errorMessage: String? = null
    )

    data class ExtractOutcome(
        val outputDir: File,
        val extractedFiles: List<File>,
        val needsPassword: Boolean = false,
        val wrongPassword: Boolean = false,
        val errorMessage: String? = null
    )

    private data class RawArchiveItem(
        val index: Int,
        val path: String,
        val isFolder: Boolean,
        val sizeBytes: Long,
        val compressedBytes: Long,
        val lastModified: Long,
        val encrypted: Boolean
    )

    @Volatile
    private var nativeReadyAttempted = false

    private fun ensureNativeReady(): Boolean {
        if (SevenZip.isInitializedSuccessfully()) return true
        if (!nativeReadyAttempted) {
            nativeReadyAttempted = true
            runCatching { SevenZip.initSevenZipFromPlatformJAR() }
        }
        return SevenZip.isInitializedSuccessfully()
    }

    private fun isPasswordRelatedError(t: Throwable?): Boolean {
        if (t == null) return false
        val sb = StringBuilder()
        var cur: Throwable? = t
        while (cur != null) {
            sb.append(cur.message.orEmpty()).append(' ')
            cur = cur.cause
        }
        val msg = sb.toString().lowercase()
        return msg.contains("password") || msg.contains("wrong_password") ||
            msg.contains("encrypted") || msg.contains("crypto") || msg.contains("dataerror")
    }

    private class OpenCallback(private val password: String?) : IArchiveOpenCallback, ICryptoGetTextPassword {
        var passwordRequested = false
        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}
        override fun cryptoGetTextPassword(): String {
            passwordRequested = true
            return password ?: throw SevenZipException("PASSWORD_REQUIRED")
        }
    }

    private fun openInArchiveAuto(archiveFile: File, openCb: OpenCallback): Pair<RandomAccessFile, IInArchive> {
        val raf = RandomAccessFile(archiveFile, "r")
        return try {
            val stream = RandomAccessFileInStream(raf)
            val inArchive = SevenZip.openInArchive(null, stream, openCb)
            raf to inArchive
        } catch (t: Throwable) {
            runCatching { raf.close() }
            throw t
        }
    }

    private fun readRawItems(archiveFile: File, password: String?): Pair<List<RawArchiveItem>, Boolean> {
        val cb = OpenCallback(password)
        val (raf, inArchive) = openInArchiveAuto(archiveFile, cb)
        return try {
            val count = inArchive.numberOfItems
            val list = ArrayList<RawArchiveItem>(count)
            val fallbackName = archiveFile.nameWithoutExtension.ifBlank { "extracted_file" }
            for (i in 0 until count) {
                val rawPath = (inArchive.getStringProperty(i, PropID.PATH) ?: "").replace('\\', '/').trim('/')
                val isDir = (inArchive.getProperty(i, PropID.IS_FOLDER) as? Boolean) ?: false
                val size = (inArchive.getProperty(i, PropID.SIZE) as? Number)?.toLong() ?: 0L
                val compSize = (inArchive.getProperty(i, PropID.PACKED_SIZE) as? Number)?.toLong() ?: size
                val mtime = (inArchive.getProperty(i, PropID.LAST_MODIFICATION_TIME) as? Date)?.time
                    ?: archiveFile.lastModified()
                val encrypted = (inArchive.getProperty(i, PropID.ENCRYPTED) as? Boolean) ?: false
                val effectivePath = if (rawPath.isEmpty() && !isDir && count == 1) fallbackName else rawPath
                if (effectivePath.isNotEmpty() && !effectivePath.contains("..")) {
                    list.add(RawArchiveItem(i, effectivePath, isDir, size.coerceAtLeast(0L), compSize.coerceAtLeast(0L), mtime, encrypted))
                }
            }
            list to cb.passwordRequested
        } finally {
            runCatching { inArchive.close() }
            runCatching { raf.close() }
        }
    }

    /**
     * 列出压缩包指定虚拟目录内的直接子节点，并精准计算每个子文件夹的直属子项数量（例如 "20 项"）
     */
    suspend fun listVirtualDirectory(
        archiveFile: File,
        currentVirtualDir: String,
        password: String? = null
    ): ArchiveListOutcome = withContext(Dispatchers.IO) {
        val normAll: List<RawArchiveItem> = try {
            if (ensureNativeReady()) {
                readRawItems(archiveFile, password).first
            } else {
                fallbackReadRawItems(archiveFile)
            }
        } catch (t: Throwable) {
            if (isPasswordRelatedError(t)) {
                return@withContext ArchiveListOutcome(
                    entries = emptyList(),
                    needsPassword = password == null,
                    wrongPassword = password != null,
                    errorMessage = if (password == null) "该压缩包已加密，请输入密码" else "密码错误，请重试"
                )
            }
            val fallback = runCatching { fallbackReadRawItems(archiveFile) }.getOrNull()
            if (fallback != null && fallback.isNotEmpty()) {
                fallback
            } else {
                return@withContext ArchiveListOutcome(
                    entries = emptyList(),
                    errorMessage = t.message ?: "无法读取压缩包内容"
                )
            }
        }

        val cleanPrefix = currentVirtualDir.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val directMap = LinkedHashMap<String, ArchiveVirtualEntry>()
        val folderDirectChildNames = HashMap<String, HashSet<String>>()

        for (item in normAll) {
            val normPath = item.path.replace('\\', '/').trim('/')
            if (normPath.isEmpty()) continue

            // 预先统计所有路径的直属子节点数（无论是显式目录还是仅存在于文件路径前缀里的隐式目录）
            val parts = normPath.split('/')
            for (depth in 1 until parts.size) {
                val parentPath = parts.take(depth).joinToString("/")
                val childName = parts[depth]
                folderDirectChildNames.getOrPut(parentPath) { HashSet() }.add(childName)
            }

            if (cleanPrefix.isNotEmpty() && !normPath.startsWith(cleanPrefix)) continue
            val remainder = normPath.removePrefix(cleanPrefix)
            if (remainder.isEmpty()) continue

            val slashIdx = remainder.indexOf('/')
            if (slashIdx < 0) {
                directMap[normPath] = ArchiveVirtualEntry(
                    entryPath = normPath,
                    name = remainder,
                    isDirectory = item.isFolder,
                    sizeBytes = item.sizeBytes,
                    compressedBytes = item.compressedBytes,
                    lastModified = item.lastModified
                )
            } else {
                val subName = remainder.substring(0, slashIdx)
                val subFull = "$cleanPrefix$subName"
                if (!directMap.containsKey(subFull)) {
                    directMap[subFull] = ArchiveVirtualEntry(
                        entryPath = subFull,
                        name = subName,
                        isDirectory = true,
                        sizeBytes = 0L,
                        compressedBytes = 0L,
                        lastModified = item.lastModified
                    )
                }
            }
        }

        val enriched = directMap.values.map { entry ->
            if (entry.isDirectory) {
                val count = folderDirectChildNames[entry.entryPath]?.size ?: 0
                entry.copy(childCount = count)
            } else entry
        }.sortedWith(compareByDescending<ArchiveVirtualEntry> { it.isDirectory }.thenBy { it.name.lowercase() })

        ArchiveListOutcome(entries = enriched)
    }

    /**
     * 使用 7-Zip-JBinding 原生内核执行全量或部分解压到 `destinationDir`：
     * - `selectedEntryPaths == null` 表示全部解压；
     * - 非空集合表示仅解压勾选的文件与文件夹（含其全部子项）。
     */
    suspend fun extractArchive(
        archiveFile: File,
        destinationDir: File,
        selectedEntryPaths: Set<String>? = null,
        password: String? = null,
        onProgress: (completedBytes: Long, totalBytes: Long, currentName: String) -> Unit = { _, _, _ -> }
    ): ExtractOutcome = withContext(Dispatchers.IO) {
        destinationDir.mkdirs()

        if (!ensureNativeReady()) {
            return@withContext fallbackExtractCommons(archiveFile, destinationDir, selectedEntryPaths)
        }

        val extractedFiles = ArrayList<File>()
        var openRef: Pair<RandomAccessFile, IInArchive>? = null
        try {
            val openCb = OpenCallback(password)
            openRef = openInArchiveAuto(archiveFile, openCb)
            val inArchive = openRef.second
            val totalItems = inArchive.numberOfItems
            val fallbackSingleName = archiveFile.nameWithoutExtension.ifBlank { "extracted_file" }

            val targetIndices = ArrayList<Int>()
            val indexToOutPath = HashMap<Int, Pair<String, Boolean>>()
            val indexEncrypted = HashMap<Int, Boolean>()

            for (i in 0 until totalItems) {
                val rawPath = (inArchive.getStringProperty(i, PropID.PATH) ?: "").replace('\\', '/').trim('/')
                val isDir = (inArchive.getProperty(i, PropID.IS_FOLDER) as? Boolean) ?: false
                val normPath = if (rawPath.isEmpty() && !isDir && totalItems == 1) fallbackSingleName else rawPath
                if (normPath.isEmpty() || normPath.contains("..")) continue

                val matched = if (selectedEntryPaths == null) {
                    true
                } else {
                    selectedEntryPaths.any { sel ->
                        val cleanSel = sel.trim('/')
                        normPath == cleanSel || normPath.startsWith("$cleanSel/")
                    }
                }
                if (!matched) continue

                targetIndices.add(i)
                indexToOutPath[i] = normPath to isDir
                indexEncrypted[i] = (inArchive.getProperty(i, PropID.ENCRYPTED) as? Boolean) ?: false
            }

            if (targetIndices.isEmpty()) {
                return@withContext ExtractOutcome(destinationDir, emptyList(), errorMessage = "未匹配到可解压的文件项")
            }

            val destCanonical = destinationDir.canonicalPath
            var totalWorkBytes = 1L
            var curOutStream: BufferedOutputStream? = null
            var curIndex = -1
            var firstResultFailure: ExtractOperationResult? = null

            val extractCallback = object : IArchiveExtractCallback, ICryptoGetTextPassword {
                override fun setTotal(total: Long) {
                    totalWorkBytes = total.coerceAtLeast(1L)
                }

                override fun setCompleted(complete: Long) {
                    val curName = indexToOutPath[curIndex]?.first?.substringAfterLast('/') ?: ""
                    onProgress(complete, totalWorkBytes, curName)
                }

                override fun cryptoGetTextPassword(): String {
                    return password ?: throw SevenZipException("PASSWORD_REQUIRED")
                }

                override fun getStream(index: Int, extractAskMode: ExtractAskMode?): ISequentialOutStream? {
                    runCatching { curOutStream?.close() }
                    curOutStream = null
                    curIndex = index
                    if (extractAskMode != ExtractAskMode.EXTRACT) return null

                    val (relPath, isDir) = indexToOutPath[index] ?: return null
                    val targetFile = File(destinationDir, relPath)
                    if (!targetFile.canonicalPath.startsWith(destCanonical)) return null

                    if (isDir) {
                        targetFile.mkdirs()
                        return null
                    }
                    targetFile.parentFile?.mkdirs()
                    if (targetFile.exists()) targetFile.delete()
                    val bos = BufferedOutputStream(FileOutputStream(targetFile), 64 * 1024)
                    curOutStream = bos
                    extractedFiles.add(targetFile)
                    return ISequentialOutStream { data ->
                        if (data != null && data.isNotEmpty()) {
                            bos.write(data)
                            data.size
                        } else 0
                    }
                }

                override fun prepareOperation(extractAskMode: ExtractAskMode?) {}

                override fun setOperationResult(extractOperationResult: ExtractOperationResult?) {
                    runCatching { curOutStream?.flush() }
                    runCatching { curOutStream?.close() }
                    curOutStream = null
                    if (extractOperationResult != null &&
                        extractOperationResult != ExtractOperationResult.OK &&
                        firstResultFailure == null
                    ) {
                        firstResultFailure = extractOperationResult
                    }
                }
            }

            inArchive.extract(targetIndices.toIntArray(), false, extractCallback)
            runCatching { curOutStream?.close() }

            val failRes = firstResultFailure
            if (failRes != null && extractedFiles.isEmpty()) {
                val anyEncrypted = indexEncrypted.values.any { it } ||
                    failRes == ExtractOperationResult.WRONG_PASSWORD ||
                    failRes == ExtractOperationResult.DATAERROR
                if (anyEncrypted && (password == null || failRes == ExtractOperationResult.WRONG_PASSWORD || failRes == ExtractOperationResult.DATAERROR)) {
                    return@withContext ExtractOutcome(
                        outputDir = destinationDir,
                        extractedFiles = emptyList(),
                        needsPassword = password == null,
                        wrongPassword = password != null,
                        errorMessage = if (password == null) "该压缩包已加密，请输入密码" else "解压密码错误"
                    )
                }
                return@withContext ExtractOutcome(destinationDir, emptyList(), errorMessage = "解压失败: $failRes")
            }

            ExtractOutcome(destinationDir, extractedFiles)
        } catch (t: Throwable) {
            if (isPasswordRelatedError(t)) {
                return@withContext ExtractOutcome(
                    outputDir = destinationDir,
                    extractedFiles = emptyList(),
                    needsPassword = password == null,
                    wrongPassword = password != null,
                    errorMessage = if (password == null) "该压缩包已加密，请输入密码" else "解压密码错误"
                )
            }
            // 最后兜底到 Apache Commons（如纯 zip / 7z / tar 遇原生权限或格式怪异包）
            val fallback = runCatching { fallbackExtractCommons(archiveFile, destinationDir, selectedEntryPaths) }.getOrNull()
            if (fallback != null && fallback.extractedFiles.isNotEmpty()) {
                fallback
            } else {
                ExtractOutcome(destinationDir, emptyList(), errorMessage = t.message ?: "解压失败")
            }
        } finally {
            openRef?.let { (raf, arc) ->
                runCatching { arc.close() }
                runCatching { raf.close() }
            }
        }
    }

    private fun fallbackReadRawItems(archiveFile: File): List<RawArchiveItem> {
        val ext = archiveFile.extension.lowercase()
        val list = mutableListOf<RawArchiveItem>()
        when (ext) {
            "zip", "jar", "apk", "docx", "xlsx", "pptx" -> {
                ZipFile(archiveFile).use { zip ->
                    val entries = zip.entries
                    var idx = 0
                    while (entries.hasMoreElements()) {
                        val ze = entries.nextElement()
                        val p = ze.name.replace('\\', '/').trim('/')
                        if (p.isNotEmpty() && !p.contains("..")) {
                            list.add(RawArchiveItem(idx++, p, ze.isDirectory, ze.size.coerceAtLeast(0L), ze.compressedSize.coerceAtLeast(0L), ze.time.coerceAtLeast(archiveFile.lastModified()), false))
                        }
                    }
                }
            }
            "7z" -> {
                SevenZFile(archiveFile).use { sz ->
                    var idx = 0
                    for (ze in sz.entries) {
                        val p = ze.name.replace('\\', '/').trim('/')
                        if (p.isNotEmpty() && !p.contains("..")) {
                            list.add(RawArchiveItem(idx++, p, ze.isDirectory, ze.size.coerceAtLeast(0L), ze.size.coerceAtLeast(0L), if (ze.hasLastModifiedDate) ze.lastModifiedDate.time else archiveFile.lastModified(), false))
                        }
                    }
                }
            }
            "tar" -> {
                TarArchiveInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { tar ->
                    var idx = 0
                    while (true) {
                        val te = tar.nextTarEntry ?: break
                        val p = te.name.replace('\\', '/').trim('/')
                        if (p.isNotEmpty() && !p.contains("..")) {
                            list.add(RawArchiveItem(idx++, p, te.isDirectory, te.size.coerceAtLeast(0L), te.size.coerceAtLeast(0L), te.modTime.time, false))
                        }
                    }
                }
            }
        }
        return list
    }

    private suspend fun fallbackExtractCommons(
        archiveFile: File,
        destinationDir: File,
        selectedEntryPaths: Set<String>?
    ): ExtractOutcome {
        val list = if (selectedEntryPaths == null) {
            val all = NioPrivilegeArchiveProvider.listArchiveVirtualDirectory(archiveFile, "")
            if (all.isEmpty()) emptyList() else NioPrivilegeArchiveProvider.extractArchiveEntries(
                archiveFile,
                all.map { it.entryPath }.toSet(),
                destinationDir
            )
        } else {
            NioPrivilegeArchiveProvider.extractArchiveEntries(archiveFile, selectedEntryPaths, destinationDir)
        }
        return if (list.isNotEmpty()) {
            ExtractOutcome(destinationDir, list)
        } else {
            ExtractOutcome(destinationDir, emptyList(), errorMessage = "解压内核未能打开该格式")
        }
    }
}

/** 解压历史目标目录本地持久化（复刻截图 3「历史路径」） */
object ArchiveExtractPrefs {
    private const val PREFS = "gmy_archive_extract_prefs"
    private const val KEY_HISTORY = "history_dirs"
    private const val KEY_LAST_DIR = "last_dir"
    private const val KEY_DEFAULT_PASSWORDS = "default_passwords_v1"
    private const val KEY_AUTO_TRY_DEFAULT_PWD = "auto_try_default_pwd"
    private const val KEY_AUTO_OPEN_DEST = "auto_open_dest"
    private const val KEY_DELETE_SOURCE_AFTER_EXTRACT = "delete_source_after_extract"

    fun getDefaultPasswords(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DEFAULT_PASSWORDS, "").orEmpty()
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun addDefaultPassword(context: Context, pwd: String) {
        val clean = pwd.trim()
        if (clean.isEmpty()) return
        val cur = getDefaultPasswords(context).toMutableList()
        cur.remove(clean)
        cur.add(0, clean)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DEFAULT_PASSWORDS, cur.take(12).joinToString("\n"))
            .apply()
    }

    fun removeDefaultPassword(context: Context, pwd: String) {
        val cur = getDefaultPasswords(context).filter { it != pwd }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DEFAULT_PASSWORDS, cur.joinToString("\n"))
            .apply()
    }

    fun isAutoTryDefaultPasswords(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_TRY_DEFAULT_PWD, true)

    fun setAutoTryDefaultPasswords(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_TRY_DEFAULT_PWD, enabled).apply()
    }

    fun isAutoOpenAfterExtract(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_OPEN_DEST, false)

    fun setAutoOpenAfterExtract(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_OPEN_DEST, enabled).apply()
    }

    fun isDeleteSourceAfterExtract(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DELETE_SOURCE_AFTER_EXTRACT, false)

    fun setDeleteSourceAfterExtract(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_DELETE_SOURCE_AFTER_EXTRACT, enabled).apply()
    }

    fun setDefaultDestinationDir(context: Context, dir: File) {
        recordDestinationDir(context, dir)
    }

    fun getLastDestinationDir(context: Context, fallbackDir: File?): File {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_DIR, null)
        if (!saved.isNullOrBlank()) {
            val f = File(saved)
            if (f.exists() && f.isDirectory) return f
        }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return when {
            dl != null && dl.exists() -> dl
            fallbackDir != null && fallbackDir.exists() -> fallbackDir
            else -> Environment.getExternalStorageDirectory()
        }
    }

    fun getHistoryDirs(context: Context): List<File> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HISTORY, "").orEmpty()
        val parsed = raw.split("||").mapNotNull { p ->
            val clean = p.trim()
            if (clean.isEmpty()) null else File(clean).takeIf { it.exists() && it.isDirectory }
        }
        if (parsed.isNotEmpty()) return parsed
        val defaults = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        ).filterNotNull().filter { it.exists() }
        return defaults
    }

    fun recordDestinationDir(context: Context, dir: File) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = prefs.getString(KEY_HISTORY, "").orEmpty()
            .split("||")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != dir.absolutePath }
            .toMutableList()
        cur.add(0, dir.absolutePath)
        prefs.edit()
            .putString(KEY_LAST_DIR, dir.absolutePath)
            .putString(KEY_HISTORY, cur.take(8).joinToString("||"))
            .apply()
    }

    fun clearHistory(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_HISTORY).apply()
    }
}

package com.gmy.exploremanager.feature.explorer

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.media.ThumbnailUtils
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.provider.MediaStore
import android.util.Size
import android.webkit.MimeTypeMap
import com.gmy.exploremanager.R
import com.gmy.exploremanager.core.model.StorageCategory
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.ArrayDeque

/**
 * Storage Access Framework (SAF) DocumentsProvider implementation.
 *
 * Exposes GMY's structured smart view (最近 / 文档 / 图片 / 视频 / 音频 / 压缩包 / 安装包 /
 * 下载 / 微信 / QQ / 截屏 / 蓝牙 / 手机存储) plus mounted removable volumes (SD / USB OTG)
 * so picking files from Android's system "打开文档" (DocumentsUI) is as fast and clean
 * as inside GMY文件管理 itself.
 */
class GmyDocumentsProvider : DocumentsProvider() {

    private data class ExposedRoot(
        val rootId: String,
        val directory: File,
        val title: String,
        val summary: String?,
        val documentId: String,
        val documentDisplayName: String
    )

    private data class VirtualFolderSpec(
        val documentId: String,
        val displayName: String,
        val iconRes: Int,
        val summary: String? = null
    )

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val ctx = context ?: return result
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val appIcon = ctx.applicationInfo.icon.takeIf { it != 0 } ?: R.drawable.ic_cat_document

        val roots = getExposedRoots(ctx, appTitle)
        for (root in roots) {
            val usableBytes = runCatching { root.directory.usableSpace }.getOrDefault(0L)
            val totalBytes = runCatching { root.directory.totalSpace }.getOrDefault(0L)

            result.newRow().apply {
                add(Root.COLUMN_ROOT_ID, root.rootId)
                add(Root.COLUMN_MIME_TYPES, "*/*")
                add(
                    Root.COLUMN_FLAGS,
                    Root.FLAG_LOCAL_ONLY or
                        Root.FLAG_SUPPORTS_CREATE or
                        Root.FLAG_SUPPORTS_IS_CHILD or
                        Root.FLAG_SUPPORTS_SEARCH or
                        Root.FLAG_SUPPORTS_RECENTS
                )
                add(Root.COLUMN_ICON, appIcon)
                add(Root.COLUMN_TITLE, root.title)
                add(Root.COLUMN_SUMMARY, root.summary)
                add(Root.COLUMN_DOCUMENT_ID, root.documentId)
                add(Root.COLUMN_AVAILABLE_BYTES, usableBytes)
                add(Root.COLUMN_CAPACITY_BYTES, totalBytes)
            }
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: throw FileNotFoundException("Context unavailable")

        if (documentId == VIRTUAL_HOME) {
            val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
            val appIcon = ctx.applicationInfo.icon.takeIf { it != 0 } ?: R.drawable.ic_cat_document
            includeVirtualFolder(
                cursor = result,
                spec = VirtualFolderSpec(VIRTUAL_HOME, appTitle, appIcon),
                lastModified = System.currentTimeMillis(),
                supportsCreate = true
            )
            return result
        }

        val virtualSpec = VIRTUAL_FOLDERS.firstOrNull { it.documentId == documentId }
        if (virtualSpec != null) {
            includeVirtualFolder(
                cursor = result,
                spec = virtualSpec,
                lastModified = System.currentTimeMillis(),
                supportsCreate = documentId == VIRTUAL_DOC || documentId == VIRTUAL_QUICK_DOWNLOAD
            )
            return result
        }

        val file = resolveDocumentFile(documentId)
        val matchingRoot = findMatchingRealRoot(file)
        includeFile(result, file, overrideDisplayName = matchingRoot)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result

        if (parentDocumentId == VIRTUAL_HOME) {
            val baseTime = System.currentTimeMillis()
            VIRTUAL_FOLDERS.forEachIndexed { index, spec ->
                includeVirtualFolder(
                    cursor = result,
                    spec = spec,
                    lastModified = baseTime - index * 60_000L,
                    supportsCreate = spec.documentId == VIRTUAL_DOC || spec.documentId == VIRTUAL_QUICK_DOWNLOAD
                )
            }
            val primaryDir = Environment.getExternalStorageDirectory()
            if (primaryDir.exists()) {
                includeFile(
                    cursor = result,
                    file = primaryDir,
                    overrideDisplayName = "手机存储",
                    overrideLastModified = baseTime - VIRTUAL_FOLDERS.size * 60_000L
                )
            }
            return result
        }

        when (parentDocumentId) {
            VIRTUAL_RECENT -> {
                val files = collectRecentFiles(ctx, limit = 150)
                for (file in files) {
                    includeFile(result, file)
                }
                return result
            }
            VIRTUAL_DOC, VIRTUAL_IMAGE, VIRTUAL_VIDEO, VIRTUAL_AUDIO, VIRTUAL_ARCHIVE, VIRTUAL_APK -> {
                val files = collectCategoryFiles(ctx, parentDocumentId, limit = 300)
                for (file in files) {
                    includeFile(result, file)
                }
                return result
            }
            VIRTUAL_QUICK_DOWNLOAD,
            VIRTUAL_QUICK_WEIXIN,
            VIRTUAL_QUICK_QQ,
            VIRTUAL_QUICK_SCREENSHOTS,
            VIRTUAL_QUICK_BLUETOOTH -> {
                val files = collectQuickAccessFiles(ctx, parentDocumentId, limit = 250)
                for (file in files) {
                    includeFile(result, file)
                }
                return result
            }
        }

        val parent = resolveDocumentFile(parentDocumentId)
        if (!parent.isDirectory) {
            throw FileNotFoundException("Not a directory: $parentDocumentId")
        }

        val children = runCatching { parent.listFiles() }.getOrNull()
        if (children != null) {
            val visible = children.filter { !it.name.startsWith(".") }
            val dirs = visible.filter { it.isDirectory }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            val files = visible.filter { it.isFile }
                .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            for (child in dirs) {
                includeFile(result, child)
            }
            for (child in files) {
                includeFile(result, child)
            }
        }

        val notifyUri = DocumentsContract.buildChildDocumentsUri(
            authority(ctx),
            canonicalPathOrAbs(parent)
        )
        result.setNotificationUri(ctx.contentResolver, notifyUri)
        return result
    }

    override fun queryRecentDocuments(rootId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        val recent = collectRecentFiles(ctx, limit = 64)
        for (file in recent) {
            includeFile(result, file)
        }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (documentId.startsWith(VIRTUAL_PREFIX)) {
            throw FileNotFoundException("Virtual folder cannot be opened as a file: $documentId")
        }
        val file = resolveDocumentFile(documentId)
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?
    ): AssetFileDescriptor? {
        if (documentId.startsWith(VIRTUAL_PREFIX)) return null
        val file = resolveDocumentFile(documentId)
        if (!file.isFile || !file.canRead()) return null
        val mime = resolveMimeType(file)

        if (mime.startsWith("image/")) {
            return runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
            }.getOrNull()
        }

        if (mime.startsWith("video/") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bitmap = runCatching {
                val width = sizeHint.x.coerceIn(128, 512)
                val height = sizeHint.y.coerceIn(128, 512)
                ThumbnailUtils.createVideoThumbnail(file, Size(width, height), signal)
            }.getOrNull() ?: return null

            return writeBitmapToAssetFd(bitmap)
        }

        return null
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == documentId) return true
        if (parentDocumentId == VIRTUAL_HOME) {
            if (documentId.startsWith(VIRTUAL_PREFIX)) return true
            val file = runCatching { resolveDocumentFile(documentId) }.getOrNull() ?: return false
            val primaryPath = canonicalPathOrAbs(Environment.getExternalStorageDirectory())
            val childPath = canonicalPathOrAbs(file)
            return childPath == primaryPath || childPath.startsWith("$primaryPath${File.separator}")
        }
        if (parentDocumentId.startsWith(VIRTUAL_PREFIX)) {
            val file = runCatching { resolveDocumentFile(documentId) }.getOrNull() ?: return false
            return file.isFile
        }
        val parent = runCatching { resolveDocumentFile(parentDocumentId) }.getOrNull() ?: return false
        val child = runCatching { resolveDocumentFile(documentId) }.getOrNull() ?: return false
        val parentPath = canonicalPathOrAbs(parent)
        val childPath = canonicalPathOrAbs(child)
        return childPath == parentPath || childPath.startsWith("$parentPath${File.separator}")
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String
    ): String {
        val parent = when (parentDocumentId) {
            VIRTUAL_HOME, VIRTUAL_DOC -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                .apply { mkdirs() }
            VIRTUAL_QUICK_DOWNLOAD -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                .apply { mkdirs() }
            else -> {
                if (parentDocumentId.startsWith(VIRTUAL_PREFIX)) {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                        .apply { mkdirs() }
                } else {
                    resolveDocumentFile(parentDocumentId)
                }
            }
        }
        if (!parent.isDirectory) {
            throw FileNotFoundException("Parent is not a directory: $parentDocumentId")
        }

        val sanitized = sanitizeFileName(displayName)
        val isDir = mimeType == Document.MIME_TYPE_DIR
        val target = resolveNonConflictingFile(parent, sanitized, isDir)

        val created = if (isDir) {
            target.mkdirs()
        } else {
            runCatching { target.createNewFile() }.getOrDefault(false)
        }
        if (!created) {
            throw FileNotFoundException("Failed to create document: ${target.absolutePath}")
        }

        notifyParentChanged(parent)
        return canonicalPathOrAbs(target)
    }

    override fun deleteDocument(documentId: String) {
        if (documentId.startsWith(VIRTUAL_PREFIX)) {
            throw FileNotFoundException("Cannot delete virtual folder: $documentId")
        }
        val target = resolveDocumentFile(documentId)
        if (findMatchingRealRoot(target) != null) {
            throw FileNotFoundException("Cannot delete root directory: $documentId")
        }
        val parent = target.parentFile
        val deleted = if (target.isDirectory) {
            target.deleteRecursively()
        } else {
            target.delete()
        }
        if (!deleted) {
            throw FileNotFoundException("Failed to delete: $documentId")
        }
        if (parent != null) {
            notifyParentChanged(parent)
        }
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (documentId.startsWith(VIRTUAL_PREFIX)) {
            throw FileNotFoundException("Cannot rename virtual folder: $documentId")
        }
        val target = resolveDocumentFile(documentId)
        if (findMatchingRealRoot(target) != null) {
            throw FileNotFoundException("Cannot rename root directory: $documentId")
        }
        val parent = target.parentFile
            ?: throw FileNotFoundException("Missing parent for: $documentId")

        val sanitized = sanitizeFileName(displayName)
        val newFile = resolveNonConflictingFile(parent, sanitized, target.isDirectory)
        if (!target.renameTo(newFile)) {
            throw FileNotFoundException("Failed to rename $documentId to $displayName")
        }
        notifyParentChanged(parent)
        return canonicalPathOrAbs(newFile)
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        val needle = query.trim()
        if (needle.isEmpty()) return result

        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val root = getExposedRoots(ctx, appTitle).firstOrNull { it.rootId == rootId }
            ?: return result

        val seen = LinkedHashSet<String>()
        val matches = ArrayList<File>(SEARCH_MAX_RESULTS)

        if (root.rootId == PRIMARY_ROOT_ID) {
            // 1. 先走 MediaStore 快速全文检索
            queryMediaStoreMatchingFiles(ctx, needle, limit = SEARCH_MAX_RESULTS).forEach { file ->
                val cp = canonicalPathOrAbs(file)
                if (seen.add(cp)) matches.add(file)
            }
            // 2. 补充扫描 Documents / Download / 我的文档（确保刚新建尚未入库的文件也能立刻搜到）
            val primaryDir = Environment.getExternalStorageDirectory()
            for (rel in DIRECT_SCAN_DIRS) {
                if (matches.size >= SEARCH_MAX_RESULTS) break
                val dir = File(primaryDir, rel)
                if (dir.isDirectory) {
                    bfsSearchDir(dir, needle, maxDepth = 4, seen = seen, out = matches)
                }
            }
        } else {
            bfsSearchDir(root.directory, needle, maxDepth = SEARCH_MAX_DEPTH, seen = seen, out = matches)
        }

        matches.sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(SEARCH_MAX_RESULTS)
            .forEach { file -> includeFile(result, file) }

        return result
    }

    override fun getDocumentType(documentId: String): String {
        if (documentId.startsWith(VIRTUAL_PREFIX)) {
            return Document.MIME_TYPE_DIR
        }
        val file = resolveDocumentFile(documentId)
        return if (file.isDirectory) Document.MIME_TYPE_DIR else resolveMimeType(file)
    }

    private fun includeVirtualFolder(
        cursor: MatrixCursor,
        spec: VirtualFolderSpec,
        lastModified: Long,
        supportsCreate: Boolean
    ) {
        var flags = Document.FLAG_DIR_PREFERS_LAST_MODIFIED
        if (supportsCreate) {
            flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        }
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, spec.documentId)
            add(Document.COLUMN_DISPLAY_NAME, spec.displayName)
            add(Document.COLUMN_SIZE, null)
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_LAST_MODIFIED, lastModified)
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_ICON, spec.iconRes)
            add(Document.COLUMN_SUMMARY, spec.summary)
        }
    }

    private fun includeFile(
        cursor: MatrixCursor,
        file: File,
        overrideDisplayName: String? = null,
        overrideLastModified: Long? = null
    ) {
        var flags = 0
        val writable = runCatching { file.canWrite() }.getOrDefault(false)
        if (file.isDirectory) {
            if (writable) {
                flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
            }
        } else if (writable) {
            flags = flags or Document.FLAG_SUPPORTS_WRITE
        }
        if (overrideDisplayName == null && writable) {
            flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        }

        val mimeType = if (file.isDirectory) {
            Document.MIME_TYPE_DIR
        } else {
            resolveMimeType(file)
        }
        if (!file.isDirectory && (mimeType.startsWith("image/") || mimeType.startsWith("video/"))) {
            flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        }

        val displayName = overrideDisplayName ?: file.name
        val docId = canonicalPathOrAbs(file)
        val lastModified = overrideLastModified ?: runCatching { file.lastModified() }.getOrDefault(0L)
        val size: Long? = if (file.isDirectory) null else runCatching { file.length() }.getOrDefault(0L)

        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_DISPLAY_NAME, displayName)
            add(Document.COLUMN_SIZE, size)
            add(Document.COLUMN_MIME_TYPE, mimeType)
            add(Document.COLUMN_LAST_MODIFIED, lastModified)
            add(Document.COLUMN_FLAGS, flags)
        }
    }

    private fun collectRecentFiles(ctx: Context, limit: Int): List<File> {
        val seen = LinkedHashMap<String, File>()
        val primaryDir = Environment.getExternalStorageDirectory()

        for (rel in DIRECT_SCAN_DIRS) {
            val dir = File(primaryDir, rel)
            if (dir.isDirectory) {
                collectFilesFromDir(dir, maxDepth = 3, seen = seen)
            }
        }

        queryMediaStoreFiles(ctx, limit = limit * 2).forEach { file ->
            if (!isJunkOrHiddenFile(file)) {
                seen.putIfAbsent(canonicalPathOrAbs(file), file)
            }
        }

        return seen.values
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(limit)
    }

    private fun collectCategoryFiles(ctx: Context, categoryId: String, limit: Int): List<File> {
        val allowedExts = when (categoryId) {
            VIRTUAL_DOC -> DOC_EXTENSIONS
            VIRTUAL_IMAGE -> StorageCategory.IMAGE.extensions
            VIRTUAL_VIDEO -> StorageCategory.VIDEO.extensions
            VIRTUAL_AUDIO -> StorageCategory.AUDIO.extensions
            VIRTUAL_ARCHIVE -> StorageCategory.ARCHIVE.extensions
            VIRTUAL_APK -> StorageCategory.APK.extensions
            else -> emptySet()
        }
        if (allowedExts.isEmpty()) return emptyList()

        val seen = LinkedHashMap<String, File>()
        val primaryDir = Environment.getExternalStorageDirectory()
        val directDirs = when (categoryId) {
            VIRTUAL_DOC -> DIRECT_SCAN_DIRS + listOf("Download/WeiXin", "Download/QQ", "Tencent/QQfile_recv")
            else -> listOf("Documents", "Download", "DCIM/Screenshots", "Pictures/Screenshots")
        }

        for (rel in directDirs) {
            val dir = File(primaryDir, rel)
            if (dir.isDirectory) {
                collectFilesFromDir(dir, maxDepth = 3, seen = seen) { file ->
                    file.extension.lowercase() in allowedExts
                }
            }
        }

        queryMediaStoreFiles(ctx, limit = 1000).forEach { file ->
            if (!isJunkOrHiddenFile(file) && file.extension.lowercase() in allowedExts) {
                seen.putIfAbsent(canonicalPathOrAbs(file), file)
            }
        }

        return seen.values
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(limit)
    }

    private fun collectQuickAccessFiles(ctx: Context, quickId: String, limit: Int): List<File> {
        val primaryDir = Environment.getExternalStorageDirectory()
        val relDirs = when (quickId) {
            VIRTUAL_QUICK_DOWNLOAD -> listOf("Download")
            VIRTUAL_QUICK_WEIXIN -> listOf(
                "Download/WeiXin",
                "Pictures/WeiXin",
                "DCIM/WeiXin",
                "Movies/WeiXin",
                "Android/data/com.tencent.mm/MicroMsg/Download",
                "Android/data/com.tencent.mm/MicroMsg/WeiXin"
            )
            VIRTUAL_QUICK_QQ -> listOf(
                "Download/QQ",
                "Pictures/QQ",
                "Movies/QQ",
                "Tencent/QQfile_recv",
                "Tencent/QQ_Images",
                "Android/data/com.tencent.mobileqq/Tencent/QQfile_recv"
            )
            VIRTUAL_QUICK_SCREENSHOTS -> listOf("DCIM/Screenshots", "Pictures/Screenshots")
            VIRTUAL_QUICK_BLUETOOTH -> listOf("bluetooth", "Download/bluetooth")
            else -> emptyList()
        }

        val seen = LinkedHashMap<String, File>()
        for (rel in relDirs) {
            val dir = File(primaryDir, rel)
            if (dir.isDirectory) {
                collectFilesFromDir(dir, maxDepth = 3, seen = seen)
            }
        }
        return seen.values
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(limit)
    }

    private fun collectFilesFromDir(
        rootDir: File,
        maxDepth: Int,
        seen: MutableMap<String, File>,
        predicate: (File) -> Boolean = { true }
    ) {
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(rootDir to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < 1500) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                visited++
                if (child.name.startsWith(".")) continue
                if (child.isFile) {
                    if (!isJunkOrHiddenFile(child) && predicate(child)) {
                        seen.putIfAbsent(canonicalPathOrAbs(child), child)
                    }
                } else if (child.isDirectory && depth < maxDepth) {
                    queue.add(child to (depth + 1))
                }
                if (visited >= 1500) break
            }
        }
    }

    private fun queryMediaStoreFiles(ctx: Context, limit: Int): List<File> {
        val list = ArrayList<File>(minOf(limit, 256))
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE
        )
        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0"
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        runCatching {
            ctx.contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                if (dataCol < 0) return@use
                while (cursor.moveToNext() && list.size < limit) {
                    val path = cursor.getString(dataCol) ?: continue
                    val f = File(path)
                    if (f.exists() && f.isFile && !f.isHidden) {
                        list.add(f)
                    }
                }
            }
        }
        return list
    }

    private fun queryMediaStoreMatchingFiles(ctx: Context, query: String, limit: Int): List<File> {
        val list = ArrayList<File>(limit)
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.Files.FileColumns.SIZE} > 0"
        val args = arrayOf("%$query%")
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        runCatching {
            ctx.contentResolver.query(uri, projection, selection, args, sortOrder)?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                if (dataCol < 0) return@use
                while (cursor.moveToNext() && list.size < limit) {
                    val path = cursor.getString(dataCol) ?: continue
                    val f = File(path)
                    if (f.exists() && f.isFile && !isJunkOrHiddenFile(f)) {
                        list.add(f)
                    }
                }
            }
        }
        return list
    }

    private fun bfsSearchDir(
        rootDir: File,
        needle: String,
        maxDepth: Int,
        seen: MutableSet<String>,
        out: MutableList<File>
    ) {
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(rootDir to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < SEARCH_MAX_VISITED && out.size < SEARCH_MAX_RESULTS) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                visited++
                if (child.name.startsWith(".")) continue
                if (child.name.contains(needle, ignoreCase = true) && !isJunkOrHiddenFile(child)) {
                    val cp = canonicalPathOrAbs(child)
                    if (seen.add(cp)) {
                        out.add(child)
                        if (out.size >= SEARCH_MAX_RESULTS) break
                    }
                }
                if (child.isDirectory && depth < maxDepth) {
                    queue.add(child to (depth + 1))
                }
                if (visited >= SEARCH_MAX_VISITED) break
            }
        }
    }

    private fun isJunkOrHiddenFile(file: File): Boolean {
        if (file.name.startsWith(".")) return true
        val pathLower = file.absolutePath.lowercase()
        return pathLower.contains("/.gmy_trash") ||
            pathLower.contains("/.gmy_vault") ||
            pathLower.contains("/.thumbnails") ||
            pathLower.contains("/cache/") ||
            pathLower.contains("/android/data/") && pathLower.contains("/cache")
    }

    private fun getExposedRoots(ctx: Context, appTitle: String): List<ExposedRoot> {
        val roots = mutableListOf<ExposedRoot>()
        val seenPaths = HashSet<String>()

        val primaryDir = Environment.getExternalStorageDirectory()
        val primaryCanonical = canonicalPathOrAbs(primaryDir)
        seenPaths.add(primaryCanonical)
        roots.add(
            ExposedRoot(
                rootId = PRIMARY_ROOT_ID,
                directory = primaryDir,
                title = appTitle,
                summary = null,
                documentId = VIRTUAL_HOME,
                documentDisplayName = appTitle
            )
        )

        val storageManager = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = runCatching { storageManager?.storageVolumes }.getOrNull().orEmpty()
        volumes.forEachIndexed { index, volume ->
            if (!volume.isRemovable || volume.state != Environment.MEDIA_MOUNTED) return@forEachIndexed
            val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                volume.directory
            } else {
                runCatching {
                    volume.javaClass.getMethod("getPathFile").invoke(volume) as? File
                }.getOrNull()
            }
            if (dir != null && dir.exists()) {
                val canonical = canonicalPathOrAbs(dir)
                if (seenPaths.add(canonical)) {
                    val desc = runCatching { volume.getDescription(ctx) }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "外部存储"
                    val rootId = "gmy_ext_${volume.uuid ?: index}"
                    roots.add(
                        ExposedRoot(
                            rootId = rootId,
                            directory = dir,
                            title = appTitle,
                            summary = desc,
                            documentId = canonical,
                            documentDisplayName = desc
                        )
                    )
                }
            }
        }
        return roots
    }

    private fun resolveDocumentFile(documentId: String): File {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val candidate = File(documentId)
        val canonical = canonicalPathOrAbs(candidate)
        val roots = getExposedRoots(ctx, appTitle)
        val insideExposedRoot = roots.any { root ->
            val rootPath = canonicalPathOrAbs(root.directory)
            canonical == rootPath || canonical.startsWith("$rootPath${File.separator}")
        }
        if (!insideExposedRoot || !candidate.exists()) {
            throw FileNotFoundException("Document not found: $documentId")
        }
        return File(canonical)
    }

    private fun findMatchingRealRoot(file: File): String? {
        val ctx = context ?: return null
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val targetPath = canonicalPathOrAbs(file)
        val primaryPath = canonicalPathOrAbs(Environment.getExternalStorageDirectory())
        if (targetPath == primaryPath) return "手机存储"
        return getExposedRoots(ctx, appTitle).firstOrNull {
            it.rootId != PRIMARY_ROOT_ID && canonicalPathOrAbs(it.directory) == targetPath
        }?.documentDisplayName
    }

    private fun notifyParentChanged(parent: File) {
        val ctx = context ?: return
        val uri = DocumentsContract.buildChildDocumentsUri(authority(ctx), canonicalPathOrAbs(parent))
        ctx.contentResolver.notifyChange(uri, null)
    }

    private fun authority(ctx: Context): String = "${ctx.packageName}.documents"

    private fun writeBitmapToAssetFd(bitmap: Bitmap): AssetFileDescriptor? {
        return try {
            val pipe = ParcelFileDescriptor.createPipe()
            val readFd = pipe[0]
            val writeFd = pipe[1]
            Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                } catch (_: IOException) {
                    runCatching { writeFd.close() }
                } finally {
                    bitmap.recycle()
                }
            }.start()
            AssetFileDescriptor(readFd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        } catch (_: IOException) {
            bitmap.recycle()
            null
        }
    }

    private fun resolveNonConflictingFile(parent: File, name: String, isDir: Boolean): File {
        var candidate = File(parent, name)
        if (!candidate.exists()) return candidate

        val dotIdx = if (isDir) -1 else name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""

        var counter = 1
        while (candidate.exists() && counter < 1000) {
            candidate = File(parent, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace('/', '_').replace('\\', '_').trim()
        return cleaned.ifEmpty { "untitled" }
    }

    private fun canonicalPathOrAbs(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

    private fun resolveMimeType(file: File): String {
        val ext = file.extension.lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        FALLBACK_MIME_TYPES[ext]?.let { return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    companion object {
        private const val PRIMARY_ROOT_ID = "gmy_home"
        private const val VIRTUAL_PREFIX = "gmy_virtual://"
        private const val VIRTUAL_HOME = "gmy_virtual://home"
        private const val VIRTUAL_RECENT = "gmy_virtual://recent"
        private const val VIRTUAL_DOC = "gmy_virtual://doc"
        private const val VIRTUAL_IMAGE = "gmy_virtual://image"
        private const val VIRTUAL_VIDEO = "gmy_virtual://video"
        private const val VIRTUAL_AUDIO = "gmy_virtual://audio"
        private const val VIRTUAL_ARCHIVE = "gmy_virtual://archive"
        private const val VIRTUAL_APK = "gmy_virtual://apk"
        private const val VIRTUAL_QUICK_DOWNLOAD = "gmy_virtual://quick_download"
        private const val VIRTUAL_QUICK_WEIXIN = "gmy_virtual://quick_weixin"
        private const val VIRTUAL_QUICK_QQ = "gmy_virtual://quick_qq"
        private const val VIRTUAL_QUICK_SCREENSHOTS = "gmy_virtual://quick_screenshots"
        private const val VIRTUAL_QUICK_BLUETOOTH = "gmy_virtual://quick_bluetooth"

        private const val SEARCH_MAX_RESULTS = 50
        private const val SEARCH_MAX_VISITED = 4000
        private const val SEARCH_MAX_DEPTH = 6

        private val DIRECT_SCAN_DIRS = listOf(
            "Documents",
            "Download",
            "我的文档",
            "我的文件",
            "DCIM/Screenshots"
        )

        private val DOC_EXTENSIONS = StorageCategory.DOCUMENT.extensions + setOf(
            "markdown", "log", "wps", "et", "dps", "rtf", "html", "htm",
            "kt", "java", "py", "c", "cpp", "js", "ts", "sh", "yaml", "yml", "ini", "conf"
        )

        private val VIRTUAL_FOLDERS = listOf(
            VirtualFolderSpec(VIRTUAL_RECENT, "最近", R.drawable.ic_cat_tag, "最近修改与使用的文件"),
            VirtualFolderSpec(VIRTUAL_DOC, "文档", R.drawable.ic_cat_document, "TXT / MD / PDF / Word / Excel / PPT"),
            VirtualFolderSpec(VIRTUAL_IMAGE, "图片", R.drawable.ic_cat_image, "相册与图片文件"),
            VirtualFolderSpec(VIRTUAL_VIDEO, "视频", R.drawable.ic_cat_video, "视频文件"),
            VirtualFolderSpec(VIRTUAL_AUDIO, "音频", R.drawable.ic_cat_audio, "音频与录音"),
            VirtualFolderSpec(VIRTUAL_ARCHIVE, "压缩包", R.drawable.ic_cat_archive, "ZIP / RAR / 7Z"),
            VirtualFolderSpec(VIRTUAL_APK, "安装包", R.drawable.ic_cat_apk, "APK 安装包"),
            VirtualFolderSpec(VIRTUAL_QUICK_DOWNLOAD, "下载", R.drawable.ic_cat_document, "Download 文件夹"),
            VirtualFolderSpec(VIRTUAL_QUICK_WEIXIN, "微信", R.drawable.ic_cat_document, "微信接收与下载文件"),
            VirtualFolderSpec(VIRTUAL_QUICK_QQ, "QQ", R.drawable.ic_cat_document, "QQ 接收与下载文件"),
            VirtualFolderSpec(VIRTUAL_QUICK_SCREENSHOTS, "截屏", R.drawable.ic_cat_image, "屏幕截图"),
            VirtualFolderSpec(VIRTUAL_QUICK_BLUETOOTH, "蓝牙", R.drawable.ic_cat_document, "蓝牙接收文件")
        )

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES,
            Root.COLUMN_CAPACITY_BYTES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE,
            Document.COLUMN_ICON,
            Document.COLUMN_SUMMARY
        )

        private val FALLBACK_MIME_TYPES = mapOf(
            "pdf" to "application/pdf",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "apk" to "application/vnd.android.package-archive",
            "zip" to "application/zip",
            "rar" to "application/vnd.rar",
            "7z" to "application/x-7z-compressed",
            "tar" to "application/x-tar",
            "gz" to "application/gzip",
            "md" to "text/markdown",
            "json" to "application/json",
            "xml" to "text/xml",
            "kt" to "text/plain",
            "java" to "text/x-java-source",
            "py" to "text/x-python",
            "sh" to "application/x-sh",
            "webp" to "image/webp",
            "heic" to "image/heic",
            "mkv" to "video/x-matroska",
            "flac" to "audio/flac",
            "m4a" to "audio/mp4",
            "ogg" to "audio/ogg"
        )
    }
}

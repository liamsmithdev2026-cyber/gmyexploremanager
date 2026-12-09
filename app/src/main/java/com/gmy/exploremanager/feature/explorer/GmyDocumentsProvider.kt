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
import android.util.Size
import android.webkit.MimeTypeMap
import com.gmy.exploremanager.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.ArrayDeque

/**
 * Storage Access Framework (SAF) DocumentsProvider implementation.
 *
 * Exposes internal storage and mounted removable volumes (SD / USB OTG)
 * so GMY文件管理 always appears in the system "打开文档" (DocumentsUI) drawer
 * across ACTION_OPEN_DOCUMENT, ACTION_OPEN_DOCUMENT_TREE, ACTION_CREATE_DOCUMENT,
 * and ACTION_GET_CONTENT.
 */
class GmyDocumentsProvider : DocumentsProvider() {

    private data class ExposedRoot(
        val rootId: String,
        val directory: File,
        val title: String,
        val summary: String?,
        val documentDisplayName: String
    )

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val ctx = context ?: return result
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val appIcon = ctx.applicationInfo.icon.takeIf { it != 0 } ?: R.drawable.ic_cat_document

        val roots = getExposedRoots(ctx, appTitle)
        for (root in roots) {
            val docId = canonicalPathOrAbs(root.directory)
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
                        Root.FLAG_SUPPORTS_SEARCH
                )
                add(Root.COLUMN_ICON, appIcon)
                add(Root.COLUMN_TITLE, root.title)
                add(Root.COLUMN_SUMMARY, root.summary)
                add(Root.COLUMN_DOCUMENT_ID, docId)
                add(Root.COLUMN_AVAILABLE_BYTES, usableBytes)
                add(Root.COLUMN_CAPACITY_BYTES, totalBytes)
            }
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val file = resolveDocumentFile(documentId)
        val matchingRoot = findMatchingRoot(file)
        includeFile(result, file, matchingRoot)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val parent = resolveDocumentFile(parentDocumentId)
        if (!parent.isDirectory) {
            throw FileNotFoundException("Not a directory: $parentDocumentId")
        }

        val children = runCatching { parent.listFiles() }.getOrNull()
        if (children != null) {
            val sorted = children.sortedWith(
                compareByDescending<File> { it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
            for (child in sorted) {
                includeFile(result, child, rootInfo = null)
            }
        }

        context?.let { ctx ->
            val notifyUri = DocumentsContract.buildChildDocumentsUri(
                authority(ctx),
                canonicalPathOrAbs(parent)
            )
            result.setNotificationUri(ctx.contentResolver, notifyUri)
        }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = resolveDocumentFile(documentId)
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?
    ): AssetFileDescriptor? {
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
        val parent = resolveDocumentFile(parentDocumentId)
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
        val target = resolveDocumentFile(documentId)
        if (findMatchingRoot(target) != null) {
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
        val target = resolveDocumentFile(documentId)
        if (findMatchingRoot(target) != null) {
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
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val root = getExposedRoots(ctx, appTitle).firstOrNull { it.rootId == rootId }
            ?: return result

        val needle = query.trim()
        if (needle.isEmpty()) return result

        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root.directory to 0)
        var visited = 0
        var matches = 0

        while (queue.isNotEmpty() && visited < SEARCH_MAX_VISITED && matches < SEARCH_MAX_RESULTS) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                visited++
                if (child.name.startsWith(".")) continue
                if (child.name.contains(needle, ignoreCase = true)) {
                    includeFile(result, child, rootInfo = null)
                    matches++
                    if (matches >= SEARCH_MAX_RESULTS) break
                }
                if (child.isDirectory && depth < SEARCH_MAX_DEPTH) {
                    queue.add(child to (depth + 1))
                }
                if (visited >= SEARCH_MAX_VISITED) break
            }
        }
        return result
    }

    override fun getDocumentType(documentId: String): String {
        val file = resolveDocumentFile(documentId)
        return if (file.isDirectory) Document.MIME_TYPE_DIR else resolveMimeType(file)
    }

    private fun includeFile(cursor: MatrixCursor, file: File, rootInfo: ExposedRoot?) {
        var flags = 0
        val writable = runCatching { file.canWrite() }.getOrDefault(false)
        if (file.isDirectory) {
            if (writable) {
                flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
            }
        } else if (writable) {
            flags = flags or Document.FLAG_SUPPORTS_WRITE
        }
        if (rootInfo == null && writable) {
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

        val displayName = rootInfo?.documentDisplayName ?: file.name
        val docId = canonicalPathOrAbs(file)
        val lastModified = runCatching { file.lastModified() }.getOrDefault(0L)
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
                documentDisplayName = "内部存储"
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

    private fun findMatchingRoot(file: File): ExposedRoot? {
        val ctx = context ?: return null
        val appTitle = runCatching { ctx.getString(R.string.app_name) }.getOrDefault("GMY文件管理")
        val targetPath = canonicalPathOrAbs(file)
        return getExposedRoots(ctx, appTitle).firstOrNull {
            canonicalPathOrAbs(it.directory) == targetPath
        }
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
        private const val PRIMARY_ROOT_ID = "gmy_internal"
        private const val SEARCH_MAX_RESULTS = 50
        private const val SEARCH_MAX_VISITED = 4000
        private const val SEARCH_MAX_DEPTH = 6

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
            Document.COLUMN_SIZE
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

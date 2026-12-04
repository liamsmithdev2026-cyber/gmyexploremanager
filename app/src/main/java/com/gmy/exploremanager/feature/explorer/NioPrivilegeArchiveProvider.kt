package com.gmy.exploremanager.feature.explorer

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import androidx.annotation.Keep
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import rikka.shizuku.Shizuku
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 阶段六（步骤 23 ~ 25 / Prompt 23 ~ 25）完整实现：
 * MaterialFiles 底层 NIO.2 属性与软链接读取、Root/Shizuku 提权穿透 `/Android/data` 与 `/data/data`、
 * 以及 `.zip` / `.tar` / `.7z` / `.jar` 压缩包免解压虚拟目录树引擎 (NioPrivilegeArchiveProvider)
 */
data class NioPosixMetadata(
    val permissionsString: String, // 例如 "rwxr-xr-x" 或 "rw-rw----"
    val octalMode: String,         // 例如 "755" 或 "660"
    val isSymbolicLink: Boolean,
    val symlinkTarget: String? = null
)

data class ArchiveVirtualEntry(
    val entryPath: String,         // 包内完整路径，如 "folder/sub/readme.md"
    val name: String,              // 当前层级名称，如 "readme.md"
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val lastModified: Long,
    val childCount: Int = 0        // 目录直接子项数（如 "20 项"）
)

object NioPrivilegeArchiveProvider {

    /**
     * 步骤 23 (Prompt 23)：通过 Java NIO.2 `Files` API 读取文件/目录的 Unix `rwxr-xr-x` 权限位与软硬链接目标
     */
    fun readPosixMetadata(file: File): NioPosixMetadata {
        return runCatching {
            val actualFile = resolveAccessibleFile(file)
            val path = actualFile.toPath()
            val isSymlink = Files.isSymbolicLink(path)
            val linkTarget = if (isSymlink) {
                runCatching { Files.readSymbolicLink(path).toString() }.getOrNull()
            } else null

            val perms = runCatching {
                Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)
            }.getOrNull()

            if (perms != null) {
                val permStr = PosixFilePermissions.toString(perms)
                val octal = computeOctalFromPermString(permStr)
                NioPosixMetadata(
                    permissionsString = permStr,
                    octalMode = octal,
                    isSymbolicLink = isSymlink,
                    symlinkTarget = linkTarget
                )
            } else {
                fallbackFilePermissions(file, isSymlink, linkTarget)
            }
        }.getOrElse {
            fallbackFilePermissions(file, false, null)
        }
    }

    private fun fallbackFilePermissions(file: File, isSymlink: Boolean, target: String?): NioPosixMetadata {
        val r = if (file.canRead()) 'r' else '-'
        val w = if (file.canWrite()) 'w' else '-'
        val x = if (file.canExecute() || file.isDirectory) 'x' else '-'
        val permStr = "$r$w$x$r-$x---"
        return NioPosixMetadata(
            permissionsString = permStr,
            octalMode = computeOctalFromPermString(permStr),
            isSymbolicLink = isSymlink,
            symlinkTarget = target
        )
    }

    private fun computeOctalFromPermString(perm: String): String {
        if (perm.length < 9) return "644"
        fun tripletToDigit(s: String): Int {
            var v = 0
            if (s[0] == 'r') v += 4
            if (s[1] == 'w') v += 2
            if (s[2] == 'x' || s[2] == 's' || s[2] == 't') v += 1
            return v
        }
        val u = tripletToDigit(perm.substring(0, 3))
        val g = tripletToDigit(perm.substring(3, 6))
        val o = tripletToDigit(perm.substring(6, 9))
        return "$u$g$o"
    }

    private const val PREFS_SAF = "gmy_saf_tree_uris"
    @Volatile
    var lastPrivilegeDiag: String = ""
        private set

    @Volatile
    private var shizukuServiceBinder: IBinder? = null
    @Volatile
    private var shizukuBindDeferred: CompletableDeferred<IBinder?>? = null

    private val shizukuServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shizukuServiceBinder = service
            shizukuBindDeferred?.complete(service)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shizukuServiceBinder = null
        }
    }

    suspend fun ensureShizukuServiceBound(context: Context?): IBinder? {
        val current = shizukuServiceBinder
        if (current != null && current.pingBinder()) return current
        if (context == null || !isShizukuGranted()) return null

        val deferred = CompletableDeferred<IBinder?>()
        shizukuBindDeferred = deferred
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, GmyShizukuUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_fs")
            .debuggable(false)
            .version(1)

        val bindRequested = runCatching {
            withContext(Dispatchers.Main) {
                Shizuku.bindUserService(args, shizukuServiceConnection)
            }
            true
        }.onFailure { e ->
            lastPrivilegeDiag = "bindUserService 异常: ${e.message}"
        }.getOrDefault(false)

        if (!bindRequested) return null
        return withTimeoutOrNull(1800L) { deferred.await() }
    }

    private fun listViaShizukuUserService(binder: IBinder, dirPath: String): List<FileItem>? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(GmyShizukuUserService.DESCRIPTOR)
            data.writeString(dirPath)
            val ok = binder.transact(GmyShizukuUserService.TX_LIST_DIR, data, reply, 0)
            if (!ok) return null
            reply.readException()
            val count = reply.readInt()
            if (count < 0) return null
            val result = ArrayList<FileItem>(count)
            for (i in 0 until count) {
                val path = reply.readString() ?: continue
                val name = reply.readString() ?: continue
                val isDir = reply.readInt() == 1
                val size = reply.readLong()
                val mod = reply.readLong()
                result.add(
                    FileItem(
                        path = path,
                        name = name,
                        isDirectory = isDir,
                        sizeBytes = size,
                        lastModified = mod,
                        category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(File(path)),
                        childCount = 0
                    )
                )
            }
            result.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
        } catch (e: Throwable) {
            lastPrivilegeDiag = "Shizuku IPC 读取异常: ${e.message}"
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
    private val safUriCache = ConcurrentHashMap<String, String>()
    private val safDocIdCache = ConcurrentHashMap<String, Pair<Uri, String>>()
    private val stagedToOriginMap = ConcurrentHashMap<String, String>()

    /**
     * 判断路径是否属于 Android 11+ 受 Scoped Storage 保护的目录（如 `/Android/data`、`/Android/obb`、`/data`）
     * 注意：Android 11+ 上 `File("/storage/emulated/0/Android/data").listFiles()` 常返回空数组或仅含自身包名，不能仅靠 `!= null` 判断
     */
    fun isRestrictedAndroidPath(dir: File): Boolean {
        val p = stripIgnorableUnicode(dir.absolutePath).trimEnd('/')
        return p.contains("/Android/data") ||
            p.contains("/Android/obb") ||
            p.startsWith("/data/") ||
            p == "/data"
    }

    fun isAndroidDataOrObbRoot(dir: File): Boolean {
        val p = stripIgnorableUnicode(dir.absolutePath).trimEnd('/')
        return p.endsWith("/Android/data") || p.endsWith("/Android/obb")
    }

    /**
     * 步骤 24 (Prompt 24)：检测当前路径是否需要 Root / Shizuku 提权穿透
     */
    fun requiresPrivilegedAccess(dir: File): Boolean {
        if (isRestrictedAndroidPath(dir)) return true
        if (dir.canRead() && dir.listFiles() != null) return false
        val p = stripIgnorableUnicode(dir.absolutePath)
        return p.startsWith("/system") || !dir.canRead()
    }

    fun isShizukuAvailable(): Boolean {
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun isShizukuGranted(): Boolean {
        return runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestShizukuPermission(requestCode: Int = 1001): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    /**
     * Unicode 零宽字符集（f2fs/sdcardfs 内核 casefold 归一化时会自动忽略这些字符并解析到真实目录，
     * 但在 Java 层 `ExternalStorageProvider.shouldBlockDirectoryFromTree` 与 C++ `FuseDaemon.cpp` `is_bpf_backing_path` 校验时可绕过拦截）
     */
    private val IGNORABLE_UNICODE_CHARS = charArrayOf(
        '\u200b', '\u200c', '\u200d', '\u00ad', '\ufeff', '\u2060', '\u180e', '\u034f', '\ufe0f', '\u200e', '\u200f'
    )

    fun stripIgnorableUnicode(input: String): String {
        var found = false
        for (i in 0 until input.length) {
            val ch = input[i]
            if (ch == '\u200b' || ch == '\u200c' || ch == '\u200d' ||
                ch == '\u00ad' || ch == '\ufeff' || ch == '\u2060' ||
                ch == '\u180e' || ch == '\u034f' || ch == '\ufe0f' ||
                ch == '\u200e' || ch == '\u200f'
            ) {
                found = true
                break
            }
        }
        if (!found) return input
        val sb = StringBuilder(input.length)
        for (i in 0 until input.length) {
            val ch = input[i]
            if (ch != '\u200b' && ch != '\u200c' && ch != '\u200d' &&
                ch != '\u00ad' && ch != '\ufeff' && ch != '\u2060' &&
                ch != '\u180e' && ch != '\u034f' && ch != '\ufe0f' &&
                ch != '\u200e' && ch != '\u200f'
            ) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun cleanDisplayPath(path: String): String = stripIgnorableUnicode(path)

    /**
     * 提取用户已持久化的 SAF Tree URI 中的精确 `Android` 目录段（例如 `"Android\u200b"`），
     * 确保通过 FUSE 访问 `/storage/emulated/0/Android\u200b/...` 时，
     * AOSP `ExternalStorageProvider.getDocumentUri` -> `FileSystemProvider.isChildDocument(parentDocId, docId)`
     * 中的 `FileUtils.contains("/storage/emulated/0/Android\u200b", path)` 100% 匹配返回 `true`！
     */
    private fun getGrantedAndroidRawSegment(context: Context?): String {
        if (context == null) return "\u200bAndroid"
        val persisted = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri }
        }.getOrDefault(emptyList())
        for (uri in persisted) {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: continue
            if (docId.startsWith("primary:")) {
                val rawRel = docId.removePrefix("primary:").trim('/')
                val firstSeg = rawRel.substringBefore('/')
                if (stripIgnorableUnicode(firstSeg).equals("Android", ignoreCase = true)) {
                    return firstSeg
                }
            }
        }
        return "\u200bAndroid"
    }

    /**
     * 将可能位于 `/Android/data` 或 `/Android/obb` 下的普通 `File` 解析为底层可读的零宽穿透 `File`
     */
    fun resolveAccessibleFile(file: File, context: Context? = null): File {
        if (runCatching { file.exists() && file.canRead() }.getOrDefault(false)) return file
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val cleanAbs = stripIgnorableUnicode(file.absolutePath.trimEnd('/'))
        if (!cleanAbs.startsWith("$storageRoot/Android/")) return file

        val androidSeg = getGrantedAndroidRawSegment(context)
        val rel = cleanAbs.removePrefix("$storageRoot/")
        val pkgCrossVariants = buildList {
            if (rel.startsWith("Android/data/") || rel.startsWith("Android/obb/")) {
                val parts = rel.split('/')
                if (parts.size >= 3) {
                    val baseType = parts[1] // data or obb
                    val pkg = parts[2]
                    val tail = if (parts.size > 3) "/" + parts.drop(3).joinToString("/") else ""
                    val tailZwb = if (parts.size > 3) "/" + parts.drop(3).joinToString("/") { "$it\u200b" } else ""
                    // 优先级最高：保留字面量 Android/data/ 以跨越 Linux VFS 挂载点，仅在包名与子目录名注入零宽字符
                    add(File(storageRoot, "Android/$baseType/$pkg\u200b$tail"))
                    add(File(storageRoot, "Android/$baseType/\u200b$pkg$tail"))
                    add(File(storageRoot, "Android/$baseType/\u200d$pkg$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkg\u200b$tailZwb"))
                    add(File(storageRoot, "Android/$baseType/$pkg$tailZwb"))
                }
            }
        }
        val candidates = pkgCrossVariants + listOf(
            File(storageRoot, rel.replaceFirst("Android/data", "$androidSeg/\u200ddata").replaceFirst("Android/obb", "$androidSeg/\u200dobb")),
            File(storageRoot, rel.replaceFirst("Android/", "$androidSeg/")),
            File(storageRoot, rel.replaceFirst("Android/data/", "$androidSeg/\u200ddata/\u200d").replaceFirst("Android/obb/", "$androidSeg/\u200dobb/\u200d")),
            File(storageRoot, rel.replaceFirst("Android/data", "$androidSeg/data\u200b").replaceFirst("Android/obb", "$androidSeg/obb\u200b")),
            File(storageRoot, rel.replaceFirst("Android/data", "Android/\u200ddata").replaceFirst("Android/obb", "Android/\u200dobb")),
            File(storageRoot, rel.replaceFirst("Android/data/", "Android/\u200ddata/\u200d").replaceFirst("Android/obb/", "Android/\u200dobb/\u200d")),
            file,
            File(storageRoot, rel)
        ).distinctBy { it.absolutePath }

        return candidates.firstOrNull {
            runCatching { it.exists() && it.canRead() }.getOrDefault(false)
        } ?: candidates.firstOrNull {
            runCatching { it.exists() }.getOrDefault(false)
        } ?: file
    }

    /**
     * 通道 0（f2fs `utf8_casefold` 零宽字符穿透 + SAF `primary:Android\u200b` 授权后 FUSE 联动直读）：
     *
     * 核心修复原理（基于 AOSP `ExternalStorageProvider.java` & `MediaProvider.java` & `FuseDaemon.cpp`）：
     * 1. 当用户在 SAF 授权界面点击【使用此文件夹】授予 `primary:Android\u200b` 权限后，
     *    `ExternalStorageProvider` 保存的 `parentDocId` 为 `"primary:Android\u200b"`，对应路径为 `"/storage/emulated/0/Android\u200b"`。
     * 2. 当通过 FUSE 读取子目录时，`MediaProvider.isUidAllowedAccessToDataOrObbPathForFuse(uid, path)` 会调用
     *    `ExternalStorageProvider.getDocumentUri(path)` -> `isChildDocument(parentDocId, docId)` ->
     *    `FileUtils.contains(File("/storage/emulated/0/Android\u200b"), File(path))`。
     * 3. 因此，FUSE 路径的首段必须使用与 SAF 授权完全一致的 `"Android\u200b"`（如 `/storage/emulated/0/Android\u200b/\u200ddata/<pkg>` 或
     *    `/storage/emulated/0/Android\u200b/data/<pkg>`），既绕过 C++ `FuseDaemon.cpp` 的 `is_bpf_backing_path`（避免 Linux DAC 02770 拦截），
     *    又让 `FileUtils.contains("/storage/emulated/0/Android\u200b", path)` 100% 返回 `true`，从而使 `shouldBypassFuseRestrictions` 返回 `true`
     *    并由 `FuseDaemon` 直接返回 lowerfs 下的全部子文件夹与文件！
     */
    fun listViaCasefoldZeroWidthBypass(dir: File, context: Context? = null): List<FileItem>? {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val cleanAbs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        if (!cleanAbs.startsWith("$storageRoot/Android/")) return null

        val isDataOrObbRoot = isAndroidDataOrObbRoot(dir)
        val persistedSafUri = if (context != null) getPersistedSafTreeUri(context, dir) else null
        val hasSafGrant = persistedSafUri != null
        val androidSeg = getGrantedAndroidRawSegment(context)
        val rel = cleanAbs.removePrefix("$storageRoot/")

        // 先触发一次 `Android\u200b` 等路径的 VFS lookup，确保 FuseDaemon NodeTracker 将父节点名称与 SAF 授权前缀对齐
        runCatching {
            File(storageRoot, androidSeg).exists()
            File(storageRoot, "$androidSeg/\u200ddata").exists()
            File(storageRoot, "$androidSeg/\u200bdata").exists()
            File(storageRoot, "$androidSeg/data\u200b").exists()
            File(storageRoot, "$androidSeg/data").exists()
        }

        val candidateDirs = buildList {
            if (rel.startsWith("Android/data/") || rel.startsWith("Android/obb/")) {
                val parts = rel.split('/')
                if (parts.size >= 3) {
                    val baseType = parts[1]
                    val pkg = parts[2]
                    val tail = if (parts.size > 3) "/" + parts.drop(3).joinToString("/") else ""
                    val tailZwb = if (parts.size > 3) "/" + parts.drop(3).joinToString("/") { "$it\u200b" } else ""
                    if (hasSafGrant) {
                        // 若已授予 Android* SAF 权限，优先构造严格以 androidSeg 开头且带零宽字符的组合，满足 MediaProvider FileUtils.contains()
                        add(File(storageRoot, "$androidSeg/\u200d$baseType/$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/\u200b$baseType/$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/\u200b$baseType/\u200b$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/\u200b$baseType/$pkg\u200b$tail"))
                        add(File(storageRoot, "$androidSeg/$baseType\u200b/$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/$baseType/$pkg\u200b$tail"))
                        add(File(storageRoot, "$androidSeg/$baseType/\u200d$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/$baseType/\u200b$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/\u200d$baseType/\u200d$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/$baseType/$pkg$tail"))
                        add(File(storageRoot, "$androidSeg/\u200d$baseType/$pkg\u200b$tailZwb"))
                    }
                    // 保留字面量 Android/data/ 以跨越 Linux 内核 VFS bind-mount 挂载点，仅在包名与子目录名注入零宽字符
                    val pkgMidZws = pkg.replaceFirst(".", "\u200b.")
                    val pkgLastZws = pkg.replace(".", ".\u200b")
                    add(File(storageRoot, "Android\u200b/$baseType/$pkg$tail"))
                    add(File(storageRoot, "Android\u200b/\u200d$baseType/$pkg$tail"))
                    add(File(storageRoot, "Android\u200b/$baseType/$pkg\u200b$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkgMidZws$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkgLastZws$tail"))
                    add(File(storageRoot, "$androidSeg/$baseType/$pkgMidZws$tail"))
                    add(File(storageRoot, "Android/\u200b$baseType/$pkg$tail"))
                    add(File(storageRoot, "Android/\u200b$baseType/\u200b$pkg$tail"))
                    add(File(storageRoot, "Android/\u200b$baseType/$pkg\u200b$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkg\u200b$tail"))
                    add(File(storageRoot, "Android/$baseType/\u200b$pkg$tail"))
                    add(File(storageRoot, "Android/$baseType/\u200d$pkg$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkg\u200c$tail"))
                    add(File(storageRoot, "Android/$baseType/$pkg\u200b$tailZwb"))
                    add(File(storageRoot, "Android/$baseType/$pkg$tailZwb"))
                }
            }
            if (isDataOrObbRoot) {
                val baseType = if (rel.endsWith("obb", ignoreCase = true)) "obb" else "data"
                add(File(storageRoot, "$androidSeg/\u200d$baseType"))
                add(File(storageRoot, "$androidSeg/$baseType\u200b"))
                add(File(storageRoot, "$androidSeg/\u200b$baseType"))
                add(File(storageRoot, "$androidSeg/$baseType\u200d"))
                add(File(storageRoot, "$androidSeg/\u200c$baseType"))
                add(File(storageRoot, "$androidSeg/$baseType\u200c"))
                add(File(storageRoot, "$androidSeg/$baseType\u2060"))
                add(File(storageRoot, "$androidSeg/$baseType\ufeff"))
                add(File(storageRoot, "$androidSeg/$baseType\u00ad"))
                add(File(storageRoot, "$androidSeg/$baseType\u034f"))
                add(File(storageRoot, "$androidSeg/${baseType.first()}\u200b${baseType.drop(1)}"))
                add(File(storageRoot, "$androidSeg/$baseType"))
                add(File(storageRoot, "\u200dAndroid/\u200d$baseType"))
                add(File(storageRoot, "And\u200broid/\u200d$baseType"))
            }
            // 严格对齐 SAF 授权前缀的通用零宽路径
            add(
                File(
                    storageRoot,
                    rel.replaceFirst("Android/data", "$androidSeg/\u200ddata")
                        .replaceFirst("Android/obb", "$androidSeg/\u200dobb")
                )
            )
            add(
                File(
                    storageRoot,
                    rel.replaceFirst("Android/", "$androidSeg/")
                )
            )
            if (rel.startsWith("Android/data/") || rel.startsWith("Android/obb/")) {
                add(
                    File(
                        storageRoot,
                        rel.replaceFirst("Android/data/", "$androidSeg/\u200ddata/\u200d")
                            .replaceFirst("Android/obb/", "$androidSeg/\u200dobb/\u200d")
                    )
                )
                add(
                    File(
                        storageRoot,
                        rel.replaceFirst("Android/data/", "$androidSeg/data\u200b/")
                            .replaceFirst("Android/obb/", "$androidSeg/obb\u200b/")
                    )
                )
                add(
                    File(
                        storageRoot,
                        rel.replaceFirst("Android/data/", "$androidSeg/data/\u200d")
                            .replaceFirst("Android/obb/", "$androidSeg/obb/\u200d")
                    )
                )
            }
            // 通用 f2fs casefold 零宽穿透变体
            add(
                File(
                    storageRoot,
                    rel.replaceFirst("Android/data", "Android/\u200ddata")
                        .replaceFirst("Android/obb", "Android/\u200dobb")
                )
            )
            if (rel.startsWith("Android/data/") || rel.startsWith("Android/obb/")) {
                add(
                    File(
                        storageRoot,
                        rel.replaceFirst("Android/data/", "Android/\u200ddata/\u200d")
                            .replaceFirst("Android/obb/", "Android/\u200dobb/\u200d")
                    )
                )
                add(
                    File(
                        storageRoot,
                        rel.replaceFirst("Android/data/", "\u200bAndroid/\u200ddata/\u200d")
                            .replaceFirst("Android/obb/", "\u200bAndroid/\u200dobb/\u200d")
                    )
                )
            }
            add(File(storageRoot, rel.replaceFirst("Android/", "\u200bAndroid/")))
            add(
                File(
                    storageRoot,
                    rel.replaceFirst("Android/data", "Android/data\u200b")
                        .replaceFirst("Android/obb", "Android/obb\u200b")
                )
            )
            add(
                File(
                    storageRoot,
                    rel.replaceFirst("Android/data", "An\u200bdroid/da\u200bta")
                        .replaceFirst("Android/obb", "An\u200bdroid/ob\u200bb")
                )
            )
            if (dir.absolutePath != cleanAbs) {
                add(dir)
            }
        }.distinctBy { it.absolutePath }

        val readableDirs = mutableListOf<File>()

        for (bypassDir in candidateDirs) {
            val rawChildren = runCatching { bypassDir.listFiles() }.getOrNull()
            if (rawChildren != null) {
                readableDirs.add(bypassDir)
                if (rawChildren.isNotEmpty()) {
                    return rawChildren.map { f ->
                        val cleanName = stripIgnorableUnicode(f.name)
                        val childBypassFile = File(bypassDir, f.name)
                        val isDir = f.isDirectory
                        FileItem(
                            path = childBypassFile.absolutePath,
                            name = cleanName,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else f.length(),
                            lastModified = f.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                            category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(File(cleanAbs, cleanName)),
                            childCount = 0
                        )
                    }.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
                }
            }
        }

        // 若 Android/data(obb) 根目录的 readdir 在 Android 15~17 FUSE 下返回空，但已获得 SAF 授权，则枚举已安装应用包探测真实存在的目录
        if (isDataOrObbRoot && hasSafGrant && context != null) {
            val probedPackages = probeInstalledAppsUnderDataViaFuse(
                context = context,
                cleanDataRoot = cleanAbs,
                androidSeg = androidSeg
            )
            if (probedPackages.isNotEmpty()) {
                return probedPackages
            }
        }

        // 若包内部子目录 readdir 返回空，通过常见子目录 exists() 探测真实存在的子目录
        if (!isDataOrObbRoot) {
            val probeNames = listOf(
                "files", "cache", "databases", "shared_prefs", "code_cache",
                "no_backup", "app_webview", "Download", "MicroMsg", "Tencent", "Telegram", "logs"
            )
            val discovered = LinkedHashMap<String, FileItem>()
            for (bDir in (readableDirs + candidateDirs.take(6)).distinctBy { it.absolutePath }) {
                for (name in probeNames) {
                    if (discovered.containsKey(name)) continue
                    val cands = listOf(
                        File(bDir, name),
                        File(bDir, "$name\u200b"),
                        File(bDir, "\u200d$name")
                    )
                    val hit = cands.firstOrNull { runCatching { it.exists() }.getOrDefault(false) }
                    if (hit != null) {
                        val isDir = runCatching { hit.isDirectory }.getOrDefault(true)
                        val subCount = runCatching { hit.list()?.size ?: 0 }.getOrDefault(0)
                        discovered[name] = FileItem(
                            path = hit.absolutePath,
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else runCatching { hit.length() }.getOrDefault(0L),
                            lastModified = runCatching { hit.lastModified() }.getOrDefault(0L).takeIf { it > 0L } ?: System.currentTimeMillis(),
                            category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(File(cleanAbs, name)),
                            childCount = subCount
                        )
                    }
                }
            }
            if (discovered.isNotEmpty()) {
                return discovered.values.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
        }
        return null
    }

    /**
     * 当持有 SAF 授权但 `/Android/data` 根目录的 readdir 被 FUSE / ExternalStorageProvider 隐藏时，
     * 结合 PackageManager 已安装应用包名，逐包通过 FUSE 零宽路径 `exists()` 探测真实存在于磁盘上的包名目录。
     */
    private fun probeInstalledAppsUnderDataViaFuse(
        context: Context,
        cleanDataRoot: String,
        androidSeg: String
    ): List<FileItem> {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val baseType = if (cleanDataRoot.endsWith("/obb", ignoreCase = true)) "obb" else "data"
        val pm = context.packageManager
        val allPkgs = runCatching {
            pm.getInstalledApplications(0).map { it.packageName }.distinct()
        }.getOrDefault(emptyList())
        if (allPkgs.isEmpty()) return emptyList()

        val found = ArrayList<FileItem>()
        for (pkg in allPkgs) {
            val candidates = listOf(
                File(storageRoot, "$androidSeg/\u200d$baseType/$pkg"),
                File(storageRoot, "$androidSeg/$baseType\u200b/$pkg"),
                File(storageRoot, "$androidSeg/$baseType/$pkg\u200b"),
                File(storageRoot, "$androidSeg/$baseType/$pkg"),
                File(storageRoot, "Android/$baseType/$pkg\u200b"),
                File(storageRoot, "Android/$baseType/\u200b$pkg")
            )
            val hit = candidates.firstOrNull { runCatching { it.exists() && it.isDirectory }.getOrDefault(false) }
            if (hit != null) {
                val mtime = runCatching { hit.lastModified() }.getOrDefault(0L).takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                found.add(
                    FileItem(
                        path = "$cleanDataRoot/$pkg",
                        name = pkg,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModified = mtime,
                        category = StorageCategory.OTHER,
                        childCount = 0
                    )
                )
            }
        }
        return found.sortedBy { it.name.lowercase() }
    }

    /**
     * 检测某个 `/Android/data/<pkg>` 目录在磁盘上是否真实存在子目录（如 `files` 或 `cache`），
     * 用于区分“该应用目录本身真的是空目录 (0文件)”与“父级 Android 授权被系统拦截需要单独对该包名目录授权”！
     */
    fun hasKnownSubdirsOnDisk(dir: File, context: Context? = null): Boolean {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val cleanAbs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        if (!cleanAbs.startsWith("$storageRoot/Android/")) return false
        val androidSeg = getGrantedAndroidRawSegment(context)
        val rel = cleanAbs.removePrefix("$storageRoot/")
        val bases = listOf(
            File(storageRoot, rel),
            File(storageRoot, rel.replaceFirst("Android/", "$androidSeg/")),
            File(storageRoot, rel.replaceFirst("Android/data", "$androidSeg/data​").replaceFirst("Android/obb", "$androidSeg/obb​")),
            File(storageRoot, rel.replaceFirst("Android/data", "Android/data​").replaceFirst("Android/obb", "Android/obb​"))
        ).distinctBy { it.absolutePath }
        val testNames = listOf("files", "cache", "databases", "shared_prefs", "no_backup", "code_cache")
        for (b in bases) {
            for (name in testNames) {
                if (runCatching { File(b, name).exists() || File(b, "$name​").exists() }.getOrDefault(false)) {
                    return true
                }
            }
        }
        return false
    }

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    const val MT_ANDROID_TREE_DOC_ID = "primary:\u200bAndroid"
    const val TRAIL_ZWS_ANDROID_TREE_DOC_ID = "primary:Android\u200b"
    const val PLAIN_ANDROID_TREE_DOC_ID = "primary:Android"
    private const val GOOGLE_DOCUMENTS_UI_PKG = "com.google.android.documentsui"

    /**
     * 构造与 MT 管理器完全一致的 Android 11~17 SAF (`ACTION_OPEN_DOCUMENT_TREE`) 授权 Intent：
     * 1. `EXTRA_INITIAL_URI` 默认使用 `DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:\u200bAndroid")`，支持切换尾零宽/无零宽版本；
     * 2. 若设备存在 `com.google.android.documentsui`，显式 `setPackage("com.google.android.documentsui")`；
     * 3. 附带 `FLAG_GRANT_READ_URI_PERMISSION | FLAG_GRANT_WRITE_URI_PERMISSION | FLAG_GRANT_PERSISTABLE_URI_PERMISSION | FLAG_GRANT_PREFIX_URI_PERMISSION` (`0xc3`)。
     */
    fun createSafDirectoryIntent(
        context: Context,
        targetDir: File,
        preferSingleSubdir: Boolean = false,
        androidTreeDocIdOverride: String = MT_ANDROID_TREE_DOC_ID
    ): Intent {
        val initialUri = buildSafInitialUri(targetDir, preferSingleSubdir, androidTreeDocIdOverride)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
            }
            putExtra("android.content.extra.SHOW_ADVANCED", true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        val pm = context.packageManager
        val hasGoogleDocumentsUi = runCatching {
            pm.getPackageInfo(GOOGLE_DOCUMENTS_UI_PKG, 0)
            true
        }.getOrDefault(false)
        if (hasGoogleDocumentsUi) {
            val probe = Intent(intent).setPackage(GOOGLE_DOCUMENTS_UI_PKG)
            val resolved = probe.resolveActivityInfo(pm, 0)
            if (resolved != null && resolved.exported) {
                intent.setPackage(GOOGLE_DOCUMENTS_UI_PKG)
            }
        }
        return intent
    }

    fun buildSafInitialUri(
        targetDir: File,
        preferSingleSubdir: Boolean = false,
        androidTreeDocIdOverride: String = MT_ANDROID_TREE_DOC_ID
    ): Uri {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val abs = stripIgnorableUnicode(targetDir.absolutePath.trimEnd('/'))
        val rawRel = if (abs.startsWith(storageRoot)) {
            abs.removePrefix(storageRoot).trim('/')
        } else {
            "Android"
        }
        val isAndroidHierarchy = rawRel.equals("Android", ignoreCase = true) ||
            rawRel.startsWith("Android/", ignoreCase = true)

        if (!isAndroidHierarchy) {
            val docId = if (rawRel.isEmpty()) "primary:" else "primary:$rawRel"
            return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, docId)
        }

        if (preferSingleSubdir && (rawRel.startsWith("Android/data/", ignoreCase = true) || rawRel.startsWith("Android/obb/", ignoreCase = true))) {
            val parts = rawRel.split('/').filter { it.isNotEmpty() }
            if (parts.size >= 3) {
                val baseType = parts[1].lowercase()
                val pkg = parts[2]
                val tail = if (parts.size > 3) "/" + parts.drop(3).joinToString("/") else ""
                val pkgDocId = "$androidTreeDocIdOverride/$baseType/$pkg$tail"
                return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, pkgDocId)
            }
        }

        return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, androidTreeDocIdOverride)
    }

    /**
     * 应急免 Root 通道：直接拉起 Android 系统内置“文件”(DocumentsUI FilesActivity) 打开 `Android/data`（系统自带文件应用拥有平台白名单）
     */
    fun openSystemDocumentsUiForAndroidData(context: Context, targetDir: File): Boolean {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val cleanAbs = stripIgnorableUnicode(targetDir.absolutePath.trimEnd('/'))
        val rawRel = cleanAbs.removePrefix(storageRoot).trim('/').ifEmpty { "Android/data" }
        val docUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:$rawRel"
        )
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setClassName("com.google.android.documentsui", "com.android.documentsui.files.FilesActivity")
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW).apply {
                setClassName("com.android.documentsui", "com.android.documentsui.files.FilesActivity")
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        val pm = context.packageManager
        val fallbackPkgs = listOf("com.google.android.documentsui", "com.android.documentsui")
        for (pkg in fallbackPkgs) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null && runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    fun clearSavedSafGrants(context: Context) {
        safUriCache.clear()
        safDocIdCache.clear()
        context.getSharedPreferences(PREFS_SAF, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun isRootCurrentlyAvailable(): Boolean = isRootCurrentlyAvailableFast()

    /**
     * 自动查找设备上的「一键提权」或「Shizuku」应用启动 Intent，供 Android 17 一键直达授权
     */
    fun findShizukuOrOneClickAppIntent(context: Context): Intent? {
        val pm = context.packageManager
        val knownPkgs = listOf(
            "moe.shizuku.privileged.api",
            "rikka.shizuku.manager",
            "com.rosan.dhizuku",
            "com.byyoung.setting",
            "com.yijian.tiquan"
        )
        for (pkg in knownPkgs) {
            pm.getLaunchIntentForPackage(pkg)?.let { return it }
        }
        return runCatching {
            val installed = pm.getInstalledApplications(0)
            for (app in installed) {
                val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault("")
                if (label.contains("一键提权", ignoreCase = true) ||
                    label.contains("Shizuku", ignoreCase = true) ||
                    label.contains("提权", ignoreCase = true)
                ) {
                    pm.getLaunchIntentForPackage(app.packageName)?.let { return@runCatching it }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * 安全防卡死 Root 检测（最多等待 1.8 秒，超时立即强杀子进程，绝不阻塞主线程或卡住授权按钮）
     */
    fun isRootCurrentlyAvailableFast(): Boolean {
        return runCatching {
            val proc = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val finished = proc.waitFor(1800L, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@runCatching false
            }
            val out = proc.inputStream.bufferedReader().readText()
            proc.exitValue() == 0 && out.contains("uid=0")
        }.getOrDefault(false)
    }

    /**
     * 通过 Shizuku.newProcess 反射直接以 shell (uid=2000) 执行 `ls -la` 极速读取 Android/data（与 MT 管理器同款高速通道）
     */
    fun runShizukuShellCommandFast(cmd: String, timeoutMs: Long = 2200L): String? {
        if (!isShizukuGranted()) return null
        return runCatching {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            m.isAccessible = true
            val proc = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process ?: return@runCatching null
            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@runCatching null
            }
            val text = proc.inputStream.bufferedReader().readText()
            if (proc.exitValue() == 0) text else null
        }.getOrNull()
    }


    fun saveSafTreeUri(context: Context, targetDir: File, treeUri: Uri, grantedFlags: Int = 0) {
        val takeFlags = (grantedFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            .let { if (it == 0) Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else it }
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
        }.onFailure {
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val actualScopeKey = resolveScopePathFromTreeUri(treeUri) ?: normalizeSafScopeKey(targetDir)
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        safUriCache.clear()
        safDocIdCache.clear()
        if (rootDocId != null) {
            safDocIdCache[actualScopeKey] = treeUri to rootDocId
        }
        context.getSharedPreferences(PREFS_SAF, Context.MODE_PRIVATE)
            .edit()
            .putString(actualScopeKey, treeUri.toString())
            .apply()
    }

    private fun resolveScopePathFromTreeUri(treeUri: Uri): String? {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        if (!docId.startsWith("primary:")) return null
        val rel = stripIgnorableUnicode(docId.removePrefix("primary:")).trim('/')
        return if (rel.isEmpty()) storageRoot else "$storageRoot/$rel"
    }

    /**
     * 检查是否已经针对具体应用包目录（如 `/storage/emulated/0/Android/data/<pkg>`）拥有专属包级 SAF Tree 授权
     */
    fun hasPackageSpecificSafGrant(context: Context, dir: File): Boolean {
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val abs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        val persistedUris = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri }
        }.getOrDefault(emptyList())
        for (uri in persistedUris) {
            val scopePath = resolveScopePathFromTreeUri(uri) ?: continue
            if ((abs == scopePath || abs.startsWith("$scopePath/")) &&
                (scopePath.contains("/Android/data/") || scopePath.contains("/Android/obb/"))
            ) {
                return true
            }
        }
        return false
    }

    fun getPersistedSafTreeUri(context: Context, dir: File): Uri? {
        val abs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        val persistedUris = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri }
        }.getOrDefault(emptyList())

        var bestScope: String? = null
        var bestUri: Uri? = null

        // 优先匹配最深层（例如包级 `Android/data/<pkg>` 优先于父级 `Android`）；同深度优先选择 `primary:\u200bAndroid`
        for (uri in persistedUris) {
            val scopePath = resolveScopePathFromTreeUri(uri) ?: continue
            if (abs == scopePath || abs.startsWith("$scopePath/")) {
                val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrDefault("")
                val bestDocId = bestUri?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrDefault("") }.orEmpty()
                val betterDepth = bestScope == null || scopePath.length > bestScope.length
                val sameDepthPreferMtPrefix = bestScope != null && scopePath.length == bestScope.length &&
                    docId.startsWith(MT_ANDROID_TREE_DOC_ID) && !bestDocId.startsWith(MT_ANDROID_TREE_DOC_ID)
                if (betterDepth || sameDepthPreferMtPrefix) {
                    bestScope = scopePath
                    bestUri = uri
                }
            }
        }
        if (bestUri != null) return bestUri

        val prefs = context.getSharedPreferences(PREFS_SAF, Context.MODE_PRIVATE)
        for ((scopePath, value) in prefs.all) {
            val uriStr = value as? String ?: continue
            val cleanScope = stripIgnorableUnicode(scopePath)
            if (abs == cleanScope || abs.startsWith("$cleanScope/")) {
                val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
                if (persistedUris.isEmpty() || persistedUris.any { it == uri }) {
                    if (bestScope == null || cleanScope.length > bestScope.length) {
                        bestScope = cleanScope
                        bestUri = uri
                    }
                }
            }
        }
        return bestUri
    }

    private fun normalizeSafScopeKey(dir: File): String {
        return stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
    }

    private fun queryChildrenForDocId(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        targetDocId: String,
        cleanParentAbsPath: String
    ): List<FileItem>? {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, targetDocId)
        return try {
            val cursor = resolver.query(childrenUri, projection, null, null, null)
            if (cursor == null) {
                Log.e("GMY_SAF", "子目录 query 返回 null: targetDocId=$targetDocId, childrenUri=$childrenUri")
                return null
            }
            val items = mutableListOf<FileItem>()
            cursor.use { c ->
                Log.e("GMY_SAF", "子目录 query 成功: targetDocId=$targetDocId, 返回条数=${c.count}")
                val idxId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val idxName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val idxMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val idxSize = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val idxMod = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (c.moveToNext()) {
                    val docId = if (idxId >= 0) c.getString(idxId) else null
                    val rawName = if (idxName >= 0) c.getString(idxName) else null
                    if (docId == null || rawName == null) continue
                    val name = stripIgnorableUnicode(rawName)
                    if (name.isEmpty()) continue
                    val mime = if (idxMime >= 0) c.getString(idxMime).orEmpty() else ""
                    val size = if (idxSize >= 0) c.getLong(idxSize) else 0L
                    val modified = if (idxMod >= 0) c.getLong(idxMod) else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val virtualPath = "${cleanParentAbsPath.trimEnd('/')}/$name"
                    val dotIdx = name.lastIndexOf('.')
                    val ext = if (!isDir && dotIdx > 0 && dotIdx < name.length - 1) {
                        name.substring(dotIdx + 1).lowercase()
                    } else ""
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    safUriCache[virtualPath] = docUri.toString()
                    safDocIdCache[virtualPath] = treeUri to docId

                    items.add(
                        FileItem(
                            path = virtualPath,
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else size,
                            lastModified = if (modified > 0L) modified else System.currentTimeMillis(),
                            extension = ext,
                            category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(File(virtualPath)),
                            childCount = 0
                        )
                    )
                }
            }
            items
        } catch (e: Exception) {
            Log.e("GMY_SAF", "子目录 query 异常: targetDocId=$targetDocId, childrenUri=$childrenUri", e)
            null
        }
    }

    private fun buildPreservedTreeDocId(rootDocId: String, subRel: String): String {
        val cleanSub = subRel.trim('/')
        return if (cleanSub.isEmpty()) rootDocId else "${rootDocId.trimEnd('/')}/$cleanSub"
    }

    private fun buildSafCandidateDocIds(rootDocId: String, relFromStorage: String): List<String> {
        val cleanRoot = stripIgnorableUnicode(rootDocId.substringAfter("primary:", "")).trim('/')
        val isAndroidTree = cleanRoot.equals("Android", ignoreCase = true)
        if (isAndroidTree) {
            val subPath = when {
                relFromStorage.equals("Android", ignoreCase = true) -> ""
                relFromStorage.startsWith("Android/", ignoreCase = true) ->
                    relFromStorage.substring("Android/".length).trim('/')
                else -> relFromStorage
            }
            if (subPath.isEmpty()) return listOf(rootDocId)
            val prefix = rootDocId.trimEnd('/')
            val candidates = linkedSetOf("$prefix/$subPath")
            val firstSeg = subPath.substringBefore('/')
            if (firstSeg.equals("data", ignoreCase = true) || firstSeg.equals("obb", ignoreCase = true)) {
                val rest = subPath.substringAfter('/', "")
                val tail = if (rest.isEmpty()) "" else "/$rest"
                candidates.add("$prefix/\u200d$firstSeg$tail")
                candidates.add("$prefix/$firstSeg\u200b$tail")
                candidates.add("$prefix/\u200b$firstSeg$tail")
            }
            return candidates.toList()
        }
        val subRel = when {
            relFromStorage == cleanRoot -> ""
            cleanRoot.isNotEmpty() && relFromStorage.startsWith("$cleanRoot/") ->
                relFromStorage.removePrefix("$cleanRoot/")
            cleanRoot.isEmpty() -> relFromStorage
            else -> ""
        }
        return listOf(buildPreservedTreeDocId(rootDocId, subRel))
    }

    private suspend fun listViaSafOpenDirFd(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        targetDocId: String,
        cleanAbs: String
    ): List<FileItem>? {
        val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId)
        val rawEntries = try {
            val pfd = resolver.openFileDescriptor(dirUri, "r")
                ?: resolver.openAssetFileDescriptor(dirUri, "r")?.parcelFileDescriptor
            if (pfd == null) {
                lastPrivilegeDiag = "openFileDescriptor 返回 null ($targetDocId)"
                Log.e("GMY_SAF", "openFileDescriptor 返回 null: targetDocId=$targetDocId, dirUri=$dirUri")
                null
            } else {
                pfd.use { opened ->
                    Log.e("GMY_SAF", "openFileDescriptor 成功: fd=${opened.fd}, targetDocId=$targetDocId, dirUri=$dirUri")
                    val entries = NativeDirFdReader.listDir(opened)
                    lastPrivilegeDiag = "openFd(${opened.fd}) -> ${entries.size} 项"
                    Log.e("GMY_SAF", "NativeDirFdReader 枚举完成: targetDocId=$targetDocId, 条数=${entries.size}")
                    entries
                }
            }
        } catch (t: Throwable) {
            lastPrivilegeDiag = "openFd/Native 异常($targetDocId): ${t.javaClass.simpleName}: ${t.message}"
            Log.e("GMY_SAF", "openFileDescriptor / NativeDirFdReader 异常: targetDocId=$targetDocId, dirUri=$dirUri", t)
            null
        } ?: return null

        safDocIdCache[cleanAbs] = treeUri to targetDocId
        if (rawEntries.isEmpty()) return emptyList()

        val enrichAll = rawEntries.size <= 100
        val metaSemaphore = Semaphore(20)
        val metaProj = arrayOf(
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val now = System.currentTimeMillis()
        val items = coroutineScope {
            rawEntries.map { entry ->
                async(Dispatchers.IO) {
                    val cleanName = stripIgnorableUnicode(entry.name).ifEmpty { entry.name }
                    val childDocId = "${targetDocId.trimEnd('/')}/${entry.name}"
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                    val virtualPath = "${cleanAbs.trimEnd('/')}/$cleanName"
                    safUriCache[virtualPath] = childUri.toString()
                    safDocIdCache[virtualPath] = treeUri to childDocId

                    var isDir = entry.isDirectory
                    var size = 0L
                    var modified = now
                    val needMetaQuery = enrichAll || entry.dType == 0 || entry.dType == 10
                    if (needMetaQuery) {
                        metaSemaphore.withPermit {
                            try {
                                resolver.query(childUri, metaProj, null, null, null)?.use { c ->
                                    if (c.moveToFirst()) {
                                        val idxMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                                        val idxSize = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                                        val idxMod = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                                        val mime = if (idxMime >= 0) c.getString(idxMime).orEmpty() else ""
                                        if (entry.dType == 0 || entry.dType == 10) {
                                            isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                                        }
                                        if (!isDir && idxSize >= 0) {
                                            size = c.getLong(idxSize)
                                        }
                                        if (idxMod >= 0) {
                                            val qMod = c.getLong(idxMod)
                                            if (qMod > 0L) modified = qMod
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            }
                        }
                    }

                    val dotIdx = cleanName.lastIndexOf('.')
                    val ext = if (!isDir && dotIdx > 0 && dotIdx < cleanName.length - 1) {
                        cleanName.substring(dotIdx + 1).lowercase()
                    } else ""

                    FileItem(
                        path = virtualPath,
                        name = cleanName,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else size,
                        lastModified = modified,
                        extension = ext,
                        category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(File(virtualPath)),
                        childCount = 0
                    )
                }
            }.awaitAll()
        }
        return items
            .distinctBy { it.path }
            .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun collectCandidatePackagesForDataProbe(context: Context): List<String> {
        val pm = context.packageManager
        val pkgs = linkedSetOf<String>()
        runCatching {
            pm.getInstalledPackages(0).forEach { pkgs.add(it.packageName) }
        }
        runCatching {
            pm.getInstalledApplications(0).forEach { pkgs.add(it.packageName) }
        }
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcherIntent, 0).forEach { info ->
                info.activityInfo?.packageName?.let { pkgs.add(it) }
            }
        }
        pkgs.addAll(
            listOf(
                "com.tencent.mm",
                "com.tencent.mobileqq",
                "com.tencent.tim",
                "ai.qwenlm.chat.android",
                "com.deepseek.chat",
                "com.larus.nova",
                "com.tencent.hunyuan.app.chat",
                "com.baidu.netdisk",
                "com.quark.browser",
                "tv.danmaku.bili",
                "com.bilibili.app.in",
                "org.telegram.messenger",
                "com.ss.android.ugc.aweme",
                "com.smile.gifmaker",
                "com.eg.android.AlipayGphone",
                "com.taobao.taobao",
                "com.jingdong.app.mall",
                "com.xingin.xhs",
                "cn.wps.moffice_eng",
                "com.alibaba.android.rimet",
                "com.ss.android.lark",
                "com.netease.cloudmusic",
                "com.tencent.qqmusic",
                "com.kugou.android",
                "com.coolapk.market",
                "com.xunlei.downloadprovider",
                "com.alicloud.databox"
            )
        )
        return pkgs.toList()
    }

    fun getAllMatchingPersistedSafTreeUris(context: Context, dir: File): List<Uri> {
        val abs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        val persistedUris = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri }
        }.getOrDefault(emptyList())

        val matched = mutableListOf<Pair<Int, Uri>>()
        for (uri in persistedUris) {
            val scopePath = resolveScopePathFromTreeUri(uri) ?: continue
            if (abs == scopePath || abs.startsWith("$scopePath/")) {
                val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrDefault("")
                val bonus = if (docId == MT_ANDROID_TREE_DOC_ID) 1 else 0
                matched.add((scopePath.length * 10 + bonus) to uri)
            }
        }
        val result = matched.sortedByDescending { it.first }.map { it.second }.distinct().toMutableList()
        if (result.isEmpty()) {
            getPersistedSafTreeUri(context, dir)?.let { result.add(it) }
        }
        return result
    }

    suspend fun listSafDirectory(context: Context, dir: File): List<FileItem>? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val cleanAbs = stripIgnorableUnicode(dir.absolutePath.trimEnd('/'))
        val relFromStorage = cleanAbs.removePrefix(storageRoot).trim('/')

        // 1. 收集所有覆盖当前目录的已持久化 SAF Tree URI（可能同时授权了 primary:\u200bAndroid / primary:Android\u200b / primary:Android）
        val matchingTreeUris = getAllMatchingPersistedSafTreeUris(context, dir)
        if (matchingTreeUris.isEmpty()) {
            Log.e("GMY_SAF", "未找到持久化 treeUri 授权: dir=$cleanAbs")
            return@withContext null
        }

        val primaryTreeUri = matchingTreeUris.first()
        return@withContext try {
            val isRootDataOrObb = isAndroidDataOrObbRoot(dir)

            // 2. 遍历所有已授权的 treeUri，优先尝试 SAF openFileDescriptor + NativeDirFdReader
            for (treeUri in matchingTreeUris) {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val candidateDocIds = buildSafCandidateDocIds(rootDocId, relFromStorage)
                Log.e("GMY_SAF", "尝试 treeUri=$treeUri, rootDocId=$rootDocId, dir=$cleanAbs, candidates=$candidateDocIds")
                for (candDocId in candidateDocIds) {
                    val fdItems = listViaSafOpenDirFd(resolver, treeUri, candDocId, cleanAbs)
                    if (fdItems != null) {
                        if (!isRootDataOrObb || fdItems.isNotEmpty()) {
                            return@withContext fdItems
                        }
                    }
                }
            }

            // 3. 遍历所有已授权的 treeUri 回退 SAF queryChildrenForDocId（仅当返回非空结果时采纳）
            for (treeUri in matchingTreeUris) {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val candidateDocIds = buildSafCandidateDocIds(rootDocId, relFromStorage)
                for (candDocId in candidateDocIds) {
                    val directItems = queryChildrenForDocId(resolver, treeUri, candDocId, cleanAbs)
                    if (!directItems.isNullOrEmpty()) {
                        safDocIdCache[cleanAbs] = treeUri to candDocId
                        return@withContext directItems.sortedWith(
                            compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() }
                        )
                    }
                }
            }

            // 4. 回退 FUSE + f2fs casefold 零宽穿透（包含包名中间插零宽与尾零宽变体）
            val fuseItems = listViaCasefoldZeroWidthBypass(dir, context)
            if (!fuseItems.isNullOrEmpty()) {
                return@withContext fuseItems
            }

            // 5. 若为 Android/data 或 Android/obb 根目录且上述通道被屏蔽，并发 SAF 单文档探测已安装/常见包名目录
            val treeUri = primaryTreeUri
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            if (isRootDataOrObb) {
                val baseType = if (cleanAbs.endsWith("/obb", ignoreCase = true)) "obb" else "data"
                val allPackages = collectCandidatePackagesForDataProbe(context)
                if (allPackages.isEmpty()) {
                    return@withContext emptyList<FileItem>()
                }

                val docIdBase = if (stripIgnorableUnicode(rootDocId.substringAfter("primary:", "")).trim('/').equals("Android", ignoreCase = true)) {
                    "${rootDocId.trimEnd('/')}/$baseType"
                } else {
                    rootDocId.trimEnd('/')
                }
                val semaphore = Semaphore(20)
                val proj = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                val probed = coroutineScope {
                    allPackages.map { pkgName ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val pkgDocId = "$docIdBase/$pkgName"
                                val pkgDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, pkgDocId)
                                var foundMod = 0L
                                val hit = runCatching {
                                    resolver.query(pkgDocUri, proj, null, null, null)?.use { cursor ->
                                        if (cursor.moveToFirst()) {
                                            val idxMod = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                                            if (idxMod >= 0) foundMod = cursor.getLong(idxMod)
                                            true
                                        } else false
                                    } == true
                                }.getOrDefault(false) || runCatching {
                                    resolver.openFileDescriptor(pkgDocUri, "r")?.use { true } == true
                                }.getOrDefault(false)
                                if (hit) {
                                    val childAbs = "$cleanAbs/$pkgName"
                                    safUriCache[childAbs] = pkgDocUri.toString()
                                    safDocIdCache[childAbs] = treeUri to pkgDocId
                                    FileItem(
                                        path = childAbs,
                                        name = pkgName,
                                        isDirectory = true,
                                        sizeBytes = 0L,
                                        lastModified = if (foundMod > 0L) foundMod else System.currentTimeMillis(),
                                        category = StorageCategory.OTHER,
                                        childCount = 0
                                    )
                                } else null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                Log.e("GMY_SAF", "Android/$baseType 并发探测成功数量: ${probed.size} / ${allPackages.size}")
                return@withContext probed.sortedBy { it.name.lowercase() }
            }
            null
        } catch (e: Exception) {
            Log.e("GMY_SAF", "listSafDirectory 异常: dir=$cleanAbs, treeUri=$primaryTreeUri", e)
            null
        }
    }

    /**
     * 解析或构造任意受限文件对应的 SAF Document Uri（严格沿用已授权 treeUri 的 rootDocId 前缀，例如 `primary:\u200bAndroid/...`）
     */
    fun resolveSafDocumentUri(context: Context, file: File): Uri? {
        val cleanAbs = stripIgnorableUnicode(file.absolutePath.trimEnd('/'))
        safUriCache[file.absolutePath]?.let { return runCatching { Uri.parse(it) }.getOrNull() }
        safUriCache[cleanAbs]?.let { return runCatching { Uri.parse(it) }.getOrNull() }
        safDocIdCache[cleanAbs]?.let { (treeUri, docId) ->
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        }
        val treeUri = getPersistedSafTreeUri(context, file) ?: return null
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val relFromStorage = cleanAbs.removePrefix(storageRoot).trim('/')
        val rootRelClean = stripIgnorableUnicode(rootDocId.substringAfter("primary:", "")).trim('/')
        val subRel = when {
            relFromStorage == rootRelClean -> ""
            rootRelClean.isNotEmpty() && relFromStorage.startsWith("$rootRelClean/") -> relFromStorage.removePrefix("$rootRelClean/")
            rootRelClean.isEmpty() -> relFromStorage
            else -> ""
        }
        val docId = buildPreservedTreeDocId(rootDocId, subRel)
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
    }

    /**
     * 6 路 Android/data SAF 与 File API 诊断探针：
     * 一次性测试已持久化 URI、SAF 单/双零宽、SAF 直查 QQ 子包、原生 File 零宽 listFiles() 及已安装包探测能力，
     * 同时打印到 Logcat (Tag = SAF_DIAG) 并返回可复制文本供弹窗展示。
     */
    fun runSafSixWayDiagnostic(context: Context): String {
        val sb = StringBuilder()
        val resolver = context.contentResolver

        // 1. 检视已持久化 URI
        val persistedList = runCatching { resolver.persistedUriPermissions }.getOrElse { e ->
            sb.appendLine("【1. 已持久化 URI】异常: ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }
        if (persistedList.isEmpty()) {
            sb.appendLine("【1. 已持久化 URI】0 条 (空)")
        } else {
            sb.appendLine("【1. 已持久化 URI】共 ${persistedList.size} 条:")
            persistedList.forEachIndexed { idx, perm ->
                sb.appendLine("  [$idx] r=${perm.isReadPermission}, w=${perm.isWritePermission}, uri=${perm.uri}")
            }
        }

        val treeUri = persistedList.firstOrNull {
            it.uri.toString().contains("%E2%80%8BAndroid")
        }?.uri ?: persistedList.firstOrNull()?.uri

        fun queryDocCount(docId: String): String {
            if (treeUri == null) return "跳过(无treeUri)"
            return try {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                val cursor = resolver.query(childrenUri, projection, null, null, null)
                if (cursor == null) {
                    "cursor=null"
                } else {
                    cursor.use { c -> "count=${c.count}" }
                }
            } catch (e: Exception) {
                "${e.javaClass.simpleName}: ${e.message}"
            }
        }

        // 2. 测试 A（SAF 查 data 根）
        sb.appendLine("【测试 A】SAF查data根 (primary:\\u200bAndroid/data): ${queryDocCount("primary:\u200bAndroid/data")}")

        // 3. 测试 B（SAF 双零宽查 data 根）
        sb.appendLine("【测试 B】SAF双零宽查data根 (primary:\\u200bAndroid/\\u200bdata): ${queryDocCount("primary:\u200bAndroid/\u200bdata")}")

        // 4. 测试 C（SAF 跳过根、直查 QQ 子包）
        val c1 = queryDocCount("primary:\u200bAndroid/data/com.tencent.mobileqq")
        val c2 = queryDocCount("primary:\u200bAndroid/\u200bdata/com.tencent.mobileqq")
        sb.appendLine("【测试 C】SAF直查QQ子包:")
        sb.appendLine("  C1 (\\u200bAndroid/data/qq): $c1")
        sb.appendLine("  C2 (\\u200bAndroid/\\u200bdata/qq): $c2")

        // 5. 测试 D（原生 File API 零宽直读）
        val filePaths = listOf(
            "/storage/emulated/0/\u200bAndroid/data" to "/\\u200bAndroid/data",
            "/storage/emulated/0/Android/\u200bdata" to "/Android/\\u200bdata",
            "/storage/emulated/0/\u200bAndroid/\u200bdata" to "/\\u200bAndroid/\\u200bdata",
            "/storage/emulated/0/\u200bAndroid/data/com.tencent.mobileqq" to "/\\u200bAndroid/data/qq",
            "/storage/emulated/0/Android\u200b/data/com.tencent.mobileqq" to "/Android\\u200b/data/qq",
            "/storage/emulated/0/Android/\u200bdata/com.tencent.mobileqq" to "/Android/\\u200bdata/qq",
            "/storage/emulated/0/\u200bAndroid/\u200bdata/com.tencent.mobileqq" to "/\\u200bAndroid/\\u200bdata/qq",
            "/storage/emulated/0/\u200bAndroid/data/com.tencent.mobileqq\u200b" to "/\\u200bAndroid/data/qq\\u200b",
            "/storage/emulated/0/Android/data/com.tencent.mobileqq\u200b" to "/Android/data/qq\\u200b",
            "/storage/emulated/0/Android/data/com\u200b.tencent.mobileqq" to "/Android/data/com\\u200b.qq",
            "/storage/emulated/0/\u200bAndroid/\u200ddata/com.tencent.mobileqq" to "/\\u200bAndroid/\\u200ddata/qq",
            "/storage/emulated/0/\u200bAndroid/data/com.tencent.mobileqq/Tencent/QQfile_recv" to "/\\u200bAndroid/data/qq/QQfile_recv"
        )
        sb.appendLine("【测试 D】原生 File.listFiles():")
        for ((rawPath, label) in filePaths) {
            val res = try {
                val arr = File(rawPath).listFiles()
                if (arr == null) "null" else "size=${arr.size}"
            } catch (e: Exception) {
                "${e.javaClass.simpleName}: ${e.message}"
            }
            sb.appendLine("  $label -> $res")
        }

        // 6. 测试 F（SAF openFileDescriptor + NativeDirFdReader 实测）
        fun testOpenFd(targetTree: Uri?, docId: String): String {
            if (targetTree == null) return "跳过(无treeUri)"
            return try {
                val docUri = DocumentsContract.buildDocumentUriUsingTree(targetTree, docId)
                val pfd = resolver.openFileDescriptor(docUri, "r")
                if (pfd == null) {
                    "pfd=null"
                } else {
                    pfd.use { opened ->
                        val entries = NativeDirFdReader.listDir(opened)
                        val sample = entries.take(3).joinToString(",") { it.name }
                        "fd=${opened.fd}, count=${entries.size} [$sample]"
                    }
                }
            } catch (t: Throwable) {
                "${t.javaClass.simpleName}: ${t.message}"
            }
        }
        sb.appendLine("【测试 F】SAF openFileDescriptor + NativeDirFdReader:")
        sb.appendLine("  F1 (\\u200bAndroid/data): ${testOpenFd(treeUri, "primary:\u200bAndroid/data")}")
        sb.appendLine("  F2 (\\u200bAndroid/data/qq): ${testOpenFd(treeUri, "primary:\u200bAndroid/data/com.tencent.mobileqq")}")
        sb.appendLine("  F3 (\\u200bAndroid/\\u200bdata/qq): ${testOpenFd(treeUri, "primary:\u200bAndroid/\u200bdata/com.tencent.mobileqq")}")
        sb.appendLine("  F4 (\\u200bAndroid/data/qq/QQfile_recv): ${testOpenFd(treeUri, "primary:\u200bAndroid/data/com.tencent.mobileqq/Tencent/QQfile_recv")}")
        val plainTree = persistedList.firstOrNull {
            runCatching { DocumentsContract.getTreeDocumentId(it.uri) == PLAIN_ANDROID_TREE_DOC_ID }.getOrDefault(false)
        }?.uri
        if (plainTree != null) {
            sb.appendLine("  F5 (无零宽 primary:Android/data/qq): ${testOpenFd(plainTree, "primary:Android/data/com.tencent.mobileqq")}")
        }
        val trailTree = persistedList.firstOrNull {
            runCatching { DocumentsContract.getTreeDocumentId(it.uri) == TRAIL_ZWS_ANDROID_TREE_DOC_ID }.getOrDefault(false)
        }?.uri
        if (trailTree != null) {
            sb.appendLine("  F6 (尾零宽 primary:Android\\u200b/data/qq): ${testOpenFd(trailTree, "primary:Android\u200b/data/com.tencent.mobileqq")}")
        }
        val activePicker = runCatching {
            val probeIntent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            context.packageManager.resolveActivity(probeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()
        sb.appendLine("  默认选择器: $activePicker")
        if (lastPrivilegeDiag.isNotBlank()) {
            sb.appendLine("【最近诊断】$lastPrivilegeDiag")
        }

        // 7. 测试 E（已安装包探测能力）
        val pkgSizeStr = try {
            context.packageManager.getInstalledPackages(0).size.toString()
        } catch (e: Exception) {
            "${e.javaClass.simpleName}: ${e.message}"
        }
        val hasQueryAll = runCatching {
            val perms = context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
            perms?.contains("android.permission.QUERY_ALL_PACKAGES") == true
        }.getOrDefault(false)
        sb.appendLine("【测试 E】installedPackages=$pkgSizeStr, Manifest声明QUERY_ALL_PACKAGES=$hasQueryAll")

        val report = sb.toString().trimEnd()
        Log.d("SAF_DIAG", "\n$report")
        return report
    }

    /**
     * 在受限目录或普通目录中创建新文件夹（支持 SAF `DocumentsContract.createDocument`、File.mkdirs 与 Root/Shizuku）
     */
    fun createDirectory(context: Context, parentDir: File, folderName: String): Boolean {
        val cleanParent = stripIgnorableUnicode(parentDir.absolutePath.trimEnd('/'))
        val targetDir = File(cleanParent, folderName)
        if (runCatching { targetDir.mkdirs() || targetDir.exists() }.getOrDefault(false)) {
            return true
        }
        val bypassParent = resolveAccessibleFile(parentDir, context)
        if (runCatching { File(bypassParent, folderName).mkdirs() }.getOrDefault(false)) {
            return true
        }
        val parentSafUri = resolveSafDocumentUri(context, parentDir)
        if (parentSafUri != null) {
            val createdUri = runCatching {
                DocumentsContract.createDocument(
                    context.contentResolver,
                    parentSafUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    folderName
                )
            }.getOrNull()
            if (createdUri != null) {
                safUriCache[targetDir.absolutePath] = createdUri.toString()
                return true
            }
        }
        val shellOut = executePrivilegedShell("mkdir -p '${targetDir.absolutePath}' && echo OK")
        return shellOut?.contains("OK") == true
    }

    /**
     * 重命名受限目录或普通目录中的文件/文件夹（支持 SAF `DocumentsContract.renameDocument`、File.renameTo 与 Root/Shizuku）
     */
    fun privilegedRename(context: Context, targetFile: File, newName: String): Boolean {
        val cleanTarget = stripIgnorableUnicode(targetFile.absolutePath.trimEnd('/'))
        val destFile = File(File(cleanTarget).parentFile, newName)
        if (runCatching { targetFile.renameTo(destFile) }.getOrDefault(false)) {
            return true
        }
        val safUri = resolveSafDocumentUri(context, targetFile)
        if (safUri != null) {
            val renamedUri = runCatching {
                DocumentsContract.renameDocument(context.contentResolver, safUri, newName)
            }.getOrNull()
            if (renamedUri != null) {
                safUriCache.remove(cleanTarget)
                safUriCache[destFile.absolutePath] = renamedUri.toString()
                return true
            }
        }
        return privilegedMove(cleanTarget, destFile.absolutePath, context)
    }

    /**
     * 若用户点击打开 `/Android/data` 等受限目录内的文件（本地 File 无直接读权限），自动通过 SAF、零宽路径或 Root/Shizuku 复制到缓存后打开，
     * 并记录 `stagedToOriginMap` 以便在编辑器中修改保存时自动同步写回原受限文件！
     */
    suspend fun stageFileForPreviewIfNeeded(context: Context, item: FileItem): FileItem = withContext(Dispatchers.IO) {
        val rawFile = resolveAccessibleFile(File(item.path), context)
        if (rawFile.canRead() && rawFile.isFile && rawFile.canWrite()) {
            return@withContext item.copy(path = rawFile.absolutePath)
        }

        val cacheDir = File(context.cacheDir, "priv_preview").apply { mkdirs() }
        val cleanName = stripIgnorableUnicode(item.name)
        val stagedFile = File(cacheDir, cleanName)
        val cleanPath = stripIgnorableUnicode(item.path)
        val safDocUri = resolveSafDocumentUri(context, File(cleanPath))
        if (safDocUri != null) {
            val copied = runCatching {
                context.contentResolver.openInputStream(safDocUri)?.use { input ->
                    stagedFile.outputStream().use { output -> input.copyTo(output) }
                }
                stagedFile.exists()
            }.getOrDefault(false)
            if (copied) {
                stagedToOriginMap[stagedFile.absolutePath] = cleanPath
                safUriCache[cleanPath] = safDocUri.toString()
                return@withContext item.copy(path = stagedFile.absolutePath, name = cleanName)
            }
        }
        val copiedViaBypass = runCatching {
            rawFile.inputStream().use { input ->
                stagedFile.outputStream().use { output -> input.copyTo(output) }
            }
            stagedFile.exists()
        }.getOrDefault(false)
        if (copiedViaBypass) {
            stagedToOriginMap[stagedFile.absolutePath] = cleanPath
            return@withContext item.copy(path = stagedFile.absolutePath, name = cleanName)
        }
        val copiedViaShell = executePrivilegedShell("cp -f '$cleanPath' '${stagedFile.absolutePath}' && chmod 644 '${stagedFile.absolutePath}' && echo OK")
        if (copiedViaShell?.contains("OK") == true && stagedFile.exists()) {
            stagedToOriginMap[stagedFile.absolutePath] = cleanPath
            return@withContext item.copy(path = stagedFile.absolutePath, name = cleanName)
        }
        item
    }

    data class InstalledAppEntry(
        val packageName: String,
        val appName: String
    )

    fun getInstalledAppsForDataSaf(context: Context): List<InstalledAppEntry> {
        val pm = context.packageManager
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val entries = LinkedHashMap<String, InstalledAppEntry>()
        runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 }
                .forEach { info ->
                    entries[info.packageName] = InstalledAppEntry(
                        packageName = info.packageName,
                        appName = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                    )
                }
        }
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcherIntent, 0).forEach { ri ->
                val appInfo = ri.activityInfo?.applicationInfo ?: return@forEach
                val pkg = appInfo.packageName
                if (!entries.containsKey(pkg) && (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) {
                    entries[pkg] = InstalledAppEntry(
                        packageName = pkg,
                        appName = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
                    )
                }
            }
        }
        if (entries.size <= 3) {
            collectCandidatePackagesForDataProbe(context).forEach { pkg ->
                entries.putIfAbsent(pkg, InstalledAppEntry(packageName = pkg, appName = pkg))
            }
        }
        return entries.values.sortedWith(
            compareByDescending<InstalledAppEntry> { entry ->
                runCatching {
                    File("$storageRoot/Android/data/${entry.packageName}").exists() ||
                        File("$storageRoot/Android\u200b/\u200ddata/${entry.packageName}").exists()
                }.getOrDefault(false)
            }.thenBy { it.packageName.lowercase() }
        )
    }

    private fun parseLsTimestamp(dateStr: String, timeOrYearStr: String): Long {
        return runCatching {
            val fmt = if (timeOrYearStr.contains(':')) {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            } else {
                SimpleDateFormat("yyyy-MM-dd", Locale.US)
            }
            val input = if (timeOrYearStr.contains(':')) "$dateStr $timeOrYearStr" else dateStr
            fmt.parse(input)?.time ?: System.currentTimeMillis()
        }.getOrElse { System.currentTimeMillis() }
    }

    /**
     * 步骤 24 (Prompt 24)：通过 KernelSU Root (`su -c`) 或 Shizuku IPC 列出受保护目录（如 `/Android/data`）下的全部子文件
     */
    suspend fun listPrivilegedDirectory(dir: File, context: Context? = null): List<FileItem> = withContext(Dispatchers.IO) {
        val cleanDir = stripIgnorableUnicode(dir.absolutePath).trimEnd('/').ifEmpty { "/" }

        // 1. 若 Shizuku 已授权，优先走官方 Shizuku UserService Binder IPC（无需过时的 newProcess）
        if (isShizukuGranted()) {
            val binder = ensureShizukuServiceBound(context)
            if (binder != null) {
                val ipcItems = listViaShizukuUserService(binder, cleanDir)
                if (ipcItems != null && ipcItems.isNotEmpty()) {
                    lastPrivilegeDiag = "Shizuku UserService 已连接 (${ipcItems.size} 项)"
                    return@withContext ipcItems
                }
            }
        }

        // 2. 回退 Root (`su -c`) 或 Shizuku RemoteProcess (`ls -la` / `ls -1A`)
        val rawOutput = executePrivilegedShell("ls -la \"$cleanDir/\"")
            ?: executePrivilegedShell("ls -1A \"$cleanDir/\"")
            ?: return@withContext emptyList()
        val items = mutableListOf<FileItem>()

        rawOutput.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("total ") || trimmed.startsWith("ls:")) return@forEach
            // 标准 toybox ls -la 格式: drwxrws--- 5 u0_a123 media_rw 3452 2026-11-15 18:20 com.tencent.mm
            val parts = trimmed.split(Regex("\\s+"), limit = 8)
            if (parts.size >= 8 && (parts[0].startsWith('d') || parts[0].startsWith('-') || parts[0].startsWith('l'))) {
                val modeStr = parts[0]
                val sizeBytes = parts[4].toLongOrNull() ?: 0L
                val parsedModified = parseLsTimestamp(parts[5], parts[6])
                val rawName = parts[7].substringBefore(" -> ")
                if (rawName == "." || rawName == "..") return@forEach

                val isDir = modeStr.startsWith('d') || modeStr.startsWith('l')
                val childFile = File(dir, rawName)
                items.add(
                    FileItem(
                        path = childFile.absolutePath,
                        name = rawName,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else sizeBytes,
                        lastModified = parsedModified,
                        category = if (isDir) StorageCategory.OTHER else StorageCategory.classify(childFile),
                        childCount = 0
                    )
                )
            } else if (!trimmed.contains("Permission denied", ignoreCase = true)) {
                // 兼容 `ls -1A` 纯文件名回退输出
                val rawName = trimmed.trimEnd('/')
                if (rawName == "." || rawName == "..") return@forEach
                val childFile = File(dir, rawName)
                val looksLikeDir = !rawName.contains('.') ||
                    cleanDir.endsWith("/Android/data") ||
                    cleanDir.endsWith("/Android/obb") ||
                    trimmed.endsWith("/")
                items.add(
                    FileItem(
                        path = childFile.absolutePath,
                        name = rawName,
                        isDirectory = looksLikeDir,
                        sizeBytes = 0L,
                        lastModified = System.currentTimeMillis(),
                        category = if (looksLikeDir) StorageCategory.OTHER else StorageCategory.classify(childFile),
                        childCount = 0
                    )
                )
            }
        }
        items.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    /**
     * 步骤 23 & 24：通过 NIO.2 或 Root/Shizuku 修改文件权限位（例如 `chmod 755` / `chmod 644`）
     */
    private fun openPrivilegedInputStream(context: Context, file: File): java.io.InputStream? {
        val accessible = resolveAccessibleFile(file, context)
        if (runCatching { accessible.canRead() && accessible.isFile }.getOrDefault(false)) {
            runCatching { return accessible.inputStream() }
        }
        val safUri = resolveSafDocumentUri(context, file)
        if (safUri != null) {
            runCatching { context.contentResolver.openInputStream(safUri)?.let { return it } }
        }
        return null
    }

    fun privilegedCopy(srcPath: String, destPath: String, context: Context? = null): Boolean {
        val cleanSrc = stripIgnorableUnicode(srcPath)
        val cleanDest = stripIgnorableUnicode(destPath)
        val out = executePrivilegedShell("cp -rf \"$cleanSrc\" \"$cleanDest\" && echo OK")
        if (out?.contains("OK") == true) return true
        if (context == null) return false

        val srcFile = File(cleanSrc)
        val destFile = File(cleanDest)
        val streamed = runCatching {
            openPrivilegedInputStream(context, srcFile)?.use { input ->
                val destAccessible = resolveAccessibleFile(destFile, context)
                val directOutOk = runCatching {
                    destAccessible.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(destAccessible), 64 * 1024).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                    true
                }.getOrDefault(false)
                if (directOutOk) return@use true

                val existingDestUri = resolveSafDocumentUri(context, destFile)
                val targetUri = existingDestUri ?: run {
                    val parentDir = destFile.parentFile ?: return@use false
                    val parentSafUri = resolveSafDocumentUri(context, parentDir) ?: return@use false
                    DocumentsContract.createDocument(
                        context.contentResolver,
                        parentSafUri,
                        "application/octet-stream",
                        destFile.name
                    ) ?: return@use false
                }
                context.contentResolver.openOutputStream(targetUri, "wt")?.use { rawOut ->
                    BufferedOutputStream(rawOut, 64 * 1024).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@use false
                safUriCache[destFile.absolutePath] = targetUri.toString()
                true
            } ?: false
        }.getOrDefault(false)
        if (streamed) return true

        return runCatching {
            val bytes = readPrivilegedBytes(context, srcFile, maxBytes = 64 * 1024 * 1024) ?: return false
            writePrivilegedBytes(context, destFile, bytes)
        }.getOrDefault(false)
    }

    fun privilegedMove(srcPath: String, destPath: String, context: Context? = null): Boolean {
        val cleanSrc = stripIgnorableUnicode(srcPath)
        val cleanDest = stripIgnorableUnicode(destPath)
        val out = executePrivilegedShell("mv -f \"$cleanSrc\" \"$cleanDest\" && echo OK")
        if (out?.contains("OK") == true) return true
        if (context != null && privilegedCopy(cleanSrc, cleanDest, context)) {
            privilegedDelete(cleanSrc, context)
            return true
        }
        return false
    }

    fun privilegedDelete(targetPath: String, context: Context? = null): Boolean {
        val cleanTarget = stripIgnorableUnicode(targetPath)
        if (runCatching { File(cleanTarget).deleteRecursively() }.getOrDefault(false)) return true
        if (context != null) {
            val safUri = resolveSafDocumentUri(context, File(cleanTarget))
            if (safUri != null) {
                val deleted = runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, safUri)
                }.getOrDefault(false)
                if (deleted) {
                    safUriCache.remove(cleanTarget)
                    safDocIdCache.remove(cleanTarget)
                    return true
                }
            }
        }
        val out = executePrivilegedShell("rm -rf \"$cleanTarget\" && echo OK")
        return out?.contains("OK") == true
    }

    suspend fun changeFilePermissions(targetPath: String, octalMode: String): Boolean = withContext(Dispatchers.IO) {
        val cleanOctal = octalMode.trim().filter { it in '0'..'7' }.take(4).ifEmpty { "644" }
        val out = executePrivilegedShell("chmod $cleanOctal '$targetPath' && echo OK")
        if (out?.contains("OK") == true) return@withContext true
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("chmod", cleanOctal, targetPath))
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    fun readPrivilegedBytes(context: Context, file: File, maxBytes: Int = 4 * 1024 * 1024): ByteArray? {
        val raw = runCatching {
            if (file.canRead() && file.isFile) {
                file.inputStream().use { input ->
                    val len = if (file.length() > 0L) minOf(file.length(), maxBytes.toLong()).toInt() else maxBytes
                    val buf = ByteArray(len.coerceAtLeast(1024))
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            } else null
        }.getOrNull()
        if (raw != null) return raw

        val cleanPath = stripIgnorableUnicode(file.absolutePath)
        val safUriStr = safUriCache[file.absolutePath] ?: safUriCache[cleanPath]
        if (safUriStr != null) {
            val fromSaf = runCatching {
                context.contentResolver.openInputStream(Uri.parse(safUriStr))?.use { input ->
                    val buf = ByteArray(maxBytes.coerceAtLeast(1024))
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            }.getOrNull()
            if (fromSaf != null) return fromSaf
        }

        val cacheDir = File(context.cacheDir, "priv_read_cache").apply { mkdirs() }
        val staged = File(cacheDir, "read_${file.name.hashCode().toString(16)}_${file.name}")
        val copied = executePrivilegedShell("cp -f \"$cleanPath\" \"${staged.absolutePath}\" && chmod 644 \"${staged.absolutePath}\" && echo OK")
        if (copied?.contains("OK") == true && staged.exists()) {
            val bytes = runCatching {
                staged.inputStream().use { input ->
                    val len = if (staged.length() > 0L) minOf(staged.length(), maxBytes.toLong()).toInt() else maxBytes
                    val buf = ByteArray(len.coerceAtLeast(1024))
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            }.getOrNull()
            staged.delete()
            return bytes
        }
        return null
    }

    fun writePrivilegedBytes(context: Context, targetFile: File, bytes: ByteArray): Boolean {
        val mappedOriginPath = stagedToOriginMap[targetFile.absolutePath]
        val actualTargetFile = if (mappedOriginPath != null) File(mappedOriginPath) else targetFile

        if (mappedOriginPath != null) {
            runCatching { targetFile.outputStream().use { it.write(bytes) } }
        } else {
            val directOk = runCatching {
                actualTargetFile.outputStream().use { it.write(bytes) }
                true
            }.getOrDefault(false)
            if (directOk) return true
        }

        val cleanPath = stripIgnorableUnicode(actualTargetFile.absolutePath)
        val safDocUri = resolveSafDocumentUri(context, actualTargetFile)
        val safUriStr = safDocUri?.toString() ?: safUriCache[actualTargetFile.absolutePath] ?: safUriCache[cleanPath]
        if (safUriStr != null) {
            val safOk = runCatching {
                context.contentResolver.openOutputStream(Uri.parse(safUriStr), "wt")?.use { output ->
                    output.write(bytes)
                    output.flush()
                }
                true
            }.getOrDefault(false)
            if (safOk) return true
        }

        val cacheDir = File(context.cacheDir, "priv_write_cache").apply { mkdirs() }
        val staged = File(cacheDir, "write_${targetFile.name.hashCode().toString(16)}_${targetFile.name}")
        val stageOk = runCatching {
            staged.outputStream().use { it.write(bytes) }
            staged.exists()
        }.getOrDefault(false)
        if (stageOk) {
            val copyCmd = executePrivilegedShell("cp -f \"${staged.absolutePath}\" \"$cleanPath\" && chmod 644 \"$cleanPath\" && echo OK")
            staged.delete()
            if (copyCmd?.contains("OK") == true) return true
        }
        return false
    }

    @Volatile
    private var lastSuCheckMs: Long = 0L
    @Volatile
    private var suAvailable: Boolean = false

    private fun checkSuAvailableFast(): Boolean {
        if (suAvailable) return true
        val now = System.currentTimeMillis()
        if (now - lastSuCheckMs < 3500L) return false
        lastSuCheckMs = now
        // 核心修复 (适配 KernelSU / APatch / Magisk)：
        // KernelSU 通过内核 kprobe 拦截 execve("/system/bin/su")，普通进程 stat("/data/adb/ksu/bin/su") 会返回 false。
        // 因此直接通过 exec("su", "-c", "id") 探测，若用户在 KernelSU 中授予了 Root 权限，立即 100% 穿透 /Android/data！
        suAvailable = runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val finished = proc.waitFor(450, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                false
            } else {
                val out = proc.inputStream.bufferedReader().readText()
                proc.exitValue() == 0 && out.contains("uid=0")
            }
        }.getOrDefault(false)
        return suAvailable
    }

    fun executePrivilegedShell(cmd: String): String? {
        // 1. 优先尝试 KernelSU / Magisk Root (`su -c`)，无 Root 设备直接毫秒级跳过不阻塞
        if (checkSuAvailableFast()) {
            runCatching {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
                val finished = proc.waitFor(800, TimeUnit.MILLISECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                } else {
                    val text = proc.inputStream.bufferedReader().readText()
                    if (text.isNotBlank()) {
                        return text
                    }
                }
            }
        }
        // 2. 回退尝试 Shizuku RemoteProcess (UID 2000 shell)
        runCatching {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                method.isAccessible = true
                val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                if (proc != null) {
                    val text = proc.inputStream.bufferedReader().readText()
                    proc.waitFor()
                    if (text.isNotBlank()) {
                        return text
                    }
                }
            }
        }
        return null
    }

    /**
     * 步骤 25 (Prompt 25)：免解压直读 `.zip` / `.jar` / `.tar` / `.7z` 内部虚拟目录树
     * @param archiveFile 压缩包物理文件
     * @param currentVirtualDir 包内当前浏览的相对目录（根目录传 `""`，子目录如 `"src/main"`）
     */
    suspend fun listArchiveVirtualDirectory(
        archiveFile: File,
        currentVirtualDir: String
    ): List<ArchiveVirtualEntry> = withContext(Dispatchers.IO) {
        val allEntries = readAllArchiveEntries(archiveFile)
        val cleanPrefix = currentVirtualDir.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val directChildren = LinkedHashMap<String, ArchiveVirtualEntry>()

        for (entry in allEntries) {
            val normPath = entry.entryPath.replace('\\', '/').trim('/')
            if (normPath.isEmpty()) continue
            if (cleanPrefix.isNotEmpty() && !normPath.startsWith(cleanPrefix)) continue

            val remainder = normPath.removePrefix(cleanPrefix)
            if (remainder.isEmpty()) continue

            val slashIdx = remainder.indexOf('/')
            if (slashIdx < 0) {
                // 当前层级下的直接节点
                directChildren[normPath] = entry.copy(
                    entryPath = normPath,
                    name = remainder
                )
            } else {
                // 隐式或显式子文件夹
                val subFolderName = remainder.substring(0, slashIdx)
                val subFolderFullPath = "$cleanPrefix$subFolderName"
                if (!directChildren.containsKey(subFolderFullPath)) {
                    directChildren[subFolderFullPath] = ArchiveVirtualEntry(
                        entryPath = subFolderFullPath,
                        name = subFolderName,
                        isDirectory = true,
                        sizeBytes = 0L,
                        compressedBytes = 0L,
                        lastModified = entry.lastModified
                    )
                }
            }
        }

        directChildren.values.sortedWith(
            compareByDescending<ArchiveVirtualEntry> { it.isDirectory }.thenBy { it.name.lowercase() }
        )
    }

    private fun readAllArchiveEntries(archiveFile: File): List<ArchiveVirtualEntry> {
        val ext = archiveFile.extension.lowercase()
        val result = mutableListOf<ArchiveVirtualEntry>()
        runCatching {
            when (ext) {
                "zip", "jar", "apk", "docx", "xlsx", "pptx" -> {
                    ZipFile(archiveFile).use { zip ->
                        val entries = zip.entries
                        while (entries.hasMoreElements()) {
                            val ze = entries.nextElement()
                            result.add(
                                ArchiveVirtualEntry(
                                    entryPath = ze.name.trim('/'),
                                    name = ze.name.trim('/').substringAfterLast('/'),
                                    isDirectory = ze.isDirectory,
                                    sizeBytes = ze.size.coerceAtLeast(0L),
                                    compressedBytes = ze.compressedSize.coerceAtLeast(0L),
                                    lastModified = ze.time.coerceAtLeast(archiveFile.lastModified())
                                )
                            )
                        }
                    }
                }
                "7z" -> {
                    SevenZFile(archiveFile).use { sevenZ ->
                        for (ze in sevenZ.entries) {
                            result.add(
                                ArchiveVirtualEntry(
                                    entryPath = ze.name.trim('/'),
                                    name = ze.name.trim('/').substringAfterLast('/'),
                                    isDirectory = ze.isDirectory,
                                    sizeBytes = ze.size.coerceAtLeast(0L),
                                    compressedBytes = ze.size.coerceAtLeast(0L),
                                    lastModified = if (ze.hasLastModifiedDate) ze.lastModifiedDate.time else archiveFile.lastModified()
                                )
                            )
                        }
                    }
                }
                "tar" -> {
                    TarArchiveInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { tar ->
                        while (true) {
                            val te = tar.nextTarEntry ?: break
                            result.add(
                                ArchiveVirtualEntry(
                                    entryPath = te.name.trim('/'),
                                    name = te.name.trim('/').substringAfterLast('/'),
                                    isDirectory = te.isDirectory,
                                    sizeBytes = te.size.coerceAtLeast(0L),
                                    compressedBytes = te.size.coerceAtLeast(0L),
                                    lastModified = te.modTime.time
                                )
                            )
                        }
                    }
                }
            }
        }
        return result
    }

    /**
     * 步骤 25 (Prompt 25)：从压缩包中按需流式解压单个文件（供直接点击预览）或勾选的部分文件到指定目录
     */
    suspend fun extractArchiveEntries(
        archiveFile: File,
        selectedEntryPaths: Set<String>,
        destinationDir: File
    ): List<File> = withContext(Dispatchers.IO) {
        destinationDir.mkdirs()
        val extractedFiles = mutableListOf<File>()
        val ext = archiveFile.extension.lowercase()

        runCatching {
            when (ext) {
                "zip", "jar", "apk", "docx", "xlsx", "pptx" -> {
                    ZipFile(archiveFile).use { zip ->
                        val entries = zip.entries
                        while (entries.hasMoreElements()) {
                            val ze = entries.nextElement()
                            val norm = ze.name.replace('\\', '/').trim('/')
                            val matched = selectedEntryPaths.any { sel ->
                                norm == sel || norm.startsWith("$sel/")
                            }
                            if (!matched || ze.isDirectory) continue
                            val outFile = File(destinationDir, norm)
                            outFile.parentFile?.mkdirs()
                            zip.getInputStream(ze).use { input ->
                                BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                                    input.copyTo(output, bufferSize = 64 * 1024)
                                }
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
                "7z" -> {
                    SevenZFile(archiveFile).use { sevenZ ->
                        while (true) {
                            val ze = sevenZ.nextEntry ?: break
                            val norm = ze.name.replace('\\', '/').trim('/')
                            val matched = selectedEntryPaths.any { sel ->
                                norm == sel || norm.startsWith("$sel/")
                            }
                            if (!matched || ze.isDirectory) continue
                            val outFile = File(destinationDir, norm)
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val r = sevenZ.read(buf)
                                    if (r <= 0) break
                                    output.write(buf, 0, r)
                                }
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
                "tar" -> {
                    TarArchiveInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { tar ->
                        while (true) {
                            val te = tar.nextTarEntry ?: break
                            val norm = te.name.replace('\\', '/').trim('/')
                            val matched = selectedEntryPaths.any { sel ->
                                norm == sel || norm.startsWith("$sel/")
                            }
                            if (!matched || te.isDirectory) continue
                            val outFile = File(destinationDir, norm)
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                                tar.copyTo(output, bufferSize = 64 * 1024)
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
            }
        }
        extractedFiles
    }

    /**
     * 一键全部解压（对标 7-Zip 高速流式引擎）：在压缩包当前目录创建同名新文件夹并全量高速解压
     */
    suspend fun extractAllToNewFolder(archiveFile: File): Pair<File, List<File>> = withContext(Dispatchers.IO) {
        val parentDir = archiveFile.parentFile ?: Environment.getExternalStorageDirectory()
        var targetDir = File(parentDir, archiveFile.nameWithoutExtension)
        var suffix = 1
        while (targetDir.exists() && targetDir.isFile) {
            targetDir = File(parentDir, "${archiveFile.nameWithoutExtension}_$suffix")
            suffix++
        }
        targetDir.mkdirs()

        val extractedFiles = mutableListOf<File>()
        val ext = archiveFile.extension.lowercase()
        runCatching {
            when (ext) {
                "zip", "jar", "apk", "docx", "xlsx", "pptx" -> {
                    ZipFile(archiveFile).use { zip ->
                        val entries = zip.entries
                        while (entries.hasMoreElements()) {
                            val ze = entries.nextElement()
                            val norm = ze.name.replace('\\', '/').trim('/')
                            if (norm.isEmpty() || norm.contains("..")) continue
                            val outFile = File(targetDir, norm)
                            if (ze.isDirectory) {
                                outFile.mkdirs()
                                continue
                            }
                            outFile.parentFile?.mkdirs()
                            zip.getInputStream(ze).use { input ->
                                BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { output ->
                                    input.copyTo(output, bufferSize = 64 * 1024)
                                }
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
                "7z" -> {
                    SevenZFile(archiveFile).use { sevenZ ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val ze = sevenZ.nextEntry ?: break
                            val norm = ze.name.replace('\\', '/').trim('/')
                            if (norm.isEmpty() || norm.contains("..")) continue
                            val outFile = File(targetDir, norm)
                            if (ze.isDirectory) {
                                outFile.mkdirs()
                                continue
                            }
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { output ->
                                while (true) {
                                    val r = sevenZ.read(buf)
                                    if (r <= 0) break
                                    output.write(buf, 0, r)
                                }
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
                "tar" -> {
                    TarArchiveInputStream(BufferedInputStream(FileInputStream(archiveFile), 64 * 1024)).use { tar ->
                        while (true) {
                            val te = tar.nextTarEntry ?: break
                            val norm = te.name.replace('\\', '/').trim('/')
                            if (norm.isEmpty() || norm.contains("..")) continue
                            val outFile = File(targetDir, norm)
                            if (te.isDirectory) {
                                outFile.mkdirs()
                                continue
                            }
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { output ->
                                tar.copyTo(output, bufferSize = 64 * 1024)
                            }
                            extractedFiles.add(outFile)
                        }
                    }
                }
            }
        }
        targetDir to extractedFiles
    }

    /**
     * 为压缩包内的图片生成低内存缩略图（1 秒看清包内每张图片内容），带磁盘缓存
     */
    suspend fun extractArchiveImageThumbnail(
        context: Context,
        archiveFile: File,
        entryPath: String
    ): Bitmap? = withContext(Dispatchers.IO) {
        val ext = entryPath.substringAfterLast('.', "").lowercase()
        if (ext !in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")) return@withContext null

        val cacheDir = File(context.cacheDir, "arc_thumbs").apply { mkdirs() }
        val key = "${archiveFile.absolutePath}_${archiveFile.lastModified()}_$entryPath".hashCode().toString()
        val cachedFile = File(cacheDir, "$key.jpg")
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            return@withContext BitmapFactory.decodeFile(cachedFile.absolutePath)
        }

        val rawBytes = runCatching {
            when (archiveFile.extension.lowercase()) {
                "zip", "jar", "apk" -> {
                    ZipFile(archiveFile).use { zip ->
                        val ze = zip.getEntry(entryPath) ?: zip.entries.asSequence().firstOrNull {
                            it.name.replace('\\', '/').trim('/') == entryPath
                        }
                        if (ze != null && !ze.isDirectory && ze.size in 1L..(25L * 1024L * 1024L)) {
                            zip.getInputStream(ze).use { it.readBytes() }
                        } else null
                    }
                }
                "7z" -> {
                    SevenZFile(archiveFile).use { sevenZ ->
                        var found: ByteArray? = null
                        while (true) {
                            val ze = sevenZ.nextEntry ?: break
                            if (!ze.isDirectory && ze.name.replace('\\', '/').trim('/') == entryPath) {
                                if (ze.size in 1L..(25L * 1024L * 1024L)) {
                                    val out = java.io.ByteArrayOutputStream()
                                    val buf = ByteArray(16 * 1024)
                                    while (true) {
                                        val r = sevenZ.read(buf)
                                        if (r <= 0) break
                                        out.write(buf, 0, r)
                                    }
                                    found = out.toByteArray()
                                }
                                break
                            }
                        }
                        found
                    }
                }
                else -> null
            }
        }.getOrNull() ?: return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxDim / sample > 180) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        if (bmp != null) {
            runCatching {
                FileOutputStream(cachedFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                }
            }
        }
        bmp
    }
}


/**
 * 文件夹应用角标解析器：
 * 为 `/Android/data/<pkg>`、`/Android/obb/<pkg>` 以及 `/Download`、存储根目录中各应用创建的文件夹
 * （如微信/WeChat、QQ、百度网盘、Telegram、Bilibili、夸克、支付宝等）匹配并缓存对应的 App 图标角标。
 */
object AppFolderBadgeResolver {

    private val iconCache = ConcurrentHashMap<String, ImageBitmap?>()
    private val pkgCheckCache = ConcurrentHashMap<String, String>()

    private val knownFolderToPackage = mapOf(
        "wechat" to "com.tencent.mm",
        "weixin" to "com.tencent.mm",
        "micromsg" to "com.tencent.mm",
        "微信" to "com.tencent.mm",
        "qq" to "com.tencent.mobileqq",
        "mobileqq" to "com.tencent.mobileqq",
        "tencent" to "com.tencent.mobileqq",
        "tim" to "com.tencent.tim",
        "baidunetdisk" to "com.baidu.netdisk",
        "baidu" to "com.baidu.netdisk",
        "百度网盘" to "com.baidu.netdisk",
        "telegram" to "org.telegram.messenger",
        "bilibili" to "tv.danmaku.bili",
        "bili" to "tv.danmaku.bili",
        "b站" to "tv.danmaku.bili",
        "alipay" to "com.eg.android.AlipayGphone",
        "支付宝" to "com.eg.android.AlipayGphone",
        "quark" to "com.quark.browser",
        "夸克" to "com.quark.browser",
        "ucdownloads" to "com.UCMobile",
        "uc" to "com.UCMobile",
        "douyin" to "com.ss.android.ugc.aweme",
        "抖音" to "com.ss.android.ugc.aweme",
        "kuaishou" to "com.smile.gifmaker",
        "快手" to "com.smile.gifmaker",
        "cloudmusic" to "com.netease.cloudmusic",
        "netease" to "com.netease.cloudmusic",
        "网易云" to "com.netease.cloudmusic",
        "kugou" to "com.kugou.android",
        "酷狗" to "com.kugou.android",
        "dingtalk" to "com.alibaba.android.rimet",
        "钉钉" to "com.alibaba.android.rimet",
        "feishu" to "com.ss.android.lark",
        "lark" to "com.ss.android.lark",
        "飞书" to "com.ss.android.lark",
        "taptap" to "com.taptap",
        "coolapk" to "com.coolapk.market",
        "酷安" to "com.coolapk.market",
        "shizuku" to "moe.shizuku.privileged.api",
        "kernelsu" to "me.weishu.kernelsu",
        "appmanager" to "io.github.muntashirakon.AppManager",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.browser",
        "浏览器" to "com.android.browser",
        "camera" to "com.android.camera",
        "相机" to "com.android.camera",
        "screenshots" to "com.android.systemui",
        "截屏" to "com.android.systemui",
        "xhs" to "com.xingin.xhs",
        "小红书" to "com.xingin.xhs",
        "taobao" to "com.taobao.taobao",
        "淘宝" to "com.taobao.taobao",
        "jd" to "com.jingdong.app.mall",
        "京东" to "com.jingdong.app.mall",
        "meituan" to "com.sankuai.meituan",
        "美团" to "com.sankuai.meituan",
        "wps" to "cn.wps.moffice_eng",
        "localsend" to "org.localsend.localsend_app",
        "123pan" to "com.pan123.app"
    )

    fun peekCachedBadgeBitmap(folderName: String, fullPath: String): ImageBitmap? {
        val cacheKey = "$fullPath|$folderName"
        val pkg = pkgCheckCache[cacheKey] ?: return null
        if (pkg.isEmpty()) return null
        return iconCache[pkg]
    }

    fun resolveAppBadgeBitmap(context: Context, folderName: String, fullPath: String): ImageBitmap? {
        val pkg = resolvePackageName(context, folderName, fullPath) ?: return null
        iconCache[pkg]?.let { return it }
        val loaded = runCatching {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            drawableToBitmap(drawable).asImageBitmap()
        }.getOrNull()
        if (loaded != null) {
            iconCache[pkg] = loaded
        }
        return loaded
    }

    private fun resolvePackageName(context: Context, folderName: String, fullPath: String): String? {
        val cacheKey = "$fullPath|$folderName"
        pkgCheckCache[cacheKey]?.let { return it.ifEmpty { null } }

        val pm = context.packageManager
        val cleanFolderName = NioPrivilegeArchiveProvider.stripIgnorableUnicode(folderName)
        val lowerName = cleanFolderName.lowercase().trim()
        val candidates = mutableListOf<String>()

        // 1. `/Android/data/<pkg>` 或 `/Android/obb/<pkg>` 或文件夹名本身就是包名格式
        if (cleanFolderName.contains('.') && !cleanFolderName.startsWith('.')) {
            candidates.add(cleanFolderName)
        }
        // 2. 常见中英文应用文件夹映射（覆盖 Download 与根目录）
        knownFolderToPackage[lowerName]?.let { candidates.add(it) }
        if (lowerName == "bilibili" || lowerName == "b站") {
            candidates.add("com.bilibili.app.in")
        }
        // 3. 模糊包含匹配常见关键字（如 `BaiduNetdisk`、`WeChat_Files`）
        for ((key, pkg) in knownFolderToPackage) {
            if (key.length >= 3 && lowerName.contains(key)) {
                candidates.add(pkg)
            }
        }

        var matched: String? = null
        for (pkg in candidates.distinct()) {
            val exists = runCatching {
                pm.getApplicationInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (exists) {
                matched = pkg
                break
            }
        }

        pkgCheckCache[cacheKey] = matched ?: ""
        return matched
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.coerceIn(48, 128)
        val h = drawable.intrinsicHeight.coerceIn(48, 128)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}


/**
 * 运行在 Shizuku 特权进程 (UID 2000 shell 或 UID 0 root) 内的纯 Kotlin Binder 服务端
 * 直接调用标准 Java File API 与 shell，彻底绕过 Android 11~17 `/Android/data` 分区存储限制，无需 .aidl 编译配置
 */
@Keep
class GmyShizukuUserService : Binder() {

    companion object {
        const val DESCRIPTOR = "com.gmy.exploremanager.IGmyShizukuFs"
        const val TX_LIST_DIR = FIRST_CALL_TRANSACTION + 0
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == TX_LIST_DIR) {
            data.enforceInterface(DESCRIPTOR)
            val dirPath = data.readString() ?: "/"
            val dir = File(dirPath)
            val entries = dir.listFiles()?.toList()
            reply?.writeNoException()
            if (entries != null) {
                reply?.writeInt(entries.size)
                for (f in entries) {
                    val isDir = f.isDirectory
                    reply?.writeString(f.absolutePath)
                    reply?.writeString(f.name)
                    reply?.writeInt(if (isDir) 1 else 0)
                    reply?.writeLong(if (isDir) 0L else f.length())
                    reply?.writeLong(f.lastModified())
                }
            } else {
                // 若 Java File.listFiles() 在特定路径返回 null，则直接在 Shizuku 进程内执行 ls -la
                val shellEntries = listViaLsInsideShizuku(dir)
                reply?.writeInt(shellEntries.size)
                for (f in shellEntries) {
                    reply?.writeString(f.path)
                    reply?.writeString(f.name)
                    reply?.writeInt(if (f.isDirectory) 1 else 0)
                    reply?.writeLong(f.sizeBytes)
                    reply?.writeLong(f.lastModified)
                }
            }
            return true
        }
        return super.onTransact(code, data, reply, flags)
    }

    private fun listViaLsInsideShizuku(dir: File): List<FileItem> {
        return runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", "ls -la \"${dir.absolutePath.trimEnd('/')}/\""))
            val text = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            val items = mutableListOf<FileItem>()
            text.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("total ") || trimmed.startsWith("ls:")) return@forEach
                val parts = trimmed.split(Regex("\\s+"), limit = 8)
                if (parts.size >= 8) {
                    val mode = parts[0]
                    val size = parts[4].toLongOrNull() ?: 0L
                    val rawName = parts[7].substringBefore(" -> ")
                    if (rawName != "." && rawName != "..") {
                        val isDir = mode.startsWith('d') || mode.startsWith('l')
                        val child = File(dir, rawName)
                        items.add(
                            FileItem(
                                path = child.absolutePath,
                                name = rawName,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else size,
                                lastModified = System.currentTimeMillis(),
                                category = StorageCategory.OTHER,
                                childCount = 0
                            )
                        )
                    }
                }
            }
            items
        }.getOrDefault(emptyList())
    }
}

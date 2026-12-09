package com.gmy.exploremanager.feature.vault

import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 私密空间内仅展示的 6 大业务分类（对标主页分类但严格移除「标签」与「安全库」）
 */
enum class PrivateSpaceCategory(val key: String, val label: String) {
    IMAGE("IMAGE", "图片"),
    VIDEO("VIDEO", "视频"),
    AUDIO("AUDIO", "音频"),
    DOCUMENT("DOCUMENT", "文档"),
    APK("APK", "安装包"),
    ARCHIVE("ARCHIVE", "压缩包");

    companion object {
        fun classifyExtension(extRaw: String): PrivateSpaceCategory {
            val ext = extRaw.lowercase(Locale.US)
            return when {
                ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng", "svg") -> IMAGE
                ext in StorageCategory.VIDEO.extensions -> VIDEO
                ext in setOf("mp3", "m4a", "awb", "amr", "flac", "wav", "aac", "ogg", "opus", "ape", "wma") -> AUDIO
                ext in setOf("apk", "apks", "xapk") -> APK
                ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "jar", "iso", "cab") -> ARCHIVE
                else -> DOCUMENT
            }
        }
    }
}

data class AppWatchTargetPreset(
    val packageName: String,
    val displayName: String,
    val folderHints: List<String>
)

data class InstalledProtectableApp(
    val packageName: String,
    val label: String,
    val isSuggestedPreset: Boolean
)

data class AppPrivacyVaultConfig(
    val isEnabled: Boolean = false,
    val hasPassword: Boolean = false,
    val verifierSaltB64: String = "",
    val verifierHashB64: String = "",
    val sealedIngestCipherB64: String = "",
    val sealedIngestIvB64: String = "",
    val protectedPackages: Set<String> = emptySet(),
    val customWatchDirs: List<String> = emptyList()
)

data class PrivateVaultItem(
    val id: String,
    val cipherPath: String,
    val disguisedFileName: String,
    val originalName: String,
    val extension: String,
    val category: PrivateSpaceCategory,
    val originalBytes: Long,
    val cipherBytes: Long,
    val createdAtMs: Long,
    val sourceAppPkg: String,
    val sourceAppLabel: String
)

/**
 * 应用加密与「私密空间」持久化配置（仅存 PBKDF2-SHA512 校验哈希 + AndroidKeyStore 密封摄入密钥，绝不存明文密码）。
 */
object AppPrivacySettingsStore {
    private const val PREFS_NAME = "gmy_app_privacy_vault_v1"
    private const val KEY_ENABLED = "privacy_enabled"
    private const val KEY_HAS_PWD = "has_pwd"
    private const val KEY_SALT_B64 = "verifier_salt_b64"
    private const val KEY_HASH_B64 = "verifier_hash_b64"
    private const val KEY_SEAL_CIPHER = "seal_cipher_b64"
    private const val KEY_SEAL_IV = "seal_iv_b64"
    private const val KEY_PACKAGES = "protected_packages_json"
    private const val KEY_CUSTOM_DIRS = "custom_watch_dirs_json"

    val defaultAppPresets: List<AppWatchTargetPreset> = listOf(
        AppWatchTargetPreset(
            packageName = "com.twitter.android",
            displayName = "X (Twitter)",
            folderHints = listOf("Twitter", "X", "com.twitter.android")
        ),
        AppWatchTargetPreset(
            packageName = "org.telegram.messenger",
            displayName = "Telegram",
            folderHints = listOf("Telegram", "Telegram Images", "Telegram Video", "Telegram Documents", "org.telegram.messenger")
        ),
        AppWatchTargetPreset(
            packageName = "com.tencent.mm",
            displayName = "微信 (WeChat)",
            folderHints = listOf("WeiXin", "WeChat", "MicroMsg/Download")
        ),
        AppWatchTargetPreset(
            packageName = "tv.danmaku.bili",
            displayName = "哔哩哔哩",
            folderHints = listOf("bilibili", "tv.danmaku.bili")
        ),
        AppWatchTargetPreset(
            packageName = "com.quark.browser",
            displayName = "夸克浏览器",
            folderHints = listOf("Quark", "Quark/Download")
        ),
        AppWatchTargetPreset(
            packageName = "com.reddit.frontpage",
            displayName = "Reddit",
            folderHints = listOf("Reddit", "com.reddit.frontpage")
        )
    )

    fun load(context: Context): AppPrivacyVaultConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pkgArr = runCatching { JSONArray(prefs.getString(KEY_PACKAGES, "[]") ?: "[]") }.getOrElse { JSONArray() }
        val pkgs = LinkedHashSet<String>()
        for (i in 0 until pkgArr.length()) {
            pkgArr.optString(i).takeIf { it.isNotBlank() }?.let { pkgs.add(it) }
        }
        val dirArr = runCatching { JSONArray(prefs.getString(KEY_CUSTOM_DIRS, "[]") ?: "[]") }.getOrElse { JSONArray() }
        val dirs = mutableListOf<String>()
        for (i in 0 until dirArr.length()) {
            dirArr.optString(i).takeIf { it.isNotBlank() }?.let { dirs.add(it) }
        }
        return AppPrivacyVaultConfig(
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            hasPassword = prefs.getBoolean(KEY_HAS_PWD, false),
            verifierSaltB64 = prefs.getString(KEY_SALT_B64, "") ?: "",
            verifierHashB64 = prefs.getString(KEY_HASH_B64, "") ?: "",
            sealedIngestCipherB64 = prefs.getString(KEY_SEAL_CIPHER, "") ?: "",
            sealedIngestIvB64 = prefs.getString(KEY_SEAL_IV, "") ?: "",
            protectedPackages = pkgs,
            customWatchDirs = dirs
        )
    }

    fun save(context: Context, cfg: AppPrivacyVaultConfig) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pkgArr = JSONArray().apply { cfg.protectedPackages.forEach { put(it) } }
        val dirArr = JSONArray().apply { cfg.customWatchDirs.forEach { put(it) } }
        prefs.edit()
            .putBoolean(KEY_ENABLED, cfg.isEnabled)
            .putBoolean(KEY_HAS_PWD, cfg.hasPassword)
            .putString(KEY_SALT_B64, cfg.verifierSaltB64)
            .putString(KEY_HASH_B64, cfg.verifierHashB64)
            .putString(KEY_SEAL_CIPHER, cfg.sealedIngestCipherB64)
            .putString(KEY_SEAL_IV, cfg.sealedIngestIvB64)
            .putString(KEY_PACKAGES, pkgArr.toString())
            .putString(KEY_CUSTOM_DIRS, dirArr.toString())
            .apply()
    }

    fun setPassword(context: Context, passwordChars: CharArray): AppPrivacyVaultConfig {
        require(passwordChars.isNotEmpty()) { "密码不能为空" }
        val salt = ByteArray(16).apply { SecureRandom().nextBytes(this) }
        val hash = SafeVaultCryptoEngine.derivePasswordVerifierHash(passwordChars, salt)
        val (sealCipher, sealIv) = SafeVaultCryptoEngine.sealArbitraryPassword(context, passwordChars)
        val cur = load(context)
        val next = cur.copy(
            hasPassword = true,
            verifierSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            verifierHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            sealedIngestCipherB64 = sealCipher,
            sealedIngestIvB64 = sealIv
        )
        save(context, next)
        return next
    }

    fun verifyPassword(config: AppPrivacyVaultConfig, candidateChars: CharArray): Boolean {
        if (!config.hasPassword || config.verifierSaltB64.isBlank() || config.verifierHashB64.isBlank()) {
            return false
        }
        return runCatching {
            val salt = Base64.decode(config.verifierSaltB64, Base64.NO_WRAP)
            val expectedHash = Base64.decode(config.verifierHashB64, Base64.NO_WRAP)
            val actualHash = SafeVaultCryptoEngine.derivePasswordVerifierHash(candidateChars, salt)
            try {
                MessageDigest.isEqual(expectedHash, actualHash)
            } finally {
                Arrays.fill(actualHash, 0.toByte())
            }
        }.getOrDefault(false)
    }

    fun queryInstalledProtectableApps(context: Context): List<InstalledProtectableApp> {
        val pm = context.packageManager
        val presetMap = defaultAppPresets.associateBy { it.packageName }
        val installed = runCatching {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrDefault(emptyList())

        val result = mutableListOf<InstalledProtectableApp>()
        val addedPkgs = HashSet<String>()

        // 先放推荐预设应用（即使部分用多开或未检测到也允许配置）
        defaultAppPresets.forEach { p ->
            val appInfo = installed.firstOrNull { it.packageName == p.packageName }
            val realLabel = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            val display = if (!realLabel.isNullOrBlank() && realLabel != p.displayName) {
                "${p.displayName} ($realLabel)"
            } else {
                p.displayName
            }
            result.add(InstalledProtectableApp(p.packageName, display, isSuggestedPreset = true))
            addedPkgs.add(p.packageName)
        }

        installed.forEach { info ->
            val pkg = info.packageName
            if (pkg == context.packageName || pkg in addedPkgs) return@forEach
            val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (isSystem) return@forEach
            val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            result.add(
                InstalledProtectableApp(
                    packageName = pkg,
                    label = label,
                    isSuggestedPreset = pkg in presetMap
                )
            )
            addedPkgs.add(pkg)
        }

        return result.sortedWith(
            compareByDescending<InstalledProtectableApp> { it.isSuggestedPreset }
                .thenBy { it.label.lowercase(Locale.getDefault()) }
        )
    }
}

/**
 * 进程内存级「私密空间」解锁凭证：
 * - 解锁口令仅用进程随机 AES-256 密钥加密驻留 RAM，绝不写磁盘；
 * - 返回主页再进入无需重输密码；仅当软件后台进程被彻底清除（或点击手动上锁）后失效。
 */
object AppPrivacySession {
    private val processKey: SecretKey by lazy {
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
    private var sealedBytes: ByteArray? = null
    private var sealedIv: ByteArray? = null

    var isUnlocked by mutableStateOf(false)
        private set

    var showPrivateSpaceUi by mutableStateOf(false)

    var catalogVersion by mutableIntStateOf(0)
        private set

    private var cachedEntries: List<PrivateVaultItem> = emptyList()

    fun notifyCatalogUpdated(entries: List<PrivateVaultItem>) {
        cachedEntries = entries
        catalogVersion++
    }

    fun currentCatalogSnapshot(): List<PrivateVaultItem> = if (isUnlocked) cachedEntries else emptyList()

    @Synchronized
    fun storeUnlockedPassword(chars: CharArray) {
        wipeSealedTokenOnly()
        val cb = CharBuffer.wrap(chars)
        val bb = Charsets.UTF_8.encode(cb)
        val raw = ByteArray(bb.remaining())
        bb.get(raw)
        if (bb.hasArray()) Arrays.fill(bb.array(), 0.toByte())
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, processKey)
            sealedBytes = cipher.doFinal(raw)
            sealedIv = cipher.iv
            isUnlocked = true
        } finally {
            Arrays.fill(raw, 0.toByte())
        }
    }

    @Synchronized
    fun copyUnlockedPassword(): CharArray? {
        val enc = sealedBytes ?: return null
        val iv = sealedIv ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, processKey, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(enc)
            try {
                val decoded = Charsets.UTF_8.decode(ByteBuffer.wrap(plain))
                CharArray(decoded.remaining()).also { decoded.get(it) }
            } finally {
                Arrays.fill(plain, 0.toByte())
            }
        }.getOrNull()
    }

    @Synchronized
    fun lock(context: Context? = null) {
        wipeSealedTokenOnly()
        isUnlocked = false
        showPrivateSpaceUi = false
        cachedEntries = emptyList()
        catalogVersion++
        context?.let { AppPrivacyVaultEngine.clearPreviewCache(it) }
    }

    private fun wipeSealedTokenOnly() {
        sealedBytes?.let { Arrays.fill(it, 0.toByte()) }
        sealedIv?.let { Arrays.fill(it, 0.toByte()) }
        sealedBytes = null
        sealedIv = null
    }
}

/**
 * 私密空间加密存储与伪装引擎：
 * - 所有加密文件存放于应用专属外部存储 `Android/data/com.gmy.exploremanager/files/.sys_logs_bin/`；
 * - 文件名与后缀全部随机混淆为 `.loggg`、`.datx`、`.sysd` 等乱后缀，并附带 `.nomedia`；
 * - 每个文件与索引 `.sys_idx.loggg` 全部使用用户密码 PBKDF2-SHA512 + AES-256-GCM 真加密，无任何明文留存。
 */
object AppPrivacyVaultEngine {
    private val DISGUISED_EXTENSIONS = listOf("loggg", "datx", "sysd", "tmpk", "bin0", "cfgx", "dlog")
    private const val INDEX_FILE_NAME = ".sys_idx.loggg"
    private val indexMutex = Mutex()
    private val ingestLock = Mutex()
    private val inFlightPaths = ConcurrentHashMap<String, Boolean>()
    private val secureRandom = SecureRandom()

    fun getPrivateStorageDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, ".sys_logs_bin")
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    fun getPreviewCacheDir(context: Context): File {
        val dir = File(context.cacheDir, "app_privacy_preview")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun clearPreviewCache(context: Context): Long {
        val dir = File(context.cacheDir, "app_privacy_preview")
        if (!dir.exists()) return 0L
        var freed = 0L
        dir.walkTopDown().forEach { if (it.isFile) freed += it.length() }
        dir.deleteRecursively()
        return freed
    }

    private fun generateDisguisedFileName(): String {
        val randBytes = ByteArray(6)
        secureRandom.nextBytes(randBytes)
        val hex = randBytes.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
        val ext = DISGUISED_EXTENSIONS[secureRandom.nextInt(DISGUISED_EXTENSIONS.size)]
        return "log_${System.currentTimeMillis()}_$hex.$ext"
    }

    /**
     * 解析当前需要自动拦截加密的所有目录映射（目录 File -> 归属应用标识/名称）
     */
    fun resolveWatchedDirectories(context: Context, config: AppPrivacyVaultConfig): List<Triple<File, String, String>> {
        val root = Environment.getExternalStorageDirectory()
        val presetByPkg = AppPrivacySettingsStore.defaultAppPresets.associateBy { it.packageName }
        val pm = context.packageManager
        val out = mutableListOf<Triple<File, String, String>>()
        val seenDirs = HashSet<String>()

        fun addIfCandidate(dir: File, pkg: String, label: String) {
            val norm = dir.absolutePath
            if (seenDirs.add(norm)) {
                out.add(Triple(dir, pkg, label))
            }
        }

        val mediaBases = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        )

        config.protectedPackages.forEach { pkg ->
            val preset = presetByPkg[pkg]
            val appLabel = preset?.displayName ?: runCatching {
                val info = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(pkg.substringAfterLast('.'))

            val hints = (preset?.folderHints ?: listOf(
                appLabel,
                pkg.substringAfterLast('.'),
                pkg
            )).filter { it.isNotBlank() }.distinct()

            mediaBases.forEach { baseDir ->
                hints.forEach { hint ->
                    addIfCandidate(File(baseDir, hint), pkg, appLabel)
                }
            }
            addIfCandidate(File(root, "Android/media/$pkg"), pkg, appLabel)
        }

        config.customWatchDirs.forEach { dirPath ->
            val f = File(dirPath)
            addIfCandidate(f, "custom", f.name.ifBlank { "自定义目录" })
        }

        return out
    }

    private suspend fun getIngestPasswordChars(context: Context, config: AppPrivacyVaultConfig): CharArray? {
        AppPrivacySession.copyUnlockedPassword()?.let { return it }
        if (config.sealedIngestCipherB64.isBlank() || config.sealedIngestIvB64.isBlank()) return null
        return SafeVaultCryptoEngine.unsealArbitraryPassword(
            context,
            config.sealedIngestCipherB64,
            config.sealedIngestIvB64
        )
    }

    /**
     * 解锁私密空间：校验用户输入的密码，并从加密索引及密文头恢复 6 大分类清单。
     */
    suspend fun unlockAndLoadCatalog(
        context: Context,
        candidateChars: CharArray
    ): Pair<Boolean, List<PrivateVaultItem>> = withContext(Dispatchers.IO) {
        val config = AppPrivacySettingsStore.load(context)
        if (!AppPrivacySettingsStore.verifyPassword(config, candidateChars)) {
            return@withContext false to emptyList()
        }
        AppPrivacySession.storeUnlockedPassword(candidateChars)
        val entries = reloadCatalogWithUnlockedPassword(context, candidateChars)
        AppPrivacySession.notifyCatalogUpdated(entries)
        true to entries
    }

    suspend fun refreshUnlockedCatalog(context: Context): List<PrivateVaultItem> = withContext(Dispatchers.IO) {
        val pw = AppPrivacySession.copyUnlockedPassword() ?: return@withContext emptyList()
        try {
            val entries = reloadCatalogWithUnlockedPassword(context, pw)
            AppPrivacySession.notifyCatalogUpdated(entries)
            entries
        } finally {
            Arrays.fill(pw, '\u0000')
        }
    }

    private suspend fun reloadCatalogWithUnlockedPassword(
        context: Context,
        passwordChars: CharArray
    ): List<PrivateVaultItem> = indexMutex.withLock {
        val privateDir = getPrivateStorageDir(context)
        val indexFile = File(privateDir, INDEX_FILE_NAME)
        val indexedByPath = LinkedHashMap<String, PrivateVaultItem>()

        if (indexFile.exists() && indexFile.length() > 0L) {
            val decryptedBytes = runCatching {
                SafeVaultCryptoEngine.decryptSmallBlob(indexFile.readBytes(), passwordChars)
            }.getOrNull()
            if (decryptedBytes != null) {
                parseIndexJson(String(decryptedBytes, Charsets.UTF_8)).forEach { item ->
                    if (File(item.cipherPath).exists()) {
                        indexedByPath[item.cipherPath] = item
                    }
                }
            }
        }

        // 兜底扫一遍目录里可能未写入索引或后台新摄入的 .loggg 密文文件，解密其 chunk-0 元数据头补全索引
        var dirtyIndex = false
        val actualFiles = privateDir.listFiles().orEmpty()
            .filter { it.isFile && it.name != ".nomedia" && it.name != INDEX_FILE_NAME && it.length() > 16L }
        val actualPaths = actualFiles.mapTo(HashSet()) { it.absolutePath }

        if (indexedByPath.keys.removeIf { it !in actualPaths }) {
            dirtyIndex = true
        }

        for (cipherFile in actualFiles) {
            if (cipherFile.absolutePath !in indexedByPath) {
                val meta = SafeVaultCryptoEngine.peekStealthMetadataHeader(cipherFile, passwordChars.copyOf())
                if (meta != null) {
                    val origName = meta.optString("originalName", cipherFile.name)
                    val ext = meta.optString("extension", origName.substringAfterLast('.', "")).lowercase(Locale.US)
                    val item = PrivateVaultItem(
                        id = cipherFile.name,
                        cipherPath = cipherFile.absolutePath,
                        disguisedFileName = cipherFile.name,
                        originalName = origName,
                        extension = ext,
                        category = PrivateSpaceCategory.classifyExtension(ext),
                        originalBytes = meta.optLong("originalBytes", cipherFile.length()),
                        cipherBytes = cipherFile.length(),
                        createdAtMs = meta.optLong("createdAtMs", cipherFile.lastModified()),
                        sourceAppPkg = meta.optString("sourceAppPkg", ""),
                        sourceAppLabel = meta.optString("sourceAppLabel", "受保护应用")
                    )
                    indexedByPath[item.cipherPath] = item
                    dirtyIndex = true
                }
            }
        }

        val sorted = indexedByPath.values.sortedByDescending { it.createdAtMs }
        if (dirtyIndex) {
            saveEncryptedIndexInternal(indexFile, sorted, passwordChars)
        }
        return@withLock sorted
    }

    private fun parseIndexJson(raw: String): List<PrivateVaultItem> {
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<PrivateVaultItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val catName = obj.optString("category", PrivateSpaceCategory.DOCUMENT.name)
                val cat = runCatching { PrivateSpaceCategory.valueOf(catName) }.getOrDefault(PrivateSpaceCategory.DOCUMENT)
                val cipherPath = obj.optString("cipherPath")
                if (cipherPath.isNotBlank()) {
                    list.add(
                        PrivateVaultItem(
                            id = obj.optString("id"),
                            cipherPath = cipherPath,
                            disguisedFileName = obj.optString("disguisedFileName"),
                            originalName = obj.optString("originalName"),
                            extension = obj.optString("extension"),
                            category = cat,
                            originalBytes = obj.optLong("originalBytes"),
                            cipherBytes = obj.optLong("cipherBytes"),
                            createdAtMs = obj.optLong("createdAtMs"),
                            sourceAppPkg = obj.optString("sourceAppPkg"),
                            sourceAppLabel = obj.optString("sourceAppLabel")
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun saveEncryptedIndexInternal(indexFile: File, items: List<PrivateVaultItem>, passwordChars: CharArray) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("cipherPath", item.cipherPath)
                put("disguisedFileName", item.disguisedFileName)
                put("originalName", item.originalName)
                put("extension", item.extension)
                put("category", item.category.name)
                put("originalBytes", item.originalBytes)
                put("cipherBytes", item.cipherBytes)
                put("createdAtMs", item.createdAtMs)
                put("sourceAppPkg", item.sourceAppPkg)
                put("sourceAppLabel", item.sourceAppLabel)
            })
        }
        val encrypted = SafeVaultCryptoEngine.encryptSmallBlob(arr.toString().toByteArray(Charsets.UTF_8), passwordChars)
        val tmp = File(indexFile.parentFile, ".idx_${System.nanoTime()}.tmp")
        tmp.writeBytes(encrypted)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * 将单个刚下载的公开文件实时加密并混淆后缀移入 `Android/data/.../.sys_logs_bin`，然后删除公开原件并从系统相册抹除记录。
     */
    suspend fun ingestFileIntoPrivateVault(
        context: Context,
        sourceFile: File,
        sourceAppPkg: String,
        sourceAppLabel: String
    ): PrivateVaultItem? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) return@withContext null
        val n = sourceFile.name
        if (n.startsWith(".") || n.endsWith(".tmp", true) || n.endsWith(".crdownload", true) || n.endsWith(".part", true)) {
            return@withContext null
        }
        if (inFlightPaths.putIfAbsent(sourceFile.absolutePath, true) != null) return@withContext null

        try {
            return@withContext ingestLock.withLock {
                if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) return@withLock null
                val config = AppPrivacySettingsStore.load(context)
                if (!config.hasPassword) return@withLock null
                val pwChars = getIngestPasswordChars(context, config) ?: return@withLock null

                try {
                    val privateDir = getPrivateStorageDir(context)
                    var destFile = File(privateDir, generateDisguisedFileName())
                    while (destFile.exists()) {
                        destFile = File(privateDir, generateDisguisedFileName())
                    }
                    val origName = sourceFile.name
                    val ext = sourceFile.extension.lowercase(Locale.US)
                    val category = PrivateSpaceCategory.classifyExtension(ext)
                    val origBytes = sourceFile.length()
                    val now = System.currentTimeMillis()

                    val ok = SafeVaultCryptoEngine.encryptSingleFileToCustomPath(
                        sourceFile = sourceFile,
                        destFile = destFile,
                        passwordChars = pwChars.copyOf(),
                        extraMeta = mapOf(
                            "extension" to ext,
                            "category" to category.name,
                            "sourceAppPkg" to sourceAppPkg,
                            "sourceAppLabel" to sourceAppLabel
                        ),
                        deleteSourceAfterSuccess = false
                    )
                    if (!ok || !destFile.exists()) return@withLock null

                    // 彻底移除公开原文件并清理系统媒体库索引，防止出现在系统相册
                    val origPath = sourceFile.absolutePath
                    runCatching { sourceFile.delete() }
                    purgeFromMediaStore(context, origPath)

                    val entry = PrivateVaultItem(
                        id = destFile.name,
                        cipherPath = destFile.absolutePath,
                        disguisedFileName = destFile.name,
                        originalName = origName,
                        extension = ext,
                        category = category,
                        originalBytes = origBytes,
                        cipherBytes = destFile.length(),
                        createdAtMs = now,
                        sourceAppPkg = sourceAppPkg,
                        sourceAppLabel = sourceAppLabel
                    )

                    // 若当前索引存在或会话处于解锁状态，立即更新加密索引
                    indexMutex.withLock {
                        val indexFile = File(privateDir, INDEX_FILE_NAME)
                        val existing = if (indexFile.exists() && indexFile.length() > 0L) {
                            SafeVaultCryptoEngine.decryptSmallBlob(indexFile.readBytes(), pwChars)
                                ?.let { parseIndexJson(String(it, Charsets.UTF_8)) }
                                .orEmpty()
                        } else emptyList()
                        val updated = (listOf(entry) + existing.filter { it.cipherPath != entry.cipherPath })
                        saveEncryptedIndexInternal(indexFile, updated, pwChars)
                        if (AppPrivacySession.isUnlocked) {
                            withContext(Dispatchers.Main) {
                                AppPrivacySession.notifyCatalogUpdated(updated)
                            }
                        }
                    }
                    entry
                } finally {
                    Arrays.fill(pwChars, '\u0000')
                }
            }
        } finally {
            inFlightPaths.remove(sourceFile.absolutePath)
        }
    }

    /**
     * 扫描所有配置受保护应用的下载目录并加密移入私密空间。
     */
    suspend fun scanAndIngestWatchedFolders(context: Context): Int = withContext(Dispatchers.IO) {
        val config = AppPrivacySettingsStore.load(context)
        if (!config.isEnabled || !config.hasPassword) return@withContext 0
        val watchTargets = resolveWatchedDirectories(context, config)
        var ingested = 0
        for ((dir, pkg, label) in watchTargets) {
            if (!dir.exists() || !dir.isDirectory) continue
            val files = dir.listFiles().orEmpty()
            for (f in files) {
                if (f.isFile && !f.name.startsWith(".")) {
                    // 跳过 1 秒内仍在被写入的下载临时状态，避免截断正在下载的视频
                    if (System.currentTimeMillis() - f.lastModified() < 1000L) continue
                    if (ingestFileIntoPrivateVault(context, f, pkg, label) != null) {
                        ingested++
                    }
                }
            }
        }
        ingested
    }

    suspend fun decryptEntryForPreview(context: Context, entry: PrivateVaultItem): FileItem? = withContext(Dispatchers.IO) {
        val pw = AppPrivacySession.copyUnlockedPassword() ?: return@withContext null
        try {
            val previewRoot = File(getPreviewCacheDir(context), entry.id.substringBeforeLast('.'))
            val res = SafeVaultCryptoEngine.decryptStealthToDir(
                cipherFile = File(entry.cipherPath),
                targetBaseDir = previewRoot,
                passwordChars = pw.copyOf(),
                isTemporaryPreview = true,
                allowOverwriteExisting = true,
                deleteCipherAfterSuccess = false
            )
            val f = res.restoredTarget
            FileItem(
                path = f.absolutePath,
                name = f.name,
                isDirectory = false,
                sizeBytes = f.length(),
                lastModified = entry.createdAtMs,
                extension = f.extension.lowercase(Locale.US),
                category = StorageCategory.classify(f)
            )
        } finally {
            Arrays.fill(pw, '\u0000')
        }
    }

    suspend fun exportEntryToPublicDownloads(
        context: Context,
        entry: PrivateVaultItem,
        deleteCipherAfterRestore: Boolean
    ): File? = withContext(Dispatchers.IO) {
        val pw = AppPrivacySession.copyUnlockedPassword() ?: return@withContext null
        try {
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "GMY_Restored"
            ).apply { mkdirs() }
            val res = SafeVaultCryptoEngine.decryptStealthToDir(
                cipherFile = File(entry.cipherPath),
                targetBaseDir = outDir,
                passwordChars = pw.copyOf(),
                isTemporaryPreview = false,
                allowOverwriteExisting = false,
                deleteCipherAfterSuccess = deleteCipherAfterRestore
            )
            MediaScannerConnection.scanFile(context, arrayOf(res.restoredTarget.absolutePath), null, null)
            if (deleteCipherAfterRestore) {
                removeEntryFromIndexOnly(context, entry.cipherPath, pw)
            }
            res.restoredTarget
        } finally {
            Arrays.fill(pw, '\u0000')
        }
    }

    suspend fun deleteEntryPermanently(context: Context, entry: PrivateVaultItem): Boolean = withContext(Dispatchers.IO) {
        val pw = AppPrivacySession.copyUnlockedPassword() ?: return@withContext false
        try {
            val deleted = runCatching { File(entry.cipherPath).delete() }.getOrDefault(false)
            if (deleted || !File(entry.cipherPath).exists()) {
                removeEntryFromIndexOnly(context, entry.cipherPath, pw)
                true
            } else {
                false
            }
        } finally {
            Arrays.fill(pw, '\u0000')
        }
    }

    private suspend fun removeEntryFromIndexOnly(context: Context, cipherPath: String, pwChars: CharArray) {
        indexMutex.withLock {
            val privateDir = getPrivateStorageDir(context)
            val indexFile = File(privateDir, INDEX_FILE_NAME)
            val existing = if (indexFile.exists() && indexFile.length() > 0L) {
                SafeVaultCryptoEngine.decryptSmallBlob(indexFile.readBytes(), pwChars)
                    ?.let { parseIndexJson(String(it, Charsets.UTF_8)) }
                    .orEmpty()
            } else emptyList()
            val updated = existing.filter { it.cipherPath != cipherPath && File(it.cipherPath).exists() }
            saveEncryptedIndexInternal(indexFile, updated, pwChars)
            if (AppPrivacySession.isUnlocked) {
                withContext(Dispatchers.Main) {
                    AppPrivacySession.notifyCatalogUpdated(updated)
                }
            }
        }
    }

    private fun purgeFromMediaStore(context: Context, absolutePath: String) {
        runCatching {
            val cr = context.contentResolver
            val uri = MediaStore.Files.getContentUri("external")
            cr.query(uri, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DATA}=?", arrayOf(absolutePath), null)?.use { c ->
                if (c.moveToFirst()) {
                    val id = c.getLong(0)
                    cr.delete(ContentUris.withAppendedId(uri, id), null, null)
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(absolutePath), null, null)
        }
    }
}

/**
 * 轻量级应用下载监听器：结合 MediaStore ContentObserver 与目录 FileObserver，
 * 在后台存活期间自动拦截 X / 受保护应用下载的图片、视频与文档并静默加密移入私密空间。
 */
object AppPrivacyDownloadWatcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaObserver: ContentObserver? = null
    private val fileObservers = mutableListOf<FileObserver>()
    private var scanJob: Job? = null
    @Volatile
    private var isStarted = false

    fun refreshWatcher(context: Context) {
        val appCtx = context.applicationContext
        val cfg = AppPrivacySettingsStore.load(appCtx)
        if (!cfg.isEnabled || !cfg.hasPassword || (cfg.protectedPackages.isEmpty() && cfg.customWatchDirs.isEmpty())) {
            stop(appCtx)
            return
        }
        start(appCtx)
    }

    @Synchronized
    fun start(context: Context) {
        val appCtx = context.applicationContext
        val cfg = AppPrivacySettingsStore.load(appCtx)
        if (!cfg.isEnabled || !cfg.hasPassword) return
        stopObserversOnly(appCtx)

        val handler = Handler(Looper.getMainLooper())
        val obs = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleSweep(appCtx, 1300L)
            }
        }
        runCatching {
            appCtx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
            appCtx.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, obs)
            appCtx.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, obs)
        }
        mediaObserver = obs

        val targets = AppPrivacyVaultEngine.resolveWatchedDirectories(appCtx, cfg)
        targets.forEach { (dir, pkg, label) ->
            if (dir.exists() && dir.isDirectory) {
                runCatching {
                    @Suppress("DEPRECATION")
                    val fo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        object : FileObserver(dir, CLOSE_WRITE or MOVED_TO) {
                            override fun onEvent(event: Int, path: String?) {
                                if (!path.isNullOrBlank() && !path.startsWith(".")) {
                                    scope.launch {
                                        delay(1200L)
                                        AppPrivacyVaultEngine.ingestFileIntoPrivateVault(appCtx, File(dir, path), pkg, label)
                                    }
                                }
                            }
                        }
                    } else {
                        object : FileObserver(dir.absolutePath, CLOSE_WRITE or MOVED_TO) {
                            override fun onEvent(event: Int, path: String?) {
                                if (!path.isNullOrBlank() && !path.startsWith(".")) {
                                    scope.launch {
                                        delay(1200L)
                                        AppPrivacyVaultEngine.ingestFileIntoPrivateVault(appCtx, File(dir, path), pkg, label)
                                    }
                                }
                            }
                        }
                    }
                    fo.startWatching()
                    fileObservers.add(fo)
                }
            }
        }
        isStarted = true
        scheduleSweep(appCtx, 500L)
    }

    fun triggerImmediateSweep(context: Context) {
        val appCtx = context.applicationContext
        val cfg = AppPrivacySettingsStore.load(appCtx)
        if (!cfg.isEnabled || !cfg.hasPassword) return
        if (!isStarted) start(appCtx) else scheduleSweep(appCtx, 300L)
    }

    private fun scheduleSweep(context: Context, delayMs: Long) {
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(delayMs)
            AppPrivacyVaultEngine.scanAndIngestWatchedFolders(context)
        }
    }

    @Synchronized
    fun stop(context: Context) {
        stopObserversOnly(context.applicationContext)
        isStarted = false
    }

    private fun stopObserversOnly(appCtx: Context) {
        mediaObserver?.let { runCatching { appCtx.contentResolver.unregisterContentObserver(it) } }
        mediaObserver = null
        fileObservers.forEach { runCatching { it.stopWatching() } }
        fileObservers.clear()
        scanJob?.cancel()
        scanJob = null
    }
}

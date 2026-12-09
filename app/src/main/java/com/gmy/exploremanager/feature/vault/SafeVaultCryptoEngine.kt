package com.gmy.exploremanager.feature.vault

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 支持的对称加密算法套件（供用户在安全库右上角 ⋮ 设置中自由选用）
 */
enum class VaultCipherAlgorithm(
    val id: Byte,
    val displayName: String,
    val shortBadge: String,
    val description: String,
    val keyBits: Int,
    val isCipherSupported: () -> Boolean = { true }
) {
    AES_256_GCM(
        id = 1,
        displayName = "AES-256-GCM（推荐）",
        shortBadge = "AES-256-GCM",
        description = "硬件加速 256 位对称认证加密，兼顾极速吞吐与防篡改校验",
        keyBits = 256
    ),
    AES_128_GCM(
        id = 2,
        displayName = "AES-128-GCM（极速）",
        shortBadge = "AES-128-GCM",
        description = "轻量 128 位认证加密，大体积视频/文件夹加密更快",
        keyBits = 128
    ),
    AES_256_CTR_HMAC(
        id = 3,
        displayName = "AES-256-CTR + HMAC",
        shortBadge = "AES-256-CTR",
        description = "对标 EDS Lite 的流模式 CTR + HmacSHA256 认证加密",
        keyBits = 256
    ),
    AES_256_CBC_HMAC(
        id = 4,
        displayName = "AES-256-CBC + HMAC",
        shortBadge = "AES-256-CBC",
        description = "经典分组链接 CBC + PKCS5 + HmacSHA256 完整校验",
        keyBits = 256
    ),
    CHACHA20_POLY1305(
        id = 5,
        displayName = "ChaCha20-Poly1305",
        shortBadge = "ChaCha20",
        description = "现代高速流密码 AEAD（Android 9+ 系统支持）",
        keyBits = 256,
        isCipherSupported = {
            runCatching { Cipher.getInstance("ChaCha20-Poly1305") }.isSuccess
        }
    );

    companion object {
        fun fromId(id: Byte): VaultCipherAlgorithm = entries.firstOrNull { it.id == id } ?: AES_256_GCM
    }
}

/**
 * 密钥派生函数 KDF（对标 EDS Lite HMACSHA512KDF）
 */
enum class VaultKdfMode(
    val id: Byte,
    val displayName: String,
    val iterations: Int
) {
    PBKDF2_SHA512(1, "PBKDF2-HMAC-SHA512（高强度 · 65536 轮）", 65_536),
    PBKDF2_SHA256(2, "PBKDF2-HMAC-SHA256（快速 · 32768 轮）", 32_768);

    companion object {
        fun fromId(id: Byte): VaultKdfMode = entries.firstOrNull { it.id == id } ?: PBKDF2_SHA512
    }
}

/**
 * 加密后源文件处理与输出方式
 */
enum class EncryptSaveMode(val title: String, val desc: String) {
    KEEP_SOURCE_VAULT(
        title = "保留源文件 · 另存至安全库",
        desc = "源文件保持不动，加密文件保存在安全库专属目录 (.gmy_vault)"
    ),
    KEEP_SOURCE_ALONGSIDE(
        title = "保留源文件 · 同目录另存一份",
        desc = "源文件保持不动，在原路径旁生成加密文件 (.gmyenc)"
    ),
    KEEP_SOURCE_CUSTOM_DIR(
        title = "保留源文件 · 另存到指定目录",
        desc = "源文件保持不动，加密后另存一份到您指定的文件夹"
    ),
    DELETE_SOURCE_KEEP_ENCRYPTED(
        title = "仅留加密文件 · 删除源文件",
        desc = "加密完成并校验成功后自动移除源文件/文件夹，最大化保护隐私"
    )
}

/**
 * 点击 .gmyenc 加密文件并验证密码后的默认处理动作
 */
enum class DecryptOpenAction(val title: String, val desc: String) {
    PREVIEW_DIRECT(
        title = "直接预览（不保存还原文件）",
        desc = "点开验证密码即在内建预览器查看图片/视频/音频/文档/文件夹，退出自动清理缓存"
    ),
    RESTORE_KEEP_CIPHER(
        title = "保留原文件 · 另存一份还原文件",
        desc = "保留原 .gmyenc 密文不动，按设置的解密输出目录另存一份还原件"
    ),
    RESTORE_DELETE_CIPHER(
        title = "解密还原并移除原 .gmyenc",
        desc = "将文件/文件夹还原到输出目录后自动删除原加密文件"
    )
}

/**
 * 解密保存时的输出目录位置（统一收纳在安全库右上角 ⋮ 设置中）
 */
enum class DecryptOutputMode(val title: String, val desc: String) {
    SAME_DIR_AS_CIPHER(
        title = "恢复到密文所在目录",
        desc = "直接还原到当前 .gmyenc 文件的同级目录"
    ),
    VAULT_DECRYPTED_DIR(
        title = "另存到安全库解密目录",
        desc = "统一存放到 .gmy_vault/Decrypted 目录"
    ),
    CUSTOM_DIR(
        title = "另存到自定义目录",
        desc = "使用您在设置中指定的固定文件夹"
    )
}

/**
 * 密码库条目（仅保存 Android KeyStore AES-256-GCM 密封后的密文 + 不可逆短指纹，任何入口绝不展示明文）
 */
data class SealedPasswordEntry(
    val id: String,
    val label: String,
    val cipherB64: String,
    val ivB64: String,
    val createdAtMs: Long,
    val selectedAtMs: Long,
    val isSelectedForDefault: Boolean,
    val shortFingerprint: String
)

data class SafeVaultConfig(
    val passwordLibrary: List<SealedPasswordEntry> = emptyList(),
    val useVaultDefaultForEncryption: Boolean = true,
    val defaultAlgorithm: VaultCipherAlgorithm = VaultCipherAlgorithm.AES_256_GCM,
    val defaultKdf: VaultKdfMode = VaultKdfMode.PBKDF2_SHA512,
    val defaultEncryptSaveMode: EncryptSaveMode = EncryptSaveMode.KEEP_SOURCE_ALONGSIDE,
    val customEncryptOutDirPath: String = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
    val defaultDecryptOpenAction: DecryptOpenAction = DecryptOpenAction.PREVIEW_DIRECT,
    val defaultDecryptOutputMode: DecryptOutputMode = DecryptOutputMode.SAME_DIR_AS_CIPHER,
    val customDecryptOutDirPath: String = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
) {
    /**
     * 若有多个条目同时开启默认加密，始终取最新创建/启用（selectedAtMs 最大）的那一个
     */
    fun activeDefaultPasswordEntry(): SealedPasswordEntry? {
        return passwordLibrary
            .filter { it.isSelectedForDefault }
            .maxByOrNull { maxOf(it.selectedAtMs, it.createdAtMs) }
    }
}

/**
 * Android KeyStore 密封加密器：密码存入密码库后立即转为硬件密钥密文，UI 与持久化层彻底消除明文
 */
private object SealedPasswordKeystore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "gmy_safe_vault_pwd_seal_v1"
    private const val PREF_FALLBACK = "gmy_safe_vault_seal_fallback"
    private const val KEY_FALLBACK_RAW = "fallback_aes_b64"

    private fun getOrCreateKey(context: Context): SecretKey {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            kg.init(spec)
            return kg.generateKey()
        }
        val prefs = context.getSharedPreferences(PREF_FALLBACK, Context.MODE_PRIVATE)
        val existingB64 = prefs.getString(KEY_FALLBACK_RAW, null)
        val rawBytes = if (existingB64 != null) {
            Base64.decode(existingB64, Base64.NO_WRAP)
        } else {
            ByteArray(32).apply {
                SecureRandom().nextBytes(this)
                prefs.edit().putString(KEY_FALLBACK_RAW, Base64.encodeToString(this, Base64.NO_WRAP)).apply()
            }
        }
        return SecretKeySpec(rawBytes, "AES")
    }

    fun sealChars(context: Context, passwordChars: CharArray): Pair<String, String> {
        val plainBytes = charsToUtf8Bytes(passwordChars)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(context))
            val enc = cipher.doFinal(plainBytes)
            val iv = cipher.iv
            Base64.encodeToString(enc, Base64.NO_WRAP) to Base64.encodeToString(iv, Base64.NO_WRAP)
        } finally {
            Arrays.fill(plainBytes, 0.toByte())
        }
    }

    fun unsealToChars(context: Context, entry: SealedPasswordEntry): CharArray? {
        return runCatching {
            val enc = Base64.decode(entry.cipherB64, Base64.NO_WRAP)
            val iv = Base64.decode(entry.ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(context), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(enc)
            try {
                val decoded = Charsets.UTF_8.decode(ByteBuffer.wrap(plain))
                val chars = CharArray(decoded.remaining())
                decoded.get(chars)
                if (decoded.hasArray()) Arrays.fill(decoded.array(), '\u0000')
                chars
            } finally {
                Arrays.fill(plain, 0.toByte())
            }
        }.getOrNull()
    }

    fun shortFingerprint(passwordChars: CharArray): String {
        val bytes = charsToUtf8Bytes(passwordChars)
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            String.format(Locale.US, "%02X%02X", digest[0].toInt() and 0xFF, digest[1].toInt() and 0xFF)
        } finally {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    private fun charsToUtf8Bytes(chars: CharArray): ByteArray {
        val cb = CharBuffer.wrap(chars)
        val bb = Charsets.UTF_8.encode(cb)
        val out = ByteArray(bb.remaining())
        bb.get(out)
        if (bb.hasArray()) Arrays.fill(bb.array(), 0.toByte())
        return out
    }
}

/**
 * 进程级临时密封会话凭证（绝不以 String 或明文字节形式驻留内存）：
 * 仅在当前进程生成一把随机一次性 AES-256 会话密钥，将已验证的口令立即封装为 GCM 密文令牌，
 * 明文临时数组即刻清零；退出软件或锁定会话后随进程/密文清零彻底销毁。
 */
object SessionVaultPasswordCache {
    private data class SealedSessionToken(
        val digestHex: String,
        val cipherBytes: ByteArray,
        val iv: ByteArray
    ) {
        fun wipe() {
            Arrays.fill(cipherBytes, 0.toByte())
            Arrays.fill(iv, 0.toByte())
        }
    }

    private val lock = Any()
    private val sealedTokens = LinkedHashMap<String, SealedSessionToken>()
    private var ephemeralSessionKey: SecretKey = generateEphemeralKey()

    @Volatile
    var sessionVersion: Int = 0
        private set

    private fun generateEphemeralKey(): SecretKey {
        val kg = KeyGenerator.getInstance("AES")
        kg.init(256)
        return kg.generateKey()
    }

    private fun charsToUtf8AndDigest(passwordChars: CharArray): Pair<ByteArray, String> {
        val cb = CharBuffer.wrap(passwordChars)
        val bb = Charsets.UTF_8.encode(cb)
        val raw = ByteArray(bb.remaining())
        bb.get(raw)
        if (bb.hasArray()) Arrays.fill(bb.array(), 0.toByte())
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
        val hex = digest.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
        return raw to hex
    }

    fun recordVerified(passwordChars: CharArray) {
        if (passwordChars.isEmpty()) return
        val (rawBytes, digestHex) = charsToUtf8AndDigest(passwordChars)
        try {
            synchronized(lock) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, ephemeralSessionKey)
                val enc = cipher.doFinal(rawBytes)
                val iv = cipher.iv
                sealedTokens.remove(digestHex)?.wipe()
                sealedTokens[digestHex] = SealedSessionToken(digestHex, enc, iv)
                sessionVersion++
            }
        } finally {
            Arrays.fill(rawBytes, 0.toByte())
        }
    }

    fun getCandidatesLatestFirst(): List<CharArray> {
        return synchronized(lock) {
            sealedTokens.values.toList().asReversed().mapNotNull { token ->
                runCatching {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, ephemeralSessionKey, GCMParameterSpec(128, token.iv))
                    val plain = cipher.doFinal(token.cipherBytes)
                    try {
                        val decoded = Charsets.UTF_8.decode(ByteBuffer.wrap(plain))
                        val chars = CharArray(decoded.remaining())
                        decoded.get(chars)
                        if (decoded.hasArray()) Arrays.fill(decoded.array(), '\u0000')
                        chars
                    } finally {
                        Arrays.fill(plain, 0.toByte())
                    }
                }.getOrNull()
            }
        }
    }

    fun hasCached(): Boolean = synchronized(lock) { sealedTokens.isNotEmpty() }

    fun countCached(): Int = synchronized(lock) { sealedTokens.size }

    fun clearAll() {
        synchronized(lock) {
            sealedTokens.values.forEach { it.wipe() }
            sealedTokens.clear()
            ephemeralSessionKey = generateEphemeralKey()
            sessionVersion++
        }
    }
}

/**
 * 安全库偏好设置与密封密码库持久化仓库
 */
object SafeVaultSettingsStore {
    private const val PREF_NAME = "gmy_safe_vault_settings_v3"
    private const val KEY_PWD_LIBRARY_JSON = "sealed_pwd_library_json"
    private const val KEY_USE_DEFAULT_FOR_ENCRYPT = "use_vault_default_for_encrypt"
    private const val KEY_ALG_ID = "default_alg_id"
    private const val KEY_KDF_ID = "default_kdf_id"
    private const val KEY_ENC_SAVE_MODE = "enc_save_mode"
    private const val KEY_CUSTOM_ENC_DIR = "custom_enc_dir"
    private const val KEY_DEC_OPEN_ACTION = "dec_open_action"
    private const val KEY_DEC_OUT_MODE = "dec_out_mode"
    private const val KEY_CUSTOM_DEC_DIR = "custom_dec_dir"

    fun load(context: Context): SafeVaultConfig {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val libJson = prefs.getString(KEY_PWD_LIBRARY_JSON, "[]") ?: "[]"
        val entries = parseLibrary(libJson)
        val alg = VaultCipherAlgorithm.fromId(prefs.getInt(KEY_ALG_ID, VaultCipherAlgorithm.AES_256_GCM.id.toInt()).toByte())
            .let { if (it.isCipherSupported()) it else VaultCipherAlgorithm.AES_256_GCM }
        val kdf = VaultKdfMode.fromId(prefs.getInt(KEY_KDF_ID, VaultKdfMode.PBKDF2_SHA512.id.toInt()).toByte())
        val encMode = runCatching {
            EncryptSaveMode.valueOf(prefs.getString(KEY_ENC_SAVE_MODE, EncryptSaveMode.KEEP_SOURCE_ALONGSIDE.name)!!)
        }.getOrDefault(EncryptSaveMode.KEEP_SOURCE_ALONGSIDE)
        val decAction = runCatching {
            DecryptOpenAction.valueOf(prefs.getString(KEY_DEC_OPEN_ACTION, DecryptOpenAction.PREVIEW_DIRECT.name)!!)
        }.getOrDefault(DecryptOpenAction.PREVIEW_DIRECT)
        val decOutMode = runCatching {
            DecryptOutputMode.valueOf(prefs.getString(KEY_DEC_OUT_MODE, DecryptOutputMode.SAME_DIR_AS_CIPHER.name)!!)
        }.getOrDefault(DecryptOutputMode.SAME_DIR_AS_CIPHER)

        val defaultDl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        return SafeVaultConfig(
            passwordLibrary = entries,
            useVaultDefaultForEncryption = prefs.getBoolean(KEY_USE_DEFAULT_FOR_ENCRYPT, true),
            defaultAlgorithm = alg,
            defaultKdf = kdf,
            defaultEncryptSaveMode = encMode,
            customEncryptOutDirPath = prefs.getString(KEY_CUSTOM_ENC_DIR, defaultDl) ?: defaultDl,
            defaultDecryptOpenAction = decAction,
            defaultDecryptOutputMode = decOutMode,
            customDecryptOutDirPath = prefs.getString(KEY_CUSTOM_DEC_DIR, defaultDl) ?: defaultDl
        )
    }

    fun save(context: Context, config: SafeVaultConfig) {
        val arr = JSONArray()
        config.passwordLibrary.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("label", e.label)
                    put("cipherB64", e.cipherB64)
                    put("ivB64", e.ivB64)
                    put("createdAtMs", e.createdAtMs)
                    put("selectedAtMs", e.selectedAtMs)
                    put("isSelectedForDefault", e.isSelectedForDefault)
                    put("shortFingerprint", e.shortFingerprint)
                }
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PWD_LIBRARY_JSON, arr.toString())
            .putBoolean(KEY_USE_DEFAULT_FOR_ENCRYPT, config.useVaultDefaultForEncryption)
            .putInt(KEY_ALG_ID, config.defaultAlgorithm.id.toInt())
            .putInt(KEY_KDF_ID, config.defaultKdf.id.toInt())
            .putString(KEY_ENC_SAVE_MODE, config.defaultEncryptSaveMode.name)
            .putString(KEY_CUSTOM_ENC_DIR, config.customEncryptOutDirPath)
            .putString(KEY_DEC_OPEN_ACTION, config.defaultDecryptOpenAction.name)
            .putString(KEY_DEC_OUT_MODE, config.defaultDecryptOutputMode.name)
            .putString(KEY_CUSTOM_DEC_DIR, config.customDecryptOutDirPath)
            .apply()
    }

    fun addSealedPassword(
        context: Context,
        labelInput: String,
        passwordChars: CharArray,
        enableAsDefault: Boolean
    ): SafeVaultConfig {
        require(passwordChars.isNotEmpty()) { "密码不能为空" }
        val current = load(context)
        val now = System.currentTimeMillis()
        val finalLabel = labelInput.trim().ifBlank { "密码 ${current.passwordLibrary.size + 1}" }
        val fp = SealedPasswordKeystore.shortFingerprint(passwordChars)
        val (cipherB64, ivB64) = SealedPasswordKeystore.sealChars(context, passwordChars)
        Arrays.fill(passwordChars, '\u0000')

        val newEntry = SealedPasswordEntry(
            id = UUID.randomUUID().toString(),
            label = finalLabel,
            cipherB64 = cipherB64,
            ivB64 = ivB64,
            createdAtMs = now,
            selectedAtMs = now,
            isSelectedForDefault = enableAsDefault,
            shortFingerprint = fp
        )
        val updated = current.copy(passwordLibrary = listOf(newEntry) + current.passwordLibrary)
        save(context, updated)
        return updated
    }

    fun togglePasswordDefault(context: Context, entryId: String, enabled: Boolean): SafeVaultConfig {
        val current = load(context)
        val now = System.currentTimeMillis()
        val updatedList = current.passwordLibrary.map { e ->
            if (e.id == entryId) {
                e.copy(
                    isSelectedForDefault = enabled,
                    selectedAtMs = if (enabled) now else e.selectedAtMs
                )
            } else e
        }
        val updated = current.copy(passwordLibrary = updatedList)
        save(context, updated)
        return updated
    }

    fun deletePasswordEntry(context: Context, entryId: String): SafeVaultConfig {
        val current = load(context)
        val updated = current.copy(passwordLibrary = current.passwordLibrary.filterNot { it.id == entryId })
        save(context, updated)
        return updated
    }

    fun unsealActiveEncryptionPassword(context: Context, entry: SealedPasswordEntry): CharArray? {
        return SealedPasswordKeystore.unsealToChars(context, entry)
    }

    private fun parseLibrary(jsonStr: String): List<SealedPasswordEntry> {
        return runCatching {
            val arr = JSONArray(jsonStr)
            val list = ArrayList<SealedPasswordEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    SealedPasswordEntry(
                        id = obj.optString("id"),
                        label = obj.optString("label", "密码"),
                        cipherB64 = obj.optString("cipherB64"),
                        ivB64 = obj.optString("ivB64"),
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        selectedAtMs = obj.optLong("selectedAtMs", 0L),
                        isSelectedForDefault = obj.optBoolean("isSelectedForDefault", false),
                        shortFingerprint = obj.optString("shortFingerprint", "----")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}

data class VaultEncryptedEntry(
    val file: File,
    val name: String,
    val parentDisplay: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val algorithm: VaultCipherAlgorithm = VaultCipherAlgorithm.AES_256_GCM
)

data class VaultHeaderSummary(
    val formatVersion: Byte,
    val algorithm: VaultCipherAlgorithm,
    val kdfMode: VaultKdfMode
)

data class VaultEncryptResult(
    val outputFile: File,
    val originalCount: Int,
    val sourceTotalBytes: Long,
    val outputBytes: Long,
    val sourceDeleted: Boolean,
    val algorithm: VaultCipherAlgorithm
)

data class VaultDecryptResult(
    val restoredTarget: File,
    val originalName: String,
    val isDirectoryArchive: Boolean,
    val restoredFileCount: Int,
    val restoredBytes: Long,
    val cipherDeleted: Boolean,
    val isTemporaryPreview: Boolean = false
)

private data class VaultMetadataHeader(
    val originalName: String,
    val isDirectoryBundle: Boolean,
    val originalBytes: Long,
    val itemCount: Int,
    val createdAtMs: Long
)

private data class DerivedKeyMaterial(
    val cipherKeyBytes: ByteArray,
    val macKeyBytes: ByteArray?
) {
    fun wipe() {
        Arrays.fill(cipherKeyBytes, 0.toByte())
        macKeyBytes?.let { Arrays.fill(it, 0.toByte()) }
    }
}

/**
 * 安全库多算法对称加解密引擎（支持 V1 兼容读取 & V2 多算法头标识 + 全盘并发扫描）
 */
object SafeVaultCryptoEngine {
    const val VAULT_EXTENSION = "gmyenc"
    private val MAGIC = byteArrayOf(
        'G'.code.toByte(), 'M'.code.toByte(), 'Y'.code.toByte(),
        'V'.code.toByte(), 'A'.code.toByte(), 'U'.code.toByte(),
        'L'.code.toByte(), 'T'.code.toByte(), 0x01
    )
    private const val FORMAT_VERSION_V1: Byte = 1
    private const val FORMAT_VERSION_V2: Byte = 2
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val HMAC_BYTES = 32
    private const val CHUNK_SIZE = 512 * 1024

    @Volatile
    var vaultVersion: Int = 0
        private set

    fun getDefaultVaultDir(): File {
        val dir = File(Environment.getExternalStorageDirectory(), ".gmy_vault")
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    fun getDefaultDecryptedDir(): File {
        val dir = File(getDefaultVaultDir(), "Decrypted")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getPreviewCacheRoot(context: Context): File {
        val dir = File(context.cacheDir, "vault_preview")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun clearPreviewCache(context: Context): Long {
        val dir = File(context.cacheDir, "vault_preview")
        if (!dir.exists()) return 0L
        var freed = 0L
        dir.walkTopDown().forEach { if (it.isFile) freed += it.length() }
        dir.deleteRecursively()
        return freed
    }

    fun countVaultItems(): Int {
        val dir = File(Environment.getExternalStorageDirectory(), ".gmy_vault")
        if (!dir.exists()) return 0
        return dir.listFiles()?.count {
            it.isFile && it.extension.equals(VAULT_EXTENSION, ignoreCase = true)
        } ?: 0
    }

    fun peekHeaderSummary(cipherFile: File): VaultHeaderSummary? {
        if (!cipherFile.exists() || !cipherFile.isFile || cipherFile.length() < MAGIC.size + 2) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(cipherFile), 128)).use { dis ->
                val magicRead = ByteArray(MAGIC.size)
                dis.readFully(magicRead)
                if (!magicRead.contentEquals(MAGIC)) return null
                val ver = dis.readByte()
                when (ver) {
                    FORMAT_VERSION_V1 -> VaultHeaderSummary(
                        formatVersion = ver,
                        algorithm = VaultCipherAlgorithm.AES_256_GCM,
                        kdfMode = VaultKdfMode.PBKDF2_SHA512
                    )
                    FORMAT_VERSION_V2 -> {
                        val alg = VaultCipherAlgorithm.fromId(dis.readByte())
                        val kdf = VaultKdfMode.fromId(dis.readByte())
                        VaultHeaderSummary(ver, alg, kdf)
                    }
                    else -> null
                }
            }
        }.getOrNull()
    }

    /**
     * 全盘扫描手机存储中所有的 .gmyenc 加密文件（涵盖安全库 .gmy_vault 与任意外部目录如 Download/DCIM/Documents 等），按修改时间降序排好
     */
    suspend fun scanAllEncryptedFiles(context: Context): List<VaultEncryptedEntry> = withContext(Dispatchers.IO) {
        val foundMap = ConcurrentHashMap<String, File>()

        fun acceptCipherFile(f: File) {
            if (f.isFile && f.extension.equals(VAULT_EXTENSION, ignoreCase = true) && f.length() > 0L) {
                foundMap.putIfAbsent(f.absolutePath, f)
            }
        }

        // 1. 先直接扫安全库隐藏目录 (.gmy_vault 含 .nomedia，MediaStore 不会收录它)
        val vaultDir = getDefaultVaultDir()
        vaultDir.listFiles().orEmpty().forEach { acceptCipherFile(it) }

        // 2. 查询 MediaStore 索引库中的 .gmyenc
        runCatching {
            val proj = arrayOf(MediaStore.Files.FileColumns.DATA)
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                proj,
                "${MediaStore.Files.FileColumns.DATA} LIKE ?",
                arrayOf("%.$VAULT_EXTENSION"),
                null
            )?.use { c ->
                val idx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                if (idx >= 0) {
                    while (c.moveToNext()) {
                        val path = c.getString(idx) ?: continue
                        val f = File(path)
                        if (f.exists()) acceptCipherFile(f)
                    }
                }
            }
        }

        // 3. 并发全盘遍历 /storage/emulated/0（解决刚加密完 MediaStore 尚未索引或带 .nomedia 目录文件“扫不到”的问题）
        val root = Environment.getExternalStorageDirectory()
        val topEntries = root.listFiles().orEmpty()
        val sem = Semaphore(6)
        fun walkDir(dir: File, depth: Int) {
            if (depth > 8) return
            val children = dir.listFiles() ?: return
            for (c in children) {
                val nLower = c.name.lowercase(Locale.US)
                if (nLower == "proc" || nLower == "sys" || nLower == ".thumbnails" || nLower == ".gmy_trash") continue
                if (c.isDirectory) {
                    if (depth == 1 && (nLower == "data" || nLower == "obb") && dir.name.equals("Android", ignoreCase = true)) {
                        continue
                    }
                    walkDir(c, depth + 1)
                } else {
                    acceptCipherFile(c)
                }
            }
        }

        coroutineScope {
            topEntries.map { top ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val nLower = top.name.lowercase(Locale.US)
                        if (nLower != "proc" && nLower != "sys" && nLower != ".gmy_trash") {
                            if (top.isDirectory) {
                                walkDir(top, 1)
                            } else {
                                acceptCipherFile(top)
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        val rootPath = root.absolutePath
        foundMap.values
            .asSequence()
            .filter { it.exists() }
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val parentPath = f.parentFile?.absolutePath ?: ""
                val parentLabel = when {
                    parentPath.startsWith(vaultDir.absolutePath) -> "安全库 (.gmy_vault)"
                    parentPath == rootPath -> "手机存储根目录"
                    else -> parentPath.replace(rootPath, "手机存储")
                }
                val summary = peekHeaderSummary(f)
                VaultEncryptedEntry(
                    file = f,
                    name = f.name,
                    parentDisplay = parentLabel,
                    sizeBytes = f.length(),
                    lastModified = f.lastModified(),
                    algorithm = summary?.algorithm ?: VaultCipherAlgorithm.AES_256_GCM
                )
            }
            .toList()
    }

    /**
     * 快速验证口令是否正确（仅校验并解密 Chunk 0 元数据头，毫秒级返回）
     */
    suspend fun verifyPasswordOnHeader(cipherFile: File, passwordChars: CharArray): Boolean = withContext(Dispatchers.IO) {
        if (!cipherFile.exists() || !cipherFile.isFile || passwordChars.isEmpty()) return@withContext false
        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(cipherFile), 8192)).use { dis ->
                val magicRead = ByteArray(MAGIC.size)
                dis.readFully(magicRead)
                if (!magicRead.contentEquals(MAGIC)) return@withContext false
                val ver = dis.readByte()
                val alg: VaultCipherAlgorithm
                val kdf: VaultKdfMode
                when (ver) {
                    FORMAT_VERSION_V1 -> {
                        alg = VaultCipherAlgorithm.AES_256_GCM
                        kdf = VaultKdfMode.PBKDF2_SHA512
                    }
                    FORMAT_VERSION_V2 -> {
                        alg = VaultCipherAlgorithm.fromId(dis.readByte())
                        kdf = VaultKdfMode.fromId(dis.readByte())
                    }
                    else -> return@withContext false
                }
                if (!alg.isCipherSupported()) return@withContext false
                val salt = ByteArray(SALT_BYTES)
                val baseNonce = ByteArray(NONCE_BYTES)
                dis.readFully(salt)
                dis.readFully(baseNonce)
                val keys = deriveKeyMaterial(passwordChars, salt, alg, kdf)
                try {
                    readAndDecryptChunk(dis, alg, keys, baseNonce, chunkIndex = 0L) != null
                } finally {
                    keys.wipe()
                }
            }
        }.getOrDefault(false)
    }

    /**
     * 用本次软件会话期间已成功输入过的解密密码静默尝试解锁（若命中，直接返回匹配口令，否则返回 null）
     */
    suspend fun findMatchingSessionPassword(cipherFile: File): CharArray? = withContext(Dispatchers.IO) {
        val candidates = SessionVaultPasswordCache.getCandidatesLatestFirst()
        if (candidates.isEmpty()) return@withContext null
        var winner: CharArray? = null
        for (cand in candidates) {
            if (winner == null && verifyPasswordOnHeader(cipherFile, cand)) {
                winner = cand
            } else {
                Arrays.fill(cand, '\u0000')
            }
        }
        winner
    }

    /**
     * 使用密码库中指定的密封默认密码加密（口令仅在 IO 底层短暂解封进 CharArray 并立即清零）
     */
    suspend fun encryptWithSealedDefaultPassword(
        context: Context,
        sealedEntry: SealedPasswordEntry,
        sources: List<File>,
        saveMode: EncryptSaveMode,
        algorithm: VaultCipherAlgorithm = VaultCipherAlgorithm.AES_256_GCM,
        kdfMode: VaultKdfMode = VaultKdfMode.PBKDF2_SHA512,
        customOutputDir: File? = null,
        saveToVaultWhenDeleteSource: Boolean = true,
        onProgress: (processedBytes: Long, totalBytes: Long, stageLabel: String) -> Unit = { _, _, _ -> }
    ): VaultEncryptResult {
        val unsealed = withContext(Dispatchers.IO) {
            SafeVaultSettingsStore.unsealActiveEncryptionPassword(context, sealedEntry)
        } ?: throw IllegalStateException("无法读取默认加密密码，请在「安全库设置 → 密码库」重新添加")
        return encryptTargets(
            sources = sources,
            passwordChars = unsealed,
            saveMode = saveMode,
            algorithm = algorithm,
            kdfMode = kdfMode,
            customOutputDir = customOutputDir,
            saveToVaultWhenDeleteSource = saveToVaultWhenDeleteSource,
            onProgress = onProgress
        )
    }

    suspend fun encryptTargets(
        sources: List<File>,
        passwordChars: CharArray,
        saveMode: EncryptSaveMode,
        algorithm: VaultCipherAlgorithm = VaultCipherAlgorithm.AES_256_GCM,
        kdfMode: VaultKdfMode = VaultKdfMode.PBKDF2_SHA512,
        customOutputDir: File? = null,
        saveToVaultWhenDeleteSource: Boolean = true,
        onProgress: (processedBytes: Long, totalBytes: Long, stageLabel: String) -> Unit = { _, _, _ -> }
    ): VaultEncryptResult = withContext(Dispatchers.IO) {
        require(sources.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        require(passwordChars.isNotEmpty()) { "请输入加密密码" }
        val activeAlg = if (algorithm.isCipherSupported()) algorithm else VaultCipherAlgorithm.AES_256_GCM
        val validSources = sources.filter { it.exists() }
        require(validSources.isNotEmpty()) { "所选源文件或文件夹不存在" }

        val first = validSources.first()
        val isMultiOrDir = validSources.size > 1 || first.isDirectory
        val displayOrigName = if (validSources.size == 1) {
            first.name
        } else {
            "${first.name} 等${validSources.size}项"
        }

        val totalFiles = mutableListOf<File>()
        var totalBytes = 0L
        for (src in validSources) {
            if (src.isDirectory) {
                src.walkTopDown().forEach { f ->
                    if (f.isFile) {
                        totalFiles.add(f)
                        totalBytes += f.length()
                    }
                }
            } else {
                totalFiles.add(src)
                totalBytes += src.length()
            }
        }
        val safeTotalBytes = totalBytes.coerceAtLeast(1L)

        val targetDir = when (saveMode) {
            EncryptSaveMode.KEEP_SOURCE_VAULT -> getDefaultVaultDir()
            EncryptSaveMode.KEEP_SOURCE_ALONGSIDE -> first.parentFile ?: getDefaultVaultDir()
            EncryptSaveMode.KEEP_SOURCE_CUSTOM_DIR -> customOutputDir?.takeIf { it.exists() || it.mkdirs() } ?: getDefaultVaultDir()
            EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED -> {
                if (saveToVaultWhenDeleteSource) getDefaultVaultDir()
                else (first.parentFile ?: getDefaultVaultDir())
            }
        }
        if (!targetDir.exists()) targetDir.mkdirs()

        val outputFile = resolveUniqueFile(targetDir, "${displayOrigName}.$VAULT_EXTENSION")
        val tempFile = File(targetDir, ".${outputFile.name}.${System.nanoTime()}.tmp")

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).apply { random.nextBytes(this) }
        val baseNonce = ByteArray(NONCE_BYTES).apply { random.nextBytes(this) }
        val keyMaterial = deriveKeyMaterial(passwordChars, salt, activeAlg, kdfMode)

        try {
            onProgress(0L, safeTotalBytes, "正在派生 ${activeAlg.shortBadge} 密钥...")

            val metaJson = JSONObject().apply {
                put("originalName", displayOrigName)
                put("isDirectoryBundle", isMultiOrDir)
                put("originalBytes", totalBytes)
                put("itemCount", totalFiles.size.coerceAtLeast(1))
                put("createdAtMs", System.currentTimeMillis())
            }.toString().toByteArray(Charsets.UTF_8)

            var processed = 0L
            var lastProgressMs = 0L
            fun reportProgress(label: String) {
                val now = System.currentTimeMillis()
                if (now - lastProgressMs >= 80L) {
                    lastProgressMs = now
                    onProgress(processed, safeTotalBytes, label)
                }
            }

            DataOutputStream(BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024)).use { dos ->
                dos.write(MAGIC)
                dos.writeByte(FORMAT_VERSION_V2.toInt())
                dos.writeByte(activeAlg.id.toInt())
                dos.writeByte(kdfMode.id.toInt())
                dos.write(salt)
                dos.write(baseNonce)

                writeEncryptedChunk(dos, activeAlg, keyMaterial, baseNonce, chunkIndex = 0L, plain = metaJson, length = metaJson.size)

                val chunkOut = ChunkedCryptoOutputStream(dos, activeAlg, keyMaterial, baseNonce, startChunkIndex = 1L)
                if (!isMultiOrDir) {
                    val buf = ByteArray(64 * 1024)
                    BufferedInputStream(FileInputStream(first), 64 * 1024).use { bis ->
                        var read: Int
                        while (bis.read(buf).also { read = it } != -1) {
                            chunkOut.write(buf, 0, read)
                            processed += read
                            reportProgress("正在加密 ${first.name}")
                        }
                    }
                    chunkOut.finishData()
                } else {
                    ZipOutputStream(BufferedOutputStream(chunkOut, 64 * 1024)).use { zos ->
                        zos.setLevel(Deflater.BEST_SPEED)
                        val buf = ByteArray(64 * 1024)
                        val usedNames = HashSet<String>()
                        for (src in validSources) {
                            if (src.isDirectory) {
                                val rootBase = src.parentFile
                                var hasAnyEntry = false
                                src.walkTopDown().forEach { node ->
                                    val rel = if (rootBase != null) {
                                        node.relativeTo(rootBase).invariantSeparatorsPath
                                    } else {
                                        node.name
                                    }
                                    if (node.isDirectory) {
                                        val dirEntryName = if (rel.endsWith("/")) rel else "$rel/"
                                        if (usedNames.add(dirEntryName)) {
                                            zos.putNextEntry(ZipEntry(dirEntryName))
                                            zos.closeEntry()
                                        }
                                    } else if (node.isFile) {
                                        hasAnyEntry = true
                                        if (usedNames.add(rel)) {
                                            val entry = ZipEntry(rel).apply { time = node.lastModified() }
                                            zos.putNextEntry(entry)
                                            BufferedInputStream(FileInputStream(node), 64 * 1024).use { bis ->
                                                var read: Int
                                                while (bis.read(buf).also { read = it } != -1) {
                                                    zos.write(buf, 0, read)
                                                    processed += read
                                                    reportProgress("正在加密 ${node.name}")
                                                }
                                            }
                                            zos.closeEntry()
                                        }
                                    }
                                }
                                if (!hasAnyEntry) {
                                    val dirEntry = "${src.name}/"
                                    if (usedNames.add(dirEntry)) {
                                        zos.putNextEntry(ZipEntry(dirEntry))
                                        zos.closeEntry()
                                    }
                                }
                            } else if (src.isFile) {
                                val entryName = makeUniqueZipEntryName(src.name, usedNames)
                                val entry = ZipEntry(entryName).apply { time = src.lastModified() }
                                zos.putNextEntry(entry)
                                BufferedInputStream(FileInputStream(src), 64 * 1024).use { bis ->
                                    var read: Int
                                    while (bis.read(buf).also { read = it } != -1) {
                                        zos.write(buf, 0, read)
                                        processed += read
                                        reportProgress("正在加密 ${src.name}")
                                    }
                                }
                                zos.closeEntry()
                            }
                        }
                        zos.finish()
                    }
                    chunkOut.finishData()
                }
                dos.flush()
            }

            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }

            var sourceDeleted = false
            if (saveMode == EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED && outputFile.exists() && outputFile.length() > MAGIC.size) {
                var allDeleted = true
                for (src in validSources) {
                    val ok = if (src.isDirectory) src.deleteRecursively() else src.delete()
                    if (!ok) allDeleted = false
                }
                sourceDeleted = allDeleted
            }

            vaultVersion++
            onProgress(safeTotalBytes, safeTotalBytes, "加密完成")
            VaultEncryptResult(
                outputFile = outputFile,
                originalCount = totalFiles.size.coerceAtLeast(1),
                sourceTotalBytes = totalBytes,
                outputBytes = outputFile.length(),
                sourceDeleted = sourceDeleted,
                algorithm = activeAlg
            )
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        } finally {
            Arrays.fill(passwordChars, '\u0000')
            keyMaterial.wipe()
        }
    }

    fun sealArbitraryPassword(context: Context, passwordChars: CharArray): Pair<String, String> {
        return SealedPasswordKeystore.sealChars(context, passwordChars)
    }

    fun unsealArbitraryPassword(context: Context, cipherB64: String, ivB64: String): CharArray? {
        return SealedPasswordKeystore.unsealToChars(
            context,
            SealedPasswordEntry(
                id = "",
                label = "",
                cipherB64 = cipherB64,
                ivB64 = ivB64,
                createdAtMs = 0L,
                selectedAtMs = 0L,
                isSelectedForDefault = false,
                shortFingerprint = ""
            )
        )
    }

    fun derivePasswordVerifierHash(passwordChars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passwordChars, salt, VaultKdfMode.PBKDF2_SHA512.iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun encryptSmallBlob(plainBytes: ByteArray, passwordChars: CharArray): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).apply { random.nextBytes(this) }
        val baseNonce = ByteArray(NONCE_BYTES).apply { random.nextBytes(this) }
        val keyMaterial = deriveKeyMaterial(passwordChars, salt, VaultCipherAlgorithm.AES_256_GCM, VaultKdfMode.PBKDF2_SHA512)
        val baos = java.io.ByteArrayOutputStream()
        return try {
            DataOutputStream(baos).use { dos ->
                dos.write(MAGIC)
                dos.writeByte(FORMAT_VERSION_V2.toInt())
                dos.writeByte(VaultCipherAlgorithm.AES_256_GCM.id.toInt())
                dos.writeByte(VaultKdfMode.PBKDF2_SHA512.id.toInt())
                dos.write(salt)
                dos.write(baseNonce)
                writeEncryptedChunk(dos, VaultCipherAlgorithm.AES_256_GCM, keyMaterial, baseNonce, 0L, plainBytes, plainBytes.size)
                dos.flush()
            }
            baos.toByteArray()
        } finally {
            keyMaterial.wipe()
        }
    }

    fun decryptSmallBlob(cipherBytes: ByteArray, passwordChars: CharArray): ByteArray? {
        return runCatching {
            DataInputStream(java.io.ByteArrayInputStream(cipherBytes)).use { dis ->
                val magicRead = ByteArray(MAGIC.size)
                dis.readFully(magicRead)
                if (!magicRead.contentEquals(MAGIC)) return@runCatching null
                val ver = dis.readByte()
                if (ver != FORMAT_VERSION_V2) return@runCatching null
                val alg = VaultCipherAlgorithm.fromId(dis.readByte())
                val kdf = VaultKdfMode.fromId(dis.readByte())
                val salt = ByteArray(SALT_BYTES)
                val baseNonce = ByteArray(NONCE_BYTES)
                dis.readFully(salt)
                dis.readFully(baseNonce)
                val keyMaterial = deriveKeyMaterial(passwordChars, salt, alg, kdf)
                try {
                    readAndDecryptChunk(dis, alg, keyMaterial, baseNonce, chunkIndex = 0L)
                } finally {
                    keyMaterial.wipe()
                }
            }
        }.getOrNull()
    }

    suspend fun encryptSingleFileToCustomPath(
        sourceFile: File,
        destFile: File,
        passwordChars: CharArray,
        extraMeta: Map<String, String> = emptyMap(),
        deleteSourceAfterSuccess: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) return@withContext false
        destFile.parentFile?.mkdirs()
        val tempFile = File(destFile.parentFile, ".${destFile.name}.${System.nanoTime()}.tmp")
        val alg = VaultCipherAlgorithm.AES_256_GCM
        val kdf = VaultKdfMode.PBKDF2_SHA512
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).apply { random.nextBytes(this) }
        val baseNonce = ByteArray(NONCE_BYTES).apply { random.nextBytes(this) }
        val keyMaterial = deriveKeyMaterial(passwordChars, salt, alg, kdf)
        try {
            val metaJson = JSONObject().apply {
                put("originalName", sourceFile.name)
                put("isDirectoryBundle", false)
                put("originalBytes", sourceFile.length())
                put("itemCount", 1)
                put("createdAtMs", System.currentTimeMillis())
                extraMeta.forEach { (k, v) -> put(k, v) }
            }.toString().toByteArray(Charsets.UTF_8)

            DataOutputStream(BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024)).use { dos ->
                dos.write(MAGIC)
                dos.writeByte(FORMAT_VERSION_V2.toInt())
                dos.writeByte(alg.id.toInt())
                dos.writeByte(kdf.id.toInt())
                dos.write(salt)
                dos.write(baseNonce)
                writeEncryptedChunk(dos, alg, keyMaterial, baseNonce, chunkIndex = 0L, plain = metaJson, length = metaJson.size)

                val chunkOut = ChunkedCryptoOutputStream(dos, alg, keyMaterial, baseNonce, startChunkIndex = 1L)
                val buf = ByteArray(64 * 1024)
                BufferedInputStream(FileInputStream(sourceFile), 64 * 1024).use { bis ->
                    var read: Int
                    while (bis.read(buf).also { read = it } != -1) {
                        chunkOut.write(buf, 0, read)
                    }
                }
                chunkOut.finishData()
                dos.flush()
            }

            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            if (deleteSourceAfterSuccess && destFile.exists() && destFile.length() > MAGIC.size) {
                runCatching { sourceFile.delete() }
            }
            true
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        } finally {
            keyMaterial.wipe()
        }
    }

    suspend fun peekStealthMetadataHeader(
        cipherFile: File,
        passwordChars: CharArray
    ): JSONObject? = withContext(Dispatchers.IO) {
        if (!cipherFile.exists() || !cipherFile.isFile || cipherFile.length() < MAGIC.size + 3) return@withContext null
        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(cipherFile), 8 * 1024)).use { dis ->
                val magicRead = ByteArray(MAGIC.size)
                dis.readFully(magicRead)
                if (!magicRead.contentEquals(MAGIC)) return@runCatching null
                val ver = dis.readByte()
                val alg: VaultCipherAlgorithm
                val kdf: VaultKdfMode
                when (ver) {
                    FORMAT_VERSION_V1 -> {
                        alg = VaultCipherAlgorithm.AES_256_GCM
                        kdf = VaultKdfMode.PBKDF2_SHA512
                    }
                    FORMAT_VERSION_V2 -> {
                        alg = VaultCipherAlgorithm.fromId(dis.readByte())
                        kdf = VaultKdfMode.fromId(dis.readByte())
                    }
                    else -> return@runCatching null
                }
                val salt = ByteArray(SALT_BYTES)
                val baseNonce = ByteArray(NONCE_BYTES)
                dis.readFully(salt)
                dis.readFully(baseNonce)
                val keyMaterial = deriveKeyMaterial(passwordChars, salt, alg, kdf)
                try {
                    val metaPlain = readAndDecryptChunk(dis, alg, keyMaterial, baseNonce, chunkIndex = 0L)
                        ?: return@runCatching null
                    JSONObject(String(metaPlain, Charsets.UTF_8))
                } finally {
                    keyMaterial.wipe()
                }
            }
        }.getOrNull()
    }

    suspend fun decryptStealthToDir(
        cipherFile: File,
        targetBaseDir: File,
        passwordChars: CharArray,
        isTemporaryPreview: Boolean,
        allowOverwriteExisting: Boolean,
        deleteCipherAfterSuccess: Boolean = false
    ): VaultDecryptResult {
        return decryptInternal(
            cipherFile = cipherFile,
            passwordChars = passwordChars,
            targetBaseDir = targetBaseDir,
            deleteCipherAfterSuccess = deleteCipherAfterSuccess,
            isTemporaryPreview = isTemporaryPreview,
            allowOverwriteExisting = allowOverwriteExisting,
            recordInSessionCache = false,
            onProgress = { _, _, _ -> }
        )
    }

    suspend fun decryptToPreviewCache(
        context: Context,
        cipherFile: File,
        passwordChars: CharArray,
        onProgress: (processedBytes: Long, totalBytes: Long, stageLabel: String) -> Unit = { _, _, _ -> }
    ): VaultDecryptResult {
        val previewDir = File(
            getPreviewCacheRoot(context),
            "${cipherFile.nameWithoutExtension}_${cipherFile.length()}_${cipherFile.lastModified()}"
        )
        return decryptInternal(
            cipherFile = cipherFile,
            passwordChars = passwordChars,
            targetBaseDir = previewDir,
            deleteCipherAfterSuccess = false,
            isTemporaryPreview = true,
            allowOverwriteExisting = true,
            recordInSessionCache = true,
            onProgress = onProgress
        )
    }

    suspend fun decryptFile(
        cipherFile: File,
        passwordChars: CharArray,
        outputMode: DecryptOutputMode,
        customOutputDir: File? = null,
        deleteCipherAfterSuccess: Boolean = false,
        onProgress: (processedBytes: Long, totalBytes: Long, stageLabel: String) -> Unit = { _, _, _ -> }
    ): VaultDecryptResult {
        val targetBaseDir = when (outputMode) {
            DecryptOutputMode.SAME_DIR_AS_CIPHER -> cipherFile.parentFile ?: getDefaultDecryptedDir()
            DecryptOutputMode.VAULT_DECRYPTED_DIR -> getDefaultDecryptedDir()
            DecryptOutputMode.CUSTOM_DIR -> customOutputDir?.takeIf { it.exists() || it.mkdirs() } ?: getDefaultDecryptedDir()
        }
        return decryptInternal(
            cipherFile = cipherFile,
            passwordChars = passwordChars,
            targetBaseDir = targetBaseDir,
            deleteCipherAfterSuccess = deleteCipherAfterSuccess,
            isTemporaryPreview = false,
            allowOverwriteExisting = false,
            recordInSessionCache = true,
            onProgress = onProgress
        )
    }

    private suspend fun decryptInternal(
        cipherFile: File,
        passwordChars: CharArray,
        targetBaseDir: File,
        deleteCipherAfterSuccess: Boolean,
        isTemporaryPreview: Boolean,
        allowOverwriteExisting: Boolean,
        recordInSessionCache: Boolean = true,
        onProgress: (processedBytes: Long, totalBytes: Long, stageLabel: String) -> Unit
    ): VaultDecryptResult = withContext(Dispatchers.IO) {
        require(cipherFile.exists() && cipherFile.isFile) { "待解密文件不存在" }
        require(passwordChars.isNotEmpty()) { "请输入解密密码" }
        if (!targetBaseDir.exists()) targetBaseDir.mkdirs()

        DataInputStream(BufferedInputStream(FileInputStream(cipherFile), 64 * 1024)).use { dis ->
            val magicRead = ByteArray(MAGIC.size)
            dis.readFully(magicRead)
            if (!magicRead.contentEquals(MAGIC)) {
                throw IllegalArgumentException("不是有效的安全库加密文件 (.gmyenc)")
            }
            val ver = dis.readByte()
            val alg: VaultCipherAlgorithm
            val kdf: VaultKdfMode
            when (ver) {
                FORMAT_VERSION_V1 -> {
                    alg = VaultCipherAlgorithm.AES_256_GCM
                    kdf = VaultKdfMode.PBKDF2_SHA512
                }
                FORMAT_VERSION_V2 -> {
                    alg = VaultCipherAlgorithm.fromId(dis.readByte())
                    kdf = VaultKdfMode.fromId(dis.readByte())
                }
                else -> throw IllegalArgumentException("不支持的加密文件版本: $ver")
            }

            if (!alg.isCipherSupported()) {
                throw UnsupportedOperationException("当前系统不支持该文件的算法：${alg.displayName}")
            }

            val salt = ByteArray(SALT_BYTES)
            val baseNonce = ByteArray(NONCE_BYTES)
            dis.readFully(salt)
            dis.readFully(baseNonce)

            onProgress(0L, cipherFile.length().coerceAtLeast(1L), "正在校验 ${alg.shortBadge} 对称密钥...")
            val keyMaterial = deriveKeyMaterial(passwordChars, salt, alg, kdf)

            try {
                val metaPlain = readAndDecryptChunk(dis, alg, keyMaterial, baseNonce, chunkIndex = 0L)
                    ?: throw IllegalStateException("加密文件元数据缺失")

                // 密钥验证通过！仅记入当前软件运行内存会话（退出软件后清除）
                if (recordInSessionCache) {
                    SessionVaultPasswordCache.recordVerified(passwordChars)
                }

                val metaJson = JSONObject(String(metaPlain, Charsets.UTF_8))
                val header = VaultMetadataHeader(
                    originalName = metaJson.optString("originalName", cipherFile.nameWithoutExtension),
                    isDirectoryBundle = metaJson.optBoolean("isDirectoryBundle", false),
                    originalBytes = metaJson.optLong("originalBytes", cipherFile.length()),
                    itemCount = metaJson.optInt("itemCount", 1),
                    createdAtMs = metaJson.optLong("createdAtMs", 0L)
                )
                val safeTotalBytes = header.originalBytes.coerceAtLeast(1L)
                val chunkIn = ChunkedCryptoInputStream(dis, alg, keyMaterial, baseNonce, startChunkIndex = 1L)
                var restoredBytes = 0L
                var lastDecProgressMs = 0L
                fun reportDecProgress(label: String) {
                    val now = System.currentTimeMillis()
                    if (now - lastDecProgressMs >= 80L) {
                        lastDecProgressMs = now
                        onProgress(restoredBytes, safeTotalBytes, label)
                    }
                }
                var restoredCount = 0
                val finalRestoredTarget: File

                if (!header.isDirectoryBundle) {
                    val outFile = if (allowOverwriteExisting) {
                        File(targetBaseDir, header.originalName)
                    } else {
                        resolveUniqueFile(targetBaseDir, header.originalName)
                    }
                    if (allowOverwriteExisting && outFile.exists() && outFile.length() == header.originalBytes) {
                        onProgress(safeTotalBytes, safeTotalBytes, "准备预览")
                        return@withContext VaultDecryptResult(
                            restoredTarget = outFile,
                            originalName = header.originalName,
                            isDirectoryArchive = false,
                            restoredFileCount = 1,
                            restoredBytes = outFile.length(),
                            cipherDeleted = false,
                            isTemporaryPreview = true
                        )
                    }
                    val tmpOut = File(targetBaseDir, ".${outFile.name}.${System.nanoTime()}.dec.tmp")
                    try {
                        val buf = ByteArray(64 * 1024)
                        BufferedOutputStream(FileOutputStream(tmpOut), 64 * 1024).use { bos ->
                            var read: Int
                            while (chunkIn.read(buf).also { read = it } != -1) {
                                bos.write(buf, 0, read)
                                restoredBytes += read
                                reportDecProgress("正在解密 ${header.originalName}")
                            }
                            bos.flush()
                        }
                        if (allowOverwriteExisting && outFile.exists()) outFile.delete()
                        if (!tmpOut.renameTo(outFile)) {
                            tmpOut.copyTo(outFile, overwrite = true)
                            tmpOut.delete()
                        }
                        finalRestoredTarget = outFile
                        restoredCount = 1
                    } catch (t: Throwable) {
                        runCatching { tmpOut.delete() }
                        throw t
                    }
                } else {
                    val bundleRoot = if (allowOverwriteExisting) {
                        File(targetBaseDir, header.originalName.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
                    } else {
                        resolveUniqueDirectory(targetBaseDir, header.originalName)
                    }
                    bundleRoot.mkdirs()
                    val rootCanonical = bundleRoot.canonicalPath + File.separator
                    val buf = ByteArray(64 * 1024)
                    try {
                        ZipInputStream(BufferedInputStream(chunkIn, 64 * 1024)).use { zis ->
                            var entry: ZipEntry?
                            while (zis.nextEntry.also { entry = it } != null) {
                                val current = entry!!
                                val outPath = File(bundleRoot, current.name)
                                val outCanonical = outPath.canonicalPath
                                if (outCanonical != bundleRoot.canonicalPath && !outCanonical.startsWith(rootCanonical)) {
                                    throw SecurityException("检测到非法归档路径: ${current.name}")
                                }
                                if (current.isDirectory) {
                                    outPath.mkdirs()
                                } else {
                                    outPath.parentFile?.mkdirs()
                                    BufferedOutputStream(FileOutputStream(outPath), 64 * 1024).use { bos ->
                                        var read: Int
                                        while (zis.read(buf).also { read = it } != -1) {
                                            bos.write(buf, 0, read)
                                            restoredBytes += read
                                            reportDecProgress("正在解包 ${outPath.name}")
                                        }
                                        bos.flush()
                                    }
                                    if (current.time > 0L) {
                                        runCatching { outPath.setLastModified(current.time) }
                                    }
                                    restoredCount++
                                }
                                zis.closeEntry()
                            }
                        }
                        val topKids = bundleRoot.listFiles().orEmpty()
                        finalRestoredTarget = if (topKids.size == 1 && topKids[0].isDirectory) topKids[0] else bundleRoot
                    } catch (t: Throwable) {
                        if (!allowOverwriteExisting) runCatching { bundleRoot.deleteRecursively() }
                        throw t
                    }
                }

                var cipherDeleted = false
                if (!isTemporaryPreview && deleteCipherAfterSuccess) {
                    cipherDeleted = cipherFile.delete()
                }
                vaultVersion++
                onProgress(safeTotalBytes, safeTotalBytes, "处理完成")
                VaultDecryptResult(
                    restoredTarget = finalRestoredTarget,
                    originalName = header.originalName,
                    isDirectoryArchive = header.isDirectoryBundle,
                    restoredFileCount = restoredCount.coerceAtLeast(1),
                    restoredBytes = restoredBytes,
                    cipherDeleted = cipherDeleted,
                    isTemporaryPreview = isTemporaryPreview
                )
            } catch (e: AEADBadTagException) {
                throw SecurityException("解密密码错误，或加密文件已被篡改/损坏", e)
            } finally {
                Arrays.fill(passwordChars, '\u0000')
                keyMaterial.wipe()
            }
        }
    }

    private fun deriveKeyMaterial(
        passwordChars: CharArray,
        salt: ByteArray,
        alg: VaultCipherAlgorithm,
        kdfMode: VaultKdfMode
    ): DerivedKeyMaterial {
        val needMac = alg == VaultCipherAlgorithm.AES_256_CTR_HMAC || alg == VaultCipherAlgorithm.AES_256_CBC_HMAC
        val totalBits = alg.keyBits + if (needMac) 256 else 0
        val spec = PBEKeySpec(passwordChars, salt, kdfMode.iterations, totalBits)
        return try {
            val algName = if (kdfMode == VaultKdfMode.PBKDF2_SHA512) "PBKDF2WithHmacSHA512" else "PBKDF2WithHmacSHA256"
            val factory = try {
                SecretKeyFactory.getInstance(algName)
            } catch (_: Exception) {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            }
            val raw = factory.generateSecret(spec).encoded
            val encLen = alg.keyBits / 8
            val encBytes = raw.copyOfRange(0, encLen)
            val macBytes = if (needMac) raw.copyOfRange(encLen, raw.size) else null
            Arrays.fill(raw, 0.toByte())
            DerivedKeyMaterial(encBytes, macBytes)
        } finally {
            spec.clearPassword()
        }
    }

    private fun deriveChunkNonce12(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (i in 0 until 8) {
            val idxByte = ((chunkIndex ushr (56 - i * 8)) and 0xFFL).toInt()
            nonce[4 + i] = (nonce[4 + i].toInt() xor idxByte).toByte()
        }
        return nonce
    }

    private fun deriveChunkIv16(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val iv = ByteArray(16)
        System.arraycopy(baseNonce, 0, iv, 0, NONCE_BYTES)
        for (i in 0 until 8) {
            val idxByte = ((chunkIndex ushr (56 - i * 8)) and 0xFFL).toInt()
            iv[8 + i] = (iv[8 + i].toInt() xor idxByte).toByte()
        }
        return iv
    }

    private fun deriveChunkAad(chunkIndex: Long): ByteArray {
        val aad = ByteArray(16)
        for (i in 0 until 8) {
            aad[i] = MAGIC[i]
            aad[8 + i] = ((chunkIndex ushr (56 - i * 8)) and 0xFFL).toByte()
        }
        return aad
    }

    private fun computeChunkHmac(
        macKeyBytes: ByteArray,
        aad: ByteArray,
        iv16: ByteArray,
        ciphertext: ByteArray,
        ctLen: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(macKeyBytes, "HmacSHA256"))
        mac.update(aad)
        mac.update(iv16)
        mac.update(ciphertext, 0, ctLen)
        return mac.doFinal()
    }

    private fun writeEncryptedChunk(
        dos: DataOutputStream,
        alg: VaultCipherAlgorithm,
        keys: DerivedKeyMaterial,
        baseNonce: ByteArray,
        chunkIndex: Long,
        plain: ByteArray,
        length: Int
    ) {
        if (length <= 0) return
        val aad = deriveChunkAad(chunkIndex)
        when (alg) {
            VaultCipherAlgorithm.AES_256_GCM, VaultCipherAlgorithm.AES_128_GCM -> {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.ENCRYPT_MODE,
                    SecretKeySpec(keys.cipherKeyBytes, "AES"),
                    GCMParameterSpec(GCM_TAG_BITS, deriveChunkNonce12(baseNonce, chunkIndex))
                )
                cipher.updateAAD(aad)
                val encrypted = cipher.doFinal(plain, 0, length)
                dos.writeInt(encrypted.size)
                dos.write(encrypted)
            }
            VaultCipherAlgorithm.CHACHA20_POLY1305 -> {
                val cipher = Cipher.getInstance("ChaCha20-Poly1305")
                cipher.init(
                    Cipher.ENCRYPT_MODE,
                    SecretKeySpec(keys.cipherKeyBytes, "ChaCha20"),
                    IvParameterSpec(deriveChunkNonce12(baseNonce, chunkIndex))
                )
                cipher.updateAAD(aad)
                val encrypted = cipher.doFinal(plain, 0, length)
                dos.writeInt(encrypted.size)
                dos.write(encrypted)
            }
            VaultCipherAlgorithm.AES_256_CTR_HMAC, VaultCipherAlgorithm.AES_256_CBC_HMAC -> {
                val trans = if (alg == VaultCipherAlgorithm.AES_256_CTR_HMAC) "AES/CTR/NoPadding" else "AES/CBC/PKCS5Padding"
                val iv16 = deriveChunkIv16(baseNonce, chunkIndex)
                val cipher = Cipher.getInstance(trans)
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.cipherKeyBytes, "AES"), IvParameterSpec(iv16))
                val encrypted = cipher.doFinal(plain, 0, length)
                val macKey = keys.macKeyBytes ?: error("Missing MAC key")
                val tag = computeChunkHmac(macKey, aad, iv16, encrypted, encrypted.size)
                dos.writeInt(encrypted.size + tag.size)
                dos.write(encrypted)
                dos.write(tag)
            }
        }
    }

    private fun readAndDecryptChunk(
        dis: DataInputStream,
        alg: VaultCipherAlgorithm,
        keys: DerivedKeyMaterial,
        baseNonce: ByteArray,
        chunkIndex: Long
    ): ByteArray? {
        val len = dis.readInt()
        if (len <= 0) return null
        if (len > CHUNK_SIZE + 8192) {
            throw IOException("加密块大小异常: $len")
        }
        val encBuf = ByteArray(len)
        dis.readFully(encBuf)
        val aad = deriveChunkAad(chunkIndex)

        return when (alg) {
            VaultCipherAlgorithm.AES_256_GCM, VaultCipherAlgorithm.AES_128_GCM -> {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(keys.cipherKeyBytes, "AES"),
                    GCMParameterSpec(GCM_TAG_BITS, deriveChunkNonce12(baseNonce, chunkIndex))
                )
                cipher.updateAAD(aad)
                cipher.doFinal(encBuf)
            }
            VaultCipherAlgorithm.CHACHA20_POLY1305 -> {
                val cipher = Cipher.getInstance("ChaCha20-Poly1305")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(keys.cipherKeyBytes, "ChaCha20"),
                    IvParameterSpec(deriveChunkNonce12(baseNonce, chunkIndex))
                )
                cipher.updateAAD(aad)
                cipher.doFinal(encBuf)
            }
            VaultCipherAlgorithm.AES_256_CTR_HMAC, VaultCipherAlgorithm.AES_256_CBC_HMAC -> {
                if (encBuf.size <= HMAC_BYTES) {
                    throw AEADBadTagException("密文块长度不足")
                }
                val ctLen = encBuf.size - HMAC_BYTES
                val iv16 = deriveChunkIv16(baseNonce, chunkIndex)
                val macKey = keys.macKeyBytes ?: error("Missing MAC key")
                val expectedMac = encBuf.copyOfRange(ctLen, encBuf.size)
                val actualMac = computeChunkHmac(macKey, aad, iv16, encBuf, ctLen)
                if (!MessageDigest.isEqual(expectedMac, actualMac)) {
                    throw AEADBadTagException("密码校验未通过（HMAC 不匹配）")
                }
                val trans = if (alg == VaultCipherAlgorithm.AES_256_CTR_HMAC) "AES/CTR/NoPadding" else "AES/CBC/PKCS5Padding"
                val cipher = Cipher.getInstance(trans)
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.cipherKeyBytes, "AES"), IvParameterSpec(iv16))
                cipher.doFinal(encBuf, 0, ctLen)
            }
        }
    }

    private class ChunkedCryptoOutputStream(
        private val dos: DataOutputStream,
        private val alg: VaultCipherAlgorithm,
        private val keys: DerivedKeyMaterial,
        private val baseNonce: ByteArray,
        startChunkIndex: Long
    ) : OutputStream() {
        private val buffer = ByteArray(CHUNK_SIZE)
        private var pos = 0
        private var chunkIdx = startChunkIndex
        private var finished = false

        override fun write(b: Int) {
            buffer[pos++] = b.toByte()
            if (pos >= buffer.size) flushChunk()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val space = buffer.size - pos
                val copyLen = minOf(space, remaining)
                System.arraycopy(b, offset, buffer, pos, copyLen)
                pos += copyLen
                offset += copyLen
                remaining -= copyLen
                if (pos >= buffer.size) flushChunk()
            }
        }

        private fun flushChunk() {
            if (pos > 0) {
                writeEncryptedChunk(dos, alg, keys, baseNonce, chunkIdx, buffer, pos)
                chunkIdx++
                pos = 0
            }
        }

        fun finishData() {
            if (finished) return
            finished = true
            flushChunk()
            dos.writeInt(0)
            dos.flush()
            Arrays.fill(buffer, 0.toByte())
        }

        override fun close() {
            finishData()
        }
    }

    private class ChunkedCryptoInputStream(
        private val dis: DataInputStream,
        private val alg: VaultCipherAlgorithm,
        private val keys: DerivedKeyMaterial,
        private val baseNonce: ByteArray,
        startChunkIndex: Long
    ) : InputStream() {
        private var currentPlain: ByteArray = ByteArray(0)
        private var currentPos = 0
        private var chunkIdx = startChunkIndex
        private var eof = false

        override fun read(): Int {
            val single = ByteArray(1)
            val r = read(single, 0, 1)
            return if (r == -1) -1 else (single[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (currentPos >= currentPlain.size) {
                if (!loadNextChunk()) return -1
            }
            val avail = currentPlain.size - currentPos
            val copy = minOf(len, avail)
            System.arraycopy(currentPlain, currentPos, b, off, copy)
            currentPos += copy
            return copy
        }

        private fun loadNextChunk(): Boolean {
            if (eof) return false
            val next = readAndDecryptChunk(dis, alg, keys, baseNonce, chunkIdx)
            if (next == null) {
                eof = true
                currentPlain = ByteArray(0)
                currentPos = 0
                return false
            }
            chunkIdx++
            currentPlain = next
            currentPos = 0
            return true
        }
    }

    private fun resolveUniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val dotIdx = desiredName.lastIndexOf('.')
        val base = if (dotIdx > 0) desiredName.substring(0, dotIdx) else desiredName
        val ext = if (dotIdx > 0) desiredName.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun resolveUniqueDirectory(dir: File, desiredName: String): File {
        val cleanName = desiredName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "DecryptedFolder" }
        var candidate = File(dir, cleanName)
        if (!candidate.exists()) return candidate
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${cleanName}_($counter)")
            counter++
        }
        return candidate
    }

    private fun makeUniqueZipEntryName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var idx = 1
        while (true) {
            val next = "${base}_$idx$ext"
            if (used.add(next)) return next
            idx++
        }
    }
}

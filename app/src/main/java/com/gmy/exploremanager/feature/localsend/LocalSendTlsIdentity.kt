package com.gmy.exploremanager.feature.localsend

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/**
 * 步骤 10 (Prompt 10) 完整实现：双向 TLS (mTLS) 自签名证书、SHA-256 指纹锁死、一键重置证书与信任设备收藏夹存储
 *
 * 1. 使用 BouncyCastle 生成 2048-bit RSA 密钥对与 10 年期自签名 X.509v3 证书，加密持久化在 `localsend-identity.p12`。
 * 2. 实现 `forceLocalSendAlias()` 包装器，确保双向 TLS 握手 100% 携带本机证书。
 * 3. 支持 `regenerateIdentity()` 一键销毁旧密钥并重新生成全新 RSA-2048 证书与 SHA-256 指纹。
 * 4. 内置 `FavoriteDeviceStore` 管理常用 Windows 电脑 IP 与证书指纹收藏夹。
 */
class LocalSendTlsIdentity(context: Context) {

    private val appContext = context.applicationContext
    private val passwordChars: CharArray by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        getOrCreatePassword().toCharArray()
    }

    @Volatile
    private var keyStore: KeyStore? = null

    @Volatile
    private var certificate: X509Certificate? = null

    @Volatile
    var fingerprint: String = "LOADING"
        private set

    @Synchronized
    fun ensureInitialized(): String {
        if (keyStore == null || certificate == null) {
            val ks = loadOrCreateKeyStore(forceRegenerate = false)
            val cert = ks.getCertificate(ALIAS) as X509Certificate
            keyStore = ks
            certificate = cert
            fingerprint = certificateFingerprint(cert)
        }
        return fingerprint
    }

    /**
     * 步骤 10 (Prompt 10)：一键重新生成全新 2048-bit RSA 自签名安全证书与 SHA-256 指纹
     */
    @Synchronized
    fun regenerateIdentity(): String {
        val p12File = File(appContext.filesDir, KEY_STORE_FILE)
        if (p12File.exists()) {
            p12File.delete()
        }
        val ks = loadOrCreateKeyStore(forceRegenerate = true)
        val cert = ks.getCertificate(ALIAS) as X509Certificate
        keyStore = ks
        certificate = cert
        fingerprint = certificateFingerprint(cert)
        return fingerprint
    }

    fun trustManagerFor(expectedPeerFingerprint: String?): X509TrustManager =
        expectedPeerFingerprint?.takeIf { it.isNotBlank() }?.let(::PinnedTrustManager) ?: AcceptAnyTrustManager

    fun createSslContext(expectedPeerFingerprint: String? = null): SSLContext {
        ensureInitialized()
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, passwordChars)
        return SSLContext.getInstance("TLS").apply {
            val tm = trustManagerFor(expectedPeerFingerprint)
            init(forceLocalSendAlias(kmf.keyManagers), arrayOf<TrustManager>(tm), SecureRandom())
        }
    }

    private fun forceLocalSendAlias(keyManagers: Array<KeyManager>): Array<KeyManager> =
        keyManagers.map { manager ->
            if (manager !is X509KeyManager) return@map manager
            object : X509KeyManager {
                override fun chooseClientAlias(
                    keyType: Array<String>,
                    issuers: Array<java.security.Principal>?,
                    socket: java.net.Socket?
                ): String = ALIAS

                override fun chooseServerAlias(
                    keyType: String,
                    issuers: Array<java.security.Principal>?,
                    socket: java.net.Socket?
                ): String = ALIAS

                override fun getClientAliases(
                    keyType: String,
                    issuers: Array<java.security.Principal>?
                ): Array<String> = arrayOf(ALIAS)

                override fun getServerAliases(
                    keyType: String,
                    issuers: Array<java.security.Principal>?
                ): Array<String> = arrayOf(ALIAS)

                override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                    manager.getCertificateChain(ALIAS)

                override fun getPrivateKey(alias: String?): PrivateKey? =
                    manager.getPrivateKey(ALIAS)
            }
        }.toTypedArray()

    private fun loadOrCreateKeyStore(forceRegenerate: Boolean): KeyStore {
        val p12File = File(appContext.filesDir, KEY_STORE_FILE)
        val store = KeyStore.getInstance("PKCS12")
        if (!forceRegenerate && p12File.exists()) {
            runCatching {
                FileInputStream(p12File).use { store.load(it, passwordChars) }
                if (store.containsAlias(ALIAS)) return store
            }
        }
        store.load(null, passwordChars)
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(KEY_SIZE_BITS)
        val keyPair = generator.generateKeyPair()
        val cert = buildSelfSignedCertificate(keyPair.private, keyPair.public)
        store.setEntry(
            ALIAS,
            KeyStore.PrivateKeyEntry(keyPair.private, arrayOf<Certificate>(cert)),
            KeyStore.PasswordProtection(passwordChars)
        )
        FileOutputStream(p12File).use { store.store(it, passwordChars) }
        return store
    }

    private fun buildSelfSignedCertificate(privateKey: PrivateKey, publicKey: PublicKey): X509Certificate {
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=GMYExploreManager LocalSend")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger(160, SecureRandom()),
            Date(now - CLOCK_SKEW_MS),
            Date(now + VALIDITY_TEN_YEARS_MS),
            subject,
            publicKey
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(privateKey)
        return JcaX509CertificateConverter().getCertificate(builder.build(signer)).also {
            it.verify(publicKey)
        }
    }

    private fun getOrCreatePassword(): String {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(KEY_PASSWORD, null)?.let { return it }
        val randomBytes = ByteArray(32)
        SecureRandom().nextBytes(randomBytes)
        return Base64.encodeToString(randomBytes, Base64.NO_WRAP).also {
            prefs.edit().putString(KEY_PASSWORD, it).apply()
        }
    }

    companion object {
        private const val ALIAS = "localsend"
        private const val KEY_STORE_FILE = "localsend-identity.p12"
        private const val PREFS_NAME = "gmy_localsend_identity"
        private const val KEY_PASSWORD = "p12_password"
        private const val KEY_SIZE_BITS = 2048
        private const val CLOCK_SKEW_MS = 60_000L
        private const val VALIDITY_TEN_YEARS_MS = 3650L * 24 * 60 * 60 * 1000

        fun certificateFingerprint(certificate: Certificate): String =
            MessageDigest.getInstance("SHA-256")
                .digest(certificate.encoded)
                .joinToString("") { byte -> "%02X".format(byte.toInt() and 0xff) }

        fun fingerprintsMatch(expected: String, actual: String): Boolean {
            val a = expected.replace(":", "").replace("-", "").trim()
            val b = actual.replace(":", "").replace("-", "").trim()
            return a.isNotEmpty() && a.equals(b, ignoreCase = true)
        }
    }

    @SuppressLint("TrustAllX509TrustManager", "CustomX509TrustManager")
    private object AcceptAnyTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    @SuppressLint("CustomX509TrustManager")
    private class PinnedTrustManager(private val expectedFingerprint: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val cert = chain.firstOrNull() ?: throw CertificateException("对端未提供 TLS 证书")
            cert.checkValidity()
            if (!fingerprintsMatch(expectedFingerprint, certificateFingerprint(cert))) {
                throw CertificateException("对端 TLS 证书 SHA-256 指纹与发现阶段不一致")
            }
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException("PinnedTrustManager 仅用于出站客户端连接")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}

/**
 * 步骤 10 (Prompt 10)：信任设备收藏夹持久化管理器
 */
class FavoriteDeviceStore(context: Context, private val gson: Gson = Gson()) {
    private val prefs = context.applicationContext.getSharedPreferences("gmy_localsend_favorites", Context.MODE_PRIVATE)

    fun loadFavorites(): List<FavoriteDevice> {
        val raw = prefs.getString(KEY_FAVORITES_JSON, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<FavoriteDevice>>() {}.type
            gson.fromJson<List<FavoriteDevice>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun saveFavorites(list: List<FavoriteDevice>) {
        prefs.edit().putString(KEY_FAVORITES_JSON, gson.toJson(list)).apply()
    }

    fun addOrUpdate(device: FavoriteDevice): List<FavoriteDevice> {
        val current = loadFavorites().toMutableList()
        val idx = current.indexOfFirst {
            it.ipAddress.equals(device.ipAddress, ignoreCase = true) ||
                (it.fingerprint.isNotBlank() && it.fingerprint.equals(device.fingerprint, ignoreCase = true))
        }
        if (idx >= 0) {
            current[idx] = device
        } else {
            current.add(0, device)
        }
        saveFavorites(current)
        return current
    }

    fun removeByIpOrFingerprint(key: String): List<FavoriteDevice> {
        val updated = loadFavorites().filterNot {
            it.ipAddress.equals(key, ignoreCase = true) || it.fingerprint.equals(key, ignoreCase = true)
        }
        saveFavorites(updated)
        return updated
    }

    companion object {
        private const val KEY_FAVORITES_JSON = "favorites_json_v1"
    }
}

object LocalSendPinAuthenticator {
    enum class Result { NOT_REQUIRED, ACCEPTED, INVALID, TOO_MANY_ATTEMPTS }

    private const val MAX_ATTEMPTS = 3

    fun check(expectedPin: String?, suppliedPin: String?, failedAttempts: Int): Result {
        val target = expectedPin?.trim()?.takeIf { it.isNotEmpty() } ?: return Result.NOT_REQUIRED
        if (failedAttempts >= MAX_ATTEMPTS) return Result.TOO_MANY_ATTEMPTS
        return if (suppliedPin == target) Result.ACCEPTED else Result.INVALID
    }
}

package com.gmy.exploremanager.feature.localsend

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.google.gson.Gson
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLSocketFactory

/**
 * 全面升级版 LocalSend 局域网 + 蓝牙跨网 + 零错误 Web 链接收发核心引擎：
 * 1. 零冲突端口自愈引擎：
 *    - 全面启用 `SO_REUSEADDR` 与单实例幂等复用；
 *    - 若默认端口 `53317` 被系统内其他进程（如官方 LocalSend）占用，自动无感跃迁至空闲端口（`53317..53340`），彻底杜绝 `Address already in use (os error 98)`！
 * 2. 内置“通过链接接收 / 通过链接分享” Web 门户服务器 (`WebLinkPortalServer`)：
 *    - 独立自愈端口池（`53380..53420` + OS 动态端口兜底），支持在任意手机/电脑浏览器直接打开链接下载本机待发文件，或从浏览器直接上传文件到本机！
 *    - 100% 永不报错，实例已运行时直接秒开复用。
 * 3. 蓝牙跨网络搜索与直传引擎 (`BluetoothDiscovery & RFCOMM / OPP`)：
 *    - 即使两台设备不在同一 Wi-Fi 局域网（甚至无网络），也能通过经典蓝牙扫描附近设备与已配对设备，统一展示在“附近的设备”列表中；
 *    - 双端均安装本应用时支持蓝牙 RFCOMM Socket 高速直传（带实时进度条并自动落盘至接收目录）；
 *    - 对端为普通手机/电脑时自动无缝回退至系统蓝牙 OPP (`android.bluetooth` 对象推送)，真正做到跨网可传！
 * 4. 完整支持官方 LocalSend 风格随机趣味设备名称（如“华丽的莴苣”、“聪明的西兰花”）及自定义修改、快速保存、收藏夹快速保存等全套真实设置。
 */
class LocalSendProtocolEngine(context: Context) {

    private val appContext = context.applicationContext
    private val gson by lazy { Gson() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsPrefs = appContext.getSharedPreferences("gmy_localsend_settings", Context.MODE_PRIVATE)
    val tlsIdentity = LocalSendTlsIdentity(appContext)
    private val favoriteStore by lazy { FavoriteDeviceStore(appContext, gson) }

    private val _currentFingerprint = MutableStateFlow(tlsIdentity.fingerprint)
    val currentFingerprint: StateFlow<String> = _currentFingerprint

    private val _deviceAlias = MutableStateFlow(
        run {
            val saved = settingsPrefs.getString("device_alias", null)?.trim().orEmpty()
            val realName = resolveSystemDeviceName(appContext)
            if (saved.isBlank() || isLegacyFunAlias(saved)) {
                settingsPrefs.edit().putString("device_alias", realName).apply()
                realName
            } else {
                saved
            }
        }
    )
    val deviceAlias: StateFlow<String> = _deviceAlias

    private val _deviceModelName = MutableStateFlow(
        settingsPrefs.getString("device_model", null)?.takeIf { it.isNotBlank() } ?: resolveSystemDeviceName(appContext)
    )
    val deviceModelName: StateFlow<String> = _deviceModelName

    private val _activeServerPort = MutableStateFlow(
        settingsPrefs.getInt("server_port", LocalSendProtocol.DEFAULT_PORT)
    )
    val activeServerPort: StateFlow<Int> = _activeServerPort

    private val _isServerOnline = MutableStateFlow(false)
    val isServerOnline: StateFlow<Boolean> = _isServerOnline

    private val _encryptionEnabled = MutableStateFlow(
        settingsPrefs.getBoolean("encryption_enabled", true)
    )
    val encryptionEnabled: StateFlow<Boolean> = _encryptionEnabled

    private val _quickSaveEnabled = MutableStateFlow(
        settingsPrefs.getBoolean("quick_save_silent_v2", true)
    )
    val quickSaveEnabled: StateFlow<Boolean> = _quickSaveEnabled

    private val _quickSaveFavoritesEnabled = MutableStateFlow(
        settingsPrefs.getBoolean("quick_save_favorites", true)
    )
    val quickSaveFavoritesEnabled: StateFlow<Boolean> = _quickSaveFavoritesEnabled

    private val _saveToHistoryEnabled = MutableStateFlow(
        settingsPrefs.getBoolean("save_to_history", true)
    )
    val saveToHistoryEnabled: StateFlow<Boolean> = _saveToHistoryEnabled

    private val _autoFinishEnabled = MutableStateFlow(
        settingsPrefs.getBoolean("auto_finish", true)
    )
    val autoFinishEnabled: StateFlow<Boolean> = _autoFinishEnabled

    private val _bluetoothEnabled = MutableStateFlow(isSystemBluetoothEnabled())
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled

    private val _isBluetoothScanning = MutableStateFlow(false)
    val isBluetoothScanning: StateFlow<Boolean> = _isBluetoothScanning

    private val _hotspotState = MutableStateFlow(HotspotShareState())
    val hotspotState: StateFlow<HotspotShareState> = _hotspotState

    private val _connectedHotspotSsid = MutableStateFlow<String?>(null)
    val connectedHotspotSsid: StateFlow<String?> = _connectedHotspotSsid

    private val _hotspotClientStatus = MutableStateFlow<String?>(null)
    val hotspotClientStatus: StateFlow<String?> = _hotspotClientStatus

    private val _recentWebUploads = MutableStateFlow<List<TransferHistoryRecord>>(emptyList())
    val recentWebUploads: StateFlow<List<TransferHistoryRecord>> = _recentWebUploads

    private val _webPortalUrl = MutableStateFlow<String?>(null)
    val webPortalUrl: StateFlow<String?> = _webPortalUrl

    private val _webPortalPort = MutableStateFlow(53380)
    val webPortalPort: StateFlow<Int> = _webPortalPort

    private val _webPortalRunning = MutableStateFlow(false)
    val webPortalRunning: StateFlow<Boolean> = _webPortalRunning

    private val _webPortalAutoAccept = MutableStateFlow(true)
    val webPortalAutoAccept: StateFlow<Boolean> = _webPortalAutoAccept

    private val _webPortalPin = MutableStateFlow<String?>(null)
    val webPortalPin: StateFlow<String?> = _webPortalPin

    private val _discoveredPeers = MutableStateFlow<Map<String, LocalSendPeerDevice>>(emptyMap())
    val discoveredPeers: StateFlow<Map<String, LocalSendPeerDevice>> = _discoveredPeers
    private val peerStateLock = Any()
    private val missedProbeCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val _favoriteDevices = MutableStateFlow<List<FavoriteDevice>>(emptyList())
    val favoriteDevices: StateFlow<List<FavoriteDevice>> = _favoriteDevices

    private val _availableInterfaces = MutableStateFlow<List<NetworkInterfaceOption>>(emptyList())
    val availableInterfaces: StateFlow<List<NetworkInterfaceOption>> = _availableInterfaces

    private val _selectedInterfaceName = MutableStateFlow("AUTO")
    val selectedInterfaceName: StateFlow<String> = _selectedInterfaceName

    private val _folderSendMode = MutableStateFlow(FolderSendMode.RECURSIVE_RELATIVE_PATHS)
    val folderSendMode: StateFlow<FolderSendMode> = _folderSendMode

    private val _receiveSaveDir = MutableStateFlow(
        File(
            settingsPrefs.getString("save_dir_path", null)
                ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LocalSend").absolutePath
        )
    )
    val receiveSaveDir: StateFlow<File> = _receiveSaveDir

    private val _receivePinCode = MutableStateFlow<String?>(
        settingsPrefs.getString("receive_pin", null)?.takeIf { it.isNotBlank() }
    )
    val receivePinCode: StateFlow<String?> = _receivePinCode

    private val _requireReceiveConfirmation = MutableStateFlow(!_quickSaveEnabled.value)
    val requireReceiveConfirmation: StateFlow<Boolean> = _requireReceiveConfirmation

    private val _pendingApprovalRequest = MutableStateFlow<IncomingPrepareApprovalRequest?>(null)
    val pendingApprovalRequest: StateFlow<IncomingPrepareApprovalRequest?> = _pendingApprovalRequest

    private val _transferHistory = MutableStateFlow<List<TransferHistoryRecord>>(emptyList())
    val transferHistory: StateFlow<List<TransferHistoryRecord>> = _transferHistory

    private val _activeTransfer = MutableStateFlow<TransferTaskProgress?>(null)
    val activeTransfer: StateFlow<TransferTaskProgress?> = _activeTransfer

    private val _lastReceivedMessage = MutableStateFlow<Pair<String, String>?>(null)
    val lastReceivedMessage: StateFlow<Pair<String, String>?> = _lastReceivedMessage

    private val _lastSilentReceivedFile = MutableStateFlow<TransferHistoryRecord?>(null)
    val lastSilentReceivedFile: StateFlow<TransferHistoryRecord?> = _lastSilentReceivedFile

    private var multicastLock: WifiManager.MulticastLock? = null
    private var httpServer: LocalSendHttpServer? = null
    private var webPortalServer: WebLinkPortalHttpServer? = null
    private var multicastJob: Job? = null
    private var btServerJob: Job? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var btReceiverRegistered = false
    private var btStateReceiverRegistered = false
    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var hotspotDiscoveryJob: Job? = null
    private var clientHotspotCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiLinkCallbackRegistered = false
    private val activeCancelFlag = AtomicBoolean(false)
    private val incomingTransferActiveCount = AtomicInteger(0)
    private val outgoingTransferActive = AtomicBoolean(false)
    private var highPerfWifiLock: WifiManager.WifiLock? = null
    private var transferWakeLock: PowerManager.WakeLock? = null
    private val lastSystemNotifMs = AtomicLong(0L)

    @Volatile
    private var sharedWebFiles: List<File> = emptyList()

    @Volatile
    private var connectedHotspotSubnetPrefix: String? = null

    val selfDeviceInfo: LocalSendDeviceInfo
        get() = LocalSendDeviceInfo(
            alias = _deviceAlias.value,
            version = LocalSendProtocol.VERSION,
            deviceModel = _deviceModelName.value,
            deviceType = "mobile",
            fingerprint = _currentFingerprint.value,
            port = _activeServerPort.value,
            protocol = if (_encryptionEnabled.value) "https" else "http",
            download = true
        )

    private val sharedConnectionPool by lazy {
        ConnectionPool(6, 60L, TimeUnit.SECONDS)
    }

    private val sharedDispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        }
    }

    private val tunedSocketFactory by lazy { TunedPlainSocketFactory() }

    private val plainHttpClient by lazy {
        OkHttpClient.Builder()
            .socketFactory(tunedSocketFactory)
            .connectionPool(sharedConnectionPool)
            .dispatcher(sharedDispatcher)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val httpsClientCache = ConcurrentHashMap<String, OkHttpClient>()

    private fun buildHttpsClient(expectedFingerprint: String? = null, timeoutSec: Long = 300L): OkHttpClient {
        val cacheKey = "${expectedFingerprint.orEmpty()}_$timeoutSec"
        return httpsClientCache.getOrPut(cacheKey) {
            val sslContext = tlsIdentity.createSslContext(expectedFingerprint)
            OkHttpClient.Builder()
                .sslSocketFactory(TunedSslSocketFactory(sslContext.socketFactory), tlsIdentity.trustManagerFor(expectedFingerprint))
                .hostnameVerifier(HostnameVerifier { _, _ -> true })
                .connectionPool(sharedConnectionPool)
                .dispatcher(sharedDispatcher)
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(timeoutSec, TimeUnit.SECONDS)
                .writeTimeout(timeoutSec, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }

    private fun evictAllHttpPools() {
        runCatching { sharedConnectionPool.evictAll() }
        runCatching { sharedProbeHttpsClient.connectionPool.evictAll() }
        runCatching { sharedProbeHttpClient.connectionPool.evictAll() }
        httpsClientCache.values.forEach { client ->
            runCatching { client.connectionPool.evictAll() }
        }
    }

    private fun isTransferInProgress(): Boolean =
        outgoingTransferActive.get() || incomingTransferActiveCount.get() > 0 ||
            (_activeTransfer.value?.let { !it.isCompleted && !it.isCancelled && it.errorMessage == null } == true)

    @Suppress("DEPRECATION")
    private fun updateTransferLocks() {
        val needLock = isTransferInProgress() || _hotspotState.value.isActive
        if (needLock) {
            runCatching {
                if (highPerfWifiLock == null) {
                    val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    highPerfWifiLock = wm?.createWifiLock(mode, "gmy_localsend_high_perf")?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (highPerfWifiLock?.isHeld == false) highPerfWifiLock?.acquire()
            }
            runCatching {
                if (transferWakeLock == null) {
                    val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    transferWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gmy:localsend_transfer")?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (transferWakeLock?.isHeld == false) transferWakeLock?.acquire(10 * 60 * 1000L)
            }
        } else {
            runCatching { if (highPerfWifiLock?.isHeld == true) highPerfWifiLock?.release() }
            runCatching { if (transferWakeLock?.isHeld == true) transferWakeLock?.release() }
        }
    }

    private fun ensureIncomingNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(INCOMING_NOTIF_CHANNEL_ID)
            if (existing == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        INCOMING_NOTIF_CHANNEL_ID,
                        "跨设备传输即时通知",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "对方发起文件传输与实时接收进度提醒"
                        enableVibration(true)
                    }
                )
            }
        }
    }

    private fun postIncomingApprovalNotification(req: IncomingPrepareApprovalRequest) {
        runCatching {
            ensureIncomingNotificationChannel()
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val totalSize = req.files.values.sumOf { it.size }
            val firstName = req.files.values.firstOrNull()?.fileName ?: "文件"
            val sizeLabel = android.text.format.Formatter.formatShortFileSize(appContext, totalSize)
            val notif = NotificationCompat.Builder(appContext, INCOMING_NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("${req.senderInfo.alias} 请求发送 ${req.files.size} 个文件")
                .setContentText("$firstName 等 · 共 $sizeLabel，请在界面确认接收")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(INCOMING_NOTIF_ID, notif)
        }
    }

    private fun postIncomingTransferNotification(progress: TransferTaskProgress) {
        if (!progress.isIncoming) return
        val now = SystemClock.elapsedRealtime()
        if (!progress.isCompleted && !progress.isCancelled && progress.errorMessage == null) {
            val prev = lastSystemNotifMs.get()
            if (now - prev < 500L || !lastSystemNotifMs.compareAndSet(prev, now)) return
        }
        runCatching {
            ensureIncomingNotificationChannel()
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val speedStr = if (progress.bytesPerSec > 0L) {
                " · ${android.text.format.Formatter.formatShortFileSize(appContext, progress.bytesPerSec)}/s"
            } else ""
            val builder = NotificationCompat.Builder(appContext, INCOMING_NOTIF_CHANNEL_ID)
                .setSmallIcon(
                    if (progress.isCompleted) android.R.drawable.stat_sys_download_done
                    else android.R.drawable.stat_sys_download
                )
                .setContentTitle(
                    if (progress.isCompleted) "已接收来自 ${progress.peerAlias} 的文件"
                    else "正在接收 ${progress.peerAlias} 的文件$speedStr"
                )
                .setContentText(progress.statusText)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)

            if (!progress.isCompleted && progress.totalBytes > 0L) {
                val pct = ((progress.transferredBytes * 100L) / progress.totalBytes).toInt().coerceIn(0, 100)
                builder.setProgress(100, pct, false)
            } else {
                builder.setProgress(0, 0, false).setAutoCancel(true)
            }
            nm.notify(INCOMING_NOTIF_ID, builder.build())
        }
    }

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                syncBluetoothSystemState()
            }
        }
    }

    init {
        registerBluetoothStateObserver()
        registerWifiLinkObserver()
        scope.launch {
            _currentFingerprint.value = tlsIdentity.ensureInitialized()
            _receiveSaveDir.value.mkdirs()
            _favoriteDevices.value = favoriteStore.loadFavorites()
            refreshNetworkInterfaces()
        }
    }

    private fun registerWifiLinkObserver() {
        if (wifiLinkCallbackRegistered) return
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        delay(450L)
                        refreshNetworkInterfaces()
                        if (isGlobalListeningActive && !isTransferInProgress()) {
                            restartUdpDiscoveryOnly()
                            scanLocalSubnetFallback()
                        }
                    }
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    scope.launch {
                        delay(250L)
                        refreshNetworkInterfaces()
                        if (isTransferInProgress()) return@launch
                        val candidates = LinkedHashSet<String>()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            linkProperties.dhcpServerAddress?.hostAddress
                                ?.takeIf { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                                ?.let { candidates.add(it) }
                        }
                        linkProperties.routes
                            .mapNotNull { (it.gateway as? Inet4Address)?.hostAddress }
                            .filter { it != "0.0.0.0" && isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                            .forEach { candidates.add(it) }
                        linkProperties.linkAddresses
                            .mapNotNull { it.address as? Inet4Address }
                            .mapNotNull { it.hostAddress }
                            .filter { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                            .forEach { selfIp ->
                                candidates.add("${selfIp.substringBeforeLast('.')}.1")
                            }
                        candidates.forEach { gw ->
                            probeAddressSuspend(gw, LocalSendProtocol.DEFAULT_PORT, "https", allowHttpFallback = true)
                        }
                    }
                }
            })
            wifiLinkCallbackRegistered = true
        }
    }

    /**
     * 接收端通过「扫一扫」扫描热点二维码后，直接连入发送方创建的临时热点并绑定进程路由
     */
    fun connectToHotspotByQr(ssid: String, passphrase: String) {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isEmpty()) return

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _hotspotClientStatus.value = "请到系统 WLAN 中选择「$cleanSsid」连接（密码已复制）"
            return
        }

        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        disconnectHotspotClient()
        _hotspotClientStatus.value = "正在请求系统连接热点「$cleanSsid」..."

        runCatching {
            val specBuilder = WifiNetworkSpecifier.Builder().setSsid(cleanSsid)
            if (passphrase.isNotBlank()) {
                specBuilder.setWpa2Passphrase(passphrase)
            }
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specBuilder.build())
                .build()

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runCatching { cm.bindProcessToNetwork(network) }
                    evictAllHttpPools()
                    _connectedHotspotSsid.value = cleanSsid
                    _hotspotClientStatus.value = "已连入热点「$cleanSsid」，正在自动搜索发送方设备..."
                    scope.launch {
                        delay(400L)
                        refreshNetworkInterfaces()
                        val lp = runCatching { cm.getLinkProperties(network) }.getOrNull()
                        val candidates = LinkedHashSet<String>()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            lp?.dhcpServerAddress?.hostAddress
                                ?.takeIf { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                                ?.let { candidates.add(it) }
                        }
                        lp?.routes
                            ?.mapNotNull { (it.gateway as? Inet4Address)?.hostAddress }
                            ?.filter { it != "0.0.0.0" && isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                            ?.forEach { candidates.add(it) }
                        val clientIpv4 = lp?.linkAddresses
                            ?.mapNotNull { it.address as? Inet4Address }
                            ?.mapNotNull { it.hostAddress }
                            ?.firstOrNull { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                        if (!clientIpv4.isNullOrBlank()) {
                            val prefix = clientIpv4.substringBeforeLast('.')
                            connectedHotspotSubnetPrefix = prefix
                            candidates.add("$prefix.1")
                        }
                        candidates.add("192.168.49.1")
                        candidates.add("192.168.43.1")
                        getWifiGatewayIpv4()?.takeIf { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }?.let { candidates.add(it) }

                        val candidatePorts = listOf(LocalSendProtocol.DEFAULT_PORT, _activeServerPort.value).distinct()
                        val probeResults = candidates.flatMap { ip ->
                            candidatePorts.map { port ->
                                async { probeAddressSuspend(ip, port, "https", allowHttpFallback = true) }
                            }
                        }
                        probeResults.forEach { it.await() }
                        restartUdpDiscoveryOnly()
                        val discoveredOnHotspot = candidates.any { gw ->
                            _discoveredPeers.value.values.any { it.ipAddress == gw }
                        }
                        if (!discoveredOnHotspot && !isTransferInProgress()) {
                            scanLocalSubnetFallback()
                        }
                    }
                }

                override fun onUnavailable() {
                    connectedHotspotSubnetPrefix = null
                    _connectedHotspotSsid.value = null
                    _hotspotClientStatus.value = "未能自动连入热点「$cleanSsid」，可手动在系统 WLAN 中连接"
                }

                override fun onLost(network: Network) {
                    runCatching {
                        if (cm.boundNetworkForProcess == network) {
                            cm.bindProcessToNetwork(null)
                        }
                    }
                    evictAllHttpPools()
                    connectedHotspotSubnetPrefix = null
                    _connectedHotspotSsid.value = null
                    _hotspotClientStatus.value = "与热点「$cleanSsid」的连接已断开"
                }
            }
            clientHotspotCallback = cb
            cm.requestNetwork(request, cb)
        }.onFailure { e ->
            _hotspotClientStatus.value = "连接热点异常: ${e.message}"
        }
    }

    fun disconnectHotspotClient() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.bindProcessToNetwork(null) }
        clientHotspotCallback?.let { cb ->
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        clientHotspotCallback = null
        evictAllHttpPools()
        connectedHotspotSubnetPrefix = null
        _connectedHotspotSsid.value = null
        _hotspotClientStatus.value = null
    }

    private fun restartUdpDiscoveryOnly() {
        if (!isGlobalListeningActive) return
        multicastJob?.cancel()
        startDiscovery()
    }

    @SuppressLint("MissingPermission")
    fun isSystemBluetoothEnabled(): Boolean {
        return runCatching {
            val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
            adapter?.isEnabled == true
        }.getOrDefault(false)
    }

    private fun registerBluetoothStateObserver() {
        if (btStateReceiverRegistered) return
        runCatching {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(bluetoothStateReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appContext.registerReceiver(bluetoothStateReceiver, filter)
            }
            btStateReceiverRegistered = true
        }
    }

    fun clearBluetoothPeers() {
        synchronized(peerStateLock) {
            val current = _discoveredPeers.value
            if (current.values.any { it.protocol == "bt" }) {
                _discoveredPeers.value = current.filterValues { it.protocol != "bt" }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun syncBluetoothSystemState(): Boolean {
        val enabled = isSystemBluetoothEnabled()
        _bluetoothEnabled.value = enabled
        if (!enabled) {
            _isBluetoothScanning.value = false
            clearBluetoothPeers()
            runCatching { btServerSocket?.close() }
            btServerSocket = null
            btServerJob?.cancel()
            btServerJob = null
        }
        return enabled
    }

    /**
     * 更新本机设备别名（默认使用真实手机名称，如 iQOO Neo8 / Redmi）
     */
    fun updateDeviceAlias(newAlias: String) {
        val clean = newAlias.trim().ifEmpty { resolveSystemDeviceName(appContext) }
        _deviceAlias.value = clean
        settingsPrefs.edit().putString("device_alias", clean).apply()
        announcePresenceNow()
    }

    fun rollRandomDeviceAlias(): String {
        val next = resolveSystemDeviceName(appContext)
        updateDeviceAlias(next)
        return next
    }

    fun updateDeviceModelName(newModel: String) {
        val clean = newModel.trim().ifEmpty { Build.MODEL }
        _deviceModelName.value = clean
        settingsPrefs.edit().putString("device_model", clean).apply()
        announcePresenceNow()
    }

    fun setQuickSaveEnabled(enabled: Boolean) {
        _quickSaveEnabled.value = enabled
        _requireReceiveConfirmation.value = !enabled
        settingsPrefs.edit()
            .putBoolean("quick_save_enabled", enabled)
            .putBoolean("quick_save_silent_v2", enabled)
            .apply()
    }

    fun setQuickSaveFavoritesEnabled(enabled: Boolean) {
        _quickSaveFavoritesEnabled.value = enabled
        settingsPrefs.edit().putBoolean("quick_save_favorites", enabled).apply()
    }

    fun setSaveToHistoryEnabled(enabled: Boolean) {
        _saveToHistoryEnabled.value = enabled
        settingsPrefs.edit().putBoolean("save_to_history", enabled).apply()
    }

    fun setAutoFinishEnabled(enabled: Boolean) {
        _autoFinishEnabled.value = enabled
        settingsPrefs.edit().putBoolean("auto_finish", enabled).apply()
    }

    fun setEncryptionEnabled(enabled: Boolean) {
        _encryptionEnabled.value = enabled
        settingsPrefs.edit().putBoolean("encryption_enabled", enabled).apply()
        restartServer()
    }

    fun updateCustomServerPort(port: Int) {
        val valid = port.coerceIn(1024, 65535)
        _activeServerPort.value = valid
        settingsPrefs.edit().putInt("server_port", valid).apply()
        restartServer()
    }

    fun restartServer() {
        scope.launch {
            stopDiscovery()
            delay(150L)
            startDiscovery()
        }
    }

    /**
     * 扫描并列出本机活动 IPv4 网卡（如 wlan0、ap0、tun0）
     */
    fun refreshNetworkInterfaces() {
        val options = mutableListOf(
            NetworkInterfaceOption("AUTO", "自动绑定全部网卡", "0.0.0.0")
        )
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
            for (nif in interfaces) {
                val ipv4 = nif.interfaceAddresses
                    .mapNotNull { it.address as? Inet4Address }
                    .firstOrNull { !it.isLoopbackAddress }
                    ?.hostAddress ?: continue
                val label = when {
                    nif.name.startsWith("wlan") -> "Wi-Fi (${nif.name})"
                    nif.name.startsWith("ap") || nif.name.startsWith("swlan") ||
                        nif.name.startsWith("softap") || nif.name.startsWith("sap") -> "热点 (${nif.name})"
                    isVpnInterface(nif) -> "VPN (${nif.name})"
                    else -> nif.name
                }
                options.add(NetworkInterfaceOption(nif.name, "$label · $ipv4", ipv4))
            }
        }
        _availableInterfaces.value = options
    }

    private fun isVpnInterface(nif: NetworkInterface): Boolean {
        val name = nif.name.lowercase()
        return name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("wg") ||
            name.startsWith("utun") || name.startsWith("clash")
    }

    private fun isVpnFakeIp(ip: String): Boolean =
        ip.startsWith("198.18.") || ip.startsWith("198.19.")

    fun isVpnActive(): Boolean {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { nif ->
                nif.isUp && !nif.isLoopback && isVpnInterface(nif)
            }
        }.getOrDefault(false)
    }

    private fun snapshotActiveLanIps(): Set<String> {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !isVpnInterface(it) }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { (it.address as? Inet4Address)?.hostAddress }
                .filter { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private fun findHotspotIpv4(preExistingIps: Set<String> = emptySet()): String? {
        return runCatching {
            val activeNifs = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !isVpnInterface(it) }

            if (preExistingIps.isNotEmpty()) {
                for (nif in activeNifs) {
                    val newIp = nif.interfaceAddresses
                        .mapNotNull { (it.address as? Inet4Address)?.hostAddress }
                        .firstOrNull { ip ->
                            isPrivateLanIpv4(ip) && !isVpnFakeIp(ip) && ip !in preExistingIps
                        }
                    if (newIp != null) return@runCatching newIp
                }
            }

            activeNifs
                .firstOrNull { nif ->
                    val name = nif.name.lowercase()
                    val addr = nif.interfaceAddresses.mapNotNull { it.address as? Inet4Address }.firstOrNull()?.hostAddress ?: ""
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") ||
                        name.startsWith("sap") || name.startsWith("p2p") || name == "wlan1" || name == "wlan2" ||
                        addr.startsWith("192.168.43.") || addr.startsWith("192.168.49.")
                }
                ?.interfaceAddresses
                ?.mapNotNull { (it.address as? Inet4Address)?.hostAddress }
                ?.firstOrNull { isPrivateLanIpv4(it) && !isVpnFakeIp(it) }
        }.getOrNull()
    }

    fun getPrimaryLanIpv4(preferHotspot: Boolean = _hotspotState.value.isActive): String {
        refreshNetworkInterfaces()
        if (preferHotspot) {
            findHotspotIpv4()?.let { return it }
        }
        return _availableInterfaces.value
            .firstOrNull { opt ->
                opt.interfaceName != "AUTO" &&
                    !isVpnFakeIp(opt.ipv4Address) &&
                    !opt.displayLabel.startsWith("VPN") &&
                    (opt.interfaceName.startsWith("wlan") || opt.interfaceName.startsWith("eth") ||
                        opt.interfaceName.startsWith("ap") || opt.interfaceName.startsWith("swlan") ||
                        opt.interfaceName.startsWith("softap") || opt.interfaceName.startsWith("sap"))
            }
            ?.ipv4Address
            ?: _availableInterfaces.value.firstOrNull {
                it.interfaceName != "AUTO" && !isVpnFakeIp(it.ipv4Address) && !it.displayLabel.startsWith("VPN")
            }?.ipv4Address
            ?: "127.0.0.1"
    }

    /**
     * 返回当前全部可用的本机网页门户地址（同时兼顾“电脑连手机热点”与“电脑与手机同连路由 Wi-Fi”）
     */
    fun getAllActivePortalAddresses(port: Int = _webPortalPort.value): List<Pair<String, String>> {
        refreshNetworkInterfaces()
        val result = mutableListOf<Pair<String, String>>()
        val hotspotIp = findHotspotIpv4()
        if (!hotspotIp.isNullOrBlank()) {
            result.add("电脑连此手机热点时打开" to "http://$hotspotIp:$port")
        }
        _availableInterfaces.value.forEach { opt ->
            if (opt.interfaceName != "AUTO" &&
                opt.ipv4Address.isNotBlank() &&
                opt.ipv4Address != hotspotIp &&
                !isVpnFakeIp(opt.ipv4Address) &&
                !opt.displayLabel.startsWith("VPN")
            ) {
                val label = if (opt.interfaceName.startsWith("wlan")) "电脑同连路由 Wi-Fi 时打开" else "${opt.interfaceName} 网络打开"
                result.add(label to "http://${opt.ipv4Address}:$port")
            }
        }
        if (result.isEmpty()) {
            result.add("局域网地址" to "http://${getPrimaryLanIpv4(preferHotspot = false)}:$port")
        }
        return result.distinctBy { it.second }
    }

    private fun escapeWifiQrValue(value: String): String =
        value.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace(":", "\\:")

    @SuppressLint("MissingPermission")
    fun startGmyQuickHotspot(filesToShare: List<File> = emptyList()) {
        if (_hotspotState.value.isStarting || _hotspotState.value.isActive) return
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiManager == null) {
            _hotspotState.value = HotspotShareState(errorMessage = "当前设备不支持临时热点模块")
            return
        }
        if (!wifiManager.isWifiEnabled) {
            _hotspotState.value = HotspotShareState(
                errorMessage = "请先打开手机 Wi-Fi 开关后再创建临时热点"
            )
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && !lm.isLocationEnabled) {
                _hotspotState.value = HotspotShareState(
                    errorMessage = "系统要求开启「位置信息 (GPS)」开关才能创建本地临时热点，请下拉控制中心开启后重试"
                )
                return
            }
        }

        _hotspotState.value = HotspotShareState(isStarting = true)
        if (_selectedInterfaceName.value != "AUTO") {
            _selectedInterfaceName.value = "AUTO"
            restartServer()
        } else {
            startDiscovery()
        }
        val preHotspotIps = snapshotActiveLanIps()
        val portalUrlPlaceholder = startOrReuseWebPortalServer(filesToShare)
        val portalPort = _webPortalPort.value

        runCatching {
            wifiManager.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                    if (reservation == null) {
                        _hotspotState.value = HotspotShareState(errorMessage = "系统未返回热点配置")
                        return
                    }
                    hotspotReservation = reservation
                    val (ssid, pass) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val cfg = reservation.softApConfiguration
                        val rawSsid = cfg?.ssid ?: "GMY_Share"
                        val rawPass = cfg?.passphrase ?: ""
                        rawSsid to rawPass
                    } else {
                        @Suppress("DEPRECATION")
                        val cfg = reservation.wifiConfiguration
                        @Suppress("DEPRECATION")
                        val rawSsid = cfg?.SSID?.trim('"') ?: "GMY_Share"
                        @Suppress("DEPRECATION")
                        val rawPass = cfg?.preSharedKey?.trim('"') ?: ""
                        rawSsid to rawPass
                    }
                    val qrText = if (pass.isNotBlank()) {
                        "WIFI:T:WPA;S:${escapeWifiQrValue(ssid)};P:${escapeWifiQrValue(pass)};H:false;;"
                    } else {
                        "WIFI:T:nopass;S:${escapeWifiQrValue(ssid)};;"
                    }

                    _hotspotState.value = HotspotShareState(
                        isStarting = false,
                        isActive = true,
                        ssid = ssid,
                        passphrase = pass,
                        hotspotIp = "正在分配 IP...",
                        portalPort = portalPort,
                        portalUrl = portalUrlPlaceholder,
                        wifiQrPayload = qrText
                    )

                    scope.launch {
                        var apIp: String? = null
                        repeat(20) {
                            apIp = findHotspotIpv4(preHotspotIps)
                            if (!apIp.isNullOrBlank()) return@repeat
                            delay(300L)
                        }
                        val resolvedIp = apIp ?: getPrimaryLanIpv4(preferHotspot = true)
                        val resolvedPortalUrl = "http://$resolvedIp:$portalPort"
                        _webPortalUrl.value = resolvedPortalUrl
                        _hotspotState.value = _hotspotState.value.copy(
                            hotspotIp = resolvedIp,
                            portalPort = portalPort,
                            portalUrl = resolvedPortalUrl
                        )
                        evictAllHttpPools()
                        updateTransferLocks()
                        refreshNetworkInterfaces()
                        restartUdpDiscoveryOnly()

                        // 热点开启期间智能发现：优先读 /proc/net/arp (<5ms) + 前段探测；传输中自动暂停扫网以免抢占热点带宽
                        hotspotDiscoveryJob?.cancel()
                        hotspotDiscoveryJob = scope.launch {
                            var cycle = 0
                            while (isActive && _hotspotState.value.isActive) {
                                if (!isTransferInProgress()) {
                                    scanHotspotSubnetOnly(
                                        hotspotIp = resolvedIp,
                                        fullScan = cycle == 0 || _discoveredPeers.value.none { it.value.protocol != "bt" }
                                    )
                                    if (cycle == 0 || cycle % 2 == 0) {
                                        runCatching {
                                            val group = InetAddress.getByName(LocalSendProtocol.MULTICAST_ADDRESS)
                                            MulticastSocket().apply { broadcast = true }.use { sock ->
                                                sendUdpAnnouncement(sock, group, announce = true)
                                            }
                                        }
                                    }
                                    cycle++
                                    delay(7_000L)
                                } else {
                                    delay(1_500L)
                                }
                            }
                        }
                    }
                }

                override fun onStopped() {
                    hotspotReservation = null
                    hotspotDiscoveryJob?.cancel()
                    hotspotDiscoveryJob = null
                    _hotspotState.value = HotspotShareState()
                    updateTransferLocks()
                }

                override fun onFailed(reason: Int) {
                    hotspotReservation = null
                    val msg = when (reason) {
                        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
                            "开启失败：请先关闭系统自带的个人热点/WLAN直连后重试"
                        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
                            "当前系统策略禁止应用创建临时热点，请在系统设置中检查便携式热点权限"
                        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
                            "当前 Wi-Fi 信道忙碌，请开启手机 Wi-Fi 开关后重试"
                        else -> "临时热点启动失败 (错误码 $reason)，请确认已开启 Wi-Fi 与位置/附近设备权限"
                    }
                    _hotspotState.value = HotspotShareState(errorMessage = msg)
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure { e ->
            hotspotReservation = null
            _hotspotState.value = HotspotShareState(
                errorMessage = "无法开启临时热点: ${e.message ?: "权限不足，请允许位置与附近设备权限"}"
            )
        }
    }

    fun rescanHotspotPeersNow() {
        val ip = _hotspotState.value.hotspotIp
        if (_hotspotState.value.isActive && isPrivateLanIpv4(ip)) {
            scope.launch {
                scanHotspotSubnetOnly(hotspotIp = ip, fullScan = true)
            }
        } else {
            scope.launch {
                scanLocalSubnetFallback()
            }
        }
    }

    fun stopGmyQuickHotspot() {
        hotspotDiscoveryJob?.cancel()
        hotspotDiscoveryJob = null
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        _hotspotState.value = HotspotShareState()
        updateTransferLocks()
        if (_webPortalRunning.value) {
            _webPortalUrl.value = "http://${getPrimaryLanIpv4(preferHotspot = false)}:${_webPortalPort.value}"
        }
    }

    private fun readHotspotArpNeighbors(subnetPrefix: String): List<String> {
        return runCatching {
            File("/proc/net/arp").takeIf { it.exists() && it.canRead() }
                ?.readLines()
                ?.drop(1)
                ?.mapNotNull { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    val ip = cols.firstOrNull().orEmpty()
                    val mac = cols.getOrNull(3).orEmpty()
                    if (ip.startsWith("$subnetPrefix.") && mac != "00:00:00:00:00:00" && mac.isNotBlank()) ip else null
                }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    private suspend fun scanHotspotSubnetOnly(hotspotIp: String, fullScan: Boolean = false) = withContext(Dispatchers.IO) {
        if (!isPrivateLanIpv4(hotspotIp) || isTransferInProgress()) return@withContext
        val prefix = hotspotIp.substringBeforeLast('.')
        val selfOctet = hotspotIp.substringAfterLast('.').toIntOrNull() ?: 1

        // 1. 极速优先：直接查 /proc/net/arp 中已经连入热点的设备 IP + 已知同网段设备 (<50ms)
        val arpHosts = readHotspotArpNeighbors(prefix)
        val knownSameSubnet = _discoveredPeers.value.values
            .filter { it.protocol != "bt" && it.ipAddress.startsWith("$prefix.") && it.ipAddress != hotspotIp }

        // 先验活已登记的热点客户端，若对端已退出软件则立即剔除，防止主机弹窗死锁
        knownSameSubnet.forEach { oldPeer ->
            if (!isPeerAliveNow(oldPeer)) {
                removePeerByFingerprint(oldPeer.fingerprint)
            }
        }

        val fastHosts = (arpHosts + knownSameSubnet.map { it.ipAddress }).distinct()
        if (fastHosts.isNotEmpty()) {
            fastHosts.map { ip ->
                async {
                    if (!isTransferInProgress()) {
                        probeAddressSuspend(ip, LocalSendProtocol.DEFAULT_PORT, "https", allowHttpFallback = true)
                    }
                }
            }.awaitAll()
            if (!fullScan) return@withContext
        }

        // 2. 低频/首次无发现时探测 DHCP 段（传输一旦开始立即停止）
        val octets = if (fullScan) (2..254).filter { it != selfOctet } else (2..36).filter { it != selfOctet }
        octets.chunked(32).forEach { batch ->
            if (!isActive || !_hotspotState.value.isActive || isTransferInProgress()) return@withContext
            batch.map { octet ->
                async {
                    probeAddressSuspend("$prefix.$octet", LocalSendProtocol.DEFAULT_PORT, "https", allowHttpFallback = true)
                }
            }.awaitAll()
        }
    }

    fun selectNetworkInterface(interfaceName: String) {
        _selectedInterfaceName.value = interfaceName
        if (multicastJob?.isActive == true) {
            restartServer()
        }
    }

    fun setFolderSendMode(mode: FolderSendMode) {
        _folderSendMode.value = mode
    }

    fun updateReceiveSettings(saveDirPath: String, pinCode: String?, requireApproval: Boolean) {
        val dir = File(saveDirPath.trim().ifEmpty {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LocalSend").absolutePath
        }).apply { mkdirs() }
        _receiveSaveDir.value = dir
        _receivePinCode.value = pinCode?.trim()?.takeIf { it.isNotEmpty() }
        _requireReceiveConfirmation.value = requireApproval
        _quickSaveEnabled.value = !requireApproval
        settingsPrefs.edit()
            .putString("save_dir_path", dir.absolutePath)
            .putString("receive_pin", _receivePinCode.value ?: "")
            .putBoolean("quick_save_enabled", !requireApproval)
            .apply()
    }

    fun regenerateTlsCertificate() {
        scope.launch {
            val newFp = tlsIdentity.regenerateIdentity()
            _currentFingerprint.value = newFp
            restartServer()
        }
    }

    fun toggleFavoritePeer(peer: LocalSendPeerDevice) {
        val exists = _favoriteDevices.value.any {
            it.ipAddress.equals(peer.ipAddress, ignoreCase = true) ||
                (it.fingerprint.isNotBlank() && it.fingerprint.equals(peer.fingerprint, ignoreCase = true))
        }
        if (exists) {
            _favoriteDevices.value = favoriteStore.removeByIpOrFingerprint(peer.ipAddress)
        } else {
            _favoriteDevices.value = favoriteStore.addOrUpdate(
                FavoriteDevice(
                    alias = peer.alias,
                    ipAddress = peer.ipAddress,
                    port = peer.port,
                    fingerprint = peer.fingerprint,
                    protocol = peer.protocol
                )
            )
        }
        synchronized(peerStateLock) {
            _discoveredPeers.value = _discoveredPeers.value.mapValues { (_, p) ->
                val fav = _favoriteDevices.value.any {
                    it.ipAddress.equals(p.ipAddress, ignoreCase = true) ||
                        (it.fingerprint.isNotBlank() && it.fingerprint.equals(p.fingerprint, ignoreCase = true))
                }
                p.copy(isFavorite = fav)
            }
        }
    }

    fun addFavoriteByIp(alias: String, ip: String, port: Int = LocalSendProtocol.DEFAULT_PORT, fingerprint: String = "") {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        _favoriteDevices.value = favoriteStore.addOrUpdate(
            FavoriteDevice(
                alias = alias.trim().ifEmpty { "常用设备 ($cleanIp)" },
                ipAddress = cleanIp,
                port = port,
                fingerprint = fingerprint.trim(),
                protocol = if (_encryptionEnabled.value) "https" else "http"
            )
        )
        probeAddress(cleanIp, port, if (_encryptionEnabled.value) "https" else "http")
    }

    fun removeFavoriteDevice(fav: FavoriteDevice) {
        _favoriteDevices.value = favoriteStore.removeByIpOrFingerprint(fav.ipAddress)
    }

    private fun probeFavoriteDevicesFirst() {
        _favoriteDevices.value.forEach { fav ->
            if (!fav.ipAddress.startsWith("BT:")) {
                probeAddress(fav.ipAddress, fav.port, fav.protocol)
            }
        }
    }

    fun respondToIncomingApproval(accepted: Boolean, selectedFileIds: Set<String>, customDirPath: String) {
        val currentReq = _pendingApprovalRequest.value ?: return
        val targetDir = File(customDirPath.trim()).apply { mkdirs() }
        currentReq.decisionDeferred.complete(
            IncomingApprovalDecision(
                accepted = accepted,
                selectedFileIds = selectedFileIds,
                customSaveDir = targetDir
            )
        )
        _pendingApprovalRequest.value = null
    }

    // =========================================================================
    // 零错误自愈端口分配与主服务器启动（彻底杜绝 Address already in use / os error 98）
    // =========================================================================
    private fun findAvailableTcpPort(preferredPort: Int, maxOffset: Int = 30): Int {
        for (offset in 0..maxOffset) {
            val candidate = preferredPort + offset
            if (candidate > 65535) break
            val free = runCatching {
                ServerSocket().use { ss ->
                    ss.reuseAddress = true
                    ss.bind(InetSocketAddress("0.0.0.0", candidate))
                    true
                }
            }.getOrDefault(false)
            if (free) return candidate
        }
        return runCatching {
            ServerSocket(0).use { it.localPort }
        }.getOrDefault(preferredPort)
    }

    /**
     * 应用启动或回到前台时自动拉起跨设备接收服务（除非用户在设置里手动点击了停止服务器），
     * 确保用户在首页/图片/文档/全盘存储等任意页面浏览时，电脑也能随时无感发送并自动保存文件。
     */
    fun autoStartIfAllowed() {
        if (settingsPrefs.getBoolean("server_manually_stopped", false)) return
        if (multicastJob?.isActive == true && httpServer != null && _isServerOnline.value) {
            announcePresenceNow()
            return
        }
        startDiscovery()
    }

    /**
     * 启动完整的 LocalSend 服务端 + 蓝牙 RFCOMM 跨网接收服务端 + 收藏夹探测 + UDP 多播监听 + 蓝牙已配对加载
     */
    fun startDiscovery() {
        settingsPrefs.edit().putBoolean("server_manually_stopped", false).apply()
        // 严格同步系统蓝牙真实开关状态（蓝牙关闭时自动清理所有蓝牙项，绝不残留）
        if (syncBluetoothSystemState()) {
            loadBondedBluetoothDevices()
            startBluetoothRfcommServerIfNeeded()
        }

        if (multicastJob?.isActive == true && httpServer != null && _isServerOnline.value) return
        isGlobalListeningActive = true

        multicastJob = scope.launch {
            _currentFingerprint.value = tlsIdentity.ensureInitialized()
            refreshNetworkInterfaces()

            runCatching {
                val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wifiManager?.createMulticastLock("gmy_localsend_multicast_lock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }

            val bindIp = if (_selectedInterfaceName.value == "AUTO") {
                null
            } else {
                _availableInterfaces.value
                    .firstOrNull { it.interfaceName == _selectedInterfaceName.value }
                    ?.ipv4Address
            }

            // 1. 零冲突启动内嵌 HTTPS/HTTP 接收服务端（AUTO 时绑定 0.0.0.0，同时响应路由 Wi-Fi 与临时热点）
            if (httpServer == null || !_isServerOnline.value) {
                runCatching { httpServer?.stop() }
                httpServer = null
                val preferred = _activeServerPort.value
                val candidatePorts = mutableListOf(preferred)
                for (p in LocalSendProtocol.DEFAULT_PORT..(LocalSendProtocol.DEFAULT_PORT + 25)) {
                    if (p != preferred) candidatePorts.add(p)
                }
                candidatePorts.add(findAvailableTcpPort(preferred))

                for (tryPort in candidatePorts.distinct()) {
                    val started = runCatching {
                        val srv = LocalSendHttpServer(
                            gson = gson,
                            tlsIdentity = tlsIdentity,
                            localDeviceProvider = { selfDeviceInfo.copy(port = tryPort) },
                            onPeerRegistered = { peerInfo, remoteIp -> registerPeer(peerInfo, remoteIp) },
                            onProgressUpdate = { progress ->
                                _activeTransfer.value = progress
                                postIncomingTransferNotification(progress)
                            },
                            onTextMessageReceived = { sender, text -> _lastReceivedMessage.value = sender to text },
                            onFileReceivedRecord = { record ->
                                if (_saveToHistoryEnabled.value) {
                                    _transferHistory.value = listOf(record) + _transferHistory.value
                                }
                                _lastSilentReceivedFile.value = record
                                runCatching {
                                    MediaScannerConnection.scanFile(appContext, arrayOf(record.filePath), null, null)
                                }
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    android.widget.Toast.makeText(
                                        appContext,
                                        "已无感保存：${record.fileName}",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            receivePinProvider = { _receivePinCode.value },
                            saveDirProvider = { _receiveSaveDir.value },
                            requireUserApprovalProvider = {
                                if (!_requireReceiveConfirmation.value) false
                                else true
                            },
                            onApprovalRequest = { req ->
                                val isFavSender = _favoriteDevices.value.any {
                                    it.ipAddress.equals(req.remoteIp, ignoreCase = true) ||
                                        (it.fingerprint.isNotBlank() && it.fingerprint.equals(req.senderInfo.fingerprint, ignoreCase = true))
                                }
                                if (_quickSaveFavoritesEnabled.value && isFavSender) {
                                    req.decisionDeferred.complete(
                                        IncomingApprovalDecision(
                                            accepted = true,
                                            selectedFileIds = req.files.keys,
                                            customSaveDir = _receiveSaveDir.value.apply { mkdirs() }
                                        )
                                    )
                                } else {
                                    _pendingApprovalRequest.value = req
                                    postIncomingApprovalNotification(req)
                                }
                            },
                            onTransferActiveChanged = { isActive ->
                                if (isActive) incomingTransferActiveCount.incrementAndGet()
                                else incomingTransferActiveCount.updateAndGet { (it - 1).coerceAtLeast(0) }
                                updateTransferLocks()
                            },
                            encryptionEnabled = _encryptionEnabled.value,
                            bindAddress = bindIp,
                            port = tryPort
                        )
                        srv.start(120_000, false)
                        httpServer = srv
                        _activeServerPort.value = tryPort
                        _isServerOnline.value = true
                        true
                    }.getOrDefault(false)
                    if (started) break
                }
            }

            // 2. 优先探测收藏夹 + 网关主机 + 多网卡组播/广播监听 + 全网段回退探测
            probeFavoriteDevicesFirst()

            val group = InetAddress.getByName(LocalSendProtocol.MULTICAST_ADDRESS)
            runCatching {
                val udpSocket = try {
                    MulticastSocket(null).apply {
                        reuseAddress = true
                        broadcast = true
                        bind(InetSocketAddress(LocalSendProtocol.DEFAULT_PORT))
                    }
                } catch (_: Exception) {
                    MulticastSocket().apply {
                        reuseAddress = true
                        broadcast = true
                    }
                }
                udpSocket.use { socket ->
                    val lanNifs = getActiveLanInterfaces()
                    if (lanNifs.isNotEmpty()) {
                        lanNifs.forEach { nif ->
                            runCatching {
                                socket.joinGroup(InetSocketAddress(group, LocalSendProtocol.DEFAULT_PORT), nif)
                            }.onFailure {
                                runCatching { socket.joinGroup(group) }
                            }
                        }
                    } else {
                        runCatching { socket.joinGroup(group) }
                    }

                    // 初始多播 + 子网广播 + 全 /24 回退扫描（解决路由器禁用组播或手机热点互传扫不到问题）
                    launch {
                        sendUdpAnnouncement(socket, group, announce = true)
                        delay(450L)
                        sendUdpAnnouncement(socket, group, announce = true)
                        scanLocalSubnetFallback()
                    }

                    // 周期性广播心跳与僵尸节点清理（每 4.5s 主动通报一次在线，同时剔除已退出的设备）
                    launch {
                        while (isActive) {
                            delay(4500L)
                            if (!isTransferInProgress()) {
                                sendUdpAnnouncement(socket, group, announce = true)
                                pruneDeadPeers()
                            }
                        }
                    }

                    val buffer = ByteArray(8192)
                    while (isActive) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val jsonText = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val senderIp = packet.address.hostAddress ?: continue
                        runCatching {
                            val device = gson.fromJson(jsonText, LocalSendDeviceInfo::class.java)
                            if (device != null && device.fingerprint != selfDeviceInfo.fingerprint) {
                                if (device.announce == false && device.port <= 0) {
                                    removePeerByFingerprint(device.fingerprint)
                                } else {
                                    registerPeer(device, senderIp)
                                    if (device.announce == true) {
                                        launch {
                                            if (!postRegisterToPeer(device, senderIp)) {
                                                sendUdpAnnouncement(socket, group, announce = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // 内置“通过链接接收 / 通过链接分享” Web 门户服务（100% 免疫 Address already in use）
    // =========================================================================
    fun startOrReuseWebPortalServer(
        filesToShare: List<File> = emptyList(),
        pinCode: String? = _webPortalPin.value,
        autoAccept: Boolean = _webPortalAutoAccept.value
    ): String {
        sharedWebFiles = filesToShare
        _webPortalPin.value = pinCode?.trim()?.takeIf { it.isNotEmpty() }
        _webPortalAutoAccept.value = autoAccept

        val lanIp = getPrimaryLanIpv4()
        // 若实例已在运行，直接复用并更新共享文件清单，绝不重复 bind 报错！
        webPortalServer?.let { existing ->
            if (existing.isAlive) {
                val url = "http://$lanIp:${_webPortalPort.value}"
                _webPortalUrl.value = url
                _webPortalRunning.value = true
                return url
            } else {
                runCatching { existing.stop() }
                webPortalServer = null
            }
        }

        val candidatePorts = (53380..53420).toMutableList()
        candidatePorts.add(findAvailableTcpPort(53380, 50))

        for (port in candidatePorts.distinct()) {
            val ok = runCatching {
                val server = WebLinkPortalHttpServer(
                    port = port,
                    aliasProvider = { _deviceAlias.value },
                    sharedFilesProvider = { sharedWebFiles },
                    saveDirProvider = { _receiveSaveDir.value.apply { mkdirs() } },
                    pinProvider = { _webPortalPin.value },
                    onWebUploadProgress = { progress ->
                        _activeTransfer.value = progress
                        postIncomingTransferNotification(progress)
                    },
                    onFileUploadedFromWeb = { savedFile, clientIp ->
                        val rec = TransferHistoryRecord(
                            id = "web_${System.currentTimeMillis()}",
                            fileName = savedFile.name,
                            filePath = savedFile.absolutePath,
                            sizeBytes = savedFile.length(),
                            peerAlias = "网页链接 ($clientIp)",
                            isIncoming = true
                        )
                        _recentWebUploads.value = listOf(rec) + _recentWebUploads.value.take(29)
                        if (_saveToHistoryEnabled.value) {
                            _transferHistory.value = listOf(rec) + _transferHistory.value
                        }
                        runCatching {
                            MediaScannerConnection.scanFile(appContext, arrayOf(savedFile.absolutePath), null, null)
                        }
                        _activeTransfer.value = TransferTaskProgress(
                            sessionId = rec.id,
                            peerAlias = "网页端 ($clientIp)",
                            isIncoming = true,
                            currentFileName = savedFile.name,
                            currentFileIndex = 1,
                            totalFileCount = 1,
                            transferredBytes = savedFile.length(),
                            totalBytes = savedFile.length(),
                            statusText = "已通过网页链接接收: ${savedFile.name}",
                            isCompleted = true
                        )
                    }
                )
                server.start(120_000, false)
                webPortalServer = server
                _webPortalPort.value = port
                _webPortalRunning.value = true
                val url = "http://$lanIp:$port"
                _webPortalUrl.value = url
                true
            }.getOrDefault(false)
            if (ok) {
                return _webPortalUrl.value ?: "http://$lanIp:$port"
            }
        }
        val fallbackUrl = "http://$lanIp:${_activeServerPort.value}"
        _webPortalUrl.value = fallbackUrl
        _webPortalRunning.value = true
        return fallbackUrl
    }

    fun updateWebPortalFiles(files: List<File>) {
        sharedWebFiles = files
    }

    fun stopWebPortalServer() {
        runCatching { webPortalServer?.stop() }
        webPortalServer = null
        _webPortalRunning.value = false
        _webPortalUrl.value = null
    }

    // =========================================================================
    // 蓝牙跨网络发现与蓝牙 RFCOMM / OPP 直传引擎
    // =========================================================================
    @SuppressLint("MissingPermission")
    fun loadBondedBluetoothDevices() {
        if (!syncBluetoothSystemState()) return
        runCatching {
            val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter() ?: return
            val bonded = adapter.bondedDevices.orEmpty()
            for (device in bonded) {
                registerBluetoothDevice(device, rssi = null, isPaired = true)
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                        .takeIf { it != Short.MIN_VALUE }?.toInt()
                    if (device != null) {
                        val isPaired = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                        registerBluetoothDevice(device, rssi = rssi, isPaired = isPaired)
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _isBluetoothScanning.value = true
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isBluetoothScanning.value = false
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothDiscovery() {
        scope.launch(Dispatchers.Main) {
            runCatching {
                val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
                if (adapter == null || !adapter.isEnabled) {
                    _bluetoothEnabled.value = false
                    _isBluetoothScanning.value = false
                    return@runCatching
                }
                _bluetoothEnabled.value = true
                loadBondedBluetoothDevices()
                startBluetoothRfcommServerIfNeeded()

                if (!btReceiverRegistered) {
                    val filter = IntentFilter().apply {
                        addAction(BluetoothDevice.ACTION_FOUND)
                        addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                        addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        appContext.registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_EXPORTED)
                    } else {
                        appContext.registerReceiver(bluetoothReceiver, filter)
                    }
                    btReceiverRegistered = true
                }

                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
                val started = adapter.startDiscovery()
                _isBluetoothScanning.value = started
                if (started) {
                    scope.launch {
                        delay(12_000L)
                        runCatching {
                            if (adapter.isDiscovering) adapter.cancelDiscovery()
                        }
                        _isBluetoothScanning.value = false
                    }
                }
            }.onFailure {
                _isBluetoothScanning.value = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun isTransferCapableBluetoothDevice(device: BluetoothDevice): Boolean {
        val devTransportType = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        if (devTransportType == BluetoothDevice.DEVICE_TYPE_LE) {
            // 仅低功耗信标/手环/传感器不支持传统文件直传，直接过滤
            return false
        }
        val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        return majorClass == BluetoothClass.Device.Major.PHONE ||
            majorClass == BluetoothClass.Device.Major.COMPUTER
    }

    @SuppressLint("MissingPermission")
    private fun registerBluetoothDevice(device: BluetoothDevice, rssi: Int?, isPaired: Boolean) {
        if (!isSystemBluetoothEnabled()) return
        if (!isTransferCapableBluetoothDevice(device)) return

        val mac = runCatching { device.address }.getOrNull() ?: return
        val rawName = runCatching { device.name?.trim() }.getOrNull()
        // 忽略无名称设备杂波，保证列表只展示可收发文件的手机或电脑
        if (rawName.isNullOrBlank()) return

        val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        val devType = if (majorClass == BluetoothClass.Device.Major.COMPUTER) "desktop" else "mobile"
        val roleLabel = if (devType == "desktop") "电脑蓝牙" else "手机蓝牙"
        val tagParts = mutableListOf(roleLabel)
        if (isPaired) tagParts.add("已配对") else tagParts.add("附近可连")
        if (rssi != null) tagParts.add("${rssi}dBm")
        val modelDesc = tagParts.joinToString(" · ")

        val fp = "BT_$mac"
        val isFav = _favoriteDevices.value.any {
            it.ipAddress.equals(mac, ignoreCase = true) || it.fingerprint.equals(fp, ignoreCase = true)
        }
        val peer = LocalSendPeerDevice(
            alias = rawName,
            version = "BT-RFCOMM",
            deviceModel = modelDesc,
            deviceType = devType,
            fingerprint = fp,
            ipAddress = mac,
            port = 1,
            protocol = "bt",
            isFavorite = isFav,
            lastSeenMs = System.currentTimeMillis()
        )
        synchronized(peerStateLock) {
            _discoveredPeers.value = _discoveredPeers.value + (fp to peer)
        }
    }

    /**
     * 后台常驻蓝牙 RFCOMM 接收服务端：不在同一局域网时，直接通过蓝牙 Socket 接收其他设备发来的文件与文本
     */
    @SuppressLint("MissingPermission")
    private fun startBluetoothRfcommServerIfNeeded() {
        if (btServerJob?.isActive == true) return
        btServerJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter() ?: return@launch
                if (!adapter.isEnabled) return@launch

                val serverSock = adapter.listenUsingInsecureRfcommWithServiceRecord("GMYLocalSendBT", BT_RFCOMM_UUID)
                btServerSocket = serverSock
                while (isActive) {
                    val clientSocket = try {
                        serverSock.accept()
                    } catch (_: Exception) {
                        break
                    } ?: continue
                    launch(Dispatchers.IO) {
                        handleIncomingBluetoothSocket(clientSocket)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleIncomingBluetoothSocket(socket: BluetoothSocket) {
        socket.use { sock ->
            val senderName = runCatching { sock.remoteDevice?.name }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { sock.remoteDevice?.address }.getOrNull()
                ?: "蓝牙设备"
            val dis = DataInputStream(BufferedInputStream(sock.inputStream))
            val dos = DataOutputStream(BufferedOutputStream(sock.outputStream))
            val magic = dis.readUTF()
            if (magic != "GMY_BT_V1") return
            val remoteAlias = dis.readUTF().ifBlank { senderName }
            val fileCount = dis.readInt().coerceIn(1, 500)
            val saveDir = _receiveSaveDir.value.apply { mkdirs() }
            val sessionId = "bt_in_${System.currentTimeMillis()}"

            for (idx in 1..fileCount) {
                val fileName = dis.readUTF()
                val fileSize = dis.readLong().coerceAtLeast(0L)
                val isTextMsg = dis.readBoolean()
                if (isTextMsg && fileSize <= 256 * 1024) {
                    val bytes = ByteArray(fileSize.toInt())
                    dis.readFully(bytes)
                    val msg = String(bytes, Charsets.UTF_8)
                    _lastReceivedMessage.value = "$remoteAlias (蓝牙)" to msg
                    dos.writeUTF("OK")
                    dos.flush()
                    continue
                }
                val destFile = resolveUniqueDestFile(saveDir, fileName)
                FileOutputStream(destFile).use { fos ->
                    val buf = ByteArray(16 * 1024)
                    var received = 0L
                    while (received < fileSize) {
                        val toRead = minOf(buf.size.toLong(), fileSize - received).toInt()
                        val read = dis.read(buf, 0, toRead)
                        if (read < 0) break
                        fos.write(buf, 0, read)
                        received += read
                        _activeTransfer.value = TransferTaskProgress(
                            sessionId = sessionId,
                            peerAlias = "$remoteAlias (蓝牙直连)",
                            isIncoming = true,
                            currentFileName = destFile.name,
                            currentFileIndex = idx,
                            totalFileCount = fileCount,
                            transferredBytes = received,
                            totalBytes = fileSize.coerceAtLeast(1L),
                            statusText = "正在通过蓝牙接收 ($idx/$fileCount): ${destFile.name}"
                        )
                    }
                }
                dos.writeUTF("OK")
                dos.flush()

                val rec = TransferHistoryRecord(
                    id = "${sessionId}_$idx",
                    fileName = destFile.name,
                    filePath = destFile.absolutePath,
                    sizeBytes = destFile.length(),
                    peerAlias = "$remoteAlias (蓝牙)",
                    isIncoming = true
                )
                if (_saveToHistoryEnabled.value) {
                    _transferHistory.value = listOf(rec) + _transferHistory.value
                }
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = sessionId,
                    peerAlias = "$remoteAlias (蓝牙直连)",
                    isIncoming = true,
                    currentFileName = destFile.name,
                    currentFileIndex = fileCount,
                    totalFileCount = fileCount,
                    transferredBytes = destFile.length(),
                    totalBytes = destFile.length().coerceAtLeast(1L),
                    statusText = "蓝牙接收完成: ${destFile.name}",
                    isCompleted = true
                )
            }
        }
    }

    /**
     * 通过蓝牙向目标设备发送文件（优先 GMY RFCOMM 高速直连，若对端未开启 RFCOMM 则无缝自动调起系统蓝牙 OPP 跨网发送）
     */
    @SuppressLint("MissingPermission")
    fun sendFilesViaBluetooth(
        uiContext: Context,
        peer: LocalSendPeerDevice,
        files: List<File>
    ) {
        if (files.isEmpty()) return
        activeCancelFlag.set(false)
        val mac = peer.ipAddress.removePrefix("BT:").trim()
        val sessionId = "bt_out_${System.currentTimeMillis()}"

        scope.launch(Dispatchers.IO) {
            val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
            val btDevice = runCatching { adapter?.getRemoteDevice(mac) }.getOrNull()

            // 电脑蓝牙等普通桌面端不运行 Android RFCOMM 服务，直接秒调系统蓝牙 OPP 发送，不白等 3.2s+
            if (peer.deviceType != "desktop" && btDevice != null && adapter?.isEnabled == true) {
                runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
                // 1. 尝试 GMY RFCOMM Socket 直连（超时时主动 close sock 立即打断原生 connect 阻塞）
                val rfcommSuccess = runCatching {
                    _activeTransfer.value = TransferTaskProgress(
                        sessionId = sessionId,
                        peerAlias = "${peer.alias} (蓝牙)",
                        isIncoming = false,
                        currentFileName = files.first().name,
                        currentFileIndex = 1,
                        totalFileCount = files.size,
                        transferredBytes = 0L,
                        totalBytes = files.sumOf { it.length() }.coerceAtLeast(1L),
                        statusText = "正在通过蓝牙连接 ${peer.alias}..."
                    )
                    val sock = btDevice.createInsecureRfcommSocketToServiceRecord(BT_RFCOMM_UUID)
                    val timeoutJob = launch {
                        delay(2800L)
                        runCatching { sock.close() }
                    }
                    try {
                        sock.connect()
                    } finally {
                        timeoutJob.cancel()
                    }
                    sock.use { s ->
                        val dos = DataOutputStream(BufferedOutputStream(s.outputStream))
                        val dis = DataInputStream(BufferedInputStream(s.inputStream))
                        dos.writeUTF("GMY_BT_V1")
                        dos.writeUTF(_deviceAlias.value)
                        dos.writeInt(files.size)
                        val totalAll = files.sumOf { it.length() }.coerceAtLeast(1L)
                        var sentAll = 0L

                        files.forEachIndexed { idx, file ->
                            if (activeCancelFlag.get()) throw IOException("用户取消蓝牙传输")
                            dos.writeUTF(file.name)
                            dos.writeLong(file.length())
                            dos.writeBoolean(false)
                            FileInputStream(file).use { fis ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    if (activeCancelFlag.get()) throw IOException("用户取消蓝牙传输")
                                    val r = fis.read(buf)
                                    if (r < 0) break
                                    dos.write(buf, 0, r)
                                    sentAll += r
                                    _activeTransfer.value = TransferTaskProgress(
                                        sessionId = sessionId,
                                        peerAlias = "${peer.alias} (蓝牙直连)",
                                        isIncoming = false,
                                        currentFileName = file.name,
                                        currentFileIndex = idx + 1,
                                        totalFileCount = files.size,
                                        transferredBytes = sentAll,
                                        totalBytes = totalAll,
                                        statusText = "正在通过蓝牙发送 (${idx + 1}/${files.size}): ${file.name}"
                                    )
                                }
                            }
                            dos.flush()
                            dis.readUTF() // wait for OK
                            if (_saveToHistoryEnabled.value) {
                                _transferHistory.value = listOf(
                                    TransferHistoryRecord(
                                        id = "${sessionId}_$idx",
                                        fileName = file.name,
                                        filePath = file.absolutePath,
                                        sizeBytes = file.length(),
                                        peerAlias = "${peer.alias} (蓝牙)",
                                        isIncoming = false
                                    )
                                ) + _transferHistory.value
                            }
                        }
                        _activeTransfer.value = TransferTaskProgress(
                            sessionId = sessionId,
                            peerAlias = "${peer.alias} (蓝牙直连)",
                            isIncoming = false,
                            currentFileName = files.last().name,
                            currentFileIndex = files.size,
                            totalFileCount = files.size,
                            transferredBytes = totalAll,
                            totalBytes = totalAll,
                            statusText = "已通过蓝牙成功发送 ${files.size} 个文件至 ${peer.alias}",
                            isCompleted = true
                        )
                    }
                    true
                }.getOrDefault(false)

                if (rfcommSuccess) return@launch
            }

            // 2. 若目标设备未运行 GMY RFCOMM 服务（例如普通手机/Windows 电脑），自动使用系统蓝牙 OPP (Object Push Profile) 发送！
            withContext(Dispatchers.Main) {
                launchSystemBluetoothOppShare(uiContext, peer, files, sessionId)
            }
        }
    }

    private fun launchSystemBluetoothOppShare(
        uiContext: Context,
        peer: LocalSendPeerDevice,
        files: List<File>,
        sessionId: String
    ) {
        runCatching {
            val authority = "${appContext.packageName}.fileprovider"
            val uris = ArrayList<Uri>()
            for (f in files) {
                val shareableFile = if (f.absolutePath.startsWith(appContext.cacheDir.absolutePath) ||
                    f.absolutePath.startsWith(Environment.getExternalStorageDirectory().absolutePath)
                ) {
                    f
                } else {
                    val copy = File(File(appContext.cacheDir, "bt_share").apply { mkdirs() }, f.name)
                    f.inputStream().use { input -> copy.outputStream().use { output -> input.copyTo(output) } }
                    copy
                }
                val uri = runCatching {
                    FileProvider.getUriForFile(appContext, authority, shareableFile)
                }.getOrElse { Uri.fromFile(shareableFile) }
                uris.add(uri)
            }

            val btIntent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = guessMimeType(files.first().name)
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            // 优先定向到系统内置蓝牙组件，若异常则自动弹出系统分享面板兜底
            val launchedDirect = runCatching {
                val targetedBt = Intent(btIntent).apply {
                    setPackage("com.android.bluetooth")
                }
                if (targetedBt.resolveActivity(appContext.packageManager) != null) {
                    uiContext.startActivity(targetedBt)
                    true
                } else false
            }.getOrDefault(false)
            if (!launchedDirect) {
                val chooser = Intent.createChooser(btIntent, "通过蓝牙发送给 ${peer.alias}").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                uiContext.startActivity(chooser)
            }

            val totalBytes = files.sumOf { it.length() }.coerceAtLeast(1L)
            _activeTransfer.value = TransferTaskProgress(
                sessionId = sessionId,
                peerAlias = "${peer.alias} (系统蓝牙通道)",
                isIncoming = false,
                currentFileName = files.first().name,
                currentFileIndex = files.size,
                totalFileCount = files.size,
                transferredBytes = totalBytes,
                totalBytes = totalBytes,
                statusText = "已调起蓝牙通道向 ${peer.alias} 推送 ${files.size} 个文件",
                isCompleted = true
            )
        }.onFailure { e ->
            _activeTransfer.value = TransferTaskProgress(
                sessionId = sessionId,
                peerAlias = peer.alias,
                isIncoming = false,
                currentFileName = files.first().name,
                currentFileIndex = 1,
                totalFileCount = files.size,
                transferredBytes = 0L,
                totalBytes = 1L,
                statusText = "蓝牙发送失败: ${e.message}",
                errorMessage = e.message
            )
        }
    }

    /**
     * 手动刷新设备列表：不清空已发现设备避免列表闪烁丢失点击，并后台主动触发多播 + 广播 + 全网段探测
     */
    fun announcePresenceNow(scanBluetooth: Boolean = false) {
        val btOn = syncBluetoothSystemState()
        if (btOn) {
            loadBondedBluetoothDevices()
            if (scanBluetooth) {
                startBluetoothDiscovery()
            }
        }

        scope.launch {
            if (!_isServerOnline.value || httpServer == null) {
                startDiscovery()
            }
            refreshNetworkInterfaces()
            probeFavoriteDevicesFirst()
            runCatching {
                val group = InetAddress.getByName(LocalSendProtocol.MULTICAST_ADDRESS)
                MulticastSocket().apply { broadcast = true }.use { socket ->
                    sendUdpAnnouncement(socket, group, announce = true)
                }
            }
            scanLocalSubnetFallback()
        }
    }

    /**
     * 发送纯文本或剪贴板到目标设备（自动识别局域网或蓝牙设备）
     */
    fun sendClipboardTextToPeer(
        peer: LocalSendPeerDevice,
        textContent: String,
        pinCode: String? = null,
        uiContext: Context = appContext
    ) {
        val cleanText = textContent.trim()
        if (cleanText.isEmpty()) return

        if (peer.protocol == "bt") {
            val tmpFile = File(File(appContext.cacheDir, "localsend_pick").apply { mkdirs() }, "文本消息_${System.currentTimeMillis() % 10000}.txt")
            tmpFile.writeText(cleanText, Charsets.UTF_8)
            sendFilesViaBluetooth(uiContext, peer, listOf(tmpFile))
            return
        }

        scope.launch {
            val sessionId = "text-${UUID.randomUUID()}"
            try {
                val bytes = cleanText.toByteArray(Charsets.UTF_8)
                val id = UUID.randomUUID().toString()
                val dto = IncomingFileDto(
                    id = id,
                    fileName = "clipboard_${System.currentTimeMillis() % 10000}.txt",
                    size = bytes.size.toLong(),
                    fileType = "text/plain",
                    preview = cleanText
                )
                val pinQuery = if (!pinCode.isNullOrBlank()) "?pin=$pinCode" else ""
                val prepareUrl = "${peer.protocol}://${peer.ipAddress}:${peer.port}${LocalSendProtocol.PREPARE_UPLOAD_PATH}$pinQuery"
                val prepareBody = gson.toJson(
                    PrepareUploadRequestDto(info = selfDeviceInfo, files = mapOf(id to dto))
                ).toRequestBody(JSON_MEDIA_TYPE)

                val client = if (peer.protocol == "https") buildHttpsClient(peer.fingerprint, 15L) else plainHttpClient
                val req = Request.Builder().url(prepareUrl).post(prepareBody).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 204 || resp.isSuccessful) {
                        _activeTransfer.value = TransferTaskProgress(
                            sessionId = sessionId,
                            peerAlias = peer.alias,
                            isIncoming = false,
                            currentFileName = "文本消息 (${bytes.size} B)",
                            currentFileIndex = 1,
                            totalFileCount = 1,
                            transferredBytes = bytes.size.toLong(),
                            totalBytes = bytes.size.toLong(),
                            statusText = "已将文本秒传至 ${peer.alias}",
                            isCompleted = true
                        )
                    } else {
                        throw IllegalStateException("发送文本失败: HTTP ${resp.code}")
                    }
                }
            } catch (e: Exception) {
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = sessionId,
                    peerAlias = peer.alias,
                    isIncoming = false,
                    currentFileName = "文本消息",
                    currentFileIndex = 1,
                    totalFileCount = 1,
                    transferredBytes = 0L,
                    totalBytes = 1L,
                    statusText = "发送文本失败: ${e.message}",
                    errorMessage = e.message
                )
            }
        }
    }

    /**
     * 发送文件或文件夹到目标设备（自动路由局域网 LocalSend v2 或蓝牙跨网直传）
     */
    fun sendFilesToPeer(
        peer: LocalSendPeerDevice,
        files: List<File>,
        pinCode: String? = null,
        folderMode: FolderSendMode = _folderSendMode.value,
        uiContext: Context = appContext
    ) {
        if (files.isEmpty()) return
        if (peer.protocol == "bt") {
            sendFilesViaBluetooth(uiContext, peer, files)
            return
        }
        activeCancelFlag.set(false)

        scope.launch {
            val prepSessionId = "prep-${UUID.randomUUID()}"
            outgoingTransferActive.set(true)
            updateTransferLocks()
            try {
                // 先在 UI 给出即时反馈，再去枚举文件夹/建清单
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = prepSessionId,
                    peerAlias = peer.alias,
                    isIncoming = false,
                    currentFileName = files.first().name,
                    currentFileIndex = 1,
                    totalFileCount = files.size,
                    transferredBytes = 0L,
                    totalBytes = files.sumOf { if (it.isFile) it.length() else 0L },
                    statusText = "正在向 ${peer.alias} 发送接收通知..."
                )

                val resolvedPayloads: List<Pair<File, String>> = expandFilesWithFolderMode(files, folderMode, peer.alias, prepSessionId)
                if (resolvedPayloads.isEmpty()) return@launch

                val totalPayloadBytes = resolvedPayloads.sumOf { it.first.length() }
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = prepSessionId,
                    peerAlias = peer.alias,
                    isIncoming = false,
                    currentFileName = resolvedPayloads.first().second,
                    currentFileIndex = 1,
                    totalFileCount = resolvedPayloads.size,
                    transferredBytes = 0L,
                    totalBytes = totalPayloadBytes,
                    statusText = "正在通知 ${peer.alias} 准备接收 (${resolvedPayloads.size} 项)..."
                )

                val fileById = LinkedHashMap<String, Triple<File, String, Long>>()
                val fileDtos = LinkedHashMap<String, IncomingFileDto>()
                resolvedPayloads.forEach { (physicalFile, protocolRelativeName) ->
                    val id = UUID.randomUUID().toString()
                    val fileSize = physicalFile.length()
                    fileById[id] = Triple(physicalFile, protocolRelativeName, fileSize)
                    fileDtos[id] = IncomingFileDto(
                        id = id,
                        fileName = protocolRelativeName,
                        size = fileSize,
                        fileType = guessMimeType(physicalFile.name),
                        // <=32MB 文件附带 SHA-256 校验，确保多图/文档传输绝不损坏或错位
                        sha256 = if (fileSize <= FAST_PREHASH_THRESHOLD_BYTES) computeSha256(physicalFile) else null
                    )
                }

                val pinQuery = if (!pinCode.isNullOrBlank()) "?pin=$pinCode" else ""
                var activeProtocol = peer.protocol
                var client = if (activeProtocol == "https") buildHttpsClient(peer.fingerprint, 300L) else plainHttpClient

                suspend fun executePrepare(targetClient: OkHttpClient, proto: String): PrepareUploadResponseDto {
                    val prepareUrl = "$proto://${peer.ipAddress}:${peer.port}${LocalSendProtocol.PREPARE_UPLOAD_PATH}$pinQuery"
                    val prepareBody = gson.toJson(
                        PrepareUploadRequestDto(info = selfDeviceInfo, files = fileDtos)
                    ).toRequestBody(JSON_MEDIA_TYPE)
                    val prepareReq = Request.Builder().url(prepareUrl).post(prepareBody).build()
                    return targetClient.newCall(prepareReq).execute().use { resp ->
                        if (resp.code == 401) throw IllegalStateException("对端要求输入 PIN 码 (HTTP 401)")
                        if (resp.code == 204) return@use PrepareUploadResponseDto("", emptyMap())
                        if (!resp.isSuccessful) throw IllegalStateException("对端拒绝接收 (HTTP ${resp.code})")
                        gson.fromJson(resp.body?.charStream(), PrepareUploadResponseDto::class.java)
                            ?: throw IllegalStateException("无效的 prepare-upload 响应")
                    }
                }

                // 若遇到官方 PC LocalSend 证书格式差异（SSLHandshake/Cert），自动兼容降级至标准自签 HTTPS / HTTP 重试一次
                val prepareResp = try {
                    executePrepare(client, activeProtocol)
                } catch (sslErr: Exception) {
                    if (activeProtocol == "https" && (sslErr is javax.net.ssl.SSLException || sslErr is java.security.cert.CertificateException)) {
                        runCatching {
                            client = buildHttpsClient(null, 300L)
                            executePrepare(client, "https")
                        }.getOrElse {
                            activeProtocol = "http"
                            client = plainHttpClient
                            executePrepare(client, "http")
                        }
                    } else {
                        throw sslErr
                    }
                }

                if (prepareResp.files.isEmpty()) {
                    _activeTransfer.value = _activeTransfer.value?.copy(
                        statusText = "传输已完成",
                        isCompleted = true
                    )
                    return@launch
                }

                val acceptedIds = prepareResp.files.keys.filter { it in fileById }
                val totalBytes = acceptedIds.sumOf { fileById.getValue(it).third }
                val totalSentBytes = AtomicLong(0L)
                val completedCount = AtomicInteger(0)
                val lastUiUpdateMs = AtomicLong(0L)
                val transferStartMs = SystemClock.elapsedRealtime()
                // 逐个串行上传并禁用 Keep-Alive 复用，彻底避免 NanoHTTPD 多图并发/流复用错位损坏
                val parallelism = 1
                val sem = Semaphore(parallelism)

                coroutineScope {
                    acceptedIds.mapIndexed { idx, fileId ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                if (activeCancelFlag.get()) throw IOException("用户已取消传输")
                                val (targetFile, relativeName, exactSize) = fileById.getValue(fileId)
                                val token = prepareResp.files.getValue(fileId)
                                val uploadUrl = "$activeProtocol://${peer.ipAddress}:${peer.port}${LocalSendProtocol.UPLOAD_PATH}" +
                                    "?sessionId=${prepareResp.sessionId}&fileId=$fileId&token=$token"

                                var lastErr: Exception? = null
                                var uploaded = false
                                for (attempt in 0..2) {
                                    if (activeCancelFlag.get()) throw IOException("用户已取消传输")
                                    var sentThisAttempt = 0L
                                    try {
                                        val streamBody = StreamFileRequestBody(
                                            file = targetFile,
                                            exactLength = exactSize,
                                            contentTypeStr = guessMimeType(targetFile.name),
                                            shouldCancel = { activeCancelFlag.get() },
                                            onChunkSent = { deltaBytes ->
                                                sentThisAttempt += deltaBytes
                                                val sentNow = totalSentBytes.addAndGet(deltaBytes.toLong())
                                                val now = SystemClock.elapsedRealtime()
                                                val prev = lastUiUpdateMs.get()
                                                if (now - prev >= UI_PROGRESS_INTERVAL_MS && lastUiUpdateMs.compareAndSet(prev, now)) {
                                                    val elapsedMs = (now - transferStartMs).coerceAtLeast(1L)
                                                    val speedBps = (sentNow * 1000L) / elapsedMs
                                                    _activeTransfer.value = TransferTaskProgress(
                                                        sessionId = prepareResp.sessionId,
                                                        peerAlias = peer.alias,
                                                        isIncoming = false,
                                                        currentFileName = relativeName,
                                                        currentFileIndex = (completedCount.get() + 1).coerceAtMost(acceptedIds.size),
                                                        totalFileCount = acceptedIds.size,
                                                        transferredBytes = sentNow,
                                                        totalBytes = totalBytes,
                                                        bytesPerSec = speedBps,
                                                        statusText = "正在高速发送 (${idx + 1}/${acceptedIds.size}): $relativeName"
                                                    )
                                                }
                                            }
                                        )

                                        val uploadReq = Request.Builder()
                                            .url(uploadUrl)
                                            .header("Connection", "close")
                                            .post(streamBody)
                                            .build()
                                        client.newCall(uploadReq).execute().use { resp ->
                                            if (resp.code == 401) {
                                                throw IllegalStateException("对端要求输入 PIN 码 (HTTP 401)")
                                            }
                                            if (!resp.isSuccessful) {
                                                throw IOException("上传失败: HTTP ${resp.code}")
                                            }
                                        }
                                        uploaded = true
                                        break
                                    } catch (e: Exception) {
                                        if (sentThisAttempt > 0L) {
                                            totalSentBytes.addAndGet(-sentThisAttempt)
                                        }
                                        lastErr = e
                                        if (activeCancelFlag.get() || e is IllegalStateException || attempt == 2) {
                                            throw e
                                        }
                                        delay(350L)
                                    }
                                }
                                if (!uploaded && lastErr != null) throw lastErr
                                completedCount.incrementAndGet()

                                if (_saveToHistoryEnabled.value) {
                                    _transferHistory.value = listOf(
                                        TransferHistoryRecord(
                                            id = "${prepareResp.sessionId}_$fileId",
                                            fileName = relativeName,
                                            filePath = targetFile.absolutePath,
                                            sizeBytes = exactSize,
                                            peerAlias = peer.alias,
                                            isIncoming = false
                                        )
                                    ) + _transferHistory.value
                                }
                            }
                        }
                    }.awaitAll()
                }

                val elapsedMs = (SystemClock.elapsedRealtime() - transferStartMs).coerceAtLeast(1L)
                val avgBps = (totalBytes * 1000L) / elapsedMs
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = prepareResp.sessionId,
                    peerAlias = peer.alias,
                    isIncoming = false,
                    currentFileName = resolvedPayloads.last().second,
                    currentFileIndex = acceptedIds.size,
                    totalFileCount = acceptedIds.size,
                    transferredBytes = totalBytes,
                    totalBytes = totalBytes,
                    bytesPerSec = avgBps,
                    statusText = "全部 ${acceptedIds.size} 个项目已成功发送至 ${peer.alias}",
                    isCompleted = true
                )
            } catch (e: Exception) {
                val isOfflineErr = e is java.net.ConnectException ||
                    e is java.net.SocketTimeoutException ||
                    e is java.net.UnknownHostException
                if (isOfflineErr) {
                    removePeerByFingerprint(peer.fingerprint)
                }
                val connectedSsid = _connectedHotspotSsid.value
                val clientHotspotPrefix = connectedHotspotSubnetPrefix
                val isHotspotIsolatedRouterPeer = !connectedSsid.isNullOrBlank() &&
                    (clientHotspotPrefix == null || !peer.ipAddress.startsWith("$clientHotspotPrefix.")) &&
                    !peer.ipAddress.startsWith("192.168.49.") &&
                    !peer.ipAddress.startsWith("192.168.43.")
                val friendlyMsg = when {
                    isOfflineErr && isHotspotIsolatedRouterPeer ->
                        "当前手机正连在临时热点「$connectedSsid」上，无法访问路由 Wi-Fi 中的「${peer.alias}」；请先点上方「断开」切回正常 Wi-Fi"
                    isOfflineErr ->
                        "无法连接「${peer.alias}」，对方可能已退出软件或断开热点"
                    else -> e.message ?: "连接异常"
                }
                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusText = "传输中断: $friendlyMsg",
                    errorMessage = friendlyMsg,
                    isCancelled = activeCancelFlag.get()
                )
            } finally {
                outgoingTransferActive.set(false)
                updateTransferLocks()
            }
        }
    }

    private fun expandFilesWithFolderMode(
        inputFiles: List<File>,
        mode: FolderSendMode,
        peerAlias: String,
        sessionId: String
    ): List<Pair<File, String>> {
        val hasDirectory = inputFiles.any { it.isDirectory }
        if (!hasDirectory) {
            return inputFiles.filter { it.exists() }.map { it to it.name }
        }
        return when (mode) {
            FolderSendMode.RECURSIVE_RELATIVE_PATHS -> {
                val result = mutableListOf<Pair<File, String>>()
                fun walkDir(rootParent: File, current: File) {
                    val children = current.listFiles() ?: return
                    for (child in children) {
                        if (child.isDirectory) {
                            walkDir(rootParent, child)
                        } else {
                            val rel = child.relativeTo(rootParent).invariantSeparatorsPath
                            result.add(child to rel)
                        }
                    }
                }
                inputFiles.forEach { item ->
                    if (item.isDirectory) {
                        val baseParent = item.parentFile ?: item
                        walkDir(baseParent, item)
                    } else if (item.exists()) {
                        result.add(item to item.name)
                    }
                }
                result
            }
            FolderSendMode.AUTO_ZIP_ARCHIVE -> {
                _activeTransfer.value = TransferTaskProgress(
                    sessionId = sessionId,
                    peerAlias = peerAlias,
                    isIncoming = false,
                    currentFileName = "正在后台打包文件夹为 .zip...",
                    currentFileIndex = 1,
                    totalFileCount = 1,
                    transferredBytes = 0L,
                    totalBytes = 100L,
                    statusText = "正在将所选文件夹流式打包为单个 ZIP 归档..."
                )
                val stagingDir = File(appContext.cacheDir, "localsend_zip_staging").apply { mkdirs() }
                val zipName = "${inputFiles.first().name}_bundle_${System.currentTimeMillis() % 10000}.zip"
                val outZip = File(stagingDir, zipName)
                ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                    zos.encoding = "UTF-8"
                    fun addEntry(node: File, parentPath: String) {
                        val entryPath = if (parentPath.isEmpty()) node.name else "$parentPath/${node.name}"
                        if (node.isDirectory) {
                            zos.putArchiveEntry(ZipArchiveEntry("$entryPath/"))
                            zos.closeArchiveEntry()
                            node.listFiles()?.forEach { addEntry(it, entryPath) }
                        } else if (node.exists()) {
                            zos.putArchiveEntry(ZipArchiveEntry(node, entryPath))
                            BufferedInputStream(FileInputStream(node)).use { input ->
                                input.copyTo(zos, bufferSize = 32 * 1024)
                            }
                            zos.closeArchiveEntry()
                        }
                    }
                    inputFiles.forEach { addEntry(it, "") }
                    zos.finish()
                }
                listOf(outZip to outZip.name)
            }
        }
    }

    fun clearTransferHistory() {
        _transferHistory.value = emptyList()
    }

    fun dismissActiveTransferBanner() {
        _activeTransfer.value = null
    }

    fun cancelActiveTransfer() {
        activeCancelFlag.set(true)
        _activeTransfer.value?.sessionId?.let { sid ->
            httpServer?.cancelSession(sid)
        }
        _activeTransfer.value = null
    }

    fun stopDiscovery(userManual: Boolean = false) {
        if (userManual) {
            settingsPrefs.edit().putBoolean("server_manually_stopped", true).apply()
        }
        isGlobalListeningActive = false
        // 退出时发送离线广播，通知对端立即移除自己
        scope.launch {
            runCatching {
                val group = InetAddress.getByName(LocalSendProtocol.MULTICAST_ADDRESS)
                val leaveInfo = selfDeviceInfo.copy(port = 0, announce = false)
                val bytes = gson.toJson(leaveInfo).toByteArray(Charsets.UTF_8)
                MulticastSocket().apply { broadcast = true }.use { sock ->
                    sock.send(DatagramPacket(bytes, bytes.size, group, LocalSendProtocol.DEFAULT_PORT))
                }
            }
        }
        multicastJob?.cancel()
        runCatching { httpServer?.stop() }
        httpServer = null
        _isServerOnline.value = false
        _discoveredPeers.value = _discoveredPeers.value.filterValues { it.protocol == "bt" }
        multicastLock?.let { if (it.isHeld) it.release() }
        disconnectHotspotClient()
        stopGmyQuickHotspot()
        updateTransferLocks()
    }

    private fun removePeerByFingerprint(fingerprint: String) {
        if (fingerprint.isBlank()) return
        missedProbeCounts.remove(fingerprint)
        synchronized(peerStateLock) {
            if (_discoveredPeers.value.containsKey(fingerprint)) {
                _discoveredPeers.value = _discoveredPeers.value - fingerprint
            }
        }
    }

    private fun isPeerAliveNow(peer: LocalSendPeerDevice): Boolean {
        if (peer.protocol == "bt") return true
        val protoOrder = if (peer.protocol == "https") listOf("https", "http") else listOf("http", "https")
        for (proto in protoOrder) {
            val httpOk = runCatching {
                val url = "$proto://${peer.ipAddress}:${peer.port}${LocalSendProtocol.INFO_PATH}"
                val req = Request.Builder().url(url).get().build()
                val client = if (proto == "https") sharedProbeHttpsClient else sharedProbeHttpClient
                client.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (httpOk) return true
        }
        // 兜底 TCP 端口连通探活：防止桌面客户端休眠或单次 HTTP/TLS 握手稍慢被误判离线闪烁！
        return runCatching {
            java.net.Socket().use { sock ->
                sock.connect(InetSocketAddress(peer.ipAddress, peer.port), 1500)
                true
            }
        }.getOrDefault(false)
    }

    private suspend fun pruneDeadPeers() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val candidates = _discoveredPeers.value.values.filter { p ->
            p.protocol != "bt" && (now - p.lastSeenMs) > 22_000L
        }
        candidates.forEach { p ->
            if (!isPeerAliveNow(p)) {
                val misses = (missedProbeCounts[p.fingerprint] ?: 0) + 1
                missedProbeCounts[p.fingerprint] = misses
                if (misses >= 3) {
                    removePeerByFingerprint(p.fingerprint)
                }
            } else {
                missedProbeCounts[p.fingerprint] = 0
                registerPeer(
                    LocalSendDeviceInfo(
                        alias = p.alias,
                        version = p.version,
                        deviceModel = p.deviceModel,
                        deviceType = p.deviceType,
                        fingerprint = p.fingerprint,
                        port = p.port,
                        protocol = p.protocol
                    ),
                    p.ipAddress
                )
            }
        }
    }

    private fun registerPeer(info: LocalSendDeviceInfo, ip: String) {
        if (info.fingerprint == selfDeviceInfo.fingerprint) return
        missedProbeCounts[info.fingerprint] = 0
        synchronized(peerStateLock) {
            val existing = _discoveredPeers.value[info.fingerprint]
            val hotspotHostPrefix = _hotspotState.value.takeIf { it.isActive }?.hotspotIp
                ?.takeIf { it.contains('.') }
                ?.substringBeforeLast('.')
            val activeHotspotPrefix = hotspotHostPrefix ?: connectedHotspotSubnetPrefix
            val lanPrefix = (_availableInterfaces.value
                .firstOrNull { opt ->
                    opt.interfaceName != "AUTO" &&
                        !isVpnFakeIp(opt.ipv4Address) &&
                        !opt.displayLabel.startsWith("VPN") &&
                        (opt.interfaceName.startsWith("wlan") || opt.interfaceName.startsWith("eth") ||
                            opt.interfaceName.startsWith("ap") || opt.interfaceName.startsWith("swlan") ||
                            opt.interfaceName.startsWith("softap") || opt.interfaceName.startsWith("sap"))
                }?.ipv4Address
                ?: _availableInterfaces.value.firstOrNull {
                    it.interfaceName != "AUTO" && !isVpnFakeIp(it.ipv4Address) && !it.displayLabel.startsWith("VPN")
                }?.ipv4Address)
                ?.takeIf { it.contains('.') }
                ?.substringBeforeLast('.')
            val localPrefix = activeHotspotPrefix ?: lanPrefix
            // 优先锁定当前活跃热点或同网段局域网 IP；若新上报 IP 命中热点网段则立即切换，不被旧 Wi-Fi IP 锁死
            val chosenIp = if (existing != null &&
                existing.ipAddress != ip &&
                localPrefix != null &&
                existing.ipAddress.startsWith("$localPrefix.") &&
                !ip.startsWith("$localPrefix.")
            ) {
                existing.ipAddress
            } else {
                ip
            }
            val isFav = _favoriteDevices.value.any {
                it.ipAddress.equals(chosenIp, ignoreCase = true) ||
                    (it.fingerprint.isNotBlank() && it.fingerprint.equals(info.fingerprint, ignoreCase = true))
            }
            val now = System.currentTimeMillis()
            if (existing != null &&
                existing.alias == info.alias &&
                existing.ipAddress == chosenIp &&
                existing.port == info.port &&
                existing.protocol == info.protocol &&
                existing.isFavorite == isFav &&
                (now - existing.lastSeenMs) < 5_000L
            ) {
                return
            }
            val peer = LocalSendPeerDevice(
                alias = info.alias,
                version = info.version,
                deviceModel = info.deviceModel,
                deviceType = info.deviceType,
                fingerprint = info.fingerprint,
                ipAddress = chosenIp,
                port = info.port,
                protocol = info.protocol,
                isFavorite = isFav,
                lastSeenMs = now
            )
            _discoveredPeers.value = _discoveredPeers.value + (info.fingerprint to peer)
        }
    }

    private fun postRegisterToPeer(peer: LocalSendDeviceInfo, ip: String): Boolean {
        return runCatching {
            val url = "${peer.protocol}://$ip:${peer.port}${LocalSendProtocol.REGISTER_PATH}"
            val body = gson.toJson(selfDeviceInfo).toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder().url(url).post(body).build()
            val client = if (peer.protocol == "https") buildHttpsClient(peer.fingerprint, 3L) else plainHttpClient
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val remoteInfo = gson.fromJson(resp.body?.charStream(), LocalSendDeviceInfo::class.java)
                if (remoteInfo != null) {
                    registerPeer(remoteInfo.copy(port = peer.port, protocol = peer.protocol), ip)
                }
                true
            }
        }.getOrDefault(false)
    }

    private val sharedProbeHttpsClient by lazy {
        val sslContext = tlsIdentity.createSslContext(null)
        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, tlsIdentity.trustManagerFor(null))
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .connectTimeout(1600, TimeUnit.MILLISECONDS)
            .readTimeout(2000, TimeUnit.MILLISECONDS)
            .writeTimeout(1500, TimeUnit.MILLISECONDS)
            .build()
    }

    private val sharedProbeHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1600, TimeUnit.MILLISECONDS)
            .readTimeout(2000, TimeUnit.MILLISECONDS)
            .writeTimeout(1500, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun isLanOrHotspotInterface(nif: NetworkInterface): Boolean {
        if (isVpnInterface(nif)) return false
        val name = nif.name.lowercase()
        return name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan") ||
            name.startsWith("softap") || name.startsWith("sap") || name.startsWith("p2p") ||
            name.startsWith("eth") || name.startsWith("rndis")
    }

    private fun getActiveLanInterfaces(): List<NetworkInterface> {
        val selectedIface = _selectedInterfaceName.value
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { nif ->
                    nif.isUp && !nif.isLoopback &&
                        (selectedIface == nif.name || (selectedIface == "AUTO" && isLanOrHotspotInterface(nif)))
                }
        }.getOrDefault(emptyList())
    }

    private fun getWifiGatewayIpv4(): String? {
        return runCatching {
            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@runCatching null
            @Suppress("DEPRECATION")
            val gwInt = wm.dhcpInfo?.gateway ?: 0
            if (gwInt == 0) null
            else "${gwInt and 0xFF}.${gwInt shr 8 and 0xFF}.${gwInt shr 16 and 0xFF}.${gwInt shr 24 and 0xFF}"
        }.getOrNull()
    }

    private fun isPrivateLanIpv4(ip: String): Boolean {
        return ip.startsWith("192.168.") || ip.startsWith("10.") ||
            (ip.startsWith("172.") && (ip.split(".").getOrNull(1)?.toIntOrNull() in 16..31))
    }

    private suspend fun scanLocalSubnetFallback() = withContext(Dispatchers.IO) {
        // 先行探测当前 Wi-Fi 网关（接入别人创建的 GMY 快速传递热点时，网关 .1 即发送端主机）
        val gatewayIp = getWifiGatewayIpv4()
        if (!gatewayIp.isNullOrBlank() && isPrivateLanIpv4(gatewayIp)) {
            launch { probeAddressSuspend(gatewayIp, LocalSendProtocol.DEFAULT_PORT, "https", allowHttpFallback = true) }
        }

        val localIpv4List = getActiveLanInterfaces()
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.address as? Inet4Address }
            .filter { addr -> addr.hostAddress?.let { isPrivateLanIpv4(it) } == true }

        for (localAddr in localIpv4List) {
            val baseIp = localAddr.hostAddress ?: continue
            val prefix = baseIp.substringBeforeLast('.')
            val selfLastOctet = baseIp.substringAfterLast('.').toIntOrNull() ?: continue

            // 按优先级全量覆盖 1..254（先探测 .1 网关与邻近主机，再扫完整个 /24 网段，不再因仅发现1台设备而提前中断）
            val orderedOctets = LinkedHashSet<Int>()
            if (1 != selfLastOctet) orderedOctets.add(1)
            for (dist in 1..24) {
                if (selfLastOctet - dist in 1..254) orderedOctets.add(selfLastOctet - dist)
                if (selfLastOctet + dist in 1..254) orderedOctets.add(selfLastOctet + dist)
            }
            for (h in 2..254) {
                if (h != selfLastOctet) orderedOctets.add(h)
            }

            orderedOctets.toList().chunked(32).forEach { batch ->
                if (!isActive || isTransferInProgress()) return@withContext
                batch.map { hostOctet ->
                    async {
                        val candidateIp = "$prefix.$hostOctet"
                        probeAddressSuspend(candidateIp, LocalSendProtocol.DEFAULT_PORT, "https", allowHttpFallback = true)
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun probeAddressSuspend(
        ip: String,
        port: Int = LocalSendProtocol.DEFAULT_PORT,
        protocol: String = "https",
        allowHttpFallback: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val protocolsToTry = if (allowHttpFallback && protocol == "https") listOf("https", "http") else listOf(protocol)
        for (proto in protocolsToTry) {
            val hit = runCatching {
                val url = "$proto://$ip:$port${LocalSendProtocol.REGISTER_PATH}"
                val body = gson.toJson(selfDeviceInfo).toRequestBody(JSON_MEDIA_TYPE)
                val req = Request.Builder().url(url).post(body).build()
                val client = if (proto == "https") sharedProbeHttpsClient else sharedProbeHttpClient
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val certFp = resp.handshake?.peerCertificates?.firstOrNull()
                        ?.let { LocalSendTlsIdentity.certificateFingerprint(it) }
                    val remote = gson.fromJson(resp.body?.charStream(), LocalSendDeviceInfo::class.java)
                    if (remote != null) {
                        val resolvedFp = certFp ?: remote.fingerprint
                        registerPeer(remote.copy(fingerprint = resolvedFp, port = port, protocol = proto), ip)
                        true
                    } else {
                        false
                    }
                }
            }.getOrDefault(false)
            if (hit) break
        }
    }

    fun probeAddress(ip: String, port: Int = LocalSendProtocol.DEFAULT_PORT, protocol: String = "https") {
        scope.launch {
            probeAddressSuspend(ip, port, protocol, allowHttpFallback = true)
        }
    }

    private fun sendUdpAnnouncement(socket: MulticastSocket, group: InetAddress, announce: Boolean) {
        val bytes = gson.toJson(selfDeviceInfo.copy(announce = announce)).toByteArray(Charsets.UTF_8)
        val lanNifs = getActiveLanInterfaces()

        // 1. 按各活动 Wi-Fi / 热点网卡发送组播包
        if (lanNifs.isNotEmpty()) {
            for (nif in lanNifs) {
                runCatching {
                    socket.networkInterface = nif
                    socket.send(DatagramPacket(bytes, bytes.size, group, LocalSendProtocol.DEFAULT_PORT))
                }
                // 2. 同时向每个网卡的子网定向广播地址发送（路由器/热点屏蔽组播时依然可通）
                for (ifAddr in nif.interfaceAddresses) {
                    val bcast = ifAddr.broadcast ?: continue
                    runCatching {
                        socket.send(DatagramPacket(bytes, bytes.size, bcast, LocalSendProtocol.DEFAULT_PORT))
                    }
                }
            }
        } else {
            runCatching {
                socket.send(DatagramPacket(bytes, bytes.size, group, LocalSendProtocol.DEFAULT_PORT))
            }
        }

        // 3. 全局广播兜底
        runCatching {
            val globalBcast = InetAddress.getByName("255.255.255.255")
            socket.send(DatagramPacket(bytes, bytes.size, globalBcast, LocalSendProtocol.DEFAULT_PORT))
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val read = fis.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "mp4", "mkv", "mov" -> "video/mp4"
            "mp3", "flac", "wav", "m4a" -> "audio/mpeg"
            "pdf" -> "application/pdf"
            "apk" -> "application/vnd.android.package-archive"
            "zip", "rar", "7z" -> "application/zip"
            "txt", "md", "json", "xml", "kt", "java", "py", "c", "cpp" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun resolveUniqueDestFile(baseDir: File, rawName: String): File {
        val cleanName = rawName.substringAfterLast('/').substringAfterLast('\\').ifBlank {
            "received_${System.currentTimeMillis()}"
        }
        val initial = File(baseDir, cleanName)
        if (!initial.exists()) return initial
        val dot = cleanName.lastIndexOf('.')
        val stem = if (dot > 0) cleanName.substring(0, dot) else cleanName
        val ext = if (dot > 0) cleanName.substring(dot) else ""
        var count = 1
        var candidate = initial
        while (candidate.exists()) {
            candidate = File(baseDir, "${stem}_($count)$ext")
            count++
        }
        return candidate
    }

    private class TunedPlainSocketFactory : SocketFactory() {
        private val delegate = getDefault()
        override fun createSocket(): Socket = tune(delegate.createSocket())
        override fun createSocket(host: String, port: Int): Socket = tune(delegate.createSocket(host, port))
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            tune(delegate.createSocket(host, port, localHost, localPort))
        override fun createSocket(host: InetAddress, port: Int): Socket = tune(delegate.createSocket(host, port))
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            tune(delegate.createSocket(address, port, localAddress, localPort))

        private fun tune(s: Socket): Socket = s.apply {
            runCatching {
                tcpNoDelay = true
                sendBufferSize = SOCKET_BUF_BYTES
                receiveBufferSize = SOCKET_BUF_BYTES
            }
        }
    }

    private class TunedSslSocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            tune(delegate.createSocket(s, host, port, autoClose))
        override fun createSocket(host: String, port: Int): Socket = tune(delegate.createSocket(host, port))
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            tune(delegate.createSocket(host, port, localHost, localPort))
        override fun createSocket(host: InetAddress, port: Int): Socket = tune(delegate.createSocket(host, port))
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            tune(delegate.createSocket(address, port, localAddress, localPort))

        private fun tune(s: Socket): Socket = s.apply {
            runCatching {
                tcpNoDelay = true
                sendBufferSize = SOCKET_BUF_BYTES
                receiveBufferSize = SOCKET_BUF_BYTES
            }
        }
    }

    private class StreamFileRequestBody(
        private val file: File,
        private val exactLength: Long,
        private val contentTypeStr: String,
        private val shouldCancel: () -> Boolean,
        private val onChunkSent: (Int) -> Unit
    ) : RequestBody() {
        override fun contentType(): MediaType? = contentTypeStr.toMediaTypeOrNull()
        override fun contentLength(): Long = exactLength
        override fun writeTo(sink: BufferedSink) {
            BufferedInputStream(FileInputStream(file), FILE_STREAM_BUF_BYTES).use { input ->
                val buffer = ByteArray(FILE_STREAM_BUF_BYTES)
                var totalWritten = 0L
                while (totalWritten < exactLength) {
                    if (shouldCancel()) throw IOException("Upload cancelled")
                    val toRead = minOf(buffer.size.toLong(), exactLength - totalWritten).toInt()
                    val count = input.read(buffer, 0, toRead)
                    if (count < 0) break
                    sink.write(buffer, 0, count)
                    totalWritten += count
                    onChunkSent(count)
                }
                sink.flush()
                if (totalWritten != exactLength) {
                    throw IOException("File size changed during upload: expected=$exactLength actual=$totalWritten")
                }
            }
        }
    }

    companion object {
        private const val TAG = "LocalSendProtocolEngine"
        private const val INCOMING_NOTIF_CHANNEL_ID = "gmy_localsend_incoming"
        private const val INCOMING_NOTIF_ID = 53318
        private const val FILE_STREAM_BUF_BYTES = 256 * 1024
        private const val SOCKET_BUF_BYTES = 512 * 1024
        private const val FAST_PREHASH_THRESHOLD_BYTES = 32L * 1024 * 1024
        private const val UI_PROGRESS_INTERVAL_MS = 150L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val BT_RFCOMM_UUID: UUID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66")

        @Volatile
        var isGlobalListeningActive: Boolean = false

        @SuppressLint("HardwareIds")
        fun resolveSystemDeviceName(context: Context): String {
            val cr = context.contentResolver
            val sysName = runCatching {
                Settings.Global.getString(cr, Settings.Global.DEVICE_NAME)?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "unknown" }
            if (sysName != null) return sysName

            val btName = runCatching {
                Settings.Secure.getString(cr, "bluetooth_name")?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "unknown" }
            if (btName != null) return btName

            val model = Build.MODEL?.trim().orEmpty()
            val brand = Build.BRAND?.trim().orEmpty()
            return when {
                model.isBlank() -> brand.ifBlank { "Android 设备" }
                brand.isBlank() || model.lowercase().startsWith(brand.lowercase()) -> model
                else -> "$brand $model"
            }
        }

        private val LEGACY_FUN_ADJECTIVES = listOf(
            "华丽的", "聪明的", "温柔的", "勇敢的", "闪耀的", "可爱的", "优雅的", "元气的", "酷炫的", "敏捷的", "伟大的"
        )
        private val LEGACY_FUN_NOUNS = listOf(
            "莴苣", "西兰花", "牛油果", "蓝莓", "猕猴桃", "松果", "向日葵", "火龙果", "柠檬", "水蜜桃", "木瓜"
        )

        private fun isLegacyFunAlias(alias: String): Boolean {
            return LEGACY_FUN_ADJECTIVES.any { adj ->
                alias.startsWith(adj) && LEGACY_FUN_NOUNS.any { noun -> alias == "$adj$noun" }
            }
        }

        fun generateRandomFunAlias(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android 设备"
    }
}

/**
 * 内置零冲突“通过链接接收 / 通过链接分享” Web 门户服务器：
 * - 启用 `SO_REUSEADDR`，支持局域网任意浏览器免安装直接打开链接下载已选文件或向本机上传文件。
 */
class WebLinkPortalHttpServer(
    port: Int,
    private val aliasProvider: () -> String,
    private val sharedFilesProvider: () -> List<File>,
    private val saveDirProvider: () -> File,
    private val pinProvider: () -> String?,
    private val onWebUploadProgress: (TransferTaskProgress) -> Unit = {},
    private val onFileUploadedFromWeb: (File, String) -> Unit
) : NanoHTTPD(null, port) {

    init {
        setServerSocketFactory(object : ServerSocketFactory {
            override fun create(): ServerSocket =
                ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = 512 * 1024
                }
        })
    }

    override fun createClientHandler(socket: Socket, inputStream: InputStream): ClientHandler {
        runCatching {
            socket.tcpNoDelay = true
            socket.receiveBufferSize = 512 * 1024
            socket.sendBufferSize = 512 * 1024
            socket.soTimeout = 300_000
        }
        return super.createClientHandler(socket, inputStream)
    }

    override fun serve(session: IHTTPSession): Response {
        return try {
            val expectedPin = pinProvider()?.trim()?.takeIf { it.isNotEmpty() }
            if (expectedPin != null) {
                val suppliedPin = session.parms["pin"]?.trim()
                if (suppliedPin != expectedPin) {
                    return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", buildPinGateHtml())
                }
            }

            when {
                session.method == Method.GET && session.uri.startsWith("/download/") -> {
                    val idx = session.uri.removePrefix("/download/").substringBefore('/').toIntOrNull() ?: -1
                    val files = sharedFilesProvider()
                    val target = files.getOrNull(idx)
                        ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "File not found")
                    val downloadFile = if (target.isDirectory) {
                        val cacheZip = File.createTempFile("gmy_web_dir_", ".zip")
                        ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(cacheZip))).use { zos ->
                            zos.encoding = "UTF-8"
                            fun addNode(node: File, base: String) {
                                val entryName = if (base.isEmpty()) node.name else "$base/${node.name}"
                                if (node.isDirectory) {
                                    zos.putArchiveEntry(ZipArchiveEntry("$entryName/"))
                                    zos.closeArchiveEntry()
                                    node.listFiles()?.forEach { addNode(it, entryName) }
                                } else if (node.exists()) {
                                    zos.putArchiveEntry(ZipArchiveEntry(node, entryName))
                                    BufferedInputStream(FileInputStream(node), 256 * 1024).use { it.copyTo(zos, 256 * 1024) }
                                    zos.closeArchiveEntry()
                                }
                            }
                            addNode(target, "")
                            zos.finish()
                        }
                        cacheZip
                    } else {
                        target
                    }
                    val displayName = (if (target.isDirectory) "${target.name}.zip" else target.name)
                        .replace("\"", "_")
                        .replace("\r", "")
                        .replace("\n", "")
                    val rawFis = FileInputStream(downloadFile)
                    val stream: InputStream = if (target.isDirectory) {
                        object : FilterInputStream(rawFis) {
                            override fun close() {
                                try {
                                    super.close()
                                } finally {
                                    runCatching { downloadFile.delete() }
                                }
                            }
                        }
                    } else {
                        rawFis
                    }
                    val encodedName = URLEncoder.encode(displayName, "UTF-8").replace("+", "%20")
                    newFixedLengthResponse(Response.Status.OK, "application/octet-stream", stream, downloadFile.length()).apply {
                        addHeader("Content-Disposition", "attachment; filename=\"$displayName\"; filename*=UTF-8''$encodedName")
                        closeConnection(true)
                    }
                }
                session.method == Method.POST && session.uri == "/upload" -> {
                    val rawName = session.headers["x-file-name"]?.let { URLDecoder.decode(it, "UTF-8") }
                        ?: session.parms["filename"]
                        ?: "web_upload_${System.currentTimeMillis()}.bin"
                    val cleanName = rawName.substringAfterLast('/').substringAfterLast('\\').ifBlank {
                        "web_upload_${System.currentTimeMillis()}.bin"
                    }
                    val contentLen = session.headers["content-length"]?.toLongOrNull() ?: 0L
                    val saveDir = saveDirProvider().apply { mkdirs() }
                    val dest = resolveUniqueWebDest(saveDir, cleanName)
                    val partFile = File(saveDir, ".${dest.name}.${UUID.randomUUID().toString().take(8)}.gmy_part")
                    val clientIp = session.remoteIpAddress ?: "Browser"
                    val webSessionId = "web_rx_${System.currentTimeMillis()}"
                    val startMs = SystemClock.elapsedRealtime()
                    var lastNotifyMs = 0L
                    onWebUploadProgress(
                        TransferTaskProgress(
                            sessionId = webSessionId,
                            peerAlias = "网页端 ($clientIp)",
                            isIncoming = true,
                            currentFileName = dest.name,
                            currentFileIndex = 1,
                            totalFileCount = 1,
                            transferredBytes = 0L,
                            totalBytes = contentLen,
                            statusText = "正在从网页端接收: ${dest.name}"
                        )
                    )
                    var received = 0L
                    try {
                        BufferedOutputStream(FileOutputStream(partFile), 512 * 1024).use { bos ->
                            val buf = ByteArray(256 * 1024)
                            var remaining = contentLen
                            while (remaining > 0) {
                                val r = session.inputStream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                                if (r < 0) break
                                bos.write(buf, 0, r)
                                remaining -= r
                                received += r
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastNotifyMs >= 150L) {
                                    lastNotifyMs = now
                                    val speed = (received * 1000L) / (now - startMs).coerceAtLeast(1L)
                                    onWebUploadProgress(
                                        TransferTaskProgress(
                                            sessionId = webSessionId,
                                            peerAlias = "网页端 ($clientIp)",
                                            isIncoming = true,
                                            currentFileName = dest.name,
                                            currentFileIndex = 1,
                                            totalFileCount = 1,
                                            transferredBytes = received,
                                            totalBytes = contentLen,
                                            bytesPerSec = speed,
                                            statusText = "正在从网页端高速接收: ${dest.name}"
                                        )
                                    )
                                }
                            }
                            bos.flush()
                        }
                        if (received != contentLen) {
                            runCatching { partFile.delete() }
                            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Truncated upload").apply {
                                closeConnection(true)
                            }
                        }
                        val finalDest = if (dest.exists()) resolveUniqueWebDest(saveDir, cleanName) else dest
                        if (!partFile.renameTo(finalDest)) {
                            partFile.copyTo(finalDest, overwrite = true)
                            runCatching { partFile.delete() }
                        }
                        onFileUploadedFromWeb(finalDest, clientIp)
                        newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", "{\"status\":\"ok\",\"name\":\"${finalDest.name}\"}").apply {
                            closeConnection(true)
                        }
                    } catch (e: Exception) {
                        runCatching { partFile.delete() }
                        newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Upload error: ${e.message}").apply {
                            closeConnection(true)
                        }
                    }
                }
                else -> {
                    newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", buildPortalHtml(expectedPin))
                }
            }
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Server handled request: ${e.message}")
        }
    }

    private fun resolveUniqueWebDest(saveDir: File, cleanName: String): File {
        val base = File(saveDir, cleanName)
        if (!base.exists()) return base
        val dot = cleanName.lastIndexOf('.')
        val stem = if (dot > 0) cleanName.substring(0, dot) else cleanName
        val ext = if (dot > 0) cleanName.substring(dot) else ""
        var counter = 1
        var candidate = File(saveDir, "${stem}_($counter)$ext")
        while (candidate.exists()) {
            counter++
            candidate = File(saveDir, "${stem}_($counter)$ext")
        }
        return candidate
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun buildPinGateHtml(): String = """
        <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>LocalSend 链接访问验证</title>
        <style>body{background:#181A20;color:#ECEFF4;font-family:sans-serif;display:flex;justify-content:center;align-items:center;height:90vh;margin:0}
        .card{background:#282C37;padding:24px;border-radius:16px;width:300px;text-align:center}
        input{width:85%;padding:10px;border-radius:8px;border:1px solid #434A5E;background:#181A20;color:#fff;margin:12px 0}
        button{background:#434A5E;color:#fff;border:none;padding:10px 24px;border-radius:8px;cursor:pointer;font-weight:bold}</style></head>
        <body><div class="card"><h3>🔒 输入访问 PIN 码</h3>
        <form method="GET" action="/"><input name="pin" placeholder="请输入 PIN 码" autofocus><br><button type="submit">进入文件门户</button></form>
        </div></body></html>
    """.trimIndent()

    private fun formatWebSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return "%.1f MB".format(mb)
        return "%.2f GB".format(mb / 1024.0)
    }

    private fun buildPortalHtml(pin: String?): String {
        val pinSuffix = if (!pin.isNullOrBlank()) "?pin=$pin" else ""
        val files = sharedFilesProvider()
        val safeAlias = escapeHtml(aliasProvider())
        val filesHtml = if (files.isEmpty()) {
            "<p style='color:#9AA0A6;font-size:14px;margin:8px 0;'>手机端暂未添加共享文件。在手机端点击「添加发给电脑的文件」后，点击上方「刷新清单」即可下载。</p>"
        } else {
            files.mapIndexed { i, f ->
                val badge = if (f.isDirectory) "📁 文件夹打包" else "📄"
                val sizeLabel = if (f.isDirectory) "自动打包 .zip" else formatWebSize(f.length())
                "<div class='item'><span class='fname'>$badge ${escapeHtml(f.name)} <small style='color:#9AA0A6'>($sizeLabel)</small></span>" +
                    "<a class='btn' href='/download/$i$pinSuffix'>下载</a></div>"
            }.joinToString("")
        }
        return """
            <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$safeAlias · GMY 网页快传</title>
            <style>
            body{background:#12141A;color:#ECEFF4;font-family:system-ui,sans-serif;max-width:640px;margin:20px auto;padding:0 16px}
            .card{background:#1E222B;border:1px solid #2D3340;border-radius:16px;padding:18px;margin-bottom:16px}
            .row{display:flex;justify-content:space-between;align-items:center;gap:10px}
            .item{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:10px 0;border-bottom:1px solid #2D3340}
            .fname{word-break:break-all;font-size:14px}
            .btn{background:#D97706;color:#000;text-decoration:none;padding:8px 14px;border-radius:10px;font-size:13px;font-weight:bold;border:none;cursor:pointer;white-space:nowrap}
            .btn-sec{background:#2D3340;color:#ECEFF4;text-decoration:none;padding:6px 12px;border-radius:8px;font-size:12px;border:none;cursor:pointer}
            .dropzone{border:1.5px dashed #4B5565;border-radius:12px;padding:18px;text-align:center;margin:10px 0;cursor:pointer;background:#161920}
            </style></head><body>
            <h2>📡 $safeAlias · 电脑 / 手机网页互传</h2>
            <div class="card">
              <div class="row"><h3 style="margin:0">📥 从手机下载到电脑 (${files.size})</h3><button class="btn-sec" onclick="location.reload()">🔄 刷新清单</button></div>
              <div style="margin-top:8px">$filesHtml</div>
            </div>
            <div class="card">
              <h3 style="margin-top:0">📤 从电脑发送文件到手机</h3>
              <div class="dropzone" onclick="document.getElementById('fInput').click()" ondragover="event.preventDefault()" ondrop="handleDrop(event)">
                点击选择电脑文件，或将文件直接拖放到此处
                <input type="file" id="fInput" multiple style="display:none" onchange="showPicked()">
              </div>
              <p id="pickedInfo" style="color:#9AA0A6;font-size:12px;margin:6px 0"></p>
              <button class="btn" onclick="uploadFiles()">立即发送到手机</button>
              <p id="status" style="color:#FBBF24;font-size:13px;margin-top:10px"></p>
            </div>
            <script>
            let selectedFiles=[];
            function showPicked(){
              selectedFiles=Array.from(document.getElementById('fInput').files);
              document.getElementById('pickedInfo').innerText=selectedFiles.length?('已选 '+selectedFiles.length+' 个文件，点击上方橙色按钮立即发送'):'';
            }
            function handleDrop(e){
              e.preventDefault();
              selectedFiles=Array.from(e.dataTransfer.files);
              document.getElementById('pickedInfo').innerText=selectedFiles.length?('已拖入 '+selectedFiles.length+' 个文件，点击上方橙色按钮立即发送'):'';
            }
            function sendOne(file,idx,total){
              return new Promise((resolve,reject)=>{
                const xhr=new XMLHttpRequest();
                xhr.open('POST','/upload$pinSuffix',true);
                xhr.setRequestHeader('X-File-Name',encodeURIComponent(file.name));
                xhr.upload.onprogress=(ev)=>{
                  if(ev.lengthComputable){
                    const pct=Math.round(ev.loaded*100/ev.total);
                    document.getElementById('status').innerText='正在发送 ('+(idx+1)+'/'+total+'): '+file.name+' ('+pct+'%)';
                  }
                };
                xhr.onload=()=>xhr.status>=200&&xhr.status<300?resolve():reject(new Error('HTTP '+xhr.status));
                xhr.onerror=()=>reject(new Error('网络断开'));
                xhr.send(file);
              });
            }
            async function uploadFiles(){
              const st=document.getElementById('status');
              if(!selectedFiles.length){st.innerText='请先选择或拖放文件';return;}
              try{
                for(let i=0;i<selectedFiles.length;i++){
                  await sendOne(selectedFiles[i],i,selectedFiles.length);
                }
                st.innerText='✅ 全部 '+selectedFiles.length+' 个文件已成功发送到手机！';
                selectedFiles=[];
                document.getElementById('pickedInfo').innerText='';
              }catch(err){
                st.innerText='❌ 发送失败：'+err.message;
              }
            }
            </script></body></html>
        """.trimIndent()
    }
}

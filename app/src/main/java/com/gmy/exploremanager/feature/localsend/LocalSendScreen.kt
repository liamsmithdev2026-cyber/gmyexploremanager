package com.gmy.exploremanager.feature.localsend

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import java.util.UUID
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import androidx.compose.runtime.ReadOnlyComposable
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// 彻底移除跨设备服务独立硬编码配色，100% 复用主应用 GmyColors 动态主题（随主应用「跟随系统 / 白天模式 / 黑夜模式」实时联动，零冗余占用！）
private val LsBgDark: Color
    @Composable @ReadOnlyComposable get() = GmyColors.AmoledBlack
private val LsCardSurface: Color
    @Composable @ReadOnlyComposable get() = GmyColors.SurfaceDark
private val LsTileSlate: Color
    @Composable @ReadOnlyComposable get() = GmyColors.SurfaceElevated
private val LsPillDark: Color
    @Composable @ReadOnlyComposable get() = GmyColors.SurfaceCard
private val LsNavIndicator: Color
    @Composable @ReadOnlyComposable get() = GmyColors.AmberGoldDim
private val LsAccentBlue: Color
    @Composable @ReadOnlyComposable get() = GmyColors.AmberGold
private val LsAccentPurple: Color
    @Composable @ReadOnlyComposable get() = GmyColors.AmberGold
private val LsTextPrimary: Color
    @Composable @ReadOnlyComposable get() = GmyColors.TextPrimary
private val LsTextSecondary: Color
    @Composable @ReadOnlyComposable get() = GmyColors.TextSecondary
private val LsSuccessGreen: Color
    @Composable @ReadOnlyComposable get() = GmyColors.EmeraldGreen
private val LsDangerRed: Color
    @Composable @ReadOnlyComposable get() = GmyColors.DangerRed

data class InstalledAppEntry(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val apkFile: File,
    val sizeBytes: Long,
    val isSystemApp: Boolean,
    val iconBitmap: ImageBitmap? = null
)

/**
 * 跨设备快传中心 (LocalSendScreen.kt) —— 1:1 复刻官方 LocalSend + 蓝牙跨网直连增强版
 * 1. 底部导航栏精简为「发送」与「设置」双栏（彻底移除左侧无用的“接收”Wi-Fi 图标，后台接收服务全天候自动常驻）。
 * 2. 「选择」6 大真实功能卡片：
 *    - 文件（多选任意文件）、媒体（相册图片/视频）、剪贴板（真实读取系统剪贴板并支持秒发或入队）、
 *    - 文本（输入任意文字秒传）、文件夹（支持系统目录树选择 + 内置快捷目录选择 + 递归/ZIP 双模式）、
 *    - 应用（真实扫描本机已安装应用列表，支持搜索并一键提取 APK 发送）。
 * 3. 「附近的设备」支持局域网设备 + **蓝牙跨网络设备 (`蓝牙搜索`)** 同屏展示与真实互传（支持蓝牙 RFCOMM 直传与系统蓝牙 OPP 跨网发送）。
 * 4. 内置「通过链接接收 / 分享」零冲突 Web 门户，彻底杜绝 `Address already in use (os error 98)` 报错。
 * 5. 「设置」页 1:1 还原“接收”与“网络（服务器在线启停、设备名称如‘华丽的莴苣’、高级设置）”，并彻底剔除“关于 / 支持捐赠 / 隐私政策”等冗余项。
 */
@Composable
fun LocalSendScreen(
    engine: LocalSendProtocolEngine,
    pendingFilesToSend: List<File>,
    allIndexedFiles: List<FileItem> = emptyList(),
    onBack: () -> Unit,
    onOpenReceivedFile: (FileItem) -> Unit = {},
    onLocateInFolder: (File) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val peersMap by engine.discoveredPeers.collectAsState()
    val peers = remember(peersMap) {
        peersMap.values.sortedWith(
            compareByDescending<LocalSendPeerDevice> { it.isFavorite }
                .thenBy { it.protocol == "bt" } // 局域网设备与蓝牙设备同屏分组有序排列
                .thenBy { it.alias.lowercase() }
                .thenBy { it.fingerprint }
        )
    }
    val currentFingerprint by engine.currentFingerprint.collectAsState()
    val deviceAlias by engine.deviceAlias.collectAsState()
    val deviceModelName by engine.deviceModelName.collectAsState()
    val activeServerPort by engine.activeServerPort.collectAsState()
    val isServerOnline by engine.isServerOnline.collectAsState()
    val encryptionEnabled by engine.encryptionEnabled.collectAsState()
    val quickSaveEnabled by engine.quickSaveEnabled.collectAsState()
    val quickSaveFavorites by engine.quickSaveFavoritesEnabled.collectAsState()
    val saveToHistory by engine.saveToHistoryEnabled.collectAsState()
    val autoFinish by engine.autoFinishEnabled.collectAsState()
    val bluetoothEnabled by engine.bluetoothEnabled.collectAsState()
    val isBluetoothScanning by engine.isBluetoothScanning.collectAsState()
    val hotspotState by engine.hotspotState.collectAsState()
    val connectedHotspotSsid by engine.connectedHotspotSsid.collectAsState()
    val hotspotClientStatus by engine.hotspotClientStatus.collectAsState()
    val recentWebUploads by engine.recentWebUploads.collectAsState()
    val webPortalUrl by engine.webPortalUrl.collectAsState()
    val webPortalPort by engine.webPortalPort.collectAsState()
    val webPortalRunning by engine.webPortalRunning.collectAsState()

    val favorites by engine.favoriteDevices.collectAsState()
    val interfaces by engine.availableInterfaces.collectAsState()
    val selectedInterface by engine.selectedInterfaceName.collectAsState()
    val folderMode by engine.folderSendMode.collectAsState()
    val receiveSaveDir by engine.receiveSaveDir.collectAsState()
    val receivePinCode by engine.receivePinCode.collectAsState()
    val requireApproval by engine.requireReceiveConfirmation.collectAsState()
    val pendingApproval by engine.pendingApprovalRequest.collectAsState()
    val historyRecords by engine.transferHistory.collectAsState()
    val activeTransfer by engine.activeTransfer.collectAsState()
    val lastTextMsg by engine.lastReceivedMessage.collectAsState()

    // 底部仅 2 个 Tab：0 = 发送，1 = 设置
    var activeTab by remember { mutableIntStateOf(0) }
    val queuedFiles = remember { mutableStateListOf<File>().apply { addAll(pendingFilesToSend) } }
    LaunchedEffect(pendingFilesToSend) {
        if (pendingFilesToSend.isNotEmpty()) {
            var added = false
            pendingFilesToSend.forEach { f ->
                if ((f.exists() || f.isDirectory) && queuedFiles.none { it.absolutePath == f.absolutePath }) {
                    queuedFiles.add(f)
                    added = true
                }
            }
            if (added || queuedFiles.isNotEmpty()) {
                engine.updateWebPortalFiles(queuedFiles.toList())
            }
        }
    }

    // 弹窗与二级页面状态
    var showWebPortalScreen by remember { mutableStateOf(false) }
    var showHotspotDialog by remember { mutableStateOf(false) }
    var allowHotspotAutoDismiss by remember { mutableStateOf(false) }
    var hotspotQrTab by remember { mutableIntStateOf(0) } // 0 = ① 扫码连热点(极速通道), 1 = ② 仅无App网页扫码
    var showQrScannerScreen by remember { mutableStateOf(false) }
    var hotspotBaselinePeerFps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activePickerMode by remember { mutableStateOf(LocalSendPickerMode.NONE) }
    var showManualConnectDialog by remember { mutableStateOf(false) }
    var showFavoritesDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showTextSendDialog by remember { mutableStateOf(false) }
    var showTroubleshootDialog by remember { mutableStateOf(false) }
    var showSendModeSheet by remember { mutableStateOf(false) }
    var showEditAliasDialog by remember { mutableStateOf(false) }
    var showEditSaveDirDialog by remember { mutableStateOf(false) }
    var showEditPinDialog by remember { mutableStateOf(false) }
    var showAdvancedSettings by remember { mutableStateOf(false) }

    var textDialogTitle by remember { mutableStateOf("输入文本") }
    var clipboardTextDraft by remember { mutableStateOf("") }
    var manualIpInput by remember { mutableStateOf("") }
    var manualPortInput by remember { mutableStateOf(activeServerPort.toString()) }
    var targetPeerForQuickAction by remember { mutableStateOf<LocalSendPeerDevice?>(null) }

    // 轮播底部实用提示语（复刻 1000001588.jpg 与 1000001589.jpg）
    var tipIndex by remember { mutableIntStateOf(0) }
    val tipsList = remember {
        listOf(
            "同一 Wi-Fi 扫不到时，可点「GMY 快速传递」创建临时热点，两台手机直接扫码极速互传。",
            "点「电脑 / 浏览器直传」会生成真实二维码与局域网网址，电脑无需装软件也能互传。",
            "蓝牙通道已过滤耳机、手表等无关外设，仅显示可传输文件的手机和电脑，蓝牙关闭时自动隐藏。"
        )
    }

    // 1. 文件与媒体选择器（后台 IO 协程处理，绝不阻塞主线程）
    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        Toast.makeText(context, "正在准备所选 ${uris.size} 个文件...", Toast.LENGTH_SHORT).show()
        scope.launch(Dispatchers.IO) {
            val resolved = uris.mapNotNull { uri -> resolveUriToCacheFile(context, uri) }
            withContext(Dispatchers.Main) {
                resolved.forEach { f ->
                    if (queuedFiles.none { it.absolutePath == f.absolutePath }) {
                        queuedFiles.add(f)
                    }
                }
                engine.updateWebPortalFiles(queuedFiles.toList())
                if (resolved.isNotEmpty()) {
                    Toast.makeText(context, "已加入 ${resolved.size} 个待发送文件", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 2. 系统文件夹目录树选择器 (OpenDocumentTree)
    val documentTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            scope.launch(Dispatchers.IO) {
                val stagedFolder = copyDocumentTreeToCacheFolder(context, treeUri)
                if (stagedFolder != null) {
                    withContext(Dispatchers.Main) {
                        if (queuedFiles.none { it.absolutePath == stagedFolder.absolutePath }) {
                            queuedFiles.add(stagedFolder)
                        }
                        engine.updateWebPortalFiles(queuedFiles.toList())
                        Toast.makeText(context, "已添加文件夹: ${stagedFolder.name}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 3. 蓝牙跨网搜索权限请求器 (严格联动系统蓝牙开关，仅扫描手机与电脑)
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (engine.syncBluetoothSystemState()) {
            engine.startBluetoothDiscovery()
            Toast.makeText(context, "正在扫描附近的手机/电脑蓝牙设备（已自动过滤耳机外设）...", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "系统蓝牙未开启，已隐藏所有蓝牙设备", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerBluetoothScanWithPermissions() {
        if (!engine.syncBluetoothSystemState()) {
            Toast.makeText(context, "请先开启手机蓝牙后再扫描附近的手机或电脑", Toast.LENGTH_SHORT).show()
            runCatching {
                val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(enableBtIntent)
            }
            return
        }
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
            perms.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        bluetoothPermissionLauncher.launch(perms.toTypedArray())
    }

    // 4. 「GMY 快速传递」临时热点权限请求器 (Android LocalOnlyHotspot)
    val hotspotPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val anyGranted = result.values.any { it }
        if (anyGranted) {
            hotspotQrTab = 0
            allowHotspotAutoDismiss = true
            engine.startGmyQuickHotspot(queuedFiles.toList())
            showHotspotDialog = true
        } else {
            Toast.makeText(context, "需要允许「附近设备/位置」权限才能由本应用创建临时热点", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerGmyHotspotWithPermissions() {
        if (hotspotState.isActive || hotspotState.isStarting) {
            // 用户主动重看热点信息/二维码，绝不自动闪退关窗！
            allowHotspotAutoDismiss = false
            hotspotQrTab = 0
            showHotspotDialog = true
            return
        }
        hotspotBaselinePeerFps = peersMap.keys
        hotspotQrTab = 0
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (needed.isEmpty()) {
            allowHotspotAutoDismiss = true
            engine.startGmyQuickHotspot(queuedFiles.toList())
            showHotspotDialog = true
        } else {
            hotspotPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    // 5. 「扫一扫」相机权限请求器（用于接收端扫描发送方热点二维码 / 网页直传二维码）
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScannerScreen = true
        } else {
            Toast.makeText(context, "需要允许相机权限才能使用「扫一扫」连接热点", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerQrScannerWithPermissions() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            showQrScannerScreen = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // 仅在「全新开启热点」后首次连入新设备时自动关窗一次；之后手动点击查看二维码绝不误触发关窗！
    LaunchedEffect(peersMap, hotspotState.isActive, hotspotState.hotspotIp, showHotspotDialog, allowHotspotAutoDismiss) {
        if (allowHotspotAutoDismiss && hotspotState.isActive && showHotspotDialog) {
            val now = System.currentTimeMillis()
            val hotspotPrefix = hotspotState.hotspotIp.substringBeforeLast('.', "")
            val connectedPeer = peersMap.values.firstOrNull { p ->
                p.protocol != "bt" &&
                    (now - p.lastSeenMs) < 8_000L &&
                    p.fingerprint !in hotspotBaselinePeerFps &&
                    (hotspotPrefix.isBlank() || p.ipAddress.startsWith("$hotspotPrefix."))
            }
            if (connectedPeer != null) {
                allowHotspotAutoDismiss = false
                showHotspotDialog = false
                Toast.makeText(context, "已连接设备「${connectedPeer.alias}」，已在下方显示", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        engine.syncBluetoothSystemState()
        kotlinx.coroutines.delay(90)
        engine.startDiscovery()
    }

    fun appendFilesToQueue(files: List<File>, label: String = "项目") {
        var addedCount = 0
        files.forEach { f ->
            if ((f.exists() || f.isDirectory) && queuedFiles.none { it.absolutePath == f.absolutePath }) {
                queuedFiles.add(f)
                addedCount++
            }
        }
        engine.updateWebPortalFiles(queuedFiles.toList())
        if (addedCount > 0) {
            Toast.makeText(context, "已添加 $addedCount 个$label", Toast.LENGTH_SHORT).show()
        }
    }

    // 应用内四大原生感选择器：文件 / 媒体 / 文件夹 / 应用 (APK) —— 绝不直接跳去系统根目录文件管理器
    when (activePickerMode) {
        LocalSendPickerMode.FILES -> {
            LocalSendDocumentFilePickerScreen(
                allIndexedFiles = allIndexedFiles,
                initialTab = 0,
                onBack = { activePickerMode = LocalSendPickerMode.NONE },
                onConfirmFiles = { files ->
                    appendFilesToQueue(files, "文件")
                    activePickerMode = LocalSendPickerMode.NONE
                },
                onFallbackSystemPicker = {
                    activePickerMode = LocalSendPickerMode.NONE
                    multiFilePicker.launch(arrayOf("*/*"))
                }
            )
            return
        }
        LocalSendPickerMode.ARCHIVES -> {
            LocalSendDocumentFilePickerScreen(
                allIndexedFiles = allIndexedFiles,
                initialTab = 1,
                onBack = { activePickerMode = LocalSendPickerMode.NONE },
                onConfirmFiles = { files ->
                    appendFilesToQueue(files, "压缩包")
                    activePickerMode = LocalSendPickerMode.NONE
                },
                onFallbackSystemPicker = {
                    activePickerMode = LocalSendPickerMode.NONE
                    multiFilePicker.launch(arrayOf("application/zip", "application/x-rar-compressed", "application/x-7z-compressed", "*/*"))
                }
            )
            return
        }
        LocalSendPickerMode.MEDIA -> {
            LocalSendMediaPickerScreen(
                allIndexedFiles = allIndexedFiles,
                onBack = { activePickerMode = LocalSendPickerMode.NONE },
                onConfirmMedia = { files ->
                    appendFilesToQueue(files, "媒体项")
                    activePickerMode = LocalSendPickerMode.NONE
                },
                onFallbackSystemPicker = {
                    activePickerMode = LocalSendPickerMode.NONE
                    multiFilePicker.launch(arrayOf("image/*", "video/*", "audio/*"))
                }
            )
            return
        }
        LocalSendPickerMode.FOLDERS -> {
            LocalSendFolderTreePickerScreen(
                engine = engine,
                onBack = { activePickerMode = LocalSendPickerMode.NONE },
                onConfirmSelection = { files ->
                    appendFilesToQueue(files, "文件夹/文件")
                    activePickerMode = LocalSendPickerMode.NONE
                },
                onFallbackSystemTreePicker = {
                    activePickerMode = LocalSendPickerMode.NONE
                    documentTreePicker.launch(null)
                }
            )
            return
        }
        LocalSendPickerMode.APPS -> {
            LocalSendAppApkPickerScreen(
                onBack = { activePickerMode = LocalSendPickerMode.NONE },
                onConfirmApks = { files ->
                    appendFilesToQueue(files, "应用安装包")
                    activePickerMode = LocalSendPickerMode.NONE
                },
                onFallbackSystemPicker = {
                    activePickerMode = LocalSendPickerMode.NONE
                    multiFilePicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                }
            )
            return
        }
        LocalSendPickerMode.NONE -> Unit
    }

    // 内置「扫一扫」全屏页面（扫描对方热点二维码一键接入，或扫描网页端直传链接）
    if (showQrScannerScreen) {
        GmyQrScannerScreen(
            onQrDecoded = { action ->
                showQrScannerScreen = false
                when (action) {
                    is ScannedQrAction.WifiHotspot -> {
                        if (action.passphrase.isNotBlank()) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("WifiPassword", action.passphrase))
                        }
                        engine.connectToHotspotByQr(action.ssid, action.passphrase)
                        Toast.makeText(context, "正在接入热点「${action.ssid}」...", Toast.LENGTH_SHORT).show()
                    }
                    is ScannedQrAction.WebOrLocalSendUrl -> {
                        runCatching {
                            val parsed = Uri.parse(action.url)
                            val host = parsed.host
                            val port = parsed.port.takeIf { it > 0 } ?: LocalSendProtocol.DEFAULT_PORT
                            if (!host.isNullOrBlank()) {
                                engine.probeAddress(host, port, if (parsed.scheme == "https") "https" else "http")
                            }
                            if (port != LocalSendProtocol.DEFAULT_PORT) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, parsed).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                            } else {
                                Toast.makeText(context, "正在连接 $host:$port ...", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    is ScannedQrAction.PlainText -> {
                        Toast.makeText(context, "已识别内容: ${action.raw.take(40)}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onBack = { showQrScannerScreen = false }
        )
        return
    }

    // 若用户打开了“电脑 / 浏览器互传”子页面
    if (showWebPortalScreen) {
        WebLinkReceiveAndShareScreen(
            engine = engine,
            queuedFiles = queuedFiles,
            recentWebUploads = recentWebUploads,
            webPortalUrl = webPortalUrl,
            webPortalPort = webPortalPort,
            webPortalRunning = webPortalRunning,
            onPickFiles = { mode -> activePickerMode = mode },
            onRemoveQueuedFile = { file ->
                queuedFiles.remove(file)
                engine.updateWebPortalFiles(queuedFiles.toList())
            },
            onClearQueuedFiles = {
                queuedFiles.clear()
                engine.updateWebPortalFiles(emptyList())
            },
            onOpenReceivedFile = onOpenReceivedFile,
            onBack = { showWebPortalScreen = false }
        )
        return
    }

    Scaffold(
        containerColor = LsBgDark,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = LsTextPrimary)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (activeTab == 0) "选择" else "设置",
                        color = LsTextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = LsCardSurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { showEditAliasDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isServerOnline) LsSuccessGreen else LsTextSecondary)
                            )
                            Text(
                                text = "$deviceAlias · #${ activeServerPort % 1000 }",
                                color = LsTextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                // 顶部快捷入口：扫一扫连接、历史记录
                Surface(
                    color = LsCardSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { triggerQrScannerWithPermissions() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "扫一扫", tint = LsAccentBlue, modifier = Modifier.size(16.dp))
                        Text("扫一扫", color = LsTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
                IconButton(onClick = { showHistoryDialog = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.History, contentDescription = "历史记录", tint = LsTextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        },
        bottomBar = {
            // 底部导航栏：按用户要求去掉左边的“接收” (Wi-Fi 图标)，仅保留「发送」与「设置」两项
            Surface(
                color = LsBgDark,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(64.dp)
                        .padding(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LocalSendNavTab(
                        label = "发送",
                        icon = Icons.AutoMirrored.Filled.Send,
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 }
                    )
                    LocalSendNavTab(
                        label = "设置",
                        icon = Icons.Default.Settings,
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 }
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
        ) {
            // 实时收发进度卡片（发送或后台接收时自动浮现）
            activeTransfer?.let { p ->
                item {
                    Surface(
                        color = LsCardSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = p.statusText,
                                    color = LsTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (p.isCompleted || p.errorMessage != null) {
                                    TextButton(onClick = { engine.dismissActiveTransferBanner() }) {
                                        Text("关闭", color = LsAccentBlue, fontSize = 12.sp)
                                    }
                                } else {
                                    TextButton(onClick = { engine.cancelActiveTransfer() }) {
                                        Text("取消", color = LsDangerRed, fontSize = 12.sp)
                                    }
                                }
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (p.totalBytes > 0L) (p.transferredBytes.toFloat() / p.totalBytes).coerceIn(0f, 1f) else 0f
                                },
                                color = LsAccentBlue,
                                trackColor = LsPillDark,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            val speedSuffix = if (p.bytesPerSec > 0L) {
                                " · ${formatReadableBytes(p.bytesPerSec)}/s"
                            } else ""
                            Text(
                                text = "${formatReadableBytes(p.transferredBytes)} / ${formatReadableBytes(p.totalBytes)}$speedSuffix · (${p.currentFileIndex}/${p.totalFileCount})",
                                color = LsTextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // 收到文本消息卡片（支持一键复制）
            lastTextMsg?.let { (sender, text) ->
                item {
                    Surface(
                        color = LsCardSurface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("收到来自 $sender 的文本", color = LsAccentBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(text, color = LsTextPrimary, fontSize = 14.sp)
                            }
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("LocalSend", text))
                                    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("复制", color = LsAccentBlue, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            when (activeTab) {
                // ================================================================
                // Tab 0: 发送与接收主页
                // ================================================================
                0 -> {
                    // 1. 「选择」6 格卡片 (文件 / 媒体 / 剪贴板 / 压缩包 / 文件夹 / 应用)
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SelectTileCard("文件", Icons.Default.Description, Modifier.weight(1f)) {
                                    activePickerMode = LocalSendPickerMode.FILES
                                }
                                SelectTileCard("媒体", Icons.Default.Image, Modifier.weight(1f)) {
                                    activePickerMode = LocalSendPickerMode.MEDIA
                                }
                                SelectTileCard("剪贴板", Icons.Default.ContentPaste, Modifier.weight(1f)) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                    if (clipText.isNotEmpty()) {
                                        val f = createTempTextPayloadFile(context, "剪贴板_${System.currentTimeMillis() % 10000}.txt", clipText)
                                        if (queuedFiles.none { it.absolutePath == f.absolutePath }) {
                                            queuedFiles.add(f)
                                            engine.updateWebPortalFiles(queuedFiles.toList())
                                        }
                                        Toast.makeText(context, "已从剪贴板导入文本 (${clipText.length} 字)，点击下方设备即可发送", Toast.LENGTH_SHORT).show()
                                    } else {
                                        textDialogTitle = "剪贴板为空，可手动输入文本"
                                        clipboardTextDraft = ""
                                        showTextSendDialog = true
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SelectTileCard("压缩包", Icons.Default.FolderZip, Modifier.weight(1f)) {
                                    activePickerMode = LocalSendPickerMode.ARCHIVES
                                }
                                SelectTileCard("文件夹", Icons.Default.Folder, Modifier.weight(1f)) {
                                    activePickerMode = LocalSendPickerMode.FOLDERS
                                }
                                SelectTileCard("应用", Icons.Default.Apps, Modifier.weight(1f)) {
                                    activePickerMode = LocalSendPickerMode.APPS
                                }
                            }
                        }
                    }

                    // 1.5 三大独立场景快连卡（彼此状态完全独立，绝不相互误亮）：建临时热点 / 扫一扫连入 / 电脑浏览器互传
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // 场景 1：发送方建临时热点
                                val isHotspotOn = hotspotState.isActive
                                Surface(
                                    color = if (isHotspotOn) LsSuccessGreen.copy(alpha = 0.16f) else LsCardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = 0.8.dp,
                                            color = if (isHotspotOn) LsSuccessGreen.copy(alpha = 0.7f) else LsTileSlate,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { triggerGmyHotspotWithPermissions() }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.WifiTethering,
                                            contentDescription = "GMY 快速传递",
                                            tint = if (isHotspotOn) LsSuccessGreen else LsAccentBlue,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        Text(
                                            text = if (isHotspotOn) "热点已开" else if (hotspotState.isStarting) "创建中..." else "GMY 快速传递",
                                            color = LsTextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isHotspotOn) "查看密码/二维码" else "发方建临时热点",
                                            color = if (isHotspotOn) LsSuccessGreen else LsTextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // 场景 2：接收方扫一扫连热点 / 网址
                                val isClientJoined = !connectedHotspotSsid.isNullOrBlank()
                                Surface(
                                    color = if (isClientJoined) LsSuccessGreen.copy(alpha = 0.16f) else LsCardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = 0.8.dp,
                                            color = if (isClientJoined) LsSuccessGreen.copy(alpha = 0.7f) else LsTileSlate,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { triggerQrScannerWithPermissions() }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCodeScanner,
                                            contentDescription = "扫一扫连接",
                                            tint = if (isClientJoined) LsSuccessGreen else LsAccentBlue,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        Text(
                                            text = if (isClientJoined) "已连热点" else "扫一扫连接",
                                            color = LsTextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isClientJoined) connectedHotspotSsid!! else "收方扫码连Wi-Fi",
                                            color = if (isClientJoined) LsSuccessGreen else LsTextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // 场景 3：手机 ↔ 电脑浏览器独立入口（状态不与热点混淆）
                                val isPcModeHighlight = webPortalRunning && !hotspotState.isActive
                                Surface(
                                    color = if (isPcModeHighlight) LsAccentBlue.copy(alpha = 0.14f) else LsCardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = 0.8.dp,
                                            color = if (isPcModeHighlight) LsAccentBlue.copy(alpha = 0.65f) else LsTileSlate,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            engine.startOrReuseWebPortalServer(queuedFiles.toList())
                                            showWebPortalScreen = true
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Computer,
                                            contentDescription = "电脑浏览器互传",
                                            tint = LsAccentBlue,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        Text(
                                            text = "电脑浏览器",
                                            color = LsTextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isPcModeHighlight) "正在运行 · 点打开" else "手机↔电脑免装传",
                                            color = if (isPcModeHighlight) LsAccentBlue else LsTextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // 已开启临时热点状态栏（点可重开二维码，或一键关闭）
                            if (hotspotState.isActive) {
                                Surface(
                                    color = LsSuccessGreen.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            allowHotspotAutoDismiss = false
                                            hotspotQrTab = 0
                                            showHotspotDialog = true
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "临时热点：${hotspotState.ssid}  |  密码：${hotspotState.passphrase.ifBlank { "无密码" }}",
                                                color = LsTextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "对方连接后将自动在下方显示 · 点击重看二维码",
                                                color = LsTextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        TextButton(onClick = { engine.stopGmyQuickHotspot() }) {
                                            Text("关闭热点", color = LsDangerRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            // 接收端扫码连接热点状态栏
                            if (!hotspotClientStatus.isNullOrBlank()) {
                                Surface(
                                    color = LsAccentBlue.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = hotspotClientStatus!!,
                                            color = LsTextPrimary,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { engine.disconnectHotspotClient() }) {
                                            Text("断开", color = LsDangerRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            // 接收方常态提示条：让作为接收端的人明确知道如何接收文件
                            if (queuedFiles.isEmpty() && !hotspotState.isActive && hotspotClientStatus.isNullOrBlank()) {
                                Surface(
                                    color = LsCardSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DownloadForOffline,
                                                contentDescription = null,
                                                tint = if (isServerOnline) LsSuccessGreen else LsTextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "接收就绪（存至 ${receiveSaveDir.name}）· 收文件直接点「扫一扫」",
                                                color = LsTextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 已选待发送项目卡片（支持查看明细、通过链接分享、清空）
                    if (queuedFiles.isNotEmpty()) {
                        item {
                            val totalBytes = remember(queuedFiles.size) {
                                queuedFiles.sumOf { f ->
                                    if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()
                                }
                            }
                            Surface(
                                color = LsCardSurface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "已选择 ${queuedFiles.size} 个项目 · ${formatReadableBytes(totalBytes)}",
                                                color = LsAccentBlue,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "点击下方任意局域网或蓝牙设备即可立即发送",
                                                color = LsTextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(
                                                onClick = {
                                                    engine.startOrReuseWebPortalServer(queuedFiles.toList())
                                                    showWebPortalScreen = true
                                                }
                                            ) {
                                                Text("通过链接分享", color = LsAccentBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            TextButton(
                                                onClick = {
                                                    queuedFiles.clear()
                                                    engine.updateWebPortalFiles(emptyList())
                                                }
                                            ) {
                                                Text("清空", color = LsTextSecondary, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        queuedFiles.forEach { file ->
                                            Surface(
                                                color = LsPillDark,
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                                        contentDescription = null,
                                                        tint = LsAccentBlue,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Text(
                                                        text = file.name,
                                                        color = LsTextPrimary,
                                                        fontSize = 12.sp,
                                                        maxLines = 1
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = "移除",
                                                        tint = LsTextSecondary,
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .clickable {
                                                                queuedFiles.remove(file)
                                                                engine.updateWebPortalFiles(queuedFiles.toList())
                                                            }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. 「附近的设备」标题栏 + 工具按钮（刷新 / 蓝牙搜索 / 靶心模式 / 收藏夹 / 设置）
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "附近的设备",
                                    color = LsTextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                // 蓝牙跨网搜索胶囊按钮（严格联动系统蓝牙开关，仅显示可传输的手机和电脑）
                                Surface(
                                    color = when {
                                        !bluetoothEnabled -> LsPillDark
                                        isBluetoothScanning -> LsAccentBlue.copy(alpha = 0.22f)
                                        else -> LsTileSlate
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.clickable { triggerBluetoothScanWithPermissions() }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                !bluetoothEnabled -> Icons.Default.BluetoothDisabled
                                                isBluetoothScanning -> Icons.Default.BluetoothSearching
                                                else -> Icons.Default.Bluetooth
                                            },
                                            contentDescription = "蓝牙搜索",
                                            tint = when {
                                                !bluetoothEnabled -> LsTextSecondary
                                                isBluetoothScanning -> LsAccentBlue
                                                else -> LsTextPrimary
                                            },
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = when {
                                                !bluetoothEnabled -> "蓝牙已关闭"
                                                isBluetoothScanning -> "扫描手机/电脑..."
                                                else -> "蓝牙(手机/电脑)"
                                            },
                                            color = when {
                                                !bluetoothEnabled -> LsTextSecondary
                                                isBluetoothScanning -> LsAccentBlue
                                                else -> LsTextPrimary
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                                IconButton(
                                    onClick = {
                                        engine.announcePresenceNow()
                                        tipIndex = (tipIndex + 1) % tipsList.size
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Sync, contentDescription = "刷新", tint = LsTextPrimary, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { showManualConnectDialog = true }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.AdsClick, contentDescription = "手动连接/链接分享", tint = LsTextPrimary, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { showFavoritesDialog = true }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Favorite, contentDescription = "收藏设备", tint = LsTextPrimary, modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { showSendModeSheet = true }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Settings, contentDescription = "发送模式设置", tint = LsTextPrimary, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }

                    // 4. 已发现的局域网/热点设备 + 跨网蓝牙设备列表
                    if (peers.isNotEmpty()) {
                        items(peers, key = { "${if (it.protocol == "bt") "bt" else "lan"}_${it.fingerprint.ifBlank { it.ipAddress }}" }) { peer ->
                            val isBt = peer.protocol == "bt"
                            Surface(
                                color = LsCardSurface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (queuedFiles.isNotEmpty()) {
                                            Toast.makeText(context, "正在向「${peer.alias}」发起传输...", Toast.LENGTH_SHORT).show()
                                            engine.sendFilesToPeer(
                                                peer = peer,
                                                files = queuedFiles.toList(),
                                                uiContext = context
                                            )
                                        } else {
                                            targetPeerForQuickAction = peer
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isBt -> Icons.Default.Bluetooth
                                            peer.deviceType == "desktop" -> Icons.Default.Laptop
                                            peer.deviceType == "web" -> Icons.Default.Language
                                            else -> Icons.Default.PhoneAndroid
                                        },
                                        contentDescription = null,
                                        tint = if (isBt) LsAccentBlue else LsTextPrimary.copy(alpha = 0.85f),
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = peer.alias,
                                                color = LsTextPrimary,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Surface(
                                                color = if (isBt) LsAccentBlue.copy(alpha = 0.18f) else LsPillDark,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = if (isBt) "蓝牙跨网" else "#${peer.ipAddress.substringAfterLast('.', peer.fingerprint.take(3))}",
                                                    color = if (isBt) LsAccentBlue else LsTextSecondary,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            Surface(
                                                color = LsPillDark,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = if (isBt) {
                                                        "${peer.deviceModel ?: "蓝牙直传"} · ${peer.ipAddress.takeLast(8)}"
                                                    } else {
                                                        "${peer.deviceModel ?: peer.deviceType ?: "LAN"} · ${peer.ipAddress}"
                                                    },
                                                    color = LsTextSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                    IconButton(onClick = { engine.toggleFavoritePeer(peer) }) {
                                        Icon(
                                            imageVector = if (peer.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = if (peer.isFavorite) LsAccentBlue else LsTextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. 复刻 1000001588.jpg / 1000001589.jpg 的雷达扫描占位卡片 + 故障排除 + 底部提示语
                    item {
                        if (peers.isEmpty()) {
                            Surface(
                                color = LsCardSurface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        engine.announcePresenceNow()
                                        tipIndex = (tipIndex + 1) % tipsList.size
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 22.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        imageVector = if (tipIndex % 2 == 0) Icons.Default.Language else Icons.Default.Laptop,
                                        contentDescription = null,
                                        tint = LsTextSecondary.copy(alpha = 0.45f),
                                        modifier = Modifier.size(38.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .width(48.dp)
                                                    .height(18.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(LsPillDark)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(82.dp)
                                                    .height(18.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(LsPillDark)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "故障排除",
                                color = LsAccentBlue,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showTroubleshootDialog = true }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                            Text(
                                text = tipsList[tipIndex % tipsList.size],
                                color = LsTextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 19.sp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }

                // ================================================================
                // Tab 1: 设置页 (1:1 复刻 1000001592.jpg，去除“其他 / 关于 / 支持捐赠 / 隐私政策”)
                // ================================================================
                1 -> {
                    // 1. 「接收」卡片
                    item {
                        Surface(
                            color = LsCardSurface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    text = "接收",
                                    color = LsTextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )

                                LocalSendSwitchRow(
                                    label = "快速保存（无感自动保存）",
                                    checked = quickSaveEnabled,
                                    onCheckedChange = { engine.setQuickSaveEnabled(it) }
                                )

                                LocalSendSwitchRow(
                                    label = "快速保存收藏夹设备",
                                    checked = quickSaveFavorites,
                                    onCheckedChange = { engine.setQuickSaveFavoritesEnabled(it) }
                                )

                                LocalSendActionRow(
                                    label = "需要 PIN 码",
                                    buttonText = if (receivePinCode.isNullOrBlank()) "未设置 (点击设置)" else "已启用 (${receivePinCode})",
                                    onClick = { showEditPinDialog = true }
                                )

                                LocalSendActionRow(
                                    label = "保存目录",
                                    buttonText = receiveSaveDir.name.ifBlank { "LocalSend" },
                                    onClick = { showEditSaveDirDialog = true }
                                )

                                LocalSendSwitchRow(
                                    label = "自动完成",
                                    checked = autoFinish,
                                    onCheckedChange = { engine.setAutoFinishEnabled(it) }
                                )

                                LocalSendSwitchRow(
                                    label = "保存到历史记录",
                                    checked = saveToHistory,
                                    onCheckedChange = { engine.setSaveToHistoryEnabled(it) }
                                )
                            }
                        }
                    }

                    // 2. 「网络」卡片（1:1 复刻 1000001592.jpg：服务器启停 + 设备名称“华丽的莴苣” + 蓝牙跨网）
                    item {
                        Surface(
                            color = LsCardSurface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    text = "网络",
                                    color = LsTextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )

                                // 服务器 (在线 / 离线) + 右侧 ▶ / ⏹ 组合胶囊按钮
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isServerOnline) "服务器 (在线 · $activeServerPort)" else "服务器 (离线)",
                                            color = LsTextPrimary,
                                            fontSize = 15.sp
                                        )
                                        Text(
                                            text = if (isServerOnline) "零冲突自愈监听中" else "点击右侧播放键启动接收服务",
                                            color = LsTextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Surface(
                                        color = LsTileSlate,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .width(156.dp)
                                            .height(44.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    if (isServerOnline) {
                                                        engine.restartServer()
                                                        Toast.makeText(context, "服务器已平滑重启 (端口 $activeServerPort)", Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        engine.startDiscovery()
                                                        Toast.makeText(context, "服务器已启动", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (isServerOnline) Icons.Default.Refresh else Icons.Default.PlayArrow,
                                                    contentDescription = "启动或重启服务器",
                                                    tint = LsTextPrimary
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (isServerOnline) {
                                                        engine.stopDiscovery(userManual = true)
                                                        Toast.makeText(context, "服务器已停止", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                enabled = isServerOnline
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Stop,
                                                    contentDescription = "停止服务器",
                                                    tint = if (isServerOnline) LsTextPrimary else LsTextSecondary.copy(alpha = 0.4f)
                                                )
                                            }
                                        }
                                    }
                                }

                                // 设备名称（如“华丽的莴苣”）
                                LocalSendActionRow(
                                    label = "设备名称",
                                    buttonText = deviceAlias,
                                    onClick = { showEditAliasDialog = true }
                                )

                                // 通过链接接收 / 分享（零错误自愈门户）
                                LocalSendActionRow(
                                    label = "通过链接接收 / 分享",
                                    buttonText = if (webPortalRunning) "运行中 (:$webPortalPort)" else "打开网页门户",
                                    onClick = {
                                        engine.startOrReuseWebPortalServer(queuedFiles.toList())
                                        showWebPortalScreen = true
                                    }
                                )

                                // 蓝牙跨网搜索与可见性（严格同步蓝牙开关，仅显示手机与电脑）
                                LocalSendActionRow(
                                    label = "蓝牙传文件 (仅手机/电脑)",
                                    buttonText = when {
                                        !bluetoothEnabled -> "蓝牙已关闭 (点击开启)"
                                        isBluetoothScanning -> "正在扫描附近手机/电脑..."
                                        else -> "搜索并开启可被发现"
                                    },
                                    onClick = {
                                        triggerBluetoothScanWithPermissions()
                                        if (engine.isSystemBluetoothEnabled()) {
                                            runCatching {
                                                val discoverableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                                                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(discoverableIntent)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // 3. 右下角「高级设置」勾选框（复刻 1000001592.jpg，彻底去掉“其他/关于/捐赠/隐私政策”）
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "高级设置",
                                color = LsTextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .clickable { showAdvancedSettings = !showAdvancedSettings }
                                    .padding(end = 6.dp)
                            )
                            Checkbox(
                                checked = showAdvancedSettings,
                                onCheckedChange = { showAdvancedSettings = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = LsTileSlate,
                                    uncheckedColor = LsTextSecondary,
                                    checkmarkColor = LsTextPrimary
                                )
                            )
                        }
                    }

                    if (showAdvancedSettings) {
                        item {
                            Surface(
                                color = LsCardSurface,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = "高级网络与协议",
                                        color = LsTextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    LocalSendActionRow(
                                        label = "设备型号",
                                        buttonText = deviceModelName,
                                        onClick = {
                                            val next = if (deviceModelName == Build.MODEL) "GMY-${Build.MODEL}" else Build.MODEL
                                            engine.updateDeviceModelName(next)
                                        }
                                    )
                                    LocalSendActionRow(
                                        label = "监听端口 (冲突自动自愈)",
                                        buttonText = activeServerPort.toString(),
                                        onClick = {
                                            val nextPort = if (activeServerPort == 53317) 53318 else 53317
                                            engine.updateCustomServerPort(nextPort)
                                            Toast.makeText(context, "已切换首选端口至 $nextPort", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    LocalSendSwitchRow(
                                        label = "HTTPS / TLS 双向加密",
                                        checked = encryptionEnabled,
                                        onCheckedChange = { engine.setEncryptionEnabled(it) }
                                    )
                                    LocalSendActionRow(
                                        label = "文件夹传输方式",
                                        buttonText = if (folderMode == FolderSendMode.AUTO_ZIP_ARCHIVE) "自动打包 ZIP" else "保留子目录结构",
                                        onClick = {
                                            val next = if (folderMode == FolderSendMode.RECURSIVE_RELATIVE_PATHS) {
                                                FolderSendMode.AUTO_ZIP_ARCHIVE
                                            } else {
                                                FolderSendMode.RECURSIVE_RELATIVE_PATHS
                                            }
                                            engine.setFolderSendMode(next)
                                        }
                                    )
                                    Text("绑定网卡接口", color = LsTextSecondary, fontSize = 13.sp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        interfaces.forEach { iface ->
                                            val sel = iface.interfaceName == selectedInterface
                                            FilterChip(
                                                selected = sel,
                                                onClick = { engine.selectNetworkInterface(iface.interfaceName) },
                                                label = {
                                                    Text(
                                                        text = iface.displayLabel,
                                                        fontSize = 12.sp,
                                                        color = LsTextPrimary
                                                    )
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = LsTileSlate,
                                                    containerColor = LsPillDark
                                                )
                                            )
                                        }
                                    }
                                    LocalSendActionRow(
                                        label = "安全证书 (#${currentFingerprint.take(6)})",
                                        buttonText = "重新生成证书",
                                        onClick = {
                                            engine.regenerateTlsCertificate()
                                            Toast.makeText(context, "已重新生成 RSA-2048 证书", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // 弹窗 1：点击设备但尚未选文件时的快捷操作菜单
    // =========================================================================
    targetPeerForQuickAction?.let { peer ->
        AlertDialog(
            onDismissRequest = { targetPeerForQuickAction = null },
            containerColor = LsCardSurface,
            title = {
                Text(
                    text = "发送给 ${peer.alias}",
                    color = LsTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (peer.protocol == "bt") "通道：蓝牙跨网络直传 (${peer.ipAddress})" else "通道：局域网高速直连 (${peer.ipAddress}:${peer.port})",
                        color = LsAccentBlue,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = {
                            targetPeerForQuickAction = null
                            activePickerMode = LocalSendPickerMode.FILES
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择文件或媒体后发送", color = LsTextPrimary)
                    }
                    Button(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (clipText.isNotEmpty()) {
                                engine.sendClipboardTextToPeer(peer, clipText, uiContext = context)
                                targetPeerForQuickAction = null
                            } else {
                                targetPeerForQuickAction = null
                                textDialogTitle = "发送文本给 ${peer.alias}"
                                clipboardTextDraft = ""
                                showTextSendDialog = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("直接发送剪贴板 / 文本", color = LsTextPrimary)
                    }
                    Button(
                        onClick = {
                            targetPeerForQuickAction = null
                            activePickerMode = LocalSendPickerMode.APPS
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择已安装应用 (APK) 发送", color = LsTextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { targetPeerForQuickAction = null }) {
                    Text("关闭", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 2：设备名称修改与随机趣味名称生成（如“华丽的莴苣”）
    // =========================================================================
    if (showEditAliasDialog) {
        var aliasDraft by remember(deviceAlias) { mutableStateOf(deviceAlias) }
        AlertDialog(
            onDismissRequest = { showEditAliasDialog = false },
            containerColor = LsCardSurface,
            title = { Text("修改设备名称", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = aliasDraft,
                        onValueChange = { aliasDraft = it },
                        label = { Text("在附近设备中显示的名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { aliasDraft = LocalSendProtocolEngine.resolveSystemDeviceName(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = LsTextPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("恢复手机本机名称 (${Build.MODEL})", color = LsTextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        engine.updateDeviceAlias(aliasDraft)
                        showEditAliasDialog = false
                    }
                ) {
                    Text("保存", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditAliasDialog = false }) {
                    Text("取消", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 3：修改接收保存目录与 PIN 码
    // =========================================================================
    if (showEditSaveDirDialog) {
        var dirDraft by remember(receiveSaveDir) { mutableStateOf(receiveSaveDir.absolutePath) }
        AlertDialog(
            onDismissRequest = { showEditSaveDirDialog = false },
            containerColor = LsCardSurface,
            title = { Text("接收保存目录", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dirDraft,
                        onValueChange = { dirDraft = it },
                        label = { Text("保存文件夹路径") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {
                                dirDraft = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LocalSend").absolutePath
                            },
                            label = { Text("Download/LocalSend", color = LsTextPrimary, fontSize = 11.sp) }
                        )
                        AssistChip(
                            onClick = {
                                dirDraft = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "GMYExplore").absolutePath
                            },
                            label = { Text("Download/GMYExplore", color = LsTextPrimary, fontSize = 11.sp) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        engine.updateReceiveSettings(dirDraft, receivePinCode, requireApproval)
                        showEditSaveDirDialog = false
                    }
                ) {
                    Text("保存", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditSaveDirDialog = false }) {
                    Text("取消", color = LsTextSecondary)
                }
            }
        )
    }

    if (showEditPinDialog) {
        var pinDraft by remember(receivePinCode) { mutableStateOf(receivePinCode.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditPinDialog = false },
            containerColor = LsCardSurface,
            title = { Text("设置接收 PIN 码", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pinDraft,
                    onValueChange = { pinDraft = it },
                    placeholder = { Text("留空则无需 PIN 码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        engine.updateReceiveSettings(receiveSaveDir.absolutePath, pinDraft.ifBlank { null }, requireApproval)
                        showEditPinDialog = false
                    }
                ) {
                    Text("确定", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditPinDialog = false }) {
                    Text("取消", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 4：靶心按钮 —— 手动 IP 连接 / 通过链接接收与分享 / 蓝牙跨网扫描
    // =========================================================================
    if (showManualConnectDialog) {
        AlertDialog(
            onDismissRequest = { showManualConnectDialog = false },
            containerColor = LsCardSurface,
            title = { Text("手动发送与跨网连接", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            showManualConnectDialog = false
                            engine.startOrReuseWebPortalServer(queuedFiles.toList())
                            showWebPortalScreen = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, tint = LsAccentBlue)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("通过链接接收 / 分享 (免安装网页门户)", color = LsTextPrimary)
                    }
                    Button(
                        onClick = {
                            showManualConnectDialog = false
                            triggerBluetoothScanWithPermissions()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.BluetoothSearching, contentDescription = null, tint = LsAccentBlue)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("扫描附近蓝牙设备 (非同一局域网可传)", color = LsTextPrimary)
                    }
                    HorizontalDivider(color = LsPillDark)
                    Text("或者手动输入局域网 IP 地址 / 尾号：", color = LsTextSecondary, fontSize = 12.sp)
                    OutlinedTextField(
                        value = manualIpInput,
                        onValueChange = { manualIpInput = it },
                        placeholder = { Text("例如 192.168.1.105 或 #105") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = manualPortInput,
                        onValueChange = { manualPortInput = it },
                        label = { Text("端口 (默认 53317)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val raw = manualIpInput.trim().removePrefix("#")
                        val port = manualPortInput.trim().toIntOrNull() ?: LocalSendProtocol.DEFAULT_PORT
                        if (raw.isNotEmpty()) {
                            val fullIp = if (raw.all { it.isDigit() }) {
                                val prefix = engine.getPrimaryLanIpv4().substringBeforeLast('.', "192.168.1")
                                "$prefix.$raw"
                            } else {
                                raw
                            }
                            engine.probeAddress(fullIp, port)
                            Toast.makeText(context, "正在探测 $fullIp:$port ...", Toast.LENGTH_SHORT).show()
                        }
                        showManualConnectDialog = false
                    }
                ) {
                    Text("探测连接", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualConnectDialog = false }) {
                    Text("关闭", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 5：发送模式设置弹窗（对应“附近的设备”右侧齿轮按钮）
    // =========================================================================
    if (showSendModeSheet) {
        AlertDialog(
            onDismissRequest = { showSendModeSheet = false },
            containerColor = LsCardSurface,
            title = { Text("发送模式与选项", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        color = LsTileSlate,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSendModeSheet = false
                                engine.startOrReuseWebPortalServer(queuedFiles.toList())
                                showWebPortalScreen = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = LsAccentBlue)
                            Column {
                                Text("通过链接分享 / 接收", color = LsTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("生成局域网网页链接与二维码，零端口冲突", color = LsTextSecondary, fontSize = 11.sp)
                            }
                        }
                    }

                    Surface(
                        color = LsTileSlate,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSendModeSheet = false
                                triggerBluetoothScanWithPermissions()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.Bluetooth, contentDescription = null, tint = LsAccentBlue)
                            Column {
                                Text("蓝牙跨网络搜索与直传", color = LsTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("无需处于同一 Wi-Fi，直连附近手机或电脑蓝牙", color = LsTextSecondary, fontSize = 11.sp)
                            }
                        }
                    }

                    Surface(
                        color = LsTileSlate,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = if (folderMode == FolderSendMode.RECURSIVE_RELATIVE_PATHS) {
                                    FolderSendMode.AUTO_ZIP_ARCHIVE
                                } else {
                                    FolderSendMode.RECURSIVE_RELATIVE_PATHS
                                }
                                engine.setFolderSendMode(next)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, tint = LsAccentBlue)
                            Column {
                                Text("文件夹模式：${folderMode.title}", color = LsTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("点击可切换递归直传或自动打包为单个 ZIP", color = LsTextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSendModeSheet = false }) {
                    Text("完成", color = LsAccentBlue)
                }
            }
        )
    }

    // （旧版文件夹与已安装应用弹窗已升级为全屏原生感 LocalSendFolderTreePickerScreen 与 LocalSendAppApkPickerScreen）

    // =========================================================================
    // 弹窗 8：收藏夹设备管理弹窗
    // =========================================================================
    if (showFavoritesDialog) {
        var newFavAlias by remember { mutableStateOf("") }
        var newFavIp by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFavoritesDialog = false },
            containerColor = LsCardSurface,
            title = { Text("收藏夹设备 (${favorites.size})", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (favorites.isEmpty()) {
                        Text("暂无收藏设备，可在附近设备右侧点击爱心收藏，或在下方直接添加固定 IP：", color = LsTextSecondary, fontSize = 12.sp)
                    } else {
                        favorites.forEach { fav ->
                            Surface(
                                color = LsPillDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        engine.probeAddress(fav.ipAddress, fav.port)
                                        showFavoritesDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(fav.alias, color = LsTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${fav.ipAddress}:${fav.port}", color = LsTextSecondary, fontSize = 11.sp)
                                    }
                                    IconButton(onClick = { engine.removeFavoriteDevice(fav) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "移除", tint = LsDangerRed, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = LsPillDark)
                    OutlinedTextField(
                        value = newFavAlias,
                        onValueChange = { newFavAlias = it },
                        placeholder = { Text("设备备注名称（如：书房电脑）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newFavIp,
                        onValueChange = { newFavIp = it },
                        placeholder = { Text("设备 IP（如：192.168.1.100）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                if (newFavIp.isNotBlank()) {
                    TextButton(
                        onClick = {
                            engine.addFavoriteByIp(newFavAlias, newFavIp)
                            newFavAlias = ""
                            newFavIp = ""
                        }
                    ) {
                        Text("添加收藏", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = { showFavoritesDialog = false }) {
                    Text("关闭", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 9：发送文本消息弹窗（支持加入发送队列或直发设备）
    // =========================================================================
    if (showTextSendDialog) {
        AlertDialog(
            onDismissRequest = { showTextSendDialog = false },
            containerColor = LsCardSurface,
            title = { Text(textDialogTitle, color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = clipboardTextDraft,
                        onValueChange = { clipboardTextDraft = it },
                        placeholder = { Text("请输入要传输的文本内容...") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (peers.isNotEmpty()) {
                        Text("点击设备直接秒传：", color = LsTextSecondary, fontSize = 12.sp)
                        peers.take(4).forEach { peer ->
                            Surface(
                                color = LsTileSlate,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (clipboardTextDraft.isNotBlank()) {
                                            engine.sendClipboardTextToPeer(peer, clipboardTextDraft, uiContext = context)
                                            showTextSendDialog = false
                                        }
                                    }
                            ) {
                                Text(
                                    text = "直发给 ${peer.alias} (${if (peer.protocol == "bt") "蓝牙跨网" else peer.ipAddress})",
                                    color = LsTextPrimary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val txt = clipboardTextDraft.trim()
                        if (txt.isNotEmpty()) {
                            val f = createTempTextPayloadFile(context, "文本_${System.currentTimeMillis() % 10000}.txt", txt)
                            queuedFiles.add(f)
                            engine.updateWebPortalFiles(queuedFiles.toList())
                            Toast.makeText(context, "已加入发送列表", Toast.LENGTH_SHORT).show()
                        }
                        showTextSendDialog = false
                    }
                ) {
                    Text("加入发送队列", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextSendDialog = false }) {
                    Text("取消", color = LsTextSecondary)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 10：收发历史记录弹窗
    // =========================================================================
    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            containerColor = LsCardSurface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("传输历史 (${historyRecords.size})", color = LsTextPrimary, fontWeight = FontWeight.Bold)
                    if (historyRecords.isNotEmpty()) {
                        TextButton(onClick = { engine.clearTransferHistory() }) {
                            Text("清空", color = LsDangerRed, fontSize = 12.sp)
                        }
                    }
                }
            },
            text = {
                if (historyRecords.isEmpty()) {
                    Text("暂无收发历史记录", color = LsTextSecondary, fontSize = 13.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(historyRecords) { rec ->
                            Surface(
                                color = LsPillDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val f = File(rec.filePath)
                                        if (f.exists()) {
                                            showHistoryDialog = false
                                            onOpenReceivedFile(
                                                FileItem(
                                                    path = f.absolutePath,
                                                    name = f.name,
                                                    isDirectory = f.isDirectory,
                                                    sizeBytes = f.length(),
                                                    lastModified = f.lastModified(),
                                                    category = StorageCategory.classify(f),
                                                    childCount = 0
                                                )
                                            )
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rec.fileName, color = LsTextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${if (rec.isIncoming) "接收自" else "发送至"} ${rec.peerAlias} · ${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(rec.timestamp))}",
                                            color = LsTextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(formatReadableBytes(rec.sizeBytes), color = LsAccentBlue, fontSize = 11.sp)
                                        IconButton(
                                            onClick = {
                                                val f = File(rec.filePath)
                                                if (f.exists()) {
                                                    showHistoryDialog = false
                                                    onLocateInFolder(f.parentFile ?: f)
                                                }
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.FolderOpen, contentDescription = "所在目录", tint = LsTextSecondary, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) {
                    Text("关闭", color = LsAccentBlue)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 11：故障排除与跨网传输助手
    // =========================================================================
    if (showTroubleshootDialog) {
        AlertDialog(
            onDismissRequest = { showTroubleshootDialog = false },
            containerColor = LsCardSurface,
            title = { Text("故障排除与跨网传输", color = LsTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "1. GMY 快速传递（临时热点，最稳）：没有路由器或同一 Wi-Fi 扫不到时，直接点主界面的「GMY 快速传递」，本软件会创建一个临时热点。另一台手机扫码连上热点后，即可极速互传。\n" +
                            "2. 同一 Wi-Fi 互传：已升级全 /24 网段 + 组播 + 子网广播穿透（当前在线端口：$activeServerPort），同一路由器或热点下的手机都会扫描到。\n" +
                            "3. 手机传电脑 / 无需装软件：点「电脑 / 浏览器互传」生成真实二维码与网址，电脑浏览器打开即可直接收发。\n" +
                            "4. 蓝牙直传：已屏蔽耳机、手表等外设，仅显示手机与电脑；蓝牙关闭时会自动清空所有蓝牙项。",
                        color = LsTextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                showTroubleshootDialog = false
                                engine.restartServer()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("一键自愈重启服务", color = LsTextPrimary, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                showTroubleshootDialog = false
                                triggerGmyHotspotWithPermissions()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LsTileSlate),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("开 GMY 临时热点", color = LsAccentBlue, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTroubleshootDialog = false }) {
                    Text("知道了", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 11.5：GMY 快速传递临时热点面板（真实 Wi-Fi 扫码连接 + 网页直传双二维码）
    // =========================================================================
    if (showHotspotDialog) {
        AlertDialog(
            onDismissRequest = { showHotspotDialog = false },
            containerColor = LsCardSurface,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WifiTethering,
                        contentDescription = null,
                        tint = if (hotspotState.isActive) LsSuccessGreen else LsAccentBlue
                    )
                    Text("GMY 快速传递（临时热点）", color = LsTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when {
                        hotspotState.isStarting -> {
                            CircularProgressIndicator(color = LsAccentBlue, modifier = Modifier.size(32.dp))
                            Text(
                                text = "正在由系统创建本软件专属临时热点（不影响你原有的手机热点设置）...",
                                color = LsTextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                        hotspotState.errorMessage != null -> {
                            Surface(
                                color = LsDangerRed.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = hotspotState.errorMessage!!,
                                    color = LsDangerRed,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            Button(
                                onClick = { engine.startGmyQuickHotspot(queuedFiles.toList()) },
                                colors = ButtonDefaults.buttonColors(containerColor = LsAccentBlue),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("重试创建临时热点", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        hotspotState.isActive -> {
                            Surface(
                                color = LsPillDark,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("热点名称：${hotspotState.ssid}", color = LsTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "热点密码：${hotspotState.passphrase.ifBlank { "无密码" }}",
                                            color = LsAccentBlue,
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (hotspotState.passphrase.isNotBlank()) {
                                            Text(
                                                text = "复制密码",
                                                color = LsAccentBlue,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                        cm?.setPrimaryClip(ClipData.newPlainText("HotspotPassword", hotspotState.passphrase))
                                                        Toast.makeText(context, "热点密码已复制", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // ① 和 ② 完全分离：单次只展示 1 个大二维码，彻底杜绝扫 ① 时误扫成 ② 网页链接！
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LsPillDark)
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf("① 扫码连热点(推荐)" to 0, "② 无App网页扫码" to 1).forEach { (tabLabel, idx) ->
                                    val selected = hotspotQrTab == idx
                                    Surface(
                                        color = if (selected) LsAccentBlue else Color.Transparent,
                                        shape = RoundedCornerShape(9.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .clickable { hotspotQrTab = idx }
                                    ) {
                                        Text(
                                            text = tabLabel,
                                            color = if (selected) Color.White else LsTextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (engine.isVpnActive()) {
                                Surface(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "检测到 VPN 正在运行，若对方无法连接或扫不到，请先暂时关闭 VPN",
                                        color = Color(0xFFFBBF24),
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }

                            if (hotspotQrTab == 0) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.size(198.dp)
                                    ) {
                                        UrlMatrixQrCanvas(
                                            content = hotspotState.wifiQrPayload,
                                            modifier = Modifier.fillMaxSize().padding(10.dp)
                                        )
                                    }
                                    Text(
                                        text = "接收端打开本软件「扫一扫」扫此码加入专属热点，高速直传不走流量",
                                        color = LsSuccessGreen,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 16.sp
                                    )
                                }
                            } else {
                                val hasValidIp = hotspotState.hotspotIp.contains('.')
                                val portalUrlStr = hotspotState.portalUrl.ifBlank { "http://${hotspotState.hotspotIp}:${hotspotState.portalPort}" }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.size(198.dp)
                                    ) {
                                        if (hasValidIp) {
                                            UrlMatrixQrCanvas(
                                                content = portalUrlStr,
                                                modifier = Modifier.fillMaxSize().padding(10.dp)
                                            )
                                        } else {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(color = LsAccentBlue, modifier = Modifier.size(32.dp))
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (hasValidIp) {
                                            "仅用于对方未安装本软件时：需先连上上方热点，再用系统浏览器扫此码打开 $portalUrlStr"
                                        } else {
                                            "正在分配热点局域网 IP，请稍候..."
                                        },
                                        color = LsTextSecondary,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    engine.rescanHotspotPeersNow()
                                    Toast.makeText(context, "正在重新搜索热点中的设备...", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, tint = LsAccentBlue, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("重新搜索设备", color = LsAccentBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHotspotDialog = false }) {
                    Text(if (hotspotState.isActive) "后台保持开启" else "关闭", color = LsAccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (hotspotState.isActive || hotspotState.isStarting) {
                    TextButton(
                        onClick = {
                            engine.stopGmyQuickHotspot()
                            showHotspotDialog = false
                        }
                    ) {
                        Text("关闭临时热点", color = LsDangerRed)
                    }
                }
            }
        )
    }

    // =========================================================================
    // 弹窗 12：收到外部设备发来的文件确认弹窗（支持勾选文件与修改保存目录）
    // =========================================================================
    pendingApproval?.let { req ->
        LocalSendIncomingApprovalDialog(
            req = req,
            receiveSaveDir = receiveSaveDir,
            onRespond = { accepted, selectedIds, savePath ->
                engine.respondToIncomingApproval(accepted, selectedIds, savePath)
            }
        )
    }
}

@Composable
internal fun LocalSendIncomingApprovalDialog(
    req: IncomingPrepareApprovalRequest,
    receiveSaveDir: File,
    onRespond: (accepted: Boolean, selectedFileIds: Set<String>, saveDirPath: String) -> Unit
) {
    val selectedIds = remember(req.requestId) {
        mutableStateListOf<String>().apply { addAll(req.files.keys) }
    }
    AlertDialog(
        onDismissRequest = { onRespond(false, emptySet(), receiveSaveDir.absolutePath) },
        containerColor = LsCardSurface,
        title = {
            Text(
                text = "收到来自 ${req.senderInfo.alias} 的文件",
                color = LsTextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "共 ${req.files.size} 个项目，将保存至 ${receiveSaveDir.absolutePath}",
                    color = LsTextSecondary,
                    fontSize = 12.sp
                )
                LazyColumn(
                    modifier = Modifier.heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(req.files.values.toList(), key = { it.id }) { dto ->
                        val checked = dto.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(LsPillDark)
                                .clickable {
                                    if (checked) selectedIds.remove(dto.id) else selectedIds.add(dto.id)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(dto.fileName, color = LsTextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatReadableBytes(dto.size), color = LsTextSecondary, fontSize = 11.sp)
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedIds.add(dto.id) else selectedIds.remove(dto.id)
                                },
                                colors = CheckboxDefaults.colors(checkedColor = LsAccentBlue)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onRespond(true, selectedIds.toSet(), receiveSaveDir.absolutePath) }
            ) {
                Text("接收 (${selectedIds.size})", color = LsAccentBlue, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onRespond(false, emptySet(), receiveSaveDir.absolutePath) }
            ) {
                Text("拒绝", color = LsDangerRed)
            }
        }
    )
}

/**
 * 电脑 / 浏览器互传全屏页（步骤清晰的双向交互：电脑看网址/扫码，手机端直接添加发给电脑的文件，并实时显示从电脑传来的文件）
 */
@Composable
private fun WebLinkReceiveAndShareScreen(
    engine: LocalSendProtocolEngine,
    queuedFiles: List<File>,
    recentWebUploads: List<TransferHistoryRecord>,
    webPortalUrl: String?,
    webPortalPort: Int,
    webPortalRunning: Boolean,
    onPickFiles: (LocalSendPickerMode) -> Unit,
    onRemoveQueuedFile: (File) -> Unit,
    onClearQueuedFiles: () -> Unit,
    onOpenReceivedFile: (FileItem) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val autoAccept by engine.webPortalAutoAccept.collectAsState()
    val pinCode by engine.webPortalPin.collectAsState()
    var pinEnabled by remember(pinCode) { mutableStateOf(!pinCode.isNullOrBlank()) }
    var pinValue by remember(pinCode) { mutableStateOf(pinCode ?: "1234") }

    val portalAddresses = remember(webPortalUrl, webPortalPort, webPortalRunning) {
        engine.getAllActivePortalAddresses(webPortalPort)
    }
    var selectedPortalUrl by remember(portalAddresses) {
        mutableStateOf(webPortalUrl ?: portalAddresses.firstOrNull()?.second ?: "http://${engine.getPrimaryLanIpv4(preferHotspot = false)}:$webPortalPort")
    }
    val activeUrl = selectedPortalUrl

    Scaffold(
        containerColor = LsBgDark,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = LsTextPrimary)
                }
                Text(
                    text = "电脑 / 浏览器互传",
                    color = LsTextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
                if (webPortalRunning) {
                    TextButton(
                        onClick = {
                            engine.stopWebPortalServer()
                            onBack()
                        }
                    ) {
                        Text("停止服务", color = LsDangerRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 32.dp)
        ) {
            // 卡片 1：电脑浏览器打开地址
            item {
                Surface(
                    color = LsCardSurface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = LsSuccessGreen,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (webPortalRunning) "第一步：在电脑浏览器打开下方网址" else "正在开启网页服务...",
                                color = LsSuccessGreen,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "无论电脑连的是本手机开启的临时热点，还是和手机连同一个 Wi-Fi，在电脑浏览器打开下方对应网址即可互传，无需安装软件。",
                            color = LsTextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp
                        )

                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(152.dp)
                        ) {
                            UrlMatrixQrCanvas(
                                content = activeUrl,
                                modifier = Modifier.fillMaxSize().padding(12.dp)
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            portalAddresses.forEach { (addrLabel, addrUrl) ->
                                val isCurrent = addrUrl == activeUrl
                                Surface(
                                    color = if (isCurrent) LsAccentBlue.copy(alpha = 0.16f) else LsPillDark,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPortalUrl = addrUrl
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("LocalSendUrl", addrUrl))
                                            Toast.makeText(context, "链接已复制: $addrUrl", Toast.LENGTH_SHORT).show()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(addrLabel, color = LsTextSecondary, fontSize = 10.sp)
                                            Text(
                                                text = addrUrl,
                                                color = LsAccentBlue,
                                                fontSize = 14.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Icon(Icons.Default.ContentCopy, contentDescription = "复制链接", tint = LsTextPrimary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 卡片 2：📤 手机发给电脑（清晰选文件 + 管理当前网页共享列表）
            item {
                Surface(
                    color = LsCardSurface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "第二步：📤 手机发给电脑 (${queuedFiles.size})",
                                color = LsTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (queuedFiles.isNotEmpty()) {
                                TextButton(onClick = onClearQueuedFiles) {
                                    Text("清空", color = LsDangerRed, fontSize = 12.sp)
                                }
                            }
                        }

                        Text(
                            text = "点下方任意分类选好要发给电脑的文件后，在电脑浏览器点「刷新清单」或直接点「下载」即可保存。",
                            color = LsTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("+ 文件", Icons.Default.Description, LocalSendPickerMode.FILES),
                                Triple("+ 媒体", Icons.Default.Image, LocalSendPickerMode.MEDIA),
                                Triple("+ 压缩包", Icons.Default.FolderZip, LocalSendPickerMode.ARCHIVES),
                                Triple("+ 文件夹", Icons.Default.Folder, LocalSendPickerMode.FOLDERS)
                            ).forEach { (label, icon, mode) ->
                                Surface(
                                    color = LsTileSlate,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onPickFiles(mode) }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(icon, contentDescription = label, tint = LsAccentBlue, modifier = Modifier.size(18.dp))
                                        Text(label, color = LsTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                    }
                                }
                            }
                        }

                        if (queuedFiles.isEmpty()) {
                            Surface(
                                color = LsPillDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "暂未添加共享文件 —— 点上方「+ 文件 / + 媒体 / + 压缩包 / + 文件夹」即可添加",
                                    color = LsTextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                queuedFiles.forEach { file ->
                                    Surface(
                                        color = LsPillDark,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = LsAccentBlue,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(file.name, color = LsTextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = if (file.isDirectory) "文件夹（电脑下载时自动打包为 .zip）" else formatReadableBytes(file.length()),
                                                        color = LsTextSecondary,
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { onRemoveQueuedFile(file) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = "移除", tint = LsTextSecondary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 卡片 3：📥 电脑发给手机（实时展示接收成果）
            item {
                Surface(
                    color = LsCardSurface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "📥 电脑发给手机 (${recentWebUploads.size})",
                            color = LsTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "在电脑网页中拖放或选择文件点「立即发送到手机」，传完会自动保存在 Download/LocalSend 并在下方出现。",
                            color = LsTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        if (recentWebUploads.isNotEmpty()) {
                            recentWebUploads.forEach { rec ->
                                Surface(
                                    color = LsPillDark,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val f = File(rec.filePath)
                                            if (f.exists()) {
                                                onOpenReceivedFile(
                                                    FileItem(
                                                        path = f.absolutePath,
                                                        name = f.name,
                                                        isDirectory = f.isDirectory,
                                                        sizeBytes = f.length(),
                                                        lastModified = f.lastModified(),
                                                        category = StorageCategory.classify(f),
                                                        childCount = 0
                                                    )
                                                )
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(rec.fileName, color = LsSuccessGreen, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(formatReadableBytes(rec.sizeBytes), color = LsTextSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 卡片 4：访问安全设置
            item {
                Surface(
                    color = LsCardSurface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LocalSendSwitchRow(
                            label = "自动接受网页端请求",
                            checked = autoAccept,
                            onCheckedChange = {
                                engine.startOrReuseWebPortalServer(
                                    filesToShare = queuedFiles,
                                    pinCode = if (pinEnabled) pinValue else null,
                                    autoAccept = it
                                )
                            }
                        )
                        LocalSendSwitchRow(
                            label = "需要 PIN 码验证 (${if (pinEnabled) pinValue else "关闭"})",
                            checked = pinEnabled,
                            onCheckedChange = { enabled ->
                                pinEnabled = enabled
                                engine.startOrReuseWebPortalServer(
                                    filesToShare = queuedFiles,
                                    pinCode = if (enabled) pinValue else null,
                                    autoAccept = autoAccept
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UrlMatrixQrCanvas(
    content: String,
    modifier: Modifier = Modifier
) {
    val qrBitmap = remember(content) {
        runCatching {
            val safeText = content.ifBlank { "http://127.0.0.1" }
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val bitMatrix = QRCodeWriter().encode(safeText, BarcodeFormat.QR_CODE, 256, 256, hints)
            val w = bitMatrix.width
            val h = bitMatrix.height
            val pixels = IntArray(w * h) { idx ->
                val x = idx % w
                val y = idx / w
                if (bitMatrix[x, y]) 0xFF181A20.toInt() else 0xFFFFFFFF.toInt()
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
    }
    if (qrBitmap != null) {
        Image(
            bitmap = qrBitmap,
            contentDescription = "二维码",
            modifier = modifier
        )
    }
}

@Composable
private fun LocalSendSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = LsTextPrimary,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f)
        )
        Surface(
            color = LsTileSlate,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .width(156.dp)
                .height(44.dp)
                .clickable { onCheckedChange(!checked) }
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = if (LocalGmyPalette.current.isDark) Color.Black else Color.White,
                        checkedTrackColor = GmyColors.AmberGold,
                        uncheckedThumbColor = GmyColors.TextSecondary,
                        uncheckedTrackColor = GmyColors.SurfaceCard
                    )
                )
            }
        }
    }
}

@Composable
private fun LocalSendActionRow(
    label: String,
    buttonText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = LsTextPrimary,
            fontSize = 15.sp,
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        )
        Surface(
            color = LsTileSlate,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .width(156.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = buttonText,
                    color = LsTextPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SelectTileCard(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = LsTileSlate,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(80.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = LsTextPrimary, modifier = Modifier.size(23.dp))
            Spacer(modifier = Modifier.height(7.dp))
            Text(label, color = LsTextPrimary, fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
private fun LocalSendNavTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) LsNavIndicator else Color.Transparent)
                .padding(horizontal = 20.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = LsTextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            text = label,
            color = LsTextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

private fun createTempTextPayloadFile(context: Context, fileName: String, content: String): File {
    val dir = File(context.cacheDir, "localsend_pick").apply { mkdirs() }
    val out = File(dir, fileName)
    out.writeText(content, Charsets.UTF_8)
    return out
}

private fun resolveUriToCacheFile(context: Context, uri: Uri): File? {
    val rawName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()
    val inferredExt = context.contentResolver.getType(uri)
        ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
    val baseName = if (!rawName.isNullOrBlank()) rawName else "shared_${UUID.randomUUID().toString().take(8)}"
    val safeName = if (baseName.contains('.') || inferredExt.isNullOrBlank()) baseName else "$baseName.$inferredExt"
    val uniqueDir = File(File(context.cacheDir, "localsend_pick"), UUID.randomUUID().toString().take(8)).apply { mkdirs() }
    val out = File(uniqueDir, safeName)
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            java.io.BufferedOutputStream(out.outputStream(), 256 * 1024).use { output ->
                input.copyTo(output, 256 * 1024)
            }
        }
        if (out.exists()) out else null
    }.getOrNull()
}

private fun copyDocumentTreeToCacheFolder(context: Context, treeUri: Uri): File? {
    return runCatching {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val folderName = rootDoc.name?.takeIf { it.isNotBlank() } ?: "文件夹_${System.currentTimeMillis() % 10000}"
        val targetBase = File(File(context.cacheDir, "localsend_folders").apply { mkdirs() }, folderName).apply {
            deleteRecursively()
            mkdirs()
        }
        fun copyRec(docDir: DocumentFile, destDir: File) {
            destDir.mkdirs()
            for (child in docDir.listFiles()) {
                val cName = child.name ?: continue
                if (child.isDirectory) {
                    copyRec(child, File(destDir, cName))
                } else if (child.isFile) {
                    val outFile = File(destDir, cName)
                    context.contentResolver.openInputStream(child.uri)?.use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
        copyRec(rootDoc, targetBase)
        targetBase
    }.getOrNull()
}

private fun drawableToAppBitmap(drawable: Drawable?): ImageBitmap? {
    if (drawable == null) return null
    return runCatching {
        val w = drawable.intrinsicWidth.takeIf { it in 1..256 } ?: 96
        val h = drawable.intrinsicHeight.takeIf { it in 1..256 } ?: 96
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bmp.asImageBitmap()
    }.getOrNull()
}

@SuppressLint("QueryPermissionsNeeded")
internal fun loadInstalledAppsList(context: Context, includeSystem: Boolean): List<InstalledAppEntry> {
    val pm = context.packageManager
    val apps = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
    val result = mutableListOf<InstalledAppEntry>()
    for (appInfo in apps) {
        val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        if (!includeSystem && isSys) continue
        val sourcePath = appInfo.sourceDir ?: continue
        val apkFile = File(sourcePath)
        if (!apkFile.exists()) continue
        val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(appInfo.packageName)
        val ver = runCatching { pm.getPackageInfo(appInfo.packageName, 0).versionName ?: "1.0" }.getOrDefault("1.0")
        val iconBmp = runCatching { drawableToAppBitmap(pm.getApplicationIcon(appInfo)) }.getOrNull()
        result.add(
            InstalledAppEntry(
                appName = label,
                packageName = appInfo.packageName,
                versionName = ver,
                apkFile = apkFile,
                sizeBytes = apkFile.length(),
                isSystemApp = isSys,
                iconBitmap = iconBmp
            )
        )
    }
    return result.sortedBy { it.appName.lowercase(Locale.getDefault()) }
}

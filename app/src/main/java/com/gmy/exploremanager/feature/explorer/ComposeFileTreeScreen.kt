package com.gmy.exploremanager.feature.explorer

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon as AndroidIcon
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.gmy.exploremanager.ui.FileTagEntry
import com.gmy.exploremanager.ui.FileTagManager
import com.gmy.exploremanager.ui.FileTagPickerDialog
import com.gmy.exploremanager.ui.ShareChoiceBottomSheet
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.vault.EncryptSaveMode
import com.gmy.exploremanager.feature.vault.SafeVaultCryptoEngine
import com.gmy.exploremanager.feature.vault.SafeVaultSettingsStore
import com.gmy.exploremanager.feature.vault.VaultCipherAlgorithm
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.SearchEmptyStateAnimation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import rikka.shizuku.Shizuku

/**
 * 阶段二（步骤 09）+ 阶段六（步骤 23 ~ 25 / Prompt 23 ~ 25）全功能合入版：
 * 纯 Compose 全盘文件树 + MaterialFiles NIO.2 权限/软链接显示 + Shizuku/Root 无缝穿透 `/Android/data` + 压缩包免解压虚拟目录直读
 *
 * 新增核心能力：
 * 1. 步骤 23：通过 Java NIO.2 `Files` 读取每个文件/目录的 Unix `rwxr-xr-x (755)` 权限位与符号链接目标 (`-> target`)，支持 `chmod` 修改权限弹窗；
 * 2. 步骤 24：当进入 `/storage/emulated/0/Android/data`、`/Android/obb` 或 `/data/data` 等受限目录时，自动通过 KernelSU Root 或 Shizuku IPC 提权列出所有子文件；
 * 3. 步骤 25：点击 `.zip`、`.7z`、`.tar`、`.jar` 压缩包时，无需解压即可像进普通文件夹一样将压缩包推入面包屑导航栏，支持直接点击包内单个文件流式预览或勾选部分文件解压到当前目录！
 */
enum class ClipboardOperation {
    COPY, MOVE
}

enum class TreeSortMode(val label: String) {
    NAME("名称"),
    SIZE("大小"),
    TIME("修改时间")
}

data class TreeBookmarkEntry(
    val name: String,
    val path: String
)

object TreeBookmarkStore {
    private const val PREFS = "gmy_tree_bookmarks_v1"
    private const val KEY_LIST = "bookmarks"

    fun load(context: Context): List<TreeBookmarkEntry> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_LIST, null)
        if (raw == null) {
            val root = Environment.getExternalStorageDirectory()
            val seeds = listOfNotNull(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.let { "下载 (Download)" to it },
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)?.let { "图片 (Pictures)" to it },
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)?.let { "文档 (Documents)" to it },
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)?.let { "相册 (DCIM)" to it },
                File(root, "Android/data").takeIf { it.exists() }?.let { "Android/data" to it }
            ).filter { it.second.exists() }.map { TreeBookmarkEntry(it.first, it.second.absolutePath) }
            save(context, seeds)
            return seeds
        }
        return raw.split("\n").mapNotNull { line ->
            val idx = line.indexOf("||")
            if (idx <= 0) null
            else TreeBookmarkEntry(line.substring(0, idx), line.substring(idx + 2))
        }
    }

    fun save(context: Context, list: List<TreeBookmarkEntry>) {
        val raw = list.distinctBy { it.path }.joinToString("\n") { "${it.name.replace("||", " ")}||${it.path}" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, raw).apply()
    }

    fun addOrUpdate(context: Context, name: String, path: String): List<TreeBookmarkEntry> {
        val cur = load(context).filterNot { it.path == path }.toMutableList()
        cur.add(0, TreeBookmarkEntry(name.ifBlank { File(path).name.ifBlank { "手机存储" } }, path))
        save(context, cur)
        return cur
    }

    fun remove(context: Context, path: String): List<TreeBookmarkEntry> {
        val cur = load(context).filterNot { it.path == path }
        save(context, cur)
        return cur
    }
}

private object GmyFolderSizeMemoryCache {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun get(path: String): Long? = map[path]
    fun put(path: String, size: Long) { map[path] = size }
}

object GmyGlobalFileClipboard {
    var paths by mutableStateOf<List<String>>(emptyList())
    var operation by mutableStateOf(ClipboardOperation.COPY)

    fun set(items: List<String>, op: ClipboardOperation) {
        paths = items.distinct()
        operation = op
    }

    fun clear() {
        paths = emptyList()
    }
}

/**
 * 内存级目录列表缓存（最多缓存 48 个最近访问目录）：
 * 点击「手机存储」或「返回上一级」时 0ms 瞬时展示缓存列表，随后后台 IO 静默核对刷新，彻底消除切换卡顿与空白闪烁！
 */
private object GmyDirListMemoryCache {
    private val cache = object : LinkedHashMap<String, List<FileItem>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>?): Boolean {
            return size > 64
        }
    }
    private val scrollPosMap = HashMap<String, Pair<Int, Int>>()

    @Synchronized
    fun get(key: String): List<FileItem>? = cache[key]

    @Synchronized
    fun put(key: String, items: List<FileItem>) {
        cache[key] = items
    }

    @Synchronized
    fun clearRestrictedEntries() {
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            val k = it.next().key
            if (k.contains("/Android/data", ignoreCase = true) || k.contains("/Android/obb", ignoreCase = true)) {
                it.remove()
            }
        }
    }

    @Synchronized
    fun getScroll(path: String): Pair<Int, Int> = scrollPosMap[path] ?: (0 to 0)

    @Synchronized
    fun putScroll(path: String, index: Int, offset: Int) {
        scrollPosMap[path] = index to offset
    }
}

/**
 * 手机存储根目录预热器：冷启动渲染完首屏后在 IO 后台预先加载 `/storage/emulated/0` 与一级目录应用角标，
 * 让用户点击「手机存储」时 0ms 直接命中内存缓存瞬开，无黑屏/无等待！
 */
suspend fun prewarmPrimaryStorageTree(context: Context, showHiddenFiles: Boolean) = withContext(Dispatchers.IO) {
    val root = Environment.getExternalStorageDirectory()
    val cacheKey = "${root.absolutePath}|$showHiddenFiles"
    if (GmyDirListMemoryCache.get(cacheKey) != null) return@withContext
    val standardList = root.listFiles()?.toList() ?: return@withContext
    val entries = standardList
        .filter { showHiddenFiles || !it.name.startsWith(".") }
        .map { f ->
            val cleanName = NioPrivilegeArchiveProvider.cleanDisplayPath(f.name)
            FileItem(
                path = f.absolutePath,
                name = cleanName,
                isDirectory = f.isDirectory,
                sizeBytes = if (f.isDirectory) 0L else f.length(),
                lastModified = f.lastModified(),
                category = StorageCategory.classify(f),
                childCount = 0
            )
        }
        .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
    GmyDirListMemoryCache.put(cacheKey, entries)
    entries.asSequence().filter { it.isDirectory }.take(18).forEach { dir ->
        AppFolderBadgeResolver.resolveAppBadgeBitmap(context, dir.name, dir.path)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComposeFileTreeScreen(
    initialRoot: File = Environment.getExternalStorageDirectory(),
    initialArchiveFile: File? = null,
    initialArchiveInternalDir: String = "",
    exitToCallerOnArchiveRootBack: Boolean = false,
    exitBoundaryDir: File? = null,
    onExitBoundaryToCaller: (() -> Unit)? = null,
    onConsumeInitialArchive: () -> Unit = {},
    onArchiveStateChanged: (File?, String) -> Unit = { _, _ -> },
    onExitArchiveToCaller: () -> Unit = {},
    onDirectoryChanged: (File) -> Unit = {},
    onBackToDashboard: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSendSelectedViaLocalSend: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    // 注意：绝不把 initialRoot 作为 remember 的 key，否则 onDirectoryChanged 回传触发父级重组时会把 currentDir 覆写弹回旧目录导致死循环！
    var currentDir by remember { mutableStateOf(initialRoot) }
    var isExitingToDashboard by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    val showHiddenFiles = GmyAppSettings.showHiddenFiles
    var refreshTick by remember { mutableIntStateOf(0) }
    var operationBanner by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    // 自动消退顶部黄条提示（彻底解决「已授予目录访问权限，正在刷新...」一直卡在顶部不消失的 Bug）
    LaunchedEffect(operationBanner) {
        if (operationBanner != null) {
            delay(1800)
            operationBanner = null
        }
    }

    // 步骤 24：当前目录是否处于 Root / Shizuku / SAF 提权穿透模式
    var isPrivilegedMode by remember { mutableStateOf(false) }
    var accessModeLabel by remember { mutableStateOf("") }
    var needsPrivilegeGrant by remember { mutableStateOf(false) }
    var hasAllFilesAccess by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        )
    }
    var dirEntries by remember(currentDir.absolutePath, showHiddenFiles) {
        mutableStateOf(
            GmyDirListMemoryCache.get("${currentDir.absolutePath}|$showHiddenFiles") ?: emptyList()
        )
    }
    var isLoadingDir by remember(currentDir.absolutePath, showHiddenFiles) {
        mutableStateOf(GmyDirListMemoryCache.get("${currentDir.absolutePath}|$showHiddenFiles") == null)
    }
    val folderSizeCache = remember { mutableStateMapOf<String, Long>() }
    val posixMetaCache = remember { mutableStateMapOf<String, NioPosixMetadata>() }

    // 步骤 25：压缩包免解压内部虚拟目录浏览状态 (`activeArchiveFile != null` 时处于包内直读模式)
    var activeArchiveFile by remember { mutableStateOf(initialArchiveFile) }
    var archiveInternalDir by remember { mutableStateOf(initialArchiveInternalDir) }
    var archiveVirtualEntries by remember { mutableStateOf<List<ArchiveVirtualEntry>>(emptyList()) }
    var selectedArchiveEntryPaths by remember { mutableStateOf(setOf<String>()) }

    // 跨页面、跨目录全局共享剪贴板状态（从图片/视频/文档等分类页复制后，进入手机存储任意目录均可一键粘贴）
    val clipboardPaths = GmyGlobalFileClipboard.paths
    val clipboardOp = GmyGlobalFileClipboard.operation

    // 弹窗控制状态
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showChmodDialog by remember { mutableStateOf(false) }
    var showZipDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showTreeEncryptDialog by remember { mutableStateOf(false) }
    var isTreeEncrypting by remember { mutableStateOf(false) }
    var treeEncryptProgressText by remember { mutableStateOf("") }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showArchiveGlobalSettings by remember { mutableStateOf(false) }
    var treeBookmarks by remember { mutableStateOf(TreeBookmarkStore.load(context)) }
    val sortPrefs = remember { context.getSharedPreferences("gmy_tree_sort_prefs", Context.MODE_PRIVATE) }
    var treeSortMode by remember {
        val savedName = sortPrefs.getString("sort_mode", TreeSortMode.NAME.name)
        val initialMode = TreeSortMode.entries.firstOrNull { it.name == savedName } ?: TreeSortMode.NAME
        mutableStateOf(initialMode)
    }
    var treeSortDescending by remember {
        mutableStateOf(sortPrefs.getBoolean("sort_desc", false))
    }
    var showTreeTagPickerDialog by remember { mutableStateOf(false) }
    var showArchiveMoreMenu by remember { mutableStateOf(false) }
    var isArchiveSelectMode by remember { mutableStateOf(false) }
    var archivePassword by remember { mutableStateOf<String?>(null) }
    var archiveNeedPassword by remember { mutableStateOf(false) }
    var archiveWrongPassword by remember { mutableStateOf(false) }
    var pendingExtractEntries by remember { mutableStateOf<Set<String>?>(null) }
    var showExtractConfigDialog by remember { mutableStateOf(false) }
    var showExtractDestPicker by remember { mutableStateOf(false) }
    var extractTargetParentDir by remember {
        mutableStateOf(ArchiveExtractPrefs.getLastDestinationDir(context, initialRoot))
    }
    var isExtractingArchive by remember { mutableStateOf(false) }
    var extractProgressDone by remember { mutableLongStateOf(0L) }
    var extractProgressTotal by remember { mutableLongStateOf(1L) }
    var extractProgressEntryName by remember { mutableStateOf("") }

    var pendingTreeShareFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var showDetailsDialog by remember { mutableStateOf(false) }
    var showPathJumpDialog by remember { mutableStateOf(false) }
    val tagPrefs = remember { context.getSharedPreferences("gmy_tagged_paths", Context.MODE_PRIVATE) }
    var taggedPaths by remember {
        mutableStateOf(tagPrefs.getStringSet("tags", emptySet())?.toSet() ?: emptySet())
    }

    val scope = rememberCoroutineScope()
    val directBrowseArchiveExts = SevenZipArchiveEngine.BROWSEABLE_ARCHIVE_EXTS

    LaunchedEffect(initialArchiveFile, initialArchiveInternalDir) {
        if (initialArchiveFile != null && initialArchiveFile.absolutePath != activeArchiveFile?.absolutePath) {
            activeArchiveFile = initialArchiveFile
            archiveInternalDir = initialArchiveInternalDir
            selectedArchiveEntryPaths = emptySet()
            isArchiveSelectMode = false
            archivePassword = null
            archiveNeedPassword = false
            archiveWrongPassword = false
        }
    }

    LaunchedEffect(activeArchiveFile, archiveInternalDir) {
        if (!isExitingToDashboard) {
            onArchiveStateChanged(activeArchiveFile, archiveInternalDir)
        }
    }

    var showSafGuideDialog by remember { mutableStateOf(false) }
    var safGuideTargetDir by remember { mutableStateOf<File?>(null) }
    var showSafDiagDialog by remember { mutableStateOf(false) }
    var safDiagText by remember { mutableStateOf("") }
    val promptedSafDirs = remember { mutableStateMapOf<String, Boolean>() }

    // Android 11~17 SAF 目录授权选择器（对齐 MT 管理器：primary:\u200bAndroid + 0xc3，授权后直接刷新访问）
    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val treeUri = data?.data
        if (treeUri != null) {
            NioPrivilegeArchiveProvider.saveSafTreeUri(
                context = context,
                targetDir = safGuideTargetDir ?: currentDir,
                treeUri = treeUri,
                grantedFlags = data.flags
            )
            safGuideTargetDir = null
            GmyDirListMemoryCache.clearRestrictedEntries()
            promptedSafDirs.clear()
            val grantedLabel = runCatching {
                NioPrivilegeArchiveProvider.cleanDisplayPath(
                    DocumentsContract.getTreeDocumentId(treeUri).substringAfter("primary:", "Android")
                ).ifBlank { "Android" }
            }.getOrDefault("Android")
            android.widget.Toast.makeText(context, "授权成功：$grantedLabel", android.widget.Toast.LENGTH_SHORT).show()
            operationBanner = "授权成功：$grantedLabel"
            refreshTick++
        } else {
            operationBanner = "未完成授权，可点击上方按钮重新授权"
        }
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFilesAccess = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        refreshTick++
    }

    // 监听 Shizuku 授权回调，用户点允许后立即自动刷新 `/Android/data`
    DisposableEffect(Unit) {
        val listener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                operationBanner = "Shizuku 穿透授权成功"
                refreshTick++
            }
        }
        val binderListener = Shizuku.OnBinderReceivedListener {
            refreshTick++
        }
        runCatching {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.addBinderReceivedListenerSticky(binderListener)
        }
        onDispose {
            runCatching {
                Shizuku.removeRequestPermissionResultListener(listener)
                Shizuku.removeBinderReceivedListener(binderListener)
            }
        }
    }

    fun navigateUpOrExitToDashboard() {
        if (isExitingToDashboard) return
        val rootNorm = storageRoot.absolutePath.trimEnd('/')
        val curNorm = currentDir.absolutePath.trimEnd('/')
        val boundaryNorm = exitBoundaryDir?.absolutePath?.trimEnd('/')
        if (boundaryNorm != null && curNorm == boundaryNorm && onExitBoundaryToCaller != null) {
            isExitingToDashboard = true
            onExitBoundaryToCaller()
            return
        }
        val parent = currentDir.parentFile
        if (parent != null && curNorm != rootNorm && curNorm.startsWith("$rootNorm/")) {
            currentDir = parent
            onDirectoryChanged(parent)
        } else if (parent != null && curNorm != rootNorm && curNorm != "/" && curNorm != "/storage/emulated") {
            currentDir = parent
            onDirectoryChanged(parent)
        } else {
            isExitingToDashboard = true
            onBackToDashboard()
        }
    }

    // 同步当前所在目录给外层路由状态：仅未退出时同步，避免退出动画期间回弹目录！
    LaunchedEffect(currentDir) {
        if (!isExitingToDashboard) {
            onDirectoryChanged(currentDir)
        }
    }

    // 拦截手机系统返回键：逐级关闭弹窗 / 退出多选 / 退出压缩包 / 返回上一级文件夹，到根目录后一次性退回首页！
    BackHandler(enabled = !isExitingToDashboard) {
        when {
            pendingTreeShareFiles.isNotEmpty() -> pendingTreeShareFiles = emptyList()
            showMoreSheet -> showMoreSheet = false
            showBookmarksDialog -> showBookmarksDialog = false
            showArchiveGlobalSettings -> showArchiveGlobalSettings = false
            showPathJumpDialog -> showPathJumpDialog = false
            showDetailsDialog -> showDetailsDialog = false
            showNewFolderDialog -> showNewFolderDialog = false
            showRenameDialog -> showRenameDialog = false
            showChmodDialog -> showChmodDialog = false
            showZipDialog -> showZipDialog = false
            showTreeEncryptDialog -> if (!isTreeEncrypting) showTreeEncryptDialog = false
            showDeleteConfirmDialog -> showDeleteConfirmDialog = false
            showTreeTagPickerDialog -> showTreeTagPickerDialog = false
            showSafDiagDialog -> showSafDiagDialog = false
            showSafGuideDialog -> showSafGuideDialog = false
            showExtractDestPicker -> showExtractDestPicker = false
            showExtractConfigDialog -> showExtractConfigDialog = false
            archiveNeedPassword -> {
                archiveNeedPassword = false
                archiveWrongPassword = false
                if (exitToCallerOnArchiveRootBack) {
                    onExitArchiveToCaller()
                } else {
                    activeArchiveFile = null
                }
            }
            activeArchiveFile != null -> {
                if (selectedArchiveEntryPaths.isNotEmpty() || isArchiveSelectMode) {
                    selectedArchiveEntryPaths = emptySet()
                    isArchiveSelectMode = false
                } else if (archiveInternalDir.isNotEmpty()) {
                    archiveInternalDir = archiveInternalDir.substringBeforeLast('/', "")
                } else if (exitToCallerOnArchiveRootBack) {
                    isExitingToDashboard = true
                    onExitArchiveToCaller()
                } else {
                    activeArchiveFile = null
                    archivePassword = null
                }
            }
            selectedPaths.isNotEmpty() -> selectedPaths = emptySet()
            else -> navigateUpOrExitToDashboard()
        }
    }

    // 异步加载普通目录 / Root+Shizuku / Android 11+ SAF 受限目录 / 或压缩包内部虚拟目录
    LaunchedEffect(currentDir, showHiddenFiles, refreshTick, activeArchiveFile, archiveInternalDir, archivePassword) {
        hasAllFilesAccess = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        val archive = activeArchiveFile
        if (archive != null) {
            isLoadingDir = false
            var outcome = SevenZipArchiveEngine.listVirtualDirectory(archive, archiveInternalDir, archivePassword)
            if ((outcome.needsPassword || outcome.wrongPassword) && archivePassword == null &&
                ArchiveExtractPrefs.isAutoTryDefaultPasswords(context)
            ) {
                val savedPwds = ArchiveExtractPrefs.getDefaultPasswords(context)
                for (candidate in savedPwds) {
                    val candidateOutcome = SevenZipArchiveEngine.listVirtualDirectory(archive, archiveInternalDir, candidate)
                    if (!candidateOutcome.needsPassword && !candidateOutcome.wrongPassword) {
                        archivePassword = candidate
                        outcome = candidateOutcome
                        operationBanner = "已使用默认密码自动解锁压缩包"
                        break
                    }
                }
            }
            archiveVirtualEntries = outcome.entries
            if (outcome.needsPassword || outcome.wrongPassword) {
                archiveNeedPassword = true
                archiveWrongPassword = outcome.wrongPassword
            } else {
                archiveNeedPassword = false
                archiveWrongPassword = false
                if (outcome.errorMessage != null && outcome.entries.isEmpty()) {
                    operationBanner = outcome.errorMessage
                }
            }
        } else {
            val cacheKey = "${currentDir.absolutePath}|$showHiddenFiles"
            val cachedSnapshot = GmyDirListMemoryCache.get(cacheKey)
            if (cachedSnapshot != null) {
                // 0ms 秒出上次缓存列表（返回上一级丝滑无等待！）
                dirEntries = cachedSnapshot
                isLoadingDir = false
            } else {
                // 首次进入未缓存目录时标记正在加载，绝不误报“当前目录暂无文件”
                isLoadingDir = true
            }
            withContext(Dispatchers.IO) {
                val restricted = NioPrivilegeArchiveProvider.isRestrictedAndroidPath(currentDir)
                if (restricted) {
                    // Android 11~17 `/Android/data` 与 `/Android/obb` 多通道穿透：
                    // 优先 1：Root / Shizuku 提权 -> 优先 2：MT 管理器同款 SAF 授权（含 fdopendir / query / FUSE 零宽联动）
                    isPrivilegedMode = true
                    val isDataOrObbRoot = NioPrivilegeArchiveProvider.isAndroidDataOrObbRoot(currentDir)
                    val hasPersistedSaf = NioPrivilegeArchiveProvider.getPersistedSafTreeUri(context, currentDir) != null

                    val privList = NioPrivilegeArchiveProvider.listPrivilegedDirectory(currentDir, context)
                    val safList = if (privList.isEmpty()) {
                        NioPrivilegeArchiveProvider.listSafDirectory(context, currentDir)
                    } else null
                    // 当 SAF 尚未返回有效列表（或尚未授权）时，尝试 FUSE + f2fs casefold 零宽直读通道
                    val casefoldBypassList = if (privList.isEmpty() && (safList == null || (isDataOrObbRoot && safList.isEmpty()))) {
                        NioPrivilegeArchiveProvider.listViaCasefoldZeroWidthBypass(currentDir, context)
                    } else null
                    val combinedNonRoot = buildList {
                        safList?.let { addAll(it) }
                        casefoldBypassList?.let { addAll(it) }
                    }.distinctBy { NioPrivilegeArchiveProvider.cleanDisplayPath(it.name).lowercase() }
                        .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })

                    if (operationBanner?.contains("正在刷新") == true) {
                        operationBanner = null
                    }

                    if (privList.isNotEmpty()) {
                        needsPrivilegeGrant = false
                        accessModeLabel = if (NioPrivilegeArchiveProvider.isShizukuGranted()) "Shizuku 穿透" else "Root 穿透"
                        val freshPriv = privList.filter { showHiddenFiles || !it.name.startsWith(".") }
                        dirEntries = freshPriv
                        GmyDirListMemoryCache.put(cacheKey, freshPriv)
                    } else if ((!isDataOrObbRoot && safList != null) || combinedNonRoot.isNotEmpty()) {
                        needsPrivilegeGrant = false
                        accessModeLabel = if (hasPersistedSaf || safList != null) "SAF 已授权" else "免授权直读"
                        val freshSaf = combinedNonRoot.filter { showHiddenFiles || !it.name.startsWith(".") }
                        dirEntries = freshSaf
                        GmyDirListMemoryCache.put(cacheKey, freshSaf)
                    } else if (isDataOrObbRoot) {
                        // 对标 MT 管理器：未授权时先列出可访问/已安装应用目录，进入具体应用目录或点授权按钮时一步直达 SAF 授权页
                        needsPrivilegeGrant = true
                        accessModeLabel = if (hasPersistedSaf) "点此重新授权" else "需授权"
                        if (!hasPersistedSaf) {
                            val cleanRootKey = NioPrivilegeArchiveProvider.cleanDisplayPath(currentDir.absolutePath.trimEnd('/'))
                            if (promptedSafDirs[cleanRootKey] != true) {
                                promptedSafDirs[cleanRootKey] = true
                                withContext(Dispatchers.Main) {
                                    safGuideTargetDir = currentDir
                                    showSafGuideDialog = true
                                }
                            }
                        }
                        dirEntries = NioPrivilegeArchiveProvider.getInstalledAppsForDataSaf(context)
                            .map { app ->
                                val subDir = File(currentDir, app.packageName)
                                FileItem(
                                    path = subDir.absolutePath,
                                    name = app.packageName,
                                    isDirectory = true,
                                    sizeBytes = 0L,
                                    lastModified = System.currentTimeMillis(),
                                    category = StorageCategory.OTHER,
                                    childCount = 0
                                )
                            }
                    } else {
                        if (NioPrivilegeArchiveProvider.isShizukuAvailable() && !NioPrivilegeArchiveProvider.isShizukuGranted()) {
                            withContext(Dispatchers.Main) {
                                NioPrivilegeArchiveProvider.requestShizukuPermission(1001)
                            }
                        }
                        val cleanKey = NioPrivilegeArchiveProvider.cleanDisplayPath(currentDir.absolutePath.trimEnd('/'))
                        if (!hasPersistedSaf && promptedSafDirs[cleanKey] != true) {
                            promptedSafDirs[cleanKey] = true
                            withContext(Dispatchers.Main) {
                                safGuideTargetDir = currentDir
                                showSafGuideDialog = true
                            }
                        }
                        val fallbackList = if (hasPersistedSaf) emptyList() else currentDir.listFiles()?.toList().orEmpty()
                        val safReadFailed = hasPersistedSaf && safList == null && combinedNonRoot.isEmpty()
                        needsPrivilegeGrant = !hasPersistedSaf || safReadFailed
                        accessModeLabel = when {
                            safReadFailed -> "读取受限(可试单目录)"
                            hasPersistedSaf -> "SAF 已授权"
                            else -> "需授权"
                        }
                        dirEntries = fallbackList
                            .filter { showHiddenFiles || !it.name.startsWith(".") }
                            .map { f ->
                                val cleanName = NioPrivilegeArchiveProvider.cleanDisplayPath(f.name)
                                FileItem(
                                    path = f.absolutePath,
                                    name = cleanName,
                                    isDirectory = f.isDirectory,
                                    sizeBytes = if (f.isDirectory) 0L else f.length(),
                                    lastModified = f.lastModified(),
                                    category = StorageCategory.classify(f),
                                    childCount = 0
                                )
                            }
                            .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
                    }
                } else {
                    val standardList = currentDir.listFiles()?.toList()
                    if (standardList != null) {
                        isPrivilegedMode = false
                        needsPrivilegeGrant = false
                        accessModeLabel = ""
                        val freshEntries = standardList
                            .filter { showHiddenFiles || !it.name.startsWith(".") }
                            .map { f ->
                                val cleanName = NioPrivilegeArchiveProvider.cleanDisplayPath(f.name)
                                FileItem(
                                    path = f.absolutePath,
                                    name = cleanName,
                                    isDirectory = f.isDirectory,
                                    sizeBytes = if (f.isDirectory) 0L else f.length(),
                                    lastModified = f.lastModified(),
                                    category = StorageCategory.classify(f),
                                    childCount = 0
                                )
                            }
                            .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
                        if (dirEntries != freshEntries) {
                            dirEntries = freshEntries
                        }
                        GmyDirListMemoryCache.put(cacheKey, freshEntries)
                    } else {
                        isPrivilegedMode = true
                        val privList = NioPrivilegeArchiveProvider.listPrivilegedDirectory(currentDir, context)
                        if (privList.isNotEmpty()) {
                            needsPrivilegeGrant = false
                            accessModeLabel = if (NioPrivilegeArchiveProvider.isShizukuGranted()) "Shizuku 穿透" else "Root 穿透"
                            dirEntries = privList.filter { showHiddenFiles || !it.name.startsWith(".") }
                        } else {
                            val safList = NioPrivilegeArchiveProvider.listSafDirectory(context, currentDir)
                            if (safList != null) {
                                needsPrivilegeGrant = false
                                accessModeLabel = "SAF 授权"
                                dirEntries = safList.filter { showHiddenFiles || !it.name.startsWith(".") }
                            } else {
                                needsPrivilegeGrant = true
                                accessModeLabel = "无权限"
                                dirEntries = emptyList()
                            }
                        }
                    }
                }
            }
            isLoadingDir = false
        }
    }

    val segments = remember(currentDir) {
        val list = mutableListOf<File>()
        var cursor: File? = currentDir
        while (cursor != null) {
            list.add(0, cursor)
            if (cursor.absolutePath == storageRoot.absolutePath) break
            cursor = cursor.parentFile
        }
        list
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(modifier = Modifier.background(GmyColors.AmoledBlack)) {
                if (selectedPaths.isNotEmpty() && activeArchiveFile == null) {
                    val allSelected = dirEntries.isNotEmpty() && selectedPaths.size >= dirEntries.size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (allSelected) "全不选" else "全选",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                selectedPaths = if (allSelected) emptySet() else dirEntries.map { it.path }.toSet()
                            }
                        )
                        Text(
                            text = "已选择 ${selectedPaths.size} 项",
                            color = GmyColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "取消",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                selectedPaths = emptySet()
                                showMoreSheet = false
                            }
                        )
                    }
                } else if (activeArchiveFile != null && (isArchiveSelectMode || selectedArchiveEntryPaths.isNotEmpty())) {
                    val allArchiveSelected = archiveVirtualEntries.isNotEmpty() &&
                        selectedArchiveEntryPaths.size >= archiveVirtualEntries.size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (allArchiveSelected) "全不选" else "全选",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                selectedArchiveEntryPaths = if (allArchiveSelected) {
                                    emptySet()
                                } else {
                                    archiveVirtualEntries.map { it.entryPath }.toSet()
                                }
                            }
                        )
                        Text(
                            text = "已选择 ${selectedArchiveEntryPaths.size} 项",
                            color = GmyColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "取消",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                selectedArchiveEntryPaths = emptySet()
                                isArchiveSelectMode = false
                            }
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (activeArchiveFile != null) {
                                    if (archiveInternalDir.isNotEmpty()) {
                                        archiveInternalDir = archiveInternalDir.substringBeforeLast('/', "")
                                    } else if (exitToCallerOnArchiveRootBack) {
                                        isExitingToDashboard = true
                                        onExitArchiveToCaller()
                                    } else {
                                        activeArchiveFile = null
                                        selectedArchiveEntryPaths = emptySet()
                                        archivePassword = null
                                    }
                                } else {
                                    navigateUpOrExitToDashboard()
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = activeArchiveFile == null) {
                                    showPathJumpDialog = true
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = when {
                                        activeArchiveFile != null -> activeArchiveFile?.name ?: "压缩包"
                                        currentDir.absolutePath == storageRoot.absolutePath -> "手机存储"
                                        else -> NioPrivilegeArchiveProvider.cleanDisplayPath(currentDir.name)
                                    },
                                    color = GmyColors.TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isPrivilegedMode && activeArchiveFile == null) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = GmyColors.EmeraldGreen.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = if (accessModeLabel.isNotEmpty()) accessModeLabel else "Root/Shizuku 穿透",
                                            color = GmyColors.EmeraldGreen,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            if (activeArchiveFile == null) {
                                Text(
                                    text = NioPrivilegeArchiveProvider.cleanDisplayPath(currentDir.absolutePath),
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (activeArchiveFile != null) {
                            val arc = activeArchiveFile!!
                            IconButton(
                                onClick = { pendingTreeShareFiles = listOf(arc) }
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "分享压缩包", tint = GmyColors.TextPrimary)
                            }
                            Box {
                                IconButton(onClick = { showArchiveMoreMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = GmyColors.TextPrimary)
                                }
                                DropdownMenu(
                                    expanded = showArchiveMoreMenu,
                                    onDismissRequest = { showArchiveMoreMenu = false },
                                    containerColor = GmyColors.SurfaceElevated
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("多选解压", color = GmyColors.TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.CheckBox, contentDescription = null, tint = GmyColors.AmberGold) },
                                        onClick = {
                                            showArchiveMoreMenu = false
                                            isArchiveSelectMode = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("全部解压...", color = GmyColors.TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Unarchive, contentDescription = null, tint = GmyColors.AmberGold) },
                                        onClick = {
                                            showArchiveMoreMenu = false
                                            pendingExtractEntries = null
                                            extractTargetParentDir = ArchiveExtractPrefs.getLastDestinationDir(context, arc.parentFile ?: currentDir)
                                            showExtractConfigDialog = true
                                        }
                                    )
                                    if (archivePassword != null) {
                                        DropdownMenuItem(
                                            text = { Text("重新输入密码", color = GmyColors.TextPrimary) },
                                            leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = GmyColors.AmberGold) },
                                            onClick = {
                                                showArchiveMoreMenu = false
                                                archiveWrongPassword = false
                                                archiveNeedPassword = true
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("解压设置（默认密码/目录）", color = GmyColors.AmberGold) },
                                        leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = GmyColors.AmberGold) },
                                        onClick = {
                                            showArchiveMoreMenu = false
                                            showArchiveGlobalSettings = true
                                        }
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    safDiagText = "正在执行 6 路诊断探针..."
                                    showSafDiagDialog = true
                                    scope.launch(Dispatchers.IO) {
                                        val report = NioPrivilegeArchiveProvider.runSafSixWayDiagnostic(context)
                                        Log.d("SAF_DIAG", report)
                                        withContext(Dispatchers.Main) {
                                            safDiagText = report
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Security, contentDescription = "6路 SAF 诊断探针", tint = GmyColors.EmeraldGreen)
                            }
                            IconButton(onClick = { showNewFolderDialog = true }) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = "新建文件夹", tint = GmyColors.AmberGold)
                            }
                            val isCurrentBookmarked = remember(treeBookmarks, currentDir.absolutePath) {
                                treeBookmarks.any { it.path == currentDir.absolutePath }
                            }
                            IconButton(onClick = { showBookmarksDialog = true }) {
                                Icon(
                                    imageVector = if (isCurrentBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = "书签管理",
                                    tint = if (isCurrentBookmarked) GmyColors.AmberGold else GmyColors.TextPrimary
                                )
                            }
                        }
                    }
                }

                // 横向可滚动的胶囊面包屑导航栏（支持压缩包内部层级，还原截图 1 & 4）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val arc = activeArchiveFile
                    if (arc != null) {
                        val isAtArcRoot = archiveInternalDir.isEmpty()
                        Text(
                            text = arc.name,
                            color = if (isAtArcRoot) GmyColors.TextPrimary else GmyColors.AmberGold,
                            fontSize = 13.sp,
                            fontWeight = if (isAtArcRoot) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 150.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { archiveInternalDir = "" }
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                        if (!isAtArcRoot) {
                            val subParts = archiveInternalDir.split('/').filter { it.isNotEmpty() }
                            subParts.forEachIndexed { sIdx, part ->
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier
                                        .padding(horizontal = 5.dp)
                                        .size(10.dp)
                                )
                                val targetSub = subParts.take(sIdx + 1).joinToString("/")
                                val isLastSub = sIdx == subParts.lastIndex
                                Text(
                                    text = part,
                                    color = if (isLastSub) GmyColors.TextPrimary else GmyColors.AmberGold,
                                    fontSize = 13.sp,
                                    fontWeight = if (isLastSub) FontWeight.Medium else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { archiveInternalDir = targetSub }
                                        .padding(horizontal = 2.dp, vertical = 2.dp)
                                )
                            }
                        }
                    } else {
                        segments.forEachIndexed { idx, seg ->
                            val isLast = idx == segments.lastIndex
                            val label = if (seg.absolutePath == storageRoot.absolutePath) "内部存储" else NioPrivilegeArchiveProvider.cleanDisplayPath(seg.name)
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        activeArchiveFile = null
                                        archiveInternalDir = ""
                                        currentDir = seg
                                    },
                                color = if (isLast) GmyColors.AmberGoldDim else GmyColors.SurfaceDark
                            ) {
                                Text(
                                    text = label,
                                    color = if (isLast) GmyColors.AmberGold else GmyColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (!isLast) {
                                Text(" > ", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }

                operationBanner?.let { msg ->
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { operationBanner = null }
                    ) {
                        Text(
                            text = msg,
                            color = GmyColors.AmberGold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                // 手机存储排序控制栏：按名称 / 大小 / 修改时间 + 升序/降序
                if (activeArchiveFile == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "共 ${dirEntries.size} 项",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TreeSortMode.entries.forEach { mode ->
                                val selected = treeSortMode == mode
                                Surface(
                                    color = if (selected) GmyColors.AmberGoldDim else GmyColors.SurfaceDark,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (selected) {
                                                treeSortDescending = !treeSortDescending
                                            } else {
                                                treeSortMode = mode
                                                treeSortDescending = (mode != TreeSortMode.NAME)
                                            }
                                            sortPrefs.edit()
                                                .putString("sort_mode", treeSortMode.name)
                                                .putBoolean("sort_desc", treeSortDescending)
                                                .apply()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) GmyColors.AmberGold else GmyColors.TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                        if (selected) {
                                            Text(
                                                text = if (treeSortDescending) "↓" else "↑",
                                                color = GmyColors.AmberGold,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = GmyColors.DividerSubtle)
            }
        },
        floatingActionButton = {
            // 步骤 09：“复制到此处 / 移动到此处” 悬浮粘贴球
            AnimatedVisibility(
                visible = clipboardPaths.isNotEmpty() && selectedPaths.isEmpty() && activeArchiveFile == null,
                enter = GmyMotion.bottomBarEnter(),
                exit = GmyMotion.bottomBarExit()
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = GmyColors.AmberGold,
                    shadowElevation = 10.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
                        Text(
                            text = if (clipboardOp == ClipboardOperation.COPY) {
                                "复制到此处 (${clipboardPaths.size}项)"
                            } else {
                                "移动到此处 (${clipboardPaths.size}项)"
                            },
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable(enabled = !isWorking) {
                                isWorking = true
                                scope.launch {
                                    val count = withContext(Dispatchers.IO) {
                                        executeClipboardPaste(
                                            context = context,
                                            sourcePaths = clipboardPaths,
                                            targetDir = currentDir,
                                            isMove = clipboardOp == ClipboardOperation.MOVE
                                        )
                                    }
                                    val opLabel = if (clipboardOp == ClipboardOperation.MOVE) "移动" else "复制"
                                    isWorking = false
                                    GmyGlobalFileClipboard.clear()
                                    refreshTick++
                                    operationBanner = "已成功${opLabel} $count 项到 ${currentDir.name}"
                                }
                            }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "取消粘贴",
                            tint = Color.Black,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { GmyGlobalFileClipboard.clear() }
                        )
                    }
                }
            }
        },
        bottomBar = {
            // 压缩包底部栏：未多选时显示「全部解压」(截图 1)，多选时显示「解压文件」(截图 4)
            if (activeArchiveFile != null) {
                val arc = activeArchiveFile!!
                if (isArchiveSelectMode || selectedArchiveEntryPaths.isNotEmpty()) {
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                            .clickable(enabled = selectedArchiveEntryPaths.isNotEmpty()) {
                                pendingExtractEntries = selectedArchiveEntryPaths.toSet()
                                extractTargetParentDir = ArchiveExtractPrefs.getLastDestinationDir(context, arc.parentFile ?: currentDir)
                                showExtractConfigDialog = true
                            }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Unarchive,
                                contentDescription = "解压文件",
                                tint = if (selectedArchiveEntryPaths.isNotEmpty()) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "解压文件",
                                color = if (selectedArchiveEntryPaths.isNotEmpty()) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        OutlinedButton(
                            onClick = {
                                pendingExtractEntries = null
                                extractTargetParentDir = ArchiveExtractPrefs.getLastDestinationDir(context, arc.parentFile ?: currentDir)
                                showExtractConfigDialog = true
                            },
                            border = BorderStroke(2.dp, GmyColors.AmberGold),
                            shape = RoundedCornerShape(28.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = GmyColors.AmoledBlack.copy(alpha = 0.85f)),
                            modifier = Modifier.fillMaxWidth().height(54.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("全部解压", color = GmyColors.AmberGold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(arc.name, color = GmyColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 长按多选底部悬浮胶囊操作栏（分享、复制、移动、删除、更多）
            AnimatedVisibility(
                visible = activeArchiveFile == null && selectedPaths.isNotEmpty() && !showMoreSheet,
                enter = GmyMotion.bottomBarEnter(),
                exit = GmyMotion.bottomBarExit()
            ) {
                val hasShareableFile = selectedPaths.any { !File(it).isDirectory }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = GmyColors.SurfaceElevated,
                        tonalElevation = 12.dp,
                        shadowElevation = 12.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BatchActionButton(
                                label = "分享",
                                icon = Icons.Default.Share,
                                enabled = hasShareableFile,
                                tint = if (hasShareableFile) GmyColors.TextPrimary else GmyColors.TextSecondary.copy(alpha = 0.45f)
                            ) {
                                val files = selectedPaths.map { File(it) }.filter { it.isFile }
                                if (files.isNotEmpty()) {
                                    pendingTreeShareFiles = files
                                }
                            }
                            BatchActionButton("复制", Icons.Default.ContentCopy) {
                                val copied = selectedPaths.toList()
                                GmyGlobalFileClipboard.set(copied, ClipboardOperation.COPY)
                                selectedPaths = emptySet()
                                operationBanner = "已复制 ${copied.size} 项，进入任意目标文件夹点击右下角「复制到此处」即可粘贴"
                            }
                            BatchActionButton("移动", Icons.Default.DriveFileMove) {
                                val moved = selectedPaths.toList()
                                GmyGlobalFileClipboard.set(moved, ClipboardOperation.MOVE)
                                selectedPaths = emptySet()
                                operationBanner = "已剪切 ${moved.size} 项，进入任意目标文件夹点击右下角「移动到此处」即可粘贴"
                            }
                            BatchActionButton("删除", Icons.Default.Delete) {
                                showDeleteConfirmDialog = true
                            }
                            BatchActionButton("更多", Icons.Default.MoreVert) {
                                showMoreSheet = true
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        val savedScroll = remember(currentDir.absolutePath) {
            GmyDirListMemoryCache.getScroll(currentDir.absolutePath)
        }
        val treeListState = rememberLazyListState(
            initialFirstVisibleItemIndex = savedScroll.first,
            initialFirstVisibleItemScrollOffset = savedScroll.second
        )
        DisposableEffect(currentDir.absolutePath, treeListState) {
            onDispose {
                GmyDirListMemoryCache.putScroll(
                    currentDir.absolutePath,
                    treeListState.firstVisibleItemIndex,
                    treeListState.firstVisibleItemScrollOffset
                )
            }
        }
        // 异步统计所有可见子文件夹真实体积 (MB / GB)，受限目录自动跳过不卡顿
        val dirItemsForSize = remember(dirEntries, refreshTick) {
            dirEntries.filter { it.isDirectory }
        }
        LaunchedEffect(dirItemsForSize, refreshTick) {
            dirItemsForSize.forEach { d ->
                GmyFolderSizeMemoryCache.get(d.path)?.let { cachedSz ->
                    if (!folderSizeCache.containsKey(d.path)) {
                        folderSizeCache[d.path] = cachedSz
                    }
                }
            }
            val missing = dirItemsForSize.filter { !folderSizeCache.containsKey(it.path) }
            if (missing.isNotEmpty()) {
                val sem = Semaphore(3)
                withContext(Dispatchers.IO) {
                    missing.forEach { folderItem ->
                        launch {
                            sem.withPermit {
                                val dirFile = File(folderItem.path)
                                val isProtectedSystem = folderItem.name.equals("Android", ignoreCase = true) ||
                                    NioPrivilegeArchiveProvider.isAndroidDataOrObbRoot(dirFile)
                                val sz = if (isProtectedSystem) 0L else computeFolderSizeFast(dirFile)
                                GmyFolderSizeMemoryCache.put(folderItem.path, sz)
                                withContext(Dispatchers.Main) {
                                    folderSizeCache[folderItem.path] = sz
                                }
                            }
                        }
                    }
                }
            }
        }

        val sortedDirEntries = remember(dirEntries, treeSortMode, treeSortDescending, folderSizeCache.toMap()) {
            val dirs = dirEntries.filter { it.isDirectory }
            val files = dirEntries.filter { !it.isDirectory }
            val dirComparator = when (treeSortMode) {
                TreeSortMode.NAME -> compareBy<FileItem> { it.name.lowercase(Locale.getDefault()) }
                TreeSortMode.SIZE -> compareBy<FileItem> { folderSizeCache[it.path] ?: 0L }
                    .thenBy { it.name.lowercase(Locale.getDefault()) }
                TreeSortMode.TIME -> compareBy<FileItem> { it.lastModified }
                    .thenBy { it.name.lowercase(Locale.getDefault()) }
            }
            val fileComparator = when (treeSortMode) {
                TreeSortMode.NAME -> compareBy<FileItem> { it.name.lowercase(Locale.getDefault()) }
                TreeSortMode.SIZE -> compareBy<FileItem> { it.sizeBytes }
                    .thenBy { it.name.lowercase(Locale.getDefault()) }
                TreeSortMode.TIME -> compareBy<FileItem> { it.lastModified }
                    .thenBy { it.name.lowercase(Locale.getDefault()) }
            }
            val sortedDirs = if (treeSortDescending) dirs.sortedWith(dirComparator.reversed()) else dirs.sortedWith(dirComparator)
            val sortedFiles = if (treeSortDescending) files.sortedWith(fileComparator.reversed()) else files.sortedWith(fileComparator)
            sortedDirs + sortedFiles
        }

        LazyColumn(
            state = treeListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (!hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                item(key = "all_files_banner") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = GmyColors.SurfaceElevated),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("未开启 Android 11+ 全部文件访问权限", color = GmyColors.AmberGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("开启后可正常浏览 Download 等公共目录内所有文件", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    allFilesLauncher.launch(intent)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("去授权", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (needsPrivilegeGrant && activeArchiveFile == null) {
                item(key = "restricted_access_card") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = GmyColors.SurfaceElevated),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "需要访问权限",
                                color = GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "从 Android 11 开始系统限制直接读取 Android/data。点击下方【立即授权】进入授权页后，直接点击底部【使用此文件夹】→【允许】即可访问。",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                            if (accessModeLabel.contains("读取受限")) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            safGuideTargetDir = currentDir
                                            safTreeLauncher.launch(
                                                NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                                    context = context,
                                                    targetDir = currentDir,
                                                    preferSingleSubdir = false,
                                                    androidTreeDocIdOverride = NioPrivilegeArchiveProvider.TRAIL_ZWS_ANDROID_TREE_DOC_ID
                                                )
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("试尾零宽授权", color = GmyColors.AmberGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            safGuideTargetDir = currentDir
                                            safTreeLauncher.launch(
                                                NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                                    context = context,
                                                    targetDir = currentDir,
                                                    preferSingleSubdir = false,
                                                    androidTreeDocIdOverride = NioPrivilegeArchiveProvider.PLAIN_ANDROID_TREE_DOC_ID
                                                )
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("试原生Android", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        safGuideTargetDir = currentDir
                                        operationBanner = "请停在 Android 页面直接点底部【使用此文件夹】→【允许】"
                                        safTreeLauncher.launch(
                                            NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                                context = context,
                                                targetDir = currentDir,
                                                preferSingleSubdir = false
                                            )
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("立即授权", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        safGuideTargetDir = currentDir
                                        showSafGuideDialog = true
                                    }
                                ) {
                                    Text("其他方式", color = GmyColors.TextSecondary, fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { refreshTick++ }) {
                                    Text("刷新", color = GmyColors.TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            if (activeArchiveFile == null && !needsPrivilegeGrant && dirEntries.isEmpty()) {
                item(key = "empty_dir_placeholder") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 80.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoadingDir) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = GmyColors.AmberGold,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text("正在读取目录...", color = GmyColors.TextSecondary, fontSize = 13.sp)
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                SearchEmptyStateAnimation(
                                    playTrigger = "${currentDir.absolutePath}_$refreshTick",
                                    label = "无内容"
                                )
                                OutlinedButton(
                                    onClick = { refreshTick++ },
                                    shape = RoundedCornerShape(999.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.5.dp, GmyColors.AmberGold),
                                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "刷新",
                                        color = GmyColors.AmberGold,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (activeArchiveFile != null) {
                // 步骤 25：渲染压缩包内部虚拟目录树列表（还原截图 1 & 4：左侧复选框、黄文件夹、右侧 N 项 >）
                if (archiveVirtualEntries.isEmpty()) {
                    item(key = "archive_empty_hint") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 80.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("该压缩包目录为空", color = GmyColors.TextSecondary, fontSize = 14.sp)
                        }
                    }
                }
                items(archiveVirtualEntries, key = { it.entryPath }) { vEntry ->
                    val checked = vEntry.entryPath in selectedArchiveEntryPaths
                    val selectActive = isArchiveSelectMode || selectedArchiveEntryPaths.isNotEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (checked) GmyColors.AmberGoldDim else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    if (selectActive) {
                                        selectedArchiveEntryPaths = if (checked) {
                                            selectedArchiveEntryPaths - vEntry.entryPath
                                        } else {
                                            selectedArchiveEntryPaths + vEntry.entryPath
                                        }
                                    } else if (vEntry.isDirectory) {
                                        archiveInternalDir = vEntry.entryPath
                                    } else {
                                        val arc = activeArchiveFile ?: return@combinedClickable
                                        scope.launch {
                                            val subCacheKey = "${arc.name.hashCode()}_${arc.length()}"
                                            val previewCacheDir = File(context.cacheDir, "archive_inline_preview/$subCacheKey").apply { mkdirs() }
                                            val outcome = SevenZipArchiveEngine.extractArchive(
                                                archiveFile = arc,
                                                destinationDir = previewCacheDir,
                                                selectedEntryPaths = setOf(vEntry.entryPath),
                                                password = archivePassword
                                            )
                                            if (outcome.needsPassword || outcome.wrongPassword) {
                                                archiveNeedPassword = true
                                                archiveWrongPassword = outcome.wrongPassword
                                            } else {
                                                val targetFile = outcome.extractedFiles.firstOrNull()
                                                    ?: File(previewCacheDir, vEntry.entryPath).takeIf { it.exists() }
                                                if (targetFile != null) {
                                                    onOpenFile(
                                                        FileItem(
                                                            path = targetFile.absolutePath,
                                                            name = targetFile.name,
                                                            isDirectory = false,
                                                            sizeBytes = targetFile.length(),
                                                            lastModified = targetFile.lastModified(),
                                                            category = StorageCategory.classify(targetFile)
                                                        )
                                                    )
                                                } else if (outcome.errorMessage != null) {
                                                    operationBanner = outcome.errorMessage
                                                }
                                            }
                                        }
                                    }
                                },
                                onLongClick = {
                                    isArchiveSelectMode = true
                                    selectedArchiveEntryPaths = if (checked) {
                                        selectedArchiveEntryPaths - vEntry.entryPath
                                    } else {
                                        selectedArchiveEntryPaths + vEntry.entryPath
                                    }
                                }
                            )
                            .padding(vertical = 11.dp, horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (selectActive) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedArchiveEntryPaths = if (checked) {
                                        selectedArchiveEntryPaths - vEntry.entryPath
                                    } else {
                                        selectedArchiveEntryPaths + vEntry.entryPath
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = GmyColors.AmberGold,
                                    uncheckedColor = GmyColors.TextSecondary,
                                    checkmarkColor = Color.Black
                                ),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (vEntry.isDirectory) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = Color(0xFFF5C43D),
                                modifier = Modifier.size(38.dp)
                            )
                        } else {
                            val entryExt = vEntry.name.substringAfterLast('.', "").lowercase()
                            val isImgEntry = entryExt in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
                            if (isImgEntry && activeArchiveFile != null) {
                                var arcThumb by remember(activeArchiveFile?.path, vEntry.entryPath) {
                                    mutableStateOf<android.graphics.Bitmap?>(null)
                                }
                                LaunchedEffect(activeArchiveFile?.path, vEntry.entryPath) {
                                    arcThumb = NioPrivilegeArchiveProvider.extractArchiveImageThumbnail(
                                        context = context,
                                        archiveFile = activeArchiveFile!!,
                                        entryPath = vEntry.entryPath
                                    )
                                }
                                val bmp = arcThumb
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = vEntry.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(GmyColors.SurfaceElevated)
                                    )
                                } else {
                                    DocumentFormatBadge(extension = entryExt)
                                }
                            } else {
                                DocumentFormatBadge(extension = entryExt)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vEntry.name,
                                color = GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!vEntry.isDirectory) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = formatReadableBytes(vEntry.sizeBytes),
                                    color = GmyColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        if (vEntry.isDirectory) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${vEntry.childCount} 项",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 13.sp
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                // 渲染常规文件系统或 Root/Shizuku 提权目录列表（带 NIO.2 rwxr-xr-x 权限位、文件夹 MB/GB 大小与排序）
                items(sortedDirEntries, key = { it.path }, contentType = { if (it.isDirectory) "dir" else "file" }) { item ->
                    val isSelected = item.path in selectedPaths
                    val posixMeta = posixMetaCache[item.path]
                    // 性能核心优化：打开手机存储主目录时严禁对每个子文件夹自动递归统计大小（否则扫 .vivoFileRecycleBin / DCIM 必卡死！）
                    // 仅在 Root/Shizuku 提权目录才按需异步读取 POSIX 权限位，普通存储目录 0 额外磁盘 I/O 秒开不卡顿！
                    if (isPrivilegedMode && !posixMetaCache.containsKey(item.path)) {
                        LaunchedEffect(item.path, refreshTick) {
                            delay(80)
                            val meta = withContext(Dispatchers.IO) {
                                NioPrivilegeArchiveProvider.readPosixMetadata(File(item.path))
                            }
                            posixMetaCache[item.path] = meta
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    if (selectedPaths.isNotEmpty()) {
                                        selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                    } else if (item.isDirectory) {
                                        val nextDir = File(item.path)
                                        currentDir = nextDir
                                        onDirectoryChanged(nextDir)
                                    } else if (item.extension.lowercase() in directBrowseArchiveExts) {
                                        // 步骤 25：点击压缩包像进普通文件夹一样直接进入免解压包内浏览
                                        scope.launch {
                                            val staged = NioPrivilegeArchiveProvider.stageFileForPreviewIfNeeded(context, item)
                                            activeArchiveFile = File(staged.path)
                                            archiveInternalDir = ""
                                        }
                                    } else {
                                        onDirectoryChanged(currentDir)
                                        scope.launch {
                                            val staged = NioPrivilegeArchiveProvider.stageFileForPreviewIfNeeded(context, item)
                                            onOpenFile(staged)
                                        }
                                    }
                                },
                                onLongClick = {
                                    selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                }
                            )
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (selectedPaths.isNotEmpty()) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = {
                                    selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = GmyColors.AmberGold,
                                    uncheckedColor = GmyColors.TextSecondary,
                                    checkmarkColor = Color.Black
                                ),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (item.isDirectory) {
                            FolderWithAppBadge(
                                folderName = item.name,
                                fullPath = item.path,
                                size = GmyAppSettings.fileIconSizeDp.dp
                            )
                        } else {
                            com.gmy.exploremanager.ui.GmyUnifiedFileThumbnail(
                                file = item,
                                size = GmyAppSettings.fileIconSizeDp.dp
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val rowTags = remember(item.path, FileTagManager.tagVersion) {
                                    FileTagManager.getTagsForFile(context, item.path)
                                }
                                if (rowTags.isNotEmpty()) {
                                    rowTags.take(3).forEach { tag ->
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(tag.colorHex))
                                        )
                                    }
                                }
                                Text(
                                    text = item.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (posixMeta?.isSymbolicLink == true) {
                                    Text(
                                        text = "-> ${posixMeta?.symlinkTarget ?: "link"}",
                                        color = GmyColors.AmberGold,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            val timeStr = remember(item.lastModified) {
                                formatTreeTimestamp(item.lastModified)
                            }
                            val sizeOrCount = if (item.isDirectory) {
                                val cachedDirSize = folderSizeCache[item.path]
                                val parts = mutableListOf(timeStr)
                                if (item.childCount > 0) parts.add("${item.childCount} 项")
                                when {
                                    cachedDirSize == null -> parts.add("计算大小...")
                                    cachedDirSize > 0L -> parts.add(formatReadableBytes(cachedDirSize))
                                    else -> parts.add("0 B")
                                }
                                parts.joinToString(" · ")
                            } else {
                                "$timeStr · ${formatReadableBytes(item.sizeBytes)}"
                            }
                            Text(
                                text = if (posixMeta != null && !isPrivilegedMode) "$sizeOrCount · ${posixMeta?.permissionsString} (${posixMeta?.octalMode})" else sizeOrCount,
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }

                        if (item.isDirectory || item.extension.lowercase() in directBrowseArchiveExts) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (item.isDirectory && !isPrivilegedMode) {
                                    val cachedSize = folderSizeCache[item.path]
                                    if (cachedSize != null) {
                                        Text(
                                            text = formatReadableBytes(cachedSize),
                                            color = GmyColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = GmyColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    // 弹窗 0："更多" 底部悬浮宫格面板（压缩、重命名、标签、桌面快捷方式、详细信息）
    if (showMoreSheet && selectedPaths.isNotEmpty()) {
        val firstSelectedFile = File(selectedPaths.first())
        val isSingle = selectedPaths.size == 1
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable { showMoreSheet = false },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GmyColors.SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("更多", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { showMoreSheet = false }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextPrimary)
                        }
                    }

                    // 第一行 4 格：压缩、重命名、标签、桌面快捷方式
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MoreGridItem(
                            label = "压缩",
                            icon = Icons.Default.FolderZip,
                            enabled = true,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            showZipDialog = true
                        }
                        MoreGridItem(
                            label = "重命名",
                            icon = Icons.Default.Edit,
                            enabled = isSingle,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            showRenameDialog = true
                        }
                        MoreGridItem(
                            label = "标签",
                            icon = Icons.Default.Label,
                            enabled = true,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            showTreeTagPickerDialog = true
                        }
                        MoreGridItem(
                            label = "桌面快捷方式",
                            icon = Icons.Default.AddToHomeScreen,
                            enabled = isSingle,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            val ok = createDesktopShortcut(context, firstSelectedFile)
                            selectedPaths = emptySet()
                            operationBanner = if (ok) "已请求添加「${firstSelectedFile.name}」到桌面快捷方式" else "当前系统桌面不支持固定快捷方式"
                        }
                    }

                    // 第二行：加密（安全库）、详细信息、图片复制到剪贴板（对齐 4 格网格）
                    val isSingleImageTree = isSingle && !firstSelectedFile.isDirectory &&
                        firstSelectedFile.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MoreGridItem(
                            label = "加密",
                            icon = Icons.Default.Lock,
                            enabled = true,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            showTreeEncryptDialog = true
                        }
                        MoreGridItem(
                            label = "详细信息",
                            icon = Icons.Default.Info,
                            enabled = isSingle,
                            modifier = Modifier.weight(1f)
                        ) {
                            showMoreSheet = false
                            showDetailsDialog = true
                        }
                        if (isSingleImageTree) {
                            MoreGridItem(
                                label = "复制图片",
                                icon = Icons.Default.ContentPaste,
                                enabled = true,
                                modifier = Modifier.weight(1f)
                            ) {
                                showMoreSheet = false
                                val ok = runCatching {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        firstSelectedFile
                                    )
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newUri(context.contentResolver, firstSelectedFile.name, uri))
                                    true
                                }.getOrDefault(false)
                                operationBanner = if (ok) "已复制图片到系统剪贴板" else "复制到剪贴板失败"
                                selectedPaths = emptySet()
                            }
                            Spacer(modifier = Modifier.weight(1f))
                        } else {
                            Spacer(modifier = Modifier.weight(2f))
                        }
                    }
                }
            }
        }
    }

    // 手机存储多选/单选文件及文件夹对称加密弹窗（支持文件与整目录直接加密）
    if (showTreeEncryptDialog && selectedPaths.isNotEmpty()) {
        val pickedFiles = remember(selectedPaths) {
            selectedPaths.map { File(it) }.filter { it.exists() }
        }
        val vaultCfg = remember { SafeVaultSettingsStore.load(context) }
        val activeSealed = remember(vaultCfg) { vaultCfg.activeDefaultPasswordEntry() }
        var useSealedDefault by remember(vaultCfg) {
            mutableStateOf(vaultCfg.useVaultDefaultForEncryption && activeSealed != null)
        }
        var encPwd by remember { mutableStateOf("") }
        var showEncPwd by remember { mutableStateOf(false) }
        var encSaveMode by remember { mutableStateOf(vaultCfg.defaultEncryptSaveMode) }
        var encAlg by remember { mutableStateOf(vaultCfg.defaultAlgorithm) }
        val canUseSealed = useSealedDefault && activeSealed != null

        AlertDialog(
            onDismissRequest = { if (!isTreeEncrypting) showTreeEncryptDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = "加密 (${pickedFiles.size} 项)",
                    color = GmyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val dirCount = pickedFiles.count { it.isDirectory }
                    val summaryLabel = if (dirCount > 0) {
                        "包含 $dirCount 个文件夹，共 ${pickedFiles.size} 项 · ${encAlg.shortBadge}"
                    } else {
                        "已选 ${pickedFiles.size} 个文件 · 算法：${encAlg.shortBadge}"
                    }
                    Text(summaryLabel, color = GmyColors.TextSecondary, fontSize = 12.sp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultCipherAlgorithm.entries.filter { it.isCipherSupported() }.forEach { alg ->
                            FilterChip(
                                selected = encAlg == alg,
                                onClick = { if (!isTreeEncrypting) encAlg = alg },
                                label = { Text(alg.shortBadge, fontSize = 10.sp) }
                            )
                        }
                    }

                    if (activeSealed != null && vaultCfg.useVaultDefaultForEncryption) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GmyColors.SurfaceDark)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "使用默认密码：${activeSealed.label} (#${activeSealed.shortFingerprint})",
                                    color = Color(0xFF22C55E),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("密文密封保护 · 不可查看明文", color = GmyColors.TextSecondary, fontSize = 10.sp)
                            }
                            Switch(
                                checked = useSealedDefault,
                                enabled = !isTreeEncrypting,
                                onCheckedChange = { useSealedDefault = it }
                            )
                        }
                    }

                    if (!canUseSealed) {
                        OutlinedTextField(
                            value = encPwd,
                            onValueChange = { encPwd = it },
                            enabled = !isTreeEncrypting,
                            singleLine = true,
                            label = { Text("输入加密密码") },
                            visualTransformation = if (showEncPwd) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showEncPwd = !showEncPwd }) {
                                    Icon(
                                        imageVector = if (showEncPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "显示密码",
                                        tint = GmyColors.TextSecondary
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            EncryptSaveMode.KEEP_SOURCE_VAULT,
                            EncryptSaveMode.KEEP_SOURCE_ALONGSIDE,
                            EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED
                        ).forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isTreeEncrypting) { encSaveMode = mode }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = encSaveMode == mode,
                                    enabled = !isTreeEncrypting,
                                    onClick = { encSaveMode = mode }
                                )
                                Text(mode.title, color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    if (isTreeEncrypting) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Color(0xFF22C55E))
                        if (treeEncryptProgressText.isNotEmpty()) {
                            Text(treeEncryptProgressText, color = Color(0xFF22C55E), fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isTreeEncrypting && pickedFiles.isNotEmpty() && (canUseSealed || encPwd.isNotEmpty()),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                    onClick = {
                        isTreeEncrypting = true
                        treeEncryptProgressText = "正在初始化加密..."
                        scope.launch {
                            val result = runCatching {
                                if (canUseSealed && activeSealed != null) {
                                    SafeVaultCryptoEngine.encryptWithSealedDefaultPassword(
                                        context = context,
                                        sealedEntry = activeSealed,
                                        sources = pickedFiles,
                                        saveMode = encSaveMode,
                                        algorithm = encAlg,
                                        kdfMode = vaultCfg.defaultKdf,
                                        customOutputDir = File(vaultCfg.customEncryptOutDirPath),
                                        saveToVaultWhenDeleteSource = true,
                                        onProgress = { _, _, stage ->
                                            treeEncryptProgressText = stage
                                        }
                                    )
                                } else {
                                    SafeVaultCryptoEngine.encryptTargets(
                                        sources = pickedFiles,
                                        passwordChars = encPwd.toCharArray(),
                                        saveMode = encSaveMode,
                                        algorithm = encAlg,
                                        kdfMode = vaultCfg.defaultKdf,
                                        customOutputDir = File(vaultCfg.customEncryptOutDirPath),
                                        saveToVaultWhenDeleteSource = true,
                                        onProgress = { _, _, stage ->
                                            treeEncryptProgressText = stage
                                        }
                                    )
                                }
                            }
                            isTreeEncrypting = false
                            result.onSuccess { res ->
                                selectedPaths = emptySet()
                                showTreeEncryptDialog = false
                                GmyDirListMemoryCache.clearRestrictedEntries()
                                refreshTick++
                                operationBanner = "加密成功 (${res.algorithm.shortBadge})：${res.outputFile.name}" +
                                    if (res.sourceDeleted) "（已移入安全库并移除原项）" else "（原文件/目录已保留）"
                            }.onFailure { err ->
                                showTreeEncryptDialog = false
                                operationBanner = "加密失败：${err.message ?: "无法写入加密文件"}"
                            }
                        }
                    }
                ) {
                    Text(if (isTreeEncrypting) "加密中..." else "开始加密", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isTreeEncrypting,
                    onClick = { showTreeEncryptDialog = false }
                ) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 详细信息弹窗（含位置、大小、时间、Unix rwxr-xr-x 权限位及一键 chmod 入口）
    if (showDetailsDialog && selectedPaths.size == 1) {
        val targetFile = File(selectedPaths.first())
        val itemMeta = dirEntries.firstOrNull { it.path == targetFile.absolutePath }
        val posix = remember(targetFile.absolutePath) {
            NioPrivilegeArchiveProvider.readPosixMetadata(targetFile)
        }
        val timeFormatted = remember(targetFile.absolutePath) {
            val ts = itemMeta?.lastModified ?: targetFile.lastModified()
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))
        }
        AlertDialog(
            onDismissRequest = { showDetailsDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("详细信息", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("名称：${targetFile.name}", color = GmyColors.TextPrimary, fontSize = 13.sp)
                    Text("路径：${targetFile.absolutePath}", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    val sizeDesc = if (targetFile.isDirectory) {
                        val cached = folderSizeCache[targetFile.absolutePath]
                        if (cached != null) "${itemMeta?.childCount ?: 0} 项 (${formatReadableBytes(cached)})"
                        else "${itemMeta?.childCount ?: 0} 项"
                    } else {
                        formatReadableBytes(itemMeta?.sizeBytes ?: targetFile.length())
                    }
                    Text("大小：$sizeDesc", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    Text("修改时间：$timeFormatted", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    Text(
                        "权限位：${posix.permissionsString} (${posix.octalMode})",
                        color = GmyColors.AmberGold,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDetailsDialog = false
                        showChmodDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("修改权限 (chmod)", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDetailsDialog = false }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    if (showSafDiagDialog) {
        AlertDialog(
            onDismissRequest = { showSafDiagDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text("SAF 6 路诊断探针结果", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = safDiagText,
                            color = GmyColors.TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(safDiagText))
                        operationBanner = "诊断结果已复制到剪贴板"
                    }
                ) {
                    Text("复制结果", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            showSafDiagDialog = false
                            safGuideTargetDir = currentDir
                            showSafGuideDialog = true
                        }
                    ) {
                        Text("去授权", color = GmyColors.EmeraldGreen)
                    }
                    TextButton(onClick = { showSafDiagDialog = false }) {
                        Text("关闭", color = GmyColors.TextSecondary)
                    }
                }
            }
        )
    }

    // 路径输入直达弹窗（点击顶部标题/路径栏触发）
    if (showSafGuideDialog) {
        val target = safGuideTargetDir ?: currentDir
        val shizukuRunning = NioPrivilegeArchiveProvider.isShizukuAvailable()
        val shizukuGranted = NioPrivilegeArchiveProvider.isShizukuGranted()
        var showAdvancedChannels by remember { mutableStateOf(false) }
        val isPackageSubdir = remember(target.absolutePath) {
            Regex(".*/Android/(data|obb)/[^/]+.*").matches(
                NioPrivilegeArchiveProvider.stripIgnorableUnicode(target.absolutePath)
            )
        }
        AlertDialog(
            onDismissRequest = { showSafGuideDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text("提示", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            },
            text = {
                val cleanTargetName = NioPrivilegeArchiveProvider.cleanDisplayPath(target.name)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "从 Android 11 开始，因系统限制第三方软件均无法访问 Android/data 目录。您可以尝试通过授权，来让 GMY文件管理 获得访问该目录的权限。点击【确定】进入授权页面后，直接点击底部【使用这个文件夹】即可完成授权。",
                        color = GmyColors.TextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Text(
                        text = if (showAdvancedChannels) "收起其他方式 ▲" else "其他方式（单目录 / Shizuku / Root）▾",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable { showAdvancedChannels = !showAdvancedChannels }
                            .padding(vertical = 2.dp)
                    )
                    if (showAdvancedChannels) {
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSafGuideDialog = false
                                    safTreeLauncher.launch(
                                        NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                            context = context,
                                            targetDir = target,
                                            preferSingleSubdir = false,
                                            androidTreeDocIdOverride = NioPrivilegeArchiveProvider.TRAIL_ZWS_ANDROID_TREE_DOC_ID
                                        )
                                    )
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("SAF 备选 1：尾零宽 Android 授权", color = GmyColors.AmberGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("定位 primary:Android\\u200b（针对部分 Android 17 ROM）", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSafGuideDialog = false
                                    safTreeLauncher.launch(
                                        NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                            context = context,
                                            targetDir = target,
                                            preferSingleSubdir = false,
                                            androidTreeDocIdOverride = NioPrivilegeArchiveProvider.PLAIN_ANDROID_TREE_DOC_ID
                                        )
                                    )
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("SAF 备选 2：无零宽原生 Android 授权", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("定位 primary:Android（不带零宽字符直接授权）", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        if (isPackageSubdir) {
                            Surface(
                                color = GmyColors.SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSafGuideDialog = false
                                        safTreeLauncher.launch(
                                            NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                                context = context,
                                                targetDir = target,
                                                preferSingleSubdir = true
                                            )
                                        )
                                    }
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("仅授权「$cleanTargetName」单个目录", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text("部分系统限制整体目录时可单独放行此应用目录", color = GmyColors.TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSafGuideDialog = false
                                    if (NioPrivilegeArchiveProvider.isShizukuGranted()) {
                                        operationBanner = "Shizuku 已授权，正在刷新..."
                                        refreshTick++
                                    } else if (NioPrivilegeArchiveProvider.isShizukuAvailable()) {
                                        operationBanner = "已弹出 Shizuku 授权请求，请点击允许"
                                        NioPrivilegeArchiveProvider.requestShizukuPermission(1001)
                                    } else {
                                        val shizukuIntent = NioPrivilegeArchiveProvider.findShizukuOrOneClickAppIntent(context)
                                        if (shizukuIntent != null) {
                                            runCatching { context.startActivity(shizukuIntent) }
                                        } else {
                                            operationBanner = "未检测到运行中的 Shizuku，可直接点击【确定】使用免 Root SAF 授权"
                                        }
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = when {
                                        shizukuGranted -> "Shizuku 穿透（已授权，点此刷新）"
                                        shizukuRunning -> "Shizuku 穿透（已运行，点此授权）"
                                        else -> "Shizuku 免 Root 穿透"
                                    },
                                    color = GmyColors.EmeraldGreen,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("可选通道：若设备已开启 Shizuku 可使用此方式", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSafGuideDialog = false
                                    scope.launch(Dispatchers.IO) {
                                        val rootOk = NioPrivilegeArchiveProvider.isRootCurrentlyAvailableFast()
                                        withContext(Dispatchers.Main) {
                                            if (rootOk) {
                                                operationBanner = "已获取 Root 权限，正在加载..."
                                                refreshTick++
                                            } else {
                                                val ksuIntent = context.packageManager.getLaunchIntentForPackage("me.weishu.kernelsu")
                                                    ?: context.packageManager.getLaunchIntentForPackage("com.topjohnwu.magisk")
                                                if (ksuIntent != null) {
                                                    runCatching { context.startActivity(ksuIntent) }
                                                } else {
                                                    operationBanner = "未检测到 Root 权限"
                                                }
                                            }
                                        }
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("KernelSU / Magisk Root 穿透", color = GmyColors.AmberGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("已 Root 设备可直接使用 Root 权限读取", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSafGuideDialog = false
                                    val opened = NioPrivilegeArchiveProvider.openSystemDocumentsUiForAndroidData(context, target)
                                    if (!opened) {
                                        operationBanner = "当前系统未开放内置文件应用直达入口"
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("唤起系统内置“文件”查看", color = GmyColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("跳转系统自带文件窗口查看目录", color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSafGuideDialog = false
                        operationBanner = "请停在 Android 页面直接点底部【使用此文件夹】→【允许】"
                        safTreeLauncher.launch(
                            NioPrivilegeArchiveProvider.createSafDirectoryIntent(
                                context = context,
                                targetDir = target,
                                preferSingleSubdir = false
                            )
                        )
                    }
                ) {
                    Text("确定", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSafGuideDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary, fontSize = 15.sp)
                }
            }
        )
    }

    if (pendingTreeShareFiles.isNotEmpty()) {
        ShareChoiceBottomSheet(
            files = pendingTreeShareFiles,
            onDismiss = { pendingTreeShareFiles = emptyList() },
            onSendViaLocalSend = { files ->
                pendingTreeShareFiles = emptyList()
                selectedPaths = emptySet()
                onSendSelectedViaLocalSend(files)
            }
        )
    }

    if (showTreeTagPickerDialog && selectedPaths.isNotEmpty()) {
        FileTagPickerDialog(
            targetPaths = selectedPaths,
            onDismiss = { showTreeTagPickerDialog = false },
            onSaved = {
                showTreeTagPickerDialog = false
                selectedPaths = emptySet()
                operationBanner = "已更新文件标签"
            }
        )
    }

    if (showPathJumpDialog) {
        var pathInput by remember(currentDir.absolutePath) { mutableStateOf(currentDir.absolutePath) }
        val quickPaths = remember(storageRoot.absolutePath) {
            listOf(
                "内部存储" to storageRoot.absolutePath,
                "Download" to File(storageRoot, "Download").absolutePath,
                "Android/data" to File(storageRoot, "Android/data").absolutePath,
                "Android/obb" to File(storageRoot, "Android/obb").absolutePath,
                "/data/data" to "/data/data"
            )
        }
        AlertDialog(
            onDismissRequest = { showPathJumpDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("跳转到指定目录路径", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        label = { Text("输入完整目录路径") },
                        placeholder = { Text("/storage/emulated/0/Android/data/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickPaths.forEach { (label, targetPath) ->
                            SuggestionChip(
                                onClick = { pathInput = targetPath },
                                label = { Text(label, fontSize = 11.sp, color = GmyColors.AmberGold) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = pathInput.trim()
                        if (trimmed.isNotEmpty()) {
                            val target = File(trimmed)
                            activeArchiveFile = null
                            archiveInternalDir = ""
                            selectedPaths = emptySet()
                            if (target.isFile) {
                                currentDir = target.parentFile ?: storageRoot
                                onOpenFile(
                                    FileItem(
                                        path = target.absolutePath,
                                        name = target.name,
                                        isDirectory = false,
                                        sizeBytes = target.length(),
                                        lastModified = target.lastModified(),
                                        category = StorageCategory.classify(target)
                                    )
                                )
                            } else {
                                currentDir = target
                            }
                        }
                        showPathJumpDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("跳转", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPathJumpDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 1：新建文件夹对话框
    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("新建文件夹") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("新建文件夹", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("文件夹名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = folderName.trim()
                        if (trimmed.isNotEmpty()) {
                            val newDir = File(currentDir, trimmed)
                            val ok = NioPrivilegeArchiveProvider.createDirectory(context, currentDir, trimmed)
                            refreshTick++
                            operationBanner = if (ok || newDir.exists()) "已创建文件夹: $trimmed" else "创建文件夹失败"
                        }
                        showNewFolderDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("创建", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 2：单文件重命名对话框
    if (showRenameDialog && selectedPaths.size == 1) {
        val targetFile = remember(selectedPaths) { File(selectedPaths.first()) }
        var newName by remember(targetFile) { mutableStateOf(targetFile.name) }

        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("重命名文件 / 文件夹", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("新名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newName.trim()
                        if (clean.isNotEmpty() && clean != targetFile.name) {
                            val ok = NioPrivilegeArchiveProvider.privilegedRename(context, targetFile, clean)
                            operationBanner = if (ok) "已重命名为: $clean" else "重命名失败"
                            selectedPaths = emptySet()
                            refreshTick++
                        }
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("确认重命名", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 3（步骤 23 & 24）：修改 Unix rwxr-xr-x 权限位 (chmod) 对话框
    if (showChmodDialog && selectedPaths.size == 1) {
        val targetPath = selectedPaths.first()
        val currentMeta = remember(targetPath) { NioPrivilegeArchiveProvider.readPosixMetadata(File(targetPath)) }
        var octalInput by remember(currentMeta) { mutableStateOf(currentMeta.octalMode) }

        AlertDialog(
            onDismissRequest = { showChmodDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("修改 Unix 权限位 (chmod)", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前权限: ${currentMeta.permissionsString} (${currentMeta.octalMode})", color = GmyColors.AmberGold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = octalInput,
                        onValueChange = { octalInput = it },
                        label = { Text("八进制权限值（如 755、644、777）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showChmodDialog = false
                        scope.launch {
                            val ok = NioPrivilegeArchiveProvider.changeFilePermissions(targetPath, octalInput)
                            selectedPaths = emptySet()
                            refreshTick++
                            operationBanner = if (ok) "已将权限修改为 $octalInput" else "修改权限需 Root/Shizuku 授权"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("应用 chmod", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showChmodDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 4：通过 Commons Compress 将多选文件打包压缩为 .zip 归档对话框
    if (showZipDialog && selectedPaths.isNotEmpty()) {
        var zipArchiveName by remember { mutableStateOf("GMY_归档_${System.currentTimeMillis() % 10000}.zip") }
        var isCompressing by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isCompressing) showZipDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("打包压缩为 .zip (Commons Compress)", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将选中的 ${selectedPaths.size} 个项目打包压缩至当前目录：", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    OutlinedTextField(
                        value = zipArchiveName,
                        onValueChange = { zipArchiveName = it },
                        label = { Text("归档文件名 (.zip)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isCompressing) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = GmyColors.AmberGold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isCompressing,
                    onClick = {
                        isCompressing = true
                        val sources = selectedPaths.map { File(it) }
                        val cleanName = if (zipArchiveName.endsWith(".zip", ignoreCase = true)) zipArchiveName else "$zipArchiveName.zip"
                        val destZip = File(currentDir, cleanName)
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                compressFilesToZipArchive(sources, destZip)
                            }
                            isCompressing = false
                            showZipDialog = false
                            selectedPaths = emptySet()
                            refreshTick++
                            operationBanner = if (ok) "压缩完成：${destZip.name} (${formatReadableBytes(destZip.length())})" else "压缩失败"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text(if (isCompressing) "正在压缩..." else "开始压缩", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!isCompressing) showZipDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 5：移入回收站或彻底删除确认框
    if (showDeleteConfirmDialog && selectedPaths.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("删除选中的 ${selectedPaths.size} 项", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text("你可以将文件移入「最近删除」安全回收站（支持随时恢复），或直接彻底删除。", color = GmyColors.TextSecondary, fontSize = 13.sp)
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = selectedPaths.map { File(it) }
                        showDeleteConfirmDialog = false
                        scope.launch {
                            val count = withContext(Dispatchers.IO) {
                                val trashDir = File(storageRoot, ".gmy_trash").apply { mkdirs() }
                                var moved = 0
                                targets.forEach { f ->
                                    val dest = File(trashDir, "${System.currentTimeMillis()}_${f.name}")
                                    if (f.renameTo(dest)) moved++
                                    else if (f.deleteRecursively()) moved++
                                }
                                moved
                            }
                            selectedPaths = emptySet()
                            refreshTick++
                            operationBanner = "已将 $count 项移入「最近删除」回收站"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("移入回收站", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val targets = selectedPaths.map { File(it) }
                        showDeleteConfirmDialog = false
                        scope.launch {
                            val count = withContext(Dispatchers.IO) {
                                targets.count { NioPrivilegeArchiveProvider.privilegedDelete(it.absolutePath, context) }
                            }
                            selectedPaths = emptySet()
                            refreshTick++
                            operationBanner = "已彻底删除 $count 项"
                        }
                    }
                ) {
                    Text("彻底删除", color = GmyColors.DangerRed)
                }
            }
        )
    }

    // 弹窗 6（7-Zip-JBinding 原生解压配置：文件夹名 + 解压到目录选择，复刻截图 2 & 5）
    val activeArcForExtract = activeArchiveFile
    if (showExtractConfigDialog && activeArcForExtract != null) {
        val targetEntriesSnapshot = pendingExtractEntries
        val summaryText = if (targetEntriesSnapshot == null) {
            "全部文件 (${activeArcForExtract.name})"
        } else {
            "已选 ${targetEntriesSnapshot.size} 项 (${activeArcForExtract.name})"
        }
        ExtractConfigDialog(
            initialFolderName = activeArcForExtract.nameWithoutExtension.ifBlank { "解压文件" },
            destinationParentDir = extractTargetParentDir,
            entrySummaryLabel = summaryText,
            onDismiss = { showExtractConfigDialog = false },
            onPickDestination = { showExtractDestPicker = true },
            onConfirm = { folderName ->
                showExtractConfigDialog = false
                val outDir = if (folderName.isBlank()) {
                    extractTargetParentDir
                } else {
                    File(extractTargetParentDir, folderName)
                }
                ArchiveExtractPrefs.recordDestinationDir(context, extractTargetParentDir)
                isExtractingArchive = true
                extractProgressDone = 0L
                extractProgressTotal = activeArcForExtract.length().coerceAtLeast(1L)
                extractProgressEntryName = activeArcForExtract.name
                scope.launch {
                    val outcome = SevenZipArchiveEngine.extractArchive(
                        archiveFile = activeArcForExtract,
                        destinationDir = outDir,
                        selectedEntryPaths = targetEntriesSnapshot,
                        password = archivePassword,
                        onProgress = { done, total, curName ->
                            extractProgressDone = done
                            extractProgressTotal = total
                            if (curName.isNotEmpty()) extractProgressEntryName = curName
                        }
                    )
                    isExtractingArchive = false
                    if (outcome.needsPassword || outcome.wrongPassword) {
                        archiveNeedPassword = true
                        archiveWrongPassword = outcome.wrongPassword
                    } else if (outcome.extractedFiles.isNotEmpty()) {
                        selectedArchiveEntryPaths = emptySet()
                        isArchiveSelectMode = false
                        pendingExtractEntries = null
                        val arcToDelete = if (ArchiveExtractPrefs.isDeleteSourceAfterExtract(context)) activeArcForExtract else null
                        if (arcToDelete != null) {
                            withContext(Dispatchers.IO) {
                                NioPrivilegeArchiveProvider.privilegedDelete(arcToDelete.absolutePath, context)
                            }
                        }
                        val autoJump = ArchiveExtractPrefs.isAutoOpenAfterExtract(context)
                        activeArchiveFile = null
                        archiveInternalDir = ""
                        archivePassword = null
                        if (autoJump) {
                            currentDir = outDir
                            onDirectoryChanged(outDir)
                        }
                        refreshTick++
                        operationBanner = "已解压 ${outcome.extractedFiles.size} 个文件至 ${formatStorageDisplayPath(outDir)}"
                    } else {
                        operationBanner = outcome.errorMessage ?: "解压未产生输出文件"
                    }
                }
            }
        )
    }

    if (showExtractDestPicker) {
        ArchiveDestinationPickerDialog(
            initialDir = extractTargetParentDir,
            onDismiss = { showExtractDestPicker = false },
            onSelectDir = { pickedDir ->
                extractTargetParentDir = pickedDir
                showExtractDestPicker = false
            }
        )
    }

    if (archiveNeedPassword && activeArchiveFile != null) {
        ArchivePasswordDialog(
            archiveName = activeArchiveFile!!.name,
            isWrongPassword = archiveWrongPassword,
            onDismiss = {
                archiveNeedPassword = false
                archiveWrongPassword = false
                if (archiveVirtualEntries.isEmpty()) {
                    activeArchiveFile = null
                }
            },
            onSubmit = { pwd ->
                archivePassword = pwd
                archiveNeedPassword = false
                archiveWrongPassword = false
                refreshTick++
            }
        )
    }

    if (isExtractingArchive && activeArchiveFile != null) {
        ArchiveExtractProgressDialog(
            archiveName = activeArchiveFile!!.name,
            completedBytes = extractProgressDone,
            totalBytes = extractProgressTotal,
            currentEntryName = extractProgressEntryName
        )
    }

    if (showArchiveGlobalSettings) {
        ArchiveGlobalSettingsDialog(
            onDismiss = { showArchiveGlobalSettings = false }
        )
    }

    // 手机存储目录书签快速跳转弹窗（替代原“眼睛”按钮）
    if (showBookmarksDialog) {
        val currentAbs = currentDir.absolutePath
        val alreadyBookmarked = treeBookmarks.any { it.path == currentAbs }
        var bookmarkNameDraft by remember(currentAbs) {
            mutableStateOf(
                if (currentAbs == storageRoot.absolutePath) "内部存储根目录"
                else NioPrivilegeArchiveProvider.cleanDisplayPath(currentDir.name)
            )
        }
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Bookmarks, null, tint = GmyColors.AmberGold)
                    Text("文件夹书签", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!alreadyBookmarked) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = bookmarkNameDraft,
                                onValueChange = { bookmarkNameDraft = it },
                                label = { Text("书签名称", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    treeBookmarks = TreeBookmarkStore.addOrUpdate(context, bookmarkNameDraft, currentAbs)
                                    operationBanner = "已加入书签：$bookmarkNameDraft"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text("+ 收藏", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Surface(
                            color = GmyColors.AmberGoldDim,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("★ 当前目录已在书签中", color = GmyColors.AmberGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                TextButton(onClick = { treeBookmarks = TreeBookmarkStore.remove(context, currentAbs) }) {
                                    Text("移除", color = GmyColors.DangerRed, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(treeBookmarks, key = { it.path }) { bm ->
                            val isHere = bm.path == currentAbs
                            Surface(
                                color = if (isHere) GmyColors.AmberGoldDim else GmyColors.SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val target = File(bm.path)
                                        if (target.exists() && target.isDirectory) {
                                            activeArchiveFile = null
                                            archiveInternalDir = ""
                                            currentDir = target
                                            onDirectoryChanged(target)
                                            showBookmarksDialog = false
                                        } else {
                                            operationBanner = "书签目录已不存在：${bm.path}"
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.FolderSpecial, null, tint = GmyColors.AmberGold, modifier = Modifier.size(22.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.name, color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(NioPrivilegeArchiveProvider.cleanDisplayPath(bm.path), color = GmyColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = { treeBookmarks = TreeBookmarkStore.remove(context, bm.path) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(Icons.Default.Close, "删除书签", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookmarksDialog = false }) {
                    Text("关闭", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun BatchActionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    val resolved = if (tint == Color.Unspecified) GmyColors.TextPrimary else tint
    val effectiveTint = if (enabled) resolved else GmyColors.TextSecondary.copy(alpha = 0.4f)
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = effectiveTint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, color = effectiveTint, fontSize = 10.sp)
    }
}

private fun executeClipboardPaste(
    context: Context,
    sourcePaths: List<String>,
    targetDir: File,
    isMove: Boolean
): Int {
    var successCount = 0
    sourcePaths.forEach { path ->
        val src = File(path)
        var dest = File(targetDir, src.name)
        if (dest.absolutePath == src.absolutePath) {
            dest = File(targetDir, "副本_${src.name}")
        }
        runCatching {
            val ok = if (isMove) {
                if (runCatching { src.renameTo(dest) }.getOrDefault(false)) {
                    true
                } else {
                    NioPrivilegeArchiveProvider.privilegedMove(src.absolutePath, dest.absolutePath, context)
                }
            } else {
                if (runCatching { src.copyRecursively(dest, overwrite = true) }.getOrDefault(false)) {
                    true
                } else {
                    NioPrivilegeArchiveProvider.privilegedCopy(src.absolutePath, dest.absolutePath, context)
                }
            }
            if (ok) successCount++
        }
    }
    return successCount
}

private fun compressFilesToZipArchive(sources: List<File>, outputZip: File): Boolean {
    return runCatching {
        ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            zos.encoding = "UTF-8"
            fun addNode(node: File, parentEntryPath: String) {
                val entryName = if (parentEntryPath.isEmpty()) node.name else "$parentEntryPath/${node.name}"
                if (node.isDirectory) {
                    val dirEntry = ZipArchiveEntry("$entryName/")
                    zos.putArchiveEntry(dirEntry)
                    zos.closeArchiveEntry()
                    node.listFiles()?.forEach { child ->
                        addNode(child, entryName)
                    }
                } else {
                    val fileEntry = ZipArchiveEntry(node, entryName)
                    zos.putArchiveEntry(fileEntry)
                    BufferedInputStream(FileInputStream(node)).use { input ->
                        input.copyTo(zos, bufferSize = 32 * 1024)
                    }
                    zos.closeArchiveEntry()
                }
            }
            sources.forEach { src ->
                if (src.exists() && src.absolutePath != outputZip.absolutePath) {
                    addNode(src, "")
                }
            }
            zos.finish()
        }
        true
    }.getOrDefault(false)
}

/**
 * 异步快速计算文件夹总大小（限制递归深度防巨型目录卡死，同时兼容无权限目录）
 */
private val treeTimeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yy-MM-dd HH:mm", Locale.getDefault())
}

private fun formatTreeTimestamp(ts: Long): String {
    return treeTimeFormatThreadLocal.get()?.format(Date(ts)) ?: ""
}

private fun computeFolderSizeFast(dir: File, depth: Int = 0, fileCounter: IntArray = intArrayOf(0)): Long {
    if (depth > 4 || fileCounter[0] > 3500 || !dir.exists()) return 0L
    val children = runCatching { dir.listFiles() }.getOrNull() ?: return 0L
    var total = 0L
    for (child in children) {
        if (++fileCounter[0] > 3500) break
        total += if (child.isDirectory) {
            computeFolderSizeFast(child, depth + 1, fileCounter)
        } else {
            child.length().coerceAtLeast(0L)
        }
    }
    return total
}


@Composable
fun FolderWithAppBadge(
    folderName: String,
    fullPath: String,
    size: Dp = GmyAppSettings.fileIconSizeDp.dp
) {
    val context = LocalContext.current
    var badgeBitmap by remember(fullPath) {
        mutableStateOf(AppFolderBadgeResolver.peekCachedBadgeBitmap(folderName, fullPath))
    }

    LaunchedEffect(fullPath) {
        if (badgeBitmap == null) {
            delay(35)
            val loaded = withContext(Dispatchers.IO) {
                AppFolderBadgeResolver.resolveAppBadgeBitmap(context, folderName, fullPath)
            }
            if (loaded != null) {
                badgeBitmap = loaded
            }
        }
    }

    val boxDp = size.value
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((boxDp * 0.94f).dp)
                .clip(RoundedCornerShape((boxDp * 0.23f).dp))
                .background(GmyColors.AmberGold.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = GmyColors.AmberGold,
                modifier = Modifier.size((boxDp * 0.64f).dp)
            )
        }
        val badge = badgeBitmap
        if (badge != null) {
            Image(
                bitmap = badge,
                contentDescription = folderName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size((boxDp * 0.45f).coerceIn(13f, 22f).dp)
                    .clip(RoundedCornerShape(5.dp))
                    .border(1.dp, Color(0xFF141414), RoundedCornerShape(5.dp))
            )
        }
    }
}


@Composable
private fun MoreGridItem(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = if (enabled) GmyColors.TextPrimary else GmyColors.TextSecondary.copy(alpha = 0.4f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun createDesktopShortcut(context: Context, target: File): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return runCatching {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            action = Intent.ACTION_VIEW
            putExtra("shortcut_target_path", target.absolutePath)
        } ?: return false
        val iconRes = if (target.isDirectory) android.R.drawable.ic_menu_agenda else android.R.drawable.ic_menu_edit
        val info = ShortcutInfo.Builder(context, "gmy_path_${target.absolutePath.hashCode()}")
            .setShortLabel(target.name.take(24))
            .setLongLabel(target.name)
            .setIcon(AndroidIcon.createWithResource(context, iconRes))
            .setIntent(launchIntent)
            .build()
        sm.requestPinShortcut(info, null)
        true
    }.getOrDefault(false)
}

package com.gmy.exploremanager.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.BuildConfig
import com.gmy.exploremanager.R
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyExploreTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 第三方应用通过 ACTION_GET_CONTENT / ACTION_PICK 调起的文件选择器 Activity。
 * 采用 GMY 标志性的「最近」+「文件（分类宫格 / 快捷访问 / 手机存储）」布局，
 * 点进任意分类或快捷入口即可一步直达所需文件，并隐藏无用系统点目录。
 */
class GmyExternalFilePickerActivity : ComponentActivity() {

    private enum class HomeTab { RECENT, FILES }

    private sealed class PickerPage {
        data object Home : PickerPage()
        data class CategoryList(val id: String, val title: String) : PickerPage()
        data class QuickList(val id: String, val title: String) : PickerPage()
        data class StorageTree(val root: PickerRoot, val dir: File) : PickerPage()
    }

    private data class PickerRoot(
        val label: String,
        val directory: File,
        val isPrimary: Boolean
    )

    private data class CategoryTileSpec(
        val id: String,
        val title: String,
        val iconRes: Int
    )

    private data class QuickAccessTileSpec(
        val id: String,
        val title: String,
        val icon: ImageVector,
        val tint: Color
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        GmyAppSettings.init(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val allowMultiple = intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
        val requestedMimeTypes = extractRequestedMimeTypes(intent)

        setContent {
            GmyExploreTheme {
                ExternalFilePickerScreen(
                    allowMultiple = allowMultiple,
                    requestedMimeTypes = requestedMimeTypes,
                    onCancel = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    onConfirmFiles = { files ->
                        returnPickedFiles(files)
                    }
                )
            }
        }
    }

    private fun extractRequestedMimeTypes(intent: Intent?): List<String> {
        if (intent == null) return emptyList()
        val extra = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
        if (extra != null) return extra
        val single = intent.type?.trim()?.takeIf { it.isNotEmpty() }
        return if (single != null) listOf(single) else emptyList()
    }

    private fun returnPickedFiles(files: List<File>) {
        if (files.isEmpty()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val uris = files.mapNotNull { file ->
            runCatching {
                FileProvider.getUriForFile(this, BuildConfig.FILE_PROVIDER_AUTHORITY, file)
            }.getOrNull()
        }

        if (uris.isEmpty()) {
            Toast.makeText(this, "无法生成文件访问权限 URI", Toast.LENGTH_SHORT).show()
            return
        }

        val resultIntent = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) {
                data = uris.first()
            } else {
                val clip = ClipData.newUri(contentResolver, "selected_files", uris.first())
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                clipData = clip
            }
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ExternalFilePickerScreen(
        allowMultiple: Boolean,
        requestedMimeTypes: List<String>,
        onCancel: () -> Unit,
        onConfirmFiles: (List<File>) -> Unit
    ) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current

        val roots = remember { loadPickerRoots(context) }
        var activeTab by remember { mutableStateOf(HomeTab.FILES) }
        var currentPage by remember { mutableStateOf<PickerPage>(PickerPage.Home) }
        var searchVisible by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }
        var showHiddenInStorage by remember { mutableStateOf(false) }

        val hasSpecificMimeFilter = remember(requestedMimeTypes) {
            requestedMimeTypes.isNotEmpty() && requestedMimeTypes.any { it != "*/*" }
        }
        var applyMimeFilter by remember { mutableStateOf(hasSpecificMimeFilter) }
        var selectedPaths by remember { mutableStateOf<LinkedHashSet<String>>(linkedSetOf()) }

        var hasStorageAccess by remember { mutableStateOf(checkStorageAccess()) }
        var refreshNonce by remember { mutableIntStateOf(0) }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasStorageAccess = checkStorageAccess()
                    refreshNonce++
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        fun navigateBack() {
            if (searchVisible) {
                searchVisible = false
                searchQuery = ""
                return
            }
            when (val page = currentPage) {
                is PickerPage.Home -> onCancel()
                is PickerPage.CategoryList, is PickerPage.QuickList -> {
                    currentPage = PickerPage.Home
                }
                is PickerPage.StorageTree -> {
                    val rootPath = page.root.directory.absolutePath
                    if (page.dir.absolutePath != rootPath && page.dir.parentFile != null) {
                        currentPage = PickerPage.StorageTree(page.root, page.dir.parentFile!!)
                    } else {
                        currentPage = PickerPage.Home
                    }
                }
            }
        }

        BackHandler { navigateBack() }

        val topTitle = when (val page = currentPage) {
            is PickerPage.Home -> if (allowMultiple) "选择多个文件" else "选择文件"
            is PickerPage.CategoryList -> page.title
            is PickerPage.QuickList -> page.title
            is PickerPage.StorageTree -> {
                if (page.dir.absolutePath == page.root.directory.absolutePath) page.root.label
                else page.dir.name
            }
        }

        val showSearchButton = currentPage != PickerPage.Home || activeTab == HomeTab.RECENT

        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { navigateBack() }) {
                            Icon(
                                imageVector = if (currentPage is PickerPage.Home) {
                                    Icons.Filled.Close
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowBack
                                },
                                contentDescription = "返回"
                            )
                        }
                    },
                    title = {
                        if (searchVisible) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("搜索文件名...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = topTitle,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (showSearchButton) {
                            IconButton(onClick = {
                                searchVisible = !searchVisible
                                if (!searchVisible) searchQuery = ""
                            }) {
                                Icon(
                                    imageVector = if (searchVisible) Icons.Filled.Close else Icons.Filled.Search,
                                    contentDescription = "搜索"
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (allowMultiple && selectedPaths.isNotEmpty()) {
                    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已选 ${selectedPaths.size} 个文件",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Button(
                                onClick = {
                                    val files = selectedPaths.map(::File).filter { it.isFile }
                                    onConfirmFiles(files)
                                }
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("确定")
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!hasStorageAccess) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "未授予所有文件访问权限，部分目录可能不可见",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { openAllFilesAccessSettings(context) }) {
                                Text("去授权")
                            }
                        }
                    }
                }

                when (val page = currentPage) {
                    is PickerPage.Home -> {
                        TabRow(selectedTabIndex = activeTab.ordinal) {
                            Tab(
                                selected = activeTab == HomeTab.RECENT,
                                onClick = { activeTab = HomeTab.RECENT },
                                text = { Text("最近", fontWeight = FontWeight.SemiBold) }
                            )
                            Tab(
                                selected = activeTab == HomeTab.FILES,
                                onClick = { activeTab = HomeTab.FILES },
                                text = { Text("文件", fontWeight = FontWeight.SemiBold) }
                            )
                        }

                        if (activeTab == HomeTab.RECENT) {
                            PickerFlatFileListView(
                                loadKey = Triple("recent", applyMimeFilter, refreshNonce),
                                searchQuery = searchQuery,
                                allowMultiple = allowMultiple,
                                selectedPaths = selectedPaths,
                                hasSpecificMimeFilter = hasSpecificMimeFilter,
                                applyMimeFilter = applyMimeFilter,
                                onToggleMimeFilter = { applyMimeFilter = !applyMimeFilter },
                                loader = { loadRecentFiles(context, limit = 150) },
                                requestedMimeTypes = requestedMimeTypes,
                                onToggleFile = { file ->
                                    if (allowMultiple) {
                                        val next = LinkedHashSet(selectedPaths)
                                        if (!next.add(file.absolutePath)) next.remove(file.absolutePath)
                                        selectedPaths = next
                                    } else {
                                        onConfirmFiles(listOf(file))
                                    }
                                }
                            )
                        } else {
                            PickerFilesHomeBody(
                                roots = roots,
                                onOpenRecent = { activeTab = HomeTab.RECENT },
                                onOpenCategory = { id, title ->
                                    searchVisible = false
                                    searchQuery = ""
                                    currentPage = PickerPage.CategoryList(id, title)
                                },
                                onOpenQuick = { id, title ->
                                    searchVisible = false
                                    searchQuery = ""
                                    currentPage = PickerPage.QuickList(id, title)
                                },
                                onOpenRoot = { root ->
                                    searchVisible = false
                                    searchQuery = ""
                                    currentPage = PickerPage.StorageTree(root, root.directory)
                                }
                            )
                        }
                    }

                    is PickerPage.CategoryList -> {
                        PickerFlatFileListView(
                            loadKey = Triple("cat_${page.id}", applyMimeFilter, refreshNonce),
                            searchQuery = searchQuery,
                            allowMultiple = allowMultiple,
                            selectedPaths = selectedPaths,
                            hasSpecificMimeFilter = hasSpecificMimeFilter,
                            applyMimeFilter = applyMimeFilter,
                            onToggleMimeFilter = { applyMimeFilter = !applyMimeFilter },
                            loader = { loadCategoryFiles(context, page.id, limit = 300) },
                            requestedMimeTypes = requestedMimeTypes,
                            onToggleFile = { file ->
                                if (allowMultiple) {
                                    val next = LinkedHashSet(selectedPaths)
                                    if (!next.add(file.absolutePath)) next.remove(file.absolutePath)
                                    selectedPaths = next
                                } else {
                                    onConfirmFiles(listOf(file))
                                }
                            }
                        )
                    }

                    is PickerPage.QuickList -> {
                        PickerFlatFileListView(
                            loadKey = Triple("quick_${page.id}", applyMimeFilter, refreshNonce),
                            searchQuery = searchQuery,
                            allowMultiple = allowMultiple,
                            selectedPaths = selectedPaths,
                            hasSpecificMimeFilter = hasSpecificMimeFilter,
                            applyMimeFilter = applyMimeFilter,
                            onToggleMimeFilter = { applyMimeFilter = !applyMimeFilter },
                            loader = { loadQuickAccessFiles(page.id, limit = 250) },
                            requestedMimeTypes = requestedMimeTypes,
                            onToggleFile = { file ->
                                if (allowMultiple) {
                                    val next = LinkedHashSet(selectedPaths)
                                    if (!next.add(file.absolutePath)) next.remove(file.absolutePath)
                                    selectedPaths = next
                                } else {
                                    onConfirmFiles(listOf(file))
                                }
                            }
                        )
                    }

                    is PickerPage.StorageTree -> {
                        PickerStorageTreeView(
                            roots = roots,
                            activeRoot = page.root,
                            currentDir = page.dir,
                            searchQuery = searchQuery,
                            showHidden = showHiddenInStorage,
                            allowMultiple = allowMultiple,
                            selectedPaths = selectedPaths,
                            hasSpecificMimeFilter = hasSpecificMimeFilter,
                            applyMimeFilter = applyMimeFilter,
                            requestedMimeTypes = requestedMimeTypes,
                            refreshNonce = refreshNonce,
                            onSwitchRoot = { newRoot ->
                                currentPage = PickerPage.StorageTree(newRoot, newRoot.directory)
                            },
                            onNavigateDir = { target ->
                                currentPage = PickerPage.StorageTree(page.root, target)
                            },
                            onToggleHidden = { showHiddenInStorage = !showHiddenInStorage },
                            onToggleMimeFilter = { applyMimeFilter = !applyMimeFilter },
                            onSelectFile = { file ->
                                if (allowMultiple) {
                                    val next = LinkedHashSet(selectedPaths)
                                    if (!next.add(file.absolutePath)) next.remove(file.absolutePath)
                                    selectedPaths = next
                                } else {
                                    onConfirmFiles(listOf(file))
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun PickerFilesHomeBody(
        roots: List<PickerRoot>,
        onOpenRecent: () -> Unit,
        onOpenCategory: (String, String) -> Unit,
        onOpenQuick: (String, String) -> Unit,
        onOpenRoot: (PickerRoot) -> Unit
    ) {
        val categories = remember {
            listOf(
                CategoryTileSpec("image", "图片", R.drawable.ic_cat_image),
                CategoryTileSpec("video", "视频", R.drawable.ic_cat_video),
                CategoryTileSpec("audio", "音频", R.drawable.ic_cat_audio),
                CategoryTileSpec("doc", "文档", R.drawable.ic_cat_document),
                CategoryTileSpec("apk", "安装包", R.drawable.ic_cat_apk),
                CategoryTileSpec("archive", "压缩包", R.drawable.ic_cat_archive)
            )
        }
        val quickItems = remember {
            listOf(
                QuickAccessTileSpec("qq", "QQ", Icons.Filled.Chat, Color(0xFF38BDF8)),
                QuickAccessTileSpec("weixin", "微信", Icons.Filled.Chat, Color(0xFF22C55E)),
                QuickAccessTileSpec("screenshots", "截屏", Icons.Filled.Crop, Color(0xFF3B82F6)),
                QuickAccessTileSpec("download", "下载", Icons.Filled.Download, Color(0xFFF59E0B)),
                QuickAccessTileSpec("bluetooth", "蓝牙", Icons.Filled.Bluetooth, Color(0xFF2563EB))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. 分类宫格 (图片 / 视频 / 音频 / 文档 / 安装包 / 压缩包)
            categories.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEach { tile ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onOpenCategory(tile.id, tile.title) }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = tile.iconRes),
                                    contentDescription = tile.title,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = tile.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // 2. 最近文件直达卡片
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenRecent)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "最近文件",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "按修改时间直达最新文档、图片和下载文件",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. 快捷访问
            Text(
                text = "快捷访问",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                quickItems.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .width(76.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenQuick(item.id, item.title) }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.title,
                                tint = item.tint,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 4. 存储与目录
            Text(
                text = "存储目录",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            roots.forEach { root ->
                val usable = remember(root.directory.absolutePath) {
                    runCatching { root.directory.usableSpace }.getOrDefault(0L)
                }
                val total = remember(root.directory.absolutePath) {
                    runCatching { root.directory.totalSpace }.getOrDefault(0L)
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenRoot(root) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (root.isPrimary) Icons.Filled.Smartphone else Icons.Filled.SdStorage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = root.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "可用 ${formatReadableBytes(usable)} / ${formatReadableBytes(total)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun PickerFlatFileListView(
        loadKey: Any,
        searchQuery: String,
        allowMultiple: Boolean,
        selectedPaths: Set<String>,
        hasSpecificMimeFilter: Boolean,
        applyMimeFilter: Boolean,
        onToggleMimeFilter: () -> Unit,
        loader: suspend () -> List<File>,
        requestedMimeTypes: List<String>,
        onToggleFile: (File) -> Unit
    ) {
        val rawFiles by produceState<List<File>>(initialValue = emptyList(), key1 = loadKey) {
            value = withContext(Dispatchers.IO) { loader() }
        }
        val filtered = remember(rawFiles, searchQuery, applyMimeFilter) {
            val q = searchQuery.trim()
            rawFiles.filter { file ->
                if (q.isNotEmpty() && !file.name.contains(q, ignoreCase = true)) {
                    return@filter false
                }
                if (applyMimeFilter && hasSpecificMimeFilter) {
                    matchesRequestedMime(file, requestedMimeTypes)
                } else {
                    true
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            if (hasSpecificMimeFilter) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = applyMimeFilter,
                        onClick = onToggleMimeFilter,
                        label = { Text(if (applyMimeFilter) "仅显示目标类型" else "显示全部类型") }
                    )
                    Text(
                        text = "${filtered.size} 项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(thickness = 0.5.dp)
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无符合条件的文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(filtered, key = { it.absolutePath }) { file ->
                        PickerFileRow(
                            file = file,
                            allowMultiple = allowMultiple,
                            isSelected = selectedPaths.contains(file.absolutePath),
                            onClick = { onToggleFile(file) }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun PickerStorageTreeView(
        roots: List<PickerRoot>,
        activeRoot: PickerRoot,
        currentDir: File,
        searchQuery: String,
        showHidden: Boolean,
        allowMultiple: Boolean,
        selectedPaths: Set<String>,
        hasSpecificMimeFilter: Boolean,
        applyMimeFilter: Boolean,
        requestedMimeTypes: List<String>,
        refreshNonce: Int,
        onSwitchRoot: (PickerRoot) -> Unit,
        onNavigateDir: (File) -> Unit,
        onToggleHidden: () -> Unit,
        onToggleMimeFilter: () -> Unit,
        onSelectFile: (File) -> Unit
    ) {
        val entries by produceState<List<File>>(
            initialValue = emptyList(),
            key1 = currentDir.absolutePath,
            key2 = Triple(searchQuery, showHidden, applyMimeFilter),
            key3 = refreshNonce
        ) {
            value = withContext(Dispatchers.IO) {
                val raw = runCatching { currentDir.listFiles() }.getOrNull()?.toList().orEmpty()
                val query = searchQuery.trim()
                val visible = raw.filter { file ->
                    if (!showHidden && file.name.startsWith(".")) return@filter false
                    if (query.isNotEmpty() && !file.name.contains(query, ignoreCase = true)) return@filter false
                    if (!file.isDirectory && applyMimeFilter && hasSpecificMimeFilter) {
                        matchesRequestedMime(file, requestedMimeTypes)
                    } else {
                        true
                    }
                }
                val dirs = visible.filter { it.isDirectory }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                val files = visible.filter { it.isFile }
                    .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
                dirs + files
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                roots.forEach { root ->
                    val selected = root.directory.absolutePath == activeRoot.directory.absolutePath
                    FilterChip(
                        selected = selected,
                        onClick = { onSwitchRoot(root) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (root.isPrimary) Icons.Filled.Smartphone else Icons.Filled.SdStorage,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(root.label) }
                    )
                }
                FilterChip(
                    selected = showHidden,
                    onClick = onToggleHidden,
                    label = { Text(if (showHidden) "隐藏文件: 开" else "隐藏文件: 关") }
                )
                if (hasSpecificMimeFilter) {
                    FilterChip(
                        selected = applyMimeFilter,
                        onClick = onToggleMimeFilter,
                        label = { Text(if (applyMimeFilter) "仅匹配类型" else "全部文件") }
                    )
                }
            }

            BreadcrumbBar(root = activeRoot, currentDir = currentDir, onNavigate = onNavigateDir)
            HorizontalDivider(thickness = 0.5.dp)

            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("此目录暂无可显示的文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(entries, key = { it.absolutePath }) { file ->
                        PickerFileRow(
                            file = file,
                            allowMultiple = allowMultiple,
                            isSelected = selectedPaths.contains(file.absolutePath),
                            onClick = {
                                if (file.isDirectory) {
                                    onNavigateDir(file)
                                } else {
                                    onSelectFile(file)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun BreadcrumbBar(
        root: PickerRoot,
        currentDir: File,
        onNavigate: (File) -> Unit
    ) {
        val segments = remember(root, currentDir.absolutePath) {
            val list = mutableListOf<Pair<String, File>>()
            val rootPath = root.directory.absolutePath
            list.add(root.label to root.directory)
            val currPath = currentDir.absolutePath
            if (currPath.startsWith(rootPath) && currPath.length > rootPath.length) {
                val rel = currPath.removePrefix(rootPath).trimStart(File.separatorChar)
                var acc = root.directory
                for (part in rel.split(File.separatorChar)) {
                    if (part.isNotEmpty()) {
                        acc = File(acc, part)
                        list.add(part to acc)
                    }
                }
            }
            list
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            segments.forEachIndexed { index, (name, dir) ->
                if (index > 0) {
                    Text(
                        text = " / ",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
                val isLast = index == segments.lastIndex
                Text(
                    text = name,
                    fontSize = 13.sp,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onNavigate(dir) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }

    @Composable
    private fun PickerFileRow(
        file: File,
        allowMultiple: Boolean,
        isSelected: Boolean,
        onClick: () -> Unit
    ) {
        val item = remember(file.absolutePath, file.lastModified(), file.length()) {
            FileItem(
                path = file.absolutePath,
                name = file.name,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isDirectory) 0L else file.length(),
                lastModified = file.lastModified()
            )
        }
        val dateText = remember(file.lastModified()) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(file.lastModified()))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surface
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (file.isDirectory) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                GmyUnifiedFileThumbnail(file = item, size = 40.dp)
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val subtitle = if (file.isDirectory) {
                    dateText
                } else {
                    "${formatReadableBytes(file.length())} · $dateText"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (allowMultiple && !file.isDirectory) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() }
                )
            }
        }
    }

    private fun loadRecentFiles(ctx: Context, limit: Int): List<File> {
        val seen = LinkedHashMap<String, File>()
        val primaryDir = Environment.getExternalStorageDirectory()
        for (rel in listOf("Documents", "Download", "我的文档", "我的文件", "DCIM/Screenshots")) {
            val dir = File(primaryDir, rel)
            if (dir.isDirectory) {
                collectFilesFromDir(dir, maxDepth = 3, seen = seen)
            }
        }
        queryMediaStoreFiles(ctx, limit = limit * 2).forEach { file ->
            if (!isJunkOrHiddenFile(file)) {
                seen.putIfAbsent(canonicalOrAbs(file), file)
            }
        }
        return seen.values
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(limit)
    }

    private fun loadCategoryFiles(ctx: Context, categoryId: String, limit: Int): List<File> {
        val allowedExts = when (categoryId) {
            "doc" -> DOC_EXTENSIONS
            "image" -> StorageCategory.IMAGE.extensions
            "video" -> StorageCategory.VIDEO.extensions
            "audio" -> StorageCategory.AUDIO.extensions
            "archive" -> StorageCategory.ARCHIVE.extensions
            "apk" -> StorageCategory.APK.extensions
            else -> emptySet()
        }
        if (allowedExts.isEmpty()) return emptyList()

        val seen = LinkedHashMap<String, File>()
        val primaryDir = Environment.getExternalStorageDirectory()
        val directDirs = if (categoryId == "doc") {
            listOf("Documents", "Download", "我的文档", "我的文件", "Download/WeiXin", "Download/QQ", "Tencent/QQfile_recv")
        } else {
            listOf("Documents", "Download", "DCIM/Screenshots", "Pictures/Screenshots")
        }
        for (rel in directDirs) {
            val dir = File(primaryDir, rel)
            if (dir.isDirectory) {
                collectFilesFromDir(dir, maxDepth = 3, seen = seen) { f ->
                    f.extension.lowercase() in allowedExts
                }
            }
        }
        queryMediaStoreFiles(ctx, limit = 1000).forEach { file ->
            if (!isJunkOrHiddenFile(file) && file.extension.lowercase() in allowedExts) {
                seen.putIfAbsent(canonicalOrAbs(file), file)
            }
        }
        return seen.values
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
            .take(limit)
    }

    private fun loadQuickAccessFiles(quickId: String, limit: Int): List<File> {
        val primaryDir = Environment.getExternalStorageDirectory()
        val relDirs = when (quickId) {
            "download" -> listOf("Download")
            "weixin" -> listOf(
                "Download/WeiXin", "Pictures/WeiXin", "DCIM/WeiXin", "Movies/WeiXin",
                "Android/data/com.tencent.mm/MicroMsg/Download", "Android/data/com.tencent.mm/MicroMsg/WeiXin"
            )
            "qq" -> listOf(
                "Download/QQ", "Pictures/QQ", "Movies/QQ", "Tencent/QQfile_recv", "Tencent/QQ_Images",
                "Android/data/com.tencent.mobileqq/Tencent/QQfile_recv"
            )
            "screenshots" -> listOf("DCIM/Screenshots", "Pictures/Screenshots")
            "bluetooth" -> listOf("bluetooth", "Download/bluetooth")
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
                        seen.putIfAbsent(canonicalOrAbs(child), child)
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
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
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

    private fun isJunkOrHiddenFile(file: File): Boolean {
        if (file.name.startsWith(".")) return true
        val pathLower = file.absolutePath.lowercase()
        return pathLower.contains("/.gmy_trash") ||
            pathLower.contains("/.gmy_vault") ||
            pathLower.contains("/.thumbnails") ||
            pathLower.contains("/cache/") ||
            (pathLower.contains("/android/data/") && pathLower.contains("/cache"))
    }

    private fun canonicalOrAbs(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

    private fun checkStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            runCatching { context.startActivity(intent) }.onFailure {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
        }
    }

    private fun loadPickerRoots(context: Context): List<PickerRoot> {
        val result = mutableListOf<PickerRoot>()
        val seen = HashSet<String>()
        val primary = Environment.getExternalStorageDirectory()
        seen.add(primary.absolutePath)
        result.add(PickerRoot(label = "手机存储", directory = primary, isPrimary = true))

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = runCatching { storageManager?.storageVolumes }.getOrNull().orEmpty()
        for (volume in volumes) {
            if (!volume.isRemovable || volume.state != Environment.MEDIA_MOUNTED) continue
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                volume.directory
            } else {
                runCatching {
                    volume.javaClass.getMethod("getPathFile").invoke(volume) as? File
                }.getOrNull()
            }
            if (dir != null && dir.exists() && seen.add(dir.absolutePath)) {
                val label = runCatching { volume.getDescription(context) }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "外部存储"
                result.add(PickerRoot(label = label, directory = dir, isPrimary = false))
            }
        }
        return result
    }

    private fun matchesRequestedMime(file: File, requestedMimeTypes: List<String>): Boolean {
        val ext = file.extension.lowercase()
        val fileMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
        for (pattern in requestedMimeTypes) {
            if (pattern == "*/*") return true
            if (pattern.endsWith("/*")) {
                val prefix = pattern.removeSuffix("*")
                if (fileMime.startsWith(prefix, ignoreCase = true)) return true
            } else if (fileMime.equals(pattern, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    companion object {
        private val DOC_EXTENSIONS = StorageCategory.DOCUMENT.extensions + setOf(
            "markdown", "log", "wps", "et", "dps", "rtf", "html", "htm",
            "kt", "java", "py", "c", "cpp", "js", "ts", "sh", "yaml", "yml", "ini", "conf"
        )
    }
}

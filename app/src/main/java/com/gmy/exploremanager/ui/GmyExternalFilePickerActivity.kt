package com.gmy.exploremanager.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.BuildConfig
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyExploreTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 第三方应用通过 ACTION_GET_CONTENT / ACTION_PICK 调起的文件选择器 Activity。
 * 采用 standard 启动模式（不复用 singleTask 的 MainActivity），确保 setResult() 可靠回传给调用方。
 */
class GmyExternalFilePickerActivity : ComponentActivity() {

    private data class PickerRoot(
        val label: String,
        val directory: File,
        val isPrimary: Boolean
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
        var activeRoot by remember { mutableStateOf(roots.first()) }
        var currentDir by remember { mutableStateOf(activeRoot.directory) }
        var searchVisible by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }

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

        val entries by produceState<List<File>>(
            initialValue = emptyList(),
            key1 = currentDir.absolutePath,
            key2 = searchQuery,
            key3 = Pair(applyMimeFilter, refreshNonce)
        ) {
            value = withContext(Dispatchers.IO) {
                val raw = runCatching { currentDir.listFiles() }.getOrNull()?.toList().orEmpty()
                val query = searchQuery.trim()
                raw.asSequence()
                    .filter { file ->
                        if (query.isNotEmpty() && !file.name.contains(query, ignoreCase = true)) {
                            return@filter false
                        }
                        if (!file.isDirectory && applyMimeFilter && hasSpecificMimeFilter) {
                            matchesRequestedMime(file, requestedMimeTypes)
                        } else {
                            true
                        }
                    }
                    .sortedWith(
                        compareByDescending<File> { it.isDirectory }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    )
                    .toList()
            }
        }

        BackHandler {
            val rootPath = activeRoot.directory.absolutePath
            val currPath = currentDir.absolutePath
            if (searchVisible) {
                searchVisible = false
                searchQuery = ""
            } else if (currPath != rootPath && currentDir.parentFile != null) {
                currentDir = currentDir.parentFile!!
            } else {
                onCancel()
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = {
                            val rootPath = activeRoot.directory.absolutePath
                            if (currentDir.absolutePath != rootPath && currentDir.parentFile != null) {
                                currentDir = currentDir.parentFile!!
                            } else {
                                onCancel()
                            }
                        }) {
                            Icon(
                                imageVector = if (currentDir.absolutePath == activeRoot.directory.absolutePath) {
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
                                placeholder = { Text("搜索当前目录...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = if (allowMultiple) "选择多个文件" else "选择文件",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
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

                // 存储根切换与 MIME 过滤栏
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
                            onClick = {
                                activeRoot = root
                                currentDir = root.directory
                            },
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

                    if (hasSpecificMimeFilter) {
                        FilterChip(
                            selected = applyMimeFilter,
                            onClick = { applyMimeFilter = !applyMimeFilter },
                            label = { Text(if (applyMimeFilter) "仅匹配类型" else "全部文件") }
                        )
                    }
                }

                // 面包屑路径条
                BreadcrumbBar(
                    root = activeRoot,
                    currentDir = currentDir,
                    onNavigate = { target -> currentDir = target }
                )

                HorizontalDivider(thickness = 0.5.dp)

                if (entries.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "此目录暂无可显示的文件",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(entries, key = { it.absolutePath }) { file ->
                            val isSelected = selectedPaths.contains(file.absolutePath)
                            PickerFileRow(
                                file = file,
                                allowMultiple = allowMultiple,
                                isSelected = isSelected,
                                onClick = {
                                    if (file.isDirectory) {
                                        currentDir = file
                                    } else if (allowMultiple) {
                                        val next = LinkedHashSet(selectedPaths)
                                        if (!next.add(file.absolutePath)) {
                                            next.remove(file.absolutePath)
                                        }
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
        result.add(PickerRoot(label = "内部存储", directory = primary, isPrimary = true))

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
}

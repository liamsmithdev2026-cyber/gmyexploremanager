package com.gmy.exploremanager.feature.localsend

import android.content.Context
import android.database.Cursor
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.FolderWithAppBadge
import com.gmy.exploremanager.ui.GmyUnifiedFileThumbnail
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LocalSendPickerMode {
    NONE,
    FILES,
    MEDIA,
    ARCHIVES,
    FOLDERS,
    APPS
}

private enum class AppSortOrder { NAME, SIZE_DESC }

/**
 * 1:1 复刻截图的「应用 (APK)」全屏选择器：
 * - 顶部栏：← + "应用 (APK)" + ⋮ 菜单（显示系统应用 / 排序方式 / 系统选择）
 * - 柔和圆角搜索输入框
 * - 统计与开关行：左侧 "X 个应用"，右侧 "多选应用" Switch 开关
 * - 列表项：真实应用图标（带柔和圆角底板）+ 应用名 + "大小 • 版本号" + 包名
 * - 关闭多选开关时点按即直接抽取 APK 加入发送队列；开启多选时支持勾选多个后一键确认添加
 */
@Composable
fun LocalSendAppApkPickerScreen(
    onBack: () -> Unit,
    onConfirmApks: (List<File>) -> Unit,
    onFallbackSystemPicker: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalGmyPalette.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var includeSystemApps by remember { mutableStateOf(false) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var sortOrder by remember { mutableStateOf(AppSortOrder.NAME) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(true) }
    var isStaging by remember { mutableStateOf(false) }
    val selectedPkgs = remember { mutableStateListOf<String>() }

    BackHandler(onBack = onBack)

    LaunchedEffect(includeSystemApps) {
        isLoadingApps = true
        installedApps = withContext(Dispatchers.IO) {
            loadInstalledAppsList(context, includeSystemApps)
        }
        isLoadingApps = false
    }

    val filteredApps = remember(installedApps, searchQuery, sortOrder) {
        val q = searchQuery.trim()
        val matched = if (q.isEmpty()) installedApps else installedApps.filter {
            it.appName.contains(q, ignoreCase = true) ||
                it.packageName.contains(q, ignoreCase = true)
        }
        when (sortOrder) {
            AppSortOrder.NAME -> matched.sortedBy { it.appName.lowercase(Locale.getDefault()) }
            AppSortOrder.SIZE_DESC -> matched.sortedByDescending { it.sizeBytes }
        }
    }

    fun stageAndReturn(chosen: List<InstalledAppEntry>) {
        if (chosen.isEmpty() || isStaging) return
        scope.launch {
            isStaging = true
            val staged = withContext(Dispatchers.IO) {
                val stagedDir = File(context.cacheDir, "localsend_apks").apply { mkdirs() }
                val outList = mutableListOf<File>()
                for (app in chosen) {
                    val safeLabel = app.appName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { app.packageName }
                    val dest = File(stagedDir, "${safeLabel}_v${app.versionName}.apk")
                    val copied = runCatching {
                        if (!dest.exists() || dest.length() != app.apkFile.length()) {
                            app.apkFile.inputStream().use { input ->
                                dest.outputStream().use { output -> input.copyTo(output) }
                            }
                        }
                        if (dest.exists()) dest else null
                    }.getOrNull()
                    if (copied != null) {
                        outList.add(copied)
                    } else if (app.apkFile.exists()) {
                        outList.add(app.apkFile)
                    }
                }
                outList
            }
            isStaging = false
            onConfirmApks(staged)
        }
    }

    val searchBoxBg = if (palette.isDark) GmyColors.SurfaceElevated else Color(0xFFD0E1EE)
    val iconTileBg = if (palette.isDark) GmyColors.SurfaceCard else Color(0xFFDEE9F4)

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = GmyColors.TextPrimary
                    )
                }
                Text(
                    text = "应用 (APK)",
                    color = GmyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp)
                )
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多选项",
                            tint = GmyColors.TextPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = GmyColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("显示系统应用", color = GmyColors.TextPrimary) },
                            trailingIcon = {
                                if (includeSystemApps) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = GmyColors.AmberGold)
                                }
                            },
                            onClick = {
                                includeSystemApps = !includeSystemApps
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("按名称排序", color = GmyColors.TextPrimary) },
                            trailingIcon = {
                                if (sortOrder == AppSortOrder.NAME) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = GmyColors.AmberGold)
                                }
                            },
                            onClick = {
                                sortOrder = AppSortOrder.NAME
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("按安装包体积降序", color = GmyColors.TextPrimary) },
                            trailingIcon = {
                                if (sortOrder == AppSortOrder.SIZE_DESC) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = GmyColors.AmberGold)
                                }
                            },
                            onClick = {
                                sortOrder = AppSortOrder.SIZE_DESC
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("从本地浏览 APK...", color = GmyColors.TextSecondary) },
                            onClick = {
                                showMoreMenu = false
                                onFallbackSystemPicker()
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (multiSelectMode && selectedPkgs.isNotEmpty()) {
                Surface(
                    color = GmyColors.SurfaceDark,
                    tonalElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已选择 ${selectedPkgs.size} 个应用",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Button(
                            onClick = {
                                val chosen = installedApps.filter { it.packageName in selectedPkgs }
                                stageAndReturn(chosen)
                            },
                            enabled = !isStaging,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GmyColors.AmberGold,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            if (isStaging) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.Black
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("添加发送 (${selectedPkgs.size})", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 1. 圆角搜索框（1:1 复刻截图）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(searchBoxBg)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = GmyColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "搜索应用名称或包名",
                                color = GmyColors.TextSecondary,
                                fontSize = 15.sp
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = GmyColors.TextPrimary, fontSize = 15.sp),
                            cursorBrush = SolidColor(GmyColors.AmberGold),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "清空",
                                tint = GmyColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // 2. 应用计数 + 多选应用 Switch（1:1 复刻截图）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${filteredApps.size} 个应用",
                    color = GmyColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.clickable {
                        multiSelectMode = !multiSelectMode
                        if (!multiSelectMode) selectedPkgs.clear()
                    }
                ) {
                    Text(
                        text = "多选应用",
                        color = GmyColors.TextPrimary,
                        fontSize = 14.sp
                    )
                    Switch(
                        checked = multiSelectMode,
                        onCheckedChange = {
                            multiSelectMode = it
                            if (!it) selectedPkgs.clear()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = GmyColors.AmberGold,
                            uncheckedThumbColor = GmyColors.TextSecondary,
                            uncheckedTrackColor = GmyColors.SurfaceElevated
                        )
                    )
                }
            }

            if (isLoadingApps) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = GmyColors.AmberGold)
                }
            } else if (filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "未找到匹配的应用",
                        color = GmyColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isChecked = app.packageName in selectedPkgs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isChecked) GmyColors.AmberGoldDim else Color.Transparent)
                                .clickable {
                                    if (multiSelectMode) {
                                        if (isChecked) selectedPkgs.remove(app.packageName)
                                        else selectedPkgs.add(app.packageName)
                                    } else {
                                        stageAndReturn(listOf(app))
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // 应用图标底板容器（匹配截图柔和圆角方块 + 居中真实应用图标）
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(iconTileBg),
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = app.iconBitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = app.appName,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Android,
                                        contentDescription = null,
                                        tint = GmyColors.EmeraldGreen,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${formatReadableBytes(app.sizeBytes)} • v${app.versionName}",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    color = GmyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (multiSelectMode) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = {
                                        if (it) selectedPkgs.add(app.packageName)
                                        else selectedPkgs.remove(app.packageName)
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = GmyColors.AmberGold,
                                        checkmarkColor = Color.Black,
                                        uncheckedColor = GmyColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 跨设备服务 ->「文件」专属应用内多选器（默认直接展示本应用内索引的文档/压缩包/安装包/全部文件，不跳转到手机自带文件管理根目录）
 */
@Composable
fun LocalSendDocumentFilePickerScreen(
    allIndexedFiles: List<FileItem>,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onConfirmFiles: (List<File>) -> Unit,
    onFallbackSystemPicker: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) } // 0=文档, 1=压缩包, 2=安装包, 3=全部
    var searchQuery by remember { mutableStateOf("") }
    var showMoreMenu by remember { mutableStateOf(false) }
    var sourceFiles by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    BackHandler(onBack = onBack)

    LaunchedEffect(allIndexedFiles) {
        isLoading = true
        sourceFiles = withContext(Dispatchers.IO) {
            if (allIndexedFiles.isNotEmpty()) {
                allIndexedFiles.filter { !it.isDirectory && File(it.path).exists() }
            } else {
                quickScanCommonDocuments(context)
            }
        }
        isLoading = false
    }

    val displayedFiles = remember(sourceFiles, activeTab, searchQuery) {
        val docExts = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "rtf")
        val zipExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        val apkExts = setOf("apk", "apks", "xapk")
        val tabFiltered = when (activeTab) {
            0 -> sourceFiles.filter {
                it.category == StorageCategory.DOCUMENT || it.extension.lowercase() in docExts
            }
            1 -> sourceFiles.filter {
                it.extension.lowercase() in zipExts
            }
            2 -> sourceFiles.filter {
                it.extension.lowercase() in apkExts
            }
            else -> sourceFiles
        }
        val q = searchQuery.trim()
        val queried = if (q.isEmpty()) tabFiltered else tabFiltered.filter {
            it.name.contains(q, ignoreCase = true)
        }
        queried.sortedByDescending { it.lastModified }.take(400)
    }

    val tabs = listOf("文档", "压缩包", "安装包", "全部")
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text(
                    text = "选择文件 (应用内文档库)",
                    color = GmyColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = GmyColors.TextPrimary)
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = GmyColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("调用系统文件选择器...", color = GmyColors.TextSecondary) },
                            onClick = {
                                showMoreMenu = false
                                onFallbackSystemPicker()
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = GmyColors.SurfaceDark,
                tonalElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedPaths.isEmpty()) "点击勾选要发送的文件" else "已选 ${selectedPaths.size} 个文件",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = {
                            val chosen = selectedPaths.map { File(it) }.filter { it.exists() }
                            onConfirmFiles(chosen)
                        },
                        enabled = selectedPaths.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GmyColors.AmberGold,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("确认添加 (${selectedPaths.size})", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 搜索框
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索文件名（如 PDF、报告、压缩包）...", color = GmyColors.TextSecondary, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GmyColors.TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GmyColors.AmberGold,
                    unfocusedBorderColor = GmyColors.DividerSubtle,
                    focusedTextColor = GmyColors.TextPrimary,
                    unfocusedTextColor = GmyColors.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            // 分类 Tab
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Surface(
                        color = if (selected) GmyColors.AmberGold else GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.clickable { activeTab = idx }
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.Black else GmyColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GmyColors.AmberGold)
                }
            } else if (displayedFiles.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("当前分类暂无匹配文件", color = GmyColors.TextSecondary, fontSize = 14.sp)
                        TextButton(onClick = { activeTab = 3 }) {
                            Text("查看「全部」文件", color = GmyColors.AmberGold)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(displayedFiles, key = { it.path }) { item ->
                        val isSel = item.path in selectedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) GmyColors.AmberGoldDim else GmyColors.SurfaceDark)
                                .clickable {
                                    if (isSel) selectedPaths.remove(item.path) else selectedPaths.add(item.path)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GmyUnifiedFileThumbnail(file = item)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatReadableBytes(item.sizeBytes)} · ${fmt.format(Date(item.lastModified))}",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                            Checkbox(
                                checked = isSel,
                                onCheckedChange = {
                                    if (it) selectedPaths.add(item.path) else selectedPaths.remove(item.path)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = GmyColors.AmberGold,
                                    checkmarkColor = Color.Black,
                                    uncheckedColor = GmyColors.TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 跨设备服务 ->「媒体」专属应用内选择器（图片 / 视频网格 + 音频列表，完全留在应用内不跳转系统根目录）
 */
@Composable
fun LocalSendMediaPickerScreen(
    allIndexedFiles: List<FileItem>,
    onBack: () -> Unit,
    onConfirmMedia: (List<File>) -> Unit,
    onFallbackSystemPicker: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) } // 0=图片, 1=视频, 2=音频
    var mediaPool by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    BackHandler(onBack = onBack)

    LaunchedEffect(allIndexedFiles) {
        isLoading = true
        mediaPool = withContext(Dispatchers.IO) {
            val fromIndex = allIndexedFiles.filter {
                !it.isDirectory &&
                    (it.category == StorageCategory.IMAGE ||
                        it.category == StorageCategory.VIDEO ||
                        it.category == StorageCategory.AUDIO) &&
                    File(it.path).exists()
            }
            if (fromIndex.isNotEmpty()) fromIndex else queryMediaStoreFallback(context)
        }
        isLoading = false
    }

    val filteredMedia = remember(mediaPool, activeTab) {
        val cat = when (activeTab) {
            0 -> StorageCategory.IMAGE
            1 -> StorageCategory.VIDEO
            else -> StorageCategory.AUDIO
        }
        mediaPool.filter { it.category == cat }
            .sortedByDescending { it.lastModified }
            .take(500)
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Text(
                    text = "选择媒体",
                    color = GmyColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = GmyColors.TextPrimary)
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = GmyColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("调用系统媒体库...", color = GmyColors.TextSecondary) },
                            onClick = {
                                showMoreMenu = false
                                onFallbackSystemPicker()
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = GmyColors.SurfaceDark,
                tonalElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedPaths.isEmpty()) "点选图片、视频或音频" else "已选 ${selectedPaths.size} 个媒体项",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = {
                            val chosen = selectedPaths.map { File(it) }.filter { it.exists() }
                            onConfirmMedia(chosen)
                        },
                        enabled = selectedPaths.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GmyColors.AmberGold,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("确认添加 (${selectedPaths.size})", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("图片", "视频", "音频").forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Surface(
                        color = if (selected) GmyColors.AmberGold else GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.clickable { activeTab = idx }
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.Black else GmyColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GmyColors.AmberGold)
                }
            } else if (filteredMedia.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("当前分类暂无媒体文件", color = GmyColors.TextSecondary, fontSize = 14.sp)
                }
            } else if (activeTab == 2) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredMedia, key = { it.path }) { item ->
                        val isSel = item.path in selectedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) GmyColors.AmberGoldDim else GmyColors.SurfaceDark)
                                .clickable {
                                    if (isSel) selectedPaths.remove(item.path) else selectedPaths.add(item.path)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GmyUnifiedFileThumbnail(file = item)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = GmyColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatReadableBytes(item.sizeBytes), color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                            Checkbox(
                                checked = isSel,
                                onCheckedChange = {
                                    if (it) selectedPaths.add(item.path) else selectedPaths.remove(item.path)
                                },
                                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black)
                            )
                        }
                    }
                }
            } else {
                val rows = remember(filteredMedia) { filteredMedia.chunked(4) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(rows.size) { rowIndex ->
                        val rowItems = rows[rowIndex]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            rowItems.forEach { media ->
                                val isSel = media.path in selectedPaths
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .background(GmyColors.SurfaceElevated)
                                        .clickable {
                                            if (isSel) selectedPaths.remove(media.path) else selectedPaths.add(media.path)
                                        }
                                ) {
                                    val thumbReq = remember(media.path) {
                                        ImageRequest.Builder(context)
                                            .data(File(media.path))
                                            .size(220, 220)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = thumbReq,
                                        contentDescription = media.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (activeTab == 1) {
                                        Icon(
                                            imageVector = Icons.Default.PlayCircleOutline,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.9f),
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .size(26.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (isSel) GmyColors.AmberGold else Color.Black.copy(alpha = 0.45f))
                                            .border(1.2.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSel) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.Black,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(4 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 跨设备服务 ->「文件夹」专属应用内目录浏览器（取代手机自带根目录管理器，直接浏览内部存储、多选文件夹或文件加入发送队列）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LocalSendFolderTreePickerScreen(
    engine: LocalSendProtocolEngine,
    onBack: () -> Unit,
    onConfirmSelection: (List<File>) -> Unit,
    onFallbackSystemTreePicker: () -> Unit
) {
    val rootDir = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(rootDir) }
    var entries by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }
    val folderMode by engine.folderSendMode.collectAsState()

    BackHandler {
        if (currentDir.absolutePath != rootDir.absolutePath) {
            currentDir = currentDir.parentFile ?: rootDir
        } else {
            onBack()
        }
    }

    LaunchedEffect(currentDir) {
        entries = withContext(Dispatchers.IO) {
            val raw = currentDir.listFiles()?.toList().orEmpty()
            val showHidden = GmyAppSettings.showHiddenFiles
            raw.filter { showHidden || !it.name.startsWith(".") }
                .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase(Locale.getDefault()) })
                .map { f ->
                    FileItem(
                        name = f.name,
                        path = f.absolutePath,
                        extension = if (f.isDirectory) "" else f.extension.lowercase(Locale.getDefault()),
                        sizeBytes = if (f.isDirectory) 0L else f.length(),
                        lastModified = f.lastModified(),
                        isDirectory = f.isDirectory,
                        category = StorageCategory.OTHER
                    )
                }
        }
    }

    val shortcuts = remember {
        listOf(
            "内部存储" to rootDir,
            "Download" to File(rootDir, "Download"),
            "Documents" to File(rootDir, "Documents"),
            "Pictures" to File(rootDir, "Pictures"),
            "DCIM" to File(rootDir, "DCIM"),
            "Movies" to File(rootDir, "Movies"),
            "Music" to File(rootDir, "Music")
        ).filter { it.second.exists() && it.second.isDirectory }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (currentDir.absolutePath != rootDir.absolutePath) {
                        currentDir = currentDir.parentFile ?: rootDir
                    } else {
                        onBack()
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (currentDir.absolutePath == rootDir.absolutePath) "手机存储文件夹" else currentDir.name,
                        color = GmyColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = currentDir.absolutePath,
                        color = GmyColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = GmyColors.TextPrimary)
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = GmyColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("全选当前目录", color = GmyColors.TextPrimary) },
                            onClick = {
                                entries.forEach { e -> if (e.path !in selectedPaths) selectedPaths.add(e.path) }
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("调用系统目录选择器...", color = GmyColors.TextSecondary) },
                            onClick = {
                                showMoreMenu = false
                                onFallbackSystemTreePicker()
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = GmyColors.SurfaceDark,
                tonalElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "发送模式：${if (folderMode == FolderSendMode.AUTO_ZIP_ARCHIVE) "自动打包 ZIP" else "保留目录结构"}",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "切换模式",
                            color = GmyColors.AmberGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                val next = if (folderMode == FolderSendMode.RECURSIVE_RELATIVE_PATHS) {
                                    FolderSendMode.AUTO_ZIP_ARCHIVE
                                } else {
                                    FolderSendMode.RECURSIVE_RELATIVE_PATHS
                                }
                                engine.setFolderSendMode(next)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "点击目录名可进入，勾选右侧选框即可添加",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val chosen = selectedPaths.map { File(it) }.filter { it.exists() }
                                onConfirmSelection(chosen)
                            },
                            enabled = selectedPaths.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GmyColors.AmberGold,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text("确认添加 (${selectedPaths.size})", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 常用目录快捷跳转条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                shortcuts.forEach { (label, dir) ->
                    val isCurrent = currentDir.absolutePath == dir.absolutePath
                    Surface(
                        color = if (isCurrent) GmyColors.AmberGold else GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.clickable { currentDir = dir }
                    ) {
                        Text(
                            text = label,
                            color = if (isCurrent) Color.Black else GmyColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("此目录为空", color = GmyColors.TextSecondary, fontSize = 14.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(entries, key = { it.path }) { item ->
                        val isSel = item.path in selectedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) GmyColors.AmberGoldDim else GmyColors.SurfaceDark)
                                .clickable {
                                    if (item.isDirectory) {
                                        currentDir = File(item.path)
                                    } else {
                                        if (isSel) selectedPaths.remove(item.path) else selectedPaths.add(item.path)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (item.isDirectory) {
                                FolderWithAppBadge(
                                    folderName = item.name,
                                    fullPath = item.path,
                                    size = GmyAppSettings.fileIconSizeDp.dp
                                )
                            } else {
                                GmyUnifiedFileThumbnail(file = item)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.isDirectory) "文件夹 · 点此进入 / 右侧勾选发送" else formatReadableBytes(item.sizeBytes),
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Checkbox(
                                checked = isSel,
                                onCheckedChange = {
                                    if (it) selectedPaths.add(item.path) else selectedPaths.remove(item.path)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = GmyColors.AmberGold,
                                    checkmarkColor = Color.Black,
                                    uncheckedColor = GmyColors.TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun quickScanCommonDocuments(context: Context): List<FileItem> {
    val root = Environment.getExternalStorageDirectory()
    val dirs = listOf(
        File(root, "Download"),
        File(root, "Documents"),
        File(root, "Android/data/com.tencent.mobileqq/Tencent/QQfile_recv"),
        File(root, "Android/data/com.tencent.mm/MicroMsg/Download")
    ).filter { it.exists() && it.isDirectory }
    val out = mutableListOf<FileItem>()
    val seen = HashSet<String>()
    for (d in dirs) {
        d.walkTopDown().maxDepth(3).filter { it.isFile && !it.name.startsWith(".") }.take(150).forEach { f ->
            if (seen.add(f.absolutePath)) {
                val ext = f.extension.lowercase(Locale.getDefault())
                val cat = when (ext) {
                    "apk", "apks", "xapk" -> StorageCategory.APK
                    "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz" -> StorageCategory.ARCHIVE
                    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md" -> StorageCategory.DOCUMENT
                    else -> StorageCategory.OTHER
                }
                out.add(
                    FileItem(
                        name = f.name,
                        path = f.absolutePath,
                        extension = ext,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        isDirectory = false,
                        category = cat
                    )
                )
            }
        }
    }
    return out
}

private fun queryMediaStoreFallback(context: Context): List<FileItem> {
    val result = mutableListOf<FileItem>()
    val seen = HashSet<String>()
    val cr = context.contentResolver
    val projection = arrayOf(
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_MODIFIED
    )
    fun queryUri(uri: android.net.Uri, category: StorageCategory, limit: Int) {
        val cursor: Cursor? = runCatching {
            cr.query(uri, projection, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
        }.getOrNull()
        cursor?.use { c ->
            val pathIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
            val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            var count = 0
            while (c.moveToNext() && count < limit) {
                val path = if (pathIdx >= 0) c.getString(pathIdx) else null
                if (path.isNullOrBlank() || !seen.add(path)) continue
                val f = File(path)
                if (!f.exists() || !f.isFile) continue
                val name = (if (nameIdx >= 0) c.getString(nameIdx) else null) ?: f.name
                val size = if (sizeIdx >= 0) c.getLong(sizeIdx).coerceAtLeast(f.length()) else f.length()
                val modMs = if (modIdx >= 0) c.getLong(modIdx) * 1000L else f.lastModified()
                result.add(
                    FileItem(
                        name = name,
                        path = path,
                        extension = f.extension.lowercase(Locale.getDefault()),
                        sizeBytes = size,
                        lastModified = modMs.coerceAtLeast(f.lastModified()),
                        isDirectory = false,
                        category = category
                    )
                )
                count++
            }
        }
    }
    queryUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, StorageCategory.IMAGE, 250)
    queryUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, StorageCategory.VIDEO, 150)
    queryUri(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, StorageCategory.AUDIO, 120)
    return result
}

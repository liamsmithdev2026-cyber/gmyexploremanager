package com.gmy.exploremanager.feature.viewer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.opendocument.core.DocumentType
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * 基于 OpenDocument.droid (`odr-core-android`) 引擎的原生离线 Office / ODF 全能阅读与编辑界面。
 *
 * 支持全部 Word / Excel / PowerPoint / ODT / ODS / ODP / ODG / RTF / iWork / CSV表格：
 * - 高保真版式与图表还原
 * - 多工作表标签切换 + 超大表格智能内存保护提示
 * - 实时全文搜索与上下处定位
 * - 深色护眼模式实时切换
 * - 所见即所得编辑（撤销/重做/加粗/斜体/下划线/删除线/字色/高亮/填充/字号/对齐/表格行列增删/幻灯片增删移与文本框）并原子回写原文件
 * - PPT 全屏演示放映模式
 * - 加密文档密码输入解密
 * - 系统打印与第三方应用打开
 */
@Composable
fun OpenDocumentOfficeViewerScreen(
    fileItem: FileItem,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit,
    onSwitchCsvToSource: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fileObj = remember(fileItem.path) { File(fileItem.path) }
    val ext = remember(fileItem.path) {
        fileItem.extension.lowercase().ifBlank { fileItem.name.substringAfterLast('.', "").lowercase() }
    }
    val prefs = remember { context.getSharedPreferences("gmy_odr_office_prefs", Context.MODE_PRIVATE) }

    val systemDark = isSystemInDarkTheme()
    val themeMode = GmyAppSettings.themeMode
    val nightEyeCareMode = when (themeMode) {
        GmyThemeMode.SYSTEM -> systemDark
        GmyThemeMode.DARK -> true
        GmyThemeMode.LIGHT -> false
    }

    var pagingEnabled by remember(fileItem.path) { mutableStateOf(prefs.getBoolean("paging_enabled", true)) }
    var singlePageMode by remember(fileItem.path) { mutableStateOf(false) }
    var textScale by remember(fileItem.path) { mutableFloatStateOf(prefs.getFloat("text_scale", 1.0f)) }
    var pageSupportsTextScale by remember(fileItem.path) { mutableStateOf(false) }
    var password by remember(fileItem.path) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(fileItem.path) { mutableIntStateOf(0) }

    var loadState by remember(fileItem.path) { mutableStateOf<OdrLoadResult?>(null) }
    var isLoading by remember(fileItem.path) { mutableStateOf(true) }
    var isWebViewCommitted by remember(fileItem.path) { mutableStateOf(false) }
    var webViewGeneration by remember(fileItem.path) { mutableIntStateOf(0) }
    var autoRecoveredOnce by remember(fileItem.path) { mutableStateOf(false) }
    var pendingRestorePlace by remember(fileItem.path) { mutableStateOf<String?>(null) }
    var selectedViewIndex by remember(fileItem.path) { mutableIntStateOf(0) }
    var pageErrorMessage by remember(fileItem.path) { mutableStateOf<String?>(null) }

    var pageViewRef by remember(fileItem.path) { mutableStateOf<OdrPageWebView?>(null) }
    var isImmersiveFullscreen by remember(fileItem.path) { mutableStateOf(false) }
    var isPresenting by remember(fileItem.path) { mutableStateOf(false) }
    var viewerBanner by remember(fileItem.path) { mutableStateOf<String?>(null) }
    var showMoreSheet by remember(fileItem.path) { mutableStateOf(false) }

    // 搜索状态
    var showSearchBar by remember(fileItem.path) { mutableStateOf(false) }
    var searchQuery by remember(fileItem.path) { mutableStateOf("") }
    var searchCount by remember(fileItem.path) { mutableIntStateOf(0) }
    var searchCurrent by remember(fileItem.path) { mutableIntStateOf(-1) }

    // 编辑状态
    var isEditMode by remember(fileItem.path) { mutableStateOf(false) }
    var isSavingEdits by remember(fileItem.path) { mutableStateOf(false) }
    var editsDirty by remember(fileItem.path) { mutableStateOf(false) }
    var canUndo by remember(fileItem.path) { mutableStateOf(false) }
    var canRedo by remember(fileItem.path) { mutableStateOf(false) }
    var selectionStyle by remember(fileItem.path) { mutableStateOf(JSONObject()) }
    var showDiscardDialog by remember(fileItem.path) { mutableStateOf(false) }
    var pendingExitAfterEdit by remember(fileItem.path) { mutableStateOf(false) }
    var slideLayoutChoices by remember(fileItem.path) { mutableStateOf<List<String>?>(null) }
    var activeColorPickerTarget by remember(fileItem.path) { mutableStateOf<String?>(null) }

    // 密码弹窗状态
    var showPasswordDialog by remember(fileItem.path) { mutableStateOf(false) }
    var wrongPasswordFlag by remember(fileItem.path) { mutableStateOf(false) }

    val loadedDoc = (loadState as? OdrLoadResult.Success)?.document
    val activeView = loadedDoc?.views?.getOrNull(selectedViewIndex) ?: loadedDoc?.views?.firstOrNull()

    // 加载/重新翻译文档
    LaunchedEffect(fileItem.path, password, pagingEnabled, singlePageMode, reloadNonce) {
        GmyTextEditorSessionManager.isMinimized = false
        isLoading = true
        isWebViewCommitted = false
        pageErrorMessage = null
        val savedPlace = pageViewRef?.place ?: prefs.getString("place_${fileItem.path}", null)
        pendingRestorePlace = savedPlace
        pageViewRef?.expectNewPage()

        val result = withContext(Dispatchers.IO) {
            OpenDocumentOfficeEngine.loadDocument(
                context = context,
                sourceFile = fileObj,
                password = password,
                paging = pagingEnabled,
                singlePage = singlePageMode,
                textScale = textScale
            )
        }

        loadState = result
        isLoading = false

        when (result) {
            is OdrLoadResult.Success -> {
                showPasswordDialog = false
                wrongPasswordFlag = false
                val doc = result.document
                val safeIdx = selectedViewIndex.coerceIn(0, (doc.views.size - 1).coerceAtLeast(0))
                selectedViewIndex = safeIdx
                doc.views.getOrNull(safeIdx)?.sheetCut?.let { cut ->
                    viewerBanner = "表格较大，已智能渲染前 ${cut.renderedRows} 行 × ${cut.renderedColumns} 列（总计 ${cut.contentRows} 行）"
                }
            }
            is OdrLoadResult.PasswordRequired -> {
                wrongPasswordFlag = result.wrongPassword
                showPasswordDialog = true
            }
            is OdrLoadResult.Undecryptable -> {
                showPasswordDialog = false
                pageErrorMessage = result.message
            }
            is OdrLoadResult.Error -> {
                showPasswordDialog = false
                pageErrorMessage = result.message
            }
        }
    }

    // 安全兜底 + 假死自愈：若 WebView 首帧迟迟未提交，先自动重建一次 WebView，避免任何极端情况黑屏卡死
    LaunchedEffect(activeView?.url, isLoading, webViewGeneration) {
        if (!isLoading && activeView != null && !isWebViewCommitted && pageErrorMessage == null) {
            delay(3500L)
            if (!isWebViewCommitted && pageErrorMessage == null) {
                if (!autoRecoveredOnce) {
                    autoRecoveredOnce = true
                    webViewGeneration++
                } else {
                    isWebViewCommitted = true
                }
            }
        }
    }

    // 生命周期联动：切后台 / 锁屏解锁回到文档时主动唤醒 WebView 渲染管线，杜绝 GPU 纹理丢失黑屏
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, pageViewRef, activeView?.url) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> pageViewRef?.resumeFromLifecycle(activeView?.url)
                Lifecycle.Event.ON_PAUSE -> pageViewRef?.pauseFromLifecycle()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 同步夜间模式到 WebView（无需重新翻译）
    LaunchedEffect(nightEyeCareMode, loadedDoc, pageViewRef) {
        val doc = loadedDoc ?: return@LaunchedEffect
        pageViewRef?.setDarkeningAllowed(nightEyeCareMode && doc.supportsDarkening)
    }

    // 退出时保存阅读位置并清理服务缓存
    DisposableEffect(fileItem.path) {
        onDispose {
            pageViewRef?.place?.let { p ->
                prefs.edit().putString("place_${fileItem.path}", p).apply()
            }
        }
    }

    fun performSaveEdits(exitAfterSave: Boolean = false) {
        val doc = loadedDoc ?: return
        val pv = pageViewRef ?: return
        if (isSavingEdits) return
        isSavingEdits = true
        pv.requestEditPayload { payload ->
            if (payload.isNullOrBlank()) {
                isSavingEdits = false
                viewerBanner = "当前没有待保存的修改"
                if (exitAfterSave) {
                    isEditMode = false
                    pv.setEditing(doc.editingKind, false)
                    onBack()
                }
                return@requestEditPayload
            }
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    OpenDocumentOfficeEngine.saveEdits(
                        context = context,
                        sourceFile = fileObj,
                        password = password,
                        kind = doc.editingKind,
                        payload = payload
                    )
                }
                isSavingEdits = false
                res.onSuccess {
                    editsDirty = false
                    canUndo = false
                    canRedo = false
                    viewerBanner = "已保存修改至原文件"
                    if (exitAfterSave) {
                        isEditMode = false
                        pv.setEditing(doc.editingKind, false)
                        onBack()
                    } else {
                        isEditMode = false
                        pv.setEditing(doc.editingKind, false)
                        reloadNonce++
                    }
                }.onFailure { err ->
                    viewerBanner = "保存失败：${err.message ?: "未知错误"}"
                }
            }
        }
    }

    fun handleBackAction() {
        when {
            isPresenting -> {
                isPresenting = false
                pageViewRef?.presenting = false
            }
            showSearchBar -> {
                showSearchBar = false
                searchQuery = ""
                pageViewRef?.resetSearch()
            }
            isEditMode && editsDirty -> {
                pendingExitAfterEdit = true
                showDiscardDialog = true
            }
            isEditMode -> {
                isEditMode = false
                loadedDoc?.let { pageViewRef?.setEditing(it.editingKind, false) }
            }
            else -> onBack()
        }
    }

    BackHandler { handleBackAction() }

    fun triggerMinimizeOfficeDoc() {
        val sub = when {
            loadedDoc == null -> ext.uppercase()
            loadedDoc.views.size > 1 -> activeView?.name ?: "工作表 ${selectedViewIndex + 1}"
            loadedDoc.documentType == DocumentType.PRESENTATION -> "演示文稿"
            loadedDoc.documentType == DocumentType.SPREADSHEET -> "电子表格"
            else -> "Office 文档"
        }
        scope.launch {
            val previewText = withContext(Dispatchers.IO) {
                OpenDocumentOfficeEngine.extractSearchableText(fileObj)?.take(600)
            }.orEmpty().ifBlank { "${fileItem.name}\n（由 OpenDocument.droid 引擎渲染）" }

            GmyTextEditorSessionManager.minimizeAnyDocumentOrMedia(
                fileItem = fileItem,
                subtitle = sub,
                snippet = previewText.take(320),
                pages = listOf(previewText),
                initialPageIndex = 0,
                pdfBitmap = null,
                openAsFloatingWindow = true
            )
            onBack()
        }
    }

    fun startSystemPrint() {
        val pv = pageViewRef ?: return
        showMoreSheet = false
        viewerBanner = "正在准备打印页面..."
        pv.preparePrint { finished ->
            val printMgr = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            if (printMgr != null) {
                val jobName = fileItem.name.substringBeforeLast('.')
                val adapter = pv.createPrintDocumentAdapter(jobName)
                runCatching {
                    printMgr.print(jobName, adapter, PrintAttributes.Builder().build())
                }
            }
            finished()
        }
    }

    val topBarThemeColor = when {
        ext in OpenDocumentOfficeEngine.WORD_LIKE_EXTENSIONS ->
            if (nightEyeCareMode) Color(0xFF154388) else Color(0xFF1565C0)
        ext in OpenDocumentOfficeEngine.EXCEL_LIKE_EXTENSIONS ->
            if (nightEyeCareMode) Color(0xFF165B36) else Color(0xFF217346)
        ext in OpenDocumentOfficeEngine.PPT_LIKE_EXTENSIONS ->
            if (nightEyeCareMode) Color(0xFF8F2E14) else Color(0xFFD24726)
        else -> if (nightEyeCareMode) Color(0xFF0F4C5C) else Color(0xFF0F766E)
    }

    val bgColor = if (nightEyeCareMode) Color(0xFF121418) else Color(0xFFEBEEF2)

    Scaffold(
        containerColor = bgColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AnimatedVisibility(
                visible = !isImmersiveFullscreen && !isPresenting,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(modifier = Modifier.background(topBarThemeColor)) {
                    if (isEditMode && loadedDoc != null) {
                        // 编辑模式顶栏：退出编辑 / 撤销 / 重做 / 保存
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                if (editsDirty) {
                                    pendingExitAfterEdit = false
                                    showDiscardDialog = true
                                } else {
                                    isEditMode = false
                                    pageViewRef?.setEditing(loadedDoc.editingKind, false)
                                }
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "退出编辑", tint = Color.White)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (editsDirty) "编辑中 · 未保存" else "编辑模式",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = fileItem.name,
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                enabled = canUndo && !isSavingEdits,
                                onClick = { pageViewRef?.undo() }
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "撤销",
                                    tint = if (canUndo) Color.White else Color.White.copy(alpha = 0.35f)
                                )
                            }
                            IconButton(
                                enabled = canRedo && !isSavingEdits,
                                onClick = { pageViewRef?.redo() }
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Redo,
                                    contentDescription = "重做",
                                    tint = if (canRedo) Color.White else Color.White.copy(alpha = 0.35f)
                                )
                            }
                            if (isSavingEdits) {
                                CircularProgressIndicator(
                                    color = Color(0xFFFFD54F),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp)
                                        .size(20.dp)
                                )
                            } else {
                                TextButton(
                                    enabled = editsDirty,
                                    onClick = { performSaveEdits(exitAfterSave = false) }
                                ) {
                                    Text(
                                        text = "保存",
                                        color = if (editsDirty) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.45f),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }

                        // 编辑格式工具条（加粗/斜体/下划线/删除线/字色/高亮或单元格填充/字号/对齐 + 表格行列 / 幻灯片工具）
                        OdrFormattingToolbar(
                            editingKind = loadedDoc.editingKind,
                            selectionStyle = selectionStyle,
                            nightMode = nightEyeCareMode,
                            onToggleStyle = { prop -> pageViewRef?.toggleStyle(prop) },
                            onFormat = { obj -> pageViewRef?.formatStyle(obj) },
                            onPickColor = { key -> activeColorPickerTarget = key },
                            onEditStructure = { fn, where -> pageViewRef?.editStructure(fn, where) },
                            onAddSlide = {
                                pageViewRef?.slideLayouts { layouts ->
                                    when (layouts.size) {
                                        0 -> viewerBanner = "该演示文稿暂不支持新增幻灯片"
                                        1 -> pageViewRef?.insertSlide(0)
                                        else -> slideLayoutChoices = layouts
                                    }
                                }
                            },
                            onRemoveSlide = {
                                pageViewRef?.removeSlide { removed ->
                                    if (!removed) viewerBanner = "至少需保留 1 张幻灯片"
                                }
                            },
                            onMoveSlide = { delta -> pageViewRef?.moveSlide(delta) },
                            onInsertTextBox = { pageViewRef?.insertTextBox() }
                        )
                    } else {
                        // 阅读模式顶栏
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { handleBackAction() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fileItem.name,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val detailInfo = buildString {
                                    append(formatReadableBytes(fileItem.sizeBytes))
                                    append(" · ")
                                    append(ext.uppercase())
                                    if (loadedDoc != null && loadedDoc.views.size > 1) {
                                        append(" · ${loadedDoc.views.size} 个工作表")
                                    }
                                }
                                Text(
                                    text = detailInfo,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (onSwitchCsvToSource != null) {
                                TextButton(onClick = onSwitchCsvToSource) {
                                    Text("源码编辑", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            if (loadedDoc?.editingKind?.isEditable == true) {
                                IconButton(onClick = {
                                    isEditMode = true
                                    pageViewRef?.setEditing(loadedDoc.editingKind, true)
                                    viewerBanner = "已进入编辑模式，点击文字或单元格即可直接修改"
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑文档", tint = Color.White)
                                }
                            }

                            IconButton(onClick = {
                                showSearchBar = !showSearchBar
                                if (!showSearchBar) {
                                    searchQuery = ""
                                    searchCount = 0
                                    searchCurrent = -1
                                    pageViewRef?.resetSearch()
                                }
                            }) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = "全文搜索",
                                    tint = if (showSearchBar) Color(0xFFFFD54F) else Color.White
                                )
                            }

                            IconButton(onClick = {
                                val next = if (nightEyeCareMode) GmyThemeMode.LIGHT else GmyThemeMode.DARK
                                GmyAppSettings.updateThemeMode(next)
                                viewerBanner = if (next == GmyThemeMode.DARK) "显示模式：深色护眼模式" else "显示模式：浅色模式"
                            }) {
                                Icon(
                                    imageVector = if (nightEyeCareMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                                    contentDescription = "白天/黑夜模式",
                                    tint = Color(0xFFFFD54F)
                                )
                            }

                            IconButton(onClick = { showMoreSheet = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = Color.White)
                            }
                        }
                    }

                    // 站内搜索栏（直连 odr.search / odr.searchNext / odr.searchPrevious）
                    if (showSearchBar && !isEditMode) {
                        Surface(
                            color = if (nightEyeCareMode) Color(0xFF1E222B) else Color.White,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { q ->
                                            searchQuery = q
                                            if (q.isBlank()) {
                                                searchCount = 0
                                                searchCurrent = -1
                                                pageViewRef?.resetSearch()
                                            } else {
                                                pageViewRef?.search(q)
                                            }
                                        },
                                        placeholder = {
                                            Text("在文档中搜索关键词...", color = GmyColors.TextSecondary, fontSize = 13.sp)
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        enabled = searchCount > 0,
                                        onClick = { pageViewRef?.searchNext(searchQuery, forward = false) }
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上一处", tint = topBarThemeColor)
                                    }
                                    IconButton(
                                        enabled = searchCount > 0,
                                        onClick = { pageViewRef?.searchNext(searchQuery, forward = true) }
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下一处", tint = topBarThemeColor)
                                    }
                                    IconButton(onClick = {
                                        searchQuery = ""
                                        searchCount = 0
                                        searchCurrent = -1
                                        showSearchBar = false
                                        pageViewRef?.resetSearch()
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = "关闭搜索", tint = GmyColors.TextSecondary)
                                    }
                                }
                                if (searchQuery.isNotBlank()) {
                                    val hitLabel = if (searchCount > 0) {
                                        val cur = if (searchCurrent >= 0) "${searchCurrent + 1}/$searchCount" else "0/$searchCount"
                                        "共找到 $searchCount 处匹配 · 当前 $cur"
                                    } else {
                                        "未找到匹配内容"
                                    }
                                    Text(
                                        text = hitLabel,
                                        color = if (searchCount > 0) topBarThemeColor else Color(0xFFEF4444),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 多工作表切换条（Excel / ODS / Numbers）
                if (loadedDoc != null && loadedDoc.views.size > 1 && !isPresenting) {
                    Surface(
                        color = if (nightEyeCareMode) Color(0xFF1B1F27) else Color(0xFFF1F5F9),
                        tonalElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            loadedDoc.views.forEachIndexed { idx, view ->
                                val selected = selectedViewIndex == idx
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (selectedViewIndex != idx) {
                                            isWebViewCommitted = false
                                            pendingRestorePlace = null
                                            selectedViewIndex = idx
                                            view.sheetCut?.let { cut ->
                                                viewerBanner = "工作表「${view.name}」已渲染 ${cut.renderedRows}/${cut.contentRows} 行"
                                            }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = view.name,
                                            color = if (selected) Color.White else if (nightEyeCareMode) Color(0xFFD1D5DB) else Color(0xFF1F2937),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = topBarThemeColor,
                                        containerColor = if (nightEyeCareMode) Color(0xFF262B36) else Color.White
                                    )
                                )
                            }
                        }
                    }
                }

                // 底部快捷工具栏（非沉浸、非放映、非编辑时显示）
                AnimatedVisibility(
                    visible = !isImmersiveFullscreen && !isPresenting && !isEditMode,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    val bottomBg = if (nightEyeCareMode) Color(0xFF1A1D24) else Color.White
                    val bottomFg = if (nightEyeCareMode) Color.White else Color(0xFF1F2329)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = if (nightEyeCareMode) Color(0xFF2C313C) else Color(0xFFE2E8F0))
                        Surface(color = bottomBg) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp, horizontal = 6.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val act = context as? Activity
                                OdrBottomToolBtn("旋转屏幕", Icons.Default.ScreenRotation, false, bottomFg, topBarThemeColor) {
                                    if (act != null) {
                                        act.requestedOrientation =
                                            if (act.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                            } else {
                                                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                            }
                                    }
                                }

                                if (loadedDoc?.documentType == DocumentType.PRESENTATION) {
                                    OdrBottomToolBtn("演示放映", Icons.Default.Slideshow, false, bottomFg, topBarThemeColor) {
                                        isPresenting = true
                                        pageViewRef?.presenting = true
                                    }
                                } else if (loadedDoc?.documentType == DocumentType.TEXT) {
                                    OdrBottomToolBtn(
                                        label = if (pagingEnabled) "分页排版" else "适应手机",
                                        icon = if (pagingEnabled) Icons.Default.Article else Icons.Default.PhoneAndroid,
                                        highlight = pagingEnabled,
                                        normalTint = bottomFg,
                                        activeTint = topBarThemeColor
                                    ) {
                                        pagingEnabled = !pagingEnabled
                                        prefs.edit().putBoolean("paging_enabled", pagingEnabled).apply()
                                        viewerBanner = if (pagingEnabled) "已切换：分页纸张排版" else "已切换：手机流畅重排"
                                    }
                                }

                                OdrBottomToolBtn(
                                    label = if (singlePageMode) "单页翻页" else "连续滚动",
                                    icon = if (singlePageMode) Icons.Default.AutoStories else Icons.Default.ViewStream,
                                    highlight = singlePageMode,
                                    normalTint = bottomFg,
                                    activeTint = topBarThemeColor
                                ) {
                                    singlePageMode = !singlePageMode
                                    viewerBanner = if (singlePageMode) "已切换：单页翻页（点击左右边缘翻页）" else "已切换：连续上下滚动"
                                }

                                OdrBottomToolBtn("小小模式", Icons.Default.PictureInPictureAlt, false, bottomFg, topBarThemeColor) {
                                    triggerMinimizeOfficeDoc()
                                }

                                OdrBottomToolBtn("分享", Icons.Default.Share, false, bottomFg, topBarThemeColor) {
                                    onShareViaLocalSend(fileItem)
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 原生 OdrPageWebView 容器（带 key 自动重建防黑屏 + update 确定性加载 URL）
            key(fileItem.path, webViewGeneration) {
                AndroidView(
                    factory = { ctx ->
                        OdrPageWebView(ctx).apply {
                            setBackgroundColor(if (nightEyeCareMode) 0xFF121418.toInt() else 0xFFEBEEF2.toInt())
                            hostCallbacks = object : OdrPageWebView.HostCallbacks {
                                override fun onPageCommitted() {
                                    isWebViewCommitted = true
                                }

                                override fun onPageFailed(reason: String) {
                                    isWebViewCommitted = true
                                    pageErrorMessage = reason
                                }

                                override fun onRendererGone() {
                                    // WebView 渲染进程意外被系统回收时自动无缝重建，彻底杜绝黑屏
                                    isWebViewCommitted = false
                                    webViewGeneration++
                                }

                                override fun onSearchChanged(count: Int, current: Int, complete: Boolean) {
                                    searchCount = count
                                    searchCurrent = current
                                }

                                override fun onEditChanged(dirty: Boolean, undo: Boolean, redo: Boolean) {
                                    editsDirty = dirty
                                    canUndo = undo
                                    canRedo = redo
                                }

                                override fun onEditRefused(reason: String) {
                                    viewerBanner = when (reason) {
                                        "readOnly" -> "该区域为只读，无法编辑"
                                        "formula" -> "该单元格为公式，暂不支持直接修改"
                                        "formulaInvalid" -> "输入的公式格式无效"
                                        "shapes" -> "图形对象暂不支持直接编辑"
                                        "lastSlide" -> "至少保留 1 张幻灯片"
                                        else -> "当前位置暂不支持该编辑操作"
                                    }
                                }

                                override fun onSelectionStyleChanged(style: JSONObject) {
                                    selectionStyle = style
                                }

                                override fun onTextScaleKnown(scale: Float?) {
                                    pageSupportsTextScale = scale != null
                                    if (scale != null) textScale = scale
                                }

                                override fun onSlideShowEnded() {
                                    isPresenting = false
                                    presenting = false
                                }

                                override fun onCellsStale(count: Int) {
                                    if (count > 0) {
                                        viewerBanner = "已修改单元格，保存后将重新计算 $count 个关联公式"
                                    }
                                }

                                override fun onSingleTapToggleChrome() {
                                    if (!isEditMode && !isPresenting) {
                                        isImmersiveFullscreen = !isImmersiveFullscreen
                                    }
                                }
                            }
                            pageViewRef = this
                        }
                    },
                    update = { pv ->
                        val doc = loadedDoc
                        val view = activeView
                        val allowDark = nightEyeCareMode && (doc?.supportsDarkening ?: false)
                        pv.setDarkeningAllowed(allowDark)
                        if (doc != null && view != null) {
                            pv.turnsPages = doc.singlePage
                            if (!pv.isCurrentlyShowing(view.url)) {
                                pv.restorePlace(pendingRestorePlace)
                                pendingRestorePlace = null
                                pv.loadUrl(view.url)
                            }
                        }
                    },
                    onRelease = { pv ->
                        pv.destroy()
                        if (pageViewRef === pv) pageViewRef = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 加载遮罩（在文档翻译完成且 WebView 首帧提交前保持柔和背景遮罩，杜绝未绘制黑屏闪现）
            if ((isLoading || (!isWebViewCommitted && loadedDoc != null)) && pageErrorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = topBarThemeColor)
                        Text(
                            text = "OpenDocument 原生引擎渲染中...",
                            color = if (nightEyeCareMode) Color(0xFFE5E7EB) else Color(0xFF334155),
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // 错误提示卡片
            pageErrorMessage?.let { errMsg ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = GmyColors.AmberGold,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = errMsg,
                                color = GmyColors.TextPrimary,
                                fontSize = 14.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { reloadNonce++ }) {
                                    Text("重试")
                                }
                                Button(
                                    onClick = { openWithExternalApp(context, fileObj) },
                                    colors = ButtonDefaults.buttonColors(containerColor = topBarThemeColor)
                                ) {
                                    Text("用其他应用打开", color = Color.White)
                                }
                            }
                        }
                    }
                }
            }

            // PPT 全屏演示控制浮条
            if (isPresenting) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { pageViewRef?.turnPage(-1) }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "上一页", tint = Color.White)
                    }
                    TextButton(onClick = {
                        isPresenting = false
                        pageViewRef?.presenting = false
                    }) {
                        Text("退出演示", color = Color(0xFFFFD54F), fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = { pageViewRef?.turnPage(1) }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "下一页", tint = Color.White)
                    }
                }
            }

            // 顶部/底部轻量通知胶囊
            viewerBanner?.let { msg ->
                LaunchedEffect(msg) {
                    delay(2400L)
                    viewerBanner = null
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp, start = 16.dp, end = 16.dp)
                ) {
                    Surface(color = Color(0xDD1E293B), shape = RoundedCornerShape(18.dp)) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }

    // 更多设置底部抽屉
    if (showMoreSheet) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable { showMoreSheet = false },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = topBarThemeColor, modifier = Modifier.size(32.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                fileItem.name,
                                color = GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${formatReadableBytes(fileItem.sizeBytes)} · OpenDocument.droid 原生引擎",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = { showMoreSheet = false }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextSecondary)
                        }
                    }

                    if (pageSupportsTextScale || loadedDoc?.documentType == DocumentType.TEXT) {
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("正文字号缩放", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text("${(textScale * 100).toInt()}%", color = GmyColors.AmberGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = textScale,
                                    onValueChange = { v ->
                                        val snapped = (v * 10f).toInt() / 10f
                                        textScale = snapped
                                        pageViewRef?.setTextScale(snapped)
                                    },
                                    onValueChangeFinished = {
                                        prefs.edit().putFloat("text_scale", textScale).apply()
                                    },
                                    valueRange = 0.7f..2.0f
                                )
                            }
                        }
                    }

                    Surface(
                        color = GmyColors.SurfaceDark,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            if (loadedDoc?.editingKind?.isEditable == true && !isEditMode) {
                                OdrMoreMenuRow("进入所见即所得编辑", Icons.Default.Edit) {
                                    showMoreSheet = false
                                    isEditMode = true
                                    pageViewRef?.setEditing(loadedDoc.editingKind, true)
                                }
                            } else if (loadedDoc?.editingKind == OdrEditingKind.ENCRYPTED) {
                                OdrMoreMenuRow("加密文档为只读预览（保护原密码）", Icons.Default.Lock) {
                                    showMoreSheet = false
                                }
                            }
                            OdrMoreMenuRow("打印 / 导出为 PDF", Icons.Default.Print) {
                                startSystemPrint()
                            }
                            OdrMoreMenuRow("重新加载排版", Icons.Default.Refresh) {
                                showMoreSheet = false
                                reloadNonce++
                            }
                            OdrMoreMenuRow("用其他应用打开", Icons.Default.OpenInNew) {
                                showMoreSheet = false
                                openWithExternalApp(context, fileObj)
                            }
                        }
                    }
                }
            }
        }
    }

    // 加密文档密码输入弹窗
    if (showPasswordDialog) {
        var pwInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showPasswordDialog = false
                if (loadedDoc == null) onBack()
            },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("需要密码解锁文档", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (wrongPasswordFlag) "密码错误，请重新输入：" else "该 Office/ODF 文档受密码保护，请输入密码以解密查看：",
                        color = if (wrongPasswordFlag) Color(0xFFEF4444) else GmyColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = pwInput,
                        onValueChange = { pwInput = it },
                        label = { Text("文档密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pwInput.isNotEmpty(),
                    onClick = {
                        showPasswordDialog = false
                        password = pwInput
                        reloadNonce++
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = topBarThemeColor)
                ) {
                    Text("解锁", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPasswordDialog = false
                    if (loadedDoc == null) onBack()
                }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 未保存修改确认弹窗
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("保留文档修改？", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("当前文档有尚未保存的编辑内容，是否立即写回原文件？", color = GmyColors.TextSecondary, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        performSaveEdits(exitAfterSave = pendingExitAfterEdit)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = topBarThemeColor)
                ) {
                    Text("保存并退出", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    editsDirty = false
                    isEditMode = false
                    loadedDoc?.let { pageViewRef?.setEditing(it.editingKind, false) }
                    if (pendingExitAfterEdit) {
                        onBack()
                    } else {
                        reloadNonce++
                    }
                }) {
                    Text("放弃修改", color = Color(0xFFEF4444))
                }
            }
        )
    }

    // 幻灯片版式选择弹窗
    slideLayoutChoices?.let { layouts ->
        AlertDialog(
            onDismissRequest = { slideLayoutChoices = null },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("选择新幻灯片版式", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    layouts.forEachIndexed { idx, name ->
                        Surface(
                            color = GmyColors.SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    slideLayoutChoices = null
                                    pageViewRef?.insertSlide(idx)
                                }
                        ) {
                            Text(
                                text = name.ifBlank { "版式 ${idx + 1}" },
                                color = GmyColors.TextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { slideLayoutChoices = null }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 颜色选择弹窗（字色 / 高亮 / 单元格背景）
    activeColorPickerTarget?.let { key ->
        val title = when (key) {
            "color" -> "选择文字颜色"
            "backgroundColor" -> "选择单元格填充色"
            else -> "选择荧光高亮色"
        }
        val swatches = listOf(
            "#000000", "#374151", "#DC2626", "#EA580C", "#D97706",
            "#16A34A", "#0284C7", "#2563EB", "#7C3AED", "#DB2777",
            "#FEF08A", "#BBF7D0", "#BFDBFE", "#FBCFE8", "#FFFFFF"
        )
        AlertDialog(
            onDismissRequest = { activeColorPickerTarget = null },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text(title, color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.chunked(5).forEach { rowHex ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            rowHex.forEach { hex ->
                                val col = Color(android.graphics.Color.parseColor(hex))
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(col)
                                        .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape)
                                        .clickable {
                                            activeColorPickerTarget = null
                                            pageViewRef?.formatStyle(JSONObject().put(key, hex))
                                        }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (key != "color") {
                    TextButton(onClick = {
                        activeColorPickerTarget = null
                        pageViewRef?.formatStyle(JSONObject().put(key, JSONObject.NULL))
                    }) {
                        Text("清除颜色", color = GmyColors.AmberGold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { activeColorPickerTarget = null }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun OdrFormattingToolbar(
    editingKind: OdrEditingKind,
    selectionStyle: JSONObject,
    nightMode: Boolean,
    onToggleStyle: (String) -> Unit,
    onFormat: (JSONObject) -> Unit,
    onPickColor: (String) -> Unit,
    onEditStructure: (String, String?) -> Unit,
    onAddSlide: () -> Unit,
    onRemoveSlide: () -> Unit,
    onMoveSlide: (Int) -> Unit,
    onInsertTextBox: () -> Unit
) {
    val barBg = if (nightMode) Color(0xFF1A1E26) else Color(0xFFF8FAFC)
    val fg = if (nightMode) Color(0xFFE5E7EB) else Color(0xFF1E293B)
    val activeBg = Color(0xFF3B82F6).copy(alpha = 0.22f)
    val activeFg = if (nightMode) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    val groundKey = if (editingKind == OdrEditingKind.SHEET) "backgroundColor" else "highlightColor"
    val fontSizes = remember { listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 36, 48) }
    val currentSizePt = selectionStyle.optString("size", "").removeSuffix("pt").toFloatOrNull()
    val align = selectionStyle.optString("align", "").takeIf { !selectionStyle.isNull("align") }

    Surface(color = barBg, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FormatIconBtn(Icons.Default.FormatBold, "加粗", selectionStyle.optBoolean("bold"), fg, activeFg, activeBg) {
                onToggleStyle("bold")
            }
            FormatIconBtn(Icons.Default.FormatItalic, "斜体", selectionStyle.optBoolean("italic"), fg, activeFg, activeBg) {
                onToggleStyle("italic")
            }
            FormatIconBtn(Icons.Default.FormatUnderlined, "下划线", selectionStyle.optBoolean("underline"), fg, activeFg, activeBg) {
                onToggleStyle("underline")
            }
            FormatIconBtn(Icons.Default.FormatStrikethrough, "删除线", selectionStyle.optBoolean("strikethrough"), fg, activeFg, activeBg) {
                onToggleStyle("strikethrough")
            }
            FormatIconBtn(Icons.Default.FormatColorText, "文字颜色", false, fg, activeFg, activeBg) {
                onPickColor("color")
            }
            FormatIconBtn(
                if (editingKind == OdrEditingKind.SHEET) Icons.Default.FormatColorFill else Icons.Default.BorderColor,
                if (editingKind == OdrEditingKind.SHEET) "填充色" else "高亮",
                !selectionStyle.isNull(groundKey),
                fg,
                activeFg,
                activeBg
            ) {
                onPickColor(groundKey)
            }

            // 字号加减步进
            FormatIconBtn(Icons.Default.TextDecrease, "缩小字号", false, fg, activeFg, activeBg) {
                val cur = currentSizePt ?: 12f
                val prev = fontSizes.lastOrNull { it < cur } ?: fontSizes.first()
                onFormat(JSONObject().put("size", "${prev}pt"))
            }
            if (currentSizePt != null) {
                Text(
                    text = "${currentSizePt.toInt()}",
                    color = fg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
            FormatIconBtn(Icons.Default.TextIncrease, "增大字号", false, fg, activeFg, activeBg) {
                val cur = currentSizePt ?: 12f
                val next = fontSizes.firstOrNull { it > cur } ?: fontSizes.last()
                onFormat(JSONObject().put("size", "${next}pt"))
            }

            // 对齐方式
            FormatIconBtn(Icons.AutoMirrored.Filled.FormatAlignLeft, "左对齐", align == "left", fg, activeFg, activeBg) {
                onFormat(JSONObject().put("align", "left"))
            }
            FormatIconBtn(Icons.Default.FormatAlignCenter, "居中", align == "center", fg, activeFg, activeBg) {
                onFormat(JSONObject().put("align", "center"))
            }
            FormatIconBtn(Icons.AutoMirrored.Filled.FormatAlignRight, "右对齐", align == "right", fg, activeFg, activeBg) {
                onFormat(JSONObject().put("align", "right"))
            }
            if (editingKind != OdrEditingKind.SHEET) {
                FormatIconBtn(Icons.Default.FormatAlignJustify, "两端对齐", align == "justify", fg, activeFg, activeBg) {
                    onFormat(JSONObject().put("align", "justify"))
                }
            }

            // 电子表格行列结构编辑
            if (editingKind == OdrEditingKind.SHEET) {
                FormatTextChip("+行", fg) { onEditStructure("insertRows", "after") }
                FormatTextChip("-行", fg) { onEditStructure("deleteRows", null) }
                FormatTextChip("+列", fg) { onEditStructure("insertColumns", "after") }
                FormatTextChip("-列", fg) { onEditStructure("deleteColumns", null) }
            }

            // 幻灯片编辑工具
            if (editingKind == OdrEditingKind.PRESENTATION) {
                FormatTextChip("+页", fg) { onAddSlide() }
                FormatTextChip("-页", fg) { onRemoveSlide() }
                FormatTextChip("前移", fg) { onMoveSlide(-1) }
                FormatTextChip("后移", fg) { onMoveSlide(1) }
                FormatTextChip("+文本框", fg) { onInsertTextBox() }
            }
        }
    }
}

@Composable
private fun FormatIconBtn(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    fg: Color,
    activeFg: Color,
    activeBg: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) activeBg else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) activeFg else fg,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun FormatTextChip(label: String, fg: Color, onClick: () -> Unit) {
    Surface(
        color = fg.copy(alpha = 0.08f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun OdrBottomToolBtn(
    label: String,
    icon: ImageVector,
    highlight: Boolean,
    normalTint: Color,
    activeTint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlight) activeTint else normalTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = if (highlight) activeTint else normalTint.copy(alpha = 0.78f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun OdrMoreMenuRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = title, tint = GmyColors.TextPrimary, modifier = Modifier.size(20.dp))
        Text(title, color = GmyColors.TextPrimary, fontSize = 14.sp)
    }
}

private fun openWithExternalApp(context: Context, fileObj: File) {
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", fileObj)
    }.getOrElse { android.net.Uri.fromFile(fileObj) }
    val mime = android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(fileObj.extension.lowercase())
        ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "用其他应用打开")) }
}

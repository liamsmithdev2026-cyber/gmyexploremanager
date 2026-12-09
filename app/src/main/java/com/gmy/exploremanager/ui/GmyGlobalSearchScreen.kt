package com.gmy.exploremanager.ui

import android.content.Context
import android.os.Environment
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.viewer.GmyTextEditorSessionManager
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class GlobalSearchTab(val label: String) {
    ALL("全部"),
    IMAGE("图片"),
    VIDEO("视频"),
    DOCUMENT("文档"),
    AUDIO("音频"),
    APK("安装包"),
    ARCHIVE("压缩包"),
    FOLDER("文件夹")
}

enum class GlobalSearchSort(val label: String) {
    DEFAULT("默认排序"),
    NAME("按名称"),
    TYPE("按类型"),
    SIZE_ASC("按大小升序"),
    SIZE_DESC("按大小降序"),
    TIME_ASC("按时间升序"),
    TIME_DESC("按时间降序")
}

enum class GlobalSearchTimeFilter(val label: String, val days: Long) {
    LAST_7_DAYS("7天内", 7L),
    LAST_30_DAYS("30天内", 30L)
}

/**
 * 持久化保存在 MainActivity 状态中的搜索上下文，使得：
 * 搜索 -> 点击文件夹进入 -> 按返回时，精准回到原搜索词、分类、排序与筛选状态。
 */
class GmyGlobalSearchSessionState {
    var query by mutableStateOf("")
    var selectedTab by mutableStateOf(GlobalSearchTab.ALL)
    var sortMode by mutableStateOf(GlobalSearchSort.DEFAULT)
    var timeFilter by mutableStateOf<GlobalSearchTimeFilter?>(null)
    var selectedSourceIds by mutableStateOf<Set<String>>(emptySet())
    var showFilterPanel by mutableStateOf(false)
}

object GmySearchHistoryStore {
    private const val PREFS_NAME = "gmy_global_search_history"
    private const val KEY_LIST = "history_items_v1"
    private const val SEP = "\n\u001F\n"

    fun load(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LIST, null) ?: return emptyList()
        return raw.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun record(context: Context, keyword: String): List<String> {
        val clean = keyword.trim()
        if (clean.isEmpty()) return load(context)
        val updated = (listOf(clean) + load(context).filterNot { it == clean }).take(20)
        save(context, updated)
        return updated
    }

    fun remove(context: Context, keyword: String): List<String> {
        val updated = load(context).filterNot { it == keyword }
        save(context, updated)
        return updated
    }

    fun clear(context: Context): List<String> {
        save(context, emptyList())
        return emptyList()
    }

    private fun save(context: Context, list: List<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, list.joinToString(SEP))
            .apply()
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun GmyGlobalSearchScreen(
    searchState: GmyGlobalSearchSessionState,
    allIndexedFiles: List<FileItem>,
    onCancel: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onOpenFolder: (File) -> Unit,
    onShareFiles: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    val showHidden = GmyAppSettings.showHiddenFiles
    val showHistoryEnabled = GmyAppSettings.showSearchHistory

    var historyItems by remember { mutableStateOf(GmySearchHistoryStore.load(context)) }
    var historyReplayTick by remember { mutableIntStateOf(0) }
    var showSortMenu by remember { mutableStateOf(false) }
    var isMultiSelectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 从「快捷访问」动态读取筛选来源（用户在快捷访问中固定/配置了什么，筛选来源就动态展示什么）
    var quickAccessSources by remember {
        mutableStateOf(
            QuickAccessRepository.loadEntries(context)
                .filter { it.isPinnedToHome }
                .ifEmpty { QuickAccessRepository.loadEntries(context) }
        )
    }
    LaunchedEffect(Unit) {
        val entries = withContext(Dispatchers.IO) {
            val all = QuickAccessRepository.loadEntries(context)
            all.filter { it.isPinnedToHome }.ifEmpty { all }
        }
        quickAccessSources = entries
        if (searchState.query.isBlank()) {
            delay(80L)
            runCatching { focusRequester.requestFocus() }
        }
    }

    // 异步扫描手机存储全部真实文件夹（包括空文件夹如 Android/1），使用目录缓存 + FileFilter 仅过滤目录，秒搜秒触发空状态动画
    var indexedDirs by remember(showHidden) {
        mutableStateOf(GmySearchDirectoryIndexCache.getCachedIfValid(showHidden) ?: emptyList())
    }
    var dirScanCompleted by remember(showHidden) {
        mutableStateOf(GmySearchDirectoryIndexCache.getCachedIfValid(showHidden) != null)
    }
    LaunchedEffect(showHidden) {
        val fresh = withContext(Dispatchers.IO) {
            scanStorageDirectoriesForSearch(showHiddenFiles = showHidden)
        }
        GmySearchDirectoryIndexCache.update(showHidden, fresh)
        indexedDirs = fresh
        dirScanCompleted = true
    }

    // 输入停顿自动记录搜索历史
    LaunchedEffect(searchState.query, showHistoryEnabled) {
        val q = searchState.query.trim()
        if (q.isNotEmpty() && showHistoryEnabled) {
            delay(900L)
            historyItems = GmySearchHistoryStore.record(context, q)
        }
    }

    val storageRootPath = remember { Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') }
    val activeSourcePrefixes = remember(searchState.selectedSourceIds, quickAccessSources) {
        if (searchState.selectedSourceIds.isEmpty()) {
            emptyList()
        } else {
            quickAccessSources
                .filter { it.id in searchState.selectedSourceIds }
                .flatMap { entry ->
                    entry.allActiveRelativePaths().map { rel ->
                        "$storageRootPath/${rel.trim().trimStart('/')}".lowercase(Locale.ROOT)
                    }
                }
                .distinct()
        }
    }

    val displayedResults = remember(
        searchState.query,
        searchState.selectedTab,
        searchState.sortMode,
        searchState.timeFilter,
        activeSourcePrefixes,
        allIndexedFiles,
        indexedDirs,
        showHidden
    ) {
        val q = searchState.query.trim()
        if (q.isEmpty()) return@remember emptyList()

        val minTimeMs = searchState.timeFilter?.let { tf ->
            System.currentTimeMillis() - tf.days * 24L * 3600_000L
        }

        val combined = when (searchState.selectedTab) {
            GlobalSearchTab.FOLDER -> indexedDirs
            GlobalSearchTab.ALL -> allIndexedFiles + indexedDirs
            else -> allIndexedFiles
        }

        val filtered = combined.asSequence()
            .filter { item ->
                if (!showHidden && (item.name.startsWith(".") || item.path.contains("/."))) {
                    return@filter false
                }
                if (!item.name.contains(q, ignoreCase = true)) return@filter false
                when (searchState.selectedTab) {
                    GlobalSearchTab.ALL -> true
                    GlobalSearchTab.FOLDER -> item.isDirectory
                    GlobalSearchTab.IMAGE -> !item.isDirectory && item.category == StorageCategory.IMAGE
                    GlobalSearchTab.VIDEO -> !item.isDirectory && item.category == StorageCategory.VIDEO
                    GlobalSearchTab.DOCUMENT -> !item.isDirectory && item.category == StorageCategory.DOCUMENT
                    GlobalSearchTab.AUDIO -> !item.isDirectory && item.category == StorageCategory.AUDIO
                    GlobalSearchTab.APK -> !item.isDirectory && item.category == StorageCategory.APK
                    GlobalSearchTab.ARCHIVE -> !item.isDirectory && item.category == StorageCategory.ARCHIVE
                }
            }
            .filter { item ->
                minTimeMs == null || item.lastModified >= minTimeMs
            }
            .filter { item ->
                if (activeSourcePrefixes.isEmpty()) {
                    true
                } else {
                    val lowerPath = item.path.lowercase(Locale.ROOT)
                    activeSourcePrefixes.any { pref -> lowerPath == pref || lowerPath.startsWith("$pref/") }
                }
            }
            .distinctBy { "${it.isDirectory}_${it.path}" }
            .toList()

        when (searchState.sortMode) {
            GlobalSearchSort.DEFAULT -> filtered.sortedWith(
                compareByDescending<FileItem> { it.isDirectory == (searchState.selectedTab == GlobalSearchTab.FOLDER) }
                    .thenBy { !it.name.startsWith(q, ignoreCase = true) }
                    .thenByDescending { it.lastModified }
            )
            GlobalSearchSort.NAME -> filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
            GlobalSearchSort.TYPE -> filtered.sortedWith(
                compareBy<FileItem> { !it.isDirectory }
                    .thenBy { it.extension.lowercase(Locale.ROOT) }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            GlobalSearchSort.SIZE_ASC -> filtered.sortedBy { if (it.isDirectory) -1L else it.sizeBytes }
            GlobalSearchSort.SIZE_DESC -> filtered.sortedByDescending { if (it.isDirectory) -1L else it.sizeBytes }
            GlobalSearchSort.TIME_ASC -> filtered.sortedBy { it.lastModified }
            GlobalSearchSort.TIME_DESC -> filtered.sortedByDescending { it.lastModified }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. 顶部搜索输入框 + 右侧「取消」按钮（完全对标截图 1/2）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = GmyColors.SurfaceDark,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = GmyColors.TextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchState.query.isEmpty()) {
                                Text(
                                    text = "搜索",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 15.sp
                                )
                            }
                            BasicTextField(
                                value = searchState.query,
                                onValueChange = {
                                    searchState.query = it
                                    if (it.isBlank()) {
                                        isMultiSelectMode = false
                                        selectedPaths = emptySet()
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = GmyColors.TextPrimary,
                                    fontSize = 15.sp
                                ),
                                cursorBrush = SolidColor(GmyColors.AmberGold),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        val clean = searchState.query.trim()
                                        if (clean.isNotEmpty() && showHistoryEnabled) {
                                            historyItems = GmySearchHistoryStore.record(context, clean)
                                        }
                                        keyboardController?.hide()
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )
                        }
                        AnimatedVisibility(
                            visible = searchState.query.isNotEmpty(),
                            enter = fadeIn(tween(140)),
                            exit = fadeOut(tween(120))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(GmyColors.TextSecondary.copy(alpha = 0.45f))
                                    .clickable {
                                        searchState.query = ""
                                        isMultiSelectMode = false
                                        selectedPaths = emptySet()
                                        runCatching { focusRequester.requestFocus() }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "清除",
                                    tint = GmyColors.AmoledBlack,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "取消",
                    color = GmyColors.AmberGold,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            keyboardController?.hide()
                            onCancel()
                        }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }

            // 2. 空输入状态（搜索历史 / 无搜索历史占位图） 与 结果列表状态 平滑极速转场
            AnimatedContent(
                targetState = searchState.query.isBlank(),
                transitionSpec = {
                    fadeIn(tween(100)) togetherWith fadeOut(tween(80))
                },
                label = "search_body_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { isBlankQuery ->
                if (isBlankQuery) {
                    if (!showHistoryEnabled || historyItems.isEmpty()) {
                        // 居中偏上放大镜红点矢量入场动画（避开底部弹出键盘遮挡）
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            SearchEmptyStateAnimation(
                                playTrigger = historyReplayTick,
                                label = "无搜索历史",
                                modifier = Modifier.padding(top = 56.dp)
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "搜索历史",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                IconButton(
                                    onClick = {
                                        historyItems = GmySearchHistoryStore.clear(context)
                                        historyReplayTick++
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "清空搜索历史",
                                        tint = GmyColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                historyItems.forEach { term ->
                                    Surface(
                                        color = GmyColors.SurfaceDark,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .combinedClickable(
                                                onClick = { searchState.query = term },
                                                onLongClick = { historyItems = GmySearchHistoryStore.remove(context, term) }
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = term,
                                                color = GmyColors.TextPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // 2A. 顶部 8 分类横向滚动标签栏（对标截图 2 / 5）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlobalSearchTab.entries.forEach { tab ->
                                val selected = tab == searchState.selectedTab
                                val textColor by animateColorAsState(
                                    targetValue = if (selected) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                    animationSpec = tween(180),
                                    label = "tab_text_c"
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { searchState.selectedTab = tab }
                                        .padding(top = 4.dp, bottom = 2.dp)
                                ) {
                                    Text(
                                        text = tab.label,
                                        color = textColor,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(26.dp)
                                            .height(2.5.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (selected) GmyColors.AmberGold else Color.Transparent)
                                    )
                                }
                            }
                        }

                        // 2B. 排序与筛选栏 + 右侧多选开关（对标截图 2/3/4）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                val sortChevronAngle by animateFloatAsState(
                                    targetValue = if (showSortMenu) 180f else 0f,
                                    animationSpec = tween(180),
                                    label = "sort_arrow_rot"
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showSortMenu = true }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = searchState.sortMode.label,
                                        color = if (searchState.sortMode != GlobalSearchSort.DEFAULT) GmyColors.AmberGold else GmyColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = "排序",
                                        tint = GmyColors.TextSecondary,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .rotate(sortChevronAngle)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    containerColor = GmyColors.SurfaceElevated
                                ) {
                                    GlobalSearchSort.entries.forEach { opt ->
                                        val isCur = opt == searchState.sortMode
                                        DropdownMenuItem(
                                            text = {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = opt.label,
                                                        color = if (isCur) GmyColors.AmberGold else GmyColors.TextPrimary,
                                                        fontSize = 14.sp,
                                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                    if (isCur) {
                                                        Spacer(modifier = Modifier.width(16.dp))
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = GmyColors.AmberGold,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            },
                                            onClick = {
                                                searchState.sortMode = opt
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(20.dp))

                            val filterActive = searchState.timeFilter != null || searchState.selectedSourceIds.isNotEmpty()
                            val filterChevronAngle by animateFloatAsState(
                                targetValue = if (searchState.showFilterPanel) 180f else 0f,
                                animationSpec = tween(180),
                                label = "filter_arrow_rot"
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { searchState.showFilterPanel = !searchState.showFilterPanel }
                                    .padding(vertical = 4.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "筛选",
                                    color = if (filterActive || searchState.showFilterPanel) GmyColors.AmberGold else GmyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "筛选",
                                    tint = if (filterActive || searchState.showFilterPanel) GmyColors.AmberGold else GmyColors.TextSecondary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .rotate(filterChevronAngle)
                                )
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            IconButton(
                                onClick = {
                                    isMultiSelectMode = !isMultiSelectMode
                                    if (!isMultiSelectMode) selectedPaths = emptySet()
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMultiSelectMode) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                    contentDescription = "多选",
                                    tint = if (isMultiSelectMode) GmyColors.AmberGold else GmyColors.TextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        // 2C. 统计行
                        Text(
                            text = if (isMultiSelectMode && selectedPaths.isNotEmpty()) {
                                "共 ${displayedResults.size} 项 · 已选 ${selectedPaths.size} 项"
                            } else {
                                "共 ${displayedResults.size} 项"
                            },
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )

                        // 2D. 展开式「筛选」卡片（动态同步用户的快捷访问来源！对标截图 4）
                        AnimatedVisibility(
                            visible = searchState.showFilterPanel,
                            enter = expandVertically(
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                            ) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                        ) {
                            Surface(
                                color = GmyColors.SurfaceDark,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("时间", color = GmyColors.TextSecondary, fontSize = 12.sp)
                                        if (searchState.timeFilter != null || searchState.selectedSourceIds.isNotEmpty()) {
                                            Text(
                                                text = "重置筛选",
                                                color = GmyColors.AmberGold,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clickable {
                                                    searchState.timeFilter = null
                                                    searchState.selectedSourceIds = emptySet()
                                                }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        GlobalSearchTimeFilter.entries.forEach { tf ->
                                            val sel = searchState.timeFilter == tf
                                            SearchFilterPill(
                                                label = tf.label,
                                                selected = sel,
                                                onClick = {
                                                    searchState.timeFilter = if (sel) null else tf
                                                }
                                            )
                                        }
                                    }

                                    Text("来源", color = GmyColors.TextSecondary, fontSize = 12.sp)
                                    if (quickAccessSources.isEmpty()) {
                                        Text(
                                            text = "暂无快捷访问来源",
                                            color = GmyColors.TextSecondary.copy(alpha = 0.7f),
                                            fontSize = 12.sp
                                        )
                                    } else {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            quickAccessSources.forEach { src ->
                                                val sel = src.id in searchState.selectedSourceIds
                                                SearchFilterPill(
                                                    label = src.title,
                                                    selected = sel,
                                                    onClick = {
                                                        searchState.selectedSourceIds = if (sel) {
                                                            searchState.selectedSourceIds - src.id
                                                        } else {
                                                            searchState.selectedSourceIds + src.id
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2E. 搜索结果列表 / 无结果态
                        if (displayedResults.isEmpty()) {
                            val isScanningDirsForFolderTab = !dirScanCompleted && searchState.selectedTab == GlobalSearchTab.FOLDER
                            val emptyTrigger = remember(
                                searchState.query,
                                searchState.selectedTab,
                                searchState.timeFilter,
                                searchState.selectedSourceIds,
                                dirScanCompleted
                            ) {
                                "${searchState.query.trim()}|${searchState.selectedTab.name}|${searchState.timeFilter?.name}|${searchState.selectedSourceIds.joinToString(",")}|$dirScanCompleted"
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                if (isScanningDirsForFolderTab) {
                                    Text(
                                        text = "正在搜索文件夹...",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 14.sp,
                                        modifier = Modifier.padding(top = 56.dp)
                                    )
                                } else {
                                    SearchEmptyStateAnimation(
                                        playTrigger = emptyTrigger,
                                        label = "无内容",
                                        modifier = Modifier.padding(top = 56.dp)
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = if (isMultiSelectMode && selectedPaths.isNotEmpty()) 88.dp else 20.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(displayedResults, key = { "${it.isDirectory}_${it.path}" }) { item ->
                                    val isSel = item.path in selectedPaths
                                    GlobalSearchResultRow(
                                        item = item,
                                        query = searchState.query.trim(),
                                        isMultiSelect = isMultiSelectMode,
                                        isSelected = isSel,
                                        onClick = {
                                            if (isMultiSelectMode) {
                                                selectedPaths = if (isSel) selectedPaths - item.path else selectedPaths + item.path
                                            } else {
                                                if (showHistoryEnabled && searchState.query.trim().isNotEmpty()) {
                                                    historyItems = GmySearchHistoryStore.record(context, searchState.query.trim())
                                                }
                                                keyboardController?.hide()
                                                if (item.isDirectory) {
                                                    onOpenFolder(File(item.path))
                                                } else {
                                                    GmyTextEditorSessionManager.isVideoMuteLocked = false
                                                    onOpenFile(item)
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            isMultiSelectMode = true
                                            selectedPaths = selectedPaths + item.path
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 多选底栏（分享）
        AnimatedVisibility(
            visible = isMultiSelectMode && selectedPaths.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val files = displayedResults
                                    .filter { it.path in selectedPaths }
                                    .map { File(it.path) }
                                    .filter { it.exists() }
                                if (files.isNotEmpty()) onShareFiles(files)
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = GmyColors.AmberGold, modifier = Modifier.size(18.dp))
                        Text("分享 (${selectedPaths.size})", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedPaths = emptySet()
                                isMultiSelectMode = false
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("取消多选", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) GmyColors.AmberGold.copy(alpha = 0.22f) else GmyColors.SurfaceElevated,
        animationSpec = tween(160),
        label = "pill_bg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) GmyColors.AmberGold else GmyColors.TextPrimary,
        animationSpec = tween(160),
        label = "pill_text"
    )
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(18.dp),
        border = if (selected) BorderStroke(1.dp, GmyColors.AmberGold.copy(alpha = 0.7f)) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GlobalSearchResultRow(
    item: FileItem,
    query: String,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val dateLabel = remember(item.lastModified) { formatSearchItemDate(item.lastModified) }
    val sizeLabel = remember(item.sizeBytes, item.isDirectory) {
        if (item.isDirectory) "" else formatReadableBytes(item.sizeBytes)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isMultiSelect) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(
                    checkedColor = GmyColors.AmberGold,
                    uncheckedColor = GmyColors.TextSecondary,
                    checkmarkColor = Color.Black
                ),
                modifier = Modifier.size(20.dp)
            )
        }

        if (item.isDirectory) {
            Box(
                modifier = Modifier.size(42.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = Color(0xFFF5B400),
                    modifier = Modifier.size(38.dp)
                )
            }
        } else if (item.category == StorageCategory.IMAGE || item.category == StorageCategory.VIDEO) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(GmyColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(item.path))
                        .size(96, 96)
                        .build(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (item.category == StorageCategory.VIDEO) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleOutline,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        } else {
            val (badgeColor, badgeIcon) = when (item.category) {
                StorageCategory.AUDIO -> Color(0xFF8B5CF6) to Icons.Default.Audiotrack
                StorageCategory.APK -> Color(0xFF22C55E) to Icons.Default.Android
                StorageCategory.ARCHIVE -> Color(0xFFEAB308) to Icons.Default.FolderZip
                StorageCategory.IMAGE -> Color(0xFF3B82F6) to Icons.Default.Image
                else -> Color(0xFF3B82F6) to Icons.Default.Description
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = buildHighlightedMatchText(
                    text = item.name,
                    query = query,
                    highlightColor = GmyColors.AmberGold
                ),
                color = GmyColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (sizeLabel.isEmpty()) dateLabel else "$dateLabel   $sizeLabel",
                color = GmyColors.TextSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (item.isDirectory) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = GmyColors.TextSecondary.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private object GmySearchDirectoryIndexCache {
    @Volatile
    private var cachedShowHidden: Boolean? = null

    @Volatile
    private var cachedItems: List<FileItem>? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private const val CACHE_TTL_MS = 30_000L

    fun getCachedIfValid(showHiddenFiles: Boolean): List<FileItem>? {
        val items = cachedItems ?: return null
        if (cachedShowHidden != showHiddenFiles) return null
        if (System.currentTimeMillis() - cachedAtMs > CACHE_TTL_MS) return null
        return items
    }

    fun update(showHiddenFiles: Boolean, items: List<FileItem>) {
        cachedShowHidden = showHiddenFiles
        cachedItems = items
        cachedAtMs = System.currentTimeMillis()
    }
}

internal fun buildHighlightedMatchText(
    text: String,
    query: String,
    highlightColor: Color
): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val lowerText = text.lowercase(Locale.ROOT)
        val lowerQ = query.lowercase(Locale.ROOT)
        var startIdx = 0
        while (true) {
            val found = lowerText.indexOf(lowerQ, startIndex = startIdx)
            if (found < 0) break
            addStyle(
                style = SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold),
                start = found,
                end = found + lowerQ.length
            )
            startIdx = found + lowerQ.length
        }
    }
}

internal fun formatSearchItemDate(ts: Long): String {
    val safe = if (ts > 0L) ts else System.currentTimeMillis()
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(safe))
}

/**
 * 扫描手机存储全部真实目录（包含空目录如 `/Android/1`），采用目录过滤器直筛，避免分配普通文件对象，大幅提速。
 */
private fun scanStorageDirectoriesForSearch(showHiddenFiles: Boolean): List<FileItem> {
    val root = Environment.getExternalStorageDirectory()
    if (!root.exists() || !root.isDirectory) return emptyList()
    val results = ArrayList<FileItem>(512)
    val queue = ArrayDeque<Pair<File, Int>>()
    queue.add(root to 0)
    val maxDirs = 4000
    val maxDepth = 6
    val dirOnlyFilter = java.io.FileFilter { child ->
        child.isDirectory && (showHiddenFiles || !child.name.startsWith("."))
    }
    while (queue.isNotEmpty() && results.size < maxDirs) {
        val (dir, depth) = queue.removeFirst()
        if (depth >= maxDepth) continue
        val children = dir.listFiles(dirOnlyFilter) ?: continue
        val isUnderAndroidRoot = dir.name == "Android"
        for (child in children) {
            if (isUnderAndroidRoot && (child.name == "obb" || child.name == "data")) continue
            results.add(
                FileItem(
                    path = child.absolutePath,
                    name = child.name,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModified = child.lastModified(),
                    extension = "",
                    category = StorageCategory.OTHER
                )
            )
            if (depth + 1 < maxDepth && results.size < maxDirs) {
                queue.add(child to (depth + 1))
            }
        }
    }
    return results
}

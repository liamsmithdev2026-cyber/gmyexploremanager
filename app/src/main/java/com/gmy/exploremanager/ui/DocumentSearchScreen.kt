package com.gmy.exploremanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.feature.viewer.DocumentContentHit
import com.gmy.exploremanager.feature.viewer.searchDocumentFileContent
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class DocumentContentWindow(val label: String, val days: Int?) {
    DAYS_7("7 天内", 7),
    DAYS_14("14 天内", 14),
    DAYS_30("1 个月内", 30),
    ALL("全部", null)
}

enum class DocumentSearchSectionTab(val label: String) {
    DOCUMENT("文档"),
    CONTENT("文档中的内容")
}

/**
 * 文档专项全屏搜索视图（复刻主页搜索沉浸体验）：
 * - 默认仅即时检索文档标题，零卡顿；
 * - 用户主动点击「搜文档内文字」后，才按选定时间窗口（7天内 / 14天内 / 1个月内 / 全部）后台提取文本；
 * - 结果严格划分为「文档」与「文档中的内容」两个清晰分区，无多余分类入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentSearchOverlayScreen(
    documents: List<FileItem>,
    onOpenFile: (FileItem) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val showHistoryEnabled = GmyAppSettings.showSearchHistory

    var query by remember { mutableStateOf("") }
    var activeSection by remember { mutableStateOf(DocumentSearchSectionTab.DOCUMENT) }
    var searchContentEnabled by remember { mutableStateOf(false) }
    var contentWindow by remember { mutableStateOf(DocumentContentWindow.DAYS_7) }
    var historyItems by remember { mutableStateOf(GmySearchHistoryStore.load(context)) }
    var historyReplayTick by remember { mutableIntStateOf(0) }

    var contentHits by remember { mutableStateOf<List<DocumentContentHit>>(emptyList()) }
    var isScanningContent by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf(0 to 0) }

    BackHandler(onBack = {
        keyboardController?.hide()
        onClose()
    })

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    val titleMatches = remember(documents, query) {
        val q = query.trim()
        if (q.isEmpty()) emptyList()
        else documents
            .asSequence()
            .filter { it.name.contains(q, ignoreCase = true) }
            .sortedByDescending { it.lastModified }
            .toList()
    }

    // 仅当用户主动开启「搜文档内文字」且存在关键词时，才在 IO 线程逐个限流读取近 N 天文档文本
    LaunchedEffect(documents, query, searchContentEnabled, contentWindow) {
        val cleanQ = query.trim()
        if (!searchContentEnabled || cleanQ.isEmpty()) {
            contentHits = emptyList()
            isScanningContent = false
            scanProgress = 0 to 0
            return@LaunchedEffect
        }
        delay(260L)
        isScanningContent = true
        contentHits = emptyList()
        val nowMs = System.currentTimeMillis()
        val cutoffMs = contentWindow.days?.let { nowMs - it.toLong() * 86_400_000L } ?: 0L
        val candidates = documents
            .asSequence()
            .filter { contentWindow.days == null || it.lastModified <= 0L || it.lastModified >= cutoffMs }
            .sortedByDescending { it.lastModified }
            .toList()

        val foundList = mutableListOf<DocumentContentHit>()
        withContext(Dispatchers.IO) {
            candidates.forEachIndexed { idx, item ->
                ensureActive()
                val hit = searchDocumentFileContent(item, cleanQ)
                if (hit != null) {
                    foundList.add(hit)
                }
                if (idx % 3 == 0 || idx == candidates.lastIndex || hit != null) {
                    val snapshot = foundList.toList()
                    val progressPair = (idx + 1) to candidates.size
                    withContext(Dispatchers.Main) {
                        contentHits = snapshot
                        scanProgress = progressPair
                    }
                }
            }
        }
        isScanningContent = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. 顶部胶囊搜索框 + 取消
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = GmyColors.SurfaceElevated,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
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
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索文档标题或开启全文检索",
                                color = GmyColors.TextSecondary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = GmyColors.TextPrimary, fontSize = 15.sp),
                            cursorBrush = SolidColor(GmyColors.AmberGold),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    val clean = query.trim()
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
                        visible = query.isNotEmpty(),
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(120))
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(GmyColors.TextSecondary.copy(alpha = 0.45f))
                                .clickable {
                                    query = ""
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
                        onClose()
                    }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }

        // 2. 文档内容检索开关 + 时间跨度胶囊（按需触发，默认关闭防卡顿）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (searchContentEnabled) GmyColors.AmberGoldDim else GmyColors.SurfaceElevated,
                    border = if (searchContentEnabled) BorderStroke(1.dp, GmyColors.AmberGold) else null,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            val next = !searchContentEnabled
                            searchContentEnabled = next
                            if (next) {
                                activeSection = DocumentSearchSectionTab.CONTENT
                            } else if (activeSection == DocumentSearchSectionTab.CONTENT) {
                                activeSection = DocumentSearchSectionTab.DOCUMENT
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ManageSearch,
                            contentDescription = null,
                            tint = if (searchContentEnabled) GmyColors.AmberGold else GmyColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (searchContentEnabled) "已开启：搜文档内文字" else "点击搜文档内文字",
                            color = if (searchContentEnabled) GmyColors.AmberGold else GmyColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (searchContentEnabled) {
                    DocumentContentWindow.entries.forEach { win ->
                        val selected = contentWindow == win
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) GmyColors.AmberGold else GmyColors.SurfaceElevated,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { contentWindow = win }
                        ) {
                            Text(
                                text = win.label,
                                color = if (selected) Color.Black else GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. 主内容区
        AnimatedContent(
            targetState = query.isBlank(),
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(80)) },
            label = "doc_search_body",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { isBlankQuery ->
            if (isBlankQuery) {
                if (!showHistoryEnabled || historyItems.isEmpty()) {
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
                            .padding(horizontal = 16.dp, vertical = 10.dp),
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
                            historyItems.forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = GmyColors.SurfaceElevated,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            query = tag
                                            if (showHistoryEnabled) {
                                                historyItems = GmySearchHistoryStore.record(context, tag)
                                            }
                                            keyboardController?.hide()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = tag,
                                            color = GmyColors.TextPrimary,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "删除历史",
                                            tint = GmyColors.TextSecondary,
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clickable {
                                                    historyItems = GmySearchHistoryStore.remove(context, tag)
                                                }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 仅保留两个部分：「文档」与「文档中的内容」
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DocumentSearchTabChip(
                            title = "文档 (${titleMatches.size})",
                            selected = activeSection == DocumentSearchSectionTab.DOCUMENT,
                            onClick = { activeSection = DocumentSearchSectionTab.DOCUMENT }
                        )
                        DocumentSearchTabChip(
                            title = if (searchContentEnabled) "文档中的内容 (${contentHits.size})" else "文档中的内容",
                            selected = activeSection == DocumentSearchSectionTab.CONTENT,
                            onClick = {
                                activeSection = DocumentSearchSectionTab.CONTENT
                                if (!searchContentEnabled) {
                                    searchContentEnabled = true
                                }
                            }
                        )
                    }

                    if (isScanningContent && activeSection == DocumentSearchSectionTab.CONTENT) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = {
                                    val (done, total) = scanProgress
                                    if (total > 0) done.toFloat() / total.toFloat() else 0f
                                },
                                color = GmyColors.AmberGold,
                                trackColor = GmyColors.SurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                            )
                            Text(
                                text = "正在检索 ${contentWindow.label} 文档内容 (${scanProgress.first}/${scanProgress.second})...",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (activeSection == DocumentSearchSectionTab.DOCUMENT) {
                        if (titleMatches.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                SearchEmptyStateAnimation(
                                    playTrigger = "${query.trim()}|doc",
                                    label = "未找到匹配标题的文档",
                                    modifier = Modifier.padding(top = 56.dp)
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(titleMatches, key = { it.path }) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (showHistoryEnabled && query.isNotBlank()) {
                                                    historyItems = GmySearchHistoryStore.record(context, query.trim())
                                                }
                                                keyboardController?.hide()
                                                onOpenFile(item)
                                            }
                                            .padding(vertical = 8.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        GmyUnifiedFileThumbnail(file = item)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = buildHighlightedMatchText(item.name, query.trim(), GmyColors.AmberGold),
                                                color = GmyColors.TextPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = "${formatSearchItemDate(item.lastModified)} · ${formatReadableBytes(item.sizeBytes)}",
                                                color = GmyColors.TextSecondary,
                                                fontSize = 12.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (contentHits.isEmpty() && !isScanningContent) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                SearchEmptyStateAnimation(
                                    playTrigger = "${query.trim()}|content|${contentWindow.name}",
                                    label = "${contentWindow.label}未命中正文内容，可尝试扩大时间范围",
                                    modifier = Modifier.padding(top = 56.dp)
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(contentHits, key = { it.file.path }) { hit ->
                                    Surface(
                                        color = GmyColors.SurfaceElevated.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                if (showHistoryEnabled && query.isNotBlank()) {
                                                    historyItems = GmySearchHistoryStore.record(context, query.trim())
                                                }
                                                keyboardController?.hide()
                                                onOpenFile(hit.file)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            GmyUnifiedFileThumbnail(file = hit.file)
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = hit.file.name,
                                                        color = GmyColors.TextPrimary,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = hit.locationLabel,
                                                        color = GmyColors.AmberGold,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                                Text(
                                                    text = buildHighlightedMatchText(hit.snippet, query.trim(), GmyColors.AmberGold),
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = 13.sp,
                                                    lineHeight = 18.sp,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Description,
                                                        contentDescription = null,
                                                        tint = GmyColors.TextSecondary,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Text(
                                                        text = "${formatSearchItemDate(hit.file.lastModified)} · ${formatReadableBytes(hit.file.sizeBytes)}",
                                                        color = GmyColors.TextSecondary,
                                                        fontSize = 11.sp
                                                    )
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
    }
}

@Composable
private fun DocumentSearchTabChip(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = if (selected) GmyColors.TextPrimary else GmyColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 28.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(GmyColors.AmberGold)
        )
    }
}

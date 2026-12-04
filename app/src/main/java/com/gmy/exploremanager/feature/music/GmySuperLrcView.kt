package com.gmy.exploremanager.feature.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.delay

/**
 * 二分查找当前播放进度对应的 `SlrcSegment` 下标。
 */
fun findActiveSegmentIndex(segments: List<SlrcSegment>, positionMs: Long): Int {
    if (segments.isEmpty()) return -1
    if (positionMs < segments.first().start) return 0
    var low = 0
    var high = segments.lastIndex
    var best = 0
    while (low <= high) {
        val mid = (low + high) ushr 1
        val segStart = segments[mid].start
        if (segStart <= positionMs) {
            best = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

/**
 * 二分查找当前进度命中的词级令牌下标；若未开始则返回 -1。
 */
fun findActiveWordIndex(words: List<WordToken>, positionMs: Long): Int {
    if (words.isEmpty()) return -1
    if (positionMs < words.first().start) return -1
    var low = 0
    var high = words.lastIndex
    var best = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (words[mid].start <= positionMs) {
            best = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

private data class SlrcColorScheme(
    val primaryRead: Color,
    val primaryUnread: Color,
    val pastText: Color,
    val futureText: Color,
    val metaText: Color,
    val vocabBg: Color,
    val phraseLine: Color,
    val grammarRail: Color,
    val accent: Color,
    val sheetSurface: Color,
    val sheetCard: Color,
    val sheetTextPrimary: Color,
    val sheetTextSecondary: Color,
    val divider: Color
)

@Composable
private fun rememberSlrcColorScheme(forceDarkSurface: Boolean): SlrcColorScheme {
    val palette = LocalGmyPalette.current
    val dark = forceDarkSurface || palette.isDark
    val cs = MaterialTheme.colorScheme
    return remember(dark, palette, cs) {
        if (dark) {
            SlrcColorScheme(
                primaryRead = Color(0xFFFFFFFF),
                primaryUnread = Color(0x66FFFFFF),
                pastText = Color(0xB8FFFFFF),
                futureText = Color(0x52FFFFFF),
                metaText = Color(0x99FFFFFF),
                vocabBg = Color(0x36F5B041),
                phraseLine = Color(0xCC60A5FA),
                grammarRail = Color(0x99A78BFA),
                accent = Color(0xFF3B82F6),
                sheetSurface = Color(0xFF171A21),
                sheetCard = Color(0xFF212631),
                sheetTextPrimary = Color(0xFFF3F4F6),
                sheetTextSecondary = Color(0xFF9CA3AF),
                divider = Color(0x1FFFFFFF)
            )
        } else {
            SlrcColorScheme(
                primaryRead = Color(0xFF111827),
                primaryUnread = Color(0x59111827),
                pastText = Color(0xB31F2937),
                futureText = Color(0x4D374151),
                metaText = Color(0x88374151),
                vocabBg = Color(0x2E2563EB),
                phraseLine = Color(0xCC2563EB),
                grammarRail = Color(0xA67C3AED),
                accent = Color(0xFF2563EB),
                sheetSurface = Color(0xFFFAFAFC),
                sheetCard = Color(0xFFF0F3F8),
                sheetTextPrimary = Color(0xFF111827),
                sheetTextSecondary = Color(0xFF4B5563),
                divider = Color(0x16111827)
            )
        }
    }
}

private data class BuiltSegmentText(
    val displayText: String,
    val wordCharRanges: List<IntRange>
)

private fun buildSegmentTextAndRanges(seg: SlrcSegment): BuiltSegmentText {
    if (seg.w.isEmpty()) {
        return BuiltSegmentText(seg.text, emptyList())
    }
    val sb = StringBuilder()
    val ranges = ArrayList<IntRange>(seg.w.size)
    seg.w.forEachIndexed { idx, token ->
        if (idx > 0) sb.append(' ')
        val start = sb.length
        sb.append(token.text)
        val endExclusive = sb.length
        ranges.add(start until endExclusive)
    }
    return BuiltSegmentText(sb.toString(), ranges)
}

private data class WordPhraseInspectState(
    val segment: SlrcSegment,
    val wordIndex: Int,
    val vocab: VocabItem?,
    val phrase: PhraseItem?,
    val wordStartMs: Long,
    val phraseStartMs: Long?
)

fun buildVisibleSegmentCopyText(
    seg: SlrcSegment,
    translationMode: SlrcTranslationMode,
    peekExpandedIds: Set<Int>
): String {
    val main = seg.text.trim()
    val tr = seg.tr?.trim().orEmpty()
    if (tr.isEmpty()) return main
    val showTr = when (translationMode) {
        SlrcTranslationMode.PURE_EN -> false
        SlrcTranslationMode.BILINGUAL -> true
        SlrcTranslationMode.PEEK -> seg.id in peekExpandedIds
    }
    return if (showTr) "$main\n$tr" else main
}

/**
 * Spotify 播客文稿风格「超级互动字幕（SLRC v1.0）」列表视图。
 * 统一复用于音频播放器与视频播放器，自动适配浅色/深色/跟随系统主题。
 */
@Composable
fun SlrcPodcastTranscriptView(
    document: SlrcDocument,
    positionMs: Long,
    fontSp: Int,
    translationMode: SlrcTranslationMode,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(top = 18.dp, bottom = 128.dp),
    forceDarkSurface: Boolean = false,
    showTimestamp: Boolean = GmySlrcSettings.showTimestamp,
    showSpeaker: Boolean = GmySlrcSettings.showSpeaker,
    showVocabHighlight: Boolean = GmySlrcSettings.showVocabHighlight,
    showPhraseUnderline: Boolean = GmySlrcSettings.showPhraseUnderline,
    showGrammarPrompt: Boolean = GmySlrcSettings.showGrammarPrompt,
    peekExpandedIds: Set<Int> = emptySet(),
    onTogglePeekSegmentId: (Int) -> Unit = {},
    dimmedSegmentIds: Set<Int> = emptySet(),
    isMultiSelectMode: Boolean = false,
    selectedIndices: Set<Int> = emptySet(),
    flashIndices: Set<Int> = emptySet(),
    flashNonce: Int = 0,
    onToggleSelect: (Int) -> Unit = {},
    onLongPressCopySegment: (Int, Set<Int>) -> Unit = { _, _ -> },
    onSeekTo: (Long) -> Unit = {},
    onStartSegmentAbLoop: (Long, Long) -> Unit = { _, _ -> }
) {
    val haptic = LocalHapticFeedback.current
    val colors = rememberSlrcColorScheme(forceDarkSurface)
    val palette = LocalGmyPalette.current
    val isDarkSurface = forceDarkSurface || palette.isDark
    val segments = document.segments

    val activeSegIdx = remember(segments, positionMs) {
        findActiveSegmentIndex(segments, positionMs)
    }

    val flashAnim = remember { Animatable(1f) }
    LaunchedEffect(flashNonce) {
        if (flashNonce > 0 && flashIndices.isNotEmpty()) {
            flashAnim.snapTo(0f)
            flashAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
            )
        }
    }

    // 手动滑动防打架滚动：用户手动滑动时立即挂起自动滚动 3 秒
    var manualPauseUntilMs by remember { mutableLongStateOf(0L) }
    var scrollResumeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start || interaction is DragInteraction.Stop || interaction is DragInteraction.Cancel) {
                manualPauseUntilMs = System.currentTimeMillis() + 3000L
                scrollResumeTick++
            }
        }
    }
    LaunchedEffect(scrollResumeTick) {
        if (scrollResumeTick > 0) {
            delay(3050L)
            manualPauseUntilMs = 0L
        }
    }

    LaunchedEffect(activeSegIdx, segments.size, scrollResumeTick) {
        val now = System.currentTimeMillis()
        if (activeSegIdx >= 0 &&
            activeSegIdx < segments.size &&
            !isMultiSelectMode &&
            !listState.isScrollInProgress &&
            now >= manualPauseUntilMs
        ) {
            listState.animateScrollToItem(
                index = (activeSegIdx - 1).coerceAtLeast(0),
                scrollOffset = -36
            )
        }
    }

    var inspectWordPhrase by remember { mutableStateOf<WordPhraseInspectState?>(null) }
    var inspectGrammarSegment by remember { mutableStateOf<SlrcSegment?>(null) }

    val mainFontSizeSp = (fontSp + 4).coerceIn(18, 28)
    val lineHeightSp = (mainFontSizeSp * 1.48f).toInt().coerceAtLeast(mainFontSizeSp + 8)
    val trFontSizeSp = (mainFontSizeSp - 2).coerceIn(14, 24)

    LazyColumn(
        state = listState,
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.07f to Color.Black,
                        0.91f to Color.Black,
                        1.0f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            },
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(segments, key = { idx, seg -> "${idx}_${seg.id}_${seg.start}" }) { index, seg ->
            val isCurrent = index == activeSegIdx
            val isPast = activeSegIdx >= 0 && index < activeSegIdx
            val isSelected = selectedIndices.contains(index)
            val isFlashing = flashIndices.contains(index) && flashAnim.value < 1f

            val prevSpk = if (index > 0) segments[index - 1].spk else ""
            val isTurnStart = index == 0 || (seg.spk.isNotBlank() && seg.spk != prevSpk)
            val timeText = if (showTimestamp) formatSuperLrcClock(seg.start) else ""
            val spkText = if (showSpeaker && seg.spk.isNotBlank()) seg.spk else ""
            val headerText = if (isTurnStart) listOf(timeText, spkText).filter { it.isNotEmpty() }.joinToString(" • ") else ""

            val built = remember(seg) { buildSegmentTextAndRanges(seg) }
            val activeWordIdx = if (isCurrent && seg.w.isNotEmpty()) {
                findActiveWordIndex(seg.w, positionMs)
            } else {
                -1
            }

            val rowBg by animateColorAsState(
                targetValue = when {
                    isMultiSelectMode && isSelected -> colors.accent.copy(alpha = 0.16f)
                    isFlashing -> Color.White.copy(alpha = (1f - flashAnim.value) * if (isDarkSurface) 0.16f else 0.35f)
                    else -> Color.Transparent
                },
                animationSpec = tween(160),
                label = "slrc_row_bg"
            )

            var textLayoutResult by remember(seg) { mutableStateOf<TextLayoutResult?>(null) }
            val hasGrammar = showGrammarPrompt && seg.grammar != null
            val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f) }
            val isChapterDimmed = seg.id in dimmedSegmentIds

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = if (isChapterDimmed) 0.45f else 1f }
                    .clip(RoundedCornerShape(10.dp))
                    .background(rowBg)
                    .drawWithContent {
                        drawContent()
                        if (isFlashing) {
                            val p = flashAnim.value
                            val bandW = size.width * 0.45f
                            val centerX = size.width * (1.25f - 1.50f * p)
                            val leftX = centerX - bandW
                            val rightX = centerX + bandW
                            val peakAlpha = (1f - p * 0.35f) * if (isDarkSurface) 0.55f else 0.85f
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = peakAlpha),
                                        Color.Transparent
                                    ),
                                    startX = leftX,
                                    endX = rightX
                                )
                            )
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                if (headerText.isNotEmpty()) {
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = headerText,
                            color = colors.metaText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (hasGrammar) {
                            GrammarMicroBadge(
                                isHard = seg.isHard,
                                railColor = colors.grammarRail,
                                onClick = { inspectGrammarSegment = seg }
                            )
                        }
                    }
                } else if (hasGrammar) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        GrammarMicroBadge(
                            isHard = seg.isHard,
                            railColor = colors.grammarRail,
                            onClick = { inspectGrammarSegment = seg }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    if (isMultiSelectMode) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp, end = 10.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) colors.accent else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) colors.accent else colors.metaText,
                                    shape = CircleShape
                                )
                                .clickable { onToggleSelect(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            }
                        }
                    }

                    // 左侧长难句细虚线竖杠（与句内短语下划线彻底隔离、永不重叠）
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (hasGrammar) {
                                    Modifier
                                        .clickable { inspectGrammarSegment = seg }
                                        .drawBehind {
                                            drawLine(
                                                color = colors.grammarRail,
                                                start = Offset(2.dp.toPx(), 4.dp.toPx()),
                                                end = Offset(2.dp.toPx(), size.height - 4.dp.toPx()),
                                                strokeWidth = 1.8.dp.toPx(),
                                                pathEffect = dashEffect
                                            )
                                        }
                                        .padding(start = 11.dp)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val annotated = remember(seg, built, isCurrent, isPast, activeWordIdx, colors, showVocabHighlight) {
                                buildSegmentAnnotatedString(
                                    seg = seg,
                                    built = built,
                                    isCurrent = isCurrent,
                                    isPast = isPast,
                                    activeWordIdx = activeWordIdx,
                                    showVocabHighlight = showVocabHighlight,
                                    colors = colors
                                )
                            }

                            Text(
                                text = annotated,
                                fontSize = mainFontSizeSp.sp,
                                lineHeight = lineHeightSp.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .drawBehind {
                                        val layout = textLayoutResult ?: return@drawBehind
                                        if (!showPhraseUnderline || seg.phrases.isEmpty() || built.wordCharRanges.isEmpty()) return@drawBehind
                                        val underlineOffsetPx = 2.dp.toPx()
                                        val strokePx = 1.6.dp.toPx()
                                        seg.phrases.forEach { phrase ->
                                            val sIdx = phrase.idx.getOrNull(0) ?: return@forEach
                                            val eIdx = phrase.idx.getOrNull(1) ?: sIdx
                                            val firstRange = built.wordCharRanges.getOrNull(sIdx) ?: return@forEach
                                            val lastRange = built.wordCharRanges.getOrNull(eIdx.coerceAtLeast(sIdx)) ?: firstRange
                                            val startChar = firstRange.first
                                            val endCharExcl = (lastRange.last + 1).coerceAtMost(built.displayText.length)
                                            if (startChar >= endCharExcl) return@forEach
                                            val startLine = layout.getLineForOffset(startChar)
                                            val endLine = layout.getLineForOffset((endCharExcl - 1).coerceAtLeast(startChar))
                                            for (line in startLine..endLine) {
                                                val lineStartChar = maxOf(startChar, layout.getLineStart(line))
                                                val lineEndChar = minOf(endCharExcl, layout.getLineEnd(line, visibleEnd = true))
                                                if (lineEndChar <= lineStartChar) continue
                                                val leftX = layout.getHorizontalPosition(lineStartChar, usePrimaryDirection = true)
                                                val rightX = layout.getHorizontalPosition(lineEndChar, usePrimaryDirection = true)
                                                val y = layout.getLineBottom(line) - underlineOffsetPx
                                                drawLine(
                                                    color = colors.phraseLine,
                                                    start = Offset(minOf(leftX, rightX), y),
                                                    end = Offset(maxOf(leftX, rightX), y),
                                                    strokeWidth = strokePx
                                                )
                                            }
                                        }
                                    }
                                    .pointerInput(seg, built, isMultiSelectMode, translationMode, peekExpandedIds, showVocabHighlight, showPhraseUnderline) {
                                        detectTapGestures(
                                            onTap = { tapPos ->
                                                if (isMultiSelectMode) {
                                                    onToggleSelect(index)
                                                    return@detectTapGestures
                                                }
                                                val layout = textLayoutResult
                                                if (layout == null || built.wordCharRanges.isEmpty()) {
                                                    onSeekTo(seg.start)
                                                    return@detectTapGestures
                                                }
                                                val charOff = layout.getOffsetForPosition(tapPos)
                                                val tappedIdx = built.wordCharRanges.indexOfFirst { charOff in it }
                                                    .let { exact ->
                                                        if (exact >= 0) exact
                                                        else built.wordCharRanges.indexOfFirst { charOff <= it.last + 1 }.coerceAtLeast(0)
                                                    }
                                                val tappedToken = seg.w.getOrNull(tappedIdx)
                                                val hitVocab = if (showVocabHighlight) {
                                                    seg.vocab.firstOrNull { v ->
                                                        val s = v.idx.getOrNull(0) ?: -1
                                                        val e = v.idx.getOrNull(1) ?: s
                                                        tappedIdx in s..e
                                                    }
                                                } else null
                                                val hitPhrase = if (showPhraseUnderline) {
                                                    seg.phrases.firstOrNull { p ->
                                                        val s = p.idx.getOrNull(0) ?: -1
                                                        val e = p.idx.getOrNull(1) ?: s
                                                        tappedIdx in s..e
                                                    }
                                                } else null
                                                if (hitVocab != null || hitPhrase != null) {
                                                    val phraseStartTokenIdx = hitPhrase?.idx?.getOrNull(0) ?: tappedIdx
                                                    inspectWordPhrase = WordPhraseInspectState(
                                                        segment = seg,
                                                        wordIndex = tappedIdx,
                                                        vocab = hitVocab,
                                                        phrase = hitPhrase,
                                                        wordStartMs = tappedToken?.start ?: seg.start,
                                                        phraseStartMs = hitPhrase?.let { seg.w.getOrNull(phraseStartTokenIdx)?.start ?: seg.start }
                                                    )
                                                } else if (tappedToken != null) {
                                                    onSeekTo(tappedToken.start)
                                                } else {
                                                    onSeekTo(seg.start)
                                                }
                                            },
                                            onLongPress = {
                                                if (isMultiSelectMode) {
                                                    onToggleSelect(index)
                                                } else {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val nextPeekIds = if (translationMode == SlrcTranslationMode.PEEK && !seg.tr.isNullOrBlank()) {
                                                        onTogglePeekSegmentId(seg.id)
                                                        if (seg.id in peekExpandedIds) peekExpandedIds - seg.id
                                                        else peekExpandedIds + seg.id
                                                    } else {
                                                        peekExpandedIds
                                                    }
                                                    onLongPressCopySegment(index, nextPeekIds)
                                                }
                                            }
                                        )
                                    }
                                    .padding(bottom = 3.dp),
                                onTextLayout = { textLayoutResult = it }
                            )

                            val trText = seg.tr?.takeIf { it.isNotBlank() }
                            val showTrNow = trText != null && when (translationMode) {
                                SlrcTranslationMode.PURE_EN -> false
                                SlrcTranslationMode.BILINGUAL -> true
                                SlrcTranslationMode.PEEK -> seg.id in peekExpandedIds
                            }
                            if (showTrNow && trText != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = trText,
                                    color = if (isCurrent) colors.primaryRead.copy(alpha = 0.86f) else colors.primaryRead.copy(alpha = 0.65f),
                                    fontSize = trFontSizeSp.sp,
                                    lineHeight = (trFontSizeSp + 6).sp,
                                    fontWeight = FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 点击命中重点词 / 短语时的轻量底部释义卡
    inspectWordPhrase?.let { state ->
        SlrcWordPhraseBottomSheet(
            state = state,
            colors = colors,
            onSeekAndPlay = { ms ->
                inspectWordPhrase = null
                onSeekTo(ms)
            },
            onDismiss = { inspectWordPhrase = null }
        )
    }

    // 点击长难句虚线区 / 语法标签时的拆解 BottomSheet + AB 单句精听联动
    inspectGrammarSegment?.let { seg ->
        SlrcGrammarBottomSheet(
            segment = seg,
            colors = colors,
            onStartAbLoop = { s, e ->
                inspectGrammarSegment = null
                onStartSegmentAbLoop(s, e)
            },
            onDismiss = { inspectGrammarSegment = null }
        )
    }
}

@Composable
private fun GrammarMicroBadge(
    isHard: Boolean,
    railColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Color.Transparent,
        border = BorderStroke(0.8.dp, railColor.copy(alpha = 0.75f)),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (isHard) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = railColor,
                    modifier = Modifier.size(10.dp)
                )
            }
            Text(
                text = "语法",
                color = railColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun buildSegmentAnnotatedString(
    seg: SlrcSegment,
    built: BuiltSegmentText,
    isCurrent: Boolean,
    isPast: Boolean,
    activeWordIdx: Int,
    showVocabHighlight: Boolean,
    colors: SlrcColorScheme
) = buildAnnotatedString {
    if (seg.w.isEmpty()) {
        val color = when {
            isCurrent -> colors.primaryRead
            isPast -> colors.pastText
            else -> colors.futureText
        }
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) {
            append(built.displayText)
        }
        return@buildAnnotatedString
    }

    val vocabWordSet = HashSet<Int>()
    if (showVocabHighlight) {
        seg.vocab.forEach { v ->
            val s = v.idx.getOrNull(0) ?: return@forEach
            val e = v.idx.getOrNull(1) ?: s
            for (i in s..e) vocabWordSet.add(i)
        }
    }

    seg.w.forEachIndexed { wordIdx, token ->
        if (wordIdx > 0) append(' ')
        val isVocab = wordIdx in vocabWordSet
        val wordColor = when {
            isCurrent -> if (wordIdx <= activeWordIdx) colors.primaryRead else colors.primaryUnread
            isPast -> colors.pastText
            else -> colors.futureText
        }
        val weight = if (isVocab) FontWeight.ExtraBold else FontWeight.SemiBold
        val bg = if (isVocab) colors.vocabBg else Color.Transparent
        withStyle(
            SpanStyle(
                color = wordColor,
                fontWeight = weight,
                background = bg
            )
        ) {
            append(token.text)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlrcWordPhraseBottomSheet(
    state: WordPhraseInspectState,
    colors: SlrcColorScheme,
    onSeekAndPlay: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.sheetSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.vocab?.let { v ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.sheetCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = v.lemma.ifBlank { state.segment.w.getOrNull(state.wordIndex)?.text.orEmpty() },
                                    color = colors.sheetTextPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (v.ipa.isNotBlank()) {
                                    Text(v.ipa, color = colors.sheetTextSecondary, fontSize = 13.sp)
                                }
                                if (v.pos.isNotBlank()) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = colors.accent.copy(alpha = 0.14f)) {
                                        Text(
                                            text = v.pos,
                                            color = colors.accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (v.mean.isNotBlank()) {
                            Text(v.mean, color = colors.sheetTextPrimary.copy(alpha = 0.9f), fontSize = 14.sp)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = { onSeekAndPlay(state.wordStartMs) },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("从此词播放", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            state.phrase?.let { p ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.sheetCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(p.expr, color = colors.sheetTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        if (p.mean.isNotBlank()) {
                            Text(p.mean, color = colors.sheetTextPrimary.copy(alpha = 0.9f), fontSize = 14.sp)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = { onSeekAndPlay(state.phraseStartMs ?: state.wordStartMs) },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("从此短语播放", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlrcGrammarBottomSheet(
    segment: SlrcSegment,
    colors: SlrcColorScheme,
    onStartAbLoop: (Long, Long) -> Unit,
    onDismiss: () -> Unit
) {
    val grammar = segment.grammar ?: return
    val chunkColors = remember {
        listOf(
            Color(0xFF3B82F6),
            Color(0xFF10B981),
            Color(0xFFF59E0B),
            Color(0xFFA855F7),
            Color(0xFFEF4444)
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.sheetSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("语法拆解", color = colors.sheetTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (segment.isHard) {
                    Surface(shape = RoundedCornerShape(6.dp), color = colors.grammarRail.copy(alpha = 0.16f)) {
                        Text(
                            text = "重难点",
                            color = colors.grammarRail,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (grammar.summary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.sheetCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = grammar.summary,
                        color = colors.sheetTextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (grammar.chunks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    grammar.chunks.forEachIndexed { idx, chunk ->
                        val tint = chunkColors[idx % chunkColors.size]
                        val s = chunk.idx.getOrNull(0) ?: 0
                        val e = chunk.idx.getOrNull(1) ?: s
                        val chunkWords = if (segment.w.isNotEmpty() && s in segment.w.indices) {
                            segment.w.subList(s, (e + 1).coerceAtMost(segment.w.size)).joinToString(" ") { it.text }
                        } else ""

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.sheetCard,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = tint.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = chunk.role,
                                        color = tint,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (chunkWords.isNotBlank()) {
                                        Text(
                                            text = chunkWords,
                                            color = colors.sheetTextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    if (chunk.note.isNotBlank()) {
                                        Text(
                                            text = chunk.note,
                                            color = colors.sheetTextSecondary,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            Button(
                onClick = { onStartAbLoop(segment.start, segment.end.coerceAtLeast(segment.start + 400L)) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Repeat, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("单句 AB 循环精听", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

internal fun formatSuperLrcClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}

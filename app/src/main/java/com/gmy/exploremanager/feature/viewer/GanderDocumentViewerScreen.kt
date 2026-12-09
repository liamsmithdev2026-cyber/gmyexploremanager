package com.gmy.exploremanager.feature.viewer

import android.app.Activity
import android.app.ActivityOptions
import android.widget.Toast
import android.os.IBinder
import android.app.Service
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.Notification
import android.app.PictureInPictureParams
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Rational
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.EditText
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.text.Spannable
import android.text.style.BackgroundColorSpan
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.gmy.exploremanager.feature.music.GmyMusicController
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.RectF as AndroidRectF
import android.graphics.Typeface as AndroidTypeface
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import android.graphics.pdf.PdfRenderer
import com.github.barteksc.pdfviewer.util.FitPolicy
import com.github.barteksc.pdfviewer.listener.OnTextSelectionChangeListener
import com.github.barteksc.pdfviewer.PDFView
import android.graphics.pdf.models.selection.SelectionBoundary
import android.graphics.RectF
import android.graphics.Point
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipFile
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.PatternSyntaxException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 阶段七（步骤 27 ~ 30）+ 1:1 复刻 MT 管理器全功能文本/代码/MD 编辑器 (GanderDocumentViewerScreen.kt)
 *
 * 本次重大升级与彻底修复：
 * 1. 【彻底解决复制文本连同行号一起复制的 Bug (1000001538.jpg)】：
 *    - 左侧行号栏 (`1`, `2`, `3`...) 采用独立非可选绘制层 (`DisableSelection` + `Canvas` 基于 `TextLayoutResult` 精准对齐)，
 *      与右侧正文编辑区 (`BasicTextField`) 物理隔离；无论长按选词、全选复制还是复制当前行，剪贴板内 100% 只有纯正文，绝不夹带任何行号！
 * 2. 【1:1 复刻截图主界面与无上下巴紧凑布局 (1000001539.jpg)】：
 *    - 顶部深色工具栏：`☰` 侧滑文档会话抽屉、`📌` 只读锁定、`.md` 专属 `👁` 小眼睛（一键切换「渲染预览模式」与「源码编辑模式」）、
 *      `↶` 撤销、`↷` 重做、`💾` 保存、`✎` 行与文本操作菜单、`⋮` 更多菜单；
 *    - 次级状态栏：左侧显示文件名（未保存自动带 `*` 标记），右侧实时显示光标 `行:列 (总字数)  编码`（点击编码可切换 UTF-8 / GBK / UTF-16 等）；
 *    - 白色圆角悬浮选词工具条（搜索选中、全选、剪切、复制、粘贴、更多）+ 底部横向可滚动快捷符号栏 (`→ / + - * = < > { } ( ) [ ] ; : " '`)。
 * 3. 【左上角 `☰` 抽屉与「最小化」右侧分格式悬浮图标 (1000001540.jpg & 1000001541.jpg)】：
 *    - 点击 `☰` 滑出「文本编辑器」多文档抽屉，右上角支持「保存全部」与「设置」，底部设有醒目亮蓝「最小化」大按钮；
 *    - 点击「最小化」后退回文件管理器，并在手机屏幕右侧边缘悬浮一个专属圆点图标（根据 `TXT`、`MD`、`C`、`C++`、`JAVA`、`KT`、`PY`、`JSON`、`XML`、`HTML`、`SH` 等不同格式自动渲染对应配色与格式徽标），再点一下立即原样恢复进编辑器！
 * 4. 【右上角 `✎` 铅笔菜单 11 项功能 100% 真实实现 (1000001547.jpg)】：
 *    - `复制行`、`剪切行`、`删除行`、`清空行`、`替换行`、`重复行`、`转为大写`、`增加缩进`、`减小缩进`、`转为小写`、`自定义`。
 * 5. 【完整复刻 7 大分区 31 项「设置」页面并全部真实生效 (1000001542.jpg ~ 1000001546.jpg)】：
 *    - 字体与排版、辅助显示（行号、固定行号、自动换行箭头 `↙`、空白符号、隐藏单空格、ASCII/Unicode 特殊字符）、
 *      缩进（自动缩进、制表符缩进、制表符大小、缩进参考线）、语法与补全、工具与手势（含放大镜与双指缩放）、大文件处理、编辑偏好。
 */
data class ParsedExcelSheet(
    val sheetName: String,
    val rows: List<List<String>>
)

data class ParsedPptSlide(
    val slideNumber: Int,
    val title: String,
    val bullets: List<String>
)

// ============================================================================
// 全局多文档文本编辑器会话与「右侧最小化悬浮窗」状态管理器
// ============================================================================
class EditorDocumentSession(
    val fileItem: FileItem,
    initialContent: String,
    initialCharset: Charset,
    initialCharsetName: String,
    initialLastModified: Long
) {
    var textFieldValue by mutableStateOf(TextFieldValue(text = initialContent, selection = TextRange(0)))
    var originalText by mutableStateOf(initialContent)
    var charset by mutableStateOf(initialCharset)
    var charsetName by mutableStateOf(initialCharsetName)
    var isPinnedReadOnly by mutableStateOf(false)
    var isMdPreviewMode by mutableStateOf(false)
    var smoothModeForced by mutableStateOf(false)
    var currentPageIndex by mutableIntStateOf(0)
    var scrollValue by mutableIntStateOf(0)
    var lastKnownModified by mutableLongStateOf(initialLastModified)
    var isNewUnsavedDraft by mutableStateOf(false)
    var syntaxExtOverride by mutableStateOf<String?>(null)
    val cursorBackStack = mutableStateListOf<Int>()
    val cursorForwardStack = mutableStateListOf<Int>()
    val undoStack = mutableStateListOf<String>()
    val redoStack = mutableStateListOf<String>()

    fun recordCursorJump(oldPos: Int) {
        if (cursorBackStack.lastOrNull() != oldPos) {
            cursorBackStack.add(oldPos)
            if (cursorBackStack.size > 50) cursorBackStack.removeAt(0)
            cursorForwardStack.clear()
        }
    }

    val isDirty: Boolean
        get() = textFieldValue.text != originalText

    fun pushUndoSnapshot(previousText: String) {
        if (undoStack.lastOrNull() != previousText) {
            undoStack.add(previousText)
            if (undoStack.size > 80) {
                undoStack.removeAt(0)
            }
            redoStack.clear()
        }
    }

    fun updateTextWithUndo(newValue: TextFieldValue) {
        val oldText = textFieldValue.text
        if (newValue.text != oldText) {
            pushUndoSnapshot(oldText)
        }
        textFieldValue = newValue
    }

    fun performUndo(): Boolean {
        if (undoStack.isEmpty()) return false
        val prev = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(textFieldValue.text)
        val safeCursor = textFieldValue.selection.start.coerceIn(0, prev.length)
        textFieldValue = TextFieldValue(text = prev, selection = TextRange(safeCursor))
        return true
    }

    fun performRedo(): Boolean {
        if (redoStack.isEmpty()) return false
        val next = redoStack.removeAt(redoStack.lastIndex)
        undoStack.add(textFieldValue.text)
        val safeCursor = textFieldValue.selection.start.coerceIn(0, next.length)
        textFieldValue = TextFieldValue(text = next, selection = TextRange(safeCursor))
        return true
    }
}

object GmyDocumentFastCache {
    val wordPagesCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    val excelSheetsCache = ConcurrentHashMap<String, Pair<Long, List<ParsedExcelSheet>>>()
    val pptSlidesCache = ConcurrentHashMap<String, Pair<Long, List<ParsedPptSlide>>>()
    val pdfPageCountCache = ConcurrentHashMap<String, Pair<Long, Int>>()
    val pdfPageTextsCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    val mdBlocksCache = ConcurrentHashMap<String, List< Any >>()
}


private data class SavedPdfHighlightItem(
    val pageIndex: Int,
    val rects: List<FloatArray>,
    val color: Int,
    val quote: String,
    val groupKey: String
)

private object GmyPdfHighlightStore {
    private const val PREFS_NAME = "gmy_pdf_highlights_v1"
    private val gson = com.google.gson.Gson()

    private fun docKey(file: File): String = "${file.absolutePath}_${file.length()}_${file.lastModified()}"

    fun load(context: Context, file: File): List<SavedPdfHighlightItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(docKey(file), null) ?: return emptyList()
        return runCatching {
            val type = object : com.google.gson.reflect.TypeToken<List<SavedPdfHighlightItem>>() {}.type
            gson.fromJson<List<SavedPdfHighlightItem>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun append(context: Context, file: File, item: SavedPdfHighlightItem) {
        val cur = load(context, file).toMutableList()
        cur.add(item)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(docKey(file), gson.toJson(cur))
            .apply()
    }
}

/**
 * 统一 PDF 与 TXT 文本选择浮动菜单（白色胶囊风格：剪切 / 复制 / 粘贴 / 全选 / 高亮 / 取消）
 */
@Composable
private fun GmyPdfSelectionFloatingMenu(
    pdfView: PDFView?,
    selectedText: String,
    file: File,
    clipboardMgr: ClipboardManager?,
    nightMode: Boolean,
    isMini: Boolean = false,
    onClearSelection: () -> Unit,
    onPasteText: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val surfaceBg = if (nightMode) Color(0xF52B2D30) else Color(0xFAFFFFFF)
    val textColor = if (nightMode) Color.White else Color(0xFF1F2329)
    val dividerColor = if (nightMode) Color.White.copy(alpha = 0.16f) else Color(0xFFE5E7EB)
    val highlightColor = if (nightMode) Color(0xFFFFD54F) else Color(0xFFD97706)

    Surface(
        color = surfaceBg,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 10.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = if (isMini) 6.dp else 10.dp, vertical = if (isMini) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val btnPadH = if (isMini) 6.dp else 10.dp
            val btnPadV = if (isMini) 4.dp else 6.dp
            val txtSp = if (isMini) 12.sp else 13.5.sp

            Text(
                text = "剪切",
                color = textColor,
                fontSize = txtSp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        clipboardMgr?.setPrimaryClip(ClipData.newPlainText("pdf_cut", selectedText))
                        Toast.makeText(context, "已剪切至剪贴板（PDF 原文只读保留）", Toast.LENGTH_SHORT).show()
                        pdfView?.clearTextSelection()
                        onClearSelection()
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(dividerColor))

            Text(
                text = "复制",
                color = textColor,
                fontSize = txtSp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        clipboardMgr?.setPrimaryClip(ClipData.newPlainText("pdf_copy", selectedText))
                        Toast.makeText(context, "已复制：${selectedText.take(24)}", Toast.LENGTH_SHORT).show()
                        pdfView?.clearTextSelection()
                        onClearSelection()
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(dividerColor))

            Text(
                text = "粘贴",
                color = textColor,
                fontSize = txtSp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        val clip = clipboardMgr?.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.coerceToText(context)
                            ?.toString()
                            .orEmpty()
                        if (clip.isBlank()) {
                            Toast.makeText(context, "剪贴板暂无文本", Toast.LENGTH_SHORT).show()
                        } else {
                            onPasteText(clip)
                        }
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(dividerColor))

            Text(
                text = "全选",
                color = textColor,
                fontSize = txtSp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        val ok = pdfView?.selectAllText() ?: false
                        if (!ok) {
                            Toast.makeText(context, "当前页无可全选文本", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(dividerColor))

            Text(
                text = "高亮",
                color = highlightColor,
                fontSize = txtSp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        val req = pdfView?.highlightRequest
                        if (req != null && req.pdfRects.isNotEmpty()) {
                            val groupKey = "gmy_${System.currentTimeMillis()}"
                            val colorInt = 0x88FFD54F.toInt()
                            val ok = runCatching {
                                pdfView.addHighlight(req, colorInt, groupKey)
                            }.getOrDefault(false)
                            if (ok) {
                                GmyPdfHighlightStore.append(
                                    context,
                                    file,
                                    SavedPdfHighlightItem(
                                        pageIndex = req.pageIndex,
                                        rects = req.pdfRects.map { r -> floatArrayOf(r.left, r.top, r.right, r.bottom) },
                                        color = colorInt,
                                        quote = req.selectedText.orEmpty(),
                                        groupKey = groupKey
                                    )
                                )
                                Toast.makeText(context, "已添加高亮标记", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "当前选区暂不支持高亮", Toast.LENGTH_SHORT).show()
                            }
                        }
                        pdfView?.clearTextSelection()
                        onClearSelection()
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(dividerColor))

            Text(
                text = "取消",
                color = if (nightMode) Color(0xFF90CAF9) else Color(0xFF2563EB),
                fontSize = txtSp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        pdfView?.clearTextSelection()
                        onClearSelection()
                    }
                    .padding(horizontal = btnPadH, vertical = btnPadV)
            )
        }
    }
}

/**
 * GMYExploreManager 专属 MJ PDF 统一引擎适配器（全屏阅读 / 应用内小窗 / 桌面悬浮窗 三端唯一引擎）：
 * - 基于 MJ PDF (AndroidPdfViewer + PdfiumAndroid) 原生矢量渲染架构
 * - 彻底移除旧版双引擎兜底与位图拼接逻辑，统一支持 10x 矢量清晰放大、双指/双击缩放、护眼深色模式保原色照片、原生文字选词复制与单击隐藏控制栏
 */
private fun createGmyMjPdfView(
    context: Context,
    file: File,
    initialPage: Int,
    nightMode: Boolean,
    spacingDp: Int,
    onPageChanged: (page: Int, pageCount: Int) -> Unit,
    onLoaded: (pageCount: Int) -> Unit = {},
    onSelectionChanged: ((selectedText: String, viewBounds: RectF?) -> Unit)? = null,
    onSingleTap: ((PDFView) -> Boolean)? = null,
    onError: ((Throwable) -> Unit)? = null
): PDFView {
    val resolvedFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(file, context)
    return PDFView(context, null).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        clipToPadding = true
        clipChildren = true
        minZoom = 1.0f
        midZoom = 2.8f
        maxZoom = 10.0f
        useBestQuality(true)
        val configurator = fromFile(resolvedFile)
            .defaultPage(initialPage.coerceAtLeast(0))
            .enableSwipe(true)
            .swipeHorizontal(false)
            .enableDoubleTap(true)
            .enableAntialiasing(true)
            .renderDuringScale(true)
            .pageFitPolicy(FitPolicy.WIDTH)
            .fitEachPage(true)
            .spacing(spacingDp)
            .nightMode(nightMode)
            .keepImageColorsInNightMode(false)
            .debugChecks(false)
            .mainThreadChecks(false)
            .enableAnnotationRendering(true)
            .enableTextSelection(true)
            .textSelectionColor(0x551E88E5)
            .onPageChange { page, pageCount ->
                onPageChanged(page, pageCount)
            }
            .onLoad { nbPages ->
                GmyPdfHighlightStore.load(context, file).forEach { saved ->
                    if (saved.pageIndex in 0 until nbPages && saved.rects.isNotEmpty()) {
                        val rectObjs = saved.rects.filter { it.size >= 4 }.map { arr ->
                            RectF(arr[0], arr[1], arr[2], arr[3])
                        }
                        if (rectObjs.isNotEmpty()) {
                            runCatching {
                                this@apply.addHighlightAnnotation(
                                    saved.pageIndex,
                                    rectObjs,
                                    saved.color,
                                    saved.quote,
                                    saved.groupKey
                                )
                            }
                        }
                    }
                }
                onLoaded(nbPages)
            }
            .onError { err ->
                onError?.invoke(err)
            }
            .onPageError { _, err ->
                onError?.invoke(err)
            }

        if (onSelectionChanged != null) {
            configurator.onTextSelectionChange(object : OnTextSelectionChangeListener {
                override fun onTextSelectionChanged(viewBounds: RectF?, pageIndex: Int) {
                    onSelectionChanged(this@apply.selectedText?.trim().orEmpty(), viewBounds)
                }

                override fun onTextSelectionCleared() {
                    onSelectionChanged("", null)
                }
            })
        }

        if (onSingleTap != null) {
            configurator.onTap { _ -> onSingleTap(this@apply) }
        }

        configurator.load()
    }
}

object GmyTextEditorSessionManager {
    val sessions: SnapshotStateList<EditorDocumentSession> = mutableStateListOf()
    val pendingDraftPaths: MutableSet<String> = mutableSetOf()
    var activeSessionPath by mutableStateOf<String?>(null)
    var isMinimized by mutableStateOf(false)
    var floatingBubbleYOffsetPx by mutableFloatStateOf(0f)

    // 全格式小窗/最小化支持（覆盖 PDF / Word / Excel / PPT / TXT / MD / Code / Video）
    var minimizedCustomFileItem by mutableStateOf<FileItem?>(null)
    var minimizedCustomTitle by mutableStateOf("")
    var minimizedCustomSubtitle by mutableStateOf("")
    var minimizedCustomSnippet by mutableStateOf("")
    var minimizedDocPages by mutableStateOf<List<String>>(emptyList())
    var minimizedDocPageIndex by mutableIntStateOf(0)
    var minimizedDocFontSizeSp by mutableFloatStateOf(12f)
    var minimizedPdfPreviewBitmap by mutableStateOf<Bitmap?>(null)
    var isFloatingWindowExpanded by mutableStateOf(false)
    var edgeBubbleDockOnLeft by mutableStateOf(false)
    var isVideoOverlayCollapsed by mutableStateOf(false)
    var floatingWindowOffsetX by mutableFloatStateOf(36f)
    var floatingWindowOffsetY by mutableFloatStateOf(160f)
    var floatingWindowWidthDp by mutableFloatStateOf(255f)
    var floatingWindowHeightDp by mutableFloatStateOf(310f)

    // 视频跨应用悬浮小窗状态（绝不调用系统画中画 PiP，统一走可交互悬浮小窗！）
    var isVideoSessionActive by mutableStateOf(false)
    var isVideoAsMusicModeActive by mutableStateOf(false)
    var isVideoActivelyPlaying by mutableStateOf(false)
    var isVideoMuteLocked by mutableStateOf(false)
    var isAudioOnlyBackgroundMode by mutableStateOf(false)
    var restoreViewerNonce by mutableIntStateOf(0)
    var onPauseInAppVideoPlayer: (() -> Unit)? = null
    var onInAppMediaAction: ((String) -> Unit)? = null
    var activeVideoFileItem by mutableStateOf<FileItem?>(null)
    var activeVideoPlaylist by mutableStateOf<List<FileItem>>(emptyList())
    var activeVideoIndex by mutableIntStateOf(0)
    var activeVideoPositionMs by mutableLongStateOf(0L)
    var activeVideoDurationMs by mutableLongStateOf(0L)
    var activeVideoAspectRatio by mutableStateOf(Rational(16, 9))
    var onInAppMediaSeekTo: ((Long) -> Unit)? = null

    val hasAnyMinimizedOrFloatingItem: Boolean
        get() = isMinimized && (minimizedCustomFileItem != null || activeSession != null)

    fun minimizeAnyDocumentOrMedia(
        fileItem: FileItem,
        subtitle: String,
        snippet: String,
        pages: List<String> = listOf(snippet),
        initialPageIndex: Int = 0,
        pdfBitmap: Bitmap? = null,
        openAsFloatingWindow: Boolean = true
    ) {
        minimizedCustomFileItem = fileItem
        minimizedCustomTitle = fileItem.name
        minimizedCustomSubtitle = subtitle
        minimizedDocPages = if (pages.isNotEmpty()) pages else listOf(snippet.ifBlank { "（当前页无文本内容）" })
        minimizedDocPageIndex = initialPageIndex.coerceIn(0, (minimizedDocPages.size - 1).coerceAtLeast(0))
        minimizedCustomSnippet = minimizedDocPages.getOrElse(minimizedDocPageIndex) { snippet }
        minimizedPdfPreviewBitmap = pdfBitmap
        isMinimized = true
        isFloatingWindowExpanded = openAsFloatingWindow
    }

    val activeSession: EditorDocumentSession?
        get() = sessions.firstOrNull { it.fileItem.path == activeSessionPath } ?: sessions.lastOrNull()

    val activeFileItem: FileItem?
        get() = activeSession?.fileItem

    fun getOrCreateSession(
        fileItem: FileItem,
        decoded: TextEncodingDetector.DecodedTextResult
    ): EditorDocumentSession {
        val existing = sessions.firstOrNull { it.fileItem.path == fileItem.path }
        if (existing != null) {
            activeSessionPath = existing.fileItem.path
            return existing
        }
        val fileObj = File(fileItem.path)
        val session = EditorDocumentSession(
            fileItem = fileItem,
            initialContent = decoded.content,
            initialCharset = decoded.charset,
            initialCharsetName = decoded.charsetDisplayName,
            initialLastModified = fileObj.lastModified()
        ).apply {
            isNewUnsavedDraft = pendingDraftPaths.remove(fileItem.path) || !fileObj.exists()
        }
        sessions.add(session)
        activeSessionPath = fileItem.path
        return session
    }

    fun closeSession(path: String) {
        val idx = sessions.indexOfFirst { it.fileItem.path == path }
        if (idx >= 0) {
            sessions.removeAt(idx)
        }
        if (activeSessionPath == path) {
            activeSessionPath = sessions.lastOrNull()?.fileItem?.path
        }
        if (sessions.isEmpty()) {
            isMinimized = false
        }
    }

    fun saveSessionToDisk(context: Context, session: EditorDocumentSession): Boolean {
        val targetFile = File(session.fileItem.path)
        val bytes = session.textFieldValue.text.toByteArray(session.charset)
        val directOk = TextEncodingDetector.writeTextPreservingCharset(
            targetFile,
            session.textFieldValue.text,
            session.charset
        )
        val finalOk = if (directOk) {
            true
        } else {
            NioPrivilegeArchiveProvider.writePrivilegedBytes(context, targetFile, bytes)
        }
        if (finalOk) {
            session.originalText = session.textFieldValue.text
            session.lastKnownModified = targetFile.lastModified()
            session.isNewUnsavedDraft = false
        }
        return finalOk
    }

    fun saveAllSessions(context: Context): Int {
        var savedCount = 0
        sessions.forEach { s ->
            if (s.isDirty) {
                if (saveSessionToDisk(context, s)) savedCount++
            }
        }
        return savedCount
    }
}

// ============================================================================
// 不同格式专属图标配色与矢量徽章（用于右侧最小化悬浮点 & 抽屉列表）
// ============================================================================
data class EditorFormatBadgeVisual(
    val shortLabel: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val glyphType: String
)

fun resolveEditorFormatVisual(extension: String): EditorFormatBadgeVisual {
    return when (extension.lowercase()) {
        "pdf" -> EditorFormatBadgeVisual("PDF", Color(0xFFDC2626), Color(0xFF991B1B), "lines")
        "doc", "docx" -> EditorFormatBadgeVisual("DOC", Color(0xFF2563EB), Color(0xFF1E40AF), "lines")
        "xls", "xlsx", "csv" -> EditorFormatBadgeVisual("XLS", Color(0xFF16A34A), Color(0xFF166534), "lines")
        "ppt", "pptx" -> EditorFormatBadgeVisual("PPT", Color(0xFFEA580C), Color(0xFF9A3412), "lines")
        "mp4", "mkv", "mov", "avi", "webm", "flv", "ts", "m4v" -> EditorFormatBadgeVisual("VID", Color(0xFFE11D48), Color(0xFF9F1239), "lines")
        "md", "markdown" -> EditorFormatBadgeVisual("MD", Color(0xFF7C3AED), Color(0xFF5B21B6), "markdown")
        "c", "h" -> EditorFormatBadgeVisual("C", Color(0xFF2563EB), Color(0xFF1E40AF), "code")
        "cpp", "cc", "cxx", "hpp", "hxx" -> EditorFormatBadgeVisual("C++", Color(0xFF0284C7), Color(0xFF0369A1), "code")
        "java", "jav" -> EditorFormatBadgeVisual("JAVA", Color(0xFFEA580C), Color(0xFFC2410C), "code")
        "kt", "kts" -> EditorFormatBadgeVisual("KT", Color(0xFF9333EA), Color(0xFF6B21A8), "code")
        "py", "pyw" -> EditorFormatBadgeVisual("PY", Color(0xFFCA8A04), Color(0xFFA16207), "code")
        "js", "mjs", "cjs" -> EditorFormatBadgeVisual("JS", Color(0xFFD97706), Color(0xFFB45309), "code")
        "ts", "tsx", "jsx" -> EditorFormatBadgeVisual("TS", Color(0xFF0284C7), Color(0xFF075985), "code")
        "json" -> EditorFormatBadgeVisual("{ }", Color(0xFF10B981), Color(0xFF047857), "braces")
        "xml", "svg", "plist" -> EditorFormatBadgeVisual("</>", Color(0xFFF59E0B), Color(0xFFB45309), "code")
        "html", "htm" -> EditorFormatBadgeVisual("HTML", Color(0xFFEF4444), Color(0xFFB91C1C), "code")
        "css", "scss", "less" -> EditorFormatBadgeVisual("CSS", Color(0xFF3B82F6), Color(0xFF1D4ED8), "code")
        "sh", "bash", "zsh", "bat", "ps1" -> EditorFormatBadgeVisual("SH", Color(0xFF22C55E), Color(0xFF15803D), "terminal")
        "sql" -> EditorFormatBadgeVisual("SQL", Color(0xFF06B6D4), Color(0xFF0E7490), "code")
        "yml", "yaml", "toml", "ini", "conf", "properties", "gradle" ->
            EditorFormatBadgeVisual("CFG", Color(0xFF64748B), Color(0xFF334155), "lines")
        "log" -> EditorFormatBadgeVisual("LOG", Color(0xFF475569), Color(0xFF1E293B), "lines")
        else -> EditorFormatBadgeVisual("TXT", Color(0xFF0D9FF6), Color(0xFF0284C7), "lines")
    }
}

@Composable
fun EditorFormatIconBadge(
    extension: String,
    isDirty: Boolean = false,
    sizeDp: Int = 38,
    modifier: Modifier = Modifier
) {
    val spec = remember(extension) { resolveEditorFormatVisual(extension) }
    Box(
        modifier = modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = w * 0.10f
            val docL = pad
            val docT = pad * 0.6f
            val docR = w - pad
            val docB = h - pad * 0.6f
            val fold = (docR - docL) * 0.26f

            // 折角文档主体路径
            val pagePath = Path().apply {
                moveTo(docL, docT)
                lineTo(docR - fold, docT)
                lineTo(docR, docT + fold)
                lineTo(docR, docB)
                lineTo(docL, docB)
                close()
            }
            drawPath(path = pagePath, color = spec.primaryColor)

            // 右上角折页三角形
            val foldPath = Path().apply {
                moveTo(docR - fold, docT)
                lineTo(docR, docT + fold)
                lineTo(docR - fold, docT + fold)
                close()
            }
            drawPath(path = foldPath, color = spec.secondaryColor)

            // 上半部分文档装饰纹路
            val lineStartX = docL + (docR - docL) * 0.16f
            val lineMaxW = (docR - docL) * 0.56f
            val strokeH = (h * 0.045f).coerceAtLeast(2f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(lineStartX, docT + h * 0.16f),
                size = Size(lineMaxW * 0.65f, strokeH),
                cornerRadius = CornerRadius(strokeH / 2, strokeH / 2)
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(lineStartX, docT + h * 0.26f),
                size = Size(lineMaxW, strokeH),
                cornerRadius = CornerRadius(strokeH / 2, strokeH / 2)
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.70f),
                topLeft = Offset(lineStartX, docT + h * 0.36f),
                size = Size(lineMaxW * 0.82f, strokeH),
                cornerRadius = CornerRadius(strokeH / 2, strokeH / 2)
            )

            // 下半部分深色格式铭牌底框
            val badgeTop = docT + (docB - docT) * 0.54f
            val badgeBottom = docB - (docB - docT) * 0.08f
            drawRoundRect(
                color = spec.secondaryColor,
                topLeft = Offset(docL + (docR - docL) * 0.08f, badgeTop),
                size = Size((docR - docL) * 0.84f, badgeBottom - badgeTop),
                cornerRadius = CornerRadius(6f, 6f)
            )

            // 绘制格式缩写文字 (TXT / MD / C / JAVA / KT / PY / JSON ...)
            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textAlign = AndroidPaint.Align.CENTER
                typeface = AndroidTypeface.create(AndroidTypeface.DEFAULT, AndroidTypeface.BOLD)
                textSize = if (spec.shortLabel.length >= 4) h * 0.20f else h * 0.24f
            }
            val fm = paint.fontMetrics
            val textCenterY = (badgeTop + badgeBottom) / 2f - (fm.ascent + fm.descent) / 2f
            drawContext.canvas.nativeCanvas.drawText(
                spec.shortLabel,
                w / 2f,
                textCenterY,
                paint
            )
        }

        // 未保存小圆点提醒
        if (isDirty) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF9800))
                    .border(1.dp, Color.White, CircleShape)
            )
        }
    }
}

/**
 * 挂载在 `MainActivity.kt` 根容器右侧边缘的全局「文本编辑器最小化悬浮点」：
 * - 根据当前最小化的文档格式（TXT / MD / C / C++ / JAVA / KT / PY / JSON / XML / SH 等）动态展示不同配色与格式图标；
 * - 支持沿手机右侧边缘上下自由拖动位置；
 * - 点击后一键秒回文本编辑器并恢复原光标与未保存内容！
 */
/**
 * 真·跨应用系统桌面可交互悬浮小窗控制器 (GmyDesktopFloatingWindowController)
 *
 * 彻底淘汰 Android 原生不可交互的“画中画模式 (PictureInPictureMode)”（告别 ⚙️ 设置按钮遮挡与无法拉进度条/无法操作文档的问题），
 * 采用 `WindowManager` + `TYPE_APPLICATION_OVERLAY` 实现与 1000001571.jpg 完全一致的跨桌面可交互小窗：
 * 1. 视频桌面小窗：退回手机桌面后依然可以拖动进度条选位置、点击上一首/播放暂停/下一首、单指拖动位置、双指捏合或拖拽右下角 `⤡` 随意放大缩小、单击隐藏全部 UI 只看纯净视频！
 * 2. 文档桌面小窗（PDF / Word / Excel / PPT / TXT / MD）：与视频小窗完全同款交互框架，退回桌面后依然可以上下滑动阅读文档、点击 `A-`/`A+` 或双指缩放文字与页面、拖动底部页码进度条或点击 `|◀` `▶|` 翻页、拖拽右下角 `⤡` 随意放大缩小窗口！
 */
/**
 * 独立前台保活服务 (GmyDesktopFloatingService)：
 * - 解决 vivo OriginOS / 小米 HyperOS / Android 17 在用户按 Home 退回手机桌面后，
 *   系统因无前台服务而自动回收/隐藏 `WindowManager` 桌面悬浮窗的问题！
 * - 无论是视频小窗还是文档小窗，退回桌面后均由本前台服务稳定托管，支持随时拉进度条、切集、翻页、缩放与拖动。
 */
class GmyDesktopFloatingService : Service() {
    private var mediaSession: MediaSession? = null
    private val notifHandler = Handler(Looper.getMainLooper())
    private var mediaSyncRunnable: Runnable? = null
    private var lastNotifTitle: String = "视频小窗"
    private var lastNotifSubtitle: String = "桌面视频小窗播放中"
    private var isMediaControlsShown: Boolean = false
    private val thumbCache = mutableMapOf<String, Bitmap>()
    private val thumbLoadingPaths = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val session = MediaSession(this, "GmyVideoOverlayMediaSession")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                dispatchOverlayPlayState(wantPlay = true)
            }

            override fun onPause() {
                dispatchOverlayPlayState(wantPlay = false)
            }

            override fun onSkipToPrevious() {
                dispatchMediaAction(ACTION_MEDIA_PREV)
            }

            override fun onSkipToNext() {
                dispatchMediaAction(ACTION_MEDIA_NEXT)
            }

            override fun onSeekTo(pos: Long) {
                val target = pos.coerceAtLeast(0L)
                if (GmyDesktopFloatingWindowController.hasLiveVideoPlayer) {
                    GmyDesktopFloatingWindowController.seekVideoOverlayTo(target)
                } else {
                    GmyTextEditorSessionManager.onInAppMediaSeekTo?.invoke(target)
                }
                GmyTextEditorSessionManager.activeVideoPositionMs = target
                refreshNotificationFromLivePlayer()
            }
        })
        mediaSession = session
    }

    private fun dispatchOverlayPlayState(wantPlay: Boolean) {
        if (GmyDesktopFloatingWindowController.hasLiveVideoPlayer) {
            val currentlyPlaying = GmyDesktopFloatingWindowController.isVideoOverlayPlayingNow
            if (currentlyPlaying != wantPlay) {
                GmyDesktopFloatingWindowController.handleMediaControlAction(ACTION_MEDIA_PLAY_PAUSE)
            }
        } else {
            val currentlyPlaying = GmyTextEditorSessionManager.isVideoActivelyPlaying
            if (currentlyPlaying != wantPlay) {
                GmyTextEditorSessionManager.onInAppMediaAction?.invoke(ACTION_MEDIA_PLAY_PAUSE)
            }
        }
        notifHandler.postDelayed({ refreshNotificationFromLivePlayer() }, 90L)
    }

    private fun dispatchMediaAction(action: String) {
        if (GmyDesktopFloatingWindowController.isShowingOverlay &&
            (GmyDesktopFloatingWindowController.hasActiveVideoOverlay || GmyDesktopFloatingWindowController.hasLiveVideoPlayer)
        ) {
            GmyDesktopFloatingWindowController.handleMediaControlAction(action)
        } else {
            GmyTextEditorSessionManager.onInAppMediaAction?.invoke(action)
        }
        notifHandler.postDelayed({ refreshNotificationFromLivePlayer() }, 90L)
    }

    private fun refreshNotificationFromLivePlayer() {
        if (!isMediaControlsShown) return
        val curTitle = GmyTextEditorSessionManager.activeVideoFileItem?.name ?: lastNotifTitle
        val (playingNow, _, _) = resolveLivePlaybackSnapshot()
        ensureForegroundNotification(
            title = curTitle,
            subtitle = when {
                GmyTextEditorSessionManager.isAudioOnlyBackgroundMode -> "后台音频播放中 · 可直接控制播停或切集"
                playingNow -> "桌面视频小窗播放中 · 通知栏可随时暂停或切集"
                else -> "桌面视频小窗已暂停 · 点击播放继续观看"
            },
            showMediaControls = true,
            isPlaying = playingNow
        )
    }

    private fun resolveLivePlaybackSnapshot(): Triple<Boolean, Long, Long> {
        return if (GmyDesktopFloatingWindowController.hasLiveVideoPlayer) {
            GmyDesktopFloatingWindowController.getVideoOverlayPlaybackSnapshot()
        } else {
            Triple(
                GmyTextEditorSessionManager.isVideoActivelyPlaying,
                GmyTextEditorSessionManager.activeVideoPositionMs,
                GmyTextEditorSessionManager.activeVideoDurationMs
            )
        }
    }

    private fun startMediaSyncTicker() {
        stopMediaSyncTicker()
        val r = object : Runnable {
            override fun run() {
                if (!isMediaControlsShown) return
                val (playingNow, posMs, durMs) = resolveLivePlaybackSnapshot()
                updateMediaSessionState(
                    title = GmyTextEditorSessionManager.activeVideoFileItem?.name ?: lastNotifTitle,
                    subtitle = lastNotifSubtitle,
                    isPlaying = playingNow,
                    positionMs = posMs,
                    durationMs = durMs
                )
                notifHandler.postDelayed(this, 850L)
            }
        }
        mediaSyncRunnable = r
        notifHandler.postDelayed(r, 850L)
    }

    private fun stopMediaSyncTicker() {
        mediaSyncRunnable?.let { notifHandler.removeCallbacks(it) }
        mediaSyncRunnable = null
    }

    private fun requestVideoThumbAsync(videoPath: String) {
        if (videoPath.isBlank() || thumbCache.containsKey(videoPath) || !thumbLoadingPaths.add(videoPath)) return
        Thread {
            val bmp = runCatching {
                val actual = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(videoPath), applicationContext)
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(actual.absolutePath)
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
            notifHandler.post {
                thumbLoadingPaths.remove(videoPath)
                if (bmp != null) {
                    thumbCache[videoPath] = bmp
                    if (isMediaControlsShown) {
                        refreshNotificationFromLivePlayer()
                    }
                }
            }
        }.start()
    }

    private fun updateMediaSessionState(
        title: String,
        subtitle: String,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long
    ) {
        val session = mediaSession ?: return
        runCatching {
            session.isActive = true
            val itemPath = GmyTextEditorSessionManager.activeVideoFileItem?.path.orEmpty()
            val art = thumbCache[itemPath]
            if (art == null && itemPath.isNotBlank()) {
                requestVideoThumbAsync(itemPath)
            }
            val displayTitle = File(title).nameWithoutExtension.ifBlank { title }
            val metaBuilder = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, displayTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
            if (art != null) {
                metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            }
            session.setMetadata(metaBuilder.build())

            val stateFlags = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SEEK_TO
            val pbState = PlaybackState.Builder()
                .setActions(stateFlags)
                .setState(
                    if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    positionMs.coerceAtLeast(0L),
                    if (isPlaying) 1.0f else 0f
                )
                .build()
            session.setPlaybackState(pbState)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_STOP_OVERLAY -> {
                isMediaControlsShown = false
                stopMediaSyncTicker()
                runCatching { mediaSession?.isActive = false }
                GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                GmyTextEditorSessionManager.onPauseInAppVideoPlayer?.invoke()
                GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MEDIA_PREV, ACTION_MEDIA_PLAY_PAUSE, ACTION_MEDIA_NEXT -> {
                dispatchMediaAction(action)
                return START_NOT_STICKY
            }
            ACTION_START_AUDIO_NOTIFICATION -> {
                // 后台纯音频模式：绝不弹出任何视频小窗，仅在通知栏提供「上一首 / 暂停·播放 / 下一首 / 关闭」控制！
                GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
                val title = GmyTextEditorSessionManager.activeVideoFileItem?.name ?: "后台纯音频播放"
                ensureForegroundNotification(
                    title = title,
                    subtitle = "后台纯音频听音中 · 通知栏可随时暂停或切集",
                    showMediaControls = true,
                    isPlaying = GmyTextEditorSessionManager.isVideoActivelyPlaying
                )
                return START_NOT_STICKY
            }
            ACTION_SHOW_VIDEO -> {
                // 启动桌面视频小窗前，必须先暂停应用内播放器，彻底消除“画面暂停但后台仍在放声音”的双重漏音 Bug！
                GmyTextEditorSessionManager.onPauseInAppVideoPlayer?.invoke()
                val playlist = GmyTextEditorSessionManager.activeVideoPlaylist.ifEmpty {
                    listOfNotNull(GmyTextEditorSessionManager.activeVideoFileItem)
                }
                val title = playlist.getOrNull(GmyTextEditorSessionManager.activeVideoIndex)?.name ?: "视频小窗播放中"
                ensureForegroundNotification(
                    title = title,
                    subtitle = if (GmyTextEditorSessionManager.isVideoActivelyPlaying) {
                        "桌面视频小窗播放中 · 通知栏可随时暂停或切集"
                    } else {
                        "桌面视频小窗已暂停 · 点击播放继续观看"
                    },
                    showMediaControls = true,
                    isPlaying = GmyTextEditorSessionManager.isVideoActivelyPlaying
                )
                if (playlist.isNotEmpty() && GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                    if (GmyTextEditorSessionManager.isVideoOverlayCollapsed) {
                        GmyDesktopFloatingWindowController.showCollapsedEdgeBubbleOverlay(
                            context = applicationContext,
                            isVideo = true,
                            fileExt = "mp4",
                            dockOnLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft
                        )
                    } else {
                        GmyDesktopFloatingWindowController.showVideoDesktopOverlay(
                            context = applicationContext,
                            playlist = playlist,
                            startIndex = GmyTextEditorSessionManager.activeVideoIndex,
                            startPositionMs = GmyTextEditorSessionManager.activeVideoPositionMs,
                            videoAspect = GmyTextEditorSessionManager.activeVideoAspectRatio.toFloat().coerceIn(0.48f, 2.25f),
                            autoPlay = GmyTextEditorSessionManager.isVideoActivelyPlaying,
                            onOverlayStateChanged = { trackName, playingNow ->
                                ensureForegroundNotification(
                                    title = trackName,
                                    subtitle = if (playingNow) "桌面视频小窗播放中 · 通知栏可随时暂停或切集" else "桌面视频小窗已暂停",
                                    showMediaControls = true,
                                    isPlaying = playingNow
                                )
                            }
                        )
                    }
                }
            }
            ACTION_SHOW_MUSIC -> {
                val curSong = GmyMusicController.activeSongState
                ensureForegroundNotification(
                    title = curSong?.title ?: "音乐播放中",
                    subtitle = "小小模式桌面悬浮球运行中",
                    showMediaControls = true,
                    isPlaying = GmyMusicController.controller?.isPlaying == true
                )
                if (curSong != null && GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                    GmyDesktopFloatingWindowController.showMusicDesktopBubbleOverlay(applicationContext)
                }
            }
            ACTION_SHOW_DOCUMENT -> {
                val activeSession = GmyTextEditorSessionManager.activeSession
                val targetDoc = GmyTextEditorSessionManager.minimizedCustomFileItem ?: activeSession?.fileItem
                ensureForegroundNotification(
                    title = targetDoc?.name ?: "文档悬浮小窗",
                    subtitle = "桌面文档小窗运行中 · 支持翻页与无级缩放",
                    showMediaControls = false,
                    isPlaying = false
                )
                if (targetDoc != null && GmyDesktopFloatingWindowController.canDrawSystemOverlays(this)) {
                    val pages = if (GmyTextEditorSessionManager.minimizedCustomFileItem != null &&
                        GmyTextEditorSessionManager.minimizedDocPages.isNotEmpty()
                    ) {
                        GmyTextEditorSessionManager.minimizedDocPages
                    } else {
                        val raw = activeSession?.textFieldValue?.text.orEmpty()
                        if (raw.length <= 1800) listOf(raw.ifBlank { "（空文档）" }) else raw.chunked(1800)
                    }
                    if (!GmyTextEditorSessionManager.isFloatingWindowExpanded) {
                        // 若用户在应用内已缩小为侧边小图标，退回手机桌面后绝不自动弹开大窗口，继续保持精致的贴边小图标！
                        GmyDesktopFloatingWindowController.showCollapsedEdgeBubbleOverlay(
                            context = applicationContext,
                            isVideo = false,
                            fileExt = targetDoc.extension.ifBlank { targetDoc.name.substringAfterLast('.', "pdf") },
                            dockOnLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft
                        )
                    } else {
                        GmyDesktopFloatingWindowController.showDocumentDesktopOverlay(
                            context = applicationContext,
                            fileItem = targetDoc,
                            pages = pages,
                            initialPageIndex = GmyTextEditorSessionManager.minimizedDocPageIndex,
                            pdfPreviewBitmap = null
                        )
                    }
                }
            }
            else -> {
                ensureForegroundNotification(
                    title = "GMY 媒体与悬浮窗服务",
                    subtitle = "运行中",
                    showMediaControls = false,
                    isPlaying = false
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun buildServicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, GmyDesktopFloatingService::class.java).apply { this.action = action }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, reqCode, i, flags)
    }

    private fun buildLaunchContentIntent(): PendingIntent? {
        val mainCls = runCatching { Class.forName("com.gmy.exploremanager.ui.MainActivity") }.getOrNull() ?: return null
        val launchIntent = Intent(this, mainCls).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        return PendingIntent.getActivity(
            this,
            4098,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureForegroundNotification(
        title: String,
        subtitle: String,
        showMediaControls: Boolean,
        isPlaying: Boolean
    ) {
        runCatching {
            lastNotifTitle = title
            lastNotifSubtitle = subtitle
            isMediaControlsShown = showMediaControls

            val channelId = "gmy_floating_overlay_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(channelId) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(channelId, "桌面悬浮小窗与后台听音", NotificationManager.IMPORTANCE_LOW)
                    )
                }
            }
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val displayTitle = File(title).nameWithoutExtension.ifBlank { title }
            builder
                .setContentTitle(displayTitle)
                .setContentText(subtitle)
                .setSmallIcon(if (isPlaying) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
            buildLaunchContentIntent()?.let { builder.setContentIntent(it) }

            if (showMediaControls) {
                val (_, posMs, durMs) = resolveLivePlaybackSnapshot()
                updateMediaSessionState(
                    title = title,
                    subtitle = subtitle,
                    isPlaying = isPlaying,
                    positionMs = posMs,
                    durationMs = durMs
                )
                val itemPath = GmyTextEditorSessionManager.activeVideoFileItem?.path.orEmpty()
                thumbCache[itemPath]?.let { builder.setLargeIcon(it) }

                builder.addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_previous,
                        "上一首",
                        buildServicePendingIntent(ACTION_MEDIA_PREV, 4101)
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                        if (isPlaying) "暂停" else "播放",
                        buildServicePendingIntent(ACTION_MEDIA_PLAY_PAUSE, 4102)
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_next,
                        "下一首",
                        buildServicePendingIntent(ACTION_MEDIA_NEXT, 4103)
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "关闭",
                        buildServicePendingIntent(ACTION_STOP_OVERLAY, 4104)
                    ).build()
                )
                mediaSession?.sessionToken?.let { token ->
                    builder.setStyle(
                        Notification.MediaStyle()
                            .setMediaSession(token)
                            .setShowActionsInCompactView(0, 1, 2)
                    )
                }
                if (mediaSyncRunnable == null) {
                    startMediaSyncTicker()
                }
            } else {
                stopMediaSyncTicker()
                runCatching { mediaSession?.isActive = false }
            }
            startForeground(4099, builder.build())
        }
    }

    override fun onDestroy() {
        isMediaControlsShown = false
        stopMediaSyncTicker()
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        GmyDesktopFloatingWindowController.dismissOverlay(releasePlayer = true)
        super.onDestroy()
    }

    companion object {
        const val ACTION_SHOW_VIDEO = "com.gmy.exploremanager.ACTION_SHOW_VIDEO_OVERLAY"
        const val ACTION_SHOW_MUSIC = "com.gmy.exploremanager.ACTION_SHOW_MUSIC_OVERLAY"
        const val ACTION_SHOW_DOCUMENT = "com.gmy.exploremanager.ACTION_SHOW_DOC_OVERLAY"
        const val ACTION_START_AUDIO_NOTIFICATION = "com.gmy.exploremanager.ACTION_START_AUDIO_NOTIF"
        const val ACTION_MEDIA_PREV = "com.gmy.exploremanager.ACTION_MEDIA_PREV"
        const val ACTION_MEDIA_PLAY_PAUSE = "com.gmy.exploremanager.ACTION_MEDIA_PLAY_PAUSE"
        const val ACTION_MEDIA_NEXT = "com.gmy.exploremanager.ACTION_MEDIA_NEXT"
        const val ACTION_STOP_OVERLAY = "com.gmy.exploremanager.ACTION_STOP_OVERLAY"

        fun startOverlayService(context: Context, action: String) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, GmyDesktopFloatingService::class.java).apply {
                this.action = action
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }
        }

        fun stopOverlayService(context: Context) {
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, GmyDesktopFloatingService::class.java))
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object GmyDesktopFloatingWindowController {
    private var windowManager: WindowManager? = null
    private var rootOverlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var overlayExoPlayer: ExoPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null

    private var overlayPlaylist: List<FileItem> = emptyList()
    private var overlayCurIdx: Int = 0
    private var overlayVideoAspect: Float = 16f / 9f
    private var overlayStateCallback: ((String, Boolean) -> Unit)? = null
    private var bubbleActionPopupView: View? = null

    val hasLiveVideoPlayer: Boolean
        get() = overlayExoPlayer != null

    val isShowingOverlay: Boolean
        get() = rootOverlayView != null

    @Volatile
    var isCollapsedBubbleShowing: Boolean = false
        private set

    @Volatile
    var isMusicOverlayShowing: Boolean = false
        private set

    private fun resolveBadgeStyle(isVideo: Boolean, rawExt: String): Pair<String, Int> {
        val spec = resolveLittleBallVisualSpec(
            kind = if (isVideo) LittleBallMediaKind.VIDEO else LittleBallMediaKind.DOCUMENT,
            rawExt = rawExt
        )
        return spec.badgeText to spec.accentArgb
    }

    private fun dismissBubblePopup() {
        val wm = windowManager
        val pop = bubbleActionPopupView
        if (wm != null && pop != null) {
            runCatching { wm.removeViewImmediate(pop) }
        }
        bubbleActionPopupView = null
    }

    fun showMusicDesktopBubbleOverlay(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (!canDrawSystemOverlays(appCtx)) return false
        val song = GmyMusicController.activeSongState ?: return false
        dismissBubblePopup()
        dismissOverlay(releasePlayer = true)

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        windowManager = wm
        val dm = appCtx.resources.displayMetrics
        val yOffset = ((GmyMusicController.floatingBubbleYFrac - 0.5f) * dm.heightPixels)

        var iconIv: ImageView? = null
        var rootV: View? = null
        val ok = UnifiedDesktopLittleBallHost.show(
            context = appCtx,
            wm = wm,
            kind = LittleBallMediaKind.MUSIC,
            fileExt = "mp3",
            dockOnLeft = GmyMusicController.floatingBubbleDockLeft,
            yOffsetPx = yOffset,
            sideActionLabel = "还原\n底栏",
            isPlayingProvider = { GmyMusicController.controller?.isPlaying == true },
            coverBitmap = GmyMusicController.activeAlbumBitmapState,
            onTapBall = { iv ->
                GmyMusicController.togglePlayPause()
                mainHandler.postDelayed({
                    UnifiedDesktopLittleBallHost.updatePlayPauseIcon(iv, GmyMusicController.controller?.isPlaying == true)
                }, 80L)
            },
            onCloseAction = {
                dismissOverlay(releasePlayer = false)
                GmyMusicController.dismissMiniPlayer(appCtx)
                GmyDesktopFloatingService.stopOverlayService(appCtx)
            },
            onRestoreSideAction = {
                GmyMusicController.isMiniBarFloatingMode = false
                bringAppToFrontForMusic(appCtx, "bar")
            },
            onFullscreenAction = {
                bringAppToFrontForMusic(appCtx, "full")
            },
            onDockUpdated = { left, offsetPx ->
                GmyMusicController.floatingBubbleDockLeft = left
                GmyMusicController.floatingBubbleYFrac = (0.5f + offsetPx / dm.heightPixels.coerceAtLeast(640)).coerceIn(0.14f, 0.84f)
            },
            onRegisterRoot = { rv, lp, iv ->
                rootV = rv
                rootOverlayView = rv
                overlayParams = lp
                iconIv = iv
                isCollapsedBubbleShowing = true
                isMusicOverlayShowing = true
            },
            onShowWheelPopup = { wv, _ ->
                bubbleActionPopupView = wv
            },
            onDismissWheelPopup = {
                dismissBubblePopup()
            }
        )
        if (ok) {
            val updater = object : Runnable {
                override fun run() {
                    if (rootOverlayView !== rootV || !isMusicOverlayShowing) return
                    runCatching {
                        UnifiedDesktopLittleBallHost.updatePlayPauseIcon(iconIv, GmyMusicController.controller?.isPlaying == true)
                    }
                    mainHandler.postDelayed(this, 300L)
                }
            }
            progressRunnable = updater
            mainHandler.post(updater)
        }
        return ok
    }

    /**
     * 在手机桌面或任意其他应用顶层显示统一「小小模式」悬浮球（MP4 / PDF / Word 等全格式与音乐模式 1:1 保持一致）。
     */
    fun showCollapsedEdgeBubbleOverlay(
        context: Context,
        isVideo: Boolean,
        fileExt: String,
        dockOnLeft: Boolean,
        keepVideoAudioAlive: Boolean = false
    ): Boolean {
        val appCtx = context.applicationContext
        if (!canDrawSystemOverlays(appCtx)) return false
        dismissBubblePopup()
        dismissOverlay(releasePlayer = !(isVideo && keepVideoAudioAlive))

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        windowManager = wm
        GmyTextEditorSessionManager.edgeBubbleDockOnLeft = dockOnLeft
        if (isVideo) {
            GmyTextEditorSessionManager.isVideoOverlayCollapsed = true
        } else {
            GmyTextEditorSessionManager.isFloatingWindowExpanded = false
        }

        fun restoreExpandedVideoOverlay() {
            dismissBubblePopup()
            GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
            if (overlayExoPlayer != null && overlayPlaylist.isNotEmpty()) {
                showVideoDesktopOverlay(
                    context = appCtx,
                    playlist = overlayPlaylist,
                    startIndex = overlayCurIdx,
                    startPositionMs = runCatching { overlayExoPlayer?.currentPosition ?: 0L }.getOrDefault(0L),
                    videoAspect = overlayVideoAspect,
                    onOverlayStateChanged = overlayStateCallback,
                    reuseExistingPlayer = true,
                    autoPlay = overlayExoPlayer?.isPlaying == true
                )
            } else {
                GmyDesktopFloatingService.startOverlayService(appCtx, GmyDesktopFloatingService.ACTION_SHOW_VIDEO)
            }
        }

        var rootV: View? = null
        var iconIv: ImageView? = null
        val ok = UnifiedDesktopLittleBallHost.show(
            context = appCtx,
            wm = wm,
            kind = if (isVideo) LittleBallMediaKind.VIDEO else LittleBallMediaKind.DOCUMENT,
            fileExt = fileExt,
            dockOnLeft = dockOnLeft,
            yOffsetPx = GmyTextEditorSessionManager.floatingBubbleYOffsetPx,
            sideActionLabel = "恢复\n小窗",
            isPlayingProvider = { overlayExoPlayer?.isPlaying == true },
            onTapBall = { iv ->
                if (isVideo) {
                    val p = overlayExoPlayer
                    if (p != null) {
                        if (p.isPlaying) p.pause() else p.play()
                        GmyTextEditorSessionManager.isVideoActivelyPlaying = p.isPlaying
                        UnifiedDesktopLittleBallHost.updatePlayPauseIcon(iv, p.isPlaying)
                        val curTitle = overlayPlaylist.getOrNull(overlayCurIdx)?.name ?: "MP4"
                        overlayStateCallback?.invoke(curTitle, p.isPlaying)
                    } else {
                        restoreExpandedVideoOverlay()
                    }
                } else {
                    GmyTextEditorSessionManager.isFloatingWindowExpanded = true
                    GmyDesktopFloatingService.startOverlayService(appCtx, GmyDesktopFloatingService.ACTION_SHOW_DOCUMENT)
                }
            },
            onCloseAction = {
                if (isVideo) {
                    GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
                    GmyTextEditorSessionManager.isVideoActivelyPlaying = false
                    GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                    dismissOverlay(releasePlayer = true)
                    GmyDesktopFloatingService.stopOverlayService(appCtx)
                } else {
                    GmyTextEditorSessionManager.isMinimized = false
                    GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                    dismissOverlay(releasePlayer = true)
                    GmyDesktopFloatingService.stopOverlayService(appCtx)
                }
            },
            onRestoreSideAction = {
                if (isVideo) {
                    restoreExpandedVideoOverlay()
                } else {
                    GmyTextEditorSessionManager.isFloatingWindowExpanded = true
                    GmyDesktopFloatingService.startOverlayService(appCtx, GmyDesktopFloatingService.ACTION_SHOW_DOCUMENT)
                }
            },
            onFullscreenAction = {
                if (isVideo) {
                    val curItem = overlayPlaylist.getOrNull(overlayCurIdx) ?: GmyTextEditorSessionManager.activeVideoFileItem
                    if (curItem != null) {
                        val pos = runCatching { overlayExoPlayer?.currentPosition ?: 0L }.getOrDefault(0L)
                        GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
                        GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
                        bringAppToFrontAndRestore(appCtx, curItem, pos)
                    }
                } else {
                    val targetDoc = GmyTextEditorSessionManager.minimizedCustomFileItem
                        ?: GmyTextEditorSessionManager.activeSession?.fileItem
                    if (targetDoc != null) {
                        GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                        GmyTextEditorSessionManager.isMinimized = false
                        bringAppToFrontAndRestore(appCtx, targetDoc, -1L)
                    }
                }
            },
            onDockUpdated = { left, offsetPx ->
                GmyTextEditorSessionManager.edgeBubbleDockOnLeft = left
                GmyTextEditorSessionManager.floatingBubbleYOffsetPx = offsetPx
            },
            onRegisterRoot = { rv, lp, iv ->
                rootV = rv
                rootOverlayView = rv
                overlayParams = lp
                iconIv = iv
                isCollapsedBubbleShowing = true
                isMusicOverlayShowing = false
            },
            onShowWheelPopup = { wv, _ ->
                bubbleActionPopupView = wv
            },
            onDismissWheelPopup = {
                dismissBubblePopup()
            }
        )

        if (ok && isVideo) {
            val bubbleUpdater = object : Runnable {
                override fun run() {
                    if (rootOverlayView !== rootV || overlayExoPlayer == null) return
                    runCatching {
                        val p = overlayExoPlayer
                        if (p != null) {
                            p.volume = if (GmyTextEditorSessionManager.isVideoMuteLocked) 0f else 1f
                            UnifiedDesktopLittleBallHost.updatePlayPauseIcon(iconIv, p.isPlaying)
                        }
                    }
                    mainHandler.postDelayed(this, 300L)
                }
            }
            progressRunnable = bubbleUpdater
            mainHandler.post(bubbleUpdater)

            videoOverlayActionDispatcher = { action ->
                val p = overlayExoPlayer
                when (action) {
                    GmyDesktopFloatingService.ACTION_MEDIA_PLAY_PAUSE -> {
                        if (p != null) {
                            if (p.isPlaying) p.pause() else p.play()
                            UnifiedDesktopLittleBallHost.updatePlayPauseIcon(iconIv, p.isPlaying)
                        }
                    }
                    GmyDesktopFloatingService.ACTION_MEDIA_PREV -> {
                        if (p != null && overlayCurIdx > 0 && overlayPlaylist.isNotEmpty()) {
                            overlayCurIdx--
                            val item = overlayPlaylist[overlayCurIdx]
                            val actualFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(item.path), appCtx)
                            p.setMediaItem(MediaItem.fromUri(Uri.fromFile(actualFile)))
                            p.prepare()
                            p.playWhenReady = true
                            GmyTextEditorSessionManager.activeVideoFileItem = item
                            GmyTextEditorSessionManager.activeVideoIndex = overlayCurIdx
                        }
                    }
                    GmyDesktopFloatingService.ACTION_MEDIA_NEXT -> {
                        if (p != null && overlayCurIdx < overlayPlaylist.lastIndex) {
                            overlayCurIdx++
                            val item = overlayPlaylist[overlayCurIdx]
                            val actualFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(item.path), appCtx)
                            p.setMediaItem(MediaItem.fromUri(Uri.fromFile(actualFile)))
                            p.prepare()
                            p.playWhenReady = true
                            GmyTextEditorSessionManager.activeVideoFileItem = item
                            GmyTextEditorSessionManager.activeVideoIndex = overlayCurIdx
                        }
                    }
                }
            }
        }
        return ok
    }

    val hasActiveVideoOverlay: Boolean
        get() = overlayExoPlayer != null && rootOverlayView != null

    val isVideoOverlayPlayingNow: Boolean
        get() = runCatching { overlayExoPlayer?.isPlaying == true }.getOrDefault(false)

    fun getVideoOverlayPlaybackSnapshot(): Triple<Boolean, Long, Long> {
        val p = overlayExoPlayer
        return if (p != null) {
            runCatching {
                Triple(
                    p.isPlaying,
                    p.currentPosition.coerceAtLeast(0L),
                    p.duration.coerceAtLeast(0L)
                )
            }.getOrDefault(Triple(GmyTextEditorSessionManager.isVideoActivelyPlaying, 0L, 0L))
        } else {
            Triple(
                GmyTextEditorSessionManager.isVideoActivelyPlaying,
                GmyTextEditorSessionManager.activeVideoPositionMs,
                GmyTextEditorSessionManager.activeVideoDurationMs
            )
        }
    }

    fun seekVideoOverlayTo(posMs: Long) {
        mainHandler.post {
            runCatching {
                overlayExoPlayer?.seekTo(posMs.coerceAtLeast(0L))
                GmyTextEditorSessionManager.activeVideoPositionMs = posMs.coerceAtLeast(0L)
            }
        }
    }

    private var videoOverlayActionDispatcher: ((String) -> Unit)? = null

    fun handleMediaControlAction(action: String) {
        mainHandler.post {
            videoOverlayActionDispatcher?.invoke(action)
        }
    }

    fun canDrawSystemOverlays(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }

    fun requestOverlayPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            mainHandler.post {
                Toast.makeText(
                    context.applicationContext,
                    "请开启「悬浮窗 / 显示在其他应用上层」权限，退回桌面后即可正常操控小窗",
                    Toast.LENGTH_LONG
                ).show()
            }
            val opened = runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (!opened) {
                runCatching {
                    val fallback = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                }
            }
        }
    }

    fun dismissOverlay(releasePlayer: Boolean = true) {
        UnifiedDesktopLittleBallHost.clearTimers()
        dismissBubblePopup()
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
        val wm = windowManager
        val view = rootOverlayView
        if (wm != null && view != null) {
            runCatching { wm.removeViewImmediate(view) }
        }
        rootOverlayView = null
        overlayParams = null
        isCollapsedBubbleShowing = false
        isMusicOverlayShowing = false
        videoOverlayActionDispatcher = null
        if (releasePlayer) {
            runCatching {
                overlayExoPlayer?.stop()
                overlayExoPlayer?.release()
            }
            overlayExoPlayer = null
            overlayPlaylist = emptyList()
            overlayCurIdx = 0
            overlayStateCallback = null
        }
    }

    private fun dpToPx(context: Context, dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        ).roundToInt()
    }

    /**
     * 从桌面悬浮窗/轮盘唤回 MainActivity：
     * 关键：必须在悬浮窗 View 仍附着且可见的瞬间拉起 Activity（保留 Android 10~15 BAL 可见窗口豁免权），
     * 并在 280ms 后再延时销毁桌面悬浮窗，彻底修复“点击全屏无反应”的 Bug！
     */
    private fun launchMainActivityForRestore(
        context: Context,
        releaseOverlayPlayerOnCleanup: Boolean,
        stopServiceOnCleanup: Boolean,
        configureIntent: Intent.() -> Unit
    ) {
        val appCtx = context.applicationContext
        val mainCls = runCatching { Class.forName("com.gmy.exploremanager.ui.MainActivity") }.getOrNull()
        val intent = if (mainCls != null) {
            Intent(appCtx, mainCls).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
        } else {
            appCtx.packageManager.getLaunchIntentForPackage(appCtx.packageName) ?: Intent()
        }
        intent.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            configureIntent()
        }
        val optsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }

        val launchedViaPending = runCatching {
            val reqCode = ((System.currentTimeMillis() and 0x7FFF).toInt()) + 2000
            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pi = if (optsBundle != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.getActivity(appCtx, reqCode, intent, piFlags, optsBundle)
            } else {
                PendingIntent.getActivity(appCtx, reqCode, intent, piFlags)
            }
            pi.send()
            true
        }.getOrDefault(false)

        if (!launchedViaPending) {
            runCatching {
                if (optsBundle != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    appCtx.startActivity(intent, optsBundle)
                } else {
                    appCtx.startActivity(intent)
                }
            }
        } else {
            // 双重兜底：部分定制 ROM 对 PendingIntent 需要显式 startActivity 再推一次任务栈
            runCatching {
                if (optsBundle != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    appCtx.startActivity(intent, optsBundle)
                } else {
                    appCtx.startActivity(intent)
                }
            }
        }

        mainHandler.postDelayed({
            dismissOverlay(releasePlayer = releaseOverlayPlayerOnCleanup)
            if (stopServiceOnCleanup) {
                GmyDesktopFloatingService.stopOverlayService(appCtx)
            }
        }, 280L)
    }

    private fun bringAppToFrontForMusic(context: Context, restoreMode: String) {
        GmyTextEditorSessionManager.restoreViewerNonce++
        launchMainActivityForRestore(
            context = context,
            releaseOverlayPlayerOnCleanup = false,
            stopServiceOnCleanup = true
        ) {
            putExtra("gmy_restore_music_mode", restoreMode)
        }
    }

    private fun bringAppToFrontAndRestore(context: Context, fileItem: FileItem, resumePosMs: Long = -1L) {
        val appCtx = context.applicationContext
        if (resumePosMs >= 0L) {
            appCtx.getSharedPreferences("gmy_nextplayer_prefs", Context.MODE_PRIVATE)
                .edit()
                .putLong("pos_${fileItem.path.hashCode()}", resumePosMs)
                .apply()
            GmyTextEditorSessionManager.activeVideoPositionMs = resumePosMs
        }
        GmyTextEditorSessionManager.isMinimized = false
        GmyTextEditorSessionManager.isFloatingWindowExpanded = false
        GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
        GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = false
        GmyTextEditorSessionManager.minimizedCustomFileItem = fileItem
        GmyTextEditorSessionManager.restoreViewerNonce++

        launchMainActivityForRestore(
            context = appCtx,
            releaseOverlayPlayerOnCleanup = true,
            stopServiceOnCleanup = true
        ) {
            putExtra("gmy_restore_viewer_path", fileItem.path)
            putExtra("gmy_restore_viewer_pos_ms", resumePosMs)
            putExtra("gmy_restore_nonce", GmyTextEditorSessionManager.restoreViewerNonce)
        }
    }

    /**
     * 启动跨应用桌面【视频】可交互悬浮小窗：
     * - 使用 TextureView + 18dp 平滑圆角裁剪（彻底消除直角棱角，呈现预览图 2 的圆润卡片效果）
     * - 2.5dp 纤细蓝白进度条 + 自动隐藏/轻触显隐控制栏
     * - 轻靠左右边缘保持完整小窗形态；用力猛推边缘（≥44dp）则收起为预览图 1 的「贴边视频一条」形态（仅露出一段视频 + 单个播/停按钮，通知栏同步可随时控制，向内拉回或双击恢复完整小窗）
     */
    fun showVideoDesktopOverlay(
        context: Context,
        playlist: List<FileItem>,
        startIndex: Int,
        startPositionMs: Long,
        videoAspect: Float,
        onOverlayStateChanged: ((String, Boolean) -> Unit)? = null,
        reuseExistingPlayer: Boolean = false,
        autoPlay: Boolean = true
    ): Boolean {
        // 先强行暂停应用内播放器，彻底杜绝双 ExoPlayer 同时发声（暂停小窗画面后声音仍在播放的 Bug）
        GmyTextEditorSessionManager.onPauseInAppVideoPlayer?.invoke()
        val appCtx = context.applicationContext
        if (!canDrawSystemOverlays(appCtx)) {
            requestOverlayPermission(appCtx)
            return false
        }
        val canReuse = reuseExistingPlayer && overlayExoPlayer != null
        dismissOverlay(releasePlayer = !canReuse)

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        windowManager = wm
        val dm = appCtx.resources.displayMetrics
        var currentAspect = videoAspect.coerceIn(0.45f, 2.35f)
        fun computeDefaultWidth(aspect: Float): Int {
            return dpToPx(appCtx, if (aspect < 1f) 195f else 276f)
                .coerceIn(dpToPx(appCtx, 156f), (dm.widthPixels * 0.90f).toInt())
        }
        var curWidthPx = computeDefaultWidth(currentAspect)
        var curHeightPx = (curWidthPx / currentAspect).roundToInt()
            .coerceIn(dpToPx(appCtx, 112f), (dm.heightPixels * 0.78f).toInt())

        val lp = WindowManager.LayoutParams(
            curWidthPx,
            curHeightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((dm.widthPixels - curWidthPx) / 2).coerceAtLeast(16)
            y = ((dm.heightPixels - curHeightPx) / 3).coerceAtLeast(80)
        }
        overlayParams = lp

        var curIdx = startIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        overlayPlaylist = playlist
        overlayCurIdx = curIdx
        overlayVideoAspect = currentAspect
        overlayStateCallback = onOverlayStateChanged

        val player = if (canReuse && overlayExoPlayer != null) {
            overlayExoPlayer!!
        } else {
            ExoPlayer.Builder(appCtx).build().also {
                overlayExoPlayer = it
            }
        }
        player.volume = if (GmyTextEditorSessionManager.isVideoMuteLocked) 0f else 1f

        fun loadTrack(index: Int, seekMs: Long, shouldPlay: Boolean) {
            val item = playlist.getOrNull(index) ?: return
            val actualFile = NioPrivilegeArchiveProvider.resolveAccessibleFile(File(item.path), appCtx)
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(actualFile)))
            player.prepare()
            if (seekMs > 500L) player.seekTo(seekMs)
            player.volume = if (GmyTextEditorSessionManager.isVideoMuteLocked) 0f else 1f
            player.playWhenReady = shouldPlay
            GmyTextEditorSessionManager.activeVideoFileItem = item
            GmyTextEditorSessionManager.activeVideoIndex = index
            GmyTextEditorSessionManager.isVideoActivelyPlaying = shouldPlay
            overlayCurIdx = index
            val loadedRecord = VideoListeningAbStore.load(appCtx, item.path)
            ActiveVideoAbPlaybackBridge.syncFromRecord(item.path, loadedRecord)
        }
        if (!canReuse) {
            loadTrack(curIdx, startPositionMs, autoPlay)
        }
        videoOverlayActionDispatcher = { action ->
            when (action) {
                GmyDesktopFloatingService.ACTION_MEDIA_PREV -> {
                    if (curIdx > 0) {
                        curIdx--
                        loadTrack(curIdx, 0L, true)
                        onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", true)
                    }
                }
                GmyDesktopFloatingService.ACTION_MEDIA_NEXT -> {
                    if (curIdx < playlist.lastIndex) {
                        curIdx++
                        loadTrack(curIdx, 0L, true)
                        onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", true)
                    }
                }
                GmyDesktopFloatingService.ACTION_MEDIA_PLAY_PAUSE -> {
                    GmyTextEditorSessionManager.onPauseInAppVideoPlayer?.invoke()
                    if (player.isPlaying) {
                        player.pause()
                        GmyTextEditorSessionManager.isVideoActivelyPlaying = false
                        onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", false)
                    } else {
                        player.play()
                        GmyTextEditorSessionManager.isVideoActivelyPlaying = true
                        onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", true)
                    }
                }
            }
        }

        val cornerPx = dpToPx(appCtx, 18f).toFloat()
        var isEdgeTucked = false
        var tuckedDockLeft = false
        var savedFullWidthPx = curWidthPx
        var savedFullHeightPx = curHeightPx
        var savedFullX = lp.x

        val container = FrameLayout(appCtx).apply {
            clipToOutline = true
            elevation = dpToPx(appCtx, 8f).toFloat()
        }

        fun applyContainerCornerStyle(tucked: Boolean, dockLeft: Boolean) {
            val radii = if (!tucked) {
                floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, cornerPx, cornerPx, cornerPx, cornerPx)
            } else if (dockLeft) {
                floatArrayOf(0f, 0f, cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f)
            } else {
                floatArrayOf(cornerPx, cornerPx, 0f, 0f, 0f, 0f, cornerPx, cornerPx)
            }
            container.background = GradientDrawable().apply {
                setColor(android.graphics.Color.BLACK)
                cornerRadii = radii
            }
            container.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    val pad = cornerPx.roundToInt()
                    when {
                        !tucked -> outline.setRoundRect(0, 0, v.width, v.height, cornerPx)
                        dockLeft -> outline.setRoundRect(-pad, 0, v.width, v.height, cornerPx)
                        else -> outline.setRoundRect(0, 0, v.width + pad, v.height, cornerPx)
                    }
                }
            }
            container.invalidateOutline()
        }
        applyContainerCornerStyle(tucked = false, dockLeft = false)

        val playerView = createRoundedTexturePlayerView(appCtx).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            this.player = player
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        container.addView(playerView)

        fun crispBtn(kind: DesktopVectorIconKind, sizeDp: Float, tint: Int = android.graphics.Color.WHITE): ImageView {
            val szPx = dpToPx(appCtx, sizeDp)
            return ImageView(appCtx).apply {
                setImageBitmap(createCrispDesktopIconBitmap(appCtx, kind, sizeDp * 0.72f, tint))
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(szPx, szPx)
            }
        }

        // 顶部栏：全屏展开 | 文件名 | 静音 | 后台听音频(纯白耳机图标) | 关闭
        val topBar = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xAA000000.toInt(), 0x00000000)
            )
            val padH = dpToPx(appCtx, 8f)
            val padV = dpToPx(appCtx, 5f)
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val btnFullscreen = crispBtn(DesktopVectorIconKind.FULLSCREEN, 26f).apply {
            setOnClickListener {
                val curItem = playlist.getOrNull(curIdx) ?: GmyTextEditorSessionManager.activeVideoFileItem ?: return@setOnClickListener
                val pos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                bringAppToFrontAndRestore(appCtx, curItem, pos)
            }
        }
        val titleView = TextView(appCtx).apply {
            text = playlist.getOrNull(curIdx)?.name ?: "视频小窗"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(appCtx, 4f)
                marginEnd = dpToPx(appCtx, 4f)
            }
        }

        fun refreshMuteIcon(iv: ImageView) {
            val muted = GmyTextEditorSessionManager.isVideoMuteLocked
            iv.setImageBitmap(
                createCrispDesktopIconBitmap(
                    appCtx,
                    if (muted) DesktopVectorIconKind.VOLUME_OFF else DesktopVectorIconKind.VOLUME_ON,
                    18f,
                    if (muted) 0xFFEF4444.toInt() else android.graphics.Color.WHITE
                )
            )
        }
        val btnMute = crispBtn(DesktopVectorIconKind.VOLUME_ON, 26f).apply {
            refreshMuteIcon(this)
            setOnClickListener {
                val next = !GmyTextEditorSessionManager.isVideoMuteLocked
                GmyTextEditorSessionManager.isVideoMuteLocked = next
                player.volume = if (next) 0f else 1f
                refreshMuteIcon(this)
            }
        }

        val btnClose = crispBtn(DesktopVectorIconKind.CLOSE, 26f).apply {
            setOnClickListener {
                GmyTextEditorSessionManager.isVideoActivelyPlaying = false
                GmyTextEditorSessionManager.isVideoOverlayCollapsed = false
                dismissOverlay(releasePlayer = true)
                GmyDesktopFloatingService.stopOverlayService(appCtx)
            }
        }

        fun animateAndCollapseVideoToBubble(dockOnLeft: Boolean) {
            val targetTx = if (dockOnLeft) -container.width * 0.45f else container.width * 0.45f
            container.animate()
                .scaleX(0.24f)
                .scaleY(0.24f)
                .alpha(0f)
                .translationX(targetTx)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    playerView.player = null
                    GmyTextEditorSessionManager.activeVideoPositionMs = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(startPositionMs)
                    GmyTextEditorSessionManager.isAudioOnlyBackgroundMode = true
                    showCollapsedEdgeBubbleOverlay(
                        context = appCtx,
                        isVideo = true,
                        fileExt = "mp4",
                        dockOnLeft = dockOnLeft,
                        keepVideoAudioAlive = true
                    )
                    onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "MP4 后台听音", player.isPlaying)
                }
                .start()
        }

        val btnMinVideo = crispBtn(DesktopVectorIconKind.HEADPHONES, 26f).apply {
            setOnClickListener {
                animateAndCollapseVideoToBubble(dockOnLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft)
            }
        }
        topBar.addView(btnFullscreen)
        topBar.addView(titleView)
        topBar.addView(btnMute)
        topBar.addView(btnMinVideo)
        topBar.addView(btnClose)
        container.addView(topBar)

        // 底部栏（2.5dp 纤薄蓝白进度条 + 纯白控制按钮）
        val bottomBar = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00000000, 0xB8000000.toInt())
            )
            val padH = dpToPx(appCtx, 10f)
            val padV = dpToPx(appCtx, 5f)
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        var isUserSeeking = false
        var progressFraction = 0f
        val slimProgressView = object : View(appCtx) {
            private val trackPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = 0x52FFFFFF
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
            }
            private val activePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3B82F6.toInt()
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
            }
            private val thumbPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = AndroidPaint.Style.FILL
            }
            private val trackPx = dpToPx(appCtx, 2.4f).toFloat().coerceAtLeast(3f)
            private val thumbR = dpToPx(appCtx, 4.8f).toFloat()

            override fun onDraw(canvas: AndroidCanvas) {
                super.onDraw(canvas)
                val padX = thumbR + dpToPx(appCtx, 4f)
                val startX = padX
                val endX = (width - padX).coerceAtLeast(startX + 1f)
                val cy = height * 0.5f
                val curX = startX + progressFraction.coerceIn(0f, 1f) * (endX - startX)
                trackPaint.strokeWidth = trackPx
                activePaint.strokeWidth = trackPx
                canvas.drawLine(startX, cy, endX, cy, trackPaint)
                canvas.drawLine(startX, cy, curX, cy, activePaint)
                canvas.drawCircle(curX, cy, thumbR, thumbPaint)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpToPx(appCtx, 18f)
            )
            setOnTouchListener { _, ev ->
                val padX = dpToPx(appCtx, 8.8f).toFloat()
                val usable = (width - padX * 2f).coerceAtLeast(1f)
                val frac = ((ev.x - padX) / usable).coerceIn(0f, 1f)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        isUserSeeking = true
                        progressFraction = frac
                        invalidate()
                        val dur = player.duration.coerceAtLeast(1L)
                        player.seekTo((dur * frac).toLong())
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isUserSeeking = false
                        val dur = player.duration.coerceAtLeast(1L)
                        player.seekTo((dur * frac).toLong())
                        true
                    }
                    else -> false
                }
            }
        }
        bottomBar.addView(slimProgressView)

        val controlsRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val btnPrev = ImageView(appCtx).apply {
            setImageBitmap(createCrispDesktopIconBitmap(appCtx, DesktopVectorIconKind.SKIP_PREV, 20f, android.graphics.Color.WHITE))
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(appCtx, 28f), 1f)
            setOnClickListener {
                if (playlist.isNotEmpty()) {
                    curIdx = if (curIdx > 0) curIdx - 1 else playlist.lastIndex
                    titleView.text = playlist[curIdx].name
                    loadTrack(curIdx, 0L, true)
                }
            }
        }
        var lastPlayIconPlaying: Boolean? = null
        val btnPlayPause = ImageView(appCtx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(appCtx, 30f), 1f)
            fun applyState(playingNow: Boolean) {
                if (lastPlayIconPlaying == playingNow) return
                lastPlayIconPlaying = playingNow
                setImageBitmap(
                    createCrispDesktopIconBitmap(
                        appCtx,
                        if (playingNow) DesktopVectorIconKind.PAUSE else DesktopVectorIconKind.PLAY,
                        23f,
                        android.graphics.Color.WHITE
                    )
                )
            }
            applyState(player.isPlaying)
            setOnClickListener {
                if (player.isPlaying) {
                    player.pause()
                    GmyTextEditorSessionManager.isVideoActivelyPlaying = false
                } else {
                    player.play()
                    GmyTextEditorSessionManager.isVideoActivelyPlaying = true
                }
                applyState(player.isPlaying)
                onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", player.isPlaying)
            }
        }
        val btnNext = ImageView(appCtx).apply {
            setImageBitmap(createCrispDesktopIconBitmap(appCtx, DesktopVectorIconKind.SKIP_NEXT, 20f, android.graphics.Color.WHITE))
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(appCtx, 28f), 1f)
            setOnClickListener {
                if (playlist.isNotEmpty()) {
                    curIdx = (curIdx + 1) % playlist.size
                    titleView.text = playlist[curIdx].name
                    loadTrack(curIdx, 0L, true)
                }
            }
        }
        val btnResizeCorner = ImageView(appCtx).apply {
            setImageBitmap(createCrispDesktopIconBitmap(appCtx, DesktopVectorIconKind.RESIZE, 15f, 0xCCFFFFFF.toInt()))
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dpToPx(appCtx, 26f), dpToPx(appCtx, 26f))
        }

        // 右下角拖拽无级放大与缩小整个桌面小窗
        var resizeStartRawX = 0f
        var resizeStartW = curWidthPx
        btnResizeCorner.setOnTouchListener { _, ev ->
            if (isEdgeTucked) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartRawX = ev.rawX
                    resizeStartW = lp.width
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = (ev.rawX - resizeStartRawX).roundToInt()
                    val newW = (resizeStartW + deltaX).coerceIn(dpToPx(appCtx, 155f), (dm.widthPixels * 0.94f).toInt())
                    val newH = (newW / currentAspect).roundToInt().coerceIn(dpToPx(appCtx, 106f), (dm.heightPixels * 0.84f).toInt())
                    lp.width = newW
                    lp.height = newH
                    savedFullWidthPx = newW
                    savedFullHeightPx = newH
                    runCatching { wm.updateViewLayout(container, lp) }
                    true
                }
                else -> true
            }
        }

        controlsRow.addView(btnPrev)
        controlsRow.addView(btnPlayPause)
        controlsRow.addView(btnNext)
        controlsRow.addView(btnResizeCorner)
        bottomBar.addView(controlsRow)
        container.addView(bottomBar)

        // 实时监听真实视频宽高比变化，避免竖屏/横屏视频被硬拉成正方框
        val videoSizeListener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0 && !isEdgeTucked) {
                    val realAspect = (videoSize.width.toFloat() / videoSize.height.toFloat()).coerceIn(0.45f, 2.35f)
                    if (kotlin.math.abs(realAspect - currentAspect) > 0.04f) {
                        currentAspect = realAspect
                        overlayVideoAspect = realAspect
                        val targetW = lp.width.coerceIn(dpToPx(appCtx, 156f), (dm.widthPixels * 0.90f).toInt())
                        val targetH = (targetW / realAspect).roundToInt()
                            .coerceIn(dpToPx(appCtx, 108f), (dm.heightPixels * 0.82f).toInt())
                        lp.width = targetW
                        lp.height = targetH
                        savedFullWidthPx = targetW
                        savedFullHeightPx = targetH
                        val maxXNow = (dm.widthPixels - lp.width).coerceAtLeast(0)
                        lp.x = lp.x.coerceIn(0, maxXNow)
                        runCatching { wm.updateViewLayout(container, lp) }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                GmyTextEditorSessionManager.isVideoActivelyPlaying = isPlaying
                onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = runCatching { player.duration.coerceAtLeast(0L) }.getOrDefault(0L)
                    if (dur > 0L) GmyTextEditorSessionManager.activeVideoDurationMs = dur
                    onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", player.isPlaying)
                }
            }
        }
        player.addListener(videoSizeListener)

        // 控制栏显隐与自动隐藏（默认进入即呈预览图 2 的纯净圆角小窗，轻触显隐控制栏，3秒无操作自动收起）
        var controlsVisible = false
        var autoHideRunnable: Runnable? = null
        fun setControlsOverlayVisible(show: Boolean) {
            controlsVisible = show && !isEdgeTucked
            val vis = if (controlsVisible) View.VISIBLE else View.GONE
            topBar.visibility = vis
            bottomBar.visibility = vis
        }
        setControlsOverlayVisible(false)
        fun scheduleAutoHideControls() {
            autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable {
                runCatching {
                    if (rootOverlayView === container && !isEdgeTucked && player.isPlaying && !isUserSeeking) {
                        setControlsOverlayVisible(false)
                    }
                }
            }
            autoHideRunnable = r
            mainHandler.postDelayed(r, 2800L)
        }

        // 切换到「图片 1：贴边只露出一截视频（无多余按键，通知栏可随时播/停）」模式，或恢复为「图片 2：正常圆角小窗」模式
        val peekWidthPx = dpToPx(appCtx, 42f)
        fun enterEdgeTuckedSliver(dockLeft: Boolean) {
            autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            if (!isEdgeTucked) {
                savedFullWidthPx = lp.width.coerceAtLeast(dpToPx(appCtx, 156f))
                savedFullHeightPx = lp.height.coerceAtLeast(dpToPx(appCtx, 106f))
                savedFullX = lp.x
            }
            isEdgeTucked = true
            tuckedDockLeft = dockLeft
            GmyTextEditorSessionManager.edgeBubbleDockOnLeft = dockLeft

            setControlsOverlayVisible(false)

            val pvLp = (playerView.layoutParams as FrameLayout.LayoutParams).apply {
                width = savedFullWidthPx
                height = savedFullHeightPx
                marginStart = if (dockLeft) -(savedFullWidthPx - peekWidthPx) else 0
            }
            playerView.layoutParams = pvLp

            lp.width = peekWidthPx
            lp.height = savedFullHeightPx
            lp.x = if (dockLeft) 0 else (dm.widthPixels - peekWidthPx).coerceAtLeast(0)
            applyContainerCornerStyle(tucked = true, dockLeft = dockLeft)
            container.scaleX = 1f
            container.scaleY = 1f
            container.alpha = 1f
            container.translationX = 0f
            runCatching { wm.updateViewLayout(container, lp) }
            container.post { container.invalidateOutline() }
            onOverlayStateChanged?.invoke(playlist.getOrNull(curIdx)?.name ?: "视频", player.isPlaying)
        }

        fun exitEdgeTuckedSliver() {
            if (!isEdgeTucked) return
            isEdgeTucked = false

            val pvLp = (playerView.layoutParams as FrameLayout.LayoutParams).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
                marginStart = 0
            }
            playerView.layoutParams = pvLp

            lp.width = savedFullWidthPx
            lp.height = savedFullHeightPx
            val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
            lp.x = if (tuckedDockLeft) dpToPx(appCtx, 12f).coerceIn(0, maxX)
            else (maxX - dpToPx(appCtx, 12f)).coerceIn(0, maxX)
            applyContainerCornerStyle(tucked = false, dockLeft = false)
            container.scaleX = 1f
            container.scaleY = 1f
            container.alpha = 1f
            container.translationX = 0f
            setControlsOverlayVisible(false)
            runCatching { wm.updateViewLayout(container, lp) }
            container.post { container.invalidateOutline() }
        }

        // 支持单指任意拖动、双指捏合缩放、轻触切换控制栏、贴边不自动变形，用力往边摁才缩成一截视频
        val scaleDetector = ScaleGestureDetector(appCtx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isEdgeTucked) return false
                val factor = detector.scaleFactor
                if (kotlin.math.abs(factor - 1f) > 0.005f) {
                    val newW = (lp.width * factor).roundToInt().coerceIn(dpToPx(appCtx, 155f), (dm.widthPixels * 0.94f).toInt())
                    val newH = (newW / currentAspect).roundToInt().coerceIn(dpToPx(appCtx, 106f), (dm.heightPixels * 0.84f).toInt())
                    lp.width = newW
                    lp.height = newH
                    savedFullWidthPx = newW
                    savedFullHeightPx = newH
                    runCatching { wm.updateViewLayout(container, lp) }
                }
                return true
            }
        })

        var dragStartX = 0f
        var dragStartY = 0f
        var paramStartX = 0
        var paramStartY = 0
        var movedSignificantly = false
        var pushCollapseSide = 0
        val pushTriggerPx = dpToPx(appCtx, 44f)
        val unfoldPullPx = dpToPx(appCtx, 22f)

        playerView.setOnTouchListener { view, ev ->
            if (!isEdgeTucked) {
                scaleDetector.onTouchEvent(ev)
                if (ev.pointerCount >= 2) {
                    movedSignificantly = true
                    return@setOnTouchListener true
                }
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = ev.rawX
                    dragStartY = ev.rawY
                    paramStartX = lp.x
                    paramStartY = lp.y
                    movedSignificantly = false
                    pushCollapseSide = 0
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - dragStartX).roundToInt()
                    val dy = (ev.rawY - dragStartY).roundToInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                        movedSignificantly = true
                        if (isEdgeTucked) {
                            // 贴边收起态：上下自由移动；往屏幕中心方向拖动超过 24dp 立即平滑展开为完整小窗
                            lp.y = (paramStartY + dy).coerceIn(24, (dm.heightPixels - lp.height).coerceAtLeast(24))
                            val pulledInward = if (tuckedDockLeft) dx >= unfoldPullPx else -dx >= unfoldPullPx
                            if (pulledInward) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                exitEdgeTuckedSliver()
                                paramStartX = lp.x
                                dragStartX = ev.rawX
                            } else {
                                runCatching { wm.updateViewLayout(container, lp) }
                            }
                        } else {
                            // 正常悬浮态：靠边放置不主动变形，只有用力向边缘外拖出 >=44dp 才触发贴边收起提示
                            val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
                            val rawX = paramStartX + dx
                            lp.x = rawX.coerceIn(0, maxX)
                            lp.y = (paramStartY + dy).coerceIn(24, (dm.heightPixels - lp.height).coerceAtLeast(24))
                            runCatching { wm.updateViewLayout(container, lp) }

                            val overshootLeft = -rawX
                            val overshootRight = rawX - maxX
                            val newSide = when {
                                overshootLeft >= pushTriggerPx -> -1
                                overshootRight >= pushTriggerPx -> 1
                                else -> 0
                            }
                            if (newSide != pushCollapseSide) {
                                pushCollapseSide = newSide
                                if (newSide != 0) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    topBar.visibility = View.VISIBLE
                                    titleView.text = if (newSide < 0) "◀ 松手贴边收起" else "松手贴边收起 ▶"
                                    titleView.setTextColor(0xFFF5B400.toInt())
                                    container.animate().scaleX(0.92f).scaleY(0.92f).alpha(0.86f)
                                        .translationX(if (newSide < 0) -dpToPx(appCtx, 12f).toFloat() else dpToPx(appCtx, 12f).toFloat())
                                        .setDuration(130L).start()
                                } else {
                                    titleView.text = playlist.getOrNull(curIdx)?.name ?: "视频小窗"
                                    titleView.setTextColor(android.graphics.Color.WHITE)
                                    if (!controlsVisible) topBar.visibility = View.GONE
                                    container.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0f)
                                        .setDuration(130L).start()
                                }
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val triggerSide = pushCollapseSide
                    pushCollapseSide = 0
                    if (isEdgeTucked) {
                        if (!movedSignificantly) {
                            exitEdgeTuckedSliver()
                        }
                    } else if (!movedSignificantly) {
                        setControlsOverlayVisible(!controlsVisible)
                        if (controlsVisible) {
                            scheduleAutoHideControls()
                        }
                    } else if (triggerSide != 0) {
                        enterEdgeTuckedSliver(dockLeft = triggerSide < 0)
                    } else {
                        titleView.text = playlist.getOrNull(curIdx)?.name ?: "视频小窗"
                        titleView.setTextColor(android.graphics.Color.WHITE)
                        if (!controlsVisible) topBar.visibility = View.GONE
                        container.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0f)
                            .setDuration(150L).start()
                    }
                    true
                }
                else -> false
            }
        }

        val updater = object : Runnable {
            override fun run() {
                if (rootOverlayView == null || overlayExoPlayer == null) return
                runCatching {
                    player.volume = if (GmyTextEditorSessionManager.isVideoMuteLocked) 0f else 1f
                    val playing = player.isPlaying
                    if (lastPlayIconPlaying != playing) {
                        lastPlayIconPlaying = playing
                        btnPlayPause.setImageBitmap(
                            createCrispDesktopIconBitmap(
                                appCtx,
                                if (playing) DesktopVectorIconKind.PAUSE else DesktopVectorIconKind.PLAY,
                                23f,
                                android.graphics.Color.WHITE
                            )
                        )
                    }
                    refreshMuteIcon(btnMute)

                    val pos = player.currentPosition.coerceAtLeast(0L)
                    // 同步执行已记忆的分段 AB 精听跳播，让桌面悬浮小窗也能跳过中间废话连贯磨耳朵
                    val curItemPath = playlist.getOrNull(curIdx)?.path.orEmpty()
                    if (curItemPath.isNotBlank() && ActiveVideoAbPlaybackBridge.videoPath == curItemPath) {
                        val jumpMs = ActiveVideoAbPlaybackBridge.evaluateNextJumpMs(pos, playing)
                        if (jumpMs != null) {
                            if (jumpMs < 0L) {
                                player.pause()
                            } else {
                                player.seekTo(jumpMs)
                            }
                        }
                    }

                    if (!isUserSeeking) {
                        val dur = player.duration.coerceAtLeast(1L)
                        progressFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        slimProgressView.invalidate()
                    }
                }
                mainHandler.postDelayed(this, 180L)
            }
        }
        progressRunnable = updater

        return runCatching {
            wm.addView(container, lp)
            rootOverlayView = container
            mainHandler.post(updater)
            true
        }.getOrDefault(false)
    }

    /**
     * 启动跨应用桌面【文档 (PDF / Word / Excel / PPT / TXT / MD)】可交互悬浮小窗：
     * 采用与视频小窗完全一致的交互架构（退回桌面依然可上下滑动看文档、A-/A+ 缩放字号、双指或右下角 `⤡` 随意放大缩小窗口、拉进度条或点上下页翻页！）
     */
    fun showDocumentDesktopOverlay(
        context: Context,
        fileItem: FileItem,
        pages: List<String>,
        initialPageIndex: Int = 0,
        pdfPreviewBitmap: Bitmap? = null
    ): Boolean {
        val appCtx = context.applicationContext
        if (!canDrawSystemOverlays(appCtx)) {
            requestOverlayPermission(appCtx)
            return false
        }
        dismissOverlay(releasePlayer = true)

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        windowManager = wm
        val dm = appCtx.resources.displayMetrics
        val initW = dpToPx(appCtx, GmyTextEditorSessionManager.floatingWindowWidthDp.coerceIn(220f, 360f))
        val initH = dpToPx(appCtx, GmyTextEditorSessionManager.floatingWindowHeightDp.coerceIn(250f, 480f))

        val lp = WindowManager.LayoutParams(
            initW,
            initH,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((dm.widthPixels - initW) / 2).coerceAtLeast(16)
            y = ((dm.heightPixels - initH) / 3).coerceAtLeast(80)
        }
        overlayParams = lp

        val safePages = if (pages.isNotEmpty()) pages else listOf("（文档内容为空）")
        var curPageIdx = initialPageIndex.coerceIn(0, safePages.lastIndex)
        var curTextSizeSp = GmyTextEditorSessionManager.minimizedDocFontSizeSp.coerceIn(9f, 28f)
        var desktopPdfZoomAction: ((Float) -> Unit)? = null

        val container = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xF5181C24.toInt())
                cornerRadius = dpToPx(appCtx, 14f).toFloat()
                setStroke(dpToPx(appCtx, 1.5f), 0xCCF5B400.toInt())
            }
            clipToOutline = true
        }

        // 1. 顶部拖拽与控制栏：左上角 `⛶` 全屏 | 标题与页码 | `A-` `A+` 字号缩放 | 右上角 `✕` 关闭
        val topBar = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF252A34.toInt())
            val padH = dpToPx(appCtx, 8f)
            val padV = dpToPx(appCtx, 6f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val btnFullscreen = TextView(appCtx).apply {
            text = "⛶"
            setTextColor(0xFFF5B400.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dpToPx(appCtx, 4f), dpToPx(appCtx, 2f), dpToPx(appCtx, 8f), dpToPx(appCtx, 2f))
            setOnClickListener {
                bringAppToFrontAndRestore(appCtx, fileItem)
            }
        }

        val titleView = TextView(appCtx).apply {
            text = "${fileItem.name} (${curPageIdx + 1}/${safePages.size})"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val contentTextView = TextView(appCtx).apply {
            text = safePages[curPageIdx]
            setTextColor(0xFFE5E7EB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, curTextSizeSp)
            setLineSpacing(dpToPx(appCtx, 3f).toFloat(), 1.15f)
            val pad = dpToPx(appCtx, 10f)
            setPadding(pad, pad, pad, pad)
        }

        val btnFontMinus = TextView(appCtx).apply {
            text = "A-"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, AndroidTypeface.BOLD)
            setPadding(dpToPx(appCtx, 10f), dpToPx(appCtx, 4f), dpToPx(appCtx, 10f), dpToPx(appCtx, 4f))
            background = GradientDrawable().apply {
                setColor(0xFF334155.toInt())
                cornerRadius = dpToPx(appCtx, 7f).toFloat()
            }
            setOnClickListener {
                curTextSizeSp = (curTextSizeSp - 1.5f).coerceIn(8f, 30f)
                GmyTextEditorSessionManager.minimizedDocFontSizeSp = curTextSizeSp
                contentTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, curTextSizeSp)
                desktopPdfZoomAction?.invoke(-0.5f)
            }
        }

        val btnFontPlus = TextView(appCtx).apply {
            text = "A+"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, AndroidTypeface.BOLD)
            setPadding(dpToPx(appCtx, 10f), dpToPx(appCtx, 4f), dpToPx(appCtx, 10f), dpToPx(appCtx, 4f))
            background = GradientDrawable().apply {
                setColor(0xFF334155.toInt())
                cornerRadius = dpToPx(appCtx, 7f).toFloat()
            }
            setOnClickListener {
                curTextSizeSp = (curTextSizeSp + 1.5f).coerceIn(8f, 30f)
                GmyTextEditorSessionManager.minimizedDocFontSizeSp = curTextSizeSp
                contentTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, curTextSizeSp)
                desktopPdfZoomAction?.invoke(0.6f)
            }
        }

        val btnClose = TextView(appCtx).apply {
            text = "✕"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dpToPx(appCtx, 8f), dpToPx(appCtx, 2f), dpToPx(appCtx, 4f), dpToPx(appCtx, 2f))
            setOnClickListener {
                GmyTextEditorSessionManager.isMinimized = false
                GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                dismissOverlay(releasePlayer = true)
            }
        }

        // 平滑收缩贴边动画（220ms 缩放 + 淡出 + 滑向对应侧边，杜绝瞬间闪切！）
        fun animateAndCollapseDocToEdge(dockOnLeft: Boolean) {
            val targetTx = if (dockOnLeft) -container.width * 0.45f else container.width * 0.45f
            container.animate()
                .scaleX(0.24f)
                .scaleY(0.24f)
                .alpha(0f)
                .translationX(targetTx)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    showCollapsedEdgeBubbleOverlay(
                        context = appCtx,
                        isVideo = false,
                        fileExt = fileItem.extension.ifBlank { fileItem.name.substringAfterLast('.', "pdf") },
                        dockOnLeft = dockOnLeft
                    )
                }
                .start()
        }

        // 按住顶栏可自由拖动文档小窗：轻轻靠边仅对齐边缘不误收起；用力继续往屏幕外推超过 44dp 才会弹出收起提示并伴随震动反馈，松手平滑动画收起！
        var dragStartX = 0f
        var dragStartY = 0f
        var paramStartX = 0
        var paramStartY = 0
        var pushCollapseSide = 0 // -1 = 左推收起, 0 = 正常停靠, 1 = 右推收起
        val pushTriggerPx = dpToPx(appCtx, 44f)
        topBar.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = ev.rawX
                    dragStartY = ev.rawY
                    paramStartX = lp.x
                    paramStartY = lp.y
                    pushCollapseSide = 0
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - dragStartX).roundToInt()
                    val dy = (ev.rawY - dragStartY).roundToInt()
                    val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
                    val rawX = paramStartX + dx
                    lp.x = rawX.coerceIn(0, maxX)
                    lp.y = (paramStartY + dy).coerceIn(24, (dm.heightPixels - lp.height).coerceAtLeast(24))
                    runCatching { wm.updateViewLayout(container, lp) }

                    val overshootLeft = -rawX
                    val overshootRight = rawX - maxX
                    val newSide = when {
                        overshootLeft >= pushTriggerPx -> -1
                        overshootRight >= pushTriggerPx -> 1
                        else -> 0
                    }
                    if (newSide != pushCollapseSide) {
                        pushCollapseSide = newSide
                        if (newSide != 0) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            titleView.text = if (newSide < 0) "◀ 松手收起为小小模式" else "松手收起为小小模式 ▶"
                            titleView.setTextColor(0xFFF5B400.toInt())
                            container.animate().scaleX(0.88f).scaleY(0.88f).alpha(0.82f)
                                .translationX(if (newSide < 0) -dpToPx(appCtx, 14f).toFloat() else dpToPx(appCtx, 14f).toFloat())
                                .setDuration(130L).start()
                        } else {
                            titleView.text = "${fileItem.name} (${curPageIdx + 1}/${safePages.size})"
                            titleView.setTextColor(android.graphics.Color.WHITE)
                            container.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0f)
                                .setDuration(130L).start()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val triggerSide = pushCollapseSide
                    pushCollapseSide = 0
                    if (triggerSide != 0) {
                        animateAndCollapseDocToEdge(dockOnLeft = triggerSide < 0)
                    } else {
                        titleView.text = "${fileItem.name} (${curPageIdx + 1}/${safePages.size})"
                        titleView.setTextColor(android.graphics.Color.WHITE)
                        container.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0f)
                            .setDuration(150L).start()
                    }
                    true
                }
                else -> true
            }
        }

        val btnMinDoc = TextView(appCtx).apply {
            text = "—"
            setTextColor(0xFFE5E7EB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dpToPx(appCtx, 8f), dpToPx(appCtx, 2f), dpToPx(appCtx, 6f), dpToPx(appCtx, 2f))
            setOnClickListener {
                animateAndCollapseDocToEdge(dockOnLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft)
            }
        }
        topBar.addView(btnFullscreen)
        topBar.addView(titleView)
        topBar.addView(btnFontMinus)
        topBar.addView(btnFontPlus)
        topBar.addView(btnMinDoc)
        topBar.addView(btnClose)
        container.addView(topBar)

        // 2. 中间可上下自由滚动、双指可缩放字号与插图的文档阅读区
        val scrollView = ScrollView(appCtx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val bodyLinear = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val isPdfFile = fileItem.name.endsWith(".pdf", ignoreCase = true)
        var desktopPdfZoom = 1.0f
        var desktopMjPdfView: PDFView? = null
        if (isPdfFile) {
            // 桌面悬浮 PDF 小窗：唯一采用 MJ PDF 统一引擎（10x 清晰缩放、双击缩放、A-/A+ 缩放与翻页）
            val pv = createGmyMjPdfView(
                context = appCtx,
                file = File(fileItem.path),
                initialPage = curPageIdx,
                nightMode = false,
                spacingDp = 6,
                onPageChanged = { page, pageCount ->
                    curPageIdx = page
                    GmyTextEditorSessionManager.minimizedDocPageIndex = page
                    val total = pageCount.coerceAtLeast(safePages.size)
                    titleView.text = "${fileItem.name} (${page + 1}/$total)"
                }
            ).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            desktopMjPdfView = pv
            desktopPdfZoomAction = { delta ->
                desktopPdfZoom = (pv.zoom + delta).coerceIn(1.0f, 8.0f)
                pv.zoomWithAnimation(desktopPdfZoom)
            }
            container.addView(pv)
        } else {
            bodyLinear.addView(contentTextView)
            scrollView.addView(bodyLinear)
            container.addView(scrollView)
        }

        // 双指在文档内容区捏合：同时放大/缩小文档文字大小！
        val docPinchDetector = ScaleGestureDetector(appCtx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                if (kotlin.math.abs(factor - 1f) > 0.01f) {
                    curTextSizeSp = (curTextSizeSp * factor).coerceIn(8f, 30f)
                    GmyTextEditorSessionManager.minimizedDocFontSizeSp = curTextSizeSp
                    contentTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, curTextSizeSp)
                }
                return true
            }
        })
        scrollView.setOnTouchListener { _, ev ->
            docPinchDetector.onTouchEvent(ev)
            false
        }
        // 3. 底部控制栏（与视频小窗 1000001571.jpg 同款：页码进度条 + `|◀` 上一页 + 页码指示 + `▶|` 下一页 + 右下角 `⤡` 无级拉伸窗口大小！）
        val bottomBar = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF202530.toInt())
            val padH = dpToPx(appCtx, 8f)
            val padV = dpToPx(appCtx, 5f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val pageLabel = TextView(appCtx).apply {
            text = "第 ${curPageIdx + 1} / ${safePages.size} 页"
            setTextColor(0xFFF5B400.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val pageSeekBar = SeekBar(appCtx).apply {
            max = (safePages.size - 1).coerceAtLeast(1)
            progress = curPageIdx
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        fun updateDisplayedPage(newIdx: Int) {
            curPageIdx = newIdx.coerceIn(0, safePages.lastIndex)
            GmyTextEditorSessionManager.minimizedDocPageIndex = curPageIdx
            if (isPdfFile) {
                desktopMjPdfView?.jumpTo(curPageIdx, false)
            } else {
                contentTextView.text = safePages[curPageIdx]
                scrollView.scrollTo(0, 0)
            }
            titleView.text = "${fileItem.name} (${curPageIdx + 1}/${safePages.size})"
            pageLabel.text = "第 ${curPageIdx + 1} / ${safePages.size} 页"
            pageSeekBar.progress = curPageIdx
            scrollView.smoothScrollTo(0, 0)
        }

        pageSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && safePages.size > 1) {
                    updateDisplayedPage(progress)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        if (safePages.size > 1) {
            bottomBar.addView(pageSeekBar)
        }

        val navRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val btnPrevPage = TextView(appCtx).apply {
            text = "⏮ 上一页"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
            setPadding(dpToPx(appCtx, 6f), dpToPx(appCtx, 4f), dpToPx(appCtx, 6f), dpToPx(appCtx, 4f))
            setOnClickListener {
                if (curPageIdx > 0) updateDisplayedPage(curPageIdx - 1)
            }
        }

        val btnNextPage = TextView(appCtx).apply {
            text = "下一页 ⏭"
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
            setPadding(dpToPx(appCtx, 6f), dpToPx(appCtx, 4f), dpToPx(appCtx, 6f), dpToPx(appCtx, 4f))
            setOnClickListener {
                if (curPageIdx < safePages.lastIndex) updateDisplayedPage(curPageIdx + 1)
            }
        }

        val btnResizeCorner = TextView(appCtx).apply {
            text = "⤡"
            setTextColor(0xFFF5B400.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(dpToPx(appCtx, 10f), dpToPx(appCtx, 2f), dpToPx(appCtx, 4f), dpToPx(appCtx, 2f))
        }

        // 右下角 `⤡` 无级拖拽自由放大与缩小整个文档小窗的宽高
        var resizeStartX = 0f
        var resizeStartY = 0f
        var resizeInitW = initW
        var resizeInitH = initH
        btnResizeCorner.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartX = ev.rawX
                    resizeStartY = ev.rawY
                    resizeInitW = lp.width
                    resizeInitH = lp.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - resizeStartX).roundToInt()
                    val dy = (ev.rawY - resizeStartY).roundToInt()
                    lp.width = (resizeInitW + dx).coerceIn(dpToPx(appCtx, 180f), (dm.widthPixels * 0.96f).toInt())
                    lp.height = (resizeInitH + dy).coerceIn(dpToPx(appCtx, 180f), (dm.heightPixels * 0.86f).toInt())
                    runCatching { wm.updateViewLayout(container, lp) }
                    true
                }
                else -> true
            }
        }

        navRow.addView(btnPrevPage)
        navRow.addView(pageLabel)
        navRow.addView(btnNextPage)
        navRow.addView(btnResizeCorner)
        bottomBar.addView(navRow)
        container.addView(bottomBar)

        return runCatching {
            wm.addView(container, lp)
            rootOverlayView = container
            true
        }.getOrDefault(false)
    }
}

@Composable
fun GmyMinimizedTextEditorEdgeBubble(
    onRestoreSession: (FileItem) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val activeSession = GmyTextEditorSessionManager.activeSession
    val customItem = GmyTextEditorSessionManager.minimizedCustomFileItem
    val targetFileItem = customItem ?: activeSession?.fileItem ?: return
    if (!GmyTextEditorSessionManager.isMinimized) return

    val ext = targetFileItem.extension.ifBlank {
        targetFileItem.name.substringAfterLast('.', "txt")
    }.lowercase()
    val dirtyCount = GmyTextEditorSessionManager.sessions.count { it.isDirty }
    val previewTitle = if (customItem != null) {
        GmyTextEditorSessionManager.minimizedCustomTitle.ifBlank { targetFileItem.name }
    } else {
        targetFileItem.name
    }
    val docPages = remember(customItem, activeSession?.textFieldValue?.text) {
        if (customItem != null && GmyTextEditorSessionManager.minimizedDocPages.isNotEmpty()) {
            GmyTextEditorSessionManager.minimizedDocPages
        } else {
            val raw = activeSession?.textFieldValue?.text.orEmpty()
            if (raw.length <= 1800) listOf(raw.ifBlank { "（空文档）" })
            else raw.chunked(1800)
        }
    }
    val curPageIdx = GmyTextEditorSessionManager.minimizedDocPageIndex.coerceIn(0, (docPages.size - 1).coerceAtLeast(0))
    val currentPageText = docPages.getOrElse(curPageIdx) { GmyTextEditorSessionManager.minimizedCustomSnippet }
    val pdfBmp = if (customItem != null && ext == "pdf") GmyTextEditorSessionManager.minimizedPdfPreviewBitmap else null

    if (GmyTextEditorSessionManager.isFloatingWindowExpanded) {
        // 应用内文档悬浮小窗：顶部控制栏强制常驻置顶不被 PDFView 遮挡；轻靠边仅对齐不误收，用力往侧边推 >44dp 弹出提示并平滑动画收起！
        val wDp = GmyTextEditorSessionManager.floatingWindowWidthDp.coerceIn(195f, 380f)
        val hDp = GmyTextEditorSessionManager.floatingWindowHeightDp.coerceIn(220f, 520f)
        val docFontSp = GmyTextEditorSessionManager.minimizedDocFontSizeSp.coerceIn(8f, 28f)
        val scope = rememberCoroutineScope()
        val hostView = androidx.compose.ui.platform.LocalView.current
        var showMiniDocControls by remember { mutableStateOf(true) }
        var pushCollapseSide by remember { mutableIntStateOf(0) } // -1 左推, 0 正常, 1 右推
        var isCollapsingAnim by remember { mutableStateOf(false) }
        var collapseToLeft by remember { mutableStateOf(false) }

        val animScale by animateFloatAsState(
            targetValue = when {
                isCollapsingAnim -> 0.22f
                pushCollapseSide != 0 -> 0.88f
                else -> 1f
            },
            animationSpec = tween(durationMillis = if (isCollapsingAnim) 220 else 140),
            label = "mini_doc_scale"
        )
        val animAlpha by animateFloatAsState(
            targetValue = when {
                isCollapsingAnim -> 0f
                pushCollapseSide != 0 -> 0.82f
                else -> 1f
            },
            animationSpec = tween(durationMillis = if (isCollapsingAnim) 220 else 140),
            label = "mini_doc_alpha"
        )
        val animShiftX by animateFloatAsState(
            targetValue = when {
                isCollapsingAnim -> if (collapseToLeft) -160f else 160f
                pushCollapseSide < 0 -> -22f
                pushCollapseSide > 0 -> 22f
                else -> 0f
            },
            animationSpec = tween(durationMillis = if (isCollapsingAnim) 220 else 140),
            label = "mini_doc_shift_x"
        )

        fun triggerSmoothCollapse(dockLeft: Boolean) {
            if (isCollapsingAnim) return
            collapseToLeft = dockLeft
            isCollapsingAnim = true
            pushCollapseSide = 0
            scope.launch {
                kotlinx.coroutines.delay(220L)
                GmyTextEditorSessionManager.edgeBubbleDockOnLeft = dockLeft
                GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                isCollapsingAnim = false
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = Color(0xFF181C24),
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 16.dp,
                border = BorderStroke(
                    width = if (pushCollapseSide != 0) 2.dp else 1.2.dp,
                    color = if (pushCollapseSide != 0) GmyColors.AmberGold else GmyColors.AmberGold.copy(alpha = 0.65f)
                ),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (GmyTextEditorSessionManager.floatingWindowOffsetX + animShiftX).roundToInt(),
                            GmyTextEditorSessionManager.floatingWindowOffsetY.roundToInt()
                        )
                    }
                    .size(width = wDp.dp, height = hDp.dp)
                    .graphicsLayer {
                        scaleX = animScale
                        scaleY = animScale
                        alpha = animAlpha
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. 顶部拖拽与控制栏（显式高度 + zIndex 置顶，彻底修复应用内小窗顶栏被 PDFView 盖住的问题！）
                    if (showMiniDocControls) Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .zIndex(4f)
                            .background(Color(0xFF252A34))
                            .pointerInput(wDp) {
                                val screenWpx = context.resources.displayMetrics.widthPixels.toFloat()
                                val winWpx = with(density) { wDp.dp.toPx() }
                                val pushThresholdPx = with(density) { 44.dp.toPx() }
                                var rawDragX = GmyTextEditorSessionManager.floatingWindowOffsetX
                                detectDragGestures(
                                    onDragStart = {
                                        rawDragX = GmyTextEditorSessionManager.floatingWindowOffsetX
                                        pushCollapseSide = 0
                                    },
                                    onDragEnd = {
                                        val trigger = pushCollapseSide
                                        pushCollapseSide = 0
                                        if (trigger != 0) {
                                            triggerSmoothCollapse(dockLeft = trigger < 0)
                                        }
                                    },
                                    onDragCancel = {
                                        pushCollapseSide = 0
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val maxX = (screenWpx - winWpx).coerceAtLeast(0f)
                                    rawDragX += dragAmount.x
                                    GmyTextEditorSessionManager.floatingWindowOffsetX = rawDragX.coerceIn(0f, maxX)
                                    GmyTextEditorSessionManager.floatingWindowOffsetY =
                                        (GmyTextEditorSessionManager.floatingWindowOffsetY + dragAmount.y).coerceIn(36f, 1600f)

                                    val overshootLeft = -rawDragX
                                    val overshootRight = rawDragX - maxX
                                    val nextSide = when {
                                        overshootLeft >= pushThresholdPx -> -1
                                        overshootRight >= pushThresholdPx -> 1
                                        else -> 0
                                    }
                                    if (nextSide != pushCollapseSide) {
                                        pushCollapseSide = nextSide
                                        if (nextSide != 0) {
                                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                GmyDesktopFloatingWindowController.dismissOverlay()
                                GmyTextEditorSessionManager.isMinimized = false
                                GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                                onRestoreSession(targetFileItem)
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "恢复全屏", tint = GmyColors.AmberGold, modifier = Modifier.size(18.dp))
                        }
                        EditorFormatIconBadge(extension = ext, isDirty = dirtyCount > 0, sizeDp = 20)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = previewTitle,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "第 ${curPageIdx + 1}/${docPages.size} 页 · 双指或右下角可缩放",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // 加大版 A- / A+ 字号缩小与放大按钮（去除冗余「桌面」按钮，触控区更大更顺手）
                        Surface(
                            color = Color(0xFF334155),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(30.dp)
                                .clickable {
                                    GmyTextEditorSessionManager.minimizedDocFontSizeSp =
                                        (GmyTextEditorSessionManager.minimizedDocFontSizeSp - 1.5f).coerceIn(8f, 28f)
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("A-", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            color = Color(0xFF334155),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(30.dp)
                                .clickable {
                                    GmyTextEditorSessionManager.minimizedDocFontSizeSp =
                                        (GmyTextEditorSessionManager.minimizedDocFontSizeSp + 1.5f).coerceIn(8f, 28f)
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("A+", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        // 加大版最小化收起按钮（平滑动画收起到屏幕侧边悬浮球）
                        IconButton(
                            onClick = { triggerSmoothCollapse(dockLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Minimize, contentDescription = "收起到侧边悬浮点", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(
                            onClick = {
                                GmyDesktopFloatingWindowController.dismissOverlay()
                                GmyTextEditorSessionManager.isMinimized = false
                                GmyTextEditorSessionManager.isFloatingWindowExpanded = false
                                GmyTextEditorSessionManager.minimizedCustomFileItem = null
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "关闭小窗", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                        }
                    }

                    // 2. 中间可自由上下滚动、双指捏合可同时缩放窗口与字号的文档内容操作区（绝不误触跳转！）
                    val scrollState = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .zIndex(1f)
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { showMiniDocControls = !showMiniDocControls })
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    do {
                                        val ev = awaitPointerEvent()
                                        if (ev.changes.count { it.pressed } >= 2) {
                                            val z = ev.calculateZoom()
                                            if (z != 1f && z in 0.5f..2.0f) {
                                                GmyTextEditorSessionManager.minimizedDocFontSizeSp =
                                                    (GmyTextEditorSessionManager.minimizedDocFontSizeSp * z).coerceIn(8f, 28f)
                                                GmyTextEditorSessionManager.floatingWindowWidthDp =
                                                    (GmyTextEditorSessionManager.floatingWindowWidthDp * z).coerceIn(195f, 380f)
                                                GmyTextEditorSessionManager.floatingWindowHeightDp =
                                                    (GmyTextEditorSessionManager.floatingWindowHeightDp * z).coerceIn(220f, 520f)
                                            }
                                            ev.changes.forEach { it.consume() }
                                        }
                                    } while (ev.changes.any { it.pressed })
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        val isPdfDoc = ext.equals("pdf", ignoreCase = true)
                        if (isPdfDoc) {
                            // 应用内 PDF 小窗：唯一采用 MJ PDF 统一引擎（10x 无级放大、双击缩放、A-/A+ 缩放、选词复制与单击隐藏上下栏）
                            var miniPdfViewRef by remember(targetFileItem.path) { mutableStateOf<PDFView?>(null) }
                            var miniSelectedText by remember(targetFileItem.path) { mutableStateOf("") }
                            val miniClip = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }
                            val targetZoom = (docFontSp / 12f).coerceIn(1.0f, 6.0f)

                            LaunchedEffect(curPageIdx, miniPdfViewRef) {
                                miniPdfViewRef?.let { pv ->
                                    if (pv.currentPage != curPageIdx) {
                                        pv.jumpTo(curPageIdx, false)
                                    }
                                }
                            }
                            LaunchedEffect(targetZoom, miniPdfViewRef) {
                                miniPdfViewRef?.let { pv ->
                                    if (kotlin.math.abs(pv.zoom - targetZoom) > 0.08f) {
                                        pv.zoomWithAnimation(targetZoom)
                                    }
                                }
                            }

                            Box(modifier = Modifier.fillMaxSize()) {
                                AndroidView(
                                    factory = { ctx ->
                                        createGmyMjPdfView(
                                            context = ctx,
                                            file = File(targetFileItem.path),
                                            initialPage = curPageIdx,
                                            nightMode = false,
                                            spacingDp = 6,
                                            onPageChanged = { page, _ ->
                                                GmyTextEditorSessionManager.minimizedDocPageIndex = page
                                            },
                                            onSelectionChanged = { txt, _ ->
                                                miniSelectedText = txt
                                            },
                                            onSingleTap = { pv ->
                                                if (pv.hasTextSelection()) {
                                                    pv.clearTextSelection()
                                                    miniSelectedText = ""
                                                } else {
                                                    showMiniDocControls = !showMiniDocControls
                                                }
                                                true
                                            }
                                        ).also { miniPdfViewRef = it }
                                    },
                                    onRelease = { pv ->
                                        pv.recycle()
                                    },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clipToBounds()
                                )
                                if (miniSelectedText.isNotEmpty()) {
                                    GmyPdfSelectionFloatingMenu(
                                        pdfView = miniPdfViewRef,
                                        selectedText = miniSelectedText,
                                        file = File(targetFileItem.path),
                                        clipboardMgr = miniClip,
                                        nightMode = false,
                                        isMini = true,
                                        onClearSelection = { miniSelectedText = "" },
                                        onPasteText = { clip ->
                                            Toast.makeText(context, "剪贴板：${clip.take(32)}", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 6.dp, start = 6.dp, end = 6.dp)
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = currentPageText.ifBlank { "（当前页无可显示文本）" },
                                        color = Color(0xFFE5E7EB),
                                        fontSize = docFontSp.sp,
                                        lineHeight = (docFontSp * 1.45f).sp
                                    )
                                }
                            }
                        }
                    }

                    // 3. 底部翻页控制条（单击内容区可隐藏/呼出）
                    if (showMiniDocControls) Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF202530))
                            .padding(start = 8.dp, end = 6.dp, top = 2.dp, bottom = 4.dp)
                    ) {
                        if (docPages.size > 1) {
                            Slider(
                                value = curPageIdx.toFloat(),
                                onValueChange = { v ->
                                    GmyTextEditorSessionManager.minimizedDocPageIndex =
                                        v.roundToInt().coerceIn(0, docPages.lastIndex)
                                },
                                valueRange = 0f..docPages.lastIndex.toFloat().coerceAtLeast(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color(0xFF38BDF8),
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                enabled = curPageIdx > 0,
                                onClick = {
                                    if (curPageIdx > 0) {
                                        GmyTextEditorSessionManager.minimizedDocPageIndex = curPageIdx - 1
                                    }
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Default.SkipPrevious,
                                    contentDescription = "上一页",
                                    tint = if (curPageIdx > 0) Color.White else Color.White.copy(alpha = 0.3f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "第 ${curPageIdx + 1} / ${docPages.size} 页",
                                color = GmyColors.AmberGold,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                enabled = curPageIdx < docPages.lastIndex,
                                onClick = {
                                    if (curPageIdx < docPages.lastIndex) {
                                        GmyTextEditorSessionManager.minimizedDocPageIndex = curPageIdx + 1
                                    }
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Default.SkipNext,
                                    contentDescription = "下一页",
                                    tint = if (curPageIdx < docPages.lastIndex) Color.White else Color.White.copy(alpha = 0.3f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            // 右下角 `⤡` 无级拖拽调整文档小窗大小手柄（对标 1000001571.jpg 右下角缩放柄！）
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val dxDp = with(density) { dragAmount.x.toDp().value }
                                            val dyDp = with(density) { dragAmount.y.toDp().value }
                                            GmyTextEditorSessionManager.floatingWindowWidthDp =
                                                (GmyTextEditorSessionManager.floatingWindowWidthDp + dxDp).coerceIn(195f, 380f)
                                            GmyTextEditorSessionManager.floatingWindowHeightDp =
                                                (GmyTextEditorSessionManager.floatingWindowHeightDp + dyDp).coerceIn(220f, 520f)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.OpenInFull,
                                    contentDescription = "拖拽调整小窗大小",
                                    tint = GmyColors.AmberGold,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                // 用力推向屏幕左右边缘超过阈值时，在悬浮窗顶部浮现醒目提示胶囊（轻靠边不显示、不误收！）
                if (pushCollapseSide != 0) {
                    Surface(
                        color = GmyColors.AmberGold,
                        shape = RoundedCornerShape(999.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .zIndex(10f)
                    ) {
                        Text(
                            text = if (pushCollapseSide < 0) "◀ 松手贴边收起" else "松手贴边收起 ▶",
                            color = Color.Black,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
                }
            }
        }
        return
    }

    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val screenWPx = with(density) { cfg.screenWidthDp.dp.toPx() }
    val screenHPx = with(density) { cfg.screenHeightDp.dp.toPx() }
    val dockLeft = GmyTextEditorSessionManager.edgeBubbleDockOnLeft
    val initialYFrac = (0.5f + GmyTextEditorSessionManager.floatingBubbleYOffsetPx / screenHPx.coerceAtLeast(640f))
        .coerceIn(0.14f, 0.84f)

    GmyInAppLittleBall(
        kind = LittleBallMediaKind.DOCUMENT,
        fileExt = ext,
        screenWidthPx = screenWPx,
        screenHeightPx = screenHPx,
        dockLeft = dockLeft,
        yFraction = initialYFrac,
        sideActionLabel = "恢复\n小窗",
        onDockChanged = { left, frac ->
            GmyTextEditorSessionManager.edgeBubbleDockOnLeft = left
            GmyTextEditorSessionManager.floatingBubbleYOffsetPx = (frac - 0.5f) * screenHPx
        },
        onTapBall = {
            GmyTextEditorSessionManager.isFloatingWindowExpanded = true
        },
        onCloseAction = {
            GmyTextEditorSessionManager.isFloatingWindowExpanded = false
            GmyTextEditorSessionManager.isMinimized = false
        },
        onRestoreSideAction = {
            GmyTextEditorSessionManager.isFloatingWindowExpanded = true
        },
        onFullscreenAction = {
            GmyTextEditorSessionManager.isFloatingWindowExpanded = false
            GmyTextEditorSessionManager.isMinimized = false
            onRestoreSession(targetFileItem)
        }
    )
}

// ============================================================================
// MT 风格编辑器全量持久化设置项模型 (1000001542.jpg ~ 1000001546.jpg)
// ============================================================================
enum class EditorLineAction(val title: String) {
    COPY_LINE("复制行"),
    CUT_LINE("剪切行"),
    DELETE_LINE("删除行"),
    CLEAR_LINE("清空行"),
    REPLACE_LINE("替换行"),
    DUPLICATE_LINE("重复行"),
    TO_UPPERCASE("转为大写"),
    INDENT_LINE("增加缩进"),
    UNINDENT_LINE("减小缩进"),
    TO_LOWERCASE("转为小写")
}

class MtEditorSettingsState(private val prefs: android.content.SharedPreferences) {
    // 1. 字体与排版 (1000001542.jpg)
    var fontType by mutableStateOf(prefs.getString("font_type", "正常字体") ?: "正常字体")
    val fontFamilyKey: String get() = if (fontType == "等宽字体") "monospace" else "sans-serif"
    var fontSizeSp by mutableIntStateOf(prefs.getInt("font_size_sp", 15))
    var lineSpacingMultiplier by mutableFloatStateOf(prefs.getFloat("line_spacing_mult", 1.0f))
    var wordWrapKeepWords by mutableStateOf(prefs.getBoolean("word_wrap_keep_words", true))
    var softWrapEnabled by mutableStateOf(prefs.getBoolean("soft_wrap_enabled", true))

    // 2. 辅助显示 (1000001542.jpg & 1000001543.jpg)
    var showLineNumbers by mutableStateOf(prefs.getBoolean("show_line_numbers", true))
    var pinLineNumbers by mutableStateOf(prefs.getBoolean("pin_line_numbers", false))
    var showSoftWrapArrows by mutableStateOf(prefs.getBoolean("show_soft_wrap_arrows", true))
    var showWhitespaceSymbols by mutableStateOf(prefs.getBoolean("show_whitespace_symbols", false))
    var hideSingleSpaces by mutableStateOf(prefs.getBoolean("hide_single_spaces", false))
    var showAsciiControlChars by mutableStateOf(prefs.getBoolean("show_ascii_control_chars", false))
    var showUnicodeSpecialChars by mutableStateOf(prefs.getBoolean("show_unicode_special_chars", true))

    // 3. 缩进 (1000001543.jpg & 1000001544.jpg)
    var autoIndent by mutableStateOf(prefs.getBoolean("auto_indent", true))
    var useTabForIndent by mutableStateOf(prefs.getBoolean("use_tab_for_indent", false))
    var tabSize by mutableIntStateOf(prefs.getInt("tab_size", 4))
    var showIndentGuides by mutableStateOf(prefs.getBoolean("show_indent_guides", true))

    // 4. 语法与补全 (1000001544.jpg)
    var syntaxHighlightEnabled by mutableStateOf(prefs.getBoolean("syntax_highlight", true))
    var disabledSyntaxExts by mutableStateOf(
        prefs.getStringSet("disabled_syntax_exts", emptySet())?.toSet() ?: emptySet()
    )
    var codeCompletionEnabled by mutableStateOf(prefs.getBoolean("code_completion_enabled", false))
    var enterAppliesCompletion by mutableStateOf(prefs.getBoolean("enter_applies_completion", true))
    var completionMaxRows by mutableIntStateOf(prefs.getInt("completion_max_rows", 3))

    // 5. 工具与手势 (1000001544.jpg & 1000001545.jpg)
    var showQuickSymbolBar by mutableStateOf(prefs.getBoolean("show_quick_symbol_bar", true))
    var customQuickSymbols by mutableStateOf(
        prefs.getString("custom_quick_symbols", "→,/,+,-,*,=,<,>,{,},(,),[,],;,:,\",',_,&,|,\\,#,!,?")
            ?: "→,/,+,-,*,=,<,>,{,},(,),[,],;,:,\",',_,&,|,\\,#,!,?"
    )
    var enabledFloatingItems by mutableStateOf(
        prefs.getStringSet("enabled_floating_items", setOf("SEARCH", "SELECT_ALL", "CUT", "COPY", "PASTE", "MORE"))?.toSet()
            ?: setOf("SEARCH", "SELECT_ALL", "CUT", "COPY", "PASTE", "MORE")
    )
    var enabledLineActions by mutableStateOf(
        prefs.getStringSet(
            "enabled_line_actions",
            EditorLineAction.entries.map { it.name }.toSet()
        )?.toSet() ?: EditorLineAction.entries.map { it.name }.toSet()
    )
    var enableMagnifier by mutableStateOf(prefs.getBoolean("enable_magnifier", true))
    var pinchToZoomFont by mutableStateOf(prefs.getBoolean("pinch_to_zoom_font", true))

    // 6. 大文件处理 (1000001545.jpg & 1000001546.jpg)
    var autoPageSizeChars by mutableIntStateOf(prefs.getInt("auto_page_size_chars", 500_000))
    var smoothModeThresholdChars by mutableIntStateOf(prefs.getInt("smooth_mode_threshold_chars", 100_000))

    // 7. 编辑偏好 (1000001546.jpg)
    var newFileRetentionMode by mutableStateOf(
        prefs.getString("new_file_retention_mode", "保留已修改的文件") ?: "保留已修改的文件"
    )
    var detectFileModified by mutableStateOf(prefs.getBoolean("detect_file_modified", true))
    var detectFileDeleted by mutableStateOf(prefs.getBoolean("detect_file_deleted", true))
    var doubleBackToExit by mutableStateOf(prefs.getBoolean("double_back_to_exit", false))

    fun save() {
        prefs.edit()
            .putString("font_type", fontType)
            .putInt("font_size_sp", fontSizeSp)
            .putFloat("line_spacing_mult", lineSpacingMultiplier)
            .putBoolean("word_wrap_keep_words", wordWrapKeepWords)
            .putBoolean("soft_wrap_enabled", softWrapEnabled)
            .putBoolean("show_line_numbers", showLineNumbers)
            .putBoolean("pin_line_numbers", pinLineNumbers)
            .putBoolean("show_soft_wrap_arrows", showSoftWrapArrows)
            .putBoolean("show_whitespace_symbols", showWhitespaceSymbols)
            .putBoolean("hide_single_spaces", hideSingleSpaces)
            .putBoolean("show_ascii_control_chars", showAsciiControlChars)
            .putBoolean("show_unicode_special_chars", showUnicodeSpecialChars)
            .putBoolean("auto_indent", autoIndent)
            .putBoolean("use_tab_for_indent", useTabForIndent)
            .putInt("tab_size", tabSize)
            .putBoolean("show_indent_guides", showIndentGuides)
            .putBoolean("syntax_highlight", syntaxHighlightEnabled)
            .putStringSet("disabled_syntax_exts", disabledSyntaxExts)
            .putBoolean("code_completion_enabled", codeCompletionEnabled)
            .putBoolean("enter_applies_completion", enterAppliesCompletion)
            .putInt("completion_max_rows", completionMaxRows)
            .putBoolean("show_quick_symbol_bar", showQuickSymbolBar)
            .putString("custom_quick_symbols", customQuickSymbols)
            .putStringSet("enabled_floating_items", enabledFloatingItems)
            .putStringSet("enabled_line_actions", enabledLineActions)
            .putBoolean("enable_magnifier", enableMagnifier)
            .putBoolean("pinch_to_zoom_font", pinchToZoomFont)
            .putInt("auto_page_size_chars", autoPageSizeChars)
            .putInt("smooth_mode_threshold_chars", smoothModeThresholdChars)
            .putString("new_file_retention_mode", newFileRetentionMode)
            .putBoolean("detect_file_modified", detectFileModified)
            .putBoolean("detect_file_deleted", detectFileDeleted)
            .putBoolean("double_back_to_exit", doubleBackToExit)
            .apply()
    }

    val lineSpacingDisplayText: String
        get() = when (lineSpacingMultiplier) {
            1.0f -> "1倍"
            1.15f -> "1.15倍"
            1.25f -> "1.25倍"
            1.5f -> "1.5倍"
            1.75f -> "1.75倍"
            2.0f -> "2倍"
            else -> "${lineSpacingMultiplier}倍"
        }

    val autoPageSizeDisplayText: String
        get() = when (autoPageSizeChars) {
            100_000 -> "10万字符"
            200_000 -> "20万字符"
            500_000 -> "50万字符"
            1_000_000 -> "100万字符"
            5_000_000 -> "500万字符"
            else -> "${autoPageSizeChars / 10000}万字符"
        }

    val smoothThresholdDisplayText: String
        get() = when (smoothModeThresholdChars) {
            50_000 -> "5万字符"
            100_000 -> "10万字符"
            200_000 -> "20万字符"
            500_000 -> "50万字符"
            else -> "${smoothModeThresholdChars / 10000}万字符"
        }
}

// ============================================================================
// 主入口：GanderDocumentViewerScreen
// ============================================================================
@Composable
fun GanderDocumentViewerScreen(
    fileItem: FileItem,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit
) {
    val ext = fileItem.extension.lowercase().ifBlank {
        fileItem.name.substringAfterLast('.', "").lowercase()
    }
    var csvTableMode by remember(fileItem.path) { mutableStateOf(false) }

    // 除 PDF / Word / Excel / PPT 之外的所有文本、代码、Markdown 格式统一进入 1:1 MT 风格文本编辑器
    val isOfficeOrPdf = ext in setOf("pdf", "docx", "doc", "xlsx", "xls", "pptx", "ppt") ||
        (ext == "csv" && csvTableMode)

    if (!isOfficeOrPdf) {
        MtStyleTextCodeEditorScreen(
            initialFileItem = fileItem,
            onBack = onBack,
            onShareViaLocalSend = onShareViaLocalSend,
            onSwitchCsvToTable = if (ext == "csv") ({ csvTableMode = true }) else null
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("gmy_gander_reading_progress", Context.MODE_PRIVATE) }
    val fileObj = remember(fileItem.path) { File(fileItem.path) }

    val systemDark = isSystemInDarkTheme()
    val themeMode = GmyAppSettings.themeMode
    val nightEyeCareMode = when (themeMode) {
        GmyThemeMode.SYSTEM -> systemDark
        GmyThemeMode.DARK -> true
        GmyThemeMode.LIGHT -> false
    }
    var isPdfGridOverview by remember { mutableStateOf(false) }
    var isImmersiveFullscreen by remember { mutableStateOf(false) }
    var isWordDesktopMode by remember { mutableStateOf(false) }
    var showWordMoreSheet by remember { mutableStateOf(false) }
    var showWordAnnotations by remember { mutableStateOf(true) }
    var wordBookmarks by remember { mutableStateOf(setOf<Int>()) }
    var pdfScale by remember { mutableFloatStateOf(1f) }
    var pdfOffset by remember { mutableStateOf(Offset.Zero) }
    var viewerBanner by remember { mutableStateOf<String?>(null) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showJumpPageDialog by remember { mutableStateOf(false) }

    val savedPage = remember(fileItem.path) { prefs.getInt("page_${fileItem.path}", 0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = savedPage)

    DisposableEffect(fileItem.path) {
        onDispose {
            prefs.edit().putInt("page_${fileItem.path}", listState.firstVisibleItemIndex).apply()
        }
    }

    val fileMod = remember(fileItem.path) { fileObj.lastModified() }
    var pdfTotalPages by remember(fileItem.path) {
        val hit = GmyDocumentFastCache.pdfPageCountCache[fileItem.path]
        mutableIntStateOf(if (hit != null && hit.first == fileMod && hit.second > 0) hit.second else 1)
    }
    var pdfPageTexts by remember(fileItem.path) {
        val hit = GmyDocumentFastCache.pdfPageTextsCache[fileItem.path]
        mutableStateOf(if (hit != null && hit.first == fileMod) hit.second else emptyList())
    }
    var currentPdfBitmapForPip by remember(fileItem.path) { mutableStateOf<Bitmap?>(null) }
    var wordPages by remember(fileItem.path) {
        val hit = GmyDocumentFastCache.wordPagesCache[fileItem.path]
        mutableStateOf(if (hit != null && hit.first == fileMod) hit.second else emptyList())
    }
    var excelSheets by remember(fileItem.path) {
        val hit = GmyDocumentFastCache.excelSheetsCache[fileItem.path]
        mutableStateOf(if (hit != null && hit.first == fileMod) hit.second else emptyList())
    }
    var selectedSheetIndex by remember { mutableIntStateOf(0) }
    var pptSlides by remember(fileItem.path) {
        val hit = GmyDocumentFastCache.pptSlidesCache[fileItem.path]
        mutableStateOf(if (hit != null && hit.first == fileMod) hit.second else emptyList())
    }
    var isLoading by remember(fileItem.path) {
        val alreadyCached = when (ext) {
            "pdf" -> pdfTotalPages > 0
            "docx", "doc" -> wordPages.isNotEmpty()
            "xlsx", "xls", "csv" -> excelSheets.isNotEmpty()
            "pptx", "ppt" -> pptSlides.isNotEmpty()
            else -> false
        }
        mutableStateOf(!alreadyCached)
    }
    var currentSearchHitIdx by remember { mutableIntStateOf(0) }

    LaunchedEffect(fileItem.path, ext) {
        GmyTextEditorSessionManager.isMinimized = false
        if (isLoading) {
            withContext(Dispatchers.IO) {
                when (ext) {
                    "pdf" -> {
                        val hit = GmyDocumentFastCache.pdfPageCountCache[fileItem.path]
                        if (hit != null && hit.first == fileMod && hit.second > 0) {
                            pdfTotalPages = hit.second
                        }
                    }
                    "docx", "doc" -> {
                        val parsed = parseWordPagesOffline(fileObj)
                        wordPages = parsed
                        GmyDocumentFastCache.wordPagesCache[fileItem.path] = fileMod to parsed
                    }
                    "xlsx", "xls", "csv" -> {
                        val parsed = parseExcelOrCsvOffline(fileObj)
                        excelSheets = parsed
                        GmyDocumentFastCache.excelSheetsCache[fileItem.path] = fileMod to parsed
                    }
                    "pptx", "ppt" -> {
                        val parsed = parsePptxSlidesOffline(fileObj)
                        pptSlides = parsed
                        GmyDocumentFastCache.pptSlidesCache[fileItem.path] = fileMod to parsed
                    }
                }
            }
            isLoading = false
        }
        if (ext == "pdf" && pdfPageTexts.isEmpty() && pdfTotalPages > 0) {
            withContext(Dispatchers.IO) {
                val extracted = extractPdfPageTextsOffline(fileObj, pdfTotalPages)
                pdfPageTexts = extracted
                GmyDocumentFastCache.pdfPageTextsCache[fileItem.path] = fileMod to extracted
            }
        }
    }

    // 实时统计全文搜索匹配总数及所在页/行索引（支持 PDF / Word / Excel / PPT）
    val searchMatchSummary = remember(searchQuery, ext, pdfPageTexts, wordPages, excelSheets, selectedSheetIndex, pptSlides) {
        if (searchQuery.isBlank()) {
            Triple(0, emptyList<Int>(), emptyMap<Int, Int>())
        } else {
            val q = searchQuery.lowercase()
            var totalHits = 0
            val matchedPageIndices = mutableListOf<Int>()
            val perPageCounts = mutableMapOf<Int, Int>()
            when (ext) {
                "pdf" -> {
                    pdfPageTexts.forEachIndexed { idx, txt ->
                        val cnt = countSubstringOccurrences(txt.lowercase(), q)
                        if (cnt > 0) {
                            totalHits += cnt
                            matchedPageIndices.add(idx)
                            perPageCounts[idx] = cnt
                        }
                    }
                }
                "docx", "doc" -> {
                    wordPages.forEachIndexed { idx, txt ->
                        val cnt = countSubstringOccurrences(txt.lowercase(), q)
                        if (cnt > 0) {
                            totalHits += cnt
                            matchedPageIndices.add(idx)
                            perPageCounts[idx] = cnt
                        }
                    }
                }
                "xlsx", "xls", "csv" -> {
                    val sheet = excelSheets.getOrNull(selectedSheetIndex)
                    sheet?.rows?.drop(1)?.forEachIndexed { rIdx, row ->
                        val cnt = row.sumOf { cell -> countSubstringOccurrences(cell.lowercase(), q) }
                        if (cnt > 0) {
                            totalHits += cnt
                            matchedPageIndices.add(rIdx)
                            perPageCounts[rIdx] = cnt
                        }
                    }
                }
                "pptx", "ppt" -> {
                    pptSlides.forEachIndexed { idx, slide ->
                        val combined = (slide.title + "\n" + slide.bullets.joinToString("\n")).lowercase()
                        val cnt = countSubstringOccurrences(combined, q)
                        if (cnt > 0) {
                            totalHits += cnt
                            matchedPageIndices.add(idx)
                            perPageCounts[idx] = cnt
                        }
                    }
                }
            }
            Triple(totalHits, matchedPageIndices, perPageCounts)
        }
    }

    fun triggerMinimizeCurrentOfficeDoc() {
        val currentIdx = if (ext in listOf("xlsx", "xls", "csv")) selectedSheetIndex else listState.firstVisibleItemIndex
        val sub = when (ext) {
            "pdf" -> "第 ${currentIdx + 1}/${pdfTotalPages.coerceAtLeast(1)} 页"
            "docx", "doc" -> "第 ${currentIdx + 1}/${wordPages.size.coerceAtLeast(1)} 页"
            "xlsx", "xls", "csv" -> excelSheets.getOrNull(selectedSheetIndex)?.sheetName ?: "工作表"
            "pptx", "ppt" -> "第 ${currentIdx + 1}/${pptSlides.size.coerceAtLeast(1)} 页"
            else -> ext.uppercase()
        }
        val snippet = when (ext) {
            "pdf" -> pdfPageTexts.getOrNull(currentIdx)?.take(300) ?: "PDF 页面预览"
            "docx", "doc" -> wordPages.getOrNull(currentIdx)?.take(350) ?: ""
            "xlsx", "xls", "csv" -> {
                val rows = excelSheets.getOrNull(selectedSheetIndex)?.rows?.take(8).orEmpty()
                rows.joinToString("\n") { r -> r.take(5).joinToString(" | ") }
            }
            "pptx", "ppt" -> {
                val s = pptSlides.getOrNull(currentIdx)
                if (s != null) "${s.title}\n" + s.bullets.joinToString("\n") { "• $it" } else ""
            }
            else -> ""
        }
        val allPagesList: List<String> = when (ext) {
            "pdf" -> if (pdfPageTexts.isNotEmpty()) pdfPageTexts else listOf(snippet)
            "docx", "doc" -> if (wordPages.isNotEmpty()) wordPages else listOf(snippet)
            "xlsx", "xls", "csv" -> excelSheets.map { sheet ->
                "[${sheet.sheetName}]\n" + sheet.rows.take(12).joinToString("\n") { it.take(6).joinToString(" | ") }
            }.ifEmpty { listOf(snippet) }
            "pptx", "ppt" -> pptSlides.map { slide ->
                "【${slide.title}】\n" + slide.bullets.joinToString("\n") { "• $it" }
            }.ifEmpty { listOf(snippet) }
            else -> listOf(snippet)
        }
        GmyTextEditorSessionManager.minimizeAnyDocumentOrMedia(
            fileItem = fileItem,
            subtitle = sub,
            snippet = snippet,
            pages = allPagesList,
            initialPageIndex = currentIdx,
            pdfBitmap = currentPdfBitmapForPip,
            openAsFloatingWindow = true
        )
        onBack()
    }

    val bgColor = if (nightEyeCareMode) Color(0xFF121418) else Color(0xFFEBEEF2)
    val textColor = if (nightEyeCareMode) Color(0xFFE5E5EA) else Color(0xFF1E293B)
    // 根据格式定制顶部主题框颜色：PDF 采用经典红框 (#C62828)，Word 采用经典蓝框 (#1565C0)，Excel 绿框，PPT 橙红框
    val topBarThemeColor = when (ext) {
        "pdf" -> if (nightEyeCareMode) Color(0xFF8E1C1C) else Color(0xFFC62828)
        "docx", "doc" -> if (nightEyeCareMode) Color(0xFF154388) else Color(0xFF1565C0)
        "xlsx", "xls", "csv" -> if (nightEyeCareMode) Color(0xFF165B36) else Color(0xFF217346)
        "pptx", "ppt" -> if (nightEyeCareMode) Color(0xFF8F2E14) else Color(0xFFD24726)
        else -> GmyColors.AmoledBlack
    }

    Scaffold(
        containerColor = bgColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AnimatedVisibility(visible = !isImmersiveFullscreen, enter = fadeIn(), exit = fadeOut()) {
                Column(modifier = Modifier.background(topBarThemeColor)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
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
                            val pageIndicator = when (ext) {
                                "pdf" -> " · 第 ${listState.firstVisibleItemIndex + 1}/${pdfTotalPages.coerceAtLeast(1)} 页"
                                "docx", "doc" -> " · 第 ${listState.firstVisibleItemIndex + 1}/${wordPages.size.coerceAtLeast(1)} 页"
                                "xlsx", "xls", "csv" -> " · ${excelSheets.size} 个工作表"
                                "pptx", "ppt" -> " · ${pptSlides.size} 张幻灯片"
                                else -> ""
                            }
                            Text(
                                text = "${formatReadableBytes(fileItem.sizeBytes)}$pageIndicator",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (ext == "csv") {
                            TextButton(onClick = { csvTableMode = false }) {
                                Text("源码编辑", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // 顶栏精简去重：仅保留「搜索、白天/黑夜模式、三点更多（内含分享与高亮管理）」
                        IconButton(onClick = { showSearchBar = !showSearchBar }) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = "全文搜索",
                                tint = if (showSearchBar) Color(0xFFFFD54F) else Color.White
                            )
                        }

                        IconButton(onClick = {
                            val next = if (nightEyeCareMode) GmyThemeMode.LIGHT else GmyThemeMode.DARK
                            GmyAppSettings.updateThemeMode(next)
                            viewerBanner = if (next == GmyThemeMode.DARK) "显示模式：深色模式（照片原色保护）" else "显示模式：浅色模式"
                        }) {
                            Icon(
                                imageVector = if (nightEyeCareMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                                contentDescription = "白天/黑夜模式",
                                tint = Color(0xFFFFD54F)
                            )
                        }

                        IconButton(onClick = { showWordMoreSheet = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = Color.White)
                        }
                    }

                    if (showSearchBar) {
                        val (totalMatches, matchedPages, _) = searchMatchSummary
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = {
                                            searchQuery = it
                                            currentSearchHitIdx = 0
                                            val firstPage = searchMatchSummary.second.firstOrNull()
                                            if (firstPage != null) {
                                                scope.launch { listState.animateScrollToItem(firstPage) }
                                            }
                                        },
                                        placeholder = {
                                            Text(
                                                "输入关键词搜索匹配字数...",
                                                color = GmyColors.TextSecondary,
                                                fontSize = 13.sp
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        enabled = matchedPages.isNotEmpty(),
                                        onClick = {
                                            if (matchedPages.isNotEmpty()) {
                                                currentSearchHitIdx = (currentSearchHitIdx - 1 + matchedPages.size) % matchedPages.size
                                                scope.launch { listState.animateScrollToItem(matchedPages[currentSearchHitIdx]) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上一处", tint = topBarThemeColor)
                                    }
                                    IconButton(
                                        enabled = matchedPages.isNotEmpty(),
                                        onClick = {
                                            if (matchedPages.isNotEmpty()) {
                                                currentSearchHitIdx = (currentSearchHitIdx + 1) % matchedPages.size
                                                scope.launch { listState.animateScrollToItem(matchedPages[currentSearchHitIdx]) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下一处", tint = topBarThemeColor)
                                    }
                                    IconButton(onClick = {
                                        searchQuery = ""
                                        showSearchBar = false
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = "关闭搜索", tint = GmyColors.TextSecondary)
                                    }
                                }
                                if (searchQuery.isNotBlank()) {
                                    val unitLabel = if (ext in setOf("xlsx", "xls", "csv")) "行" else "页"
                                    val posHint = if (matchedPages.isNotEmpty()) {
                                        val safeIdx = currentSearchHitIdx.coerceIn(0, matchedPages.lastIndex)
                                        " · 当前定位第 ${matchedPages[safeIdx] + 1} $unitLabel (${safeIdx + 1}/${matchedPages.size})"
                                    } else ""
                                    Text(
                                        text = "共找到 $totalMatches 处匹配（分布在 ${matchedPages.size} $unitLabel）$posHint",
                                        color = if (totalMatches > 0) topBarThemeColor else Color(0xFFEF4444),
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
            if (excelSheets.size > 1) {
                Surface(color = GmyColors.SurfaceElevated, tonalElevation = 8.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        excelSheets.forEachIndexed { idx, sheet ->
                            val selected = selectedSheetIndex == idx
                            FilterChip(
                                selected = selected,
                                onClick = { selectedSheetIndex = idx },
                                label = {
                                    Text(
                                        text = sheet.sheetName,
                                        color = if (selected) Color.Black else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = GmyColors.AmberGold,
                                    containerColor = GmyColors.SurfaceDark
                                )
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !isImmersiveFullscreen && ext in setOf("pdf", "docx", "doc", "xlsx", "xls", "csv", "pptx", "ppt"), enter = fadeIn(), exit = fadeOut()) {
                val bottomBg = if (nightEyeCareMode) Color(0xFF1A1D24) else Color.White
                val bottomFg = if (nightEyeCareMode) Color.White else Color(0xFF1F2329)
                val accentTint = topBarThemeColor
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = if (nightEyeCareMode) Color(0xFF2C313C) else Color(0xFFE2E8F0))
                    Surface(color = bottomBg) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val act = context as? Activity
                            WordBottomToolBtn("旋转屏幕", Icons.Default.ScreenRotation, highlight = false, normalTint = bottomFg, activeTint = accentTint) {
                                if (act != null) {
                                    val cur = act.requestedOrientation
                                    act.requestedOrientation = if (cur == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                    }
                                }
                            }
                            if (ext == "pdf") {
                                WordBottomToolBtn(
                                    label = if (isPdfGridOverview) "单页阅读" else "页面总览",
                                    icon = if (isPdfGridOverview) Icons.Default.ViewAgenda else Icons.Default.GridView,
                                    highlight = isPdfGridOverview,
                                    normalTint = bottomFg,
                                    activeTint = accentTint
                                ) {
                                    isPdfGridOverview = !isPdfGridOverview
                                }
                            } else if (ext in setOf("docx", "doc")) {
                                WordBottomToolBtn(
                                    label = if (isWordDesktopMode) "电脑模式" else "适应手机",
                                    icon = if (isWordDesktopMode) Icons.Default.Computer else Icons.Default.PhoneAndroid,
                                    highlight = isWordDesktopMode,
                                    normalTint = bottomFg,
                                    activeTint = accentTint
                                ) {
                                    isWordDesktopMode = !isWordDesktopMode
                                    viewerBanner = if (isWordDesktopMode) "已切换：电脑桌面宽版排版（可左右滑动）" else "已切换：适应手机排版"
                                }
                            }
                            WordBottomToolBtn(
                                label = "小小模式",
                                icon = Icons.Default.PictureInPictureAlt,
                                highlight = false,
                                normalTint = bottomFg,
                                activeTint = accentTint
                            ) {
                                triggerMinimizeCurrentOfficeDoc()
                            }
                            WordBottomToolBtn(
                                label = "分享",
                                icon = Icons.Default.Share,
                                highlight = false,
                                normalTint = bottomFg,
                                activeTint = accentTint
                            ) {
                                onShareViaLocalSend(fileItem)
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
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GmyColors.AmberGold)
                }
            } else {
                when (ext) {
                    "pdf" -> {
                        val invertColorFilter = remember(nightEyeCareMode) {
                            if (!nightEyeCareMode) null
                            else ColorFilter.colorMatrix(
                                androidx.compose.ui.graphics.ColorMatrix(
                                    floatArrayOf(
                                        -0.88f, 0f, 0f, 0f, 240f,
                                        0f, -0.88f, 0f, 0f, 240f,
                                        0f, 0f, -0.88f, 0f, 240f,
                                        0f, 0f, 0f, 1f, 0f
                                    )
                                )
                            )
                        }

                        if (pdfTotalPages <= 0) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("无法解析该 PDF 文件或页面数为 0", color = GmyColors.TextSecondary, fontSize = 14.sp)
                            }
                        } else if (isPdfGridOverview) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(pdfTotalPages) { idx ->
                                    var thumbBmp by remember(fileItem.path, idx) { mutableStateOf<Bitmap?>(null) }
                                    LaunchedEffect(fileItem.path, idx) {
                                        thumbBmp = withContext(Dispatchers.IO) {
                                            renderSinglePdfPageOffline(fileObj, idx, scaleFactor = 0.45f)
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(GmyColors.SurfaceDark)
                                            .clickable {
                                                isPdfGridOverview = false
                                                scope.launch { listState.scrollToItem(idx) }
                                            }
                                            .padding(6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        val bmp = thumbBmp
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Page ${idx + 1}",
                                                colorFilter = invertColorFilter,
                                                contentScale = ContentScale.FillWidth,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(110.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator(color = GmyColors.AmberGold, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("第 ${idx + 1} 页", color = GmyColors.AmberGold, fontSize = 11.sp)
                                    }
                                }
                            }
                        } else {
                            val clipboardMgr = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }
                            var mjPdfViewRef by remember(fileItem.path) { mutableStateOf<PDFView?>(null) }
                            var mjCurrentPage by remember(fileItem.path) { mutableIntStateOf(savedPage.coerceAtLeast(0)) }
                            var mjSelectionBounds by remember(fileItem.path) { mutableStateOf<RectF?>(null) }
                            var mjSelectedText by remember(fileItem.path) { mutableStateOf("") }
                            var mjLoadErrorMsg by remember(fileItem.path) { mutableStateOf<String?>(null) }
                            var mjPasteDialogText by remember(fileItem.path) { mutableStateOf<String?>(null) }

                            // 同步搜索跳转或页面总览点击跳转至 MJ PDF 引擎
                            LaunchedEffect(listState.firstVisibleItemIndex) {
                                val targetP = listState.firstVisibleItemIndex
                                val pv = mjPdfViewRef
                                if (pv != null && targetP != mjCurrentPage && targetP in 0 until pdfTotalPages) {
                                    pv.jumpTo(targetP, true)
                                }
                            }

                            // 同步深色模式至 MJ PDF 引擎
                            LaunchedEffect(nightEyeCareMode, mjPdfViewRef) {
                                mjPdfViewRef?.let { pv ->
                                    pv.setNightMode(nightEyeCareMode)
                                    pv.setKeepImageColorsInNightMode(false)
                                    pv.invalidate()
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(if (nightEyeCareMode) Color(0xFF121418) else Color(0xFFEBEEF2))
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        createGmyMjPdfView(
                                            context = ctx,
                                            file = fileObj,
                                            initialPage = mjCurrentPage,
                                            nightMode = nightEyeCareMode,
                                            spacingDp = 10,
                                            onPageChanged = { page, pageCount ->
                                                mjCurrentPage = page
                                                if (pageCount > 0) pdfTotalPages = pageCount
                                            },
                                            onLoaded = { nbPages ->
                                                mjLoadErrorMsg = null
                                                if (nbPages > 0) {
                                                    pdfTotalPages = nbPages
                                                    GmyDocumentFastCache.pdfPageCountCache[fileItem.path] = fileMod to nbPages
                                                }
                                            },
                                            onSelectionChanged = { txt, bounds ->
                                                mjSelectedText = txt
                                                mjSelectionBounds = bounds
                                            },
                                            onSingleTap = { pv ->
                                                if (pv.hasTextSelection()) {
                                                    pv.clearTextSelection()
                                                    mjSelectedText = ""
                                                    mjSelectionBounds = null
                                                } else {
                                                    isImmersiveFullscreen = !isImmersiveFullscreen
                                                }
                                                true
                                            },
                                            onError = { err ->
                                                mjLoadErrorMsg = err.message ?: err.javaClass.simpleName
                                            }
                                        ).also { mjPdfViewRef = it }
                                    },
                                    onRelease = { pv ->
                                        pv.recycle()
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )

                                if (mjLoadErrorMsg != null) {
                                    Surface(
                                        color = Color(0xEE1F242C),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(24.dp)
                                    ) {
                                        Text(
                                            text = "PDF 加载失败：$mjLoadErrorMsg",
                                            color = GmyColors.AmberGold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                        )
                                    }
                                }

                                // 统一 TXT/PDF 原生白色胶囊选词浮动菜单（剪切 / 复制 / 粘贴 / 全选 / 高亮 / 取消）
                                if (mjSelectedText.isNotEmpty()) {
                                    val density = LocalDensity.current
                                    val topOffsetDp = mjSelectionBounds?.let { b ->
                                        with(density) { (b.top - 160f).toDp() }.coerceIn(12.dp, 460.dp)
                                    } ?: 24.dp
                                    GmyPdfSelectionFloatingMenu(
                                        pdfView = mjPdfViewRef,
                                        selectedText = mjSelectedText,
                                        file = fileObj,
                                        clipboardMgr = clipboardMgr,
                                        nightMode = nightEyeCareMode,
                                        isMini = false,
                                        onClearSelection = {
                                            mjSelectedText = ""
                                            mjSelectionBounds = null
                                        },
                                        onPasteText = { clip ->
                                            mjPasteDialogText = clip
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(horizontal = 12.dp)
                                            .offset(y = topOffsetDp)
                                    )
                                }

                                mjPasteDialogText?.let { clipContent ->
                                    AlertDialog(
                                        onDismissRequest = { mjPasteDialogText = null },
                                        containerColor = GmyColors.SurfaceDark,
                                        title = { Text("剪贴板内容", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
                                        text = {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    text = "PDF 原文为只读排版格式，可直接检索剪贴板词条：",
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = 12.sp
                                                )
                                                Surface(
                                                    color = GmyColors.SurfaceElevated,
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        text = clipContent.take(300),
                                                        color = GmyColors.TextPrimary,
                                                        fontSize = 13.sp,
                                                        modifier = Modifier.padding(10.dp)
                                                    )
                                                }
                                            }
                                        },
                                        confirmButton = {
                                            TextButton(
                                                onClick = {
                                                    searchQuery = clipContent.trim().take(60)
                                                    showSearchBar = true
                                                    mjPasteDialogText = null
                                                    mjPdfViewRef?.clearTextSelection()
                                                    mjSelectedText = ""
                                                    mjSelectionBounds = null
                                                }
                                            ) {
                                                Text("在 PDF 中搜索", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                                            }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { mjPasteDialogText = null }) {
                                                Text("关闭", color = GmyColors.TextSecondary)
                                            }
                                        }
                                    )
                                }

                                // 左下角页码角标（沉浸模式下自动隐藏）
                                if (!isImmersiveFullscreen) {
                                    val pageHitCount = searchMatchSummary.third[mjCurrentPage] ?: 0
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.54f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(10.dp)
                                    ) {
                                        Text(
                                            text = if (searchQuery.isNotBlank() && pageHitCount > 0) {
                                                "第 ${mjCurrentPage + 1} / ${pdfTotalPages.coerceAtLeast(1)} 页 · 匹配 $pageHitCount 处"
                                            } else {
                                                "第 ${mjCurrentPage + 1} / ${pdfTotalPages.coerceAtLeast(1)} 页"
                                            },
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "docx", "doc" -> {
                        val wordPaperBg = if (nightEyeCareMode) GmyColors.SurfaceDark else Color.White
                        val wordInkColor = if (nightEyeCareMode) Color(0xFFE5E5EA) else Color(0xFF1F2329)
                        val wordHScroll = rememberScrollState()
                        val listModifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { isImmersiveFullscreen = !isImmersiveFullscreen })
                            }
                            .let { m -> if (isWordDesktopMode) m.horizontalScroll(wordHScroll) else m }
                            .padding(14.dp)

                        LazyColumn(
                            state = listState,
                            modifier = listModifier,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(wordPages) { idx, pageText ->
                                Surface(
                                    modifier = if (isWordDesktopMode) Modifier.width(680.dp) else Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(8.dp),
                                    color = wordPaperBg,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 2.dp
                                ) {
                                    SelectionContainer {
                                        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "第 ${idx + 1} / ${wordPages.size} 页",
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = 11.sp
                                                )
                                                if ((idx + 1) in wordBookmarks) {
                                                    Icon(Icons.Default.Bookmark, contentDescription = "书签", tint = GmyColors.AmberGold, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                            HighlightedTextBlock(
                                                text = pageText,
                                                query = searchQuery,
                                                textColor = wordInkColor
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "xlsx", "xls", "csv" -> {
                        val activeSheet = excelSheets.getOrNull(selectedSheetIndex)
                        if (activeSheet != null && activeSheet.rows.isNotEmpty()) {
                            val allRows = activeSheet.rows
                            val maxCols = remember(activeSheet) { allRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1 }
                            // 根据每一列的实际字符长度自适应计算列宽（消除科学计数法与长文本截断）
                            val colWidthsDp = remember(activeSheet, maxCols) {
                                IntArray(maxCols) { cIdx ->
                                    var maxLen = 4
                                    val sampleLimit = minOf(allRows.size, 80)
                                    for (r in 0 until sampleLimit) {
                                        val cell = allRows[r].getOrNull(cIdx).orEmpty()
                                        val visualLen = cell.fold(0) { acc, ch -> acc + if (ch.code > 127) 2 else 1 }
                                        if (visualLen > maxLen) maxLen = visualLen
                                    }
                                    (maxLen * 8 + 26).coerceIn(78, 260)
                                }
                            }
                            val hScroll = rememberScrollState()
                            var excelZoom by remember { mutableFloatStateOf(1f) }
                            var selectedCellCoord by remember { mutableStateOf("A1") }
                            var selectedCellValue by remember(activeSheet) {
                                mutableStateOf(allRows.firstOrNull()?.firstOrNull().orEmpty())
                            }

                            val gridBorderColor = if (nightEyeCareMode) Color(0xFF2D333B) else Color(0xFFD0D7DE)
                            val colHeaderBg = if (nightEyeCareMode) Color(0xFF1E242C) else Color(0xFFE6F4EA)
                            val colHeaderFg = if (nightEyeCareMode) Color(0xFF86EFAC) else Color(0xFF166534)
                            val rowHeaderBg = if (nightEyeCareMode) Color(0xFF1A1E24) else Color(0xFFF1F5F9)
                            val evenRowBg = if (nightEyeCareMode) Color(0xFF14171D) else Color.White
                            val oddRowBg = if (nightEyeCareMode) Color(0xFF191D24) else Color(0xFFF8FAFC)
                            val firstRowBg = if (nightEyeCareMode) Color(0xFF1F2937) else Color(0xFFECFDF5)
                            val cellFg = if (nightEyeCareMode) Color(0xFFE5E7EB) else Color(0xFF0F172A)

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(evenRowBg)
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            do {
                                                val ev = awaitPointerEvent()
                                                if (ev.changes.count { it.pressed } >= 2) {
                                                    val z = ev.calculateZoom()
                                                    if (z != 1f && z in 0.5f..2.0f) {
                                                        excelZoom = (excelZoom * z).coerceIn(0.65f, 2.2f)
                                                    }
                                                    ev.changes.forEach { it.consume() }
                                                }
                                            } while (ev.changes.any { it.pressed })
                                        }
                                    }
                            ) {
                                // 顶部 Excel 单元格坐标与完整内容栏 (fx 栏，紧贴顶栏无任何白条断层)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (nightEyeCareMode) Color(0xFF1E222A) else Color(0xFFF1F5F9))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = Color(0xFF217346),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = selectedCellCoord,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "fx",
                                        color = Color(0xFF217346),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontStyle = FontStyle.Italic
                                    )
                                    SelectionContainer(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = selectedCellValue.ifEmpty { "（空单元格）" },
                                            color = cellFg,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                HorizontalDivider(color = gridBorderColor, thickness = 1.dp)

                                // 固定字母列标行 (# | A | B | C | D ...)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colHeaderBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width((46 * excelZoom).dp)
                                            .height((30 * excelZoom).dp)
                                            .border(0.5.dp, gridBorderColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("#", color = colHeaderFg, fontSize = (11 * excelZoom).sp, fontWeight = FontWeight.Bold)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(hScroll)
                                    ) {
                                        for (cIdx in 0 until maxCols) {
                                            val colLetter = excelColumnIndexToLetters(cIdx)
                                            Box(
                                                modifier = Modifier
                                                    .width((colWidthsDp[cIdx] * excelZoom).dp)
                                                    .height((30 * excelZoom).dp)
                                                    .border(0.5.dp, gridBorderColor),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = colLetter,
                                                    color = colHeaderFg,
                                                    fontSize = (11 * excelZoom).sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                // 虚拟化数据行网格
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(allRows) { rIdx, rowCells ->
                                        val isHeaderRow = rIdx == 0
                                        val rowBg = when {
                                            isHeaderRow -> firstRowBg
                                            rIdx % 2 == 0 -> evenRowBg
                                            else -> oddRowBg
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(rowBg),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // 左侧固定行号列 (1, 2, 3...)
                                            Box(
                                                modifier = Modifier
                                                    .width((46 * excelZoom).dp)
                                                    .heightIn(min = (34 * excelZoom).dp)
                                                    .background(rowHeaderBg)
                                                    .border(0.5.dp, gridBorderColor)
                                                    .padding(vertical = 6.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = (rIdx + 1).toString(),
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = (11 * excelZoom).sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            // 右侧水平同步滚动的单元格行
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .horizontalScroll(hScroll)
                                            ) {
                                                for (cIdx in 0 until maxCols) {
                                                    val cellText = rowCells.getOrNull(cIdx).orEmpty()
                                                    val coord = "${excelColumnIndexToLetters(cIdx)}${rIdx + 1}"
                                                    val isSel = selectedCellCoord == coord
                                                    Box(
                                                        modifier = Modifier
                                                            .width((colWidthsDp[cIdx] * excelZoom).dp)
                                                            .heightIn(min = (34 * excelZoom).dp)
                                                            .background(
                                                                if (isSel) Color(0xFF217346).copy(alpha = 0.16f)
                                                                else Color.Transparent
                                                            )
                                                            .border(
                                                                width = if (isSel) 1.5.dp else 0.5.dp,
                                                                color = if (isSel) Color(0xFF217346) else gridBorderColor
                                                            )
                                                            .clickable {
                                                                selectedCellCoord = coord
                                                                selectedCellValue = cellText
                                                            }
                                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                                        contentAlignment = Alignment.CenterStart
                                                    ) {
                                                        HighlightedTextBlock(
                                                            text = cellText,
                                                            query = searchQuery,
                                                            textColor = if (isHeaderRow) colHeaderFg else cellFg,
                                                            fontSizeSp = (13f * excelZoom).coerceIn(9f, 24f),
                                                            bold = isHeaderRow
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("该表格工作簿为空或无有效数据行", color = GmyColors.TextSecondary, fontSize = 14.sp)
                            }
                        }
                    }

                    "pptx", "ppt" -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(pptSlides) { _, slide ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (nightEyeCareMode) GmyColors.SurfaceDark else Color.White
                                ) {
                                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "幻灯片 #${slide.slideNumber} · ${slide.title}",
                                            color = GmyColors.AmberGold,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        slide.bullets.forEach { line ->
                                            HighlightedTextBlock(
                                                text = "• $line",
                                                query = searchQuery,
                                                textColor = textColor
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

        viewerBanner?.let { msg ->
            LaunchedEffect(msg) {
                delay(2200L)
                viewerBanner = null
            }
            Box(modifier = Modifier.fillMaxSize().padding(bottom = 84.dp), contentAlignment = Alignment.BottomCenter) {
                Surface(color = Color(0xDD1E293B), shape = RoundedCornerShape(18.dp)) {
                    Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
                }
            }
        }
    }

    if (showWordMoreSheet && ext in setOf("pdf", "docx", "doc")) {
        val totalWordPages = (if (ext == "pdf") pdfTotalPages else wordPages.size).coerceAtLeast(1)
        val wordCharCount = remember(wordPages) { wordPages.sumOf { it.length } }
        var sliderPage by remember(listState.firstVisibleItemIndex) { mutableFloatStateOf((listState.firstVisibleItemIndex + 1).toFloat()) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable { showWordMoreSheet = false },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier.fillMaxWidth().clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFF3B82F6), modifier = Modifier.size(34.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fileItem.name, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("页数：$totalWordPages   字数：$wordCharCount", color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = { showWordMoreSheet = false }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextSecondary)
                        }
                    }

                    Surface(color = GmyColors.SurfaceDark, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text("阅读进度 (${sliderPage.toInt()}/$totalWordPages)", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            Slider(
                                value = sliderPage,
                                onValueChange = { sliderPage = it },
                                onValueChangeFinished = {
                                    scope.launch { listState.scrollToItem((sliderPage.toInt() - 1).coerceIn(0, totalWordPages - 1)) }
                                },
                                valueRange = 1f..totalWordPages.toFloat().coerceAtLeast(1f)
                            )
                        }
                    }

                    Surface(color = GmyColors.SurfaceDark, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            WordSheetMenuRow("添加书签", Icons.Default.BookmarkAdd) {
                                val cur = listState.firstVisibleItemIndex + 1
                                wordBookmarks = wordBookmarks + cur
                                showWordMoreSheet = false
                                viewerBanner = "已添加第 $cur 页书签"
                            }
                            WordSheetMenuRow("跳至指定页 / 缩略图目录", Icons.Default.Toc) {
                                showWordMoreSheet = false
                                showJumpPageDialog = true
                            }
                            WordSheetMenuRow("用其他应用打开", Icons.Default.OpenInNew) {
                                showWordMoreSheet = false
                                val u = runCatching {
                                    androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", fileObj)
                                }.getOrElse { android.net.Uri.fromFile(fileObj) }
                                val openIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(u, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(Intent.createChooser(openIntent, "用其他应用打开")) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpPageDialog) {
        var pageInput by remember { mutableStateOf("${listState.firstVisibleItemIndex + 1}") }
        AlertDialog(
            onDismissRequest = { showJumpPageDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("跳转至指定页码", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it },
                    label = { Text("输入目标页码 (从 1 开始)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = (pageInput.toIntOrNull() ?: 1).coerceAtLeast(1) - 1
                        showJumpPageDialog = false
                        scope.launch { listState.scrollToItem(target) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("立即跳转", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpPageDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

// ============================================================================
// 1:1 复刻 MT 管理器全功能文本 / 代码 / Markdown 编辑器 (1000001539 ~ 1000001547.jpg)
// ============================================================================
@Composable
private fun MtStyleTextCodeEditorScreen(
    initialFileItem: FileItem,
    onBack: () -> Unit,
    onShareViaLocalSend: (FileItem) -> Unit,
    onSwitchCsvToTable: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val clipboardManager = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }

    val editorPrefs = remember {
        context.getSharedPreferences("gmy_mt_text_editor_prefs", Context.MODE_PRIVATE)
    }
    val settings = remember { MtEditorSettingsState(editorPrefs) }

    // 主题适配：深色与浅色模式无缝切换，顶栏采用复刻截图的 #2B2B2B 经典深色标题栏
    val systemDark = isSystemInDarkTheme()
    val isDark = when (GmyAppSettings.themeMode) {
        GmyThemeMode.SYSTEM -> systemDark
        GmyThemeMode.DARK -> true
        GmyThemeMode.LIGHT -> false
    }

    // 加载或激活当前文档会话
    var isLoading by remember { mutableStateOf(true) }
    LaunchedEffect(initialFileItem.path) {
        GmyTextEditorSessionManager.isMinimized = false
        val existing = GmyTextEditorSessionManager.sessions.firstOrNull { it.fileItem.path == initialFileItem.path }
        if (existing != null) {
            GmyTextEditorSessionManager.activeSessionPath = existing.fileItem.path
            isLoading = false
        } else {
            isLoading = true
            val decoded = withContext(Dispatchers.IO) {
                val f = File(initialFileItem.path)
                if (!f.exists()) {
                    return@withContext TextEncodingDetector.DecodedTextResult(Charsets.UTF_8, "UTF-8", "")
                }
                val res = TextEncodingDetector.readTextAutoCharset(f, maxPreviewBytes = 4 * 1024 * 1024)
                if (res.content.isNotEmpty() || f.length() == 0L) {
                    res
                } else {
                    val privBytes = NioPrivilegeArchiveProvider.readPrivilegedBytes(
                        context,
                        f,
                        maxBytes = 4 * 1024 * 1024
                    )
                    if (privBytes != null && privBytes.isNotEmpty()) {
                        val cs = TextEncodingDetector.detectCharset(privBytes)
                        TextEncodingDetector.DecodedTextResult(cs, cs.name().uppercase(), String(privBytes, cs))
                    } else {
                        res
                    }
                }
            }
            val session = GmyTextEditorSessionManager.getOrCreateSession(initialFileItem, decoded)
            if (decoded.content.length >= settings.smoothModeThresholdChars) {
                session.smoothModeForced = true
            }
            isLoading = false
        }
    }

    val activeSession = GmyTextEditorSessionManager.activeSession
    if (isLoading || activeSession == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) Color(0xFF141619) else Color.White),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF0D9FF6))
        }
        return
    }

    val currentFileItem = activeSession.fileItem
    val rawFileExt = remember(currentFileItem.path) {
        currentFileItem.extension.lowercase().ifBlank {
            currentFileItem.name.substringAfterLast('.', "txt").lowercase()
        }
    }
    val currentExt = activeSession.syntaxExtOverride ?: rawFileExt
    val isMarkdownFile = currentExt in setOf("md", "markdown")

    // UI 弹窗与抽屉状态
    var showLeftDrawer by remember { mutableStateOf(false) }
    var showDrawerMoreMenu by remember { mutableStateOf(false) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showPencilLineMenu by remember { mutableStateOf(false) }
    var showTopMoreMenu by remember { mutableStateOf(false) }
    var showFileSubMenu by remember { mutableStateOf(false) }
    var showSyntaxPickerDialog by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var liveFontSizeSp by remember(settings.fontSizeSp) { mutableFloatStateOf(settings.fontSizeSp.toFloat()) }
    var showSearchReplaceBar by remember { mutableStateOf(false) }
    var searchKeyword by remember { mutableStateOf("") }
    var replaceKeyword by remember { mutableStateOf("") }
    var showJumpLineDialog by remember { mutableStateOf(false) }
    var showEncodingDialog by remember { mutableStateOf(false) }
    var showReplaceLineDialog by remember { mutableStateOf(false) }
    var showCustomizeLineMenuDialog by remember { mutableStateOf(false) }
    var showCustomizeSymbolsDialog by remember { mutableStateOf(false) }
    var showCustomizeFloatingDialog by remember { mutableStateOf(false) }
    var showFileStatsDialog by remember { mutableStateOf(false) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }
    var showSubHeaderBar by remember(currentFileItem.path) { mutableStateOf(true) }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    var searchWholeWord by remember { mutableStateOf(false) }
    var searchUseRegex by remember { mutableStateOf(false) }
    var currentMatchIndex by remember { mutableIntStateOf(-1) }
    var showReplaceRow by remember { mutableStateOf(false) }
    var showExtractMenu by remember { mutableStateOf(false) }
    var showExtractExprDialog by remember { mutableStateOf(false) }
    var extractMode by remember { mutableStateOf("LINE") }
    var customExtractTemplate by remember { mutableStateOf("$0") }
    var extractedPreviewText by remember { mutableStateOf<String?>(null) }
    var showExternalModifiedDialog by remember { mutableStateOf(false) }
    var showExternalDeletedDialog by remember { mutableStateOf(false) }
    var toastBanner by remember { mutableStateOf<String?>(null) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    // 检测外部修改或删除（1000001546.jpg「检测文件是否被修改 / 检测文件是否被删除」）
    DisposableEffect(lifecycleOwner, currentFileItem.path, settings.detectFileModified, settings.detectFileDeleted) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val f = File(currentFileItem.path)
                if (!activeSession.isNewUnsavedDraft && !f.exists() && settings.detectFileDeleted) {
                    showExternalDeletedDialog = true
                } else if (f.exists() && settings.detectFileModified) {
                    val diskMod = f.lastModified()
                    if (diskMod > activeSession.lastKnownModified + 1000L) {
                        showExternalModifiedDialog = true
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 大文件自动分页逻辑（1000001545.jpg「自动分页大小」）
    val fullText = activeSession.textFieldValue.text
    val searchResult = remember(fullText, searchKeyword, searchCaseSensitive, searchWholeWord, searchUseRegex) {
        computeEditorSearchMatches(
            text = fullText,
            query = searchKeyword,
            caseSensitive = searchCaseSensitive,
            wholeWord = searchWholeWord,
            useRegex = searchUseRegex
        )
    }
    LaunchedEffect(searchResult) {
        currentMatchIndex = if (searchResult.matches.isNotEmpty()) 0 else -1
    }

    // 自动保存：内容有修改且非空新建草稿时，防抖 450ms 自动落盘
    LaunchedEffect(activeSession.fileItem.path, fullText, activeSession.isPinnedReadOnly) {
        if (!activeSession.isPinnedReadOnly && activeSession.isDirty) {
            if (activeSession.isNewUnsavedDraft && fullText.isBlank()) {
                return@LaunchedEffect
            }
            delay(450L)
            withContext(Dispatchers.IO) {
                GmyTextEditorSessionManager.saveSessionToDisk(context, activeSession)
            }
        }
    }

    // 切后台或组件销毁时立即自动保存（空白新建草稿不保存）
    DisposableEffect(lifecycleOwner, activeSession.fileItem.path) {
        val saveNowIfNeeded = {
            val txt = activeSession.textFieldValue.text
            if (activeSession.isDirty && !(activeSession.isNewUnsavedDraft && txt.isBlank())) {
                GmyTextEditorSessionManager.saveSessionToDisk(context, activeSession)
            }
        }
        val pauseObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                saveNowIfNeeded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(pauseObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(pauseObserver)
            saveNowIfNeeded()
        }
    }
    val pageSize = settings.autoPageSizeChars.coerceAtLeast(50_000)
    val totalPages = remember(fullText.length, pageSize) {
        max(1, (fullText.length + pageSize - 1) / pageSize)
    }

    // 滚动状态与布局测量结果
    val verticalScrollState = rememberScrollState(initial = activeSession.scrollValue)
    val horizontalScrollState = rememberScrollState()
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    LaunchedEffect(verticalScrollState.value) {
        activeSession.scrollValue = verticalScrollState.value
    }

    // 实时计算当前光标所在 行:列 (总字数)
    val cursorOffset = activeSession.textFieldValue.selection.start.coerceIn(0, fullText.length)
    val cursorLineAndCol = remember(fullText, cursorOffset) {
        var line = 1
        var lastNewlineIdx = -1
        for (i in 0 until cursorOffset) {
            if (fullText[i] == '\n') {
                line++
                lastNewlineIdx = i
            }
        }
        val col = cursorOffset - lastNewlineIdx
        line to col
    }

    // 代码智能补全候选词（1000001544.jpg「语法与补全 -> 回车应用补全 / 补全窗口最大高度」）
    val currentWordPrefix = remember(fullText, cursorOffset) {
        if (cursorOffset == 0) ""
        else {
            var start = cursorOffset
            while (start > 0 && (fullText[start - 1].isLetterOrDigit() || fullText[start - 1] == '_')) {
                start--
            }
            val prefix = fullText.substring(start, cursorOffset)
            if (prefix.length >= 2) prefix else ""
        }
    }
    val completionCandidates = remember(currentWordPrefix, currentExt, settings.completionMaxRows, settings.codeCompletionEnabled) {
        if (!settings.codeCompletionEnabled || currentWordPrefix.length < 2 || activeSession.isMdPreviewMode) emptyList()
        else {
            val pool = getLanguageKeywordsForExt(currentExt)
            pool.filter { it.startsWith(currentWordPrefix, ignoreCase = true) && !it.equals(currentWordPrefix, ignoreCase = false) }
                .take(settings.completionMaxRows.coerceIn(1, 8))
        }
    }

    // 如果打开了「设置」全屏子页面，直接渲染 1:1 复刻的设置界面 (1000001542 ~ 1000001546.jpg)
    if (showSettingsScreen) {
        MtEditorSettingsFullScreen(
            settings = settings,
            isDark = isDark,
            onBack = {
                settings.save()
                showSettingsScreen = false
            },
            onOpenCustomizeSymbols = { showCustomizeSymbolsDialog = true },
            onOpenCustomizeFloating = { showCustomizeFloatingDialog = true },
            onOpenCustomizeLineTools = { showCustomizeLineMenuDialog = true }
        )
        return
    }

    // 返回键拦截：抽屉关闭 -> 空白草稿直接丢弃 / 非空自动保存 -> 双击退出确认
    val closeOrSaveBeforeExit: () -> Unit = {
        val txt = activeSession.textFieldValue.text
        if (activeSession.isNewUnsavedDraft && txt.isBlank()) {
            runCatching { File(activeSession.fileItem.path).delete() }
            GmyTextEditorSessionManager.closeSession(currentFileItem.path)
        } else if (activeSession.isDirty) {
            GmyTextEditorSessionManager.saveSessionToDisk(context, activeSession)
        }
    }

    val handleExitEditor: () -> Unit = {
        when {
            showLeftDrawer -> showLeftDrawer = false
            extractedPreviewText != null -> extractedPreviewText = null
            settings.doubleBackToExit -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    closeOrSaveBeforeExit()
                    onBack()
                } else {
                    lastBackPressMs = now
                    toastBanner = "再按一次返回键退出文本编辑器"
                }
            }
            else -> {
                closeOrSaveBeforeExit()
                if (settings.newFileRetentionMode == "退出时不保留") {
                    GmyTextEditorSessionManager.closeSession(currentFileItem.path)
                }
                onBack()
            }
        }
    }

    BackHandler(onBack = handleExitEditor)

    val editorBgColor = if (isDark) Color(0xFF16181D) else Color.White
    val editorTextColor = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
    val gutterBgColor = if (isDark) Color(0xFF16181D) else Color.White
    val gutterTextColor = if (isDark) Color(0xFF6E7681) else Color(0xFF9EA7B3)
    val topHeaderBg = Color(0xFF2B2B2B)
    val subHeaderBg = Color(0xFF333333)

    val editorFontFamily = remember(settings.fontType) {
        when (settings.fontType) {
            "等宽字体" -> FontFamily.Monospace
            "衬线字体" -> FontFamily.Serif
            else -> FontFamily.SansSerif
        }
    }

    // 超过 2,600 字符的 MD / TXT / 代码文档自动启用 LazyColumn 按行虚拟化极速引擎（0ms 秒开，仅测量屏幕可见的 ~25 行！）
    val useVirtualizedLazyEditor = true
    val isSmoothMode = activeSession.smoothModeForced || fullText.length >= settings.smoothModeThresholdChars
    var cachedHighlightedText by remember(currentFileItem.path) {
        mutableStateOf(AnnotatedString(if (useVirtualizedLazyEditor) "" else fullText))
    }
    LaunchedEffect(
        fullText,
        useVirtualizedLazyEditor,
        currentExt,
        isDark,
        isSmoothMode,
        settings.syntaxHighlightEnabled,
        settings.disabledSyntaxExts,
        settings.showWhitespaceSymbols,
        settings.hideSingleSpaces,
        settings.showAsciiControlChars,
        settings.showUnicodeSpecialChars,
        searchKeyword
    ) {
        if (!useVirtualizedLazyEditor) {
            cachedHighlightedText = withContext(Dispatchers.Default) {
                computeHighlightedAnnotatedString(
                    raw = fullText,
                    ext = currentExt,
                    isDark = isDark,
                    smoothMode = isSmoothMode,
                    syntaxEnabled = settings.syntaxHighlightEnabled && currentExt !in settings.disabledSyntaxExts,
                    showWhitespace = settings.showWhitespaceSymbols,
                    hideSingleSpaces = settings.hideSingleSpaces,
                    showAsciiControl = settings.showAsciiControlChars,
                    showUnicodeSpecial = settings.showUnicodeSpecialChars,
                    searchQuery = searchKeyword
                )
            }
        }
    }
    val editorVisualTransformation = remember(cachedHighlightedText) {
        VisualTransformation { original ->
            if (original.text.length == cachedHighlightedText.text.length && cachedHighlightedText.text.isNotEmpty()) {
                TransformedText(cachedHighlightedText, OffsetMapping.Identity)
            } else {
                TransformedText(original, OffsetMapping.Identity)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = editorBgColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. 复刻 1000001539.jpg 顶部深色主操作栏 (☰ | 📌 | [👁 MD小眼睛] | ↶ | ↷ | 💾 | ✎ | ⋮)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(topHeaderBg)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showLeftDrawer = true }) {
                            Icon(Icons.Default.Menu, contentDescription = "打开编辑器侧栏", tint = Color.White)
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (onSwitchCsvToTable != null) {
                            IconButton(onClick = onSwitchCsvToTable) {
                                Icon(Icons.Default.TableChart, contentDescription = "切换表格视图", tint = Color(0xFF60A5FA))
                            }
                        }

                        // 🗔 悬浮小窗 / 最小化按钮（支持应用内悬浮小窗与退出桌面系统画中画 PiP）
                        IconButton(
                            onClick = {
                                GmyTextEditorSessionManager.minimizedCustomFileItem = null
                                GmyTextEditorSessionManager.isMinimized = true
                                GmyTextEditorSessionManager.isFloatingWindowExpanded = true
                                onBack()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "小小模式",
                                tint = Color.White.copy(alpha = 0.9f)
                            )
                        }

                        // 👁 Markdown 专属小眼睛：切换「编辑模式（源码）」与「非编辑模式（渲染预览）」
                        if (isMarkdownFile) {
                            IconButton(
                                onClick = {
                                    activeSession.isMdPreviewMode = !activeSession.isMdPreviewMode
                                    toastBanner = if (activeSession.isMdPreviewMode) {
                                        "已切换至 Markdown 渲染预览模式（非编辑模式）"
                                    } else {
                                        "已切换至 Markdown 源码编辑模式"
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (activeSession.isMdPreviewMode) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = "Markdown 预览/编辑模式切换",
                                    tint = if (activeSession.isMdPreviewMode) Color(0xFF38BDF8) else Color.White
                                )
                            }
                        }

                        // ↶ 撤销
                        IconButton(
                            onClick = {
                                if (!activeSession.performUndo()) {
                                    toastBanner = "没有可撤销的操作"
                                }
                            },
                            enabled = activeSession.undoStack.isNotEmpty() && !activeSession.isPinnedReadOnly
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "撤销",
                                tint = if (activeSession.undoStack.isNotEmpty() && !activeSession.isPinnedReadOnly) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }

                        // ↷ 重做
                        IconButton(
                            onClick = {
                                if (!activeSession.performRedo()) {
                                    toastBanner = "没有可重做的操作"
                                }
                            },
                            enabled = activeSession.redoStack.isNotEmpty() && !activeSession.isPinnedReadOnly
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = "重做",
                                tint = if (activeSession.redoStack.isNotEmpty() && !activeSession.isPinnedReadOnly) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }

                        // ⋮ 右上角三点菜单
                        Box {
                            IconButton(onClick = { showTopMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = showTopMoreMenu,
                                onDismissRequest = { showTopMoreMenu = false },
                                containerColor = if (isDark) Color(0xFF252830) else Color.White,
                                modifier = Modifier.width(212.dp)
                            ) {
                                val menuTxtColor = if (isDark) Color.White else Color(0xFF1F2328)
                                val disabledColor = if (isDark) Color(0xFF586069) else Color(0xFFB0B7C3)
                                val checkColors = CheckboxDefaults.colors(
                                    checkedColor = Color(0xFF0D9FF6),
                                    checkmarkColor = Color.White,
                                    uncheckedColor = if (isDark) Color(0xFF8B949E) else Color(0xFF757575)
                                )

                                // 1. 文件 ▸
                                DropdownMenuItem(
                                    text = { Text("文件", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, tint = menuTxtColor) },
                                    trailingIcon = { Icon(Icons.Default.ArrowRight, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        showFileSubMenu = true
                                    }
                                )
                                // 2. 搜索
                                DropdownMenuItem(
                                    text = { Text("搜索", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        showSearchReplaceBar = !showSearchReplaceBar
                                    }
                                )
                                // 3. 语法
                                DropdownMenuItem(
                                    text = { Text("语法", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Code, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        showSyntaxPickerDialog = true
                                    }
                                )
                                // 4. 上个位置
                                val canGoBackPos = activeSession.cursorBackStack.isNotEmpty()
                                DropdownMenuItem(
                                    text = { Text("上个位置", color = if (canGoBackPos) menuTxtColor else disabledColor, fontSize = 15.sp) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = null,
                                            tint = if (canGoBackPos) menuTxtColor else disabledColor
                                        )
                                    },
                                    enabled = canGoBackPos,
                                    onClick = {
                                        showTopMoreMenu = false
                                        if (activeSession.cursorBackStack.isNotEmpty()) {
                                            val prev = activeSession.cursorBackStack.removeAt(activeSession.cursorBackStack.lastIndex)
                                            activeSession.cursorForwardStack.add(cursorOffset)
                                            activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                                selection = TextRange(prev.coerceIn(0, fullText.length))
                                            )
                                        }
                                    }
                                )
                                // 5. 下个位置
                                val canGoForwardPos = activeSession.cursorForwardStack.isNotEmpty()
                                DropdownMenuItem(
                                    text = { Text("下个位置", color = if (canGoForwardPos) menuTxtColor else disabledColor, fontSize = 15.sp) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = if (canGoForwardPos) menuTxtColor else disabledColor
                                        )
                                    },
                                    enabled = canGoForwardPos,
                                    onClick = {
                                        showTopMoreMenu = false
                                        if (activeSession.cursorForwardStack.isNotEmpty()) {
                                            val next = activeSession.cursorForwardStack.removeAt(activeSession.cursorForwardStack.lastIndex)
                                            activeSession.cursorBackStack.add(cursorOffset)
                                            activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                                selection = TextRange(next.coerceIn(0, fullText.length))
                                            )
                                        }
                                    }
                                )
                                // 6. 转到指定行
                                DropdownMenuItem(
                                    text = { Text("转到指定行", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.LowPriority, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        showJumpLineDialog = true
                                    }
                                )
                                // 7. 自动换行 ☑
                                DropdownMenuItem(
                                    text = { Text("自动换行", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.WrapText, contentDescription = null, tint = menuTxtColor) },
                                    trailingIcon = {
                                        Checkbox(
                                            checked = settings.softWrapEnabled,
                                            onCheckedChange = null,
                                            colors = checkColors
                                        )
                                    },
                                    onClick = {
                                        settings.softWrapEnabled = !settings.softWrapEnabled
                                        settings.save()
                                    }
                                )
                                // 8. 只读模式 ☐
                                DropdownMenuItem(
                                    text = { Text("只读模式", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = menuTxtColor) },
                                    trailingIcon = {
                                        Checkbox(
                                            checked = activeSession.isPinnedReadOnly,
                                            onCheckedChange = null,
                                            colors = checkColors
                                        )
                                    },
                                    onClick = {
                                        activeSession.isPinnedReadOnly = !activeSession.isPinnedReadOnly
                                    }
                                )
                                // 9. 设置（与左侧抽屉右上角三个点中的「设置」完全一致，进入同一个设置页）
                                DropdownMenuItem(
                                    text = { Text("设置", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        showSettingsScreen = true
                                    }
                                )
                                // 10. 关闭文件
                                DropdownMenuItem(
                                    text = { Text("关闭文件", color = menuTxtColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Close, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showTopMoreMenu = false
                                        closeOrSaveBeforeExit()
                                        GmyTextEditorSessionManager.closeSession(currentFileItem.path)
                                        if (GmyTextEditorSessionManager.sessions.isEmpty()) {
                                            onBack()
                                        }
                                    }
                                )
                            }

                            // 「文件 ▸」二级子菜单弹窗
                            DropdownMenu(
                                expanded = showFileSubMenu,
                                onDismissRequest = { showFileSubMenu = false },
                                containerColor = if (isDark) Color(0xFF252830) else Color.White,
                                modifier = Modifier.width(196.dp)
                            ) {
                                val menuTxtColor = if (isDark) Color.White else Color(0xFF1F2328)
                                DropdownMenuItem(
                                    text = { Text("保存", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.Save, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        val ok = GmyTextEditorSessionManager.saveSessionToDisk(context, activeSession)
                                        toastBanner = if (ok) "已保存 ${currentFileItem.name}" else "保存失败"
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("另存为...", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.SaveAs, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        showSaveAsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("重新加载", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        val f = File(currentFileItem.path)
                                        val res = TextEncodingDetector.readTextAutoCharset(f, maxPreviewBytes = 4 * 1024 * 1024)
                                        activeSession.textFieldValue = TextFieldValue(res.content, TextRange(0))
                                        activeSession.originalText = res.content
                                        toastBanner = "已重新加载文件"
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("文件编码 (${activeSession.charsetName})", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.Translate, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        showEncodingDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("属性与统计", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        showFileStatsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("分享文件", color = menuTxtColor) },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = menuTxtColor) },
                                    onClick = {
                                        showFileSubMenu = false
                                        onShareViaLocalSend(currentFileItem)
                                    }
                                )
                            }
                        }
                    }

                    // 2. 次级文件名与实时行列/字数/编码栏（向下滚动时自动隐藏）
                    AnimatedVisibility(visible = showSubHeaderBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .background(subHeaderBg)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val dirtyPrefix = if (activeSession.isDirty) "* " else ""
                            val modeTag = if (isMarkdownFile && activeSession.isMdPreviewMode) " [MD预览]" else ""
                            Text(
                                text = "$dirtyPrefix${currentFileItem.name}$modeTag",
                                color = Color(0xFFD4D4D4),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (totalPages > 1) {
                                    Text(
                                        text = "分页 ${activeSession.currentPageIndex + 1}/$totalPages",
                                        color = Color(0xFF38BDF8),
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    text = "${cursorLineAndCol.first}:${cursorLineAndCol.second} (${fullText.length})",
                                    color = Color(0xFFD4D4D4),
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = activeSession.charsetName,
                                    color = Color(0xFFD4D4D4),
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable { showEncodingDialog = true }
                                )
                            }
                        }
                    }

                    // 3. MT 管理器风格搜索与替换展开工具条（搜索结果: N | Cc | W | .* | 上个 | 下个 | 替换 | 全部 | 提取搜索结果）
                    AnimatedVisibility(visible = showSearchReplaceBar) {
                        val panelBg = if (isDark) Color(0xFF21252B) else Color(0xFFF5F6F8)
                        val panelText = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
                        val panelSub = if (isDark) Color(0xFF8B949E) else Color(0xFF57606A)
                        val matchCount = searchResult.matches.size
                        val canOperateMatches = matchCount > 0 && searchResult.errorMessage == null

                        Surface(
                            color = panelBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // 第一行：搜索结果: N (可点击弹出提取搜索结果菜单) + Cc / W / .*
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box {
                                        val countLabel = if (matchCount > 0 && currentMatchIndex in searchResult.matches.indices) {
                                            "搜索结果: $matchCount (${currentMatchIndex + 1}/$matchCount)"
                                        } else {
                                            "搜索结果: $matchCount"
                                        }
                                        Text(
                                            text = countLabel,
                                            color = if (canOperateMatches) Color(0xFF0D9FF6) else panelSub,
                                            fontSize = 13.sp,
                                            fontWeight = if (canOperateMatches) FontWeight.Medium else FontWeight.Normal,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(enabled = canOperateMatches) { showExtractMenu = true }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        )

                                        DropdownMenu(
                                            expanded = showExtractMenu,
                                            onDismissRequest = { showExtractMenu = false },
                                            containerColor = if (isDark) Color(0xFF252830) else Color.White,
                                            modifier = Modifier.width(204.dp)
                                        ) {
                                            val menuTxt = if (isDark) Color.White else Color(0xFF1F2328)
                                            Text(
                                                text = "提取搜索结果",
                                                color = panelSub,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                            )
                                            HorizontalDivider(thickness = 0.5.dp)
                                            DropdownMenuItem(
                                                text = { Text("查看提取结果", color = menuTxt, fontSize = 15.sp) },
                                                leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = menuTxt) },
                                                onClick = {
                                                    showExtractMenu = false
                                                    extractedPreviewText = extractSearchMatchesText(
                                                        text = fullText,
                                                        result = searchResult,
                                                        mode = extractMode,
                                                        customTemplate = customExtractTemplate
                                                    )
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("复制到剪贴板", color = menuTxt, fontSize = 15.sp) },
                                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = menuTxt) },
                                                onClick = {
                                                    showExtractMenu = false
                                                    val extracted = extractSearchMatchesText(
                                                        text = fullText,
                                                        result = searchResult,
                                                        mode = extractMode,
                                                        customTemplate = customExtractTemplate
                                                    )
                                                    clipboardManager?.setPrimaryClip(ClipData.newPlainText("search_extract", extracted))
                                                    toastBanner = "已复制 ${searchResult.matches.size} 处匹配提取结果"
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("替换当前内容", color = menuTxt, fontSize = 15.sp) },
                                                leadingIcon = { Icon(Icons.Default.FindReplace, contentDescription = null, tint = menuTxt) },
                                                onClick = {
                                                    showExtractMenu = false
                                                    if (activeSession.isPinnedReadOnly) {
                                                        toastBanner = "当前处于只读模式，无法替换"
                                                    } else {
                                                        val extracted = extractSearchMatchesText(
                                                            text = fullText,
                                                            result = searchResult,
                                                            mode = extractMode,
                                                            customTemplate = customExtractTemplate
                                                        )
                                                        activeSession.updateTextWithUndo(
                                                            TextFieldValue(extracted, TextRange(0))
                                                        )
                                                        toastBanner = "已用提取结果替换当前内容"
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("新建文本编辑", color = menuTxt, fontSize = 15.sp) },
                                                leadingIcon = { Icon(Icons.Default.EditNote, contentDescription = null, tint = menuTxt) },
                                                onClick = {
                                                    showExtractMenu = false
                                                    val extracted = extractSearchMatchesText(
                                                        text = fullText,
                                                        result = searchResult,
                                                        mode = extractMode,
                                                        customTemplate = customExtractTemplate
                                                    )
                                                    val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
                                                    val draftFile = File(docsDir, "extract_$stamp.txt")
                                                    val draftItem = FileItem(
                                                        path = draftFile.absolutePath,
                                                        name = draftFile.name,
                                                        isDirectory = false,
                                                        sizeBytes = extracted.length.toLong(),
                                                        lastModified = System.currentTimeMillis(),
                                                        extension = "txt",
                                                        category = StorageCategory.DOCUMENT
                                                    )
                                                    GmyTextEditorSessionManager.pendingDraftPaths.add(draftFile.absolutePath)
                                                    val newSession = GmyTextEditorSessionManager.getOrCreateSession(
                                                        draftItem,
                                                        TextEncodingDetector.DecodedTextResult(Charsets.UTF_8, "UTF-8", extracted)
                                                    )
                                                    newSession.isNewUnsavedDraft = true
                                                    newSession.originalText = ""
                                                    newSession.textFieldValue = TextFieldValue(extracted, TextRange(0))
                                                    showSearchReplaceBar = false
                                                    toastBanner = "已新建提取结果文档"
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("设置提取表达式", color = menuTxt, fontSize = 15.sp) },
                                                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = menuTxt) },
                                                onClick = {
                                                    showExtractMenu = false
                                                    showExtractExprDialog = true
                                                }
                                            )
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        @Composable
                                        fun SearchOptionToggle(label: String, active: Boolean, onClick: () -> Unit) {
                                            Surface(
                                                color = if (active) Color(0xFF0D9FF6) else Color.Transparent,
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable(onClick = onClick)
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = if (active) Color.White else panelText,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                        SearchOptionToggle("Cc", searchCaseSensitive) { searchCaseSensitive = !searchCaseSensitive }
                                        SearchOptionToggle("W", searchWholeWord) { searchWholeWord = !searchWholeWord }
                                        SearchOptionToggle(".*", searchUseRegex) { searchUseRegex = !searchUseRegex }
                                    }
                                }

                                // 第二行：查找输入框
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("查找", color = panelSub, fontSize = 13.sp)
                                    OutlinedTextField(
                                        value = searchKeyword,
                                        onValueChange = { searchKeyword = it },
                                        placeholder = { Text("输入查找内容...", fontSize = 12.sp) },
                                        singleLine = true,
                                        isError = searchResult.errorMessage != null,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (searchResult.errorMessage != null) {
                                    Text(
                                        text = "正则语法错误: ${searchResult.errorMessage}",
                                        color = Color(0xFFEF4444),
                                        fontSize = 11.sp
                                    )
                                }

                                // 第三行：替换输入框（按需展开）
                                if (showReplaceRow && !activeSession.isPinnedReadOnly && !activeSession.isMdPreviewMode) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("替换", color = panelSub, fontSize = 13.sp)
                                        OutlinedTextField(
                                            value = replaceKeyword,
                                            onValueChange = { replaceKeyword = it },
                                            placeholder = { Text("替换为...", fontSize = 12.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                // 第四行：上个 | 下个 | 替换 | 全部 | ×
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    TextButton(
                                        enabled = canOperateMatches,
                                        onClick = {
                                            val count = searchResult.matches.size
                                            if (count > 0) {
                                                val prevIdx = if (currentMatchIndex <= 0) count - 1 else currentMatchIndex - 1
                                                currentMatchIndex = prevIdx
                                                val r = searchResult.matches[prevIdx]
                                                activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                                    selection = TextRange(r.first, r.last + 1)
                                                )
                                            }
                                        }
                                    ) {
                                        Text("上个", color = if (canOperateMatches) Color(0xFF0D9FF6) else panelSub, fontSize = 13.sp)
                                    }

                                    TextButton(
                                        enabled = canOperateMatches,
                                        onClick = {
                                            val count = searchResult.matches.size
                                            if (count > 0) {
                                                val nextIdx = if (currentMatchIndex < 0 || currentMatchIndex >= count - 1) 0 else currentMatchIndex + 1
                                                currentMatchIndex = nextIdx
                                                val r = searchResult.matches[nextIdx]
                                                activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                                    selection = TextRange(r.first, r.last + 1)
                                                )
                                            }
                                        }
                                    ) {
                                        Text("下个", color = if (canOperateMatches) Color(0xFF0D9FF6) else panelSub, fontSize = 13.sp)
                                    }

                                    TextButton(
                                        enabled = !activeSession.isPinnedReadOnly && !activeSession.isMdPreviewMode,
                                        onClick = {
                                            if (!showReplaceRow) {
                                                showReplaceRow = true
                                            } else if (canOperateMatches) {
                                                val idx = currentMatchIndex.coerceIn(0, searchResult.matches.lastIndex)
                                                val r = searchResult.matches[idx]
                                                val replacement = if (searchUseRegex && searchResult.regex != null) {
                                                    runCatching {
                                                        searchResult.regex.replace(fullText.substring(r.first, r.last + 1), replaceKeyword)
                                                    }.getOrDefault(replaceKeyword)
                                                } else {
                                                    replaceKeyword
                                                }
                                                val newTxt = buildString(fullText.length) {
                                                    append(fullText, 0, r.first)
                                                    append(replacement)
                                                    append(fullText, r.last + 1, fullText.length)
                                                }
                                                val newCaret = (r.first + replacement.length).coerceIn(0, newTxt.length)
                                                activeSession.updateTextWithUndo(
                                                    TextFieldValue(newTxt, TextRange(newCaret))
                                                )
                                                toastBanner = "已替换当前匹配项"
                                            }
                                        }
                                    ) {
                                        Text(
                                            "替换",
                                            color = if (!activeSession.isPinnedReadOnly && !activeSession.isMdPreviewMode) Color(0xFF0D9FF6) else panelSub,
                                            fontSize = 13.sp
                                        )
                                    }

                                    TextButton(
                                        enabled = canOperateMatches && !activeSession.isPinnedReadOnly && !activeSession.isMdPreviewMode,
                                        onClick = {
                                            val rx = searchResult.regex
                                            if (rx != null) {
                                                val newTxt = if (searchUseRegex) {
                                                    runCatching { rx.replace(fullText, replaceKeyword) }.getOrDefault(fullText)
                                                } else {
                                                    rx.replace(fullText) { replaceKeyword }
                                                }
                                                if (newTxt != fullText) {
                                                    activeSession.updateTextWithUndo(
                                                        TextFieldValue(newTxt, TextRange(cursorOffset.coerceIn(0, newTxt.length)))
                                                    )
                                                    toastBanner = "已全部替换 ${searchResult.matches.size} 处"
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            "全部",
                                            color = if (canOperateMatches && !activeSession.isPinnedReadOnly && !activeSession.isMdPreviewMode) Color(0xFF0D9FF6) else panelSub,
                                            fontSize = 13.sp
                                        )
                                    }

                                    IconButton(onClick = { showSearchReplaceBar = false }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "关闭搜索", modifier = Modifier.size(18.dp), tint = panelSub)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                // 已按用户需求移除底部冗余符号栏（→ / + - * = < >），保留纯净全屏阅读与编辑视野
            }
        ) { innerPadding ->
            // 120fps GPU 双指缩放预览倍率：捏合过程中纯 GPU 渲染零重组，松手瞬间提交精确字号！
            var pinchPreviewScale by remember { mutableFloatStateOf(1f) }
            val useNativeFullDocEditor = fullText.length <= 120_000
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(editorBgColor)
                    .let { mod ->
                        if (settings.pinchToZoomFont) {
                            mod.pointerInput(Unit) {
                                awaitEachGesture {
                                    var wasPinching = false
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2) {
                                            wasPinching = true
                                            val zoom = event.calculateZoom()
                                            if (zoom != 1f && zoom in 0.5f..2.0f) {
                                                pinchPreviewScale = (pinchPreviewScale * zoom).coerceIn(0.45f, 2.6f)
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (wasPinching) {
                                        val finalIntSp = (liveFontSizeSp * pinchPreviewScale).roundToInt().coerceIn(8, 36)
                                        pinchPreviewScale = 1f
                                        liveFontSizeSp = finalIntSp.toFloat()
                                        if (settings.fontSizeSp != finalIntSp) {
                                            settings.fontSizeSp = finalIntSp
                                            settings.save()
                                        }
                                    }
                                }
                            }
                        } else mod
                    }
                    .graphicsLayer {
                        if (pinchPreviewScale != 1f) {
                            scaleX = pinchPreviewScale
                            scaleY = pinchPreviewScale
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                    }
            ) {
                if (isMarkdownFile && activeSession.isMdPreviewMode) {
                    // ================================================================
                    // Markdown 非编辑模式（富文本渲染预览模式 — 点击顶部 👁 小眼睛触发）
                    // ================================================================
                    MarkdownRichPreviewBody(
                        markdown = fullText,
                        isDark = isDark,
                        fontSizeSp = liveFontSizeSp.roundToInt(),
                        onCopyCodeBlock = { codeSnippet ->
                            clipboardManager?.setPrimaryClip(ClipData.newPlainText("code", codeSnippet))
                            toastBanner = "已复制代码块内容（不含行号）"
                        },
                        onSubHeaderVisibilityChange = { visible -> showSubHeaderBar = visible }
                    )
                } else if (useNativeFullDocEditor) {
                    // ================================================================
                    // 120fps 原生 Android 硬件加速全文编辑器（<= 12 万字 TXT/MD/代码）
                    // 1) 上下滑动 120fps 零卡顿  2) 长按「全选」真正选中全文所有行（不含左侧行号！）
                    // ================================================================
                    NativeFastTextEditorView(
                        session = activeSession,
                        fullText = fullText,
                        isDark = isDark,
                        fontSizeSp = liveFontSizeSp,
                        settings = settings,
                        searchMatches = searchResult.matches,
                        activeMatchIndex = currentMatchIndex,
                        onSubHeaderVisibilityChange = { visible -> showSubHeaderBar = visible }
                    )
                } else if (useVirtualizedLazyEditor) {
                    // ================================================================
                    // 超大体积（> 12 万字）MD / TXT 虚拟化按行极速渲染引擎
                    // ================================================================
                    VirtualizedLazyCodeEditorBody(
                        session = activeSession,
                        fullText = fullText,
                        ext = currentExt,
                        isDark = isDark,
                        fontSizeSp = liveFontSizeSp,
                        fontFamily = editorFontFamily,
                        settings = settings,
                        searchQuery = searchKeyword,
                        searchRegex = searchResult.regex,
                        editorBgColor = editorBgColor,
                        editorTextColor = editorTextColor,
                        gutterBgColor = gutterBgColor,
                        gutterTextColor = gutterTextColor,
                        onSubHeaderVisibilityChange = { visible -> showSubHeaderBar = visible }
                    )
                } else {
                    // ================================================================
                    // 1:1 复刻 MT 管理器纯正文本与代码编辑区 (1000001539.jpg)
                    // 左侧行号列与右侧文本区严格物理分离：复制或选词绝不会包含左侧行号！
                    // ================================================================
                    val lineCount = remember(fullText) {
                        var count = 1
                        for (i in 0 until fullText.length) {
                            if (fullText[i] == '\n') count++
                        }
                        count
                    }
                    val digits = remember(lineCount) { max(2, lineCount.toString().length) }
                    val gutterWidthDp = remember(digits, liveFontSizeSp) {
                        ((digits * (liveFontSizeSp * 0.62f)) + 16f).dp
                    }
                    val lineHeightSp = (liveFontSizeSp * 1.42f * settings.lineSpacingMultiplier).sp

                    // 计算每一逻辑行的起始字符偏移，用于和 TextLayoutResult 的软换行精确对齐
                    val logicalLineStartOffsets = remember(fullText) {
                        val list = IntArray(lineCount)
                        var idx = 0
                        list[idx++] = 0
                        for (i in 0 until fullText.length) {
                            if (fullText[i] == '\n' && idx < lineCount) {
                                list[idx++] = i + 1
                            }
                        }
                        list
                    }

                    val renderRowModifier = if (!settings.softWrapEnabled && !settings.pinLineNumbers) {
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScrollState)
                            .horizontalScroll(horizontalScrollState)
                    } else {
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScrollState)
                    }

                    Row(
                        modifier = renderRowModifier,
                        verticalAlignment = Alignment.Top
                    ) {
                        // 1. 左侧独立行号槽（包裹在 DisableSelection + 纯 Canvas 绘制，100% 杜绝被选中或复制！）
                        if (settings.showLineNumbers) {
                            DisableSelection {
                                val layout = textLayoutResult
                                val totalCanvasHeightDp = with(density) {
                                    val hPx = layout?.size?.height ?: ((lineCount * settings.fontSizeSp * 2.2f).roundToInt())
                                    max(hPx, 600).toDp()
                                }
                                Canvas(
                                    modifier = Modifier
                                        .width(gutterWidthDp)
                                        .height(totalCanvasHeightDp)
                                        .background(gutterBgColor)
                                ) {
                                    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                        color = gutterTextColor.toArgb()
                                        textSize = liveFontSizeSp.sp.toPx()
                                        textAlign = AndroidPaint.Align.RIGHT
                                        typeface = AndroidTypeface.MONOSPACE
                                    }
                                    val rightX = size.width - 6.dp.toPx()
                                    val currentLogicalLineZeroBased = (cursorLineAndCol.first - 1).coerceAtLeast(0)
                                    val minVisY = (verticalScrollState.value - 240).toFloat()
                                    val maxVisY = (verticalScrollState.value + 2800).toFloat()

                                    if (layout != null) {
                                        val textLen = fullText.length
                                        for (lineIdx in 0 until logicalLineStartOffsets.size) {
                                            val startChar = logicalLineStartOffsets[lineIdx].coerceIn(0, textLen)
                                            val visualLine = runCatching { layout.getLineForOffset(startChar) }.getOrDefault(lineIdx)
                                            val lineTopY = runCatching { layout.getLineTop(visualLine) }.getOrDefault(0f)
                                            if (lineTopY < minVisY) continue
                                            if (lineTopY > maxVisY) break

                                            val baselineY = runCatching { layout.getLineBaseline(visualLine) }
                                                .getOrDefault((lineIdx + 1) * liveFontSizeSp.sp.toPx() * 1.42f)

                                            paint.color = if (lineIdx == currentLogicalLineZeroBased) {
                                                Color(0xFF0D9FF6).toArgb()
                                            } else {
                                                gutterTextColor.toArgb()
                                            }
                                            drawContext.canvas.nativeCanvas.drawText(
                                                (lineIdx + 1).toString(),
                                                rightX,
                                                baselineY + 6.dp.toPx(),
                                                paint
                                            )
                                        }
                                    } else {
                                        val stepPx = lineHeightSp.toPx()
                                        val startIdx = ((minVisY / stepPx).toInt() - 1).coerceAtLeast(0)
                                        val endIdx = ((maxVisY / stepPx).toInt() + 1).coerceAtMost(lineCount - 1)
                                        for (lineIdx in startIdx..endIdx) {
                                            val y = (lineIdx + 1) * stepPx
                                            drawContext.canvas.nativeCanvas.drawText(
                                                (lineIdx + 1).toString(),
                                                rightX,
                                                y,
                                                paint
                                            )
                                        }
                                    }

                                    // 行号右侧微细分割线
                                    drawLine(
                                        color = if (isDark) Color(0xFF282C34) else Color(0xFFECEEF2),
                                        start = Offset(size.width - 1f, 0f),
                                        end = Offset(size.width - 1f, size.height),
                                        strokeWidth = 1f
                                    )
                                }
                            }
                        }

                        // 2. 右侧纯正文代码编辑区（不含任何行号字符，复制时 100% 纯净！）
                        val textAreaModifier = if (!settings.softWrapEnabled && settings.pinLineNumbers) {
                            Modifier
                                .weight(1f)
                                .horizontalScroll(horizontalScrollState)
                        } else {
                            Modifier.weight(1f)
                        }

                        Box(
                            modifier = textAreaModifier
                                .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 72.dp)
                        ) {
                            // 底层辅助 Canvas：绘制「当前行高亮背景」、「缩进参考线 (显示缩进参考线)」与「自动换行箭头 ↙ (显示自动换行箭头)」
                            val layout = textLayoutResult
                            if (layout != null) {
                                val overlayW = with(density) { layout.size.width.toDp() }
                                val overlayH = with(density) { layout.size.height.toDp() }
                                Canvas(
                                    modifier = Modifier
                                        .size(width = maxOf(overlayW, 280.dp), height = maxOf(overlayH, 400.dp))
                                ) {
                                    // (a) 当前光标所在视觉行淡色背景高亮
                                    val safeCursor = cursorOffset.coerceIn(0, fullText.length)
                                    val curVisLine = runCatching { layout.getLineForOffset(safeCursor) }.getOrDefault(0)
                                    val lineTop = runCatching { layout.getLineTop(curVisLine) }.getOrDefault(0f)
                                    val lineBot = runCatching { layout.getLineBottom(curVisLine) }.getOrDefault(0f)
                                    drawRect(
                                        color = if (isDark) Color(0x1838BDF8) else Color(0x140D9FF6),
                                        topLeft = Offset(0f, lineTop),
                                        size = Size(size.width, (lineBot - lineTop).coerceAtLeast(1f))
                                    )

                                    val minVisY = (verticalScrollState.value - 240).toFloat()
                                    val maxVisY = (verticalScrollState.value + 2800).toFloat()

                                    // (b) 缩进参考线 (1000001544.jpg「显示缩进参考线」— 仅绘制视口可见行)
                                    if (settings.showIndentGuides && !isSmoothMode) {
                                        val spaceWidthPx = liveFontSizeSp.sp.toPx() * 0.56f
                                        val indentUnitPx = spaceWidthPx * settings.tabSize.coerceAtLeast(2)
                                        val guideColor = if (isDark) Color(0xFF2D333B) else Color(0xFFE2E8F0)

                                        for (lineIdx in 0 until logicalLineStartOffsets.size) {
                                            val startChar = logicalLineStartOffsets[lineIdx]
                                            val vLine = runCatching { layout.getLineForOffset(startChar) }.getOrDefault(0)
                                            val yT = runCatching { layout.getLineTop(vLine) }.getOrDefault(0f)
                                            if (yT < minVisY) continue
                                            if (yT > maxVisY) break

                                            val endChar = if (lineIdx + 1 < logicalLineStartOffsets.size) {
                                                logicalLineStartOffsets[lineIdx + 1] - 1
                                            } else fullText.length

                                            var spacesCount = 0
                                            var k = startChar
                                            while (k < endChar) {
                                                val c = fullText[k]
                                                if (c == ' ') spacesCount++
                                                else if (c == '\t') spacesCount += settings.tabSize
                                                else break
                                                k++
                                            }
                                            val levels = spacesCount / settings.tabSize.coerceAtLeast(2)
                                            if (levels > 0) {
                                                val yB = runCatching { layout.getLineBottom(vLine) }.getOrDefault(0f)
                                                for (lvl in 1..min(levels, 10)) {
                                                    val xPos = lvl * indentUnitPx
                                                    drawLine(
                                                        color = guideColor,
                                                        start = Offset(xPos, yT),
                                                        end = Offset(xPos, yB),
                                                        strokeWidth = 1.dp.toPx()
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // (c) 自动换行箭头 ↙ (1000001539.jpg 第28行 — 仅绘制视口可见行)
                                    if (settings.showSoftWrapArrows && settings.softWrapEnabled) {
                                        val arrowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                            color = if (isDark) 0xFF6E7681.toInt() else 0xFFB0B7C3.toInt()
                                            textSize = (liveFontSizeSp * 0.78f).sp.toPx()
                                        }
                                        val textLen = fullText.length
                                        for (lineIdx in 0 until logicalLineStartOffsets.size) {
                                            val startChar = logicalLineStartOffsets[lineIdx].coerceIn(0, textLen)
                                            val startVis = runCatching { layout.getLineForOffset(startChar) }.getOrDefault(0)
                                            val yT = runCatching { layout.getLineTop(startVis) }.getOrDefault(0f)
                                            if (yT < minVisY) continue
                                            if (yT > maxVisY) break

                                            val endChar = if (lineIdx + 1 < logicalLineStartOffsets.size) {
                                                (logicalLineStartOffsets[lineIdx + 1] - 1).coerceIn(startChar, textLen)
                                            } else textLen
                                            val endVis = runCatching { layout.getLineForOffset(endChar) }.getOrDefault(startVis)
                                            if (endVis > startVis) {
                                                for (v in startVis until endVis) {
                                                    val rightEdge = runCatching { layout.getLineRight(v) }.getOrDefault(0f)
                                                    val base = runCatching { layout.getLineBaseline(v) }.getOrDefault(0f)
                                                    drawContext.canvas.nativeCanvas.drawText(
                                                        "↙",
                                                        rightEdge + 2.dp.toPx(),
                                                        base,
                                                        arrowPaint
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            BasicTextField(
                                value = activeSession.textFieldValue,
                                onValueChange = { newVal ->
                                    if ( kotlin.math.abs(newVal.selection.start - activeSession.textFieldValue.selection.start) > 15 ) {
                                        activeSession.recordCursorJump(activeSession.textFieldValue.selection.start)
                                    }
                                    if (activeSession.isPinnedReadOnly) {
                                        activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                            selection = newVal.selection,
                                            composition = newVal.composition
                                        )
                                    } else {
                                        val processed = processAutoIndentAndCompletionOnInput(
                                            oldValue = activeSession.textFieldValue,
                                            newValue = newVal,
                                            settings = settings,
                                            completionCandidates = completionCandidates,
                                            currentWordPrefix = currentWordPrefix
                                        )
                                        activeSession.updateTextWithUndo(processed)
                                    }
                                },
                                readOnly = false,
                                textStyle = TextStyle(
                                    color = editorTextColor,
                                    fontSize = liveFontSizeSp.sp,
                                    lineHeight = lineHeightSp,
                                    fontFamily = editorFontFamily
                                ),
                                cursorBrush = SolidColor(Color(0xFF0D9FF6)),
                                visualTransformation = editorVisualTransformation,
                                onTextLayout = { res -> textLayoutResult = res },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // 3. 启用放大镜预览胶囊 (1000001545.jpg「启用放大镜」)
                    val sel = activeSession.textFieldValue.selection
                    if (settings.enableMagnifier && !sel.collapsed) {
                        val minIdx = sel.min.coerceIn(0, fullText.length)
                        val maxIdx = sel.max.coerceIn(0, fullText.length)
                        val snippetStart = (minIdx - 12).coerceAtLeast(0)
                        val snippetEnd = (maxIdx + 12).coerceAtMost(fullText.length)
                        val previewSnippet = fullText.substring(snippetStart, snippetEnd).replace('\n', '↵')

                        Surface(
                            color = if (isDark) Color(0xFF252A34) else Color.White,
                            shape = RoundedCornerShape(16.dp),
                            shadowElevation = 8.dp,
                            border = BorderStroke(1.dp, Color(0xFF0D9FF6).copy(alpha = 0.45f)),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp, start = 24.dp, end = 24.dp)
                        ) {
                            Text(
                                text = previewSnippet,
                                color = editorTextColor,
                                fontSize = (settings.fontSizeSp + 3).sp,
                                fontFamily = editorFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // 4. 复刻 1000001539.jpg 白色圆角悬浮选词操作胶囊 (🔍 | ⬚ | ✂ | ❐ | 📋 | ⋮)
                    if (!sel.collapsed) {
                        Surface(
                            color = if (isDark) Color(0xFF2B303C) else Color.White,
                            shape = RoundedCornerShape(26.dp),
                            shadowElevation = 8.dp,
                            border = BorderStroke(0.5.dp, Color.Gray.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = if (settings.enableMagnifier) 52.dp else 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val iconTint = if (isDark) Color.White else Color(0xFF222222)

                                // 🔍 搜索选中词
                                if ("SEARCH" in settings.enabledFloatingItems) {
                                    IconButton(
                                        onClick = {
                                            val selectedStr = fullText.substring(
                                                sel.min.coerceIn(0, fullText.length),
                                                sel.max.coerceIn(0, fullText.length)
                                            )
                                            searchKeyword = selectedStr
                                            showSearchReplaceBar = true
                                        }
                                    ) {
                                        Icon(Icons.Default.Search, contentDescription = "搜索选中内容", tint = iconTint)
                                    }
                                }

                                // ⬚ 全选
                                if ("SELECT_ALL" in settings.enabledFloatingItems) {
                                    IconButton(
                                        onClick = {
                                            activeSession.textFieldValue = activeSession.textFieldValue.copy(
                                                selection = TextRange(0, fullText.length)
                                            )
                                        }
                                    ) {
                                        Icon(Icons.Default.SelectAll, contentDescription = "全选", tint = iconTint)
                                    }
                                }

                                // ✂ 剪切（纯文本，绝无行号！）
                                if ("CUT" in settings.enabledFloatingItems) {
                                    IconButton(
                                        onClick = {
                                            if (activeSession.isPinnedReadOnly) {
                                                toastBanner = "当前为只读模式，无法剪切"
                                                return@IconButton
                                            }
                                            val s = sel.min.coerceIn(0, fullText.length)
                                            val e = sel.max.coerceIn(0, fullText.length)
                                            if (e > s) {
                                                val pureSelected = fullText.substring(s, e)
                                                clipboardManager?.setPrimaryClip(ClipData.newPlainText("cut_text", pureSelected))
                                                val newTxt = fullText.removeRange(s, e)
                                                activeSession.updateTextWithUndo(
                                                    TextFieldValue(text = newTxt, selection = TextRange(s))
                                                )
                                                toastBanner = "已剪切选中内容（不含行号）"
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCut, contentDescription = "剪切", tint = iconTint)
                                    }
                                }

                                // ❐ 复制（纯文本，绝无行号！）
                                if ("COPY" in settings.enabledFloatingItems) {
                                    IconButton(
                                        onClick = {
                                            val s = sel.min.coerceIn(0, fullText.length)
                                            val e = sel.max.coerceIn(0, fullText.length)
                                            if (e > s) {
                                                val pureSelected = fullText.substring(s, e)
                                                clipboardManager?.setPrimaryClip(ClipData.newPlainText("copied_text", pureSelected))
                                                toastBanner = "已复制选中内容（共 ${pureSelected.length} 字，不含行号）"
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "复制", tint = iconTint)
                                    }
                                }

                                // 📋 粘贴
                                if ("PASTE" in settings.enabledFloatingItems) {
                                    IconButton(
                                        onClick = {
                                            if (activeSession.isPinnedReadOnly) {
                                                toastBanner = "当前为只读模式，无法粘贴"
                                                return@IconButton
                                            }
                                            val clipText = clipboardManager?.primaryClip
                                                ?.takeIf { it.itemCount > 0 }
                                                ?.getItemAt(0)
                                                ?.coerceToText(context)
                                                ?.toString()
                                                .orEmpty()
                                            if (clipText.isNotEmpty()) {
                                                insertTextAtSelection(activeSession, clipText)
                                                toastBanner = "已粘贴剪贴板内容"
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentPaste, contentDescription = "粘贴", tint = iconTint)
                                    }
                                }

                                // ⋮ 调出更多行操作
                                if ("MORE" in settings.enabledFloatingItems) {
                                    IconButton(onClick = { showPencilLineMenu = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "更多操作", tint = iconTint)
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部轻提示胶囊
                toastBanner?.let { msg ->
                    LaunchedEffect(msg) {
                        delay(2000L)
                        toastBanner = null
                    }
                    Surface(
                        color = Color(0xE61F242D),
                        shape = RoundedCornerShape(20.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp)
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // ====================================================================
        // 5. 复刻 1000001540.jpg & 1000001541.jpg 左上角 ☰ 侧滑「文本编辑器」多文档抽屉与底部「最小化」
        // ====================================================================
        AnimatedVisibility(
            visible = showLeftDrawer,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { showLeftDrawer = false }
            )
        }

        AnimatedVisibility(
            visible = showLeftDrawer,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it })
        ) {
            Surface(
                color = if (isDark) Color(0xFF1C1F26) else Color.White,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(305.dp)
                    .clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 抽屉顶部深色栏 (#2B2B2B)：文本编辑器 | [📝] | [⋮ (保存全部 / 设置)]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .background(topHeaderBg)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "文本编辑器",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )

                        // 新建临时草稿/笔记按钮
                        IconButton(
                            onClick = {
                                val scratchDir = File(context.filesDir, "editor_scratch").apply { mkdirs() }
                                val idx = GmyTextEditorSessionManager.sessions.size + 1
                                val scratchFile = File(scratchDir, "新建笔记_$idx.txt")
                                if (!scratchFile.exists()) {
                                    scratchFile.writeText("", Charsets.UTF_8)
                                }
                                val newItem = FileItem(
                                    path = scratchFile.absolutePath,
                                    name = scratchFile.name,
                                    isDirectory = false,
                                    sizeBytes = scratchFile.length(),
                                    lastModified = scratchFile.lastModified(),
                                    extension = "txt",
                                    category = StorageCategory.DOCUMENT
                                )
                                GmyTextEditorSessionManager.getOrCreateSession(
                                    newItem,
                                    TextEncodingDetector.DecodedTextResult(Charsets.UTF_8, "UTF-8", "")
                                )
                                showLeftDrawer = false
                                toastBanner = "已创建并打开 ${scratchFile.name}"
                            }
                        ) {
                            Icon(Icons.Default.NoteAdd, contentDescription = "新建笔记", tint = Color.White)
                        }

                        // 抽屉右上角 ⋮ 菜单（1000001541.jpg：保存全部 / 设置）
                        Box {
                            IconButton(onClick = { showDrawerMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "抽屉菜单", tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = showDrawerMoreMenu,
                                onDismissRequest = { showDrawerMoreMenu = false },
                                containerColor = if (isDark) Color(0xFF282C34) else Color.White,
                                modifier = Modifier.width(168.dp)
                            ) {
                                val itemColor = if (isDark) Color.White else Color(0xFF222222)
                                DropdownMenuItem(
                                    text = { Text("保存全部", color = itemColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Save, contentDescription = null, tint = itemColor) },
                                    onClick = {
                                        showDrawerMoreMenu = false
                                        val count = GmyTextEditorSessionManager.saveAllSessions(context)
                                        toastBanner = if (count > 0) "已保存全部 $count 个修改的文件" else "所有文件均已是最新保存状态"
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("设置", color = itemColor, fontSize = 15.sp) },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = itemColor) },
                                    onClick = {
                                        showDrawerMoreMenu = false
                                        showLeftDrawer = false
                                        showSettingsScreen = true
                                    }
                                )
                            }
                        }
                    }

                    // 抽屉中部：已打开的文档会话列表 (1000001540.jpg)
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        itemsIndexed(GmyTextEditorSessionManager.sessions) { _, sessionItem ->
                            val isSelected = sessionItem.fileItem.path == activeSession.fileItem.path
                            val selectedRowBg = if (isDark) Color(0xFF1E3A5F) else Color(0xFFD8EEFF)
                            val titleColor = if (isSelected) {
                                if (isDark) Color(0xFF60A5FA) else Color(0xFF1565C0)
                            } else {
                                if (isDark) Color(0xFFE6EDF3) else Color(0xFF222222)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelected) selectedRowBg else Color.Transparent)
                                    .clickable {
                                        GmyTextEditorSessionManager.activeSessionPath = sessionItem.fileItem.path
                                        showLeftDrawer = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = if (isSelected) Color(0xFF1E88E5) else Color.Gray,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = (if (sessionItem.isDirty) "* " else "") + sessionItem.fileItem.name,
                                        color = titleColor,
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontStyle = if (isSelected) FontStyle.Italic else FontStyle.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = sessionItem.fileItem.path,
                                        color = if (isDark) Color(0xFF8B949E) else Color(0xFF757575),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val closingPath = sessionItem.fileItem.path
                                        GmyTextEditorSessionManager.closeSession(closingPath)
                                        if (GmyTextEditorSessionManager.sessions.isEmpty()) {
                                            showLeftDrawer = false
                                            onBack()
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "关闭该文档",
                                        tint = if (isDark) Color(0xFF8B949E) else Color(0xFF9E9E9E),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 抽屉底部：复刻 1000001540.jpg 亮蓝色「最小化」按钮
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Button(
                            onClick = {
                                showLeftDrawer = false
                                GmyTextEditorSessionManager.activeSessionPath = currentFileItem.path
                                GmyTextEditorSessionManager.isMinimized = true
                                onBack()
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Text(
                                text = "最小化",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // ========================================================================
    // 各类功能性弹窗（替换行、跳转行号、切换编码、自定义工具栏/菜单、未保存提醒、统计）
    // ========================================================================
    if (showSyntaxPickerDialog) {
        val syntaxChoices = listOf(
            "txt" to "无 (纯文本)",
            "md" to "Markdown (.md)",
            "c" to "C (.c / .h)",
            "cpp" to "C++ (.cpp / .hpp)",
            "java" to "Java (.java)",
            "kt" to "Kotlin (.kt / .kts)",
            "py" to "Python (.py)",
            "js" to "JavaScript / TypeScript (.js / .ts)",
            "json" to "JSON (.json)",
            "xml" to "XML / HTML (.xml / .html)",
            "sh" to "Shell (.sh)",
            "ini" to "YAML / INI (.yml / .ini)"
        )
        AlertDialog(
            onDismissRequest = { showSyntaxPickerDialog = false },
            title = { Text("选择语法高亮类型", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    syntaxChoices.forEach { (extCode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    activeSession.syntaxExtOverride = extCode
                                    showSyntaxPickerDialog = false
                                    toastBanner = "已切换语法高亮：$label"
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 15.sp)
                            if (currentExt == extCode) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF0D9FF6))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSyntaxPickerDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showSaveAsDialog) {
        var newFileName by remember { mutableStateOf("副本_${currentFileItem.name}") }
        AlertDialog(
            onDismissRequest = { showSaveAsDialog = false },
            title = { Text("另存为新文件", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = newFileName,
                    onValueChange = { newFileName = it },
                    label = { Text("输入新文件名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanName = newFileName.trim().ifEmpty { "副本_${currentFileItem.name}" }
                        val parentDir = File(currentFileItem.path).parentFile ?: Environment.getExternalStorageDirectory()
                        val destFile = File(parentDir, cleanName)
                        val bytes = activeSession.textFieldValue.text.toByteArray(activeSession.charset)
                        val ok = NioPrivilegeArchiveProvider.writePrivilegedBytes(context, destFile, bytes)
                        showSaveAsDialog = false
                        toastBanner = if (ok) "已另存为：${destFile.name}" else "另存为失败"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("保存", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveAsDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showReplaceLineDialog) {
        val clipDefault = remember {
            clipboardManager?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
                .orEmpty()
        }
        var replacementInput by remember { mutableStateOf(clipDefault) }
        AlertDialog(
            onDismissRequest = { showReplaceLineDialog = false },
            title = { Text("替换当前行 / 选中行", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("输入用于替换当前行的新文本（默认已填入剪贴板内容）：", fontSize = 13.sp)
                    OutlinedTextField(
                        value = replacementInput,
                        onValueChange = { replacementInput = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReplaceLineDialog = false
                        replaceCurrentOrSelectedLines(activeSession, replacementInput)
                        toastBanner = "已替换当前行内容"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("确定替换", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showReplaceLineDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showJumpLineDialog) {
        var lineInput by remember { mutableStateOf("${cursorLineAndCol.first}") }
        AlertDialog(
            onDismissRequest = { showJumpLineDialog = false },
            title = { Text("跳转至指定行号", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = lineInput,
                    onValueChange = { lineInput = it.filter { c -> c.isDigit() } },
                    label = { Text("输入目标行号 (从 1 开始)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetLine = (lineInput.toIntOrNull() ?: 1).coerceAtLeast(1)
                        showJumpLineDialog = false
                        var curLine = 1
                        var targetOffset = 0
                        for (i in 0 until fullText.length) {
                            if (curLine >= targetLine) {
                                targetOffset = i
                                break
                            }
                            if (fullText[i] == '\n') {
                                curLine++
                                targetOffset = i + 1
                            }
                        }
                        activeSession.textFieldValue = activeSession.textFieldValue.copy(
                            selection = TextRange(targetOffset.coerceIn(0, fullText.length))
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("立即跳转", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpLineDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showEncodingDialog) {
        val encodings = listOf("UTF-8", "GB18030", "GBK", "UTF-16LE", "UTF-16BE", "BIG5", "ISO-8859-1")
        AlertDialog(
            onDismissRequest = { showEncodingDialog = false },
            title = { Text("选择或重新解码文件编码", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column {
                    encodings.forEach { encName ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showEncodingDialog = false
                                    val cs = runCatching { Charset.forName(encName) }.getOrDefault(Charsets.UTF_8)
                                    val f = File(currentFileItem.path)
                                    if (!activeSession.isDirty && f.exists()) {
                                        val raw = runCatching { f.readBytes() }.getOrNull()
                                            ?: NioPrivilegeArchiveProvider.readPrivilegedBytes(context, f)
                                        if (raw != null) {
                                            val reDecoded = String(raw, cs)
                                            activeSession.textFieldValue = TextFieldValue(reDecoded, TextRange(0))
                                            activeSession.originalText = reDecoded
                                        }
                                    }
                                    activeSession.charset = cs
                                    activeSession.charsetName = encName
                                    toastBanner = "已切换编码为 $encName"
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(encName, fontSize = 15.sp, fontWeight = if (encName == activeSession.charsetName) FontWeight.Bold else FontWeight.Normal)
                            if (encName == activeSession.charsetName) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF0D9FF6))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEncodingDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }

    if (showCustomizeLineMenuDialog) {
        AlertDialog(
            onDismissRequest = { showCustomizeLineMenuDialog = false },
            title = { Text("自定义工具菜单 (✎)", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    EditorLineAction.entries.forEach { action ->
                        val checked = action.name in settings.enabledLineActions
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settings.enabledLineActions = if (checked && settings.enabledLineActions.size > 1) {
                                        settings.enabledLineActions - action.name
                                    } else {
                                        settings.enabledLineActions + action.name
                                    }
                                    settings.save()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(action.title, fontSize = 14.sp)
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    settings.enabledLineActions = if (!isChecked && settings.enabledLineActions.size > 1) {
                                        settings.enabledLineActions - action.name
                                    } else {
                                        settings.enabledLineActions + action.name
                                    }
                                    settings.save()
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomizeLineMenuDialog = false }) {
                    Text("完成", color = Color(0xFF0D9FF6), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showCustomizeSymbolsDialog) {
        var symInput by remember { mutableStateOf(settings.customQuickSymbols) }
        AlertDialog(
            onDismissRequest = { showCustomizeSymbolsDialog = false },
            title = { Text("编辑快捷功能栏符号", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("用英文逗号分隔每个快捷符号（例如 →,/,+,-,*,=,<,>）：", fontSize = 13.sp)
                    OutlinedTextField(
                        value = symInput,
                        onValueChange = { symInput = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        settings.customQuickSymbols = symInput.ifBlank { "→,/,+,-,*,=,<,>" }
                        settings.save()
                        showCustomizeSymbolsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("保存", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomizeSymbolsDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showCustomizeFloatingDialog) {
        val floatingOptions = listOf(
            "SEARCH" to "搜索选中词 (🔍)",
            "SELECT_ALL" to "全选 (⬚)",
            "CUT" to "剪切 (✂)",
            "COPY" to "复制 (❐)",
            "PASTE" to "粘贴 (📋)",
            "MORE" to "更多行工具 (⋮)"
        )
        AlertDialog(
            onDismissRequest = { showCustomizeFloatingDialog = false },
            title = { Text("编辑浮动选词菜单", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column {
                    floatingOptions.forEach { (key, label) ->
                        val checked = key in settings.enabledFloatingItems
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settings.enabledFloatingItems = if (checked && settings.enabledFloatingItems.size > 1) {
                                        settings.enabledFloatingItems - key
                                    } else {
                                        settings.enabledFloatingItems + key
                                    }
                                    settings.save()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 14.sp)
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    settings.enabledFloatingItems = if (!isChecked && settings.enabledFloatingItems.size > 1) {
                                        settings.enabledFloatingItems - key
                                    } else {
                                        settings.enabledFloatingItems + key
                                    }
                                    settings.save()
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomizeFloatingDialog = false }) {
                    Text("完成", color = Color(0xFF0D9FF6), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showFileStatsDialog) {
        val totalLines = fullText.count { it == '\n' } + 1
        val nonBlankChars = fullText.count { !it.isWhitespace() }
        AlertDialog(
            onDismissRequest = { showFileStatsDialog = false },
            title = { Text("文档统计与路径信息", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("文件名：${currentFileItem.name}", fontSize = 13.sp)
                    Text("完整路径：${currentFileItem.path}", fontSize = 12.sp, color = Color.Gray)
                    Text("当前编码：${activeSession.charsetName}", fontSize = 13.sp)
                    Text("总字符数：${fullText.length}（非空白字符：$nonBlankChars）", fontSize = 13.sp)
                    Text("总行数：$totalLines 行", fontSize = 13.sp)
                    Text("文件大小：${formatReadableBytes(currentFileItem.sizeBytes)}", fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showFileStatsDialog = false }) {
                    Text("确定", color = Color(0xFF0D9FF6), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showExtractExprDialog) {
        AlertDialog(
            onDismissRequest = { showExtractExprDialog = false },
            title = { Text("设置提取表达式", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "LINE" to "提取匹配整行（默认）",
                        "MATCH" to "仅提取匹配关键词",
                        "CUSTOM" to "自定义提取模板（如 \$0、\$1）"
                    ).forEach { (modeKey, modeLabel) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { extractMode = modeKey }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = extractMode == modeKey,
                                onClick = { extractMode = modeKey }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(modeLabel, fontSize = 14.sp)
                        }
                    }
                    if (extractMode == "CUSTOM") {
                        OutlinedTextField(
                            value = customExtractTemplate,
                            onValueChange = { customExtractTemplate = it },
                            label = { Text("提取表达式模板") },
                            placeholder = { Text("\$0") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showExtractExprDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("确定", color = Color.White)
                }
            }
        )
    }

    extractedPreviewText?.let { previewTxt ->
        ExtractedSearchResultScreen(
            extractedText = previewTxt,
            isDark = isDark,
            fontSizeSp = liveFontSizeSp,
            onBack = { extractedPreviewText = null },
            onCopyAll = {
                clipboardManager?.setPrimaryClip(ClipData.newPlainText("search_extract", previewTxt))
                toastBanner = "已复制提取结果到剪贴板"
            },
            onSaveAsNewFile = {
                val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                    .apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date())
                val outFile = File(docsDir, "extract_$stamp.txt")
                runCatching { outFile.writeText(previewTxt, Charsets.UTF_8) }
                    .onSuccess { toastBanner = "已保存到 ${outFile.name}" }
                    .onFailure { toastBanner = "保存失败: ${it.message}" }
            }
        )
    }

    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("未保存提醒", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("当前文件「${currentFileItem.name}」已修改但尚未保存，是否在退出前保存？", fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        GmyTextEditorSessionManager.saveSessionToDisk(context, activeSession)
                        showUnsavedExitDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("保存并退出", color = Color.White)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            GmyTextEditorSessionManager.closeSession(currentFileItem.path)
                            showUnsavedExitDialog = false
                            onBack()
                        }
                    ) {
                        Text("放弃修改", color = Color(0xFFEF4444))
                    }
                    TextButton(onClick = { showUnsavedExitDialog = false }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    if (showExternalModifiedDialog) {
        AlertDialog(
            onDismissRequest = { showExternalModifiedDialog = false },
            title = { Text("文件已被外部修改", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("检测到「${currentFileItem.name}」在磁盘上的内容已发生变更，是否重新加载最新内容？", fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        showExternalModifiedDialog = false
                        val f = File(currentFileItem.path)
                        val res = TextEncodingDetector.readTextAutoCharset(f, maxPreviewBytes = 4 * 1024 * 1024)
                        activeSession.textFieldValue = TextFieldValue(res.content, TextRange(0))
                        activeSession.originalText = res.content
                        activeSession.lastKnownModified = f.lastModified()
                        toastBanner = "已重新加载最新文件内容"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9FF6))
                ) {
                    Text("重新加载", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        activeSession.lastKnownModified = File(currentFileItem.path).lastModified()
                        showExternalModifiedDialog = false
                    }
                ) {
                    Text("保留当前编辑")
                }
            }
        )
    }

    if (showExternalDeletedDialog) {
        AlertDialog(
            onDismissRequest = { showExternalDeletedDialog = false },
            title = { Text("文件已被删除", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("检测到「${currentFileItem.name}」已从存储设备中被删除，是否将其从文本编辑器移除？", fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        showExternalDeletedDialog = false
                        GmyTextEditorSessionManager.closeSession(currentFileItem.path)
                        if (GmyTextEditorSessionManager.sessions.isEmpty()) {
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("从编辑器移除", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExternalDeletedDialog = false }) {
                    Text("保留在编辑器")
                }
            }
        )
    }
}

// ============================================================================
// 右上角 ✎ 铅笔菜单 10 大行与文本操作核心实现 (1000001547.jpg)
// ============================================================================
private fun findSelectedLinesCharBounds(text: String, selection: TextRange): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    val minPos = selection.min.coerceIn(0, text.length)
    val maxPos = selection.max.coerceIn(0, text.length)

    var lineStart = minPos
    while (lineStart > 0 && text[lineStart - 1] != '\n') {
        lineStart--
    }

    var lineEnd = maxPos
    while (lineEnd < text.length && text[lineEnd] != '\n') {
        lineEnd++
    }
    return lineStart to lineEnd
}

private fun executeEditorLineAction(
    action: EditorLineAction,
    session: EditorDocumentSession,
    settings: MtEditorSettingsState,
    clipboard: ClipboardManager?
): String {
    val tfv = session.textFieldValue
    val text = tfv.text
    val sel = tfv.selection
    val (lineStart, lineEnd) = findSelectedLinesCharBounds(text, sel)
    val lineText = text.substring(lineStart, lineEnd)

    return when (action) {
        EditorLineAction.COPY_LINE -> {
            clipboard?.setPrimaryClip(ClipData.newPlainText("line_copy", lineText))
            "已复制当前行（不含行号）"
        }

        EditorLineAction.CUT_LINE -> {
            clipboard?.setPrimaryClip(ClipData.newPlainText("line_cut", lineText))
            val removeStart = if (lineEnd < text.length) lineStart else max(0, lineStart - 1)
            val removeEnd = if (lineEnd < text.length) lineEnd + 1 else lineEnd
            val newText = text.removeRange(removeStart, removeEnd)
            val newCursor = lineStart.coerceIn(0, newText.length)
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
            "已剪切当前行"
        }

        EditorLineAction.DELETE_LINE -> {
            val removeStart = if (lineEnd < text.length) lineStart else max(0, lineStart - 1)
            val removeEnd = if (lineEnd < text.length) lineEnd + 1 else lineEnd
            val newText = text.removeRange(removeStart, removeEnd)
            val newCursor = lineStart.coerceIn(0, newText.length)
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
            "已删除当前行"
        }

        EditorLineAction.CLEAR_LINE -> {
            val newText = text.replaceRange(lineStart, lineEnd, "")
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(lineStart)))
            "已清空当前行内容"
        }

        EditorLineAction.REPLACE_LINE -> {
            "替换当前行"
        }

        EditorLineAction.DUPLICATE_LINE -> {
            val insertion = "\n$lineText"
            val newText = StringBuilder(text).insert(lineEnd, insertion).toString()
            val newCursor = (lineEnd + insertion.length).coerceIn(0, newText.length)
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
            "已向下重复当前行"
        }

        EditorLineAction.TO_UPPERCASE -> {
            if (!sel.collapsed) {
                val s = sel.min.coerceIn(0, text.length)
                val e = sel.max.coerceIn(0, text.length)
                val upper = text.substring(s, e).uppercase()
                val newText = text.replaceRange(s, e, upper)
                session.updateTextWithUndo(TextFieldValue(newText, TextRange(s, s + upper.length)))
                "已将选中文本转为大写"
            } else {
                val upper = lineText.uppercase()
                val newText = text.replaceRange(lineStart, lineEnd, upper)
                session.updateTextWithUndo(TextFieldValue(newText, TextRange(sel.start.coerceIn(0, newText.length))))
                "已将当前行转为大写"
            }
        }

        EditorLineAction.TO_LOWERCASE -> {
            if (!sel.collapsed) {
                val s = sel.min.coerceIn(0, text.length)
                val e = sel.max.coerceIn(0, text.length)
                val lower = text.substring(s, e).lowercase()
                val newText = text.replaceRange(s, e, lower)
                session.updateTextWithUndo(TextFieldValue(newText, TextRange(s, s + lower.length)))
                "已将选中文本转为小写"
            } else {
                val lower = lineText.lowercase()
                val newText = text.replaceRange(lineStart, lineEnd, lower)
                session.updateTextWithUndo(TextFieldValue(newText, TextRange(sel.start.coerceIn(0, newText.length))))
                "已将当前行转为小写"
            }
        }

        EditorLineAction.INDENT_LINE -> {
            val indentUnit = if (settings.useTabForIndent) "\t" else " ".repeat(settings.tabSize.coerceAtLeast(1))
            val indentedBlock = lineText.split('\n').joinToString("\n") { indentUnit + it }
            val newText = text.replaceRange(lineStart, lineEnd, indentedBlock)
            val newCursor = (lineStart + indentedBlock.length).coerceIn(0, newText.length)
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
            "已增加缩进"
        }

        EditorLineAction.UNINDENT_LINE -> {
            val tabSz = settings.tabSize.coerceAtLeast(1)
            val unindentedBlock = lineText.split('\n').joinToString("\n") { ln ->
                when {
                    ln.startsWith("\t") -> ln.substring(1)
                    else -> {
                        var removeSpaces = 0
                        while (removeSpaces < tabSz && removeSpaces < ln.length && ln[removeSpaces] == ' ') {
                            removeSpaces++
                        }
                        ln.substring(removeSpaces)
                    }
                }
            }
            val newText = text.replaceRange(lineStart, lineEnd, unindentedBlock)
            val newCursor = (lineStart + unindentedBlock.length).coerceIn(0, newText.length)
            session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
            "已减小缩进"
        }
    }
}

private fun replaceCurrentOrSelectedLines(session: EditorDocumentSession, replacement: String) {
    val tfv = session.textFieldValue
    val text = tfv.text
    val (lineStart, lineEnd) = findSelectedLinesCharBounds(text, tfv.selection)
    val newText = text.replaceRange(lineStart, lineEnd, replacement)
    val newCursor = (lineStart + replacement.length).coerceIn(0, newText.length)
    session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
}

private fun insertTextAtSelection(session: EditorDocumentSession, insertStr: String) {
    val tfv = session.textFieldValue
    val text = tfv.text
    val s = tfv.selection.min.coerceIn(0, text.length)
    val e = tfv.selection.max.coerceIn(0, text.length)
    val newText = text.replaceRange(s, e, insertStr)
    val newCursor = (s + insertStr.length).coerceIn(0, newText.length)
    session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
}

private fun applyCodeCompletion(
    session: EditorDocumentSession,
    prefix: String,
    candidate: String
) {
    val tfv = session.textFieldValue
    val text = tfv.text
    val cur = tfv.selection.start.coerceIn(0, text.length)
    val startReplace = (cur - prefix.length).coerceAtLeast(0)
    val newText = text.replaceRange(startReplace, cur, candidate)
    val newCursor = (startReplace + candidate.length).coerceIn(0, newText.length)
    session.updateTextWithUndo(TextFieldValue(newText, TextRange(newCursor)))
}

private fun processAutoIndentAndCompletionOnInput(
    oldValue: TextFieldValue,
    newValue: TextFieldValue,
    settings: MtEditorSettingsState,
    completionCandidates: List<String>,
    currentWordPrefix: String
): TextFieldValue {
    val oldText = oldValue.text
    val newText = newValue.text
    val newCursor = newValue.selection.start

    // 检测是否刚刚按下了回车键 '\n'
    if (newText.length == oldText.length + 1 &&
        newCursor > 0 &&
        newText[newCursor - 1] == '\n'
    ) {
        // 1. 若开启「回车应用补全」且存在候选词，优先应用第一个补全项
        if (settings.enterAppliesCompletion && completionCandidates.isNotEmpty() && currentWordPrefix.length >= 2) {
            val topCandidate = completionCandidates.first()
            val textWithoutNewline = newText.removeRange(newCursor - 1, newCursor)
            val startReplace = (newCursor - 1 - currentWordPrefix.length).coerceAtLeast(0)
            val completed = textWithoutNewline.replaceRange(startReplace, newCursor - 1, topCandidate)
            return TextFieldValue(
                text = completed,
                selection = TextRange((startReplace + topCandidate.length).coerceIn(0, completed.length))
            )
        }

        // 2. 若开启「自动缩进」，自动沿用上一行的前导空白缩进（遇到 '{' 或 ':' 结尾额外加一级缩进）
        if (settings.autoIndent) {
            val prevLineEnd = newCursor - 1
            var prevLineStart = prevLineEnd
            while (prevLineStart > 0 && newText[prevLineStart - 1] != '\n') {
                prevLineStart--
            }
            val prevLine = newText.substring(prevLineStart, prevLineEnd)
            val leadingIndent = prevLine.takeWhile { it == ' ' || it == '\t' }
            val trimmedPrev = prevLine.trimEnd()
            val extraIndent = if (trimmedPrev.endsWith("{") || trimmedPrev.endsWith(":")) {
                if (settings.useTabForIndent) "\t" else " ".repeat(settings.tabSize.coerceAtLeast(1))
            } else ""
            val totalIndent = leadingIndent + extraIndent
            if (totalIndent.isNotEmpty()) {
                val withIndent = StringBuilder(newText).insert(newCursor, totalIndent).toString()
                return TextFieldValue(
                    text = withIndent,
                    selection = TextRange((newCursor + totalIndent.length).coerceIn(0, withIndent.length))
                )
            }
        }
    }
    return newValue
}

// ============================================================================
// 1:1 复刻「设置」完整页面 (1000001542.jpg ~ 1000001546.jpg 共 7 大分区 31 项配置)
// ============================================================================
@Composable
private fun MtEditorSettingsFullScreen(
    settings: MtEditorSettingsState,
    isDark: Boolean,
    onBack: () -> Unit,
    onOpenCustomizeSymbols: () -> Unit,
    onOpenCustomizeFloating: () -> Unit,
    onOpenCustomizeLineTools: () -> Unit
) {
    BackHandler(onBack = onBack)

    var showFontTypeDialog by remember { mutableStateOf(false) }
    var showFontSizeDialog by remember { mutableStateOf(false) }
    var showLineSpacingDialog by remember { mutableStateOf(false) }
    var showTabSizeDialog by remember { mutableStateOf(false) }
    var showSyntaxManageDialog by remember { mutableStateOf(false) }
    var showCompletionHeightDialog by remember { mutableStateOf(false) }
    var showAutoPageSizeDialog by remember { mutableStateOf(false) }
    var showSmoothThresholdDialog by remember { mutableStateOf(false) }
    var showRetentionModeDialog by remember { mutableStateOf(false) }

    val pageBg = if (isDark) Color(0xFF141619) else Color(0xFFFAFAFA)
    val sectionColor = Color(0xFF1565C0)
    val titleColor = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
    val subColor = if (isDark) Color(0xFF8B949E) else Color(0xFF757575)

    Scaffold(
        containerColor = pageBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .background(Color(0xFF2B2B2B))
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "设置",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // ---------------- 分区 1：字体与排版 (1000001542.jpg) ----------------
            item {
                MtSettingsSectionHeader("字体与排版", sectionColor)
                MtSettingsClickItem("字体", settings.fontType, titleColor, subColor) {
                    showFontTypeDialog = true
                }
                MtSettingsClickItem("字体大小", "${settings.fontSizeSp}", titleColor, subColor) {
                    showFontSizeDialog = true
                }
                MtSettingsClickItem("自定义行距", settings.lineSpacingDisplayText, titleColor, subColor) {
                    showLineSpacingDialog = true
                }
                MtSettingsSwitchItem(
                    title = "自动换行不断词",
                    subtitle = "自动换行时可保持单词完整，防止被切断到下一行",
                    checked = settings.wordWrapKeepWords,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.wordWrapKeepWords = it
                    settings.save()
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 2：辅助显示 (1000001542.jpg & 1000001543.jpg) ----------------
            item {
                MtSettingsSectionHeader("辅助显示", sectionColor)
                MtSettingsSwitchItem(
                    title = "显示行号信息",
                    subtitle = "在文本左侧显示行号",
                    checked = settings.showLineNumbers,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showLineNumbers = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "固定行号信息",
                    subtitle = "始终将行号固定显示在左边",
                    checked = settings.pinLineNumbers,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.pinLineNumbers = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "显示自动换行箭头",
                    subtitle = "用箭头标记自动换行的位置，便于区分自动换行与文本中的换行符",
                    checked = settings.showSoftWrapArrows,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showSoftWrapArrows = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "显示空白符号",
                    subtitle = "空格显示为一个点，制表符显示为一条横线",
                    checked = settings.showWhitespaceSymbols,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showWhitespaceSymbols = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "隐藏单个空格",
                    subtitle = "不显示没有和其它空白符相邻的空格",
                    checked = settings.hideSingleSpaces,
                    enabled = settings.showWhitespaceSymbols,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.hideSingleSpaces = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "显示 ASCII 控制字符",
                    subtitle = "将不可见的制御字符显示为 NUL、ESC 等缩写标记",
                    checked = settings.showAsciiControlChars,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showAsciiControlChars = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "显示 Unicode 特殊字符",
                    subtitle = "将零宽空格、不换行空格、方向控制符等显示为 ZWSP、NBSP、LRM 等缩写标记",
                    checked = settings.showUnicodeSpecialChars,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showUnicodeSpecialChars = it
                    settings.save()
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 3：缩进 (1000001543.jpg & 1000001544.jpg) ----------------
            item {
                MtSettingsSectionHeader("缩进", sectionColor)
                MtSettingsSwitchItem(
                    title = "自动缩进",
                    subtitle = "按回车换行时，自动沿用上一行的缩进",
                    checked = settings.autoIndent,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.autoIndent = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "使用制表符进行缩进",
                    subtitle = "使用 \\t 代替空格进行缩进",
                    checked = settings.useTabForIndent,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.useTabForIndent = it
                    settings.save()
                }
                MtSettingsClickItem("制表符大小 (\\t)", "${settings.tabSize}", titleColor, subColor) {
                    showTabSizeDialog = true
                }
                MtSettingsSwitchItem(
                    title = "显示缩进参考线",
                    subtitle = "用竖线标示文本的缩进层级",
                    checked = settings.showIndentGuides,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showIndentGuides = it
                    settings.save()
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 4：语法与补全 (1000001544.jpg) ----------------
            item {
                MtSettingsSectionHeader("语法与补全", sectionColor)
                MtSettingsSwitchItem(
                    title = "语法高亮",
                    subtitle = null,
                    checked = settings.syntaxHighlightEnabled,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.syntaxHighlightEnabled = it
                    settings.save()
                }
                MtSettingsClickItem("语法文件管理", null, titleColor, subColor) {
                    showSyntaxManageDialog = true
                }
                MtSettingsSwitchItem(
                    title = "回车应用补全",
                    subtitle = "按回车键时应用第一个补全项",
                    checked = settings.enterAppliesCompletion,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.enterAppliesCompletion = it
                    settings.save()
                }
                MtSettingsClickItem("补全窗口最大高度", "${settings.completionMaxRows}", titleColor, subColor) {
                    showCompletionHeightDialog = true
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 5：工具与手势 (1000001544.jpg & 1000001545.jpg) ----------------
            item {
                MtSettingsSectionHeader("工具与手势", sectionColor)
                MtSettingsSwitchItem(
                    title = "快捷功能栏",
                    subtitle = null,
                    checked = settings.showQuickSymbolBar,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.showQuickSymbolBar = it
                    settings.save()
                }
                MtSettingsClickItem("编辑快捷功能栏", null, titleColor, subColor) {
                    onOpenCustomizeSymbols()
                }
                MtSettingsClickItem("编辑浮动菜单", null, titleColor, subColor) {
                    onOpenCustomizeFloating()
                }
                MtSettingsClickItem("编辑工具菜单", null, titleColor, subColor) {
                    onOpenCustomizeLineTools()
                }
                MtSettingsSwitchItem(
                    title = "启用放大镜",
                    subtitle = null,
                    checked = settings.enableMagnifier,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.enableMagnifier = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "双指缩放",
                    subtitle = null,
                    checked = settings.pinchToZoomFont,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.pinchToZoomFont = it
                    settings.save()
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 6：大文件处理 (1000001545.jpg & 1000001546.jpg) ----------------
            item {
                MtSettingsSectionHeader("大文件处理", sectionColor)
                MtSettingsClickItem(
                    title = "自动分页大小",
                    subtitle = "文本长度超过设定大小时自动分页。设置范围为10万到10亿字符，打开或重新加载文件时生效\n当前值：${settings.autoPageSizeDisplayText}",
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    showAutoPageSizeDialog = true
                }
                MtSettingsClickItem(
                    title = "自动开启流畅模式阈值",
                    subtitle = "打开文件时，如果文本长度超过指定长度，则自动开启流畅模式\n当前值：${settings.smoothThresholdDisplayText}",
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    showSmoothThresholdDialog = true
                }
                MtSettingsDivider(isDark)
            }

            // ---------------- 分区 7：编辑偏好 (1000001546.jpg) ----------------
            item {
                MtSettingsSectionHeader("编辑偏好", sectionColor)
                MtSettingsClickItem(
                    title = "新文件保留偏好",
                    subtitle = "对于新打开的文件，在退出时是否将其保留在文本编辑器以供下次编辑\n当前：${settings.newFileRetentionMode}",
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    showRetentionModeDialog = true
                }
                MtSettingsSwitchItem(
                    title = "检测文件是否被修改",
                    subtitle = "检测到文件被修改后，会提示您是否重新加载文件",
                    checked = settings.detectFileModified,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.detectFileModified = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "检测文件是否被删除",
                    subtitle = "检测到文件被删除后，会提示您是否将该文件从编辑器移除",
                    checked = settings.detectFileDeleted,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.detectFileDeleted = it
                    settings.save()
                }
                MtSettingsSwitchItem(
                    title = "退出前双次确认",
                    subtitle = "开启后需要点击两次返回键才能退出",
                    checked = settings.doubleBackToExit,
                    titleColor = titleColor,
                    subColor = subColor
                ) {
                    settings.doubleBackToExit = it
                    settings.save()
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    // 设置项弹窗
    if (showFontTypeDialog) {
        val options = listOf("正常字体", "等宽字体", "衬线字体")
        SingleChoiceSettingDialog(
            title = "字体",
            options = options,
            current = settings.fontType,
            onSelect = {
                settings.fontType = it
                settings.save()
                showFontTypeDialog = false
            },
            onDismiss = { showFontTypeDialog = false }
        )
    }

    if (showFontSizeDialog) {
        val options = (10..28).map { "$it" }
        SingleChoiceSettingDialog(
            title = "字体大小",
            options = options,
            current = "${settings.fontSizeSp}",
            onSelect = {
                settings.fontSizeSp = it.toIntOrNull() ?: 15
                settings.save()
                showFontSizeDialog = false
            },
            onDismiss = { showFontSizeDialog = false }
        )
    }

    if (showLineSpacingDialog) {
        val pairs = listOf(
            "1倍" to 1.0f,
            "1.15倍" to 1.15f,
            "1.25倍" to 1.25f,
            "1.5倍" to 1.5f,
            "1.75倍" to 1.75f,
            "2倍" to 2.0f
        )
        SingleChoiceSettingDialog(
            title = "自定义行距",
            options = pairs.map { it.first },
            current = settings.lineSpacingDisplayText,
            onSelect = { chosen ->
                settings.lineSpacingMultiplier = pairs.firstOrNull { it.first == chosen }?.second ?: 1.0f
                settings.save()
                showLineSpacingDialog = false
            },
            onDismiss = { showLineSpacingDialog = false }
        )
    }

    if (showTabSizeDialog) {
        val options = listOf("2", "4", "8")
        SingleChoiceSettingDialog(
            title = "制表符大小 (\\t)",
            options = options,
            current = "${settings.tabSize}",
            onSelect = {
                settings.tabSize = it.toIntOrNull() ?: 4
                settings.save()
                showTabSizeDialog = false
            },
            onDismiss = { showTabSizeDialog = false }
        )
    }

    if (showCompletionHeightDialog) {
        val options = listOf("1", "2", "3", "4", "5", "6", "8")
        SingleChoiceSettingDialog(
            title = "补全窗口最大高度",
            options = options,
            current = "${settings.completionMaxRows}",
            onSelect = {
                settings.completionMaxRows = it.toIntOrNull() ?: 3
                settings.save()
                showCompletionHeightDialog = false
            },
            onDismiss = { showCompletionHeightDialog = false }
        )
    }

    if (showAutoPageSizeDialog) {
        val pairs = listOf(
            "10万字符" to 100_000,
            "20万字符" to 200_000,
            "50万字符" to 500_000,
            "100万字符" to 1_000_000,
            "500万字符" to 5_000_000
        )
        SingleChoiceSettingDialog(
            title = "自动分页大小",
            options = pairs.map { it.first },
            current = settings.autoPageSizeDisplayText,
            onSelect = { chosen ->
                settings.autoPageSizeChars = pairs.firstOrNull { it.first == chosen }?.second ?: 500_000
                settings.save()
                showAutoPageSizeDialog = false
            },
            onDismiss = { showAutoPageSizeDialog = false }
        )
    }

    if (showSmoothThresholdDialog) {
        val pairs = listOf(
            "5万字符" to 50_000,
            "10万字符" to 100_000,
            "20万字符" to 200_000,
            "50万字符" to 500_000
        )
        SingleChoiceSettingDialog(
            title = "自动开启流畅模式阈值",
            options = pairs.map { it.first },
            current = settings.smoothThresholdDisplayText,
            onSelect = { chosen ->
                settings.smoothModeThresholdChars = pairs.firstOrNull { it.first == chosen }?.second ?: 100_000
                settings.save()
                showSmoothThresholdDialog = false
            },
            onDismiss = { showSmoothThresholdDialog = false }
        )
    }

    if (showRetentionModeDialog) {
        val options = listOf("保留已修改的文件", "始终保留所有打开的文件", "退出时不保留")
        SingleChoiceSettingDialog(
            title = "新文件保留偏好",
            options = options,
            current = settings.newFileRetentionMode,
            onSelect = {
                settings.newFileRetentionMode = it
                settings.save()
                showRetentionModeDialog = false
            },
            onDismiss = { showRetentionModeDialog = false }
        )
    }

    if (showSyntaxManageDialog) {
        val langEntries = listOf(
            "c" to "C / C++ (.c, .cpp, .h, .hpp)",
            "java" to "Java (.java)",
            "kt" to "Kotlin (.kt, .kts)",
            "py" to "Python (.py)",
            "js" to "JavaScript / TypeScript (.js, .ts)",
            "json" to "JSON (.json)",
            "xml" to "XML / HTML (.xml, .html)",
            "md" to "Markdown (.md, .markdown)",
            "sh" to "Shell Script (.sh, .bash)",
            "ini" to "YAML / INI / Properties (.yml, .ini, .conf)"
        )
        AlertDialog(
            onDismissRequest = { showSyntaxManageDialog = false },
            title = { Text("语法文件管理", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    langEntries.forEach { (extKey, label) ->
                        val enabled = extKey !in settings.disabledSyntaxExts
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settings.disabledSyntaxExts = if (enabled) {
                                        settings.disabledSyntaxExts + extKey
                                    } else {
                                        settings.disabledSyntaxExts - extKey
                                    }
                                    settings.save()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 14.sp)
                            Switch(
                                checked = enabled,
                                onCheckedChange = { on ->
                                    settings.disabledSyntaxExts = if (!on) {
                                        settings.disabledSyntaxExts + extKey
                                    } else {
                                        settings.disabledSyntaxExts - extKey
                                    }
                                    settings.save()
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSyntaxManageDialog = false }) {
                    Text("确定", color = Color(0xFF1565C0), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun MtSettingsSectionHeader(title: String, color: Color) {
    Text(
        text = title,
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun MtSettingsClickItem(
    title: String,
    subtitle: String?,
    titleColor: Color,
    subColor: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(text = title, color = titleColor, fontSize = 16.sp)
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(text = subtitle, color = subColor, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun MtSettingsSwitchItem(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    titleColor: Color,
    subColor: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    val alpha = if (enabled) 1f else 0.42f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, color = titleColor.copy(alpha = alpha), fontSize = 16.sp)
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(text = subtitle, color = subColor.copy(alpha = alpha), fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF1565C0),
                uncheckedThumbColor = Color(0xFF757575),
                uncheckedTrackColor = Color(0xFFE0E0E0)
            )
        )
    }
}

@Composable
private fun MtSettingsDivider(isDark: Boolean) {
    HorizontalDivider(
        color = if (isDark) Color(0xFF282C34) else Color(0xFFE5E7EB),
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun SingleChoiceSettingDialog(
    title: String,
    options: List<String>,
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { opt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(opt) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = opt == current, onClick = { onSelect(opt) })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(opt, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

// ============================================================================
// Markdown 富文本渲染器（点击顶部 👁 小眼睛切换至「非编辑模式」时展示）
// ============================================================================
private data class EditorSearchResult(
    val matches: List<IntRange>,
    val regex: Regex?,
    val errorMessage: String? = null
)

private fun computeEditorSearchMatches(
    text: String,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean,
    useRegex: Boolean
): EditorSearchResult {
    if (query.isEmpty() || text.isEmpty()) {
        return EditorSearchResult(emptyList(), null, null)
    }
    val rawPattern = if (useRegex) query else Regex.escape(query)
    val finalPattern = if (wholeWord) "(?<![\\w])(?:$rawPattern)(?![\\w])" else rawPattern
    val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
    val regex = try {
        Regex(finalPattern, options)
    } catch (e: PatternSyntaxException) {
        return EditorSearchResult(emptyList(), null, e.description ?: e.message ?: "语法错误")
    }

    val matches = ArrayList<IntRange>(64)
    val seq = regex.findAll(text)
    for (m in seq) {
        if (!m.range.isEmpty()) {
            matches.add(m.range)
            if (matches.size >= 5000) break
        }
    }
    return EditorSearchResult(matches, regex, null)
}

private fun extractSearchMatchesText(
    text: String,
    result: EditorSearchResult,
    mode: String,
    customTemplate: String
): String {
    if (result.matches.isEmpty()) return ""
    return when (mode) {
        "MATCH" -> result.matches.joinToString("\n") { r ->
            text.substring(r.first, (r.last + 1).coerceAtMost(text.length))
        }
        "CUSTOM" -> {
            val rx = result.regex
            val tpl = customTemplate.ifEmpty { "$0" }
            result.matches.joinToString("\n") { r ->
                val sub = text.substring(r.first, (r.last + 1).coerceAtMost(text.length))
                if (rx != null) runCatching { rx.replace(sub, tpl) }.getOrDefault(sub) else sub
            }
        }
        else -> {
            val seenLines = LinkedHashSet<Int>()
            val outLines = ArrayList<String>()
            for (r in result.matches) {
                val pos = r.first.coerceIn(0, text.length)
                val lineStart = text.lastIndexOf('\n', (pos - 1).coerceAtLeast(0)).let {
                    if (pos == 0 || it < 0) 0 else it + 1
                }
                if (seenLines.add(lineStart)) {
                    val lineEnd = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
                    outLines.add(text.substring(lineStart, lineEnd))
                }
            }
            outLines.joinToString("\n")
        }
    }
}

@Composable
private fun ExtractedSearchResultScreen(
    extractedText: String,
    isDark: Boolean,
    fontSizeSp: Float,
    onBack: () -> Unit,
    onCopyAll: () -> Unit,
    onSaveAsNewFile: () -> Unit
) {
    BackHandler(onBack = onBack)
    var showMenu by remember { mutableStateOf(false) }
    val lines = remember(extractedText) { extractedText.split('\n') }
    val bgColor = if (isDark) Color(0xFF16181D) else Color.White
    val textColor = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
    val gutterColor = if (isDark) Color(0xFF6E7681) else Color(0xFF9EA7B3)

    Surface(
        color = bgColor,
        modifier = Modifier.fillMaxSize().zIndex(50f)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2B2B2B))
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Text(
                    text = "提取搜索结果",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onCopyAll) {
                    Icon(Icons.Default.IosShare, contentDescription = "复制全部", tint = Color.White)
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = Color.White)
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = if (isDark) Color(0xFF252830) else Color.White
                    ) {
                        val menuTxt = if (isDark) Color.White else Color(0xFF1F2328)
                        DropdownMenuItem(
                            text = { Text("复制全部", color = menuTxt) },
                            onClick = {
                                showMenu = false
                                onCopyAll()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("另存为新文档", color = menuTxt) },
                            onClick = {
                                showMenu = false
                                onSaveAsNewFile()
                            }
                        )
                    }
                }
            }

            SelectionContainer {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                ) {
                    itemsIndexed(lines) { idx, line ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            DisableSelection {
                                Text(
                                    text = "${idx + 1}",
                                    color = gutterColor,
                                    fontSize = (fontSizeSp * 0.80f).sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .widthIn(min = 32.dp)
                                        .padding(horizontal = 6.dp)
                                )
                            }
                            Text(
                                text = line.ifEmpty { " " },
                                color = textColor,
                                fontSize = fontSizeSp.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 120fps 原生硬件加速全文编辑器：行号由 Canvas 左侧绘制（不可选中、不混入复制结果）
// 支持长按原生「全选」直接选中全文所有行、丝滑惯性滑动、搜索高亮与即时编辑保存
// ============================================================================
private class LineNumberedFastEditText(context: Context) : EditText(context) {
    var showLineNumbers: Boolean = true
    var gutterBgColorInt: Int = 0xFF161B22.toInt()
    var gutterTextColorInt: Int = 0xFF6E7681.toInt()
    var gutterDividerColorInt: Int = 0xFF2D333B.toInt()
    var onScrollDirectionChanged: ((showSubHeader: Boolean) -> Unit)? = null
    private val gutterBgPaint = AndroidPaint()
    private val gutterDividerPaint = AndroidPaint()
    private val gutterTextPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        typeface = AndroidTypeface.MONOSPACE
        textAlign = AndroidPaint.Align.RIGHT
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        if (vert <= 8) {
            onScrollDirectionChanged?.invoke(true)
        } else if (vert - oldVert > 12) {
            onScrollDirectionChanged?.invoke(false)
        } else if (oldVert - vert > 12) {
            onScrollDirectionChanged?.invoke(true)
        }
    }

    fun refreshGutterPadding() {
        val density = resources.displayMetrics.density
        if (!showLineNumbers) {
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (64 * density).toInt())
            return
        }
        val logicalLines = ((text?.count { it == '\n' } ?: 0) + 1).coerceAtLeast(1)
        val digits = logicalLines.toString().length.coerceAtLeast(2)
        gutterTextPaint.textSize = textSize * 0.76f
        val gutterPx = (gutterTextPaint.measureText("9".repeat(digits)) + 8 * density).toInt()
        setPadding(gutterPx + (4 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (64 * density).toInt())
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (showLineNumbers) {
            val density = resources.displayMetrics.density
            val gutterRight = (paddingLeft - (3 * density)).coerceAtLeast(0f)
            val scrollXPos = scrollX.toFloat()
            val scrollYPos = scrollY.toFloat()
            gutterBgPaint.color = gutterBgColorInt
            canvas.drawRect(scrollXPos, scrollYPos, scrollXPos + gutterRight, scrollYPos + height, gutterBgPaint)
            gutterDividerPaint.color = gutterDividerColorInt
            canvas.drawLine(scrollXPos + gutterRight, scrollYPos, scrollXPos + gutterRight, scrollYPos + height, gutterDividerPaint)

            val textLayout = layout
            if (textLayout != null) {
                gutterTextPaint.color = gutterTextColorInt
                gutterTextPaint.textSize = textSize * 0.76f
                val topVisibleY = scrollY - totalPaddingTop
                val bottomVisibleY = scrollY + height - totalPaddingTop
                val firstLine = textLayout.getLineForVertical(topVisibleY.coerceAtLeast(0))
                val lastLine = textLayout.getLineForVertical(bottomVisibleY.coerceAtLeast(0)).coerceAtMost(textLayout.lineCount - 1)
                val textCharSeq = text
                var logicalLine = 1
                val startOffset = textLayout.getLineStart(firstLine)
                for (i in 0 until startOffset.coerceAtMost(textCharSeq.length)) {
                    if (textCharSeq[i] == '\n') logicalLine++
                }
                val drawX = scrollXPos + gutterRight - (3 * density)
                for (lineIdx in firstLine..lastLine) {
                    val lineStart = textLayout.getLineStart(lineIdx)
                    val isLogicalStart = (lineIdx == 0) || (lineStart > 0 && lineStart <= textCharSeq.length && textCharSeq[lineStart - 1] == '\n')
                    if (isLogicalStart) {
                        val baseline = textLayout.getLineBaseline(lineIdx) + totalPaddingTop
                        canvas.drawText(logicalLine.toString(), drawX, baseline.toFloat(), gutterTextPaint)
                        logicalLine++
                    }
                }
            }
        }
        super.onDraw(canvas)
    }
}

@Composable
private fun NativeFastTextEditorView(
    session: EditorDocumentSession,
    fullText: String,
    isDark: Boolean,
    fontSizeSp: Float,
    settings: MtEditorSettingsState,
    searchMatches: List<IntRange>,
    activeMatchIndex: Int,
    onSubHeaderVisibilityChange: (Boolean) -> Unit
) {
    val bgInt = if (isDark) 0xFF0D1117.toInt() else 0xFFFFFFFF.toInt()
    val textInt = if (isDark) 0xFFE6EDF3.toInt() else 0xFF1F2328.toInt()
    val gutterBgInt = if (isDark) 0xFF161B22.toInt() else 0xFFF6F8FA.toInt()
    val gutterTextInt = if (isDark) 0xFF6E7681.toInt() else 0xFF656D76.toInt()
    val dividerInt = if (isDark) 0xFF2D333B.toInt() else 0xFFE2E5EC.toInt()

    var suppressWatcher by remember { mutableStateOf(false) }
    var lastAppliedMatchKey by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            LineNumberedFastEditText(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                gravity = Gravity.TOP or Gravity.START
                setBackgroundColor(bgInt)
                setTextColor(textInt)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
                setLineSpacing(0f, 1.38f * settings.lineSpacingMultiplier)
                typeface = if (settings.fontFamilyKey == "monospace") AndroidTypeface.MONOSPACE else AndroidTypeface.SANS_SERIF
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setHorizontallyScrolling(!settings.softWrapEnabled)
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = !settings.softWrapEnabled
                isFocusable = !session.isPinnedReadOnly
                isFocusableInTouchMode = !session.isPinnedReadOnly
                setTextIsSelectable(true)
                showLineNumbers = settings.showLineNumbers
                gutterBgColorInt = gutterBgInt
                gutterTextColorInt = gutterTextInt
                gutterDividerColorInt = dividerInt
                onScrollDirectionChanged = onSubHeaderVisibilityChange
                suppressWatcher = true
                setText(fullText)
                refreshGutterPadding()
                suppressWatcher = false

                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        if (suppressWatcher || session.isPinnedReadOnly) return
                        val updated = s?.toString() ?: ""
                        if (updated != session.textFieldValue.text) {
                            val selStart = selectionStart.coerceIn(0, updated.length)
                            val selEnd = selectionEnd.coerceIn(0, updated.length)
                            session.updateTextWithUndo(
                                TextFieldValue(
                                    text = updated,
                                    selection = TextRange(selStart, selEnd)
                                )
                            )
                        }
                    }
                })
            }
        },
        update = { editText ->
            editText.setBackgroundColor(bgInt)
            editText.setTextColor(textInt)
            editText.gutterBgColorInt = gutterBgInt
            editText.gutterTextColorInt = gutterTextInt
            editText.gutterDividerColorInt = dividerInt
            editText.showLineNumbers = settings.showLineNumbers
            editText.onScrollDirectionChanged = onSubHeaderVisibilityChange
            editText.setHorizontallyScrolling(!settings.softWrapEnabled)
            editText.isFocusable = !session.isPinnedReadOnly
            editText.isFocusableInTouchMode = !session.isPinnedReadOnly
            editText.setTextIsSelectable(true)
            editText.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            editText.setLineSpacing(0f, 1.38f * settings.lineSpacingMultiplier)
            editText.typeface = if (settings.fontFamilyKey == "monospace") AndroidTypeface.MONOSPACE else AndroidTypeface.SANS_SERIF
            if (editText.text?.toString() != fullText) {
                suppressWatcher = true
                val prevSel = editText.selectionStart.coerceIn(0, fullText.length)
                editText.setText(fullText)
                runCatching { editText.setSelection(prevSel) }
                suppressWatcher = false
            }
            // 搜索关键词高亮（区分普通匹配与当前聚焦匹配）
            val editable = editText.text
            if (editable != null) {
                editable.getSpans(0, editable.length, BackgroundColorSpan::class.java).forEach {
                    editable.removeSpan(it)
                }
                val limit = minOf(searchMatches.size, 500)
                for (i in 0 until limit) {
                    val r = searchMatches[i]
                    val start = r.first.coerceIn(0, editable.length)
                    val end = (r.last + 1).coerceIn(start, editable.length)
                    if (end > start) {
                        val color = if (i == activeMatchIndex) 0xCCF59E0B.toInt() else 0x88FFEB3B.toInt()
                        editable.setSpan(
                            BackgroundColorSpan(color),
                            start,
                            end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
            }
            val matchKey = if (activeMatchIndex in searchMatches.indices) {
                activeMatchIndex to searchMatches.size
            } else null
            if (matchKey != null && matchKey != lastAppliedMatchKey) {
                lastAppliedMatchKey = matchKey
                val targetRange = searchMatches[activeMatchIndex]
                val s = targetRange.first.coerceIn(0, editText.length())
                val e = (targetRange.last + 1).coerceIn(s, editText.length())
                runCatching {
                    editText.setSelection(s, e)
                    editText.bringPointIntoView(s)
                }
            } else if (matchKey == null) {
                lastAppliedMatchKey = null
            }
            editText.refreshGutterPadding()
            editText.invalidate()
        }
    )
}

@Composable
private fun VirtualizedLazyCodeEditorBody(
    session: EditorDocumentSession,
    fullText: String,
    ext: String,
    isDark: Boolean,
    fontSizeSp: Float,
    fontFamily: FontFamily,
    settings: MtEditorSettingsState,
    searchQuery: String,
    searchRegex: Regex?,
    editorBgColor: Color,
    editorTextColor: Color,
    gutterBgColor: Color,
    gutterTextColor: Color,
    onSubHeaderVisibilityChange: (Boolean) -> Unit
) {
    // 异步在后台线程切分行，杜绝主线程同步 split 大字符串造成首帧卡顿
    var lines by remember(session.fileItem.path) {
        val initialFast = if (fullText.length <= 12_000) fullText.split('\n') else fullText.take(6_000).split('\n')
        mutableStateOf(initialFast)
    }
    LaunchedEffect(fullText) {
        val splitLines = withContext(Dispatchers.Default) { fullText.split('\n') }
        if (splitLines.size != lines.size || splitLines != lines) {
            lines = splitLines
        }
    }

    var activeEditLineIdx by remember { mutableIntStateOf(-1) }
    var activeEditLineText by remember { mutableStateOf("") }
    val lazyListState = rememberLazyListState()
    val hScroll = rememberScrollState()

    var prevFirstIdx by remember { mutableIntStateOf(0) }
    var prevScrollOffset by remember { mutableIntStateOf(0) }
    LaunchedEffect(lazyListState) {
        snapshotFlow {
            lazyListState.firstVisibleItemIndex to lazyListState.firstVisibleItemScrollOffset
        }.collect { (idx, offset) ->
            if (idx == 0 && offset <= 12) {
                onSubHeaderVisibilityChange(true)
            } else if (idx > prevFirstIdx || (idx == prevFirstIdx && offset - prevScrollOffset > 18)) {
                onSubHeaderVisibilityChange(false)
            } else if (idx < prevFirstIdx || (idx == prevFirstIdx && prevScrollOffset - offset > 18)) {
                onSubHeaderVisibilityChange(true)
            }
            prevFirstIdx = idx
            prevScrollOffset = offset
        }
    }

    val lineCount = lines.size.coerceAtLeast(1)
    val digits = remember(lineCount) { max(2, lineCount.toString().length) }
    val gutterWidthDp = remember(digits, fontSizeSp) {
        ((digits * (fontSizeSp * 0.50f)) + 8f).dp
    }
    val lineHeightSp = (fontSizeSp * 1.42f * settings.lineSpacingMultiplier).sp

    fun commitEditedLine(lineIdx: Int, updatedLine: String) {
        if (lineIdx !in lines.indices) return
        if (lines[lineIdx] == updatedLine) return
        val mutable = lines.toMutableList()
        mutable[lineIdx] = updatedLine
        lines = mutable
        val joined = mutable.joinToString("\n")
        session.updateTextWithUndo(
            TextFieldValue(
                text = joined,
                selection = TextRange(session.textFieldValue.selection.start.coerceIn(0, joined.length))
            )
        )
    }

    // 核心性能优化：严禁在 LazyColumn 外层包裹全局 SelectionContainer（会导致 Compose 在每一帧测量全部子项选区坐标引起严重卡顿！）
    // 点击任意行即刻原地挂载原生 BasicTextField，既可自由拖动手柄选词复制（不含左侧行号），又可直接打字修改！
    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .background(editorBgColor)
            .padding(bottom = 52.dp)
    ) {
        itemsIndexed(lines, key = { idx, _ -> idx }, contentType = { _, _ -> "code_line" }) { idx, rawLine ->
            val isEditingThisLine = activeEditLineIdx == idx
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isEditingThisLine) {
                            if (isDark) Color(0x2238BDF8) else Color(0x180D9FF6)
                        } else Color.Transparent
                    ),
                verticalAlignment = Alignment.Top
            ) {
                if (settings.showLineNumbers) {
                    Box(
                        modifier = Modifier
                            .width(gutterWidthDp)
                            .background(gutterBgColor)
                            .padding(end = 3.dp, top = 2.dp, bottom = 2.dp),
                        contentAlignment = Alignment.TopEnd
                    ) {
                        Text(
                            text = (idx + 1).toString(),
                            color = if (isEditingThisLine) Color(0xFF0D9FF6) else gutterTextColor,
                            fontSize = (fontSizeSp * 0.80f).sp,
                            lineHeight = lineHeightSp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .let { m -> if (!settings.softWrapEnabled) m.horizontalScroll(hScroll) else m }
                        .clickable {
                            if (activeEditLineIdx >= 0 && activeEditLineIdx != idx && !session.isPinnedReadOnly) {
                                commitEditedLine(activeEditLineIdx, activeEditLineText)
                            }
                            activeEditLineIdx = idx
                            activeEditLineText = rawLine
                        }
                        .padding(start = 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    if (isEditingThisLine) {
                        BasicTextField(
                            value = activeEditLineText,
                            onValueChange = { newLineVal ->
                                if (!session.isPinnedReadOnly) {
                                    activeEditLineText = newLineVal
                                    commitEditedLine(idx, newLineVal)
                                }
                            },
                            readOnly = session.isPinnedReadOnly,
                            textStyle = TextStyle(
                                color = editorTextColor,
                                fontSize = fontSizeSp.sp,
                                lineHeight = lineHeightSp,
                                fontFamily = fontFamily
                            ),
                            cursorBrush = SolidColor(Color(0xFF0D9FF6)),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        val highlightedLine = remember(
                            rawLine,
                            ext,
                            isDark,
                            settings.syntaxHighlightEnabled,
                            searchQuery,
                            searchRegex
                        ) {
                            computeSingleLineFastHighlight(
                                line = rawLine,
                                ext = ext,
                                isDark = isDark,
                                syntaxEnabled = settings.syntaxHighlightEnabled && ext !in settings.disabledSyntaxExts,
                                searchQuery = searchQuery,
                                searchRegex = searchRegex
                            )
                        }
                        Text(
                            text = highlightedLine,
                            color = editorTextColor,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp,
                            fontFamily = fontFamily,
                            softWrap = settings.softWrapEnabled
                        )
                    }
                }
            }
        }
    }
}

private fun computeSingleLineFastHighlight(
    line: String,
    ext: String,
    isDark: Boolean,
    syntaxEnabled: Boolean,
    searchQuery: String,
    searchRegex: Regex? = null
): AnnotatedString {
    if (line.isEmpty()) return AnnotatedString(" ")
    if (!syntaxEnabled && searchQuery.isBlank()) return AnnotatedString(line)
    val mdHeaderColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF8250DF)
    val commentColor = if (isDark) Color(0xFF8B949E) else Color(0xFF6E7781)
    val kwColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)

    return buildAnnotatedString {
        append(line)
        if (syntaxEnabled) {
            val trimmed = line.trimStart()
            if (ext in setOf("md", "markdown")) {
                if (trimmed.startsWith("#")) {
                    addStyle(SpanStyle(color = mdHeaderColor, fontWeight = FontWeight.Bold), 0, line.length)
                } else if (trimmed.startsWith(">")) {
                    addStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic), 0, line.length)
                } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                    addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.Bold), 0, minOf(line.indexOf(trimmed.first()) + 2, line.length))
                }
            } else if (trimmed.startsWith("//") || (trimmed.startsWith("#") && ext in setOf("py", "sh", "yml", "yaml", "conf", "txt"))) {
                addStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic), 0, line.length)
            }
        }
        if (searchRegex != null) {
            for (m in searchRegex.findAll(line)) {
                if (!m.range.isEmpty()) {
                    addStyle(
                        SpanStyle(background = Color(0xFFFFD54F), color = Color.Black, fontWeight = FontWeight.Bold),
                        m.range.first,
                        (m.range.last + 1).coerceAtMost(line.length)
                    )
                }
            }
        } else if (searchQuery.isNotBlank()) {
            val lowerLine = line.lowercase()
            val lowerQ = searchQuery.lowercase()
            var start = 0
            while (start < lowerLine.length) {
                val hit = lowerLine.indexOf(lowerQ, start)
                if (hit < 0) break
                addStyle(
                    SpanStyle(background = Color(0xFFFFD54F), color = Color.Black, fontWeight = FontWeight.Bold),
                    hit,
                    (hit + lowerQ.length).coerceAtMost(line.length)
                )
                start = hit + lowerQ.length
            }
        }
    }
}

@Composable
private fun MarkdownRichPreviewBody(
    markdown: String,
    isDark: Boolean,
    fontSizeSp: Int,
    onCopyCodeBlock: (String) -> Unit,
    onSubHeaderVisibilityChange: (Boolean) -> Unit = {}
) {
    val textColor = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
    val subTextColor = if (isDark) Color(0xFF8B949E) else Color(0xFF57606A)
    val codeBg = if (isDark) Color(0xFF21262D) else Color(0xFFF6F8FA)

    val cacheKey = remember(markdown) { "md_${markdown.hashCode()}_${markdown.length}" }
    @Suppress("UNCHECKED_CAST")
    var blocks by remember(cacheKey) {
        val hit = GmyDocumentFastCache.mdBlocksCache[cacheKey] as? List<MdBlock>
        mutableStateOf(hit ?: emptyList())
    }
    LaunchedEffect(cacheKey) {
        if (blocks.isEmpty() && markdown.isNotEmpty()) {
            val parsed = withContext(Dispatchers.Default) {
                parseMarkdownBlocks(markdown.lines())
            }
            GmyDocumentFastCache.mdBlocksCache[cacheKey] = parsed
            blocks = parsed
        }
    }

    val mdListState = rememberLazyListState()
    var prevMdIdx by remember { mutableIntStateOf(0) }
    var prevMdOffset by remember { mutableIntStateOf(0) }
    LaunchedEffect(mdListState) {
        snapshotFlow {
            mdListState.firstVisibleItemIndex to mdListState.firstVisibleItemScrollOffset
        }.collect { (idx, offset) ->
            if (idx == 0 && offset <= 12) {
                onSubHeaderVisibilityChange(true)
            } else if (idx > prevMdIdx || (idx == prevMdIdx && offset - prevMdOffset > 18)) {
                onSubHeaderVisibilityChange(false)
            } else if (idx < prevMdIdx || (idx == prevMdIdx && prevMdOffset - offset > 18)) {
                onSubHeaderVisibilityChange(true)
            }
            prevMdIdx = idx
            prevMdOffset = offset
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = mdListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(blocks) { _, block ->
                when (block) {
                    is MdBlock.Heading -> {
                        val hSize = when (block.level) {
                            1 -> (fontSizeSp + 9).sp
                            2 -> (fontSizeSp + 6).sp
                            3 -> (fontSizeSp + 3).sp
                            else -> (fontSizeSp + 1).sp
                        }
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text(
                                text = renderInlineMarkdown(block.text, isDark),
                                color = textColor,
                                fontSize = hSize,
                                fontWeight = FontWeight.Bold
                            )
                            if (block.level <= 2) {
                                Spacer(modifier = Modifier.height(6.dp))
                                HorizontalDivider(color = if (isDark) Color(0xFF30363D) else Color(0xFFD8DEE4))
                            }
                        }
                    }

                    is MdBlock.CodeFence -> {
                        Surface(
                            color = codeBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isDark) Color(0xFF30363D) else Color(0xFFD0D7DE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                DisableSelection {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (isDark) Color(0xFF161B22) else Color(0xFFEAEEF2))
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = block.lang.ifBlank { "code" }.uppercase(),
                                            color = subTextColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "复制代码",
                                            color = Color(0xFF0D9FF6),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { onCopyCodeBlock(block.code) }
                                        )
                                    }
                                }
                                Text(
                                    text = block.code,
                                    color = textColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = (fontSizeSp - 1).coerceAtLeast(11).sp,
                                    lineHeight = (fontSizeSp * 1.4f).sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp)
                                )
                            }
                        }
                    }

                    is MdBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isDark) Color(0xFF1C2128) else Color(0xFFF6F8FA),
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .heightIn(min = 22.dp)
                                    .background(Color(0xFF0D9FF6), RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = renderInlineMarkdown(block.text, isDark),
                                color = subTextColor,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.45f).sp
                            )
                        }
                    }

                    is MdBlock.TaskItem -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DisableSelection {
                                Icon(
                                    imageVector = if (block.checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (block.checked) Color(0xFF0D9FF6) else subTextColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = renderInlineMarkdown(block.text, isDark),
                                color = if (block.checked) subTextColor else textColor,
                                textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
                                fontSize = fontSizeSp.sp
                            )
                        }
                    }

                    is MdBlock.BulletItem -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            DisableSelection {
                                Text(
                                    text = "${block.prefix} ",
                                    color = Color(0xFF0D9FF6),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = fontSizeSp.sp
                                )
                            }
                            Text(
                                text = renderInlineMarkdown(block.text, isDark),
                                color = textColor,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.45f).sp
                            )
                        }
                    }

                    is MdBlock.Table -> {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, if (isDark) Color(0xFF30363D) else Color(0xFFD0D7DE)),
                            color = Color.Transparent,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                block.rows.forEachIndexed { rIdx, row ->
                                    Row(
                                        modifier = Modifier
                                            .background(
                                                if (rIdx == 0) codeBg
                                                else if (rIdx % 2 == 1) Color.Transparent
                                                else codeBg.copy(alpha = 0.45f)
                                            )
                                            .padding(vertical = 6.dp, horizontal = 8.dp)
                                    ) {
                                        row.forEach { cell ->
                                            Text(
                                                text = renderInlineMarkdown(cell, isDark),
                                                color = textColor,
                                                fontSize = (fontSizeSp - 1).sp,
                                                fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier
                                                    .widthIn(min = 96.dp, max = 220.dp)
                                                    .padding(horizontal = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is MdBlock.HorizontalRule -> {
                        HorizontalDivider(
                            color = if (isDark) Color(0xFF30363D) else Color(0xFFD0D7DE),
                            thickness = 1.5.dp,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }

                    is MdBlock.Paragraph -> {
                        Text(
                            text = renderInlineMarkdown(block.text, isDark),
                            color = textColor,
                            fontSize = fontSizeSp.sp,
                            lineHeight = (fontSizeSp * 1.5f).sp
                        )
                    }
                }
            }
        }
    }
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class CodeFence(val lang: String, val code: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class TaskItem(val checked: Boolean, val text: String) : MdBlock()
    data class BulletItem(val prefix: String, val text: String) : MdBlock()
    data class Table(val rows: List<List<String>>) : MdBlock()
    data object HorizontalRule : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
}

private fun parseMarkdownBlocks(lines: List<String>): List<MdBlock> {
    val result = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 代码块 ```
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim()
            val codeBuf = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                if (codeBuf.isNotEmpty()) codeBuf.append('\n')
                codeBuf.append(lines[i])
                i++
            }
            result.add(MdBlock.CodeFence(lang, codeBuf.toString()))
            i++
            continue
        }

        // 分割线 --- / ***
        if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
            result.add(MdBlock.HorizontalRule)
            i++
            continue
        }

        // 标题 # ~ ######
        if (trimmed.startsWith("#")) {
            val hashes = trimmed.takeWhile { it == '#' }.length
            if (hashes in 1..6 && (trimmed.length == hashes || trimmed[hashes] == ' ')) {
                result.add(MdBlock.Heading(hashes, trimmed.substring(hashes).trim()))
                i++
                continue
            }
        }

        // 表格 | a | b |
        if (trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 2) {
            val tableRows = mutableListOf<List<String>>()
            while (i < lines.size) {
                val tLine = lines[i].trim()
                if (!tLine.startsWith("|") || !tLine.endsWith("|")) break
                val cells = tLine.trim('|').split('|').map { it.trim() }
                val isSeparator = cells.all { c -> c.all { ch -> ch == '-' || ch == ':' || ch == ' ' } }
                if (!isSeparator) {
                    tableRows.add(cells)
                }
                i++
            }
            if (tableRows.isNotEmpty()) {
                result.add(MdBlock.Table(tableRows))
            }
            continue
        }

        // 引用 >
        if (trimmed.startsWith(">")) {
            result.add(MdBlock.Quote(trimmed.removePrefix(">").trim()))
            i++
            continue
        }

        // 任务列表 - [x] / - [ ]
        if (trimmed.startsWith("- [x] ", ignoreCase = true) || trimmed.startsWith("* [x] ", ignoreCase = true)) {
            result.add(MdBlock.TaskItem(true, trimmed.substring(6).trim()))
            i++
            continue
        }
        if (trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ")) {
            result.add(MdBlock.TaskItem(false, trimmed.substring(6).trim()))
            i++
            continue
        }

        // 无序列表 - / * / +
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
            result.add(MdBlock.BulletItem("•", trimmed.substring(2).trim()))
            i++
            continue
        }

        // 有序列表 1.
        val dotIdx = trimmed.indexOf(". ")
        if (dotIdx in 1..4 && trimmed.substring(0, dotIdx).all { it.isDigit() }) {
            result.add(MdBlock.BulletItem(trimmed.substring(0, dotIdx + 1), trimmed.substring(dotIdx + 2).trim()))
            i++
            continue
        }

        result.add(MdBlock.Paragraph(raw))
        i++
    }
    return result
}

private fun renderInlineMarkdown(text: String, isDark: Boolean): AnnotatedString {
    val inlineCodeBg = if (isDark) Color(0xFF30363D) else Color(0xFFEAEEF2)
    val inlineCodeFg = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)

    return buildAnnotatedString {
        var idx = 0
        while (idx < text.length) {
            when {
                // 行内代码 `code`
                text[idx] == '`' -> {
                    val end = text.indexOf('`', idx + 1)
                    if (end > idx) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = inlineCodeBg,
                                color = inlineCodeFg
                            )
                        ) {
                            append(" " + text.substring(idx + 1, end) + " ")
                        }
                        idx = end + 1
                    } else {
                        append(text[idx])
                        idx++
                    }
                }
                // 粗体 **bold**
                text.startsWith("**", idx) -> {
                    val end = text.indexOf("**", idx + 2)
                    if (end > idx) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(idx + 2, end))
                        }
                        idx = end + 2
                    } else {
                        append(text[idx])
                        idx++
                    }
                }
                // 斜体 *italic*
                text[idx] == '*' -> {
                    val end = text.indexOf('*', idx + 1)
                    if (end > idx) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(idx + 1, end))
                        }
                        idx = end + 1
                    } else {
                        append(text[idx])
                        idx++
                    }
                }
                else -> {
                    append(text[idx])
                    idx++
                }
            }
        }
    }
}

// ============================================================================
// 多语言语法高亮 + 空白符号/控制字符可视化 + 搜索高亮 (100% 1:1 字符长度安全映射)
// ============================================================================
private fun getLanguageKeywordsForExt(ext: String): List<String> {
    return when (ext) {
        "c", "cpp", "cc", "cxx", "h", "hpp" -> listOf(
            "int", "long", "short", "float", "double", "char", "void", "bool", "unsigned", "signed",
            "const", "static", "struct", "class", "enum", "union", "typedef", "typename", "template",
            "namespace", "using", "public", "private", "protected", "virtual", "override", "final",
            "if", "else", "switch", "case", "default", "for", "while", "do", "break", "continue",
            "return", "sizeof", "new", "delete", "nullptr", "true", "false", "include", "define",
            "ifdef", "ifndef", "endif", "pragma", "std", "vector", "string", "printf", "scanf"
        )
        "java", "kt", "kts", "gradle" -> listOf(
            "package", "import", "class", "interface", "object", "enum", "fun", "val", "var",
            "public", "private", "protected", "internal", "open", "abstract", "final", "override",
            "suspend", "inline", "data", "sealed", "companion", "const", "lateinit", "by", "lazy",
            "if", "else", "when", "for", "while", "do", "break", "continue", "return", "try",
            "catch", "finally", "throw", "null", "true", "false", "this", "super", "is", "in",
            "String", "Int", "Long", "Boolean", "Float", "Double", "List", "Map", "Set", "Unit"
        )
        "py", "pyw" -> listOf(
            "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while",
            "break", "continue", "return", "yield", "try", "except", "finally", "raise",
            "with", "pass", "lambda", "None", "True", "False", "and", "or", "not", "in",
            "is", "global", "nonlocal", "async", "await", "self", "print", "len", "range"
        )
        "js", "ts", "jsx", "tsx" -> listOf(
            "function", "const", "let", "var", "class", "extends", "import", "export", "default",
            "from", "return", "if", "else", "switch", "case", "for", "while", "do", "break",
            "continue", "try", "catch", "finally", "throw", "async", "await", "new", "this",
            "true", "false", "null", "undefined", "typeof", "interface", "type", "console"
        )
        "sh", "bash", "zsh" -> listOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case",
            "esac", "function", "return", "exit", "echo", "export", "local", "read", "sudo"
        )
        else -> listOf("true", "false", "null", "TODO", "FIXME", "NOTE")
    }
}

private fun computeHighlightedAnnotatedString(
    raw: String,
    ext: String,
    isDark: Boolean,
    smoothMode: Boolean,
    syntaxEnabled: Boolean,
    showWhitespace: Boolean,
    hideSingleSpaces: Boolean,
    showAsciiControl: Boolean,
    showUnicodeSpecial: Boolean,
    searchQuery: String
): AnnotatedString {
    if (raw.isEmpty() || (smoothMode && !showWhitespace && searchQuery.isBlank())) {
        return AnnotatedString(raw)
    }

    val keywords = getLanguageKeywordsForExt(ext).toSet()
    val kwColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
    val strColor = if (isDark) Color(0xFFA5D6FF) else Color(0xFF0A3069)
    val commentColor = if (isDark) Color(0xFF8B949E) else Color(0xFF6E7781)
    val numColor = if (isDark) Color(0xFF79C0FF) else Color(0xFF0550AE)
    val mdHeaderColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF8250DF)
    val specialBadgeBg = if (isDark) Color(0xFF373E47) else Color(0xFFE5E7EB)

    return run {

        // 严格保持 1:1 字符长度替换，确保 OffsetMapping.Identity 永远不会越界
        val chars = raw.toCharArray()
        if (showWhitespace) {
            for (i in chars.indices) {
                if (chars[i] == ' ') {
                    val prevSpace = i > 0 && (chars[i - 1] == ' ' || chars[i - 1] == '\t')
                    val nextSpace = i + 1 < chars.size && (chars[i + 1] == ' ' || chars[i + 1] == '\t')
                    if (!hideSingleSpaces || prevSpace || nextSpace) {
                        chars[i] = '·'
                    }
                }
            }
        }
        if (showAsciiControl) {
            for (i in chars.indices) {
                val code = chars[i].code
                if (code in 0..31 && chars[i] != '\n' && chars[i] != '\r' && chars[i] != '\t') {
                    chars[i] = '▫'
                }
            }
        }
        if (showUnicodeSpecial) {
            for (i in chars.indices) {
                when (chars[i]) {
                    '\u200B', '\u200C', '\u200D', '\uFEFF' -> chars[i] = '◊'
                    '\u00A0' -> chars[i] = '⍽'
                    '\u200E', '\u200F' -> chars[i] = '⇄'
                }
            }
        }

        val displayStr = String(chars)
        val annotated = buildAnnotatedString {
            append(displayStr)

            // 1. 特殊字符微章着色
            if (showUnicodeSpecial || showAsciiControl) {
                for (i in raw.indices) {
                    val ch = raw[i]
                    if (ch == '\u200B' || ch == '\u00A0' || ch == '\u200E' || ch == '\u200F' ||
                        (ch.code in 0..31 && ch != '\n' && ch != '\r' && ch != '\t')
                    ) {
                        addStyle(
                            SpanStyle(background = specialBadgeBg, color = kwColor, fontWeight = FontWeight.Bold),
                            i,
                            i + 1
                        )
                    }
                }
            }

            // 2. 语法高亮（限制在前 60,000 字符内保障丝滑帧率）
            if (syntaxEnabled && !smoothMode) {
                val limit = min(raw.length, 15_000)

                if (ext in setOf("md", "markdown")) {
                    var lineStart = 0
                    while (lineStart < limit) {
                        var lineEnd = raw.indexOf('\n', lineStart)
                        if (lineEnd < 0 || lineEnd > limit) lineEnd = limit
                        val lineSlice = raw.substring(lineStart, lineEnd).trimStart()
                        if (lineSlice.startsWith("#")) {
                            addStyle(
                                SpanStyle(color = mdHeaderColor, fontWeight = FontWeight.Bold),
                                lineStart,
                                lineEnd
                            )
                        } else if (lineSlice.startsWith(">")) {
                            addStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic), lineStart, lineEnd)
                        }
                        lineStart = lineEnd + 1
                    }
                } else {
                    // 标识符与关键字着色 + 数字着色
                    var i = 0
                    while (i < limit) {
                        val c = raw[i]
                        when {
                            // 行注释 // 或 #
                            (c == '/' && i + 1 < limit && raw[i + 1] == '/') ||
                                (c == '#' && ext in setOf("py", "sh", "bash", "yml", "yaml", "ini", "conf", "properties", "txt")) -> {
                                var end = raw.indexOf('\n', i)
                                if (end < 0 || end > limit) end = limit
                                addStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic), i, end)
                                i = end
                            }
                            // 字符串 "..." 或 '...'
                            c == '"' || c == '\'' -> {
                                val quote = c
                                var end = i + 1
                                while (end < limit && raw[end] != '\n') {
                                    if (raw[end] == '\\') {
                                        end += 2
                                        continue
                                    }
                                    if (raw[end] == quote) {
                                        end++
                                        break
                                    }
                                    end++
                                }
                                addStyle(SpanStyle(color = strColor), i, end.coerceAtMost(limit))
                                i = end
                            }
                            // 关键字或标识符
                            c.isLetter() || c == '_' || c == '@' -> {
                                var end = i + 1
                                while (end < limit && (raw[end].isLetterOrDigit() || raw[end] == '_')) {
                                    end++
                                }
                                val word = raw.substring(i, end)
                                if (word.startsWith("@") || word in keywords) {
                                    addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.SemiBold), i, end)
                                }
                                i = end
                            }
                            // 数字常量
                            c.isDigit() -> {
                                var end = i + 1
                                while (end < limit && (raw[end].isDigit() || raw[end] == '.' || raw[end] == 'x' || raw[end] == 'X')) {
                                    end++
                                }
                                addStyle(SpanStyle(color = numColor), i, end)
                                i = end
                            }
                            else -> i++
                        }
                    }
                }
            }

            // 3. 搜索关键词高亮
            if (searchQuery.isNotBlank()) {
                val lowerRaw = raw.lowercase()
                val lowerQ = searchQuery.lowercase()
                var start = 0
                while (start < lowerRaw.length) {
                    val idx = lowerRaw.indexOf(lowerQ, start)
                    if (idx < 0) break
                    addStyle(
                        SpanStyle(background = Color(0xFFFFD54F), color = Color.Black, fontWeight = FontWeight.Bold),
                        idx,
                        (idx + lowerQ.length).coerceAtMost(raw.length)
                    )
                    start = idx + lowerQ.length
                }
            }
        }

        annotated
    }
}

// ============================================================================
// PDF / Word / Excel / PPT 离线解析辅助函数（保持 100% 兼容）
// ============================================================================
private fun countSubstringOccurrences(text: String, sub: String): Int {
    if (sub.isEmpty() || text.isEmpty()) return 0
    var count = 0
    var idx = 0
    while (true) {
        val found = text.indexOf(sub, idx)
        if (found < 0) break
        count++
        idx = found + sub.length
    }
    return count
}

private fun excelColumnIndexToLetters(colIndex: Int): String {
    var n = colIndex
    val sb = StringBuilder()
    while (n >= 0) {
        sb.insert(0, ('A'.code + (n % 26)).toChar())
        n = (n / 26) - 1
    }
    return sb.toString()
}

private fun parseExcelCellColumnIndex(cellRef: String?): Int {
    if (cellRef.isNullOrBlank()) return -1
    var col = 0
    var hasLetters = false
    for (ch in cellRef) {
        if (ch in 'A'..'Z') {
            col = col * 26 + (ch.code - 'A'.code + 1)
            hasLetters = true
        } else if (ch in 'a'..'z') {
            col = col * 26 + (ch.code - 'a'.code + 1)
            hasLetters = true
        } else {
            break
        }
    }
    return if (hasLetters) col - 1 else -1
}

private fun formatExcelNumericValue(rawVal: String): String {
    val trimmed = rawVal.trim()
    if (trimmed.isEmpty()) return ""
    // 若包含科学计数法 (如 1.1111111E7) 或长浮点尾数 (如 88.50000000001)，通过 BigDecimal 还原为人类可读纯数字
    if (trimmed.contains('E', ignoreCase = true) || trimmed.contains('.')) {
        return runCatching {
            val bd = BigDecimal(trimmed)
            val stripped = bd.stripTrailingZeros()
            if (stripped.scale() <= 0) {
                stripped.toPlainString()
            } else if (stripped.scale() > 6) {
                bd.setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            } else {
                stripped.toPlainString()
            }
        }.getOrDefault(trimmed)
    }
    return trimmed
}

@Composable
private fun HighlightedTextBlock(
    text: String,
    query: String,
    textColor: Color,
    monospace: Boolean = false,
    fontSizeSp: Float = 14f,
    bold: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (query.isBlank() || !text.contains(query, ignoreCase = true)) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            lineHeight = (fontSizeSp * 1.45f).sp,
            modifier = modifier
        )
    } else {
        val annotated = buildAnnotatedString {
            var start = 0
            val lowerText = text.lowercase()
            val lowerQuery = query.lowercase()
            while (start < text.length) {
                val idx = lowerText.indexOf(lowerQuery, start)
                if (idx < 0) {
                    append(text.substring(start))
                    break
                }
                if (idx > start) {
                    append(text.substring(start, idx))
                }
                withStyle(SpanStyle(background = GmyColors.AmberGold, color = Color.Black, fontWeight = FontWeight.Bold)) {
                    append(text.substring(idx, idx + query.length))
                }
                start = idx + query.length
            }
        }
        Text(
            text = annotated,
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            lineHeight = (fontSizeSp * 1.45f).sp,
            modifier = modifier
        )
    }
}

private fun queryPdfPageCountOffline(file: File): Int {
    return runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }
    }.getOrDefault(0)
}

/**
 * 离线提取 PDF 每一页的可搜索文本（解压 FlateDecode 数据流并解析 Tj / TJ / UTF-16BE / UTF-8 文本操作符），
 * 支持在 PDF 内直接全文搜索关键词并精确统计总匹配字数与每页匹配数！
 */
private fun extractPdfPageTextsOffline(file: File, pageCount: Int): List<String> {
    if (pageCount <= 0) return emptyList()
    // Android 15~17 (API 35+) 优先调用原生 C++ PDFium `page.textContents`，100% 精准提取中文与英文全文供站内搜索！
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        val nativePages = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = minOf(pageCount, renderer.pageCount)
                    List(count) { idx ->
                        renderer.openPage(idx).use { page ->
                            page.textContents.joinToString("\n") { it.text }.trim()
                        }
                    }
                }
            }
        }.getOrNull()
        if (nativePages != null && nativePages.any { it.isNotBlank() }) {
            return nativePages
        }
    }
    return runCatching {
        val maxRead = minOf(file.length(), 24L * 1024L * 1024L).toInt()
        val rawBytes = ByteArray(maxRead)
        file.inputStream().use { it.read(rawBytes) }
        val rawLatin = String(rawBytes, Charsets.ISO_8859_1)

        // 第一遍：解压所有 stream 并提取全部 `/ToUnicode` CMap 字形到 Unicode 映射表 (beginbfchar / beginbfrange)
        val decompressedStreams = mutableListOf<ByteArray>()
        val cmapTable = HashMap<Int, String>(4096)
        var searchPos = 0
        while (searchPos < rawLatin.length) {
            val sIdx = rawLatin.indexOf("stream", searchPos)
            if (sIdx < 0) break
            // 排除 "endstream" 中的 "stream"
            if (sIdx >= 3 && rawLatin.startsWith("end", sIdx - 3)) {
                searchPos = sIdx + 6
                continue
            }
            var dataStart = sIdx + 6
            if (dataStart < rawLatin.length && rawLatin[dataStart] == '\r') dataStart++
            if (dataStart < rawLatin.length && rawLatin[dataStart] == '\n') dataStart++
            val eIdx = rawLatin.indexOf("endstream", dataStart)
            if (eIdx < 0) break
            val len = eIdx - dataStart
            if (len in 6..4_194_304) {
                val slice = rawBytes.copyOfRange(dataStart, eIdx)
                // 若是 JPEG 图像流 (0xFF 0xD8 0xFF) 则跳过文本解压
                val isJpeg = slice.size > 3 && slice[0] == 0xFF.toByte() && slice[1] == 0xD8.toByte()
                if (!isJpeg) {
                    val decompressed = tryInflatePdfStream(slice) ?: slice
                    val latinStr = String(decompressed, Charsets.ISO_8859_1)
                    if (latinStr.contains("beginbfchar") || latinStr.contains("beginbfrange")) {
                        parsePdfToUnicodeCMap(latinStr, cmapTable)
                    } else {
                        decompressedStreams.add(decompressed)
                    }
                }
            }
            searchPos = eIdx + 9
        }

        // 第二遍：结合 CMap 映射表解析每个内容流中的文字段落
        val pageParagraphs = mutableListOf<String>()
        for (streamBytes in decompressedStreams) {
            val extracted = extractReadableTextFromPdfStreamBytes(streamBytes, cmapTable).trim()
            if (extracted.length >= 2) {
                pageParagraphs.add(extracted)
            }
        }

        if (pageParagraphs.isEmpty()) {
            val fallback = extractReadableTextFromPdfStreamBytes(rawBytes, cmapTable).trim()
            List(pageCount) { idx ->
                if (fallback.isNotEmpty() && idx == 0) fallback
                else "【第 ${idx + 1} 页】本页主要为矢量图形或内嵌图像版式，请查看下方配图。"
            }
        } else if (pageParagraphs.size == pageCount) {
            pageParagraphs
        } else if (pageParagraphs.size < pageCount) {
            val combined = pageParagraphs.joinToString("\n\n")
            val chunkLen = (combined.length / pageCount).coerceAtLeast(1)
            List(pageCount) { idx ->
                pageParagraphs.getOrNull(idx) ?: run {
                    val s = (idx * chunkLen).coerceIn(0, combined.length)
                    val e = if (idx == pageCount - 1) combined.length else ((idx + 1) * chunkLen).coerceIn(s, combined.length)
                    combined.substring(s, e).trim().ifEmpty { "【第 ${idx + 1} 页】参见下方本页配图与插图。" }
                }
            }
        } else {
            val perPage = (pageParagraphs.size.toFloat() / pageCount.toFloat()).coerceAtLeast(1f)
            List(pageCount) { pageIdx ->
                val start = (pageIdx * perPage).toInt().coerceIn(0, pageParagraphs.lastIndex)
                val end = (((pageIdx + 1) * perPage).toInt()).coerceIn(start + 1, pageParagraphs.size)
                pageParagraphs.subList(start, end).joinToString("\n\n")
            }
        }
    }.getOrDefault(List(pageCount) { "【第 ${it + 1} 页】图文内容已加载。" })
}

private fun parsePdfToUnicodeCMap(cmapText: String, outMap: HashMap<Int, String>) {
    // 1. 解析 beginbfchar ... endbfchar: <0001> <4E2D>
    val pairRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
    var pos = 0
    while (true) {
        val s = cmapText.indexOf("beginbfchar", pos)
        if (s < 0) break
        val e = cmapText.indexOf("endbfchar", s)
        if (e < 0) break
        val block = cmapText.substring(s + 11, e)
        for (m in pairRegex.findAll(block)) {
            val srcCode = m.groupValues[1].toIntOrNull(16) ?: continue
            val unicodeStr = decodeHexToUtf16String(m.groupValues[2])
            if (unicodeStr.isNotEmpty()) {
                outMap[srcCode] = unicodeStr
            }
        }
        pos = e + 9
    }
    // 2. 解析 beginbfrange ... endbfrange（同时支持区间递增 `<s1> <s2> <dst>` 与 Chrome/WeasyPrint/ReportLab 中文 PDF 常用的数组形式 `<s1> <s2> [<u1> <u2> ...]`）
    val arrayRangeRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*\\[([^\\]]+)\\]")
    val scalarRangeRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
    val hexTokenRegex = Regex("<([0-9A-Fa-f]+)>")
    pos = 0
    while (true) {
        val s = cmapText.indexOf("beginbfrange", pos)
        if (s < 0) break
        val e = cmapText.indexOf("endbfrange", s)
        if (e < 0) break
        val block = cmapText.substring(s + 12, e)
        for (m in arrayRangeRegex.findAll(block)) {
            val startCode = m.groupValues[1].toIntOrNull(16) ?: continue
            val endCode = m.groupValues[2].toIntOrNull(16) ?: continue
            val arrBody = m.groupValues[3]
            var code = startCode
            for (tok in hexTokenRegex.findAll(arrBody)) {
                if (code > endCode) break
                val unicodeStr = decodeHexToUtf16String(tok.groupValues[1])
                if (unicodeStr.isNotEmpty()) {
                    outMap[code] = unicodeStr
                }
                code++
            }
        }
        for (m in scalarRangeRegex.findAll(block)) {
            val startCode = m.groupValues[1].toIntOrNull(16) ?: continue
            val endCode = m.groupValues[2].toIntOrNull(16) ?: continue
            val dstStart = m.groupValues[3].toIntOrNull(16) ?: continue
            if (endCode >= startCode && (endCode - startCode) <= 4096) {
                for (code in startCode..endCode) {
                    val mappedCp = dstStart + (code - startCode)
                    if (mappedCp in 0x20..0xFFFF) {
                        outMap[code] = mappedCp.toChar().toString()
                    }
                }
            }
        }
        pos = e + 10
    }
}

private fun decodeHexToUtf16String(hex: String): String {
    val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
    if (clean.isEmpty()) return ""
    if (clean.length == 2) {
        val b = clean.toInt(16)
        return if (b >= 0x20) b.toChar().toString() else ""
    }
    val padded = if (clean.length % 4 != 0) clean.padStart((clean.length + 3) / 4 * 4, '0') else clean
    val bytes = ByteArray(padded.length / 2)
    for (i in bytes.indices) {
        bytes[i] = padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
    return String(bytes, Charsets.UTF_16BE)
}

private fun tryInflatePdfStream(compressed: ByteArray): ByteArray? {
    for (nowrap in booleanArrayOf(false, true)) {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(compressed.size * 2)
            val buf = ByteArray(4096)
            var loops = 0
            while (!inflater.finished() && loops < 1200) {
                val count = inflater.inflate(buf)
                if (count > 0) {
                    out.write(buf, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
                loops++
            }
            if (out.size() > 0) return out.toByteArray()
        } catch (_: Throwable) {
        } finally {
            inflater.end()
        }
    }
    return null
}

private fun extractReadableTextFromPdfStreamBytes(
    bytes: ByteArray,
    cmapTable: Map<Int, String>
): String {
    val sb = StringBuilder()
    val latin = String(bytes, Charsets.ISO_8859_1)
    if (!latin.contains("BT") && !latin.contains("Tj") && !latin.contains("TJ")) {
        return ""
    }
    var i = 0
    while (i < latin.length) {
        val ch = latin[i]
        if (ch == '(') {
            i++
            val lit = ByteArrayOutputStream()
            var depth = 1
            while (i < latin.length && depth > 0) {
                val c = latin[i]
                if (c == '\\' && i + 1 < latin.length) {
                    val next = latin[i + 1]
                    if (next in '0'..'7') {
                        var oct = next.toString()
                        var step = 2
                        if (i + 2 < latin.length && latin[i + 2] in '0'..'7') {
                            oct += latin[i + 2]
                            step++
                            if (i + 3 < latin.length && latin[i + 3] in '0'..'7') {
                                oct += latin[i + 3]
                                step++
                            }
                        }
                        lit.write(oct.toInt(8) and 0xFF)
                        i += step
                        continue
                    }
                    when (next) {
                        'n' -> lit.write('\n'.code)
                        'r' -> lit.write('\r'.code)
                        't' -> lit.write('\t'.code)
                        '(', ')', '\\' -> lit.write(next.code)
                        else -> lit.write(next.code)
                    }
                    i += 2
                    continue
                } else if (c == '(') {
                    depth++
                } else if (c == ')') {
                    depth--
                    if (depth == 0) {
                        i++
                        break
                    }
                }
                lit.write(c.code and 0xFF)
                i++
            }
            val arr = lit.toByteArray()
            if (arr.isNotEmpty()) {
                if (arr.size >= 2 && ((arr[0] == 0xFE.toByte() && arr[1] == 0xFF.toByte()) || arr.count { it == 0.toByte() } > arr.size / 3)) {
                    sb.append(String(arr, Charsets.UTF_16BE))
                } else if (cmapTable.isNotEmpty() && arr.size % 2 == 0 && arr.any { it.toInt() in 0..31 }) {
                    for (k in 0 until arr.size step 2) {
                        val code = ((arr[k].toInt() and 0xFF) shl 8) or (arr[k + 1].toInt() and 0xFF)
                        val mapped = cmapTable[code]
                        if (mapped != null) sb.append(mapped)
                    }
                } else {
                    sb.append(String(arr, Charsets.UTF_8))
                }
            }
        } else if (ch == '<' && i + 1 < latin.length && latin[i + 1] != '<') {
            val end = latin.indexOf('>', i + 1)
            if (end > i + 1 && end - i <= 2048) {
                val hex = latin.substring(i + 1, end).filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                if (hex.length >= 4 && hex.length % 4 == 0) {
                    if (hex.startsWith("FEFF", ignoreCase = true)) {
                        sb.append(decodeHexToUtf16String(hex.substring(4)))
                    } else if (cmapTable.isNotEmpty()) {
                        var hitCount = 0
                        val temp = StringBuilder()
                        for (k in 0 until hex.length step 4) {
                            val code = hex.substring(k, k + 4).toInt(16)
                            val mapped = cmapTable[code]
                            if (mapped != null) {
                                temp.append(mapped)
                                hitCount++
                            } else if (code in 0x20..0x9FA5) {
                                temp.append(code.toChar())
                            }
                        }
                        if (hitCount > 0 || temp.isNotEmpty()) {
                            sb.append(temp)
                        }
                    } else {
                        sb.append(decodeHexToUtf16String(hex))
                    }
                } else if (hex.length >= 2 && hex.length % 2 == 0 && cmapTable.isNotEmpty()) {
                    for (k in 0 until hex.length step 2) {
                        val code = hex.substring(k, k + 2).toInt(16)
                        val mapped = cmapTable[code]
                        if (mapped != null) sb.append(mapped)
                        else if (code in 0x20..0x7E) sb.append(code.toChar())
                    }
                }
                i = end + 1
                continue
            }
            i++
        } else if (ch == 'T' && i + 1 < latin.length) {
            val next = latin[i + 1]
            if ((next == 'd' || next == 'D' || next == '*') && (i == 0 || latin[i - 1].isWhitespace())) {
                if (sb.isNotEmpty() && sb.last() != '\n') {
                    sb.append('\n')
                }
            }
            i++
        } else if (ch == 'E' && i + 1 < latin.length && latin[i + 1] == 'T' && (i == 0 || latin[i - 1].isWhitespace())) {
            if (sb.isNotEmpty() && sb.last() != '\n') {
                sb.append('\n')
            }
            i += 2
        } else {
            i++
        }
    }
    return sb.toString()
        .lines()
        .map { it.trim() }
        .filter { line -> line.any { c -> c in '\u4e00'..'\u9fa5' || c.isLetterOrDigit() } }
        .joinToString("\n")
}


data class PdfNativeSelectionState(
    val pageIndex: Int,
    val selectedText: String,
    val bounds: List<RectF>,
    val startPt: Point,
    val stopPt: Point
)

/**
 * 调用 Android 15/16/17 (API 35+) 原生 C++ PDFium `PdfRenderer.Page.selectContent` 接口，
 * 在原版高清矢量 PDF 页面上实现与 WPS 完全一致的精确选词与坐标矩形获取（零乱码、支持中英文混合）。
 */
private fun selectPdfContentNative(
    file: File,
    pageIndex: Int,
    startPt: Point,
    stopPt: Point
): PdfNativeSelectionState? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    return runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    val safeStart = Point(startPt.x.coerceIn(0, page.width), startPt.y.coerceIn(0, page.height))
                    val safeStop = Point(stopPt.x.coerceIn(0, page.width), stopPt.y.coerceIn(0, page.height))
                    val selection = page.selectContent(SelectionBoundary(safeStart), SelectionBoundary(safeStop))
                        ?: return null
                    val contents = selection.selectedTextContents
                    val text = contents.joinToString("\n") { it.text }.trim()
                    val rects = contents.flatMap { it.bounds }
                    if (text.isEmpty() || rects.isEmpty()) return null
                    val resolvedStart = selection.start.point ?: Point(rects.first().left.toInt(), rects.first().centerY().toInt())
                    val resolvedStop = selection.stop.point ?: Point(rects.last().right.toInt(), rects.last().centerY().toInt())
                    PdfNativeSelectionState(
                        pageIndex = pageIndex,
                        selectedText = text,
                        bounds = rects,
                        startPt = resolvedStart,
                        stopPt = resolvedStop
                    )
                }
            }
        }
    }.getOrNull()
}

private fun extractSinglePdfPageTextNative(file: File, pageIndex: Int): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        val nativeText = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) return@use ""
                    renderer.openPage(pageIndex).use { page ->
                        page.textContents.joinToString("\n") { it.text }.trim()
                    }
                }
            }
        }.getOrDefault("")
        if (nativeText.isNotBlank()) return nativeText
    }
    return extractPdfPageTextsOffline(file, pageIndex + 1).getOrNull(pageIndex).orEmpty()
}

private fun renderSinglePdfPageWithSizeOffline(
    file: File,
    pageIndex: Int,
    scaleFactor: Float,
    smartDarkMode: Boolean = false
): Pair<Bitmap, Pair<Int, Int>>? {
    return runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    val ptW = page.width
                    val ptH = page.height
                    val safeScale = scaleFactor.coerceIn(0.6f, 5.5f)
                    val rawW = (ptW * safeScale).toInt()
                    val rawH = (ptH * safeScale).toInt()
                    val maxDim = 3200
                    val clampRatio = if (maxOf(rawW, rawH) > maxDim) {
                        maxDim.toFloat() / maxOf(rawW, rawH).toFloat()
                    } else 1f
                    val w = (rawW * clampRatio).toInt().coerceIn(240, maxDim)
                    val h = (rawH * clampRatio).toInt().coerceIn(320, 4400)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val finalBmp = if (smartDarkMode) applySmartDocumentDarkMode(bmp) else bmp
                    finalBmp to (ptW to ptH)
                }
            }
        }
    }.getOrNull()
}

private fun renderSinglePdfPageOffline(
    file: File,
    pageIndex: Int,
    scaleFactor: Float,
    smartDarkMode: Boolean = false
): Bitmap? {
    return runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    // 动态矢量高清渲染：直接由 Android 原生 PDFium 引擎按缩放倍率重新光栅化矢量字形，
                    // 上限提升至 3200x4500，确保 1x~5.5x 任意放大后文字边缘如印刷品般锐利清晰（彻底消除放大发糊）！
                    val safeScale = scaleFactor.coerceIn(0.6f, 5.5f)
                    val rawW = (page.width * safeScale).toInt()
                    val rawH = (page.height * safeScale).toInt()
                    val maxDim = 3200
                    val clampRatio = if (maxOf(rawW, rawH) > maxDim) {
                        maxDim.toFloat() / maxOf(rawW, rawH).toFloat()
                    } else 1f
                    val w = (rawW * clampRatio).toInt().coerceIn(240, maxDim)
                    val h = (rawH * clampRatio).toInt().coerceIn(320, 4400)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    if (smartDarkMode) {
                        applySmartDocumentDarkMode(bmp)
                    } else {
                        bmp
                    }
                }
            }
        }
    }.getOrNull()
}

/**
 * 智能文档深色模式 (applySmartDocumentDarkMode)：
 * 1. 自动分块检测「人物照片 / 彩色图片 / 多彩插图」区域（高饱和度 + 多色彩方差块，并做 1 格邻域膨胀完整覆盖人物衣服/高光/肤色）：
 *    -> 这些照片与多彩图片区域【绝不反色】，完整保留真实肤色与自然色彩（仅做 0.93x 柔和降亮避免刺眼）！
 * 2. 对普通文档区域（大片白底空白、黑字、浅灰/浅蓝背景卡片、深色标题文字）：
 *    -> 采用【保色相亮度翻转 (HSL Luminance Inversion)】：
 *       白底变深炭黑 (#121418)、黑字变柔和暖白 (#EAECEF)、浅灰卡片变深灰卡片 (#1E222B)、深蓝标题变亮天蓝（保持蓝色色相不发橘）。
 */
private fun applySmartDocumentDarkMode(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w <= 0 || h <= 0) return src
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)

    // 第一步：20x20 网格分块检测多彩照片/人物区域
    val blockSize = 20
    val cols = (w + blockSize - 1) / blockSize
    val rows = (h + blockSize - 1) / blockSize
    val rawPhotoGrid = BooleanArray(cols * rows)

    for (by in 0 until rows) {
        val y0 = by * blockSize
        val y1 = minOf(y0 + blockSize, h)
        for (bx in 0 until cols) {
            val x0 = bx * blockSize
            val x1 = minOf(x0 + blockSize, w)
            var total = 0
            var colorful = 0
            var warmSkinOrRich = 0
            var minR = 255; var maxR = 0
            var minG = 255; var maxG = 0
            var minB = 255; var maxB = 0
            var y = y0
            while (y < y1) {
                val rowOff = y * w
                var x = x0
                while (x < x1) {
                    val p = pixels[rowOff + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    total++
                    val mx = maxOf(r, maxOf(g, b))
                    val mn = minOf(r, minOf(g, b))
                    val diff = mx - mn
                    if (diff > 28 && mx > 35 && mn < 235) {
                        colorful++
                        if (r > g && g > b && (r - b) > 20) {
                            warmSkinOrRich++
                        }
                    }
                    if (r < minR) minR = r; if (r > maxR) maxR = r
                    if (g < minG) minG = g; if (g > maxG) maxG = g
                    if (b < minB) minB = b; if (b > maxB) maxB = b
                    x += 2
                }
                y += 2
            }
            if (total > 0) {
                val colorRatio = colorful.toFloat() / total.toFloat()
                val skinRatio = warmSkinOrRich.toFloat() / total.toFloat()
                val spread = (maxR - minR) + (maxG - minG) + (maxB - minB)
                // 判定为照片/人物/多彩图块：具有较高彩色像素占比且存在丰富明暗层次，或高比例暖色肤色像素
                if ((colorRatio > 0.28f && spread > 95) || (skinRatio > 0.18f && colorRatio > 0.22f) || colorRatio > 0.58f) {
                    rawPhotoGrid[by * cols + bx] = true
                }
            }
        }
    }

    // 第二步：仅保留成片相连 (>=2 块) 的真实图片区域并做 1 格膨胀保护（避免误把孤立的彩色小字当成照片）
    val photoMask = BooleanArray(cols * rows)
    for (by in 0 until rows) {
        for (bx in 0 until cols) {
            if (!rawPhotoGrid[by * cols + bx]) continue
            var neighbors = 0
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val ny = by + dy
                    val nx = bx + dx
                    if (ny in 0 until rows && nx in 0 until cols && rawPhotoGrid[ny * cols + nx]) {
                        neighbors++
                    }
                }
            }
            if (neighbors >= 2) {
                // 膨胀 1 格以完整包裹照片内部的高光/白衬衫/人眼区域
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val ny = by + dy
                        val nx = bx + dx
                        if (ny in 0 until rows && nx in 0 until cols) {
                            photoMask[ny * cols + nx] = true
                        }
                    }
                }
            }
        }
    }

    // 第三步：逐像素执行智能暗黑变换
    for (y in 0 until h) {
        val rowOff = y * w
        val gridRowOff = (y / blockSize) * cols
        for (x in 0 until w) {
            val idx = rowOff + x
            val p = pixels[idx]
            val a = p and 0xFF000000.toInt()
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF

            if (photoMask[gridRowOff + (x / blockSize)]) {
                // 人物照片 / 多彩图片区域：100% 保留原色不反色，仅柔和降亮 7% 护眼
                val nr = (r * 93) / 100
                val ng = (g * 93) / 100
                val nb = (b * 93) / 100
                pixels[idx] = a or (nr shl 16) or (ng shl 8) or nb
            } else {
                // 普通纸张/文字/框线区域：保色相亮度翻转（白底->深炭黑 #121418，黑字->暖白 #EAECEF，彩字保持原色相提亮）
                val mx = maxOf(r, maxOf(g, b))
                val mn = minOf(r, minOf(g, b))
                val diff = mx - mn
                if (diff <= 14) {
                    // 纯白、浅灰、纯黑文字：线性映射到 [18..236] 护眼暗色区间
                    val luma = (r * 299 + g * 587 + b * 114) / 1000
                    val inv = (255 - luma)
                    val mapped = (18 + (inv * 218) / 255).coerceIn(18, 236)
                    pixels[idx] = a or (mapped shl 16) or (mapped shl 8) or (mapped + 4).coerceAtMost(240)
                } else {
                    // 彩色标题/蓝色卡片/红绿标注：保持原始色相 H 不变，只翻转亮度 L (L' = 1 - L)
                    val luma = (mx + mn) / 2f
                    val targetLuma = (255f - luma).coerceIn(24f, 228f)
                    val delta = targetLuma - luma
                    val nr = (r + delta).toInt().coerceIn(20, 240)
                    val ng = (g + delta).toInt().coerceIn(20, 240)
                    val nb = (b + delta).toInt().coerceIn(20, 244)
                    pixels[idx] = a or (nr shl 16) or (ng shl 8) or nb
                }
            }
        }
    }
    src.setPixels(pixels, 0, w, 0, 0, w, h)
    return src
}

private fun parseWordPagesOffline(file: File): List<String> {
    return runCatching {
        val pages = mutableListOf<String>()
        val currentBuilder = StringBuilder()

        val xmlContent = if (file.extension.equals("docx", ignoreCase = true)) {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("word/document.xml") ?: return@use ""
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            }
        } else {
            TextEncodingDetector.readTextAutoCharset(file).content
        }

        if (xmlContent.isBlank()) return listOf("文档内容为空")
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xmlContent))

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name.endsWith("br")) {
                        val brType = parser.getAttributeValue(null, "w:type") ?: parser.getAttributeValue(null, "type")
                        if (brType == "page" && currentBuilder.isNotEmpty()) {
                            pages.add(currentBuilder.toString().trim())
                            currentBuilder.clear()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    currentBuilder.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.endsWith("p") || parser.name.endsWith("tr")) {
                        currentBuilder.append("\n")
                        if (currentBuilder.length > 2200) {
                            pages.add(currentBuilder.toString().trim())
                            currentBuilder.clear()
                        }
                    }
                }
            }
            event = parser.next()
        }
        if (currentBuilder.isNotBlank()) {
            pages.add(currentBuilder.toString().trim())
        }
        pages.ifEmpty { listOf(xmlContent.take(4000)) }
    }.getOrElse {
        listOf(TextEncodingDetector.readTextAutoCharset(file).content)
    }
}

private fun parseRfc4180CsvLine(line: String, delimiter: Char): List<String> {
    val result = mutableListOf<String>()
    val sb = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        when {
            ch == '"' -> {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    sb.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            }
            ch == delimiter && !inQuotes -> {
                result.add(sb.toString().trim())
                sb.clear()
            }
            else -> sb.append(ch)
        }
        i++
    }
    result.add(sb.toString().trim())
    return result
}

private fun parseExcelOrCsvOffline(file: File): List<ParsedExcelSheet> {
    if (file.extension.equals("csv", ignoreCase = true) || file.extension.equals("tsv", ignoreCase = true)) {
        val decoded = TextEncodingDetector.readTextAutoCharset(file)
        val nonBlankLines = decoded.content.lines().filter { it.isNotBlank() }.take(2000)
        val firstLine = nonBlankLines.firstOrNull().orEmpty()
        val delimiter = when {
            file.extension.equals("tsv", ignoreCase = true) || firstLine.count { it == '	' } > firstLine.count { it == ',' } -> '	'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }
        val rows = nonBlankLines.map { line -> parseRfc4180CsvLine(line, delimiter) }
        return listOf(ParsedExcelSheet(file.nameWithoutExtension, rows))
    }

    return runCatching {
        ZipFile(file).use { zip ->
            // 1. 读取 xl/workbook.xml 中的真实工作表名称（如“成绩单”、“Sheet1”）
            val workbookSheetNames = mutableListOf<String>()
            zip.getEntry("xl/workbook.xml")?.let { wbEntry ->
                val wbParser = XmlPullParserFactory.newInstance().newPullParser()
                wbParser.setInput(zip.getInputStream(wbEntry), "UTF-8")
                var ev = wbParser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && (wbParser.name == "sheet" || wbParser.name.endsWith(":sheet"))) {
                        val sName = wbParser.getAttributeValue(null, "name")
                        if (!sName.isNullOrBlank()) workbookSheetNames.add(sName)
                    }
                    ev = wbParser.next()
                }
            }

            // 2. 读取 xl/sharedStrings.xml，严格忽略 <rPh> 拼音注音节点，只提取真实 <t> 文本
            val sharedStrings = mutableListOf<String>()
            zip.getEntry("xl/sharedStrings.xml")?.let { sstEntry ->
                val parser = XmlPullParserFactory.newInstance().newPullParser()
                parser.setInput(zip.getInputStream(sstEntry), "UTF-8")
                var ev = parser.eventType
                val sb = StringBuilder()
                var inRPh = false
                var inT = false
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            val tag = parser.name.substringAfterLast(':')
                            if (tag == "rPh") inRPh = true
                            else if (tag == "t" && !inRPh) inT = true
                        }
                        XmlPullParser.TEXT -> {
                            if (inT && !inRPh) sb.append(parser.text)
                        }
                        XmlPullParser.END_TAG -> {
                            val tag = parser.name.substringAfterLast(':')
                            if (tag == "t") inT = false
                            else if (tag == "rPh") inRPh = false
                            else if (tag == "si") {
                                sharedStrings.add(sb.toString())
                                sb.clear()
                                inRPh = false
                                inT = false
                            }
                        }
                    }
                    ev = parser.next()
                }
            }

            // 3. 按 sheet 编号自然顺序排列并解析每个工作表
            val sheets = mutableListOf<ParsedExcelSheet>()
            val entries = zip.entries.toList()
                .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                .sortedBy { entry ->
                    entry.name.substringAfterLast("sheet").substringBefore(".xml").toIntOrNull() ?: 999
                }

            entries.forEachIndexed { idx, sheetEntry ->
                val parser = XmlPullParserFactory.newInstance().newPullParser()
                parser.setInput(zip.getInputStream(sheetEntry), "UTF-8")
                val rows = mutableListOf<List<String>>()
                var currentRow = mutableListOf<String>()
                var cellType: String? = null
                var cellColIndex: Int = -1
                var cellVal = ""
                var inFormula = false
                var inRPh = false
                var inValOrText = false
                var ev = parser.eventType

                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            val tag = parser.name.substringAfterLast(':')
                            when (tag) {
                                "row" -> {
                                    currentRow = mutableListOf()
                                }
                                "c" -> {
                                    cellType = parser.getAttributeValue(null, "t")
                                    cellColIndex = parseExcelCellColumnIndex(parser.getAttributeValue(null, "r"))
                                    cellVal = ""
                                    inFormula = false
                                    inRPh = false
                                    inValOrText = false
                                }
                                "f" -> {
                                    // 核心修复 (1000001558.jpg)：彻底忽略 <f> 公式标签，绝不把 IF(AND(...)) 公式拼接到结果里！
                                    inFormula = true
                                }
                                "rPh" -> {
                                    inRPh = true
                                }
                                "v", "t" -> {
                                    if (!inFormula && !inRPh) {
                                        inValOrText = true
                                    }
                                }
                            }
                        }
                        XmlPullParser.TEXT -> {
                            if (inValOrText && !inFormula && !inRPh) {
                                cellVal += parser.text
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            val tag = parser.name.substringAfterLast(':')
                            when (tag) {
                                "f" -> inFormula = false
                                "rPh" -> inRPh = false
                                "v", "t" -> inValOrText = false
                                "c" -> {
                                    val resolved = when (cellType) {
                                        "s" -> {
                                            val sIdx = cellVal.trim().toIntOrNull() ?: -1
                                            sharedStrings.getOrElse(sIdx) { cellVal }
                                        }
                                        "b" -> if (cellVal.trim() == "1") "TRUE" else "FALSE"
                                        "str", "inlineStr", "e" -> cellVal.trim()
                                        else -> formatExcelNumericValue(cellVal)
                                    }
                                    // 核心修复 (1000001557.jpg)：根据单元格坐标 r="C5" 自动补齐前置空列，杜绝跳列错位！
                                    if (cellColIndex >= 0) {
                                        while (currentRow.size < cellColIndex) {
                                            currentRow.add("")
                                        }
                                    }
                                    currentRow.add(resolved)
                                }
                                "row" -> {
                                    if (currentRow.any { it.isNotBlank() }) {
                                        rows.add(currentRow)
                                    }
                                }
                            }
                        }
                    }
                    ev = parser.next()
                }
                if (rows.isNotEmpty() || idx == 0) {
                    val sTitle = workbookSheetNames.getOrNull(idx) ?: "Sheet${idx + 1}"
                    sheets.add(ParsedExcelSheet(sTitle, rows))
                }
            }
            sheets
        }
    }.getOrDefault(emptyList())
}

private fun parsePptxSlidesOffline(file: File): List<ParsedPptSlide> {
    return runCatching {
        ZipFile(file).use { zip ->
            val slideEntries = zip.entries.toList()
                .filter { it.name.startsWith("ppt/slides/slide") && it.name.endsWith(".xml") }
                .sortedBy { it.name.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }

            slideEntries.mapIndexed { idx, entry ->
                val parser = XmlPullParserFactory.newInstance().newPullParser()
                parser.setInput(zip.getInputStream(entry), "UTF-8")
                val texts = mutableListOf<String>()
                val para = StringBuilder()
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.TEXT) {
                        para.append(parser.text)
                    } else if (ev == XmlPullParser.END_TAG && parser.name.endsWith("p")) {
                        val line = para.toString().trim()
                        if (line.isNotEmpty()) texts.add(line)
                        para.clear()
                    }
                    ev = parser.next()
                }
                ParsedPptSlide(
                    slideNumber = idx + 1,
                    title = texts.firstOrNull() ?: "Slide ${idx + 1}",
                    bullets = texts.drop(1)
                )
            }
        }
    }.getOrDefault(emptyList())
}

@Composable
private fun WordBottomToolBtn(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    highlight: Boolean = false,
    normalTint: Color = GmyColors.TextPrimary,
    activeTint: Color = GmyColors.AmberGold,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            icon,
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
private fun WordSheetMenuRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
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

data class DocumentContentHit(
    val file: FileItem,
    val locationLabel: String,
    val snippet: String
)

private fun buildSearchHitSnippet(text: String, query: String): String? {
    val idx = text.indexOf(query, ignoreCase = true)
    if (idx < 0) return null
    val start = (idx - 22).coerceAtLeast(0)
    val end = (idx + query.length + 46).coerceAtMost(text.length)
    val raw = text.substring(start, end)
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < text.length) "…" else ""
    return "$prefix$raw$suffix"
}

/**
 * 轻量级离线文档内容检索函数（仅在用户主动开启「搜文档内文字」时按需调用，带大小与页数上限保护，优先命中内存缓存）。
 */
fun searchDocumentFileContent(item: FileItem, query: String): DocumentContentHit? {
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty() || item.isDirectory) return null
    val file = File(item.path)
    if (!file.exists() || !file.isFile || file.length() <= 0L) return null
    val ext = item.extension.lowercase()
    val mod = file.lastModified()

    when (ext) {
        "txt", "md", "log", "json", "xml", "html", "htm" -> {
            if (file.length() > 6L * 1024L * 1024L) return null
            val content = runCatching { TextEncodingDetector.readTextAutoCharset(file).content }.getOrNull().orEmpty()
            val snippet = buildSearchHitSnippet(content, cleanQuery) ?: return null
            return DocumentContentHit(file = item, locationLabel = "正文内容", snippet = snippet)
        }
        "docx", "doc" -> {
            if (file.length() > 20L * 1024L * 1024L) return null
            val cached = GmyDocumentFastCache.wordPagesCache[item.path]?.takeIf { it.first == mod }?.second
            val pages = cached ?: parseWordPagesOffline(file).also {
                GmyDocumentFastCache.wordPagesCache[item.path] = mod to it
            }
            pages.forEachIndexed { pageIdx, pageText ->
                val snippet = buildSearchHitSnippet(pageText, cleanQuery)
                if (snippet != null) {
                    return DocumentContentHit(file = item, locationLabel = "第 ${pageIdx + 1} 页", snippet = snippet)
                }
            }
            return null
        }
        "xlsx", "xls", "csv" -> {
            if (file.length() > 16L * 1024L * 1024L) return null
            val cached = GmyDocumentFastCache.excelSheetsCache[item.path]?.takeIf { it.first == mod }?.second
            val sheets = cached ?: parseExcelOrCsvOffline(file).also {
                GmyDocumentFastCache.excelSheetsCache[item.path] = mod to it
            }
            sheets.forEach { sheet ->
                for (row in sheet.rows) {
                    val rowText = row.joinToString(" ").trim()
                    val snippet = buildSearchHitSnippet(rowText, cleanQuery)
                    if (snippet != null) {
                        return DocumentContentHit(file = item, locationLabel = sheet.sheetName, snippet = snippet)
                    }
                }
            }
            return null
        }
        "pptx", "ppt" -> {
            if (file.length() > 20L * 1024L * 1024L) return null
            val cached = GmyDocumentFastCache.pptSlidesCache[item.path]?.takeIf { it.first == mod }?.second
            val slides = cached ?: parsePptxSlidesOffline(file).also {
                GmyDocumentFastCache.pptSlidesCache[item.path] = mod to it
            }
            slides.forEach { slide ->
                val combined = buildString {
                    append(slide.title)
                    if (slide.bullets.isNotEmpty()) {
                        append(' ')
                        append(slide.bullets.joinToString(" "))
                    }
                }
                val snippet = buildSearchHitSnippet(combined, cleanQuery)
                if (snippet != null) {
                    return DocumentContentHit(file = item, locationLabel = "幻灯片 ${slide.slideNumber}", snippet = snippet)
                }
            }
            return null
        }
        "pdf" -> {
            if (file.length() > 25L * 1024L * 1024L) return null
            val cachedPages = GmyDocumentFastCache.pdfPageTextsCache[item.path]?.takeIf { it.first == mod }?.second
            val pages = cachedPages ?: run {
                val count = GmyDocumentFastCache.pdfPageCountCache[item.path]?.takeIf { it.first == mod }?.second
                    ?: queryPdfPageCountOffline(file).also {
                        if (it > 0) GmyDocumentFastCache.pdfPageCountCache[item.path] = mod to it
                    }
                if (count <= 0) emptyList()
                else extractPdfPageTextsOffline(file, count.coerceAtMost(80))
            }
            pages.forEachIndexed { pageIdx, pageText ->
                val snippet = buildSearchHitSnippet(pageText, cleanQuery)
                if (snippet != null) {
                    return DocumentContentHit(file = item, locationLabel = "第 ${pageIdx + 1} 页", snippet = snippet)
                }
            }
            return null
        }
        else -> return null
    }
}

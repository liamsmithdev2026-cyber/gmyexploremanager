package com.gmy.exploremanager.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Environment
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.feature.explorer.NioPrivilegeArchiveProvider
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyThemeMode
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 1:1 复刻 VIVO 官方相册图像编辑器的专业工作台 (PhotoEditorCanvasScreen.kt)
 *
 * 核心特性（全面修复所有已知痛点）：
 * 1. 【无上下巴沉浸式层级架构】：
 *    - 主界面 (1000001512.jpg)：顶部紧凑栏（`×` | `↶` `↷` | 日夜切换 | `覆盖原图` + 琥珀黄 `另存新图`），底部仅保留单排四大核心功能（`构图`、`涂鸦`、`文字`、`橡皮擦`）与右下角按住对比原图按钮；
 *    - 进入任一子工具面板（`构图` / `涂鸦` / `文字` / `橡皮擦`）时，自动隐藏主顶栏与主底栏，仅展示当前子工具面板（`×` | 标题 | `✓`），彻底告别双层底栏与上下巴挤压画布！
 * 2. 【构图 (1000001506 ~ 1000001511.jpg)】：
 *    - 选区提亮 + 外部暗化遮罩：裁剪框外部区域自动叠加半透明暗色遮罩，内部保持 100% 原图高光与九宫格辅助线、四角加粗 L 型金框及四边中点拖拽柄；
 *    - 顶部尺寸胶囊自动消退：拖拽或调整时顶部浮现 `972 × 1824` 像素尺寸胶囊，松手静止 1.1 秒后平滑渐隐消失 (1000001508.jpg)；
 *    - 选区松手自动居中放大效果 (1000001509 ~ 1000001511.jpg)：拖拽裁剪框改变选区并松手后，所选区域自动平滑居中放大至最佳视野比例，外部保留暗化原图上下文；
 *    - VIVO 同款刻度尺旋转滑杆（`-45° ~ +45°`）+ 真实 `向右90°` + 真实 `镜像` + 胶囊 `还原` 按钮 + 常用比例裁剪（自由/原始/1:1/4:3/3:4/16:9/9:16）。
 * 3. 【涂鸦 (1000001513.jpg)】：
 *    - 8 种真实可用笔刷（2行×4列卡片）：实心平滑笔、半透明荧光马克笔、霓虹发光描边笔、真实像素马赛克/星光笔、虚线笔、直线、单向箭头、矩形框；
 *    - 顶部悬浮色盘 + 真实图片像素吸管取色器 (`吸管`) + 全彩光谱滑杆 + 画笔/橡皮擦双模胶囊切换 + 粗细滑杆。
 * 4. 【文字 (1000001514.jpg)】：
 *    - 去除繁琐花字与外部字体列表，直接使用系统默认字体，保留核心 `样式` 面板（`文本`、`描边`、`阴影`、`背景`、`对齐` 五大真实子项 + 颜色选择 + 透明度滑杆）；
 *    - 画布上 1:1 还原 VIVO 文字操控框：左上角白底 `×` 删除、右上角黄底 `❐` 复制图层、右下角黄底 `↻` 单指拖拽自由旋转与缩放、框内拖拽平移、轻触弹窗改字。
 * 5. 【橡皮擦】：
 *    - 支持在主底栏一键进入或在涂鸦面板内切换，手指滑动时实时显示擦除光圈，支持分段擦除画笔轨迹与整段擦除几何标注，并完整接入 `↶` / `↷` 历史栈。
 * 6. 【真实覆盖原图与另存新图 + Coil 缓存强制刷新 + 日夜双模自适应】：
 *    - 所有涂鸦与文字均采用 `[0f..1f]` 归一化图像坐标存储，面板高度变化或旋转裁剪永不偏移；
 *    - 覆盖原图与另存新图均通过底层 `fd.sync()` + 提权回退写入，并自动清理 Coil 内存缓存、更新文件时间戳，返回看图页立即呈现最新结果。
 */

private enum class EditorPageMode {
    MAIN_HOME,
    CROP_COMPOSE,
    DOODLE_BRUSH,
    TEXT_STYLE,
    ERASER_ONLY
}

private enum class VivoBrushType(val label: String) {
    SOLID_PEN("实心笔"),
    MARKER_PEN("荧光笔"),
    NEON_GLOW("霓虹笔"),
    MOSAIC_PIXEL("马赛克"),
    DASHED_PEN("虚线"),
    STRAIGHT_LINE("直线"),
    ARROW_LINE("箭头"),
    RECT_BOX("矩形")
}

private enum class TextStyleSubTab(val label: String) {
    TEXT_COLOR("文本"),
    STROKE("描边"),
    SHADOW("阴影"),
    BACKGROUND("背景"),
    ALIGNMENT("对齐")
}

private enum class TextAlignOption(val label: String) {
    LEFT("左对齐"),
    CENTER("居中"),
    RIGHT("右对齐")
}

/**
 * 归一化图像坐标系 `[0f..1f]` 下的单条涂鸦笔画
 */
private data class NormalizedStroke(
    val id: Long = System.nanoTime(),
    val points: List<Offset>,          // 归一化坐标 (x in 0..1, y in 0..1)
    val brushType: VivoBrushType,
    val color: Color,
    val strokeWidthRatio: Float        // 相对于图像短边的线宽比例
)

/**
 * 归一化图像坐标系 `[0f..1f]` 下的可交互文字图层
 */
private data class CanvasTextLayer(
    val id: Long = System.nanoTime(),
    val text: String = "点击输入文字",
    val centerX: Float = 0.5f,         // 归一化中心 X (0..1)
    val centerY: Float = 0.45f,        // 归一化中心 Y (0..1)
    val scale: Float = 1.0f,           // 缩放倍率 (0.4f..3.5f)
    val rotationDeg: Float = 0f,       // 旋转角度
    val textColor: Color = Color.White,
    val textAlpha: Float = 1.0f,
    val strokeColor: Color? = null,    // 描边颜色（null 表示无描边）
    val strokeWidthRatio: Float = 0.08f,
    val shadowColor: Color? = Color.Black,
    val shadowRadiusRatio: Float = 0.12f,
    val bgColor: Color? = null,        // 背景胶囊颜色（null 表示透明背景）
    val bgAlpha: Float = 0.75f,
    val alignment: TextAlignOption = TextAlignOption.CENTER
)

/**
 * 编辑器历史快照（支持涂鸦、橡皮擦、文字图层、90°旋转与裁剪的完整撤销/重做）
 */
private data class EditorHistorySnapshot(
    val bitmap: Bitmap,
    val strokes: List<NormalizedStroke>,
    val textLayers: List<CanvasTextLayer>
)

private data class EditorAdaptivePalette(
    val isDark: Boolean,
    val canvasBg: Color,
    val panelBg: Color,
    val cardBg: Color,
    val cardSelectedBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val accentYellow: Color,
    val pillBg: Color,
    val pillText: Color,
    val cropMaskAlpha: Float
)

@Composable
private fun rememberEditorPalette(): EditorAdaptivePalette {
    val gmyPalette = LocalGmyPalette.current
    val isDark = gmyPalette.isDark
    return remember(isDark) {
        if (isDark) {
            EditorAdaptivePalette(
                isDark = true,
                canvasBg = Color(0xFF000000),
                panelBg = Color(0xFF1C1C1F),
                cardBg = Color(0xFF2C2C31),
                cardSelectedBg = Color(0xFF38352A),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFF8E8E95),
                divider = Color(0xFF2E2E34),
                accentYellow = Color(0xFFF5B400),
                pillBg = Color(0xD9252529),
                pillText = Color(0xFFFFFFFF),
                cropMaskAlpha = 0.68f
            )
        } else {
            EditorAdaptivePalette(
                isDark = false,
                canvasBg = Color(0xFFF5F6FA),
                panelBg = Color(0xFFFFFFFF),
                cardBg = Color(0xFFE7E9F0),
                cardSelectedBg = Color(0xFFFFF4D1),
                textPrimary = Color(0xFF17181B),
                textSecondary = Color(0xFF6E7079),
                divider = Color(0xFFDADCE5),
                accentYellow = Color(0xFFE5A200),
                pillBg = Color(0xE6222327),
                pillText = Color(0xFFFFFFFF),
                cropMaskAlpha = 0.45f
            )
        }
    }
}

@Composable
fun PhotoEditorCanvasScreen(
    fileItem: FileItem,
    onBack: () -> Unit,
    onSavedSuccess: (File) -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val ui = rememberEditorPalette()

    val sourceFile = remember(fileItem.path) {
        NioPrivilegeArchiveProvider.resolveAccessibleFile(File(fileItem.path))
    }

    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var workingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    // 页面模式状态
    var pageMode by remember { mutableStateOf(EditorPageMode.MAIN_HOME) }
    var isComparingOriginal by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var doodleZoomScale by remember { mutableFloatStateOf(1f) }
    var doodlePanOffset by remember { mutableStateOf(Offset.Zero) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }

    // 涂鸦与文字图层状态（归一化图像坐标 0..1）
    val strokes = remember { mutableStateListOf<NormalizedStroke>() }
    val textLayers = remember { mutableStateListOf<CanvasTextLayer>() }
    val undoStack = remember { mutableStateListOf<EditorHistorySnapshot>() }
    val redoStack = remember { mutableStateListOf<EditorHistorySnapshot>() }

    // 进入子面板时的会话备份（点击左下角 × 取消时可一键回滚本次子面板操作）
    var sessionSnapshot by remember { mutableStateOf<EditorHistorySnapshot?>(null) }

    // 正在绘制的当前笔画
    val currentDragNormPoints = remember { mutableStateListOf<Offset>() }
    var activeEraserScreenPos by remember { mutableStateOf<Offset?>(null) }

    // 涂鸦面板状态 (1000001513.jpg)
    var isDoodleEraserSubMode by remember { mutableStateOf(false) }
    var activeBrushType by remember { mutableStateOf(VivoBrushType.SOLID_PEN) }
    var activeDoodleColor by remember { mutableStateOf(Color(0xFFEA4E4E)) }
    var brushSizeSlider by remember { mutableFloatStateOf(0.38f) } // 0f..1f
    var eraserSizeSlider by remember { mutableFloatStateOf(0.45f) } // 0f..1f
    var isEyedropperActive by remember { mutableStateOf(false) }
    var showCustomHueBar by remember { mutableStateOf(false) }
    var customHue by remember { mutableFloatStateOf(0f) }

    // 文字面板状态 (1000001514.jpg)
    var selectedTextId by remember { mutableStateOf<Long?>(null) }
    var activeTextSubTab by remember { mutableStateOf(TextStyleSubTab.TEXT_COLOR) }
    var showTextInputDialog by remember { mutableStateOf(false) }
    var editingTextDraft by remember { mutableStateOf("") }
    var textGestureMode by remember { mutableStateOf<String?>(null) } // "MOVE" | "ROTATE_SCALE"
    var textGestureStartAngle by remember { mutableFloatStateOf(0f) }
    var textGestureStartDist by remember { mutableFloatStateOf(1f) }
    var textGestureInitialRot by remember { mutableFloatStateOf(0f) }
    var textGestureInitialScale by remember { mutableFloatStateOf(1f) }

    // 构图（裁剪+旋转）状态 (1000001506 ~ 1000001511.jpg)
    var cropSubTab by remember { mutableStateOf("ROTATE") } // "ROTATE" | "CROP"
    var cropLeft by remember { mutableFloatStateOf(0f) }
    var cropTop by remember { mutableFloatStateOf(0f) }
    var cropRight by remember { mutableFloatStateOf(1f) }
    var cropBottom by remember { mutableFloatStateOf(1f) }
    var lockedAspectRatio by remember { mutableStateOf<Float?>(null) }
    var selectedRatioLabel by remember { mutableStateOf("自由") }
    var fineRotationDeg by remember { mutableFloatStateOf(0f) }
    var isMirrored by remember { mutableStateOf(false) }
    var draggingCropHandle by remember { mutableStateOf<Int?>(null) }
    var isDraggingCrop by remember { mutableStateOf(false) }
    var lastCropChangeTimestamp by remember { mutableLongStateOf(0L) }
    var showCropDimensionPill by remember { mutableStateOf(false) }

    // VIVO 构图核心动效：拖拽时保持当前视野锚点，松手后自动将选区平滑居中放大 (1000001509 -> 1000001511.jpg)
    var cameraCropLeft by remember { mutableFloatStateOf(0f) }
    var cameraCropTop by remember { mutableFloatStateOf(0f) }
    var cameraCropRight by remember { mutableFloatStateOf(1f) }
    var cameraCropBottom by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(cropLeft, cropTop, cropRight, cropBottom, isDraggingCrop, pageMode) {
        if (pageMode == EditorPageMode.CROP_COMPOSE && !isDraggingCrop) {
            delay(160)
            cameraCropLeft = cropLeft
            cameraCropTop = cropTop
            cameraCropRight = cropRight
            cameraCropBottom = cropBottom
        } else if (pageMode != EditorPageMode.CROP_COMPOSE) {
            cameraCropLeft = 0f
            cameraCropTop = 0f
            cameraCropRight = 1f
            cameraCropBottom = 1f
        }
    }

    val animCamLeft by animateFloatAsState(
        targetValue = cameraCropLeft,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cam_left"
    )
    val animCamTop by animateFloatAsState(
        targetValue = cameraCropTop,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cam_top"
    )
    val animCamRight by animateFloatAsState(
        targetValue = cameraCropRight,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cam_right"
    )
    val animCamBottom by animateFloatAsState(
        targetValue = cameraCropBottom,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cam_bottom"
    )

    // 顶部像素尺寸胶囊 (`972 × 1824`) 自动消退逻辑：静止 1.1 秒后自动平滑渐隐 (1000001508.jpg)
    LaunchedEffect(lastCropChangeTimestamp, isDraggingCrop, pageMode) {
        if (pageMode != EditorPageMode.CROP_COMPOSE) {
            showCropDimensionPill = false
        } else if (isDraggingCrop) {
            showCropDimensionPill = true
        } else if (lastCropChangeTimestamp > 0L) {
            showCropDimensionPill = true
            delay(1100)
            if (!isDraggingCrop) {
                showCropDimensionPill = false
            }
        }
    }

    val dimensionPillAlpha by animateFloatAsState(
        targetValue = if (showCropDimensionPill && pageMode == EditorPageMode.CROP_COMPOSE) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "dim_pill_alpha"
    )

    // 加载初始高清图片（带采样防 OOM）
    LaunchedEffect(fileItem.path) {
        val loaded = withContext(Dispatchers.IO) {
            decodeEditableBitmapSafely(sourceFile)
        }
        originalBitmap = loaded
        workingBitmap = loaded
        strokes.clear()
        textLayers.clear()
        undoStack.clear()
        redoStack.clear()
    }

    fun pushUndoSnapshot() {
        val bmp = workingBitmap ?: return
        undoStack.add(
            EditorHistorySnapshot(
                bitmap = bmp,
                strokes = strokes.toList(),
                textLayers = textLayers.toList()
            )
        )
        if (undoStack.size > 25) {
            undoStack.removeAt(0)
        }
        redoStack.clear()
    }

    fun performUndo() {
        val bmp = workingBitmap ?: return
        if (undoStack.isNotEmpty()) {
            redoStack.add(
                EditorHistorySnapshot(
                    bitmap = bmp,
                    strokes = strokes.toList(),
                    textLayers = textLayers.toList()
                )
            )
            val prev = undoStack.removeAt(undoStack.lastIndex)
            workingBitmap = prev.bitmap
            strokes.clear()
            strokes.addAll(prev.strokes)
            textLayers.clear()
            textLayers.addAll(prev.textLayers)
        }
    }

    fun performRedo() {
        val bmp = workingBitmap ?: return
        if (redoStack.isNotEmpty()) {
            undoStack.add(
                EditorHistorySnapshot(
                    bitmap = bmp,
                    strokes = strokes.toList(),
                    textLayers = textLayers.toList()
                )
            )
            val next = redoStack.removeAt(redoStack.lastIndex)
            workingBitmap = next.bitmap
            strokes.clear()
            strokes.addAll(next.strokes)
            textLayers.clear()
            textLayers.addAll(next.textLayers)
        }
    }

    fun beginSubToolSession(targetMode: EditorPageMode) {
        val bmp = workingBitmap ?: return
        sessionSnapshot = EditorHistorySnapshot(
            bitmap = bmp,
            strokes = strokes.toList(),
            textLayers = textLayers.toList()
        )
        if (targetMode == EditorPageMode.CROP_COMPOSE) {
            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
            cameraCropLeft = 0f; cameraCropTop = 0f; cameraCropRight = 1f; cameraCropBottom = 1f
            fineRotationDeg = 0f
            isMirrored = false
            lockedAspectRatio = null
            selectedRatioLabel = "自由"
            cropSubTab = "ROTATE"
            lastCropChangeTimestamp = System.currentTimeMillis()
        } else if (targetMode == EditorPageMode.TEXT_STYLE) {
            if (textLayers.isEmpty()) {
                pushUndoSnapshot()
                val newLayer = CanvasTextLayer(
                    text = "点击输入文字",
                    centerX = 0.5f,
                    centerY = 0.45f,
                    textColor = Color.White
                )
                textLayers.add(newLayer)
                selectedTextId = newLayer.id
            } else if (selectedTextId == null || textLayers.none { it.id == selectedTextId }) {
                selectedTextId = textLayers.last().id
            }
        } else if (targetMode == EditorPageMode.DOODLE_BRUSH) {
            isDoodleEraserSubMode = false
            isEyedropperActive = false
        }
        pageMode = targetMode
    }

    fun cancelSubToolSession() {
        if (pageMode != EditorPageMode.CROP_COMPOSE) {
            sessionSnapshot?.let { snap ->
                workingBitmap = snap.bitmap
                strokes.clear()
                strokes.addAll(snap.strokes)
                textLayers.clear()
                textLayers.addAll(snap.textLayers)
            }
        }
        cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
        cameraCropLeft = 0f; cameraCropTop = 0f; cameraCropRight = 1f; cameraCropBottom = 1f
        fineRotationDeg = 0f
        isMirrored = false
        isEyedropperActive = false
        activeEraserScreenPos = null
        pageMode = EditorPageMode.MAIN_HOME
    }

    fun confirmSubToolSession() {
        if (pageMode == EditorPageMode.CROP_COMPOSE) {
            val bmp = workingBitmap
            val hasCropOrRot = bmp != null && (
                cropLeft > 0.003f || cropTop > 0.003f || cropRight < 0.997f || cropBottom < 0.997f ||
                    abs(fineRotationDeg) > 0.08f || isMirrored
                )
            if (bmp != null && hasCropOrRot) {
                pushUndoSnapshot()
                val transformed = applyRotateMirrorAndCrop(
                    source = bmp,
                    fineRotationDeg = fineRotationDeg,
                    isMirrored = isMirrored,
                    normLeft = cropLeft,
                    normTop = cropTop,
                    normRight = cropRight,
                    normBottom = cropBottom
                )
                if (transformed != null) {
                    val remappedStrokes = remapStrokesForCropAndMirror(
                        strokes = strokes,
                        isMirrored = isMirrored,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        cropRight = cropRight,
                        cropBottom = cropBottom
                    )
                    val remappedTexts = remapTextLayersForCropAndMirror(
                        layers = textLayers,
                        isMirrored = isMirrored,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        cropRight = cropRight,
                        cropBottom = cropBottom
                    )
                    workingBitmap = transformed
                    strokes.clear()
                    strokes.addAll(remappedStrokes)
                    textLayers.clear()
                    textLayers.addAll(remappedTexts)
                }
            }
            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
            cameraCropLeft = 0f; cameraCropTop = 0f; cameraCropRight = 1f; cameraCropBottom = 1f
            fineRotationDeg = 0f
            isMirrored = false
        }
        isEyedropperActive = false
        activeEraserScreenPos = null
        pageMode = EditorPageMode.MAIN_HOME
    }

    fun executeSave(overwriteOriginal: Boolean) {
        if (isSaving) return
        val currentBmp = workingBitmap ?: return
        isSaving = true
        scope.launch {
            val targetFile = if (overwriteOriginal) {
                File(NioPrivilegeArchiveProvider.cleanDisplayPath(fileItem.path))
            } else {
                val baseFile = File(NioPrivilegeArchiveProvider.cleanDisplayPath(fileItem.path))
                val parentDir = baseFile.parentFile?.takeIf { it.exists() && it.canWrite() }
                    ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).apply { mkdirs() }
                val ext = baseFile.extension.ifEmpty { "jpg" }
                File(parentDir, "${baseFile.nameWithoutExtension}_编辑_${System.currentTimeMillis() % 100000}.$ext")
            }

            val savedOk = withContext(Dispatchers.IO) {
                val finalBmp = if (pageMode == EditorPageMode.CROP_COMPOSE && (
                        cropLeft > 0.003f || cropTop > 0.003f || cropRight < 0.997f || cropBottom < 0.997f ||
                            abs(fineRotationDeg) > 0.08f || isMirrored
                        )
                ) {
                    applyRotateMirrorAndCrop(currentBmp, fineRotationDeg, isMirrored, cropLeft, cropTop, cropRight, cropBottom) ?: currentBmp
                } else {
                    currentBmp
                }

                val ok = renderFinalCompositeToFile(
                    context = context,
                    source = finalBmp,
                    strokes = strokes.toList(),
                    textLayers = textLayers.toList(),
                    outputFile = targetFile
                )
                if (ok) {
                    runCatching { targetFile.setLastModified(System.currentTimeMillis()) }
                    MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), null, null)
                }
                ok
            }

            // 强制清理 Coil 内存缓存，确保返回看图器或文件树时立即显示最新覆盖后的图片
            runCatching {
                SingletonImageLoader.get(context).memoryCache?.clear()
            }

            isSaving = false
            if (savedOk) {
                statusBanner = if (overwriteOriginal) {
                    "已覆盖保存原图：${targetFile.name}"
                } else {
                    "已另存为新图：${targetFile.name}"
                }
                onSavedSuccess(targetFile)
            } else {
                statusBanner = "保存失败，请检查存储写入权限"
            }
        }
    }

    // VIVO 官方色板 (1000001513.jpg / 1000001514.jpg)
    val vivoPresetColors = remember {
        listOf(
            Color(0xFFFFFFFF), // 纯白
            Color(0xFF141416), // 纯黑
            Color(0xFFEA4E4E), // 珊瑚红
            Color(0xFFF28C38), // 活力橙
            Color(0xFF67C254), // 翠竹绿
            Color(0xFF4296F5), // 晴空蓝
            Color(0xFFC274F2), // 丁香紫
            Color(0xFFFAD2B8), // 暖肤金
            Color(0xFFF5B400)  // 琥珀黄
        )
    }

    Scaffold(
        containerColor = ui.canvasBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // 仅在主界面显示完整顶栏；子工具模式隐藏主顶栏以消除“上巴”挤压 (对标 1000001506 / 1512 / 1513 / 1514.jpg)
            if (pageMode == EditorPageMode.MAIN_HOME) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ui.canvasBg)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasUnsavedEdits = undoStack.isNotEmpty() || strokes.isNotEmpty() || textLayers.isNotEmpty()
                    BackHandler(enabled = pageMode != EditorPageMode.MAIN_HOME || hasUnsavedEdits) {
                        if (pageMode != EditorPageMode.MAIN_HOME) {
                            cancelSubToolSession()
                        } else if (hasUnsavedEdits) {
                            showUnsavedExitDialog = true
                        } else {
                            onBack()
                        }
                    }
                    IconButton(
                        onClick = {
                            if (hasUnsavedEdits) {
                                showUnsavedExitDialog = true
                            } else {
                                onBack()
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = ui.textPrimary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(ui.divider)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = { performUndo() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "撤销",
                            tint = if (undoStack.isNotEmpty()) ui.textPrimary else ui.textSecondary.copy(alpha = 0.38f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        enabled = redoStack.isNotEmpty(),
                        onClick = { performRedo() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "重做",
                            tint = if (redoStack.isNotEmpty()) ui.textPrimary else ui.textSecondary.copy(alpha = 0.38f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // 日夜模式快捷切换按钮（白天 <-> 黑夜 直接切换）
                    IconButton(
                        onClick = {
                            val next = if (ui.isDark) GmyThemeMode.LIGHT else GmyThemeMode.DARK
                            GmyAppSettings.updateThemeMode(next)
                            statusBanner = "已切换为：${next.label}"
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (ui.isDark) Icons.Default.DarkMode else Icons.Default.LightMode,
                            contentDescription = "切换日夜模式",
                            tint = ui.accentYellow,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    // 覆盖原图胶囊（对标 1000001512.jpg 顶栏深色胶囊位置）
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ui.cardBg,
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !isSaving) { executeSave(overwriteOriginal = true) }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 13.dp)
                        ) {
                            Text(
                                text = "覆盖原图",
                                color = ui.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // VIVO 标志性琥珀黄【保存 / 另存新图】胶囊按钮 (1000001512.jpg)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ui.accentYellow,
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !isSaving) { executeSave(overwriteOriginal = false) }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 15.dp)
                        ) {
                            Text(
                                text = "另存新图",
                                color = Color(0xFF141416),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else if (pageMode == EditorPageMode.DOODLE_BRUSH || pageMode == EditorPageMode.ERASER_ONLY) {
                // 涂鸦/橡皮擦模式下：仅在顶部正中悬浮极简撤销/重做图标，无厚重顶栏背景 (1000001513.jpg)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = { performUndo() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "撤销",
                            tint = if (undoStack.isNotEmpty()) ui.textPrimary else ui.textSecondary.copy(alpha = 0.35f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(18.dp))
                    IconButton(
                        enabled = redoStack.isNotEmpty(),
                        onClick = { performRedo() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "重做",
                            tint = if (redoStack.isNotEmpty()) ui.textPrimary else ui.textSecondary.copy(alpha = 0.35f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                when (pageMode) {
                    EditorPageMode.MAIN_HOME -> {
                        // 主界面底部：右下角【对比原图】悬浮圆钮 + VIVO 单排四大核心工具栏 (1000001512.jpg)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            CompareOriginalButton(
                                ui = ui,
                                isPressing = isComparingOriginal,
                                onPressChanged = { isComparingOriginal = it }
                            )
                        }
                        Surface(
                            color = ui.canvasBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VivoBottomNavItem(
                                    label = "构图",
                                    iconType = "CROP",
                                    ui = ui,
                                    onClick = { beginSubToolSession(EditorPageMode.CROP_COMPOSE) }
                                )
                                VivoBottomNavItem(
                                    label = "涂鸦",
                                    iconType = "DOODLE",
                                    ui = ui,
                                    onClick = { beginSubToolSession(EditorPageMode.DOODLE_BRUSH) }
                                )
                                VivoBottomNavItem(
                                    label = "文字",
                                    iconType = "TEXT",
                                    ui = ui,
                                    onClick = { beginSubToolSession(EditorPageMode.TEXT_STYLE) }
                                )
                                VivoBottomNavItem(
                                    label = "橡皮擦",
                                    iconType = "ERASER",
                                    ui = ui,
                                    onClick = { beginSubToolSession(EditorPageMode.ERASER_ONLY) }
                                )
                            }
                        }
                    }

                    EditorPageMode.CROP_COMPOSE -> {
                        // 1:1 复刻 VIVO 构图底部面板 (1000001506 ~ 1000001511.jpg)
                        // 「还原」胶囊已移入画布 Box 底部悬浮，避免在底栏上方产生浅色背景断层 (1000001559.jpg)
                        Surface(
                            color = ui.panelBg,
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // ×  |  旋转  裁剪  |  ✓
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { cancelSubToolSession() }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "取消", tint = ui.textPrimary)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                        VivoSubTabHeader(
                                            title = "旋转",
                                            selected = cropSubTab == "ROTATE",
                                            ui = ui,
                                            onClick = { cropSubTab = "ROTATE" }
                                        )
                                        VivoSubTabHeader(
                                            title = "裁剪",
                                            selected = cropSubTab == "CROP",
                                            ui = ui,
                                            onClick = { cropSubTab = "CROP" }
                                        )
                                    }
                                    IconButton(onClick = { confirmSubToolSession() }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Check, contentDescription = "完成", tint = ui.textPrimary)
                                    }
                                }

                                if (cropSubTab == "ROTATE") {
                                    // VIVO 刻度尺自由旋转滑杆 + 向右90° + 镜像 (1000001506.jpg)
                                    VivoRotationTickRuler(
                                        degree = fineRotationDeg,
                                        ui = ui,
                                        onDegreeChange = { newDeg ->
                                            fineRotationDeg = newDeg
                                            lastCropChangeTimestamp = System.currentTimeMillis()
                                        }
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 4.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        VivoPillActionBtn(
                                            label = "向右90°",
                                            icon = Icons.Default.RotateRight,
                                            ui = ui,
                                            onClick = {
                                                val bmp = workingBitmap ?: return@VivoPillActionBtn
                                                pushUndoSnapshot()
                                                workingBitmap = rotateBitmap90CW(bmp)
                                                val rotatedStrokes = strokes.map { s ->
                                                    s.copy(points = s.points.map { pt -> Offset(1f - pt.y, pt.x) })
                                                }
                                                val rotatedTexts = textLayers.map { t ->
                                                    t.copy(
                                                        centerX = 1f - t.centerY,
                                                        centerY = t.centerX,
                                                        rotationDeg = (t.rotationDeg + 90f) % 360f
                                                    )
                                                }
                                                strokes.clear(); strokes.addAll(rotatedStrokes)
                                                textLayers.clear(); textLayers.addAll(rotatedTexts)
                                                val oldL = cropLeft; val oldT = cropTop; val oldR = cropRight; val oldB = cropBottom
                                                cropLeft = 1f - oldB
                                                cropTop = oldL
                                                cropRight = 1f - oldT
                                                cropBottom = oldR
                                                cameraCropLeft = cropLeft; cameraCropTop = cropTop
                                                cameraCropRight = cropRight; cameraCropBottom = cropBottom
                                                lastCropChangeTimestamp = System.currentTimeMillis()
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        VivoPillActionBtn(
                                            label = "镜像",
                                            icon = Icons.Default.Flip,
                                            isHighlighted = isMirrored,
                                            ui = ui,
                                            onClick = {
                                                isMirrored = !isMirrored
                                                lastCropChangeTimestamp = System.currentTimeMillis()
                                            }
                                        )
                                    }
                                } else {
                                    // 裁剪比例选择栏
                                    val bmp = workingBitmap
                                    val origRatio = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 1f
                                    val ratios = listOf(
                                        "自由" to null,
                                        "原始" to origRatio,
                                        "1:1" to 1f,
                                        "4:3" to (4f / 3f),
                                        "3:4" to (3f / 4f),
                                        "16:9" to (16f / 9f),
                                        "9:16" to (9f / 16f)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ratios.forEach { (label, ratioVal) ->
                                            val selected = selectedRatioLabel == label
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = if (selected) ui.accentYellow.copy(alpha = 0.2f) else ui.cardBg,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (selected) ui.accentYellow else Color.Transparent
                                                ),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        selectedRatioLabel = label
                                                        lockedAspectRatio = ratioVal
                                                        if (ratioVal == null) {
                                                            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                                                        } else if (bmp != null) {
                                                            val imgRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                                                            val normRatio = ratioVal / imgRatio
                                                            val maxW: Float
                                                            val maxH: Float
                                                            if (normRatio >= 1f) {
                                                                maxW = 0.86f
                                                                maxH = (0.86f / normRatio).coerceAtMost(0.86f)
                                                            } else {
                                                                maxH = 0.86f
                                                                maxW = (0.86f * normRatio).coerceAtMost(0.86f)
                                                            }
                                                            cropLeft = (0.5f - maxW / 2f).coerceIn(0f, 0.9f)
                                                            cropRight = (0.5f + maxW / 2f).coerceIn(cropLeft + 0.1f, 1f)
                                                            cropTop = (0.5f - maxH / 2f).coerceIn(0f, 0.9f)
                                                            cropBottom = (0.5f + maxH / 2f).coerceIn(cropTop + 0.1f, 1f)
                                                        }
                                                        lastCropChangeTimestamp = System.currentTimeMillis()
                                                    }
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = if (selected) ui.accentYellow else ui.textPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EditorPageMode.DOODLE_BRUSH -> {
                        // 1:1 复刻 VIVO 涂鸦面板 (1000001513.jpg)：
                        // 面板上方悬浮一排色盘（白、黑、红、橙、绿、蓝、紫、吸管、彩盘）+ 右侧对比原图按钮
                        if (!isDoodleEraserSubMode) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    vivoPresetColors.take(7).forEach { c ->
                                        VivoColorCircle(
                                            color = c,
                                            selected = !isEyedropperActive && activeDoodleColor == c,
                                            onClick = {
                                                isEyedropperActive = false
                                                activeDoodleColor = c
                                            }
                                        )
                                    }
                                    // 吸管取色按钮
                                    VivoEyedropperButton(
                                        selected = isEyedropperActive,
                                        onClick = {
                                            isEyedropperActive = !isEyedropperActive
                                            if (isEyedropperActive) {
                                                statusBanner = "吸管已开启：轻触或拖动图片任意位置即可取色"
                                            }
                                        }
                                    )
                                    // 彩虹色轮按钮
                                    VivoRainbowWheelButton(
                                        onClick = { showCustomHueBar = !showCustomHueBar }
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                CompareOriginalButton(
                                    ui = ui,
                                    isPressing = isComparingOriginal,
                                    onPressChanged = { isComparingOriginal = it }
                                )
                            }

                            if (showCustomHueBar) {
                                VivoHueSliderBar(
                                    hue = customHue,
                                    onHueChanged = { h ->
                                        customHue = h
                                        isEyedropperActive = false
                                        activeDoodleColor = Color.hsv(h, 0.88f, 0.96f)
                                    }
                                )
                            }
                        }

                        Surface(
                            color = ui.panelBg,
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // 顶部栏：× | 涂鸦 | ✓
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { cancelSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "取消", tint = ui.textPrimary)
                                    }
                                    Text(
                                        text = "涂鸦",
                                        color = ui.textPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    IconButton(onClick = { confirmSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Check, contentDescription = "确定", tint = ui.textPrimary)
                                    }
                                }

                                // 第二行：左侧【画笔 | 橡皮擦】双图标胶囊切换 + 右侧琥珀黄粗细滑杆 (1000001513.jpg)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ui.cardBg)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(44.dp)
                                                .fillMaxHeight()
                                                .background(
                                                    if (!isDoodleEraserSubMode) ui.accentYellow.copy(alpha = 0.28f) else Color.Transparent
                                                )
                                                .clickable { isDoodleEraserSubMode = false },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "画笔",
                                                tint = if (!isDoodleEraserSubMode) ui.accentYellow else ui.textPrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .width(44.dp)
                                                .fillMaxHeight()
                                                .background(
                                                    if (isDoodleEraserSubMode) ui.accentYellow.copy(alpha = 0.28f) else Color.Transparent
                                                )
                                                .clickable {
                                                    isDoodleEraserSubMode = true
                                                    isEyedropperActive = false
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AutoFixNormal,
                                                contentDescription = "橡皮擦",
                                                tint = if (isDoodleEraserSubMode) ui.accentYellow else ui.textPrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    VivoYellowRingSlider(
                                        value = if (isDoodleEraserSubMode) eraserSizeSlider else brushSizeSlider,
                                        onValueChange = { v ->
                                            if (isDoodleEraserSubMode) eraserSizeSlider = v else brushSizeSlider = v
                                        },
                                        ui = ui,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // 第三行：2行 × 4列 VIVO 涂鸦笔刷预览卡片网格 (1000001513.jpg)
                                val row1Brushes = listOf(
                                    VivoBrushType.SOLID_PEN,
                                    VivoBrushType.MARKER_PEN,
                                    VivoBrushType.NEON_GLOW,
                                    VivoBrushType.MOSAIC_PIXEL
                                )
                                val row2Brushes = listOf(
                                    VivoBrushType.DASHED_PEN,
                                    VivoBrushType.STRAIGHT_LINE,
                                    VivoBrushType.ARROW_LINE,
                                    VivoBrushType.RECT_BOX
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        row1Brushes.forEach { bType ->
                                            VivoBrushPreviewCard(
                                                brushType = bType,
                                                selected = !isDoodleEraserSubMode && activeBrushType == bType,
                                                accentColor = activeDoodleColor,
                                                ui = ui,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    isDoodleEraserSubMode = false
                                                    isEyedropperActive = false
                                                    activeBrushType = bType
                                                }
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        row2Brushes.forEach { bType ->
                                            VivoBrushPreviewCard(
                                                brushType = bType,
                                                selected = !isDoodleEraserSubMode && activeBrushType == bType,
                                                accentColor = activeDoodleColor,
                                                ui = ui,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    isDoodleEraserSubMode = false
                                                    isEyedropperActive = false
                                                    activeBrushType = bType
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EditorPageMode.TEXT_STYLE -> {
                        // 1:1 复刻 VIVO 文字样式面板（1000001514.jpg，已按要求去掉「花字」与「字体」Tab，仅保留「样式」及五大子项）
                        val currentLayer = textLayers.firstOrNull { it.id == selectedTextId } ?: textLayers.lastOrNull()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = ui.cardBg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        pushUndoSnapshot()
                                        val newLayer = CanvasTextLayer(
                                            text = "点击输入文字",
                                            centerX = (0.35f + (textLayers.size % 3) * 0.12f).coerceIn(0.2f, 0.8f),
                                            centerY = (0.38f + (textLayers.size % 3) * 0.08f).coerceIn(0.2f, 0.8f),
                                            textColor = Color.White
                                        )
                                        textLayers.add(newLayer)
                                        selectedTextId = newLayer.id
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = ui.accentYellow, modifier = Modifier.size(16.dp))
                                    Text("新增文字", color = ui.textPrimary, fontSize = 12.sp)
                                }
                            }

                            CompareOriginalButton(
                                ui = ui,
                                isPressing = isComparingOriginal,
                                onPressChanged = { isComparingOriginal = it }
                            )
                        }

                        Surface(
                            color = ui.panelBg,
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // 第一行：× | 样式（带黄底线） | ✓ (1000001514.jpg)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { cancelSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "取消", tint = ui.textPrimary)
                                    }
                                    VivoSubTabHeader(
                                        title = "样式",
                                        selected = true,
                                        ui = ui,
                                        onClick = {}
                                    )
                                    IconButton(onClick = { confirmSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Check, contentDescription = "完成", tint = ui.textPrimary)
                                    }
                                }

                                // 第二行：文本 | 描边 | 阴影 | 背景 | 对齐 (1000001514.jpg)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextStyleSubTab.entries.forEach { tab ->
                                        val isTabSelected = activeTextSubTab == tab
                                        Text(
                                            text = tab.label,
                                            color = if (isTabSelected) ui.textPrimary else ui.textSecondary,
                                            fontSize = 14.sp,
                                            fontWeight = if (isTabSelected) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { activeTextSubTab = tab }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (currentLayer != null) {
                                    when (activeTextSubTab) {
                                        TextStyleSubTab.ALIGNMENT -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceEvenly,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TextAlignOption.entries.forEach { alignOpt ->
                                                    val sel = currentLayer.alignment == alignOpt
                                                    Surface(
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = if (sel) ui.accentYellow.copy(alpha = 0.22f) else ui.cardBg,
                                                        border = BorderStroke(1.dp, if (sel) ui.accentYellow else Color.Transparent),
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .clickable {
                                                                val idx = textLayers.indexOfFirst { it.id == currentLayer.id }
                                                                if (idx >= 0) {
                                                                    textLayers[idx] = currentLayer.copy(alignment = alignOpt)
                                                                }
                                                            }
                                                    ) {
                                                        Text(
                                                            text = alignOpt.label,
                                                            color = if (sel) ui.accentYellow else ui.textPrimary,
                                                            fontSize = 13.sp,
                                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        else -> {
                                            // 吸管 + 彩盘 + 预设色盘 (1000001514.jpg)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                VivoEyedropperButton(
                                                    selected = isEyedropperActive,
                                                    onClick = { isEyedropperActive = !isEyedropperActive }
                                                )
                                                VivoRainbowWheelButton(
                                                    onClick = { showCustomHueBar = !showCustomHueBar }
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .width(1.dp)
                                                        .height(18.dp)
                                                        .background(ui.divider)
                                                )
                                                if (activeTextSubTab != TextStyleSubTab.TEXT_COLOR) {
                                                    // 描边/阴影/背景支持「无」选项
                                                    val isNone = when (activeTextSubTab) {
                                                        TextStyleSubTab.STROKE -> currentLayer.strokeColor == null
                                                        TextStyleSubTab.SHADOW -> currentLayer.shadowColor == null
                                                        TextStyleSubTab.BACKGROUND -> currentLayer.bgColor == null
                                                        else -> false
                                                    }
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = ui.cardBg,
                                                        border = BorderStroke(
                                                            if (isNone) 2.dp else 1.dp,
                                                            if (isNone) ui.accentYellow else ui.divider
                                                        ),
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .clip(CircleShape)
                                                            .clickable {
                                                                val idx = textLayers.indexOfFirst { it.id == currentLayer.id }
                                                                if (idx >= 0) {
                                                                    textLayers[idx] = when (activeTextSubTab) {
                                                                        TextStyleSubTab.STROKE -> currentLayer.copy(strokeColor = null)
                                                                        TextStyleSubTab.SHADOW -> currentLayer.copy(shadowColor = null)
                                                                        TextStyleSubTab.BACKGROUND -> currentLayer.copy(bgColor = null)
                                                                        else -> currentLayer
                                                                    }
                                                                }
                                                            }
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                Icons.Default.DoNotDisturbAlt,
                                                                contentDescription = "无",
                                                                tint = if (isNone) ui.accentYellow else ui.textSecondary,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                vivoPresetColors.forEach { c ->
                                                    val activeCol = when (activeTextSubTab) {
                                                        TextStyleSubTab.TEXT_COLOR -> currentLayer.textColor
                                                        TextStyleSubTab.STROKE -> currentLayer.strokeColor
                                                        TextStyleSubTab.SHADOW -> currentLayer.shadowColor
                                                        TextStyleSubTab.BACKGROUND -> currentLayer.bgColor
                                                        else -> currentLayer.textColor
                                                    }
                                                    VivoColorCircle(
                                                        color = c,
                                                        selected = activeCol == c,
                                                        onClick = {
                                                            val idx = textLayers.indexOfFirst { it.id == currentLayer.id }
                                                            if (idx >= 0) {
                                                                textLayers[idx] = when (activeTextSubTab) {
                                                                    TextStyleSubTab.TEXT_COLOR -> currentLayer.copy(textColor = c)
                                                                    TextStyleSubTab.STROKE -> currentLayer.copy(strokeColor = c)
                                                                    TextStyleSubTab.SHADOW -> currentLayer.copy(shadowColor = c)
                                                                    TextStyleSubTab.BACKGROUND -> currentLayer.copy(bgColor = c)
                                                                    else -> currentLayer
                                                                }
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 底部「透明度 / 强度」琥珀黄圆环滑杆 (1000001514.jpg)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        val sliderLabel = when (activeTextSubTab) {
                                            TextStyleSubTab.TEXT_COLOR -> "透明度"
                                            TextStyleSubTab.STROKE -> "描边粗细"
                                            TextStyleSubTab.SHADOW -> "阴影强度"
                                            TextStyleSubTab.BACKGROUND -> "背景透明"
                                            TextStyleSubTab.ALIGNMENT -> "文字大小"
                                        }
                                        val sliderVal = when (activeTextSubTab) {
                                            TextStyleSubTab.TEXT_COLOR -> currentLayer.textAlpha
                                            TextStyleSubTab.STROKE -> (currentLayer.strokeWidthRatio / 0.20f).coerceIn(0f, 1f)
                                            TextStyleSubTab.SHADOW -> (currentLayer.shadowRadiusRatio / 0.25f).coerceIn(0f, 1f)
                                            TextStyleSubTab.BACKGROUND -> currentLayer.bgAlpha
                                            TextStyleSubTab.ALIGNMENT -> ((currentLayer.scale - 0.5f) / 2.5f).coerceIn(0f, 1f)
                                        }
                                        Text(sliderLabel, color = ui.textSecondary, fontSize = 12.sp)
                                        VivoYellowRingSlider(
                                            value = sliderVal,
                                            onValueChange = { v ->
                                                val idx = textLayers.indexOfFirst { it.id == currentLayer.id }
                                                if (idx >= 0) {
                                                    textLayers[idx] = when (activeTextSubTab) {
                                                        TextStyleSubTab.TEXT_COLOR -> currentLayer.copy(textAlpha = v.coerceIn(0.15f, 1f))
                                                        TextStyleSubTab.STROKE -> currentLayer.copy(
                                                            strokeColor = currentLayer.strokeColor ?: Color.Black,
                                                            strokeWidthRatio = (v * 0.20f).coerceAtLeast(0.02f)
                                                        )
                                                        TextStyleSubTab.SHADOW -> currentLayer.copy(
                                                            shadowColor = currentLayer.shadowColor ?: Color.Black,
                                                            shadowRadiusRatio = (v * 0.25f).coerceAtLeast(0.02f)
                                                        )
                                                        TextStyleSubTab.BACKGROUND -> currentLayer.copy(
                                                            bgColor = currentLayer.bgColor ?: Color(0xFF222226),
                                                            bgAlpha = v.coerceIn(0.15f, 1f)
                                                        )
                                                        TextStyleSubTab.ALIGNMENT -> currentLayer.copy(
                                                            scale = (0.5f + v * 2.5f).coerceIn(0.5f, 3.0f)
                                                        )
                                                    }
                                                }
                                            },
                                            ui = ui,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    EditorPageMode.ERASER_ONLY -> {
                        // 独立橡皮擦面板：支持调节橡皮擦大小、一键清空全部涂鸦、撤销重做
                        Surface(
                            color = ui.panelBg,
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { cancelSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "取消", tint = ui.textPrimary)
                                    }
                                    Text("橡皮擦", color = ui.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    IconButton(onClick = { confirmSubToolSession() }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Check, contentDescription = "完成", tint = ui.textPrimary)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("擦除大小", color = ui.textSecondary, fontSize = 12.sp)
                                    VivoYellowRingSlider(
                                        value = eraserSizeSlider,
                                        onValueChange = { eraserSizeSlider = it },
                                        ui = ui,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        enabled = strokes.isNotEmpty(),
                                        onClick = {
                                            if (strokes.isNotEmpty()) {
                                                pushUndoSnapshot()
                                                strokes.clear()
                                                statusBanner = "已清空全部涂鸦线条"
                                            }
                                        }
                                    ) {
                                        Text("清空涂鸦", color = if (strokes.isNotEmpty()) ui.accentYellow else ui.textSecondary, fontSize = 12.sp)
                                    }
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
                .background(ui.canvasBg)
                .padding(innerPadding)
                .onSizeChanged { canvasSize = it },
            contentAlignment = Alignment.Center
        ) {
            val displayBmp = if (isComparingOriginal) (originalBitmap ?: workingBitmap) else workingBitmap
            if (displayBmp != null) {
                val vw = canvasSize.width.coerceAtLeast(1).toFloat()
                val vh = canvasSize.height.coerceAtLeast(1).toFloat()

                // 计算图像在当前画布中的绘制矩形 `imgRect`：
                // - 普通/涂鸦/文字模式下，完整居中 Fit 显示；
                // - 构图 (CROP_COMPOSE) 模式下，将锚定选区 `[animCamLeft..animCamRight, animCamTop..animCamBottom]`
                //   放大并居中映射到视口安全区内，实现 VIVO 标志性的“松手自动居中放大选区 + 外部暗化背景”效果 (1000001509 ~ 1000001511.jpg)！
                val padH = with(density) { if (pageMode == EditorPageMode.CROP_COMPOSE) 28.dp.toPx() else 12.dp.toPx() }
                val padV = with(density) { if (pageMode == EditorPageMode.CROP_COMPOSE) 32.dp.toPx() else 12.dp.toPx() }
                val availW = (vw - padH * 2f).coerceAtLeast(60f)
                val availH = (vh - padV * 2f).coerceAtLeast(60f)

                val camW = (animCamRight - animCamLeft).coerceIn(0.08f, 1f)
                val camH = (animCamBottom - animCamTop).coerceIn(0.08f, 1f)
                val subPixelW = displayBmp.width * camW
                val subPixelH = displayBmp.height * camH
                val scale = min(availW / subPixelW, availH / subPixelH)
                val fullDrawnW = displayBmp.width * scale
                val fullDrawnH = displayBmp.height * scale
                val effectiveZoom = if (pageMode == EditorPageMode.CROP_COMPOSE) 1f else doodleZoomScale
                val effectivePan = if (pageMode == EditorPageMode.CROP_COMPOSE) Offset.Zero else doodlePanOffset
                val zoomedDrawnW = fullDrawnW * effectiveZoom
                val zoomedDrawnH = fullDrawnH * effectiveZoom
                val camCenterX = (animCamLeft + animCamRight) * 0.5f
                val camCenterY = (animCamTop + animCamBottom) * 0.5f
                val imgLeft = vw * 0.5f - camCenterX * zoomedDrawnW + effectivePan.x
                val imgTop = vh * 0.5f - camCenterY * zoomedDrawnH + effectivePan.y
                val imgRect = Rect(imgLeft, imgTop, imgLeft + zoomedDrawnW, imgTop + zoomedDrawnH)

                val latestImgRect by rememberUpdatedState(imgRect)
                val latestLockedAspectRatio by rememberUpdatedState(lockedAspectRatio)

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageMode) {
                            if (pageMode != EditorPageMode.CROP_COMPOSE) {
                                awaitEachGesture {
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } >= 2) {
                                            // 双指捏合放大/缩小与平移画布（涂鸦时无需切换固定模式，随时双指放大画细节）
                                            if (currentDragNormPoints.size < 5) {
                                                currentDragNormPoints.clear()
                                            }
                                            val zoom = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            val newZoom = (doodleZoomScale * zoom).coerceIn(1f, 6f)
                                            doodleZoomScale = newZoom
                                            doodlePanOffset = if (newZoom > 1.01f) {
                                                doodlePanOffset + pan
                                            } else {
                                                Offset.Zero
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                        }
                        .pointerInput(
                            pageMode,
                            isDoodleEraserSubMode,
                            activeBrushType,
                            activeDoodleColor,
                            brushSizeSlider,
                            eraserSizeSlider,
                            isEyedropperActive,
                            selectedTextId
                        ) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val curRect = latestImgRect
                                    if (isEyedropperActive && workingBitmap != null) {
                                        val bmp = workingBitmap!!
                                        val nx = ((tapOffset.x - curRect.left) / curRect.width).coerceIn(0f, 0.999f)
                                        val ny = ((tapOffset.y - curRect.top) / curRect.height).coerceIn(0f, 0.999f)
                                        val px = (nx * bmp.width).toInt().coerceIn(0, bmp.width - 1)
                                        val py = (ny * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                                        val sampled = Color(bmp.getPixel(px, py))
                                        if (pageMode == EditorPageMode.TEXT_STYLE) {
                                            val cur = textLayers.firstOrNull { it.id == selectedTextId }
                                            if (cur != null) {
                                                val idx = textLayers.indexOfFirst { it.id == cur.id }
                                                textLayers[idx] = when (activeTextSubTab) {
                                                    TextStyleSubTab.TEXT_COLOR -> cur.copy(textColor = sampled)
                                                    TextStyleSubTab.STROKE -> cur.copy(strokeColor = sampled)
                                                    TextStyleSubTab.SHADOW -> cur.copy(shadowColor = sampled)
                                                    TextStyleSubTab.BACKGROUND -> cur.copy(bgColor = sampled)
                                                    else -> cur.copy(textColor = sampled)
                                                }
                                            }
                                        } else {
                                            activeDoodleColor = sampled
                                        }
                                        isEyedropperActive = false
                                        statusBanner = "已吸取图片颜色"
                                        return@detectTapGestures
                                    }

                                    // 检查是否点击了文字操控框或其左上角删除、右上角复制按钮 (1000001514.jpg)
                                    if (pageMode == EditorPageMode.TEXT_STYLE || pageMode == EditorPageMode.MAIN_HOME) {
                                        val hitResult = hitTestTextLayerButtons(
                                            tap = tapOffset,
                                            imgRect = curRect,
                                            layers = textLayers,
                                            selectedId = selectedTextId,
                                            density = density.density
                                        )
                                        if (hitResult != null) {
                                            val (layer, action) = hitResult
                                            when (action) {
                                                "DELETE" -> {
                                                    pushUndoSnapshot()
                                                    textLayers.removeAll { it.id == layer.id }
                                                    selectedTextId = textLayers.lastOrNull()?.id
                                                }
                                                "COPY" -> {
                                                    pushUndoSnapshot()
                                                    val copyLayer = layer.copy(
                                                        id = System.nanoTime(),
                                                        centerX = (layer.centerX + 0.06f).coerceIn(0.15f, 0.85f),
                                                        centerY = (layer.centerY + 0.06f).coerceIn(0.15f, 0.85f)
                                                    )
                                                    textLayers.add(copyLayer)
                                                    selectedTextId = copyLayer.id
                                                }
                                                "BODY" -> {
                                                    if (selectedTextId == layer.id) {
                                                        editingTextDraft = if (layer.text == "点击输入文字") "" else layer.text
                                                        showTextInputDialog = true
                                                    } else {
                                                        selectedTextId = layer.id
                                                        if (pageMode == EditorPageMode.MAIN_HOME) {
                                                            beginSubToolSession(EditorPageMode.TEXT_STYLE)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        .pointerInput(
                            pageMode,
                            isDoodleEraserSubMode,
                            activeBrushType,
                            activeDoodleColor,
                            brushSizeSlider,
                            eraserSizeSlider,
                            isEyedropperActive,
                            selectedTextId
                        ) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    val curRect = latestImgRect
                                    if (isEyedropperActive && workingBitmap != null) {
                                        val bmp = workingBitmap!!
                                        val nx = ((startOffset.x - curRect.left) / curRect.width).coerceIn(0f, 0.999f)
                                        val ny = ((startOffset.y - curRect.top) / curRect.height).coerceIn(0f, 0.999f)
                                        activeDoodleColor = Color(
                                            bmp.getPixel(
                                                (nx * bmp.width).toInt().coerceIn(0, bmp.width - 1),
                                                (ny * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                                            )
                                        )
                                        return@detectDragGestures
                                    }

                                    when (pageMode) {
                                        EditorPageMode.CROP_COMPOSE -> {
                                            isDraggingCrop = true
                                            lastCropChangeTimestamp = System.currentTimeMillis()
                                            val l = curRect.left + cropLeft * curRect.width
                                            val t = curRect.top + cropTop * curRect.height
                                            val r = curRect.left + cropRight * curRect.width
                                            val b = curRect.top + cropBottom * curRect.height
                                            val mx = (l + r) * 0.5f
                                            val my = (t + b) * 0.5f
                                            val touchRadius = 46.dp.toPx()
                                            // 0=LT, 1=RT, 2=LB, 3=RB, 4=TOP, 5=BOTTOM, 6=LEFT, 7=RIGHT, 8=MOVE
                                            val handles = listOf(
                                                Offset(l, t) to 0,
                                                Offset(r, t) to 1,
                                                Offset(l, b) to 2,
                                                Offset(r, b) to 3,
                                                Offset(mx, t) to 4,
                                                Offset(mx, b) to 5,
                                                Offset(l, my) to 6,
                                                Offset(r, my) to 7
                                            )
                                            val hit = handles.minByOrNull { (pt, _) ->
                                                hypot(pt.x - startOffset.x, pt.y - startOffset.y)
                                            }
                                            draggingCropHandle = if (hit != null && hypot(hit.first.x - startOffset.x, hit.first.y - startOffset.y) <= touchRadius) {
                                                hit.second
                                            } else {
                                                8
                                            }
                                        }

                                        EditorPageMode.DOODLE_BRUSH, EditorPageMode.ERASER_ONLY -> {
                                            val useEraser = pageMode == EditorPageMode.ERASER_ONLY || isDoodleEraserSubMode
                                            val nx = ((startOffset.x - curRect.left) / curRect.width).coerceIn(0f, 1f)
                                            val ny = ((startOffset.y - curRect.top) / curRect.height).coerceIn(0f, 1f)
                                            if (useEraser) {
                                                pushUndoSnapshot()
                                                activeEraserScreenPos = startOffset
                                                val radiusNorm = 0.018f + eraserSizeSlider * 0.065f
                                                eraseNormalizedStrokesAt(strokes, Offset(nx, ny), radiusNorm)
                                            } else {
                                                currentDragNormPoints.clear()
                                                currentDragNormPoints.add(Offset(nx, ny))
                                            }
                                        }

                                        EditorPageMode.TEXT_STYLE, EditorPageMode.MAIN_HOME -> {
                                            val hit = hitTestTextLayerButtons(
                                                tap = startOffset,
                                                imgRect = curRect,
                                                layers = textLayers,
                                                selectedId = selectedTextId,
                                                density = density.density
                                            )
                                            if (hit != null) {
                                                val (layer, mode) = hit
                                                selectedTextId = layer.id
                                                if (mode == "ROTATE_SCALE") {
                                                    pushUndoSnapshot()
                                                    textGestureMode = "ROTATE_SCALE"
                                                    val cx = curRect.left + layer.centerX * curRect.width
                                                    val cy = curRect.top + layer.centerY * curRect.height
                                                    textGestureStartAngle = atan2(startOffset.y - cy, startOffset.x - cx)
                                                    textGestureStartDist = hypot(startOffset.x - cx, startOffset.y - cy).coerceAtLeast(10f)
                                                    textGestureInitialRot = layer.rotationDeg
                                                    textGestureInitialScale = layer.scale
                                                } else if (mode == "BODY") {
                                                    pushUndoSnapshot()
                                                    textGestureMode = "MOVE"
                                                }
                                            } else {
                                                textGestureMode = null
                                            }
                                        }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val curRect = latestImgRect
                                    if (isEyedropperActive && workingBitmap != null) {
                                        val bmp = workingBitmap!!
                                        val nx = ((change.position.x - curRect.left) / curRect.width).coerceIn(0f, 0.999f)
                                        val ny = ((change.position.y - curRect.top) / curRect.height).coerceIn(0f, 0.999f)
                                        activeDoodleColor = Color(
                                            bmp.getPixel(
                                                (nx * bmp.width).toInt().coerceIn(0, bmp.width - 1),
                                                (ny * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                                            )
                                        )
                                        return@detectDragGestures
                                    }

                                    when (pageMode) {
                                        EditorPageMode.CROP_COMPOSE -> {
                                            lastCropChangeTimestamp = System.currentTimeMillis()
                                            val dx = dragAmount.x / curRect.width.coerceAtLeast(1f)
                                            val dy = dragAmount.y / curRect.height.coerceAtLeast(1f)
                                            val minSpan = 0.08f
                                            when (draggingCropHandle) {
                                                0 -> {
                                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minSpan)
                                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minSpan)
                                                }
                                                1 -> {
                                                    cropRight = (cropRight + dx).coerceIn(cropLeft + minSpan, 1f)
                                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minSpan)
                                                }
                                                2 -> {
                                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minSpan)
                                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + minSpan, 1f)
                                                }
                                                3 -> {
                                                    cropRight = (cropRight + dx).coerceIn(cropLeft + minSpan, 1f)
                                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + minSpan, 1f)
                                                }
                                                4 -> {
                                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minSpan)
                                                }
                                                5 -> {
                                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + minSpan, 1f)
                                                }
                                                6 -> {
                                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minSpan)
                                                }
                                                7 -> {
                                                    cropRight = (cropRight + dx).coerceIn(cropLeft + minSpan, 1f)
                                                }
                                                8 -> {
                                                    val w = cropRight - cropLeft
                                                    val h = cropBottom - cropTop
                                                    val nl = (cropLeft + dx).coerceIn(0f, 1f - w)
                                                    val nt = (cropTop + dy).coerceIn(0f, 1f - h)
                                                    cropLeft = nl
                                                    cropTop = nt
                                                    cropRight = nl + w
                                                    cropBottom = nt + h
                                                }
                                            }
                                            // 若向外拖动手柄接近或超出当前放大视口边界，动态同步拉远视口以便把裁剪框重新扩大回原尺寸
                                            if (draggingCropHandle in 0..7) {
                                                if (dx < 0f && (draggingCropHandle in listOf(0, 2, 6)) && cropLeft <= cameraCropLeft + 0.03f && cameraCropLeft > 0f) {
                                                    cameraCropLeft = (cropLeft - 0.14f).coerceAtLeast(0f)
                                                }
                                                if (dx > 0f && (draggingCropHandle in listOf(1, 3, 7)) && cropRight >= cameraCropRight - 0.03f && cameraCropRight < 1f) {
                                                    cameraCropRight = (cropRight + 0.14f).coerceAtMost(1f)
                                                }
                                                if (dy < 0f && (draggingCropHandle in listOf(0, 1, 4)) && cropTop <= cameraCropTop + 0.03f && cameraCropTop > 0f) {
                                                    cameraCropTop = (cropTop - 0.14f).coerceAtLeast(0f)
                                                }
                                                if (dy > 0f && (draggingCropHandle in listOf(2, 3, 5)) && cropBottom >= cameraCropBottom - 0.03f && cameraCropBottom < 1f) {
                                                    cameraCropBottom = (cropBottom + 0.14f).coerceAtMost(1f)
                                                }
                                            }
                                            // 若锁定了固定宽高比，按拖动的手柄正确联动另一边
                                            val ratio = latestLockedAspectRatio
                                            val bmp = workingBitmap
                                            if (ratio != null && bmp != null && draggingCropHandle in 0..7) {
                                                val imgRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                                                val targetNormRatio = ratio / imgRatio
                                                if (draggingCropHandle == 4 || draggingCropHandle == 5) {
                                                    val curH = cropBottom - cropTop
                                                    val desiredW = (curH * targetNormRatio).coerceIn(minSpan, 1f)
                                                    if (cropLeft + desiredW <= 1f) {
                                                        cropRight = cropLeft + desiredW
                                                    } else {
                                                        cropLeft = (cropRight - desiredW).coerceAtLeast(0f)
                                                    }
                                                } else {
                                                    val curW = cropRight - cropLeft
                                                    val desiredH = (curW / targetNormRatio).coerceIn(minSpan, 1f)
                                                    if (draggingCropHandle == 0 || draggingCropHandle == 1) {
                                                        if (cropBottom - desiredH >= 0f) {
                                                            cropTop = cropBottom - desiredH
                                                        } else {
                                                            cropBottom = (cropTop + desiredH).coerceAtMost(1f)
                                                        }
                                                    } else if (cropTop + desiredH <= 1f) {
                                                        cropBottom = cropTop + desiredH
                                                    } else {
                                                        cropTop = (cropBottom - desiredH).coerceAtLeast(0f)
                                                    }
                                                }
                                            }
                                        }

                                        EditorPageMode.DOODLE_BRUSH, EditorPageMode.ERASER_ONLY -> {
                                            val useEraser = pageMode == EditorPageMode.ERASER_ONLY || isDoodleEraserSubMode
                                            val nx = ((change.position.x - curRect.left) / curRect.width).coerceIn(0f, 1f)
                                            val ny = ((change.position.y - curRect.top) / curRect.height).coerceIn(0f, 1f)
                                            if (useEraser) {
                                                activeEraserScreenPos = change.position
                                                val radiusNorm = 0.018f + eraserSizeSlider * 0.065f
                                                eraseNormalizedStrokesAt(strokes, Offset(nx, ny), radiusNorm)
                                            } else {
                                                currentDragNormPoints.add(Offset(nx, ny))
                                            }
                                        }

                                        EditorPageMode.TEXT_STYLE, EditorPageMode.MAIN_HOME -> {
                                            val curIdx = textLayers.indexOfFirst { it.id == selectedTextId }
                                            if (curIdx >= 0) {
                                                val cur = textLayers[curIdx]
                                                if (textGestureMode == "MOVE") {
                                                    val dx = dragAmount.x / curRect.width.coerceAtLeast(1f)
                                                    val dy = dragAmount.y / curRect.height.coerceAtLeast(1f)
                                                    textLayers[curIdx] = cur.copy(
                                                        centerX = (cur.centerX + dx).coerceIn(0.05f, 0.95f),
                                                        centerY = (cur.centerY + dy).coerceIn(0.05f, 0.95f)
                                                    )
                                                } else if (textGestureMode == "ROTATE_SCALE") {
                                                    val cx = curRect.left + cur.centerX * curRect.width
                                                    val cy = curRect.top + cur.centerY * curRect.height
                                                    val nowAngle = atan2(change.position.y - cy, change.position.x - cx)
                                                    val nowDist = hypot(change.position.x - cx, change.position.y - cy).coerceAtLeast(10f)
                                                    val deltaDeg = ((nowAngle - textGestureStartAngle) * 180f / PI.toFloat())
                                                    val scaleFactor = (nowDist / textGestureStartDist).coerceIn(0.4f, 3.0f)
                                                    textLayers[curIdx] = cur.copy(
                                                        rotationDeg = (textGestureInitialRot + deltaDeg) % 360f,
                                                        scale = (textGestureInitialScale * scaleFactor).coerceIn(0.45f, 3.2f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                onDragEnd = {
                                    isDraggingCrop = false
                                    draggingCropHandle = null
                                    activeEraserScreenPos = null
                                    textGestureMode = null
                                    if (isEyedropperActive) {
                                        isEyedropperActive = false
                                        statusBanner = "已吸取图片颜色"
                                    } else if ((pageMode == EditorPageMode.DOODLE_BRUSH && !isDoodleEraserSubMode) && currentDragNormPoints.size >= 2) {
                                        pushUndoSnapshot()
                                        val strokeRatio = 0.005f + brushSizeSlider * 0.032f
                                        strokes.add(
                                            NormalizedStroke(
                                                points = currentDragNormPoints.toList(),
                                                brushType = activeBrushType,
                                                color = activeDoodleColor,
                                                strokeWidthRatio = strokeRatio
                                            )
                                        )
                                    }
                                    currentDragNormPoints.clear()
                                },
                                onDragCancel = {
                                    isDraggingCrop = false
                                    draggingCropHandle = null
                                    activeEraserScreenPos = null
                                    textGestureMode = null
                                    currentDragNormPoints.clear()
                                }
                            )
                        }
                ) {
                    // 1. 绘制底图 + 已保存涂鸦 + 正在绘制的实时涂鸦 + 文字图层
                    // 核心修复：以当前裁剪视口中心（屏幕中心）为旋转/镜像枢轴，而不是以原始全图中心旋转！
                    val cropBoxCenterX = imgRect.left + (cropLeft + cropRight) * 0.5f * imgRect.width
                    val cropBoxCenterY = imgRect.top + (cropTop + cropBottom) * 0.5f * imgRect.height
                    withTransform({
                        val pivot = Offset(cropBoxCenterX, cropBoxCenterY)
                        if (pageMode == EditorPageMode.CROP_COMPOSE) {
                            if (isMirrored) {
                                scale(scaleX = -1f, scaleY = 1f, pivot = pivot)
                            }
                            if (abs(fineRotationDeg) > 0.05f) {
                                rotate(degrees = fineRotationDeg, pivot = pivot)
                            }
                        }
                    }) {
                        drawImage(
                            image = displayBmp.asImageBitmap(),
                            dstOffset = IntOffset(imgRect.left.roundToInt(), imgRect.top.roundToInt()),
                            dstSize = IntSize(imgRect.width.roundToInt().coerceAtLeast(1), imgRect.height.roundToInt().coerceAtLeast(1))
                        )

                        if (!isComparingOriginal) {
                            val activeStrokePreview = if (currentDragNormPoints.size >= 2) {
                                NormalizedStroke(
                                    points = currentDragNormPoints.toList(),
                                    brushType = activeBrushType,
                                    color = activeDoodleColor,
                                    strokeWidthRatio = 0.005f + brushSizeSlider * 0.032f
                                )
                            } else null

                            val allStrokes = if (activeStrokePreview != null) strokes + activeStrokePreview else strokes
                            allStrokes.forEach { s ->
                                drawVivoNormalizedStroke(
                                    stroke = s,
                                    imgRect = imgRect,
                                    sourceBitmap = displayBmp
                                )
                            }

                            // 绘制文字图层与 VIVO 操控框 (1000001514.jpg)
                            textLayers.forEach { layer ->
                                val showHandles = (pageMode == EditorPageMode.TEXT_STYLE || pageMode == EditorPageMode.MAIN_HOME) &&
                                    layer.id == selectedTextId
                                drawVivoTextLayerOnComposeCanvas(
                                    layer = layer,
                                    imgRect = imgRect,
                                    showHandles = showHandles,
                                    accentColor = ui.accentYellow,
                                    density = density.density
                                )
                            }
                        }
                    }

                    // 2. 橡皮擦实时光标圈
                    activeEraserScreenPos?.let { pos ->
                        val rPx = (0.018f + eraserSizeSlider * 0.065f) * min(imgRect.width, imgRect.height)
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f),
                            radius = rPx,
                            center = pos
                        )
                        drawCircle(
                            color = ui.accentYellow,
                            radius = rPx,
                            center = pos,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }

                    // 3. 构图模式：外部暗化遮罩 + 选区高亮 + 九宫格辅助线 + VIVO 四角 L 型加粗金框与四边手柄 (1000001506 ~ 1000001511.jpg)
                    if (pageMode == EditorPageMode.CROP_COMPOSE) {
                        val l = imgRect.left + cropLeft * imgRect.width
                        val t = imgRect.top + cropTop * imgRect.height
                        val r = imgRect.left + cropRight * imgRect.width
                        val b = imgRect.top + cropBottom * imgRect.height
                        val maskColor = Color.Black.copy(alpha = ui.cropMaskAlpha)

                        // 选区外部四周暗化遮罩，突出选区内部高光对比度
                        if (t > 0f) {
                            drawRect(color = maskColor, topLeft = Offset(0f, 0f), size = Size(size.width, t))
                        }
                        if (b < size.height) {
                            drawRect(color = maskColor, topLeft = Offset(0f, b), size = Size(size.width, size.height - b))
                        }
                        if (l > 0f) {
                            drawRect(color = maskColor, topLeft = Offset(0f, t), size = Size(l, (b - t).coerceAtLeast(0f)))
                        }
                        if (r < size.width) {
                            drawRect(color = maskColor, topLeft = Offset(r, t), size = Size(size.width - r, (b - t).coerceAtLeast(0f)))
                        }

                        val boxW = (r - l).coerceAtLeast(1f)
                        val boxH = (b - t).coerceAtLeast(1f)

                        // 九宫格三等分金线
                        val gridColor = ui.accentYellow.copy(alpha = 0.62f)
                        val gridStroke = 1.dp.toPx()
                        drawLine(gridColor, Offset(l + boxW / 3f, t), Offset(l + boxW / 3f, b), strokeWidth = gridStroke)
                        drawLine(gridColor, Offset(l + boxW * 2f / 3f, t), Offset(l + boxW * 2f / 3f, b), strokeWidth = gridStroke)
                        drawLine(gridColor, Offset(l, t + boxH / 3f), Offset(r, t + boxH / 3f), strokeWidth = gridStroke)
                        drawLine(gridColor, Offset(l, t + boxH * 2f / 3f), Offset(r, t + boxH * 2f / 3f), strokeWidth = gridStroke)

                        // 选区主外框线
                        drawRect(
                            color = ui.accentYellow,
                            topLeft = Offset(l, t),
                            size = Size(boxW, boxH),
                            style = Stroke(width = 1.6.dp.toPx())
                        )

                        // 四角 VIVO 加粗 L 型折角 + 四边中点加粗短柄 (1000001506.jpg)
                        val cornerLen = min(24.dp.toPx(), min(boxW, boxH) * 0.3f)
                        val edgeLen = min(20.dp.toPx(), min(boxW, boxH) * 0.25f)
                        val thick = 4.2.dp.toPx()
                        val col = ui.accentYellow

                        // 左上 L
                        drawLine(col, Offset(l, t), Offset(l + cornerLen, t), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(l, t), Offset(l, t + cornerLen), strokeWidth = thick, cap = StrokeCap.Square)
                        // 右上 L
                        drawLine(col, Offset(r - cornerLen, t), Offset(r, t), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(r, t), Offset(r, t + cornerLen), strokeWidth = thick, cap = StrokeCap.Square)
                        // 左下 L
                        drawLine(col, Offset(l, b - cornerLen), Offset(l, b), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(l, b), Offset(l + cornerLen, b), strokeWidth = thick, cap = StrokeCap.Square)
                        // 右下 L
                        drawLine(col, Offset(r - cornerLen, b), Offset(r, b), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(r, b - cornerLen), Offset(r, b), strokeWidth = thick, cap = StrokeCap.Square)

                        // 上、下、左、右四边中点短柄
                        val mx = (l + r) * 0.5f
                        val my = (t + b) * 0.5f
                        drawLine(col, Offset(mx - edgeLen * 0.5f, t), Offset(mx + edgeLen * 0.5f, t), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(mx - edgeLen * 0.5f, b), Offset(mx + edgeLen * 0.5f, b), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(l, my - edgeLen * 0.5f), Offset(l, my + edgeLen * 0.5f), strokeWidth = thick, cap = StrokeCap.Square)
                        drawLine(col, Offset(r, my - edgeLen * 0.5f), Offset(r, my + edgeLen * 0.5f), strokeWidth = thick, cap = StrokeCap.Square)
                    }
                }

                // 4. VIVO 构图顶部悬浮像素尺寸胶囊 (`972 × 1824`)，带自动渐隐消退动效 (1000001506 / 1508.jpg)
                if (pageMode == EditorPageMode.CROP_COMPOSE && dimensionPillAlpha > 0.02f) {
                    val outW = ((cropRight - cropLeft) * displayBmp.width).roundToInt().coerceAtLeast(1)
                    val outH = ((cropBottom - cropTop) * displayBmp.height).roundToInt().coerceAtLeast(1)
                    Surface(
                        color = ui.pillBg.copy(alpha = ui.pillBg.alpha * dimensionPillAlpha),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 18.dp)
                    ) {
                        Text(
                            text = "$outW × $outH",
                            color = ui.pillText.copy(alpha = dimensionPillAlpha),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp)
                        )
                    }
                }

                // 4.5 VIVO 构图画布内部底部居中悬浮「还原」胶囊（直接叠在暗色裁剪画布上，彻底消除 1000001559.jpg 白条！）
                if (pageMode == EditorPageMode.CROP_COMPOSE) {
                    val isModified = cropLeft > 0.003f || cropTop > 0.003f || cropRight < 0.997f || cropBottom < 0.997f ||
                        abs(fineRotationDeg) > 0.08f || isMirrored
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xD91C1C20),
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = if (isModified) ui.accentYellow else Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(enabled = isModified) {
                                cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                                cameraCropLeft = 0f; cameraCropTop = 0f; cameraCropRight = 1f; cameraCropBottom = 1f
                                fineRotationDeg = 0f
                                isMirrored = false
                                lockedAspectRatio = null
                                selectedRatioLabel = "自由"
                                lastCropChangeTimestamp = System.currentTimeMillis()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 22.dp)) {
                            Text(
                                text = "还原",
                                color = if (isModified) ui.accentYellow else Color.White.copy(alpha = 0.55f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 当双指放大画布时，顶部显示缩放比例与一键还原胶囊
            if (pageMode != EditorPageMode.CROP_COMPOSE && doodleZoomScale > 1.04f) {
                Surface(
                    color = Color(0xCC1E222A),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, ui.accentYellow.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .clickable {
                            doodleZoomScale = 1f
                            doodlePanOffset = Offset.Zero
                        }
                ) {
                    Text(
                        text = "缩放 ${(doodleZoomScale * 100).roundToInt()}% · 点击还原",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            if (showUnsavedExitDialog) {
                AlertDialog(
                    onDismissRequest = { showUnsavedExitDialog = false },
                    containerColor = ui.panelBg,
                    title = {
                        Text("未保存提醒", color = ui.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    },
                    text = {
                        Text("当前图片已编辑但尚未保存，是否在退出前保存修改？", color = ui.textSecondary, fontSize = 14.sp)
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    showUnsavedExitDialog = false
                                    executeSave(overwriteOriginal = true)
                                }
                            ) {
                                Text("覆盖原图", color = ui.textPrimary, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = {
                                    showUnsavedExitDialog = false
                                    executeSave(overwriteOriginal = false)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ui.accentYellow)
                            ) {
                                Text("另存新图", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = {
                                    showUnsavedExitDialog = false
                                    onBack()
                                }
                            ) {
                                Text("放弃修改", color = Color(0xFFEF4444))
                            }
                            TextButton(onClick = { showUnsavedExitDialog = false }) {
                                Text("取消", color = ui.textSecondary)
                            }
                        }
                    }
                )
            }

            // 顶部轻量操作反馈提示胶囊
            AnimatedVisibility(
                visible = statusBanner != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
            ) {
                LaunchedEffect(statusBanner) {
                    if (statusBanner != null) {
                        delay(2200)
                        statusBanner = null
                    }
                }
                Surface(
                    color = ui.pillBg,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { statusBanner = null }
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        color = ui.accentYellow,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }

    // 点击文字框弹出的文字内容编辑对话框
    if (showTextInputDialog) {
        AlertDialog(
            onDismissRequest = { showTextInputDialog = false },
            containerColor = ui.panelBg,
            title = {
                Text("输入文字内容", color = ui.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = editingTextDraft,
                    onValueChange = { editingTextDraft = it },
                    placeholder = { Text("请输入要插入的文字...") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val curIdx = textLayers.indexOfFirst { it.id == selectedTextId }
                        val finalStr = editingTextDraft.trim().ifEmpty { "点击输入文字" }
                        if (curIdx >= 0) {
                            textLayers[curIdx] = textLayers[curIdx].copy(text = finalStr)
                        }
                        showTextInputDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ui.accentYellow)
                ) {
                    Text("确定", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextInputDialog = false }) {
                    Text("取消", color = ui.textSecondary)
                }
            }
        )
    }
}

/**
 * VIVO 底部主导航栏按钮（自绘高精度官方矢量图标：构图 / 涂鸦 / 文字 / 橡皮擦，对标 1000001512.jpg）
 */
@Composable
private fun VivoBottomNavItem(
    label: String,
    iconType: String,
    ui: EditorAdaptivePalette,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val c = ui.textPrimary
            val sw = 2.dp.toPx()
            val w = size.width
            val h = size.height
            when (iconType) {
                "CROP" -> {
                    // VIVO 构图图标：交错裁剪直角 + 环绕旋转弧线 (1000001512.jpg)
                    drawLine(c, Offset(w * 0.28f, h * 0.16f), Offset(w * 0.28f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(c, Offset(w * 0.28f, h * 0.72f), Offset(w * 0.84f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(c, Offset(w * 0.16f, h * 0.28f), Offset(w * 0.72f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(c, Offset(w * 0.72f, h * 0.28f), Offset(w * 0.72f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawArc(
                        color = c,
                        startAngle = 200f,
                        sweepAngle = 55f,
                        useCenter = false,
                        topLeft = Offset(w * 0.08f, h * 0.08f),
                        size = Size(w * 0.84f, h * 0.84f),
                        style = Stroke(width = sw * 0.85f, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = c,
                        startAngle = 20f,
                        sweepAngle = 55f,
                        useCenter = false,
                        topLeft = Offset(w * 0.08f, h * 0.08f),
                        size = Size(w * 0.84f, h * 0.84f),
                        style = Stroke(width = sw * 0.85f, cap = StrokeCap.Round)
                    )
                }
                "DOODLE" -> {
                    // VIVO 涂鸦图标：斜向画笔 + 底部波浪线 (1000001512.jpg)
                    val penPath = Path().apply {
                        moveTo(w * 0.64f, h * 0.16f)
                        lineTo(w * 0.82f, h * 0.34f)
                        lineTo(w * 0.42f, h * 0.74f)
                        lineTo(w * 0.22f, h * 0.76f)
                        lineTo(w * 0.24f, h * 0.56f)
                        close()
                    }
                    drawPath(penPath, color = c, style = Stroke(width = sw, join = StrokeJoin.Round))
                    val wave = Path().apply {
                        moveTo(w * 0.18f, h * 0.86f)
                        quadraticTo(w * 0.45f, h * 0.74f, w * 0.84f, h * 0.86f)
                    }
                    drawPath(wave, color = c, style = Stroke(width = sw, cap = StrokeCap.Round))
                }
                "TEXT" -> {
                    // VIVO 文字图标：圆角方框内嵌 T 字 (1000001512.jpg)
                    drawRoundRect(
                        color = c,
                        topLeft = Offset(w * 0.16f, h * 0.16f),
                        size = Size(w * 0.68f, h * 0.68f),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = sw)
                    )
                    drawLine(c, Offset(w * 0.32f, h * 0.34f), Offset(w * 0.68f, h * 0.34f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(c, Offset(w * 0.50f, h * 0.34f), Offset(w * 0.50f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
                }
                "ERASER" -> {
                    // VIVO 橡皮擦图标：斜向双层橡皮块 + 底线
                    val eraserPath = Path().apply {
                        moveTo(w * 0.56f, h * 0.18f)
                        lineTo(w * 0.84f, h * 0.46f)
                        lineTo(w * 0.46f, h * 0.84f)
                        lineTo(w * 0.18f, h * 0.56f)
                        close()
                    }
                    drawPath(eraserPath, color = c, style = Stroke(width = sw, join = StrokeJoin.Round))
                    drawLine(c, Offset(w * 0.35f, h * 0.39f), Offset(w * 0.63f, h * 0.67f), strokeWidth = sw * 0.9f)
                    drawLine(c, Offset(w * 0.44f, h * 0.84f), Offset(w * 0.86f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
        }
        Text(
            text = label,
            color = ui.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Normal
        )
    }
}

/**
 * 右下角【对比原图】圆钮（按住显示未修改原图，松开恢复编辑态，对标 1000001512 / 1513 / 1514.jpg）
 */
@Composable
private fun CompareOriginalButton(
    ui: EditorAdaptivePalette,
    isPressing: Boolean,
    onPressChanged: (Boolean) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (isPressing) ui.accentYellow.copy(alpha = 0.28f) else ui.cardBg.copy(alpha = 0.88f),
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onPressChanged(true)
                        tryAwaitRelease()
                        onPressChanged(false)
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Flip,
                contentDescription = "按住对比原图",
                tint = if (isPressing) ui.accentYellow else ui.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun VivoSubTabHeader(
    title: String,
    selected: Boolean,
    ui: EditorAdaptivePalette,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = title,
            color = if (selected) ui.textPrimary else ui.textSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(26.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(if (selected) ui.accentYellow else Color.Transparent)
        )
    }
}

/**
 * VIVO 构图面板：刻度尺自由旋转滑杆 (`-45° ~ +45°`，对标 1000001506.jpg)
 */
@Composable
private fun VivoRotationTickRuler(
    degree: Float,
    ui: EditorAdaptivePalette,
    onDegreeChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 顶部小黄点 + 角度数字
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(ui.accentYellow)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${degree.roundToInt()}°",
            color = ui.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(4.dp))

        // 核心修复：使用 rememberUpdatedState + pointerInput(Unit)，
        // 严禁把 degree 作为 pointerInput 的 key，否则度数刚变到 ±1° 时手势协程就会被重启中断！
        val currentDegree by rememberUpdatedState(degree)
        val currentOnDegreeChange by rememberUpdatedState(onDegreeChange)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .pointerInput(Unit) {
                    var dragDeg = currentDegree
                    detectDragGestures(
                        onDragStart = { dragDeg = currentDegree },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            // 向左滑增加角度，向右滑减小角度，支持 -45° ~ +45° 全程丝滑无级旋转
                            dragDeg = (dragDeg - dragAmount.x * 0.14f).coerceIn(-45f, 45f)
                            val snapped = if (abs(dragDeg) < 0.45f) 0f else dragDeg
                            currentOnDegreeChange(snapped)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val pxPerDeg = size.width / 56f

                for (d in -45..45) {
                    val x = cx + (d - degree) * pxPerDeg
                    if (x < 12f || x > size.width - 12f) continue
                    val distRatio = (abs(x - cx) / (size.width * 0.48f)).coerceIn(0f, 1f)
                    val alpha = (1f - distRatio * 0.75f).coerceIn(0.15f, 1f)
                    val isMajor = d % 5 == 0
                    val tickH = if (isMajor) 14.dp.toPx() else 10.dp.toPx()
                    drawLine(
                        color = ui.textSecondary.copy(alpha = alpha * if (isMajor) 0.85f else 0.48f),
                        start = Offset(x, cy - tickH * 0.5f),
                        end = Offset(x, cy + tickH * 0.5f),
                        strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    if (d == 0) {
                        drawCircle(
                            color = ui.textSecondary.copy(alpha = 0.8f),
                            radius = 2.2.dp.toPx(),
                            center = Offset(x, cy + tickH * 0.5f + 5.dp.toPx())
                        )
                    }
                }

                // 中央琥珀黄长指针
                val indicatorH = 24.dp.toPx()
                drawLine(
                    color = ui.accentYellow,
                    start = Offset(cx, cy - indicatorH * 0.5f),
                    end = Offset(cx, cy + indicatorH * 0.5f),
                    strokeWidth = 3.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun VivoPillActionBtn(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isHighlighted: Boolean = false,
    ui: EditorAdaptivePalette,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isHighlighted) ui.accentYellow.copy(alpha = 0.2f) else ui.cardBg,
        border = BorderStroke(
            1.dp,
            if (isHighlighted) ui.accentYellow else ui.divider
        ),
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isHighlighted) ui.accentYellow else ui.textPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (isHighlighted) ui.accentYellow else ui.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * VIVO 涂鸦笔刷预览卡片（1:1 还原 1000001513.jpg 的 8 张笔刷卡片视觉）
 */
@Composable
private fun VivoBrushPreviewCard(
    brushType: VivoBrushType,
    selected: Boolean,
    accentColor: Color,
    ui: EditorAdaptivePalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ui.cardBg,
        border = BorderStroke(
            width = if (selected) 2.2.dp else 0.dp,
            color = if (selected) ui.accentYellow else Color.Transparent
        ),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
            val w = size.width
            val h = size.height
            val baseColor = if (selected) Color.White else ui.textPrimary.copy(alpha = 0.72f)
            val wavePath = Path().apply {
                moveTo(w * 0.12f, h * 0.75f)
                cubicTo(w * 0.38f, h * 0.05f, w * 0.56f, h * 0.95f, w * 0.88f, h * 0.25f)
            }
            when (brushType) {
                VivoBrushType.SOLID_PEN -> {
                    drawPath(
                        path = wavePath,
                        color = Color.White,
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                VivoBrushType.MARKER_PEN -> {
                    drawPath(
                        path = wavePath,
                        color = baseColor.copy(alpha = 0.42f),
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Round)
                    )
                }
                VivoBrushType.NEON_GLOW -> {
                    drawPath(
                        path = wavePath,
                        color = accentColor.copy(alpha = 0.85f),
                        style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = wavePath,
                        color = Color.White,
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                VivoBrushType.MOSAIC_PIXEL -> {
                    val dots = listOf(
                        Offset(0.16f, 0.70f), Offset(0.24f, 0.52f), Offset(0.32f, 0.38f),
                        Offset(0.42f, 0.45f), Offset(0.50f, 0.65f), Offset(0.60f, 0.72f),
                        Offset(0.70f, 0.55f), Offset(0.80f, 0.35f), Offset(0.86f, 0.26f)
                    )
                    dots.forEachIndexed { idx, pt ->
                        drawCircle(
                            color = baseColor.copy(alpha = if (idx % 2 == 0) 0.9f else 0.55f),
                            radius = if (idx % 2 == 0) 2.2.dp.toPx() else 1.5.dp.toPx(),
                            center = Offset(w * pt.x, h * pt.y)
                        )
                    }
                }
                VivoBrushType.DASHED_PEN -> {
                    drawPath(
                        path = wavePath,
                        color = baseColor,
                        style = Stroke(
                            width = 4.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                        )
                    )
                }
                VivoBrushType.STRAIGHT_LINE -> {
                    drawLine(
                        color = baseColor,
                        start = Offset(w * 0.28f, h * 0.78f),
                        end = Offset(w * 0.72f, h * 0.22f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                VivoBrushType.ARROW_LINE -> {
                    val p0 = Offset(w * 0.24f, h * 0.76f)
                    val p1 = Offset(w * 0.76f, h * 0.24f)
                    val dx = p1.x - p0.x
                    val dy = p1.y - p0.y
                    val ang = kotlin.math.atan2(dy, dx)
                    val headLen = w * 0.28f
                    val tipBack = Offset(
                        p1.x - headLen * 0.65f * kotlin.math.cos(ang),
                        p1.y - headLen * 0.65f * kotlin.math.sin(ang)
                    )
                    drawLine(baseColor, p0, tipBack, strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                    val w1 = Offset(p1.x - headLen * kotlin.math.cos(ang - 0.54f), p1.y - headLen * kotlin.math.sin(ang - 0.54f))
                    val w2 = Offset(p1.x - headLen * kotlin.math.cos(ang + 0.54f), p1.y - headLen * kotlin.math.sin(ang + 0.54f))
                    val inner = Offset(p1.x - headLen * 0.72f * kotlin.math.cos(ang), p1.y - headLen * 0.72f * kotlin.math.sin(ang))
                    val arrowHead = Path().apply {
                        moveTo(p1.x, p1.y)
                        lineTo(w1.x, w1.y)
                        lineTo(inner.x, inner.y)
                        lineTo(w2.x, w2.y)
                        close()
                    }
                    drawPath(arrowHead, color = baseColor)
                }
                VivoBrushType.RECT_BOX -> {
                    drawRoundRect(
                        color = baseColor,
                        topLeft = Offset(w * 0.32f, h * 0.16f),
                        size = Size(w * 0.36f, h * 0.68f),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        style = Stroke(width = 2.8.dp.toPx())
                    )
                }
            }
        }
    }
}

/**
 * VIVO 琥珀黄空心圆环滑杆 (1000001513.jpg / 1000001514.jpg)
 */
@Composable
private fun VivoYellowRingSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    ui: EditorAdaptivePalette,
    modifier: Modifier = Modifier
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Box(
        modifier = modifier
            .height(32.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val v = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    currentOnValueChange(v)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val v = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    currentOnValueChange(v)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 12.dp.toPx()
            val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
            val cy = size.height * 0.5f
            val thumbX = pad + value.coerceIn(0f, 1f) * trackW

            drawLine(
                color = ui.divider,
                start = Offset(pad, cy),
                end = Offset(pad + trackW, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = ui.accentYellow,
                start = Offset(pad, cy),
                end = Offset(thumbX, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            // 琥珀黄外圈 + 深色内芯圆环手柄
            drawCircle(
                color = ui.accentYellow,
                radius = 9.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = ui.panelBg,
                radius = 4.5.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}

@Composable
private fun VivoColorCircle(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color(0xFFF5B400) else Color(0x558A8D98),
                shape = CircleShape
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "已选中",
                tint = if (color == Color.White || color == Color(0xFFFAD2B8) || color == Color(0xFFF5B400)) Color.Black else Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun VivoEyedropperButton(
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) Color(0xFFF5B400) else Color.White,
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .border(1.dp, Color(0x448A8D98), CircleShape)
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Colorize,
                contentDescription = "吸管取色",
                tint = Color.Black,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun VivoRainbowWheelButton(
    onClick: () -> Unit
) {
    Canvas(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .border(1.dp, Color(0x448A8D98), CircleShape)
            .clickable { onClick() }
    ) {
        val sweepColors = listOf(
            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
        )
        drawCircle(
            brush = androidx.compose.ui.graphics.Brush.sweepGradient(sweepColors),
            radius = size.minDimension * 0.5f
        )
        drawCircle(
            color = Color.White,
            radius = size.minDimension * 0.5f,
            style = Stroke(width = 1.5.dp.toPx())
        )
    }
}

@Composable
private fun VivoHueSliderBar(
    hue: Float,
    onHueChanged: (Float) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .height(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val h = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f) * 360f
                    onHueChanged(h)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val h = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f) * 360f
                    onHueChanged(h)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rainbow = (0..6).map { Color.hsv(it * 60f, 0.9f, 0.95f) }
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(rainbow),
                cornerRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
            )
            val tx = (hue / 360f).coerceIn(0f, 1f) * size.width
            drawCircle(
                color = Color.White,
                radius = size.height * 0.45f,
                center = Offset(tx, size.height * 0.5f),
                style = Stroke(width = 2.5.dp.toPx())
            )
        }
    }
}

/**
 * 安全计算箭头头部长度，避免起终点距离较短时 `dist * 0.48f < 28f` 触发 `coerceIn` 空区间崩溃。
 */
private fun computeSafeArrowHeadLen(baseW: Float, dist: Float): Float {
    val maxAllowed = (dist * 0.48f).coerceAtLeast(1f)
    val preferred = (baseW * 4.8f).coerceAtLeast(min(28f, maxAllowed))
    return preferred.coerceAtMost(maxAllowed)
}

/**
 * 在 Compose Canvas 上实时渲染 8 种 VIVO 涂鸦笔刷
 */
private fun DrawScope.drawVivoNormalizedStroke(
    stroke: NormalizedStroke,
    imgRect: Rect,
    sourceBitmap: Bitmap
) {
    val pts = stroke.points.map { pt ->
        Offset(imgRect.left + pt.x * imgRect.width, imgRect.top + pt.y * imgRect.height)
    }
    if (pts.size < 2) return
    val baseW = (stroke.strokeWidthRatio * min(imgRect.width, imgRect.height)).coerceAtLeast(2f)

    when (stroke.brushType) {
        VivoBrushType.SOLID_PEN -> {
            val path = buildSmoothPath(pts)
            drawPath(
                path = path,
                color = stroke.color,
                style = Stroke(width = baseW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        VivoBrushType.MARKER_PEN -> {
            val path = buildSmoothPath(pts)
            drawPath(
                path = path,
                color = stroke.color.copy(alpha = 0.44f),
                style = Stroke(width = baseW * 1.65f, cap = StrokeCap.Square, join = StrokeJoin.Round)
            )
        }
        VivoBrushType.NEON_GLOW -> {
            val path = buildSmoothPath(pts)
            drawPath(
                path = path,
                color = stroke.color.copy(alpha = 0.42f),
                style = Stroke(width = baseW * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = path,
                color = stroke.color,
                style = Stroke(width = baseW * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = path,
                color = Color.White,
                style = Stroke(width = baseW * 0.52f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        VivoBrushType.MOSAIC_PIXEL -> {
            // 真实马赛克方块采样渲染
            val blockPx = (baseW * 1.4f).coerceAtLeast(10f)
            val visited = HashSet<Long>()
            pts.forEach { p ->
                val gx = ((p.x - imgRect.left) / blockPx).toInt()
                val gy = ((p.y - imgRect.top) / blockPx).toInt()
                for (dx in -1..1) {
                    for (dy in -1..1) {
                        val cellX = gx + dx
                        val cellY = gy + dy
                        val key = (cellX.toLong() shl 32) or (cellY.toLong() and 0xFFFFFFFFL)
                        if (visited.add(key)) {
                            val rx = imgRect.left + cellX * blockPx
                            val ry = imgRect.top + cellY * blockPx
                            val nx = ((rx + blockPx * 0.5f - imgRect.left) / imgRect.width).coerceIn(0f, 0.999f)
                            val ny = ((ry + blockPx * 0.5f - imgRect.top) / imgRect.height).coerceIn(0f, 0.999f)
                            val bx = (nx * sourceBitmap.width).toInt().coerceIn(0, sourceBitmap.width - 1)
                            val by = (ny * sourceBitmap.height).toInt().coerceIn(0, sourceBitmap.height - 1)
                            val sampleCol = Color(sourceBitmap.getPixel(bx, by))
                            drawRect(
                                color = sampleCol,
                                topLeft = Offset(rx, ry),
                                size = Size(blockPx + 1f, blockPx + 1f)
                            )
                        }
                    }
                }
            }
        }
        VivoBrushType.DASHED_PEN -> {
            val path = buildSmoothPath(pts)
            drawPath(
                path = path,
                color = stroke.color,
                style = Stroke(
                    width = baseW,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(baseW * 2.4f, baseW * 1.8f), 0f)
                )
            )
        }
        VivoBrushType.STRAIGHT_LINE -> {
            drawLine(
                color = stroke.color,
                start = pts.first(),
                end = pts.last(),
                strokeWidth = baseW,
                cap = StrokeCap.Round
            )
        }
        VivoBrushType.ARROW_LINE -> {
            val start = pts.first()
            val end = pts.last()
            val dx = end.x - start.x
            val dy = end.y - start.y
            val dist = kotlin.math.hypot(dx, dy)
            if (dist >= 2f) {
                val angle = atan2(dy, dx)
                val headLen = computeSafeArrowHeadLen(baseW, dist)
                val shaftEnd = Offset(
                    end.x - headLen * 0.65f * cos(angle),
                    end.y - headLen * 0.65f * sin(angle)
                )
                drawLine(
                    color = stroke.color,
                    start = start,
                    end = shaftEnd,
                    strokeWidth = baseW,
                    cap = StrokeCap.Round
                )
                val wing1 = Offset(
                    end.x - headLen * cos(angle - 0.54f),
                    end.y - headLen * sin(angle - 0.54f)
                )
                val wing2 = Offset(
                    end.x - headLen * cos(angle + 0.54f),
                    end.y - headLen * sin(angle + 0.54f)
                )
                val innerBase = Offset(
                    end.x - headLen * 0.72f * cos(angle),
                    end.y - headLen * 0.72f * sin(angle)
                )
                val headPath = Path().apply {
                    moveTo(end.x, end.y)
                    lineTo(wing1.x, wing1.y)
                    lineTo(innerBase.x, innerBase.y)
                    lineTo(wing2.x, wing2.y)
                    close()
                }
                drawPath(headPath, color = stroke.color)
            }
        }
        VivoBrushType.RECT_BOX -> {
            val first = pts.first()
            val last = pts.last()
            drawRect(
                color = stroke.color,
                topLeft = Offset(min(first.x, last.x), min(first.y, last.y)),
                size = Size(abs(last.x - first.x), abs(last.y - first.y)),
                style = Stroke(width = baseW, join = StrokeJoin.Round)
            )
        }
    }
}

private fun buildSmoothPath(points: List<Offset>): Path {
    return Path().apply {
        if (points.isEmpty()) return@apply
        moveTo(points.first().x, points.first().y)
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            val midX = (prev.x + cur.x) * 0.5f
            val midY = (prev.y + cur.y) * 0.5f
            quadraticTo(prev.x, prev.y, midX, midY)
        }
        lineTo(points.last().x, points.last().y)
    }
}

/**
 * 在 Compose Canvas 上绘制文字图层及 VIVO 官方同款操控框（左上白底 `×` 删除、右上黄底 `❐` 复制、右下黄底 `↻` 旋转缩放，对标 1000001514.jpg）
 */
private fun DrawScope.drawVivoTextLayerOnComposeCanvas(
    layer: CanvasTextLayer,
    imgRect: Rect,
    showHandles: Boolean,
    accentColor: Color,
    density: Float
) {
    val cx = imgRect.left + layer.centerX * imgRect.width
    val cy = imgRect.top + layer.centerY * imgRect.height
    val baseTextPx = (min(imgRect.width, imgRect.height) * 0.055f * layer.scale).coerceIn(14f * density, 96f * density)

    drawContext.canvas.nativeCanvas.apply {
        save()
        translate(cx, cy)
        rotate(layer.rotationDeg)

        val lines = layer.text.split('\n').ifEmpty { listOf("点击输入文字") }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = layer.textColor.copy(alpha = layer.textAlpha).toArgb()
            textSize = baseTextPx
            typeface = Typeface.DEFAULT_BOLD
            textAlign = when (layer.alignment) {
                TextAlignOption.LEFT -> Paint.Align.LEFT
                TextAlignOption.CENTER -> Paint.Align.CENTER
                TextAlignOption.RIGHT -> Paint.Align.RIGHT
            }
            if (layer.shadowColor != null) {
                setShadowLayer(
                    baseTextPx * layer.shadowRadiusRatio,
                    baseTextPx * 0.04f,
                    baseTextPx * 0.04f,
                    layer.shadowColor.toArgb()
                )
            }
        }

        val maxLineW = lines.maxOfOrNull { fillPaint.measureText(it) }?.coerceAtLeast(baseTextPx * 2f) ?: (baseTextPx * 4f)
        val lineHeight = baseTextPx * 1.28f
        val totalH = lineHeight * lines.size
        val padX = max(18f * density, baseTextPx * 0.45f)
        val padY = max(12f * density, baseTextPx * 0.35f)
        val halfW = maxLineW * 0.5f + padX
        val halfH = totalH * 0.5f + padY

        // 背景胶囊
        if (layer.bgColor != null) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = layer.bgColor.copy(alpha = layer.bgAlpha).toArgb()
                style = Paint.Style.FILL
            }
            drawRoundRect(
                RectF(-halfW, -halfH, halfW, halfH),
                10f * density,
                10f * density,
                bgPaint
            )
        }

        // 描边与文字填充
        val startY = -totalH * 0.5f + baseTextPx * 0.88f
        val textX = when (layer.alignment) {
            TextAlignOption.LEFT -> -maxLineW * 0.5f
            TextAlignOption.CENTER -> 0f
            TextAlignOption.RIGHT -> maxLineW * 0.5f
        }

        lines.forEachIndexed { i, line ->
            val y = startY + i * lineHeight
            if (layer.strokeColor != null) {
                val strokePaint = Paint(fillPaint).apply {
                    color = layer.strokeColor.copy(alpha = layer.textAlpha).toArgb()
                    style = Paint.Style.STROKE
                    strokeWidth = baseTextPx * layer.strokeWidthRatio
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                    clearShadowLayer()
                }
                drawText(line, textX, y, strokePaint)
            }
            drawText(line, textX, y, fillPaint)
        }

        // VIVO 选中操控外框 + 3 个圆角控制手柄 (1000001514.jpg)
        if (showHandles) {
            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 1.6f * density
            }
            drawRect(-halfW, -halfH, halfW, halfH, framePaint)

            val btnR = 12.5f * density
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 2f * density
                strokeCap = Paint.Cap.ROUND
            }

            // 1. 左上角白底 × 删除圆钮
            val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = Paint.Style.FILL
            }
            drawCircle(-halfW, -halfH, btnR, whiteFill)
            val dCross = 4.2f * density
            drawLine(-halfW - dCross, -halfH - dCross, -halfW + dCross, -halfH + dCross, iconPaint)
            drawLine(-halfW + dCross, -halfH - dCross, -halfW - dCross, -halfH + dCross, iconPaint)

            // 2. 右上角琥珀黄 ❐ 复制圆钮
            val yellowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor.toArgb()
                style = Paint.Style.FILL
            }
            drawCircle(halfW, -halfH, btnR, yellowFill)
            val sq = 4.2f * density
            drawRect(halfW - sq - 1.5f * density, -halfH - sq - 1.5f * density, halfW + sq - 1.5f * density, -halfH + sq - 1.5f * density, iconPaint)
            drawRect(halfW - sq + 2f * density, -halfH - sq + 2f * density, halfW + sq + 2f * density, -halfH + sq + 2f * density, iconPaint)

            // 3. 右下角琥珀黄 ↻ 旋转缩放圆钮
            drawCircle(halfW, halfH, btnR, yellowFill)
            val arcR = 5.2f * density
            drawArc(
                RectF(halfW - arcR, halfH - arcR, halfW + arcR, halfH + arcR),
                -35f,
                250f,
                false,
                iconPaint
            )
        }

        restore()
    }
}

/**
 * 命中测试文字图层操控框及左上删除 `DELETE` / 右上复制 `COPY` / 右下旋转缩放 `ROTATE_SCALE` / 框内平移点击 `BODY`
 */
private fun hitTestTextLayerButtons(
    tap: Offset,
    imgRect: Rect,
    layers: List<CanvasTextLayer>,
    selectedId: Long?,
    density: Float
): Pair<CanvasTextLayer, String>? {
    val ordered = layers.sortedByDescending { if (it.id == selectedId) 1 else 0 }
    val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    for (layer in ordered) {
        val cx = imgRect.left + layer.centerX * imgRect.width
        val cy = imgRect.top + layer.centerY * imgRect.height
        val baseTextPx = (min(imgRect.width, imgRect.height) * 0.055f * layer.scale).coerceIn(14f * density, 96f * density)
        measurePaint.textSize = baseTextPx
        val lines = layer.text.split('\n').ifEmpty { listOf("点击输入文字") }
        val maxLineW = lines.maxOfOrNull { measurePaint.measureText(it) }?.coerceAtLeast(baseTextPx * 2f) ?: (baseTextPx * 4f)
        val totalH = baseTextPx * 1.28f * lines.size
        val halfW = maxLineW * 0.5f + max(18f * density, baseTextPx * 0.45f)
        val halfH = totalH * 0.5f + max(12f * density, baseTextPx * 0.35f)

        // 将触摸点逆旋转到文字框局部坐标系
        val rad = -layer.rotationDeg * PI.toFloat() / 180f
        val dx = tap.x - cx
        val dy = tap.y - cy
        val lx = dx * cos(rad) - dy * sin(rad)
        val ly = dx * sin(rad) + dy * cos(rad)
        val hitR = 22f * density

        if (layer.id == selectedId) {
            if (hypot(lx - (-halfW), ly - (-halfH)) <= hitR) return layer to "DELETE"
            if (hypot(lx - halfW, ly - (-halfH)) <= hitR) return layer to "COPY"
            if (hypot(lx - halfW, ly - halfH) <= hitR) return layer to "ROTATE_SCALE"
        }
        if (lx in (-halfW - 10f * density)..(halfW + 10f * density) &&
            ly in (-halfH - 10f * density)..(halfH + 10f * density)
        ) {
            return layer to "BODY"
        }
    }
    return null
}

/**
 * 真实橡皮擦算法：
 * - 对于自由曲线笔刷（实心笔、荧光笔、霓虹笔、马赛克、虚线），支持按擦除半径精准切分/擦除触碰到的轨迹段；
 * - 对于几何图形（直线、箭头、矩形框），触碰到边线或端点时整条擦除。
 */
private fun eraseNormalizedStrokesAt(
    strokes: MutableList<NormalizedStroke>,
    normTouch: Offset,
    normRadius: Float
) {
    val updated = ArrayList<NormalizedStroke>(strokes.size)
    var changed = false

    for (s in strokes) {
        val isGeometric = s.brushType == VivoBrushType.STRAIGHT_LINE ||
            s.brushType == VivoBrushType.ARROW_LINE ||
            s.brushType == VivoBrushType.RECT_BOX

        if (isGeometric && s.points.size >= 2) {
            val p0 = s.points.first()
            val p1 = s.points.last()
            val hit = if (s.brushType == VivoBrushType.RECT_BOX) {
                val minX = min(p0.x, p1.x)
                val maxX = max(p0.x, p1.x)
                val minY = min(p0.y, p1.y)
                val maxY = max(p0.y, p1.y)
                val nearH = (normTouch.x in (minX - normRadius)..(maxX + normRadius)) &&
                    (abs(normTouch.y - minY) <= normRadius || abs(normTouch.y - maxY) <= normRadius)
                val nearV = (normTouch.y in (minY - normRadius)..(maxY + normRadius)) &&
                    (abs(normTouch.x - minX) <= normRadius || abs(normTouch.x - maxX) <= normRadius)
                nearH || nearV
            } else {
                distancePointToSegment(normTouch, p0, p1) <= normRadius + s.strokeWidthRatio * 0.5f
            }
            if (hit) {
                changed = true
            } else {
                updated.add(s)
            }
        } else {
            // 自由画笔：切分被橡皮擦扫过的点，保留未被擦除的连续子段
            var currentSegment = ArrayList<Offset>()
            var strokeModified = false
            for (pt in s.points) {
                if (hypot(pt.x - normTouch.x, pt.y - normTouch.y) <= normRadius + s.strokeWidthRatio * 0.5f) {
                    strokeModified = true
                    if (currentSegment.size >= 2) {
                        updated.add(s.copy(id = System.nanoTime(), points = currentSegment))
                    }
                    currentSegment = ArrayList()
                } else {
                    currentSegment.add(pt)
                }
            }
            if (strokeModified) {
                changed = true
                if (currentSegment.size >= 2) {
                    updated.add(s.copy(id = System.nanoTime(), points = currentSegment))
                }
            } else {
                updated.add(s)
            }
        }
    }

    if (changed) {
        strokes.clear()
        strokes.addAll(updated)
    }
}

private fun distancePointToSegment(p: Offset, a: Offset, b: Offset): Float {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val lenSq = vx * vx + vy * vy
    if (lenSq <= 1e-7f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * vx + (p.y - a.y) * vy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * vx
    val projY = a.y + t * vy
    return hypot(p.x - projX, p.y - projY)
}

private fun remapStrokesForCropAndMirror(
    strokes: List<NormalizedStroke>,
    isMirrored: Boolean,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float
): List<NormalizedStroke> {
    val cw = (cropRight - cropLeft).coerceAtLeast(0.05f)
    val ch = (cropBottom - cropTop).coerceAtLeast(0.05f)
    return strokes.mapNotNull { s ->
        val mappedPts = s.points.map { pt ->
            val mx = if (isMirrored) 1f - pt.x else pt.x
            Offset((mx - cropLeft) / cw, (pt.y - cropTop) / ch)
        }.filter { it.x in -0.2f..1.2f && it.y in -0.2f..1.2f }
        if (mappedPts.size >= 2) s.copy(points = mappedPts) else null
    }
}

private fun remapTextLayersForCropAndMirror(
    layers: List<CanvasTextLayer>,
    isMirrored: Boolean,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float
): List<CanvasTextLayer> {
    val cw = (cropRight - cropLeft).coerceAtLeast(0.05f)
    val ch = (cropBottom - cropTop).coerceAtLeast(0.05f)
    return layers.mapNotNull { t ->
        val mx = if (isMirrored) 1f - t.centerX else t.centerX
        val nx = (mx - cropLeft) / cw
        val ny = (t.centerY - cropTop) / ch
        if (nx in 0f..1f && ny in 0f..1f) {
            t.copy(centerX = nx, centerY = ny)
        } else null
    }
}

private fun decodeEditableBitmapSafely(file: File): Bitmap? {
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val maxDim = max(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxDim / sample > 2560) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }.getOrNull()
}

private fun rotateBitmap90CW(src: Bitmap): Bitmap = runCatching {
    val matrix = Matrix().apply { postRotate(90f) }
    Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}.getOrDefault(src)

private fun applyRotateMirrorAndCrop(
    source: Bitmap,
    fineRotationDeg: Float,
    isMirrored: Boolean,
    normLeft: Float,
    normTop: Float,
    normRight: Float,
    normBottom: Float
): Bitmap? {
    return runCatching {
        val outW = ((normRight - normLeft) * source.width).roundToInt().coerceIn(1, source.width.coerceAtLeast(1))
        val outH = ((normBottom - normTop) * source.height).roundToInt().coerceIn(1, source.height.coerceAtLeast(1))
        if (!isMirrored && abs(fineRotationDeg) <= 0.05f &&
            normLeft <= 0.001f && normTop <= 0.001f && normRight >= 0.999f && normBottom >= 0.999f
        ) {
            return source
        }
        val cropCenterPxX = (normLeft + normRight) * 0.5f * source.width
        val cropCenterPxY = (normTop + normBottom) * 0.5f * source.height
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(result)
        canvas.translate(outW * 0.5f, outH * 0.5f)
        if (isMirrored) {
            canvas.scale(-1f, 1f)
        }
        if (abs(fineRotationDeg) > 0.05f) {
            canvas.rotate(fineRotationDeg)
        }
        canvas.translate(-cropCenterPxX, -cropCenterPxY)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        result
    }.getOrNull()
}

/**
 * 将底图 + 全部 8 类涂鸦笔刷 + 全部文字图层（含描边、阴影、背景胶囊、对齐、旋转缩放）高保真合成并落盘保存
 */
private fun renderFinalCompositeToFile(
    context: Context,
    source: Bitmap,
    strokes: List<NormalizedStroke>,
    textLayers: List<CanvasTextLayer>,
    outputFile: File
): Boolean {
    return runCatching {
        val outW = source.width.coerceAtLeast(1)
        val outH = source.height.coerceAtLeast(1)
        val minSide = min(outW, outH).toFloat()
        val resultBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(resultBmp)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))

        // 1. 合成全部涂鸦笔画
        for (s in strokes) {
            val pts = s.points.map { Offset(it.x * outW, it.y * outH) }
            if (pts.size < 2) continue
            val baseW = (s.strokeWidthRatio * minSide).coerceAtLeast(2f)

            val androidPath = AndroidPath().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    quadTo(prev.x, prev.y, (prev.x + cur.x) * 0.5f, (prev.y + cur.y) * 0.5f)
                }
                lineTo(pts.last().x, pts.last().y)
            }

            when (s.brushType) {
                VivoBrushType.SOLID_PEN -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.toArgb()
                        strokeWidth = baseW
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    canvas.drawPath(androidPath, p)
                }
                VivoBrushType.MARKER_PEN -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.copy(alpha = 0.44f).toArgb()
                        strokeWidth = baseW * 1.65f
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.SQUARE
                        strokeJoin = Paint.Join.ROUND
                    }
                    canvas.drawPath(androidPath, p)
                }
                VivoBrushType.NEON_GLOW -> {
                    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.toArgb()
                        strokeWidth = baseW * 1.9f
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        maskFilter = BlurMaskFilter((baseW * 0.8f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
                    }
                    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE
                        strokeWidth = baseW * 0.55f
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    canvas.drawPath(androidPath, glowPaint)
                    canvas.drawPath(androidPath, corePaint)
                }
                VivoBrushType.MOSAIC_PIXEL -> {
                    val blockPx = (baseW * 1.4f).coerceAtLeast(10f)
                    val visited = HashSet<Long>()
                    val blockPaint = Paint()
                    pts.forEach { pt ->
                        val gx = (pt.x / blockPx).toInt()
                        val gy = (pt.y / blockPx).toInt()
                        for (dx in -1..1) {
                            for (dy in -1..1) {
                                val cx = gx + dx
                                val cy = gy + dy
                                val key = (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)
                                if (visited.add(key)) {
                                    val rx = cx * blockPx
                                    val ry = cy * blockPx
                                    val bx = (rx + blockPx * 0.5f).toInt().coerceIn(0, outW - 1)
                                    val by = (ry + blockPx * 0.5f).toInt().coerceIn(0, outH - 1)
                                    blockPaint.color = source.getPixel(bx, by)
                                    canvas.drawRect(rx, ry, rx + blockPx + 1f, ry + blockPx + 1f, blockPaint)
                                }
                            }
                        }
                    }
                }
                VivoBrushType.DASHED_PEN -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.toArgb()
                        strokeWidth = baseW
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        pathEffect = DashPathEffect(floatArrayOf(baseW * 2.4f, baseW * 1.8f), 0f)
                    }
                    canvas.drawPath(androidPath, p)
                }
                VivoBrushType.STRAIGHT_LINE -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.toArgb()
                        strokeWidth = baseW
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawLine(pts.first().x, pts.first().y, pts.last().x, pts.last().y, p)
                }
                VivoBrushType.ARROW_LINE -> {
                    val start = pts.first()
                    val end = pts.last()
                    val dx = end.x - start.x
                    val dy = end.y - start.y
                    val dist = kotlin.math.hypot(dx, dy)
                    if (dist >= 2f) {
                        val angle = atan2(dy, dx)
                        val headLen = computeSafeArrowHeadLen(baseW, dist)
                        val shaftEndX = end.x - headLen * 0.65f * cos(angle)
                        val shaftEndY = end.y - headLen * 0.65f * sin(angle)
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = s.color.toArgb()
                            strokeWidth = baseW
                            style = Paint.Style.STROKE
                            strokeCap = Paint.Cap.ROUND
                        }
                        canvas.drawLine(start.x, start.y, shaftEndX, shaftEndY, p)
                        val headPath = AndroidPath().apply {
                            moveTo(end.x, end.y)
                            lineTo(end.x - headLen * cos(angle - 0.54f), end.y - headLen * sin(angle - 0.54f))
                            lineTo(end.x - headLen * 0.72f * cos(angle), end.y - headLen * 0.72f * sin(angle))
                            lineTo(end.x - headLen * cos(angle + 0.54f), end.y - headLen * sin(angle + 0.54f))
                            close()
                        }
                        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = s.color.toArgb()
                            style = Paint.Style.FILL
                        }
                        canvas.drawPath(headPath, fillP)
                    }
                }
                VivoBrushType.RECT_BOX -> {
                    val p0 = pts.first()
                    val p1 = pts.last()
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = s.color.toArgb()
                        strokeWidth = baseW
                        style = Paint.Style.STROKE
                        strokeJoin = Paint.Join.ROUND
                    }
                    canvas.drawRect(
                        min(p0.x, p1.x),
                        min(p0.y, p1.y),
                        max(p0.x, p1.x),
                        max(p0.y, p1.y),
                        p
                    )
                }
            }
        }

        // 2. 合成全部文字图层
        for (layer in textLayers) {
            val cx = layer.centerX * outW
            val cy = layer.centerY * outH
            val baseTextPx = (minSide * 0.055f * layer.scale).coerceAtLeast(16f)
            val lines = layer.text.split('\n').ifEmpty { listOf("点击输入文字") }

            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(layer.rotationDeg)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = layer.textColor.copy(alpha = layer.textAlpha).toArgb()
                textSize = baseTextPx
                typeface = Typeface.DEFAULT_BOLD
                textAlign = when (layer.alignment) {
                    TextAlignOption.LEFT -> Paint.Align.LEFT
                    TextAlignOption.CENTER -> Paint.Align.CENTER
                    TextAlignOption.RIGHT -> Paint.Align.RIGHT
                }
                if (layer.shadowColor != null) {
                    setShadowLayer(
                        baseTextPx * layer.shadowRadiusRatio,
                        baseTextPx * 0.04f,
                        baseTextPx * 0.04f,
                        layer.shadowColor.toArgb()
                    )
                }
            }

            val maxLineW = lines.maxOfOrNull { fillPaint.measureText(it) }?.coerceAtLeast(baseTextPx * 2f) ?: (baseTextPx * 4f)
            val lineHeight = baseTextPx * 1.28f
            val totalH = lineHeight * lines.size
            val padX = baseTextPx * 0.45f
            val padY = baseTextPx * 0.35f
            val halfW = maxLineW * 0.5f + padX
            val halfH = totalH * 0.5f + padY

            if (layer.bgColor != null) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = layer.bgColor.copy(alpha = layer.bgAlpha).toArgb()
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(
                    RectF(-halfW, -halfH, halfW, halfH),
                    baseTextPx * 0.28f,
                    baseTextPx * 0.28f,
                    bgPaint
                )
            }

            val startY = -totalH * 0.5f + baseTextPx * 0.88f
            val textX = when (layer.alignment) {
                TextAlignOption.LEFT -> -maxLineW * 0.5f
                TextAlignOption.CENTER -> 0f
                TextAlignOption.RIGHT -> maxLineW * 0.5f
            }

            lines.forEachIndexed { idx, line ->
                val y = startY + idx * lineHeight
                if (layer.strokeColor != null) {
                    val strokePaint = Paint(fillPaint).apply {
                        color = layer.strokeColor.copy(alpha = layer.textAlpha).toArgb()
                        style = Paint.Style.STROKE
                        strokeWidth = baseTextPx * layer.strokeWidthRatio
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                        clearShadowLayer()
                    }
                    canvas.drawText(line, textX, y, strokePaint)
                }
                canvas.drawText(line, textX, y, fillPaint)
            }

            canvas.restore()
        }

        // 3. 先写入应用缓存临时文件再原子落盘（若目标路径受限则自动走提权复制兜底）
        val fmt = if (outputFile.extension.equals("png", ignoreCase = true)) {
            Bitmap.CompressFormat.PNG
        } else {
            Bitmap.CompressFormat.JPEG
        }
        val tempFile = File(context.cacheDir, "editor_save_tmp_${System.currentTimeMillis()}.${outputFile.extension.ifEmpty { "jpg" }}")
        FileOutputStream(tempFile).use { fos ->
            resultBmp.compress(fmt, 96, fos)
            fos.flush()
            runCatching { fos.fd.sync() }
        }

        val directWriteOk = runCatching {
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { outFos ->
                tempFile.inputStream().use { input ->
                    input.copyTo(outFos)
                }
                outFos.flush()
                runCatching { outFos.fd.sync() }
            }
            outputFile.exists() && outputFile.length() > 0L
        }.getOrDefault(false)

        val finalOk = if (directWriteOk) {
            true
        } else {
            NioPrivilegeArchiveProvider.privilegedCopy(tempFile.absolutePath, outputFile.absolutePath)
        }
        runCatching { tempFile.delete() }
        finalOk
    }.getOrDefault(false)
}

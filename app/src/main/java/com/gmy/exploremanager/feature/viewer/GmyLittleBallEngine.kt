package com.gmy.exploremanager.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.PixelFormat
import android.graphics.RectF as AndroidRectF
import android.graphics.Typeface as AndroidTypeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LittleBallMediaKind {
    MUSIC,
    VIDEO,
    DOCUMENT
}

enum class DesktopVectorIconKind {
    PLAY,
    PAUSE,
    SKIP_PREV,
    SKIP_NEXT,
    FULLSCREEN,
    HEADPHONES,
    CLOSE,
    VOLUME_OFF,
    VOLUME_ON,
    RESIZE
}

/**
 * 为桌面悬浮球与桌面视频小窗生成纯矢量白线/白面图标，彻底避免 Android 系统将 Unicode `⏸ / 🎧` 渲染成橙色或彩色 emoji！
 */
internal fun createCrispDesktopIconBitmap(
    context: Context,
    kind: DesktopVectorIconKind,
    sizeDp: Float = 24f,
    tintArgb: Int = android.graphics.Color.WHITE
): Bitmap {
    val dm = context.resources.displayMetrics
    val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, sizeDp, dm).roundToInt().coerceAtLeast(24)
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bmp)
    val w = px.toFloat()
    val h = px.toFloat()

    val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = tintArgb
        style = AndroidPaint.Style.FILL
    }
    val strokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = tintArgb
        style = AndroidPaint.Style.STROKE
        strokeWidth = w * 0.095f
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    when (kind) {
        DesktopVectorIconKind.PLAY -> {
            val path = android.graphics.Path().apply {
                moveTo(w * 0.30f, h * 0.20f)
                lineTo(w * 0.78f, h * 0.50f)
                lineTo(w * 0.30f, h * 0.80f)
                close()
            }
            c.drawPath(path, fillPaint)
        }
        DesktopVectorIconKind.PAUSE -> {
            val r = w * 0.05f
            c.drawRoundRect(AndroidRectF(w * 0.27f, h * 0.21f, w * 0.43f, h * 0.79f), r, r, fillPaint)
            c.drawRoundRect(AndroidRectF(w * 0.57f, h * 0.21f, w * 0.73f, h * 0.79f), r, r, fillPaint)
        }
        DesktopVectorIconKind.SKIP_PREV -> {
            val r = w * 0.03f
            c.drawRoundRect(AndroidRectF(w * 0.22f, h * 0.24f, w * 0.31f, h * 0.76f), r, r, fillPaint)
            val path = android.graphics.Path().apply {
                moveTo(w * 0.76f, h * 0.24f)
                lineTo(w * 0.36f, h * 0.50f)
                lineTo(w * 0.76f, h * 0.76f)
                close()
            }
            c.drawPath(path, fillPaint)
        }
        DesktopVectorIconKind.SKIP_NEXT -> {
            val path = android.graphics.Path().apply {
                moveTo(w * 0.24f, h * 0.24f)
                lineTo(w * 0.64f, h * 0.50f)
                lineTo(w * 0.24f, h * 0.76f)
                close()
            }
            c.drawPath(path, fillPaint)
            val r = w * 0.03f
            c.drawRoundRect(AndroidRectF(w * 0.69f, h * 0.24f, w * 0.78f, h * 0.76f), r, r, fillPaint)
        }
        DesktopVectorIconKind.FULLSCREEN -> {
            val p = strokePaint
            // Top-left
            c.drawLine(w * 0.20f, h * 0.36f, w * 0.20f, h * 0.20f, p)
            c.drawLine(w * 0.20f, h * 0.20f, w * 0.36f, h * 0.20f, p)
            // Top-right
            c.drawLine(w * 0.64f, h * 0.20f, w * 0.80f, h * 0.20f, p)
            c.drawLine(w * 0.80f, h * 0.20f, w * 0.80f, h * 0.36f, p)
            // Bottom-left
            c.drawLine(w * 0.20f, h * 0.64f, w * 0.20f, h * 0.80f, p)
            c.drawLine(w * 0.20f, h * 0.80f, w * 0.36f, h * 0.80f, p)
            // Bottom-right
            c.drawLine(w * 0.64f, h * 0.80f, w * 0.80f, h * 0.80f, p)
            c.drawLine(w * 0.80f, h * 0.80f, w * 0.80f, h * 0.64f, p)
        }
        DesktopVectorIconKind.HEADPHONES -> {
            val arcRect = AndroidRectF(w * 0.20f, h * 0.19f, w * 0.80f, h * 0.81f)
            c.drawArc(arcRect, 180f, 180f, false, strokePaint)
            val rad = w * 0.08f
            c.drawRoundRect(AndroidRectF(w * 0.16f, h * 0.49f, w * 0.34f, h * 0.81f), rad, rad, fillPaint)
            c.drawRoundRect(AndroidRectF(w * 0.66f, h * 0.49f, w * 0.84f, h * 0.81f), rad, rad, fillPaint)
        }
        DesktopVectorIconKind.CLOSE -> {
            c.drawLine(w * 0.25f, h * 0.25f, w * 0.75f, h * 0.75f, strokePaint)
            c.drawLine(w * 0.75f, h * 0.25f, w * 0.25f, h * 0.75f, strokePaint)
        }
        DesktopVectorIconKind.VOLUME_OFF -> {
            val body = android.graphics.Path().apply {
                moveTo(w * 0.18f, h * 0.38f)
                lineTo(w * 0.35f, h * 0.38f)
                lineTo(w * 0.56f, h * 0.20f)
                lineTo(w * 0.56f, h * 0.80f)
                lineTo(w * 0.35f, h * 0.62f)
                lineTo(w * 0.18f, h * 0.62f)
                close()
            }
            c.drawPath(body, fillPaint)
            c.drawLine(w * 0.66f, h * 0.37f, w * 0.85f, h * 0.63f, strokePaint)
            c.drawLine(w * 0.85f, h * 0.37f, w * 0.66f, h * 0.63f, strokePaint)
        }
        DesktopVectorIconKind.VOLUME_ON -> {
            val body = android.graphics.Path().apply {
                moveTo(w * 0.18f, h * 0.38f)
                lineTo(w * 0.35f, h * 0.38f)
                lineTo(w * 0.56f, h * 0.20f)
                lineTo(w * 0.56f, h * 0.80f)
                lineTo(w * 0.35f, h * 0.62f)
                lineTo(w * 0.18f, h * 0.62f)
                close()
            }
            c.drawPath(body, fillPaint)
            val arc1 = AndroidRectF(w * 0.48f, h * 0.32f, w * 0.76f, h * 0.68f)
            c.drawArc(arc1, -55f, 110f, false, strokePaint)
            val arc2 = AndroidRectF(w * 0.52f, h * 0.21f, w * 0.88f, h * 0.79f)
            c.drawArc(arc2, -60f, 120f, false, strokePaint)
        }
        DesktopVectorIconKind.RESIZE -> {
            val p = strokePaint
            c.drawLine(w * 0.26f, h * 0.74f, w * 0.74f, h * 0.26f, p)
            c.drawLine(w * 0.50f, h * 0.26f, w * 0.74f, h * 0.26f, p)
            c.drawLine(w * 0.74f, h * 0.26f, w * 0.74f, h * 0.50f, p)
            c.drawLine(w * 0.26f, h * 0.50f, w * 0.26f, h * 0.74f, p)
            c.drawLine(w * 0.26f, h * 0.74f, w * 0.50f, h * 0.74f, p)
        }
    }
    return bmp
}

data class LittleBallVisualSpec(
    val badgeText: String,
    val accentColor: Color,
    val accentArgb: Int,
    val isPlayableMedia: Boolean
)

/**
 * 统一「小小模式」配色规范（应用内与桌面端 100% 一致）：
 * - 音乐 / MP4：橙色 (#F59E0B)
 * - PDF：红色 (#EF4444)
 * - Word / TXT / MD 等文档：蓝色 (#3B82F6)
 */
fun resolveLittleBallVisualSpec(
    kind: LittleBallMediaKind,
    rawExt: String
): LittleBallVisualSpec {
    val ext = rawExt.lowercase()
    return when {
        kind == LittleBallMediaKind.MUSIC -> LittleBallVisualSpec(
            badgeText = "音乐",
            accentColor = Color(0xFFF59E0B),
            accentArgb = 0xFFF59E0B.toInt(),
            isPlayableMedia = true
        )
        kind == LittleBallMediaKind.VIDEO || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "flv", "ts", "m4v") -> LittleBallVisualSpec(
            badgeText = "MP4",
            accentColor = Color(0xFFF59E0B),
            accentArgb = 0xFFF59E0B.toInt(),
            isPlayableMedia = true
        )
        ext == "pdf" -> LittleBallVisualSpec(
            badgeText = "PDF",
            accentColor = Color(0xFFEF4444),
            accentArgb = 0xFFEF4444.toInt(),
            isPlayableMedia = false
        )
        ext in setOf("doc", "docx") -> LittleBallVisualSpec(
            badgeText = "DOC",
            accentColor = Color(0xFF3B82F6),
            accentArgb = 0xFF3B82F6.toInt(),
            isPlayableMedia = false
        )
        ext in setOf("xls", "xlsx", "csv") -> LittleBallVisualSpec(
            badgeText = "XLS",
            accentColor = Color(0xFF10B981),
            accentArgb = 0xFF10B981.toInt(),
            isPlayableMedia = false
        )
        ext in setOf("ppt", "pptx") -> LittleBallVisualSpec(
            badgeText = "PPT",
            accentColor = Color(0xFFF97316),
            accentArgb = 0xFFF97316.toInt(),
            isPlayableMedia = false
        )
        else -> LittleBallVisualSpec(
            badgeText = ext.take(3).uppercase().ifBlank { "TXT" },
            accentColor = Color(0xFF3B82F6),
            accentArgb = 0xFF3B82F6.toInt(),
            isPlayableMedia = false
        )
    }
}

internal data class LittleBallWheelSectorSpec(
    val actionIndex: Int, // 0: 往上关闭, 1: 往侧向恢复小窗/底栏, 2: 往下全屏
    val label: String,
    val startAngle: Float,
    val sweepAngle: Float,
    val bgColor: Color,
    val activeBgColor: Color,
    val accentColor: Color
)

/**
 * 无空隙同心三圆弧轮滑盘（内缘 26dp 紧贴圆球外缘，三段 72° 连续无缝拼接，通透毛玻璃透明度）。
 */
internal fun littleBallWheelSectors(
    dockLeft: Boolean,
    sideActionLabel: String,
    accentColor: Color
): List<LittleBallWheelSectorSpec> {
    val idleGlass = Color(0xFF121620).copy(alpha = 0.44f)
    return if (dockLeft) {
        listOf(
            LittleBallWheelSectorSpec(0, "关闭", -108f, 72f, idleGlass, Color(0xFFE53935).copy(alpha = 0.68f), Color(0xFFFF8A80)),
            LittleBallWheelSectorSpec(1, sideActionLabel, -36f, 72f, idleGlass, accentColor.copy(alpha = 0.68f), accentColor),
            LittleBallWheelSectorSpec(2, "全屏", 36f, 72f, idleGlass, Color(0xFF2563EB).copy(alpha = 0.68f), Color(0xFF93C5FD))
        )
    } else {
        listOf(
            LittleBallWheelSectorSpec(0, "关闭", 216f, 72f, idleGlass, Color(0xFFE53935).copy(alpha = 0.68f), Color(0xFFFF8A80)),
            LittleBallWheelSectorSpec(1, sideActionLabel, 144f, 72f, idleGlass, accentColor.copy(alpha = 0.68f), accentColor),
            LittleBallWheelSectorSpec(2, "全屏", 72f, 72f, idleGlass, Color(0xFF2563EB).copy(alpha = 0.68f), Color(0xFF93C5FD))
        )
    }
}

internal fun hitTestLittleBallWheelSector(
    dx: Float,
    dy: Float,
    dist: Float,
    innerRadiusPx: Float,
    outerRadiusPx: Float,
    dockLeft: Boolean,
    sideActionLabel: String,
    accentColor: Color
): Int {
    if (dist < innerRadiusPx || dist > outerRadiusPx) return -1
    var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    if (!dockLeft && angle < 0f) angle += 360f
    littleBallWheelSectors(dockLeft, sideActionLabel, accentColor).forEach { spec ->
        val mid = spec.startAngle + spec.sweepAngle * 0.5f
        val half = spec.sweepAngle * 0.5f + 1.5f
        if (abs(angle - mid) <= half) {
            return spec.actionIndex
        }
    }
    return -1
}

/**
 * 统一应用内「小小模式」悬浮组件：
 * - 音乐 / 视频 / PDF / Word 全部共用一套圆形球体 + 无缝通透三圆弧轮滑盘 + 5 秒无操作自动贴边收成彩色「小小线」；
 * - 「小小线」状态：第 1 次点击亮起；连续点击拉出圆球；长按直接拉出圆球并展开轮滑盘！
 */
@Composable
fun GmyInAppLittleBall(
    kind: LittleBallMediaKind,
    fileExt: String,
    screenWidthPx: Float,
    screenHeightPx: Float,
    dockLeft: Boolean,
    yFraction: Float,
    sideActionLabel: String,
    isPlaying: Boolean = false,
    coverBitmap: Bitmap? = null,
    onDockChanged: (Boolean, Float) -> Unit,
    onTapBall: () -> Unit,
    onCloseAction: () -> Unit,
    onRestoreSideAction: () -> Unit,
    onFullscreenAction: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val spec = remember(kind, fileExt) { resolveLittleBallVisualSpec(kind, fileExt) }

    val ballSizeDp = 52.dp
    val ballSizePx = with(density) { ballSizeDp.toPx() }
    val marginPx = with(density) { 10.dp.toPx() }
    val safeW = screenWidthPx.coerceAtLeast(360f)
    val safeH = screenHeightPx.coerceAtLeast(640f)
    val minY = with(density) { 84.dp.toPx() }
    val maxY = (safeH - ballSizePx - with(density) { 105.dp.toPx() }).coerceAtLeast(minY + 40f)
    val leftEdgeX = marginPx
    val rightEdgeX = (safeW - ballSizePx - marginPx).coerceAtLeast(leftEdgeX + 20f)

    var isBallDragging by remember { mutableStateOf(false) }
    var isLineCollapsed by remember { mutableStateOf(false) }
    var isLineLit by remember { mutableStateOf(false) }
    var showWheel by remember { mutableStateOf(false) }
    var hoveredWheelArc by remember { mutableIntStateOf(-1) }
    var lastInteractionNonce by remember { mutableIntStateOf(0) }
    var lastLineTapMs by remember { mutableLongStateOf(0L) }

    var ballOffsetX by remember(dockLeft, safeW) {
        mutableFloatStateOf(if (dockLeft) leftEdgeX else rightEdgeX)
    }
    var ballOffsetY by remember(safeH) {
        mutableFloatStateOf((yFraction * safeH).coerceIn(minY, maxY))
    }

    val animBallOffset by animateIntOffsetAsState(
        targetValue = IntOffset(ballOffsetX.roundToInt(), ballOffsetY.roundToInt()),
        animationSpec = spring(stiffness = if (isBallDragging) Spring.StiffnessHigh else Spring.StiffnessMediumLow),
        label = "little_ball_offset"
    )

    // 3 秒无操作自动收拢为贴边「小小线」
    LaunchedEffect(lastInteractionNonce, isLineCollapsed, showWheel, isBallDragging) {
        if (!isLineCollapsed && !showWheel && !isBallDragging) {
            delay(3000L)
            isLineCollapsed = true
            isLineLit = false
        }
    }

    // 「小小线」首次点亮后，若未继续点击则在 2.4 秒后恢复柔和暗态
    LaunchedEffect(isLineLit, lastInteractionNonce) {
        if (isLineCollapsed && isLineLit) {
            delay(2400L)
            isLineLit = false
        }
    }

    val ringInnerPx = with(density) { 26.dp.toPx() } // 紧贴 52dp 球外缘，零缝隙
    val ringOuterPx = with(density) { 86.dp.toPx() }
    val wheelRadiusDp = 94.dp
    val wheelRadiusPx = with(density) { wheelRadiusDp.toPx() }
    val dragMovedThresh = with(density) { 10.dp.toPx() }

    val wheelScale by animateFloatAsState(
        targetValue = if (showWheel) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "little_ball_wheel"
    )

    fun markActive() {
        lastInteractionNonce++
    }

    fun executeWheel(idx: Int) {
        showWheel = false
        hoveredWheelArc = -1
        markActive()
        when (idx) {
            0 -> onCloseAction()
            1 -> onRestoreSideAction()
            2 -> onFullscreenAction()
        }
    }

    // 空白处点按关闭轮滑盘
    if (showWheel) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    showWheel = false
                    hoveredWheelArc = -1
                    markActive()
                }
        )
    }

    val curBallX = if (isBallDragging) ballOffsetX else animBallOffset.x.toFloat()
    val curBallY = if (isBallDragging) ballOffsetY else animBallOffset.y.toFloat()

    // 1. 展开态（或展开动画中）：无隙半透明三圆弧轮滑盘 + 52dp 小小圆球
    if (!isLineCollapsed || wheelScale > 0.02f) {
        if (wheelScale > 0.02f) {
            val sectors = remember(dockLeft, sideActionLabel, spec.accentColor) {
                littleBallWheelSectors(dockLeft, sideActionLabel, spec.accentColor)
            }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (curBallX + ballSizePx * 0.5f - wheelRadiusPx).roundToInt(),
                            (curBallY + ballSizePx * 0.5f - wheelRadiusPx).roundToInt()
                        )
                    }
                    .size(wheelRadiusDp * 2)
                    .pointerInput(dockLeft, showWheel, sideActionLabel) {
                        detectTapGestures { tapOffset ->
                            val dx = tapOffset.x - wheelRadiusPx
                            val dy = tapOffset.y - wheelRadiusPx
                            val dist = hypot(dx, dy)
                            val hit = hitTestLittleBallWheelSector(
                                dx = dx,
                                dy = dy,
                                dist = dist,
                                innerRadiusPx = ringInnerPx,
                                outerRadiusPx = wheelRadiusPx * 1.18f,
                                dockLeft = dockLeft,
                                sideActionLabel = sideActionLabel,
                                accentColor = spec.accentColor
                            )
                            if (hit in 0..2) {
                                executeWheel(hit)
                            } else {
                                showWheel = false
                                hoveredWheelArc = -1
                                markActive()
                            }
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val s = wheelScale
                    val innerR = ringInnerPx * s
                    val outerBaseR = ringOuterPx * s
                    sectors.forEach { sec ->
                        val isActive = hoveredWheelArc == sec.actionIndex
                        val outerR = outerBaseR + if (isActive) 6.dp.toPx() * s else 0f
                        val midR = (innerR + outerR) * 0.5f
                        val thickness = (outerR - innerR).coerceAtLeast(4f)
                        drawArc(
                            color = if (isActive) sec.activeBgColor else sec.bgColor,
                            startAngle = sec.startAngle,
                            sweepAngle = sec.sweepAngle,
                            useCenter = false,
                            topLeft = Offset(cx - midR, cy - midR),
                            size = Size(midR * 2f, midR * 2f),
                            style = Stroke(width = thickness, cap = StrokeCap.Butt)
                        )
                        drawArc(
                            color = if (isActive) Color.White.copy(alpha = 0.85f) else sec.accentColor.copy(alpha = 0.42f),
                            startAngle = sec.startAngle,
                            sweepAngle = sec.sweepAngle,
                            useCenter = false,
                            topLeft = Offset(cx - outerR, cy - outerR),
                            size = Size(outerR * 2f, outerR * 2f),
                            style = Stroke(width = if (isActive) 1.8.dp.toPx() else 1.dp.toPx(), cap = StrokeCap.Butt)
                        )
                    }
                    // 分界处绘制 1dp 半透明细分割线，保证无缝贴合又有清晰视觉界线
                    val dividerAngles = if (dockLeft) listOf(-36.0, 36.0) else listOf(144.0, 216.0)
                    dividerAngles.forEach { deg ->
                        val rad = Math.toRadians(deg)
                        drawLine(
                            color = Color.White.copy(alpha = 0.25f * s),
                            start = Offset(cx + (innerR * cos(rad)).toFloat(), cy + (innerR * sin(rad)).toFloat()),
                            end = Offset(cx + (outerBaseR * cos(rad)).toFloat(), cy + (outerBaseR * sin(rad)).toFloat()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    if (s > 0.5f) {
                        sectors.forEach { sec ->
                            val isActive = hoveredWheelArc == sec.actionIndex
                            val outerR = outerBaseR + if (isActive) 6.dp.toPx() * s else 0f
                            val midR = (innerR + outerR) * 0.5f
                            val midRad = Math.toRadians((sec.startAngle + sec.sweepAngle * 0.5f).toDouble())
                            val lx = cx + (midR * cos(midRad)).toFloat()
                            val ly = cy + (midR * sin(midRad)).toFloat()
                            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                color = android.graphics.Color.argb(if (isActive) 255 else 235, 255, 255, 255)
                                textAlign = AndroidPaint.Align.CENTER
                                textSize = with(density) { (if (isActive) 12.sp else 11.sp).toPx() } * s
                                typeface = AndroidTypeface.DEFAULT_BOLD
                            }
                            val lines = sec.label.split("\n")
                            val gap = paint.textSize * 1.15f
                            val firstY = ly - ((lines.size - 1) * gap) * 0.5f + paint.textSize * 0.35f
                            lines.forEachIndexed { lineIdx, lineTxt ->
                                drawContext.canvas.nativeCanvas.drawText(lineTxt, lx, firstY + lineIdx * gap, paint)
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(curBallX.roundToInt(), curBallY.roundToInt()) }
                .size(ballSizeDp)
                .pointerInput(kind, rightEdgeX, maxY, dockLeft) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = System.currentTimeMillis()
                        var wheelActive = false
                        var draggingBall = false
                        var lastPos = downPos
                        val longPressDelayMs = 230L
                        markActive()

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val now = System.currentTimeMillis()
                            val curPos = change.position
                            val moveSinceDown = hypot(curPos.x - downPos.x, curPos.y - downPos.y)

                            if (!change.pressed) {
                                markActive()
                                if (wheelActive) {
                                    if (hoveredWheelArc in 0..2) {
                                        executeWheel(hoveredWheelArc)
                                    } else {
                                        hoveredWheelArc = -1
                                    }
                                } else if (draggingBall) {
                                    isBallDragging = false
                                    val snapLeft = (ballOffsetX + ballSizePx * 0.5f) < (safeW * 0.5f)
                                    ballOffsetX = if (snapLeft) leftEdgeX else rightEdgeX
                                    onDockChanged(snapLeft, (ballOffsetY / safeH).coerceIn(0.14f, 0.84f))
                                } else {
                                    if (showWheel) {
                                        showWheel = false
                                        hoveredWheelArc = -1
                                    } else {
                                        onTapBall()
                                    }
                                }
                                break
                            }

                            if (!wheelActive && !draggingBall) {
                                if (moveSinceDown > dragMovedThresh && (now - downTime) < longPressDelayMs) {
                                    draggingBall = true
                                    isBallDragging = true
                                    showWheel = false
                                    hoveredWheelArc = -1
                                } else if ((now - downTime) >= longPressDelayMs) {
                                    wheelActive = true
                                    showWheel = true
                                    hoveredWheelArc = -1
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }

                            if (wheelActive) {
                                change.consume()
                                val dx = curPos.x - ballSizePx * 0.5f
                                val dy = curPos.y - ballSizePx * 0.5f
                                val dist = hypot(dx, dy)
                                val hit = hitTestLittleBallWheelSector(
                                    dx = dx,
                                    dy = dy,
                                    dist = dist,
                                    innerRadiusPx = ringInnerPx,
                                    outerRadiusPx = wheelRadiusPx * 1.35f,
                                    dockLeft = dockLeft,
                                    sideActionLabel = sideActionLabel,
                                    accentColor = spec.accentColor
                                )
                                if (hit != hoveredWheelArc) {
                                    hoveredWheelArc = hit
                                    if (hit in 0..2) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else if (draggingBall) {
                                change.consume()
                                val dx = curPos.x - lastPos.x
                                val dy = curPos.y - lastPos.y
                                ballOffsetX = (ballOffsetX + dx).coerceIn(leftEdgeX, rightEdgeX)
                                ballOffsetY = (ballOffsetY + dy).coerceIn(minY, maxY)
                            }
                            lastPos = curPos
                        }
                    }
                }
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xFF1F222A),
                shadowElevation = if (isBallDragging) 14.dp else 8.dp,
                border = BorderStroke(if (isBallDragging) 2.2.dp else 1.8.dp, spec.accentColor),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (coverBitmap != null && kind == LittleBallMediaKind.MUSIC) {
                        Image(
                            bitmap = coverBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.42f))
                        )
                    }
                    if (spec.isPlayableMedia) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(25.dp)
                        )
                        Text(
                            text = spec.badgeText,
                            color = spec.accentColor,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 3.dp)
                        )
                    } else {
                        Text(
                            text = spec.badgeText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }

    // 2. 空闲 5 秒自动收拢后的「小小线」贴边状态（音乐/视频=橙色、PDF=红色、Word/文档=蓝色）
    if (isLineCollapsed) {
        val lineWidthDp by animateDpAsState(
            targetValue = if (isLineLit) 9.dp else 6.dp,
            animationSpec = tween(160),
            label = "edge_line_w"
        )
        val lineAlpha by animateFloatAsState(
            targetValue = if (isLineLit) 1.0f else 0.58f,
            animationSpec = tween(160),
            label = "edge_line_a"
        )
        val lineColor by animateColorAsState(
            targetValue = if (isLineLit) spec.accentColor else spec.accentColor.copy(alpha = 0.85f),
            animationSpec = tween(160),
            label = "edge_line_c"
        )
        val edgeX = if (dockLeft) 0 else (safeW - with(density) { 18.dp.toPx() }).roundToInt()

        Box(
            modifier = Modifier
                .offset { IntOffset(edgeX, curBallY.roundToInt()) }
                .width(18.dp)
                .height(54.dp)
                .pointerInput(dockLeft, kind) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = System.currentTimeMillis()
                        var wheelTriggered = false
                        var draggingLine = false
                        var lastPos = downPos
                        val longPressDelayMs = 240L
                        markActive()

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val now = System.currentTimeMillis()
                            val curPos = change.position
                            val moveDist = hypot(curPos.x - downPos.x, curPos.y - downPos.y)

                            if (!change.pressed) {
                                markActive()
                                if (wheelTriggered) {
                                    if (hoveredWheelArc in 0..2) {
                                        executeWheel(hoveredWheelArc)
                                    } else {
                                        hoveredWheelArc = -1
                                    }
                                } else if (draggingLine) {
                                    onDockChanged(dockLeft, (ballOffsetY / safeH).coerceIn(0.14f, 0.84f))
                                } else {
                                    // 首次点击：亮一下；连续点击（650ms 内再次点击或已亮态再次点击）：直接拉出完整小小模式圆球
                                    if (isLineLit && (now - lastLineTapMs) <= 2000L) {
                                        isLineCollapsed = false
                                        isLineLit = false
                                        ballOffsetX = if (dockLeft) leftEdgeX else rightEdgeX
                                        lastLineTapMs = 0L
                                    } else {
                                        isLineLit = true
                                        lastLineTapMs = now
                                    }
                                }
                                break
                            }

                            if (!wheelTriggered && !draggingLine) {
                                if (moveDist > dragMovedThresh && (now - downTime) < longPressDelayMs) {
                                    draggingLine = true
                                    isLineLit = true
                                } else if ((now - downTime) >= longPressDelayMs) {
                                    // 长按小线：直接弹出圆球并展开无缝轮滑盘！
                                    wheelTriggered = true
                                    isLineCollapsed = false
                                    isLineLit = false
                                    ballOffsetX = if (dockLeft) leftEdgeX else rightEdgeX
                                    showWheel = true
                                    hoveredWheelArc = -1
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }

                            if (wheelTriggered) {
                                change.consume()
                                val ballCenterInLineX = if (dockLeft) (leftEdgeX + ballSizePx * 0.5f) else (ballSizePx * 0.5f - (safeW - marginPx - ballSizePx - edgeX))
                                val dx = curPos.x - if (dockLeft) ballSizePx * 0.5f else -ballSizePx * 0.35f
                                val dy = curPos.y - 27f
                                val dist = hypot(dx, dy)
                                val hit = hitTestLittleBallWheelSector(
                                    dx = dx,
                                    dy = dy,
                                    dist = dist,
                                    innerRadiusPx = ringInnerPx * 0.85f,
                                    outerRadiusPx = wheelRadiusPx * 1.4f,
                                    dockLeft = dockLeft,
                                    sideActionLabel = sideActionLabel,
                                    accentColor = spec.accentColor
                                )
                                if (hit != hoveredWheelArc) {
                                    hoveredWheelArc = hit
                                    if (hit in 0..2) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else if (draggingLine) {
                                change.consume()
                                val dy = curPos.y - lastPos.y
                                ballOffsetY = (ballOffsetY + dy).coerceIn(minY, maxY)
                            }
                            lastPos = curPos
                        }
                    }
                },
            contentAlignment = if (dockLeft) Alignment.CenterStart else Alignment.CenterEnd
        ) {
            Box(
                modifier = Modifier
                    .width(lineWidthDp)
                    .height(50.dp)
                    .alpha(lineAlpha)
                    .clip(
                        if (dockLeft) RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
                        else RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
                    )
                    .background(lineColor)
            )
        }
    }
}

/**
 * 桌面级 WindowManager 统一「小小模式」悬浮球控制工厂（1:1 复刻应用内视觉、3 秒自动变小小线、三步交互及无隙半透明三圆弧轮滑盘）。
 */
internal object UnifiedDesktopLittleBallHost {
    private val handler = Handler(Looper.getMainLooper())
    private var idleCollapseRunnable: Runnable? = null
    private var dimLineRunnable: Runnable? = null

    fun updatePlayPauseIcon(iconView: ImageView?, isPlaying: Boolean) {
        val iv = iconView ?: return
        val lastTag = iv.tag as? Boolean
        if (lastTag == isPlaying) return
        iv.tag = isPlaying
        iv.setImageBitmap(
            createCrispDesktopIconBitmap(
                context = iv.context,
                kind = if (isPlaying) DesktopVectorIconKind.PAUSE else DesktopVectorIconKind.PLAY,
                sizeDp = 24f,
                tintArgb = android.graphics.Color.WHITE
            )
        )
    }

    fun show(
        context: Context,
        wm: WindowManager,
        kind: LittleBallMediaKind,
        fileExt: String,
        dockOnLeft: Boolean,
        yOffsetPx: Float,
        sideActionLabel: String,
        isPlayingProvider: () -> Boolean,
        coverBitmap: Bitmap? = null,
        onTapBall: (playPauseIcon: ImageView?) -> Unit,
        onCloseAction: () -> Unit,
        onRestoreSideAction: () -> Unit,
        onFullscreenAction: () -> Unit,
        onDockUpdated: (Boolean, Float) -> Unit,
        onRegisterRoot: (rootView: View, lp: WindowManager.LayoutParams, iconView: ImageView?) -> Unit,
        onShowWheelPopup: (wheelView: View, lp: WindowManager.LayoutParams) -> Unit,
        onDismissWheelPopup: () -> Unit
    ): Boolean {
        val appCtx = context.applicationContext
        val dm = appCtx.resources.displayMetrics
        val spec = resolveLittleBallVisualSpec(kind, fileExt)

        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).roundToInt().coerceAtLeast(1)

        val ballSizePx = dp(52f)
        val marginPx = dp(10f)
        val lineTouchW = dp(18f)
        val lineVisualW = dp(6f)
        val lineLitW = dp(9f)
        val lineVisualH = dp(50f)

        val lp = WindowManager.LayoutParams(
            ballSizePx,
            ballSizePx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (dockOnLeft) marginPx else (dm.widthPixels - ballSizePx - marginPx).coerceAtLeast(0)
            y = ((dm.heightPixels / 2) + yOffsetPx.roundToInt())
                .coerceIn(dp(72f), (dm.heightPixels - ballSizePx - dp(72f)).coerceAtLeast(dp(72f)))
        }

        val rootContainer = FrameLayout(appCtx)

        // 1. 完整 52dp 「小小模式」圆球视图
        val ballFrame = FrameLayout(appCtx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xEE1F222A.toInt())
                setStroke(dp(2f), spec.accentArgb)
            }
            elevation = dp(8f).toFloat()
            layoutParams = FrameLayout.LayoutParams(ballSizePx, ballSizePx, Gravity.CENTER)
        }

        var iconPlayPause: ImageView? = null
        if (kind == LittleBallMediaKind.MUSIC && coverBitmap != null) {
            val coverIv = ImageView(appCtx).apply {
                setImageBitmap(coverBitmap)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) {
                        outline.setOval(0, 0, v.width, v.height)
                    }
                }
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val scrim = View(appCtx).apply {
                setBackgroundColor(0x66000000)
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            ballFrame.addView(coverIv)
            ballFrame.addView(scrim)
        }

        if (spec.isPlayableMedia) {
            val ivIcon = ImageView(appCtx).apply {
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER).apply {
                    bottomMargin = dp(2f)
                }
            }
            updatePlayPauseIcon(ivIcon, isPlayingProvider())
            val tag = TextView(appCtx).apply {
                text = spec.badgeText
                setTextColor(spec.accentArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f)
                typeface = AndroidTypeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply { bottomMargin = dp(3f) }
            }
            ballFrame.addView(ivIcon)
            ballFrame.addView(tag)
            iconPlayPause = ivIcon
        } else {
            val docTag = TextView(appCtx).apply {
                text = spec.badgeText
                setTextColor(android.graphics.Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = AndroidTypeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            ballFrame.addView(docTag)
        }

        // 2. 贴边「小小线」视图
        var isDockLeft = dockOnLeft
        var isLineMode = false
        var isLineLit = false
        var lastLineTapAt = 0L

        val lineBar = View(appCtx).apply {
            val r = dp(5f).toFloat()
            background = GradientDrawable().apply {
                setColor(spec.accentArgb)
                cornerRadius = r
            }
            alpha = 0.58f
        }
        val lineHolder = FrameLayout(appCtx).apply {
            visibility = View.GONE
            addView(
                lineBar,
                FrameLayout.LayoutParams(
                    lineVisualW,
                    lineVisualH,
                    (if (isDockLeft) Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
                )
            )
        }

        rootContainer.addView(ballFrame)
        rootContainer.addView(lineHolder, FrameLayout.LayoutParams(lineTouchW, ballSizePx))

        val ringInnerPx = dp(26f).toFloat()
        val ringOuterPx = dp(86f).toFloat()
        val wheelRadiusPx = dp(94f).toFloat()
        val wheelSizePx = (wheelRadiusPx * 2f).roundToInt()
        var wheelHoveredIdx = -1
        var activeWheelView: View? = null

        fun cancelTimers() {
            idleCollapseRunnable?.let { handler.removeCallbacks(it) }
            dimLineRunnable?.let { handler.removeCallbacks(it) }
        }

        fun applyVisualState() {
            if (!rootContainer.isAttachedToWindow) return
            if (isLineMode) {
                ballFrame.visibility = View.GONE
                lineHolder.visibility = View.VISIBLE
                val barLp = lineBar.layoutParams as FrameLayout.LayoutParams
                barLp.width = if (isLineLit) lineLitW else lineVisualW
                barLp.gravity = (if (isDockLeft) Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
                lineBar.layoutParams = barLp
                lineBar.alpha = if (isLineLit) 1.0f else 0.58f
                lp.width = lineTouchW
                lp.x = if (isDockLeft) 0 else (dm.widthPixels - lineTouchW).coerceAtLeast(0)
            } else {
                lineHolder.visibility = View.GONE
                ballFrame.visibility = View.VISIBLE
                lp.width = ballSizePx
                lp.x = if (isDockLeft) marginPx else (dm.widthPixels - ballSizePx - marginPx).coerceAtLeast(0)
            }
            runCatching { wm.updateViewLayout(rootContainer, lp) }
        }

        fun scheduleIdleCollapse() {
            cancelTimers()
            val r = Runnable {
                if (!rootContainer.isAttachedToWindow || activeWheelView != null) return@Runnable
                isLineMode = true
                isLineLit = false
                applyVisualState()
            }
            idleCollapseRunnable = r
            handler.postDelayed(r, 3000L)
        }

        fun scheduleLineDim() {
            dimLineRunnable?.let { handler.removeCallbacks(it) }
            val r = Runnable {
                if (!rootContainer.isAttachedToWindow) return@Runnable
                isLineLit = false
                applyVisualState()
            }
            dimLineRunnable = r
            handler.postDelayed(r, 2400L)
        }

        fun executeWheel(idx: Int) {
            cancelTimers()
            onDismissWheelPopup()
            activeWheelView = null
            wheelHoveredIdx = -1
            when (idx) {
                0 -> onCloseAction()
                1 -> onRestoreSideAction()
                2 -> onFullscreenAction()
            }
        }

        fun showWheelOverlay() {
            onDismissWheelPopup()
            wheelHoveredIdx = -1
            val sectors = littleBallWheelSectors(isDockLeft, sideActionLabel, spec.accentColor)
            val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.BUTT
            }
            val borderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.BUTT
            }
            val dividerPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeWidth = dp(1f).toFloat()
                color = 0x45FFFFFF
            }
            val textPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                textAlign = AndroidPaint.Align.CENTER
                typeface = AndroidTypeface.DEFAULT_BOLD
            }

            val wheelView = object : View(appCtx) {
                override fun onDraw(canvas: AndroidCanvas) {
                    super.onDraw(canvas)
                    val cx = width * 0.5f
                    val cy = height * 0.5f
                    sectors.forEach { sec ->
                        val isActive = wheelHoveredIdx == sec.actionIndex
                        val outerR = ringOuterPx + if (isActive) dp(6f).toFloat() else 0f
                        val midR = (ringInnerPx + outerR) * 0.5f
                        fillPaint.strokeWidth = (outerR - ringInnerPx).coerceAtLeast(4f)
                        fillPaint.color = if (isActive) sec.activeBgColor.toArgb() else sec.bgColor.toArgb()
                        canvas.drawArc(
                            AndroidRectF(cx - midR, cy - midR, cx + midR, cy + midR),
                            sec.startAngle,
                            sec.sweepAngle,
                            false,
                            fillPaint
                        )
                        borderPaint.strokeWidth = dp(if (isActive) 1.8f else 1f).toFloat()
                        borderPaint.color = if (isActive) 0xD8FFFFFF.toInt() else sec.accentColor.copy(alpha = 0.42f).toArgb()
                        canvas.drawArc(
                            AndroidRectF(cx - outerR, cy - outerR, cx + outerR, cy + outerR),
                            sec.startAngle,
                            sec.sweepAngle,
                            false,
                            borderPaint
                        )
                    }
                    val dividerAngles = if (isDockLeft) listOf(-36.0, 36.0) else listOf(144.0, 216.0)
                    dividerAngles.forEach { deg ->
                        val rad = Math.toRadians(deg)
                        canvas.drawLine(
                            cx + (ringInnerPx * cos(rad)).toFloat(),
                            cy + (ringInnerPx * sin(rad)).toFloat(),
                            cx + (ringOuterPx * cos(rad)).toFloat(),
                            cy + (ringOuterPx * sin(rad)).toFloat(),
                            dividerPaint
                        )
                    }
                    sectors.forEach { sec ->
                        val isActive = wheelHoveredIdx == sec.actionIndex
                        val outerR = ringOuterPx + if (isActive) dp(6f).toFloat() else 0f
                        val midR = (ringInnerPx + outerR) * 0.5f
                        val midRad = Math.toRadians((sec.startAngle + sec.sweepAngle * 0.5f).toDouble())
                        val lx = cx + (midR * cos(midRad)).toFloat()
                        val ly = cy + (midR * sin(midRad)).toFloat()
                        textPaint.color = android.graphics.Color.argb(if (isActive) 255 else 235, 255, 255, 255)
                        textPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, if (isActive) 12f else 11f, dm)
                        val lines = sec.label.split("\n")
                        val gap = textPaint.textSize * 1.15f
                        val firstY = ly - ((lines.size - 1) * gap) * 0.5f + textPaint.textSize * 0.35f
                        lines.forEachIndexed { i, txt ->
                            canvas.drawText(txt, lx, firstY + i * gap, textPaint)
                        }
                    }
                }
            }

            wheelView.setOnTouchListener { v, ev ->
                val dx = ev.x - v.width * 0.5f
                val dy = ev.y - v.height * 0.5f
                val hit = hitTestLittleBallWheelSector(
                    dx = dx,
                    dy = dy,
                    dist = hypot(dx, dy),
                    innerRadiusPx = ringInnerPx,
                    outerRadiusPx = wheelRadiusPx * 1.35f,
                    dockLeft = isDockLeft,
                    sideActionLabel = sideActionLabel,
                    accentColor = spec.accentColor
                )
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        if (hit != wheelHoveredIdx) {
                            wheelHoveredIdx = hit
                            v.invalidate()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (hit in 0..2) {
                            executeWheel(hit)
                        } else {
                            onDismissWheelPopup()
                            activeWheelView = null
                            scheduleIdleCollapse()
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        wheelHoveredIdx = -1
                        v.invalidate()
                    }
                }
                true
            }

            val wheelLp = WindowManager.LayoutParams(
                wheelSizePx,
                wheelSizePx,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = lp.x + lp.width / 2 - wheelSizePx / 2
                y = lp.y + lp.height / 2 - wheelSizePx / 2
            }
            runCatching {
                wm.addView(wheelView, wheelLp)
                activeWheelView = wheelView
                onShowWheelPopup(wheelView, wheelLp)
            }
        }

        var startRawX = 0f
        var startRawY = 0f
        var ballCenterRawX = 0f
        var ballCenterRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var wheelExpanded = false

        val longPressRunnable = Runnable {
            if (!moved) {
                wheelExpanded = true
                if (isLineMode) {
                    isLineMode = false
                    isLineLit = false
                    applyVisualState()
                    ballCenterRawX = lp.x + ballSizePx * 0.5f
                }
                rootContainer.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showWheelOverlay()
            }
        }

        rootContainer.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelTimers()
                    startRawX = ev.rawX
                    startRawY = ev.rawY
                    ballCenterRawX = ev.rawX - ev.x + lp.width * 0.5f
                    ballCenterRawY = ev.rawY - ev.y + lp.height * 0.5f
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    wheelExpanded = false
                    wheelHoveredIdx = -1
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 230L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (wheelExpanded) {
                        val dx = ev.rawX - ballCenterRawX
                        val dy = ev.rawY - ballCenterRawY
                        val hit = hitTestLittleBallWheelSector(
                            dx = dx,
                            dy = dy,
                            dist = hypot(dx, dy),
                            innerRadiusPx = ringInnerPx,
                            outerRadiusPx = wheelRadiusPx * 1.35f,
                            dockLeft = isDockLeft,
                            sideActionLabel = sideActionLabel,
                            accentColor = spec.accentColor
                        )
                        if (hit != wheelHoveredIdx) {
                            wheelHoveredIdx = hit
                            activeWheelView?.invalidate()
                            if (hit in 0..2) rootContainer.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    } else {
                        val dx = (ev.rawX - startRawX).roundToInt()
                        val dy = (ev.rawY - startRawY).roundToInt()
                        if (abs(dx) > 10 || abs(dy) > 10) {
                            moved = true
                            handler.removeCallbacks(longPressRunnable)
                            onDismissWheelPopup()
                            activeWheelView = null
                            if (!isLineMode) {
                                lp.x = (startX + dx).coerceIn(marginPx, (dm.widthPixels - ballSizePx - marginPx).coerceAtLeast(marginPx))
                            }
                            lp.y = (startY + dy).coerceIn(dp(64f), (dm.heightPixels - ballSizePx - dp(64f)).coerceAtLeast(dp(64f)))
                            runCatching { wm.updateViewLayout(rootContainer, lp) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (wheelExpanded) {
                        if (ev.actionMasked == MotionEvent.ACTION_UP && wheelHoveredIdx in 0..2) {
                            executeWheel(wheelHoveredIdx)
                        } else {
                            if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                                onDismissWheelPopup()
                                activeWheelView = null
                            }
                            scheduleIdleCollapse()
                        }
                        wheelExpanded = false
                        wheelHoveredIdx = -1
                    } else if (!moved) {
                        if (isLineMode) {
                            val now = System.currentTimeMillis()
                            if (isLineLit && (now - lastLineTapAt) <= 2000L) {
                                isLineMode = false
                                isLineLit = false
                                lastLineTapAt = 0L
                                applyVisualState()
                                scheduleIdleCollapse()
                            } else {
                                isLineLit = true
                                lastLineTapAt = now
                                applyVisualState()
                                scheduleLineDim()
                            }
                        } else if (activeWheelView != null) {
                            onDismissWheelPopup()
                            activeWheelView = null
                            scheduleIdleCollapse()
                        } else {
                            onTapBall(iconPlayPause)
                            scheduleIdleCollapse()
                        }
                    } else {
                        if (!isLineMode) {
                            val snapLeft = (lp.x + ballSizePx / 2) < (dm.widthPixels / 2)
                            isDockLeft = snapLeft
                            lp.x = if (snapLeft) marginPx else (dm.widthPixels - ballSizePx - marginPx).coerceAtLeast(marginPx)
                            runCatching { wm.updateViewLayout(rootContainer, lp) }
                            scheduleIdleCollapse()
                        } else {
                            scheduleLineDim()
                        }
                        onDockUpdated(isDockLeft, (lp.y - dm.heightPixels / 2).toFloat())
                    }
                    true
                }
                else -> true
            }
        }

        val added = runCatching {
            wm.addView(rootContainer, lp)
            true
        }.getOrDefault(false)
        if (added) {
            onRegisterRoot(rootContainer, lp, iconPlayPause)
            scheduleIdleCollapse()
        }
        return added
    }

    fun clearTimers() {
        idleCollapseRunnable?.let { handler.removeCallbacks(it) }
        dimLineRunnable?.let { handler.removeCallbacks(it) }
    }
}

package com.gmy.exploremanager.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val TOTAL_DURATION_MS = 950
private const val PHASE1_END = 400f / 950f
private const val PHASE2_END = 700f / 950f
private const val ALPHA_IN_END = 60f / 950f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val COS_45 = 0.70710677f
private const val SIN_45 = 0.70710677f

private val EaseOutCubicCustom: Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val DecelerateBarEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

@Stable
class SearchEmptyStateController internal constructor() {
    internal val animatable = Animatable(0f)
    internal var replayNonce by mutableIntStateOf(0)

    val progress: Float
        get() = animatable.value

    /**
     * 立即从第 0ms 重新播放空状态入场动画。
     */
    fun restart() {
        replayNonce++
    }
}

@Composable
fun rememberSearchEmptyStateController(): SearchEmptyStateController {
    return remember { SearchEmptyStateController() }
}

/**
 * 纯矢量、零外部资源的「无搜索历史 / 无内容」放大镜入场动画组件：
 * - 体积 < 5KB 代码量，完全免除序列帧图片与 Lottie JSON 资源；
 * - 使用 `drawWithCache` + `graphicsLayer` 仅在绘制阶段读取进度，60~120fps 全程零重组（Zero Recomposition）；
 * - 严格还原 950ms 四阶段时序：
 *   1. 0~400ms：红点 & 文字 0~60ms 淡入 + 红点沿大弧顺时针由 105° 公转至 340°
 *   2. 400~700ms：灰环由 -10° 顺时针闭合 360° + 红点螺旋收拢至环内左侧 180°
 *   3. 700~950ms：手柄 45° 伸出 + 底部黑条双向对称展开（0 -> 82）+ 红点稳停环内偏右 (+19.5, -1)
 */
@Composable
fun SearchEmptyStateAnimation(
    modifier: Modifier = Modifier,
    playTrigger: Any = Unit,
    controller: SearchEmptyStateController = rememberSearchEmptyStateController(),
    label: String? = null,
    labelColor: Color = GmyColors.TextSecondary,
    canvasWidth: Dp = 64.dp,
    canvasHeight: Dp = 67.dp
) {
    val isDark = LocalGmyPalette.current.isDark
    val ringColor = if (isDark) Color(0xFF8C8C90) else Color(0xFFDADADB)
    val dotColor = Color(0xFFE04650)
    val barColor = if (isDark) Color(0xFF2C2C30) else Color(0xFF010101)

    LaunchedEffect(playTrigger, controller.replayNonce) {
        controller.animatable.snapTo(0f)
        controller.animatable.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = TOTAL_DURATION_MS, easing = LinearEasing)
        )
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Spacer(
            modifier = Modifier
                .size(width = canvasWidth, height = canvasHeight)
                .drawWithCache {
                    val scale = min(size.width / 110f, size.height / 115f)
                    val cx = size.width * 0.5f
                    val cy = size.height * (50f / 115f)

                    val ringRadius = 39f * scale
                    val ringStrokeWidth = 12f * scale
                    val ringStroke = Stroke(width = ringStrokeWidth, cap = StrokeCap.Butt)
                    val ringTopLeft = Offset(cx - ringRadius, cy - ringRadius)
                    val ringArcSize = Size(ringRadius * 2f, ringRadius * 2f)

                    val dotRadius = 11.8f * scale
                    val handleStartRadius = ringRadius
                    val handleLengthMax = 16.5f * scale

                    val barCenterY = cy + 53f * scale
                    val barHeight = 11f * scale
                    val barMaxWidth = 82f * scale

                    onDrawBehind {
                        val p = controller.progress.coerceIn(0f, 1f)
                        val dotAlpha = (p / ALPHA_IN_END).coerceIn(0f, 1f)
                        val t1 = (p / PHASE1_END).coerceIn(0f, 1f)
                        val t2 = ((p - PHASE1_END) / (PHASE2_END - PHASE1_END)).coerceIn(0f, 1f)
                        val t3 = ((p - PHASE2_END) / (1f - PHASE2_END)).coerceIn(0f, 1f)

                        // 阶段二：放大镜灰环顺时针绘制（-10° 起扫 360° 完整闭合无缺口）
                        if (t2 > 0f) {
                            if (t2 >= 0.999f) {
                                drawCircle(
                                    color = ringColor,
                                    radius = ringRadius,
                                    center = Offset(cx, cy),
                                    style = ringStroke
                                )
                            } else {
                                val sweep = 360f * FastOutSlowInEasing.transform(t2)
                                drawArc(
                                    color = ringColor,
                                    startAngle = -10f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = ringTopLeft,
                                    size = ringArcSize,
                                    style = ringStroke
                                )
                            }
                        }

                        // 阶段三：手柄沿 45° 伸出 + 底部黑条中心双向对称展开
                        if (t3 > 0f) {
                            val handleProgress = EaseOutCubicCustom.transform(t3)
                            val handleAlpha = (t3 / 0.08f).coerceIn(0f, 1f)
                            val handleEndR = handleStartRadius + handleLengthMax * handleProgress
                            drawLine(
                                color = ringColor.copy(alpha = handleAlpha),
                                start = Offset(
                                    cx + handleStartRadius * COS_45,
                                    cy + handleStartRadius * SIN_45
                                ),
                                end = Offset(
                                    cx + handleEndR * COS_45,
                                    cy + handleEndR * SIN_45
                                ),
                                strokeWidth = ringStrokeWidth,
                                cap = StrokeCap.Round
                            )

                            val barProgress = DecelerateBarEasing.transform(t3)
                            val barWidth = barMaxWidth * barProgress
                            if (barWidth > 0.5f) {
                                val barAlpha = (t3 / 0.1f).coerceIn(0f, 1f)
                                val cornerR = min(barHeight * 0.5f, barWidth * 0.5f)
                                drawRoundRect(
                                    color = barColor.copy(alpha = barAlpha),
                                    topLeft = Offset(cx - barWidth * 0.5f, barCenterY - barHeight * 0.5f),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(cornerR, cornerR)
                                )
                            }
                        }

                        // 红点顺时针公转 + 向内螺旋 + 最终稳停于环内偏右 (+19.5, -1) 不压灰环
                        val angleDeg: Float
                        val orbitRadius: Float
                        val yBias: Float
                        when {
                            p < PHASE1_END -> {
                                val e1 = FastOutSlowInEasing.transform(t1)
                                angleDeg = lerpFloat(105f, 340f, e1)
                                orbitRadius = lerpFloat(45f, 30f, e1) * scale
                                yBias = 0f
                            }
                            p < PHASE2_END -> {
                                val e2 = FastOutSlowInEasing.transform(t2)
                                angleDeg = lerpFloat(340f, 540f, e2)
                                orbitRadius = lerpFloat(30f, 19.8f, e2) * scale
                                yBias = 0f
                            }
                            else -> {
                                val e3 = EaseOutCubicCustom.transform(t3)
                                angleDeg = lerpFloat(540f, 720f, e3)
                                orbitRadius = lerpFloat(19.8f, 19.5f, e3) * scale
                                yBias = lerpFloat(0f, -1f * scale, e3)
                            }
                        }

                        val rad = angleDeg * DEG_TO_RAD
                        drawCircle(
                            color = dotColor.copy(alpha = dotAlpha),
                            radius = dotRadius,
                            center = Offset(
                                x = cx + cos(rad) * orbitRadius,
                                y = cy + sin(rad) * orbitRadius + yBias
                            )
                        )
                    }
                }
        )

        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = labelColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.graphicsLayer {
                    alpha = (controller.progress / ALPHA_IN_END).coerceIn(0f, 1f)
                }
            )
        }
    }
}

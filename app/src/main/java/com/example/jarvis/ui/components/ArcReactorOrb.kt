package com.example.jarvis.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.jarvis.data.OrbMode
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanBright
import com.example.ui.theme.ReactorAmber
import com.example.ui.theme.SignalRed
import com.example.ui.theme.StarkCobalt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArcReactorOrb(
    mode: OrbMode,
    audioLevel: Float,
    modifier: Modifier = Modifier,
    orbSize: Dp = 196.dp,
    onClick: () -> Unit = {},
) {
    val contentDesc = stringResource(R.string.orb_content_desc)
    val targetColor = when (mode) {
        OrbMode.IDLE -> ArcCyan
        OrbMode.WAKE_STANDBY -> StarkCobalt
        OrbMode.LISTENING -> ArcCyanBright
        OrbMode.THINKING -> StarkCobalt
        OrbMode.SPEAKING -> ArcCyanBright
        OrbMode.CONFIRM -> ReactorAmber
        OrbMode.ERROR -> SignalRed
    }
    val accentColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 320),
        label = "orbColor",
    )

    val smoothLevel by animateFloatAsState(
        targetValue = when (mode) {
            OrbMode.LISTENING -> audioLevel.coerceIn(0f, 1f)
            OrbMode.SPEAKING -> 0.58f
            OrbMode.THINKING -> 0.4f
            OrbMode.CONFIRM -> 0.35f
            else -> 0.1f
        },
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.7f),
        label = "orbAudio",
    )

    val infinite = rememberInfiniteTransition(label = "arcReactor")
    val outerSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    OrbMode.THINKING -> 2800
                    OrbMode.SPEAKING -> 4500
                    OrbMode.LISTENING -> 5200
                    else -> 18000
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "outerSpin",
    )
    val innerSpin by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    OrbMode.THINKING -> 2200
                    OrbMode.SPEAKING -> 3800
                    else -> 14000
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "innerSpin",
    )
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    OrbMode.SPEAKING -> 360
                    OrbMode.LISTENING -> 620
                    OrbMode.THINKING -> 820
                    else -> 2100
                },
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize)
            .testTag("arc_reactor_orb")
            .semantics { contentDescription = contentDesc }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = orbSize / 2, color = accentColor),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val pulseScale = 1f + breath * (0.04f + smoothLevel * 0.1f)

            // 1. Ambient radial energy bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.28f + smoothLevel * 0.22f),
                        accentColor.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxR * 1.05f,
                ),
                radius = maxR * 1.05f,
                center = center,
            )

            // 2. Live harmonic wave halo when speaking or listening
            if (mode == OrbMode.SPEAKING || mode == OrbMode.LISTENING || mode == OrbMode.THINKING) {
                val haloBaseR = maxR * (0.86f + smoothLevel * 0.05f)
                val wavePath = Path()
                val steps = 72
                val amp = maxR * when (mode) {
                    OrbMode.SPEAKING -> 0.055f + breath * 0.025f
                    OrbMode.LISTENING -> 0.025f + smoothLevel * 0.075f
                    else -> 0.02f
                }
                for (i in 0..steps) {
                    val angle = (i.toFloat() / steps) * (2f * PI.toFloat())
                    val harmonic = sin(angle * 8f + wavePhase) * 0.6f + cos(angle * 5f - wavePhase * 1.5f) * 0.4f
                    val r = haloBaseR + harmonic * amp
                    val px = center.x + cos(angle) * r
                    val py = center.y + sin(angle) * r
                    if (i == 0) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
                }
                wavePath.close()
                drawPath(
                    path = wavePath,
                    color = accentColor.copy(alpha = 0.62f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }

            // 3. Outer segmented HUD dial
            rotate(degrees = outerSpin, pivot = center) {
                val r = maxR * 0.78f
                val arcSize = Size(r * 2, r * 2)
                val topLeft = Offset(center.x - r, center.y - r)
                for (i in 0 until 6) {
                    drawArc(
                        color = accentColor.copy(alpha = if (i % 2 == 0) 0.85f else 0.35f),
                        startAngle = i * 60f + 5f,
                        sweepAngle = if (i % 2 == 0) 38f else 22f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            // 4. Fine radial tick marks
            val tickInner = maxR * 0.65f
            val tickOuter = maxR * 0.71f
            for (i in 0 until 24) {
                val ang = (i * 15.0) * PI / 180.0
                val major = i % 3 == 0
                val p1 = Offset(center.x + (cos(ang) * (if (major) tickInner - 4.dp.toPx() else tickInner)).toFloat(), center.y + (sin(ang) * (if (major) tickInner - 4.dp.toPx() else tickInner)).toFloat())
                val p2 = Offset(center.x + (cos(ang) * tickOuter).toFloat(), center.y + (sin(ang) * tickOuter).toFloat())
                drawLine(
                    color = accentColor.copy(alpha = if (major) 0.75f else 0.28f),
                    start = p1,
                    end = p2,
                    strokeWidth = if (major) 1.8.dp.toPx() else 1.dp.toPx(),
                )
            }

            // 5. Counter-rotating palladium reactor segments
            rotate(degrees = innerSpin, pivot = center) {
                val r = maxR * 0.56f
                val arcSize = Size(r * 2, r * 2)
                val topLeft = Offset(center.x - r, center.y - r)
                for (i in 0 until 10) {
                    drawArc(
                        color = accentColor.copy(alpha = 0.82f),
                        startAngle = i * 36f + 4f,
                        sweepAngle = 21f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Butt),
                    )
                }
            }

            // 6. Core housing ring
            drawCircle(
                color = Color(0xFF061529),
                radius = maxR * 0.43f,
                center = center,
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.65f),
                radius = maxR * 0.43f,
                center = center,
                style = Stroke(width = 1.6.dp.toPx()),
            )

            // 7. Glowing Mk. VII Triangular Core
            val triR = maxR * 0.30f * pulseScale
            val triangle = Path().apply {
                for (i in 0..2) {
                    val ang = ((i * 120.0) + 90.0) * PI / 180.0
                    val x = center.x + (cos(ang) * triR).toFloat()
                    val y = center.y + (sin(ang) * triR).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            drawPath(
                path = triangle,
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.95f), accentColor.copy(alpha = 0.55f), Color.Transparent),
                    center = center,
                    radius = triR * 1.15f,
                ),
            )
            drawPath(
                path = triangle,
                color = Color.White.copy(alpha = 0.92f),
                style = Stroke(width = 2.6.dp.toPx()),
            )

            // 8. Inner blinding core dot
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, accentColor.copy(alpha = 0.85f), Color.Transparent),
                    center = center,
                    radius = maxR * 0.22f * pulseScale,
                ),
                radius = maxR * 0.22f * pulseScale,
                center = center,
            )
        }
    }
}

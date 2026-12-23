package com.example.jarvis.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import kotlin.math.sin

private const val FRAME_DELAY_30_FPS_MS = 33L

@Composable
fun ArcReactorOrb(
    mode: OrbMode,
    audioLevel: Float,
    modifier: Modifier = Modifier,
    orbSize: Dp = 196.dp,
    onClick: () -> Unit = {},
) {
    val contentDesc = stringResource(R.string.orb_content_desc)
    val shouldAnimate = mode == OrbMode.LISTENING || mode == OrbMode.SPEAKING

    val targetColor = remember(mode) {
        when (mode) {
            OrbMode.IDLE -> ArcCyan
            OrbMode.WAKE_STANDBY -> StarkCobalt
            OrbMode.LISTENING -> ArcCyanBright
            OrbMode.THINKING -> StarkCobalt
            OrbMode.SPEAKING -> ArcCyanBright
            OrbMode.CONFIRM -> ReactorAmber
            OrbMode.ERROR -> SignalRed
        }
    }
    val accentColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 220),
        label = "orbColor",
    )

    var spinDeg by remember { mutableFloatStateOf(0f) }
    var pulsePhase by remember { mutableFloatStateOf(0f) }

    // Animate only while listening or speaking, capped to ~30 fps.
    LaunchedEffect(shouldAnimate, mode) {
        if (!shouldAnimate) {
            pulsePhase = 0f
            return@LaunchedEffect
        }
        val spinStep = if (mode == OrbMode.SPEAKING) 3.6f else 2.2f
        val pulseStep = if (mode == OrbMode.SPEAKING) 0.28f else 0.18f
        while (true) {
            spinDeg = (spinDeg + spinStep) % 360f
            pulsePhase = (pulsePhase + pulseStep) % (Math.PI * 2.0).toFloat()
            delay(FRAME_DELAY_30_FPS_MS)
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val rippleIndication = ripple(bounded = false, radius = orbSize / 2, color = accentColor)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize)
            .testTag("arc_reactor_orb")
            .semantics { contentDescription = contentDesc }
            .clickable(
                interactionSource = interactionSource,
                indication = rippleIndication,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val level = if (shouldAnimate) audioLevel.coerceIn(0f, 1f) else 0f
            val pulseScale = if (shouldAnimate) {
                1f + ((sin(pulsePhase) + 1f) * 0.5f) * (0.06f + level * 0.08f)
            } else {
                1f
            }

            // 1. Single lightweight outer glow ring (no heavy blur or radial gradient allocation)
            drawCircle(
                color = accentColor.copy(alpha = if (shouldAnimate) 0.16f else 0.08f),
                radius = maxR * 0.94f * pulseScale,
                center = center,
            )

            // 2. Outer segmented HUD ring
            rotate(degrees = spinDeg, pivot = center) {
                val r = maxR * 0.78f
                val arcSize = Size(r * 2f, r * 2f)
                val topLeft = Offset(center.x - r, center.y - r)
                val stroke = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                for (i in 0 until 4) {
                    drawArc(
                        color = accentColor.copy(alpha = if (i % 2 == 0) 0.9f else 0.45f),
                        startAngle = i * 90f + 10f,
                        sweepAngle = 52f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                }
            }

            // 3. Inner counter-rotating arc ring
            rotate(degrees = -spinDeg * 0.75f, pivot = center) {
                val r = maxR * 0.57f
                val arcSize = Size(r * 2f, r * 2f)
                val topLeft = Offset(center.x - r, center.y - r)
                val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Butt)
                for (i in 0 until 6) {
                    drawArc(
                        color = accentColor.copy(alpha = 0.72f),
                        startAngle = i * 60f + 6f,
                        sweepAngle = 36f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                }
            }

            // 4. Core housing and glowing center dot
            drawCircle(
                color = Color(0xFF061529),
                radius = maxR * 0.40f,
                center = center,
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.8f),
                radius = maxR * 0.40f,
                center = center,
                style = Stroke(width = 1.8.dp.toPx()),
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.45f),
                radius = maxR * 0.25f * pulseScale,
                center = center,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.92f),
                radius = maxR * 0.14f * pulseScale,
                center = center,
            )
        }
    }
}

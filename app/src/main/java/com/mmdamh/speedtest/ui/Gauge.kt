package com.mmdamh.speedtest.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** The dial is not linear: each mark is one step further, so 5 Mbps and 500 Mbps both read well. */
private val MARKS = floatArrayOf(0f, 5f, 10f, 25f, 50f, 100f, 250f, 500f, 1000f)
private const val TICKS = 48
private const val START_ANGLE = 135f
private const val SWEEP = 270f

fun gaugeFraction(mbps: Float): Float {
    val v = mbps.coerceAtLeast(0f)
    for (i in 1 until MARKS.size) {
        if (v <= MARKS[i]) {
            val lo = MARKS[i - 1]
            val hi = MARKS[i]
            return ((i - 1) + (v - lo) / (hi - lo)) / (MARKS.size - 1)
        }
    }
    return 1f
}

/**
 * Speed dial. The needle position is a spring (critically damped: it settles without wobble)
 * that is read only in the draw phase, so a new value never recomposes or re-lays-out anything.
 * The dial is always drawn left-to-right, because a speed scale is not mirrored in RTL languages.
 */
@Composable
fun Gauge(
    mbps: Float,
    valueText: String,
    unitText: String,
    caption: String,
    description: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current
    val reduceMotion = rememberReduceMotion()
    val progress = remember { Animatable(0f) }
    val target = gaugeFraction(mbps)
    LaunchedEffect(target, reduceMotion) {
        if (reduceMotion) progress.snapTo(target)
        else progress.animateTo(target, spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow))
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier
                .aspectRatio(1f)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 16.dp.toPx()
                val inset = stroke / 2f + 4.dp.toPx()
                val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                val topLeft = Offset(inset, inset)
                val center = Offset(size.width / 2f, size.height / 2f)
                val p = progress.value

                // Ticks sit inside the arc and light up as the value passes them.
                val tickOuter = arcSize.width / 2f - stroke / 2f - 10.dp.toPx()
                for (i in 0..TICKS) {
                    val major = i % 6 == 0
                    val angle = Math.toRadians((START_ANGLE + SWEEP * i / TICKS).toDouble())
                    val len = if (major) 9.dp.toPx() else 4.dp.toPx()
                    val lit = p >= i / TICKS.toFloat() - 0.0001f && p > 0f
                    val color = if (lit) palette.accent.copy(alpha = if (major) 0.95f else 0.55f)
                    else Color.White.copy(alpha = if (major) 0.28f else 0.12f)
                    drawLine(
                        color = color,
                        start = Offset(center.x + (tickOuter * cos(angle)).toFloat(), center.y + (tickOuter * sin(angle)).toFloat()),
                        end = Offset(center.x + ((tickOuter - len) * cos(angle)).toFloat(), center.y + ((tickOuter - len) * sin(angle)).toFloat()),
                        strokeWidth = if (major) 1.6.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                drawArc(
                    color = Color.White.copy(alpha = 0.08f),
                    startAngle = START_ANGLE, sweepAngle = SWEEP, useCenter = false,
                    topLeft = topLeft, size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                val sweep = SWEEP * p
                if (sweep > 0.5f) {
                    rotate(START_ANGLE, pivot = center) {
                        // Soft halo first, then the crisp arc on top.
                        drawArc(
                            color = palette.accent.copy(alpha = 0.16f),
                            startAngle = 0f, sweepAngle = sweep, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = Stroke(stroke * 1.9f, cap = StrokeCap.Round)
                        )
                        drawArc(
                            brush = Brush.sweepGradient(0f to palette.accent, 0.75f to palette.accent2, center = center),
                            startAngle = 0f, sweepAngle = sweep, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(valueText, style = AppType.gaugeNumber, color = palette.ink, textAlign = TextAlign.Center)
                Text(unitText, style = AppType.callout, color = palette.inkSecondary, textAlign = TextAlign.Center)
                Text(caption, style = AppType.caption, color = palette.inkTertiary, textAlign = TextAlign.Center)
            }
        }
    }
}

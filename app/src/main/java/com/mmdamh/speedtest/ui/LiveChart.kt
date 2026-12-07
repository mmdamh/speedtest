package com.mmdamh.speedtest.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * One point per finished request. Slots are reserved for the requests still to come, so the
 * line grows left to right instead of rescaling on every sample.
 */
@Composable
fun LiveChart(samples: List<Float>, expected: Int, upload: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val color = if (upload) palette.accent2 else palette.accent
    Canvas(modifier) {
        val padX = 14.dp.toPx()
        val padY = 12.dp.toPx()
        val w = size.width - 2 * padX
        val h = size.height - 2 * padY
        val slots = max(max(expected, samples.size), 2)
        val peak = max(samples.maxOrNull() ?: 1f, 1f) * 1.15f
        fun x(i: Int) = padX + w * i / (slots - 1)
        fun y(v: Float) = padY + h * (1f - (v / peak).coerceIn(0f, 1f))

        for (g in 1..3) {
            val gy = padY + h * g / 4f
            drawLine(Color.White.copy(alpha = 0.06f), Offset(padX, gy), Offset(padX + w, gy), 1.dp.toPx())
        }
        if (samples.isEmpty()) return@Canvas
        val points = samples.mapIndexed { i, v -> Offset(x(i), y(v)) }
        if (points.size >= 2) {
            val line = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val mid = (a.x + b.x) / 2f
                    cubicTo(mid, a.y, mid, b.y, b.x, b.y)
                }
            }
            val area = Path().apply {
                addPath(line)
                lineTo(points.last().x, padY + h)
                lineTo(points.first().x, padY + h)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent), startY = padY, endY = padY + h))
            drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val last = points.last()
        drawCircle(color.copy(alpha = 0.25f), 9.dp.toPx(), last)
        drawCircle(color, 4.5.dp.toPx(), last)
    }
}

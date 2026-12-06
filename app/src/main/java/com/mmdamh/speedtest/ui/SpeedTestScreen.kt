package com.mmdamh.speedtest.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.log10
import kotlin.math.roundToInt

private val Ink = Color(0xFFF7F9FF)
private val Muted = Color(0xFF9BA8BC)
private val Blue = Color(0xFF4B9DFF)
private val Green = Color(0xFF35D59A)
private val Orange = Color(0xFFFFA64D)
private val Glass = Color(0xA51B2638)
private val GlassSoft = Color(0x661D2A3E)
private val Line = Color(0x35FFFFFF)
private val Capsule = RoundedCornerShape(50)
private val Cell = RoundedCornerShape(24.dp)

private enum class Phase { READY, PING, DOWNLOAD, UPLOAD, DONE }

@Composable
fun SpeedTestScreen() {
    var phase by remember { mutableStateOf(Phase.READY) }
    var ping by remember { mutableFloatStateOf(18.4f) }
    var jitter by remember { mutableFloatStateOf(2.1f) }
    var download by remember { mutableFloatStateOf(0f) }
    var upload by remember { mutableFloatStateOf(0f) }
    var live by remember { mutableFloatStateOf(0f) }
    var saveData by remember { mutableStateOf(false) }
    var samples by remember { mutableStateOf(listOf<Float>()) }
    var elapsed by remember { mutableIntStateOf(0) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val running = phase == Phase.PING || phase == Phase.DOWNLOAD || phase == Phase.UPLOAD

    val gaugeValue = when (phase) {
        Phase.PING -> ping
        Phase.UPLOAD -> live
        Phase.DOWNLOAD -> live
        Phase.DONE -> download
        Phase.READY -> 0f
    }
    val gaugeColor = when (phase) {
        Phase.PING -> Orange
        Phase.UPLOAD -> Green
        else -> Blue
    }
    val gaugeFraction = if (phase == Phase.PING) (gaugeValue / 300f).coerceIn(0f, 1f)
    else (log10(1f + gaugeValue) / log10(1001f)).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(gaugeFraction, tween(500, easing = FastOutSlowInEasing), label = "gauge-progress")
    val animatedValue by animateFloatAsState(gaugeValue, tween(420, easing = FastOutSlowInEasing), label = "gauge-value")

    fun startTest() {
        if (running) {
            testJob?.cancel()
            testJob = null
            phase = Phase.READY
            live = 0f
            samples = emptyList()
            return
        }
        phase = Phase.PING
        live = 0f
        download = 0f
        upload = 0f
        samples = emptyList()
        elapsed = 0
        testJob = scope.launch {
            repeat(12) { i ->
                delay(110)
                ping = 17.8f + (i % 4) * 0.7f
                jitter = 1.6f + (i % 3) * 0.4f
                elapsed++
            }
            phase = Phase.DOWNLOAD
            repeat(38) { i ->
                delay(130)
                live = 92f + (i * 13 % 31) + (i % 4) * 2.1f
                samples = (samples + live).takeLast(30)
                elapsed++
            }
            download = live
            phase = Phase.UPLOAD
            samples = emptyList()
            repeat(30) { i ->
                delay(130)
                live = 31f + (i * 7 % 19) + (i % 3) * 1.4f
                samples = (samples + live).takeLast(30)
                elapsed++
            }
            upload = live
            phase = Phase.DONE
            live = download
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF080D17))) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF15263B), Color(0xFF0B1422), Color(0xFF080D17))))
            fun glow(center: Offset, radius: Float, color: Color) {
                drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
            }
            glow(Offset(size.width * .88f, size.height * .10f), size.width * .78f, Color(0x493B8FFF))
            glow(Offset(size.width * .05f, size.height * .64f), size.width * .72f, Color(0x2220D5C1))
        }
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("INTERNET SPEED", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("Speed Test", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                }
                Box(Modifier.size(42.dp).clip(CircleShape).background(Glass).border(1.dp, Line, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.NetworkPing, null, tint = Blue, modifier = Modifier.size(21.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip("●", if (running) "Testing" else "Ready", if (running) Green else Muted, Modifier.weight(1f))
                StatusChip("⌁", "Demo server", Muted, Modifier.weight(1f))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    .glassSurface(Cell).padding(top = 18.dp, bottom = 17.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 15.dp.toPx()
                        val inset = stroke / 2 + 2.dp.toPx()
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        drawArc(Color(0xFF29384B), 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                        if (animatedFraction > .002f) drawArc(
                            Brush.sweepGradient(listOf(gaugeColor.copy(alpha = .42f), gaugeColor, gaugeColor)),
                            135f, 270f * animatedFraction, false, Offset(inset, inset), arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when (phase) { Phase.PING -> "PING"; Phase.UPLOAD -> "UPLOAD"; else -> "DOWNLOAD" }, color = gaugeColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                        Text(if (phase == Phase.PING) animatedValue.roundToInt().toString() else formatSpeed(animatedValue), color = Ink, fontSize = 53.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp, lineHeight = 59.sp)
                        Text(if (phase == Phase.PING) "ms" else "Mbps", color = Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (running) Text("${elapsed}s · live measurement", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
                if (samples.isNotEmpty()) {
                    Canvas(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 25.dp, vertical = 2.dp)) {
                        val peak = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
                        val gap = 3.dp.toPx()
                        val bar = ((size.width - gap * (samples.size - 1)) / samples.size).coerceAtLeast(2f)
                        samples.forEachIndexed { i, v ->
                            val h = (v / peak * size.height).coerceAtLeast(4.dp.toPx())
                            drawRoundRect(if (i == samples.lastIndex) gaugeColor else gaugeColor.copy(alpha = .34f), Offset(i * (bar + gap), size.height - h), Size(bar, h), CornerRadius(bar / 2, bar / 2))
                        }
                    }
                } else Spacer(Modifier.height(42.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PhasePill("Ping", phase.ordinal >= Phase.PING.ordinal && phase != Phase.READY, phase == Phase.PING, Modifier.weight(1f))
                PhasePill("Download", phase.ordinal >= Phase.DOWNLOAD.ordinal, phase == Phase.DOWNLOAD, Modifier.weight(1f))
                PhasePill("Upload", phase == Phase.DONE, phase == Phase.UPLOAD, Modifier.weight(1f))
            }
            if (phase == Phase.DONE) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResultTile("Download", download, Blue, Icons.Rounded.CloudDownload, Modifier.weight(1f))
                    ResultTile("Upload", upload, Green, Icons.Rounded.CloudUpload, Modifier.weight(1f))
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                    MetricRow("Ping", "${formatDecimal(ping)} ms")
                    MetricRow("Jitter", "${formatDecimal(jitter)} ms")
                    MetricRow("Loaded download", "${formatDecimal(ping + 8.2f)} ms")
                    MetricRow("Loaded upload", "${formatDecimal(ping + 13.6f)} ms", last = true)
                }
                Text("CONNECTION QUALITY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 22.dp, bottom = 10.dp))
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                    QualityRow("Streaming", 5, Green)
                    QualityRow("Gaming", 4, Green)
                    QualityRow("Video calls", 4, Green, true)
                }
            }
            Text("SERVER", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 22.dp, bottom = 10.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                MetricRow("Test server", "Sample · Los Angeles")
                MetricRow("Network", "Example network")
                MetricRow("Connection", "Demo route", last = true)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)
                    .glassSurface(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save data", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Limit test data usage to 50 MB", color = Muted, fontSize = 11.sp)
                }
                Switch(checked = saveData, onCheckedChange = { saveData = it }, enabled = !running)
            }
            Button(
                onClick = { startTest() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp)
                    .shadow(if (running) 0.dp else 14.dp, Capsule, ambientColor = Blue.copy(alpha = .35f), spotColor = Blue.copy(alpha = .35f)),
                shape = Capsule,
                colors = ButtonDefaults.buttonColors(containerColor = if (running) Glass else Blue, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(0.dp)
            ) {
                Text(if (running) "STOP TEST" else if (phase == Phase.DONE) "TEST AGAIN" else "START TEST", fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Text("UI preview · simulated measurements${if (saveData) " · Data saver selected" else ""}", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun StatusChip(symbol: String, label: String, tint: Color, modifier: Modifier) {
    Row(modifier.height(34.dp).glassSurface(Capsule).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(symbol, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PhasePill(label: String, done: Boolean, active: Boolean, modifier: Modifier) {
    val bg = if (active) Blue else GlassSoft
    Row(modifier.height(36.dp).clip(Capsule).background(bg).border(1.dp, if (active) Blue else Line, Capsule), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (done && !active) Icon(Icons.Rounded.Check, null, tint = Green, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(if (done && !active) 5.dp else 0.dp))
        Text(label, color = if (active) Color.White else if (done) Ink else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ResultTile(title: String, value: Float, tint: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Column(modifier.glassSurface(Cell).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(27.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
            Text(title, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(formatSpeed(value), color = Ink, fontSize = 29.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp, maxLines = 1)
            Text("Mbps", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
    if (!last) HorizontalDivider(color = Line, thickness = .6.dp, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun QualityRow(label: String, score: Int, tint: Color, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = Ink, fontSize = 13.sp, modifier = Modifier.width(104.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(5) { index -> Box(Modifier.weight(1f).height(7.dp).clip(Capsule).background(if (index < score) tint else Color(0xFF354255))) }
        }
        Text("${score * 20}%", color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(38.dp), textAlign = TextAlign.End)
    }
    if (!last) HorizontalDivider(color = Line, thickness = .6.dp, modifier = Modifier.padding(horizontal = 16.dp))
}

private fun Modifier.glassSurface(shape: androidx.compose.ui.graphics.Shape): Modifier =
    this.clip(shape).background(Brush.linearGradient(listOf(Color(0xB525354A), Color(0x77202D40), Color(0x66212E42))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x18FFFFFF), Color(0x32FFFFFF))), shape)

private fun formatSpeed(value: Float): String = when {
    value >= 100 -> value.roundToInt().toString()
    value >= 10 -> String.format(Locale.US, "%.1f", value)
    else -> String.format(Locale.US, "%.2f", value)
}
private fun formatDecimal(value: Float): String = String.format(Locale.US, "%.1f", value)

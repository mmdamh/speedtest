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
import androidx.compose.material.icons.rounded.Settings
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import com.mmdamh.speedtest.core.SpeedTestConfig
import com.mmdamh.speedtest.core.TestProvider
import com.mmdamh.speedtest.core.TestProfile
import com.mmdamh.speedtest.core.ProgressiveTestResult
import com.mmdamh.speedtest.core.ProgressiveSpeedTestEngine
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
import com.mmdamh.speedtest.core.SpeedTestEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.log10
import kotlin.math.roundToInt

private val Ink = Color.White
private val Muted = Color(0x9EEBEBF5)
private val Blue = Color(0xFF0091FF)
private val Green = Color(0xFF30D158)
private val Orange = Color(0xFFFF9230)
private val Glass = Color(0x612C2C30)
private val GlassSoft = Color(0x612C2C30)
private val Line = Color(0x1FFFFFFF)
private val Capsule = RoundedCornerShape(50)
private val Cell = RoundedCornerShape(26.dp)

private enum class Phase { READY, PING, DOWNLOAD, UPLOAD, DONE }

@Composable
fun SpeedTestScreen() {
    var phase by remember { mutableStateOf(Phase.READY) }
    var ping by remember { mutableFloatStateOf(0f) }
    var jitter by remember { mutableFloatStateOf(0f) }
    var download by remember { mutableFloatStateOf(0f) }
    var upload by remember { mutableFloatStateOf(0f) }
    var live by remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("speedtest_preferences", Context.MODE_PRIVATE) }
    var saveData by remember { mutableStateOf(prefs.getBoolean("data_saver", false)) }
    var uploadEnabled by remember { mutableStateOf(prefs.getBoolean("upload_enabled", true)) }
    var providerName by remember { mutableStateOf(prefs.getString("provider", "LIBRESPEED") ?: "LIBRESPEED") }
    var profileName by remember { mutableStateOf(prefs.getString("profile", "BALANCED") ?: "BALANCED") }
    var unitName by remember { mutableStateOf(prefs.getString("unit", "Mbps") ?: "Mbps") }
    var accentName by remember { mutableStateOf(prefs.getString("accent", "Blue") ?: "Blue") }
    var themeName by remember { mutableStateOf(prefs.getString("theme", "Midnight") ?: "Midnight") }
    var tokenBrokerUrl by remember { mutableStateOf(prefs.getString("cloudflare_broker", "") ?: "") }
    var brokerAccessKey by remember { mutableStateOf(prefs.getString("cloudflare_broker_key", "") ?: "") }
    var settingsOpen by remember { mutableStateOf(false) }
    var stageLabel by remember { mutableStateOf("") }
    var stageProgress by remember { mutableFloatStateOf(0f) }
    var lastResult by remember { mutableStateOf<ProgressiveTestResult?>(null) }
    var activeEngine by remember { mutableStateOf<ProgressiveSpeedTestEngine?>(null) }
    var samples by remember { mutableStateOf(listOf<Float>()) }
    var loadedDownload by remember { mutableStateOf<Float?>(null) }
    var loadedUpload by remember { mutableStateOf<Float?>(null) }
    var serverName by remember { mutableStateOf("Automatic server selection") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val running = phase == Phase.PING || phase == Phase.DOWNLOAD || phase == Phase.UPLOAD
    val accent = when (accentName) {
        "Purple" -> Color(0xFF9B7BFF)
        "Green" -> Color(0xFF30D158)
        "Cyan" -> Color(0xFF32C5FF)
        else -> Blue
    }
    val backgroundStops = when (themeName) {
        "AMOLED" -> listOf(Color.Black, Color.Black, Color.Black)
        "Graphite" -> listOf(Color(0xFF252832), Color(0xFF10131A), Color(0xFF08090C))
        else -> listOf(Color(0xFF17191E), Color(0xFF0B0C0F), Color.Black)
    }
    fun saveString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    fun saveBoolean(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply() }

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
        else -> accent
    }
    val gaugeFraction = if (phase == Phase.PING) (gaugeValue / 300f).coerceIn(0f, 1f)
    else (log10(1f + gaugeValue) / log10(1001f)).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(gaugeFraction, tween(500, easing = FastOutSlowInEasing), label = "gauge-progress")
    val animatedValue by animateFloatAsState(gaugeValue, tween(420, easing = FastOutSlowInEasing), label = "gauge-value")

    fun startTest() {
        if (running) {
            activeEngine?.cancel()
            testJob?.cancel()
            testJob = null
            phase = Phase.READY
            live = 0f
            samples = emptyList()
            return
        }
        phase = Phase.PING
        live = 0f
        ping = 0f
        jitter = 0f
        download = 0f
        upload = 0f
        loadedDownload = null
        loadedUpload = null
        serverName = "Finding the fastest server…"
        errorMessage = null
        stageLabel = "Preparing progressive test…"
        stageProgress = 0f
        lastResult = null
        samples = emptyList()
        testJob = scope.launch {
            try {
                val config = SpeedTestConfig(
                    provider = runCatching { TestProvider.valueOf(providerName) }.getOrDefault(TestProvider.LIBRESPEED),
                    uploadEnabled = uploadEnabled,
                    dataSaver = saveData,
                    profile = runCatching { TestProfile.valueOf(profileName) }.getOrDefault(TestProfile.BALANCED),
                    cloudflareTokenBrokerUrl = tokenBrokerUrl,
                    cloudflareBrokerAccessKey = brokerAccessKey
                )
                val engine = ProgressiveSpeedTestEngine(config = config) { update ->
                    when (update.phase) {
                        "PING" -> phase = Phase.PING
                        "DOWNLOAD" -> phase = Phase.DOWNLOAD
                        "UPLOAD" -> phase = Phase.UPLOAD
                    }
                    update.pingMs?.let { ping = it }
                    update.jitterMs?.let { jitter = it }
                    update.serverName?.let { serverName = it }
                    if (update.stageBytes > 0L && update.stageCount > 0) {
                        val size = if (update.stageBytes >= 1_000_000) "${update.stageBytes / 1_000_000} MB" else "${update.stageBytes / 1_000} KB"
                        stageLabel = "$size · ${update.stageIndex}/${update.stageCount}"
                        stageProgress = (update.stageIndex.toFloat() / update.stageCount).coerceIn(0f, 1f)
                    } else if (update.phase == "PING") {
                        stageLabel = "Latency sample ${update.stageIndex}/${update.stageCount}"
                    }
                    if (update.speedMbps > 0f) {
                        live = update.speedMbps
                        samples = (samples + update.speedMbps).takeLast(30)
                    }
                }
                activeEngine = engine
                val result = engine.run()
                lastResult = result
                ping = result.pingMs
                jitter = result.jitterMs
                download = result.downloadMbps
                upload = result.uploadMbps ?: 0f
                loadedDownload = result.loadedDownloadMs
                loadedUpload = result.loadedUploadMs
                serverName = result.server.name
                live = result.downloadMbps
                phase = Phase.DONE
                activeEngine = null
                stageLabel = "Complete · ${result.bytesUsed / 1_000_000} MB transferred"
                stageProgress = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                phase = Phase.READY
                activeEngine = null
                live = 0f
                errorMessage = error.message ?: "The speed test could not be completed."
                stageLabel = "Test failed"
            }
        }
    }

    Box(Modifier.fillMaxSize().background(backgroundStops.last())) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(backgroundStops))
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
                    IconButton(onClick = { settingsOpen = true }) {
                        Icon(Icons.Rounded.Settings, "Advanced settings", tint = accent, modifier = Modifier.size(21.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip("●", if (running) "Testing" else "Ready", if (running) Green else Muted, Modifier.weight(1f))
                StatusChip("⌁", if (serverName.length > 24) serverName.take(21) + "…" else serverName, Muted, Modifier.weight(1f))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    .glassSurface(Cell).padding(top = 18.dp, bottom = 17.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 16.dp.toPx()
                        val inset = stroke / 2 + 2.dp.toPx()
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        drawArc(Color(0x5C787880), 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                        if (animatedFraction > .002f) drawArc(
                            Brush.sweepGradient(listOf(gaugeColor.copy(alpha = .42f), gaugeColor, gaugeColor)),
                            135f, 270f * animatedFraction, false, Offset(inset, inset), arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when (phase) { Phase.PING -> "PING"; Phase.UPLOAD -> "UPLOAD"; else -> "DOWNLOAD" }, color = gaugeColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                        val gaugeShown = if (unitName == "MB/s") animatedValue / 8f else animatedValue
                        Text(if (phase == Phase.PING) animatedValue.roundToInt().toString() else formatSpeed(gaugeShown), color = Ink, fontSize = 53.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp, lineHeight = 59.sp)
                        Text(if (phase == Phase.PING) "ms" else unitName, color = Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (running) Text("LIVE NETWORK MEASUREMENT", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 5.dp))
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
                PhasePill("Download", phase.ordinal >= Phase.DOWNLOAD.ordinal, phase == Phase.DOWNLOAD, Modifier.weight(1f), accent)
                if (uploadEnabled) PhasePill("Upload", phase == Phase.DONE, phase == Phase.UPLOAD, Modifier.weight(1f), Green)
            }
            if (phase == Phase.DONE) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResultTile("Download", download, accent, Icons.Rounded.CloudDownload, Modifier.weight(1f), unitName)
                    if (lastResult?.uploadMbps != null) ResultTile("Upload", upload, Green, Icons.Rounded.CloudUpload, Modifier.weight(1f), unitName)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                    MetricRow("Ping", "${formatDecimal(ping)} ms")
                    MetricRow("Jitter", "${formatDecimal(jitter)} ms")
                    MetricRow("Loaded download", loadedDownload?.let { "${formatDecimal(it)} ms" } ?: "—")
                    if (uploadEnabled) MetricRow("Loaded upload", loadedUpload?.let { "${formatDecimal(it)} ms" } ?: "—")
                    val loadedMax = listOfNotNull(loadedDownload, loadedUpload).maxOrNull()
                    MetricRow("Bufferbloat", loadedMax?.let { "+${formatDecimal((it - ping).coerceAtLeast(0f))} ms" } ?: "—", last = true)
                }
                Text("CONNECTION QUALITY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 22.dp, bottom = 10.dp))
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                    QualityRow("Streaming", qualityBars(download, 5f, 25f, 50f, 100f), Green)
                    QualityRow("Gaming", latencyBars(ping), Green, !uploadEnabled)
                    if (uploadEnabled) QualityRow("Video calls", minOf(qualityBars(upload, 1f, 3f, 8f, 20f), latencyBars(ping)), Green, true)
                }
            }
            Text("SERVER", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 22.dp, bottom = 10.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glassSurface(Cell)) {
                MetricRow("Test server", lastResult?.colo ?: serverName)
                MetricRow("Provider", lastResult?.provider?.name ?: providerName)
                lastResult?.clientIp?.let { MetricRow("Public IP", it) }
                lastResult?.network?.let { MetricRow("Network", it) }
                MetricRow("Data used", lastResult?.let { "${it.bytesUsed / 1_000_000} MB" } ?: "—")
                MetricRow("Duration", lastResult?.let { "${it.elapsedMs / 1000.0}s" } ?: "—", last = true)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)
                    .glassSurface(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Test profile", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${profileName.lowercase().replaceFirstChar { it.uppercase() }} · ${if (saveData) "Data saver" else "Standard"} · ${if (uploadEnabled) "Upload on" else "Download only"}", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = { settingsOpen = true }) { Text("CUSTOMIZE", color = accent, fontWeight = FontWeight.Bold) }
            }
            errorMessage?.let { message ->
                Text(message, color = Color(0xFFFF7B72), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp))
            }
            Button(
                onClick = { startTest() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp)
                    .shadow(if (running) 0.dp else 14.dp, Capsule, ambientColor = Blue.copy(alpha = .35f), spotColor = Blue.copy(alpha = .35f)),
                shape = Capsule,
                colors = ButtonDefaults.buttonColors(containerColor = if (running) Glass else accent, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(0.dp)
            ) {
                Text(if (running) "STOP TEST" else if (phase == Phase.DONE) "TEST AGAIN" else "START TEST", fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            if (stageLabel.isNotBlank()) {
                Text(stageLabel, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
                if (running) LinearProgressIndicator(progress = { stageProgress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 5.dp), color = accent, trackColor = Color(0x334A5362))
            }
            Text("$providerName · Progressive test · ${if (uploadEnabled) "Download + Upload" else "Download only"}", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Advanced test settings", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TEST ENGINE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    SettingChoice("LibreSpeed community", providerName == "LIBRESPEED") { providerName = "LIBRESPEED"; saveString("provider", providerName) }
                    SettingChoice("Cloudflare Network Quality", providerName == "CLOUDFLARE") { providerName = "CLOUDFLARE"; saveString("provider", providerName) }
                    if (providerName == "CLOUDFLARE") {
                        OutlinedTextField(
                            value = tokenBrokerUrl,
                            onValueChange = { tokenBrokerUrl = it; saveString("cloudflare_broker", it) },
                            label = { Text("HTTPS token broker URL") },
                            placeholder = { Text("https://your-worker.example/token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = brokerAccessKey,
                            onValueChange = { brokerAccessKey = it; saveString("cloudflare_broker_key", it) },
                            label = { Text("Worker access key") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Cloudflare now requires short-lived tokens. Store the Cloudflare API token only as a Worker secret; this app sends the separate access key to your broker.", color = Muted, fontSize = 11.sp)
                    }
                    HorizontalDivider(color = Line)
                    Text("TEST PROFILE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    SettingChoice("Lite · lower data use", profileName == "LITE") { profileName = "LITE"; saveString("profile", profileName) }
                    SettingChoice("Balanced · recommended", profileName == "BALANCED") { profileName = "BALANCED"; saveString("profile", profileName) }
                    SettingChoice("Maximum · longer / heavier", profileName == "MAXIMUM") { profileName = "MAXIMUM"; saveString("profile", profileName) }
                    HorizontalDivider(color = Line)
                    SettingSwitch("Run upload test", "Turn off to run download and latency only", uploadEnabled) { uploadEnabled = it; saveBoolean("upload_enabled", it) }
                    SettingSwitch("Data saver", "Reduce total transferred bytes", saveData) { saveData = it; saveBoolean("data_saver", it) }
                    HorizontalDivider(color = Line)
                    Text("SPEED UNIT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    SettingChoice("Mbps", unitName == "Mbps") { unitName = "Mbps"; saveString("unit", unitName) }
                    SettingChoice("MB/s", unitName == "MB/s") { unitName = "MB/s"; saveString("unit", unitName) }
                    HorizontalDivider(color = Line)
                    Text("ACCENT COLOR", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    listOf("Blue", "Purple", "Green", "Cyan").forEach { color ->
                        SettingChoice(color, accentName == color) { accentName = color; saveString("accent", color) }
                    }
                    HorizontalDivider(color = Line)
                    Text("BACKGROUND", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    listOf("Midnight", "AMOLED", "Graphite").forEach { theme ->
                        SettingChoice(theme, themeName == theme) { themeName = theme; saveString("theme", theme) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("DONE") } },
            containerColor = Color(0xFF171B24),
            titleContentColor = Ink,
            textContentColor = Ink
        )
    }

}

@Composable
private fun StatusChip(symbol: String, label: String, tint: Color, modifier: Modifier) {
    Row(modifier.height(32.dp).glassSurface(Capsule).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(symbol, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PhasePill(label: String, done: Boolean, active: Boolean, modifier: Modifier, activeColor: Color = Blue) {
    val bg = if (active) activeColor else GlassSoft
    Row(modifier.height(36.dp).clip(Capsule).background(bg).border(1.dp, if (active) activeColor else Line, Capsule), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (done && !active) Icon(Icons.Rounded.Check, null, tint = Green, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(if (done && !active) 5.dp else 0.dp))
        Text(label, color = if (active) Color.White else if (done) Ink else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ResultTile(title: String, value: Float, tint: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, unit: String) {
    Column(modifier.glassSurface(Cell).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(27.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
            Text(title, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val shown = if (unit == "MB/s") value / 8f else value
            Text(formatSpeed(shown), color = Ink, fontSize = 29.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp, maxLines = 1)
            Text(unit, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 5.dp))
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
    this.clip(shape).background(Glass)
        .border(1.dp, Brush.linearGradient(0f to Color(0x94FFFFFF), 0.28f to Color(0x12FFFFFF), 0.48f to Color.Transparent, 0.64f to Color.Transparent, 1f to Color(0x42FFFFFF)), shape)

private fun formatSpeed(value: Float): String = when {
    value >= 100 -> value.roundToInt().toString()
    value >= 10 -> String.format(Locale.US, "%.1f", value)
    else -> String.format(Locale.US, "%.2f", value)
}
private fun formatDecimal(value: Float): String = String.format(Locale.US, "%.1f", value)


private fun qualityBars(value: Float, a: Float, b: Float, c: Float, d: Float): Int = when {
    value <= 0f -> 0
    value < a -> 1
    value < b -> 2
    value < c -> 3
    value < d -> 4
    else -> 5
}

private fun latencyBars(value: Float): Int = when {
    value <= 0f -> 0
    value <= 20f -> 5
    value <= 40f -> 4
    value <= 80f -> 3
    value <= 150f -> 2
    else -> 1
}

 
@Composable
private fun SettingChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) Color(0x222F9BFF) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, color = Ink, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp).weight(1f))
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

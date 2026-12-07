package com.mmdamh.speedtest.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mmdamh.speedtest.R
import com.mmdamh.speedtest.TestPhase
import com.mmdamh.speedtest.TestUiState
import com.mmdamh.speedtest.core.ErrorCode
import com.mmdamh.speedtest.core.TestProvider
import com.mmdamh.speedtest.data.AppSettings
import com.mmdamh.speedtest.data.SpeedUnit

private enum class Slot { BUDGET, SERVER, PING, LIVE, RESULT, ERROR }

private fun slotFor(phase: TestPhase) = when (phase) {
    TestPhase.IDLE -> Slot.BUDGET
    TestPhase.SERVER -> Slot.SERVER
    TestPhase.PING -> Slot.PING
    TestPhase.DOWNLOAD, TestPhase.UPLOAD -> Slot.LIVE
    TestPhase.DONE -> Slot.RESULT
    TestPhase.ERROR -> Slot.ERROR
}

@Composable
fun TestScreen(
    state: TestUiState,
    settings: AppSettings,
    onBudgetChange: (Int) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current
    val unit = settings.unit
    val shown = when (state.phase) {
        TestPhase.DOWNLOAD, TestPhase.UPLOAD -> state.liveMbps
        TestPhase.DONE -> state.downMbps ?: 0f
        else -> 0f
    }
    val unitText = stringResource(if (unit == SpeedUnit.MBYTES) R.string.unit_mbytes else R.string.unit_mbps)
    val caption = stringResource(
        when (state.phase) {
            TestPhase.IDLE -> R.string.gauge_idle
            TestPhase.SERVER -> R.string.gauge_server
            TestPhase.PING -> R.string.gauge_ping
            TestPhase.DOWNLOAD -> R.string.gauge_download
            TestPhase.UPLOAD -> R.string.gauge_upload
            TestPhase.DONE -> R.string.gauge_done
            TestPhase.ERROR -> R.string.gauge_error
        }
    )
    val valueText = if (shown <= 0f) "0" else fmtSpeed(shown, unit)

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), style = AppType.largeTitle, color = palette.ink, modifier = Modifier.weight(1f))
            Text(
                stringResource(if (settings.provider == TestProvider.CLOUDFLARE) R.string.engine_cloudflare else R.string.engine_librespeed),
                style = AppType.caption,
                color = palette.inkSecondary,
                modifier = Modifier
                    .liquidGlass(CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        Stepper(state)

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Gauge(
                mbps = shown,
                valueText = valueText,
                unitText = unitText,
                caption = caption,
                description = "$caption, $valueText $unitText",
                modifier = Modifier.fillMaxWidth(0.74f)
            )
        }

        // Slot B has a fixed height, so swapping its content never moves anything below it.
        Box(
            Modifier
                .fillMaxWidth()
                .height(196.dp)
                .liquidGlass(RoundedCornerShape(26.dp))
                .padding(16.dp)
        ) {
            AnimatedContent(
                targetState = slotFor(state.phase),
                transitionSpec = {
                    (fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(220, delayMillis = 60), initialScale = 0.98f)) togetherWith
                        fadeOut(tween(120))
                },
                label = "slot"
            ) { slot ->
                when (slot) {
                    Slot.BUDGET -> BudgetSlot(settings, onBudgetChange)
                    Slot.SERVER -> ServerSlot(state)
                    Slot.PING -> PingSlot(state)
                    Slot.LIVE -> LiveSlot(state, unit)
                    Slot.RESULT -> VerdictSlot(state, unit)
                    Slot.ERROR -> ErrorSlot(state)
                }
            }
        }

        MetricGrid(state, unit)
    }
}

@Composable
private fun BudgetSlot(settings: AppSettings, onChange: (Int) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        DataBudgetControl(settings.dataBudgetMb, onChange)
        Text(stringResource(R.string.budget_hint), style = AppType.caption, color = palette.inkTertiary)
    }
}

@Composable
private fun ServerSlot(state: TestUiState) {
    val palette = LocalPalette.current
    val reduceMotion = rememberReduceMotion()
    val pulse = rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(
        initialValue = if (reduceMotion) 1f else 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(12.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(CircleShape)
                .background(palette.accent)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (state.provider == TestProvider.CLOUDFLARE) stringResource(R.string.slot_server_cloudflare)
            else if (state.candidates > 0) stringResource(R.string.slot_server_checking, state.candidates)
            else stringResource(R.string.slot_server_loading),
            style = AppType.callout,
            color = palette.inkSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PingSlot(state: TestUiState) {
    val palette = LocalPalette.current
    val total = state.probeCount.coerceAtLeast(1)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.slot_ping_title), style = AppType.headline, color = palette.ink, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.slot_ping_count, state.probes, total),
                style = AppType.caption, color = palette.inkTertiary
            )
        }
        Spacer(Modifier.height(18.dp))
        // These dots are a progress indicator, not data: one per probe sent.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(total) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(if (i < state.probes) palette.accent else Color.White.copy(alpha = 0.10f))
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.slot_ping_value, fmtMs(state.pingMs)),
            style = AppType.callout, color = palette.inkSecondary
        )
    }
}

@Composable
private fun LiveSlot(state: TestUiState, unit: SpeedUnit) {
    val palette = LocalPalette.current
    val upload = state.phase == TestPhase.UPLOAD
    val unitLabel = stringResource(if (unit == SpeedUnit.MBYTES) R.string.unit_mbytes else R.string.unit_mbps)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (upload) R.string.slot_live_upload else R.string.slot_live_download),
                style = AppType.headline, color = palette.ink, modifier = Modifier.weight(1f)
            )
            Text("${fmtSpeed(state.liveMbps, unit)} $unitLabel", style = AppType.caption, color = palette.inkTertiary)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(alpha = 0.22f))
        ) {
            LiveChart(state.samples, state.expectedSamples, upload, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.slot_live_data, fmtMb(state.bytesUsed), fmtMb(state.budgetBytes)),
            style = AppType.caption, color = palette.inkTertiary
        )
    }
}

@Composable
private fun VerdictSlot(state: TestUiState, unit: SpeedUnit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val down = state.downMbps ?: 0f
    val up = state.upMbps
    val ping = state.pingMs ?: 0f
    val jitter = state.jitterMs ?: 0f
    val (gradeRes, gradeColor) = when {
        down >= 100f -> R.string.grade_excellent to palette.good
        down >= 25f -> R.string.grade_great to palette.accent
        down >= 10f -> R.string.grade_ok to palette.warn
        else -> R.string.grade_slow to palette.bad
    }
    val uses = listOf(
        R.string.use_video to (down >= 25f),
        R.string.use_calls to (down >= 5f && (up == null || up >= 3f) && ping < 150f),
        R.string.use_gaming to (ping < 60f && jitter < 15f),
        R.string.use_downloads to (down >= 50f)
    )
    val shareText = stringResource(
        R.string.share_text,
        fmtSpeed(state.downMbps, unit),
        stringResource(if (unit == SpeedUnit.MBYTES) R.string.unit_mbytes else R.string.unit_mbps),
        if (up != null) fmtSpeed(up, unit) else "—",
        fmtMs(state.pingMs),
        state.server.orEmpty()
    )
    val shareLabel = stringResource(R.string.action_share)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.verdict_title), style = AppType.caption, color = palette.inkTertiary)
                Text(stringResource(gradeRes), style = AppType.title, color = gradeColor)
            }
            Box(
                Modifier
                    .size(44.dp)
                    .pressable(onClick = { share(context, shareText, shareLabel) }, onClickLabel = shareLabel)
                    .liquidGlass(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Share, contentDescription = shareLabel, tint = palette.ink, modifier = Modifier.size(20.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            uses.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, ok) -> UseChip(label, ok, Modifier.weight(1f)) }
                }
            }
        }
        Text(
            stringResource(R.string.verdict_data, fmtMb(state.bytesUsed), fmtMb(state.budgetBytes)),
            style = AppType.caption, color = palette.inkTertiary
        )
    }
}

@Composable
private fun UseChip(label: Int, ok: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val name = stringResource(label)
    val state = stringResource(if (ok) R.string.use_ok else R.string.use_not_ok)
    Row(
        modifier
            .liquidGlass(CircleShape, tint = if (ok) palette.good else Color.White, fill = if (ok) 1.2f else 0.6f)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (ok) Icons.Rounded.Check else Icons.Rounded.Close,
            contentDescription = state,
            tint = if (ok) palette.good else palette.inkTertiary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(name, style = AppType.caption, color = if (ok) palette.ink else palette.inkSecondary, maxLines = 1)
    }
}

@Composable
private fun ErrorSlot(state: TestUiState) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = palette.bad, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Text(stringResource(errorMessage(state.error)), style = AppType.callout, color = palette.ink, textAlign = TextAlign.Center)
        if (!state.errorDetail.isNullOrBlank() && state.error == ErrorCode.HTTP) {
            Text(state.errorDetail, style = AppType.caption, color = palette.inkTertiary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.error_hint), style = AppType.caption, color = palette.inkTertiary, textAlign = TextAlign.Center)
    }
}

private fun errorMessage(code: ErrorCode?): Int = when (code) {
    ErrorCode.NO_SERVERS -> R.string.error_no_servers
    ErrorCode.NO_SERVER_REACHABLE -> R.string.error_no_server_reachable
    ErrorCode.NOT_ENOUGH_LATENCY -> R.string.error_not_enough_latency
    ErrorCode.UPLOAD_TOO_LARGE -> R.string.error_upload_too_large
    ErrorCode.NO_DATA -> R.string.error_no_data
    ErrorCode.HTTP -> R.string.error_http
    ErrorCode.ENGINE_UNAVAILABLE -> R.string.error_engine_unavailable
    ErrorCode.NETWORK, null -> R.string.error_network
}

private fun share(context: Context, text: String, label: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, label)) }
}

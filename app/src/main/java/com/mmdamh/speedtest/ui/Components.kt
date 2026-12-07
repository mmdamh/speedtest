package com.mmdamh.speedtest.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mmdamh.speedtest.R
import com.mmdamh.speedtest.TestPhase
import com.mmdamh.speedtest.TestUiState
import com.mmdamh.speedtest.data.AppSettings
import com.mmdamh.speedtest.data.SpeedUnit
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// ---- progress steps -----------------------------------------------------------------------

@Composable
fun Stepper(state: TestUiState, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val steps = buildList {
        add(TestPhase.SERVER to R.string.step_server)
        add(TestPhase.PING to R.string.step_ping)
        add(TestPhase.DOWNLOAD to R.string.step_download)
        if (state.uploadEnabled) add(TestPhase.UPLOAD to R.string.step_upload)
    }
    val order = listOf(TestPhase.SERVER, TestPhase.PING, TestPhase.DOWNLOAD, TestPhase.UPLOAD)
    val current = order.indexOf(state.phase)
    val finishedAll = state.phase == TestPhase.DONE
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEach { (phase, label) ->
            val index = order.indexOf(phase)
            val done = finishedAll || (current >= 0 && current > index)
            val active = current == index
            val target = if (done) 1f else if (active) state.phaseProgress else 0f
            val fill by animateFloatAsState(target, tween(160, easing = LinearEasing), label = "step")
            val color = if (phase == TestPhase.UPLOAD) palette.accent2 else palette.accent
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .drawBehind { drawRect(color, size = Size(size.width * fill, size.height)) }
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(label),
                    style = AppType.caption,
                    color = if (active) palette.ink else if (done) palette.inkSecondary else palette.inkTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

// ---- metric cards -------------------------------------------------------------------------

@Composable
fun MetricGrid(state: TestUiState, unit: SpeedUnit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val unitLabel = stringResource(if (unit == SpeedUnit.MBYTES) R.string.unit_mbytes else R.string.unit_mbps)
    val ms = stringResource(R.string.unit_ms)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard(
                R.string.metric_download, fmtSpeed(state.downMbps, unit), unitLabel,
                active = state.phase == TestPhase.DOWNLOAD, tint = palette.accent, modifier = Modifier.weight(1f)
            )
            if (state.uploadEnabled) {
                MetricCard(
                    R.string.metric_upload, fmtSpeed(state.upMbps, unit), unitLabel,
                    active = state.phase == TestPhase.UPLOAD, tint = palette.accent2, modifier = Modifier.weight(1f)
                )
            } else {
                MetricCard(
                    R.string.metric_loaded, fmtMs(state.loadedMs), ms,
                    active = false, tint = palette.accent2, modifier = Modifier.weight(1f)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard(
                R.string.metric_ping, fmtMs(state.pingMs), ms,
                active = state.phase == TestPhase.PING, tint = palette.accent, modifier = Modifier.weight(1f)
            )
            MetricCard(
                R.string.metric_jitter, fmtMs(state.jitterMs), ms,
                active = state.phase == TestPhase.PING, tint = palette.accent, modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MetricCard(
    label: Int,
    value: String,
    unit: String,
    active: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current
    val fill by animateFloatAsState(if (active) 2.2f else 1f, tween(220), label = "metric")
    val name = stringResource(label)
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(22.dp), tint = if (active) tint else Color.White, fill = fill)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$name $value $unit" },
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(name, style = AppType.caption, color = palette.inkSecondary, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(value, style = AppType.metric, color = palette.ink, maxLines = 1)
            Text(unit, style = AppType.caption, color = palette.inkTertiary, modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
        }
    }
}

// ---- selectors ----------------------------------------------------------------------------

/**
 * A glass capsule with a lit pill that slides under the selected item. The slide is an offset
 * read in the layout phase, and `offset { }` mirrors in RTL, so index 0 is always at the start.
 */
@Composable
fun SlidingSelector(
    count: Int,
    selected: Int,
    height: Dp,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalPalette.current
    BoxWithConstraints(
        modifier
            .height(height)
            .liquidGlass(CircleShape)
            .padding(4.dp)
    ) {
        val itemWidth = maxWidth / count
        val x by animateDpAsState(itemWidth * selected, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "slide")
        Box(
            Modifier
                .width(itemWidth)
                .fillMaxHeight()
                .offset { IntOffset(x.roundToPx(), 0) }
                .liquidGlass(CircleShape, tint = palette.accent, fill = 2.6f)
        )
        Row(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val haptics = LocalHaptics.current
    SlidingSelector(options.size, selected, 44.dp, modifier) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pressable(
                        onClick = { if (i != selected) { haptics.tick(); onSelect(i) } },
                        role = Role.RadioButton,
                        pressedScale = 0.97f
                    )
                    .semantics { this.selected = i == selected },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, style = AppType.callout, maxLines = 1,
                    color = if (i == selected) palette.ink else palette.inkSecondary
                )
            }
        }
    }
}

// ---- data limit ---------------------------------------------------------------------------

private val BUDGET_PRESETS = listOf(20, 50, 100, 200, 500)
private const val BUDGET_STEP = 5

/** The one number the user controls: the most data a whole test may use. */
@Composable
fun DataBudgetControl(valueMb: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val haptics = LocalHaptics.current
    var editing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.budget_title)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = AppType.headline, color = palette.ink, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.budget_value, valueMb),
                style = AppType.callout,
                color = palette.ink,
                modifier = Modifier
                    .pressable(onClick = { editing = true }, onClickLabel = stringResource(R.string.budget_edit_title))
                    .liquidGlass(CircleShape, tint = palette.accent, fill = 1.6f)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
        Slider(
            value = valueMb.toFloat(),
            onValueChange = { raw ->
                val snapped = ((raw / BUDGET_STEP).roundToInt() * BUDGET_STEP)
                    .coerceIn(AppSettings.MIN_BUDGET_MB, AppSettings.MAX_BUDGET_MB)
                if (snapped != valueMb) {
                    haptics.tick()
                    onChange(snapped)
                }
            },
            valueRange = AppSettings.MIN_BUDGET_MB.toFloat()..AppSettings.MAX_BUDGET_MB.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = palette.ink,
                activeTrackColor = palette.accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            ),
            modifier = Modifier.semantics { contentDescription = title }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BUDGET_PRESETS.forEach { preset ->
                val on = preset == valueMb
                Box(
                    Modifier
                        .weight(1f)
                        .height(32.dp)
                        .pressable(onClick = { if (!on) { haptics.tick(); onChange(preset) } }, role = Role.RadioButton, pressedScale = 0.95f)
                        .liquidGlass(CircleShape, tint = if (on) palette.accent else Color.White, fill = if (on) 2.4f else 0.8f)
                        .semantics { this.selected = on },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        preset.toString(), style = AppType.caption, maxLines = 1,
                        color = if (on) palette.ink else palette.inkSecondary
                    )
                }
            }
        }
    }
    if (editing) {
        BudgetDialog(valueMb, onDismiss = { editing = false }, onSave = { onChange(it); editing = false })
    }
}

@Composable
private fun BudgetDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val palette = LocalPalette.current
    var text by remember { mutableStateOf(current.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in AppSettings.MIN_BUDGET_MB..AppSettings.MAX_BUDGET_MB
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1C1D24),
        title = { Text(stringResource(R.string.budget_edit_title), style = AppType.title, color = palette.ink) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { v -> text = v.filter(Char::isDigit).take(4) },
                singleLine = true,
                isError = !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                suffix = { Text(stringResource(R.string.unit_mb)) },
                supportingText = {
                    Text(stringResource(R.string.budget_edit_hint, AppSettings.MIN_BUDGET_MB, AppSettings.MAX_BUDGET_MB))
                }
            )
        },
        confirmButton = {
            TextButton(onClick = { if (valid) onSave(parsed!!) }, enabled = valid) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

// ---- dock and tab bar ---------------------------------------------------------------------

/**
 * The primary action. It never moves: it sits in the same place whatever the test is doing.
 * Stop ignores taps for 700 ms after a test starts, so a double tap can't cancel it by accident.
 */
@Composable
fun StartDock(running: Boolean, onStart: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val haptics = LocalHaptics.current
    var locked by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if (running) {
            locked = true
            delay(700)
            locked = false
        } else {
            locked = false
        }
    }
    val enabled = !(running && locked)
    Box(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .pressable(
                onClick = {
                    if (running) {
                        haptics.reject(); onStop()
                    } else {
                        haptics.soft(); onStart()
                    }
                },
                enabled = enabled,
                pressedScale = 0.97f
            )
    ) {
        Crossfade(targetState = running, animationSpec = tween(180), label = "dock", modifier = Modifier.fillMaxSize()) { isRunning ->
            if (isRunning) {
                DockFace(
                    Modifier.liquidGlass(CircleShape, tint = palette.bad, fill = 2.4f),
                    Icons.Rounded.Stop, R.string.action_stop
                )
            } else {
                DockFace(
                    Modifier
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(palette.accent, palette.accent2))),
                    Icons.Rounded.PlayArrow, R.string.action_start
                )
            }
        }
    }
}

@Composable
private fun DockFace(modifier: Modifier, icon: ImageVector, label: Int) {
    Row(
        modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), style = AppType.headline, color = Color.White)
    }
}

enum class Tab(val icon: ImageVector, val label: Int) {
    TEST(Icons.Rounded.Speed, R.string.tab_test),
    HISTORY(Icons.Rounded.History, R.string.tab_history),
    SETTINGS(Icons.Rounded.Settings, R.string.tab_settings)
}

@Composable
fun TabBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val haptics = LocalHaptics.current
    SlidingSelector(Tab.entries.size, selected.ordinal, 62.dp, modifier) {
        Tab.entries.forEach { tab ->
            val on = tab == selected
            val name = stringResource(tab.label)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pressable(
                        onClick = { if (!on) { haptics.tick(); onSelect(tab) } },
                        role = Role.Tab,
                        pressedScale = 0.94f
                    )
                    .semantics { this.selected = on; contentDescription = name },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    tab.icon, contentDescription = null, modifier = Modifier.size(24.dp),
                    tint = if (on) palette.ink else palette.inkTertiary
                )
                Text(
                    name, style = AppType.caption, maxLines = 1, textAlign = TextAlign.Center,
                    color = if (on) palette.ink else palette.inkTertiary
                )
            }
        }
    }
}

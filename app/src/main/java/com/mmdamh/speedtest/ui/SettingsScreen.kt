package com.mmdamh.speedtest.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mmdamh.speedtest.R
import com.mmdamh.speedtest.core.TestProvider
import com.mmdamh.speedtest.data.AccentColor
import com.mmdamh.speedtest.data.AppSettings
import com.mmdamh.speedtest.data.BackgroundTheme
import com.mmdamh.speedtest.data.SpeedUnit

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.tab_settings), style = AppType.largeTitle, color = palette.ink, modifier = Modifier.padding(bottom = 8.dp))

        Section(R.string.settings_engine) {
            val providers = listOf(TestProvider.LIBRESPEED, TestProvider.CLOUDFLARE)
            SegmentedControl(
                listOf(stringResource(R.string.engine_librespeed), stringResource(R.string.engine_cloudflare)),
                providers.indexOf(settings.provider),
                { i -> onChange { it.copy(provider = providers[i]) } }
            )
            Text(
                stringResource(
                    if (settings.provider == TestProvider.CLOUDFLARE) R.string.engine_cloudflare_desc else R.string.engine_librespeed_desc
                ),
                style = AppType.caption, color = palette.inkSecondary
            )
        }

        Section(R.string.settings_data) {
            DataBudgetControl(settings.dataBudgetMb, onChange = { mb -> onChange { it.copy(dataBudgetMb = mb) } })
            Text(stringResource(R.string.budget_hint), style = AppType.caption, color = palette.inkTertiary)
            SwitchRow(R.string.settings_upload, R.string.settings_upload_desc, settings.uploadEnabled) { on ->
                onChange { it.copy(uploadEnabled = on) }
            }
        }

        Section(R.string.settings_units) {
            val units = listOf(SpeedUnit.MBPS, SpeedUnit.MBYTES)
            SegmentedControl(
                listOf(stringResource(R.string.unit_mbps), stringResource(R.string.unit_mbytes)),
                units.indexOf(settings.unit),
                { i -> onChange { it.copy(unit = units[i]) } }
            )
        }

        Section(R.string.settings_appearance) {
            AccentPicker(settings.accent) { a -> onChange { it.copy(accent = a) } }
            val backgrounds = listOf(BackgroundTheme.MIDNIGHT, BackgroundTheme.AMOLED, BackgroundTheme.GRAPHITE)
            SegmentedControl(
                listOf(
                    stringResource(R.string.bg_midnight), stringResource(R.string.bg_amoled), stringResource(R.string.bg_graphite)
                ),
                backgrounds.indexOf(settings.background),
                { i -> onChange { it.copy(background = backgrounds[i]) } }
            )
            SwitchRow(R.string.settings_haptics, null, settings.haptics) { on -> onChange { it.copy(haptics = on) } }
        }

        Section(R.string.settings_about) {
            Text(stringResource(R.string.about_version, versionName(LocalContext.current)), style = AppType.callout, color = palette.ink)
            Text(stringResource(R.string.about_privacy), style = AppType.caption, color = palette.inkSecondary)
            Text(stringResource(R.string.about_licenses), style = AppType.caption, color = palette.inkTertiary)
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(title), style = AppType.caption, color = palette.inkSecondary,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp)
        )
        Column(
            Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(24.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content() }
    }
}

@Composable
private fun SwitchRow(title: Int, description: Int?, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val haptics = LocalHaptics.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = AppType.body, color = palette.ink)
            if (description != null) Text(stringResource(description), style = AppType.caption, color = palette.inkSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = { haptics.tick(); onChecked(it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

private fun accentName(accent: AccentColor) = when (accent) {
    AccentColor.BLUE -> R.string.accent_blue
    AccentColor.PURPLE -> R.string.accent_purple
    AccentColor.GREEN -> R.string.accent_green
    AccentColor.CYAN -> R.string.accent_cyan
    AccentColor.AMBER -> R.string.accent_amber
}

@Composable
private fun AccentPicker(selected: AccentColor, onSelect: (AccentColor) -> Unit) {
    val haptics = LocalHaptics.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        AccentColor.entries.forEach { accent ->
            val colors = paletteFor(accent, BackgroundTheme.MIDNIGHT)
            val on = accent == selected
            val name = stringResource(accentName(accent))
            Box(
                Modifier
                    .size(48.dp)
                    .pressable(onClick = { if (!on) { haptics.tick(); onSelect(accent) } }, role = Role.RadioButton, pressedScale = 0.9f)
                    .semantics { this.selected = on; contentDescription = name },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(if (on) 42.dp else 34.dp)
                        .border(if (on) 2.dp else 0.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        .padding(if (on) 4.dp else 0.dp)
                        .background(Brush.linearGradient(listOf(colors.accent, colors.accent2)), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty()

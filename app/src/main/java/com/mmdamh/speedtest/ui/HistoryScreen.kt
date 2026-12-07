package com.mmdamh.speedtest.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mmdamh.speedtest.R
import com.mmdamh.speedtest.data.HistoryEntry
import com.mmdamh.speedtest.data.SpeedUnit
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(
    history: List<HistoryEntry>,
    unit: SpeedUnit,
    onClear: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current
    var confirm by remember { mutableStateOf(false) }
    val unitLabel = stringResource(if (unit == SpeedUnit.MBYTES) R.string.unit_mbytes else R.string.unit_mbps)
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding()
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                Text(stringResource(R.string.tab_history), style = AppType.largeTitle, color = palette.ink, modifier = Modifier.weight(1f))
                if (history.isNotEmpty()) {
                    Text(
                        stringResource(R.string.history_clear),
                        style = AppType.callout,
                        color = palette.bad,
                        modifier = Modifier
                            .pressable(onClick = { confirm = true })
                            .liquidGlass(CircleShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
        if (history.isEmpty()) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = palette.inkTertiary, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.history_empty_title), style = AppType.headline, color = palette.ink)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.history_empty_body),
                        style = AppType.callout, color = palette.inkSecondary, textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            item {
                val average = history.map { it.downMbps }.average().toFloat()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(24.dp), tint = palette.accent, fill = 1.4f)
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.history_average), style = AppType.caption, color = palette.inkSecondary)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(fmtSpeed(average, unit), style = AppType.metric, color = palette.ink)
                            Text(unitLabel, style = AppType.caption, color = palette.inkTertiary, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                    Text(
                        stringResource(R.string.history_count, history.size),
                        style = AppType.callout, color = palette.inkSecondary
                    )
                }
            }
            items(history, key = { it.at }) { entry ->
                HistoryRow(entry, unit, unitLabel, dateFormat.format(Date(entry.at)))
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Color(0xFF1C1D24),
            title = { Text(stringResource(R.string.history_clear_title), style = AppType.title, color = palette.ink) },
            text = { Text(stringResource(R.string.history_clear_body), style = AppType.body, color = palette.inkSecondary) },
            confirmButton = {
                TextButton(onClick = { onClear(); confirm = false }) {
                    Text(stringResource(R.string.history_clear), color = palette.bad)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, unit: SpeedUnit, unitLabel: String, date: String) {
    val palette = LocalPalette.current
    val ms = stringResource(R.string.unit_ms)
    Column(
        Modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(date, style = AppType.caption, color = palette.inkSecondary, modifier = Modifier.weight(1f))
            Text(entry.server, style = AppType.caption, color = palette.inkTertiary, maxLines = 1)
        }
        Row {
            Stat(R.string.metric_download, fmtSpeed(entry.downMbps, unit), unitLabel, palette.accent, Modifier.weight(1f))
            Stat(R.string.metric_upload, fmtSpeed(entry.upMbps, unit), unitLabel, palette.accent2, Modifier.weight(1f))
            Stat(R.string.metric_ping, fmtMs(entry.pingMs), ms, palette.ink, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(label: Int, value: String, unit: String, color: Color, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier) {
        Text(stringResource(label), style = AppType.caption, color = palette.inkTertiary, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = AppType.headline, color = color, maxLines = 1)
            Text(unit, style = AppType.caption, color = palette.inkTertiary, maxLines = 1)
        }
    }
}

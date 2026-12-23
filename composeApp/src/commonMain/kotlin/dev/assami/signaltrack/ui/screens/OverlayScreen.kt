package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.components.SignalChart
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr

private const val WINDOW_MS = 10 * 60_000L
private const val BUCKETS = 120
private val COLORS = listOf(Color(0xFF2563EB), Color(0xFFDC2626), Color(0xFF16A34A), Color(0xFFD97706), Color(0xFF9333EA))

/** Courbes de 5 appareils au plus, sur la même chronologie (F-BLE-06). */
@Composable
fun OverlayScreen() {
    val graph = LocalGraph.current
    val devices by graph.store.observeTrackedDevices().collectAsState(emptyList())
    val now = rememberNow(5_000)
    var selected by remember { mutableStateOf(listOf<String>()) }
    var series by remember { mutableStateOf<List<List<Double>>>(emptyList()) }
    LaunchedEffect(selected, now) {
        val from = now - WINDOW_MS
        series =
            selected.map { id ->
                val byBucket =
                    graph.store
                        .measurements(id, from, now)
                        .groupBy { ((it.timestampMs - from) * BUCKETS / (WINDOW_MS + 1)).toInt() }
                var last = -100.0
                // Une tranche sans mesure retombe au plancher : l'appareil n'était pas entendu.
                List(BUCKETS) { i -> byBucket[i]?.map { it.rssiSmoothed }?.average()?.also { last = it } ?: if (byBucket[i - 1] != null) last else -100.0 }
            }
    }
    Screen(tr(UiStrings.compareCurves), back = true) {
        item { Text(tr(UiStrings.last10MinutesUpTo)) }
        item { SignalChart(emptyList(), others = series.mapIndexed { i, s -> s to COLORS[i] }) }
        devices.forEach { d ->
            item(key = d.id) {
                val index = selected.indexOf(d.id)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(index >= 0, { on -> selected = if (on) selected + d.id else selected - d.id }, enabled = index >= 0 || selected.size < 5)
                    Text(d.displayName, color = if (index >= 0) COLORS[index] else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

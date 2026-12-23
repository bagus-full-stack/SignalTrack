package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.wifi.HeatPoint
import dev.assami.signaltrack.core.wifi.heatColor
import dev.assami.signaltrack.core.wifi.heatmapSvg
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction

/** Carte de couverture (F-WIF-04, Android) : toucher le plan à l'endroit où l'on se trouve. */
@Composable
fun HeatmapScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    var points by remember { mutableStateOf<List<HeatPoint>>(emptyList()) }
    var pending by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(Unit) { points = graph.heatPoints() }
    fun save(next: List<HeatPoint>) { points = next; act { graph.saveHeatPoints(next) } }

    Screen(tr("Carte de couverture", "Coverage map"), back = true) {
        item { Text(tr("Placez-vous dans une pièce, touchez le plan à cet endroit et nommez le point.", "Stand in a room, tap the plan there and name the point.")) }
        item {
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f).border(1.dp, MaterialTheme.colorScheme.outline)
                    .pointerInput(Unit) { detectTapGestures { pending = Offset(it.x / size.width, it.y / size.height) } },
            ) {
                points.forEach { p ->
                    val color = Color(("FF" + heatColor(p.rssi).drop(1)).toLong(16))
                    drawCircle(color.copy(alpha = 0.5f), size.width * 0.08f, Offset(p.x * size.width, p.y * size.height))
                }
            }
        }
        points.forEach { p ->
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.name} · ${signalText(p.rssi)}", Modifier.weight(1f))
                    TextButton(onClick = { save(points - p) }) { Text(tr("Retirer", "Remove")) }
                }
            }
        }
        if (points.isNotEmpty()) item {
            TextButton(onClick = { act { graph.shareImage("signaltrack-carte.svg", heatmapSvg(points)) } }) { Text(tr("Exporter l'image", "Export image")) }
        }
    }

    pending?.let { at ->
        var name by remember(at) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(tr("Nom du point", "Point name")) },
            text = { OutlinedTextField(name, { name = it.take(30) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    pending = null
                    act {
                        val rssi = graph.wifi.sample()?.rssi ?: error("RSSI")
                        save(points + HeatPoint(at.x, at.y, rssi, name.trim()))
                    }
                }) { Text(tr("Mesurer ici", "Measure here")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
}

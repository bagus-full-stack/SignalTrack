package dev.assami.signaltrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.signal.chartSegments
import dev.assami.signaltrack.core.signal.nearestIndex
import dev.assami.signaltrack.ui.i18n.tr

/** Signal lissé (plein) et brut (pointillé) sur un axe du temps ; les trous de mesure sont grisés. */
@Composable
fun RssiChart(
    samples: List<Measurement>,
    fromMs: Long,
    toMs: Long,
    threshold: Int?,
) = CappedFont {
    var picked by remember { mutableStateOf<Long?>(null) }
    Column {
        val small = MaterialTheme.typography.labelSmall
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        // La valeur touchée remplace l'unité : même ligne, la carte ne bouge pas.
        val hit = picked?.takeIf { it >= fromMs }?.let { t -> samples.getOrNull(nearestIndex(samples.map { it.timestampMs }, t)) }
        Text(
            hit?.let { "${ago(toMs - it.timestampMs)} · ${it.rssiSmoothed.toInt()} dBm" }
                ?: tr("dBm · touchez la courbe pour lire une valeur", "dBm · tap the curve to read a value"),
            style = small,
            color = muted,
        )
        Plot(samples, fromMs, toMs, threshold, picked) { picked = it }
        Row(Modifier.fillMaxWidth().padding(start = 34.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(ago(toMs - fromMs), style = small, color = muted)
            Text(tr("maintenant", "now"), style = small, color = muted)
        }
    }
}

@Composable
private fun ago(ms: Long): String {
    val s = ms / 1000
    val value =
        when {
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min"
            else -> "${s / 3600} h"
        }
    return tr("il y a $value", "$value ago")
}

@Composable
private fun Plot(
    samples: List<Measurement>,
    fromMs: Long,
    toMs: Long,
    threshold: Int?,
    picked: Long?,
    onPick: (Long) -> Unit,
) {
    val line = MaterialTheme.colorScheme.primary
    val rawColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val gapColor = MaterialTheme.colorScheme.surfaceVariant
    val warn = MaterialTheme.colorScheme.error
    val labels = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val summary = samples.lastOrNull()?.let { "${it.rssiSmoothed.toInt()} dBm" } ?: "—"
    val pick by rememberUpdatedState(onPick)
    val from by rememberUpdatedState(fromMs)
    val to by rememberUpdatedState(toMs)

    fun PointerInputScope.timeAt(px: Float): Long {
        val left = 34.dp.toPx()
        return from + ((to - from) * ((px - left) / (size.width - left)).coerceIn(0f, 1f)).toLong()
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
            .pointerInput(Unit) { detectTapGestures { pick(timeAt(it.x)) } }
            // Glissement horizontal seulement : le défilement vertical de l'écran reste libre.
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> pick(timeAt(change.position.x)) } }
            .semantics { contentDescription = summary },
    ) {
        val left = 34.dp.toPx()
        val top = 8.dp.toPx()
        val plotH = size.height - 2 * top
        val span = (toMs - fromMs).coerceAtLeast(1)

        fun y(v: Double) = (top + plotH * (1 - (v.coerceIn(-100.0, -40.0) + 100) / 60)).toFloat()

        fun x(t: Long) = left + (size.width - left) * ((t - fromMs).toFloat() / span).coerceIn(0f, 1f)

        for (db in listOf(-40, -60, -80, -100)) {
            drawLine(grid, Offset(left, y(db.toDouble())), Offset(size.width, y(db.toDouble())), 1f)
            drawText(measurer, "$db", Offset(0f, y(db.toDouble()) - 8.dp.toPx()), labels)
        }
        threshold?.let {
            drawLine(
                warn,
                Offset(left, y(it.toDouble())),
                Offset(size.width, y(it.toDouble())),
                2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )
        }
        // Au-delà de 1/60 de la fenêtre (10 s au moins) sans mesure, on considère qu'il y a un trou.
        val segments = chartSegments(samples.map { it.timestampMs }, maxOf(10_000L, span / 60))
        segments.zipWithNext { a, b ->
            val x0 = x(samples[a.last].timestampMs)
            drawRect(gapColor, Offset(x0, top), Size(x(samples[b.first].timestampMs) - x0, plotH))
        }
        segments.forEach { seg ->
            // Pas plus d'un point par pixel.
            val step = maxOf(1, (seg.last - seg.first) / size.width.toInt().coerceAtLeast(1))

            fun path(value: (Measurement) -> Double) =
                Path().apply {
                    moveTo(x(samples[seg.first].timestampMs), y(value(samples[seg.first])))
                    for (i in seg.first..seg.last step step) lineTo(x(samples[i].timestampMs), y(value(samples[i])))
                }
            drawPath(
                path { it.rssiRaw.toDouble() },
                rawColor,
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
            )
            drawPath(path { it.rssiSmoothed }, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
        picked?.takeIf { it >= fromMs && samples.isNotEmpty() }?.let { t ->
            val m = samples[nearestIndex(samples.map { it.timestampMs }, t)]
            drawLine(rawColor, Offset(x(m.timestampMs), top), Offset(x(m.timestampMs), top + plotH), 1.dp.toPx())
            drawCircle(line, 6.dp.toPx(), Offset(x(m.timestampMs), y(m.rssiSmoothed)))
        }
        samples.lastOrNull()?.let { drawCircle(line, 4.dp.toPx(), Offset(x(it.timestampMs), y(it.rssiSmoothed))) }
    }
}

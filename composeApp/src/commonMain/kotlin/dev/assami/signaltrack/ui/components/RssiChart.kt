package dev.assami.signaltrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.signal.chartSegments

/** Signal lissé (plein) et brut (pointillé) sur un axe du temps ; les trous de mesure sont grisés. */
@Composable
fun RssiChart(
    samples: List<Measurement>,
    fromMs: Long,
    toMs: Long,
    threshold: Int?,
) = CappedFont { Plot(samples, fromMs, toMs, threshold) }

@Composable
private fun Plot(
    samples: List<Measurement>,
    fromMs: Long,
    toMs: Long,
    threshold: Int?,
) {
    val line = MaterialTheme.colorScheme.primary
    val rawColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val gapColor = MaterialTheme.colorScheme.surfaceVariant
    val warn = MaterialTheme.colorScheme.error
    val labels = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val summary = samples.lastOrNull()?.let { "${it.rssiSmoothed.toInt()} dBm" } ?: "—"
    Canvas(Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = summary }) {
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
        samples.lastOrNull()?.let { drawCircle(line, 4.dp.toPx(), Offset(x(it.timestampMs), y(it.rssiSmoothed))) }
    }
}

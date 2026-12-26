package dev.assami.signaltrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.scan.ScannedDevice
import dev.assami.signaltrack.core.signal.radarPosition
import dev.assami.signaltrack.ui.theme.Proximity
import dev.assami.signaltrack.ui.theme.isDark

private val TOUCH = 48.dp

/** Vous au centre ; chaque point est un appareil. Toucher un point le sélectionne. */
@Composable
fun Radar(
    devices: List<ScannedDevice>,
    selected: String?,
    label: @Composable (ScannedDevice) -> String,
    onSelect: (String) -> Unit,
) {
    val ring = MaterialTheme.colorScheme.outlineVariant
    val center = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val half = (maxWidth - TOUCH) / 2
        Canvas(Modifier.fillMaxSize()) {
            val radius = half.toPx()
            for (step in 1..3) drawCircle(ring, radius * step / 3, style = Stroke(1.dp.toPx()))
            drawCircle(center, 8.dp.toPx())
        }
        devices.forEach { d ->
            val (x, y) = radarPosition(d.platformId, d.smoothedRssi)
            val name = label(d)
            Box(
                Modifier
                    .offset(half + half * x, half + half * y)
                    .size(TOUCH)
                    .clip(CircleShape)
                    .clickable { onSelect(d.platformId) }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                val dot = Modifier.size(if (d.platformId == selected) 22.dp else 14.dp).clip(CircleShape)
                Box(
                    dot
                        .background(Proximity.color(d.proximity, isDark()))
                        .border(
                            if (d.platformId == selected) 3.dp else 0.dp,
                            MaterialTheme.colorScheme.onSurface,
                            CircleShape,
                        ),
                )
            }
        }
    }
}

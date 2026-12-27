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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.scan.ScannedDevice
import dev.assami.signaltrack.core.signal.ProximityThresholds
import dev.assami.signaltrack.core.signal.radarPosition
import dev.assami.signaltrack.core.signal.radarRadius
import dev.assami.signaltrack.ui.theme.Proximity
import dev.assami.signaltrack.ui.theme.isDark

private val TOUCH = 48.dp
private val LABEL = 140.dp

/** Vous au centre ; chaque point est un appareil. Toucher un point le sélectionne. */
@Composable
fun Radar(
    devices: List<ScannedDevice>,
    selected: String?,
    label: @Composable (ScannedDevice) -> String,
    onSelect: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val half = (maxWidth - TOUCH) / 2
        val middle = maxWidth / 2
        Zones(half)
        // Le sélectionné est dessiné en dernier, au-dessus des autres.
        devices.sortedBy { it.platformId == selected }.forEach { d ->
            key(d.platformId) {
                val (x, y) = radarPosition(d.platformId, d.smoothedRssi)
                Dot(d, d.platformId == selected, label(d), half + half * x, half + half * y, maxWidth) { onSelect(d.platformId) }
            }
        }
        val you = MaterialTheme.colorScheme.primary
        Box(
            Modifier
                .offset(middle - 10.dp, middle - 10.dp)
                .size(20.dp)
                .background(you, CircleShape)
                .border(4.dp, MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
}

/** Trois zones aux couleurs de la proximité, nommées : la lecture ne demande pas de légende. */
@Composable
private fun Zones(half: Dp) {
    val dark = isDark()
    val t = ProximityThresholds()
    val veryClose = radarRadius(t.veryCloseAbove.toDouble())
    val close = radarRadius(t.closeAbove.toDouble())
    val zones =
        listOf(
            Triple(ProximityLevel.FAR, 1f, (1f + close) / 2),
            Triple(ProximityLevel.CLOSE, close, (close + veryClose) / 2),
            Triple(ProximityLevel.VERY_CLOSE, veryClose, veryClose * 0.65f),
        )
    val surface = MaterialTheme.colorScheme.surface
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            zones.forEach { (level, edge, _) ->
                val color = Proximity.color(level, dark)
                val radius = half.toPx() * edge
                drawCircle(surface, radius)
                drawCircle(color.copy(alpha = 0.10f), radius)
                drawCircle(color.copy(alpha = 0.45f), radius, style = Stroke(1.dp.toPx()))
            }
        }
        zones.forEach { (level, _, at) ->
            Text(
                proximityLabel(level),
                Modifier.align(Alignment.TopCenter).offset(y = maxWidth / 2 - half * at - 8.dp),
                color = Proximity.color(level, dark),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun Dot(
    device: ScannedDevice,
    selected: Boolean,
    name: String,
    left: Dp,
    top: Dp,
    width: Dp,
    onClick: () -> Unit,
) {
    val color = Proximity.color(device.proximity, isDark())
    val description = "$name, ${proximityLabel(device.proximity)}"
    Box(
        Modifier
            .offset(left, top)
            .size(TOUCH)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(TOUCH).background(color.copy(alpha = 0.25f), CircleShape))
        Box(
            Modifier
                .size(if (selected) 24.dp else 16.dp)
                .background(color, CircleShape)
                .border(if (selected) 3.dp else 2.dp, MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
    if (selected) {
        // L'étiquette reste dans le radar, et passe au-dessus du point en bas de l'écran.
        val below = top + TOUCH
        Text(
            name,
            Modifier
                .offset((left + TOUCH / 2 - LABEL / 2).coerceIn(0.dp, width - LABEL), if (below + 24.dp > width) top - 24.dp else below)
                .width(LABEL)
                .background(MaterialTheme.colorScheme.inverseSurface, CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

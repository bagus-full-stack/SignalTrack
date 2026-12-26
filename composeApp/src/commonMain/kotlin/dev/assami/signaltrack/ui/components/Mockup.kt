package dev.assami.signaltrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.theme.isDark
import dev.assami.signaltrack.ui.theme.tone

// Briques communes aux écrans reproduits depuis la maquette.

/** En-tête « SignalTrack » avec logo rond, sous-titre et action à droite. */
@Composable
fun BrandHeader(
    subtitle: String,
    dot: Color? = null,
    trailing: @Composable () -> Unit = {},
) {
    CappedFont { BrandRow(subtitle, dot, trailing) }
}

@Composable
private fun BrandRow(
    subtitle: String,
    dot: Color?,
    trailing: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Sensors, null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("SignalTrack", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dot != null) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(6.dp))
                }
                Muted(subtitle)
            }
        }
        trailing()
    }
}

@Composable
fun Muted(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) = Text(
    text,
    modifier,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun MockCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Pastille arrondie : icône et texte sur un fond teinté (le texte porte l'information, pas la couleur). */
@Composable
fun Pill(
    text: String,
    color: Color,
    icon: ImageVector? = null,
) {
    val tint = color.tone(isDark())
    Row(
        Modifier.clip(CircleShape).background(tint.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

/** Sélecteur à segments : le segment choisi est en relief. */
@Composable
fun Segmented(
    options: List<Pair<String, String>>,
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    val big = bigFont()
    FlowRow(
        modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
        maxItemsInEachRow = if (big) 1 else Int.MAX_VALUE,
    ) {
        options.forEach { (key, label) ->
            val on = key == selected
            Text(
                label,
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(key) }
                    .padding(horizontal = 10.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Grand nombre suivi de son unité. */
@Composable
fun BigValue(
    value: String,
    unit: String,
) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.width(6.dp))
        Text(
            unit,
            Modifier.padding(bottom = 10.dp),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    MockCard(modifier) {
        Column {
            Muted(label)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Une barre par canal : vert pour le canal proposé, bleu pour les plus chargés, gris pour les autres. */
@Composable
fun ChannelBars(
    values: List<Pair<String, Float>>,
    best: String?,
) {
    val max = values.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1f
    val busy = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
    val idle = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val good = Color(0xFF0E7A4A).tone(isDark())
    Column {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            if (values.isEmpty()) return@Canvas
            val w = size.width / values.size
            values.forEachIndexed { i, (k, v) ->
                val h = (size.height * (v / max)).coerceAtLeast(6.dp.toPx())
                drawRoundRect(
                    if (k == best) {
                        good
                    } else if (v >= max * 0.6f) {
                        busy
                    } else {
                        idle
                    },
                    topLeft = Offset(i * w + w * 0.18f, size.height - h),
                    size = Size(w * 0.64f, h),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            values.forEach { (k, _) ->
                Text(
                    k,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (k == best) good else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (k == best) FontWeight.Bold else null,
                    textAlign = TextAlign.Center,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(good, tr("Proposé", "Suggested"))
            Legend(busy, tr("Chargé", "Busy"))
            Legend(idle, tr("Plus calme", "Quieter"))
        }
        Text(
            tr("Hauteur : encombrement relatif des canaux.", "Height: relative channel congestion."),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Legend(
    color: Color,
    label: String,
) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(Modifier.size(10.dp).background(color))
    Text(label, style = MaterialTheme.typography.labelSmall)
}

/** Titre de section dans une carte ou entre deux cartes. */
@Composable
fun Heading(
    text: String,
    modifier: Modifier = Modifier,
) = Text(text, modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

/** Plafonne la taille du texte là où la hauteur est fixe (barres, en-têtes, axes). */
@Composable
fun CappedFont(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, 1.3f)), content = content)
}

@Composable
fun bigFont() = LocalDensity.current.fontScale > 1.3f

/** Tuiles côte à côte ; l'une sous l'autre en grande police. */
@Composable
fun TileRow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = if (bigFont()) 1 else Int.MAX_VALUE,
        content = content,
    )
}

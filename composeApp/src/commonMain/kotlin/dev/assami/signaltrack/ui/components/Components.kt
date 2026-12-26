package dev.assami.signaltrack.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.ui.i18n.Lang
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.i18n.trIn
import dev.assami.signaltrack.ui.theme.Proximity
import dev.assami.signaltrack.ui.theme.isDark

// --- Libellés --------------------------------------------------------------------------------

@Composable
fun proximityLabel(level: ProximityLevel): String =
    when (level) {
        ProximityLevel.VERY_CLOSE -> tr(UiStrings.veryClose)
        ProximityLevel.CLOSE -> tr(UiStrings.nearby)
        ProximityLevel.FAR -> tr(UiStrings.far)
        ProximityLevel.OUT_OF_RANGE -> tr(UiStrings.outOfRange)
    }

/** « il y a 3 min », « à l'instant », « hier à 14:05 ». */
fun relativeTime(
    lang: Lang,
    thenMs: Long?,
    nowMs: Long,
): String {
    if (thenMs == null) return trIn(lang, UiStrings.neverSeen)
    val s = ((nowMs - thenMs) / 1000).coerceAtLeast(0)
    return when {
        s < 10 -> trIn(lang, UiStrings.justNow)
        s < 60 -> trIn(lang, UiStrings.sAgo(s))
        s < 3600 -> trIn(lang, UiStrings.minAgo2(s / 60))
        s < 86_400 -> trIn(lang, UiStrings.hAgo(s / 3600))
        else -> trIn(lang, UiStrings.dAgo(s / 86_400))
    }
}

@Composable
fun rel(
    thenMs: Long?,
    nowMs: Long,
) = relativeTime(LocalLang.current, thenMs, nowMs)

fun duration(
    lang: Lang,
    ms: Long,
): String {
    val m = ms / 60_000
    return when {
        m < 1 -> trIn(lang, UiStrings.underAMinute)
        m < 60 -> "$m min"
        else -> "${m / 60} h ${(m % 60).toString().padStart(2, '0')}"
    }
}

fun clock(
    epochMs: Long,
    offsetMinutes: Int,
): String {
    val m = ((epochMs / 60_000 + offsetMinutes) % 1440 + 1440) % 1440
    return "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
}

// --- Indicateur de proximité -------------------------------------------------------------------

/**
 * Cercles concentriques : plus l'appareil est proche, plus il y a d'anneaux pleins.
 * Couleur + nombre d'anneaux + texte : l'information ne repose jamais sur la couleur seule.
 */
@Composable
fun ProximityRings(
    level: ProximityLevel,
    modifier: Modifier = Modifier,
    pulsing: Boolean = true,
    size: Int = 160,
) {
    val color = Proximity.color(level, isDark())
    val filled = 4 - level.order
    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(1f, 1.08f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "scale")
    val label = proximityLabel(level)
    Box(
        modifier.size(size.dp).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = this.size.minDimension / 2
            for (i in 0 until 4) {
                val active = i >= 4 - filled
                val breathe = if (pulsing && active && level != ProximityLevel.OUT_OF_RANGE) 0.93f + 0.065f * scale else 1f
                val r = maxR * (1f - i * 0.22f) * breathe
                drawCircle(
                    color = if (active) color.copy(alpha = 0.18f + 0.2f * (i - (4 - filled))) else color.copy(alpha = 0.06f),
                    radius = r,
                )
                drawCircle(color = color.copy(alpha = if (active) 0.9f else 0.25f), radius = r, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
    }
}

@Composable
fun ProximityDot(
    level: ProximityLevel,
    modifier: Modifier = Modifier,
) {
    Box(modifier.size(12.dp).clip(CircleShape).background(Proximity.color(level, isDark())))
}

/** Jauge horizontale de -100 à -30 dBm, pour le mode « chaud / froid ». */
@Composable
fun SignalBar(
    rssi: Double?,
    modifier: Modifier = Modifier,
) {
    val target = rssi?.let { ((it + 100) / 70).toFloat().coerceIn(0f, 1f) } ?: 0f
    val v by animateFloatAsState(target, tween(400), label = "bar")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    val desc = rssi?.let { "${it.toInt()} dBm" } ?: "—"
    Canvas(modifier.fillMaxWidth().height(14.dp).semantics { stateDescription = desc }) {
        drawLine(track, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height, StrokeCap.Round)
        if (v > 0f) drawLine(fill, Offset(0f, size.height / 2), Offset(size.width * v, size.height / 2), size.height, StrokeCap.Round)
    }
}

// --- Courbe ---------------------------------------------------------------------------------------

/**
 * Courbe du signal (valeurs en dBm). [threshold] trace la ligne d'alerte en pointillés.
 * Fenêtre glissante : les points sont espacés régulièrement, la plus récente à droite.
 */
@Composable
@Suppress("LongParameterList")
fun SignalChart(
    values: List<Double>,
    modifier: Modifier = Modifier,
    raw: List<Double> = emptyList(),
    threshold: Int? = null,
    minDb: Double = -100.0,
    maxDb: Double = -30.0,
    /** Seconde série superposée, en pointillés (comparaison de sessions). */
    compare: List<Double> = emptyList(),
    /** Courbes d'autres appareils, avec leur couleur (F-BLE-06). */
    others: List<Pair<List<Double>, androidx.compose.ui.graphics.Color>> = emptyList(),
    gridLines: List<Int> = listOf(-90, -70, -50),
    unit: String = "dBm",
) {
    val line = MaterialTheme.colorScheme.primary
    val rawColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val warn = MaterialTheme.colorScheme.error
    val other = MaterialTheme.colorScheme.secondary
    val summary = values.lastOrNull()?.let { "${it.toInt()} $unit" } ?: "—"
    Canvas(modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = summary }) {
        fun y(v: Double) = (size.height * (1 - ((v.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb)))).toFloat()
        for (db in gridLines) drawLine(grid, Offset(0f, y(db.toDouble())), Offset(size.width, y(db.toDouble())), 1f)
        threshold?.let {
            drawLine(
                warn,
                Offset(0f, y(it.toDouble())),
                Offset(size.width, y(it.toDouble())),
                2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )
        }

        fun path(series: List<Double>): Path? {
            if (series.size < 2) return null
            val step = size.width / (series.size - 1)
            return Path().apply {
                moveTo(0f, y(series[0]))
                for (i in 1 until series.size) lineTo(i * step, y(series[i]))
            }
        }
        path(raw)?.let { drawPath(it, rawColor, style = Stroke(1.5f)) }
        path(compare)?.let { drawPath(it, other, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))) }
        others.forEach { (series, color) -> path(series)?.let { drawPath(it, color, style = Stroke(3f)) } }
        path(values)?.let { drawPath(it, line, style = Stroke(3f, cap = StrokeCap.Round)) }
    }
}

/** Barres verticales simples (canaux Wi-Fi, disponibilité par jour). */
@Composable
fun Bars(
    values: List<Pair<String, Float>>,
    modifier: Modifier = Modifier,
    highlight: String? = null,
) {
    val color = MaterialTheme.colorScheme.primary
    val hi = MaterialTheme.colorScheme.secondary
    val max = values.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1f
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            if (values.isEmpty()) return@Canvas
            val w = size.width / values.size
            values.forEachIndexed { i, (k, v) ->
                val h = size.height * (v / max)
                drawRect(
                    if (k == highlight) hi else color.copy(alpha = 0.75f),
                    topLeft = Offset(i * w + w * 0.15f, size.height - h),
                    size =
                        androidx.compose.ui.geometry
                            .Size(w * 0.7f, h),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            values.forEach { (k, _) ->
                Text(k, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
    }
}

// --- Mise en page ------------------------------------------------------------------------------

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null || action != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    action?.invoke()
                }
            }
            content()
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        actions()
    }
}

enum class BannerTone { INFO, WARNING }

@Composable
fun Banner(
    text: String,
    tone: BannerTone = BannerTone.INFO,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val bg = if (tone == BannerTone.WARNING) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    Surface(color = bg, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (tone == BannerTone.WARNING) Icons.Outlined.WarningAmber else Icons.Outlined.Info, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
    onDone: () -> Unit = {},
) {
    Column {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps, onValueChangeFinished = onDone)
    }
}

@Composable
fun NavRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun KeyValue(
    key: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth()) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ChoiceChips(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            androidx.compose.material3.FilterChip(
                selected = key == selected,
                onClick = { onSelect(key) },
                label = { Text(label) },
                shape = CircleShape,
                colors =
                    androidx.compose.material3.FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
            )
        }
    }
}

@Composable
fun PrimaryAction(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(text) }
}

@Composable
fun SecondaryAction(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text) }
}

/** Unité choisie dans les réglages (F-UX-03) : dBm, ou pourcentage de -100 à -30 dBm. Les courbes restent en dBm. */
val LocalSignalPercent = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun signalText(dbm: Number): String = if (LocalSignalPercent.current) "${((dbm.toInt() + 100) * 100 / 70).coerceIn(0, 100)} %" else "${dbm.toInt()} dBm"

/** Valeurs côte à côte : libellé puis une colonne par série (F-JRN-03, F-WAS-03). */
@Composable
fun ComparisonTable(
    headers: List<String>,
    rows: List<List<String>>,
) {
    Column(Modifier.fillMaxWidth()) {
        (listOf(listOf("") + headers) + rows).forEachIndexed { i, row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                row.forEachIndexed { col, text ->
                    Text(
                        text,
                        Modifier.weight(if (col == 0) 1.5f else 1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (i == 0) FontWeight.SemiBold else null,
                        textAlign = if (col == 0) TextAlign.Start else TextAlign.End,
                    )
                }
            }
        }
    }
}

/**
 * Signal (pointillés) et latence sur la même chronologie (F-NET-04). Les tranches où le signal est bon
 * mais la latence élevée sont surlignées.
 */
@Composable
fun SignalLatencyChart(
    samples: List<Pair<Int, Double>>,
    highlighted: (Int, Double) -> Boolean,
    description: String,
) {
    val latency = MaterialTheme.colorScheme.primary
    val signal = MaterialTheme.colorScheme.secondary
    val alert = MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
    val buckets = samples.chunked((samples.size / 300).coerceAtLeast(1))
    val top = samples.maxOfOrNull { it.second }?.coerceAtLeast(100.0) ?: 100.0
    Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = description }) {
        if (buckets.size < 2) return@Canvas
        val step = size.width / (buckets.size - 1)
        buckets.forEachIndexed { i, b ->
            if (b.any { highlighted(it.first, it.second) }) {
                drawRect(
                    alert,
                    Offset(i * step - step / 2, 0f),
                    androidx.compose.ui.geometry
                        .Size(step, size.height),
                )
            }
        }

        fun path(ratio: (List<Pair<Int, Double>>) -> Double) =
            Path().apply {
                buckets.forEachIndexed { i, b ->
                    val y = (size.height * (1 - ratio(b).coerceIn(0.0, 1.0))).toFloat()
                    if (i == 0) moveTo(0f, y) else lineTo(i * step, y)
                }
            }
        drawPath(
            path { b -> (b.map { it.first }.average() + 100) / 70 },
            signal,
            style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))),
        )
        drawPath(path { b -> b.maxOf { it.second } / top }, latency, style = Stroke(3f))
    }
}

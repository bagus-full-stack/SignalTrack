package dev.assami.signaltrack.ui.screens

import dev.assami.signaltrack.core.tracking.ObservationStatus
import dev.assami.signaltrack.shared.engine.ExportFormat
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.ui.components.SignalChart
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.SensorsOff
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.stats.SessionComparison
import dev.assami.signaltrack.core.stats.SessionStats
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.EmptyState
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction

private enum class JournalFilter { ALL, DEVICES, CONNECTION, SENTINELS }

/** Journal des événements et alertes d'appareil inconnu (sections 5.8 et 5.12). */
@Composable
fun ActivityScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val act = rememberAction()
    val now = rememberNow(30_000)
    val journal by graph.store.observeJournal().collectAsState(emptyList())
    val devices by graph.store.observeTrackedDevices().collectAsState(emptyList())
    val suspicious by graph.unknown.alerts.collectAsState()
    var filter by remember { mutableStateOf(JournalFilter.ALL) }
    val listed by graph.unknown.listed.collectAsState()
    var showListed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { graph.unknown.load() }
    var deviceFilter by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(0) }
    val names = devices.associate { it.id to it.displayName }

    val shown = journal.filter {
        (deviceFilter.isEmpty() || it.deviceId == deviceFilter) && (days == 0 || it.occurredMs >= now - days * 86_400_000L) && when (filter) {
            JournalFilter.ALL -> true
            JournalFilter.DEVICES -> it.type in setOf(JournalType.LOST, JournalType.RECOVERED, JournalType.THRESHOLD_CROSSED, JournalType.UNKNOWN_DEVICE)
            JournalFilter.CONNECTION -> it.type in setOf(JournalType.LINE_OUTAGE, JournalType.LINE_RESTORED, JournalType.WIFI_CHANGED)
            JournalFilter.SENTINELS -> it.type in setOf(JournalType.SENTINEL_OFFLINE, JournalType.LOW_BATTERY)
        }
    }

    Screen(tr("Activité", "Activity")) {
        items(suspicious, key = { it.observation.fingerprint }) { s ->
            SectionCard(tr("Appareil inconnu à proximité", "Unknown device nearby")) {
                Text(tr("Un appareil Bluetooth${s.name?.let { " « $it »" } ?: ""} semble vous suivre depuis ${(s.observation.lastSeenMs - s.observation.firstSeenMs) / 60_000} min, à travers plusieurs lieux.",
                    "A Bluetooth device${s.name?.let { " \"$it\"" } ?: ""} seems to have followed you for ${(s.observation.lastSeenMs - s.observation.firstSeenMs) / 60_000} min, across several places."))
                Text(tr("Si vous ne le reconnaissez pas, cherchez-le dans vos affaires ou votre véhicule. En cas de danger, contactez le 17 (ou le 112).",
                    "If you don't recognise it, look for it in your belongings or vehicle. If you feel in danger, call emergency services (112)."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    TextButton(onClick = { act { graph.unknown.markKnown(s.observation.fingerprint) } }) { Text(tr("C'est à moi", "It's mine")) }
                    TextButton(onClick = { act { graph.unknown.ignore(s.observation.fingerprint) } }) { Text(tr("Ignorer", "Ignore")) }
                }
            }
        }
        if (listed.isNotEmpty()) item {
            TextButton(onClick = { showListed = !showListed }) { Text(tr("Appareils connus ou ignorés (${listed.size})", "Known or ignored devices (${listed.size})")) }
        }
        if (showListed) items(listed, key = { "l-" + it.fingerprint }) { o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(o.fingerprint.take(8) + " · " + (if (o.status == ObservationStatus.KNOWN) tr("connu", "known") else tr("ignoré", "ignored")) +
                    " · " + rel(o.lastSeenMs, now), Modifier.weight(1f))
                TextButton(onClick = { act { graph.unknown.forget(o.fingerprint) } }) { Text(tr("Retirer", "Remove")) }
            }
        }
        item {
            ChoiceChips(
                listOf(
                    JournalFilter.ALL.name to tr("Tout", "All"),
                    JournalFilter.DEVICES.name to tr("Appareils", "Devices"),
                    JournalFilter.CONNECTION.name to tr("Connexion", "Connection"),
                    JournalFilter.SENTINELS.name to tr("Sentinelles", "Sentinels"),
                ),
                filter.name,
            ) { filter = JournalFilter.valueOf(it) }
            ChoiceChips(listOf("0" to tr("Toute la période", "All time"), "1" to "24 h", "7" to tr("7 jours", "7 days"), "30" to tr("30 jours", "30 days")), days.toString()) { days = it.toInt() }
            if (devices.size > 1) ChoiceChips(listOf("" to tr("Tous les appareils", "All devices")) + devices.map { it.id to it.displayName }, deviceFilter) { deviceFilter = it }
        }
        if (shown.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Exporter la sélection", "Export selection"), Modifier.weight(1f))
                TextButton(onClick = { act { graph.export.shareJournal(shown, ExportFormat.CSV) } }) { Text("CSV") }
                TextButton(onClick = { act { graph.export.shareJournal(shown, ExportFormat.JSON) } }) { Text("JSON") }
            }
        }
        if (shown.isEmpty()) item {
            EmptyState(Icons.Outlined.History, tr("Rien à signaler", "Nothing to report"),
                tr("Les pertes, retours, coupures et alertes apparaîtront ici.", "Losses, returns, outages and alerts will appear here."))
        }
        items(shown, key = { it.id }) { e ->
            JournalRow(e, e.deviceId?.let { names[it] }, now) { e.deviceId?.let { id -> if (id in names) nav.go(Route.Device(id)) } }
        }
    }
}

@Composable
private fun JournalRow(e: JournalRecord, deviceName: String?, now: Long, onClick: () -> Unit) {
    val lang = LocalLang.current
    val (icon, text) = describe(e, deviceName, lang)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Text(rel(e.occurredMs, now) + " · " + clock(e.occurredMs, LocalPlatformUi.current.utcOffsetMinutes()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun describe(e: JournalRecord, name: String?, lang: dev.assami.signaltrack.ui.i18n.Lang): Pair<ImageVector, String> {
    fun t(fr: String, en: String) = dev.assami.signaltrack.ui.i18n.trIn(lang, fr, en)
    val n = name ?: t("Un appareil", "A device")
    return when (e.type) {
        JournalType.LOST -> Icons.Outlined.LocationOff to t("$n est hors de portée", "$n is out of range")
        JournalType.RECOVERED -> Icons.Outlined.LocationOn to (t("$n est de retour", "$n is back") +
            (e.detail["lost_for_s"]?.toLongOrNull()?.let { " (" + duration(lang, it * 1000) + ")" } ?: ""))
        JournalType.THRESHOLD_CROSSED -> Icons.Outlined.SignalCellularAlt to t("$n s'éloigne (${e.detail["rssi"] ?: "?"} dBm)", "$n is moving away (${e.detail["rssi"] ?: "?"} dBm)")
        JournalType.SENTINEL_OFFLINE -> Icons.Outlined.SensorsOff to t("Une sentinelle ne répond plus", "A sentinel stopped responding")
        JournalType.LOW_BATTERY -> Icons.Outlined.BatteryAlert to t("Batterie faible : ${name ?: "sentinelle"} (${e.detail["battery"] ?: "?"} %)", "Low battery: ${name ?: "sentinel"} (${e.detail["battery"] ?: "?"} %)")
        JournalType.WIFI_CHANGED -> Icons.Outlined.Wifi to t("Wi-Fi : ${e.detail["from"]} → ${e.detail["to"]}", "Wi-Fi: ${e.detail["from"]} → ${e.detail["to"]}")
        JournalType.LINE_OUTAGE -> Icons.Outlined.CloudOff to t("Coupure de connexion", "Connection outage")
        JournalType.LINE_RESTORED -> Icons.Outlined.CloudDone to t("Connexion rétablie", "Connection restored")
        JournalType.UNKNOWN_DEVICE -> Icons.Outlined.PersonSearch to t("Appareil inconnu qui vous suit", "Unknown device following you")
    }
}

/** Comparaison de deux sessions d'un appareil (F-ANA-03) : sessions séparées par 10 min sans mesure. */
@Composable
fun CompareScreen(deviceId: String) {
    val graph = LocalGraph.current
    val lang = LocalLang.current
    val platform = LocalPlatformUi.current
    var sessions by remember { mutableStateOf<List<List<Measurement>>>(emptyList()) }
    val notes by graph.store.observeSessionNotes(deviceId).collectAsState(emptyList())
    var a by remember { mutableStateOf<Int?>(null) }
    var b by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(deviceId) {
        val to = graph.clock.nowMs()
        val all = graph.store.measurements(deviceId, to - 7 * 86_400_000L, to).sortedBy { it.timestampMs }
        val out = mutableListOf<MutableList<Measurement>>()
        for (m in all) {
            if (out.isEmpty() || m.timestampMs - out.last().last().timestampMs > 10 * 60_000) out += mutableListOf(m) else out.last() += m
        }
        sessions = out.filter { it.size >= 10 }.reversed()
    }
    Screen(tr("Comparer deux sessions", "Compare two sessions"), back = true) {
        item { Text(tr("Choisissez deux sessions : la plus ancienne en A, la plus récente en B.", "Pick two sessions: the older as A, the newer as B."),
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (sessions.size < 2) item {
            Banner(tr("Il faut au moins deux sessions de mesure sur les 7 derniers jours.", "At least two measurement sessions in the last 7 days are needed."), BannerTone.INFO)
        }
        items(sessions.indices.toList()) { i ->
            val s = sessions[i]
            val st = SessionStats.of(s)!!
            val off = platform.utcOffsetMinutes()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${clock(st.firstMs, off)} → ${clock(st.lastMs, off)} · ${duration(lang, st.lastMs - st.firstMs)}", fontWeight = FontWeight.Medium)
                    Text("${st.mean.toInt()} dBm · ${st.samples} " + tr("mesures", "readings"), style = MaterialTheme.typography.bodySmall)
                    // Une note posée dans les 10 min autour de la session la décrit.
                    notes.filter { it.startedMs in st.firstMs - 600_000..st.lastMs + 600_000 }.forEach {
                        Text(it.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                TextButton(onClick = { a = i }) { Text(if (a == i) "A ✓" else "A") }
                TextButton(onClick = { b = i }) { Text(if (b == i) "B ✓" else "B") }
            }
        }
        val ia = a; val ib = b
        if (ia != null && ib != null && ia != ib) item {
            val c = SessionComparison(SessionStats.of(sessions[ia])!!, SessionStats.of(sessions[ib])!!)
            SectionCard(tr("Résultat", "Result")) {
                SignalChart(
                    values = remember(sessions, ib) { downsample(sessions[ib].map { it.rssiSmoothed }, 300) },
                    compare = remember(sessions, ia) { downsample(sessions[ia].map { it.rssiSmoothed }, 300) },
                )
                Text(tr("Trait plein : B. Pointillés : A.", "Solid line: B. Dashed: A."), style = MaterialTheme.typography.bodySmall)
                KeyValue(tr("Écart moyen", "Average difference"), "${(c.meanDeltaDb * 10).toInt() / 10.0} dB")
                KeyValue(tr("Stabilité", "Stability"), "${(c.stabilityDeltaDb * 10).toInt() / 10.0} dB")
                Text(c.verdict(), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

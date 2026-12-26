package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.lab.Anomalies
import dev.assami.signaltrack.core.lab.Anomaly
import dev.assami.signaltrack.core.lab.Sample
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.pro.Campaign
import dev.assami.signaltrack.shared.pro.Mismatch
import dev.assami.signaltrack.shared.pro.Note
import dev.assami.signaltrack.shared.pro.Project
import dev.assami.signaltrack.shared.pro.Site
import dev.assami.signaltrack.shared.pro.Workspace
import dev.assami.signaltrack.shared.pro.demoAnomalies
import dev.assami.signaltrack.shared.pro.demoWorkspace
import dev.assami.signaltrack.shared.pro.mismatches
import dev.assami.signaltrack.shared.pro.newId
import dev.assami.signaltrack.shared.pro.updateWorkspace
import dev.assami.signaltrack.shared.pro.workspace
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.ComparisonTable
import dev.assami.signaltrack.ui.components.Heading
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.MockCard
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.Pill
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.StatTile
import dev.assami.signaltrack.ui.components.TileRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import kotlin.math.roundToInt

private const val DAY_MS = 86_400_000L

private suspend fun findAnomalies(
    graph: AppGraph,
    lineName: String,
): List<Anomaly> {
    val now = graph.clock.nowMs()
    val devices =
        graph.store.trackedDevices().flatMap { d ->
            val minutes = graph.store.minutes(d.id, now - 7 * DAY_MS, now).sortedBy { it.minuteStartMs }
            Anomalies.signal(d.displayName, minutes.map { Sample(it.minuteStartMs, it.rssiAvg) })
        }
    val probes = graph.store.probes(now - DAY_MS, now).sortedBy { it.probedMs }
    val line = Anomalies.latency(lineName, probes.mapNotNull { p -> p.medianMs?.let { Sample(p.probedMs, it) } })
    return (devices + line).sortedByDescending { it.toMs }
}

/** Écran 26 : écarts à la ligne de base, avec la règle appliquée ou le motif d'abstention. */
@Composable
fun AnomaliesScreen() {
    val graph = LocalGraph.current
    val now = rememberNow(60_000)
    val offset = LocalPlatformUi.current.utcOffsetMinutes()
    var found by remember { mutableStateOf<List<Anomaly>?>(null) }
    var filter by remember { mutableStateOf("all") }
    val lineName = tr("Connexion Internet", "Internet connection")
    val demo =
        graph.status
            .collectAsState()
            .value.demo
    LaunchedEffect(demo) {
        found = if (demo) demoAnomalies(graph.clock.nowMs(), lineName) else runCatching { findAnomalies(graph, lineName) }.getOrDefault(emptyList())
    }
    val all = found.orEmpty()
    val shown =
        all.filter {
            when (filter) {
                "active" -> !it.abstained && now - it.toMs < DAY_MS
                "abstained" -> it.abstained
                else -> true
            }
        }

    Screen(tr("Anomalies", "Anomalies"), back = true, subtitle = tr("Détection d'écarts", "Deviation detection")) {
        if (demo) item { Banner(tr("Mode démo : données simulées.", "Demo mode: simulated data.")) }
        item {
            ChoiceChips(
                listOf("all" to tr("Toutes", "All"), "active" to tr("Actives (24 h)", "Active (24 h)"), "abstained" to tr("Abstentions", "Abstentions")),
                filter,
            ) { filter = it }
        }
        if (found != null && shown.isEmpty()) item { Banner(tr("Aucune anomalie à signaler.", "No anomaly to report.")) }
        shown.forEach { a ->
            item {
                MockCard {
                    Heading(a.subject)
                    if (a.abstained) {
                        Pill(tr("Abstention motivée", "Abstention"), MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            tr(
                                "Données insuffisantes : ${a.samples} relevés, ${Anomalies.MIN_SAMPLES} requis. Aucune conclusion.",
                                "Not enough data: ${a.samples} samples, ${Anomalies.MIN_SAMPLES} required. No conclusion.",
                            ),
                        )
                    } else {
                        Pill(
                            if (a.latency) tr("Latence anormale", "Abnormal latency") else tr("Écart significatif", "Significant gap"),
                            Color(0xFF9A5B00),
                        )
                        val unit = if (a.latency) "ms" else "dBm"
                        KeyValue(tr("Référence (médiane)", "Baseline (median)"), "${a.baseline.roundToInt()} $unit")
                        KeyValue(tr("Mesuré", "Measured"), "${a.measured.roundToInt()} $unit")
                        KeyValue(tr("Écart", "Gap"), "${if (a.gap > 0) "+" else ""}${a.gap} ${if (a.latency) "ms" else "dB"}")
                        KeyValue(tr("Période", "Period"), "${rel(a.fromMs, now)} · ${clock(a.fromMs, offset)}–${clock(a.toMs, offset)}")
                        Text(
                            if (a.latency) {
                                tr("Règle : plus de 4 fois la médiane sur 3 tests de suite.", "Rule: over 4 times the median, 3 tests in a row.")
                            } else {
                                tr("Règle : plus de 12 dB sous la médiane pendant 15 min.", "Rule: more than 12 dB under the median for 15 min.")
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextDialog(
    title: String,
    labels: List<String>,
    onDismiss: () -> Unit,
    onDone: (List<String>) -> Unit,
) {
    var values by remember { mutableStateOf(labels.map { "" }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                labels.forEachIndexed { i, label ->
                    OutlinedTextField(values[i], { v -> values = values.mapIndexed { j, old -> if (j == i) v.take(80) else old } }, label = { Text(label) })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = values.first().isNotBlank(), onClick = { onDone(values.map { it.trim() }) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler", "Cancel")) } },
    )
}

@Composable
private fun CampaignPicker(
    campaigns: List<Campaign>,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    ChoiceChips(campaigns.takeLast(3).map { it.id to it.name }, selected.orEmpty(), onSelect)
}

/** Écran 29 : projets, sites, annotations de terrain et comparaison de campagnes. */
@Composable
fun ProjectsScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    val now = rememberNow(60_000)
    var w by remember { mutableStateOf(Workspace()) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var first by remember { mutableStateOf<String?>(null) }
    var second by remember { mutableStateOf<String?>(null) }
    val demo =
        graph.status
            .collectAsState()
            .value.demo
    LaunchedEffect(demo) { act { w = if (demo) demoWorkspace(graph.clock.nowMs()) else graph.workspace() } }

    fun update(change: (Workspace) -> Workspace) {
        dialog = null
        // L'exemple de démo se modifie à l'écran, sans rien enregistrer.
        if (demo) w = change(w) else act { w = graph.updateWorkspace(change) }
    }
    val active = w.projects.firstOrNull { it.id == w.activeProjectId }
    val sites = w.sites.filter { it.projectId == active?.id }
    val campaigns = w.campaigns.filter { it.projectId == active?.id }

    Screen(tr("Projets et campagnes", "Projects and campaigns"), back = true, subtitle = tr("Espaces et diagnostics", "Spaces and diagnostics")) {
        if (demo) item { Banner(tr("Mode démo : données simulées.", "Demo mode: simulated data.")) }
        item { SecondaryAction(tr("Nouveau projet", "New project")) { dialog = "project" } }
        if (w.projects.isNotEmpty()) {
            item { ChoiceChips(w.projects.takeLast(4).map { it.id to it.name }, active?.id.orEmpty()) { id -> update { it.copy(activeProjectId = id) } } }
        }
        if (active == null) return@Screen
        item {
            MockCard {
                Pill(tr("Actif", "Active"), Color(0xFF0E7A4A))
                Heading(tr("Projet actif : ", "Active project: ") + active.name)
                TileRow {
                    StatTile("Sites", "${sites.size}", Modifier.weight(1f))
                    StatTile(
                        tr("Appareils", "Devices"),
                        "${campaigns.flatMap { c -> c.devices.map { it.deviceId } }.distinct().size}",
                        Modifier.weight(1f),
                    )
                    StatTile(tr("Campagnes", "Campaigns"), "${campaigns.size}", Modifier.weight(1f))
                }
            }
        }
        item { Heading(tr("Sites & équipements", "Sites & devices")) }
        sites.forEach { site ->
            item {
                MockCard {
                    Heading(site.name)
                    Muted(tr("Profil : ", "Profile: ") + site.profile)
                }
            }
        }
        item { SecondaryAction(tr("Ajouter un site", "Add a site")) { dialog = "site" } }
        item {
            SectionCard(tr("Annotations de terrain", "Field notes")) {
                w.notes.filter { it.projectId == active.id }.takeLast(10).forEach { n ->
                    Text("${rel(n.atMs, now)} · ${n.place} — ${n.text}")
                }
                SecondaryAction(tr("Ajouter une annotation", "Add a note")) { dialog = "note" }
            }
        }
        if (campaigns.size >= 2) {
            item {
                SectionCard(tr("Comparaison de campagnes", "Campaign comparison")) {
                    Text(tr("Référence", "Reference"))
                    CampaignPicker(campaigns, first) { first = it }
                    Text(tr("Comparée", "Compared"))
                    CampaignPicker(campaigns, second) { second = it }
                    val a = campaigns.firstOrNull { it.id == first }
                    val b = campaigns.firstOrNull { it.id == second }
                    if (a != null && b != null) {
                        mismatches(a, b).forEach { m ->
                            Banner(
                                when (m) {
                                    Mismatch.SMOOTHING -> tr("Lissage différent", "Different smoothing")
                                    Mismatch.MISSING_DEVICE -> tr("Appareils différents", "Different devices")
                                    Mismatch.DURATION -> tr("Durées très différentes", "Very different durations")
                                },
                                dev.assami.signaltrack.ui.components.BannerTone.WARNING,
                            )
                        }
                        val rows =
                            a.devices.mapNotNull { x ->
                                val y = b.devices.firstOrNull { it.deviceId == x.deviceId } ?: return@mapNotNull null
                                listOf(x.name, signalText(x.average), signalText(y.average), "${(y.average - x.average).roundToInt()} dB")
                            }
                        ComparisonTable(listOf("", a.name, b.name, "Δ"), rows)
                    }
                }
            }
        } else {
            item { Banner(tr("Les campagnes du Laboratoire BLE apparaissent ici.", "Campaigns from the BLE lab show up here.")) }
        }
    }

    when (dialog) {
        "project" -> {
            TextDialog(tr("Nouveau projet", "New project"), listOf(tr("Nom", "Name")), { dialog = null }) { v ->
                val p = Project(graph.newId(), v[0])
                update { it.copy(projects = it.projects + p, activeProjectId = p.id) }
            }
        }

        "site" -> {
            TextDialog(tr("Ajouter un site", "Add a site"), listOf(tr("Nom", "Name"), tr("Profil", "Profile")), { dialog = null }) { v ->
                val s = Site(graph.newId(), active?.id.orEmpty(), v[0], v[1])
                update { it.copy(sites = it.sites + s) }
            }
        }

        "note" -> {
            TextDialog(tr("Annotation", "Note"), listOf(tr("Lieu", "Place"), tr("Texte", "Text")), { dialog = null }) { v ->
                val n = Note(active?.id.orEmpty(), graph.clock.nowMs(), v[0], v[1])
                update { it.copy(notes = it.notes + n) }
            }
        }
    }
}

/** Écran 30 : synthèse par site du projet actif. */
@Composable
fun DashboardScreen() {
    val graph = LocalGraph.current
    val now = rememberNow(60_000)
    var w by remember { mutableStateOf(Workspace()) }
    var anomalies by remember { mutableStateOf<List<Anomaly>>(emptyList()) }
    val demo =
        graph.status
            .collectAsState()
            .value.demo
    LaunchedEffect(demo) {
        w = if (demo) demoWorkspace(graph.clock.nowMs()) else runCatching { graph.workspace() }.getOrDefault(Workspace())
        anomalies =
            if (demo) demoAnomalies(graph.clock.nowMs(), "Internet") else runCatching { findAnomalies(graph, "Internet") }.getOrDefault(emptyList())
    }
    val active = w.projects.firstOrNull { it.id == w.activeProjectId }
    val campaigns = w.campaigns.filter { it.projectId == active?.id }

    Screen(tr("Tableau de bord pro", "Pro dashboard"), back = true, subtitle = tr("Synthèse par projet et site", "Summary by project and site")) {
        if (demo) item { Banner(tr("Mode démo : données simulées.", "Demo mode: simulated data.")) }
        if (active == null) {
            item { Banner(tr("Créez d'abord un projet.", "Create a project first.")) }
            return@Screen
        }
        item {
            SectionCard(active.name) {
                KeyValue(tr("Anomalies sur cet appareil", "Anomalies on this phone"), "${anomalies.count { !it.abstained }}")
                KeyValue(tr("Abstentions", "Abstentions"), "${anomalies.count { it.abstained }}")
                val results = campaigns.flatMap { it.devices }
                if (results.isNotEmpty()) {
                    KeyValue(tr("Paquets reçus (moyenne)", "Packets received (mean)"), "${results.map { it.receivedPct }.average().roundToInt()} %")
                    KeyValue(tr("RSSI moyen", "Average RSSI"), signalText(results.map { it.average }.average()))
                }
            }
        }
        w.sites.filter { it.projectId == active.id }.forEach { site ->
            item {
                val floors = w.floors.filter { it.siteId == site.id }
                MockCard {
                    Heading(site.name)
                    TileRow {
                        StatTile(
                            tr("Couverture", "Coverage"),
                            tr("${floors.sumOf { it.points.size }} points", "${floors.sumOf { it.points.size }} points"),
                            Modifier.weight(1f),
                        )
                        StatTile(tr("Étages", "Floors"), "${floors.size}", Modifier.weight(1f))
                    }
                    KeyValue(tr("Points d'accès placés", "Placed access points"), "${floors.sumOf { it.accessPoints.size }}")
                }
            }
        }
        item {
            SectionCard(tr("Campagnes récentes", "Recent campaigns")) {
                campaigns.takeLast(5).reversed().forEach {
                    val n = it.devices.size
                    val count = tr(if (n > 1) "$n appareils" else "$n appareil", if (n == 1) "$n device" else "$n devices")
                    KeyValue(it.name, "${rel(it.startedMs, now)} · ${it.durationMs / 60_000} min · $count")
                }
                if (campaigns.isEmpty()) Text(tr("Aucune campagne.", "No campaign."))
            }
        }
    }
}

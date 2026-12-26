package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.shared.pro.AccessPointPin
import dev.assami.signaltrack.shared.pro.CheckState
import dev.assami.signaltrack.shared.pro.Floor
import dev.assami.signaltrack.shared.pro.InternetTest
import dev.assami.signaltrack.shared.pro.KnownAccessPoint
import dev.assami.signaltrack.shared.pro.PlanPoint
import dev.assami.signaltrack.shared.pro.Workspace
import dev.assami.signaltrack.shared.pro.mergeInventory
import dev.assami.signaltrack.shared.pro.updateWorkspace
import dev.assami.signaltrack.shared.pro.weakSecurity
import dev.assami.signaltrack.shared.pro.workspace
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** BSSID partiellement masqué : le milieu de l'adresse n'est jamais affiché. */
private fun mask(bssid: String) = if (bssid.length == 17) bssid.take(8) + ":··:··:" + bssid.takeLast(2) else bssid

private fun isOpen(ap: KnownAccessPoint) = weakSecurity(ap.security)

/** Écran 24 : points d'accès observés, avec première et dernière observation. */
@Composable
fun InventoryScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    val now = rememberNow(10_000)
    var known by remember { mutableStateOf<List<KnownAccessPoint>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    val demo =
        graph.status
            .collectAsState()
            .value.demo
    val canScan = graph.platform.wifi.capabilities.wifiScan

    suspend fun refresh() {
        val scan = if (canScan) graph.scanWifi() else emptyList()
        // Les réseaux simulés s'affichent mais ne sont jamais enregistrés.
        known =
            if (demo) {
                mergeInventory(emptyList(), scan, graph.clock.nowMs())
            } else {
                graph.updateWorkspace { it.copy(accessPoints = mergeInventory(it.accessPoints, scan, graph.clock.nowMs())) }.accessPoints
            }
    }
    LaunchedEffect(Unit) { runCatching { refresh() } }

    val shown =
        known.filter {
            (it.ssid.contains(query, true) || it.bssid.contains(query, true)) &&
                when (filter) {
                    "2" -> it.band == "GHZ_2_4"
                    "5" -> it.band == "GHZ_5"
                    "alert" -> isOpen(it)
                    else -> true
                }
        }

    Screen(tr("Inventaire Wi-Fi", "Wi-Fi inventory"), back = true) {
        item {
            Banner(
                if (canScan) {
                    tr(
                        "Indicateur informatif : protocole annoncé par le point d'accès, sans audit.",
                        "Informative: protocol announced by the access point, not audited.",
                    )
                } else {
                    tr("iOS ne permet pas de lister les réseaux voisins.", "iOS does not allow listing nearby networks.")
                },
            )
        }
        if (canScan) item { SecondaryAction(tr("Actualiser", "Refresh")) { act { refresh() } } }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("SSID / BSSID") }, singleLine = true) }
        item {
            ChoiceChips(
                listOf("all" to tr("Tous", "All"), "2" to "2,4 GHz", "5" to "5 GHz", "alert" to tr("Alerte", "Alert")),
                filter,
            ) { filter = it }
        }
        shown.forEach { ap ->
            item {
                SectionCard(ap.ssid.ifEmpty { tr("Réseau masqué", "Hidden network") }) {
                    Text(mask(ap.bssid), style = MaterialTheme.typography.bodySmall)
                    KeyValue(tr("Canal", "Channel"), ap.channel?.toString() ?: "—")
                    KeyValue(tr("Sécurité", "Security"), ap.security?.ifBlank { null } ?: tr("Ouvert", "Open"))
                    if (isOpen(ap)) {
                        Text(
                            tr("Chiffrement absent ou faible (informatif)", "Missing or weak encryption (informative)"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    KeyValue(tr("1re observation", "First seen"), rel(ap.firstSeenMs, now))
                    KeyValue(tr("Dernière", "Last seen"), rel(ap.lastSeenMs, now))
                    ap.change?.let { KeyValue(tr("Changement de canal", "Channel change"), it) }
                }
            }
        }
    }
}

private data class Report(
    val dns: CheckState? = null,
    val tls: CheckState? = null,
    val portal: CheckState? = null,
    val down: Double? = null,
    val up: Double? = null,
    val step: Int = 0,
)

@Composable
private fun stateText(s: CheckState?) =
    when (s) {
        CheckState.OK -> "✓ OK"
        CheckState.FAILED -> "✗ " + tr("Échec", "Failed")
        CheckState.UNKNOWN -> "? " + tr("Indéterminé", "Undetermined")
        null -> "—"
    }

private fun mbps(v: Double?) = v?.let { "${(it * 10).roundToInt() / 10.0} Mbit/s" } ?: "—"

/** Écran 25 : débit et étapes de connectivité, seulement à la demande. */
@Composable
fun InternetCheckScreen() {
    val graph = LocalGraph.current
    val status by graph.status.collectAsState()
    val scope = rememberCoroutineScope()
    val test = remember { InternetTest() }
    var report by remember { mutableStateOf(Report()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val running = job?.isActive == true
    val megabytes = (InternetTest.DOWN_BYTES + InternetTest.UP_BYTES) / 1_000_000

    Screen(tr("Diagnostic Internet", "Internet check"), back = true) {
        item {
            Banner(
                tr(
                    "Serveur : speed.cloudflare.com (voit votre adresse IP). Environ $megabytes Mo de données.",
                    "Server: speed.cloudflare.com (sees your IP address). About $megabytes MB of data.",
                ),
            )
        }
        if (status.demo) {
            item { Banner(tr("Indisponible en mode démo.", "Unavailable in demo mode.")) }
            return@Screen
        }
        item {
            SectionCard {
                KeyValue(tr("Débit descendant", "Download"), mbps(report.down))
                KeyValue(tr("Débit montant", "Upload"), mbps(report.up))
                if (running) LinearProgressIndicator({ report.step / 5f }, Modifier.fillMaxWidth())
                if (running) {
                    SecondaryAction(tr("Annuler le test", "Cancel test")) {
                        job?.cancel()
                        report = Report()
                        job = null
                    }
                } else {
                    PrimaryAction(tr("Lancer le test", "Run test")) {
                        report = Report()
                        job =
                            scope.launch {
                                val reached = runCatching { graph.reachable("one.one.one.one") }.getOrDefault(false)
                                // runCatching avale aussi l'annulation : on s'arrête ici si le test est annulé.
                                ensureActive()
                                val dns = if (reached) CheckState.OK else CheckState.FAILED
                                report = report.copy(dns = dns, step = 1)
                                report = report.copy(tls = test.tls(), step = 2)
                                report = report.copy(portal = test.captivePortal(), step = 3)
                                val down = runCatching { test.download() }.getOrNull()
                                ensureActive()
                                report = report.copy(down = down, step = 4)
                                val up = runCatching { test.upload() }.getOrNull()
                                ensureActive()
                                report = report.copy(up = up, step = 5)
                                job = null
                            }
                    }
                }
            }
        }
        item {
            SectionCard(tr("Étapes de connectivité", "Connectivity steps")) {
                KeyValue(tr("Passerelle locale", "Local gateway"), tr("Non disponible", "Unavailable"))
                KeyValue(tr("Résolution DNS", "DNS resolution"), stateText(report.dns))
                KeyValue(tr("Négociation TLS", "TLS handshake"), stateText(report.tls))
                KeyValue(tr("Sortie sans portail captif", "No captive portal"), stateText(report.portal))
            }
        }
    }
}

private val SCALE = listOf(-55 to Color(0xFF0E7A4A), -70 to Color(0xFF1668B3), -82 to Color(0xFF9A5B00))
private val WORST = Color(0xFFB3261E)

private fun colorOf(rssi: Double) = SCALE.firstOrNull { rssi >= it.first }?.second ?: WORST

/** Moyenne pondérée par l'inverse de la distance ; null loin de toute mesure (zone non mesurée). */
private fun interpolate(
    points: List<PlanPoint>,
    x: Float,
    y: Float,
): Double? {
    var weights = 0.0
    var sum = 0.0
    var near = false
    for (p in points) {
        val d2 = (p.x - x) * (p.x - x) + (p.y - y) * (p.y - y)
        if (d2 < 0.06f) near = true
        val w = 1.0 / (d2 + 0.001)
        weights += w
        sum += w * p.rssi
    }
    return if (near) sum / weights else null
}

/** Écran 27 : plans par étage, mesures Wi-Fi et points d'accès placés à la main. */
@Composable
fun BuildingScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    var workspace by remember { mutableStateOf(Workspace()) }
    var index by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf("measure") }
    var interpolated by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { act { workspace = graph.workspace() } }
    val floor = workspace.floors.getOrNull(index)
    val demo =
        graph.status
            .collectAsState()
            .value.demo
    val canMeasure = !demo && graph.platform.wifi.capabilities.wifiConnectedRssi

    fun update(change: (Floor) -> Floor) {
        val at = index
        act { workspace = graph.updateWorkspace { w -> w.copy(floors = w.floors.mapIndexed { i, f -> if (i == at) change(f) else f }) } }
    }

    Screen(tr("Cartographie bâtiment", "Building map"), back = true) {
        if (workspace.floors.isNotEmpty()) {
            item { ChoiceChips(workspace.floors.mapIndexed { i, f -> "$i" to f.name }, "$index") { index = it.toInt() } }
        }
        item { SecondaryAction(tr("Ajouter un étage", "Add a floor")) { adding = true } }
        if (floor == null) return@Screen
        item {
            ChoiceChips(
                listOf("measure" to tr("Ajouter une mesure", "Add a measure"), "ap" to tr("Placer un AP", "Place an AP")),
                mode,
            ) { mode = it }
        }
        if (mode == "measure" && !canMeasure) {
            item {
                Banner(
                    if (demo) {
                        tr(
                            "Pas de mesure en mode démo.",
                            "No measure in demo mode.",
                        )
                    } else {
                        tr("iOS ne fournit pas la puissance Wi-Fi.", "iOS does not provide Wi-Fi signal strength.")
                    },
                )
            }
        }
        item {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .border(1.dp, MaterialTheme.colorScheme.outline)
                    .pointerInput(index, mode, floor) {
                        detectTapGestures {
                            val x = it.x / size.width
                            val y = it.y / size.height
                            if (mode == "ap") {
                                update { f -> f.copy(accessPoints = f.accessPoints + AccessPointPin(x, y, "AP-${f.accessPoints.size + 1}")) }
                            } else if (canMeasure) {
                                act {
                                    val rssi = graph.wifi.sample()?.rssi ?: error("RSSI")
                                    update { f -> f.copy(points = f.points + PlanPoint(x, y, rssi)) }
                                }
                            }
                        }
                    },
            ) {
                if (interpolated && floor.points.isNotEmpty()) {
                    val n = 24
                    val cell = Size(size.width / n, size.height / n)
                    for (i in 0 until n) {
                        for (j in 0 until n) {
                            val v = interpolate(floor.points, (i + 0.5f) / n, (j + 0.5f) / n) ?: continue
                            drawRect(colorOf(v).copy(alpha = 0.3f), Offset(i * cell.width, j * cell.height), cell)
                        }
                    }
                }
                floor.points.forEach { p -> drawCircle(colorOf(p.rssi.toDouble()), 6.dp.toPx(), Offset(p.x * size.width, p.y * size.height)) }
                floor.accessPoints.forEach { a ->
                    val s = 14.dp.toPx()
                    drawRect(Color(0xFF0B5FD1), Offset(a.x * size.width - s / 2, a.y * size.height - s / 2), Size(s, s))
                }
            }
        }
        item { SwitchRow(tr("Zones interpolées (estimation)", "Interpolated areas (estimate)"), checked = interpolated, onChange = { interpolated = it }) }
        item {
            SectionCard(tr("Légende", "Legend")) {
                Text("● ≥ -55 dBm " + tr("excellent", "excellent"), color = SCALE[0].second)
                Text("● -56 à -70 dBm " + tr("bon", "good"), color = SCALE[1].second)
                Text("● -71 à -82 dBm " + tr("faible", "weak"), color = SCALE[2].second)
                Text("● ≤ -83 dBm " + tr("très faible", "very weak"), color = WORST)
                Text(tr("Carré : point d'accès. Zone blanche : non mesurée.", "Square: access point. Blank area: not measured."))
            }
        }
        floor.accessPoints.forEach { a ->
            item {
                Row(Modifier.fillMaxWidth()) {
                    Text(a.label, Modifier.weight(1f))
                    TextButton(onClick = { update { f -> f.copy(accessPoints = f.accessPoints - a) } }) { Text(tr("Retirer", "Remove")) }
                }
            }
        }
        floor.points.forEach { p ->
            item {
                Row(Modifier.fillMaxWidth()) {
                    Text(signalText(p.rssi), Modifier.weight(1f))
                    TextButton(onClick = { update { f -> f.copy(points = f.points - p) } }) { Text(tr("Retirer", "Remove")) }
                }
            }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var site by remember { mutableStateOf(workspace.sites.firstOrNull()?.id) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(tr("Bâtiment et étage", "Building and floor")) },
            text = {
                androidx.compose.foundation.layout.Column {
                    OutlinedTextField(name, { name = it.take(30) }, singleLine = true)
                    workspace.sites.forEach { s -> TextButton(onClick = { site = s.id }) { Text((if (site == s.id) "● " else "○ ") + s.name) } }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    adding = false
                    act {
                        workspace = graph.updateWorkspace { it.copy(floors = it.floors + Floor(name.trim(), site)) }
                        index = workspace.floors.lastIndex
                    }
                }) { Text("OK") }
            },
        )
    }
}

package dev.assami.signaltrack.ui.screens

import dev.assami.signaltrack.ui.components.signalText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.shared.engine.Report
import dev.assami.signaltrack.shared.AppGraph
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.line.EpisodeKind
import dev.assami.signaltrack.core.line.LineQuality
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.wifi.AdviceKind
import dev.assami.signaltrack.core.wifi.ChannelAnalyzer
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.Bars
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SignalBar
import dev.assami.signaltrack.ui.components.SignalChart
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import kotlinx.coroutines.delay

@Composable
fun WifiScreen() {
    val graph = LocalGraph.current
    val platform = LocalPlatformUi.current
    val nav = LocalNav.current
    val lang = LocalLang.current
    val act = rememberAction()
    val now = rememberNow(5_000)
    val wifi by graph.wifi.state.collectAsState()
    val line by graph.line.state.collectAsState()
    val settings by graph.store.observeSettings().collectAsState(UserSettings())
    val perms by platform.permissions.collectAsState()
    var connected by remember { mutableStateOf<WifiNetwork?>(null) }
    val caps = graph.wifi.capabilities

    LaunchedEffect(Unit) {
        while (true) {
            connected = graph.wifi.sample()
            delay(if (caps.wifiConnectedRssi) 1_000 else 10_000)
        }
    }

    Screen(tr("Wi-Fi et connexion", "Wi-Fi & connection")) {
        // --- Réseau connecté -------------------------------------------------------------------
        item {
            SectionCard(connected?.ssid ?: tr("Réseau Wi-Fi", "Wi-Fi network")) {
                val c = connected
                if (c == null) {
                    Text(tr("Pas de Wi-Fi connecté. Les tests de connexion restent possibles en données mobiles.",
                        "No Wi-Fi connected. Connection tests still work on mobile data."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val rssi = c.rssi
                    if (rssi != null) {
                        Text("${signalText(rssi)} · ${signalWord(rssi)}", style = MaterialTheme.typography.headlineSmall)
                        SignalBar(rssi.toDouble())
                    } else if (platform.isIos) {
                        Banner(tr("iOS ne permet pas aux applications de lire la force du signal Wi-Fi. La qualité est mesurée par des tests de connexion.",
                            "iOS does not let apps read Wi-Fi signal strength. Quality is measured with connection tests."))
                    }
                    c.band.takeIf { it != WifiBand.UNKNOWN }?.let { KeyValue(tr("Bande", "Band"), bandLabel(it)) }
                    c.channel?.let { KeyValue(tr("Canal", "Channel"), it.toString()) }
                    c.linkSpeedMbps?.let { KeyValue(tr("Débit du lien", "Link speed"), "$it Mb/s") }
                    if (c.ssid == null && !perms.wifiDetails) TextButton(onClick = { platform.request(PermissionKind.WIFI_DETAILS) }) {
                        Text(tr("Afficher le nom du réseau", "Show the network name"))
                    }
                }
                if (wifi.history.size >= 2 && caps.wifiConnectedRssi) SignalChart(wifi.history.map { it.second.toDouble() })
            }
        }

        if (caps.wifiConnectedRssi) item {
            NavRow(Icons.Outlined.Assessment, tr("Carte de couverture", "Coverage map"), tr("Mesurez le signal pièce par pièce", "Measure signal room by room")) { nav.go(Route.Heatmap) }
        }

        // --- Assistant ----------------------------------------------------------------------------
        item {
            SectionCard(tr("Assistant de dépannage", "Troubleshooting assistant")) {
                Text(tr("Un test d'environ ${settings.lineProbes} secondes mesure la latence et les pertes, puis propose des actions simples.",
                    "A test of about ${settings.lineProbes} seconds measures latency and loss, then suggests simple actions."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (wifi.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                PrimaryAction(if (wifi.baseline != null) tr("Mesurer à nouveau", "Measure again") else tr("Diagnostiquer ma connexion", "Diagnose my connection"),
                    enabled = !wifi.running) { act { graph.wifi.diagnose() } }
                wifi.comparison?.let { c ->
                    Banner(c)
                    TextButton(onClick = { graph.wifi.clearComparison() }) { Text(tr("Terminer la comparaison", "End comparison")) }
                }
                wifi.diagnosis?.let { d ->
                    d.probe?.let { p ->
                        KeyValue(tr("Latence médiane", "Median latency"), p.medianMs?.let { "${it.toInt()} ms" } ?: "—")
                        KeyValue(tr("Pertes", "Loss"), "${p.lossPct.toInt()} %")
                        p.jitterMs?.let { KeyValue(tr("Gigue", "Jitter"), "${it.toInt()} ms") }
                        if (p.minMs != null && p.maxMs != null) KeyValue(tr("Latence min / max", "Latency min / max"), "${p.minMs!!.toInt()} / ${p.maxMs!!.toInt()} ms")
                    } ?: Text(tr("Hors ligne : test impossible.", "Offline: test not possible."))
                    d.advice.forEach { a ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.Lightbulb, null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.title, style = MaterialTheme.typography.titleMedium)
                                Text(a.detail, style = MaterialTheme.typography.bodyMedium)
                                Text(a.evidence, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (a.kind != AdviceKind.NONE && wifi.baseline == null) TextButton(onClick = { graph.wifi.startComparison() }) {
                                    Text(tr("J'essaie ce conseil", "I'll try this"))
                                }
                            }
                        }
                    }
                    Text(tr("L'application ne modifie jamais votre box.", "The app never changes your router."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // --- Canaux (Android) ------------------------------------------------------------------
        val diag = wifi.diagnosis
        if (caps.wifiScan && diag != null && diag.nearby.isNotEmpty()) item {
            SectionCard(tr("Occupation des canaux 2,4 GHz", "2.4 GHz channel usage")) {
                val best = ChannelAnalyzer.bestChannel(diag.nearby, WifiBand.GHZ_2_4)?.channel
                Bars(diag.channels24.map { it.channel.toString() to it.score.toFloat() }, highlight = best?.toString())
                best?.let { Text(tr("Canal le moins encombré : $it", "Least crowded channel: $it"), fontWeight = FontWeight.Medium) }
            }
        }
        if (diag?.scanThrottled == true) item { Banner(tr("Android limite la fréquence des scans : résultats du dernier scan.", "Android limits scan frequency: showing the last results.")) }
        if (caps.wifiScan && diag != null && diag.channels5.any { it.score > 0 }) item {
            SectionCard(tr("Occupation des canaux 5 GHz", "5 GHz channel usage")) {
                val best = ChannelAnalyzer.bestChannel(diag.nearby, WifiBand.GHZ_5)?.channel
                Bars(diag.channels5.map { it.channel.toString() to it.score.toFloat() }, highlight = best?.toString())
                best?.let { Text(tr("Canal le moins encombré : $it", "Least crowded channel: $it"), fontWeight = FontWeight.Medium) }
            }
        }
        if (caps.wifiScan && diag != null && diag.nearby.isNotEmpty()) {
            item { Text(tr("Réseaux voisins", "Nearby networks"), style = MaterialTheme.typography.titleMedium) }
            items(diag.nearby.take(20)) { n ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(n.ssid ?: tr("(réseau masqué)", "(hidden network)"))
                        Text("${bandLabel(n.band)} · ${tr("canal", "channel")} ${n.channel ?: "?"}${n.security?.let { " · $it" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(n.rssi?.let { signalText(it) } ?: "—")
                }
            }
        }

        // --- Surveillance de la connexion ------------------------------------------------------
        item {
            SectionCard(tr("Surveiller ma connexion", "Monitor my connection")) {
                SwitchRow(
                    tr("Tests automatiques", "Automatic tests"),
                    tr("Repère les coupures et les ralentissements, même en arrière-plan.", "Spots outages and slowdowns, even in the background."),
                    checked = settings.lineMonitoring,
                ) { on -> act { graph.setLineMonitoring(on, settings.lineIntervalMinutes) } }
                if (settings.lineMonitoring) {
                    ChoiceChips(listOf("1" to "1 min", "5" to "5 min", "15" to "15 min", "30" to "30 min", "60" to "1 h"), settings.lineIntervalMinutes.toString()) {
                        act { graph.setLineMonitoring(true, it.toInt()) }
                    }
                    val mb = graph.line.monthlyBudgetBytes(settings.lineIntervalMinutes) / 1_000_000.0
                    Text(tr("Consommation estimée : ${(mb * 10).toInt() / 10.0} Mo par mois.", "Estimated usage: ${(mb * 10).toInt() / 10.0} MB per month."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (platform.isIos) Text(tr("Sur iPhone, iOS décide du moment exact des tests en arrière-plan.", "On iPhone, iOS decides when background tests run."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(tr("Sondes par diagnostic", "Probes per diagnosis"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf("20" to "20", "50" to "50", "100" to "100"), settings.lineProbes.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineProbes = v.toInt()) } }
                }
                var target by remember(settings.lineTarget) { mutableStateOf(settings.lineTarget ?: "") }
                val targetValid = target.isBlank() || AppGraph.isSingleHost(target.trim())
                OutlinedTextField(target, { target = it.take(253) }, label = { Text(tr("Cible (vide : votre serveur)", "Target (empty: your server)")) },
                    singleLine = true, isError = !targetValid, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = targetValid && target.trim() != (settings.lineTarget ?: ""), onClick = {
                    act { graph.repo.updateSettings { it.copy(lineTarget = target.trim().ifEmpty { null }) } }
                }) { Text(tr("Enregistrer la cible", "Save target")) }
                var control by remember(settings.lineControlTarget) { mutableStateOf(settings.lineControlTarget ?: "") }
                val controlValid = control.isBlank() || AppGraph.isSingleHost(control.trim())
                OutlinedTextField(control, { control = it.take(253) }, label = { Text(tr("Cible de contrôle (vide : 1.1.1.1)", "Control target (empty: 1.1.1.1)")) },
                    singleLine = true, isError = !controlValid, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = controlValid && control.trim() != (settings.lineControlTarget ?: ""), onClick = {
                    act { graph.repo.updateSettings { it.copy(lineControlTarget = control.trim().ifEmpty { null }) } }
                }) { Text(tr("Enregistrer la cible de contrôle", "Save control target")) }
                Text(tr("Alerte après une coupure d'au moins :", "Alert after an outage of at least:"), style = MaterialTheme.typography.bodySmall)
                ChoiceChips(listOf("0", "5", "15", "30").map { it to "$it min" }, settings.lineOutageAlertMinutes.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineOutageAlertMinutes = v.toInt()) } }
                }
                SwitchRow(tr("Tester aussi en données mobiles", "Also test on mobile data"), checked = settings.lineOnCellular) { v ->
                    act { graph.repo.updateSettings { it.copy(lineOnCellular = v) } }
                }
                Text(tr("Ralentissement : pertes au-dessus de ${settings.lineDegradedLossPct} % ou latence ${settings.lineLatencyFactor}× la normale.",
                    "Slowdown: loss above ${settings.lineDegradedLossPct}% or latency ${settings.lineLatencyFactor}× normal."), style = MaterialTheme.typography.bodySmall)
                ChoiceChips(listOf("2", "5", "10", "20").map { it to "$it %" }, settings.lineDegradedLossPct.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineDegradedLossPct = v.toInt()) } }
                }
                ChoiceChips(listOf("2", "3", "5").map { it to "$it×" }, settings.lineLatencyFactor.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineLatencyFactor = v.toInt()) } }
                }
                if (line.capped) Banner(tr("Plafond mensuel de 50 Mo atteint : tests automatiques suspendus.", "50 MB monthly cap reached: automatic tests paused."),
                    dev.assami.signaltrack.ui.components.BannerTone.WARNING)
                line.openOutageSinceMs?.let { Banner(tr("Coupure en cours depuis ", "Outage ongoing for ") + duration(lang, now - it), dev.assami.signaltrack.ui.components.BannerTone.WARNING) }
                line.lastProbe?.let { p ->
                    KeyValue(tr("Dernier test", "Last test"), rel(p.probedMs, now) + " · " + when (line.lastQuality) {
                        LineQuality.GOOD -> tr("bonne", "good"); LineQuality.FAIR -> tr("moyenne", "fair"); LineQuality.POOR -> tr("mauvaise", "poor"); null -> "—"
                    })
                }
                if (line.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                SecondaryAction(tr("Tester maintenant", "Test now"), enabled = !line.running) { act { graph.line.runOnce(manual = true) } }
                NavRow(Icons.Outlined.Assessment, tr("Rapport de stabilité", "Stability report"), tr("Disponibilité, coupures, latence", "Availability, outages, latency")) {
                    nav.go(Route.LineReport)
                }
            }
        }
        if (connected == null && !caps.wifiScan && !platform.isIos) item {
            dev.assami.signaltrack.ui.components.EmptyState(Icons.Outlined.WifiFind, tr("Wi-Fi indisponible", "Wi-Fi unavailable"), "")
        }
    }
}

@Composable
private fun signalWord(rssi: Int) = when {
    rssi >= -55 -> tr("excellent", "excellent")
    rssi >= -67 -> tr("bon", "good")
    rssi >= -75 -> tr("moyen", "fair")
    else -> tr("faible", "weak")
}

private fun bandLabel(b: WifiBand) = when (b) {
    WifiBand.GHZ_2_4 -> "2,4 GHz"; WifiBand.GHZ_5 -> "5 GHz"; WifiBand.GHZ_6 -> "6 GHz"; WifiBand.UNKNOWN -> "?"
}

/** Rapport de stabilité sur 24 h / 7 jours / 30 jours (F-LIN-05). */
@Composable
fun LineReportScreen() {
    val graph = LocalGraph.current
    val platform = LocalPlatformUi.current
    val lang = LocalLang.current
    var days by remember { mutableStateOf(1) }
    var report by remember { mutableStateOf<dev.assami.signaltrack.core.line.StabilityReport?>(null) }
    var latencies by remember { mutableStateOf<List<Double>>(emptyList()) }
    var preview by remember { mutableStateOf<Report?>(null) }
    var timeline by remember { mutableStateOf<List<Pair<Int, Double>>>(emptyList()) }
    var conclusions by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    val act = rememberAction()
    val now = rememberNow(60_000)
    LaunchedEffect(days) {
        val to = graph.clock.nowMs()
        report = graph.line.report(to - days * 86_400_000L, to)
        latencies = graph.line.latencies(to - days * 86_400_000L, to)
        timeline = graph.line.timeline(to - days * 86_400_000L, to)
        conclusions = report?.let { graph.line.conclusions(it.episodes, to - days * 86_400_000L, to) } ?: emptyMap()
    }
    Screen(tr("Stabilité de la connexion", "Connection stability"), back = true) {
        item { ChoiceChips(listOf("1" to "24 h", "7" to tr("7 jours", "7 days"), "30" to tr("30 jours", "30 days")), days.toString()) { days = it.toInt() } }
        val r = report
        val availability = r?.availabilityPct
        if (r == null || availability == null) item {
            dev.assami.signaltrack.ui.components.EmptyState(Icons.Outlined.Assessment, tr("Pas encore de mesures", "No readings yet"),
                tr("Activez la surveillance ou lancez un test depuis l'onglet Wi-Fi.", "Turn on monitoring or run a test from the Wi-Fi tab."))
        } else {
            item {
                SectionCard {
                    Text("${(availability * 10).toInt() / 10.0} %", style = MaterialTheme.typography.displayMedium)
                    Text(tr("de disponibilité", "availability"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KeyValue(tr("Couverture des mesures", "Measurement coverage"), "${r.coveragePct.toInt()} %")
                    KeyValue(tr("Coupures", "Outages"), r.outages.toString())
                    KeyValue(tr("Ralentissements", "Slowdowns"), r.degradations.toString())
                    r.medianLatencyMs?.let { KeyValue(tr("Latence médiane", "Median latency"), "${it.toInt()} ms") }
                    r.p95LatencyMs?.let { KeyValue(tr("Latence (95 %)", "Latency (95th pct)"), "${it.toInt()} ms") }
                    r.worst?.let { KeyValue(tr("Pire épisode", "Worst episode"), duration(lang, it.durationMs(now))) }
                    if (latencies.size >= 2) {
                        Text(tr("Latence (ms)", "Latency (ms)"), style = MaterialTheme.typography.labelLarge)
                        SignalChart(downsample(latencies, 300), minDb = 0.0, maxDb = latencies.max().coerceAtLeast(100.0), gridLines = emptyList(), unit = "ms")
                    }
                    if (timeline.size >= 2) {
                        Text(tr("Signal Wi-Fi aux mêmes instants", "Wi-Fi signal at the same moments"), style = MaterialTheme.typography.labelLarge)
                        SignalChart(downsample(timeline.map { it.first.toDouble() }, 300))
                        val median = timeline.map { it.second }.sorted()[timeline.size / 2]
                        val odd = timeline.count { it.first >= -65 && it.second > median * 2 }
                        if (odd > 0) Banner(tr("$odd mesures avec un bon signal mais une latence élevée : le Wi-Fi n'est pas en cause.",
                            "$odd readings with good signal but high latency: Wi-Fi is not the cause."))
                    }
                    SecondaryAction(tr("Exporter en PDF", "Export as PDF")) { preview = graph.export.lineReport(r, latencies) }
                }
            }
            items(r.episodes.reversed()) { e ->
                val off = platform.utcOffsetMinutes()
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(if (e.kind == EpisodeKind.OUTAGE) tr("Coupure", "Outage") else tr("Ralentissement", "Slowdown"), fontWeight = FontWeight.Medium)
                        Text("${rel(e.startMs, now)} · ${clock(e.startMs, off)}" + (e.endMs?.let { " → ${clock(it, off)}" } ?: tr(" · en cours", " · ongoing")),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        conclusions[e.startMs]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    Text(duration(lang, e.durationMs(now)))
                }
            }
            item {
                Text(tr("Les périodes sans mesure (téléphone éteint, tests reportés) ne sont pas comptées comme des coupures.",
                    "Periods without readings (phone off, postponed tests) are not counted as outages."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    preview?.let { p ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(p.title) },
            text = { Column { p.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = { TextButton(onClick = { preview = null; act { graph.export.shareReport(p) } }) { Text(tr("Partager", "Share")) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
}

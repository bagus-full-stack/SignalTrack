package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.line.EpisodeKind
import dev.assami.signaltrack.core.line.LineQuality
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.core.wifi.AdviceKind
import dev.assami.signaltrack.core.wifi.ChannelAnalyzer
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.engine.Report
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BigValue
import dev.assami.signaltrack.ui.components.BrandHeader
import dev.assami.signaltrack.ui.components.ChannelBars
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.ComparisonTable
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.MockCard
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.Pill
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.Segmented
import dev.assami.signaltrack.ui.components.SignalChart
import dev.assami.signaltrack.ui.components.SignalLatencyChart
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.i18n.trIn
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
    val settings by remember { graph.store.observeSettings() }.collectAsState(UserSettings())
    val perms by platform.permissions.collectAsState()
    var connected by remember { mutableStateOf<WifiNetwork?>(null) }
    val caps = graph.wifi.capabilities

    LaunchedEffect(Unit) {
        while (true) {
            connected = graph.wifi.sample()
            delay(if (caps.wifiConnectedRssi) 1_000 else 2_000)
        }
    }

    var nearby by remember { mutableStateOf<List<WifiNetwork>>(emptyList()) }
    var scannedAt by remember { mutableStateOf<Long?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var band by remember { mutableStateOf(WifiBand.GHZ_2_4) }

    fun scan() {
        scanning = true
        act {
            nearby = graph.scanWifi()
            scannedAt = graph.clock.nowMs()
            scanning = false
        }
    }
    // Un diagnostic fait son propre scan : on reprend ses réseaux.
    LaunchedEffect(wifi.diagnosis) {
        wifi.diagnosis?.nearby?.takeIf { it.isNotEmpty() }?.let {
            nearby = it
            scannedAt = graph.clock.nowMs()
        }
    }
    LaunchedEffect(caps.wifiScan, perms.wifiDetails) { if (caps.wifiScan) scan() }

    Screen(tr(UiStrings.wiFiConnection), header = {
        BrandHeader(tr("Analyseur Wi-Fi", "Wi-Fi analyser")) {
            if (caps.wifiScan) {
                Button(onClick = { scan() }, enabled = !scanning) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                    Text(tr("Scanner", "Scan"), Modifier.padding(start = 6.dp))
                }
            }
        }
    }) {
        // --- Réseau connecté -------------------------------------------------------------------
        item {
            MockCard {
                val c = connected
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted(tr("RÉSEAU CONNECTÉ", "CONNECTED NETWORK"), Modifier.weight(1f))
                    if (c != null) Pill(tr("Connecté", "Connected"), Color(0xFF0E7A4A), Icons.Outlined.CheckCircle)
                }
                if (c == null) {
                    Text(tr(UiStrings.noWiFiConnectedConnection), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    // F-WIF-01 : un champ indisponible est affiché avec sa raison.
                    val why =
                        when {
                            platform.isIos -> tr(UiStrings.unavailableIosLimit)
                            !perms.wifiDetails -> tr(UiStrings.unavailableLocationPermission)
                            else -> tr(UiStrings.unavailableNotProvidedByAndroid)
                        }
                    Text(c.ssid ?: tr(UiStrings.wiFiNetwork), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val rssi = c.rssi
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rssi != null) Pill(signalWord(rssi), MaterialTheme.colorScheme.primary, Icons.Outlined.Wifi)
                        Text(
                            listOfNotNull(
                                c.band.takeIf { it != WifiBand.UNKNOWN }?.let { bandLabel(it) },
                                c.channel?.let { "${trIn(lang, UiStrings.channel2)} $it" },
                                c.linkSpeedMbps?.let { "$it Mb/s" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (rssi != null) {
                        val text = signalText(rssi)
                        BigValue(text.substringBefore(' '), text.substringAfter(' '))
                    } else if (platform.isIos) {
                        Banner(tr(UiStrings.iosDoesNotLetApps))
                    } else {
                        KeyValue(tr(UiStrings.signal), why)
                    }
                    if (c.ssid == null && !perms.wifiDetails) {
                        TextButton(onClick = { platform.request(PermissionKind.WIFI_DETAILS) }) {
                            Text(tr(UiStrings.showTheNetworkName))
                        }
                    }
                }
            }
        }

        // --- Canaux (Android) ------------------------------------------------------------------
        if (caps.wifiScan && nearby.isNotEmpty()) {
            item {
                MockCard {
                    Column {
                        Text(
                            tr("Occupation des canaux", "Channel usage"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Muted(tr("Encombrement spectral mesuré", "Measured spectrum congestion"))
                    }
                    val bands =
                        listOf(WifiBand.GHZ_2_4, WifiBand.GHZ_5) +
                            listOfNotNull(WifiBand.GHZ_6.takeIf { nearby.any { it.band == WifiBand.GHZ_6 } })
                    Segmented(bands.map { it.name to bandLabel(it) }, band.name) { band = WifiBand.valueOf(it) }
                    val best = ChannelAnalyzer.bestChannel(nearby, band)?.channel
                    val load = ChannelAnalyzer.load(nearby, band)
                    // Au-delà de 2,4 GHz, seuls les canaux occupés et le canal proposé tiennent à l'écran.
                    val bars = if (band == WifiBand.GHZ_2_4) load else load.filter { it.score > 0 || it.channel == best }
                    ChannelBars(bars.map { it.channel.toString() to it.score.toFloat() }, best?.toString())
                    best?.let {
                        Text(tr(UiStrings.leastCrowdedChannel(it)), fontWeight = FontWeight.Medium)
                        Muted(
                            if (band == WifiBand.GHZ_2_4) {
                                tr(
                                    "Le moins encombré des canaux 1, 6 et 11, qui ne se chevauchent pas. Sans garantie d'amélioration.",
                                    "Least crowded of channels 1, 6 and 11, which do not overlap. No guarantee of improvement.",
                                )
                            } else {
                                tr(
                                    "Moins encombré sur cette bande, sans garantie d'amélioration.",
                                    "Less crowded on this band, with no guarantee of improvement.",
                                )
                            },
                        )
                    }
                }
            }
            if (graph.wifi.state.value.diagnosis
                    ?.scanThrottled == true
            ) {
                item { Banner(tr(UiStrings.androidLimitsScanFrequencyShowing)) }
            }
            item {
                MockCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(UiStrings.nearbyNetworks),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        scannedAt?.let { Muted(rel(it, now)) }
                    }
                    nearby.sortedByDescending { it.rssi ?: -200 }.take(20).forEachIndexed { i, n ->
                        if (i > 0) HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(n.ssid ?: tr(UiStrings.hiddenNetwork))
                                Muted(
                                    "${bandLabel(n.band)} · ${tr(UiStrings.channel2)} ${n.channel ?: "?"}" +
                                        (n.security?.let { " · $it" } ?: ""),
                                )
                            }
                            n.rssi?.let { Pill(signalWord(it), MaterialTheme.colorScheme.primary, Icons.Outlined.Wifi) }
                            Text(
                                n.rssi?.let { signalText(it) } ?: "—",
                                Modifier.padding(start = 10.dp),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        // Ce que la maquette ne montre pas, mais qu'exige F-WIF-01 : sous les réseaux.
        connected?.let { c ->
            item {
                val why =
                    when {
                        platform.isIos -> tr(UiStrings.unavailableIosLimit)
                        !perms.wifiDetails -> tr(UiStrings.unavailableLocationPermission)
                        else -> tr(UiStrings.unavailableNotProvidedByAndroid)
                    }
                MockCard {
                    Text(tr("Détails de la connexion", "Connection details"), style = MaterialTheme.typography.titleMedium)
                    KeyValue(tr(UiStrings.nameSsid), c.ssid ?: why)
                    KeyValue("BSSID", c.bssid ?: why)
                    KeyValue(tr(UiStrings.frequency), c.frequencyMhz?.let { "$it MHz" } ?: why)
                    if (wifi.history.size >= 2 && caps.wifiConnectedRssi) {
                        val rssi = wifi.history.map { it.second }
                        Text(tr("Signal récent (dBm)", "Recent signal (dBm)"), style = MaterialTheme.typography.labelLarge)
                        SignalChart(rssi.map { it.toDouble() })
                        Muted(
                            tr(
                                "De gauche (ancien) à droite (récent). Min ${rssi.min()}, max ${rssi.max()} dBm.",
                                "Left (older) to right (newer). Min ${rssi.min()}, max ${rssi.max()} dBm.",
                            ),
                        )
                    }
                }
            }
        }

        if (caps.wifiConnectedRssi) {
            item {
                NavRow(Icons.Outlined.Assessment, tr(UiStrings.coverageMap), tr(UiStrings.measureSignalRoomByRoom)) { nav.go(Route.Heatmap) }
                NavRow(Icons.Outlined.Router, tr("Inventaire Wi-Fi", "Wi-Fi inventory")) { nav.go(Route.Inventory) }
                NavRow(Icons.Outlined.Speed, tr("Diagnostic Internet", "Internet check")) { nav.go(Route.InternetCheck) }
                NavRow(Icons.Outlined.Apartment, tr("Cartographie bâtiment", "Building map")) { nav.go(Route.Building) }
            }
        }

        // --- Assistant ----------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.troubleshootingAssistant)) {
                Text(tr(UiStrings.aTestOfAboutSeconds(settings.lineProbes)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (wifi.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                PrimaryAction(
                    if (wifi.baseline != null) tr(UiStrings.measureAgain) else tr(UiStrings.diagnoseMyConnection),
                    enabled = !wifi.running,
                ) { act { graph.wifi.diagnose() } }
                wifi.comparison?.let { c ->
                    Banner(c)
                    val before = wifi.baseline
                    val after = wifi.diagnosis
                    val pb = before?.probe
                    val pa = after?.probe
                    if (pb != null && pa != null) {
                        fun ms(v: Double?) = v?.let { "${it.toInt()} ms" } ?: "—"
                        val rb = before.connected?.rssi
                        val ra = after.connected?.rssi
                        ComparisonTable(
                            listOf(tr(UiStrings.before), tr(UiStrings.after2), tr(UiStrings.difference)),
                            listOfNotNull(
                                if (rb != null && ra != null) listOf(tr(UiStrings.signal), signalText(rb), signalText(ra), "${ra - rb} dB") else null,
                                listOf(
                                    tr(UiStrings.medianLatency),
                                    ms(pb.medianMs),
                                    ms(pa.medianMs),
                                    ms(pa.medianMs?.let { a -> pb.medianMs?.let { a - it } }),
                                ),
                                listOf(tr(UiStrings.loss), "${pb.lossPct.toInt()} %", "${pa.lossPct.toInt()} %", "${(pa.lossPct - pb.lossPct).toInt()} points"),
                            ),
                        )
                    }
                    TextButton(onClick = { graph.wifi.clearComparison() }) { Text(tr(UiStrings.endComparison)) }
                }
                wifi.diagnosis?.let { d ->
                    d.probe?.let { p ->
                        KeyValue(tr(UiStrings.medianLatency), p.medianMs?.let { "${it.toInt()} ms" } ?: "—")
                        KeyValue(tr(UiStrings.loss), "${p.lossPct.toInt()} %")
                        p.jitterMs?.let { KeyValue(tr(UiStrings.jitter), "${it.toInt()} ms") }
                        if (p.minMs != null && p.maxMs != null) KeyValue(tr(UiStrings.latencyMinMax), "${p.minMs!!.toInt()} / ${p.maxMs!!.toInt()} ms")
                    } ?: Text(tr(UiStrings.offlineTestNotPossible))
                    d.advice.forEach { a ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.Lightbulb, null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.title, style = MaterialTheme.typography.titleMedium)
                                Text(a.detail, style = MaterialTheme.typography.bodyMedium)
                                Text(a.evidence, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (a.kind != AdviceKind.NONE && wifi.baseline == null) {
                                    TextButton(onClick = { graph.wifi.startComparison() }) {
                                        Text(tr(UiStrings.iLlTryThis))
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        tr(UiStrings.theAppNeverChangesYour),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // --- Surveillance de la connexion ------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.monitorMyConnection)) {
                SwitchRow(
                    tr(UiStrings.automaticTests),
                    tr(UiStrings.spotsOutagesAndSlowdownsEven),
                    checked = settings.lineMonitoring,
                ) { on -> act { graph.setLineMonitoring(on, settings.lineIntervalMinutes) } }
                if (settings.lineMonitoring) {
                    ChoiceChips(
                        listOf("1" to "1 min", "5" to "5 min", "15" to "15 min", "30" to "30 min", "60" to "1 h"),
                        settings.lineIntervalMinutes.toString(),
                    ) {
                        act { graph.setLineMonitoring(true, it.toInt()) }
                    }
                    val mb = graph.line.monthlyBudgetBytes(settings.lineIntervalMinutes) / 1_000_000.0
                    Text(
                        tr(UiStrings.estimatedUsageMbPerMonth(L10n.decimal(mb))),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (platform.isIos) {
                        Text(
                            tr(UiStrings.onIphoneIosDecidesWhen),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(tr(UiStrings.probesPerDiagnosis), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf("20" to "20", "50" to "50", "100" to "100"), settings.lineProbes.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineProbes = v.toInt()) } }
                }
                var target by remember(settings.lineTarget) { mutableStateOf(settings.lineTarget ?: "") }
                val targetValid = target.isBlank() || AppGraph.isSingleHost(target.trim())
                OutlinedTextField(
                    target,
                    { target = it.take(253) },
                    label = { Text(tr(UiStrings.targetEmptyYourServer)) },
                    singleLine = true,
                    isError = !targetValid,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = targetValid && target.trim() != (settings.lineTarget ?: ""), onClick = {
                    act { graph.repo.updateSettings { it.copy(lineTarget = target.trim().ifEmpty { null }) } }
                }) { Text(tr(UiStrings.saveTarget)) }
                var control by remember(settings.lineControlTarget) { mutableStateOf(settings.lineControlTarget ?: "") }
                val controlValid = control.isBlank() || AppGraph.isSingleHost(control.trim())
                OutlinedTextField(
                    control,
                    { control = it.take(253) },
                    label = { Text(tr(UiStrings.controlTargetEmpty11)) },
                    singleLine = true,
                    isError = !controlValid,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = controlValid && control.trim() != (settings.lineControlTarget ?: ""), onClick = {
                    act { graph.repo.updateSettings { it.copy(lineControlTarget = control.trim().ifEmpty { null }) } }
                }) { Text(tr(UiStrings.saveControlTarget)) }
                Text(tr(UiStrings.alertAfterAnOutageOf), style = MaterialTheme.typography.bodySmall)
                ChoiceChips(listOf("0", "5", "15", "30").map { it to "$it min" }, settings.lineOutageAlertMinutes.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineOutageAlertMinutes = v.toInt()) } }
                }
                SwitchRow(tr(UiStrings.alsoTestOnMobileData), checked = settings.lineOnCellular) { v ->
                    act { graph.repo.updateSettings { it.copy(lineOnCellular = v) } }
                }
                Text(
                    tr(UiStrings.slowdownLossAboveOrLatency(settings.lineDegradedLossPct, settings.lineLatencyFactor)),
                    style = MaterialTheme.typography.bodySmall,
                )
                ChoiceChips(listOf("2", "5", "10", "20").map { it to "$it %" }, settings.lineDegradedLossPct.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineDegradedLossPct = v.toInt()) } }
                }
                ChoiceChips(listOf("2", "3", "5").map { it to "$it×" }, settings.lineLatencyFactor.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(lineLatencyFactor = v.toInt()) } }
                }
                if (line.capped) {
                    Banner(
                        tr(UiStrings.s50mbmonthlycapreached),
                        dev.assami.signaltrack.ui.components.BannerTone.WARNING,
                    )
                }
                line.openOutageSinceMs?.let {
                    Banner(
                        tr(UiStrings.outageOngoingFor) + duration(lang, now - it),
                        dev.assami.signaltrack.ui.components.BannerTone.WARNING,
                    )
                }
                line.lastProbe?.let { p ->
                    KeyValue(
                        tr(UiStrings.lastTest),
                        rel(p.probedMs, now) + " · " +
                            when (line.lastQuality) {
                                LineQuality.GOOD -> tr(UiStrings.good)
                                LineQuality.FAIR -> tr(UiStrings.fair)
                                LineQuality.POOR -> tr(UiStrings.poor)
                                null -> "—"
                            },
                    )
                }
                if (line.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                SecondaryAction(tr(UiStrings.testNow), enabled = !line.running) { act { graph.line.runOnce(manual = true) } }
                NavRow(Icons.Outlined.Assessment, tr(UiStrings.stabilityReport), tr(UiStrings.availabilityOutagesLatency)) {
                    nav.go(Route.LineReport)
                }
            }
        }
        if (connected == null && !caps.wifiScan && !platform.isIos) {
            item {
                dev.assami.signaltrack.ui.components
                    .EmptyState(Icons.Outlined.WifiFind, tr(UiStrings.wiFiUnavailable), "")
            }
        }
    }
}

@Composable
private fun signalWord(rssi: Int) =
    when {
        rssi >= -55 -> tr(UiStrings.excellent)
        rssi >= -67 -> tr(UiStrings.good2)
        rssi >= -75 -> tr(UiStrings.fair2)
        else -> tr(UiStrings.weak)
    }

private fun bandLabel(b: WifiBand) =
    when (b) {
        WifiBand.GHZ_2_4 -> L10n.decimal(2.4) + " GHz"
        WifiBand.GHZ_5 -> "5 GHz"
        WifiBand.GHZ_6 -> "6 GHz"
        WifiBand.UNKNOWN -> "?"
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
    Screen(tr(UiStrings.connectionStability), back = true) {
        item { ChoiceChips(listOf("1" to "24 h", "7" to tr(UiStrings.s7days), "30" to tr(UiStrings.s30days)), days.toString()) { days = it.toInt() } }
        val r = report
        val availability = r?.availabilityPct
        if (r == null || availability == null) {
            item {
                dev.assami.signaltrack.ui.components.EmptyState(
                    Icons.Outlined.Assessment,
                    tr(UiStrings.noReadingsYet),
                    tr(UiStrings.turnOnMonitoringOrRun),
                )
            }
        } else {
            item {
                SectionCard {
                    Text("${L10n.decimal(availability)} %", style = MaterialTheme.typography.displayMedium)
                    Text(tr(UiStrings.availability), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KeyValue(tr(UiStrings.measurementCoverage), "${r.coveragePct.toInt()} %")
                    KeyValue(tr(UiStrings.outages), r.outages.toString())
                    KeyValue(tr(UiStrings.slowdowns), r.degradations.toString())
                    r.medianLatencyMs?.let { KeyValue(tr(UiStrings.medianLatency), "${it.toInt()} ms") }
                    r.p95LatencyMs?.let { KeyValue(tr(UiStrings.latency95thPct), "${it.toInt()} ms") }
                    r.worst?.let { KeyValue(tr(UiStrings.worstEpisode), duration(lang, it.durationMs(now))) }
                    if (latencies.size >= 2) {
                        Text(tr(UiStrings.latencyMs), style = MaterialTheme.typography.labelLarge)
                        SignalChart(downsample(latencies, 300), minDb = 0.0, maxDb = latencies.max().coerceAtLeast(100.0), gridLines = emptyList(), unit = "ms")
                    }
                    if (timeline.size >= 2) {
                        Text(tr(UiStrings.signalAndLatency), style = MaterialTheme.typography.labelLarge)
                        val median = timeline.map { it.second }.sorted()[timeline.size / 2]
                        val isOdd = { rssi: Int, latency: Double -> rssi >= -65 && latency > median * 2 }
                        SignalLatencyChart(timeline, isOdd, tr(UiStrings.signalAndLatency))
                        val odd = timeline.count { isOdd(it.first, it.second) }
                        if (odd > 0) {
                            Text(tr(UiStrings.highlightedGoodSignal), style = MaterialTheme.typography.bodySmall)
                            Banner(tr(UiStrings.readingsWithGoodSignalBut(odd)))
                        }
                    }
                    SecondaryAction(tr(UiStrings.exportAsPdf)) { preview = graph.export.lineReport(r, latencies) }
                }
            }
            items(r.episodes.reversed()) { e ->
                val off = platform.utcOffsetMinutes()
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(if (e.kind == EpisodeKind.OUTAGE) tr(UiStrings.outage) else tr(UiStrings.slowdown), fontWeight = FontWeight.Medium)
                        Text(
                            "${rel(e.startMs, now)} · ${clock(e.startMs, off)}" + (e.endMs?.let { " → ${clock(it, off)}" } ?: tr(UiStrings.ongoing)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        conclusions[e.startMs]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    Text(duration(lang, e.durationMs(now)))
                }
            }
            item {
                Text(
                    tr(UiStrings.periodsWithoutReadingsPhoneOff),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    preview?.let { p ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(p.title) },
            text = {
                Column {
                    Text(tr(UiStrings.shareWarning), style = MaterialTheme.typography.bodySmall)
                    p.lines.forEach {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    act { graph.export.shareReport(p) }
                }) { Text(tr(UiStrings.share)) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }
}

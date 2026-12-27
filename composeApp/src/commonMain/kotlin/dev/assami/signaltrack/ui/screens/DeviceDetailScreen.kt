package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.rooms.Confidence
import dev.assami.signaltrack.core.scan.ShareTtl
import dev.assami.signaltrack.core.signal.ProximityClassifier
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.core.signal.radarIntervalMs
import dev.assami.signaltrack.core.stats.SessionStats
import dev.assami.signaltrack.shared.engine.ExportFormat
import dev.assami.signaltrack.shared.engine.Report
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.remote.ShareLinkResult
import dev.assami.signaltrack.shared.remote.Sighting
import dev.assami.signaltrack.shared.util.IsoTime
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.LocalSnackbar
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BigValue
import dev.assami.signaltrack.ui.components.CappedFont
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.MockCard
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.Pill
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.RssiChart
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SignalBar
import dev.assami.signaltrack.ui.components.SignalChart
import dev.assami.signaltrack.ui.components.SliderRow
import dev.assami.signaltrack.ui.components.StatTile
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.TileRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.components.proximityLabel
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.i18n.trIn
import dev.assami.signaltrack.ui.rememberAction
import dev.assami.signaltrack.ui.rememberShareWarning
import dev.assami.signaltrack.ui.theme.Proximity
import dev.assami.signaltrack.ui.theme.isDark
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/** Fiche d'un appareil : où il est, le chercher, être prévenu, son historique. */
@Composable
fun DeviceDetailScreen(
    deviceId: String,
    startRadar: Boolean = false,
) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val lang = LocalLang.current
    val act = rememberAction()
    val warnThenShare = rememberShareWarning()
    val snackbar = LocalSnackbar.current
    val now = rememberNow()
    val state by graph.tracking.state.collectAsState()
    val live = state.tracked.firstOrNull { it.record.id == deviceId }
    val rules by remember { graph.store.observeAlertRules() }.collectAsState(emptyList())
    val settings by remember { graph.store.observeSettings() }.collectAsState(
        dev.assami.signaltrack.shared.model
            .UserSettings(),
    )
    val sightings by remember { graph.store.observeSightings() }.collectAsState(emptyList<SightingRecord>())
    val phones by remember { graph.store.observeAppDevices() }.collectAsState(emptyList())
    val authState = graph.auth?.state?.collectAsState()
    val signedIn = authState?.value is dev.assami.signaltrack.shared.auth.AuthState.SignedIn
    // Fenêtre réglable (F-BLE-03, F-DAT-02) : elle pilote la courbe, les statistiques et l'export.
    var windowMs by remember { mutableStateOf(5 * 60_000L) }
    val loaded by remember(windowMs) { graph.store.observeMeasurements(deviceId, graph.clock.nowMs() - windowMs) }.collectAsState(emptyList())
    val measurements = remember(loaded, now / 10_000) { loaded.filter { it.timestampMs >= now - windowMs } }
    val notes by remember(deviceId) { graph.store.observeSessionNotes(deviceId) }.collectAsState(emptyList())

    val defaultThreshold =
        remember { graph.store.observeSettings() }
            .collectAsState(UserSettings())
            .value.defaultThresholdDbm
    var finding by remember { mutableStateOf(startRadar) }
    var showLimits by remember { mutableStateOf(false) }
    var ringing by remember { mutableStateOf(false) }
    var ringFailed by remember { mutableStateOf(false) }
    var rememberPlace by remember(deviceId) { mutableStateOf(graph.places.isEnabled(deviceId)) }
    var radarSound by remember { mutableStateOf(true) }
    var radarVibrate by remember { mutableStateOf(true) }
    var renaming by remember { mutableStateOf(false) }
    var calibrating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf<Int?>(null) }
    var readingBattery by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<SessionNoteRecord?>(null) }
    var links by remember { mutableStateOf<List<ShareLinkResult>?>(null) }
    val appDevices by remember { graph.store.observeAppDevices() }.collectAsState(emptyList())
    var history by remember { mutableStateOf<List<Sighting>>(emptyList()) }
    LaunchedEffect(deviceId, signedIn) { history = if (signedIn) runCatching { graph.sightings(deviceId) }.getOrDefault(emptyList()) else emptyList() }
    var shareTtl by remember { mutableStateOf(ShareTtl.DEFAULT) }

    /** Aperçu en attente de validation : le rapport montré et l'action à lancer. */
    var preview by remember { mutableStateOf<Pair<Report, suspend () -> Unit>?>(null) }

    DisposableEffect(finding) {
        platform.keepScreenOn(finding)
        onDispose { platform.keepScreenOn(false) }
    }
    DisposableEffect(Unit) {
        graph.startScan()
        onDispose { }
    }
    // Mode radar : la cadence suit le niveau de proximité.
    val proximity =
        state.tracked
            .firstOrNull { it.record.id == deviceId }
            ?.takeIf { it.inRange }
            ?.proximity
    LaunchedEffect(finding, proximity, radarSound, radarVibrate) {
        val every = proximity?.let { radarIntervalMs(it) } ?: return@LaunchedEffect
        while (finding && (radarSound || radarVibrate)) {
            platform.radarPulse(radarSound, radarVibrate)
            delay(every)
        }
    }

    if (live == null) {
        Screen(tr(UiStrings.device), back = true) {
            item { Text(tr(UiStrings.thisDeviceIsNoLonger)) }
        }
        return
    }
    val device = live.record
    val lossRule = rules.firstOrNull { it.deviceId == deviceId && it.type == AlertType.LOSS }
    val thresholdRule = rules.firstOrNull { it.deviceId == deviceId && it.type == AlertType.THRESHOLD }
    val where =
        remember(sightings, phones, device, now / 10_000) {
            graph.rooms
                .whereabouts(
                    listOf(device),
                    sightings,
                    phones,
                    graph.status.value.thisDevice
                        ?.id,
                    now,
                    settings.roomMarginDb,
                ).firstOrNull()
        }

    val level = if (live.inRange) live.proximity else ProximityLevel.OUT_OF_RANGE
    val windows = listOf(1, 5, 15, 60, 360, 1440, 10_080)

    fun windowLabel(m: Int) =
        if (m < 60) {
            "$m min"
        } else if (m < 10_080) {
            "${m / 60} h"
        } else {
            trIn(lang, UiStrings.s7d)
        }
    val stats = remember(measurements) { SessionStats.of(measurements) }

    Screen(device.displayName, back = true, header = {
        CappedFont {
            Row(Modifier.fillMaxWidth().statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr(UiStrings.back)) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            device.displayName,
                            Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Pill("BLE", MaterialTheme.colorScheme.primary)
                    }
                    Muted(tr("son adresse peut changer", "its address may change"))
                }
                IconButton(onClick = { renaming = true }) { Icon(Icons.Outlined.Edit, tr(UiStrings.rename)) }
            }
        }
    }) {
        // --- Signal reçu ----------------------------------------------------------------------
        item {
            MockCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Muted(tr("SIGNAL REÇU (RSSI)", "RECEIVED SIGNAL (RSSI)"))
                        val text = live.smoothedRssi.takeIf { live.inRange }?.let { signalText(it) }
                        BigValue(text?.substringBefore(' ') ?: "—", text?.substringAfter(' ') ?: "dBm")
                    }
                    Pill(proximityLabel(level), Proximity.color(level, isDark()), Icons.Outlined.SignalCellularAlt)
                }
                HorizontalDivider()
                Row {
                    Muted(tr("Valeur lissée · ", "Smoothed value · ") + tr(UiStrings.seen) + rel(live.lastSeenMs, now), Modifier.weight(1f))
                    live.rssi.takeIf { live.inRange }?.let { Muted(tr("Brut : ", "Raw: ") + signalText(it)) }
                }
            }
        }

        // --- Courbe ---------------------------------------------------------------------------
        item {
            MockCard {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Courbe RSSI", "RSSI curve"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Muted(tr("Fenêtre active : ", "Active window: ") + windowLabel((windowMs / 60_000).toInt()))
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    ChoiceChips(windows.map { (it * 60_000L).toString() to windowLabel(it) }, windowMs.toString()) { windowMs = it.toLong() }
                }
                if (measurements.size < 2) {
                    Text(tr(UiStrings.theChartAppearsWithThe), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    RssiChart(
                        measurements,
                        now - windowMs,
                        now,
                        thresholdRule?.takeIf { it.enabled && it.deletedMs == null }?.thresholdDbm,
                    )
                    Muted(
                        tr(
                            "— Lissé (plein)   - - Brut (pointillé)   ▒ Trou de mesure",
                            "— Smoothed (solid)   - - Raw (dashed)   ▒ Measurement gap",
                        ),
                        Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
        item {
            FilledTonalButton(onClick = { nav.go(Route.Overlay) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.CompareArrows, null)
                Text(tr("Comparer (jusqu'à 5 appareils)", "Compare (up to 5 devices)"), Modifier.padding(start = 8.dp))
            }
        }

        // --- Statistiques ----------------------------------------------------------------------
        stats?.let { st ->
            item {
                Text(tr("Statistiques", "Statistics"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TileRow {
                        StatTile(tr(UiStrings.average), signalText(st.mean), Modifier.weight(1f))
                        StatTile(tr("Écart-type", "Std dev"), "±${oneDecimal(st.stdDev)} dB", Modifier.weight(1f))
                    }
                    TileRow {
                        StatTile("Min", signalText(st.min), Modifier.weight(1f))
                        StatTile("Max", signalText(st.max), Modifier.weight(1f))
                    }
                    MockCard {
                        KeyValue(tr("Durée d'observation", "Observation time"), duration(lang, st.presenceMs))
                        // F-BLE-04 : l'effet du lissage est chiffré.
                        KeyValue(tr(UiStrings.smoothedStdDev), "${oneDecimal(stdDev(measurements.map { m -> m.rssiSmoothed }))} dB")
                    }
                }
            }
        }
        item {
            MockCard(Modifier.clickable { showLimits = !showLimits }) {
                Row {
                    Text(tr("Limites de cette mesure", "Limits of this measurement"), Modifier.weight(1f))
                    Text(if (showLimits) "▴" else "▾")
                }
                if (showLimits) {
                    Muted(
                        tr(
                            "Le RSSI dépend des obstacles, du corps et de l'orientation : ce n'est pas une distance. " +
                                "Une adresse Bluetooth peut changer ou être imitée.",
                            "RSSI depends on obstacles, your body and orientation: it is not a distance. " +
                                "A Bluetooth address can change or be imitated.",
                        ),
                    )
                }
            }
        }

        // --- Faire sonner et dernier lieu -----------------------------------------------------
        item {
            SectionCard(tr("Retrouver autrement", "Other ways to find it")) {
                val platformId = live.record.platformId
                if (platformId != null) {
                    OutlinedButton(enabled = !ringing && live.inRange, onClick = {
                        ringing = true
                        ringFailed = false
                        act {
                            ringFailed = !graph.ring(platformId)
                            ringing = false
                        }
                    }) { Text(if (ringing) tr("Sonnerie…", "Ringing…") else tr("Faire sonner", "Make it ring")) }
                    if (ringFailed) Muted(tr("Cet appareil ne sait pas sonner sur demande.", "This device cannot ring on request."))
                }
                if (graph.places.available) {
                    SwitchRow(
                        tr("Mémoriser le dernier lieu", "Remember the last place"),
                        tr("Gardé sur ce téléphone, jamais envoyé.", "Kept on this phone, never sent."),
                        rememberPlace,
                    ) {
                        rememberPlace = it
                        if (it) platform.request(PermissionKind.WIFI_DETAILS)
                        act { graph.setRememberPlace(deviceId, it) }
                    }
                    val place = if (rememberPlace) graph.places.last(deviceId) else null
                    if (place != null) {
                        Muted(tr(UiStrings.seen) + rel(place.atMs, now))
                        TextButton(onClick = { graph.places.mapUrl(place)?.let(platform::openUrl) }) {
                            Text(tr("Voir sur la carte", "Open in maps"))
                        }
                    }
                }
            }
        }

        // --- Mode chaud / froid ---------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.findTheDevice)) {
                if (!finding) {
                    Text(tr(UiStrings.walkAroundTheBarFills), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PrimaryAction(tr(UiStrings.startSearching)) { finding = true }
                } else {
                    val trend =
                        remember(measurements) {
                            val last = measurements.takeLast(6).map { it.rssiSmoothed }
                            if (last.size < 6) 0.0 else last.takeLast(3).average() - last.take(3).average()
                        }
                    Text(
                        when {
                            !live.inRange -> tr(UiStrings.noSignalTryAnotherRoom)
                            trend > 1.5 -> tr(UiStrings.warmerKeepGoingThisWay)
                            trend < -1.5 -> tr(UiStrings.colderTurnAround)
                            else -> tr(UiStrings.steadyTurnAroundSlowly)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    SignalBar(if (live.inRange) live.smoothedRssi else null)
                    SwitchRow(tr(UiStrings.sound), checked = radarSound) { radarSound = it }
                    SwitchRow(tr(UiStrings.vibration), checked = radarVibrate) { radarVibrate = it }
                    TextButton(onClick = { finding = false }) { Text(tr(UiStrings.foundIt)) }
                }
            }
        }

        // --- Où est-il ? (sentinelles) ---------------------------------------------------------
        if (where != null && (where.estimate.sentinelsSeeing > 0 || where.lastSeenBy != null)) {
            item {
                SectionCard(tr(UiStrings.whereIsIt)) {
                    if (where.estimate.sentinelsSeeing > 0) {
                        if (where.estimate.room == null) Text(tr(UiStrings.roomUndetermined))
                        Text(tr(UiStrings.roomHelp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    where.estimate.room?.let { room ->
                        KeyValue(tr(UiStrings.likelyRoom), room)
                        KeyValue(
                            tr(UiStrings.confidence),
                            when (where.estimate.confidence) {
                                Confidence.HIGH -> tr(UiStrings.high)
                                Confidence.MEDIUM -> tr(UiStrings.medium)
                                Confidence.LOW -> tr(UiStrings.low)
                            },
                        )
                    }
                    where.lastSeenBy?.let { by ->
                        KeyValue(
                            tr(UiStrings.lastDetection),
                            "$by${where.lastSeenRoom?.let { " ($it)" } ?: ""} · ${rel(where.lastSeenMs, now)}",
                        )
                    }
                }
            }
        }

        // --- Alertes --------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.alerts)) {
                // F-ALR-04
                if (platform.isIos) Banner(tr(UiStrings.iosForegroundOnly))
                var delayS by remember(lossRule?.lossDelaySeconds) { mutableFloatStateOf((lossRule?.lossDelaySeconds ?: settings.lossDelaySeconds).toFloat()) }
                SwitchRow(
                    tr(UiStrings.warnMeIfILeave),
                    tr(UiStrings.notificationWhenTheDeviceIs),
                    checked = lossRule?.enabled == true && lossRule.deletedMs == null,
                ) { on -> act { graph.repo.setLossRule(deviceId, delayS.toInt(), enabled = on) } }
                if (lossRule?.enabled == true) {
                    SliderRow(
                        tr(UiStrings.after),
                        duration(lang, delayS.toLong() * 1000).let { if (delayS < 60) "${delayS.toInt()} s" else it },
                        delayS,
                        10f..600f,
                        onChange = { delayS = (it / 10).toInt() * 10f },
                        onDone = { act { graph.repo.setLossRule(deviceId, delayS.toInt()) } },
                    )
                }
                var threshold by remember(
                    thresholdRule?.thresholdDbm,
                    defaultThreshold,
                ) { mutableFloatStateOf((thresholdRule?.thresholdDbm ?: defaultThreshold).toFloat()) }
                SwitchRow(
                    tr(UiStrings.warnMeWhenItMoves),
                    tr(UiStrings.notificationWhenTheSignalDrops),
                    checked = thresholdRule?.enabled == true && thresholdRule.deletedMs == null,
                ) { on -> act { graph.repo.setThresholdRule(deviceId, threshold.toInt(), enabled = on) } }
                if (thresholdRule?.enabled == true) {
                    SliderRow(
                        tr(UiStrings.threshold),
                        "${threshold.toInt()} dBm",
                        threshold,
                        -100f..-40f,
                        onChange = { threshold = it.toInt().toFloat() },
                        onDone = { act { graph.repo.setThresholdRule(deviceId, threshold.toInt()) } },
                    )
                }
                settings.quietHours?.let { q ->
                    Text(
                        tr(UiStrings.quietHoursSilentAlerts(clock(q.startMinute * 60_000L, 0), clock(q.endMinute * 60_000L, 0))),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // --- Outils ---------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.tools)) {
                NavRow(
                    Icons.Outlined.BatteryStd,
                    tr(UiStrings.readBattery),
                    when {
                        readingBattery -> tr(UiStrings.reading)
                        battery != null -> "$battery %"
                        else -> tr(UiStrings.ifTheDeviceSharesIt)
                    },
                ) {
                    readingBattery = true
                    act {
                        battery = graph.readBattery(deviceId)
                        readingBattery = false
                        if (battery == null) snackbar.showSnackbar(trIn(lang, UiStrings.thisDeviceDoesNotShare))
                    }
                }
                NavRow(Icons.Outlined.Science, tr("Analyseur d'annonces", "Advertisement analyser")) { nav.go(Route.Analyzer(deviceId)) }
                NavRow(Icons.Outlined.Memory, tr("Explorateur GATT", "GATT explorer")) { nav.go(Route.Gatt(deviceId)) }
                NavRow(
                    Icons.Outlined.Straighten,
                    tr(UiStrings.calibrateAt1Metre),
                    device.rssiAtOneMeter?.let { tr(UiStrings.referenceDbm(it)) } ?: tr(UiStrings.improvesDisplayedDistances),
                ) { calibrating = true }
                NavRow(
                    Icons.Outlined.CompareArrows,
                    tr(UiStrings.compareTwoSessions),
                    tr(UiStrings.beforeAfterMovingTheRouter),
                ) { nav.go(Route.Compare(deviceId)) }
            }
        }

        if (history.isNotEmpty()) {
            item {
                SectionCard(tr(UiStrings.latestSentinelDetections)) {
                    history.forEach { s ->
                        val name = appDevices.firstOrNull { it.id == s.sentinelDeviceId }?.name ?: tr(UiStrings.sentinel)
                        KeyValue(name, rel(s.seenAtMs, now) + (s.proximity?.let { " · " + proximityLabel(ProximityLevel.entries[it.coerceIn(0, 3)]) } ?: ""))
                    }
                }
            }
        }

        // --- Notes ---------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.notes)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        noteText,
                        { noteText = it.take(500) },
                        Modifier.weight(1f),
                        placeholder = { Text(tr(UiStrings.eGLeftInThe)) },
                        singleLine = true,
                    )
                    TextButton(enabled = noteText.isNotBlank(), onClick = {
                        val text = noteText
                        noteText = ""
                        act { graph.repo.addNote(deviceId, graph.clock.nowMs(), null, text) }
                    }) { Text(tr(UiStrings.add)) }
                }
            }
        }
        items(notes, key = { it.id }) { n ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.note)
                    Text(rel(n.startedMs, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { editing = n }) { Icon(Icons.Outlined.Edit, tr(UiStrings.edit)) }
                IconButton(onClick = { act { graph.repo.deleteNote(n) } }) { Icon(Icons.Outlined.Delete, tr(UiStrings.delete)) }
            }
        }

        // --- Export et partage ---------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.exportReadings)) {
                Text(
                    tr(UiStrings.thePeriodSelectedAboveThe),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { f ->
                        TextButton(onClick = {
                            act {
                                val to = graph.clock.nowMs()
                                val send: suspend () -> Unit = { graph.export.build(deviceId, to - windowMs, to, f)?.let { graph.export.share(it) } }
                                if (f == ExportFormat.PDF) {
                                    graph.export
                                        .report(
                                            deviceId,
                                            to - windowMs,
                                            to,
                                        )?.let { preview = it to send }
                                } else {
                                    warnThenShare(send)
                                }
                            }
                        }) {
                            Icon(Icons.Outlined.IosShare, null)
                            Text(" " + f.extension.uppercase())
                        }
                    }
                }
                if (graph.hasBackend) {
                    Text(tr(UiStrings.temporaryShareLinkPdfReport), style = MaterialTheme.typography.titleSmall)
                    if (!signedIn) {
                        Text(tr(UiStrings.signInToCreateA), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Row {
                            listOf(ExportFormat.CSV, ExportFormat.JSON).forEach { f ->
                                TextButton(onClick = {
                                    act {
                                        val to = graph.clock.nowMs()
                                        graph.export.build(deviceId, to - windowMs, to, f)?.let {
                                            graph.export.backup(it)
                                            snackbar.showSnackbar(trIn(lang, UiStrings.savedToYourPrivateStorage))
                                        }
                                    }
                                }) { Text(tr(UiStrings.backUp) + f.extension.uppercase()) }
                            }
                        }
                        ChoiceChips(ShareTtl.entries.map { it.name to it.apiValue }, shareTtl.name) { shareTtl = ShareTtl.valueOf(it) }
                        TextButton(onClick = {
                            act {
                                val to = graph.clock.nowMs()
                                graph.export.report(deviceId, to - windowMs, to)?.let { report ->
                                    preview = report to
                                        suspend {
                                            graph.export.build(deviceId, to - windowMs, to, ExportFormat.PDF)?.let { file ->
                                                val link = graph.export.createLink(file, shareTtl)
                                                platform.shareText(link.url)
                                            }
                                            Unit
                                        }
                                }
                            }
                        }) {
                            Icon(Icons.Outlined.Link, null)
                            Text(" " + tr(UiStrings.createLink))
                        }
                        TextButton(onClick = { act { links = graph.export.activeLinks() } }) { Text(tr(UiStrings.showActiveLinks)) }
                        links?.let { list ->
                            if (list.isEmpty()) Text(tr(UiStrings.noActiveLink))
                            list.forEach { l ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr(UiStrings.expires) + IsoTime.format(l.expiresAtMs).take(16).replace('T', ' ') + " UTC", Modifier.weight(1f))
                                    TextButton(onClick = {
                                        act {
                                            graph.export.revokeLink(l.id)
                                            links = graph.export.activeLinks()
                                            snackbar.showSnackbar(
                                                trIn(
                                                    lang,
                                                    UiStrings.linkRevoked,
                                                ),
                                            )
                                        }
                                    }) { Text(tr(UiStrings.revoke), color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(tr(UiStrings.stopTrackingThisDevice), color = MaterialTheme.colorScheme.error)
            }
        }
        if (!graph.hasBackend) item { Banner(tr(UiStrings.localModeNoDataIs)) }
    }

    editing?.let { n ->
        var text by remember(n.id) { mutableStateOf(n.note) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr(UiStrings.editNote)) },
            text = { OutlinedTextField(text, { text = it.take(500) }) },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        editing = null
                        act { graph.repo.editNote(n, text) }
                    },
                ) { Text(tr(UiStrings.save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }

    preview?.let { (report, send) ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(report.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(tr(UiStrings.shareWarning), style = MaterialTheme.typography.bodySmall)
                    report.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    SignalChart(report.chart)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    preview = null
                    act { send() }
                }) { Text(tr(UiStrings.share)) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }

    if (renaming) {
        var name by remember { mutableStateOf(device.displayName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(tr(UiStrings.rename)) },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    renaming = false
                    act { graph.repo.rename(deviceId, name) }
                }) { Text(tr(UiStrings.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(tr(UiStrings.cancel)) } },
        )
    }

    if (calibrating) {
        CalibrationDialog(
            current = { live.rssi },
            onDone = { samples ->
                calibrating = false
                if (samples.size >= 10) {
                    act {
                        val t = ProximityClassifier.calibrate(samples)
                        graph.repo.calibrate(deviceId, t.rssiAtOneMeter)
                        snackbar.showSnackbar(trIn(lang, UiStrings.calibrationSavedDbmAt1(t.rssiAtOneMeter)))
                    }
                }
            },
            onCancel = { calibrating = false },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr(UiStrings.stopTracking)) },
            text = { Text(tr(UiStrings.thisDeviceSAlertsWill)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    act {
                        graph.repo.untrack(deviceId)
                        nav.back()
                    }
                }) {
                    Text(tr(UiStrings.stopTracking2), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr(UiStrings.cancel)) } },
        )
    }
}

/** Calibration guidée : 15 secondes à 1 mètre, au moins 10 mesures. */
@Composable
private fun CalibrationDialog(
    current: () -> Int?,
    onDone: (List<Int>) -> Unit,
    onCancel: () -> Unit,
) {
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val samples = remember { mutableStateListOf<Int>() }
    if (running) {
        LaunchedEffect(Unit) {
            repeat(30) { i ->
                current()?.let { samples += it }
                progress = (i + 1) / 30f
                delay(500)
            }
            onDone(samples.toList())
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(tr(UiStrings.calibrateAt1Metre)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr(UiStrings.placeTheDevice1Metre))
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(tr(UiStrings.readings2(samples.size)), fontWeight = FontWeight.Medium)
                }
            }
        },
        confirmButton = { if (!running) TextButton(onClick = { running = true }) { Text(tr(UiStrings.start)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr(UiStrings.cancel)) } },
    )
}

private fun trIn(
    lang: dev.assami.signaltrack.ui.i18n.Lang,
    m: dev.assami.signaltrack.core.Msg,
) = dev.assami.signaltrack.ui.i18n
    .trIn(lang, m)

private fun oneDecimal(v: Double) = L10n.decimal(v)

private fun stdDev(values: List<Double>): Double {
    if (values.size < 2) return 0.0
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
}

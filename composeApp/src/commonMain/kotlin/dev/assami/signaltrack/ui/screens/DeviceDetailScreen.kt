package dev.assami.signaltrack.ui.screens

import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.components.proximityLabel
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.shared.remote.Sighting
import dev.assami.signaltrack.shared.remote.ShareLinkResult
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.util.IsoTime
import dev.assami.signaltrack.core.signal.radarIntervalMs
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import dev.assami.signaltrack.shared.engine.Report
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.core.rooms.Confidence
import dev.assami.signaltrack.core.scan.ShareTtl
import dev.assami.signaltrack.core.signal.ProximityClassifier
import dev.assami.signaltrack.core.stats.SessionStats
import dev.assami.signaltrack.shared.engine.ExportFormat
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.LocalSnackbar
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.ProximityRings
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SignalBar
import dev.assami.signaltrack.ui.components.SignalChart
import dev.assami.signaltrack.ui.components.SliderRow
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import kotlinx.coroutines.delay

/** Fiche d'un appareil : où il est, le chercher, être prévenu, son historique. */
@Composable
fun DeviceDetailScreen(deviceId: String, startRadar: Boolean = false) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val lang = LocalLang.current
    val act = rememberAction()
    val snackbar = LocalSnackbar.current
    val now = rememberNow()
    val state by graph.tracking.state.collectAsState()
    val live = state.tracked.firstOrNull { it.record.id == deviceId }
    val rules by graph.store.observeAlertRules().collectAsState(emptyList())
    val settings by graph.store.observeSettings().collectAsState(dev.assami.signaltrack.shared.model.UserSettings())
    val sightings by graph.store.observeSightings().collectAsState(emptyList<SightingRecord>())
    val phones by graph.store.observeAppDevices().collectAsState(emptyList())
    val authState = graph.auth?.state?.collectAsState()
    val signedIn = authState?.value is dev.assami.signaltrack.shared.auth.AuthState.SignedIn
    // Fenêtre réglable (F-BLE-03, F-DAT-02) : elle pilote la courbe, les statistiques et l'export.
    var windowMs by remember { mutableStateOf(5 * 60_000L) }
    val loaded by remember(windowMs) { graph.store.observeMeasurements(deviceId, graph.clock.nowMs() - windowMs) }.collectAsState(emptyList())
    val measurements = remember(loaded, now / 10_000) { loaded.filter { it.timestampMs >= now - windowMs } }
    val notes by graph.store.observeSessionNotes(deviceId).collectAsState(emptyList())

    val defaultThreshold = graph.store.observeSettings().collectAsState(UserSettings()).value.defaultThresholdDbm
    var finding by remember { mutableStateOf(startRadar) }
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
    val appDevices by graph.store.observeAppDevices().collectAsState(emptyList())
    var history by remember { mutableStateOf<List<Sighting>>(emptyList()) }
    LaunchedEffect(deviceId, signedIn) { history = if (signedIn) runCatching { graph.sightings(deviceId) }.getOrDefault(emptyList()) else emptyList() }
    var shareTtl by remember { mutableStateOf(ShareTtl.DEFAULT) }
    /** Aperçu en attente de validation : le rapport montré et l'action à lancer. */
    var preview by remember { mutableStateOf<Pair<Report, suspend () -> Unit>?>(null) }

    DisposableEffect(finding) {
        platform.keepScreenOn(finding)
        onDispose { platform.keepScreenOn(false) }
    }
    DisposableEffect(Unit) { graph.startScan(); onDispose { } }
    // Mode radar : la cadence suit le niveau de proximité.
    val proximity = state.tracked.firstOrNull { it.record.id == deviceId }?.takeIf { it.inRange }?.proximity
    LaunchedEffect(finding, proximity, radarSound, radarVibrate) {
        val every = proximity?.let { radarIntervalMs(it) } ?: return@LaunchedEffect
        while (finding && (radarSound || radarVibrate)) {
            platform.radarPulse(radarSound, radarVibrate)
            delay(every)
        }
    }

    if (live == null) {
        Screen(tr("Appareil", "Device"), back = true) {
            item { Text(tr("Cet appareil n'est plus suivi.", "This device is no longer tracked.")) }
        }
        return
    }
    val device = live.record
    val lossRule = rules.firstOrNull { it.deviceId == deviceId && it.type == AlertType.LOSS }
    val thresholdRule = rules.firstOrNull { it.deviceId == deviceId && it.type == AlertType.THRESHOLD }
    val where = remember(sightings, phones, device, now / 10_000) {
        graph.rooms.whereabouts(listOf(device), sightings, phones, graph.status.value.thisDevice?.id, now).firstOrNull()
    }

    Screen(device.displayName, back = true, actions = {
        IconButton(onClick = { renaming = true }) { Icon(Icons.Outlined.Edit, tr("Renommer", "Rename")) }
    }) {
        // --- État en direct -------------------------------------------------------------------
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProximityRings(live.proximity, size = 220)
                Text(
                    if (live.inRange) live.smoothedRssi?.let { signalText(it) } ?: "—"
                    else tr("Vu pour la dernière fois ", "Last seen ") + rel(live.lastSeenMs, now),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // --- Mode chaud / froid ---------------------------------------------------------------
        item {
            SectionCard(tr("Chercher l'appareil", "Find the device")) {
                if (!finding) {
                    Text(tr("Déplacez-vous : la barre se remplit quand vous vous rapprochez. L'écran reste allumé.",
                        "Walk around: the bar fills up as you get closer. The screen stays on."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PrimaryAction(tr("Commencer la recherche", "Start searching")) { finding = true }
                } else {
                    val trend = remember(measurements) {
                        val last = measurements.takeLast(6).map { it.rssiSmoothed }
                        if (last.size < 6) 0.0 else last.takeLast(3).average() - last.take(3).average()
                    }
                    Text(
                        when {
                            !live.inRange -> tr("Aucun signal… essayez une autre pièce", "No signal… try another room")
                            trend > 1.5 -> tr("Plus chaud ! Continuez dans cette direction", "Warmer! Keep going this way")
                            trend < -1.5 -> tr("Plus froid… faites demi-tour", "Colder… turn around")
                            else -> tr("Stable : tournez-vous lentement", "Steady: turn around slowly")
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    SignalBar(if (live.inRange) live.smoothedRssi else null)
                    SwitchRow(tr("Son", "Sound"), checked = radarSound) { radarSound = it }
                    SwitchRow(tr("Vibration", "Vibration"), checked = radarVibrate) { radarVibrate = it }
                    TextButton(onClick = { finding = false }) { Text(tr("J'ai trouvé", "Found it")) }
                }
            }
        }

        // --- Où est-il ? (sentinelles) ---------------------------------------------------------
        if (where != null && (where.estimate.room != null || where.lastSeenBy != null)) item {
            SectionCard(tr("Où est-il ?", "Where is it?")) {
                where.estimate.room?.let { room ->
                    KeyValue(tr("Pièce probable", "Likely room"), room)
                    KeyValue(tr("Confiance", "Confidence"), when (where.estimate.confidence) {
                        Confidence.HIGH -> tr("élevée", "high"); Confidence.MEDIUM -> tr("moyenne", "medium"); Confidence.LOW -> tr("faible", "low")
                    })
                }
                where.lastSeenBy?.let { by ->
                    KeyValue(tr("Dernière détection", "Last detection"),
                        "$by${where.lastSeenRoom?.let { " ($it)" } ?: ""} · ${rel(where.lastSeenMs, now)}")
                }
            }
        }

        // --- Courbe ---------------------------------------------------------------------------
        item {
            SectionCard(tr("Signal", "Signal")) {
                ChoiceChips(listOf(1, 5, 60, 360, 1440, 10_080).map { m ->
                    (m * 60_000L).toString() to if (m < 60) "$m min" else if (m < 10_080) "${m / 60} h" else tr("7 j", "7 d")
                }, windowMs.toString()) { windowMs = it.toLong() }
                if (measurements.size < 2) Text(tr("La courbe apparaît dès les premières mesures.", "The chart appears with the first readings."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                else SignalChart(
                    values = remember(measurements) { downsample(measurements.map { it.rssiSmoothed }, 300) },
                    raw = remember(measurements) { downsample(measurements.map { it.rssiRaw.toDouble() }, 300) },
                    threshold = thresholdRule?.takeIf { it.enabled && it.deletedMs == null }?.thresholdDbm,
                )
                val stats = remember(measurements) { SessionStats.of(measurements) }
                stats?.let {
                    KeyValue(tr("Moyenne", "Average"), signalText(it.mean))
                    KeyValue(tr("Stabilité", "Stability"), if (it.stdDev < 3) tr("très stable", "very steady") else if (it.stdDev < 6) tr("variable", "variable") else tr("instable", "unsteady"))
                }
            }
        }

        // --- Alertes --------------------------------------------------------------------------
        item {
            SectionCard(tr("Alertes", "Alerts")) {
                var delayS by remember(lossRule?.lossDelaySeconds) { mutableFloatStateOf((lossRule?.lossDelaySeconds ?: settings.lossDelaySeconds).toFloat()) }
                SwitchRow(
                    tr("Prévenir si je l'oublie", "Warn me if I leave it"),
                    tr("Notification quand l'appareil n'est plus détecté.", "Notification when the device is no longer detected."),
                    checked = lossRule?.enabled == true && lossRule.deletedMs == null,
                ) { on -> act { graph.repo.setLossRule(deviceId, delayS.toInt(), enabled = on) } }
                if (lossRule?.enabled == true) SliderRow(
                    tr("Après", "After"), duration(lang, delayS.toLong() * 1000).let { if (delayS < 60) "${delayS.toInt()} s" else it },
                    delayS, 10f..600f, onChange = { delayS = (it / 10).toInt() * 10f },
                    onDone = { act { graph.repo.setLossRule(deviceId, delayS.toInt()) } },
                )
                var threshold by remember(thresholdRule?.thresholdDbm, defaultThreshold) { mutableFloatStateOf((thresholdRule?.thresholdDbm ?: defaultThreshold).toFloat()) }
                SwitchRow(
                    tr("Prévenir quand il s'éloigne", "Warn me when it moves away"),
                    tr("Notification quand le signal passe sous un seuil.", "Notification when the signal drops below a threshold."),
                    checked = thresholdRule?.enabled == true && thresholdRule.deletedMs == null,
                ) { on -> act { graph.repo.setThresholdRule(deviceId, threshold.toInt(), enabled = on) } }
                if (thresholdRule?.enabled == true) SliderRow(
                    tr("Seuil", "Threshold"), "${threshold.toInt()} dBm", threshold, -100f..-40f,
                    onChange = { threshold = it.toInt().toFloat() },
                    onDone = { act { graph.repo.setThresholdRule(deviceId, threshold.toInt()) } },
                )
                settings.quietHours?.let { q ->
                    Text(tr("Heures calmes : ${clock(q.startMinute * 60_000L, 0)} – ${clock(q.endMinute * 60_000L, 0)} (alertes silencieuses)",
                        "Quiet hours: ${clock(q.startMinute * 60_000L, 0)} – ${clock(q.endMinute * 60_000L, 0)} (silent alerts)"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // --- Outils ---------------------------------------------------------------------------
        item {
            SectionCard(tr("Outils", "Tools")) {
                NavRow(Icons.Outlined.BatteryStd, tr("Lire la batterie", "Read battery"),
                    when {
                        readingBattery -> tr("Lecture…", "Reading…")
                        battery != null -> "$battery %"
                        else -> tr("Si l'appareil la partage (service Batterie Bluetooth)", "If the device shares it (Bluetooth Battery service)")
                    }) {
                    readingBattery = true
                    act {
                        battery = graph.readBattery(deviceId)
                        readingBattery = false
                        if (battery == null) snackbar.showSnackbar(trIn(lang, "Cet appareil ne partage pas sa batterie.", "This device does not share its battery."))
                    }
                }
                NavRow(Icons.Outlined.Straighten, tr("Calibrer à 1 mètre", "Calibrate at 1 metre"),
                    device.rssiAtOneMeter?.let { tr("Référence : $it dBm", "Reference: $it dBm") } ?: tr("Améliore les distances affichées", "Improves displayed distances")) { calibrating = true }
                NavRow(Icons.Outlined.CompareArrows, tr("Comparer deux sessions", "Compare two sessions"),
                    tr("Avant / après un déplacement de la box, par exemple", "Before / after moving the router, for example")) { nav.go(Route.Compare(deviceId)) }
            }
        }

        if (history.isNotEmpty()) item {
            SectionCard(tr("Dernières détections par les sentinelles", "Latest sentinel detections")) {
                history.forEach { s ->
                    val name = appDevices.firstOrNull { it.id == s.sentinelDeviceId }?.name ?: tr("Sentinelle", "Sentinel")
                    KeyValue(name, rel(s.seenAtMs, now) + (s.proximity?.let { " · " + proximityLabel(ProximityLevel.entries[it.coerceIn(0, 3)]) } ?: ""))
                }
            }
        }

        // --- Notes ---------------------------------------------------------------------------
        item {
            SectionCard(tr("Notes", "Notes")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(noteText, { noteText = it.take(500) }, Modifier.weight(1f),
                        placeholder = { Text(tr("Ex. posé dans l'entrée", "E.g. left in the hallway")) }, singleLine = true)
                    TextButton(enabled = noteText.isNotBlank(), onClick = {
                        val text = noteText; noteText = ""
                        act { graph.repo.addNote(deviceId, graph.clock.nowMs(), null, text) }
                    }) { Text(tr("Ajouter", "Add")) }
                }
            }
        }
        items(notes, key = { it.id }) { n ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.note)
                    Text(rel(n.startedMs, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { editing = n }) { Icon(Icons.Outlined.Edit, tr("Modifier", "Edit")) }
                IconButton(onClick = { act { graph.repo.deleteNote(n) } }) { Icon(Icons.Outlined.Delete, tr("Supprimer", "Delete")) }
            }
        }

        // --- Export et partage ---------------------------------------------------------------------
        item {
            SectionCard(tr("Exporter les mesures", "Export readings")) {
                Text(tr("La période choisie au-dessus de la courbe, au format de votre choix.", "The period selected above the chart, in the format you choose."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { f ->
                        TextButton(onClick = {
                            act {
                                val to = graph.clock.nowMs()
                                val send: suspend () -> Unit = { graph.export.build(deviceId, to - windowMs, to, f)?.let { graph.export.share(it) } }
                                if (f == ExportFormat.PDF) graph.export.report(deviceId, to - windowMs, to)?.let { preview = it to send } else send()
                            }
                        }) { Icon(Icons.Outlined.IosShare, null); Text(" " + f.extension.uppercase()) }
                    }
                }
                if (graph.hasBackend) {
                    Text(tr("Lien de partage temporaire (rapport PDF)", "Temporary share link (PDF report)"), style = MaterialTheme.typography.titleSmall)
                    if (!signedIn) Text(tr("Connectez-vous pour créer un lien.", "Sign in to create a link."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else {
                        Row {
                            listOf(ExportFormat.CSV, ExportFormat.JSON).forEach { f ->
                                TextButton(onClick = {
                                    act {
                                        val to = graph.clock.nowMs()
                                        graph.export.build(deviceId, to - windowMs, to, f)?.let {
                                            graph.export.backup(it)
                                            snackbar.showSnackbar(trIn(lang, "Sauvegardé dans votre espace privé", "Saved to your private storage"))
                                        }
                                    }
                                }) { Text(tr("Sauvegarder ", "Back up ") + f.extension.uppercase()) }
                            }
                        }
                        ChoiceChips(ShareTtl.entries.map { it.name to it.apiValue }, shareTtl.name) { shareTtl = ShareTtl.valueOf(it) }
                        TextButton(onClick = {
                            act {
                                val to = graph.clock.nowMs()
                                graph.export.report(deviceId, to - windowMs, to)?.let { report ->
                                    preview = report to suspend {
                                        graph.export.build(deviceId, to - windowMs, to, ExportFormat.PDF)?.let { file ->
                                            val link = graph.export.createLink(file, shareTtl)
                                            platform.shareText(link.url)
                                        }
                                        Unit
                                    }
                                }
                            }
                        }) { Icon(Icons.Outlined.Link, null); Text(" " + tr("Créer le lien", "Create link")) }
                        TextButton(onClick = { act { links = graph.export.activeLinks() } }) { Text(tr("Voir les liens actifs", "Show active links")) }
                        links?.let { list ->
                            if (list.isEmpty()) Text(tr("Aucun lien actif.", "No active link."))
                            list.forEach { l ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("Expire le ", "Expires ") + IsoTime.format(l.expiresAtMs).take(16).replace('T', ' ') + " UTC", Modifier.weight(1f))
                                    TextButton(onClick = {
                                        act { graph.export.revokeLink(l.id); links = graph.export.activeLinks(); snackbar.showSnackbar(trIn(lang, "Lien révoqué", "Link revoked")) }
                                    }) { Text(tr("Révoquer", "Revoke"), color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Ne plus suivre cet appareil", "Stop tracking this device"), color = MaterialTheme.colorScheme.error)
            }
        }
        if (!graph.hasBackend) item { Banner(tr("Mode local : aucune donnée n'est envoyée.", "Local mode: no data is sent.")) }
    }

    editing?.let { n ->
        var text by remember(n.id) { mutableStateOf(n.note) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr("Modifier la note", "Edit note")) },
            text = { OutlinedTextField(text, { text = it.take(500) }) },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { editing = null; act { graph.repo.editNote(n, text) } }) { Text(tr("Enregistrer", "Save")) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }

    preview?.let { (report, send) ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(report.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    report.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    SignalChart(report.chart)
                }
            },
            confirmButton = { TextButton(onClick = { preview = null; act { send() } }) { Text(tr("Partager", "Share")) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }

    if (renaming) {
        var name by remember { mutableStateOf(device.displayName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(tr("Renommer", "Rename")) },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { renaming = false; act { graph.repo.rename(deviceId, name) } }) { Text(tr("Enregistrer", "Save")) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(tr("Annuler", "Cancel")) } },
        )
    }

    if (calibrating) CalibrationDialog(
        current = { live.rssi },
        onDone = { samples ->
            calibrating = false
            if (samples.size >= 10) act {
                val t = ProximityClassifier.calibrate(samples)
                graph.repo.calibrate(deviceId, t.rssiAtOneMeter)
                snackbar.showSnackbar(trIn(lang, "Calibration enregistrée (${t.rssiAtOneMeter} dBm à 1 m)", "Calibration saved (${t.rssiAtOneMeter} dBm at 1 m)"))
            }
        },
        onCancel = { calibrating = false },
    )

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(tr("Ne plus suivre ?", "Stop tracking?")) },
        text = { Text(tr("Les alertes de cet appareil seront supprimées. Son historique reste disponible jusqu'à la fin de la durée de conservation.",
            "This device's alerts will be removed. Its history stays available until the end of the retention period.")) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; act { graph.repo.untrack(deviceId); nav.back() } }) {
            Text(tr("Ne plus suivre", "Stop tracking"), color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Annuler", "Cancel")) } },
    )
}

/** Calibration guidée : 15 secondes à 1 mètre, au moins 10 mesures. */
@Composable
private fun CalibrationDialog(current: () -> Int?, onDone: (List<Int>) -> Unit, onCancel: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val samples = remember { mutableStateListOf<Int>() }
    if (running) LaunchedEffect(Unit) {
        repeat(30) { i ->
            current()?.let { samples += it }
            progress = (i + 1) / 30f
            delay(500)
        }
        onDone(samples.toList())
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(tr("Calibrer à 1 mètre", "Calibrate at 1 metre")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Posez l'appareil à 1 mètre du téléphone, sans obstacle, puis ne bougez plus pendant 15 secondes.",
                    "Place the device 1 metre from the phone, with nothing in between, then stay still for 15 seconds."))
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(tr("${samples.size} mesures", "${samples.size} readings"), fontWeight = FontWeight.Medium)
                }
            }
        },
        confirmButton = { if (!running) TextButton(onClick = { running = true }) { Text(tr("Démarrer", "Start")) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr("Annuler", "Cancel")) } },
    )
}

private fun trIn(lang: dev.assami.signaltrack.ui.i18n.Lang, fr: String, en: String) = dev.assami.signaltrack.ui.i18n.trIn(lang, fr, en)

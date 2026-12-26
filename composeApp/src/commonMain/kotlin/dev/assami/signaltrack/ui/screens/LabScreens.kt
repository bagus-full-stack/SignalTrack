package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.export.CsvExporter
import dev.assami.signaltrack.core.lab.adStats
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.platform.GattService
import dev.assami.signaltrack.shared.pro.Campaign
import dev.assami.signaltrack.shared.pro.DeviceResult
import dev.assami.signaltrack.shared.pro.newId
import dev.assami.signaltrack.shared.pro.updateWorkspace
import dev.assami.signaltrack.shared.pro.workspace
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.Heading
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.MockCard
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.Pill
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.StatTile
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.TileRow
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import dev.assami.signaltrack.ui.rememberShareWarning
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/** Fabricants les plus courants (identifiants Bluetooth SIG). */
private val COMPANIES =
    mapOf(0x004C to "Apple", 0x0006 to "Microsoft", 0x0075 to "Samsung", 0x00E0 to "Google", 0x0059 to "Nordic Semiconductor", 0x0157 to "Huami")

private fun hex4(v: Int) = "0x" + v.toString(16).uppercase().padStart(4, '0')

/** « 0000180f-… » devient « 0x180F » ; un UUID propriétaire reste entier. */
private fun shortUuid(uuid: String) =
    if (uuid.startsWith("0000") && uuid.endsWith("-0000-1000-8000-00805f9b34fb", ignoreCase = true)) "0x" + uuid.substring(4, 8).uppercase() else uuid

private fun spaced(hex: String) = hex.uppercase().chunked(2).joinToString(" ")

private val GATT_NAMES =
    mapOf(
        "0x180F" to "Battery Service",
        "0x180A" to "Device Information",
        "0x1800" to "Generic Access",
        "0x1801" to "Generic Attribute",
        "0x180D" to "Heart Rate",
        "0x181A" to "Environmental Sensing",
        "0x2A19" to "Battery Level",
        "0x2A29" to "Manufacturer Name",
        "0x2A24" to "Model Number",
        "0x2A26" to "Firmware Revision",
        "0x2A00" to "Device Name",
    )

@Composable
private fun rememberDevice(deviceId: String): TrackedDeviceRecord? {
    val graph = LocalGraph.current
    var device by remember(deviceId) { mutableStateOf<TrackedDeviceRecord?>(null) }
    LaunchedEffect(deviceId) {
        device = graph.store.trackedDevice(deviceId)
        graph.startScan()
    }
    return device
}

@Composable
private fun Field(
    name: String,
    readable: String?,
    hex: String?,
    changed: Boolean,
    missing: String,
) {
    MockCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(name, Modifier.weight(1f))
            if (changed) Pill(tr("Modifié", "Changed"), MaterialTheme.colorScheme.primary)
            if (readable != null) {
                Pill(tr("Disponible", "Available"), Color(0xFF0E7A4A))
            } else {
                Pill(tr("Absent", "Absent"), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Muted(tr("Lisible", "Readable"))
        Text(readable ?: missing, style = MaterialTheme.typography.bodyMedium)
        Muted(tr("Hexadécimal", "Hexadecimal"))
        Text(
            hex ?: "—",
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Les octets qui diffèrent entre deux observations, à partir du premier écart. */
@Composable
private fun ByteDiff(
    reference: String,
    current: String,
) {
    val at = (0 until maxOf(reference.length, current.length) step 2).firstOrNull { reference.drop(it).take(2) != current.drop(it).take(2) } ?: return
    val from = (at - 6).coerceAtLeast(0)
    MockCard {
        Row {
            Muted(tr("Comparaison des octets", "Byte comparison"), Modifier.weight(1f))
            Muted(tr("Octet #", "Byte #") + (at / 2 + 1))
        }
        Text("Obs. A  … " + spaced(reference.drop(from).take(12)), fontFamily = FontFamily.Monospace)
        Text("Obs. B  … " + spaced(current.drop(from).take(12)), fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
    }
}

/** Écran 22 : champs de l'annonce BLE, lisibles et en hexadécimal, comparables entre deux observations. */
@Composable
fun AnalyzerScreen(deviceId: String) {
    val graph = LocalGraph.current
    val offset = LocalPlatformUi.current.utcOffsetMinutes()
    val device = rememberDevice(deviceId)
    val log by graph.adLog.entries.collectAsState()
    val ads = log[device?.platformId].orEmpty()
    var frozen by remember { mutableStateOf<Advertisement?>(null) }
    var compare by remember { mutableStateOf(false) }
    val active = ads.lastOrNull()
    val ref = if (compare) frozen else null
    val absent = tr("Absent de cette annonce", "Absent from this advertisement")

    Screen(tr("Analyseur d'annonces", "Advertisement analyser"), back = true, subtitle = "${device?.displayName.orEmpty()} · BLE") {
        if (active == null) {
            item { Banner(tr("En attente d'une annonce de cet appareil…", "Waiting for an advertisement from this device…")) }
            return@Screen
        }
        item {
            MockCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted(tr("Observation active", "Active observation"), Modifier.weight(1f))
                    Pill(signalText(active.rssi), MaterialTheme.colorScheme.primary)
                }
                Heading(clock(active.timestampMs, offset))
                SwitchRow(tr("Comparer avec une autre observation", "Compare with another observation"), checked = compare, onChange = {
                    compare = it
                    frozen = active
                })
                if (ref != null) {
                    KeyValue(tr("Référence (Obs. A)", "Reference (Obs. A)"), "${clock(ref.timestampMs, offset)} · ${signalText(ref.rssi)}")
                    KeyValue("Active (Obs. B)", "${clock(active.timestampMs, offset)} · ${signalText(active.rssi)}")
                }
            }
        }
        item { Heading(tr("Champs de l'annonce BLE", "BLE advertisement fields")) }
        item { Field("Flags", null, null, false, tr("Non exposé par le système", "Not exposed by the system")) }
        item {
            val id = active.manufacturerId
            Field(
                "Manufacturer Data",
                id?.let {
                    "${COMPANIES[it] ?: tr("Fabricant inconnu", "Unknown vendor")} (${hex4(it)})${active.manufacturerData?.let { d ->
                        " · ${d.length / 2} o"
                    }.orEmpty()}"
                },
                active.manufacturerData?.let(::spaced),
                ref != null && (ref.manufacturerData != active.manufacturerData || ref.manufacturerId != id),
                absent,
            )
        }
        item {
            Field(
                "Service UUIDs",
                active.serviceUuids.joinToString { shortUuid(it) }.ifEmpty { null },
                null,
                ref != null && ref.serviceUuids.toSet() != active.serviceUuids.toSet(),
                absent,
            )
        }
        item {
            Field(
                "Service Data",
                active.serviceData.keys
                    .joinToString { shortUuid(it) }
                    .ifEmpty { null },
                active.serviceData.values
                    .joinToString("\n", transform = ::spaced)
                    .ifEmpty { null },
                ref != null && ref.serviceData != active.serviceData,
                absent,
            )
        }
        item {
            Field(
                "Tx Power",
                active.txPower?.let { "$it dBm" },
                null,
                ref != null && ref.txPower != active.txPower,
                tr("Non exposé par le système", "Not exposed by the system"),
            )
        }
        ref?.manufacturerData?.let { a -> active.manufacturerData?.let { b -> item { ByteDiff(a, b) } } }
    }
}

/** Écran 23 : catalogue GATT en lecture seule (F-BAT-03 : une connexion brève, aucune écriture). */
@Composable
fun GattScreen(deviceId: String) {
    val graph = LocalGraph.current
    val act = rememberAction()
    val device = rememberDevice(deviceId)
    var services by remember { mutableStateOf<List<GattService>?>(null) }
    var values by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    val failed = tr("Lecture refusée ou appareil hors de portée", "Read refused or device out of range")

    fun run(block: suspend (platformId: String) -> Unit) {
        val id = device?.platformId ?: return
        busy = true
        act {
            try {
                block(id)
            } finally {
                busy = false
            }
        }
    }

    val log by graph.adLog.entries.collectAsState()
    val vendor = log[device?.platformId]?.lastOrNull()?.manufacturerId

    Screen(tr("Explorateur GATT", "GATT explorer"), back = true, subtitle = "${device?.displayName.orEmpty()} · BLE") {
        item {
            Banner(
                tr(
                    "Mode lecture seule : aucune commande d'écriture ou de modification n'est disponible.",
                    "Read-only mode: no write or change command is available.",
                ),
            )
        }
        item {
            PrimaryAction(tr("Découvrir les services", "Discover services"), enabled = !busy && device != null) {
                run { services = graph.gattServices(it).ifEmpty { error(failed) } }
            }
        }
        services?.let { list ->
            item {
                val known = list.mapNotNull { GATT_NAMES[shortUuid(it.uuid)] }
                MockCard {
                    Heading(tr("Fiche de compatibilité", "Compatibility sheet"))
                    KeyValue(
                        tr("Fabricant", "Vendor"),
                        vendor?.let { COMPANIES[it] ?: hex4(it) } ?: tr("Non annoncé", "Not advertised"),
                    )
                    KeyValue(tr("Profil détecté", "Detected profile"), known.lastOrNull() ?: tr("Propriétaire", "Proprietary"))
                    KeyValue(tr("Services standardisés", "Standard services"), "${known.size} / ${list.size}")
                }
            }
            item { Heading(tr("Services et caractéristiques", "Services and characteristics")) }
        }
        services?.forEach { s ->
            item {
                val short = shortUuid(s.uuid)
                MockCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading(GATT_NAMES[short] ?: tr("Service propriétaire", "Proprietary service"))
                            Muted("UUID : $short")
                        }
                        Pill(
                            if (short in GATT_NAMES) "Standard" else tr("Propriétaire", "Proprietary"),
                            MaterialTheme.colorScheme.primary,
                        )
                    }
                    s.characteristics.forEach { c ->
                        val key = s.uuid + c.uuid
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${GATT_NAMES[shortUuid(c.uuid)] ?: tr("Caractéristique", "Characteristic")}  ${shortUuid(c.uuid)}")
                                Muted(tr("Propriété : ", "Property: ") + if (c.readable) tr("Lecture", "Read") else "—")
                                Muted(tr("Valeur : ", "Value: ") + (values[key] ?: "—"))
                            }
                            if (c.readable) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    run { id ->
                                        val bytes = graph.gattRead(id, s.uuid, c.uuid) ?: error(failed)
                                        values = values + (key to describe(shortUuid(c.uuid), bytes))
                                    }
                                }) { Text(tr("Lire", "Read")) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun describe(
    characteristic: String,
    bytes: ByteArray,
): String {
    val hex = spaced(bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') })
    if (characteristic == "0x2A19" && bytes.isNotEmpty()) return "${bytes[0].toInt() and 0xFF} % ($hex)"
    val text = bytes.decodeToString()
    return if (text.isNotEmpty() && text.all { it.code in 32..255 }) "$text ($hex)" else hex
}

/** Écran 28 : campagne de mesure sur trois appareils suivis au plus. */
@Composable
fun LabScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    val warnThenShare = rememberShareWarning()
    val run by graph.lab.run.collectAsState()
    val now = rememberNow()
    var devices by remember { mutableStateOf<List<TrackedDeviceRecord>>(emptyList()) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var last by remember { mutableStateOf<Campaign?>(null) }
    LaunchedEffect(Unit) {
        graph.startScan()
        devices = graph.store.trackedDevices().filter { it.platformId != null }
        if (graph.status.value.demo && devices.isEmpty()) {
            // En démo sans appareil suivi : les trois premiers appareils simulés.
            devices =
                graph.tracking.state
                    .first { it.nearby.size >= 3 }
                    .nearby
                    .take(3)
                    .map { TrackedDeviceRecord(it.platformId, it.platformId, it.name.orEmpty(), it.name, null, null, 0, 0, 0, 0) }
        }
    }
    val results =
        run.devices.mapNotNull { (platformId, name) ->
            adStats(run.samples[platformId].orEmpty())?.let { s -> name to s }
        }
    val campaignName = tr("Campagne", "Campaign")

    Screen(tr("Laboratoire BLE", "BLE lab"), back = true, subtitle = tr("Campagnes de test", "Test campaigns")) {
        if (run.startedMs == null) {
            item {
                SectionCard(tr("Appareils autorisés (3 au plus)", "Allowed devices (3 at most)")) {
                    Muted(
                        tr(
                            "La campagne mesure les annonces des appareils cochés : intervalle, paquets reçus, stabilité.",
                            "The campaign measures the ticked devices' advertisements: interval, packets received, stability.",
                        ),
                    )
                    devices.forEach { d ->
                        val id = d.platformId.orEmpty()
                        val allowed = id in chosen || chosen.size < 3
                        Row(
                            Modifier.fillMaxWidth().toggleable(id in chosen, allowed, Role.Checkbox) { chosen = if (it) chosen + id else chosen - id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(id in chosen, null, Modifier.padding(12.dp), enabled = allowed)
                            Text(d.displayName)
                        }
                    }
                    if (devices.isEmpty()) Text(tr("Ajoutez d'abord un appareil.", "Add a device first."))
                }
            }
            item {
                PrimaryAction(tr("Démarrer la campagne", "Start campaign"), enabled = chosen.isNotEmpty()) {
                    graph.lab.start(devices.filter { it.platformId in chosen }.associate { it.platformId.orEmpty() to it.displayName })
                }
            }
        } else {
            item {
                // « now » force le rafraîchissement du chronomètre.
                val elapsed = if (now > 0) graph.lab.elapsedMs(run) / 1000 else 0
                MockCard {
                    Row {
                        Muted(tr("CAMPAGNE DE TEST ACTIVE", "ACTIVE TEST CAMPAIGN"), Modifier.weight(1f))
                        Pill(
                            if (run.pausedAtMs == null) tr("En cours", "Running") else tr("En pause", "Paused"),
                            Color(0xFF0E7A4A),
                        )
                    }
                    val n = run.devices.size
                    Muted(
                        tr(
                            if (n > 1) "$n appareils autorisés uniquement" else "$n appareil autorisé uniquement",
                            if (n == 1) "$n allowed device only" else "$n allowed devices only",
                        ),
                    )
                    Text("${elapsed / 60} min ${elapsed % 60} s", style = MaterialTheme.typography.headlineSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { graph.lab.togglePause() }) {
                            Text(if (run.pausedAtMs == null) tr("Pause", "Pause") else tr("Reprendre", "Resume"))
                        }
                        TextButton(onClick = {
                            val started = run.startedMs ?: return@TextButton
                            val duration = graph.lab.elapsedMs(run)
                            val done =
                                run.devices.mapNotNull { (platformId, name) ->
                                    val s = adStats(run.samples[platformId].orEmpty()) ?: return@mapNotNull null
                                    val id = devices.firstOrNull { it.platformId == platformId }?.id ?: return@mapNotNull null
                                    DeviceResult(id, name, s.average, s.deviation, s.receivedPct, s.gaps, s.count)
                                }
                            graph.lab.stop()
                            act {
                                val w = graph.workspace()
                                val smoothing = graph.store.settings().filterWindow
                                val c =
                                    Campaign(
                                        graph.newId(),
                                        w.activeProjectId,
                                        null,
                                        "$campaignName #${w.campaigns.size + 1}",
                                        started,
                                        duration,
                                        smoothing,
                                        done,
                                    )
                                if (!graph.status.value.demo) graph.updateWorkspace { it.copy(campaigns = it.campaigns + c) }
                                last = c
                            }
                        }) { Text(tr("Terminer", "Finish")) }
                    }
                }
            }
            results.firstOrNull()?.let { (name, s) ->
                item { Heading(tr("Paramètres observés & stabilité", "Observed parameters & stability") + " · " + name) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TileRow {
                            StatTile(tr("RSSI moyen", "Average RSSI"), signalText(s.average), Modifier.weight(1f))
                            StatTile(tr("Intervalle d'annonce", "Advertising interval"), s.intervalMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                        }
                        TileRow {
                            StatTile(tr("Écart-type", "Std dev"), "±${L10n.decimal(s.deviation)} dB", Modifier.weight(1f))
                            StatTile(tr("Paquets reçus", "Packets received"), "${s.receivedPct.roundToInt()} %", Modifier.weight(1f))
                        }
                    }
                }
                item {
                    MockCard {
                        Heading(tr("Disparition & réapparition", "Loss & return"))
                        KeyValue(tr("Coupures de plus de 5 s", "Gaps over 5 s"), "${s.gaps}")
                        KeyValue(tr("Absence max", "Longest absence"), "${s.maxGapMs / 1000} s")
                        KeyValue(tr("Réapparition moyenne", "Mean return"), "${s.meanGapMs / 1000} s")
                    }
                }
                item { Heading(tr("Comparaison de capteurs", "Sensor comparison")) }
                results.forEach { (n, r) ->
                    item {
                        MockCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(n)
                                    Muted(
                                        tr("Stabilité ", "Stability ") + "±${L10n.decimal(r.deviation)} dB · " +
                                            tr("Paquets ", "Packets ") + "${r.receivedPct.roundToInt()} %",
                                    )
                                }
                                Heading(signalText(r.average))
                            }
                        }
                    }
                }
            }
        }
        last?.let { c ->
            item {
                SectionCard("${c.name} · ${if (graph.status.value.demo) tr("démo, non enregistrée", "demo, not saved") else tr("enregistrée", "saved")}") {
                    SecondaryAction(tr("Exporter CSV", "Export CSV")) {
                        warnThenShare { graph.platform.sharer.share("campagne.csv", "text/csv", csv(c).encodeToByteArray()) }
                    }
                    SecondaryAction(tr("Exporter JSON", "Export JSON")) {
                        warnThenShare {
                            val json =
                                kotlinx.serialization.json.Json
                                    .encodeToString(Campaign.serializer(), c)
                            graph.platform.sharer.share("campagne.json", "application/json", json.encodeToByteArray())
                        }
                    }
                }
            }
        }
    }
}

private fun csv(c: Campaign): String =
    "device,average_dbm,deviation_db,received_pct,gaps,count\n" +
        c.devices.joinToString("\n") { d ->
            "${CsvExporter.escape(d.name)},${d.average},${d.deviation},${d.receivedPct},${d.gaps},${d.count}"
        }

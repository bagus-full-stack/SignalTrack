package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.identity.vendorName
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.presence.PresenceState
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.ScannedDevice
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.shared.engine.DeviceWhereabouts
import dev.assami.signaltrack.shared.engine.LiveDevice
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.classicOnly
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.BrandHeader
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.EmptyState
import dev.assami.signaltrack.ui.components.MockCard
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.Pill
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.ProximityDot
import dev.assami.signaltrack.ui.components.Radar
import dev.assami.signaltrack.ui.components.Segmented
import dev.assami.signaltrack.ui.components.SliderRow
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.bigFont
import dev.assami.signaltrack.ui.components.proximityLabel
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import dev.assami.signaltrack.ui.theme.Proximity
import dev.assami.signaltrack.ui.theme.isDark
import dev.assami.signaltrack.ui.theme.tone
import kotlinx.coroutines.flow.emptyFlow

/** Accueil : les appareils suivis, du plus proche au plus éloigné. */
@Composable
fun DevicesScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val state by graph.tracking.state.collectAsState()
    val status by graph.status.collectAsState()
    val perms by platform.permissions.collectAsState()
    val now = rememberNow()
    val act = rememberAction()
    val sightings by remember { graph.store.observeSightings() }.collectAsState(emptyList())
    val phones by remember { graph.store.observeAppDevices() }.collectAsState(emptyList())
    // F-SEN-13 : dernière détection par une sentinelle, visible dès la liste.
    val seenBy =
        graph.rooms
            .whereabouts(state.tracked.map { it.record }, sightings, phones, status.thisDevice?.id, now)
            .associateBy { it.device.id }

    // Le scan tourne tant que l'écran est visible (le service de fond prend le relais sur Android si des alertes existent).
    DisposableEffect(perms.bluetooth, status.demo) {
        if (perms.bluetooth || status.demo) graph.startScan()
        onDispose { }
    }

    var query by remember { mutableStateOf("") }
    var order by remember { mutableStateOf(SortOrder.SIGNAL) }
    var minRssi by remember { mutableFloatStateOf(-100f) }
    var uuid by remember { mutableStateOf("") }
    // Les appareils suivis n'exposent pas leurs services : on les lit dans les dernières annonces reçues.
    val services = state.nearby.associate { it.platformId to it.serviceUuids }
    val shown =
        state.tracked
            .filter { d ->
                d.record.displayName.contains(query.trim(), ignoreCase = true) &&
                    (minRssi <= -100f || (d.inRange && (d.smoothedRssi ?: -200.0) >= minRssi)) &&
                    (uuid.length < 4 || services[d.record.platformId].orEmpty().any { it.substring(4, 8).equals(uuid, ignoreCase = true) })
            }.sortedWith(
                when (order) {
                    SortOrder.NAME -> compareBy { it.record.displayName.lowercase() }
                    SortOrder.RECENT -> compareByDescending { it.lastSeenMs ?: 0L }
                    SortOrder.SIGNAL -> compareByDescending { if (it.inRange) it.smoothedRssi ?: -200.0 else -300.0 }
                },
            )
    val detected = state.tracked.count { it.inRange }
    val active = state.scanning || status.demo

    // Écran bas ou grande police : les filtres sont repliés pour laisser voir les appareils.
    val compact =
        bigFont() || with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height
                .toDp()
        } < 600.dp
    var filtersOpen by remember { mutableStateOf(false) }
    val addLabel = tr(UiStrings.add)

    Box(Modifier.fillMaxSize()) {
        Screen(
            tr(UiStrings.myDevices),
            header = {
                BrandHeader(
                    if (active) tr("Scan BLE actif", "BLE scan active") else tr("Scan BLE arrêté", "BLE scan stopped"),
                    dot = if (active) Color(0xFF0E7A4A).tone(isDark()) else MaterialTheme.colorScheme.outline,
                )
            },
        ) {
            item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr(UiStrings.devices),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Muted(
                        tr(
                            if (detected > 1) "$detected appareils détectés" else "$detected appareil détecté",
                            if (detected == 1) "$detected device detected" else "$detected devices detected",
                        ),
                    )
                }
            }
            item {
                OutlinedButton(onClick = { nav.go(Route.Scan(radar = true)) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Radar, null)
                    Text(tr("Radar autour de moi", "Radar around me"), Modifier.padding(start = 8.dp))
                }
            }
            if (status.demo) item { Banner(tr(UiStrings.demoModeSimulatedSignals), actionLabel = tr(UiStrings.exit)) { act { graph.setDemo(false) } } }
            if (!perms.bluetooth && !status.demo) {
                item {
                    Banner(
                        tr(UiStrings.bluetoothIsNotAllowedDevices),
                        BannerTone.WARNING,
                        tr(UiStrings.allow),
                    ) { platform.request(PermissionKind.BLUETOOTH) }
                }
            } else if (state.radio == RadioState.OFF) {
                item {
                    Banner(tr(UiStrings.bluetoothIsOffTurnIt), BannerTone.WARNING)
                }
            }
            status.updateAvailable?.let { v -> item { Banner(tr(UiStrings.versionIsAvailable(v))) } }

            if (state.tracked.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Outlined.BluetoothSearching,
                        tr(UiStrings.noTrackedDevice),
                        tr(UiStrings.addYourEarbudsWatchOr),
                    ) {
                        PrimaryAction(tr(UiStrings.addADevice)) { nav.go(Route.Scan()) }
                        if (!status.demo) TextButton(onClick = { act { graph.setDemo(true) } }) { Text(tr(UiStrings.tryDemoMode)) }
                    }
                }
            } else {
                if (compact) {
                    item { TextButton(onClick = { filtersOpen = !filtersOpen }) { Text(tr("Filtres et tri", "Filters and sort")) } }
                }
                if (!compact || filtersOpen) {
                    item {
                        MockCard {
                            OutlinedTextField(
                                query,
                                { query = it },
                                Modifier.fillMaxWidth(),
                                placeholder = { Text(tr("Filtrer par nom…", "Filter by name…")) },
                                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                singleLine = true,
                                shape = CircleShape,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Muted(tr("Trier par", "Sort by"), Modifier.padding(end = 12.dp))
                                Segmented(
                                    listOf(
                                        SortOrder.SIGNAL.name to tr(UiStrings.signal),
                                        SortOrder.NAME.name to tr(UiStrings.name),
                                        SortOrder.RECENT.name to tr("Récence", "Recency"),
                                    ),
                                    order.name,
                                    Modifier.weight(1f),
                                ) { order = SortOrder.valueOf(it) }
                            }
                            SliderRow(
                                tr("RSSI minimal", "Minimum RSSI"),
                                if (minRssi <= -100f) tr(UiStrings.none) else "${minRssi.toInt()} dBm",
                                minRssi,
                                -100f..-40f,
                                onChange = { minRssi = it.toInt().toFloat() },
                            )
                            Muted(tr("UUID de service", "Service UUID"))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    uuid,
                                    { v -> uuid = v.removePrefix("0x").filter { it.isLetterOrDigit() }.take(4) },
                                    Modifier.weight(1f),
                                    placeholder = { Text("180D / 180F") },
                                    singleLine = true,
                                )
                                TextButton(onClick = {
                                    query = ""
                                    uuid = ""
                                    minRssi = -100f
                                    order = SortOrder.SIGNAL
                                }) { Text(tr(UiStrings.reset)) }
                            }
                        }
                    }
                }
                items(shown, key = { it.record.id }) { d ->
                    TrackedCard(
                        d,
                        seenBy[d.record.id]?.takeIf { w -> w.lastSeenRoom != null },
                        now,
                    ) { nav.go(Route.Device(d.record.id)) }
                }
            }
        }
        if (state.tracked.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { nav.go(Route.Scan()) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(addLabel) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).semantics { contentDescription = addLabel },
            )
        }
    }
}

private const val JUST_SEEN_MS = 60_000L

@Composable
private fun TrackedCard(
    d: LiveDevice,
    sentinel: DeviceWhereabouts?,
    now: Long,
    onClick: () -> Unit,
) {
    val level = if (d.inRange) d.proximity else ProximityLevel.OUT_OF_RANGE
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    MockCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    d.record.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (d.inRange) MaterialTheme.colorScheme.onSurface else muted,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Au lancement, un appareil vu à l'instant n'a pas encore été réentendu : on le cherche, il n'est pas perdu.
                    val searching = d.presence == PresenceState.UNKNOWN && now - (d.lastSeenMs ?: 0L) < JUST_SEEN_MS
                    Pill(if (searching) tr(UiStrings.searching) else proximityLabel(level), Proximity.color(level, isDark()), Icons.Outlined.SignalCellularAlt)
                    Muted(tr(UiStrings.seen) + rel(d.lastSeenMs, now))
                }
                sentinel?.let {
                    Muted(tr(UiStrings.lastSeenBySentinel(rel(it.lastSeenMs, now), "${it.lastSeenBy} (${it.lastSeenRoom})")))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                val rssi = d.smoothedRssi.takeIf { d.inRange }
                val text = rssi?.let { signalText(it) }
                Text(text?.substringBefore(' ') ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Muted(text?.substringAfter(' ') ?: "dBm")
            }
        }
    }
}

/** Ajout d'un appareil : liste des appareils détectés, le plus fort en haut, avec recherche et filtres. */
@Composable
fun ScanScreen(startOnRadar: Boolean = false) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val state by graph.tracking.state.collectAsState()
    val act = rememberAction()
    var query by remember { mutableStateOf(state.filter.nameQuery) }
    var uuid by remember { mutableStateOf(state.filter.serviceUuid?.substring(4, 8) ?: "") }
    var showFilters by remember { mutableStateOf(false) }
    var radar by remember { mutableStateOf(startOnRadar) }
    var selected by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<ScannedDevice?>(null) }
    val now = rememberNow()
    val trackedIds = state.tracked.mapNotNull { it.record.platformId }.toSet()

    DisposableEffect(Unit) {
        graph.startScan()
        onDispose { }
    }
    val classicFlow =
        remember(state.demo) {
            graph.platform.classic
                ?.takeUnless { state.demo }
                ?.devices() ?: emptyFlow()
        }
    val classic by classicFlow.collectAsState(emptyList())
    // Même adresse en BLE et en classique : le nom classique complète l'annonce anonyme.
    val classicNames = classic.associate { it.address to it.name }

    Screen(tr(UiStrings.addADevice), back = true, actions = {
        androidx.compose.material3.IconButton(onClick = { showFilters = !showFilters }) { Icon(Icons.Outlined.FilterList, tr(UiStrings.filters)) }
    }) {
        item {
            Segmented(
                listOf("list" to tr("Liste", "List"), "radar" to "Radar"),
                if (radar) "radar" else "list",
                Modifier.fillMaxWidth(),
            ) { radar = it == "radar" }
        }
        item {
            Text(
                tr(UiStrings.bringTheDeviceCloseTo),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.radio == RadioState.OFF) item { Banner(tr(UiStrings.bluetoothIsOffTurnIt), BannerTone.WARNING) }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    graph.setScanFilter(state.filter.copy(nameQuery = it), state.order)
                },
                label = { Text(tr(UiStrings.searchByName)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showFilters) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChips(
                        listOf(
                            SortOrder.SIGNAL.name to tr(UiStrings.signal),
                            SortOrder.NAME.name to tr(UiStrings.name),
                            SortOrder.RECENT.name to tr(UiStrings.recent),
                        ),
                        state.order.name,
                    ) { graph.setScanFilter(state.filter, SortOrder.valueOf(it)) }
                    SwitchRow(tr(UiStrings.hideUnnamedDevices), checked = state.filter.hideUnnamed) {
                        graph.setScanFilter(state.filter.copy(hideUnnamed = it), state.order)
                    }
                    SwitchRow(tr(UiStrings.inRangeOnly), checked = state.filter.onlyInRange) {
                        graph.setScanFilter(state.filter.copy(onlyInRange = it), state.order)
                    }
                    var minRssi by remember(state.filter.minRssi) { mutableFloatStateOf((state.filter.minRssi ?: -100).toFloat()) }
                    SliderRow(
                        tr(UiStrings.minimumSignal),
                        if (minRssi <= -100f) tr(UiStrings.none) else "${minRssi.toInt()} dBm",
                        minRssi,
                        -100f..-40f,
                        onChange = { minRssi = it.toInt().toFloat() },
                        onDone = { graph.setScanFilter(state.filter.copy(minRssi = minRssi.toInt().takeIf { it > -100 }), state.order) },
                    )
                    OutlinedTextField(uuid, { v ->
                        uuid = v.filter { it.isLetterOrDigit() }.take(4)
                        // Services Bluetooth courants : 4 chiffres hexadécimaux, ex. 180F (batterie).
                        val full = uuid.takeIf { it.length == 4 }?.let { "0000${it.lowercase()}-0000-1000-8000-00805f9b34fb" }
                        graph.setScanFilter(state.filter.copy(serviceUuid = full), state.order)
                    }, label = { Text(tr(UiStrings.serviceShortUuidEG)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        query = ""
                        uuid = ""
                        graph.setScanFilter(DeviceFilter(), SortOrder.SIGNAL)
                    }) { Text(tr(UiStrings.reset)) }
                }
            }
        }
        if (state.nearby.isEmpty()) {
            item {
                EmptyState(
                    Icons.Outlined.Sensors,
                    tr(UiStrings.searching),
                    tr(UiStrings.makeSureTheDeviceIs),
                )
            }
        }
        if (radar) {
            item {
                // Le plus fort est présélectionné une seule fois : la fiche ne saute pas d'un appareil à l'autre.
                LaunchedEffect(state.nearby.isEmpty()) {
                    if (selected == null) selected = state.nearby.maxByOrNull { it.smoothedRssi }?.platformId
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Radar(
                        state.nearby,
                        selected,
                        { it.name ?: classicNames[it.platformId] ?: vendorName(it.manufacturerId) ?: it.platformId },
                    ) { selected = it }
                    Muted(
                        tr(
                            "Touchez un point. Plus il est près du centre, plus le signal est fort. La direction n'est pas indiquée.",
                            "Tap a dot. The closer it is to the center, the stronger the signal. Direction is not shown.",
                        ),
                    )
                }
            }
        }
        // En radar, seul l'appareil touché est détaillé sous le dessin.
        items(state.nearby.filter { !radar || it.platformId == selected }, key = { it.platformId }) { d ->
            val already = d.platformId in trackedIds
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProximityDot(d.proximity)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        val anonymous = vendorName(d.manufacturerId)?.let { tr("Appareil $it", "$it device") } ?: tr(UiStrings.unnamedDevice)
                        Text(d.name ?: classicNames[d.platformId] ?: anonymous, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${proximityLabel(d.proximity)} · ${signalText(d.smoothedRssi)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            d.platformId + " · " + tr(UiStrings.seen) + rel(d.lastSeenMs, now),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (already) {
                        Text(tr(UiStrings.tracked), color = MaterialTheme.colorScheme.secondary)
                    } else {
                        TextButton(onClick = { naming = d }) { Text(tr(UiStrings.track)) }
                    }
                }
            }
        }
        val others = classicOnly(classic, state.nearby.map { it.platformId }.toSet(), query)
        if (others.isNotEmpty()) {
            item {
                Column {
                    Text(tr("Bluetooth classique", "Classic Bluetooth"), style = MaterialTheme.typography.titleMedium)
                    Muted(
                        tr(
                            "Nom visible, mais pas de suivi : ces appareils ne diffusent pas en continu.",
                            "Name visible, but no tracking: these devices do not broadcast continuously.",
                        ),
                    )
                }
            }
            items(others, key = { "classic-" + it.address }) { c ->
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                    Muted(c.address + if (c.paired) " · " + tr("Appairé", "Paired") else "")
                }
            }
        }
    }

    naming?.let { d ->
        var name by remember(d.platformId) { mutableStateOf(d.name ?: classicNames[d.platformId] ?: "") }
        var owned by remember(d.platformId) { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(tr(UiStrings.nameTheDevice)) },
            text = {
                Column {
                    OutlinedTextField(name, { name = it.take(60) }, label = { Text(tr(UiStrings.nameEGHouseKeys)) }, singleLine = true)
                    Row(Modifier.fillMaxWidth().toggleable(owned, role = Role.Checkbox) { owned = it }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(owned, null)
                        Text(tr(UiStrings.confirmOwnership), Modifier.padding(start = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = owned, onClick = {
                    naming = null
                    act {
                        val r = graph.tracking.track(d, name)
                        nav.back()
                        nav.go(Route.Device(r.id))
                    }
                }) { Text(tr(UiStrings.track)) }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }
}

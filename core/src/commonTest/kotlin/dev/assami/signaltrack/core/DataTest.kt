package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.demo.DemoSignalGenerator
import dev.assami.signaltrack.core.export.CsvExporter
import dev.assami.signaltrack.core.export.ExportFileName
import dev.assami.signaltrack.core.export.ExportMetadata
import dev.assami.signaltrack.core.export.Iso8601
import dev.assami.signaltrack.core.export.JsonExporter
import dev.assami.signaltrack.core.identity.Fingerprint
import dev.assami.signaltrack.core.identity.Sha256
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.RetentionPolicy
import dev.assami.signaltrack.core.scan.ScanRegistry
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.core.sentinel.BleBattery
import dev.assami.signaltrack.core.sentinel.IosSentinelConditions
import dev.assami.signaltrack.core.sentinel.LowBatteryEpisode
import dev.assami.signaltrack.core.sentinel.SentinelHealth
import dev.assami.signaltrack.core.sentinel.SentinelStatus
import dev.assami.signaltrack.core.sync.Backoff
import dev.assami.signaltrack.core.sync.ConflictResolver
import dev.assami.signaltrack.core.sync.Outbox
import dev.assami.signaltrack.core.sync.OutboxEntry
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.core.sync.Syncable
import dev.assami.signaltrack.core.sync.needsFullResync
import dev.assami.signaltrack.core.tracking.ContextTracker
import dev.assami.signaltrack.core.tracking.ObservationStatus
import dev.assami.signaltrack.core.tracking.UnknownDeviceDetector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DataTest {
    @Test
    fun sha256KnownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        )
    }

    @Test
    fun fingerprintIgnoresPlatformIdAndDependsOnSalt() {
        val android = Advertisement("AA:BB:CC:DD:EE:FF", "Tile Mate", -60, 0, manufacturerId = 0x0059, serviceUuids = listOf("FEED"))
        val ios = android.copy(platformId = "6F1A2B3C-0000-4000-8000-000000000001", serviceUuids = listOf("feed"))
        assertEquals(Fingerprint.of(android, "sel-a"), Fingerprint.of(ios, "sel-a"))
        assertNotEquals(Fingerprint.of(android, "sel-a"), Fingerprint.of(android, "sel-b"))
        assertNull(Fingerprint.of(Advertisement("x", null, -60, 0), "sel-a"), "appareil anonyme")
    }

    private data class Row(
        override val id: String,
        override val modifiedMs: Long,
        override val deletedMs: Long? = null,
        val v: String = "",
    ) : Syncable

    @Test
    fun lastModificationWins() {
        val local = Row("1", 2_000, v = "local")
        val remoteOld = Row("1", 1_000, v = "ancien")
        val remoteNew = Row("1", 3_000, v = "nouveau")
        assertEquals("local", ConflictResolver.resolve(local, remoteOld)!!.v, "une vieille modification n'écrase pas la récente")
        assertEquals("nouveau", ConflictResolver.resolve(local, remoteNew)!!.v)
        val tieA = ConflictResolver.resolve(Row("1", 5, v = "a"), Row("1", 5, 9, v = "b"))
        val tieB = ConflictResolver.resolve(Row("1", 5, 9, v = "b"), Row("1", 5, v = "a"))
        assertEquals(tieA, tieB, "résultat identique des deux côtés en cas d'égalité")
        val merge = ConflictResolver.merge(mapOf("1" to local), listOf(remoteOld, Row("2", 1)))
        assertEquals(listOf("2"), merge.toWrite.map { it.id })
        assertEquals(1, merge.ignoredOlder)
    }

    @Test
    fun clockSkewIsClamped() {
        assertEquals(1_000, ConflictResolver.clamp(1_000, 2_000))
        assertEquals(2_000, ConflictResolver.clamp(2_000 + 10 * 60_000, 2_000))
    }

    @Test
    fun backoffAndOutbox() {
        assertEquals(0, Backoff.delayMs(0))
        assertEquals(1_000, Backoff.delayMs(1))
        assertEquals(4_000, Backoff.delayMs(3))
        assertEquals(Backoff.MAX_DELAY_MS, Backoff.delayMs(50))
        val entries =
            listOf(
                OutboxEntry(1, "alert_rule", "a", OutboxOp.UPSERT, "{}", 0),
                OutboxEntry(2, "alert_rule", "b", OutboxOp.UPSERT, "{}", 0),
                OutboxEntry(3, "alert_rule", "a", OutboxOp.DELETE, "{}", 0),
            )
        assertEquals(listOf(2L, 3L), Outbox.compact(entries).map { it.id })
        assertTrue(needsFullResync(null, 0))
        assertTrue(needsFullResync(0, 31L * 86_400_000))
        assertFalse(needsFullResync(0, 86_400_000))
    }

    @Test
    fun isoFormatting() {
        assertEquals("1970-01-01T00:00:00.000Z", Iso8601.format(0))
        assertEquals("2000-02-29T12:34:56.789Z", Iso8601.format(951_827_696_789))
        assertEquals("1969-12-31T23:59:59.999Z", Iso8601.format(-1))
        assertEquals("2026-12-19T00:00:00.000Z", Iso8601.format(1_797_638_400_000))
    }

    @Test
    fun csvExportIsValidAndSafe() {
        val csv = CsvExporter.export("Clés, maison", listOf(Measurement("d", 0, -60, -61.25)))
        val lines = csv.trim().lines()
        assertEquals(CsvExporter.HEADER, lines[0])
        assertEquals("1970-01-01T00:00:00.000Z,\"Clés, maison\",-60,-61.3", lines[1])
        assertEquals("'=SUM(A1)", CsvExporter.escape("=SUM(A1)"), "injection de formule neutralisée")
    }

    @Test
    fun jsonExportEscapesText() {
        val json =
            JsonExporter.export(
                "Tag \"valise\"",
                ExportMetadata("1.0.0", "android", "moyenne glissante", 0),
                listOf(Measurement("d", 1_000, -70, -70.0)),
            )
        assertTrue(json.contains("\"device_label\": \"Tag \\\"valise\\\"\""))
        assertTrue(json.contains("\"rssi_raw_dbm\": -70"))
        assertTrue(JsonExporter.export("x", ExportMetadata("1", "ios", "k", 0), emptyList()).contains("\"measurements\": []"))
    }

    @Test
    fun exportFileNameHasNoSpecialCharacters() {
        assertEquals("signal_cles-de-la-maison_1970-01-01.csv", ExportFileName.of("Clés de la maison !", 0, "csv"))
        assertEquals("signal_appareil_1970-01-01.json", ExportFileName.of("???", 0, "json"))
    }

    @Test
    fun demoIsReproducible() {
        val a = DemoSignalGenerator(seed = 3).tick(0, 10_000)
        val b = DemoSignalGenerator(seed = 3).tick(0, 10_000)
        assertEquals(a, b)
        val gen = DemoSignalGenerator()
        val hidden = gen.tick(0, 70_000).none { it.name == "Tag valise (démo)" }
        assertTrue(hidden, "le profil « disparition » s'absente entre 60 et 105 s")
    }

    @Test
    fun scanRegistryMarksOutOfRangeAndFilters() {
        val reg = ScanRegistry(outOfRangeAfterMs = 30_000)
        reg.onAdvertisement(Advertisement("a", "Clés", -55, 0))
        reg.onAdvertisement(Advertisement("b", null, -85, 0))
        reg.onAdvertisement(Advertisement("c", "Casque", -70, 20_000))
        reg.onTick(31_000)
        assertFalse(reg.get("a")!!.inRange)
        assertEquals(ProximityLevel.OUT_OF_RANGE, reg.get("a")!!.proximity)
        assertTrue(reg.get("c")!!.inRange)
        assertEquals("c", reg.list().first().platformId, "les appareils à portée d'abord")
        assertEquals(listOf("c", "a"), reg.list(DeviceFilter(hideUnnamed = true), SortOrder.RECENT).map { it.platformId })
        assertEquals(listOf("c"), reg.list(DeviceFilter(nameQuery = "cas")).map { it.platformId })
        reg.onAdvertisement(Advertisement("a", "Clés", -55, 32_000))
        assertTrue(reg.get("a")!!.inRange)
    }

    @Test
    fun retentionPolicy() {
        assertEquals(0L, RetentionPolicy(1).cutoffMs(86_400_000))
        assertFailsWith<IllegalArgumentException> { RetentionPolicy(0) }
    }

    @Test
    fun unknownDeviceAlertAfterFollowingThroughContexts() {
        val detector = UnknownDeviceDetector()
        val minute = 60_000L
        var alerts = 0
        for (step in 0..40) {
            val context = (step / 10).toLong() // 4 contextes successifs
            alerts += detector.observe(setOf("intrus", "mon-tag"), context, step * minute, setOf("mon-tag")).size
        }
        assertEquals(1, alerts, "une seule alerte, après 30 min et 3 changements de contexte")
        assertTrue(detector.all().none { it.fingerprint == "mon-tag" }, "les appareils connus sont ignorés")
        detector.setStatus("intrus", ObservationStatus.KNOWN)
        detector.setStatus("intrus", ObservationStatus.UNKNOWN)
        assertEquals(0, detector.purge(41 * minute))
        assertEquals(1, detector.purge(8 * 86_400_000L))
    }

    @Test
    fun contextChangesOnWifiOrNeighbourTurnover() {
        val ctx = ContextTracker()
        assertFalse(ctx.update(setOf("a", "b", "c"), "wifi-1"))
        assertFalse(ctx.update(setOf("a", "b", "c", "d"), "wifi-1"))
        assertTrue(ctx.update(setOf("a", "b", "c"), "wifi-2"))
        assertTrue(ctx.update(setOf("x", "y", "z"), null))
        assertEquals(2, ctx.contextId)
    }

    @Test
    fun sentinelHealthAndBattery() {
        assertEquals(SentinelStatus.NEVER_SEEN, SentinelHealth.status(null, 0))
        assertEquals(SentinelStatus.ONLINE, SentinelHealth.status(0, 14 * 60_000))
        assertEquals(SentinelStatus.OFFLINE, SentinelHealth.status(0, 15 * 60_000))
        val battery = LowBatteryEpisode()
        assertFalse(battery.update(50, false))
        assertTrue(battery.update(19, false))
        assertFalse(battery.update(15, false), "une seule alerte par épisode")
        battery.update(30, true)
        assertTrue(battery.update(18, false))
        assertEquals(87, BleBattery.parse(byteArrayOf(87)))
        assertNull(BleBattery.parse(byteArrayOf(-56)))
        val conditions = IosSentinelConditions(appInForeground = true, charging = false, screenKeptOn = true, bluetoothOn = true)
        assertEquals(listOf("Brancher le téléphone"), conditions.missing())
    }
}

class JournalExportTest {
    @Test
    fun escapesFormulasAndCommas() {
        val csv =
            dev.assami.signaltrack.core.export.JournalExporter.csv(
                listOf(
                    dev.assami.signaltrack.core.export
                        .JournalLine(0, "lost", "=1+1", "a,b"),
                ),
            )
        assertTrue(csv.lines()[1].endsWith(",lost,'=1+1,\"a,b\""))
    }
}

class SuspensionTest {
    @Test
    fun rangeCrossingMidnight() {
        val inside =
            (0..23).filter {
                dev.assami.signaltrack.core.sentinel
                    .isWithinHours(it, 22, 6)
            }
        assertTrue(inside == listOf(0, 1, 2, 3, 4, 5, 22, 23))
    }
}

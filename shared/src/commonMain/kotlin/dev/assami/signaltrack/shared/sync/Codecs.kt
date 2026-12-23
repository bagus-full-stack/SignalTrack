package dev.assami.signaltrack.shared.sync

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.alerts.QuietHours
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.signal.FilterKind
import dev.assami.signaltrack.shared.model.AlertRuleRecord
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.LineEpisodeRecord
import dev.assami.signaltrack.shared.model.LineProbeRecord
import dev.assami.signaltrack.shared.model.MinuteRecord
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.ThemeMode
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.util.IsoTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Conversion entre enregistrements locaux et lignes du serveur (noms de colonnes de la migration).
 * Les champs locaux (adresse BLE, dernière détection locale) ne sont jamais encodés.
 */
@Suppress("TooManyFunctions")
object Codecs {
    const val USER_SETTING = "user_setting"
    const val APP_DEVICE = "app_device"
    const val TRACKED_DEVICE = "tracked_device"
    const val ALERT_RULE = "alert_rule"
    const val JOURNAL_EVENT = "journal_event"
    const val SESSION_NOTE = "session_note"
    const val LINE_EPISODE = "line_episode"
    const val MEASUREMENT_MINUTE = "measurement_minute"
    const val DEVICE_SIGHTING = "device_sighting"
    const val LINE_PROBE = "line_probe"

    /** Ordre d'envoi et de reprise : les parents avant les enfants (clés étrangères). */
    val PUSH_ORDER = listOf(USER_SETTING, APP_DEVICE, TRACKED_DEVICE, ALERT_RULE, JOURNAL_EVENT, SESSION_NOTE, LINE_EPISODE)
    val PULL_ORDER = PUSH_ORDER + listOf(DEVICE_SIGHTING)

    private fun ts(ms: Long?): JsonElement = if (ms == null) JsonNull else JsonPrimitive(IsoTime.format(ms))

    // --- accès typés -------------------------------------------------------------------------
    fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

    fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

    fun JsonObject.dbl(k: String): Double? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull

    fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.booleanOrNull

    fun JsonObject.time(k: String): Long? = str(k)?.let { IsoTime.parse(it) }

    private fun JsonObject.req(k: String): String = str(k) ?: error("colonne $k manquante")

    // --- user_setting ------------------------------------------------------------------------
    fun encodeSettings(s: UserSettings) =
        buildJsonObject {
            put(
                "data",
                buildJsonObject {
                    put("filter_kind", s.filterKind.name.lowercase())
                    put("filter_window", s.filterWindow)
                    put("rssi_at_one_meter", s.rssiAtOneMeter)
                    put("loss_delay_s", s.lossDelaySeconds)
                    put("quiet_start", s.quietHours?.startMinute)
                    put("quiet_end", s.quietHours?.endMinute)
                    put("discreet_notifications", s.discreetNotifications)
                    put("retention_days", s.retentionDays)
                    put("unknown_device_alerts", s.unknownDeviceAlerts)
                    put("line_monitoring", s.lineMonitoring)
                    put("line_interval_min", s.lineIntervalMinutes)
                    put("line_target", s.lineTarget)
                    put("line_probes", s.lineProbes)
                    put("line_on_cellular", s.lineOnCellular)
                    put("line_degraded_loss_pct", s.lineDegradedLossPct)
                    put("line_latency_factor", s.lineLatencyFactor)
                    put("room_margin_db", s.roomMarginDb)
                    put("quality_good_latency_ms", s.qualityGoodLatencyMs)
                    put("quality_poor_latency_ms", s.qualityPoorLatencyMs)
                    put("quality_good_loss_pct", s.qualityGoodLossPct)
                    put("quality_poor_loss_pct", s.qualityPoorLossPct)
                    put("quality_good_rssi", s.qualityGoodRssi)
                    put("quality_poor_rssi", s.qualityPoorRssi)
                    put("heartbeat_min", s.heartbeatMinutes)
                    put("out_of_range_s", s.outOfRangeSeconds)
                    put("low_battery_pct", s.lowBatteryPercent)
                    put("very_close_offset", s.veryCloseOffset)
                    put("close_offset", s.closeOffset)
                    put("tracker_min", s.trackerMinutes)
                    put("tracker_contexts", s.trackerContexts)
                    put("line_control_target", s.lineControlTarget)
                    put("line_outage_alert_min", s.lineOutageAlertMinutes)
                    put("ack_relaunch_min", s.ackRelaunchMinutes)
                    put("suspend_from_hour", s.suspendFromHour)
                    put("suspend_to_hour", s.suspendToHour)
                    put("signal_percent", s.signalInPercent)
                    put("economy_scan", s.economyScan)
                    // Langue effective, pour les e-mails du serveur quand « langue du téléphone » est choisie.
                    put("ui_language", if (L10n.english) "en" else "fr")
                    put("default_threshold_dbm", s.defaultThresholdDbm)
                    put("theme", s.theme.name.lowercase())
                    put("language", s.language)
                    put("email_fallback", s.emailFallback)
                    put("fingerprint_salt", s.fingerprintSalt)
                },
            )
            put("modified_at", ts(s.modifiedMs))
        }

    @Suppress("ComplexCondition", "CyclomaticComplexMethod")
    fun decodeSettings(row: JsonObject): UserSettings {
        val d = row["data"] as? JsonObject ?: JsonObject(emptyMap())
        val def = UserSettings()
        val qs = d.int("quiet_start")
        val qe = d.int("quiet_end")
        return UserSettings(
            filterKind = d.str("filter_kind")?.let { k -> FilterKind.entries.firstOrNull { it.name.equals(k, true) } } ?: def.filterKind,
            filterWindow = d.int("filter_window")?.coerceIn(3, 30) ?: def.filterWindow,
            rssiAtOneMeter = d.int("rssi_at_one_meter")?.coerceIn(-100, -20) ?: def.rssiAtOneMeter,
            lossDelaySeconds = d.int("loss_delay_s")?.coerceIn(10, 600) ?: def.lossDelaySeconds,
            quietHours = if (qs != null && qe != null && qs in 0..1439 && qe in 0..1439) QuietHours(qs, qe) else null,
            discreetNotifications = d.bool("discreet_notifications") ?: def.discreetNotifications,
            retentionDays = d.int("retention_days")?.coerceIn(1, 365) ?: def.retentionDays,
            unknownDeviceAlerts = d.bool("unknown_device_alerts") ?: def.unknownDeviceAlerts,
            lineMonitoring = d.bool("line_monitoring") ?: def.lineMonitoring,
            lineIntervalMinutes = d.int("line_interval_min")?.coerceIn(1, 60) ?: def.lineIntervalMinutes,
            lineTarget = d.str("line_target"),
            lineProbes = d.int("line_probes")?.coerceIn(20, 100) ?: def.lineProbes,
            lineOnCellular = d.bool("line_on_cellular") ?: def.lineOnCellular,
            lineDegradedLossPct = d.int("line_degraded_loss_pct")?.coerceIn(1, 50) ?: def.lineDegradedLossPct,
            lineLatencyFactor = d.int("line_latency_factor")?.coerceIn(2, 10) ?: def.lineLatencyFactor,
            roomMarginDb = d.int("room_margin_db")?.coerceIn(3, 15) ?: def.roomMarginDb,
            qualityGoodLatencyMs = d.int("quality_good_latency_ms")?.coerceIn(10, 150) ?: def.qualityGoodLatencyMs,
            qualityPoorLatencyMs = d.int("quality_poor_latency_ms")?.coerceIn(160, 1000) ?: def.qualityPoorLatencyMs,
            qualityGoodLossPct = d.int("quality_good_loss_pct")?.coerceIn(0, 4) ?: def.qualityGoodLossPct,
            qualityPoorLossPct = d.int("quality_poor_loss_pct")?.coerceIn(5, 50) ?: def.qualityPoorLossPct,
            qualityGoodRssi = d.int("quality_good_rssi")?.coerceIn(-70, -40) ?: def.qualityGoodRssi,
            qualityPoorRssi = d.int("quality_poor_rssi")?.coerceIn(-95, -71) ?: def.qualityPoorRssi,
            heartbeatMinutes = d.int("heartbeat_min")?.coerceIn(1, 10) ?: def.heartbeatMinutes,
            outOfRangeSeconds = d.int("out_of_range_s")?.coerceIn(10, 300) ?: def.outOfRangeSeconds,
            lowBatteryPercent = d.int("low_battery_pct")?.coerceIn(5, 50) ?: def.lowBatteryPercent,
            veryCloseOffset = d.int("very_close_offset")?.coerceIn(0, 20) ?: def.veryCloseOffset,
            closeOffset = d.int("close_offset")?.coerceIn(3, 30) ?: def.closeOffset,
            trackerMinutes = d.int("tracker_min")?.coerceIn(10, 120) ?: def.trackerMinutes,
            trackerContexts = d.int("tracker_contexts")?.coerceIn(1, 6) ?: def.trackerContexts,
            lineControlTarget = d.str("line_control_target"),
            lineOutageAlertMinutes = d.int("line_outage_alert_min")?.coerceIn(0, 60) ?: def.lineOutageAlertMinutes,
            ackRelaunchMinutes = d.int("ack_relaunch_min")?.coerceIn(0, 60) ?: def.ackRelaunchMinutes,
            suspendFromHour = d.int("suspend_from_hour")?.coerceIn(0, 23),
            suspendToHour = d.int("suspend_to_hour")?.coerceIn(0, 23),
            signalInPercent = d.bool("signal_percent") ?: def.signalInPercent,
            economyScan = d.bool("economy_scan") ?: def.economyScan,
            defaultThresholdDbm = d.int("default_threshold_dbm")?.coerceIn(-100, -40) ?: def.defaultThresholdDbm,
            theme = d.str("theme")?.let { t -> ThemeMode.entries.firstOrNull { it.name.equals(t, true) } } ?: def.theme,
            language = d.str("language"),
            emailFallback = d.bool("email_fallback") ?: def.emailFallback,
            fingerprintSalt = d.str("fingerprint_salt")?.takeIf { it.length in 16..128 },
            modifiedMs = row.time("modified_at") ?: 0,
        )
    }

    // --- app_device --------------------------------------------------------------------------
    fun encodeAppDevice(r: AppDeviceRecord) =
        buildJsonObject {
            put("id", r.id)
            put("platform", r.platform.name.lowercase())
            put("role", r.role.name.lowercase())
            put("name", r.name)
            put("room", r.room)
            put("room_offset_db", r.roomOffsetDb)
            put("app_version", r.appVersion)
            put("modified_at", ts(r.modifiedMs))
            put("deleted_at", ts(r.deletedMs))
        }

    fun decodeAppDevice(o: JsonObject) =
        AppDeviceRecord(
            id = o.req("id"),
            platform = if (o.str("platform") == "ios") Platform.IOS else Platform.ANDROID,
            role = if (o.str("role") == "sentinel") DeviceRole.SENTINEL else DeviceRole.RECEIVER,
            name = o.req("name"),
            room = o.str("room"),
            roomOffsetDb = o.dbl("room_offset_db") ?: 0.0,
            lastHeartbeatMs = o.time("last_heartbeat_at"),
            batteryPercent = o.int("battery_percent"),
            charging = o.bool("charging"),
            appVersion = o.str("app_version"),
            modifiedMs = o.time("modified_at") ?: 0,
            deletedMs = o.time("deleted_at"),
        )

    // --- tracked_device ----------------------------------------------------------------------
    fun encodeTracked(r: TrackedDeviceRecord) =
        buildJsonObject {
            put("id", r.id)
            put("display_name", r.displayName.take(60))
            put("fingerprint_hash", r.fingerprintHash)
            put("rssi_at_one_meter", r.rssiAtOneMeter)
            put("modified_at", ts(r.modifiedMs))
            put("deleted_at", ts(r.deletedMs))
        }

    /** Les champs locaux de la version existante sont conservés. */
    fun decodeTracked(
        o: JsonObject,
        local: TrackedDeviceRecord?,
    ) = TrackedDeviceRecord(
        id = o.req("id"),
        platformId = local?.platformId,
        displayName = o.req("display_name"),
        detectedName = local?.detectedName,
        fingerprintHash = o.str("fingerprint_hash"),
        rssiAtOneMeter = o.int("rssi_at_one_meter"),
        firstSeenMs = local?.firstSeenMs ?: (o.time("modified_at") ?: 0),
        lastSeenMs = local?.lastSeenMs,
        lastRssi = local?.lastRssi,
        modifiedMs = o.time("modified_at") ?: 0,
        deletedMs = o.time("deleted_at"),
    )

    // --- alert_rule --------------------------------------------------------------------------
    fun encodeRule(r: AlertRuleRecord) =
        buildJsonObject {
            put("id", r.id)
            put("tracked_device_id", r.deviceId)
            put("type", r.type.api)
            put("threshold_dbm", r.thresholdDbm)
            put("loss_delay_s", r.lossDelaySeconds)
            put("enabled", r.enabled)
            put("modified_at", ts(r.modifiedMs))
            put("deleted_at", ts(r.deletedMs))
        }

    fun decodeRule(o: JsonObject) =
        AlertRuleRecord(
            id = o.req("id"),
            deviceId = o.req("tracked_device_id"),
            type = if (o.str("type") == "loss") AlertType.LOSS else AlertType.THRESHOLD,
            thresholdDbm = o.int("threshold_dbm"),
            lossDelaySeconds = o.int("loss_delay_s"),
            enabled = o.bool("enabled") ?: true,
            modifiedMs = o.time("modified_at") ?: 0,
            deletedMs = o.time("deleted_at"),
        )

    // --- journal_event -----------------------------------------------------------------------
    fun encodeJournal(r: JournalRecord) =
        buildJsonObject {
            put("id", r.id)
            put("tracked_device_id", r.deviceId)
            put("type", r.type.api)
            put("occurred_at", ts(r.occurredMs))
            put("detail", JsonObject(r.detail.mapValues { JsonPrimitive(it.value) }))
            put("modified_at", ts(r.modifiedMs))
            put("deleted_at", ts(r.deletedMs))
        }

    fun decodeJournal(o: JsonObject): JournalRecord? {
        val type = JournalType.fromApi(o.str("type") ?: return null) ?: return null
        val detail =
            (o["detail"] as? JsonObject)
                ?.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { k to it.content }
                }?.toMap() ?: emptyMap()
        return JournalRecord(
            id = o.req("id"),
            deviceId = o.str("tracked_device_id"),
            type = type,
            occurredMs = o.time("occurred_at") ?: 0,
            detail = detail,
            modifiedMs = o.time("modified_at") ?: 0,
            deletedMs = o.time("deleted_at"),
        )
    }

    // --- session_note ------------------------------------------------------------------------
    fun encodeNote(r: SessionNoteRecord) =
        buildJsonObject {
            put("id", r.id)
            put("tracked_device_id", r.deviceId)
            put("started_at", ts(r.startedMs))
            put("ended_at", ts(r.endedMs))
            put("note", r.note.take(500))
            put("modified_at", ts(r.modifiedMs))
            put("deleted_at", ts(r.deletedMs))
        }

    fun decodeNote(o: JsonObject) =
        SessionNoteRecord(
            id = o.req("id"),
            deviceId = o.req("tracked_device_id"),
            startedMs = o.time("started_at") ?: 0,
            endedMs = o.time("ended_at"),
            note = o.req("note"),
            modifiedMs = o.time("modified_at") ?: 0,
            deletedMs = o.time("deleted_at"),
        )

    // --- line_episode (pas de suppression logique côté serveur) --------------------------------
    fun encodeEpisode(r: LineEpisodeRecord) =
        buildJsonObject {
            put("id", r.id)
            put("app_device_id", r.appDeviceId)
            put("kind", r.kind)
            put("cause", r.cause)
            put("started_at", ts(r.startedMs))
            put("ended_at", ts(r.endedMs))
            put("modified_at", ts(r.modifiedMs))
        }

    fun decodeEpisode(o: JsonObject) =
        LineEpisodeRecord(
            id = o.req("id"),
            appDeviceId = o.req("app_device_id"),
            kind = o.req("kind"),
            cause = o.str("cause"),
            startedMs = o.time("started_at") ?: 0,
            endedMs = o.time("ended_at"),
            modifiedMs = o.time("modified_at") ?: 0,
        )

    // --- tables en ajout seul (upsert direct, protégées par RLS) -------------------------------
    fun encodeMinute(r: MinuteRecord) =
        buildJsonObject {
            put("tracked_device_id", r.deviceId)
            put("minute", IsoTime.format(r.minuteStartMs - r.minuteStartMs % 60_000))
            put("rssi_avg", r.rssiAvg)
            put("rssi_min", r.rssiMin)
            put("rssi_max", r.rssiMax)
            put("samples", r.samples)
        }

    fun encodeSighting(r: SightingRecord) =
        buildJsonObject {
            put("tracked_device_id", r.deviceId)
            put("sentinel_device_id", r.sentinelId)
            put("seen_at", IsoTime.format(r.seenMs))
            put("rssi_smoothed", r.rssiSmoothed)
            put("proximity", r.proximity)
        }

    fun decodeSighting(o: JsonObject) =
        SightingRecord(
            deviceId = o.req("tracked_device_id"),
            sentinelId = o.req("sentinel_device_id"),
            seenMs = o.time("seen_at") ?: 0,
            rssiSmoothed = o.dbl("rssi_smoothed"),
            proximity = o.int("proximity"),
        )

    fun encodeProbe(r: LineProbeRecord) =
        buildJsonObject {
            put("id", r.id)
            put("app_device_id", r.appDeviceId)
            put("probed_at", IsoTime.format(r.probedMs))
            put("median_ms", r.medianMs)
            put("loss_pct", r.lossPct.coerceIn(0.0, 100.0))
            put("jitter_ms", r.jitterMs)
            put("network_type", r.networkType)
            put("rssi_dbm", r.rssi)
            put("control_reachable", r.controlReachable)
            put("wifi_channel", r.channel)
        }

    fun primitive(v: String?): JsonElement = if (v == null) JsonNull else JsonPrimitive(v)

    fun JsonElement.text(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull
}

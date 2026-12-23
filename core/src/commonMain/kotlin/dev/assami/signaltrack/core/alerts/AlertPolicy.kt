package dev.assami.signaltrack.core.alerts

import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.presence.PresenceConfig
import dev.assami.signaltrack.core.presence.PresenceEvent

/** Règle d'alerte configurée par l'utilisateur (tables alert_rule). */
sealed class AlertRule {
    abstract val id: String
    abstract val deviceId: String
    abstract val enabled: Boolean

    data class Threshold(
        override val id: String,
        override val deviceId: String,
        val thresholdDbm: Int,
        override val enabled: Boolean = true,
    ) : AlertRule() {
        init { require(thresholdDbm in -110..-20) { "Seuil hors limites (-110 à -20 dBm)" } }
    }

    data class Loss(
        override val id: String,
        override val deviceId: String,
        val delaySeconds: Int,
        override val enabled: Boolean = true,
    ) : AlertRule() {
        init { require(delaySeconds in 10..600) { "Délai de perte hors limites (10 s à 10 min)" } }
    }
}

/** Construit la configuration de présence à partir des règles actives d'un appareil. */
fun presenceConfigFor(rules: List<AlertRule>, base: PresenceConfig = PresenceConfig()): PresenceConfig {
    val active = rules.filter { it.enabled }
    val threshold = active.filterIsInstance<AlertRule.Threshold>().maxOfOrNull { it.thresholdDbm }
    val loss = active.filterIsInstance<AlertRule.Loss>().minOfOrNull { it.delaySeconds }
    return base.copy(
        thresholdDbm = threshold,
        lossDelayMs = (loss ?: (base.lossDelayMs / 1000).toInt()) * 1000L,
    )
}

/** Plage horaire sans alerte (F-SEN-09), en minutes depuis minuit, heure locale. */
data class QuietHours(val startMinute: Int, val endMinute: Int) {
    init { require(startMinute in 0 until 1440 && endMinute in 0 until 1440) }

    fun contains(minuteOfDay: Int): Boolean =
        if (startMinute <= endMinute) minuteOfDay in startMinute until endMinute
        else minuteOfDay >= startMinute || minuteOfDay < endMinute
}

enum class NotificationKind { THRESHOLD, LOST, RECOVERED, SENTINEL_OFFLINE, LOW_BATTERY, UNKNOWN_DEVICE, LINE_OUTAGE, LINE_RESTORED }

data class AlertNotification(
    val kind: NotificationKind,
    val deviceId: String?,
    val title: String,
    val body: String,
    val timestampMs: Long,
    /** Empreinte visée par les actions de la notification (appareil inconnu). */
    val actionKey: String? = null,
)

/**
 * Transforme les événements de présence en notifications, en appliquant la plage silencieuse
 * et le mode « notifications discrètes » (sans nom d'appareil).
 */
class AlertPolicy(
    var quietHours: QuietHours? = null,
    var discreet: Boolean = false,
    /** Décalage du fuseau horaire local en minutes, pour la plage silencieuse. */
    var utcOffsetMinutes: Int = 0,
) {
    fun toNotification(deviceId: String, deviceLabel: String, event: PresenceEvent): AlertNotification? {
        if (isQuiet(event.timestampMs)) return null
        val name = if (discreet) t("Un appareil suivi", "A tracked device") else deviceLabel
        return when (event) {
            is PresenceEvent.ThresholdCrossed -> AlertNotification(
                NotificationKind.THRESHOLD, deviceId, t("Signal faible", "Weak signal"),
                t("$name s'éloigne (signal sous ${event.thresholdDbm} dBm).", "$name is moving away (signal below ${event.thresholdDbm} dBm)."), event.timestampMs,
            )
            is PresenceEvent.Lost -> AlertNotification(
                NotificationKind.LOST, deviceId, t("Appareil hors de portée", "Device out of range"),
                t("$name n'est plus détecté.", "$name is no longer detected."), event.timestampMs,
            )
            is PresenceEvent.Recovered -> AlertNotification(
                NotificationKind.RECOVERED, deviceId, t("Appareil retrouvé", "Device found"),
                t("$name est de nouveau à portée.", "$name is back in range."), event.timestampMs,
            )
        }
    }

    fun isQuiet(timestampMs: Long): Boolean {
        val hours = quietHours ?: return false
        val minutes = MathUtil.floorMod(timestampMs / 60_000 + utcOffsetMinutes, 1440L).toInt()
        return hours.contains(minutes)
    }
}

/** Équivalent multiplateforme de MathUtil.floorMod. */
internal object MathUtil {
    fun floorMod(x: Long, y: Long): Long {
        val r = x % y
        return if (r < 0) r + y else r
    }
}

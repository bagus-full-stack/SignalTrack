package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.util.IsoTime
import dev.assami.signaltrack.shared.util.LocalTime

/**
 * Réception d'une notification de sentinelle (FCM sur Android, APNs sur iOS).
 * La confirmation de réception annule le repli par e-mail prévu après 2 minutes (F-SEN-11).
 */
class PushHandler(
    private val api: ServerApi,
    private val notifier: Notifier,
    private val clock: Clock,
) {
    /** [showLocally] est faux quand le système a déjà affiché la notification (APNs alert, FCM notification). */
    suspend fun onMessage(
        data: Map<String, String>,
        title: String?,
        body: String?,
        showLocally: Boolean,
    ): Boolean {
        val type = data["type"] ?: return false
        val occurredAt = data["occurred_at"]?.let { IsoTime.parse(it) }
        if (showLocally && title != null && body != null) {
            notifier.show(
                AlertNotification(
                    kind = kindOf(type),
                    deviceId = data["tracked_device_id"],
                    title = title,
                    body = occurredAt?.let { "$body · ${LocalTime.time(it)}" } ?: body,
                    timestampMs = occurredAt ?: clock.nowMs(),
                    actionKey = data["notification_id"],
                ),
            )
        }
        val id = data["notification_id"] ?: return true
        return runCatching { api.ackNotification(id) }.isSuccess
    }

    companion object {
        fun kindOf(type: String) =
            when (type) {
                "lost" -> NotificationKind.LOST
                "recovered" -> NotificationKind.RECOVERED
                "threshold_crossed" -> NotificationKind.THRESHOLD
                "sentinel_offline" -> NotificationKind.SENTINEL_OFFLINE
                "low_battery" -> NotificationKind.LOW_BATTERY
                "line_outage" -> NotificationKind.LINE_OUTAGE
                "line_restored" -> NotificationKind.LINE_RESTORED
                else -> NotificationKind.UNKNOWN_DEVICE
            }
    }
}

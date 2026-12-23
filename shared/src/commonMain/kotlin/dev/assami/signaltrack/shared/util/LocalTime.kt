package dev.assami.signaltrack.shared.util

import dev.assami.signaltrack.core.L10n
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Date et heure locales, dans l'ordre de la langue (NF-12, F-SEN-03). */
object LocalTime {
    fun dateTime(
        ms: Long,
        zone: TimeZone = TimeZone.currentSystemDefault(),
    ): String {
        val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)
        val date =
            t.date.toString().let { iso -> if (L10n.english) iso else iso.split('-').reversed().joinToString("/") }
        return "$date ${time(ms, zone)}"
    }

    fun time(
        ms: Long,
        zone: TimeZone = TimeZone.currentSystemDefault(),
    ): String {
        val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)
        return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
    }
}

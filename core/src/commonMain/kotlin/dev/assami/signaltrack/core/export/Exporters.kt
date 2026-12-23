package dev.assami.signaltrack.core.export

import dev.assami.signaltrack.core.model.Measurement

/** Formats d'export (F-DAT-03, section 10). */
object CsvExporter {
    const val HEADER = "timestamp_utc,device_label,rssi_raw_dbm,rssi_smoothed_dbm"

    fun export(
        label: String,
        measurements: List<Measurement>,
    ): String =
        buildString {
            append(HEADER).append('\n')
            for (m in measurements.sortedBy { it.timestampMs }) {
                append(Iso8601.format(m.timestampMs)).append(',')
                append(escape(label)).append(',')
                append(m.rssiRaw).append(',')
                append(round1(m.rssiSmoothed)).append('\n')
            }
        }

    @Suppress("ComplexCondition")
    fun escape(value: String): String {
        // Neutralise l'injection de formules dans les tableurs.
        val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }
}

/** Export du journal (F-JRN-02). */
data class JournalLine(
    val timestampMs: Long,
    val type: String,
    val device: String,
    val detail: String,
)

object JournalExporter {
    const val HEADER = "timestamp_utc,event_type,device_label,detail"

    fun csv(lines: List<JournalLine>): String =
        buildString {
            append(HEADER).append('\n')
            for (l in lines.sortedBy { it.timestampMs }) {
                append(Iso8601.format(l.timestampMs)).append(',').append(l.type).append(',')
                append(CsvExporter.escape(l.device)).append(',').append(CsvExporter.escape(l.detail)).append('\n')
            }
        }

    fun json(lines: List<JournalLine>): String =
        lines.sortedBy { it.timestampMs }.joinToString(",\n", "[\n", "\n]\n") {
            "  {\"timestamp_utc\": ${JsonExporter.quote(Iso8601.format(it.timestampMs))}, \"event_type\": ${JsonExporter.quote(it.type)}, " +
                "\"device_label\": ${JsonExporter.quote(it.device)}, \"detail\": ${JsonExporter.quote(it.detail)}}"
        }
}

data class ExportMetadata(
    val appVersion: String,
    val platform: String,
    val filter: String,
    val exportedAtMs: Long,
)

object JsonExporter {
    fun export(
        label: String,
        meta: ExportMetadata,
        measurements: List<Measurement>,
    ): String =
        buildString {
            append("{\n")
            append("  \"format\": \"signaltrack.session.v1\",\n")
            append("  \"device_label\": ").append(quote(label)).append(",\n")
            append("  \"app_version\": ").append(quote(meta.appVersion)).append(",\n")
            append("  \"platform\": ").append(quote(meta.platform)).append(",\n")
            append("  \"smoothing\": ").append(quote(meta.filter)).append(",\n")
            append("  \"exported_at\": ").append(quote(Iso8601.format(meta.exportedAtMs))).append(",\n")
            append("  \"measurements\": [")
            measurements.sortedBy { it.timestampMs }.forEachIndexed { i, m ->
                append(if (i == 0) "\n" else ",\n")
                append("    {\"timestamp_utc\": ").append(quote(Iso8601.format(m.timestampMs)))
                append(", \"rssi_raw_dbm\": ").append(m.rssiRaw)
                append(", \"rssi_smoothed_dbm\": ").append(round1(m.rssiSmoothed)).append('}')
            }
            append(if (measurements.isEmpty()) "]\n" else "\n  ]\n")
            append("}\n")
        }

    fun quote(s: String): String =
        buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
                }
            }
            append('"')
        }
}

/** Nom de fichier sans caractère spécial : signal_<appareil>_<date>.csv */
object ExportFileName {
    fun of(
        label: String,
        timestampMs: Long,
        extension: String,
    ): String {
        val base =
            label
                .lowercase()
                .map { c ->
                    when (c) {
                        in 'a'..'z', in '0'..'9' -> c
                        'à', 'â', 'ä' -> 'a'
                        'é', 'è', 'ê', 'ë' -> 'e'
                        'î', 'ï' -> 'i'
                        'ô', 'ö' -> 'o'
                        'ù', 'û', 'ü' -> 'u'
                        'ç' -> 'c'
                        else -> '-'
                    }
                }.joinToString("")
                .replace(Regex("-+"), "-")
                .trim('-')
                .ifEmpty { "appareil" }
                .take(40)
        val date = Iso8601.format(timestampMs).substring(0, 10)
        return "signal_${base}_$date.$extension"
    }
}

/** Arrondi au dixième, la moitié s'éloignant de zéro (-61,25 donne -61,3). */
internal fun round1(v: Double): String {
    val abs = kotlin.math.floor(kotlin.math.abs(v) * 10 + 0.5).toLong()
    val sign = if (v < 0 && abs != 0L) "-" else ""
    return "$sign${abs / 10}.${abs % 10}"
}

/** Formatage ISO 8601 en UTC, sans dépendance externe. */
object Iso8601 {
    fun format(epochMs: Long): String {
        val days = Math.floorDiv(epochMs, 86_400_000L)
        val msOfDay = epochMs - days * 86_400_000L
        val (y, m, d) = civilFromDays(days)
        val h = msOfDay / 3_600_000
        val min = (msOfDay / 60_000) % 60
        val s = (msOfDay / 1000) % 60
        val ms = msOfDay % 1000
        return "${pad(y, 4)}-${pad(m, 2)}-${pad(d, 2)}T${pad(h, 2)}:${pad(min, 2)}:${pad(s, 2)}.${pad(ms, 3)}Z"
    }

    private fun pad(
        v: Long,
        n: Int,
    ) = v.toString().padStart(n, '0')

    /** Algorithme de Howard Hinnant : jours depuis 1970-01-01 vers année, mois, jour. */
    internal fun civilFromDays(z0: Long): Triple<Long, Long, Long> {
        val z = z0 + 719_468
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        return Triple(if (m <= 2) y + 1 else y, m, d)
    }

    private object Math {
        fun floorDiv(
            x: Long,
            y: Long,
        ): Long {
            val q = x / y
            return if ((x % y != 0L) && ((x xor y) < 0)) q - 1 else q
        }
    }
}

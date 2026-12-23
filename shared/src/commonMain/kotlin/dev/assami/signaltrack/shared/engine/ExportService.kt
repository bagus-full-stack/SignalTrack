package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.core.export.JournalLine
import dev.assami.signaltrack.core.export.JournalExporter
import dev.assami.signaltrack.core.line.StabilityReport
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.export.CsvExporter
import dev.assami.signaltrack.core.export.ExportFileName
import dev.assami.signaltrack.core.export.ExportMetadata
import dev.assami.signaltrack.core.export.JsonExporter
import dev.assami.signaltrack.core.scan.ShareTtl
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.core.stats.SessionStats
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.IdGenerator
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.remote.ShareLinkResult
import dev.assami.signaltrack.shared.store.Repository
import dev.assami.signaltrack.shared.util.IsoTime

enum class ExportFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"), JSON("json", "application/json"), PDF("pdf", "application/pdf")
}

data class ExportFile(val name: String, val format: ExportFormat, val bytes: ByteArray)

/** Contenu exact du rapport PDF : c'est ce que montre l'aperçu avant partage (F-SHR-04). */
data class Report(val title: String, val lines: List<String>, val chart: List<Double>, val unit: String = "dBm")

/** Export CSV / JSON / PDF (F-DAT-02) et lien de partage temporaire (section 5.10). */
class ExportService(
    private val repo: Repository,
    private val clock: Clock,
    private val info: DeviceInfo,
    private val ids: IdGenerator,
    private val sharer: FileSharer,
    private val pdf: PdfRenderer,
    private val api: ServerApi?,
    private val userId: () -> String?,
) {
    suspend fun build(deviceId: String, fromMs: Long, toMs: Long, format: ExportFormat): ExportFile? {
        val device = repo.store.trackedDevice(deviceId) ?: return null
        val data = repo.store.measurements(deviceId, fromMs, toMs).sortedBy { it.timestampMs }
        val now = clock.nowMs()
        val name = ExportFileName.of(device.displayName, now, format.extension)
        val bytes = when (format) {
            ExportFormat.CSV -> CsvExporter.export(device.displayName, data).encodeToByteArray()
            ExportFormat.JSON -> JsonExporter.export(
                device.displayName,
                ExportMetadata(info.appVersion, info.platform.name.lowercase(), "${IsoTime.format(fromMs)}/${IsoTime.format(toMs)}", now),
                data,
            ).encodeToByteArray()
            ExportFormat.PDF -> report(deviceId, fromMs, toMs)?.let { pdf.render(it.title, it.lines, it.chart, it.unit) } ?: return null
        }
        return ExportFile(name, format, bytes)
    }

    suspend fun shareJournal(events: List<JournalRecord>, format: ExportFormat) {
        val names = repo.store.trackedDevices().associate { it.id to it.displayName }
        val lines = events.map { e ->
            JournalLine(e.occurredMs, e.type.name.lowercase(), names[e.deviceId] ?: "", e.detail.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        val text = if (format == ExportFormat.JSON) JournalExporter.json(lines) else JournalExporter.csv(lines)
        sharer.share(ExportFileName.of(t("journal", "log"), clock.nowMs(), format.extension), format.mime, text.encodeToByteArray())
    }

    suspend fun report(deviceId: String, fromMs: Long, toMs: Long): Report? {
        val device = repo.store.trackedDevice(deviceId) ?: return null
        val data = repo.store.measurements(deviceId, fromMs, toMs).sortedBy { it.timestampMs }
        val notes = repo.store.sessionNotes().filter { it.deviceId == deviceId && it.startedMs in fromMs..toMs }.sortedBy { it.startedMs }
        val now = clock.nowMs()
        val stats = SessionStats.of(data)
        val lines = buildList {
            add(t("Appareil : ${device.displayName}", "Device: ${device.displayName}"))
            add(t("Période", "Period") + ": ${IsoTime.format(fromMs).take(16).replace('T', ' ')} → ${IsoTime.format(toMs).take(16).replace('T', ' ')} (UTC)")
            if (stats == null) add(t("Aucune mesure sur la période.", "No readings in this period.")) else {
                add(t("Mesures : ${stats.samples}", "Readings: ${stats.samples}"))
                add(t("Moyenne", "Average") + ": ${fmt(stats.mean)} dBm · min ${stats.min} · max ${stats.max}")
                add(t("Stabilité (écart type) : ${fmt(stats.stdDev)} dB", "Stability (std dev): ${fmt(stats.stdDev)} dB"))
                add(t("Présence : ${stats.presenceMs / 60_000} min", "Presence: ${stats.presenceMs / 60_000} min"))
            }
            notes.forEach { add("Note ${IsoTime.format(it.startedMs).take(16).replace('T', ' ')} : ${it.note}") }
            add(t("Généré par", "Generated by") + " SignalTrack ${info.appVersion} · ${IsoTime.format(now).take(16).replace('T', ' ')} UTC.")
        }
        return Report(t("Rapport de signal", "Signal report"), lines, downsample(data.map { it.rssiSmoothed }, 500))
    }

    /** Rapport de stabilité de la ligne (F-MON-04). */
    fun lineReport(r: StabilityReport, latencies: List<Double>): Report {
        val day = { ms: Long -> IsoTime.format(ms).take(16).replace('T', ' ') }
        val lines = buildList {
            add(t("Période", "Period") + ": ${day(r.fromMs)} → ${day(r.toMs)} (UTC)")
            r.availabilityPct?.let { add(t("Disponibilité", "Availability") + ": ${fmt(it)} %") }
            add(t("Couverture des mesures", "Measurement coverage") + ": ${r.coveragePct.toInt()} %")
            add(t("Coupures", "Outages") + ": ${r.outages} · " + t("Ralentissements", "Slowdowns") + ": ${r.degradations}")
            r.medianLatencyMs?.let { add(t("Latence médiane", "Median latency") + ": ${it.toInt()} ms") }
            r.p95LatencyMs?.let { add(t("Latence (95 %)", "Latency (95th pct)") + ": ${it.toInt()} ms") }
            r.worst?.let { add(t("Pire épisode", "Worst episode") + ": ${it.durationMs(r.toMs) / 60_000} min, ${day(it.startMs)}") }
        }
        return Report(t("Rapport de stabilité", "Stability report"), lines, downsample(latencies, 500), "ms")
    }

    suspend fun shareReport(report: Report) = sharer.share(
        ExportFileName.of(report.title, clock.nowMs(), "pdf"), ExportFormat.PDF.mime,
        pdf.render(report.title, report.lines, report.chart, report.unit),
    )

    /** Sauvegarde dans le dossier privé de l'utilisateur (F-SYN-07, 10 Mo au plus). */
    suspend fun backup(file: ExportFile) {
        val server = api ?: error(t("Connectez-vous pour sauvegarder", "Sign in to back up"))
        val uid = userId() ?: error(t("Connectez-vous pour sauvegarder", "Sign in to back up"))
        require(file.bytes.size <= 10 * 1024 * 1024) { t("Fichier de plus de 10 Mo : réduisez la période.", "File over 10 MB: shorten the period.") }
        server.uploadExport(uid, ids.uuid(), file.format.extension, file.format.mime, file.bytes)
    }

    suspend fun share(file: ExportFile) = sharer.share(file.name, file.format.mime, file.bytes)

    /** Téléverse le rapport dans le dossier privé de l'utilisateur et crée un lien signé expirant. */
    suspend fun createLink(file: ExportFile, ttl: ShareTtl = ShareTtl.DEFAULT): ShareLinkResult {
        val server = api ?: error(t("Connectez-vous pour créer un lien de partage", "Sign in to create a share link"))
        val uid = userId() ?: error(t("Connectez-vous pour créer un lien de partage", "Sign in to create a share link"))
        val path = server.uploadExport(uid, ids.uuid(), file.format.extension, file.format.mime, file.bytes)
        return server.createShareLink(path, ttl.apiValue)
    }

    suspend fun activeLinks(): List<ShareLinkResult> {
        val now = clock.nowMs()
        return api?.activeShareLinks()?.filter { it.expiresAtMs > now }?.sortedBy { it.expiresAtMs } ?: emptyList()
    }

    suspend fun revokeLink(id: String) {
        (api ?: return).revokeShareLink(id)
    }

    private fun fmt(v: Double): String {
        val r = kotlin.math.round(v * 10) / 10
        return r.toString()
    }
}

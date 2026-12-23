package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.export.CsvExporter
import dev.assami.signaltrack.core.export.ExportFileName
import dev.assami.signaltrack.core.export.ExportMetadata
import dev.assami.signaltrack.core.export.JsonExporter
import dev.assami.signaltrack.core.scan.ShareTtl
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
            ExportFormat.PDF -> {
                val stats = SessionStats.of(data)
                val lines = buildList {
                    add("Appareil : ${device.displayName}")
                    add("Période : ${IsoTime.format(fromMs).take(16).replace('T', ' ')} → ${IsoTime.format(toMs).take(16).replace('T', ' ')} (UTC)")
                    if (stats == null) add("Aucune mesure sur la période.") else {
                        add("Mesures : ${stats.samples}")
                        add("Moyenne : ${fmt(stats.mean)} dBm · min ${stats.min} · max ${stats.max}")
                        add("Stabilité (écart type) : ${fmt(stats.stdDev)} dB")
                        add("Présence : ${stats.presenceMs / 60_000} min")
                    }
                    add("Généré par SignalTrack ${info.appVersion} le ${IsoTime.format(now).take(16).replace('T', ' ')} UTC.")
                }
                pdf.render("Rapport de signal", lines, data.map { it.rssiSmoothed })
            }
        }
        return ExportFile(name, format, bytes)
    }

    suspend fun share(file: ExportFile) = sharer.share(file.name, file.format.mime, file.bytes)

    /** Téléverse le rapport dans le dossier privé de l'utilisateur et crée un lien signé expirant. */
    suspend fun createLink(file: ExportFile, ttl: ShareTtl = ShareTtl.DEFAULT): ShareLinkResult {
        val server = api ?: error("Connectez-vous pour créer un lien de partage")
        val uid = userId() ?: error("Connectez-vous pour créer un lien de partage")
        val path = server.uploadExport(uid, ids.uuid(), file.format.extension, file.format.mime, file.bytes)
        return server.createShareLink(path, ttl.apiValue)
    }

    suspend fun revokeLink(id: String) {
        (api ?: return).revokeShareLink(id)
    }

    private fun fmt(v: Double): String {
        val r = kotlin.math.round(v * 10) / 10
        return r.toString()
    }
}

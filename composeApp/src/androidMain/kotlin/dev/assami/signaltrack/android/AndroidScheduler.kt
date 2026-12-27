package dev.assami.signaltrack.android

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.BackgroundScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** WorkManager (15 min minimum) et service de premier plan Android. */
class AndroidScheduler(
    private val context: Context,
) : BackgroundScheduler {
    private val wm get() = WorkManager.getInstance(context)

    override fun schedulePeriodicSync() {
        wm.enqueueUniquePeriodicWork(
            SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    override fun scheduleLineMonitor(intervalMinutes: Int) {
        wm.enqueueUniquePeriodicWork(
            LINE,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<LineWorker>(intervalMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES).build(),
        )
    }

    override fun cancelLineMonitor() {
        wm.cancelUniqueWork(LINE)
    }

    override fun startBackgroundTracking() {
        ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java))
    }

    override fun stopBackgroundTracking() {
        context.stopService(Intent(context, TrackingService::class.java))
    }

    /** Au démarrage : reprend le service si ce téléphone est sentinelle ou si des alertes sont actives. */
    fun resumeIfNeeded(
        graph: AppGraph,
        scope: CoroutineScope,
    ) {
        scope.launch {
            val device = graph.thisDevice()
            val hasAlerts = graph.store.alertRules().any { it.enabled }
            if (device.role == DeviceRole.SENTINEL || hasAlerts || graph.places.anyEnabled) runCatching { startBackgroundTracking() }
        }
    }

    companion object {
        const val SYNC = "sync"
        const val LINE = "line-monitor"
    }
}

class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        return runCatching { g.syncNow() }.fold({ Result.success() }, { Result.retry() })
    }
}

class LineWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        if (!g.store.settings().lineMonitoring) return Result.success()
        runCatching { g.line.runOnce() }
        runCatching { g.syncNow() }
        return Result.success()
    }
}

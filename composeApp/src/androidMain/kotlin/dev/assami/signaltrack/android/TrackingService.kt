package dev.assami.signaltrack.android

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.assami.signaltrack.R
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.shared.platform.android.AndroidNotifier
import dev.assami.signaltrack.ui.i18n.UiStrings
import kotlinx.coroutines.launch

/**
 * Service de premier plan « connectedDevice » : garde le scan actif écran éteint quand des alertes
 * existent ou que le téléphone est sentinelle (cahier des charges 5.6 / 5.11).
 */
class TrackingService : LifecycleService() {
    override fun onCreate() {
        super.onCreate()
        if (!goForeground()) {
            stopSelf()
            return
        }
        graph.startScan()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            graph.stopScan()
            stopSelf()
            return START_NOT_STICKY
        }
        // L'autorisation de position a pu arriver depuis le démarrage : on redéclare le type.
        goForeground()
        return START_STICKY
    }

    /**
     * Avec la position autorisée, le type « location » permet de la lire écran éteint. Android le
     * refuse au redémarrage du téléphone : on garde alors le seul suivi Bluetooth.
     */
    private fun goForeground(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return start(0)
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val located =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return (located && start(base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)) || start(base)
    }

    private fun start(type: Int): Boolean = runCatching { ServiceCompat.startForeground(this, ID, notification(this), type) }.isSuccess

    override fun onDestroy() {
        lifecycleScope.launch { graph.tracking.flush() }
        super.onDestroy()
    }

    companion object {
        const val ID = 42
        const val ACTION_STOP = "dev.assami.signaltrack.STOP_TRACKING"

        fun notification(context: Context): Notification {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat
                .Builder(context, AndroidNotifier.CHANNEL_SERVICE)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(context.getString(R.string.service_title))
                .setContentText(context.getString(R.string.service_text))
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(
                    0,
                    L10n.t(UiStrings.stop),
                    PendingIntent.getService(
                        context,
                        1,
                        Intent(context, TrackingService::class.java).setAction(ACTION_STOP),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                ).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }
}

/** Redémarrage du téléphone ou mise à jour : on relance la surveillance si nécessaire. */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.applicationContext as SignalTrackApp
        AndroidScheduler(context).resumeIfNeeded(app.graph, app.scope)
    }
}

/** Actions « C'est à moi » et « Ignorer » de la notification d'appareil inconnu (F-TRK-02). */
class TrackerActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val key = intent.getStringExtra("fingerprint") ?: return
        val app = context.applicationContext as SignalTrackApp
        val pending = goAsync()
        app.scope.launch {
            try {
                when (intent.action) {
                    AndroidNotifier.ACTION_KNOWN -> {
                        app.graph.unknown.markKnown(key)
                    }

                    AndroidNotifier.ACTION_IGNORE -> {
                        app.graph.unknown.ignore(key)
                    }

                    AndroidNotifier.ACTION_SEEN -> {
                        runCatching {
                            app.graph.platform.api
                                ?.ackNotification(key, seen = true)
                        }
                    }
                }
                androidx.core.app.NotificationManagerCompat
                    .from(context)
                    .cancel(intent.getIntExtra("notification_id", 0))
            } finally {
                pending.finish()
            }
        }
    }
}

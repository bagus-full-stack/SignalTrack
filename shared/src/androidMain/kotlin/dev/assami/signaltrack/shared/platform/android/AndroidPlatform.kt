package dev.assami.signaltrack.shared.platform.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.PowerManager
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.platform.ClassicDevice
import dev.assami.signaltrack.shared.platform.ClassicScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.GeoPoint
import dev.assami.signaltrack.shared.platform.LocationProvider
import dev.assami.signaltrack.shared.platform.NetworkStatus
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.ScanTarget
import dev.assami.signaltrack.shared.platform.SecureStore
import dev.assami.signaltrack.shared.platform.WifiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

class AndroidClock : Clock {
    override fun nowMs() = System.currentTimeMillis()

    override fun minuteOfDay(epochMs: Long): Int {
        val offset = TimeZone.getDefault().getOffset(epochMs)
        return (((epochMs + offset) / 60_000) % 1440).toInt()
    }
}

class AndroidDeviceInfo(
    private val context: Context,
    override val appVersion: String,
) : DeviceInfo {
    override val language: String get() =
        java.util.Locale
            .getDefault()
            .language
    override val platform = Platform.ANDROID
    override val defaultDeviceName: String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun batteryIntent() = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    override fun localIp(): String? =
        runCatching {
            java.net.NetworkInterface
                .getNetworkInterfaces()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.asSequence() }
                .filterIsInstance<java.net.Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()

    override fun batteryPercent(): Int? =
        (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }

    override fun isCharging(): Boolean? = batteryIntent()?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.let { it > 0 }
}

class AndroidNetworkStatus(
    context: Context,
) : NetworkStatus {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private fun caps() = cm.getNetworkCapabilities(cm.activeNetwork)

    override fun isOnline() = caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    override fun type(): NetworkType {
        val c = caps() ?: return NetworkType.OTHER
        return when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            else -> NetworkType.OTHER
        }
    }
}

/**
 * Wi-Fi Android : RSSI du réseau connecté et scan (limité par le système à 4 scans / 2 min
 * au premier plan). Le SSID nécessite la permission de localisation (NEARBY_WIFI_DEVICES dès Android 13).
 */
class AndroidWifiProvider(
    private val context: Context,
) : WifiProvider {
    override val capabilities = PlatformCapabilities.ANDROID
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override suspend fun connected(): WifiNetwork? =
        withContext(Dispatchers.IO) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@withContext null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@withContext null
            // Depuis Android 12, transportInfo lu ainsi masque toujours le SSID et le BSSID : connectionInfo d'abord.
            @Suppress("DEPRECATION")
            val info = wifi.connectionInfo ?: (caps.transportInfo as? WifiInfo) ?: return@withContext null
            val ssid = info.ssid?.removeSurrounding("\"")?.takeUnless { it == WifiManager.UNKNOWN_SSID || it == "<unknown ssid>" }
            WifiNetwork(
                ssid = ssid,
                bssid = info.bssid?.takeUnless { it == "02:00:00:00:00:00" },
                rssi = info.rssi.takeIf { it in -127..0 },
                frequencyMhz = info.frequency.takeIf { it > 0 },
                linkSpeedMbps = info.linkSpeed.takeIf { it > 0 },
                security = null,
            )
        }

    @SuppressLint("MissingPermission")
    override var scanThrottled = false
        private set

    override suspend fun scan(): List<WifiNetwork> =
        withContext(Dispatchers.IO) {
            val allowed = granted(Manifest.permission.ACCESS_FINE_LOCATION)
            if (!allowed) return@withContext emptyList()
            // Peut être bridé par Android : on renvoie alors les derniers résultats et on le signale.
            @Suppress("DEPRECATION")
            scanThrottled = !wifi.startScan()
            wifi.scanResults.map {
                val ssid =
                    if (Build.VERSION.SDK_INT >= 33) {
                        it.wifiSsid?.toString()?.removeSurrounding("\"")
                    } else {
                        @Suppress("DEPRECATION")
                        it.SSID
                    }
                WifiNetwork(ssid?.ifEmpty { null }, it.BSSID, it.level, it.frequency, null, it.capabilities.securityLabel())
            }
        }

    private fun String.securityLabel() =
        when {
            contains("SAE") -> "WPA3"
            contains("WPA2") || contains("RSN") -> "WPA2"
            contains("WPA") -> "WPA"
            contains("WEP") -> "WEP"
            else -> "Ouvert"
        }
}

/** Canaux de notification (cahier des charges 5.6) : alertes, sentinelle, ligne, service. */
class AndroidNotifier(
    private val context: Context,
    private val launchIntent: () -> Intent,
) : Notifier {
    init {
        createChannels(context)
    }

    override fun canNotify(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    @SuppressLint("MissingPermission")
    override fun show(notification: AlertNotification) {
        if (!canNotify()) return
        val channel =
            when (notification.kind) {
                NotificationKind.LINE_OUTAGE, NotificationKind.LINE_RESTORED -> CHANNEL_LINE
                NotificationKind.SENTINEL_OFFLINE, NotificationKind.LOW_BATTERY -> CHANNEL_SENTINEL
                else -> CHANNEL_ALERTS
            }
        val intent =
            launchIntent().apply {
                putExtra("device_id", notification.deviceId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val pending = PendingIntent.getActivity(context, notification.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val id = (notification.deviceId ?: notification.kind.name).hashCode()
        val builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(notification.title)
                .setContentText(notification.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notification.body))
                .setWhen(notification.timestampMs)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setPriority(if (channel == CHANNEL_ALERTS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
        notification.actionKey?.let { key ->
            fun action(
                name: String,
                label: String,
            ) = builder.addAction(
                0,
                label,
                PendingIntent.getBroadcast(
                    context,
                    (name + key).hashCode(),
                    Intent(name).setPackage(context.packageName).putExtra("fingerprint", key).putExtra("notification_id", id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            if (notification.kind == NotificationKind.UNKNOWN_DEVICE) {
                action(ACTION_KNOWN, t(SharedStrings.itSMine))
                action(ACTION_IGNORE, t(SharedStrings.ignore))
                builder.addAction(0, t(SharedStrings.details), pending)
            } else {
                action(ACTION_SEEN, t(SharedStrings.seen))
            }
        }
        NotificationManagerCompat.from(context).notify(id, builder.build())
    }

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_SENTINEL = "sentinel"
        const val CHANNEL_LINE = "line"
        const val CHANNEL_SERVICE = "service"
        const val ACTION_KNOWN = "dev.assami.signaltrack.TRACKER_KNOWN"
        const val ACTION_SEEN = "dev.assami.signaltrack.ALERT_SEEN"
        const val ACTION_IGNORE = "dev.assami.signaltrack.TRACKER_IGNORE"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL_ALERTS, t(SharedStrings.deviceAlerts), NotificationManager.IMPORTANCE_HIGH).apply {
                        description =
                            t(SharedStrings.deviceOutOfRangeThreshold)
                    },
                    NotificationChannel(CHANNEL_SENTINEL, t(SharedStrings.sentinels), NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description =
                            t(SharedStrings.sentinelOfflineLowBattery)
                    },
                    NotificationChannel(CHANNEL_LINE, t(SharedStrings.internetConnection), NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description =
                            t(SharedStrings.outagesAndRecoveries)
                    },
                    NotificationChannel(CHANNEL_SERVICE, t(SharedStrings.monitoringActive), NotificationManager.IMPORTANCE_LOW).apply {
                        description =
                            t(SharedStrings.ongoingNotificationForBackgroundTracking)
                    },
                ),
            )
        }
    }
}

/** Valeurs chiffrées AES-GCM avec une clé non exportable du Keystore Android. */
class KeystoreSecureStore(
    context: Context,
) : SecureStore {
    private val prefs = context.getSharedPreferences("secure", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun get(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun put(
        key: String,
        value: String,
    ) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(key, Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    /** Clé SQLCipher : 32 octets aléatoires, créés une fois. */
    fun databaseKey(): ByteArray {
        get(DB_KEY)?.let { return Base64.decode(it, Base64.NO_WRAP) }
        val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
        put(DB_KEY, Base64.encodeToString(k, Base64.NO_WRAP))
        return k
    }

    companion object {
        const val ALIAS = "signaltrack_secure"
        const val DB_KEY = "db_key"
    }
}

class AndroidFileSharer(
    private val context: Context,
) : FileSharer {
    override suspend fun share(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        val file = File(dir, fileName).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(Intent.createChooser(send, t(SharedStrings.shareReport)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Rapport PDF A4 : texte et courbe du signal lissé. */
class AndroidPdfRenderer : PdfRenderer {
    override suspend fun render(
        title: String,
        lines: List<String>,
        chart: List<Double>,
        unit: String,
    ): ByteArray =
        withContext(Dispatchers.Default) {
            val doc = PdfDocument()
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val c = page.canvas
            val text =
                Paint().apply {
                    color = Color.BLACK
                    textSize = 11f
                    isAntiAlias = true
                }
            val head =
                Paint(text).apply {
                    textSize = 18f
                    isFakeBoldText = true
                }
            c.drawText(title, 48f, 64f, head)
            var y = 96f
            for (l in lines) {
                c.drawText(l, 48f, y, text)
                y += 18f
            }
            if (chart.size >= 2) {
                val top = y + 24f
                val h = 220f
                val left = 48f
                val w = 499f
                val axis =
                    Paint().apply {
                        color = Color.LTGRAY
                        strokeWidth = 1f
                    }
                c.drawRect(left, top, left + w, top + h, axis.apply { style = Paint.Style.STROKE })
                val dbm = unit == "dBm"
                val min = if (dbm) chart.min().coerceAtMost(-100.0) else 0.0
                val max = chart.max().coerceAtLeast(if (dbm) -30.0 else 100.0)
                val line =
                    Paint().apply {
                        color = Color.rgb(37, 99, 235)
                        strokeWidth = 1.5f
                        isAntiAlias = true
                    }
                val step = w / (chart.size - 1)
                for (i in 1 until chart.size) {
                    fun yOf(v: Double) = (top + h - ((v - min) / (max - min)) * h).toFloat()
                    c.drawLine(left + (i - 1) * step, yOf(chart[i - 1]), left + i * step, yOf(chart[i]), line)
                }
                c.drawText("${max.toInt()} $unit", left + 4, top + 12, text)
                c.drawText("${min.toInt()} $unit", left + 4, top + h - 4, text)
            }
            doc.finishPage(page)
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            doc.close()
            out.toByteArray()
        }
}

/** État Bluetooth : absent, autorisation de scan refusée (Android 12+), éteint ou allumé. */
fun androidRadioState(context: Context): RadioState {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return RadioState.UNSUPPORTED
    val denied =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
    return when {
        denied -> RadioState.UNAUTHORIZED
        adapter.state == BluetoothAdapter.STATE_ON -> RadioState.ON
        else -> RadioState.OFF
    }
}

/** Recherche classique : un seul cycle d'environ 12 s par ouverture de l'écran. */
class AndroidClassicScanner(
    private val context: Context,
) : ClassicScanner {
    @SuppressLint("MissingPermission")
    override fun devices(): Flow<List<ClassicDevice>> =
        callbackFlow {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            val found = LinkedHashMap<String, ClassicDevice>()

            fun add(device: BluetoothDevice) {
                // Sans permission, le nom lève SecurityException : on ignore alors l'appareil.
                val name = runCatching { device.name }.getOrNull() ?: return
                found[device.address] = ClassicDevice(device.address, name, device.bondState == BluetoothDevice.BOND_BONDED)
                trySend(found.values.toList())
            }
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        c: Context,
                        intent: Intent,
                    ) {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.let(::add)
                    }
                }
            val filter =
                IntentFilter(BluetoothDevice.ACTION_FOUND).apply { addAction(BluetoothDevice.ACTION_NAME_CHANGED) }
            // Diffusions protégées, émises par le processus Bluetooth : le récepteur doit être exporté.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            runCatching {
                adapter?.bondedDevices?.forEach(::add)
                adapter?.startDiscovery()
            }
            awaitClose {
                runCatching { adapter?.cancelDiscovery() }
                context.unregisterReceiver(receiver)
            }
        }
}

/** Écran éteint, la position n'est lisible que sous le service de suivi de type « location ». */
class AndroidLocationProvider(
    private val context: Context,
) : LocationProvider {
    @SuppressLint("MissingPermission")
    override suspend fun current(): GeoPoint? =
        suspendCancellableCoroutine { done ->
            val manager = context.getSystemService(LocationManager::class.java)
            val provider =
                listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                    .firstOrNull { manager?.allProviders?.contains(it) == true && manager.isProviderEnabled(it) }
            val started =
                manager != null &&
                    provider != null &&
                    runCatching {
                        LocationManagerCompat.getCurrentLocation(
                            manager,
                            provider,
                            null as CancellationSignal?,
                            ContextCompat.getMainExecutor(context),
                        ) { l -> done.resume(l?.let { GeoPoint(it.latitude, it.longitude) }) }
                    }.isSuccess
            if (!started) done.resume(null)
        }

    override fun mapUrl(point: GeoPoint): String = "geo:0,0?q=${point.latitude},${point.longitude}"
}

/**
 * Écran éteint, Android ne rend plus rien à un scan sans filtre : on n'écoute alors que les
 * appareils suivis. Écran allumé, liste vide, donc tout est écouté.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun screenOffScan(
    context: Context,
    tracked: () -> Flow<List<ScanTarget>>,
): Flow<List<ScanTarget>> =
    callbackFlow {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context,
                    intent: Intent,
                ) {
                    trySend(intent.action == Intent.ACTION_SCREEN_ON)
                }
            }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(context.getSystemService(PowerManager::class.java)?.isInteractive != false)
        awaitClose { context.unregisterReceiver(receiver) }
    }.flatMapLatest { screenOn ->
        if (screenOn) {
            flowOf(emptyList())
        } else {
            tracked()
        }
    }

package de.oettlin.smarthometv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.homekit.HomekitBridge
import de.oettlin.smarthometv.homekit.PrefsAuthInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BridgeStatus(
    val running: Boolean = false,
    val paired: Boolean = false,
    val pin: String = "",
    val address: String = "",
    val error: String? = null,
)

/**
 * Vordergrund-Dienst: hält die App im Hintergrund am Leben, damit die
 * HomeKit-Brücke und die Abfrage des Luftentfeuchters weiterlaufen,
 * auch wenn eine andere App auf dem Fernseher läuft.
 */
class BridgeService : Service() {

    private val bridge = HomekitBridge()

    init { current = bridge; running = this }
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()

        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("hap-mdns").apply {
            setReferenceCounted(false)
            acquire()
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "smarthome:bridge").apply {
            setReferenceCounted(false)
            acquire()
        }
        restartBridge()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Jeder startForegroundService() verlangt erneut startForeground(), sonst beendet Android die App
        // (stürzte so beim Einschalten des Kaffeevollautomaten ab, der die Brücke neu startet)
        startForegroundCompat()
        if (intent?.action == ACTION_RESTART) restartBridge()
        return START_STICKY
    }

    private fun restartBridge() {
        val app = App.instance
        app.scope.launch {
            val prefs = app.prefs
            bridge.stop()
            val withComfee = prefs.comfeeConfigured && prefs.comfeeHomeKit
            val withCoffee = prefs.hcEnabled && prefs.hcHomeKit && app.homeConnect.state.value.loggedIn
            val extra = de.oettlin.smarthometv.homekit.BridgeCatalog.build(app)
            if (!prefs.homekitEnabled || (!withComfee && !withCoffee && extra.isEmpty())) {
                bridge.coffeeName = null
                _status.value = BridgeStatus(
                    pin = PrefsAuthInfo.pin(prefs.raw),
                    error = if (!prefs.homekitEnabled) "Nicht mit Apple Home verbunden" else "Keine Geräte für Apple Home ausgewählt",
                )
                return@launch
            }
            // Nach dem Booten kann das Netz noch fehlen: einige Male versuchen
            repeat(10) { attempt ->
                try {
                    bridge.start(prefs.raw, app.comfee, app.homeConnect, withComfee, withCoffee, extra)
                    _status.value = BridgeStatus(
                        running = true,
                        paired = PrefsAuthInfo.isPaired(prefs.raw),
                        pin = PrefsAuthInfo.pin(prefs.raw),
                        address = HomekitBridge.localIPv4()?.hostAddress ?: "",
                    )
                    return@launch
                } catch (e: Exception) {
                    Log.w("BridgeService", "Start fehlgeschlagen (Versuch ${attempt + 1})", e)
                    _status.value = BridgeStatus(pin = PrefsAuthInfo.pin(prefs.raw), error = e.message)
                    delay(15_000)
                }
            }
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        bridge.stop()
        multicastLock?.release()
        wakeLock?.release()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Smarthome-Brücke", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Smarthome-Brücke aktiv")
            .setContentText("Luftentfeuchter ist mit Apple Home verbunden")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    companion object {
        /** Laufende Brücke (für den Vergleich, ob der Kaffeevollautomat schon drin ist). */
        @Volatile var current: HomekitBridge? = null
        private const val CHANNEL = "bridge"
        private const val ACTION_RESTART = "restart"

        private val _status = MutableStateFlow(BridgeStatus())
        val status: StateFlow<BridgeStatus> = _status.asStateFlow()

        fun start(context: Context) {
            val i = Intent(context, BridgeService::class.java)
            try {
                context.startForegroundService(i)
            } catch (e: Exception) {
                Log.w("BridgeService", "Konnte Dienst nicht starten", e)
            }
        }

        /** Laufender Dienst: dann die Brücke direkt neu starten, ohne erneutes startForegroundService(). */
        @Volatile private var running: BridgeService? = null

        /** Nach Änderungen in den Einstellungen aufrufen. */
        fun restart(context: Context) {
            // Läuft der Dienst schon, ohne Umweg über Android: TCL verbietet startForeground() teils aus dem
            // Hintergrund, und ein verweigertes startForeground() nach startForegroundService() beendet die App.
            running?.let { svc -> android.os.Handler(android.os.Looper.getMainLooper()).post { svc.restartBridge() }; return }
            val i = Intent(context, BridgeService::class.java).setAction(ACTION_RESTART)
            try {
                context.startForegroundService(i)
            } catch (e: Exception) {
                Log.w("BridgeService", "Konnte Dienst nicht neu starten", e)
            }
        }

        fun refreshPairedFlag(context: Context) {
            val prefs = App.instance.prefs
            _status.value = _status.value.copy(paired = PrefsAuthInfo.isPaired(prefs.raw))
        }
    }
}

package de.oettlin.smarthometv.ring

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import de.oettlin.smarthometv.App
import java.util.concurrent.TimeUnit

/**
 * Klingeln kommt bei Ring nur als Push-Nachricht. Die Kennungen sind die öffentlichen der Ring-App (wie in ring-client-api);
 * der Fernseher meldet sich damit bei Google an und nennt Ring seine Adresse. Erst wenn Ring eingeschaltet ist.
 */
object RingPush {
    private fun messaging(context: Context): FirebaseMessaging {
        if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
            .setApiKey("AIzaSyCv-hdFBmmdBBJadNy-TFwB-xN_H5m3Bk8").setProjectId("ring-17770")
            .setGcmSenderId("876313859327").setApplicationId("1:876313859327:android:e10ec6ddb3c81f39").build())
        return FirebaseMessaging.getInstance()
    }

    /** Adresse dieses Fernsehers für Push-Nachrichten. Blockiert, wirft bei Fehlern (z. B. ohne Google-Dienste). */
    fun token(context: Context): String = Tasks.await(messaging(context).token, 45, TimeUnit.SECONDS)

    fun forget(context: Context) { runCatching { if (FirebaseApp.getApps(context).isNotEmpty()) Tasks.await(messaging(context).deleteToken(), 20, TimeUnit.SECONDS) } }
}

class RingPushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { App.instance.ring.pushChanged() }
    override fun onMessageReceived(m: RemoteMessage) { App.instance.ring.onPush(m.data, m.sentTime) }
}

/**
 * Selbsttest, nur per adb (geschützt mit android.permission.DUMP), ohne Ring-Konto:
 *   adb shell am broadcast -n de.oettlin.smarthometv/.ring.RingCheck [--es test ding|intercom|video|login|live|push]
 * Prüft Push-Adresse und WebRTC; mit „test“ erscheint die Klingelmeldung ohne Bild. Die Adresse selbst wird nie ausgegeben.
 */
class RingCheck : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val test = intent.getStringExtra("test")
        if (test == "live") {   // Gerätetypen und 20 s Livebild ohne Anzeige; nur Zahlen ins Protokoll, keine Namen oder Bilder
            val app = App.instance
            val list = app.ring.state.value.devices
            Log.i("Ring", "Geräte: " + list.joinToString { "${it.kind} online=${it.online} Akku=${it.battery}" }.ifBlank { "keine" } + ", Push ${app.ring.state.value.push}")
            val d = list.firstOrNull { it.camera } ?: return
            val view = RingVideoView(app)
            RingLive(app, d, view, 20_000) { t, end -> Log.i("Ring", "Livebild-Test: ${t ?: "Bild läuft"}${if (end) " (Ende)" else ""}") }.start()
            return
        }
        if (test == "push") {   // nachgebaute Nachrichten durch den echten Weg; im Kino-Modus nur ins Protokoll
            val app = App.instance
            if (app.prefs.islandOn) { Log.i("Ring", "Push-Weg: nur im Kino-Modus prüfen"); return }
            val id = app.ring.state.value.devices.firstOrNull()?.id ?: run { Log.i("Ring", "Push-Weg: keine Geräte"); return }
            fun msg(category: String, subtype: String, dev: Long) = mapOf("version" to "2.0.0", "android_config" to """{"category":"$category"}""",
                "data" to """{"device":{"id":$dev,"name":"Test","kind":"test"},"event":{"ding":{"subtype":"$subtype"}},"location":{"id":"anderer"}}""")
            val now = System.currentTimeMillis()
            listOf("Bewegung" to msg("com.ring.pn.live-event.motion", "motion", id), "fremder Standort" to msg("com.ring.pn.live-event.ding", "ding", 1),
                "eigenes Gerät" to msg("com.ring.pn.live-event.intercom", "", id)).forEach { (name, m) -> Log.i("Ring", "Push-Weg: $name"); app.ring.onPush(m, now) }
            return
        }
        if (test != null && test != "login") { RingOverlay.show(App.instance, RingDevice(1, "Haustür", when (test) { "intercom" -> "intercom_handset_audio"; "video" -> "intercom_handset_video"; else -> "doorbell" }, "", null, true), null, demo = true, force = true); return }
        if (test == "login") {   // Hilfsseite für 40 s öffnen, ohne etwas mit Ring zu tun
            val l = RingWebLogin(java.util.UUID.randomUUID().toString()) { _, code -> Log.i("Ring", "Hilfsseite: Code mit ${code.length} Zeichen angenommen") }
            Thread { l.open(); Log.i("Ring", "Hilfsseite: ${l.address}"); Thread.sleep(40_000); l.close() }.start()
            return
        }
        val p = goAsync()
        Thread {
            Log.i("Ring", "Push-Test: " + runCatching { RingPush.token(context.applicationContext) }.fold({ "ok, ${it.length} Zeichen" }, { "Fehler ${it.cause ?: it}" }))
            runCatching {
                val pc = RingLive.peer(RingLive.Peer()) ?: error("keine Verbindung")
                val done = java.util.concurrent.CountDownLatch(1); var sdp = ""
                RingLive.offer(pc) { sdp = it; done.countDown() }
                done.await(5, TimeUnit.SECONDS)
                Log.i("Ring", "WebRTC-Test: Angebot ${sdp.length} Zeichen, H264 ${"H264/90000" in sdp}, nur Empfang ${"a=recvonly" in sdp && "a=sendrecv" !in sdp}")
                pc.dispose()
            }.onFailure { Log.w("Ring", "WebRTC-Test", it) }
            p.finish()
        }.start()
    }
}

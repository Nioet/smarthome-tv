package de.oettlin.smarthometv.bambu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import de.oettlin.smarthometv.App
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Selbsttest der Druckerkamera, nur per adb auslösbar (geschützt mit android.permission.DUMP):
 *   adb shell am broadcast -n de.oettlin.smarthometv/.bambu.CameraCheck
 * Prüft Schritt für Schritt Netz, TLS, Anmeldung, Beschreibung, Videoparameter und den Player bis zu
 * dekodierten Bildern (unsichtbare Bildfläche). Alles steht im Protokoll unter „BambuCheck“; der Zugangscode nie.
 */
class CameraCheck : BroadcastReceiver() {
    private var intent0: Intent? = null
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try { intent0 = intent; run(intent.getStringExtra("serial")) } catch (e: Throwable) { log("Abbruch: $e") } finally { pending.finish() }
        }.start()
    }

    private fun log(s: String) = Log.i("BambuCheck", s)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun run(serial: String?) {
        if (intent0?.hasExtra("set_light") == true) {
            // als Wahrheitswert (--ez) oder Text (--es) – Text "true" darf nicht als „aus“ ankommen
            @Suppress("DEPRECATION") val on = intent0!!.extras?.get("set_light").toString().equals("true", true)
            App.instance.bambu.state.value.printers.forEach { App.instance.bambu.setLight(it, on) }
            log("Licht gesetzt: $on"); Thread.sleep(3000); return
        }
        intent0?.getIntExtra("camera", 0)?.takeIf { it > 0 }?.let { id ->
            App.instance.bambu.state.value.printers.filter { id in it.cameras }.forEach { App.instance.bambu.setCamera(it, id) }
            repeat(8) { n -> Thread.sleep(1000); log("nach ${n + 1} s: Kamera ${App.instance.bambu.state.value.printers.map { it.camera }}, Meldung ${App.instance.bambu.state.value.message}") }
            return
        }
        intent0?.getStringExtra("toast")?.let { de.oettlin.smarthometv.overlay.Island.toast(App.instance, intent0!!.getStringExtra("kind") ?: "coffee", it, intent0!!.getBooleanExtra("force", false)); log("Mitteilung: $it"); return }
        if (intent0?.getBooleanExtra("demo", false) == true) { de.oettlin.smarthometv.overlay.Island.demo(App.instance); log("Beispiel-Balken"); return }
        if (intent0?.getBooleanExtra("pip", false) == true) { log("Bild-in-Bild-Vorschau"); PrinterOverlay.preview(App.instance); return }
        val printers = App.instance.bambu.state.value.printers.filter { serial == null || it.serial == serial }
        log("Start: ${printers.size} Drucker, Cloud verbunden=${App.instance.bambu.state.value.connected}")
        for (p in printers) {
            log("== ${p.name} (${p.model}) online=${p.online} Zustand=${p.gcodeState} ip=${p.ip} rtsp=${p.rtspUrl?.replace(Regex("//[^@/]*@"), "//")} code=${if (p.accessCode.isBlank()) "fehlt" else "${p.accessCode.length} Zeichen"} jpeg=${p.jpegCamera}")
            val b = App.instance.bambu
            log("Felder: ${b.debugKeys(p.serial)}")
            for (k in listOf("ipcam", "lights_report", "xcam", "upgrade_state", "net")) log("$k = ${b.debugReport(p.serial, k)?.take(600)}")
            if (intent0?.getBooleanExtra("only_report", false) == true) continue
            val ip = p.ip ?: continue
            val port = if (p.jpegCamera) 6000 else 322
            val t0 = System.currentTimeMillis()
            runCatching { Socket().use { it.connect(InetSocketAddress(ip, port), 4000) } }
                .onSuccess { log("1 TCP $ip:$port offen (${System.currentTimeMillis() - t0} ms)") }
                .onFailure { log("1 TCP $ip:$port NICHT erreichbar: $it"); return@run }
            if (p.jpegCamera) continue
            val path = intent0?.getStringExtra("path") ?: p.rtspUrl?.takeIf { it.startsWith("rtsp") }?.let { android.net.Uri.parse(it).path }?.takeIf { it.length > 1 } ?: "/streaming/live/1"
            val lightTest = intent0?.getBooleanExtra("light", false) == true
            if (lightTest) {
                App.instance.bambu.setLight(p, true); Thread.sleep(4000)
                val now = App.instance.bambu.state.value
                log("Licht an gesendet: Meldung=${now.message} Licht=${now.printers.firstOrNull { it.serial == p.serial }?.light}")
            }
            log("2 Vorabfrage (eigene RTSP-Sitzung) …")
            val variant = intent0?.getStringExtra("variant") ?: ""
            val fmtp = runCatching { RtspProbe.fmtp(ip, 322, "bblp", p.accessCode, path, { log("   $it") }, if (variant == "long") 40_000 else 20_000, range = variant != "norange") }
                .onFailure { log("2 Vorabfrage Fehler: $it") }.getOrNull()
            log("2 fmtp = ${fmtp ?: "keine"}")
            fun lightOff() { if (lightTest) { App.instance.bambu.setLight(p, false); Thread.sleep(3000); log("Licht aus gesendet: Licht=${App.instance.bambu.state.value.printers.firstOrNull { it.serial == p.serial }?.light}") } }
            if (intent0?.getBooleanExtra("only_probe", false) == true) { lightOff(); continue }
            Thread.sleep(1500)

            log("3 Player über Tunnel …")
            val frames = AtomicInteger()
            val done = CountDownLatch(1)
            val ht = HandlerThread("check-reader").apply { start() }
            val reader = ImageReader.newInstance(1920, 1080, ImageFormat.PRIVATE, 4)
            reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.close(); if (frames.incrementAndGet() == 1) log("3 erstes Bild dekodiert") }, Handler(ht.looper))
            val tun = RtspsTunnel(ip, 322, "bblp", p.accessCode, fmtp) { log("3 Tunnel: Anmeldung abgelehnt") }
            val main = Handler(Looper.getMainLooper())
            var exo: ExoPlayer? = null
            main.post {
                val src = RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(10_000)
                    .createMediaSource(MediaItem.fromUri("rtsp://127.0.0.1:${tun.port}$path"))
                exo = ExoPlayer.Builder(App.instance).build().apply {
                    setVideoSurface(reader.surface)
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) { log("3 Zustand ${when (state) { 1 -> "IDLE"; 2 -> "BUFFERING"; 3 -> "READY"; 4 -> "ENDED"; else -> "$state" }}") }
                        override fun onVideoSizeChanged(v: VideoSize) { log("3 Videogröße ${v.width}x${v.height}") }
                        override fun onPlayerError(e: PlaybackException) {
                            var c: Throwable? = e; val chain = ArrayList<String>()
                            while (c != null && chain.size < 6) { chain += "${c.javaClass.simpleName}: ${c.message}"; c = c.cause }
                            log("3 Fehler: ${chain.joinToString(" ← ")}"); done.countDown()
                        }
                    })
                    setMediaSource(src); prepare(); play()
                }
            }
            done.await(20, TimeUnit.SECONDS)
            log("3 Ergebnis: ${frames.get()} Bilder in 20 s")
            val released = CountDownLatch(1)
            main.post { exo?.release(); released.countDown() }
            released.await(3, TimeUnit.SECONDS)
            tun.close(); reader.close(); ht.quitSafely()
            lightOff()
        }
        log("Ende")
    }
}

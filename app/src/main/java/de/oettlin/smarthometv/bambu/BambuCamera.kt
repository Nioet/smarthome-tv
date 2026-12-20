package de.oettlin.smarthometv.bambu

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

/**
 * Kamerabild eines Bambu-Druckers im Heimnetz, als normale Android-View (für Dialog und Bild-in-Bild).
 *  - A1/P1: JPEG-Bilder über TLS auf Port 6000 (Anmeldepaket mit bblp und Zugangscode).
 *  - X1/P2S/H2: RTSPS auf Port 322. Der Player kann kein RTSP über TLS, daher ein kleiner Tunnel auf dem TV:
 *    127.0.0.1:<frei> → TLS → Drucker:322.
 */
@SuppressLint("ViewConstructor")
class BambuCameraView(context: Context) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val player = PlayerView(context).apply {
        useController = false
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        setShutterBackgroundColor(Color.BLACK)
    }
    private val label = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
    }
    private val main = Handler(Looper.getMainLooper())
    private var exo: ExoPlayer? = null
    private var tunnel: RtspsTunnel? = null
    @Volatile private var jpegThread: Thread? = null
    private var shownKey = ""

    init {
        setBackgroundColor(Color.BLACK)
        addView(player, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Zeigt das Bild des Druckers; ruft man es erneut mit demselben Drucker auf, läuft der Strom einfach weiter. */
    fun show(p: BambuPrinter) {
        val key = "${p.serial}|${p.ip}|${p.rtspUrl}|${p.accessCode}"
        if (key == shownKey) return
        release(); shownKey = key
        when {
            p.ip == null -> text("Kamera nur im selben Netz wie der Drucker")
            p.accessCode.isBlank() -> text("Zugangscode fehlt")
            p.jpegCamera -> startJpeg(p.ip, p.accessCode)
            p.rtspUrl == "disable" -> text("Am Drucker „LAN Only Liveview“ einschalten\n(meist unter Einstellungen → Netzwerk, beim LAN-Modus;\nden LAN-Modus selbst nicht einschalten)")
            else -> startRtsps(p.ip, p.accessCode)
        }
    }

    private fun text(t: String?) = main.post {
        label.text = t ?: ""
        label.visibility = if (t.isNullOrBlank()) GONE else VISIBLE
    }

    private fun startJpeg(ip: String, code: String) {
        player.visibility = GONE; image.visibility = VISIBLE
        text("Verbinde mit der Kamera …")
        val t = Thread {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    MiniMqtt.insecureFactory().createSocket(Socket().apply { connect(InetSocketAddress(ip, 6000), 5000) }, ip, 6000, true).use { s ->
                        s.soTimeout = 10_000
                        val auth = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN)
                        auth.putInt(0x40); auth.putInt(0x3000); auth.putInt(0); auth.putInt(0)
                        auth.put("bblp".toByteArray().copyOf(32)); auth.put(code.toByteArray().copyOf(32))
                        s.getOutputStream().apply { write(auth.array()); flush() }
                        val input = DataInputStream(s.getInputStream().buffered())
                        val head = ByteArray(16)
                        while (!Thread.currentThread().isInterrupted) {
                            input.readFully(head)
                            val size = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).int
                            if (size <= 0 || size > 5_000_000) throw java.io.IOException("ungültiges Bild")
                            val jpg = ByteArray(size); input.readFully(jpg)
                            BitmapFactory.decodeByteArray(jpg, 0, size)?.let { bmp -> main.post { image.setImageBitmap(bmp) }; text(null) }
                        }
                    }
                } catch (e: InterruptedException) { return@Thread
                } catch (e: Exception) {
                    if (Thread.currentThread().isInterrupted) return@Thread
                    Log.w(TAG, "JPEG-Kamera", e)
                    text("Kamera nicht erreichbar")
                    try { Thread.sleep(5000) } catch (_: InterruptedException) { return@Thread }
                }
            }
        }
        jpegThread = t; t.start()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun startRtsps(ip: String, code: String) {
        image.visibility = GONE; player.visibility = VISIBLE
        text("Verbinde mit der Kamera …")
        val tun = RtspsTunnel(ip, 322).also { tunnel = it }
        val uri = "rtsp://bblp:${android.net.Uri.encode(code)}@127.0.0.1:${tun.port}/streaming/live/1"
        val source = RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(10_000).createMediaSource(MediaItem.fromUri(uri))
        exo = ExoPlayer.Builder(context).build().also { p ->
            player.player = p
            p.volume = 0f
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) text(null) }
                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "RTSPS", error)
                    text("Kamera nicht erreichbar")
                    // Nach kurzer Pause erneut versuchen
                    main.postDelayed({ if (exo === p) { p.prepare(); p.play() } }, 8_000)
                }
            })
            p.setMediaSource(source); p.prepare(); p.play()
        }
    }

    fun release() {
        shownKey = ""
        jpegThread?.interrupt(); jpegThread = null
        exo?.release(); exo = null; player.player = null
        tunnel?.close(); tunnel = null
        image.setImageDrawable(null)
    }

    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    companion object { private const val TAG = "BambuKamera" }
}

/** Lokaler Tunnel: nimmt RTSP ohne TLS auf 127.0.0.1 an und leitet es per TLS an den Drucker weiter. */
class RtspsTunnel(private val host: String, private val remotePort: Int) {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile private var closed = false
    private val open = java.util.Collections.synchronizedList(ArrayList<Socket>())

    init {
        Thread {
            while (!closed) {
                val local = runCatching { server.accept() }.getOrNull() ?: break
                open += local
                Thread {
                    try {
                        val raw = Socket().apply { connect(InetSocketAddress(host, remotePort), 8000) }
                        val remote = MiniMqtt.insecureFactory().createSocket(raw, host, remotePort, true) as SSLSocket
                        open += remote
                        remote.startHandshake()
                        val a = Thread { pipe(local.getInputStream(), remote.getOutputStream()) }
                        a.start()
                        pipe(remote.getInputStream(), local.getOutputStream())
                        a.join(1000)
                    } catch (e: Exception) {
                        Log.w("BambuKamera", "Tunnel", e)
                    } finally { runCatching { local.close() } }
                }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun pipe(i: InputStream, o: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); o.flush() }
        } catch (_: Exception) {
        } finally { runCatching { o.close() } }
    }

    fun close() {
        closed = true
        runCatching { server.close() }
        synchronized(open) { open.forEach { runCatching { it.close() } }; open.clear() }
    }
}

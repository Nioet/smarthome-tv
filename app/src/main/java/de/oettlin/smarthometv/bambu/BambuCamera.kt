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
/**
 * @param overlay true im Bild-in-Bild über anderen Apps: TextureView (eine SurfaceView zeigt der Philips dort nicht).
 *   In der App eine SurfaceView: eigene Ebene, ruckelt nicht, wenn die Oberfläche gerade viel zeichnet.
 */
class BambuCameraView(context: Context, private val overlay: Boolean = false) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    // TextureView statt SurfaceView: Philips zeigt eine SurfaceView im Bild-in-Bild über anderen Apps nicht an
    // (nur im Screenshot), die TextureView wird normal ins Fenster gezeichnet. Das Feld hat schon das Kameraformat.
    private val player: android.view.View = if (overlay) android.view.TextureView(context) else android.view.SurfaceView(context)
    private val label = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
    }
    private val main = Handler(Looper.getMainLooper())
    private var exo: ExoPlayer? = null
    private var tunnel: RtspsTunnel? = null
    @Volatile private var jpegThread: Thread? = null
    private var shownKey = ""
    @Volatile private var lightOff = false
    @Volatile private var gotFrame = false
    /** Zeit des letzten Bildes (oder des Starts); der Wächter baut die Verbindung neu auf, wenn zu lange nichts kommt. */
    @Volatile private var lastFrameAt = 0L
    private var watchdog: Runnable? = null
    private var printer: BambuPrinter? = null
    /** Neuverbindungen ohne Bild in Folge; danach hilft beim P3C nur Kammerlicht kurz aus und wieder an. */
    private var stalls = 0

    init {
        setBackgroundColor(Color.BLACK)
        addView(player, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Seitenverhältnis des Stroms: Die Hauptkamera sendet 1680×1080, die obere 1632×1224. */
    private var videoAspect = 0f

    /** Nie verzerren: im Bild-in-Bild die Fläche füllen (Ränder abschneiden), in der App das ganze Bild zeigen. */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, heightSpec)
        val w = measuredWidth; val h = measuredHeight
        if (videoAspect <= 0f || w == 0 || h == 0) return
        val wide = videoAspect > w / h.toFloat()
        val byWidth = if (overlay) !wide else wide
        val pw = if (byWidth) w else (h * videoAspect).toInt()
        val ph = if (byWidth) (w / videoAspect).toInt() else h
        player.measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
    }

    /** Zeigt das Bild des Druckers; ruft man es erneut mit demselben Drucker auf, läuft der Strom einfach weiter. */
    fun show(p: BambuPrinter) {
        lightOff = p.light == false
        printer = p
        // Licht gehört dazu: der P3C sendet bei ausgeschaltetem Kammerlicht keine Bilder, beim Einschalten neu versuchen
        val key = "${p.serial}|${p.ip}|${p.rtspUrl}|${p.accessCode}|${p.light}|${p.camera}"
        if (key == shownKey) return
        release(); shownKey = key
        when {
            p.ip == null -> text("Kamera nur im selben Netz wie der Drucker")
            p.accessCode.isBlank() -> text("Zugangscode fehlt")
            p.jpegCamera -> startJpeg(p.ip, p.accessCode)
            p.rtspUrl == "disable" -> text("Am Drucker „LAN Only Liveview“ einschalten\n(meist unter Einstellungen → Netzwerk, beim LAN-Modus;\nden LAN-Modus selbst nicht einschalten)")
            else -> startRtsps(p.ip, p.accessCode, p.rtspUrl)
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
    private fun startRtsps(ip: String, code: String, reported: String?) {
        image.visibility = GONE; player.visibility = VISIBLE
        if (player is android.view.TextureView) player.alpha = 0f
        text("Verbinde mit der Kamera …")
        // Die Anmeldung (Digest, LIVE555) macht der Tunnel: die des Players kam beim Drucker nicht an (401)
        // Pfad wie vom Drucker gemeldet (ipcam.rtsp_url), sonst der übliche
        val path = reported?.takeIf { it.startsWith("rtsp") }?.let { android.net.Uri.parse(it).path }?.takeIf { it.length > 1 } ?: "/streaming/live/1"
        Log.i(TAG, "RTSPS gemeldet: ${reported?.replace(Regex("//[^@/]*@"), "//")} → Pfad $path")
        val key = shownKey
        val cacheKey = "$ip$path|${printer?.camera}"   // jede Kamera hat eigene Videoparameter
        Thread {
            // Der Drucker nennt SPS/PPS nicht in der Beschreibung (fmtp fehlt), der Player braucht sie aber:
            // einmal kurz aus dem Videostrom lesen und merken.
            // Ohne Kammerlicht (oder im Leerlauf) schickt der Drucker nach PLAY keine Daten: dann Hinweis und
            // alle 10 s erneut versuchen, solange die Ansicht offen ist.
            var fmtp = fmtpCache[cacheKey]
            while (fmtp == null && shownKey == key) {
                fmtp = runCatching { RtspProbe.fmtp(ip, 322, "bblp", code, path, waitMs = 8_000) }
                    .onFailure { Log.w(TAG, "Vorabfrage", it) }.getOrNull()?.also { fmtpCache[cacheKey] = it }
                Log.i(TAG, "fmtp: ${fmtp ?: "keine"}")
                if (fmtp == null) {
                    text(if (lightOff) "Kammerlicht ist aus –\nohne Licht sendet die Kamera kein Bild" else "Die Kamera sendet gerade kein Bild")
                    try { Thread.sleep(10_000) } catch (_: InterruptedException) { return@Thread }
                }
            }
            if (fmtp != null) main.post { if (shownKey == key) playRtsps(ip, code, path, fmtp) }
        }.start()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun playRtsps(ip: String, code: String, path: String, fmtp: String?) {
        val tun = RtspsTunnel(ip, 322, "bblp", code, fmtp) { text("Zugangscode passt nicht") }.also { tunnel = it }
        val uri = "rtsp://127.0.0.1:${tun.port}$path"
        val source = RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(10_000).createMediaSource(MediaItem.fromUri(uri))
        exo = ExoPlayer.Builder(context).build().also { p ->
            if (player is android.view.TextureView) p.setVideoTextureView(player) else p.setVideoSurfaceView(player as android.view.SurfaceView)
            p.volume = 0f
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) = Unit
                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                    if (v.width > 0 && v.height > 0) { videoAspect = v.width * v.pixelWidthHeightRatio / v.height; requestLayout() }
                }
                override fun onRenderedFirstFrame() {
                    gotFrame = true; text(null)
                    // Bild-in-Bild: erstes Bild weich einblenden (geht nur mit TextureView)
                    if (player is android.view.TextureView && player.alpha < 1f) player.animate().alpha(1f).setDuration(400).start()
                }
                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "RTSPS", error)
                    if (tunnel?.authFailed != true) text(if (lightOff) "Kammerlicht ist aus –\nohne Licht sendet die Kamera kein Bild" else "Kamera nicht erreichbar")
                    // Nach kurzer Pause erneut versuchen
                    main.postDelayed({ if (exo === p) { p.prepare(); p.play() } }, 8_000)
                }
            })
            // Messung (Protokoll alle 10 s): Bilder/s, größte Lücke zwischen zwei Bildern, verworfene Bilder
            val stats = longArrayOf(0, 0, 0, System.nanoTime(), 0) // Bilder, größte Lücke ns, verworfen, Fensterstart, letztes Bild
            val gaps = IntArray(8) // Abstände der geplanten Anzeigezeiten in Bildschirmtakten (60 Hz): 0,1,2,3,4+
            var lastPts = 0L
            val ptsGaps = IntArray(6)
            p.setVideoFrameMetadataListener { pts, releaseTimeNs, _, _ ->
                lastFrameAt = android.os.SystemClock.elapsedRealtime(); stalls = 0
                synchronized(stats) {
                    val now = System.nanoTime()
                    if (stats[4] != 0L) {
                        stats[1] = maxOf(stats[1], releaseTimeNs - stats[4])
                        gaps[((releaseTimeNs - stats[4] + 8_333_333) / 16_666_667).toInt().coerceIn(0, 7)]++
                        ptsGaps[((pts - lastPts + 8_333) / 16_667).toInt().coerceIn(0, 5)]++
                    }
                    stats[4] = releaseTimeNs; lastPts = pts; stats[0]++
                    if (now - stats[3] > 10_000_000_000L) {
                        Log.i(TAG, "Bilder: ${stats[0] / 10.0}/s, größte Lücke ${stats[1] / 1_000_000} ms, verworfen ${stats[2]}, Takte ${gaps.toList()}, Zeitstempel-Takte ${ptsGaps.toList()}, Tunnel ${tun.stats()}")
                        stats[0] = 0; stats[1] = 0; stats[2] = 0; stats[3] = now; gaps.fill(0); ptsGaps.fill(0)
                    }
                }
            }
            p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                override fun onDroppedVideoFrames(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: Int, ms: Long) { synchronized(stats) { stats[2] += n.toLong() } }
                override fun onPlaybackParametersChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, pp: androidx.media3.common.PlaybackParameters) { Log.i(TAG, "Tempo ${pp.speed}") }
                override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, a: Long, b: Long) { Log.i(TAG, "Decoder $name") }
            })
            p.setMediaSource(source); p.prepare(); p.play()
            // Verbindung steht, aber kein Bild (z. B. Kammerlicht aus): nach 8 s Hinweis statt leerem Feld
            gotFrame = false
            main.postDelayed({ if (exo === p && !gotFrame) text(if (lightOff) "Kammerlicht ist aus –\nohne Licht sendet die Kamera kein Bild" else "Die Kamera sendet gerade kein Bild") }, 8_000)
            // Die Kamera des Druckers bleibt manchmal hängen (Verbindung steht, aber keine Bilder mehr) und erholt sich
            // in derselben Sitzung nicht: nach 12 s ohne Bild neu verbinden, solange die Ansicht offen ist.
            lastFrameAt = android.os.SystemClock.elapsedRealtime()
            val key = shownKey
            watchdog?.let { main.removeCallbacks(it) }
            watchdog = object : Runnable {
                override fun run() {
                    if (exo !== p || shownKey != key) return
                    if (android.os.SystemClock.elapsedRealtime() - lastFrameAt > 12_000) {
                        Log.i(TAG, "Seit 12 s kein Bild – verbinde neu")
                        stalls++
                        // Die Kamera des P3C bleibt manchmal stehen, obwohl das Licht an ist; Licht aus/an weckt sie zuverlässig
                        val pr = printer
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (stalls >= 2 && pr != null && pr.light == true && pr.online && now - lastLightKick > 120_000) {
                            lastLightKick = now; stalls = 0
                            Log.i(TAG, "Kamera hängt – Kammerlicht kurz aus und wieder an")
                            val b = de.oettlin.smarthometv.App.instance.bambu
                            b.setLight(pr, false)
                            main.postDelayed({ b.setLight(pr, true) }, 3_000)
                        }
                        if (gotFrame) text(if (lightOff) "Kammerlicht ist aus –\nohne Licht sendet die Kamera kein Bild" else "Die Kamera sendet gerade kein Bild")
                        exo?.release(); exo = null; tunnel?.close(); tunnel = null
                        playRtsps(ip, code, path, fmtp)
                        return
                    }
                    main.postDelayed(this, 3_000)
                }
            }.also { main.postDelayed(it, 3_000) }
        }
    }

    fun release() {
        shownKey = ""
        watchdog?.let { main.removeCallbacks(it) }; watchdog = null
        jpegThread?.interrupt(); jpegThread = null
        exo?.release(); exo = null
        tunnel?.close(); tunnel = null
        image.setImageDrawable(null)
    }

    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    companion object {
        private const val TAG = "BambuKamera"
        /** Zuletzt das Licht zum Wecken geschaltet (für alle Ansichten gemeinsam, höchstens alle 2 min). */
        @Volatile private var lastLightKick = 0L
        private val fmtpCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    }
}

/**
 * Lokaler Tunnel: nimmt RTSP ohne TLS auf 127.0.0.1 an und leitet es per TLS an den Drucker weiter.
 * Er meldet sich selbst an: auf 401 (Digest) schickt er dieselbe Anfrage mit Anmeldung erneut und hängt sie
 * danach an jede Anfrage. Binäre Daten ($-Rahmen) laufen unverändert durch.
 */
class RtspsTunnel(
    private val host: String,
    private val remotePort: Int,
    private val user: String,
    private val password: String,
    /** Fehlende fmtp-Zeile für die Videospur („<pt> …“), aus [RtspProbe]. */
    private val fmtp: String?,
    private val onAuthFailed: () -> Unit,
) {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile private var closed = false
    @Volatile private var lastIn = 0L
    @Volatile private var maxGapIn = 0L
    @Volatile private var packetsIn = 0L
    @Volatile private var bytesIn = 0L
    /** Seit dem letzten Aufruf: Pakete, kB/s (bei 10 s), größte Lücke zwischen zwei Paketen vom Drucker. */
    fun stats(): String { val r = "$packetsIn Pakete, ${bytesIn / 10_240} kB/s, Lücke ${maxGapIn / 1_000_000} ms"; packetsIn = 0; bytesIn = 0; maxGapIn = 0; return r }
    @Volatile var authFailed = false
        private set
    private val open = java.util.Collections.synchronizedList(ArrayList<Socket>())

    init {
        Thread {
            while (!closed) {
                val local = runCatching { server.accept() }.getOrNull() ?: break
                open += local
                Thread { session(local) }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun session(local: Socket) {
        try {
            val raw = Socket().apply { connect(InetSocketAddress(host, remotePort), 8000) }
            val remote = MiniMqtt.insecureFactory().createSocket(raw, host, remotePort, true) as SSLSocket
            open += remote
            remote.startHandshake()
            val toServer = remote.getOutputStream()
            val toClient = local.getOutputStream()
            val pending = java.util.concurrent.ConcurrentHashMap<String, RtspMsg>()
            val retried = java.util.Collections.synchronizedSet(HashSet<String>())
            var realm = ""; var nonce = ""

            val localBase = "rtsp://127.0.0.1:$port"
            val realBase = "rtsps://$host:$remotePort"
            fun withAuth(m: RtspMsg): ByteArray {
                // Adresse des Tunnels in die echte des Druckers umschreiben (LIVE555 findet den Strom sonst nicht: 404)
                val lines = m.head.replace(localBase, realBase).split("\r\n").filter { it.isNotEmpty() && !it.startsWith("Authorization:", true) }.toMutableList()
                if (nonce.isNotEmpty()) {
                    val (method, uri) = lines[0].split(' ').let { it[0] to it[1] }
                    fun md5(x: String) = java.security.MessageDigest.getInstance("MD5").digest(x.toByteArray()).joinToString("") { "%02x".format(it) }
                    val resp = md5(md5("$user:$realm:$password") + ":$nonce:" + md5("$method:$uri"))
                    lines += "Authorization: Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$resp\""
                }
                return (lines.joinToString("\r\n") + "\r\n\r\n").toByteArray() + m.body
            }
            fun sendServer(b: ByteArray) = synchronized(toServer) { toServer.write(b); toServer.flush() }

            val up = Thread {
                try {
                    val i = DataInputStream(local.getInputStream().buffered())
                    while (true) {
                        val m = readRtspMsg(i) { frame -> sendServer(frame) } ?: break
                        m.header("CSeq")?.let { pending[it] = m }
                        sendServer(withAuth(m))
                    }
                } catch (_: Exception) {
                } finally { runCatching { remote.close() } }
            }
            up.start()
            val i = DataInputStream(remote.getInputStream().buffered())
            while (true) {
                val m = readRtspMsg(i) { frame ->
                    val now = System.nanoTime()
                    if (lastIn != 0L) maxGapIn = maxOf(maxGapIn, now - lastIn)
                    lastIn = now; packetsIn++; bytesIn += frame.size
                    synchronized(toClient) { toClient.write(frame); toClient.flush() }
                } ?: break
                val cseq = m.header("CSeq")
                if (m.firstLine.contains(" 401 ") && cseq != null) {
                    val auth = m.header("WWW-Authenticate").orEmpty()
                    realm = Regex("realm=\"([^\"]*)\"").find(auth)?.groupValues?.get(1) ?: realm
                    nonce = Regex("nonce=\"([^\"]*)\"").find(auth)?.groupValues?.get(1) ?: nonce
                    val req = pending[cseq]
                    if (req != null && retried.add(cseq)) { sendServer(withAuth(req)); continue }
                    authFailed = true; onAuthFailed()
                }
                cseq?.let { pending.remove(it) }
                var head = m.head; var body = m.body
                if (m.header("Content-Type")?.contains("sdp", true) == true) {
                    // Bambu (LIVE555) schreibt das Datum in „i=“ mit eigenem Zeilenumbruch: der Player bricht daran ab.
                    // Zeilen vereinheitlichen, leere und „i=“-Zeilen weglassen, Länge anpassen.
                    var lines = String(body).split(Regex("\r?\n|\r")).filter { it.isNotBlank() && !it.startsWith("i=") }
                    if (fmtp != null && lines.none { it.startsWith("a=fmtp:") }) {
                        val at = lines.indexOfFirst { it.startsWith("a=rtpmap:") }
                        lines = if (at >= 0) lines.take(at + 1) + "a=fmtp:$fmtp" + lines.drop(at + 1) else lines + "a=fmtp:$fmtp"
                    }
                    Log.i("BambuKamera", "SDP: " + lines.joinToString(" | "))
                    val sdp = lines.joinToString("\r\n", postfix = "\r\n")
                    body = sdp.toByteArray()
                    head = head.replace(Regex("(?im)^Content-Length:.*$"), "Content-Length: ${body.size}")
                }
                synchronized(toClient) { toClient.write((head + "\r\n\r\n").toByteArray() + body); toClient.flush() }
            }
            up.join(1000)
        } catch (e: Exception) {
            Log.w("BambuKamera", "Tunnel", e)
        } finally { runCatching { local.close() } }
    }

    fun close() {
        closed = true
        runCatching { server.close() }
        synchronized(open) { open.forEach { runCatching { it.close() } }; open.clear() }
    }
}

internal class RtspMsg(val head: String, val body: ByteArray) {
    val firstLine get() = head.substringBefore("\r\n")
    fun header(name: String) = head.split("\r\n").firstOrNull { it.startsWith("$name:", true) }?.substringAfter(':')?.trim()
}


/** Liest eine RTSP-Nachricht; binäre $-Rahmen gibt es direkt an [onFrame] weiter. null am Ende. */
internal fun readRtspMsg(i: DataInputStream, onFrame: (ByteArray) -> Unit): RtspMsg? {
    while (true) {
        val first = i.read()
        if (first < 0) return null
        if (first == '$'.code) {
            val ch = i.readUnsignedByte(); val len = i.readUnsignedShort()
            val data = ByteArray(len); i.readFully(data)
            onFrame(byteArrayOf('$'.code.toByte(), ch.toByte(), (len shr 8).toByte(), len.toByte()) + data)
            continue
        }
        val sb = StringBuilder().append(first.toChar())
        while (!sb.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) return null; sb.append(c.toChar()) }
        val head = sb.substring(0, sb.length - 4)
        val len = Regex("(?im)^Content-Length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        val body = ByteArray(len); i.readFully(body)
        return RtspMsg(head, body)
    }
}


/** Digest-Antwort für RTSP (LIVE555 ohne qop). */
internal fun rtspDigest(user: String, realm: String, password: String, nonce: String, method: String, uri: String): String {
    fun md5(x: String) = java.security.MessageDigest.getInstance("MD5").digest(x.toByteArray()).joinToString("") { "%02x".format(it) }
    val resp = md5(md5("$user:$realm:$password") + ":$nonce:" + md5("$method:$uri"))
    return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$resp\""
}

/**
 * Kurze eigene RTSP-Sitzung, um SPS/PPS (H.264) bzw. VPS/SPS/PPS (H.265) aus den ersten Videopaketen zu lesen.
 * Ergebnis ist der Inhalt einer fmtp-Zeile („96 packetization-mode=1;sprop-parameter-sets=…“).
 */
object RtspProbe {
    fun fmtp(host: String, port: Int, user: String, password: String, path: String,
             log: (String) -> Unit = {}, waitMs: Long = 12_000, range: Boolean = true): String? {
        val raw = Socket().apply { connect(InetSocketAddress(host, port), 8000) }
        val s = MiniMqtt.insecureFactory().createSocket(raw, host, port, true) as SSLSocket
        s.use { sock ->
            sock.soTimeout = 15_000
            sock.startHandshake()
            log("TLS ok (${sock.session.protocol})")
            val out = sock.getOutputStream()
            val inp = DataInputStream(sock.getInputStream().buffered())
            val base = "rtsps://$host:$port$path"
            var cseq = 1; var realm = ""; var nonce = ""; var session: String? = null
            fun request(method: String, uri: String, extra: List<String>): RtspMsg {
                repeat(2) {
                    val lines = mutableListOf("$method $uri RTSP/1.0", "CSeq: ${cseq++}", "User-Agent: SmarthomeTV")
                    lines += extra
                    session?.let { lines += "Session: $it" }
                    if (nonce.isNotEmpty()) lines += "Authorization: " + rtspDigest(user, realm, password, nonce, method, uri)
                    out.write((lines.joinToString("\r\n") + "\r\n\r\n").toByteArray()); out.flush()
                    val r = readRtspMsg(inp) {} ?: throw java.io.IOException("getrennt")
                    log("$method $uri → ${r.firstLine}" + (r.header("Session")?.let { " Session=$it" } ?: "") + (r.header("Transport")?.let { " Transport=$it" } ?: "") + (r.header("Content-Base")?.let { " Base=$it" } ?: ""))
                    if (r.firstLine.contains(" 401 ")) {
                        val a = r.header("WWW-Authenticate").orEmpty()
                        realm = Regex("realm=\"([^\"]*)\"").find(a)?.groupValues?.get(1) ?: realm
                        nonce = Regex("nonce=\"([^\"]*)\"").find(a)?.groupValues?.get(1) ?: nonce
                        return@repeat
                    }
                    if (!r.firstLine.contains(" 200 ")) throw java.io.IOException("$method: ${r.firstLine}")
                    return r
                }
                throw java.io.IOException("$method: Anmeldung abgelehnt")
            }
            val desc = request("DESCRIBE", base, listOf("Accept: application/sdp"))
            val sdp = String(desc.body).split(Regex("\r?\n|\r")).map { it.trim() }
            val mIdx = sdp.indexOfFirst { it.startsWith("m=video") }
            if (mIdx < 0) return null
            val pt = sdp[mIdx].split(' ').getOrNull(3) ?: return null
            val media = sdp.drop(mIdx + 1).takeWhile { !it.startsWith("m=") }
            val codec = media.firstOrNull { it.startsWith("a=rtpmap:$pt") }?.substringAfter(' ')?.substringBefore('/')?.uppercase() ?: "H264"
            val control = media.firstOrNull { it.startsWith("a=control:") }?.substringAfter("a=control:")
            val contentBase = desc.header("Content-Base")?.trimEnd('/') ?: base
            val track = when { control == null || control == "*" -> contentBase; control.startsWith("rtsp") -> control; else -> "$contentBase/$control" }
            val setup = request("SETUP", track, listOf("Transport: RTP/AVP/TCP;unicast;interleaved=0-1"))
            session = setup.header("Session")?.substringBefore(';')
            request("PLAY", contentBase, if (range) listOf("Range: npt=0.000-") else emptyList())
            sock.soTimeout = 5_000

            val h265 = codec.contains("265") || codec.contains("HEVC")
            var vps: ByteArray? = null; var sps: ByteArray? = null; var pps: ByteArray? = null
            fun nal(n: ByteArray) {
                if (n.isEmpty()) return
                if (h265) when ((n[0].toInt() shr 1) and 0x3F) { 32 -> vps = n; 33 -> sps = n; 34 -> pps = n }
                else when (n[0].toInt() and 0x1F) { 7 -> sps = n; 8 -> pps = n }
            }
            val end = System.currentTimeMillis() + waitMs
            val seen = java.util.TreeMap<Int, Int>(); var packets = 0; var bytes = 0L
            fun count(n: ByteArray) { if (n.isNotEmpty()) { val t = if (h265) (n[0].toInt() shr 1) and 0x3F else n[0].toInt() and 0x1F; seen[t] = (seen[t] ?: 0) + 1 } }
            try {
            while (System.currentTimeMillis() < end && (sps == null || pps == null || (h265 && vps == null))) {
                val first = try { inp.read() } catch (e: java.net.SocketTimeoutException) {
                    log("   ${(System.currentTimeMillis() - (end - waitMs)) / 1000} s: noch keine Daten, sende GET_PARAMETER")
                    out.write("GET_PARAMETER $contentBase RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\n${if (nonce.isNotEmpty()) "Authorization: " + rtspDigest(user, realm, password, nonce, "GET_PARAMETER", contentBase) + "\r\n" else ""}\r\n".toByteArray()); out.flush()
                    continue
                }
                if (first < 0) { log("Verbindung vom Drucker beendet"); break }
                if (first != '$'.code) { readRtspMsg(inp) {}?.let { log("Nachricht während Strom: ${it.firstLine}") } ; continue }
                val ch = inp.readUnsignedByte(); val len = inp.readUnsignedShort()
                val pkt = ByteArray(len); inp.readFully(pkt)
                packets++; bytes += len
                if (ch == 0 && len > 12) { val cc = pkt[0].toInt() and 0x0F; val o = 12 + cc * 4; if (o < len) {
                    val b0 = pkt[o].toInt()
                    if (!h265 && (b0 and 0x1F) == 28 && o + 1 < len) seen[100 + (pkt[o + 1].toInt() and 0x1F)] = (seen[100 + (pkt[o + 1].toInt() and 0x1F)] ?: 0) + 1 else count(pkt.copyOfRange(o, minOf(len, o + 2)))
                } }
                if (ch != 0 || len < 13) continue
                val cc = pkt[0].toInt() and 0x0F
                var off = 12 + cc * 4
                if (pkt[0].toInt() and 0x10 != 0 && off + 4 <= len) off += 4 + 4 * (((pkt[off + 2].toInt() and 0xFF) shl 8) or (pkt[off + 3].toInt() and 0xFF))
                if (off >= len) continue
                val pl = pkt.copyOfRange(off, len)
                if (h265) {
                    when ((pl[0].toInt() shr 1) and 0x3F) {
                        48 -> { var o = 2; while (o + 2 <= pl.size) { val n = ((pl[o].toInt() and 0xFF) shl 8) or (pl[o + 1].toInt() and 0xFF); o += 2; if (o + n > pl.size) break; nal(pl.copyOfRange(o, o + n)); o += n } }
                        49 -> Unit
                        else -> nal(pl)
                    }
                } else {
                    when (pl[0].toInt() and 0x1F) {
                        24 -> { var o = 1; while (o + 2 <= pl.size) { val n = ((pl[o].toInt() and 0xFF) shl 8) or (pl[o + 1].toInt() and 0xFF); o += 2; if (o + n > pl.size) break; nal(pl.copyOfRange(o, o + n)); o += n } }
                        28 -> Unit
                        else -> nal(pl)
                    }
                }
            }
            } catch (e: java.net.SocketTimeoutException) { log("Timeout: 5 s keine Daten ($packets Pakete)") }
            log("Strom: $packets Pakete, $bytes Bytes, NAL-Typen ${seen.entries.joinToString { (k, v) -> (if (k >= 100) "FU-A(${k - 100})" else "$k") + "×$v" }}")
            runCatching { out.write("TEARDOWN $contentBase RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\n\r\n".toByteArray()); out.flush() }
            fun b64(b: ByteArray?) = b?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
            Log.i("BambuKamera", "Vorabfrage: $codec pt=$pt sps=${sps?.size} pps=${pps?.size} vps=${vps?.size}")
            if (sps == null || pps == null) return null
            return if (h265) "$pt sprop-vps=${b64(vps)};sprop-sps=${b64(sps)};sprop-pps=${b64(pps)}"
            else "$pt packetization-mode=1;sprop-parameter-sets=${b64(sps)},${b64(pps)}"
        }
    }
}

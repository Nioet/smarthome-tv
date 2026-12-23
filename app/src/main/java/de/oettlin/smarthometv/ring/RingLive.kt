package de.oettlin.smarthometv.ring

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import de.oettlin.smarthometv.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** WebRTC-Grundlage, erst beim ersten Livebild geladen. */
internal object RingRtc {
    val egl: EglBase by lazy { EglBase.create() }
    val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(App.instance).createInitializationOptions())
        PeerConnectionFactory.builder().setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
    }
}

/** Bildfläche fürs Livebild; [whole] zeigt das ganze Bild auf der Fläche, sonst wird passend zugeschnitten. TextureView, weil Philips eine SurfaceView über anderen Apps nicht anzeigt. */
class RingVideoView(context: Context, private val whole: Boolean = false) : TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
    private val renderer = EglRenderer("ring")
    private var open = false
    @Volatile var onFirstFrame: (() -> Unit)? = null

    init {
        isOpaque = false   // bis zum ersten Bild scheint das Standbild durch
        surfaceTextureListener = this
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!open) { open = true; renderer.init(RingRtc.egl.eglBaseContext, EglBase.CONFIG_RGBA, GlRectDrawer()); surfaceTexture?.let { renderer.createEglSurface(it) } }
    }

    override fun onDetachedFromWindow() {
        if (open) { open = false; renderer.release() }
        super.onDetachedFromWindow()
    }

    override fun onFrame(f: VideoFrame) { onFirstFrame?.let { Log.i("RingLive", "Erstes Bild ${f.rotatedWidth}×${f.rotatedHeight}"); onFirstFrame = null; it() }; renderer.onFrame(f) }
    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { renderer.setLayoutAspectRatio(if (whole) 0f else w / h.toFloat()); if (open) renderer.createEglSurface(s) }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { renderer.setLayoutAspectRatio(if (whole) 0f else w / h.toFloat()) }
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        val done = java.util.concurrent.CountDownLatch(1)
        renderer.releaseEglSurface { done.countDown() }
        runCatching { done.await(500, TimeUnit.MILLISECONDS) }
        return true
    }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
}

/**
 * Ein Livebild. Der Fernseher sendet nie Ton oder Bild (nur Empfang). Endet von selbst nach [maxMs], das schont den Akku der Klingel.
 * [status] kommt auf dem Hauptthread: Text zum Anzeigen, null = Bild läuft.
 */
class RingLive(private val app: App, private val dev: RingDevice, private val sink: RingVideoView, private val maxMs: Long, private val status: (String?, Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val dialog = UUID.randomUUID().toString()
    private val ended = AtomicBoolean(false)
    /**
     * Alles zur Verbindung läuft nacheinander auf diesem einen Thread. Keine Sperre: WebRTC-Aufrufe warten auf dessen
     * eigenen Thread, und der wartete in einem Rückruf auf die Sperre, beide blockierten sich.
     */
    private val work = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var session: String? = null
    private var socket: WebSocket? = null
    private var pc: PeerConnection? = null
    private var video: VideoTrack? = null
    private var audio: AudioTrack? = null
    private var offerSent = false
    private var answered = false
    private val outIce = ArrayList<IceCandidate>()
    private val inIce = ArrayList<IceCandidate>()
    private var job: Job? = null
    @Volatile private var sound = false

    fun start() {
        say("Verbinde …")
        sink.onFirstFrame = { say(null) }
        job = app.scope.launch(Dispatchers.IO) {
            try {
                val ticket = app.ring.ticket()
                if (ended.get()) return@launch
                val url = "https://api.prod.signalling.ring.devices.a2z.com/ws?api_version=4.0&auth_type=ring_solutions&client_id=ring_site-${UUID.randomUUID()}&token=$ticket"
                guarded { socket = http.newWebSocket(Request.Builder().url(url).header("User-Agent", RingController.AGENT).build(), listener) }
                val until = System.currentTimeMillis() + maxMs
                while (System.currentTimeMillis() < until) { delay(5_000); guarded { inSession("ping") } }
                end("Livebild beendet")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Livebild: ${e.message}")
                end(e.message ?: "Kein Livebild")
            }
        }
        main.postDelayed({ if (sink.onFirstFrame != null) end("Kein Bild von der Klingel") }, 25_000)
    }

    fun setSound(on: Boolean) { sound = on; guarded { audio?.setEnabled(on) } }

    fun stop() = end(null)

    private fun say(text: String?, over: Boolean = false) { main.post { if (over || !ended.get()) status(text, over) } }

    private fun end(why: String?) {
        if (!ended.compareAndSet(false, true)) return
        sink.onFirstFrame = null
        if (why != null) say(why, over = true)
        job?.cancel()
        work.execute {
            runCatching { session?.let { s -> socket?.send(message("close", JSONObject().put("doorbot_id", dev.id).put("session_id", s).put("reason", JSONObject().put("code", 0).put("text", "")))) } }
            runCatching { socket?.close(1000, null) }
            runCatching { video?.removeSink(sink) }
            runCatching { pc?.dispose() }
            pc = null; video = null; audio = null; socket = null
        }
        work.shutdown()
    }

    // ------------------------------------------------------------ Signalisierung

    private fun message(method: String, body: JSONObject) = JSONObject().put("method", method).put("dialog_id", dialog).put("body", body).toString()
    private fun inSession(method: String, extra: JSONObject = JSONObject()) { session?.let { socket?.send(message(method, extra.put("doorbot_id", dev.id).put("session_id", it))) } }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = guarded { connect() }
        override fun onMessage(webSocket: WebSocket, text: String) = guarded { handle(JSONObject(text)) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { Log.w(TAG, "Livebild: ${t.javaClass.simpleName} ${response?.code ?: ""}"); end("Verbindung zur Klingel unterbrochen") }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end("Livebild beendet")
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); end("Livebild beendet") }
    }

    private fun guarded(f: () -> Unit) {
        // Nach dem Ende nimmt der Thread nichts mehr an
        runCatching { work.execute { if (!ended.get()) try { f() } catch (e: Exception) { Log.w(TAG, "Livebild", e); end("Livebild nicht möglich") } } }
    }

    private fun handle(m: JSONObject) {
        val body = m.optJSONObject("body") ?: return
        if (body.optLong("doorbot_id") != dev.id) return
        val sid = body.optString("session_id")
        val method = m.optString("method")
        if (session == null && method in setOf("session_created", "session_started") && sid.isNotBlank()) session = sid
        if (sid.isNotBlank() && sid != session) return
        when (method) {
            "sdp" -> pc?.setRemoteDescription(object : Sdp("Antwort") {
                override fun onSetSuccess() = guarded {
                    answered = true
                    inIce.forEach { pc?.addIceCandidate(it) }; inIce.clear()
                    // Ohne activate_session endet das Bild nach 70 Sekunden
                    inSession("activate_session")
                    inSession("stream_options", JSONObject().put("audio_enabled", true).put("video_enabled", true))
                }
            }, SessionDescription(SessionDescription.Type.ANSWER, body.getString("sdp")))
            "ice" -> IceCandidate("${body.optInt("mlineindex")}", body.optInt("mlineindex"), body.optString("ice")).let { if (answered) pc?.addIceCandidate(it) else inIce += it }
            "ping" -> inSession("pong")
            "close" -> end(when (body.optJSONObject("reason")?.optInt("code")) { 5 -> "Ring lehnt das Livebild ab"; else -> "Livebild beendet" })
        }
    }

    // ------------------------------------------------------------ WebRTC

    private fun connect() {
        val p = peer(object : Peer() {
            override fun onIceCandidate(c: IceCandidate) = guarded { if (offerSent) sendIce(c) else outIce += c }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { if (s == PeerConnection.PeerConnectionState.FAILED) end("Verbindung zur Klingel fehlgeschlagen") }
            override fun onTrack(t: RtpTransceiver) = guarded {
                when (val track = t.receiver.track()) {
                    is VideoTrack -> { video = track; track.addSink(sink) }
                    is AudioTrack -> { audio = track; track.setEnabled(sound) }
                    else -> Unit
                }
            }
        }) ?: run { end("Livebild nicht möglich"); return }
        pc = p
        offer(p) { sdp -> guarded {
            socket?.send(message("live_view", JSONObject().put("doorbot_id", dev.id).put("sdp", sdp)
                .put("stream_options", JSONObject().put("audio_enabled", true).put("video_enabled", true))))
            offerSent = true
            outIce.forEach { sendIce(it) }; outIce.clear()
        } }
    }

    private fun sendIce(c: IceCandidate) { socket?.send(message("ice", JSONObject().put("doorbot_id", dev.id).put("ice", c.sdp).put("mlineindex", c.sdpMLineIndex))) }

    open class Sdp(private val what: String) : SdpObserver {
        override fun onCreateSuccess(d: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(e: String?) { Log.w(TAG, "$what: $e") }
        override fun onSetFailure(e: String?) { Log.w(TAG, "$what: $e") }
    }

    open class Peer : PeerConnection.Observer {
        override fun onSignalingChange(s: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(b: Boolean) = Unit
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidate(c: IceCandidate) = Unit
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) = Unit
        override fun onAddStream(s: MediaStream) = Unit
        override fun onRemoveStream(s: MediaStream) = Unit
        override fun onDataChannel(c: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) = Unit
    }

    companion object {
        private const val TAG = "RingLive"
        private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
        private val servers = listOf("stun:stun.kinesisvideo.us-east-1.amazonaws.com:443", "stun:stun.kinesisvideo.us-east-2.amazonaws.com:443", "stun:stun.l.google.com:19302")

        internal fun peer(o: PeerConnection.Observer): PeerConnection? {
            val c = PeerConnection.RTCConfiguration(servers.map { PeerConnection.IceServer.builder(it).createIceServer() })
            c.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            return RingRtc.factory.createPeerConnection(c, o)
        }

        /** Angebot nur zum Empfangen, damit der Fernseher nie ein Mikrofon öffnet. */
        internal fun offer(p: PeerConnection, ready: (String) -> Unit) {
            val only = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, only)
            p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, only)
            p.createOffer(object : Sdp("Angebot") {
                override fun onCreateSuccess(d: SessionDescription) = p.setLocalDescription(object : Sdp("Angebot") { override fun onSetSuccess() = ready(d.description) }, d)
            }, MediaConstraints())
        }
    }
}

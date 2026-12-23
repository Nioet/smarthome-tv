package de.oettlin.smarthometv.ring

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.overlay.Island
import kotlinx.coroutines.launch

/** Es klingelt: Name der Tür und bei Klingeln mit Kamera 40 s lang das Livebild in der Ecke, über jeder App. */
object RingOverlay {
    private const val SHOW_MS = 40_000L
    private val main = Handler(Looper.getMainLooper())
    private var live: RingLive? = null
    private var turn = 0

    /** [demo]: nur die Anzeige, ohne Ring. [force]: ausdrücklich verlangt, also auch in Ruhezeit und Kino-Modus. */
    fun show(app: App, d: RingDevice, uuid: String?, demo: Boolean = false, force: Boolean = false) = main.post {
        if (!force && !Island.doorAllowed(app)) { android.util.Log.i("Ring", "Keine Meldung: Kino-Modus, Ruhezeit oder Türklingel abgeschaltet"); return@post }
        close()
        val mine = ++turn
        Island.showDoor("Es klingelt: ${d.name}", SHOW_MS)
        if (d.camera) {
            fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), app.resources.displayMetrics).toInt()
            val w = dp(Island.cardWidthDp(app))
            val h = (w / d.aspect).toInt()
            val root = FrameLayout(app).apply { setBackgroundColor(Color.BLACK) }
            val still = ImageView(app).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            val video = RingVideoView(app, whole = d.intercom)
            val label = TextView(app).apply { setTextColor(Color.WHITE); textSize = 12f; setPadding(dp(8), dp(3), dp(8), dp(3)); setBackgroundColor(Color.argb(140, 0, 0, 0)); text = "Verbinde …" }
            root.addView(still, FrameLayout.LayoutParams(w, h)); root.addView(video, FrameLayout.LayoutParams(w, h))
            root.addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
            Island.setDoorCard(root)
            if (demo) testPicture(video, label) else {
                if (uuid != null) app.scope.launch { app.ring.snapshot(d, uuid)?.let { b: Bitmap -> main.post { if (turn == mine) still.setImageBitmap(b) } } }
                live = RingLive(app, d, video, SHOW_MS + 5_000) { text, _ -> label.visibility = if (text == null) View.GONE else View.VISIBLE; label.text = text ?: "" }.also { it.start() }
            }
        }
        main.postDelayed({ if (turn == mine) close() }, SHOW_MS)
    }

    /** Bewegtes Testbild durch dieselbe Bildfläche wie das Livebild. */
    private fun testPicture(video: RingVideoView, label: TextView) = Thread {
        video.onFirstFrame = { main.post { label.text = "Testbild" } }
        runCatching {
            RingRtc.factory   // lädt die Bibliothek
            repeat(100) { n ->
                val b = org.webrtc.JavaI420Buffer.allocate(320, 180)
                for (y in 0 until 180) for (x in 0 until 320) b.dataY.put(y * b.strideY + x, ((x + n * 6) % 256).toByte())
                for (y in 0 until 90) for (x in 0 until 160) { b.dataU.put(y * b.strideU + x, (x * 255 / 160).toByte()); b.dataV.put(y * b.strideV + x, (y * 255 / 90).toByte()) }
                val f = org.webrtc.VideoFrame(b, 0, System.nanoTime())
                video.onFrame(f); f.release()
                Thread.sleep(100)
            }
        }.onFailure { android.util.Log.w("Ring", "Testbild", it) }
    }.start()

    fun close() {
        turn++
        live?.stop(); live = null
        Island.setDoorCard(null)
    }
}

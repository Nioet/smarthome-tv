package de.oettlin.smarthometv.bambu

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.oettlin.smarthometv.App
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Bild-in-Bild über anderen Apps (z. B. beim Filmschauen): Kamera des Druckers, Fortschritt und Restzeit in einer Ecke.
 *  - „print“: während eines Drucks immer sichtbar.
 *  - „interval“: alle N Minuten für 20 s.
 *  - In beiden Fällen kurz, wenn ein Druck fertig wird oder fehlschlägt.
 * Solange Smarthome TV selbst vorne ist, bleibt es aus. Braucht das Recht „über anderen Apps einblenden“.
 */
object PrinterOverlay {
    private const val TAG = "BambuPiP"
    private const val SHORT_MS = 20_000L
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var view: android.view.View? = null
    private var camera: BambuCameraView? = null
    private var title: TextView? = null
    private var status: TextView? = null
    private var bar: ProgressBar? = null
    private var shownSerial: String? = null
    @Volatile private var until = 0L
    @Volatile private var forceUntil = 0L
    @Volatile var appInFront = false
        set(v) { field = v; de.oettlin.smarthometv.overlay.Island.appInFront = v; tick(App.instance) }

    fun apply(app: App) {
        job?.cancel(); job = null
        main.post { hide() }   // neu aufbauen (Ecke, Kamera an/aus)
        if (!app.prefs.bambuEnabled || app.prefs.bambuPip == "off") return
        job = app.scope.launch {
            var lastShort = System.currentTimeMillis()
            var lastStates = app.bambu.state.value.printers.associate { it.serial to it.gcodeState }
            while (true) {
                val printers = app.bambu.state.value.printers
                // Ende eines Drucks: kurz zeigen
                printers.forEach { p ->
                    val before = lastStates[p.serial]
                    if (before != null && before != p.gcodeState && (p.finished || p.gcodeState == "FAILED")) until = System.currentTimeMillis() + 30_000
                }
                lastStates = printers.associate { it.serial to it.gcodeState }
                if (app.prefs.bambuPip == "interval" && printers.any { it.active } &&
                    System.currentTimeMillis() - lastShort > app.prefs.bambuPipEvery * 60_000L) {
                    lastShort = System.currentTimeMillis(); until = lastShort + SHORT_MS
                }
                tick(app)
                delay(2_000)
            }
        }
    }

    /**
     * Schalter von außen (Taste, Best Seat): Kino-Modus. Aus = alle Einblendungen aus (Bild-in-Bild, Balken, Mitteilungen),
     * an = wieder an; war das Bild-in-Bild in den Einstellungen aus, kommt der zuletzt gewählte Modus zurück.
     */
    fun toggle(app: App, on: Boolean? = null): Boolean {
        val p = app.prefs
        val turnOn = on ?: !p.islandOn
        p.islandOn = turnOn
        if (!turnOn) stopPreview()
        if (turnOn && p.bambuPip == "off") p.bambuPip = p.bambuPipLast
        apply(app)
        de.oettlin.smarthometv.overlay.Island.apply(app)
        app.contentResolver.notifyChange(android.net.Uri.parse("content://de.oettlin.smarthometv.summary/pip"), null)
        return turnOn
    }

    fun modeText(app: App): String = if (!app.prefs.islandOn) "Aus (Kino-Modus)" else when (app.prefs.bambuPip) {
        "print" -> "Während des Drucks"; "interval" -> "Alle ${app.prefs.bambuPipEvery} Minuten kurz"; else -> "Nur Mitteilungen"
    }

    /** Räumt die laufende Vorschau auf (Licht wieder aus); null, wenn keine läuft. Nur auf dem Hauptthread. */
    private var endPreview: Runnable? = null

    /** Zum Ausprobieren aus den Einstellungen: 20 s zeigen (auch wenn die App vorne ist). */
    fun preview(app: App) {
        stopPreview()
        forceUntil = System.currentTimeMillis() + SHORT_MS
        de.oettlin.smarthometv.overlay.Island.forceUntil = forceUntil
        // Wie die Detailansicht: für die Vorschau das Kammerlicht einschalten (ohne Licht kein Bild) und danach wieder aus
        val p = pick(app)
        val turnedOn = p != null && p.light == false && p.ip != null && app.prefs.bambuPipCamera
        if (turnedOn) app.bambu.setLight(p!!, true)
        tick(app)
        val end = Runnable {
            endPreview = null
            tick(app)
            // Unabhängig vom gemeldeten Zustand ausschalten: im Leerlauf meldet der Drucker das Licht nur selten
            if (turnedOn) app.bambu.state.value.printers.firstOrNull { it.serial == p!!.serial }?.let { app.bambu.setLight(it, false) }
        }
        endPreview = end
        main.postDelayed(end, SHORT_MS + 500)
    }

    /** Vorschau sofort beenden, sonst hielte sie das Bild trotz Kino-Modus noch bis zu 20 s fest. */
    private fun stopPreview() {
        forceUntil = 0; until = 0
        de.oettlin.smarthometv.overlay.Island.forceUntil = 0
        endPreview?.let { main.removeCallbacks(it); it.run() }
    }

    private fun tick(app: App) {
        val printers = app.bambu.state.value.printers
        val now = System.currentTimeMillis()
        val normal = app.prefs.islandOn && app.prefs.bambuEnabled && app.prefs.bambuPip != "off" && !appInFront &&
            (now < until || (app.prefs.bambuPip == "print" && printers.any { it.active }))
        val want = Settings.canDrawOverlays(app) && printers.isNotEmpty() && (now < forceUntil || normal)
        main.post { if (want) show(app) else hide() }
    }

    private fun pick(app: App): BambuPrinter? = app.bambu.state.value.printers.let { l ->
        l.firstOrNull { it.active } ?: l.firstOrNull { it.finished || it.failed } ?: l.firstOrNull()
    }

    private fun show(app: App) {
        val p = pick(app) ?: return
        if (!Settings.canDrawOverlays(app)) return
        val ctx: Context = app
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()
        val wm = ctx.getSystemService(WindowManager::class.java)
        val isNew = view == null
        if (view == null) {
            // Text und Fortschritt liegen über dem Video (unten auf einem dunklen Verlauf); ohne Kamera nur die Leiste
            val root = android.widget.FrameLayout(ctx).apply {
                setBackgroundColor(Color.argb(248, 20, 21, 26))   // Ecken rundet die gemeinsame Kachel (Island)
            }
            val cam = BambuCameraView(ctx, overlay = true)
            // Bambu-Kamera 1680×1080; Grundgröße 352 dp breit (gut ein Drittel des Bildschirms), davon bambuPipSize %
            val w = 352 * app.prefs.bambuPipSize.coerceIn(30, 150) / 100
            root.addView(cam, android.widget.FrameLayout.LayoutParams(dp(w), dp(w * 1080 / 1680)))
            val info = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(Color.argb(200, 0, 0, 0), Color.argb(120, 0, 0, 0), Color.TRANSPARENT))
                setPadding(0, dp(14), 0, 0)
            }
            val t = TextView(ctx)
            val s = TextView(ctx).apply {
                setTextColor(Color.WHITE); textSize = 13f; setPadding(dp(10), 0, dp(10), dp(5)); maxLines = 2
                setShadowLayer(dp(3).toFloat(), 0f, 0f, Color.BLACK)
            }
            val b = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
            }
            info.addView(s)
            info.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)))
            root.addView(info, android.widget.FrameLayout.LayoutParams(dp(w), android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            val corner = app.prefs.bambuPipCorner
            // Fenster, Ecke und Kino-Modus regelt die Island (dort auch Balken und Mitteilungen)
            de.oettlin.smarthometv.overlay.Island.setCard(root)
            view = root; camera = cam; title = t; status = s; bar = b
        }
        // Kamera nur, wenn gewünscht und im selben Netz
        val withCam = app.prefs.bambuPipCamera && p.ip != null
        camera?.visibility = if (withCam) View.VISIBLE else View.GONE
        // Neu eingeblendet: erst hereingleiten lassen, dann die Kamera starten (ihr Start würde die Bewegung stocken lassen)
        if (!withCam) camera?.release()
        else if (isNew) { val c = camera; main.postDelayed({ if (c != null && camera === c) c.show(p) }, 450) }
        else camera?.show(p)
        shownSerial = p.serial
        // Kompakt: beim Drucken nur Fortschritt und Restzeit („42 % · 1:05“), pausiert mit Hinweis, sonst der Zustand
        status?.text = when {
            p.printing -> listOfNotNull("${p.percent ?: 0} %", bambuRemaining(p.remainingMin)).joinToString(" · ")
            p.active -> listOfNotNull(bambuStateName(p), "${p.percent ?: 0} %", bambuRemaining(p.remainingMin)).joinToString(" · ")
            else -> de.oettlin.smarthometv.ui.bambuStatus(p)
        }
        bar?.setProgress(p.percent ?: 0, true)
        bar?.visibility = if (p.active || p.finished) View.VISIBLE else View.GONE
    }

    private fun hide() {
        val v = view ?: return
        de.oettlin.smarthometv.overlay.Island.setCard(null)
        // Das letzte Bild bleibt stehen, während die Kachel hinausgleitet; erst danach die Kamera schließen
        camera?.let { c -> main.postDelayed({ c.release() }, 450) }
        view = null; camera = null; title = null; status = null; bar = null; shownSerial = null
    }
}

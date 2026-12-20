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
        set(v) { field = v; tick(App.instance) }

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

    /** Schalter von außen (Best Seat): aus ↔ zuletzt gewählter Modus. Gibt den neuen Zustand zurück. */
    fun toggle(app: App, on: Boolean? = null): Boolean {
        val p = app.prefs
        val turnOn = on ?: (p.bambuPip == "off")
        if (turnOn) { if (p.bambuPip == "off") p.bambuPip = p.bambuPipLast }
        else { if (p.bambuPip != "off") p.bambuPipLast = p.bambuPip; p.bambuPip = "off" }
        apply(app)
        app.contentResolver.notifyChange(android.net.Uri.parse("content://de.oettlin.smarthometv.summary/pip"), null)
        return turnOn
    }

    fun modeText(app: App): String = when (app.prefs.bambuPip) {
        "print" -> "Während des Drucks"; "interval" -> "Alle ${app.prefs.bambuPipEvery} Minuten kurz"; else -> "Aus"
    }

    /** Zum Ausprobieren aus den Einstellungen: 20 s zeigen (auch wenn die App vorne ist). */
    fun preview(app: App) {
        forceUntil = System.currentTimeMillis() + SHORT_MS
        // Wie die Detailansicht: für die Vorschau das Kammerlicht einschalten (ohne Licht kein Bild) und danach wieder aus
        val p = pick(app)
        val turnedOn = p != null && p.light == false && p.ip != null && app.prefs.bambuPipCamera
        if (turnedOn) app.bambu.setLight(p!!, true)
        tick(app)
        main.postDelayed({
            tick(app)
            // Unabhängig vom gemeldeten Zustand ausschalten: im Leerlauf meldet der Drucker das Licht nur selten
            if (turnedOn) app.bambu.state.value.printers.firstOrNull { it.serial == p!!.serial }?.let { app.bambu.setLight(it, false) }
        }, SHORT_MS + 500)
    }

    private fun tick(app: App) {
        val printers = app.bambu.state.value.printers
        val now = System.currentTimeMillis()
        val normal = app.prefs.bambuEnabled && app.prefs.bambuPip != "off" && !appInFront &&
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
        if (view == null) {
            // Text und Fortschritt liegen über dem Video (unten auf einem dunklen Verlauf); ohne Kamera nur die Leiste
            val root = android.widget.FrameLayout(ctx).apply {
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.argb(248, 20, 21, 26)) }
                clipToOutline = true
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
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Ohne FLAG_NOT_TOUCHABLE: damit begrenzt Android 12+ fremde Overlays auf 80 % Deckkraft (durchscheinend).
                // Tasten gehen wegen NOT_FOCUSABLE weiter an die App darunter, Berührungen außerhalb wegen NOT_TOUCH_MODAL.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                // 0 oben links, 1 oben rechts, 2 unten links, 3 unten rechts, 4 links mittig, 5 rechts mittig
                gravity = when (corner) { 4 -> Gravity.CENTER_VERTICAL or Gravity.START; 5 -> Gravity.CENTER_VERTICAL or Gravity.END
                    else -> (if (corner < 2) Gravity.TOP else Gravity.BOTTOM) or (if (corner % 2 == 0) Gravity.START else Gravity.END) }
                x = dp(16); y = if (corner >= 4) 0 else dp(16)
            }
            try { wm.addView(root, lp) } catch (e: Exception) { Log.w(TAG, "Einblenden", e); return }
            view = root; camera = cam; title = t; status = s; bar = b
        }
        // Kamera nur, wenn gewünscht und im selben Netz
        val withCam = app.prefs.bambuPipCamera && p.ip != null
        camera?.visibility = if (withCam) View.VISIBLE else View.GONE
        if (withCam) camera?.show(p) else camera?.release()
        shownSerial = p.serial
        // Kompakt: beim Drucken nur Fortschritt und Restzeit („42 % · 1:05“), pausiert mit Hinweis, sonst der Zustand
        status?.text = when {
            p.printing -> listOfNotNull("${p.percent ?: 0} %", bambuRemaining(p.remainingMin)).joinToString(" · ")
            p.active -> listOfNotNull(bambuStateName(p), "${p.percent ?: 0} %", bambuRemaining(p.remainingMin)).joinToString(" · ")
            else -> de.oettlin.smarthometv.ui.bambuStatus(p)
        }
        bar?.progress = p.percent ?: 0
        bar?.visibility = if (p.active || p.finished) View.VISIBLE else View.GONE
    }

    private fun hide() {
        val v = view ?: return
        camera?.release()
        runCatching { App.instance.getSystemService(WindowManager::class.java).removeView(v) }
        view = null; camera = null; title = null; status = null; bar = null; shownSerial = null
    }
}

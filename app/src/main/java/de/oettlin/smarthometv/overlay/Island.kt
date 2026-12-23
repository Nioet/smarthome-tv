package de.oettlin.smarthometv.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.PathInterpolator
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import de.oettlin.smarthometv.App
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Einblendungen über anderen Apps, wie eine „Dynamic Island“ in einer Ecke des Bildschirms:
 *  - oben das Bild-in-Bild des Druckers (kommt von [de.oettlin.smarthometv.bambu.PrinterOverlay]),
 *  - darunter kleine Live-Balken (Spül-/Waschmaschine, Hausakku), solange etwas läuft,
 *  - darunter kurze Mitteilungen (6 s), z. B. „Kaffeemaschine spült“, „Waschmaschine fertig“.
 * Alles in einem Fenster, damit nichts übereinanderliegt. Aus, solange Smarthome TV vorne ist, im Kino-Modus
 * (Hauptschalter, auch per Taste/Best Seat) und – nur Mitteilungen – nachts in der Ruhezeit.
 */
object Island {
    private const val TAG = "Island"
    const val TOAST_MS = 6_000L
    private val main = Handler(Looper.getMainLooper())

    /** Arten zum Abschalten (Prefs.islandOff). */
    object Kind {
        const val BAMBU = "bambu"            // Mitteilungen des Druckers
        const val APPLIANCE_BAR = "appl_bar"  // Balken Spül-/Waschmaschine …
        const val APPLIANCE = "appl"          // fertig / bitte prüfen
        const val COFFEE = "coffee"
        const val PRICE = "price"
        const val SOLAR = "solar"
        const val BATTERY_BAR = "batt_bar"
        const val BATTERY = "batt"
        const val ALERTS = "alerts"
        const val DOOR = "door"
        val ALL = listOf(DOOR, BAMBU, APPLIANCE_BAR, APPLIANCE, COFFEE, PRICE, SOLAR, BATTERY_BAR, BATTERY, ALERTS)
        fun title(k: String) = when (k) {
            DOOR -> "Türklingel (Ring)"; BAMBU -> "3D-Drucker"; APPLIANCE_BAR -> "Balken: Spül- und Waschmaschine"; APPLIANCE -> "Spül- und Waschmaschine fertig"
            COFFEE -> "Kaffeemaschine"; PRICE -> "Strom gerade günstig (Tibber)"; SOLAR -> "Solar-Überschuss"
            BATTERY_BAR -> "Balken: Hausakku bei hoher Last"; BATTERY -> "Hausakku voll / fast leer"; ALERTS -> "Störungen (offline, Wassertank …)"
            else -> k
        }
    }

    data class Bar(val key: String, val icon: String, val text: String, val progress: Int?)

    private var window: View? = null
    private var cardSlot: android.widget.FrameLayout? = null
    private var barBox: LinearLayout? = null
    private var toastBox: LinearLayout? = null
    private var card: View? = null
    /** Türklingel: hat Vorrang vor dem Bild des Druckers. */
    private var doorCard: View? = null
    private var doorUntil = 0L
    private val bars = LinkedHashMap<String, Bar>()
    private val toasts = ArrayList<Triple<String, String, Long>>()   // Symbol, Text, bis wann
    private var job: Job? = null
    private var shownCorner = -1

    /** Vorschau aus den Einstellungen: auch zeigen, wenn die App vorne ist. */
    @Volatile var forceUntil = 0L
    /** Bildschirm zuletzt eingeschaltet: bis Home Connect frisch geladen hat, keine (veralteten) Gerätebalken. */
    @Volatile var wokeAt = 0L
    @Volatile var appInFront = false
        set(v) { field = v; main.post { render() } }

    // ------------------------------------------------------------------ Regeln

    fun enabled(app: App) = app.prefs.islandOn
    fun kindOn(app: App, k: String) = enabled(app) && k !in app.prefs.islandOff
    private fun quietNow(app: App): Boolean {
        if (!app.prefs.islandQuiet) return false
        val h = java.time.LocalTime.now().hour
        return h >= 23 || h < 7
    }

    /** Kurze Mitteilung (6 s). Ignoriert, wenn die Art aus ist oder Ruhezeit. */
    fun toast(app: App, kind: String, text: String, force: Boolean = false, icon: String = kind) {
        if (!force && (!kindOn(app, kind) || quietNow(app))) { Log.i(TAG, "still: $text"); return }
        Log.i(TAG, "Mitteilung: $text")
        main.post {
            toasts.removeAll { it.second == text && it.first == icon }
            toasts += Triple(icon, text, System.currentTimeMillis() + TOAST_MS)
            while (toasts.size > 3) toasts.removeAt(0)
            render()
            main.postDelayed({ render() }, TOAST_MS + 100)
        }
    }

    /** Vom Bild-in-Bild: Karte setzen oder entfernen (null). */
    fun setCard(v: View?) = main.post { card = v; render() }

    /** Klingeln zeigen? Kino-Modus, abgeschaltete Art und Ruhezeit gelten auch hier. */
    fun doorAllowed(app: App) = kindOn(app, Kind.DOOR) && !quietNow(app)

    /** Klingeln: auch zeigen, wenn Smarthome TV selbst vorne ist. */
    fun showDoor(text: String, ms: Long) = main.post {
        doorUntil = System.currentTimeMillis() + ms
        bars["ring"] = Bar("ring", "bell", text, null); render()
        main.postDelayed({ if (System.currentTimeMillis() >= doorUntil) { bars.remove("ring"); render() } }, ms + 50)
    }
    fun setDoorCard(v: View?) = main.post { doorCard = v; if (v == null) { doorUntil = 0; bars.remove("ring") }; render() }

    fun cardWidthDp(app: App) = 352 * app.prefs.bambuPipSize.coerceIn(30, 150) / 100

    // ------------------------------------------------------------------ Beobachten

    fun apply(app: App) {
        job?.cancel()
        main.post { render() }
        job = app.scope.launch {
            val w = Watch(app)
            while (true) {
                runCatching { w.tick() }.onFailure { Log.w(TAG, "Prüfen", it) }
                val b = w.bars
                // Beispiele (test/demo) bleiben, bis sie selbst ablaufen
                main.post { bars.keys.retainAll { it.startsWith("test") || it.startsWith("demo") || it == "ring" }; b.forEach { bars[it.key] = it }; render() }
                delay(3_000)
            }
        }
    }

    /** Merkt sich den letzten Stand und meldet Wechsel. Der erste Durchlauf meldet nichts. */
    private class Watch(val app: App) {
        var first = true
        var bars: List<Bar> = emptyList()
        val hcOp = HashMap<String, String?>()
        val hcFinished = HashMap<String, Boolean>()
        val hcConnected = HashMap<String, Boolean>()
        var coffeeOp: String? = null; var coffeeOn = false; var coffeeProg: String? = null
        var coffeeAlerts: Set<String> = emptySet()
        val bambuState = HashMap<String, String?>()
        val bambuLayer = HashMap<String, Int?>()
        val bambuOnline = HashMap<String, Boolean>()
        val bambuErr = HashMap<String, Int>()
        var cheap = false
        var surplus = false; var surplusAt = 0L
        var battFull = false; var battLow = false
        var tank = false

        val startedAt = System.currentTimeMillis()
        /** Nach Start oder Aufwachen kommen die Daten nach und nach: so lange nur den Stand merken, nichts melden. */
        fun settling() = System.currentTimeMillis().let { it - startedAt < 45_000 || it - wokeAt < 45_000 }
        fun say(kind: String, icon: String, text: String) { if (!first && !settling()) toast(app, kind, text, icon = icon) else Log.i(TAG, "gemerkt: $text") }

        fun tick() {
            val out = ArrayList<Bar>()
            val m = app.modules.value

            // Home Connect: Spülmaschine, Waschmaschine, Trockner …
            val hc = app.homeConnect.state.value
            // Nach dem Aufwachen ist der Stand evtl. alt (Standby): erst zeigen und vergleichen, wenn frisch geladen
            val hcFresh = app.homeConnect.freshAt >= wokeAt || System.currentTimeMillis() - wokeAt > 60_000
            if (m.homeConnect && hc.loggedIn && hcFresh) {
                val coffeeId = hc.appliance?.haId
                for ((id, d) in hc.devices) {
                    if (id == coffeeId || d.appliance.type == "CoffeeMaker") continue
                    val name = d.appliance.name.ifBlank { de.oettlin.smarthometv.ui.applianceType(d.appliance.type).first }
                    val ic = IslandIcon.forAppliance(d.appliance.type)
                    val op = d.operation?.substringAfterLast('.')
                    if (d.appliance.connected && (d.running || op == "DelayedStart" || op == "Pause")) {
                        val prog = de.oettlin.smarthometv.ui.programLabel(d)
                        val text = listOfNotNull(if (op == "Pause") "pausiert" else if (op == "DelayedStart") "startet später" else prog,
                            d.remaining?.let { hm(it / 60) }).joinToString(" · ")
                        if (kindOn(app, Kind.APPLIANCE_BAR)) out += Bar("hc:$id", ic, text, d.progress)
                    }
                    val before = hcOp[id]
                    if (hcFinished[id] == false && d.finished || (before == "Run" && op == "Finished")) say(Kind.APPLIANCE, ic, "Fertig")
                    if (before != op && (op == "ActionRequired" || op == "Error")) say(Kind.APPLIANCE, ic, "Bitte prüfen")
                    if (hcConnected[id] == true && !d.appliance.connected) say(Kind.ALERTS, ic, "Offline")
                    hcOp[id] = op; hcFinished[id] = d.finished; hcConnected[id] = d.appliance.connected
                }
                // Kaffeemaschine
                if (hc.appliance != null) {
                    val op = hc.operation?.substringAfterLast('.')
                    val prog = hc.activeProgram
                    val rinsing = (prog?.contains("Rinsing") == true) || (op == "Run" && prog == null)
                    if (rinsing && !(coffeeOp == "Run" && (coffeeProg?.contains("Rinsing") == true || coffeeProg == null))) say(Kind.COFFEE, "coffee", "Spült")
                    else if (op == "Run" && prog != null && prog != coffeeProg && !rinsing) say(Kind.COFFEE, "coffee", de.oettlin.smarthometv.ui.drinkName(prog) + " …")
                    if (hc.isOn && op == "Ready" && (coffeeOp == "Run" && coffeeProg?.let { "Rinsing" in it } != false || !coffeeOn)) say(Kind.COFFEE, "coffee", "Bereit")
                    if (coffeeOp == "Run" && op != "Run" && coffeeProg != null && "Rinsing" !in coffeeProg!!) say(Kind.COFFEE, "coffee", "${de.oettlin.smarthometv.ui.drinkName(coffeeProg)} fertig")
                    // Programm-Ereignisse (z. B. ProgramFinished) sind keine Meldungen; „… fertig“ kommt oben
                    val now = hc.activeAlerts.filterNot { "Event.Program" in it || it.endsWith("ProgramFinished") || it.endsWith("ProgramAborted") }.toSet()
                    (now - coffeeAlerts).forEach { say(Kind.COFFEE, "coffee", de.oettlin.smarthometv.ui.alertName(it)) }
                    if (hcConnected["coffee"] == true && !hc.appliance.connected) say(Kind.ALERTS, "coffee", "Offline")
                    hcConnected["coffee"] = hc.appliance.connected
                    coffeeOp = op; coffeeOn = hc.isOn; coffeeProg = prog; coffeeAlerts = now
                }
            }

            // Bambu
            val bs = app.bambu.state.value
            if (m.bambu) for (p in bs.printers) {
                val before = bambuState[p.serial]
                if (before != null && before != p.gcodeState) {
                    if (p.finished) say(Kind.BAMBU, "printer", "Druck fertig")
                    if (p.gcodeState == "FAILED") say(Kind.BAMBU, "printer", "Druck fehlgeschlagen")
                }
                val lb = bambuLayer[p.serial]
                if (p.printing && lb == 1 && (p.layer ?: 0) >= 2) say(Kind.BAMBU, "printer", "Erste Schicht fertig")
                val err = p.printError
                if (err != 0 && err != bambuErr[p.serial] && p.paused) {
                    say(Kind.BAMBU, "printer", if (err and 0xFFFF == 0x8011 || err and 0xFFFF == 0x8004) "Filament leer" else "Angehalten (Fehler ${"%08X".format(err)})")
                }
                if (bambuOnline[p.serial] == true && !p.online) say(Kind.ALERTS, "printer", "Offline")
                bambuState[p.serial] = p.gcodeState; bambuLayer[p.serial] = p.layer; bambuErr[p.serial] = err; bambuOnline[p.serial] = p.online
            }

            // Tibber: Preis unter der Schwelle
            val t = app.tibber.state.value
            if (m.tibber) t.current?.let { c ->
                val ct = c.total * 100
                val limit = app.prefs.islandPriceCt.toDouble()
                if (ct < limit && !cheap) say(Kind.PRICE, "bolt", "Strom günstig: ${num(ct, 1)} ct")
                cheap = if (cheap) ct < limit + 1 else ct < limit
            }

            // Anker: Überschuss, Akku
            val a = app.anker.state.value
            if (m.anker && a.updated > 0) {
                val sp = a.gridPower?.let { -it } ?: run { val s = a.solarPower; val h = a.homeLoad; if (s != null && h != null) s - h else null }
                val limit = app.prefs.islandSolarW.toDouble()
                if (sp != null) {
                    if (sp > limit && !surplus && System.currentTimeMillis() - surplusAt > 30 * 60_000L) {
                        say(Kind.SOLAR, "sun", "Überschuss ${kw(sp)}"); surplusAt = System.currentTimeMillis()
                    }
                    surplus = if (surplus) sp > limit / 2 else sp > limit
                }
                a.batterySoc?.let { soc ->
                    if (soc >= 99 && !battFull) say(Kind.BATTERY, "battery", "Akku voll")
                    if (soc < 10 && !battLow) say(Kind.BATTERY, "battery", "Akku unter 10 %")
                    battFull = if (battFull) soc >= 95 else soc >= 99
                    battLow = if (battLow) soc < 15 else soc < 10
                    val dis = a.batteryDischarge ?: 0.0; val chg = a.batteryCharge ?: 0.0
                    if (kindOn(app, Kind.BATTERY_BAR) && (dis >= 1500 || chg >= 1500 || (soc < 15 && dis > 0))) {
                        out += Bar("battery", "battery", "${num(soc, 0)} % · " + if (dis > chg) "↓ ${kw(dis)}" else "↑ ${kw(chg)}", soc.toInt())
                    }
                }
            }

            // Luftentfeuchter
            val c = app.comfee.state.value
            val full = m.comfee && c.status?.tankFull == true
            if (full && !tank) say(Kind.ALERTS, "alert", "Luftentfeuchter: Tank voll")
            tank = full

            bars = out
            first = false
        }
    }

    // ------------------------------------------------------------------ Fenster

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), App.instance.resources.displayMetrics).toInt()

    private class Row(val view: LinearLayout, val label: TextView, val bar: ProgressBar?)
    private val barRows = LinkedHashMap<String, Row>()
    private val toastRows = LinkedHashMap<String, Row>()
    private var tile: LinearLayout? = null
    private var leaving = false
    private var shownWidth = 0
    private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val easeIn = PathInterpolator(0.3f, 0f, 1f, 1f)
    private const val IN_MS = 340L
    private const val OUT_MS = 240L

    /**
     * Zeigt den aktuellen Stand. Das Fenster ist ein fester, durchsichtiger Streifen am Rand und die Kachel bewegt sich darin:
     * so bleibt jede Bewegung in der Zeichenebene, und das Fenster muss nicht in jedem Bild neu bemessen werden.
     */
    private fun render() {
        val app = App.instance
        val now = System.currentTimeMillis()
        toasts.removeAll { it.third < now }
        val allowed = Settings.canDrawOverlays(app) && (now < forceUntil || now < doorUntil || (enabled(app) && !appInFront))
        val corner = app.prefs.bambuPipCorner.coerceIn(0, 5)
        val top = doorCard ?: card
        val any = top != null || bars.isNotEmpty() || toasts.isNotEmpty()
        if (!allowed || !any) { leave(); return }   // Inhalt bleibt stehen, während die Kachel hinausgleitet
        val width = cardWidthDp(app)
        if (window != null && (shownCorner != corner || shownWidth != width)) removeWindow()
        val fresh = window == null
        if (fresh && !createWindow(app, corner, width)) return
        val bottom = corner == 2 || corner == 3
        // Beim Erscheinen steht der Inhalt schon in voller Größe, danach klappen einzelne Teile auf und zu
        val slot = cardSlot!!
        val c = top
        if (c == null) { if (slot.childCount > 0 && slot.tag != CLOSING) { slot.tag = CLOSING; collapse(slot) { slot.removeAllViews(); slot.tag = null } } }
        else if (c.parent !== slot) {
            (c.parent as? ViewGroup)?.removeView(c)
            stopHeight(slot); slot.tag = null
            slot.removeAllViews(); slot.addView(c); slot.visibility = View.VISIBLE
            if (fresh) slot.layoutParams = slot.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } else expand(slot)
        }
        sync(barBox!!, barRows, bars.values.map { Triple(it.key, it.icon to it.text, it.progress) }, note = false, animate = !fresh)
        val notes = toasts.map { Triple(it.first + it.second, it.first to it.second, null as Int?) }
        sync(toastBox!!, toastRows, if (bottom) notes.reversed() else notes, note = true, animate = !fresh)
        val t = tile!!
        if (fresh || leaving) {
            leaving = false
            if (fresh) { t.translationX = offX(corner, width); t.alpha = 0f }
            t.animate().cancel()
            t.animate().translationX(0f).alpha(1f).setDuration(IN_MS).setInterpolator(easeOut).setStartDelay(if (fresh) 60 else 0).withEndAction(null).start()
        }
    }

    private const val CLOSING = "zu"
    private fun rightSide(corner: Int) = corner == 1 || corner == 3 || corner == 5
    private fun offX(corner: Int, width: Int) = dp(width + 16).toFloat() * if (rightSide(corner)) 1 else -1

    private fun createWindow(app: App, corner: Int, width: Int): Boolean {
        val wm = app.getSystemService(WindowManager::class.java)
        val side = if (rightSide(corner)) Gravity.END else Gravity.START
        val lp = WindowManager.LayoutParams(
            dp(width + 16), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Ohne FLAG_NOT_TOUCHABLE: damit begrenzt Android 12+ fremde Overlays auf 80 % Deckkraft (durchscheinend).
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or side }
        val root = android.widget.FrameLayout(app)
        // Eine Kachel: Bild-in-Bild, Balken und Mitteilungen ohne Abstand, gleiche Breite, gemeinsamer Hintergrund
        val t = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.argb(248, 20, 21, 26)) }
            clipToOutline = true
        }
        val slot = android.widget.FrameLayout(app).apply { visibility = View.GONE }
        val bb = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
        val tb = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
        val order = if (corner == 2 || corner == 3) listOf(tb, bb, slot) else listOf(slot, bb, tb)
        order.forEach { t.addView(it, LinearLayout.LayoutParams(dp(width), ViewGroup.LayoutParams.WRAP_CONTENT)) }
        // 0 oben links, 1 oben rechts, 2 unten links, 3 unten rechts, 4 links mittig, 5 rechts mittig
        root.addView(t, android.widget.FrameLayout.LayoutParams(dp(width), ViewGroup.LayoutParams.WRAP_CONTENT,
            (if (corner >= 4) Gravity.CENTER_VERTICAL else if (corner < 2) Gravity.TOP else Gravity.BOTTOM) or side).apply {
            if (side == Gravity.END) marginEnd = dp(16) else marginStart = dp(16)
            topMargin = if (corner >= 4) 0 else dp(16); bottomMargin = topMargin
        })
        try { wm.addView(root, lp) } catch (e: Exception) { Log.w(TAG, "Einblenden", e); return false }
        window = root; tile = t; cardSlot = slot; barBox = bb; toastBox = tb
        shownCorner = corner; shownWidth = width; leaving = false
        return true
    }

    /** Hinausgleiten und erst danach das Fenster entfernen. */
    private fun leave() {
        val t = tile ?: return
        if (leaving) return
        leaving = true
        t.animate().cancel()
        t.animate().translationX(offX(shownCorner, shownWidth)).alpha(0f).setDuration(OUT_MS).setInterpolator(easeIn).setStartDelay(0)
            .withEndAction { if (leaving && tile === t) removeWindow() }.start()
    }

    /** Gleicht die Zeilen eines Bereichs ab: neue klappen auf, alte zu, bleibende bekommen nur neuen Text und Fortschritt. */
    private fun sync(box: LinearLayout, rows: LinkedHashMap<String, Row>, want: List<Triple<String, Pair<String, String>, Int?>>, note: Boolean, animate: Boolean) {
        rows.entries.filter { e -> want.none { it.first == e.key } }.forEach { (k, r) ->
            rows.remove(k)
            collapse(r.view) { box.removeView(r.view) }
        }
        var at = 0
        for ((key, content, progress) in want) {
            val (icon, text) = content
            var r = rows[key]
            if (r != null && (r.bar == null) != (progress == null)) { rows.remove(key); box.removeView(r.view); r = null }
            if (r == null) {
                r = row(icon, text, progress, note)
                rows[key] = r
                box.addView(r.view, at.coerceAtMost(box.childCount), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (animate) expand(r.view)
            } else {
                if (r.label.text != text) r.label.text = text
                if (progress != null && r.bar?.progress != progress) r.bar?.setProgress(progress, true)
            }
            at = box.indexOfChild(r.view) + 1
        }
    }

    // ------------------------------------------------------------------ Auf- und Zuklappen

    /** Laufende Höhen-Animation je Ansicht. */
    private val heights = java.util.WeakHashMap<View, ValueAnimator>()

    private fun stopHeight(v: View) { heights.remove(v)?.let { it.removeAllListeners(); it.cancel() }; v.alpha = 1f }

    private fun animateHeight(v: View, from: Int, to: Int, ms: Long, end: () -> Unit) {
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = ms; a.interpolator = easeOut
        a.addUpdateListener {
            val f = it.animatedValue as Float
            v.layoutParams = v.layoutParams.apply { height = (from + (to - from) * f).toInt().coerceAtLeast(1) }
            v.alpha = if (to > from) f else 1f - f
        }
        a.addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(x: Animator) { heights.remove(v); end() } })
        heights[v] = a
        a.start()
    }

    private fun expand(v: View) {
        stopHeight(v)
        v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        v.measure(View.MeasureSpec.makeMeasureSpec(dp(shownWidth), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight
        v.layoutParams = v.layoutParams.apply { height = 1 }; v.alpha = 0f
        animateHeight(v, 0, h, IN_MS) { v.alpha = 1f; v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } }
    }

    private fun collapse(v: View, end: () -> Unit) {
        val h = v.height
        stopHeight(v)
        if (h <= 0) { v.visibility = View.GONE; end(); return }
        animateHeight(v, h, 0, OUT_MS) { v.visibility = View.GONE; v.alpha = 1f; end() }
    }

    private fun removeWindow() {
        val w = window ?: return
        tile?.animate()?.withEndAction(null)?.cancel()
        cardSlot?.let { stopHeight(it); it.removeAllViews() }
        (barRows.values + toastRows.values).forEach { stopHeight(it.view) }
        barRows.clear(); toastRows.clear()
        runCatching { App.instance.getSystemService(WindowManager::class.java).removeView(w) }
        window = null; tile = null; leaving = false; shownCorner = -1; shownWidth = 0; cardSlot = null; barBox = null; toastBox = null
    }

    /** Eine Zeile der Kachel: Symbol, Text, darunter ggf. ein dünner Fortschritt; Mitteilungen etwas heller hinterlegt. */
    private fun row(icon: String, text: String, progress: Int?, note: Boolean): Row {
        val ctx = App.instance
        val label = TextView(ctx).apply { this.text = text; setTextColor(Color.WHITE); textSize = 12f; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val bar = if (progress == null) null else ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; this.progress = progress
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
        }
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (note) setBackgroundColor(Color.argb(255, 44, 47, 58))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(5), dp(9), if (progress != null) dp(3) else dp(5))
                addView(android.widget.ImageView(ctx).apply { setImageDrawable(IslandIcon(icon, Color.WHITE)) }, LinearLayout.LayoutParams(dp(14), dp(14)))
                addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
            })
            if (bar != null) addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).apply { setMargins(dp(9), 0, dp(9), dp(5)) })
        }
        return Row(v, label, bar)
    }

    fun hm(min: Int) = "%d:%02d".format(min / 60, min % 60)
    private fun num(v: Double, d: Int) = String.format(Locale.GERMANY, "%.${d}f", v)
    private fun kw(w: Double) = if (w >= 1000) "${num(w / 1000, 1)} kW" else "${num(w, 0)} W"

    /** Beispiel aus den Einstellungen: ein Balken und eine Mitteilung, auch wenn die App vorne ist. */
    fun test(app: App) = main.post {
        forceUntil = System.currentTimeMillis() + 8_000
        bars["test"] = Bar("test", "dishwasher", "Eco 50 · 0:42", 64)
        toasts += Triple("coffee", "Spült", System.currentTimeMillis() + TOAST_MS)
        render()
        main.postDelayed({ bars.remove("test"); render() }, 8_100)
    }

    /** Zum Testen (Selbsttest per adb): Beispiel-Balken für 20 s. */
    fun demo(app: App) = main.post {
        bars["demo1"] = Bar("demo1", "washer", "Baumwolle 40° · 1:15", 20)
        bars["demo2"] = Bar("demo2", "battery", "31 % · ↓ 1,9 kW", 31)
        render()
        main.postDelayed({ bars.remove("demo1"); bars.remove("demo2"); render() }, 20_000)
    }
}

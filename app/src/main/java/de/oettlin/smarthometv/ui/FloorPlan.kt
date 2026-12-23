package de.oettlin.smarthometv.ui

import android.util.Log
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import de.oettlin.smarthometv.App
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil
import kotlin.math.sqrt

/** Ein Raum im Plan. [aliases]: so darf er in der App heißen (klein geschrieben, Teil des Namens reicht). [corners]: x, y, x, y … */
class PlanRoom(val name: String, val aliases: List<String>, val box: Rect, val corners: List<Float>, val outdoor: Boolean = false)

/** Offener Bereich aus mehreren Räumen: zeigt eine gemeinsame Temperatur bei ([x], [y]). */
class PlanZone(val rooms: Set<String>, val x: Float, val y: Float)

/**
 * Fenster oder Balkontür ([door]: lässt sich öffnen, Anschlag rechts mit [hingeRight]; [slide]: Schiebetür, die im Plan nach „right“, „left“, „up“ oder „down“ aufgeht). [room] ist sonst der nächste Raum drinnen,
 * [contact] ein Teil des Namens des Türkontakts, [shutter] ein Teil des Rollladennamens; ohne Angabe gelten die Rollläden des Raums.
 */
class PlanWindow(val rect: FloatArray, val room: String?, val shutter: String?, val door: Boolean, val hingeRight: Boolean, val slide: String? = null, val contact: String? = null)

/**
 * Was sich im Plan laufend ändert. [lit]: Räume mit Licht; [closed]: je Fenster, wie weit der Rollladen zu ist (0..1), null = keiner bekannt;
 * [open]: je Fenster, ob sein Kontakt „offen“ meldet;
 * [door]: Farbe der Wohnungstür nach ihrem Schloss; [solar]: Die Module liefern Strom; [charge]: Akkustand 0..1.
 */
data class PlanLive(val lit: Set<PlanRoom>, val closed: List<Float?>, val open: List<Boolean?>, val door: Color?, val solar: Boolean, val charge: Float?)

/**
 * Grundriss für die Übersicht. Er gehört zur Wohnung und nicht in die App: Jeder Fernseher bekommt seine eigene Datei
 * `grundriss.json` (Aufbau: docs/GRUNDRISS.md). Ohne Datei entsteht ein Raster aus den Räumen der App.
 */
class FloorPlan private constructor(
    val width: Float, val height: Float, val rooms: List<PlanRoom>, val zones: List<PlanZone>, private val grid: Boolean,
    private val outline: List<Float> = emptyList(), private val doors: List<FloatArray> = emptyList(), val windows: List<PlanWindow> = emptyList(),
    private val entrances: List<FloatArray> = emptyList(), private val walls: List<FloatArray> = emptyList(), private val furniture: List<FloatArray> = emptyList(),
    private val panels: List<FloatArray> = emptyList(), private val batteries: List<FloatArray> = emptyList(),
) {
    /** Raum des Plans zu einem Raum- oder Gerätenamen der App; der längste passende Name gewinnt („Gästebad“ vor „Bad“). */
    fun match(name: String): PlanRoom? {
        if (grid) return rooms.firstOrNull { it.name == name }
        val n = name.lowercase()
        return rooms.flatMap { r -> r.aliases.map { it to r } }.sortedByDescending { it.first.length }
            .firstOrNull { (a, _) -> if (a.length > 3) a in n else Regex("(^|[^\\p{L}])${Regex.escape(a)}($|[^\\p{L}])").containsMatchIn(n) }?.second
    }

    /** Der nächste Raum drinnen. */
    private fun nearest(r: FloatArray): PlanRoom? {
        val x = (r[0] + r[2]) / 2; val y = (r[1] + r[3]) / 2
        return rooms.filter { !it.outdoor }.minByOrNull {
            val dx = maxOf(it.box.left - x, 0f, x - it.box.right); val dy = maxOf(it.box.top - y, 0f, y - it.box.bottom); dx * dx + dy * dy
        }
    }

    /** Zu welchem Raum jedes Fenster gehört. */
    val windowRooms: List<PlanRoom?> = windows.map { w -> rooms.firstOrNull { it.name == w.room } ?: nearest(w.rect) }
    /** Räume mit Wohnungstür. */
    val entranceRooms: Set<PlanRoom> = entrances.mapNotNull { nearest(it) }.toSet()

    /** Fertige Pfade für eine Größe: beim Zeichnen wird nichts mehr berechnet. */
    inner class Paths(val scale: Float) {
        val outline = path(this@FloorPlan.outline, scale)
        val rooms = this@FloorPlan.rooms.map { path(it.corners, scale) }
    }

    fun DrawScope.drawPlan(p: Paths, live: PlanLive) {
        val wall = if (BS.light) Color(0xFF8C929E) else Color(0xFF5A606C)
        val floor = if (BS.light) Color(0xFFF4F5F8) else Color(0xFF1B1E25)
        val ink = if (BS.light) Color.Black else Color.White
        fun rect(r: FloatArray, c: Color, radius: Float = 0f, stroke: Boolean = false) =
            drawRoundRect(c, Offset(r[0] * p.scale, r[1] * p.scale), Size((r[2] - r[0]) * p.scale, (r[3] - r[1]) * p.scale), CornerRadius(radius * p.scale), style = if (stroke) Stroke(1.dp.toPx()) else Fill)
        if (outline.isNotEmpty()) drawPath(p.outline, wall)
        rooms.forEachIndexed { i, r ->
            if (r.outdoor) {
                drawPath(p.rooms[i], floor.copy(alpha = 0.55f))
                // Dielen im Freien
                var y = r.box.top + 28f
                while (y < r.box.bottom) { drawLine(ink.copy(alpha = 0.07f), Offset(r.box.left * p.scale, y * p.scale), Offset(r.box.right * p.scale, y * p.scale), 1.dp.toPx()); y += 28f }
            } else drawPath(p.rooms[i], floor)
            if (r.outdoor || grid) drawPath(p.rooms[i], wall, style = Stroke(1.5.dp.toPx()))
        }
        doors.forEach { rect(it, floor) }
        entrances.forEach { rect(it, live.door ?: Color(0xFFB98A5A), 3f) }
        furniture.forEach { rect(it, ink.copy(alpha = 0.045f), it.getOrElse(4) { 0f }); rect(it, ink.copy(alpha = 0.10f), it.getOrElse(4) { 0f }, stroke = true) }
        rooms.forEachIndexed { i, r -> if (r in live.lit) drawPath(p.rooms[i], litColor) }
        walls.forEach { rect(it, wall) }
        panels.forEach { panel(it, live.solar, p.scale) }
        batteries.forEach { battery(it, live.charge, p.scale, ink) }
        windows.forEachIndexed { i, w ->
            if (w.slide != null) slidingLeaf(w, windowRooms[i], live.open.getOrNull(i) == true, p.scale, ink) else if (w.door) doorLeaf(w, windowRooms[i], p.scale, ink.copy(alpha = 0.45f))
            rect(w.rect, Color(0xFF7FB4F5), 3f)
            live.closed.getOrNull(i)?.takeIf { it > 0.02f }?.let { shutter(w.rect, it, p.scale) }
        }
    }

    /** Schiebetür: Der Flügel steht vor der Öffnung; meldet der Türkontakt „offen“, ist er zur Seite geschoben und orange. */
    private fun DrawScope.slidingLeaf(w: PlanWindow, room: PlanRoom?, open: Boolean, scale: Float, ink: Color) {
        val r = w.rect; val center = room?.box?.center ?: return
        val flat = r[2] - r[0] >= r[3] - r[1]
        val a0 = (if (flat) r[0] else r[1]) * scale; val a1 = (if (flat) r[2] else r[3]) * scale
        val shift = if (!open) 0f else (a1 - a0) * if (w.slide == "right" || w.slide == "down") 0.9f else -0.9f
        val inward = if ((if (flat) center.y < r[1] else center.x < r[0])) -1f else 1f
        val edge = (if (flat) (if (inward < 0) r[1] else r[3]) else (if (inward < 0) r[0] else r[2])) * scale
        // Offen weiter im Raum, damit der Auswahlrahmen ihn nicht verdeckt
        val b = edge + inward * (if (open) 8.dp else 4.dp).toPx()
        fun at(a: Float) = if (flat) Offset(a + shift, b) else Offset(b, a + shift)
        drawLine(if (open) Color(0xFFF0912B) else ink.copy(alpha = 0.6f), at(a0), at(a1), (if (open) 3.dp else 2.5.dp).toPx())
    }

    /** Offen gezeichneter Flügel mit Schwenkbogen in den Raum hinein, wie in Bauplänen. */
    private fun DrawScope.doorLeaf(w: PlanWindow, room: PlanRoom?, scale: Float, c: Color) {
        val r = w.rect; val line = Stroke(1.dp.toPx())
        val flat = r[2] - r[0] >= r[3] - r[1]
        val len = (if (flat) r[2] - r[0] else r[3] - r[1]) * scale
        val center = room?.box?.center ?: return
        val x: Float; val y: Float; val from: Float
        if (flat) {
            val up = center.y < r[1]
            x = (if (w.hingeRight) r[2] else r[0]) * scale; y = (if (up) r[1] else r[3]) * scale
            drawLine(c, Offset(x, y), Offset(x, if (up) y - len else y + len), 2.dp.toPx())
            from = if (up) (if (w.hingeRight) 180f else 270f) else (if (w.hingeRight) 90f else 0f)
        } else {
            val left = center.x < r[0]
            x = (if (left) r[0] else r[2]) * scale; y = (if (w.hingeRight) r[3] else r[1]) * scale
            drawLine(c, Offset(x, y), Offset(if (left) x - len else x + len, y), 2.dp.toPx())
            from = if (left) (if (w.hingeRight) 180f else 90f) else (if (w.hingeRight) 270f else 0f)
        }
        drawArc(c, from, 90f, false, Offset(x - len, y - len), Size(len * 2, len * 2), style = line)
    }

    /** Solarmodul mit Zellen: leuchtend blau, wenn es Strom liefert, sonst dunkel. */
    private fun DrawScope.panel(r: FloatArray, on: Boolean, scale: Float) {
        val a = Offset(r[0] * scale, r[1] * scale); val size = Size((r[2] - r[0]) * scale, (r[3] - r[1]) * scale)
        val round = CornerRadius(1.5.dp.toPx())
        drawRoundRect(if (on) Color(0xFF2F7DF0) else Color(0xFF24406E), a, size, round)
        val grid = Color.White.copy(alpha = if (on) 0.6f else 0.28f); val thin = 1.dp.toPx()
        val flat = size.width >= size.height
        val n = ((if (flat) size.width else size.height) / 9.dp.toPx()).toInt().coerceAtLeast(2)
        for (i in 1 until n) {
            if (flat) (a.x + size.width * i / n).let { x -> drawLine(grid, Offset(x, a.y), Offset(x, a.y + size.height), thin) }
            else (a.y + size.height * i / n).let { y -> drawLine(grid, Offset(a.x, y), Offset(a.x + size.width, y), thin) }
        }
        if (flat) (a.y + size.height / 2).let { y -> drawLine(grid, Offset(a.x, y), Offset(a.x + size.width, y), thin) }
        else (a.x + size.width / 2).let { x -> drawLine(grid, Offset(x, a.y), Offset(x, a.y + size.height), thin) }
        drawRoundRect(if (on) Color(0xFFA9CBFF) else Color(0xFF7D8DA8), a, size, round, style = Stroke(thin))
    }

    /** Akku in der Form seines Rechtecks, gefüllt nach Ladestand (hochkant von unten, quer von links). */
    private fun DrawScope.battery(r: FloatArray, charge: Float?, scale: Float, ink: Color) {
        val a = Offset(r[0] * scale, r[1] * scale); val size = Size((r[2] - r[0]) * scale, (r[3] - r[1]) * scale)
        val upright = size.height > size.width; val round = CornerRadius(2.dp.toPx()); val cap = 1.5.dp.toPx()
        drawRoundRect(if (BS.light) Color.White else Color(0xFF14161C), a, size, round)
        if (charge != null) {
            val c = if (charge < 0.15f) Color(0xFFE5534B) else Color(0xFF3DBB6C); val m = 2.dp.toPx()
            val w = size.width - 2 * m; val h = size.height - 2 * m; val part = charge.coerceIn(0.04f, 1f)
            if (upright) drawRect(c, Offset(a.x + m, a.y + m + h * (1 - part)), Size(w, h * part)) else drawRect(c, Offset(a.x + m, a.y + m), Size(w * part, h))
        }
        val line = ink.copy(alpha = 0.85f)
        drawRoundRect(line, a, size, round, style = Stroke(1.2.dp.toPx()))
        if (upright) drawRect(line, Offset(a.x + size.width * 0.3f, a.y - cap), Size(size.width * 0.4f, cap)) else drawRect(line, Offset(a.x + size.width, a.y + size.height * 0.3f), Size(cap, size.height * 0.4f))
    }

    /** Rollladen: Lamellen über dem Glas, so weit wie er zu ist. */
    private fun DrawScope.shutter(r: FloatArray, closed: Float, scale: Float) {
        val flat = r[2] - r[0] >= r[3] - r[1]
        val out = 1.5.dp.toPx()
        val a = Offset(r[0] * scale - (if (flat) 0f else out), r[1] * scale - (if (flat) out else 0f))
        val full = Size((r[2] - r[0]) * scale + (if (flat) 0f else 2 * out), (r[3] - r[1]) * scale + (if (flat) 2 * out else 0f))
        val size = if (flat) Size(full.width * closed, full.height) else Size(full.width, full.height * closed)
        drawRoundRect(shutterColor, a, size, CornerRadius(1.5.dp.toPx()))
        val step = 4.dp.toPx(); var at = step
        val gap = (if (BS.light) Color.White else Color.Black).copy(alpha = 0.45f)
        while (at < (if (flat) size.width else size.height)) {
            if (flat) drawLine(gap, Offset(a.x + at, a.y), Offset(a.x + at, a.y + size.height), 1.dp.toPx())
            else drawLine(gap, Offset(a.x, a.y + at), Offset(a.x + size.width, a.y + at), 1.dp.toPx())
            at += step
        }
    }

    companion object {
        private const val TAG = "FloorPlan"
        const val FILE = "grundriss.json"
        val litColor get() = Tone.LIGHT.color.copy(alpha = if (BS.light) 0.55f else 0.34f)

        val shutterColor get() = if (BS.light) Color(0xFF5E6572) else Color(0xFFD3D8E2)

        private fun path(c: List<Float>, scale: Float) = Path().apply {
            c.chunked(2).forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * scale, y * scale) else lineTo(x * scale, y * scale) }
            if (c.isNotEmpty()) close()
        }

        /** Eine per adb abgelegte Datei in die Einstellungen übernehmen (so ist sie auch im Backup). Liest von der Platte. */
        fun import(app: App) {
            val f = File(app.getExternalFilesDir(null) ?: return, FILE)
            if (!f.exists()) return
            runCatching { f.readText().also { parse(it) } }
                .onSuccess { app.prefs.floorPlan = it; f.delete(); app.roomChanges.value++ }
                .onFailure { Log.w(TAG, "Grundriss nicht lesbar", it) }
        }

        fun saved(app: App): FloorPlan? = app.prefs.floorPlan.takeIf { it.isNotBlank() }?.let { runCatching { parse(it) }.onFailure { e -> Log.w(TAG, "Grundriss", e) }.getOrNull() }

        /** Ersatz ohne eigenen Plan: gleich große Felder für [names], in ihrer Reihenfolge. */
        fun grid(names: List<String>): FloorPlan {
            val w = 1753f; val h = 950f; val gap = 14f
            val rows = ceil(sqrt(names.size / 1.7)).toInt().coerceAtLeast(1)
            val list = names.chunked(ceil(names.size / rows.toDouble()).toInt().coerceAtLeast(1))
            val rh = (h - gap * (list.size - 1)) / list.size.coerceAtLeast(1)
            return FloorPlan(w, h, list.flatMapIndexed { y, row ->
                val cw = (w - gap * (row.size - 1)) / row.size
                row.mapIndexed { x, n -> val r = Rect(Offset(x * (cw + gap), y * (rh + gap)), Size(cw, rh)); PlanRoom(n, emptyList(), r, r.asCorners()) }
            }, emptyList(), grid = true)
        }

        private fun Rect.asCorners() = listOf(left, top, right, top, right, bottom, left, bottom)
        private fun JSONArray?.floats() = this?.let { a -> List(a.length()) { a.getDouble(it).toFloat() } }.orEmpty()
        private fun JSONArray?.strings() = this?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        private fun JSONArray?.objects() = this?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
        private fun JSONObject.rects(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONArray(it).floats().toFloatArray().also { r -> require(r.size >= 4) { key } } } }.orEmpty()

        /** `[l, o, r, u]` oder `{ "rect": […], "room": …, "shutter": …, "door": true, "hinge": "right" }`; Schiebetür: `"slide": "right"`. */
        private fun window(v: Any): PlanWindow {
            val o = v as? JSONObject
            val r = (o?.getJSONArray("rect") ?: v as JSONArray).floats().toFloatArray()
            require(r.size >= 4) { "windows" }
            return PlanWindow(r, o?.optString("room")?.ifBlank { null }, o?.optString("shutter")?.lowercase()?.ifBlank { null }, o?.optBoolean("door") == true, o?.optString("hinge") == "right", o?.optString("slide")?.ifBlank { null }, o?.optString("contact")?.lowercase()?.ifBlank { null })
        }

        fun parse(text: String): FloorPlan {
            val o = JSONObject(text)
            val rooms = o.getJSONArray("rooms").objects().map { r ->
                val b = r.getJSONArray("box").floats()
                val box = Rect(b[0], b[1], b[2], b[3])
                val corners = r.optJSONArray("corners").floats().ifEmpty { box.asCorners() }
                require(corners.size >= 6 && corners.size % 2 == 0) { "corners" }
                PlanRoom(r.getString("name"), r.optJSONArray("aliases").strings().ifEmpty { listOf(r.getString("name")) }.map { it.lowercase() }, box, corners, r.optBoolean("outdoor"))
            }
            val outline = o.optJSONArray("outline").floats()
            require(rooms.isNotEmpty() && outline.size % 2 == 0)
            val w = o.getDouble("width").toFloat(); val h = o.getDouble("height").toFloat()
            require(w > 0 && h > 0)
            return FloorPlan(w, h, rooms,
                o.optJSONArray("zones").objects().map { z -> val at = z.getJSONArray("at").floats(); PlanZone(z.getJSONArray("rooms").strings().toSet(), at[0], at[1]) },
                false, outline, o.rects("doors"), o.optJSONArray("windows")?.let { a -> List(a.length()) { window(a.get(it)) } }.orEmpty(), o.rects("entrances"), o.rects("walls"), o.rects("furniture"), o.rects("solar"), o.rects("battery"))
        }
    }
}

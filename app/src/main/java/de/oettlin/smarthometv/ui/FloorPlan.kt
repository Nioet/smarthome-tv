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
 * Grundriss für die Übersicht. Er gehört zur Wohnung und nicht in die App: Jeder Fernseher bekommt seine eigene Datei
 * `grundriss.json` (Aufbau: docs/GRUNDRISS.md). Ohne Datei entsteht ein Raster aus den Räumen der App.
 */
class FloorPlan private constructor(
    val width: Float, val height: Float, val rooms: List<PlanRoom>, val zones: List<PlanZone>, private val grid: Boolean,
    private val outline: List<Float> = emptyList(), private val doors: List<FloatArray> = emptyList(), private val windows: List<FloatArray> = emptyList(),
    private val entrances: List<FloatArray> = emptyList(), private val walls: List<FloatArray> = emptyList(), private val furniture: List<FloatArray> = emptyList(),
) {
    /** Raum des Plans zu einem Raum- oder Gerätenamen der App; der längste passende Name gewinnt („Gästebad“ vor „Bad“). */
    fun match(name: String): PlanRoom? {
        if (grid) return rooms.firstOrNull { it.name == name }
        val n = name.lowercase()
        return rooms.flatMap { r -> r.aliases.map { it to r } }.sortedByDescending { it.first.length }
            .firstOrNull { (a, _) -> if (a.length > 3) a in n else Regex("(^|[^\\p{L}])${Regex.escape(a)}($|[^\\p{L}])").containsMatchIn(n) }?.second
    }

    /** Fertige Pfade für eine Größe: beim Zeichnen wird nichts mehr berechnet. */
    inner class Paths(val scale: Float) {
        val outline = path(this@FloorPlan.outline, scale)
        val rooms = this@FloorPlan.rooms.map { path(it.corners, scale) }
    }

    /** [lit]: Räume, in denen Licht brennt. */
    fun DrawScope.drawPlan(p: Paths, lit: Set<PlanRoom>) {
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
        windows.forEach { rect(it, Color(0xFF7FB4F5), 3f) }
        entrances.forEach { rect(it, Color(0xFFB98A5A), 3f) }
        furniture.forEach { rect(it, ink.copy(alpha = 0.045f), it.getOrElse(4) { 0f }); rect(it, ink.copy(alpha = 0.10f), it.getOrElse(4) { 0f }, stroke = true) }
        rooms.forEachIndexed { i, r -> if (r in lit) drawPath(p.rooms[i], litColor) }
        walls.forEach { rect(it, wall) }
    }

    companion object {
        private const val TAG = "FloorPlan"
        const val FILE = "grundriss.json"
        val litColor get() = Tone.LIGHT.color.copy(alpha = if (BS.light) 0.55f else 0.34f)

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
            val rh = (h - 90f - gap * (list.size - 1)) / list.size.coerceAtLeast(1)   // unten bleibt Platz für die Legende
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
                false, outline, o.rects("doors"), o.rects("windows"), o.rects("entrances"), o.rects("walls"), o.rects("furniture"))
        }
    }
}

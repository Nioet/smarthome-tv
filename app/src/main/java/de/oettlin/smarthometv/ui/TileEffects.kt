package de.oettlin.smarthometv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bild hinter dem Inhalt einer Gerätekachel: zeigt den Zustand (Licht scheint, Wasser steht, Akku ist voll).
 * Alles steht still und wird nur neu gezeichnet, wenn sich der Wert ändert: dauernd bewegte Kacheln hielten den
 * Grafikchip des TV beschäftigt und ließen auch das Navigieren ruckeln.
 */
sealed interface TileEffect {
    /** Deckt die Kachel ganz ab (eigener Himmel): Schrift dann immer weiß. */
    val opaque: Boolean get() = false

    /** Lampe an: Lichtschein vom Symbol aus, [level] 0..1 = Helligkeit. */
    data class Light(val level: Float) : TileEffect
    /** Wasserstand, [level] 0..1. */
    data class Water(val level: Float) : TileEffect
    /** Liegender Akku mit Füllstand [level] 0..1. */
    data class Battery(val level: Float) : TileEffect
    /** Himmel mit der Sonne nach Uhrzeit; [power] 0..1 = wie kräftig sie scheint. */
    data class Sky(val power: Float) : TileEffect { override val opaque get() = true }
    /** Preiskurve der nächsten Stunden, [now] = Index von jetzt. */
    data class PriceCurve(val values: List<Float>, val now: Int) : TileEffect
    /** Druckfortschritt [level] 0..1 als Füllung von links. */
    data class Progress(val level: Float) : TileEffect
    /** Rollladen: [closed] 0..1 von oben zu. */
    data class Blinds(val closed: Float) : TileEffect
}

/** [ink]: Zeichenfarbe, weiß auf farbigen Kacheln, auf neutralen die Farbe des Zustands. */
@Composable
fun TileEffectLayer(effect: TileEffect, ink: Color, modifier: Modifier = Modifier) {
    when (effect) {
        is TileEffect.Light -> Canvas(modifier) {
            val lv = effect.level.coerceIn(0.05f, 1f)
            val c = Offset(24.dp.toPx(), 24.dp.toPx())
            val r = size.width * (0.55f + 0.45f * lv)
            val glow = Color(0xFFFFFBEA)
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.30f + 0.5f * lv), glow.copy(alpha = 0.10f * lv), Color.Transparent), c, r))
        }
        is TileEffect.Water -> Canvas(modifier) {
            val top = size.height * (1f - effect.level.coerceIn(0f, 1f))
            val amp = 2.5.dp.toPx()
            val edge = Path().apply {
                moveTo(0f, top)
                cubicTo(size.width * 0.3f, top - 2 * amp, size.width * 0.6f, top + 2 * amp, size.width, top)
            }
            val fill = Path().apply { addPath(edge); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(fill, ink.copy(alpha = 0.18f))
            drawPath(edge, ink.copy(alpha = 0.55f), style = Stroke(1.5.dp.toPx()))
        }
        is TileEffect.Battery -> Canvas(modifier) {
            val low = effect.level < 0.2f
            val c = if (low) Tone.BAD.color else Tone.GOOD.color
            val w = size.width * effect.level.coerceIn(0f, 1f)
            drawRect(c.copy(alpha = 0.16f))
            drawRect(c.copy(alpha = 0.85f), size = Size(w.coerceAtLeast(4.dp.toPx()), size.height))
        }
        is TileEffect.Sky -> SkyEffect(effect, modifier)
        is TileEffect.PriceCurve -> Canvas(modifier) {
            val v = effect.values
            if (v.size < 2) return@Canvas
            val lo = v.min(); val hi = v.max().let { if (it - lo < 0.01f) lo + 0.01f else it }
            // Nur im oberen Teil rechts vom Symbol: unten steht die Schrift
            val top = 12.dp.toPx(); val bottom = size.height * 0.48f
            val left = 48.dp.toPx(); val right = size.width - 12.dp.toPx()
            fun pt(i: Int) = Offset(left + (right - left) * i / (v.size - 1), bottom - (bottom - top) * (v[i] - lo) / (hi - lo))
            val path = Path().apply { v.indices.forEach { i -> val o = pt(i); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(path, ink.copy(alpha = 0.85f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(ink, 4.dp.toPx(), pt(effect.now.coerceIn(0, v.size - 1)))
        }
        is TileEffect.Progress -> Canvas(modifier) {
            // Balken am unteren Rand, damit Name und Restzeit frei bleiben
            val h = 5.dp.toPx()
            drawRect(Color.Black.copy(alpha = 0.22f), Offset(0f, size.height - h), Size(size.width, h))
            drawRect(Color.White.copy(alpha = 0.95f), Offset(0f, size.height - h), Size(size.width * effect.level.coerceIn(0f, 1f), h))
        }
        is TileEffect.Blinds -> Canvas(modifier) {
            val h = size.height * effect.closed.coerceIn(0f, 1f)
            val slat = 9.dp.toPx()
            var y = 0f
            while (y < h) {
                drawRect(ink.copy(alpha = 0.14f), Offset(0f, y), Size(size.width, minOf(slat * 0.7f, h - y)))
                y += slat
            }
            if (h > 0f) drawLine(ink.copy(alpha = 0.45f), Offset(0f, h), Offset(size.width, h), 2.dp.toPx())
        }
    }
}

/** Sonnenhöhe in Grad (ohne Zeitgleichung, Deutschland), dazu der Stundenwinkel −180..180. */
private fun sun(now: ZonedDateTime, lat: Double = 51.0, lon: Double = 10.0): Pair<Double, Double> {
    val utc = now.withZoneSameInstant(ZoneOffset.UTC)
    val n = utc.dayOfYear
    val decl = Math.toRadians(23.44 * sin(2 * PI * (284 + n) / 365.0))
    val solarHours = utc.hour + utc.minute / 60.0 + lon / 15.0
    val ha = 15.0 * (solarHours - 12.0)
    val phi = Math.toRadians(lat)
    val el = asin(sin(phi) * sin(decl) + cos(phi) * cos(decl) * cos(Math.toRadians(ha)))
    return Math.toDegrees(el) to ((ha + 540) % 360 - 180)
}

@Composable
private fun SkyEffect(e: TileEffect.Sky, modifier: Modifier) {
    // Die Sonne wandert langsam: alle fünf Minuten neu reicht
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(300_000); tick++ } }
    val (el, ha) = remember(tick) { sun(ZonedDateTime.now()) }
    Canvas(modifier) {
        val day = ((el + 6) / 14).toFloat().coerceIn(0f, 1f)        // 0 = Nacht (unter −6°), 1 = Tag (über 8°)
        val dusk = (1f - kotlin.math.abs(el.toFloat() - 1f) / 7f).coerceIn(0f, 1f) // um den Horizont
        val skyTop = lerp(Color(0xFF0B1230), Color(0xFF2E7BD6), day)
        val skyBottom = lerp(lerp(Color(0xFF1B2552), Color(0xFF8CC4F0), day), Color(0xFFF08A4B), dusk * 0.85f)
        drawRect(Brush.verticalGradient(listOf(skyTop, skyBottom)))
        if (day < 0.6f) {
            val a = (1f - day / 0.6f)
            listOf(0.42f to 0.18f, 0.55f to 0.34f, 0.66f to 0.12f, 0.93f to 0.44f, 0.72f to 0.46f).forEachIndexed { i, (x, y) ->
                drawCircle(Color.White.copy(alpha = a * 0.7f), (if (i % 2 == 0) 1.5f else 1.0f).dp.toPx(), Offset(size.width * x, size.height * y))
            }
            drawCircle(Color(0xFFF2EED8).copy(alpha = a), 7.dp.toPx(), Offset(size.width * 0.82f, size.height * 0.24f))
            drawCircle(skyTop.copy(alpha = a), 7.dp.toPx(), Offset(size.width * 0.82f + 3.5.dp.toPx(), size.height * 0.21f))
        }
        if (el > -4) {
            val x = size.width * (0.5f + (ha / 200.0).toFloat()).coerceIn(0.08f, 0.92f)
            val horizon = size.height * 0.62f
            val y = horizon - (el / 62.0).toFloat().coerceIn(-0.1f, 1f) * (horizon - 14.dp.toPx())
            val sunColor = lerp(Color(0xFFFFE89A), Color(0xFFFF9A4D), dusk)
            val glow = size.width * (0.35f + 0.35f * e.power.coerceIn(0f, 1f))
            drawCircle(Brush.radialGradient(listOf(sunColor.copy(alpha = 0.75f), sunColor.copy(alpha = 0.15f), Color.Transparent), Offset(x, y), glow), glow, Offset(x, y))
            drawCircle(sunColor, 9.dp.toPx(), Offset(x, y))
        }
        // Dunkler Boden für die Schrift
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), size.height * 0.5f, size.height))
    }
}

package de.oettlin.smarthometv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * Effekt hinter dem Inhalt einer Gerätekachel: zeigt, was das Gerät gerade tut (Licht scheint, Wasser steht,
 * Strom fließt, die Sonne steht am Himmel). Liegt unter dem Glas. Bewegungen sind langsam, damit der TV flüssig bleibt.
 */
sealed interface TileEffect {
    /** Deckt die Kachel ganz ab (eigener Himmel): Schrift dann immer weiß. */
    val opaque: Boolean get() = false

    /** Lampe an: Lichtschein vom Symbol aus, [level] 0..1 = Helligkeit. */
    data class Light(val level: Float, val color: Color = Color(0xFFFFFBEA)) : TileEffect
    /** Wasserstand mit sanfter Welle, [level] 0..1. */
    data class Water(val level: Float) : TileEffect
    /** Liegender Akku mit Füllstand [level] 0..1; lädt: Licht läuft hinein. */
    data class Battery(val level: Float, val charging: Boolean) : TileEffect
    /** Himmel mit der Sonne nach Uhrzeit (Dämmerung, Sternenhimmel); [power] 0..1 = wie kräftig sie scheint. */
    data class Sky(val power: Float) : TileEffect { override val opaque get() = true }
    /** Preiskurve der nächsten Stunden, [now] = Index von jetzt. */
    data class PriceCurve(val values: List<Float>, val now: Int) : TileEffect
    /** Strom fließt durch eine Leitung, [watts] bestimmt das Tempo. */
    data class Flow(val watts: Float) : TileEffect
    /** Luft bewegt sich (Ventilator, Luftentfeuchter läuft). */
    data object Air : TileEffect
    /** Druckfortschritt [level] 0..1 als Füllung von links; [running] lässt einen Schimmer laufen. */
    data class Progress(val level: Float, val running: Boolean) : TileEffect
    /** Rollladen: [closed] 0..1 von oben zu; [moving] Lamellen laufen. */
    data class Blinds(val closed: Float, val moving: Boolean = false) : TileEffect
}

@Composable
fun TileEffectLayer(effect: TileEffect, modifier0: Modifier = Modifier) {
    // Eigene Ebene: ein neues Bild zeichnet nur den Effekt, nicht die ganze Seite
    // und beim Einschalten weich einblenden
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, androidx.compose.animation.core.tween(350)) }
    val modifier = modifier0.graphicsLayer { alpha = shown.value }
    when (effect) {
        is TileEffect.Light -> LightEffect(effect, modifier)
        is TileEffect.Water -> WaterEffect(effect, modifier)
        is TileEffect.Battery -> BatteryEffect(effect, modifier)
        is TileEffect.Sky -> SkyEffect(effect, modifier)
        is TileEffect.PriceCurve -> PriceEffect(effect, modifier)
        is TileEffect.Flow -> FlowEffect(effect, modifier)
        TileEffect.Air -> AirEffect(modifier)
        is TileEffect.Blinds -> BlindsEffect(effect, modifier)
        is TileEffect.Progress -> ProgressEffect(effect, modifier)
    }
}

/**
 * Gemeinsamer Takt aller Effekte: 25 Bilder pro Sekunde reichen für die langsamen Bewegungen und sparen
 * dem TV viel Arbeit (60 Bilder je Kachel kosteten 80 % CPU). Läuft nur, solange ein Effekt sichtbar ist.
 */
object EffectClock {
    val ms = androidx.compose.runtime.mutableLongStateOf(0L)
    private var users = 0
    private var job: kotlinx.coroutines.Job? = null
    fun acquire() {
        if (users++ == 0) job = kotlinx.coroutines.MainScope().launch {
            while (true) { ms.longValue = android.os.SystemClock.uptimeMillis(); kotlinx.coroutines.delay(40) }
        }
    }
    fun release() { if (--users <= 0) { users = 0; job?.cancel(); job = null } }
}

/** Phase 0..1 eines Effekts mit [ms] Dauer; nur beim Zeichnen lesen (dann wird nur neu gezeichnet). */
private class Phase(val ms: Int) : androidx.compose.runtime.State<Float> {
    override val value: Float get() = (EffectClock.ms.longValue % ms) / ms.toFloat()
}

@Composable
private fun loop(ms: Int, @Suppress("UNUSED_PARAMETER") label: String): androidx.compose.runtime.State<Float> {
    androidx.compose.runtime.DisposableEffect(Unit) { EffectClock.acquire(); onDispose { EffectClock.release() } }
    return remember(ms) { Phase(ms) }
}

private val ZERO = androidx.compose.runtime.mutableFloatStateOf(0f)

@Composable
private fun LightEffect(e: TileEffect.Light, modifier: Modifier) {
    val pState = loop(5000, "light")
    Canvas(modifier) {
        val p = pState.value
        val breathe = 0.92f + 0.08f * sin(p * 2 * PI).toFloat()
        val lv = e.level.coerceIn(0.05f, 1f)
        val c = Offset(24.dp.toPx(), 24.dp.toPx())
        val r = size.width * (0.55f + 0.45f * lv) * breathe
        drawCircle(Brush.radialGradient(listOf(e.color.copy(alpha = 0.35f + 0.5f * lv), e.color.copy(alpha = 0.12f * lv), Color.Transparent), c, r), r, c)
    }
}

@Composable
private fun ProgressEffect(e: TileEffect.Progress, modifier: Modifier) {
    val pState = if (e.running) loop(2600, "progress") else ZERO
    Canvas(modifier) {
        val w = size.width * e.level.coerceIn(0f, 1f)
        if (w <= 0f) return@Canvas
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.08f))), size = androidx.compose.ui.geometry.Size(w, size.height))
        if (e.running) {
            // Schimmer läuft über den gedruckten Teil
            val x = -w * 0.4f + pState.value * w * 1.4f
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.16f), Color.Transparent), x, x + w * 0.4f),
                size = androidx.compose.ui.geometry.Size(w, size.height))
        }
        drawLine(Color.White.copy(alpha = 0.55f), Offset(w, 0f), Offset(w, size.height), 2.dp.toPx())
    }
}

@Composable
private fun WaterEffect(e: TileEffect.Water, modifier: Modifier) {
    val pState = loop(4200, "water")
    Canvas(modifier) {
        val p = pState.value
        val top = size.height * (1f - e.level.coerceIn(0f, 1f))
        val amp = 3.dp.toPx()
        val path = Path().apply {
            moveTo(0f, size.height)
            var x = 0f
            while (x <= size.width) {
                lineTo(x, top + amp * sin((x / size.width * 2 * PI + p * 2 * PI)).toFloat())
                x += 4f
            }
            lineTo(size.width, size.height); close()
        }
        drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.10f)), top, size.height))
        val back = Path().apply {
            var x = 0f; var first = true
            while (x <= size.width) {
                val y = top - 2.dp.toPx() + amp * sin((x / size.width * 2 * PI - p * 2 * PI + 1.3)).toFloat()
                if (first) { moveTo(x, y); first = false } else lineTo(x, y)
                x += 4f
            }
        }
        drawPath(back, Color.White.copy(alpha = 0.28f), style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun BatteryEffect(e: TileEffect.Battery, modifier: Modifier) {
    // Die ganze Kachel ist der Akku: glänzende Füllung von links (wie der klassische Lade-Akku),
    // grün; unter 20 % rot und langsam blinkend; beim Laden pulsiert sie heller.
    val low = e.level < 0.2f
    val pState = when { e.charging -> loop(1800, "charge"); low -> loop(2400, "low"); else -> ZERO }
    Canvas(modifier) {
        val pulse = 0.5f - 0.5f * cos(pState.value * 2 * PI).toFloat()   // 0..1..0
        // Dezente Tönung der ganzen Kachel, damit der leere Teil nicht leer wirkt
        drawRect((if (low) Color(0xFFD3473F) else Color(0xFF22B01E)).copy(alpha = 0.20f))
        val w = (size.width * e.level.coerceIn(0f, 1f)).let { if (e.level > 0f) it.coerceAtLeast(6.dp.toPx()) else 0f }
        if (w <= 0f) return@Canvas
        val alpha = if (low && !e.charging) 1f - 0.45f * pulse else 1f
        val colors = if (low) listOf(Color(0xFFFF8A7A), Color(0xFFF0322A), Color(0xFFA8160F), Color(0xFFFF4637))
            else listOf(Color(0xFF62E453), Color(0xFF22B01E), Color(0xFF0F7A0E), Color(0xFF29C226))
        clipRect(0f, 0f, w, size.height) {
            drawRect(Brush.verticalGradient(0f to colors[0], 0.40f to colors[1], 0.58f to colors[2], 1f to colors[3]), alpha = alpha)
            // Glanzstreifen oben und feine Kante in der Mitte
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.06f)), size.height * 0.07f, size.height * 0.38f),
                Offset(0f, size.height * 0.07f), Size(w, size.height * 0.31f), alpha = alpha)
            drawRect(Color.Black.copy(alpha = 0.14f), Offset(0f, size.height * 0.5f), Size(w, 2.dp.toPx()), alpha = alpha)
            // Lädt: heller pulsieren
            if (e.charging) drawRect(Color.White.copy(alpha = 0.22f * pulse))
        }
        // Rand der Füllung leicht abgesetzt
        drawRect(Color.White.copy(alpha = 0.35f * alpha), Offset(w - 1.5.dp.toPx(), 0f), Size(1.5.dp.toPx(), size.height))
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
    var tick by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); tick = System.currentTimeMillis() } }
    val twState = loop(6000, "stars")
    val (el, ha) = remember(tick) { sun(ZonedDateTime.now()) }
    Canvas(modifier) {
        val tw = twState.value
        val day = ((el + 6) / 14).toFloat().coerceIn(0f, 1f)        // 0 = Nacht (unter −6°), 1 = Tag (über 8°)
        val dusk = (1f - kotlin.math.abs(el.toFloat() - 1f) / 7f).coerceIn(0f, 1f) // um den Horizont
        val skyTop = lerp(Color(0xFF0B1230), Color(0xFF2E7BD6), day)
        val skyBottom = lerp(lerp(Color(0xFF1B2552), Color(0xFF8CC4F0), day), Color(0xFFF08A4B), dusk * 0.85f)
        drawRect(Brush.verticalGradient(listOf(skyTop, skyBottom)))
        // Sterne, nachts
        if (day < 0.6f) {
            val a = (1f - day / 0.6f)
            val stars = listOf(0.12f to 0.18f, 0.3f to 0.08f, 0.55f to 0.22f, 0.72f to 0.1f, 0.88f to 0.3f, 0.42f to 0.4f, 0.8f to 0.5f, 0.2f to 0.5f, 0.64f to 0.42f, 0.95f to 0.12f)
            stars.forEachIndexed { i, (x, y) ->
                val twinkle = 0.55f + 0.45f * sin((tw + i * 0.37f) * 2 * PI).toFloat()
                drawCircle(Color.White.copy(alpha = a * twinkle * 0.9f), (if (i % 3 == 0) 1.6f else 1.1f).dp.toPx(), Offset(size.width * x, size.height * y))
            }
            // Mond
            drawCircle(Color(0xFFF2EED8).copy(alpha = a), 7.dp.toPx(), Offset(size.width * 0.82f, size.height * 0.24f))
            drawCircle(skyTop.copy(alpha = a), 7.dp.toPx(), Offset(size.width * 0.82f + 3.5.dp.toPx(), size.height * 0.21f))
        }
        // Sonne: links Morgen, rechts Abend, Höhe nach Sonnenstand (Horizont knapp über dem Text)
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
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), size.height * 0.55f, size.height))
    }
}

@Composable
private fun PriceEffect(e: TileEffect.PriceCurve, modifier: Modifier) {
    val pState = loop(2400, "price")
    Canvas(modifier) {
        val p = pState.value
        if (e.values.size < 2) return@Canvas
        val lo = e.values.min(); val hi = e.values.max().let { if (it - lo < 0.01f) lo + 0.01f else it }
        // Ganze Breite mit Rand, damit Kurve und Punkt nirgends angeschnitten werden
        // Über die ganze Kachel, von Rand zu Rand; Fläche darunter bis zum Boden
        val top = 14.dp.toPx(); val bottom = size.height * 0.80f
        val left = 0f; val right = size.width
        fun pt(i: Int) = Offset(left + (right - left) * i / (e.values.size - 1), bottom - (bottom - top) * (e.values[i] - lo) / (hi - lo))
        val path = Path().apply { e.values.indices.forEach { i -> val o = pt(i); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        val fill = Path().apply { addPath(path); lineTo(right, size.height); lineTo(left, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.04f)), top, size.height))
        drawPath(path, Color.White.copy(alpha = 0.7f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        val now = pt(e.now.coerceIn(0, e.values.size - 1))
        drawCircle(Color.White.copy(alpha = 0.35f * (1f - p)), 4.dp.toPx() + 8.dp.toPx() * p, now)
        drawCircle(Color.White, 4.dp.toPx(), now)
    }
}

@Composable
private fun FlowEffect(e: TileEffect.Flow, modifier: Modifier) {
    // Ruhig wie der Wasserstand: eine sanft wogende Leitung, auf der ein weicher Schein entlangzieht
    // (6 s bei wenig Leistung, 3 s ab 3 kW).
    val ms = (6000 - (e.watts.coerceIn(0f, 3000f) / 3000f) * 3000).toInt()
    val pState = loop(ms, "flow")
    val wState = loop(5200, "flowWave")
    Canvas(modifier) {
        val p = pState.value; val w = wState.value
        // Stärke nach Leistung: bei wenig Watt ein schwacher Schein, ab 3 kW hell und breit
        val k = (e.watts / 3000f).coerceIn(0.12f, 1f)
        // Dezente blaue Tönung, kräftiger bei mehr Leistung
        drawRect(Color(0xFF4A90FF).copy(alpha = 0.14f + 0.14f * k))
        val y0 = size.height * 0.42f
        val amp = 2.5.dp.toPx()
        fun y(x: Float) = y0 + amp * sin((x / size.width * 2 * PI + w * 2 * PI)).toFloat()
        val line = Path().apply { var x = 0f; moveTo(0f, y(0f)); while (x <= size.width) { lineTo(x, y(x)); x += 4f } }
        drawPath(line, Color.White.copy(alpha = 0.18f + 0.22f * k), style = Stroke((1.2f + 1.3f * k).dp.toPx()))
        val len = size.width * (0.35f + 0.25f * k)
        val cx = -len / 2 + (size.width + len) * p
        clipRect(cx - len / 2, 0f, cx + len / 2, size.height) {
            drawPath(line, Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f + 0.45f * k), Color.Transparent), cx - len / 2, cx + len / 2),
                style = Stroke((2f + 2f * k).dp.toPx(), cap = StrokeCap.Round))
        }
        val glow = (12f + 14f * k).dp.toPx()
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.2f + 0.4f * k), Color.Transparent), Offset(cx, y(cx)), glow), glow, Offset(cx, y(cx)))
    }
}
@Composable
private fun AirEffect(modifier: Modifier) {
    val pState = loop(2600, "air")
    Canvas(modifier) {
        val p = pState.value
        val rows = listOf(0.22f, 0.36f, 0.50f)
        rows.forEachIndexed { i, fy ->
            val phase = (p + i * 0.33f) % 1f
            val len = size.width * 0.38f
            val x0 = -len + (size.width + len) * phase
            val y0 = size.height * fy
            val path = Path().apply {
                moveTo(x0, y0)
                cubicTo(x0 + len * 0.33f, y0 - 5.dp.toPx(), x0 + len * 0.66f, y0 + 5.dp.toPx(), x0 + len, y0)
            }
            val fade = sin(phase * PI).toFloat()
            drawPath(path, Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f * fade), Color.Transparent), x0, x0 + len),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun BlindsEffect(e: TileEffect.Blinds, modifier: Modifier) {
    val pState = if (e.moving) loop(900, "blinds") else ZERO
    Canvas(modifier) {
        val p = pState.value
        val h = size.height * e.closed.coerceIn(0f, 1f)
        if (h <= 0f) return@Canvas
        val slat = 9.dp.toPx()
        val off = p * slat
        clipRect(0f, 0f, size.width, h) {
            var y = -slat + off
            while (y < h) {
                drawRect(Color.White.copy(alpha = 0.16f), Offset(0f, y), Size(size.width, slat * 0.68f))
                drawRect(Color.Black.copy(alpha = 0.06f), Offset(0f, y + slat * 0.68f), Size(size.width, slat * 0.32f))
                y += slat
            }
        }
        drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, h), Offset(size.width, h), 2.dp.toPx())
    }
}


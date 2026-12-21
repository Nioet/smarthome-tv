package de.oettlin.smarthometv.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.Typography
import de.oettlin.smarthometv.R

/** Radien und Abstände der Kacheln: außen = innen + Abstand (Apple-Regel für verschachtelte Rundungen). */
val ICON_CIRCLE = 28.dp
val TILE_PADDING = 10.dp
val TILE_RADIUS = ICON_CIRCLE / 2 + TILE_PADDING   // 24
/** Im Anordnen-Modus sind die Kacheln gesperrt: nicht auswählbar, nur die Räume. */
val LocalTilesLocked = androidx.compose.runtime.compositionLocalOf { false }

val PANEL_PADDING = 14.dp
val PANEL_RADIUS = TILE_RADIUS + PANEL_PADDING     // 38, konzentrisch zur Kachel

/**
 * Farben wie Best Seat (Ui.setLight dort). Hell/dunkel und Glass liest [BestSeatLook] aus Best Seat;
 * die Werte sind Compose-State, die Oberfläche folgt also sofort.
 */
object BS {
    var light by mutableStateOf(false)
    var glass by mutableStateOf(false)
    /** Regler „Glass opacity“ von Best Seat, 0..100 (Standard 40). */
    var opacity by mutableStateOf(40)

    val Background get() = if (light) Color(0xFFE2E4E9) else Color(0xFF0A0B0E)
    val BackgroundTop get() = Background
    val BackgroundBrush: Brush get() = androidx.compose.ui.graphics.SolidColor(Background)
    val Panel get() = if (light) Color(0xF0F6F7FA) else Color(0xEB22242A)
    /** Kachel und Zeile (Best Seat ROW); bei Glass durchsichtiger bzw. deckender nach dem Regler. */
    val TileOff: Color get() {
        if (!glass) return if (light) Color(0xC8D6D9E0) else Color(0x963C3E46)
        val v = opacity.coerceIn(0, 100)
        val f = if (v <= 40) 0.6f + 0.4f * v / 40 else 1f + 1.5f * (v - 40) / 60f
        return if (light) Color.White.copy(alpha = (88 * f).coerceAtMost(245f) / 255f)
        else {
            val lift = (if (v <= 40) 45f * (40 - v) / 40 else 95f * (v - 40) / 60f) / 255f
            Color(lift, lift, lift, (110 * f).coerceAtMost(212f) / 255f)
        }
    }
    /** Ausgeschaltete Kachel markiert: dieselbe Glasfläche, nur heller. */
    val TileOffFocused: Color get() {
        val c = TileOff
        return if (light) Color.White.copy(alpha = (c.alpha + 0.25f).coerceAtMost(0.95f))
        else Color(c.red + (1 - c.red) * 0.28f, c.green + (1 - c.green) * 0.28f, c.blue + (1 - c.blue) * 0.30f, (c.alpha + 0.12f).coerceAtMost(0.92f))
    }
    val TileOn get() = if (light) Color.White else Color(0xFFECEEF2)   // Best Seat ROW_FOCUSED
    val TileOnFocused get() = TileOn
    val Text get() = if (light) Color(0xFF16181C) else Color.White
    val TextDim get() = if (light) Color(0xFF60646E) else Color(0xFFA0A4AC)
    val TextOnLight = Color(0xFF101216)    // Best Seat TEXT_ON_FOCUS
    val TextDimOnLight get() = if (light) Color(0xFF60646E) else Color(0xFF50545C)
    val Button get() = if (light) Color(0xFFE5E5EA) else Color(0xFF2C2C2E)
    val Accent = Color(0xFF4A90FF)         // Best Seat ACCENT
    val Warn = Color(0xFFFF6B5E)
    val Lamp = Color(0xFFFFB524)
    val Fan = Color(0xFF34C3D9)
    val Water = Color(0xFF4A90FF)
    val Warm = Color(0xFFFF8A3D)

    /** Radius der Gerätekacheln: Best Seat 12 dp, mit Glass runder. */
    val tileRadius get() = if (glass) 24.dp else 12.dp
    /** Radius der Zeilen in Listen: Best Seat 9 dp, mit Glass als Pille. */
    val rowRadius get() = if (glass) 26.dp else 9.dp
    /** Lichtkante bei Glass: oben hell, unten schwach (wie Glass.edge in Best Seat). */
    val glassEdge: BorderStroke? get() = if (!glass) null else BorderStroke(1.dp, Brush.verticalGradient(
        listOf(Color.White.copy(alpha = if (light) 0.55f else 0.30f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = if (light) 0.25f else 0.10f))))
}

/**
 * Hintergrund wie ein unscharfes Bild hinter dem Glas von Best Seat: dunkle Grundfläche mit weichen Farbflächen
 * (blau oben links, violett rechts, warm unten). Hell: dieselben Farben als Pastell.
 */
/** [dim]: dunkler, ruhiger Hintergrund (Einstellungen), damit die Liste besser lesbar ist. */
fun Modifier.bestSeatBackground(dim: Boolean = false): Modifier = this.drawWithCache {
    // Einmal in ein Bild zeichnen: vier bildschirmgroße Verläufe in jedem Bild der Effekte überforderten den
    // Grafikchip des TV (70 ms pro Bild), ein fertiges Bild kostet fast nichts.
    val w = size.width.toInt().coerceAtLeast(1); val h = size.height.toInt().coerceAtLeast(1)
    val light = BS.light
    val img = androidx.compose.ui.graphics.ImageBitmap(w, h)
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(img), size) {
        drawRect(BS.Background)
        val a = (if (light) 0.30f else 0.55f) * (if (dim) 0.4f else 1f)
        val r = maxOf(size.width, size.height)
        fun glow(c: Color, x: Float, y: Float, radius: Float) = drawRect(
            Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.35f), Color.Transparent),
                center = Offset(size.width * x, size.height * y), radius = r * radius))
        glow(Color(0xFF2A5BD7), 0.12f, 0.10f, 0.55f)   // blau
        glow(Color(0xFF8A3FD1), 0.92f, 0.35f, 0.50f)   // violett
        glow(Color(0xFFD9643A), 0.45f, 1.05f, 0.55f)   // warm
        glow(Color(0xFF1E9C9A), 0.95f, 1.00f, 0.35f)   // türkis
    }
    onDrawBehind { drawImage(img) }
}

/** Liest das Design von Best Seat (content://tv.bestseat.launcher.theme: light, glass, opacity). */
object BestSeatLook {
    fun apply(ctx: android.content.Context) {
        runCatching {
            ctx.contentResolver.query(android.net.Uri.parse("content://tv.bestseat.launcher.theme"), null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    BS.light = c.getInt(c.getColumnIndexOrThrow("light")) == 1
                    BS.glass = c.getInt(c.getColumnIndexOrThrow("glass")) == 1
                    BS.opacity = c.getInt(c.getColumnIndexOrThrow("opacity"))
                }
            }
        }
    }
}

/** Inter, die Standardschrift von Best Seat (variable Schrift, Gewicht über die Achse "wght"). */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Inter = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    }
)

fun interTypography(): Typography {
    val b = Typography()
    return Typography(
        displayLarge = b.displayLarge.copy(fontFamily = Inter),
        displayMedium = b.displayMedium.copy(fontFamily = Inter),
        displaySmall = b.displaySmall.copy(fontFamily = Inter),
        headlineLarge = b.headlineLarge.copy(fontFamily = Inter),
        headlineMedium = b.headlineMedium.copy(fontFamily = Inter),
        headlineSmall = b.headlineSmall.copy(fontFamily = Inter),
        titleLarge = b.titleLarge.copy(fontFamily = Inter),
        titleMedium = b.titleMedium.copy(fontFamily = Inter),
        titleSmall = b.titleSmall.copy(fontFamily = Inter),
        bodyLarge = b.bodyLarge.copy(fontFamily = Inter),
        bodyMedium = b.bodyMedium.copy(fontFamily = Inter),
        bodySmall = b.bodySmall.copy(fontFamily = Inter),
        labelLarge = b.labelLarge.copy(fontFamily = Inter),
        labelMedium = b.labelMedium.copy(fontFamily = Inter),
        labelSmall = b.labelSmall.copy(fontFamily = Inter),
    )
}

/**
 * Farbsystem der Kacheln: die Farbe sagt, was der Zustand bedeutet.
 * Lichter sind aus schwarz und an gelb; alles andere ist ganz in der Farbe seines Zustands.
 */
enum class Tone(val color: Color, val darkText: Boolean = false) {
    OFF(Color(0x24FFFFFF)),
    GOOD(Color(0xFF3BA761)),          // gut, günstig, OK, fertig
    WARN(Color(0xFFD88618)),          // Achtung
    BAD(Color(0xFFD3473F)),           // schlecht, teuer, Fehler
    ACTIVE(Color(0xFF227CE7)),        // läuft
    LIGHT(Color(0xFFE7C622), true),   // Licht an, Sonne
    AIR(Color(0xFF40A1C5)),           // Luft, Wasser an
    COFFEE(Color(0xFF9C6B3E)),        // Kaffee an
}

/** Raumfläche: 80 % Weiß, darauf dunkle Überschrift. */
val ROOM_BG = Color.White.copy(alpha = 0.80f)

/**
 * Gerätekachel wie in Apple Home: Symbol oben, Name und Zustand unten, ganz in der Farbe des Zustands.
 * Ohne [tone] gilt: warn → rot, an → gelb (Licht) bzw. blau, sonst aus.
 */
@Composable
fun AccessoryTile(
    icon: ImageVector,
    tint: Color,
    name: String,
    status: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    warn: Boolean = false,
    tone: Tone? = null,
    onLongClick: (() -> Unit)? = null,
    /** Bewegtes Bild hinter dem Inhalt (Licht, Wasser, Strom, Himmel …), siehe [TileEffect]. */
    effect: TileEffect? = null,
    /** Meldet diese Kachel, wenn das Schalten des Geräts nicht geklappt hat? (nur die, die auch schaltet) */
    showsFailure: Boolean = true,
    onClick: () -> Unit,
) {
    val key = LocalTileKey.current
    val stale = LocalStale.current
    val failures by de.oettlin.smarthometv.SwitchFeedback.failed.collectAsState()
    val failed = showsFailure && key.isNotEmpty() && key in failures
    val t = when {
        failed -> Tone.BAD
        warn -> Tone.BAD
        tone != null -> tone
        on && tint == BS.Lamp -> Tone.LIGHT
        on -> Tone.ACTIVE
        else -> Tone.OFF
    }
    // Wie die Kacheln im Kontrollzentrum von Best Seat: grau (bzw. Glas), im Fokus weiß mit dunkler Schrift.
    // Der Zustand steckt im farbigen Symbolkreis.
    val shape = RoundedCornerShape(BS.tileRadius)
    // Nach langem OK schickt das System beim Loslassen noch einen Klick: den schlucken,
    // sonst schaltet z. B. die Kaffeemaschine ein, obwohl man nur ins Menü wollte.
    var longPressed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val locked = LocalTilesLocked.current
    val id = "$key/$name"
    val requester = remember { FocusRequester() }
    if (key.isNotEmpty()) androidx.compose.runtime.DisposableEffect(id) {
        TileFocus.register(id, requester)
        onDispose { TileFocus.unregister(id, requester) }
    }
    // Farbwechsel (geschaltet, markiert) weich überblenden. Die Farbe wird erst beim Zeichnen gelesen: kein Neuaufbau je Bild.
    val fill = androidx.compose.animation.animateColorAsState(when {
        // Ganz in der Farbe des Zustands; aus = Fläche wie in Best Seat. Bei Glass scheint der Hintergrund auch durch die farbige Fläche ein wenig durch.
        // Aus und markiert: nur heller, das Glas bleibt erkennbar
        t == Tone.OFF -> if (focused) BS.TileOffFocused else BS.TileOff
        focused -> androidx.compose.ui.graphics.lerp(t.color, Color.White, 0.12f)
        BS.glass -> t.color.copy(alpha = 0.86f)
        else -> t.color
    }, androidx.compose.animation.core.tween(200), label = "tile")
    val dim = androidx.compose.animation.core.animateFloatAsState(if (stale != null) 0.55f else 1f, androidx.compose.animation.core.tween(300), label = "stale")
    Surface(
        // Mit dem gespeicherten Stand nicht schalten: „umschalten“ könnte sonst das Falsche tun
        onClick = { if (longPressed) longPressed = false else if (stale == null) onClick() },
        onLongClick = onLongClick?.let { lc -> { if (stale == null) { longPressed = true; lc() } } },
        modifier = modifier.graphicsLayer { alpha = dim.value }.focusRequester(requester).focusProperties { canFocus = !locked }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused && key.isNotEmpty()) TileFocus.last = id }
            .size(width = 156.dp, height = 96.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            // Die Farbe zeichnet der Inhalt selbst (überblendet, siehe fill)
            containerColor = Color.Transparent, focusedContainerColor = Color.Transparent, pressedContainerColor = Color.Transparent,
        ),
        border = BS.glassEdge?.let { ClickableSurfaceDefaults.border(border = Border(it, shape = shape), focusedBorder = Border(it, shape = shape)) }
            ?: ClickableSurfaceDefaults.border(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f, pressedScale = 0.96f),
    ) {
        val off = t == Tone.OFF
        val sky = effect?.opaque == true
        val fg = when {
            sky -> Color.White
            off -> BS.Text
            t.darkText -> Color(0xFF3D2E00)
            else -> Color.White
        }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(fill.value) }) {
        effect?.let { TileEffectLayer(it, Modifier.matchParentSize()) }
        // Glas über der Fläche (auch über der farbigen): Glanz oben, wie Glass in Best Seat
        Column(Modifier.fillMaxSize().then(if (BS.glass) Modifier.background(Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (off) 0.10f else 0.24f), 0.5f to Color.White.copy(alpha = 0.03f), 1f to Color.Transparent)) else Modifier)
            .padding(TILE_PADDING)) {
            Box(
                Modifier
                    .size(ICON_CIRCLE)
                    .background(
                        when {
                            sky -> Color.White.copy(alpha = 0.22f)
                            off && BS.light -> Color.Black.copy(alpha = 0.08f)
                            t.darkText -> Color.Black.copy(alpha = 0.12f)
                            else -> Color.White.copy(alpha = 0.22f)
                        },
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            // Auf der Akku-Füllung (und dem Himmel) ein weicher Schatten, damit die Schrift auf jeder Füllhöhe lesbar bleibt
            val shadow = if (effect is TileEffect.Battery || sky) androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 6f)) else androidx.compose.ui.text.TextStyle.Default
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg, style = shadow)
            Text(if (failed || stale?.failed == true) "Nicht erreichbar" else status, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = shadow,
                color = if (off && !sky && effect !is TileEffect.Battery) BS.TextDim else fg.copy(alpha = if (effect is TileEffect.Battery) 1f else 0.85f))
        }
        // Langes OK öffnet mehr: drei Punkte oben rechts
        if (onLongClick != null) Icon(Icons.Rounded.MoreHoriz, contentDescription = "Mehr mit langem OK", tint = fg.copy(alpha = if (focused) 0.95f else 0.5f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp).size(18.dp))
        }
    }
}

/** Kleine Statuspille unter der Überschrift, ganz in der Farbe ihres Zustands. */
@Composable
fun SummaryPill(icon: ImageVector, tone: Tone, text: String) {
    // Wie die Pille neben der Uhr in Best Seat: neutrale Fläche, nur das Symbol zeigt den Zustand
    androidx.compose.foundation.layout.Row(
        Modifier
            .background(BS.TileOff, RoundedCornerShape(50))
            .then(BS.glassEdge?.let { Modifier.border(it, RoundedCornerShape(50)) } ?: Modifier)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (tone == Tone.OFF) BS.Text else tone.color, modifier = Modifier.size(16.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = BS.Text)
    }
}

/** Bewertung von Messwerten für das Farbsystem. */
fun temperatureTone(c: Double): Tone = when { c in 18.0..23.0 -> Tone.GOOD; c in 16.0..26.0 -> Tone.WARN; else -> Tone.BAD }
fun humidityTone(p: Int): Tone = when { p in 40..60 -> Tone.GOOD; p in 30..70 -> Tone.WARN; else -> Tone.BAD }
fun batteryTone(soc: Double?): Tone = when { soc == null -> Tone.OFF; soc >= 50 -> Tone.GOOD; soc >= 20 -> Tone.WARN; else -> Tone.BAD }
fun priceTone(level: String?): Tone = when (level) {
    "VERY_CHEAP", "CHEAP" -> Tone.GOOD
    "NORMAL" -> Tone.WARN
    "EXPENSIVE", "VERY_EXPENSIVE" -> Tone.BAD
    else -> Tone.OFF
}

/** Kachel mit Titel – für die Einstellungen. */
@Composable
fun Tile(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .background(BS.Panel, RoundedCornerShape(20.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BS.TextDim)
        content()
    }
}

/** Knopf im Stil von Best Seat: grau, im Fokus weiß; "selected" hebt die aktive Option hervor. */
@Composable
fun ChipButton(
    label: String,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) BS.Accent else BS.Button,
            contentColor = BS.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = BS.TextOnLight,
        ),
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
fun BigValue(value: String, unit: String = "", color: Color = BS.Text) {
    Text(
        text = value + if (unit.isNotEmpty()) "\u00A0$unit" else "",
        maxLines = 1,
        softWrap = false,
        fontSize = 34.sp,
        fontWeight = FontWeight.Light,
        color = color,
    )
}

@Composable
fun Hint(text: String, color: Color = BS.TextDim) {
    Text(text, fontSize = 14.sp, color = color)
}

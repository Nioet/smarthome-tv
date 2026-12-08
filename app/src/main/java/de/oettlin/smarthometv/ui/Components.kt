package de.oettlin.smarthometv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** Farben wie Best Seat (dunkles Design), Aufbau wie Apple Home. */
object BS {
    val Background = Color(0xFF0A0B0E)
    val BackgroundTop = Color(0xFF1B2130)
    /** Farbverlauf aus dem Logo: Orange unten links, Pink in der Mitte, Lila oben rechts. */
    val BackgroundBrush = Brush.linearGradient(
        0f to Color(0xFFF0452A),
        0.5f to Color(0xFFCB4F8C),
        1f to Color(0xFF9D2BF0),
        start = Offset(0f, Float.POSITIVE_INFINITY),
        end = Offset(Float.POSITIVE_INFINITY, 0f),
    )
    val Panel = Color(0xEB22242A)          // Best Seat PANEL
    val TileOff = Color(0x963C3E46)        // Best Seat ROW
    val TileOffFocused = Color(0xD25A5D66)
    val TileOn = Color(0xFFECEEF2)         // Best Seat ROW_FOCUSED
    val TileOnFocused = Color.White
    val Text = Color.White
    val TextDim = Color(0xFFA0A4AC)        // Best Seat TEXT_DIM
    val TextOnLight = Color(0xFF101216)    // Best Seat TEXT_ON_FOCUS
    val TextDimOnLight = Color(0xFF50545C) // Best Seat TEXT_DIM_FOCUSED
    val Button = Color(0xFF2C2C2E)         // Best Seat BUTTON
    val Accent = Color(0xFF4A90FF)         // Best Seat ACCENT
    val Warn = Color(0xFFFF6B5E)
    val Lamp = Color(0xFFFFB524)
    val Fan = Color(0xFF34C3D9)
    val Water = Color(0xFF4A90FF)
    val Warm = Color(0xFFFF8A3D)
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
    OFF(Color.Black.copy(alpha = 0.75f)),
    GOOD(Color(0xFF3BA761)),          // gut, günstig, OK, fertig
    WARN(Color(0xFFD88618)),          // Achtung
    BAD(Color(0xFFD3473F)),           // schlecht, teuer, Fehler
    ACTIVE(Color(0xFF227CE7)),        // läuft
    LIGHT(Color(0xFFE7C622), true),   // Licht an, Sonne
    AIR(Color(0xFF40A1C5)),           // Luft, Wasser an
    COFFEE(Color(0xFF9C6B3E)),        // Kaffee an
}

/** Etwas heller für den Fokus. */
private fun Tone.focused(): Color =
    if (this == Tone.OFF) Color.Black.copy(alpha = 0.88f) else androidx.compose.ui.graphics.lerp(color, Color.White, 0.12f)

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
    onClick: () -> Unit,
) {
    val t = when {
        warn -> Tone.BAD
        tone != null -> tone
        on && tint == BS.Lamp -> Tone.LIGHT
        on -> Tone.ACTIVE
        else -> Tone.OFF
    }
    // Konzentrisch wie bei Apple: Kachelradius = Symbolkreis-Radius (14) + Abstand (10)
    val shape = RoundedCornerShape(TILE_RADIUS)
    // Nach langem OK schickt das System beim Loslassen noch einen Klick: den schlucken,
    // sonst schaltet z. B. die Kaffeemaschine ein, obwohl man nur ins Menü wollte.
    var longPressed by remember { mutableStateOf(false) }
    val locked = LocalTilesLocked.current
    Surface(
        onClick = { if (longPressed) longPressed = false else onClick() },
        onLongClick = onLongClick?.let { lc -> { longPressed = true; lc() } },
        modifier = modifier.focusProperties { canFocus = !locked }.size(width = 156.dp, height = 96.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = t.color,
            focusedContainerColor = t.focused(),
            pressedContainerColor = t.color,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        val fg = if (t.darkText) Color(0xFF3D2E00) else Color.White
        Column(Modifier.padding(TILE_PADDING)) {
            Box(
                Modifier
                    .size(ICON_CIRCLE)
                    .background(if (t.darkText) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg)
            Text(status, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg.copy(alpha = 0.85f))
        }
    }
}

/** Kleine Statuspille unter der Überschrift, ganz in der Farbe ihres Zustands. */
@Composable
fun SummaryPill(icon: ImageVector, tone: Tone, text: String) {
    val fg = if (tone.darkText) Color(0xFF3D2E00) else Color.White
    androidx.compose.foundation.layout.Row(
        Modifier
            .background(tone.color, RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg)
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

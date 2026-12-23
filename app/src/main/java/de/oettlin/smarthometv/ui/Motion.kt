package de.oettlin.smarthometv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import de.oettlin.smarthometv.Stale

/** Schnell los, sanft aus: für alles, was erscheint. */
val EaseOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * Unterscheidet kurzes und langes OK. Kurz zählt beim Loslassen, lang schon beim Halten (erste Tastenwiederholung);
 * das Loslassen danach löst nichts mehr aus. Ein Loslassen ohne eigenes Drücken (kommt von einer anderen Ansicht) zählt nicht.
 */
class OkPress {
    private var down = false
    fun handle(e: androidx.compose.ui.input.key.KeyEvent, short: () -> Unit, long: () -> Unit): Boolean {
        if (e.key !in OK_KEYS) return false
        when (e.type) {
            KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) down = true else if (down) { down = false; long() }
            KeyEventType.KeyUp -> if (down) { down = false; if (!e.nativeKeyEvent.isCanceled) short() }
        }
        return true
    }
}

/**
 * Für alle Fenster: kurz einblenden. Öffnet ein langes OK das Fenster, ist die Taste noch gedrückt; ihr Halten und Loslassen
 * gehört nicht dem Fenster (sonst schaltete es den ersten Knopf, meist „Ausschalten“). Erst ein neues Drücken zählt.
 */
fun Modifier.popIn(): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(120)) }
    val fresh = remember { booleanArrayOf(false) }
    onPreviewKeyEvent { e ->
        if (e.key !in OK_KEYS || fresh[0]) false
        else if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) { fresh[0] = true; false }
        else true
    }.graphicsLayer { alpha = a.value }
}

/** Öffnet das Menü einer Kachel (Schlüssel aus dem Katalog). */
val LocalTileMenu = staticCompositionLocalOf<((String) -> Unit)?> { null }
/** Schalter, die als Licht oder Lüfter erscheinen. */
val LocalShowAs = androidx.compose.runtime.compositionLocalOf<Map<String, de.oettlin.smarthometv.ShowAs>> { emptyMap() }

/** In den Fenstern der Geräte: führt zum Kachel-Menü (ausblenden, verschieben, Raum). */
@Composable
fun TileMenuChip(key: String) {
    val open = LocalTileMenu.current ?: return
    ChipButton("Kachel anpassen …") { open(key) }
}

/** Gerät, zu dem eine Kachel gehört (Schlüssel aus dem Katalog), und ob sie noch den gespeicherten Stand zeigt. */
val LocalTileKey = staticCompositionLocalOf { "" }
val LocalStale = staticCompositionLocalOf<Stale?> { null }

/** Merkt sich die zuletzt ausgewählte Kachel, damit die Startseite dort weitermacht. */
object TileFocus {
    private val tiles = LinkedHashMap<String, FocusRequester>()
    var last = ""

    fun register(id: String, r: FocusRequester) { tiles[id] = r }
    fun unregister(id: String, r: FocusRequester) { if (tiles[id] === r) tiles.remove(id) }
    fun request(id: String): Boolean = tiles[id]?.let { r -> runCatching { r.requestFocus() }.isSuccess } ?: false
    fun requestFirst(): Boolean = tiles.keys.firstOrNull()?.let { request(it) } ?: false
}

/**
 * Regler für 0–100 %: links/rechts ändert in Schritten, gedrückt halten geht schneller. Der Wert läuft sofort mit,
 * gesendet wird erst nach einer kurzen Pause, damit die Lampe nicht jeden Zwischenschritt bekommt.
 */
@Composable
fun LevelSlider(value: Int, modifier: Modifier = Modifier, min: Int = 1, step: Int = 5, color: Color = Tone.LIGHT.color, onChange: (Int) -> Unit) {
    var local by remember { mutableStateOf<Int?>(null) }
    var focused by remember { mutableStateOf(false) }
    val send by rememberUpdatedState(onChange)
    val shown = local ?: value
    LaunchedEffect(local) {
        val v = local ?: return@LaunchedEffect
        kotlinx.coroutines.delay(180); send(v)
        kotlinx.coroutines.delay(2_000); local = null   // danach gilt wieder, was das Gerät meldet
    }
    val latest = remember { intArrayOf(-1, -1) }   // eingestellt, schon gesendet
    DisposableEffect(Unit) { onDispose { if (latest[0] >= 0 && latest[0] != latest[1]) send(latest[0]) } }
    LaunchedEffect(local) { val v = local ?: return@LaunchedEffect; latest[0] = v; kotlinx.coroutines.delay(180); latest[1] = v }
    val fill = shown.coerceIn(0, 100) / 100f
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.width(430.dp).height(44.dp)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { e ->
                    val dir = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onKeyEvent false }
                    if (e.type == KeyEventType.KeyDown) {
                        val by = if (e.nativeKeyEvent.repeatCount > 6) step * 2 else step
                        val next = shown + dir * by
                        // auf runde Schritte einrasten (43 % → 45 % statt 48 %)
                        local = (if (dir > 0) next / step * step else (next + step - 1) / step * step).coerceIn(min, 100)
                    }
                    true
                }
                .focusable()
                .border(if (focused) 3.dp else 0.dp, if (focused) (if (BS.light) BS.Accent else Color.White) else Color.Transparent, RoundedCornerShape(16.dp))
                .padding(5.dp).clip(RoundedCornerShape(12.dp)).background(BS.Button),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth().graphicsLayer {
                scaleX = fill; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }.background(color))
        }
        Text("$shown %", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = BS.Text, maxLines = 1, modifier = Modifier.width(80.dp))
    }
}

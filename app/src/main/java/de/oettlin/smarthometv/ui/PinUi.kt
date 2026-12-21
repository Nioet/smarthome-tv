package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.oettlin.smarthometv.PinLock
import kotlinx.coroutines.delay

/**
 * PIN entry with an on-screen keypad (D-pad friendly); number keys and Backspace of the remote work too.
 * [onSubmit] returns an error text to show (and clears the entry), or null when accepted (the entry is cleared either way).
 */
@Composable
fun PinDialog(title: String, hint: String, onCancel: () -> Unit, autoLen: Int? = null, focusOkAtMin: Boolean = false, onSubmit: (String) -> String?) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PinPad(title, hint, onCancel, autoLen, focusOkAtMin, onSubmit)
    }
}

@Composable
fun PinPad(title: String, hint: String, onCancel: () -> Unit, autoLen: Int? = null, focusOkAtMin: Boolean = false, onSubmit: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val okKey = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }

    fun back() { pin = pin.dropLast(1); error = null }
    fun submit() {
        if (pin.length < PinLock.MIN) { error = "Mindestens ${PinLock.MIN} Ziffern"; return }
        error = onSubmit(pin)
        pin = ""
    }
    fun add(d: String) {
        if (pin.length >= PinLock.MAX) return
        pin += d; error = null
        // Known PIN length: the last digit confirms by itself. Otherwise jump to OK once a valid length is reached.
        if (autoLen != null) { if (pin.length == autoLen) submit() }
        else if (focusOkAtMin && pin.length >= PinLock.MIN) runCatching { okKey.requestFocus() }
    }

    Column(
        Modifier
            .popIn()
            .width(420.dp)
            .background(BS.Panel, RoundedCornerShape(28.dp))
            .padding(28.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val digit = when (e.key) {
                    Key.Zero, Key.NumPad0 -> "0"; Key.One, Key.NumPad1 -> "1"; Key.Two, Key.NumPad2 -> "2"
                    Key.Three, Key.NumPad3 -> "3"; Key.Four, Key.NumPad4 -> "4"; Key.Five, Key.NumPad5 -> "5"
                    Key.Six, Key.NumPad6 -> "6"; Key.Seven, Key.NumPad7 -> "7"; Key.Eight, Key.NumPad8 -> "8"
                    Key.Nine, Key.NumPad9 -> "9"; else -> null
                }
                when {
                    digit != null -> { add(digit); true }
                    e.key == Key.Backspace || e.key == Key.Delete -> { back(); true }
                    else -> false
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BS.Text)
        Text(hint, fontSize = 14.sp, color = BS.TextDim)
        Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(pin.length.coerceAtLeast(PinLock.MIN)) { i ->
                Box(Modifier.size(14.dp).background(if (i < pin.length) BS.Accent else BS.TileOff, CircleShape))
            }
        }
        Text(error ?: " ", fontSize = 13.sp, color = BS.Warn)
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"))
        rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { c, k ->
                    val mod = if (r == 0 && c == 0) Modifier.focusRequester(first) else if (k == "OK") Modifier.focusRequester(okKey) else Modifier
                    PadKey(k, mod) { when (k) { "⌫" -> back(); "OK" -> submit(); else -> add(k) } }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        PadKey("Abbrechen", Modifier.width(250.dp), onClick = onCancel)
    }
}

@Composable
private fun PadKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.then(if (label == "Abbrechen") Modifier else Modifier.width(80.dp)).height(52.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BS.TileOff,
            focusedContainerColor = Color.White,
            contentColor = BS.Text,
            focusedContentColor = BS.TextOnLight,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Full-screen PIN prompt shown instead of Settings. */
@Composable
fun PinGate(app: de.oettlin.smarthometv.App, onUnlocked: () -> Unit, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val len = PinLock.length(app.prefs)
        PinPad("Einstellungen", "PIN eingeben", onCancel, autoLen = len, focusOkAtMin = len == null) { pin ->
            if (PinLock.verify(app.prefs, pin)) { onUnlocked(); null }
            else PinLock.lockLeftSec().let { if (it > 0) "Zu viele Versuche – gesperrt für $it s" else "Falscher PIN" }
        }
    }
}

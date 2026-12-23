package de.oettlin.smarthometv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.delay

// Zeilen, aus denen alle Einstellungsseiten bestehen.

@Composable
internal fun Header(text: String) {
    Text(text.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BS.TextDim,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 4.dp))
}

@Composable
internal fun Note(text: String?, warn: Boolean = false) {
    if (text.isNullOrBlank()) return
    Text(text, fontSize = 13.sp, color = if (warn) BS.Warn else BS.TextDim, modifier = Modifier.padding(start = 4.dp))
}

/** Zeile im Stil von Best Seat: grau, im Fokus weiß. */
@Composable
internal fun RowSurface(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable (focusedLight: Boolean) -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(52.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(BS.rowRadius)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BS.TileOff,
            focusedContainerColor = BS.TileOn,
            contentColor = BS.Text,
            focusedContentColor = BS.TextOnLight,
            disabledContainerColor = BS.TileOff.copy(alpha = 0.3f),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) { content(false) }
}

@Composable
internal fun ActionRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    RowSurface(onClick, enabled = enabled) {
        Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = BS.Accent.takeIf { enabled } ?: BS.TextDim)
        }
    }
}

@Composable
internal fun ToggleRow(label: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    // Sofort umspringen, auch wenn der Aufrufer nur eine Einstellung schreibt und nichts neu zeichnet
    var shown by remember(on) { mutableStateOf(on) }
    RowSurface({ shown = !shown; onChange(shown) }, modifier = modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            // Schalter wie in tvOS
            Box(
                Modifier.width(46.dp).height(26.dp)
                    .background(if (shown) BS.Accent else if (BS.light) Color(0xFFAAAEB6) else Color(0xFF60626A), RoundedCornerShape(13.dp)),
                contentAlignment = if (shown) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(Modifier.padding(3.dp).width(20.dp).height(20.dp).background(Color.White, RoundedCornerShape(10.dp)))
            }
        }
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 16.sp, color = BS.Text)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 15.sp, color = BS.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Eingabezeile: zeigt den Wert; erst OK öffnet das Textfeld mit Tastatur.
 * Fertig (✓), Zurück oder Schließen der Tastatur übernimmt den Wert und kehrt zur Zeile zurück.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun EditRow(label: String, valueIn: String, secret: Boolean = false, modifier: Modifier = Modifier, onCommit: (String) -> Unit) {
    // Prefs sind kein Compose-State: ohne lokalen Wert bliebe die Zeile nach dem Speichern leer,
    // bis zufällig etwas anderes (z. B. der Verbindungsstatus) die Seite neu zeichnet.
    var value by remember(valueIn) { mutableStateOf(valueIn) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember(valueIn) { mutableStateOf(valueIn) }
    val rowFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    var wasEditing by remember { mutableStateOf(false) }

    fun finish() {
        if (!editing) return
        editing = false
        if (draft != value) {
            val v = draft.trim()
            value = v
            draft = v
            onCommit(v)
        }
    }

    if (!editing) {
        RowSurface(onClick = { draft = value; editing = true }, modifier = modifier.focusRequester(rowFocus)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 16.sp)
                Spacer(Modifier.width(24.dp))
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        value.isBlank() -> "nicht gesetzt"
                        secret -> "•".repeat(10) + " (${value.length} Zeichen)"
                        else -> value
                    },
                    fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 560.dp),
                    color = Color.Unspecified.takeIf { value.isNotBlank() } ?: BS.TextDim,
                )
            }
        }
        LaunchedEffect(Unit) {
            if (wasEditing) { wasEditing = false; delay(50); runCatching { rowFocus.requestFocus() } }
        }
    } else {
        val imeVisible = WindowInsets.isImeVisible
        val keyboard = LocalSoftwareKeyboardController.current
        var shownAt by remember { mutableStateOf(0L) }
        LaunchedEffect(imeVisible) {
            val now = android.os.SystemClock.uptimeMillis()
            when {
                imeVisible -> if (shownAt == 0L) shownAt = now
                shownAt == 0L -> Unit
                // Das Loslassen der OK-Taste schließt die Tastatur sofort wieder: dann erneut öffnen
                now - shownAt < 900 -> { delay(80); keyboard?.show() }
                else -> finish() // Tastatur vom Nutzer geschlossen: Wert übernehmen
            }
        }
        LaunchedEffect(Unit) {
            wasEditing = true
            delay(50)
            runCatching { fieldFocus.requestFocus() }
            delay(50)
            keyboard?.show()
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(Color.White, RoundedCornerShape(BS.rowRadius))
                .border(2.dp, BS.Accent, RoundedCornerShape(BS.rowRadius))
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 16.sp, color = BS.TextOnLight)
            Spacer(Modifier.width(24.dp))
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                textStyle = TextStyle(color = BS.TextOnLight, fontSize = 15.sp, fontFamily = Inter),
                cursorBrush = SolidColor(BS.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fieldFocus)
                    .onPreviewKeyEvent { e ->
                        if (e.key == Key.Back && e.type == KeyEventType.KeyUp) { finish(); true } else false
                    },
            )
        }
    }
}

/** „In Apple Home zeigen“ für einen Dienst (nur sichtbar, wenn die HomeKit-Brücke an ist). */
@Composable
internal fun HomeKitRow(bridgeOn: Boolean, initial: Boolean, label: String, onChange: (Boolean) -> Unit) {
    if (!bridgeOn) return
    var on by remember { mutableStateOf(initial) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ToggleRow(label, on) { on = it; onChange(it); BridgeService.restart(ctx) }
}

/** Zeile der Übersicht: Name links, Zustand rechts, öffnet die Unterseite. */
@Composable
internal fun PageRow(label: String, status: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    RowSurface(onClick, modifier = modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Text(status, fontSize = 15.sp)
            Text("  ›", fontSize = 18.sp)
        }
    }
}

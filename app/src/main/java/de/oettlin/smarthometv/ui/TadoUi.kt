package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.tado.TadoRoom
import java.util.Locale

fun degrees(v: Double) = String.format(Locale.GERMANY, "%.1f°", v)

fun tadoStatus(r: TadoRoom): String = when {
    !r.online -> "Nicht erreichbar"
    r.openWindow -> "Fenster offen"
    else -> listOfNotNull(r.temperature?.let(::degrees), if (r.target == null) "aus" else "Ziel ${degrees(r.target)}").joinToString(" · ")
}

@Composable
fun TadoTile(r: TadoRoom, onOpen: () -> Unit) {
    AccessoryTile(Icons.Rounded.Thermostat, BS.Warm, "Heizung", tadoStatus(r), on = false, warn = !r.online,
        tone = when { !r.online -> null; r.openWindow -> Tone.WARN; r.heating > 0 -> Tone.HEAT; r.target != null -> Tone.INFO; else -> Tone.OFF },
        onLongClick = onOpen, onClick = onOpen)
}

@Composable
fun TadoDialog(app: App, r: TadoRoom, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(640.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text("Heizung ${r.name}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(listOfNotNull(r.temperature?.let { "Jetzt ${degrees(it)}" }, r.humidity?.let { "${it.toInt()} % Luftfeuchtigkeit" },
                    if (r.heating > 0) "heizt mit ${r.heating} %" else null, if (r.manual) "von Hand eingestellt" else "nach Zeitplan").joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            }
            if (r.openWindow) Text("Fenster offen: die Heizung pausiert.", fontSize = 15.sp, color = BS.Warn)
            if (r.editable) {
                fun step(d: Double) = app.tado.setTarget(r, ((r.target ?: 18.0) + d).coerceIn(5.0, 25.0))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ChipButton("Kälter") { step(-0.5) }
                    Text(r.target?.let(::degrees) ?: "Aus", fontSize = 40.sp, fontWeight = FontWeight.Light, color = BS.Text, textAlign = TextAlign.Center, modifier = Modifier.width(130.dp))
                    ChipButton("Wärmer", modifier = Modifier.focusRequester(focus)) { step(0.5) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChipButton("Nach Zeitplan", selected = !r.manual) { app.tado.resume(r) }
                    ChipButton("Ausschalten", selected = r.target == null) { app.tado.setTarget(r, null) }
                    TileMenuChip("tado:${r.id}")
                }
                Text("Gilt bis zum nächsten Wechsel im Zeitplan.", fontSize = 13.sp, color = BS.TextDim)
            } else TileMenuChip("tado:${r.id}")
        }
    }
}

@Composable
internal fun TadoPage(app: App) {
    val tado by app.tado.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
    ToggleRow("tado° nutzen", modules.tado) { app.prefs.tadoEnabled = it; app.applyModules() }
    if (!modules.tado) return
    if (!tado.loggedIn) ActionRow(if (tado.login != null) "Anmeldung läuft – Code ${tado.login!!.userCode}" else "Bei tado° anmelden") { app.tado.startLogin() }
    else {
        InfoRow("Status", if (tado.rooms.isNotEmpty()) "Verbunden · ${tado.rooms.size} Räume" else tado.error ?: "Lade …")
        tado.remaining?.let { InfoRow("Abfragen heute übrig", "$it") }
        ActionRow("Abmelden") { app.tado.logout() }
    }
    Note(tado.error, warn = true)
    Note("Für tado° V3 und tado° X. Ohne Auto-Assist erlaubt tado nur 100 Abfragen am Tag. Die App lädt deshalb alle 30 Minuten und nur, solange der Fernseher an ist. Mit Auto-Assist alle 5 Minuten.")
    tado.login?.let { l ->
        CodeLoginDialog("Bei tado° anmelden", l.uri, l.uriComplete, l.userCode, "Dann mit deinem tado°-Konto anmelden und bestätigen. Der TV wartet hier.") { app.tado.cancelLogin() }
    }
}

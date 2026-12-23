package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.nuki.NukiAction
import de.oettlin.smarthometv.nuki.NukiLock

private fun lockText(l: NukiLock) = if (l.opener) when (l.state) { 1 -> "Bereit"; 3 -> "Ring to Open aktiv"; 5 -> "Offen"; 7 -> "Öffnet …"; 0 -> "Nicht eingerichtet"; else -> "Unbekannt" }
    else when (l.state) { 0 -> "Nicht kalibriert"; 1 -> "Verriegelt"; 2 -> "Schließt auf …"; 3, 6 -> "Aufgeschlossen"; 4 -> "Verriegelt …"; 5 -> "Falle gezogen"; 7 -> "Zieht Falle …"; 254 -> "Motor blockiert"; else -> "Unbekannt" }

fun nukiStatus(l: NukiLock): String = when {
    !l.online -> "Nicht erreichbar"
    l.doorOpen -> "Tür offen"
    l.batteryLow -> "${lockText(l)} · Batterie leer"
    else -> lockText(l)
}

fun nukiTone(l: NukiLock): Tone = when {
    !l.online || l.opener && !l.moving -> Tone.OFF
    l.trouble -> Tone.BAD
    l.doorOpen || l.batteryLow -> Tone.WARN
    l.locked -> Tone.GOOD
    l.moving -> Tone.ACTIVE
    else -> Tone.WARN
}

/** Alle Schlösser in einer Zeile für die Übersicht. */
fun nukiSummary(locks: List<NukiLock>): String {
    val off = locks.count { !it.online }
    val doors = locks.filter { !it.opener }
    val open = doors.filter { it.online && (!it.locked || it.doorOpen) }
    return when {
        off > 0 -> if (locks.size == 1) "Nicht erreichbar" else "$off nicht erreichbar"
        locks.size == 1 -> nukiStatus(locks[0])
        open.isEmpty() -> "Alle verriegelt"
        open.size == 1 -> "${open[0].name}: ${nukiStatus(open[0])}"
        else -> "${open.size} nicht verriegelt"
    }
}

/** OK öffnet nur das Fenster: ein Schloss soll sich nie aus Versehen bewegen. */
@Composable
fun NukiTile(l: NukiLock, onOpen: () -> Unit) {
    AccessoryTile(if (l.doorOpen) Icons.Rounded.MeetingRoom else if (l.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, BS.Accent, l.name, nukiStatus(l), on = false, warn = !l.online || l.trouble,
        tone = nukiTone(l), onLongClick = onOpen, onClick = onOpen)
}

@Composable
fun NukiDialog(app: App, l: NukiLock, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    var ask by remember { mutableStateOf<NukiAction?>(null) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { focus.requestFocus() } }
    val mayOpen = app.prefs.nukiUnlock && PinLock.isSet(app.prefs)
    val nuki by app.nuki.state.collectAsStateWithLifecycle()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(640.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text(l.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(listOfNotNull(if (l.online) lockText(l) else "Nicht erreichbar", when (l.doorState) { 2 -> "Tür zu"; 3 -> "Tür offen"; else -> null },
                    if (l.batteryLow) "Batterie leer" else l.battery?.let { "Akku $it %" }).joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!l.opener) ChipButton("Verriegeln", selected = l.locked, modifier = Modifier.focusRequester(focus)) { if (l.online && !l.doorOpen) app.nuki.act(l, NukiAction.LOCK) }
                if (mayOpen) {
                    if (!l.opener) ChipButton("Aufschließen …") { if (l.online) ask = NukiAction.UNLOCK }
                    ChipButton("Tür öffnen …", modifier = if (l.opener) Modifier.focusRequester(focus) else Modifier) { if (l.online) ask = NukiAction.UNLATCH }
                }
                TileMenuChip("nuki:${l.id}")
            }
            if (l.doorOpen && !l.opener) Text("Verriegeln geht erst, wenn die Tür zu ist.", fontSize = 13.sp, color = BS.TextDim)
            if (!mayOpen) Text("Aufschließen ist am Fernseher ausgeschaltet (Einstellungen → Nuki).", fontSize = 13.sp, color = BS.TextDim)
            nuki.error?.let { Text(it, fontSize = 13.sp, color = BS.Warn) }
        }
    }
    ask?.let { a ->
        PinDialog(if (a == NukiAction.UNLOCK) "${l.name} aufschließen" else "${l.name} öffnen", "PIN eingeben", { ask = null }, autoLen = PinLock.length(app.prefs), focusOkAtMin = PinLock.length(app.prefs) == null) { pin ->
            // isSet erneut prüfen: ohne PIN nähme verify jede Eingabe an
            if (PinLock.isSet(app.prefs) && PinLock.verify(app.prefs, pin)) { app.nuki.act(l, a); ask = null; null }
            else if (PinLock.lockLeftSec() > 0) "Gesperrt, noch ${PinLock.lockLeftSec()} s" else "Falscher PIN"
        }
    }
}

@Composable
internal fun NukiPage(app: App) {
    val prefs = app.prefs
    val nuki by app.nuki.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
    ToggleRow("Nuki nutzen", modules.nuki) { prefs.nukiEnabled = it; app.applyModules() }
    if (!modules.nuki) return
    EditRow("API-Token", prefs.nukiToken, secret = true) { prefs.nukiToken = it; app.applyModules() }
    InfoRow("Status", when { prefs.nukiToken.isBlank() -> "Token fehlt"; nuki.loaded -> if (nuki.locks.size == 1) "1 Schloss" else "${nuki.locks.size} Schlösser"; else -> nuki.error ?: "Lade …" })
    Note("Token unter web.nuki.io → API erstellen. Zum Ansehen genügt das Recht „Geräte anzeigen“, zum Verriegeln braucht er auch das Recht zum Schalten. Das Schloss muss mit Nuki Web verbunden sein (eingebautes WLAN oder Nuki Bridge).")
    val pin = PinLock.isSet(prefs)
    if (pin) ToggleRow("Aufschließen am Fernseher erlauben", prefs.nukiUnlock) { prefs.nukiUnlock = it }
    else InfoRow("Aufschließen am Fernseher", "Braucht einen PIN")
    Note(if (pin) "Vor jedem Aufschließen fragt die App nach dem PIN. Verriegeln geht ohne." else "Setze zuerst unter Sicherheit einen PIN. Verriegeln geht ohne.")
}

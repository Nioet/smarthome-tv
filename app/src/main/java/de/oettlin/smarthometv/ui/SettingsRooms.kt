package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App

// Fenster zum Zuordnen und Bearbeiten von Räumen.

/** Raum für ein Gerät wählen: vorhandene Räume, Standard oder ein neuer Name. */
@Composable
internal fun RoomPicker(app: App, d: de.oettlin.smarthometv.DeviceRef, onDone: () -> Unit) {
    val rooms = de.oettlin.smarthometv.orderedRooms(app)
    var newRoom by remember { mutableStateOf("") }
    fun choose(r: String?) { app.prefs.setRoom(d.key, r); app.roomChanges.value++; onDone() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDone, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(720.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Raum für „${d.name}“", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            var shown by remember { mutableStateOf(d.key !in app.prefs.hiddenDevices) }
            ToggleRow("Auf der Startseite zeigen", shown) { shown = it; de.oettlin.smarthometv.setDeviceHidden(app, d.key, !it) }
            rooms.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { r -> ChipButton(r, selected = r == de.oettlin.smarthometv.roomFor(app, d)) { choose(if (r == d.defaultRoom) null else r) } }
                }
            }
            ChipButton("Standard (${d.defaultRoom})") { choose(null) }
            EditRow("Neuer Raum", newRoom) { newRoom = it }
            if (newRoom.isNotBlank()) ActionRow("In „$newRoom“ verschieben") { choose(newRoom.trim()) }
        }
    }
}

/** Raum bearbeiten: umbenennen, in der Reihenfolge verschieben, löschen (nur wenn leer). Bleibt offen, damit man mehrmals verschieben kann. */
@Composable
internal fun RoomEditor(app: App, room: String, onRenamed: (String) -> Unit, onDone: () -> Unit) {
    val tick by app.roomChanges.collectAsStateWithLifecycle()
    @Suppress("UNUSED_VARIABLE") val rt = tick
    val rooms = de.oettlin.smarthometv.orderedRooms(app)
    val pos = rooms.indexOf(room)
    val count = de.oettlin.smarthometv.deviceCount(app, room)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDone, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(720.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Raum „$room“", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text("Platz ${pos + 1} von ${rooms.size}" + if (room in app.prefs.hiddenRooms) " · auf der Startseite ausgeblendet" else "", fontSize = 15.sp, color = BS.TextDim)
            EditRow("Name", room) { n -> if (de.oettlin.smarthometv.renameRoom(app, room, n)) onRenamed(n.trim()) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("↑ Nach oben") { de.oettlin.smarthometv.moveRoom(app, room, -1) }
                ChipButton("↓ Nach unten") { de.oettlin.smarthometv.moveRoom(app, room, 1) }
                val hidden = room in app.prefs.hiddenRooms
                ChipButton(if (hidden) "Einblenden" else "Ausblenden") { de.oettlin.smarthometv.setRoomHidden(app, room, !hidden) }
                if (count == 0) ChipButton("Löschen") { if (de.oettlin.smarthometv.deleteRoom(app, room)) onDone() }
                ChipButton("Fertig", selected = true, onClick = onDone)
            }
            if (count > 0) Text("Löschen geht erst, wenn der Raum leer ist (Geräte unter „Geräte“ verschieben).", fontSize = 14.sp, color = BS.TextDim)
        }
    }
}

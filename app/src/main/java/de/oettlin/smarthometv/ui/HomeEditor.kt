package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.DeviceRef
import de.oettlin.smarthometv.HomeRoom
import de.oettlin.smarthometv.homeRooms
import de.oettlin.smarthometv.liveSnapshot
import de.oettlin.smarthometv.saveHomeRooms
import de.oettlin.smarthometv.setDeviceHidden
import de.oettlin.smarthometv.setRoomHidden

private const val COLUMNS = 5

/**
 * Startseite bearbeiten: jeder Raum ist eine Spalte, darin seine Kacheln als Zeilen. OK nimmt auf und legt ab, die Pfeile
 * verschieben (links/rechts in den Nachbarraum), langes OK blendet aus oder ein. Eine einzige Ansicht mit eigener
 * Markierung statt einzelner Fokusziele: so geht beim Verschieben nichts verloren.
 */
@Composable
fun HomeEditor(app: App, grab: String, onDone: () -> Unit) {
    var rooms by remember { mutableStateOf(homeRooms(app, app.homeCache.fill(app.liveSnapshot()).first, withEmpty = true)) }
    var hidden by remember { mutableStateOf(app.prefs.hiddenDevices) }
    val start = remember { rooms.indexOfFirst { r -> r.devices.any { it.key == grab } } }
    var col by remember { mutableStateOf(start.coerceAtLeast(0)) }
    var row by remember { mutableStateOf(if (start < 0) -1 else rooms[start].devices.indexOfFirst { it.key == grab }) }   // -1 = Raumname
    var held by remember { mutableStateOf(start >= 0) }
    fun drop() { held = false; saveHomeRooms(app, rooms) }
    fun close() { if (held) drop(); onDone() }
    androidx.activity.compose.BackHandler { if (held) drop() else close() }

    fun move(dx: Int, dy: Int) {
        val room = rooms.getOrNull(col) ?: return
        val list = rooms.toMutableList()
        when {
            !held && dx != 0 -> { val c = (col + dx).coerceIn(rooms.indices); if (c != col) { col = c; row = row.coerceAtMost(rooms[c].devices.lastIndex) } }
            !held -> row = (row + dy).coerceIn(-1, room.devices.lastIndex)
            row < 0 -> {   // ganzer Raum
                val c = col + (if (dx != 0) dx else dy)
                if (c !in rooms.indices) return
                list[col] = rooms[c]; list[c] = room; rooms = list; col = c
            }
            dy != 0 -> {
                val r = row + dy
                if (r !in room.devices.indices) return
                val d = room.devices.toMutableList()
                d[row] = room.devices[r]; d[r] = room.devices[row]
                list[col] = room.copy(devices = d); rooms = list; row = r
            }
            else -> {   // in den Nachbarraum
                val c = col + dx
                val d = room.devices[row]
                if (c !in rooms.indices || d.key.startsWith("lights:")) return
                val at = row.coerceAtMost(rooms[c].devices.size)
                list[col] = room.copy(devices = room.devices - d)
                list[c] = rooms[c].copy(devices = rooms[c].devices.toMutableList().apply { add(at, d) })
                rooms = list; col = c; row = at
            }
        }
    }
    fun toggleHidden() {
        val room = rooms.getOrNull(col) ?: return
        if (row < 0) { setRoomHidden(app, room.name, !room.hidden); rooms = rooms.toMutableList().also { it[col] = room.copy(hidden = !room.hidden) } }
        else { val k = room.devices[row].key; setDeviceHidden(app, k, k !in hidden); hidden = app.prefs.hiddenDevices }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ok = remember { OkPress() }
    Column(
        Modifier.fillMaxSize().bestSeatBackground(dim = true)
            .onPreviewKeyEvent { e ->
                if (ok.handle(e, short = { if (held) drop() else if (rooms.isNotEmpty()) held = true }, long = { if (!held) toggleHidden() })) return@onPreviewKeyEvent true
                val d = when (e.key) {
                    Key.DirectionLeft -> -1 to 0; Key.DirectionRight -> 1 to 0; Key.DirectionUp -> 0 to -1; Key.DirectionDown -> 0 to 1
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) move(d.first, d.second)
                true
            }
            .focusRequester(focus).focusable()
            .padding(horizontal = 32.dp, vertical = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Startseite bearbeiten", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Spacer(Modifier.weight(1f))
            val onLights = held && row >= 0 && rooms[col].devices[row].key.startsWith("lights:")
            val help = if (held) listOf((if (row < 0) "◀ ▶" else if (onLights) "▲ ▼" else "▲ ▼ ◀ ▶") to "Verschieben", "OK" to "Ablegen")
                else listOf("OK" to "Aufnehmen", "OK halten" to if ((row < 0 && rooms.getOrNull(col)?.hidden == true) || (row >= 0 && rooms[col].devices[row].key in hidden)) "Einblenden" else "Ausblenden", "Zurück" to "Fertig")
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                help.forEach { (k, what) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(k, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BS.Text, modifier = Modifier.background(BS.TileOff, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 4.dp))
                        Text(what, fontSize = 14.sp, color = BS.TextDim)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        val columns = rememberLazyListState()
        LaunchedEffect(col) {
            val first = columns.firstVisibleItemIndex
            if (col < first) columns.scrollToItem(col) else if (col > first + COLUMNS - 1) columns.scrollToItem(col - COLUMNS + 1)
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = 10.dp
            val w = (maxWidth - gap * (COLUMNS - 1)) / COLUMNS
            LazyRow(state = columns, horizontalArrangement = Arrangement.spacedBy(gap), userScrollEnabled = false, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(rooms, key = { _, r -> r.name }) { i, r ->
                    RoomColumn(r, hidden, if (i == col) row else null, held, Modifier.width(w).fillMaxHeight())
                }
            }
        }
    }
}

/** [cursor]: markierte Zeile (-1 = Raumname) oder null, wenn die Markierung in einer anderen Spalte steht. */
@Composable
private fun RoomColumn(room: HomeRoom, hidden: Set<String>, cursor: Int?, held: Boolean, modifier: Modifier) {
    val wholeRoom = held && cursor == -1
    Column(
        modifier.background(if (wholeRoom) BS.TileOffFocused else BS.TileOff, RoundedCornerShape(18.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        EditorRow(room.name, room.hidden, cursor == -1, wholeRoom, title = true)
        val list = rememberLazyListState()
        LaunchedEffect(cursor) {
            val c = cursor ?: return@LaunchedEffect
            if (c < 0) { list.scrollToItem(0); return@LaunchedEffect }
            val vis = list.layoutInfo.visibleItemsInfo
            val end = list.layoutInfo.viewportEndOffset
            val item = vis.firstOrNull { it.index == c }
            when {
                item == null && vis.isNotEmpty() && c > vis.last().index -> list.scrollToItem((c - vis.size + 2).coerceAtLeast(0))
                item == null -> list.scrollToItem(c)
                item.offset < 0 -> list.scrollToItem(c)
                item.offset + item.size > end -> list.scrollToItem((c - vis.size + 2).coerceAtLeast(0))
            }
        }
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(4.dp), userScrollEnabled = false, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(room.devices, key = { _, d -> d.key }) { i, d ->
                EditorRow(d.name, room.hidden || d.key in hidden, cursor == i, held && cursor == i, title = false)
            }
            if (room.devices.isEmpty()) item { Text("Leer", fontSize = 14.sp, color = BS.TextDim, modifier = Modifier.padding(8.dp)) }
        }
    }
}

@Composable
private fun EditorRow(text: String, off: Boolean, marked: Boolean, held: Boolean, title: Boolean) {
    val shape = RoundedCornerShape(12.dp)
    val fg = if (held) Color.White else if (marked) BS.TextOnLight else BS.Text
    Row(
        Modifier.fillMaxWidth().height(if (title) 36.dp else 34.dp)
            .background(when { held -> BS.Accent; marked -> BS.TileOn; title -> Color.Transparent; else -> BS.TileOff }, shape)
            .then(if (marked && BS.light) Modifier.border(2.dp, BS.Accent, shape) else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = if (title) 16.sp else 14.sp, fontWeight = if (title) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = fg.copy(alpha = if (off && !marked) 0.4f else 1f), modifier = Modifier.weight(1f))
        if (held) Icon(Icons.Rounded.OpenWith, null, tint = fg, modifier = Modifier.size(16.dp))
        else if (off) Icon(Icons.Rounded.VisibilityOff, "Ausgeblendet", tint = fg.copy(alpha = if (marked) 0.8f else 0.5f), modifier = Modifier.size(16.dp))
    }
}

/** Menü einer Kachel (langes OK): ausblenden, Raum, Platz; bei Schaltern [showAs]: als Schalter, Licht oder Lüfter anzeigen. */
@Composable
fun TileMenu(app: App, d: DeviceRef, room: String, showAs: de.oettlin.smarthometv.ShowAs?, onMove: () -> Unit, onDismiss: () -> Unit) {
    var pickRoom by remember { mutableStateOf(false) }
    if (pickRoom) { RoomPicker(app, d, onDismiss); return }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(420.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(d.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BS.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Raum: $room", fontSize = 14.sp, color = BS.TextDim)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.focusRequester(focus)) {
                if (showAs != null) {
                    // Jedes OK wechselt weiter; der Name in der Zeile springt sofort um
                    var cur by remember { mutableStateOf(showAs) }
                    RowSurface({ cur = de.oettlin.smarthometv.ShowAs.entries.let { l -> l[(l.indexOf(cur) + 1) % l.size] }; de.oettlin.smarthometv.setShowAs(app, d.key, cur) }) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Anzeigen als", fontSize = 16.sp)
                            Spacer(Modifier.weight(1f))
                            Icon(when (cur) { de.oettlin.smarthometv.ShowAs.LIGHT -> Icons.Rounded.Lightbulb; de.oettlin.smarthometv.ShowAs.FAN -> Icons.Rounded.Air; else -> Icons.Rounded.Power }, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(cur.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                else ActionRow("Verschieben", onClick = onMove)
            }
            if (showAs != null) ActionRow("Verschieben", onClick = onMove)
            if (!d.key.startsWith("lights:")) ActionRow("Anderer Raum") { pickRoom = true }
            ActionRow("Kachel ausblenden") { setDeviceHidden(app, d.key, true); onDismiss() }
            ActionRow("Ganzen Raum ausblenden") { setRoomHidden(app, room, true); onDismiss() }
            Text("Wieder einblenden: in den Kacheln mit dem Stift oben rechts.", fontSize = 13.sp, color = BS.TextDim, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

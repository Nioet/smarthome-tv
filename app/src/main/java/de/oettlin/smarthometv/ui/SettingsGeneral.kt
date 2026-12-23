package de.oettlin.smarthometv.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.homekit.PrefsAuthInfo
import de.oettlin.smarthometv.service.BackgroundAccess
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.launch

// Allgemeine Einstellungen: Apple Home, Einblendungen, Darstellung, Räume, PIN, Backup, Updates.

@Composable
internal fun HomeKitPage(app: App) {
    val context = LocalContext.current
    val prefs = app.prefs
    val modules by app.modules.collectAsStateWithLifecycle()
    val bridge by BridgeService.status.collectAsStateWithLifecycle()
    var homekitMsg by remember { mutableStateOf("") }
    ToggleRow("Mit Apple Home verbinden", modules.homekit) { prefs.homekitEnabled = it; app.applyModules() }
    if (modules.homekit) {
        InfoRow("Status", when {
            bridge.running && bridge.paired -> "Verbunden ✓"
            bridge.running -> "Bereit zum Hinzufügen"
            else -> bridge.error ?: "Startet …"
        })
        InfoRow("HomeKit-Code", PrefsAuthInfo.pin(prefs.raw))
        ActionRow("Kopplung zurücksetzen") {
            PrefsAuthInfo.resetAll(prefs.raw)
            BridgeService.restart(context)
            homekitMsg = "Kopplung gelöscht – Brücke in der Home-App entfernen und neu hinzufügen."
        }
        Note("Nur Geräte mit „In Apple Home zeigen“ erscheinen dort. In der Home-App: + → Gerät hinzufügen → Weitere Optionen → „Smarthome TV“.")
        Note(homekitMsg.ifBlank { null })
    }
}

@Composable
internal fun IslandPage(app: App) {
    val context = LocalContext.current
    val prefs = app.prefs
    var overlayOk by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    var overlayMsg by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val I = de.oettlin.smarthometv.overlay.Island
    var on by remember { mutableStateOf(prefs.islandOn) }
    ToggleRow("Einblendungen über anderen Apps", on) { on = it; de.oettlin.smarthometv.bambu.PrinterOverlay.toggle(app, it) }
    Note("Aus ist der Kino-Modus: kein Bild-in-Bild, keine Balken, keine Mitteilungen. Schalten geht auch per Taste (Best Seat Helper: Broadcast de.oettlin.smarthometv.action.TOGGLE_PIP) oder im Kontrollzentrum von Best Seat.")
    if (!overlayOk) {
        ActionRow("Einblenden über anderen Apps erlauben") {
            scope.launch {
                overlayMsg = runCatching { BackgroundAccess.shell(context, "cmd appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow") }.fold({ "" }, { "Nicht möglich: ${it.message}" })
                overlayOk = android.provider.Settings.canDrawOverlays(context)
                if (overlayOk) I.apply(app)
            }
        }
        Note(overlayMsg.ifBlank { "Dafür braucht die App das Recht, über anderen Apps einzublenden." }, warn = overlayMsg.isNotBlank())
    }
    if (on) {
        val corners = listOf("Oben links", "Oben rechts", "Unten links", "Unten rechts", "Links mittig", "Rechts mittig")
        val cycle = listOf(0, 1, 5, 3, 2, 4)
        var corner by remember { mutableStateOf(corners[prefs.bambuPipCorner.coerceIn(0, 5)]) }
        PageRow("Position", corner, Modifier) {
            prefs.bambuPipCorner = cycle[(cycle.indexOf(prefs.bambuPipCorner.coerceIn(0, 5)) + 1) % cycle.size]; corner = corners[prefs.bambuPipCorner]
            de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app); I.apply(app)
        }
        Header("Was eingeblendet wird")
        var off by remember { mutableStateOf(prefs.islandOff) }
        for (k in de.oettlin.smarthometv.overlay.Island.Kind.ALL) {
            ToggleRow(de.oettlin.smarthometv.overlay.Island.Kind.title(k), k !in off) { v -> off = if (v) off - k else off + k; prefs.islandOff = off; I.apply(app) }
            if (k == de.oettlin.smarthometv.overlay.Island.Kind.PRICE && k !in off) {
                var ct by remember { mutableStateOf(prefs.islandPriceCt) }
                PageRow("Günstig unter", "$ct ct", Modifier) { val l = listOf(10, 15, 20, 25, 30); prefs.islandPriceCt = l[(l.indexOf(ct) + 1) % l.size]; ct = prefs.islandPriceCt }
            }
            if (k == de.oettlin.smarthometv.overlay.Island.Kind.SOLAR && k !in off) {
                var w by remember { mutableStateOf(prefs.islandSolarW) }
                PageRow("Überschuss ab", if (w >= 1000) "${w / 1000} kW" else "$w W", Modifier) { val l = listOf(500, 1000, 2000, 3000); prefs.islandSolarW = l[(l.indexOf(w) + 1) % l.size]; w = prefs.islandSolarW }
            }
        }
        ToggleRow("Nachts keine Mitteilungen (23–7 Uhr)", prefs.islandQuiet) { prefs.islandQuiet = it }
        ActionRow("Beispiel jetzt zeigen", enabled = overlayOk) { I.test(app) }
        Note("Das Bild-in-Bild des Druckers stellst du unter Bambu Lab ein. Balken erscheinen nur, solange etwas läuft; Mitteilungen bleiben etwa 6 Sekunden. Solange Smarthome TV vorne ist, bleibt alles aus.")
    }
}

@Composable
internal fun DisplayPage(app: App) {
    val prefs = app.prefs
    val cur by app.tilesPerRow.collectAsStateWithLifecycle()
    Note("Wie groß die Kacheln auf der Startseite sind. Bei einer festen Zahl wird gescrollt, wenn nicht alles auf den Bildschirm passt.")
    listOf(0, 5, 6, 7, 8).forEach { n ->
        ToggleRow(if (n == 0) "Automatisch (alles einpassen, höchstens 7 pro Reihe)" else "$n Kacheln pro Reihe", cur == n) {
            prefs.tilesPerRow = n; app.tilesPerRow.value = n
        }
    }
    var roomTile by remember { mutableStateOf(prefs.roomLightTile) }
    ToggleRow("Kachel „Alle Lichter“ in jedem Raum", roomTile) { roomTile = it; prefs.roomLightTile = it }
    Note("Erscheint ab zwei Lichtern im Raum, auch mit Schaltern, die du als Licht anzeigst. OK schaltet alle zusammen, langes OK öffnet Helligkeit und Szenen.")
    Header("Übersicht")
    var plan by remember { mutableStateOf(prefs.floorPlan.isNotBlank()) }
    InfoRow("Grundriss", if (plan) "Eigener Plan" else "Raster aus den Räumen")
    if (plan) ActionRow("Grundriss entfernen") { prefs.floorPlan = ""; plan = false; app.roomChanges.value++ }
    Note("Der Grundriss gehört zu diesem Fernseher und ist nicht Teil der App. Übertragen wird er als Datei vom Computer.")
}

@Composable
internal fun RoomsPage(app: App) {
    val prefs = app.prefs
    val roomTick by app.roomChanges.collectAsStateWithLifecycle()
    var editRoom by remember { mutableStateOf<String?>(null) }
    var roomMsg by remember { mutableStateOf("") }
    Note("OK auf einem Raum zum Umbenennen, Verschieben oder Löschen. Die Reihenfolge gilt auch auf der Startseite.")
    @Suppress("UNUSED_VARIABLE") val rt0 = roomTick
    key(roomTick) {
        EditRow("Neuer Raum", "") { name ->
            roomMsg = if (name.isNotBlank() && !de.oettlin.smarthometv.addRoom(app, name)) "„${name.trim()}“ gibt es schon" else ""
        }
    }
    if (roomMsg.isNotEmpty()) Note(roomMsg)
    val allRooms = de.oettlin.smarthometv.orderedRooms(app)
    allRooms.forEachIndexed { i, room ->
        RowSurface({ editRoom = room }) {
            Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.  $room", fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                val n = de.oettlin.smarthometv.deviceCount(app, room)
                Text((if (n == 0) "Leer" else if (n == 1) "1 Gerät" else "$n Geräte") + if (room in prefs.hiddenRooms) " · ausgeblendet" else "", fontSize = 15.sp)
            }
        }
    }
    editRoom?.let { r -> RoomEditor(app, r, { editRoom = it }) { editRoom = null } }
}

@Composable
internal fun DevicesPage(app: App) {
    val prefs = app.prefs
    val roomTick by app.roomChanges.collectAsStateWithLifecycle()
    var pickRoomFor by remember { mutableStateOf<de.oettlin.smarthometv.DeviceRef?>(null) }
    Note("OK auf einem Gerät, um es einem anderen Raum zuzuordnen oder auf der Startseite auszublenden.")
    @Suppress("UNUSED_VARIABLE") val rt = roomTick
    de.oettlin.smarthometv.deviceCatalog(app).forEach { d ->
        RowSurface({ pickRoomFor = d }) {
            Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                val r = de.oettlin.smarthometv.roomFor(app, d)
                Text((if (prefs.roomOf(d.key) != null) r else "$r (Standard)") + if (d.key in prefs.hiddenDevices) " · ausgeblendet" else "", fontSize = 15.sp)
            }
        }
    }
    pickRoomFor?.let { d -> RoomPicker(app, d) { pickRoomFor = null } }
}

@Composable
internal fun PinPage(app: App) {
    val prefs = app.prefs
    var pinFlow by remember { mutableStateOf("") }   // "", "new", "old-change", "old-remove"
    var pinFirst by remember { mutableStateOf("") }
    var pinMsg by remember { mutableStateOf("") }
    if (!PinLock.isSet(prefs)) {
        ActionRow("PIN für Einstellungen festlegen") { pinFirst = ""; pinFlow = "new" }
    } else {
        ActionRow("PIN ändern") { pinFlow = "old-change" }
        ActionRow("PIN entfernen") { pinFlow = "old-remove" }
    }
    Note(pinMsg.ifBlank { "Schützt nur die Oberfläche. Wer adb-Zugriff auf den TV hat, kommt trotzdem an die Daten. PIN vergessen: App-Daten löschen." })
    when (pinFlow) {
        "old-change", "old-remove" -> PinDialog("Aktueller PIN", "Zur Bestätigung", { pinFlow = "" }, autoLen = PinLock.length(prefs), focusOkAtMin = PinLock.length(prefs) == null) { pin ->
            if (PinLock.verify(prefs, pin)) {
                if (pinFlow == "old-remove") { PinLock.clear(prefs); pinMsg = "PIN entfernt"; pinFlow = "" }
                else { pinFirst = ""; pinFlow = "new" }
                null
            } else PinLock.lockLeftSec().let { if (it > 0) "Gesperrt für $it s" else "Falscher PIN" }
        }
        "new" -> PinDialog(if (pinFirst.isEmpty()) "Neuer PIN" else "PIN wiederholen", "${PinLock.NEW_LEN} Ziffern", { pinFlow = "" }, autoLen = PinLock.NEW_LEN) { pin ->
            if (pinFirst.isEmpty()) { pinFirst = pin; null }
            else if (pin == pinFirst) { PinLock.set(prefs, pin); pinMsg = "PIN gesetzt"; pinFlow = ""; pinFirst = ""; null }
            else { pinFirst = ""; "Stimmt nicht überein – neu beginnen" }
        }
    }
}

@Composable
internal fun BackupPage(app: App) {
    val context = LocalContext.current
    var bkPassword by remember { mutableStateOf("") }
    var bkMsg by remember { mutableStateOf("") }
    var bkBusy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    EditRow("Passwort", bkPassword, secret = true) { bkPassword = it }
    ActionRow(if (bkBusy) "Bitte warten …" else "Backup erstellen", enabled = !bkBusy && bkPassword.length >= 6) {
        bkBusy = true; bkMsg = "Schreibe Backup …"
        scope.launch {
            bkMsg = try { de.oettlin.smarthometv.Backup.save(context, bkPassword) } catch (e: Exception) { e.message ?: "Fehler" }
            bkBusy = false
        }
    }
    ActionRow(if (bkBusy) "Bitte warten …" else "Backup wiederherstellen", enabled = !bkBusy && bkPassword.length >= 6) {
        bkBusy = true; bkMsg = "Lese Backup …"
        scope.launch {
            bkMsg = try {
                de.oettlin.smarthometv.Backup.restore(context, bkPassword).also {
                    app.homeConnect.reconfigure(); app.applyModules(); BridgeService.restart(context)
                }
            } catch (e: Exception) { e.message ?: "Fehler" }
            bkBusy = false
        }
    }
    Note(bkMsg.ifBlank { "Passwort mindestens 6 Zeichen. Die Datei liegt in Download und enthält alle Zugangsdaten, verschlüsselt. Passwort nicht vergessen." })
}

@Composable
internal fun BackgroundPage(app: App) {
    val context = LocalContext.current
    var bgAllowed by remember { mutableStateOf(BackgroundAccess.isAllowed(context)) }
    var bgMsg by remember { mutableStateOf("") }
    var bgBusy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) bgAllowed = BackgroundAccess.isAllowed(context)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    InfoRow("Akku-Ausnahme", if (bgAllowed) "Erlaubt ✓" else "Nicht erlaubt")
    if (!bgAllowed) {
        ActionRow(if (bgBusy) "Verbinde …" else "Hintergrund erlauben", enabled = !bgBusy) {
            bgBusy = true
            scope.launch {
                val err = BackgroundAccess.grant(context)
                bgAllowed = BackgroundAccess.isAllowed(context)
                bgMsg = err?.let { "$it Alternativ am Computer: ${BackgroundAccess.adbHint(context)}" } ?: ""
                bgBusy = false
            }
        }
        Note(bgMsg.ifBlank { null }, warn = true)
    }
}

@Composable
internal fun AboutPage(app: App) {
    val prefs = app.prefs
    val upd by app.updater.state.collectAsStateWithLifecycle()
    InfoRow("Version", "${app.updater.currentVersion} (${app.updater.currentCode})")
    ActionRow(if (upd.checking) "Suche …" else "Nach Updates suchen") { app.updater.check() }
    if (upd.newer) ActionRow(upd.downloading?.let { "Lade … $it %" } ?: "Update auf ${upd.latest} installieren") { app.updater.install() }
    Note(upd.message)
    EditRow("GitHub-Token (privates Repo)", prefs.githubToken, secret = true) { prefs.githubToken = it }
    Note("Updates kommen aus den Releases von github.com/Nioet/smarthome-tv. Solange das Repo privat ist, braucht die Suche einen Token mit Leserecht (fine-grained, nur „Contents: Read“).")
}

/** Zeile zum Festlegen des PINs, dort, wo eine Funktion ihn verlangt. Derselbe PIN schützt auch die Einstellungen. */
@Composable
internal fun SetPinRow(app: App, onSet: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf("") }
    ActionRow("PIN festlegen") { first = ""; open = true }
    Note("Zum Öffnen am Fernseher braucht es einen PIN. Derselbe PIN schützt dann auch die Einstellungen.")
    if (open) PinDialog(if (first.isEmpty()) "Neuer PIN" else "PIN wiederholen", "${PinLock.NEW_LEN} Ziffern", { open = false }, autoLen = PinLock.NEW_LEN) { pin ->
        if (first.isEmpty()) { first = pin; null }
        else if (pin == first) { PinLock.set(app.prefs, pin); open = false; onSet(); null }
        else { first = ""; "Die PINs sind verschieden, noch einmal von vorn" }
    }
}

package de.oettlin.smarthometv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Doorbell
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.ring.RingDevice
import de.oettlin.smarthometv.ring.RingLive
import de.oettlin.smarthometv.ring.RingVideoView

fun ringsNow(ding: Long?) = ding != null && System.currentTimeMillis() - ding < 60_000

fun ringStatus(d: RingDevice, ding: Long?): String = when {
    ringsNow(ding) -> "Es klingelt"
    !d.online -> "Offline"
    d.battery != null && d.battery < 20 -> "Akku ${d.battery} %"
    ding != null -> "Zuletzt ${java.time.Instant.ofEpochMilli(ding).atZone(java.time.ZoneId.systemDefault()).toLocalTime().toString().take(5)} Uhr"
    d.battery != null -> "Bereit · ${d.battery} %"
    else -> "Bereit"
}

@Composable
fun RingTile(d: RingDevice, ding: Long?, onOpen: () -> Unit) {
    AccessoryTile(Icons.Rounded.Doorbell, BS.Accent, d.name, ringStatus(d, ding), on = false, warn = !d.online,
        tone = when { ringsNow(ding) -> Tone.ACTIVE; !d.online -> Tone.OFF; (d.battery ?: 100) < 20 -> Tone.WARN; else -> Tone.OFF }, onLongClick = onOpen, onClick = onOpen)
}

@Composable
fun RingDialog(app: App, d: RingDevice, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    var ask by remember { mutableStateOf(false) }
    var doorText by remember { mutableStateOf("") }
    var sound by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>("Verbinde …") }
    var over by remember { mutableStateOf(false) }
    var still by remember { mutableStateOf<Bitmap?>(null) }
    var live by remember { mutableStateOf<RingLive?>(null) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { focus.requestFocus() } }
    val mayOpen = d.intercom && app.prefs.ringOpen && PinLock.isSet(app.prefs)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(640.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(d.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(listOfNotNull(if (d.online) "Online" else "Offline", d.battery?.let { "Akku $it %" }).joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            }
            if (d.camera) Box(Modifier.align(Alignment.CenterHorizontally).height(328.dp).aspectRatio(d.aspect).clip(RoundedCornerShape(16.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                still?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                key(round) {
                    val view = remember { RingVideoView(context, whole = d.intercom) }
                    // Beim Verlassen der App sofort beenden: sonst sendete die Klingel unbemerkt weiter
                    LifecycleStartEffect(round) {
                        status = "Verbinde …"; over = false
                        val l = RingLive(app, d, view, 5 * 60_000L) { t, end -> status = t; over = end }
                        l.setSound(sound); l.start(); live = l
                        onStopOrDispose { l.stop(); live = null }
                    }
                    AndroidView({ view }, Modifier.fillMaxSize())
                }
                // Klappt das Livebild nicht, wenigstens ein Standbild
                LaunchedEffect(over) { if (over && still == null) still = app.ring.snapshot(d) }
                status?.let { Text(it, fontSize = 15.sp, color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 6.dp)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d.camera) {
                    ChipButton(if (over) "Neu verbinden" else if (sound) "Ton aus" else "Ton an", selected = sound && !over, modifier = Modifier.focusRequester(focus)) {
                        if (over) round++ else { sound = !sound; live?.setSound(sound) }
                    }
                }
                if (mayOpen) ChipButton("Haustür öffnen …", modifier = if (d.camera) Modifier else Modifier.focusRequester(focus)) { ask = true }
                TileMenuChip("ring:${d.id}")
            }
            if (d.intercom) Text(doorText.ifBlank { if (mayOpen) "Die App fragt vor dem Öffnen nach dem PIN." else "Haustür öffnen ist am Fernseher ausgeschaltet (Einstellungen → Ring)." }, fontSize = 13.sp, color = BS.TextDim)
        }
    }
    if (ask) PinDialog("Haustür öffnen", "PIN eingeben", { ask = false }, autoLen = PinLock.length(app.prefs), focusOkAtMin = PinLock.length(app.prefs) == null) { pin ->
        // isSet erneut prüfen: ohne PIN nähme verify jede Eingabe an
        if (PinLock.isSet(app.prefs) && PinLock.verify(app.prefs, pin)) {
            ask = false; doorText = "Öffne …"
            app.ring.openDoor(d) { ok -> doorText = if (ok) "Ring hat den Befehl angenommen." else "Öffnen hat nicht geklappt." }
            null
        } else if (PinLock.lockLeftSec() > 0) "Gesperrt, noch ${PinLock.lockLeftSec()} s" else "Falscher PIN"
    }
}

@Composable
internal fun RingPage(app: App) {
    val prefs = app.prefs
    val ring by app.ring.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
    var login by remember { mutableStateOf(false) }
    ToggleRow("Ring nutzen", modules.ring) { prefs.ringEnabled = it; app.applyModules() }
    if (!modules.ring) return
    if (!ring.loggedIn) {
        ActionRow(if (ring.busy) "Bitte warten …" else "Bei Ring anmelden", enabled = !ring.busy) { app.ring.clearError(); login = true }
        Note(ring.error, warn = true)
        Note("Du meldest dich am Computer auf der Seite von Ring an. E-Mail, Passwort und Code sieht diese App nicht, sie speichert nur das Zugangstoken.")
        Note("Inoffizieller Zugang: Ring kann ihn jederzeit ändern oder sperren.")
        if (login) RingLoginDialog(app) { login = false }
        return
    }
    val place = ring.places.firstOrNull { it.id == prefs.ringPlace }
    var chosen by remember(place) { mutableStateOf(place?.name ?: "Bitte wählen") }
    if (ring.places.size > 1) PageRow("Standort", chosen, Modifier) {
        val next = ring.places[(ring.places.indexOfFirst { it.id == prefs.ringPlace } + 1) % ring.places.size]
        chosen = next.name; app.ring.choosePlace(next.id)
    } else InfoRow("Standort", chosen)
    InfoRow("Geräte", if (!ring.loaded) (if (ring.error != null) "Keine Verbindung" else "Lade …") else ring.devices.joinToString { it.name }.ifBlank { if (place == null) "Erst Standort wählen" else "Keine gefunden" })
    InfoRow("Klingeln auf diesem Fernseher", when (ring.push) { true -> "Bereit"; false -> "Nicht möglich"; null -> "Lade …" })
    if (ring.devices.any { it.intercom }) {
        var pin by remember { mutableStateOf(PinLock.isSet(prefs)) }
        if (pin) ToggleRow("Haustür öffnen erlauben", prefs.ringOpen) { prefs.ringOpen = it }
        else SetPinRow(app) { pin = true }
    }
    if (ring.error != null) { ActionRow("Erneut versuchen") { app.ring.retry() }; Note(ring.error, warn = true) }
    ActionRow("Klingeln ausprobieren") { de.oettlin.smarthometv.ring.RingOverlay.show(app, ring.devices.firstOrNull { it.camera } ?: ring.devices.firstOrNull() ?: RingDevice(1, "Haustür", "doorbell", "", null, true), null, demo = ring.devices.isEmpty(), force = true) }
    ActionRow("Abmelden") { app.ring.logout() }
    Note("Nur die Tür des gewählten Standorts klingelt hier. Im Kino-Modus und in der Ruhezeit (Einblendungen) bleibt die Meldung aus.")
}

/** Zeigt die Adresse der Hilfsseite; die läuft nur, solange dieser Dialog offen ist. */
@Composable
private fun RingLoginDialog(app: App, onDismiss: () -> Unit) {
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val login = remember { app.ring.webLogin { main.post(onDismiss) } }
    var address by remember { mutableStateOf<String?>("") }
    LaunchedEffect(Unit) { address = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { login.open(); login.address } }
    DisposableEffect(Unit) { onDispose { login.close() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(680.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Bei Ring anmelden", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text("Öffne am Computer im selben WLAN diese Adresse:", fontSize = 16.sp, color = BS.TextDim)
            Text(address?.ifBlank { "…" } ?: "Kein Netzwerk gefunden", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = BS.Accent)
            Text("Dort steht, wie es weitergeht. Dieses Fenster offen lassen, es schließt sich von selbst.", fontSize = 15.sp, color = BS.TextDim)
            Text("Am Handy mit Ring-App klappt es nicht immer: Sie kann die Schlussseite abfangen.", fontSize = 13.sp, color = BS.TextDim)
        }
    }
}

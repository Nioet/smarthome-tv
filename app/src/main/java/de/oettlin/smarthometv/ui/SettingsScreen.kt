package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Backup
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.delay

/**
 * Einstellungen als Liste wie in Best Seat / tvOS: Zeilen mit Name links und Wert rechts.
 * Die Tastatur erscheint erst nach OK auf einer Zeile, nicht schon beim Durchblättern.
 */
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit) {
    val prefs = app.prefs
    val comfee by app.comfee.state.collectAsStateWithLifecycle()
    val hue by app.hue.state.collectAsStateWithLifecycle()
    val hc by app.homeConnect.state.collectAsStateWithLifecycle()
    val tibber by app.tibber.state.collectAsStateWithLifecycle()
    val anker by app.anker.state.collectAsStateWithLifecycle()
    val homee by app.homee.state.collectAsStateWithLifecycle()
    val robo by app.roborock.state.collectAsStateWithLifecycle()
    val shelly by app.shelly.state.collectAsStateWithLifecycle()
    val meross by app.meross.state.collectAsStateWithLifecycle()
    val sonoff by app.sonoff.state.collectAsStateWithLifecycle()
    val tado by app.tado.state.collectAsStateWithLifecycle()
    val ring by app.ring.state.collectAsStateWithLifecycle()
    val nuki by app.nuki.state.collectAsStateWithLifecycle()
    val bambu by app.bambu.state.collectAsStateWithLifecycle()

    val modules by app.modules.collectAsStateWithLifecycle()
    val bridge by BridgeService.status.collectAsStateWithLifecycle()

    // Beim Zurück aus einer Unterseite landet der Fokus wieder auf deren Zeile in der Übersicht
    val rowFocusers = remember { mutableMapOf<String, FocusRequester>() }
    fun rowFocus(key: String) = rowFocusers.getOrPut(key) { FocusRequester() }
    var lastPage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Zurück: von der Unterseite zur Übersicht (auf der Übersicht greift das Zurück der Startseite)
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = "" }
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(page) { delay(150); runCatching { if (page.isEmpty()) rowFocus(lastPage.ifEmpty { "hue" }).requestFocus() else pageFocus.requestFocus() } }

    // Aufbau wie die Einstellungen von Best Seat: Titel oben mittig, links ein großes Symbol mit Beschreibung,
    // rechts die Liste. Oben hoch springt ans Ende, unten runter an den Anfang.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Nur das Symbol links liest die markierte Zeile: sonst baute jeder Schritt in der Liste den ganzen
    // Bildschirm neu auf (Ruckeln)
    val hover = remember { mutableStateOf("") }
    fun rowMod(key: String) = Modifier.focusRequester(rowFocus(key)).onFocusChanged { if (it.isFocused) hover.value = key }
    Box(Modifier.fillMaxSize().bestSeatBackground(dim = true)) {
      Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Text(if (page.isEmpty()) "Einstellungen" else pageTitle(page), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = BS.TextDim,
            modifier = Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxSize()) {
          Column(
              Modifier.weight(0.42f).fillMaxSize().padding(start = 48.dp, end = 24.dp, bottom = 40.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.Center,
          ) { SettingsSide(page, hover) }
        Column(
            Modifier
                .weight(0.58f)
                .fillMaxSize()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || (e.key != Key.DirectionUp && e.key != Key.DirectionDown)) return@onKeyEvent false
                    val dir = if (e.key == Key.DirectionUp) androidx.compose.ui.focus.FocusDirection.Up else androidx.compose.ui.focus.FocusDirection.Down
                    if (!focusManager.moveFocus(dir)) {
                        // Am Rand: ans andere Ende der Liste
                        val back = if (dir == androidx.compose.ui.focus.FocusDirection.Up) androidx.compose.ui.focus.FocusDirection.Down else androidx.compose.ui.focus.FocusDirection.Up
                        var n = 0
                        while (n++ < 300 && focusManager.moveFocus(back)) Unit
                    }
                    true
                }
                .verticalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 56.dp, top = 20.dp, bottom = 30.dp)
                .focusRequester(pageFocus)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {

            if (page.isEmpty()) {
                Header("Lokal im Heimnetz")
                PageRow("Philips Hue", if (modules.hue) (if (hue.configured) "${hue.lights.size} Geräte" else "Nicht gekoppelt") else "Aus", rowMod("hue")) { lastPage = "hue"; page = "hue" }
                PageRow("Luftentfeuchter (Comfee)", if (modules.comfee) (if (comfee.status != null) "Verbunden" else "Nicht verbunden") else "Aus", rowMod("comfee")) { lastPage = "comfee"; page = "comfee" }
                PageRow("homee", if (modules.homee) (if (homee.connected) "${homee.nodes.size} Geräte" else "Nicht verbunden") else "Aus", rowMod("homee")) { lastPage = "homee"; page = "homee" }
                PageRow("Shelly", if (modules.shelly) (if (shelly.channels.isNotEmpty()) "${shelly.channels.size} Schalter" else "Nicht verbunden") else "Aus", rowMod("shelly")) { lastPage = "shelly"; page = "shelly" }
                PageRow("Meross", if (modules.meross) (if (meross.channels.isNotEmpty()) "${meross.channels.size} Steckdosen" else "Nicht verbunden") else "Aus", rowMod("meross")) { lastPage = "meross"; page = "meross" }
                Header("Cloud")
                PageRow("Sonoff AirGuard", if (modules.sonoff) (if (sonoff.devices.isNotEmpty()) "${sonoff.devices.size} Geräte" else "Nicht verbunden") else "Aus", rowMod("sonoff")) { lastPage = "sonoff"; page = "sonoff" }
                PageRow("tado°", if (modules.tado) (if (tado.loggedIn) "${tado.rooms.size} Räume" else "Nicht angemeldet") else "Aus", rowMod("tado")) { lastPage = "tado"; page = "tado" }
                PageRow("Nuki", if (modules.nuki) (if (nuki.loaded) "${nuki.locks.size} ${if (nuki.locks.size == 1) "Schloss" else "Schlösser"}" else "Nicht verbunden") else "Aus", rowMod("nuki")) { lastPage = "nuki"; page = "nuki" }
                PageRow("Ring", if (modules.ring) (if (!ring.loggedIn) "Nicht angemeldet" else if (ring.loaded && ring.devices.isEmpty() && ring.places.size > 1) "Standort wählen" else "${ring.devices.size} Geräte") else "Aus", rowMod("ring")) { lastPage = "ring"; page = "ring" }
                PageRow("Home Connect", if (modules.homeConnect) (if (hc.loggedIn) "${hc.devices.size} Geräte" else "Nicht angemeldet") else "Aus", rowMod("hc")) { lastPage = "hc"; page = "hc" }
                PageRow("Tibber", if (modules.tibber) (tibber.current?.let { cents(it.total) } ?: "Nicht verbunden") else "Aus", rowMod("tibber")) { lastPage = "tibber"; page = "tibber" }
                PageRow("Anker SOLIX", if (modules.anker) (if (anker.updated > 0) anker.siteName ?: "Verbunden" else "Nicht verbunden") else "Aus", rowMod("anker")) { lastPage = "anker"; page = "anker" }
                PageRow("Bambu Lab", if (modules.bambu) (if (bambu.loggedIn) "${bambu.printers.size} Drucker" else "Nicht angemeldet") else "Aus", rowMod("bambu")) { lastPage = "bambu"; page = "bambu" }
                PageRow("Roborock", if (modules.roborock) (if (robo.loggedIn) "${robo.devices.size} Geräte" else "Nicht angemeldet") else "Aus", rowMod("roborock")) { lastPage = "roborock"; page = "roborock" }
                Header("Apple Home")
                PageRow("HomeKit-Brücke", if (modules.homekit) (if (bridge.paired) "Verbunden" else "Bereit") else "Aus", rowMod("homekit")) { lastPage = "homekit"; page = "homekit" }
                Header("Allgemein")
                PageRow("Einblendungen", if (prefs.islandOn) "An" else "Kino-Modus (aus)", rowMod("island")) { lastPage = "island"; page = "island" }
                PageRow("Darstellung", if (prefs.tilesPerRow == 0) "Automatisch" else "${prefs.tilesPerRow} Kacheln pro Reihe", rowMod("display")) { lastPage = "display"; page = "display" }
                PageRow("Räume", "${de.oettlin.smarthometv.orderedRooms(app).size}", rowMod("rooms")) { lastPage = "rooms"; page = "rooms" }
                PageRow("Geräte", "", rowMod("devices")) { lastPage = "devices"; page = "devices" }
                PageRow("Sicherheit (PIN)", if (PinLock.isSet(prefs)) "An" else "Aus", rowMod("pin")) { lastPage = "pin"; page = "pin" }
                PageRow("Backup", "", rowMod("backup")) { lastPage = "backup"; page = "backup" }
                PageRow("Hintergrund", "", rowMod("background")) { lastPage = "background"; page = "background" }
                PageRow("Über Smarthome TV", app.updater.currentVersion, rowMod("about")) { lastPage = "about"; page = "about" }
            }

            when (page) {
                "hue" -> HuePage(app)
                "comfee" -> ComfeePage(app)
                "hc" -> HomeConnectPage(app)
                "tibber" -> TibberPage(app)
                "anker" -> AnkerPage(app)
                "homee" -> HomeePage(app)
                "shelly" -> ShellyPage(app)
                "meross" -> MerossPage(app)
                "sonoff" -> SonoffPage(app)
                "tado" -> TadoPage(app)
                "nuki" -> NukiPage(app)
                "ring" -> RingPage(app)
                "bambu" -> BambuPage(app)
                "roborock" -> RoborockPage(app)
                "island" -> IslandPage(app)
                "display" -> DisplayPage(app)
                "rooms" -> RoomsPage(app)
                "devices" -> DevicesPage(app)
                "homekit" -> HomeKitPage(app)
                "pin" -> PinPage(app)
                "backup" -> BackupPage(app)
                "background" -> BackgroundPage(app)
                "about" -> AboutPage(app)
            }

            Spacer(Modifier.height(20.dp))
        }
        }
      }
    }
}

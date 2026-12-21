package de.oettlin.smarthometv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import de.oettlin.smarthometv.service.BackgroundAccess
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.SolarPower
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.homekit.PrefsAuthInfo
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.delay

/**
 * Einstellungen als Liste wie in Best Seat / tvOS: Zeilen mit Name links und Wert rechts.
 * Die Tastatur erscheint erst nach OK auf einer Zeile, nicht schon beim Durchblättern.
 */
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = app.prefs
    val comfee by app.comfee.state.collectAsStateWithLifecycle()
    val hue by app.hue.state.collectAsStateWithLifecycle()
    val hc by app.homeConnect.state.collectAsStateWithLifecycle()
    val tibber by app.tibber.state.collectAsStateWithLifecycle()
    val anker by app.anker.state.collectAsStateWithLifecycle()
    val upd by app.updater.state.collectAsStateWithLifecycle()
    val homee by app.homee.state.collectAsStateWithLifecycle()
    val robo by app.roborock.state.collectAsStateWithLifecycle()
    val shelly by app.shelly.state.collectAsStateWithLifecycle()
    val meross by app.meross.state.collectAsStateWithLifecycle()
    var merossMail by remember { mutableStateOf("") }
    var merossPw by remember { mutableStateOf("") }
    var merossMfa by remember { mutableStateOf("") }
    var merossRegion by remember { mutableStateOf("eu") }
    val sonoff by app.sonoff.state.collectAsStateWithLifecycle()
    val roomTick by app.roomChanges.collectAsStateWithLifecycle()
    var pickRoomFor by remember { mutableStateOf<de.oettlin.smarthometv.DeviceRef?>(null) }
    var editRoom by remember { mutableStateOf<String?>(null) }
    var roomMsg by remember { mutableStateOf("") }
    var roboCode by remember { mutableStateOf("") }
    var bambuPw by remember { mutableStateOf("") }
    var bambuCode by remember { mutableStateOf("") }
    val bambu by app.bambu.state.collectAsStateWithLifecycle()
    var overlayOk by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    var overlayMsg by remember { mutableStateOf("") }

    var ip by remember { mutableStateOf(prefs.comfeeIp) }
    var id by remember { mutableStateOf(prefs.comfeeId) }
    var token by remember { mutableStateOf(prefs.comfeeToken) }
    var key by remember { mutableStateOf(prefs.comfeeKey) }
    var hueIp by remember { mutableStateOf(prefs.hueIp) }
    var hcId by remember { mutableStateOf(prefs.hcClientId) }
    var hcSecret by remember { mutableStateOf(prefs.hcClientSecret) }
    var comfeeHk by remember { mutableStateOf(prefs.comfeeHomeKit) }
    var hcHk by remember { mutableStateOf(prefs.hcHomeKit) }
    val modules by app.modules.collectAsStateWithLifecycle()
    val bridge by BridgeService.status.collectAsStateWithLifecycle()
    var comfeeMsg by remember { mutableStateOf("") }
    var homekitMsg by remember { mutableStateOf("") }
    var hueMsg by remember { mutableStateOf("") }
    var pinFlow by remember { mutableStateOf("") }   // "", "new", "old-change", "old-remove"
    var pinFirst by remember { mutableStateOf("") }
    var pinMsg by remember { mutableStateOf("") }
    var bkPassword by remember { mutableStateOf("") }
    var bkMsg by remember { mutableStateOf("") }
    var bkBusy by remember { mutableStateOf(false) }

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

            if (page == "hue") {
            ToggleRow("Hue nutzen", modules.hue) { prefs.hueEnabled = it; app.applyModules() }
            if (modules.hue) {
                HomeKitRow(modules.homekit, prefs.hueHomeKit, "In Apple Home zeigen") { prefs.hueHomeKit = it }
                EditRow("IP der Bridge", hueIp) { hueIp = it }
                ActionRow("Bridge suchen") {
                    hueMsg = "Suche …"
                    app.hue.discover { found ->
                        if (found != null) { hueIp = found; prefs.hueIp = found; hueMsg = "Gefunden: $found" }
                        else hueMsg = "Keine Bridge gefunden – IP von Hand eintragen"
                    }
                }
                ActionRow(if (hue.configured) "Neu koppeln" else "Koppeln (erst Knopf auf der Bridge drücken)") {
                    prefs.hueIp = hueIp
                    app.hue.pair()
                }
                Note(hueMsg.ifBlank { null })
                Note(hue.pairingHint ?: if (hue.configured) "Gekoppelt · ${hue.lights.size} Geräte" else null)
                Note("Hue verbindet sich selbst mit Apple Home, deshalb nicht über diese App.")
            }
            }

            if (page == "comfee") {
            ToggleRow("Luftentfeuchter nutzen", modules.comfee) { prefs.comfeeEnabled = it; app.applyModules() }
            if (modules.comfee) {
                EditRow("IP-Adresse", ip) { ip = it }
                EditRow("Geräte-ID", id) { id = it }
                EditRow("Token", token, secret = true) { token = it }
                EditRow("Key", key, secret = true) { key = it }
                ActionRow("Speichern & verbinden") {
                    prefs.comfeeIp = ip; prefs.comfeeId = id; prefs.comfeeToken = token; prefs.comfeeKey = key
                    app.applyModules()
                    comfeeMsg = "Gespeichert – verbinde …"
                }
                if (modules.homekit) ToggleRow("In Apple Home zeigen", comfeeHk) {
                    comfeeHk = it; prefs.comfeeHomeKit = it; BridgeService.restart(context)
                }
                Note(comfeeMsg.ifBlank { null })
                Note(comfee.error?.let { "Letzter Fehler: $it" }, warn = true)
                Note(comfee.status?.let { "Diagnose: $it" })
            }
            }

            if (page == "hc") {
            ToggleRow("Home Connect nutzen", modules.homeConnect) { prefs.hcEnabled = it; app.applyModules() }
            if (modules.homeConnect) {
                EditRow("Client ID", hcId) { hcId = it; prefs.hcClientId = it; app.homeConnect.reconfigure(); app.applyModules() }
                EditRow("Client Secret", hcSecret, secret = true) { hcSecret = it; prefs.hcClientSecret = it; app.homeConnect.verifySecret() }
                if (!hc.loggedIn) {
                    ActionRow(if (hc.login != null) "Anmeldung läuft – Code ${hc.login!!.userCode}" else "Bei Home Connect anmelden", enabled = hcId.isNotBlank()) {
                        app.homeConnect.startLogin()
                    }
                } else {
                    if (hc.coffeeMakers.size > 1) {
                        hc.coffeeMakers.forEach { m ->
                            ActionRow((if (m.haId == hc.appliance?.haId) "✓ " else "    ") + "${m.name}${if (m.connected) "" else " (nicht verbunden)"}") {
                                app.homeConnect.selectAppliance(m.haId)
                            }
                        }
                    }
                    InfoRow("Gerät", hc.appliance?.let { "${it.brand} ${it.name} · ${coffeeStatus(hc)}" } ?: "Suche …")
                    if (hc.devices.isNotEmpty()) Note("Auf der Startseite zeigen:")
                    hc.devices.values.sortedBy { it.appliance.name }.forEach { d ->
                        ToggleRow("${d.appliance.name} (${applianceType(d.appliance.type).first})", d.appliance.haId !in hc.hidden) {
                            app.homeConnect.setHidden(d.appliance.haId, !it)
                        }
                    }
                    InfoRow("Zustand", coffeeDiagnosis(hc))
                    ActionRow("Zustand neu laden") { app.homeConnect.refreshNow() }
                    if (hcSecret.isNotBlank()) ActionRow("Secret prüfen") { app.homeConnect.verifySecret() }
                    if (modules.homekit) ToggleRow("In Apple Home zeigen", hcHk) {
                        hcHk = it; prefs.hcHomeKit = it; BridgeService.restart(context)
                    }
                    ActionRow("Abmelden") { app.homeConnect.logout() }
                }
                Note(if (hcSecret.isBlank()) "Ohne Client Secret hält die Anmeldung nur 24 Stunden." else hc.secretCheck,
                    warn = hc.secretCheck?.contains("✓") == false && hcSecret.isNotBlank())
                Note(hc.error?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "tibber") {
            ToggleRow("Tibber nutzen", modules.tibber) { prefs.tibberEnabled = it; app.applyModules() }
            if (modules.tibber) {
                HomeKitRow(modules.homekit, prefs.tibberHomeKit, "In Apple Home zeigen („Strom günstig“)") { prefs.tibberHomeKit = it }
                EditRow("Zugangs-Token", prefs.tibberToken, secret = true) { prefs.tibberToken = it; app.tibber.applyEnabled(); app.applyModules() }
                InfoRow("Zuhause", tibber.homeName?.let { "$it · Pulse: ${if (tibber.liveEnabled) "ja" else "nein"}" } ?: if (prefs.tibberToken.isBlank()) "Token fehlt" else "Lade …")
                tibber.current?.let { InfoRow("Preis jetzt", "${cents(it.total)} · ${levelName(it.level)} · ${tibber.prices.size} Preise geladen") }
                Note("Token unter developer.tibber.com → Access Token erstellen. Tibber verbindet sich nicht mit Apple Home.")
                Note(tibber.error?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "anker") {
            ToggleRow("Anker nutzen", modules.anker) { prefs.ankerEnabled = it; app.applyModules() }
            if (modules.anker) {
                HomeKitRow(modules.homekit, prefs.ankerHomeKit, "In Apple Home zeigen („Solarstrom übrig“)") { prefs.ankerHomeKit = it }
                EditRow("E-Mail (Anker-App)", prefs.ankerEmail) { prefs.ankerEmail = it; app.anker.applyEnabled(); app.applyModules() }
                EditRow("Passwort", prefs.ankerPassword, secret = true) { prefs.ankerPassword = it; app.anker.applyEnabled(); app.applyModules() }
                EditRow("Land (2 Buchstaben)", prefs.ankerCountry) { prefs.ankerCountry = it; app.anker.applyEnabled() }
                InfoRow("Anlage", if (anker.updated > 0) "${anker.siteName} · Solar ${anker.solarPower?.let { watts(it) } ?: "–"} · Akku ${anker.batterySoc?.toInt() ?: "–"} %" else "Noch keine Daten")
                Note("Inoffizielle Schnittstelle der Anker-App (nachgebaut nach anker-solix-api). Das Passwort bleibt auf dem TV gespeichert, weil die Anmeldung sich alle paar Tage erneuert.")
                Note(anker.rawKeys.ifBlank { null }?.let { "Felder: $it" })
                Note(anker.error?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "homee") {
            ToggleRow("homee nutzen", modules.homee) { prefs.homeeEnabled = it; app.applyModules() }
            if (modules.homee) {
                HomeKitRow(modules.homekit, prefs.homeeHomeKit, "In Apple Home zeigen") { prefs.homeeHomeKit = it }
                EditRow("IP des homee", prefs.homeeHost) { prefs.homeeHost = it; app.homee.applyEnabled() }
                EditRow("Benutzer", prefs.homeeUser) { prefs.homeeUser = it; app.homee.applyEnabled() }
                EditRow("Passwort", prefs.homeePassword, secret = true) { prefs.homeePassword = it; app.homee.applyEnabled() }
                InfoRow("Status", if (homee.connected) "Verbunden · ${homee.nodes.size} Geräte" else homee.error ?: "Nicht verbunden")
                Note("Lokal im Heimnetz (Port 7681). Das Passwort bleibt auf dem TV, damit sich die App nach einem Neustart des homee wieder anmelden kann.")
            }
            }

            if (page == "shelly") {
            ToggleRow("Shelly nutzen", modules.shelly) { prefs.shellyEnabled = it; app.applyModules() }
            if (modules.shelly) {
                HomeKitRow(modules.homekit, prefs.shellyHomeKit, "In Apple Home zeigen") { prefs.shellyHomeKit = it }
                EditRow("IP-Adressen (mit Komma getrennt)", prefs.shellyHosts) { prefs.shellyHosts = it; app.shelly.applyEnabled() }
                EditRow("Passwort (falls gesetzt)", prefs.shellyPassword, secret = true) { prefs.shellyPassword = it; app.shelly.applyEnabled() }
                InfoRow("Status", if (shelly.channels.isNotEmpty()) "Verbunden · ${shelly.channels.size} Schalter" else shelly.error ?: "Nicht verbunden")
                Note(shelly.error?.takeIf { shelly.channels.isNotEmpty() }?.let { "Letzter Fehler: $it" }, warn = true)
                Note("Lokal im Heimnetz, ohne Cloud. Unterstützt Shelly Plus/Pro (Gen2 und neuer), Gen1 und die Firmware Shelly-HomeKit. Die IP-Adresse im Router fest vergeben, damit sie sich nicht ändert. Hat das Gerät ein Passwort (Benutzer admin), hier eintragen; es gilt für alle Shellys. Namen kommen aus der Shelly-App.")
            }
            }

            if (page == "meross") {
            ToggleRow("Meross nutzen", modules.meross) { prefs.merossEnabled = it; app.applyModules() }
            if (modules.meross) {
                HomeKitRow(modules.homekit, prefs.merossHomeKit, "In Apple Home zeigen") { prefs.merossHomeKit = it }
                EditRow("IP-Adressen (mit Komma getrennt)", prefs.merossHosts) { prefs.merossHosts = it; app.meross.applyEnabled() }
                InfoRow("Schlüssel", if (prefs.merossKey.isBlank()) "Fehlt" else "Gespeichert")
                EditRow("Meross-Konto: E-Mail", merossMail) { merossMail = it }
                EditRow("Meross-Konto: Passwort", merossPw, secret = true) { merossPw = it }
                ToggleRow("Region: Europa", merossRegion == "eu") { merossRegion = "eu" }
                ToggleRow("Region: USA", merossRegion == "us") { merossRegion = "us" }
                ToggleRow("Region: Asien/Pazifik", merossRegion == "ap") { merossRegion = "ap" }
                if (meross.mfaNeeded) EditRow("Zwei-Faktor-Code", merossMfa) { merossMfa = it }
                ActionRow(if (meross.keyBusy) "Einen Moment …" else "Schlüssel aus Meross-Konto holen", enabled = !meross.keyBusy && merossMail.isNotBlank() && merossPw.isNotBlank()) {
                    // Keep the password until the key arrived: the second try (with the two-factor code) needs it again
                    app.meross.fetchKey(merossMail, merossPw, merossRegion, merossMfa)
                }
                Note(meross.keyMessage)
                InfoRow("Status", if (meross.channels.isNotEmpty()) "Verbunden · ${meross.channels.size} Steckdosen" else meross.error ?: "Nicht verbunden")
                Note(meross.error?.takeIf { meross.channels.isNotEmpty() }?.let { "Letzter Fehler: $it" }, warn = true)
                Note("Die Steckdosen werden lokal im Heimnetz gesteuert. Nur einmal wird der Schlüssel aus dem Meross-Konto gebraucht; das Passwort wird nicht gespeichert, die Anmeldung wird danach beendet. IP-Adressen im Router fest vergeben. Namen aus der Meross-App gibt es lokal nicht, die Kacheln heißen nach Modell und Adresse.")
            }
            }

            if (page == "sonoff") {
            ToggleRow("Sonoff AirGuard nutzen", modules.sonoff) { prefs.sonoffEnabled = it; app.applyModules() }
            if (modules.sonoff) {
                HomeKitRow(modules.homekit, prefs.sonoffHomeKit, "In Apple Home zeigen") { prefs.sonoffHomeKit = it }
                EditRow("E-Mail (eWeLink-App)", prefs.sonoffEmail) { prefs.sonoffEmail = it; app.sonoff.applyEnabled(); app.applyModules() }
                EditRow("Passwort", prefs.sonoffPassword, secret = true) { prefs.sonoffPassword = it; app.sonoff.applyEnabled(); app.applyModules() }
                EditRow("Ländervorwahl (z. B. +49)", prefs.sonoffCountryCode) { prefs.sonoffCountryCode = it; app.sonoff.applyEnabled() }
                EditRow("AppID (eWeLink-Entwickler)", prefs.sonoffAppId) { prefs.sonoffAppId = it; app.sonoff.applyEnabled(); app.applyModules() }
                EditRow("AppSecret", prefs.sonoffAppSecret, secret = true) { prefs.sonoffAppSecret = it; app.sonoff.applyEnabled(); app.applyModules() }
                InfoRow("Status", if (sonoff.devices.isNotEmpty()) "Verbunden · ${sonoff.devices.size} Geräte" else sonoff.error ?: "Noch keine Daten")
                Note("Liest den AirGuard über die eWeLink-Cloud (Abfrage alle 2 Minuten). Dafür unter dev.ewelink.cc kostenlos ein Entwicklerkonto anlegen, eine App erstellen und AppID und AppSecret hier eintragen. Der AirGuard hat keinen lokalen eWeLink-Modus. Experimentell: die Feldnamen der Messwerte sind nicht dokumentiert.")
                Note(sonoff.rawKeys.ifBlank { null }?.let { "Felder: $it" })
                Note(sonoff.error?.takeIf { sonoff.devices.isNotEmpty() }?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "bambu") {
            ToggleRow("Bambu Lab nutzen", modules.bambu) { prefs.bambuEnabled = it; app.applyModules() }
            if (modules.bambu) {
                HomeKitRow(modules.homekit, prefs.bambuHomeKit, "In Apple Home zeigen („druckt“, „fertig“, Fortschritt)") { prefs.bambuHomeKit = it }
                if (!bambu.loggedIn) {
                    EditRow("E-Mail (Bambu-Konto)", prefs.bambuEmail) { prefs.bambuEmail = it }
                    ToggleRow("Konto in China (bambulab.cn)", prefs.bambuChina) { prefs.bambuChina = it }
                    if (!bambu.needsCode && !bambu.needsTfa) {
                        EditRow("Passwort", bambuPw, secret = true) { bambuPw = it }
                        ActionRow(if (bambu.busy) "Melde an …" else "Anmelden", enabled = !bambu.busy && prefs.bambuEmail.isNotBlank() && bambuPw.isNotBlank()) {
                            app.bambu.login(bambuPw); bambuPw = ""
                        }
                        ActionRow("Ohne Passwort: Code per E-Mail", enabled = !bambu.busy && prefs.bambuEmail.isNotBlank()) { app.bambu.requestCode() }
                    } else {
                        EditRow(if (bambu.needsTfa) "Code aus der Authenticator-App" else "Code aus der E-Mail", bambuCode) { bambuCode = it }
                        ActionRow(if (bambu.busy) "Melde an …" else "Mit Code anmelden", enabled = !bambu.busy && bambuCode.isNotBlank()) {
                            if (bambu.needsTfa) app.bambu.loginWithTfa(bambuCode) else app.bambu.loginWithCode(bambuCode); bambuCode = ""
                        }
                        if (bambu.needsCode) ActionRow("Code erneut senden", enabled = !bambu.busy) { app.bambu.requestCode() }
                    }
                } else {
                    InfoRow("Verbindung", if (bambu.connected) "Bambu-Cloud verbunden" else "Verbinde …")
                    bambu.printers.forEach { p -> InfoRow(p.name, listOf(p.model, bambuStatus(p), p.ip?.let { "im Heimnetz $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")) }
                    ActionRow("Neu laden") { app.bambu.refreshNow() }

                    // Bild-in-Bild über anderen Apps (z. B. beim Filmschauen)
                    val pipLabel = when (prefs.bambuPip) { "print" -> "Während des Drucks immer"; "interval" -> "Alle ${prefs.bambuPipEvery} Minuten kurz"; else -> "Aus" }
                    var pip by remember { mutableStateOf(pipLabel) }
                    PageRow("Bild-in-Bild beim Fernsehen", pip, Modifier) {
                        // Aus → immer → alle 5/10/15/30 Minuten → aus
                        val order = listOf("off" to 0, "print" to 0, "interval" to 5, "interval" to 10, "interval" to 15, "interval" to 30)
                        val cur = order.indexOfFirst { it.first == prefs.bambuPip && (it.first != "interval" || it.second == prefs.bambuPipEvery) }
                        val next = order[(cur + 1) % order.size]
                        prefs.bambuPip = next.first; if (next.second > 0) prefs.bambuPipEvery = next.second
                        if (next.first != "off") prefs.bambuPipLast = next.first
                        pip = when (next.first) { "print" -> "Während des Drucks immer"; "interval" -> "Alle ${next.second} Minuten kurz"; else -> "Aus" }
                        de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app)
                    }
                    if (prefs.bambuPip != "off" || pip != "Aus") {
                        val corners = listOf("Oben links", "Oben rechts", "Unten links", "Unten rechts", "Links mittig", "Rechts mittig")
                        // im Uhrzeigersinn: oben links → oben rechts → rechts mittig → unten rechts → unten links → links mittig
                        val cycle = listOf(0, 1, 5, 3, 2, 4)
                        var corner by remember { mutableStateOf(corners[prefs.bambuPipCorner.coerceIn(0, 5)]) }
                        PageRow("Position", corner, Modifier) {
                            prefs.bambuPipCorner = cycle[(cycle.indexOf(prefs.bambuPipCorner.coerceIn(0, 5)) + 1) % cycle.size]; corner = corners[prefs.bambuPipCorner]
                            de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app)
                        }
                        var size by remember { mutableStateOf(prefs.bambuPipSize) }
                        PageRow("Größe", "$size %", Modifier) {
                            val sizes = listOf(50, 75, 100)
                            prefs.bambuPipSize = sizes[(sizes.indexOf(prefs.bambuPipSize) + 1) % sizes.size]; size = prefs.bambuPipSize
                            de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app)
                        }
                        ToggleRow("Kamerabild im Bild-in-Bild", prefs.bambuPipCamera) { prefs.bambuPipCamera = it; de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app) }
                        if (!overlayOk) {
                            ActionRow("Einblenden über anderen Apps erlauben") {
                                scope.launch {
                                    overlayMsg = runCatching { BackgroundAccess.shell(context, "cmd appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow") }.fold({ "" }, { "Nicht möglich: ${it.message}" })
                                    overlayOk = android.provider.Settings.canDrawOverlays(context)
                                    if (overlayOk) de.oettlin.smarthometv.bambu.PrinterOverlay.apply(app)
                                }
                            }
                            Note(overlayMsg.ifBlank { "Für das Bild-in-Bild braucht die App das Recht, über anderen Apps einzublenden." }, warn = overlayMsg.isNotBlank())
                        }
                        ActionRow("Bild-in-Bild jetzt 20 s zeigen", enabled = overlayOk && bambu.printers.isNotEmpty()) { de.oettlin.smarthometv.bambu.PrinterOverlay.preview(app) }
                    }
                    ActionRow("Abmelden") { app.bambu.logout() }
                }
                Note("Über das Bambu-Konto (wie Bambu Handy). Das Passwort wird nicht gespeichert, nur die Anmeldung (gilt etwa 3 Monate). Kamera und Bild nur, wenn der TV im selben Netz wie der Drucker ist. Bei H2D, H2S und P2S am Drucker „LAN Only Liveview“ einschalten (je nach Firmware unter Einstellungen → Netzwerk bei den LAN-Einstellungen); den LAN-Modus selbst nicht, sonst fehlt die Cloud. Neuere Firmware lässt Pause, Stopp und Licht von fremden Apps teils nur im Entwicklermodus zu.")
                Note(bambu.error?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "roborock") {
            ToggleRow("Roborock nutzen", modules.roborock) { prefs.roborockEnabled = it; app.applyModules() }
            if (modules.roborock) {
                HomeKitRow(modules.homekit, prefs.roborockHomeKit, "In Apple Home zeigen („saugt“)") { prefs.roborockHomeKit = it }
                EditRow("E-Mail (Roborock-App)", prefs.roborockEmail) { prefs.roborockEmail = it; app.roborock.applyEnabled() }
                if (!robo.loggedIn) {
                    ActionRow(if (robo.codeSent) "Code erneut anfordern" else "Code per E-Mail anfordern", enabled = prefs.roborockEmail.isNotBlank()) { app.roborock.requestCode() }
                    if (robo.codeSent) {
                        EditRow("Code aus der E-Mail", roboCode) { roboCode = it }
                        ActionRow("Anmelden", enabled = roboCode.isNotBlank()) { app.roborock.loginWithCode(roboCode) }
                    }
                } else {
                    InfoRow("Geräte", if (robo.devices.isEmpty()) "Lade …" else robo.devices.joinToString { "${it.name}: ${roborockStatus(it)}" })
                    ActionRow("Neu laden") { app.roborock.refreshNow() }
                    ActionRow("Abmelden") { app.roborock.logout() }
                }
                Note("Erste Stufe: Zustand und Akku aus der Roborock-Cloud, alle 20 Minuten. Steuern kommt später.")
                Note(robo.error?.let { "Letzter Fehler: $it" }, warn = true)
            }
            }

            if (page == "island") {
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

            if (page == "display") {
                val cur by app.tilesPerRow.collectAsStateWithLifecycle()
                Note("Wie groß die Kacheln auf der Startseite sind. Bei einer festen Zahl wird gescrollt, wenn nicht alles auf den Bildschirm passt.")
                listOf(0, 5, 6, 7, 8).forEach { n ->
                    ToggleRow(if (n == 0) "Automatisch (alles einpassen, höchstens 7 pro Reihe)" else "$n Kacheln pro Reihe", cur == n) {
                        prefs.tilesPerRow = n; app.tilesPerRow.value = n
                    }
                }
            }

            if (page == "rooms") {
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
            }

            if (page == "devices") {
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
            }

            if (page == "homekit") {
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

            if (page == "pin") {
            if (!PinLock.isSet(prefs)) {
                ActionRow("PIN für Einstellungen festlegen") { pinFirst = ""; pinFlow = "new" }
            } else {
                ActionRow("PIN ändern") { pinFlow = "old-change" }
                ActionRow("PIN entfernen") { pinFlow = "old-remove" }
            }
            Note(pinMsg.ifBlank { "Schützt nur die Oberfläche. Wer adb-Zugriff auf den TV hat, kommt trotzdem an die Daten. PIN vergessen: App-Daten löschen." })
            }

            if (page == "backup") {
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
                            hueIp = prefs.hueIp; hcId = prefs.hcClientId; hcSecret = prefs.hcClientSecret
                            ip = prefs.comfeeIp; id = prefs.comfeeId; token = prefs.comfeeToken; key = prefs.comfeeKey
                            comfeeHk = prefs.comfeeHomeKit; hcHk = prefs.hcHomeKit
                            app.homeConnect.reconfigure(); app.applyModules(); BridgeService.restart(context)
                        }
                    } catch (e: Exception) { e.message ?: "Fehler" }
                    bkBusy = false
                }
            }
            Note(bkMsg.ifBlank { "Passwort mindestens 6 Zeichen. Die Datei liegt in Download und enthält alle Zugangsdaten, verschlüsselt. Passwort nicht vergessen." })
            }

            if (page == "background") {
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

            if (page == "about") {
            InfoRow("Version", "${app.updater.currentVersion} (${app.updater.currentCode})")
            ActionRow(if (upd.checking) "Suche …" else "Nach Updates suchen") { app.updater.check() }
            if (upd.newer) ActionRow(upd.downloading?.let { "Lade … $it %" } ?: "Update auf ${upd.latest} installieren") { app.updater.install() }
            Note(upd.message)
            EditRow("GitHub-Token (privates Repo)", prefs.githubToken, secret = true) { prefs.githubToken = it }
            Note("Updates kommen aus den Releases von github.com/Nioet/smarthome-tv. Solange das Repo privat ist, braucht die Suche einen Token mit Leserecht (fine-grained, nur „Contents: Read“).")
            }

            Spacer(Modifier.height(20.dp))
        }
        }
      }
        pickRoomFor?.let { d -> RoomPicker(app, d) { pickRoomFor = null } }
        editRoom?.let { r -> RoomEditor(app, r, { editRoom = it }) { editRoom = null } }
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
        if (hc.login != null) HomeConnectLoginDialog(hc) { }
    }
}

@Composable
private fun Header(text: String) {
    Text(text.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BS.TextDim,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 4.dp))
}

@Composable
private fun Note(text: String?, warn: Boolean = false) {
    if (text.isNullOrBlank()) return
    Text(text, fontSize = 13.sp, color = if (warn) BS.Warn else BS.TextDim, modifier = Modifier.padding(start = 4.dp))
}

/** Zeile im Stil von Best Seat: grau, im Fokus weiß. */
@Composable
private fun RowSurface(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable (focusedLight: Boolean) -> Unit) {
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
private fun ActionRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    RowSurface(onClick, enabled = enabled) {
        Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = BS.Accent.takeIf { enabled } ?: BS.TextDim)
        }
    }
}

@Composable
private fun ToggleRow(label: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    RowSurface({ onChange(!on) }, modifier = modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            // Schalter wie in tvOS
            Box(
                Modifier.width(46.dp).height(26.dp)
                    .background(if (on) BS.Accent else if (BS.light) Color(0xFFAAAEB6) else Color(0xFF60626A), RoundedCornerShape(13.dp)),
                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(Modifier.padding(3.dp).width(20.dp).height(20.dp).background(Color.White, RoundedCornerShape(10.dp)))
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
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
private fun EditRow(label: String, valueIn: String, secret: Boolean = false, modifier: Modifier = Modifier, onCommit: (String) -> Unit) {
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
private fun HomeKitRow(bridgeOn: Boolean, initial: Boolean, label: String, onChange: (Boolean) -> Unit) {
    if (!bridgeOn) return
    var on by remember { mutableStateOf(initial) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ToggleRow(label, on) { on = it; onChange(it); BridgeService.restart(ctx) }
}

/** Raum für ein Gerät wählen: vorhandene Räume, Standard oder ein neuer Name. */
@Composable
private fun RoomPicker(app: App, d: de.oettlin.smarthometv.DeviceRef, onDone: () -> Unit) {
    val rooms = de.oettlin.smarthometv.orderedRooms(app)
    var newRoom by remember { mutableStateOf("") }
    fun choose(r: String?) { app.prefs.setRoom(d.key, r); app.roomChanges.value++; onDone() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDone, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(720.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp),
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
private fun RoomEditor(app: App, room: String, onRenamed: (String) -> Unit, onDone: () -> Unit) {
    val tick by app.roomChanges.collectAsStateWithLifecycle()
    @Suppress("UNUSED_VARIABLE") val rt = tick
    val rooms = de.oettlin.smarthometv.orderedRooms(app)
    val pos = rooms.indexOf(room)
    val count = de.oettlin.smarthometv.deviceCount(app, room)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDone, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(720.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp),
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

private fun pageTitle(page: String) = when (page) {
    "hue" -> "Philips Hue"; "comfee" -> "Luftentfeuchter"; "homee" -> "homee"; "shelly" -> "Shelly"; "meross" -> "Meross"; "sonoff" -> "Sonoff AirGuard"; "hc" -> "Home Connect"; "tibber" -> "Tibber"
    "anker" -> "Anker SOLIX"; "roborock" -> "Roborock"; "bambu" -> "Bambu Lab"; "homekit" -> "Apple Home"; "rooms" -> "Räume"; "devices" -> "Geräte"; "pin" -> "Sicherheit"
    "backup" -> "Backup"; "display" -> "Darstellung"; "island" -> "Einblendungen"; "background" -> "Hintergrund"; "about" -> "Über Smarthome TV"; else -> "Einstellungen"
}

/** Großes Symbol links (wie Best Seat) für eine Seite bzw. die ausgewählte Zeile der Übersicht. */
private fun pageIcon(page: String): androidx.compose.ui.graphics.vector.ImageVector = when (page) {
    "hue" -> Icons.Rounded.Lightbulb
    "comfee" -> Icons.Rounded.WaterDrop
    "homee" -> Icons.Rounded.Hub
    "shelly" -> Icons.Rounded.ToggleOn
    "meross" -> Icons.Rounded.Power
    "sonoff" -> Icons.Rounded.Air
    "hc" -> Icons.Rounded.LocalCafe
    "tibber" -> Icons.Rounded.Bolt
    "anker" -> Icons.Rounded.SolarPower
    "roborock" -> Icons.Rounded.CleaningServices
    "bambu" -> Icons.Rounded.Print
    "homekit" -> Icons.Rounded.Home
    "display" -> Icons.Rounded.GridView
    "island" -> Icons.Rounded.Notifications
    "rooms" -> Icons.Rounded.MeetingRoom
    "devices" -> Icons.Rounded.Devices
    "pin" -> Icons.Rounded.Lock
    "backup" -> Icons.Rounded.Backup
    "background" -> Icons.Rounded.Autorenew
    "about" -> Icons.Rounded.Info
    else -> Icons.Rounded.Tune
}

private fun pageDescription(page: String) = when (page) {
    "hue" -> "Lampen und Steckdosen der Hue Bridge im Heimnetz."
    "comfee" -> "Luftentfeuchter von Comfee, direkt im Heimnetz gesteuert."
    "homee" -> "Geräte des homee-Würfels: Rollläden, Dimmer, Sensoren."
    "shelly" -> "Shelly-Schalter und Rollläden im Heimnetz, auch mit der Firmware Shelly-HomeKit."
    "meross" -> "Steckdosen von Meross."
    "sonoff" -> "Luftqualität, Temperatur und Luftfeuchtigkeit vom Sonoff AirGuard."
    "hc" -> "Kaffeemaschine und Hausgeräte über Home Connect."
    "tibber" -> "Strompreis und, mit Pulse, der Verbrauch in Echtzeit."
    "anker" -> "Solar, Akku und Hausverbrauch der Anker SOLIX."
    "roborock" -> "Saugroboter von Roborock."
    "bambu" -> "3D-Drucker von Bambu Lab: Fortschritt, Kamera, Steuern und Bild-in-Bild beim Fernsehen."
    "homekit" -> "Geräte dieser App in Apple Home zeigen."
    "display" -> "Kacheln pro Reihe auf der Startseite."
    "island" -> "Bild-in-Bild, Live-Balken und kurze Mitteilungen über anderen Apps, wie eine Dynamic Island."
    "rooms" -> "Räume umbenennen, anordnen, ausblenden oder anlegen."
    "devices" -> "Geräte einem Raum zuordnen oder ausblenden."
    "pin" -> "Einstellungen mit einem PIN schützen."
    "backup" -> "Einstellungen sichern und wiederherstellen."
    "background" -> "Im Hintergrund weiterlaufen, damit HomeKit und Best Seat aktuell bleiben."
    "about" -> "Version und Updates."
    else -> "Dienste verbinden und die Startseite einrichten. Zurück führt zur Startseite."
}

/** Zeile der Übersicht: Name links, Zustand rechts, öffnet die Unterseite. */
@Composable
private fun PageRow(label: String, status: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    RowSurface(onClick, modifier = modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Text(status, fontSize = 15.sp)
            Text("  ›", fontSize = 18.sp)
        }
    }
}


/** Linke Seite der Einstellungen: großes Symbol und Beschreibung der markierten Zeile. */
@Composable
private fun SettingsSide(page: String, hover: androidx.compose.runtime.State<String>) {
    val shown = page.ifEmpty { hover.value }
              Box(
                  Modifier.size(250.dp).background(if (BS.light) Color(0xFFC9CBD1) else Color(0xFF5C5C5E), RoundedCornerShape(56.dp)),
                  contentAlignment = Alignment.Center,
              ) {
                  androidx.tv.material3.Icon(pageIcon(shown), contentDescription = null, tint = if (BS.light) Color.White else Color(0xFF2C2C2E), modifier = Modifier.size(120.dp))
              }
              Spacer(Modifier.height(24.dp))
              Text(pageDescription(shown), fontSize = 14.sp, color = BS.TextDim, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                  modifier = Modifier.widthIn(max = 380.dp))
}

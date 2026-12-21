package de.oettlin.smarthometv.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.service.BridgeService

// Einstellungen der Dienste im Heimnetz.

@Composable
internal fun HuePage(app: App) {
    val prefs = app.prefs
    val hue by app.hue.state.collectAsStateWithLifecycle()
    var hueIp by remember { mutableStateOf(prefs.hueIp) }
    val modules by app.modules.collectAsStateWithLifecycle()
    var hueMsg by remember { mutableStateOf("") }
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

@Composable
internal fun ComfeePage(app: App) {
    val context = LocalContext.current
    val prefs = app.prefs
    val comfee by app.comfee.state.collectAsStateWithLifecycle()
    var ip by remember { mutableStateOf(prefs.comfeeIp) }
    var id by remember { mutableStateOf(prefs.comfeeId) }
    var token by remember { mutableStateOf(prefs.comfeeToken) }
    var key by remember { mutableStateOf(prefs.comfeeKey) }
    var comfeeHk by remember { mutableStateOf(prefs.comfeeHomeKit) }
    val modules by app.modules.collectAsStateWithLifecycle()
    var comfeeMsg by remember { mutableStateOf("") }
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

@Composable
internal fun HomeePage(app: App) {
    val prefs = app.prefs
    val homee by app.homee.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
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

@Composable
internal fun ShellyPage(app: App) {
    val prefs = app.prefs
    val shelly by app.shelly.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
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

@Composable
internal fun MerossPage(app: App) {
    val prefs = app.prefs
    val meross by app.meross.state.collectAsStateWithLifecycle()
    var merossMail by remember { mutableStateOf("") }
    var merossPw by remember { mutableStateOf("") }
    var merossMfa by remember { mutableStateOf("") }
    var merossRegion by remember { mutableStateOf("eu") }
    val modules by app.modules.collectAsStateWithLifecycle()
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

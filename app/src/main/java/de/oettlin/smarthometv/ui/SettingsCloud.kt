package de.oettlin.smarthometv.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.service.BackgroundAccess
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.launch

// Einstellungen der Dienste mit Anmeldung im Internet.

@Composable
internal fun SonoffPage(app: App) {
    val prefs = app.prefs
    val sonoff by app.sonoff.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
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

@Composable
internal fun HomeConnectPage(app: App) {
    val context = LocalContext.current
    val prefs = app.prefs
    val hc by app.homeConnect.state.collectAsStateWithLifecycle()
    var hcId by remember { mutableStateOf(prefs.hcClientId) }
    var hcSecret by remember { mutableStateOf(prefs.hcClientSecret) }
    var hcHk by remember { mutableStateOf(prefs.hcHomeKit) }
    val modules by app.modules.collectAsStateWithLifecycle()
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
    if (hc.login != null) HomeConnectLoginDialog(hc) { }
}

@Composable
internal fun TibberPage(app: App) {
    val prefs = app.prefs
    val tibber by app.tibber.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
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

@Composable
internal fun AnkerPage(app: App) {
    val prefs = app.prefs
    val anker by app.anker.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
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

@Composable
internal fun BambuPage(app: App) {
    val context = LocalContext.current
    val prefs = app.prefs
    var bambuPw by remember { mutableStateOf("") }
    var bambuCode by remember { mutableStateOf("") }
    val bambu by app.bambu.state.collectAsStateWithLifecycle()
    var overlayOk by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    var overlayMsg by remember { mutableStateOf("") }
    val modules by app.modules.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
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

@Composable
internal fun RoborockPage(app: App) {
    val prefs = app.prefs
    val robo by app.roborock.state.collectAsStateWithLifecycle()
    var roboCode by remember { mutableStateOf("") }
    val modules by app.modules.collectAsStateWithLifecycle()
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

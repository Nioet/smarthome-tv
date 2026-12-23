package de.oettlin.smarthometv.ui

import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Doorbell
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.SolarPower
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App

// Titel, Symbol und Beschreibung der Einstellungsseiten.

internal fun pageTitle(page: String) = when (page) {
    "hue" -> "Philips Hue"; "comfee" -> "Luftentfeuchter"; "homee" -> "homee"; "shelly" -> "Shelly"; "meross" -> "Meross"; "sonoff" -> "Sonoff AirGuard"; "tado" -> "tado°"; "nuki" -> "Nuki"; "ring" -> "Ring"; "hc" -> "Home Connect"; "tibber" -> "Tibber"
    "anker" -> "Anker SOLIX"; "roborock" -> "Roborock"; "bambu" -> "Bambu Lab"; "homekit" -> "Apple Home"; "rooms" -> "Räume"; "devices" -> "Geräte"; "pin" -> "Sicherheit"
    "backup" -> "Backup"; "display" -> "Darstellung"; "island" -> "Einblendungen"; "background" -> "Hintergrund"; "about" -> "Über Smarthome TV"; else -> "Einstellungen"
}

/** Großes Symbol links (wie Best Seat) für eine Seite bzw. die ausgewählte Zeile der Übersicht. */
internal fun pageIcon(page: String): androidx.compose.ui.graphics.vector.ImageVector = when (page) {
    "hue" -> Icons.Rounded.Lightbulb
    "comfee" -> Icons.Rounded.WaterDrop
    "homee" -> Icons.Rounded.Hub
    "shelly" -> Icons.Rounded.ToggleOn
    "meross" -> Icons.Rounded.Power
    "sonoff" -> Icons.Rounded.Air
    "tado" -> Icons.Rounded.Thermostat
    "nuki" -> Icons.Rounded.Lock
    "ring" -> Icons.Rounded.Doorbell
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

internal fun pageDescription(page: String) = when (page) {
    "hue" -> "Lampen und Steckdosen der Hue Bridge im Heimnetz."
    "comfee" -> "Luftentfeuchter von Comfee, direkt im Heimnetz gesteuert."
    "homee" -> "Geräte des homee-Würfels: Rollläden, Dimmer, Sensoren."
    "shelly" -> "Shelly-Schalter und Rollläden im Heimnetz, auch mit der Firmware Shelly-HomeKit."
    "meross" -> "Steckdosen von Meross."
    "tado" -> "Heizung von tado°: Temperatur, Luftfeuchtigkeit und Zieltemperatur je Raum."
    "ring" -> "Türklingel und Gegensprechanlage von Ring: Klingeln, Livebild und Haustür öffnen."
    "nuki" -> "Türschlösser von Nuki: Zustand sehen und verriegeln, mit PIN auch aufschließen."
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

/** Linke Seite der Einstellungen: großes Symbol und Beschreibung der markierten Zeile. */
@Composable
internal fun SettingsSide(page: String, hover: androidx.compose.runtime.State<String>) {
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

package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.Microwave
import androidx.compose.material.icons.rounded.Iron
import androidx.compose.material.icons.rounded.Water
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.homeconnect.HcDevice

/** Gerätetyp von Home Connect auf Deutsch, mit Symbol. */
fun applianceType(type: String): Pair<String, ImageVector> = when (type) {
    "Dishwasher" -> "Geschirrspüler" to Icons.Rounded.Water
    "Washer" -> "Waschmaschine" to Icons.Rounded.LocalLaundryService
    "Dryer" -> "Trockner" to Icons.Rounded.LocalLaundryService
    "WasherDryer" -> "Waschtrockner" to Icons.Rounded.LocalLaundryService
    "CoffeeMaker" -> "Kaffeevollautomat" to Icons.Rounded.LocalCafe
    "Oven" -> "Backofen" to Icons.Rounded.Microwave
    "FridgeFreezer", "Refrigerator", "Freezer", "WineCooler" -> "Kühlschrank" to Icons.Rounded.Kitchen
    "Hood" -> "Dunstabzug" to Icons.Rounded.Kitchen
    "Hob", "CookProcessor" -> "Kochfeld" to Icons.Rounded.Kitchen
    else -> type to Icons.Rounded.Iron
}

private fun duration(sec: Int): String = if (sec >= 3600) "%d:%02d h".format(sec / 3600, sec / 60 % 60) else "${(sec + 59) / 60} min"

private fun programName(key: String?) = key?.substringAfterLast('.')?.replace(Regex("([a-z])([A-Z])"), "$1 $2")

fun deviceStatus(d: HcDevice): String = when {
    !d.appliance.connected -> "Nicht verbunden"
    d.finished -> "Fertig"
    d.running -> listOfNotNull(programName(d.program) ?: "Läuft", d.remaining?.let { "noch ${duration(it)}" },
        d.progress?.takeIf { d.remaining == null }?.let { "$it %" }).joinToString(" · ")
    d.operation?.endsWith(".DelayedStart") == true -> "Startet später" + (d.remaining?.let { " · in ${duration(it)}" } ?: "")
    d.operation?.endsWith(".Pause") == true -> "Pausiert"
    d.operation?.endsWith(".ActionRequired") == true || d.operation?.endsWith(".Error") == true -> "Bitte prüfen"
    d.isOn -> "Bereit"
    d.power?.endsWith(".Standby") == true -> "Standby"
    d.power?.endsWith(".Off") == true -> "Aus"
    else -> "Verbunden"
}

@Composable
fun DeviceTile(d: HcDevice, onClick: () -> Unit) {
    val (_, icon) = applianceType(d.appliance.type)
    AccessoryTile(icon, Color(0xFF4A90FF), d.appliance.name, deviceStatus(d),
        on = d.appliance.connected && (d.running || d.finished || d.isOn),
        tone = when { !d.appliance.connected -> Tone.OFF; d.finished -> Tone.GOOD; d.running || d.isOn -> Tone.ACTIVE; else -> Tone.OFF },
        warn = d.appliance.connected && (d.operation?.endsWith(".Error") == true || d.operation?.endsWith(".ActionRequired") == true),
        onClick = onClick)
}

@Composable
fun DeviceDialog(app: App, d: HcDevice, onDismiss: () -> Unit) {
    val (typeName, _) = applianceType(d.appliance.type)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(640.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(d.appliance.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(listOf(d.appliance.brand, typeName, deviceStatus(d)).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            d.door?.let { Text("Tür: " + if (it.endsWith(".Open")) "offen" else if (it.endsWith(".Closed")) "zu" else it.substringAfterLast('.'), fontSize = 15.sp, color = BS.TextDim) }
            if (d.appliance.connected && d.power != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton(if (d.isOn) "Ausschalten" else "Einschalten", selected = d.isOn) { app.homeConnect.setDevicePower(d.appliance.haId, !d.isOn) }
            }
            Text("Programme startet man aus Sicherheitsgründen am Gerät oder in der Home-Connect-App.", fontSize = 13.sp, color = BS.TextDim)
        }
    }
}

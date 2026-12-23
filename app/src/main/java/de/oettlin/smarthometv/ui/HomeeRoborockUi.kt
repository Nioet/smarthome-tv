package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Blinds
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Sensors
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
import de.oettlin.smarthometv.homee.HomeeNode
import de.oettlin.smarthometv.homee.HomeeType as T
import de.oettlin.smarthometv.roborock.RoborockDevice
import de.oettlin.smarthometv.roborock.roborockStateName
import java.util.Locale

private fun f1(v: Double) = String.format(Locale.GERMANY, "%.1f", v)

private fun homeeIcon(n: HomeeNode): Pair<ImageVector, Color> = when {
    n.profile in 1000..1010 || n.attr(T.DIMMING_LEVEL) != null -> Icons.Rounded.Lightbulb to BS.Lamp
    n.attr(T.TARGET_TEMPERATURE) != null -> Icons.Rounded.DeviceThermostat to BS.Warm
    n.attr(T.POSITION) != null || n.attr(T.UP_DOWN) != null -> Icons.Rounded.Blinds to BS.Accent
    n.attr(T.ON_OFF) != null -> Icons.Rounded.Power to BS.Accent
    n.attr(T.OPEN_CLOSE) != null -> Icons.Rounded.MeetingRoom to BS.Accent
    n.attr(T.FLOOD_ALARM) != null || n.attr(T.WATER_ALARM) != null || n.attr(T.LEAK_ALARM) != null -> Icons.Rounded.Water to BS.Water
    n.attr(T.MOTION_ALARM) != null || n.attr(T.PRESENCE_ALARM) != null -> Icons.Rounded.DirectionsRun to BS.Accent
    n.attr(T.TEMPERATURE) != null -> Icons.Rounded.DeviceThermostat to BS.Warm
    else -> Icons.Rounded.Sensors to BS.Accent
}

/** Alarm eines homee-Sensors (Wasser, Rauch). */
private fun homeeAlarm(n: HomeeNode): String? = when {
    listOf(T.FLOOD_ALARM, T.WATER_ALARM, T.LEAK_ALARM).any { (n.attr(it)?.value ?: 0.0) > 0 } -> "Wasser!"
    (n.attr(T.SMOKE_ALARM)?.value ?: 0.0) > 0 -> "Rauch!"
    else -> null
}

/** Rollladen: Lamellen bis zur Position (homee: % zu); Dimmer an: Lichtschein; Verbrauch: Strom fließt. */
private fun homeeEffect(n: HomeeNode): TileEffect? {
    if (!n.available) return null
    n.attr(T.POSITION)?.let { p -> return TileEffect.Blinds((p.value / 100).toFloat()) }
    if (homeeOn(n)) n.attr(T.DIMMING_LEVEL)?.let { return TileEffect.Light((it.value / 100).toFloat()) }
    return null
}

fun homeeOn(n: HomeeNode): Boolean = (n.attr(T.ON_OFF)?.value ?: 0.0) > 0

/** [stage]: Stufe eines zweistufigen Lüfters, sonst null. */
fun homeeStatus(n: HomeeNode, stage: Int? = null): String {
    if (!n.available) return "Nicht erreichbar"
    homeeAlarm(n)?.let { return it }
    val parts = ArrayList<String>()
    if (stage != null) parts += when (stage) { 0 -> "Aus"; 1 -> "Grundlast"; else -> "Stark" }
    else n.attr(T.ON_OFF)?.let { a -> parts += if (a.value > 0) (n.attr(T.DIMMING_LEVEL)?.let { "An · ${it.value.toInt()} %" } ?: "An") else "Aus" }
    n.attr(T.TEMPERATURE)?.let { parts += "${f1(it.value)} °C" }
    n.attr(T.TARGET_TEMPERATURE)?.let { parts += "Soll ${f1(it.value)} °C" }
    n.attr(T.RELATIVE_HUMIDITY)?.let { parts += "${it.value.toInt()} %" }
    n.attr(T.POSITION)?.let { parts += "${it.value.toInt()} % zu" }
    n.attr(T.OPEN_CLOSE)?.let { parts += if (it.value > 0) "Offen" else "Zu" }
    n.attr(T.CURRENT_ENERGY_USE)?.let { parts += watts(it.value) }
    if (parts.isEmpty()) n.attr(T.BATTERY_LEVEL)?.let { parts += "Akku ${it.value.toInt()} %" }
    return parts.take(2).joinToString(" · ").ifBlank { "–" }
}

/** Farbe für homee: Lichter gelb, Fenster offen orange, reine Temperaturfühler nach Temperatur. */
private fun homeeTone(n: HomeeNode): Tone? {
    if (!n.available) return Tone.OFF
    n.attr(T.OPEN_CLOSE)?.let { return if (it.value > 0) Tone.WARN else Tone.GOOD }
    if (n.attr(T.ON_OFF) == null && n.attr(T.DIMMING_LEVEL) == null && n.attr(T.TARGET_TEMPERATURE) == null)
        n.attr(T.TEMPERATURE)?.let { return temperatureTone(it.value) }
    return null
}

@Composable
fun HomeeTile(app: App, n: HomeeNode, onDetail: () -> Unit) {
    val (icon, tint) = homeeIcon(n)
    val sw = n.attr(T.ON_OFF)?.takeIf { it.editable }
    val stage = de.oettlin.smarthometv.fanStage(app, n)
    AccessoryTile(icon, tint, n.name, homeeStatus(n, stage), on = n.available && (stage?.let { it > 0 } ?: homeeOn(n)), warn = homeeAlarm(n) != null,
        // Ein offener Rollladen läuft nicht: neutral, das Lamellenbild zeigt den Stand
        tone = homeeTone(n) ?: if (sw == null && (n.attr(T.POSITION) ?: n.attr(T.UP_DOWN)) != null) Tone.OFF else null,
        effect = homeeEffect(n),
        onLongClick = onDetail,
        onClick = { if (stage != null) de.oettlin.smarthometv.setFanStage(app, n, if (stage > 0) 0 else 1) else if (sw != null) app.homee.set(n.id, sw.id, if (sw.value > 0) 0.0 else 1.0) else onDetail() })
}

@Composable
fun HomeeDialog(app: App, n: HomeeNode, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(680.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(n.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(listOfNotNull(n.group, homeeStatus(n, de.oettlin.smarthometv.fanStage(app, n))).joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            val stage = de.oettlin.smarthometv.fanStage(app, n)
            if (stage != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Aus", "Grundlast", "Stark").forEachIndexed { i, t -> ChipButton(t, selected = stage == i) { de.oettlin.smarthometv.setFanStage(app, n, i) } }
            } else n.attr(T.ON_OFF)?.takeIf { it.editable }?.let { a ->
                ChipButton(if (a.value > 0) "Ausschalten" else "Einschalten", selected = a.value > 0) { app.homee.set(n.id, a.id, if (a.value > 0) 0.0 else 1.0) }
            }
            n.attr(T.DIMMING_LEVEL)?.takeIf { it.editable }?.let { a ->
                LevelSlider(a.value.toInt(), min = 0) { p -> app.homee.set(n.id, a.id, p.toDouble()) }
            }
            n.attr(T.TARGET_TEMPERATURE)?.takeIf { it.editable }?.let { a ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChipButton("−") { app.homee.set(n.id, a.id, (a.target - 0.5).coerceAtLeast(a.min)) }
                    Text("Soll ${f1(a.target)} °C", fontSize = 18.sp, color = BS.Text, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    ChipButton("+") { app.homee.set(n.id, a.id, (a.target + 0.5).coerceAtMost(a.max)) }
                }
            }
            n.attr(T.POSITION)?.takeIf { it.editable }?.let { a ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChipButton("Öffnen") { app.homee.set(n.id, a.id, 0.0) }
                    ChipButton("50 %") { app.homee.set(n.id, a.id, 50.0) }
                    ChipButton("Schließen") { app.homee.set(n.id, a.id, 100.0) }
                }
            }
            TileMenuChip("homee:${n.id}")
            // Alle Messwerte zur Kontrolle
            Text(n.attrs.filter { it.unit.isNotBlank() }.joinToString("  ·  ") { "${f1(it.value)} ${it.unit}" }.ifBlank { " " }, fontSize = 13.sp, color = BS.TextDim)
        }
    }
}

// ---------------------------------------------------------------- Roborock

fun roborockStatus(d: RoborockDevice): String = if (!d.online) "Offline" else
    listOfNotNull(roborockStateName(d.state), d.battery?.let { "$it %" }).joinToString(" · ")

/** Saugt oder wischt gerade (nicht: lädt, steht, fährt zurück). */
fun roborockBusy(d: RoborockDevice) = d.state in setOf(5, 11, 16, 17, 18, 29) || (d.state ?: 0) in 6301..6310

@Composable
fun RoborockTile(d: RoborockDevice, onClick: () -> Unit) {
    val working = roborockBusy(d)
    AccessoryTile(Icons.Rounded.CleaningServices, BS.Accent, d.name, roborockStatus(d), on = d.online && working,
        tone = when { !d.online -> Tone.OFF; working -> Tone.ACTIVE; d.state == 8 || d.state == 100 -> Tone.GOOD; else -> Tone.OFF },
        warn = d.online && (d.state == 12 || (d.error ?: 0) > 0), onClick = onClick)
}

@Composable
fun RoborockDialog(app: App, d: RoborockDevice, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.popIn().width(680.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(d.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(roborockStatus(d) + (d.error?.takeIf { it > 0 }?.let { " · Fehlercode $it" } ?: ""), fontSize = 15.sp, color = BS.TextDim)
            ChipButton("Neu laden") { app.roborock.refreshNow() }
            Text("Steuern (Start, Pause, Station) kommt in einer späteren Version – Roborock erlaubt das nur über ein eigenes Protokoll.", fontSize = 13.sp, color = BS.TextDim)
            Text("Rohdaten: ${d.raw}", fontSize = 12.sp, color = BS.TextDim)
        }
    }
}

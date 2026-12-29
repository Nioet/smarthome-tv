package de.oettlin.smarthometv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Print
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.bambu.BambuCameraView
import de.oettlin.smarthometv.bambu.BambuPrinter
import de.oettlin.smarthometv.bambu.bambuRemaining
import de.oettlin.smarthometv.bambu.bambuStateName
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** Kurzer Zustand für Kachel und Bild-in-Bild: „Druckt 45 % · 1 h 20 min“. */
fun bambuStatus(p: BambuPrinter): String = when {
    p.active -> listOfNotNull("${bambuStateName(p)} ${p.percent ?: 0} %", bambuRemaining(p.remainingMin)).joinToString(" · ")
    p.failed && p.gcodeState != "IDLE" -> bambuStateName(p) + (p.printError.takeIf { it != 0 }?.let { " · Fehler ${"%08X".format(it)}" } ?: "")
    else -> bambuStateName(p)
}

/** Ist-Wert, beim Heizen mit Ziel: „180 → 220 °C“. */
private fun heatingTo(now: Double, target: Double?) = if (target != null && target > now + 3) "${now.toInt()} → ${target.toInt()}" else "${now.toInt()}"

/** Kurz für die Karte in der Übersicht. */
fun bambuTempsShort(p: BambuPrinter): String = listOfNotNull(
    p.nozzle?.let { "Düse ${it.toInt()}°" }, p.bed?.let { "Bett ${it.toInt()}°" }, p.chamber?.takeIf { it > 0 }?.let { "Innen ${it.toInt()}°" },
).joinToString("\u2002")

fun bambuTemps(p: BambuPrinter): String = listOfNotNull(
    p.nozzle?.let { "Düse ${heatingTo(it, p.nozzleTarget)} °C" + (p.nozzle2?.let { n2 -> " / ${n2.toInt()} °C" } ?: "") },
    p.bed?.let { "Bett ${heatingTo(it, p.bedTarget)} °C" },
    p.chamber?.takeIf { it > 0 }?.let { "Kammer ${it.toInt()} °C" },
).joinToString(" · ")

@Composable
fun BambuTile(p: BambuPrinter, onClick: () -> Unit) {
    AccessoryTile(
        Icons.Rounded.Print, BS.Accent, p.name, bambuStatus(p), on = p.active,
        tone = when { !p.online -> Tone.OFF; p.failed && p.gcodeState != "IDLE" -> Tone.BAD; p.paused -> Tone.WARN; p.printing -> Tone.ACTIVE; p.finished -> Tone.DONE; else -> Tone.OFF },
        warn = p.hms > 0 && p.active,
        effect = if (p.active) TileEffect.Progress((p.percent ?: 0) / 100f) else null,
        onClick = onClick,
    )
}

@Composable
fun BambuDialog(app: App, p: BambuPrinter, onDismiss: () -> Unit) {
    val s by app.bambu.state.collectAsStateWithLifecycle()
    var confirmStop by remember { mutableStateOf(false) }
    var lightTouched by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    // Die Kamera liefert nur bei eingeschaltetem Kammerlicht ein Bild: beim Öffnen einschalten, beim Schließen
    // wieder aus – aber nur, wenn wir es selbst eingeschaltet haben und es niemand umgeschaltet hat.
    val serial = p.serial
    androidx.compose.runtime.DisposableEffect(serial) {
        val turnedOn = p.light == false && p.ip != null
        if (turnedOn) app.bambu.setLight(p, true)
        onDispose {
            val now = app.bambu.state.value.printers.firstOrNull { it.serial == serial }
            if (turnedOn && now != null && !lightTouched) app.bambu.setLight(now, false)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(Modifier.popIn().background(BS.Panel, RoundedCornerShape(28.dp)).padding(28.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            // Kamera links, 16:9
            AndroidView(
                factory = { ctx -> BambuCameraView(ctx) },
                update = { it.show(p) },
                onRelease = { it.release() },
                modifier = Modifier.width(560.dp).aspectRatio(1680f / 1080f).clip(RoundedCornerShape(16.dp)),
            )
            Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(listOf(p.model, bambuStatus(p)).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
                p.file?.takeIf { p.active || p.finished }?.let { Text(it, fontSize = 14.sp, color = BS.Text, maxLines = 2) }
                if (p.active && (p.totalLayers ?: 0) > 0) Text("Schicht ${p.layer ?: 0} von ${p.totalLayers}", fontSize = 14.sp, color = BS.TextDim)
                bambuTemps(p).takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 14.sp, color = BS.TextDim) }
                if (p.hms > 0) Text("${p.hms} Hinweis(e) am Drucker", fontSize = 14.sp, color = Tone.WARN.color)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    when {
                        p.printing -> ChipButton("Pause", modifier = Modifier.focusRequester(first)) { app.bambu.pause(p) }
                        p.paused -> ChipButton("Fortsetzen", selected = true, modifier = Modifier.focusRequester(first)) { app.bambu.resume(p) }
                    }
                    ChipButton(if (p.light == true) "Licht aus" else "Licht an",
                        modifier = if (!p.active) Modifier.focusRequester(first) else Modifier) { lightTouched = true; app.bambu.setLight(p, p.light != true) }
                }
                p.nextCamera?.let { next -> ChipButton("Zeige ${de.oettlin.smarthometv.bambu.bambuCameraName(next)}") { app.bambu.setCamera(p, next) } }
                if (p.active) {
                    if (!confirmStop) ChipButton("Druck abbrechen …") { confirmStop = true }
                    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipButton("Nein") { confirmStop = false }
                        ChipButton("Ja, abbrechen") { confirmStop = false; app.bambu.stopPrint(p) }
                    }
                }
                s.message?.let { Text(it, fontSize = 13.sp, color = Tone.WARN.color) }
                if (p.ip == null) Text("Kamera und Befehle über das Heimnetz, sobald der Drucker seine Adresse gemeldet hat.", fontSize = 12.sp, color = BS.TextDim)
            }
        }
    }
}

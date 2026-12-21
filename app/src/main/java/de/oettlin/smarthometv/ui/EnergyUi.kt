package de.oettlin.smarthometv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.SolarPower
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Today
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import de.oettlin.smarthometv.anker.AnkerState
import de.oettlin.smarthometv.tibber.TibberPrice
import de.oettlin.smarthometv.tibber.TibberState
import java.time.OffsetDateTime
import java.util.Locale

private val Green = Color(0xFF34C759)
private val Orange = Color(0xFFFF9F0A)

fun levelName(level: String) = when (level) {
    "VERY_CHEAP" -> "sehr günstig"
    "CHEAP" -> "günstig"
    "NORMAL" -> "normal"
    "EXPENSIVE" -> "teuer"
    "VERY_EXPENSIVE" -> "sehr teuer"
    else -> ""
}

private fun levelColor(level: String) = when (level) {
    "VERY_CHEAP", "CHEAP" -> Green
    "EXPENSIVE" -> Orange
    "VERY_EXPENSIVE" -> BS.Warn
    else -> BS.Accent
}

fun cents(eur: Double) = String.format(Locale.GERMANY, "%.1f ct", eur * 100)
fun watts(w: Double) = if (kotlin.math.abs(w) >= 1000) String.format(Locale.GERMANY, "%.2f kW", w / 1000) else "${w.toInt()} W"

/** Preise von 6 h vor bis 6 h nach jetzt (der Punkt „jetzt“ liegt so in der Mitte, frei vom Symbol) als Kurve für die Kachel. */
fun priceCurve(t: TibberState): TileEffect.PriceCurve? {
    val now = java.time.OffsetDateTime.now()
    val window = t.prices.filter { it.startsAt.isAfter(now.minusHours(6)) && it.startsAt.isBefore(now.plusHours(6)) }
    if (window.size < 2) return null
    val idx = window.indexOfLast { !it.startsAt.isAfter(now) }.coerceAtLeast(0)
    return TileEffect.PriceCurve(window.map { it.total.toFloat() }, idx)
}

/** Kurztext für Kopfzeile und spätere Best-Seat-Anzeige. */
fun priceSummary(t: TibberState): String? = t.current?.let { "${cents(it.total)} · ${levelName(it.level)}" }

@Composable
fun TibberTiles(t: TibberState, onOpen: () -> Unit, onSettings: () -> Unit) {
    if (!t.configured) {
        AccessoryTile(Icons.Rounded.Bolt, Orange, "Tibber", "Einrichten", on = false, onClick = onSettings)
        return
    }
    val cur = t.current
    AccessoryTile(
        Icons.Rounded.Bolt, cur?.let { levelColor(it.level) } ?: Orange, "Strompreis",
        cur?.let { "${cents(it.total)} · ${levelName(it.level)}" } ?: (t.error ?: "Lade …"),
        on = false, tone = priceTone(cur?.level), effect = priceCurve(t), onClick = onOpen,
    )
    if (t.liveEnabled) {
        val prod = t.powerProduction ?: 0.0
        AccessoryTile(
            Icons.Rounded.Speed, BS.Accent, if (prod > 0) "Einspeisung" else "Verbrauch jetzt",
            when { prod > 0 -> watts(prod); t.power != null -> watts(t.power); else -> "Warte auf Pulse …" },
            on = false, tone = if (prod > 0) Tone.GOOD else Tone.OFF,
            effect = (if (prod > 0) prod else t.power ?: 0.0).takeIf { it > 5 }?.let { TileEffect.Flow(it.toFloat()) }, onClick = onOpen,
        )
        if (t.consumptionToday != null) {
            AccessoryTile(
                Icons.Rounded.Today, BS.Accent, "Heute",
                String.format(Locale.GERMANY, "%.1f kWh", t.consumptionToday) +
                    (t.costToday?.let { String.format(Locale.GERMANY, " · %.2f €", it) } ?: ""),
                on = false, onClick = onOpen,
            )
        }
    }
}

@Composable
fun TibberDialog(t: TibberState, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(820.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Strompreis", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(listOfNotNull(t.homeName, t.current?.let { "jetzt ${cents(it.total)} (${levelName(it.level)})" }).joinToString(" · "),
                fontSize = 15.sp, color = BS.TextDim)
            if (t.prices.isNotEmpty()) PriceChart(t.prices, Modifier.fillMaxWidth().height(220.dp))
            t.cheapestAhead?.let {
                Text("Am günstigsten: ${it.startsAt.toLocalTime().toString().take(5)} Uhr" +
                    (if (it.isTomorrow) " (morgen)" else "") +
                    " · ${cents(it.total)}", fontSize = 16.sp, color = Green)
            }
            if (t.prices.none { it.isTomorrow })
                Text("Die Preise für morgen kommen meist am frühen Nachmittag.", fontSize = 14.sp, color = BS.TextDim)
            if (t.liveEnabled) Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                t.power?.let { Stat2("Bezug", watts(it)) }
                t.powerProduction?.takeIf { it > 0 }?.let { Stat2("Einspeisung", watts(it)) }
                t.consumptionToday?.let { Stat2("Heute", String.format(Locale.GERMANY, "%.1f kWh", it)) }
                t.costToday?.let { Stat2("Kosten heute", String.format(Locale.GERMANY, "%.2f €", it)) }
            }
            t.error?.let { Text(it, fontSize = 14.sp, color = BS.Warn) }
        }
    }
}

@Composable
private fun Stat2(label: String, value: String) {
    Column {
        Text(label, fontSize = 14.sp, color = BS.TextDim)
        Text(value, fontSize = 28.sp, fontWeight = FontWeight.Light, color = BS.Text)
    }
}

/** Balken je Abschnitt; der aktuelle ist hell, Farbe nach Preisstufe. Stundenlinien alle 6 Stunden. */
@Composable
private fun PriceChart(prices: List<TibberPrice>, modifier: Modifier) {
    val now = OffsetDateTime.now()
    val max = (prices.maxOf { it.total } * 1.1).coerceAtLeast(0.01)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(modifier) {
            val n = prices.size
            val w = size.width / n
            prices.forEachIndexed { i, p ->
                val h = (p.total / max * size.height).toFloat()
                val isNow = !p.startsAt.isAfter(now) && (i == n - 1 || prices[i + 1].startsAt.isAfter(now))
                val c = levelColor(p.level)
                drawRoundRect(
                    if (isNow) Color.White else c.copy(alpha = if (p.startsAt.isBefore(now) && !isNow) 0.35f else 0.85f),
                    Offset(i * w + w * 0.12f, size.height - h), Size(w * 0.76f, h), CornerRadius(3f, 3f),
                )
                if (p.startsAt.minute == 0 && p.startsAt.hour % 6 == 0) {
                    drawLine(Color.White.copy(alpha = 0.12f), Offset(i * w, 0f), Offset(i * w, size.height), 1f)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val first = prices.first().startsAt
            Text("${first.toLocalDate().dayOfMonth}.${first.toLocalDate().monthValue}. 0 Uhr", fontSize = 12.sp, color = BS.TextDim)
            Text("max ${cents(prices.maxOf { it.total })} · min ${cents(prices.minOf { it.total })}", fontSize = 12.sp, color = BS.TextDim)
            Text("${prices.last().startsAt.toLocalTime().toString().take(5)} Uhr", fontSize = 12.sp, color = BS.TextDim)
        }
    }
}

// ---------------------------------------------------------------- Anker

@Composable
fun AnkerTiles(a: AnkerState, onOpen: () -> Unit, onSettings: () -> Unit) {
    if (!a.configured) {
        AccessoryTile(Icons.Rounded.SolarPower, Orange, "Anker SOLIX", "Einrichten", on = false, onClick = onSettings)
        return
    }
    if (a.updated == 0L) {
        AccessoryTile(Icons.Rounded.SolarPower, Orange, "Anker SOLIX", a.error ?: "Verbinde …", on = false, warn = a.error != null, onClick = onOpen)
        return
    }
    AccessoryTile(Icons.Rounded.SolarPower, Orange, "Solar", a.solarPower?.let { watts(it) } ?: "–",
        on = false, tone = if ((a.solarPower ?: 0.0) > 5) Tone.LIGHT else Tone.OFF,
        effect = TileEffect.Sky(((a.solarPower ?: 0.0) / 800.0).toFloat()), onClick = onOpen)
    AccessoryTile(Icons.Rounded.BatteryChargingFull, Green, "Akku", batteryText(a), on = false,
        // Farbe kommt von der Füllung selbst (grün, unter 20 % rot), die Kachel bleibt Glas
        tone = if (a.batterySoc == null) batteryTone(null) else Tone.OFF,
        effect = a.batterySoc?.let { TileEffect.Battery((it / 100).toFloat(), (a.batteryCharge ?: 0.0) > 5) }, onClick = onOpen)
    AccessoryTile(Icons.Rounded.Bolt, BS.Accent, "Ausgang", a.outputPower?.let { watts(it) } ?: "–", on = false, tone = if ((a.outputPower ?: 0.0) > 5) Tone.ACTIVE else Tone.OFF,
        effect = a.outputPower?.takeIf { it > 5 }?.let { TileEffect.Flow(it.toFloat()) }, onClick = onOpen)
    a.homeLoad?.let { AccessoryTile(Icons.Rounded.Home, BS.Accent, "Haus", watts(it) + gridText(a), on = false, tone = if ((a.gridPower ?: 0.0) < -5) Tone.GOOD else Tone.OFF,
        effect = it.takeIf { w -> w > 5 }?.let { w -> TileEffect.Flow(w.toFloat()) }, onClick = onOpen) }
}

/** "94 % · lädt 300 W" bzw. "entlädt 120 W". */
fun batteryText(a: AnkerState): String {
    val soc = a.batterySoc?.let { "${it.toInt()} %" } ?: "–"
    return when {
        (a.batteryCharge ?: 0.0) > 5 -> "$soc · lädt ${watts(a.batteryCharge!!)}"
        (a.batteryDischarge ?: 0.0) > 5 -> "$soc · entlädt ${watts(a.batteryDischarge!!)}"
        else -> soc
    }
}

/** Netz zum Hausverbrauch: " · Netz 493 W" bzw. " · speist 200 W ein". */
private fun gridText(a: AnkerState): String {
    val g = a.gridPower ?: return ""
    return when { g > 5 -> " · Netz ${watts(g)}"; g < -5 -> " · speist ${watts(-g)} ein"; else -> "" }
}

@Composable
fun AnkerDialog(a: AnkerState, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(720.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(a.siteName ?: "Anker SOLIX", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(if (a.updated > 0) "Stand ${java.text.SimpleDateFormat("HH:mm", Locale.GERMANY).format(a.updated)} · die Anlage meldet etwa minütlich"
                 else "Noch keine Daten", fontSize = 15.sp, color = BS.TextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                a.solarPower?.let { Stat2("Solar", watts(it)) }
                a.batterySoc?.let { Stat2("Akku", "${it.toInt()} %") }
                a.outputPower?.let { Stat2("Ausgang", watts(it)) }
                a.homeLoad?.let { Stat2("Haus", watts(it)) }
                a.gridPower?.let { Stat2(if (it < 0) "Einspeisung" else "Netzbezug", watts(kotlin.math.abs(it))) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                a.batteryCharge?.takeIf { it > 0 }?.let { Stat2("Akku lädt", watts(it)) }
                a.batteryDischarge?.takeIf { it > 0 }?.let { Stat2("Akku entlädt", watts(it)) }
            }
            a.error?.let { Text(it, fontSize = 14.sp, color = BS.Warn) }
        }
    }
}

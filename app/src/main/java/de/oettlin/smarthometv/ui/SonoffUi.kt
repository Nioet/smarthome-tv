package de.oettlin.smarthometv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.runtime.Composable
import de.oettlin.smarthometv.sonoff.AirGuard
import java.util.Locale

private fun de1(v: Double) = String.format(Locale.GERMANY, "%.1f", v)

/** Status line of an AirGuard tile: the main air value first (CO2 or PM2.5), then temperature and humidity. */
fun airGuardStatus(a: AirGuard): String {
    if (!a.online) return "Nicht erreichbar"
    val parts = listOfNotNull(
        a.co2?.let { "${it.toInt()} ppm" },
        a.pm25?.let { "PM2,5 ${it.toInt()} µg/m³" },
        a.temperature?.let { "${de1(it)} °C" },
        a.humidity?.let { "${it.toInt()} %" },
    )
    return parts.joinToString(" · ").ifBlank { "Keine Werte" }
}

/** Rough air quality: true when CO2 > 1000 ppm or PM2.5 > 25 µg/m³ (shown as a warning tile). */
fun airGuardPoor(a: AirGuard): Boolean = (a.co2 ?: 0.0) > 1000.0 || (a.pm25 ?: 0.0) > 25.0

/** One AirGuard (read-only, no action on OK). */
@Composable
fun AirGuardTile(a: AirGuard) {
    AccessoryTile(Icons.Rounded.Air, BS.Accent, a.name, airGuardStatus(a), on = a.online && !airGuardPoor(a), warn = !a.online || airGuardPoor(a), onClick = {})
}

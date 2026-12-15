package de.oettlin.smarthometv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Blinds
import androidx.compose.material.icons.rounded.Power
import androidx.compose.runtime.Composable
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.shelly.ShellyChannel

/** Status line of a Shelly tile. */
fun shellyStatus(c: ShellyChannel): String = when {
    !c.reachable -> "Nicht erreichbar"
    c.roller -> when (c.rollerState) {
        "open" -> "Öffnet …"
        "close" -> "Schließt …"
        else -> c.position?.let { if (it >= 100) "Offen" else if (it <= 0) "Zu" else "$it % offen" } ?: if (c.lastDirection == "open") "Offen" else "Zu"
    }
    c.on -> c.power?.takeIf { it >= 1.0 }?.let { "An · ${watts(it)}" } ?: "An"
    else -> "Aus"
}

/** One relay channel (OK switches it) or one shutter (OK: moving stops it, else it moves the other way than last time). */
@Composable
fun ShellyTile(app: App, c: ShellyChannel) {
    if (c.roller) {
        val open = c.position?.let { it > 0 } ?: (c.lastDirection == "open")
        AccessoryTile(Icons.Rounded.Blinds, BS.Accent, c.name, shellyStatus(c), on = c.reachable && open, warn = !c.reachable,
            effect = TileEffect.Blinds(c.position?.let { 1f - it / 100f } ?: if (open) 0f else 1f, moving = c.rollerState != "stop"),
            onClick = {
                if (c.reachable) app.shelly.roller(c, when {
                    c.rollerState != "stop" -> "stop"
                    open -> "close"
                    else -> "open"
                })
            })
    } else {
        AccessoryTile(Icons.Rounded.Power, BS.Accent, c.name, shellyStatus(c), on = c.reachable && c.on, warn = !c.reachable,
            effect = c.power?.takeIf { c.on && it > 1 }?.let { TileEffect.Flow(it.toFloat()) },
            onClick = { if (c.reachable) app.shelly.set(c, !c.on) })
    }
}

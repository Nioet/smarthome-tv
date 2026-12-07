package de.oettlin.smarthometv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Power
import androidx.compose.runtime.Composable
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.shelly.ShellyChannel

/** Status line of a Shelly tile. */
fun shellyStatus(c: ShellyChannel): String = when {
    !c.reachable -> "Nicht erreichbar"
    c.on -> c.power?.takeIf { it >= 1.0 }?.let { "An · ${watts(it)}" } ?: "An"
    else -> "Aus"
}

/** One relay channel: OK switches it. */
@Composable
fun ShellyTile(app: App, c: ShellyChannel) {
    AccessoryTile(Icons.Rounded.Power, BS.Accent, c.name, shellyStatus(c), on = c.reachable && c.on, warn = !c.reachable,
        onClick = { if (c.reachable) app.shelly.set(c, !c.on) })
}

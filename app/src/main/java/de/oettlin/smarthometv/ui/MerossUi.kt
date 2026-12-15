package de.oettlin.smarthometv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Power
import androidx.compose.runtime.Composable
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.meross.MerossChannel

/** Status line of a Meross tile. */
fun merossStatus(c: MerossChannel): String = when {
    !c.reachable -> "Nicht erreichbar"
    c.on -> c.power?.let { "An · ${if (it < 10.0) java.lang.String.format(java.util.Locale.GERMANY, "%.1f W", it) else watts(it)}" } ?: "An"
    else -> "Aus"
}

/** One Meross outlet; OK switches it. */
@Composable
fun MerossTile(app: App, c: MerossChannel) {
    AccessoryTile(Icons.Rounded.Power, BS.Accent, c.name, merossStatus(c), on = c.reachable && c.on, warn = !c.reachable,
        effect = c.power?.takeIf { c.on && it > 1 }?.let { TileEffect.Flow(it.toFloat()) },
        onClick = { if (c.reachable) app.meross.set(c, !c.on) })
}

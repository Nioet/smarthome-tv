package de.oettlin.smarthometv

import de.oettlin.smarthometv.homee.HomeeType
import de.oettlin.smarthometv.hue.HueKind
import de.oettlin.smarthometv.hue.HueLight

/** Ein Raum der Startseite mit seinen Kacheln in der Reihenfolge des Nutzers. */
data class HomeRoom(val name: String, val hidden: Boolean, val devices: List<DeviceRef>)

/** Schlüssel der Sammelkachel „Alle Lichter“ eines Raums. */
fun lightsKey(room: String) = "lights:$room"

/**
 * Räume und Kacheln in der gewählten Reihenfolge, auch die ausgeblendeten (für das Bearbeiten).
 * Unbekannte (neue) Räume und Geräte folgen in der Standardreihenfolge; sortedBy ist stabil.
 */
fun homeRooms(app: App, s: HomeSnapshot, withEmpty: Boolean = false): List<HomeRoom> {
    val p = app.prefs
    val by = LinkedHashMap<String, MutableList<DeviceRef>>()
    deviceCatalog(app, s).forEach { d -> by.getOrPut(roomFor(app, d)) { mutableListOf() } += d }
    if (withEmpty) p.customRooms.forEach { by.getOrPut(it) { mutableListOf() } }
    if (p.roomLightTile) by.forEach { (room, list) ->
        if (list.count { lampOf(app, s, it) != null } > 1) list += DeviceRef(lightsKey(room), "Alle Lichter", room)
    }
    val roomPos = p.roomOrder.withIndex().associate { it.value to it.index }
    val pos = p.deviceOrder.withIndex().associate { it.value to it.index }
    val hidden = p.hiddenRooms
    return by.entries.sortedBy { roomPos[it.key] ?: Int.MAX_VALUE }
        .map { (room, list) -> HomeRoom(room, room in hidden, list.sortedBy { pos[it.key] ?: Int.MAX_VALUE }) }
}

/** Reihenfolge und Zuordnung aus dem Bearbeiten speichern. Was gerade nicht erreichbar ist, behält seinen Eintrag. */
fun saveHomeRooms(app: App, rooms: List<HomeRoom>) {
    val names = rooms.map { it.name }
    app.prefs.roomOrder = names + app.prefs.roomOrder.filter { it !in names }
    val keys = rooms.flatMap { r -> r.devices.map { it.key } }
    val known = keys.toSet()
    app.prefs.deviceOrder = keys + app.prefs.deviceOrder.filter { it !in known }
    rooms.forEach { r -> r.devices.forEach { d -> if (!d.key.startsWith("lights:") && roomFor(app, d) != r.name) app.prefs.setRoom(d.key, r.name.takeIf { it != d.defaultRoom }) } }
    app.roomChanges.value++
}

// ------------------------------------------------------------------ Lichter

/** Etwas, das leuchtet: Hue-Lampe, homee-Lampe oder ein Schalter, den der Nutzer als Licht anzeigen lässt. */
data class Lamp(val key: String, val on: Boolean, val reachable: Boolean, val hue: HueLight? = null)

/** Schalter und Steckdosen, die sich als Licht anzeigen lassen. */
fun canBeLight(s: HomeSnapshot, key: String): Boolean {
    val id = key.substringAfter(':')
    return when (key.substringBefore(':')) {
        "hue" -> s.hue.lights[id]?.kind?.let { it != HueKind.LIGHT } ?: false
        "shelly" -> s.shelly.channels.any { it.key == id && !it.roller }
        "meross" -> true
        "homee" -> s.homee.nodes[id.toIntOrNull()]?.let { n -> n.attr(HomeeType.ON_OFF)?.editable == true && !homeeLamp(n) } ?: false
        else -> false
    }
}

private fun homeeLamp(n: de.oettlin.smarthometv.homee.HomeeNode) = n.profile in 1000..1010 || n.attr(HomeeType.DIMMING_LEVEL) != null

fun lampOf(app: App, s: HomeSnapshot, d: DeviceRef): Lamp? {
    val id = d.key.substringAfter(':')
    val asLight = d.key in app.prefs.asLight
    return when (d.key.substringBefore(':')) {
        "hue" -> s.hue.lights[id]?.takeIf { it.kind == HueKind.LIGHT || asLight }?.let { Lamp(d.key, it.on, it.reachable, it) }
        "shelly" -> if (!asLight) null else s.shelly.channels.firstOrNull { it.key == id && !it.roller }?.let { Lamp(d.key, it.on, it.reachable) }
        "meross" -> if (!asLight) null else s.meross.channels.firstOrNull { it.key == id }?.let { Lamp(d.key, it.on, it.reachable) }
        "homee" -> s.homee.nodes[id.toIntOrNull()]?.takeIf { asLight || homeeLamp(it) }?.let { n ->
            n.attr(HomeeType.ON_OFF)?.takeIf { it.editable }?.let { Lamp(d.key, it.value > 0, n.available) }
        }
        else -> null
    }
}

fun allLamps(app: App, s: HomeSnapshot): List<Lamp> = deviceCatalog(app, s).mapNotNull { lampOf(app, s, it) }

/** Mehrere Lichter zusammen schalten: Hue in einem Befehl, die übrigen einzeln. */
fun switchLamps(app: App, lamps: List<Lamp>, on: Boolean) {
    val use = lamps.filter { it.reachable && it.on != on }
    app.hue.setLights(use.mapNotNull { it.hue?.id }, on)
    use.filter { it.hue == null }.forEach { l ->
        val id = l.key.substringAfter(':')
        when (l.key.substringBefore(':')) {
            "shelly" -> app.shelly.state.value.channels.firstOrNull { it.key == id }?.let { app.shelly.set(it, on) }
            "meross" -> app.meross.state.value.channels.firstOrNull { it.key == id }?.let { app.meross.set(it, on) }
            "homee" -> app.homee.state.value.nodes[id.toIntOrNull()]?.let { n -> n.attr(HomeeType.ON_OFF)?.let { a -> app.homee.set(n.id, a.id, if (on) 1.0 else 0.0) } }
        }
    }
}

fun setAsLight(app: App, key: String, light: Boolean) {
    app.prefs.asLight = if (light) app.prefs.asLight + key else app.prefs.asLight - key
    app.roomChanges.value++
}

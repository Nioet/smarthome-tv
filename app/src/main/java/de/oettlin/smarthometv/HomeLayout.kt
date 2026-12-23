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

/** Schalter und Steckdosen: lassen sich als Schalter, Licht oder Lüfter anzeigen. */
fun isSwitch(s: HomeSnapshot, key: String): Boolean {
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
    use.filter { it.hue == null }.forEach { switchDevice(app, it.key, on) }
}

private fun switchDevice(app: App, key: String, on: Boolean) {
    val id = key.substringAfter(':')
    when (key.substringBefore(':')) {
        "shelly" -> app.shelly.state.value.channels.firstOrNull { it.key == id }?.let { app.shelly.set(it, on) }
        "meross" -> app.meross.state.value.channels.firstOrNull { it.key == id }?.let { app.meross.set(it, on) }
        "homee" -> app.homee.state.value.nodes[id.toIntOrNull()]?.let { n -> n.attr(HomeeType.ON_OFF)?.let { a -> app.homee.set(n.id, a.id, if (on) 1.0 else 0.0) } }
    }
}

// ------------------------------------------------------------------ Schalter als Licht oder Lüfter

enum class ShowAs(val title: String) { SWITCH("Schalter"), LIGHT("Licht"), FAN("Lüfter") }

/** Was der Nutzer gewählt hat (nur Abweichungen vom Standard). */
fun showAsChoices(app: App): Map<String, ShowAs> =
    app.prefs.asSwitch.associateWith { ShowAs.SWITCH } + app.prefs.asLight.associateWith { ShowAs.LIGHT } + app.prefs.asFan.associateWith { ShowAs.FAN }

/** Wie ein Schalter gerade erscheint. Hue-Geräte mit „Lüfter“ im Namen sind von sich aus Lüfter. */
fun showAs(app: App, s: HomeSnapshot, key: String): ShowAs = showAsChoices(app)[key]
    ?: if (key.startsWith("hue:") && s.hue.lights[key.substringAfter(':')]?.kind == HueKind.FAN) ShowAs.FAN else ShowAs.SWITCH

fun setShowAs(app: App, key: String, v: ShowAs) {
    fun Set<String>.with(on: Boolean) = if (on) this + key else this - key
    app.prefs.asLight = app.prefs.asLight.with(v == ShowAs.LIGHT)
    app.prefs.asFan = app.prefs.asFan.with(v == ShowAs.FAN)
    app.prefs.asSwitch = app.prefs.asSwitch.with(v == ShowAs.SWITCH)
    app.roomChanges.value++
}

/** [stage]: Stufe eines Lüfters mit zwei Schaltern (0 aus, 1 Grundlast, 2 stärker); null, wenn er nur an und aus kennt. */
data class Fan(val key: String, val name: String, val on: Boolean, val reachable: Boolean, val stage: Int? = null) {
    val shortName get() = name.removePrefix("Lüfter ").removePrefix("Ventilator ")
}

/** Die beiden Schalter eines zweistufigen Lüfters an einem homee-Gerät: erst Grundlast, dann die stärkere Stufe. */
fun fanSwitches(app: App, n: de.oettlin.smarthometv.homee.HomeeNode): List<de.oettlin.smarthometv.homee.HomeeAttr>? =
    if ("homee:${n.id}" !in app.prefs.asFan) null else n.attrs.filter { it.type == HomeeType.ON_OFF && it.editable }.sortedBy { it.id }.takeIf { it.size == 2 }

fun fanStage(app: App, n: de.oettlin.smarthometv.homee.HomeeNode): Int? = fanSwitches(app, n)?.let { (base, strong) -> if (strong.value > 0) 2 else if (base.value > 0) 1 else 0 }

/** Stufe 2 lässt die Grundlast an, so wie homee es selbst schaltet; 0 schaltet beide aus. */
fun setFanStage(app: App, n: de.oettlin.smarthometv.homee.HomeeNode, stage: Int) {
    val (base, strong) = fanSwitches(app, n) ?: return
    listOf(base to (stage >= 1), strong to (stage >= 2)).forEach { (a, on) -> if ((a.value > 0) != on) app.homee.set(n.id, a.id, if (on) 1.0 else 0.0) }
}

fun fans(app: App, s: HomeSnapshot): List<Fan> = deviceCatalog(app, s).filter { isSwitch(s, it.key) && showAs(app, s, it.key) == ShowAs.FAN }.mapNotNull { d ->
    val id = d.key.substringAfter(':')
    when (d.key.substringBefore(':')) {
        "hue" -> s.hue.lights[id]?.let { Fan(d.key, d.name, it.on, it.reachable) }
        "shelly" -> s.shelly.channels.firstOrNull { it.key == id }?.let { Fan(d.key, d.name, it.on, it.reachable) }
        "meross" -> s.meross.channels.firstOrNull { it.key == id }?.let { Fan(d.key, d.name, it.on, it.reachable) }
        "homee" -> s.homee.nodes[id.toIntOrNull()]?.let { n -> val stage = fanStage(app, n); Fan(d.key, d.name, stage?.let { it > 0 } ?: ((n.attr(HomeeType.ON_OFF)?.value ?: 0.0) > 0), n.available, stage) }
        else -> null
    }
}

// ------------------------------------------------------------------ Raumklima

data class Climate(val key: String, val room: String, val temperature: Double?, val humidity: Double?)

/** Alle Messstellen für Temperatur und Luftfeuchtigkeit. */
fun climates(app: App, s: HomeSnapshot): List<Climate> = deviceCatalog(app, s).mapNotNull { d ->
    val id = d.key.substringAfter(':'); val room = roomFor(app, d)
    when (d.key.substringBefore(':')) {
        "comfee#temperature" -> s.comfee.status?.let { Climate(d.key, room, it.temperature, it.currentHumidity.toDouble()) }
        "sonoff" -> s.sonoff.devices.firstOrNull { it.id == id && it.online }?.let { Climate(d.key, room, it.temperature, it.humidity) }
        "tado" -> s.tado.rooms.firstOrNull { "${it.id}" == id }?.let { Climate(d.key, room, it.temperature, it.humidity) }
        // Dimmer und Rollladenschalter melden ihre eigene Gerätetemperatur, nicht die des Raums
        "homee" -> s.homee.nodes[id.toIntOrNull()]?.takeIf { n -> n.available && listOf(HomeeType.ON_OFF, HomeeType.DIMMING_LEVEL, HomeeType.POSITION, HomeeType.UP_DOWN).none { n.attr(it) != null } }
            ?.let { n -> Climate(d.key, room, n.attr(HomeeType.TEMPERATURE)?.value, n.attr(HomeeType.RELATIVE_HUMIDITY)?.value) }
        else -> null
    }?.takeIf { it.temperature != null || it.humidity != null }
}

// ------------------------------------------------------------------ Rollläden

/** Rollladen; [closed] 0 = offen, 1 = zu. */
data class Cover(val key: String, val name: String, val closed: Float)

fun covers(app: App, s: HomeSnapshot): List<Cover> = deviceCatalog(app, s).mapNotNull { d ->
    val id = d.key.substringAfter(':')
    when (d.key.substringBefore(':')) {
        "shelly" -> s.shelly.channels.firstOrNull { it.key == id && it.roller && it.reachable }?.let { c ->
            Cover(d.key, d.name, c.position?.let { 1f - it / 100f } ?: if (c.lastDirection == "open") 0f else 1f)
        }
        "homee" -> s.homee.nodes[id.toIntOrNull()]?.takeIf { it.available }?.let { n ->
            (n.attr(HomeeType.POSITION)?.let { (it.value / 100).toFloat() } ?: when (n.attr(HomeeType.UP_DOWN)?.value) { 0.0 -> 0f; 1.0 -> 1f; else -> null })
                ?.let { Cover(d.key, d.name, it) }
        }
        else -> null
    }?.let { it.copy(closed = it.closed.coerceIn(0f, 1f)) }
}

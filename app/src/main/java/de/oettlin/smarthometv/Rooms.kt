package de.oettlin.smarthometv

/** Ein Gerät (oder eine Gerätegruppe) auf der Startseite, mit Standardraum. Der Nutzer kann den Raum ändern. */
data class DeviceRef(val key: String, val name: String, val defaultRoom: String)

/**
 * Alle Geräte, die gerade auf der Startseite erscheinen können, in der Reihenfolge der Startseite.
 * Schlüssel: "comfee", "hue:<id>", "hc:<haId>", "tibber", "anker", "homee:<id>", "roborock:<duid>", "shelly:<host>/<channel>", "meross:<host>/<channel>", "sonoff:<deviceId>", "bambu:<Seriennummer>", "tado:<Raum>", "nuki:<Schloss>".
 */
fun deviceCatalog(app: App, s: HomeSnapshot = app.liveSnapshot()): List<DeviceRef> {
    val m = app.modules.value
    val out = ArrayList<DeviceRef>()
    // Geräte mit mehreren Kacheln: jede hat einen eigenen Schlüssel ("comfee#tank") und lässt sich einzeln verschieben und ausblenden
    fun parts(base: String, room: String, vararg p: Pair<String, String>?) = p.filterNotNull().forEach { (part, name) -> out += DeviceRef("$base#$part", name, room) }
    if (m.comfee) {
        out += DeviceRef("comfee", "Luftentfeuchter", "Luftentfeuchter")
        if (s.comfee.status != null) parts("comfee", "Luftentfeuchter", "humidity" to "Luftfeuchtigkeit", "temperature" to "Temperatur", "tank" to "Wassertank")
    }
    val hue = s.hue
    if (m.hue && hue.configured) {
        hue.rooms.forEach { r -> r.lightIds.mapNotNull { hue.lights[it] }.forEach { l -> out += DeviceRef("hue:${l.id}", l.name, r.name) } }
    }
    val hc = s.hc
    if (m.homeConnect && hc.loggedIn) {
        hc.appliance?.takeIf { it.haId !in hc.hidden }?.let { out += DeviceRef("hc:${it.haId}", it.name, "Küche") }
        hc.devices.values.filter { it.appliance.haId != hc.appliance?.haId && it.appliance.haId !in hc.hidden }
            .sortedBy { it.appliance.name }
            .forEach { out += DeviceRef("hc:${it.appliance.haId}", it.appliance.name, "Hausgeräte") }
    }
    if (m.homee) s.homee.nodes.values.sortedBy { it.name }.forEach { n ->
        out += DeviceRef("homee:${n.id}", n.name, n.group ?: "homee")
    }
    if (m.roborock) s.robo.devices.forEach { d -> out += DeviceRef("roborock:${d.duid}", d.name, "Saugroboter") }
    if (m.bambu) s.bambu.printers.forEach { p -> out += DeviceRef("bambu:${p.serial}", p.name, "3D-Druck") }
    if (m.shelly) s.shelly.channels.forEach { c -> out += DeviceRef("shelly:${c.key}", c.name, "Schalter") }
    if (m.meross) s.meross.channels.forEach { c -> out += DeviceRef("meross:${c.key}", c.name, "Steckdosen") }
    if (m.sonoff) s.sonoff.devices.forEach { a -> out += DeviceRef("sonoff:${a.id}", a.name, "Luftqualität") }
    if (m.tado) s.tado.rooms.forEach { r ->
        // Gibt es den Raum schon (auch in anderer Schreibweise), dort einordnen
        val room = out.map { roomFor(app, it) }.firstOrNull { it.equals(r.name.trim(), ignoreCase = true) } ?: r.name.trim().ifBlank { "Heizung" }
        out += DeviceRef("tado:${r.id}", "Heizung", room)
    }
    // Türen gehören in den Eingang, wenn es so einen Raum gibt
    fun doorRoom() = out.map { roomFor(app, it) }.firstOrNull { r -> listOf("eingang", "diele").any { it in r.lowercase() } } ?: "Türen"
    if (m.nuki) s.nuki.locks.forEach { l -> out += DeviceRef("nuki:${l.id}", l.name, doorRoom()) }
    if (m.ring) s.ring.devices.forEach { r -> out += DeviceRef("ring:${r.id}", r.name, doorRoom()) }
    if (m.tibber) {
        out += DeviceRef("tibber", "Strompreis", "Strom")
        if (s.tibber.configured && s.tibber.liveEnabled) parts("tibber", "Strom", "live" to "Verbrauch jetzt", ("today" to "Heute").takeIf { s.tibber.consumptionToday != null })
    }
    if (m.anker) {
        val room = s.anker.siteName ?: "Solar"
        if (s.anker.configured && s.anker.updated > 0) parts("anker", room, "solar" to "Solar", "battery" to "Akku", "output" to "Ausgang", ("home" to "Haus").takeIf { s.anker.homeLoad != null })
        else out += DeviceRef("anker", "Anker SOLIX", room)
    }
    return out
}

/** Raum eines Geräts: vom Nutzer gewählt, sonst Standard. */
fun roomFor(app: App, d: DeviceRef): String = app.prefs.roomOf(d.key) ?: d.defaultRoom

// ============================================================================
// Raumverwaltung (Einstellungen → Räume)
// ============================================================================

/** Alle Räume (mit Geräten oder vom Nutzer angelegt) in der Reihenfolge der Startseite. */
fun orderedRooms(app: App): List<String> {
    val names = LinkedHashSet<String>()
    deviceCatalog(app).forEach { names += roomFor(app, it) }
    names += app.prefs.customRooms
    val order = app.prefs.roomOrder
    return names.sortedBy { r -> order.indexOf(r).let { if (it < 0) Int.MAX_VALUE else it } }
}

fun deviceCount(app: App, room: String): Int = deviceCatalog(app).count { roomFor(app, it) == room }

private fun changed(app: App) { app.roomChanges.value++ }

/** Legt einen leeren Raum an. Liefert false bei leerem oder bereits vorhandenem Namen. */
fun addRoom(app: App, name: String): Boolean {
    val n = name.trim()
    if (n.isEmpty() || n in orderedRooms(app)) return false
    val order = orderedRooms(app)
    app.prefs.customRooms = app.prefs.customRooms + n
    app.prefs.roomOrder = order + n
    changed(app)
    return true
}

/** Benennt einen Raum um: seine Geräte wechseln mit. Existiert der Name schon, werden beide Räume zusammengelegt. */
fun renameRoom(app: App, old: String, name: String): Boolean {
    val n = name.trim()
    if (n.isEmpty() || n == old) return false
    val order = orderedRooms(app)
    deviceCatalog(app).filter { roomFor(app, it) == old }.forEach { app.prefs.setRoom(it.key, n) }
    app.prefs.customRooms = app.prefs.customRooms.map { if (it == old) n else it }.distinct()
    if (old in app.prefs.hiddenRooms) app.prefs.hiddenRooms = app.prefs.hiddenRooms - old + n
    app.prefs.roomOrder = order.map { if (it == old) n else it }.distinct()
    // Die Kachel „Alle Lichter“ hängt am Raumnamen
    if (lightsKey(old) in app.prefs.hiddenDevices) app.prefs.hiddenDevices = app.prefs.hiddenDevices - lightsKey(old) + lightsKey(n)
    app.prefs.deviceOrder = app.prefs.deviceOrder.map { if (it == lightsKey(old)) lightsKey(n) else it }.distinct()
    changed(app)
    return true
}

/** Verschiebt einen Raum um [delta] Plätze in der Reihenfolge. */
fun moveRoom(app: App, room: String, delta: Int) {
    val list = orderedRooms(app).toMutableList()
    val i = list.indexOf(room)
    val j = i + delta
    if (i < 0 || j !in list.indices) return
    list[i] = list[j].also { list[j] = list[i] }
    app.prefs.roomOrder = list
    changed(app)
}

/** Raum oder Gerät auf der Startseite aus- oder einblenden. */
fun setRoomHidden(app: App, room: String, hidden: Boolean) {
    app.prefs.hiddenRooms = if (hidden) app.prefs.hiddenRooms + room else app.prefs.hiddenRooms - room
    changed(app)
}
fun setDeviceHidden(app: App, key: String, hidden: Boolean) {
    app.prefs.hiddenDevices = if (hidden) app.prefs.hiddenDevices + key else app.prefs.hiddenDevices - key
    changed(app)
}

/** Löscht einen leeren Raum. Räume mit Geräten bleiben (erst die Geräte verschieben). */
fun deleteRoom(app: App, room: String): Boolean {
    if (deviceCount(app, room) > 0) return false
    val order = orderedRooms(app)
    app.prefs.customRooms = app.prefs.customRooms - room
    app.prefs.roomOrder = order - room
    changed(app)
    return true
}

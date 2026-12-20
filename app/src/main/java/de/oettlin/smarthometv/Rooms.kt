package de.oettlin.smarthometv

/** Ein Gerät (oder eine Gerätegruppe) auf der Startseite, mit Standardraum. Der Nutzer kann den Raum ändern. */
data class DeviceRef(val key: String, val name: String, val defaultRoom: String)

/**
 * Alle Geräte, die gerade auf der Startseite erscheinen können, in der Reihenfolge der Startseite.
 * Schlüssel: "comfee", "hue:<id>", "hc:<haId>", "tibber", "anker", "homee:<id>", "roborock:<duid>", "shelly:<host>/<channel>", "meross:<host>/<channel>", "sonoff:<deviceId>", "bambu:<Seriennummer>".
 */
fun deviceCatalog(app: App): List<DeviceRef> {
    val m = app.modules.value
    val out = ArrayList<DeviceRef>()
    if (m.comfee) out += DeviceRef("comfee", "Luftentfeuchter", "Luftentfeuchter")
    val hue = app.hue.state.value
    if (m.hue && hue.configured) {
        hue.rooms.forEach { r -> r.lightIds.mapNotNull { hue.lights[it] }.forEach { l -> out += DeviceRef("hue:${l.id}", l.name, r.name) } }
    }
    val hc = app.homeConnect.state.value
    if (m.homeConnect && hc.loggedIn) {
        hc.appliance?.takeIf { it.haId !in hc.hidden }?.let { out += DeviceRef("hc:${it.haId}", it.name, "Küche") }
        hc.devices.values.filter { it.appliance.haId != hc.appliance?.haId && it.appliance.haId !in hc.hidden }
            .sortedBy { it.appliance.name }
            .forEach { out += DeviceRef("hc:${it.appliance.haId}", it.appliance.name, "Hausgeräte") }
    }
    if (m.homee) app.homee.state.value.nodes.values.sortedBy { it.name }.forEach { n ->
        out += DeviceRef("homee:${n.id}", n.name, n.group ?: "homee")
    }
    if (m.roborock) app.roborock.state.value.devices.forEach { d -> out += DeviceRef("roborock:${d.duid}", d.name, "Saugroboter") }
    if (m.bambu) app.bambu.state.value.printers.forEach { p -> out += DeviceRef("bambu:${p.serial}", p.name, "3D-Druck") }
    if (m.shelly) app.shelly.state.value.channels.forEach { c -> out += DeviceRef("shelly:${c.key}", c.name, "Schalter") }
    if (m.meross) app.meross.state.value.channels.forEach { c -> out += DeviceRef("meross:${c.key}", c.name, "Steckdosen") }
    if (m.sonoff) app.sonoff.state.value.devices.forEach { a -> out += DeviceRef("sonoff:${a.id}", a.name, "Luftqualität") }
    if (m.tibber) out += DeviceRef("tibber", "Strom (Tibber)", "Strom")
    if (m.anker) out += DeviceRef("anker", "Anker SOLIX", app.anker.state.value.siteName ?: "Solar")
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

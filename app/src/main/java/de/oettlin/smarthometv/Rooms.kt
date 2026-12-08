package de.oettlin.smarthometv

/** Ein Gerät (oder eine Gerätegruppe) auf der Startseite, mit Standardraum. Der Nutzer kann den Raum ändern. */
data class DeviceRef(val key: String, val name: String, val defaultRoom: String)

/**
 * Alle Geräte, die gerade auf der Startseite erscheinen können, in der Reihenfolge der Startseite.
 * Schlüssel: "comfee", "hue:<id>", "hc:<haId>", "tibber", "anker", "homee:<id>", "roborock:<duid>", "shelly:<host>/<channel>", "meross:<host>/<channel>", "sonoff:<deviceId>".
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
    if (m.shelly) app.shelly.state.value.channels.forEach { c -> out += DeviceRef("shelly:${c.key}", c.name, "Schalter") }
    if (m.meross) app.meross.state.value.channels.forEach { c -> out += DeviceRef("meross:${c.key}", c.name, "Steckdosen") }
    if (m.sonoff) app.sonoff.state.value.devices.forEach { a -> out += DeviceRef("sonoff:${a.id}", a.name, "Luftqualität") }
    if (m.tibber) out += DeviceRef("tibber", "Strom (Tibber)", "Strom")
    if (m.anker) out += DeviceRef("anker", "Anker SOLIX", app.anker.state.value.siteName ?: "Solar")
    return out
}

/** Raum eines Geräts: vom Nutzer gewählt, sonst Standard. */
fun roomFor(app: App, d: DeviceRef): String = app.prefs.roomOf(d.key) ?: d.defaultRoom

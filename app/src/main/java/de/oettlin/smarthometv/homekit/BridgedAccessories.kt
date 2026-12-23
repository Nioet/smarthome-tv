package de.oettlin.smarthometv.homekit

import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.homee.HomeeType
import de.oettlin.smarthometv.homee.HomeeNode
import de.oettlin.smarthometv.hue.HueKind
import io.github.hapjava.accessories.AirQualityAccessory
import io.github.hapjava.accessories.ContactSensorAccessory
import io.github.hapjava.accessories.HomekitAccessory
import io.github.hapjava.accessories.HumiditySensorAccessory
import io.github.hapjava.accessories.LeakSensorAccessory
import io.github.hapjava.accessories.LightbulbAccessory
import io.github.hapjava.accessories.LightSensorAccessory
import io.github.hapjava.accessories.MotionSensorAccessory
import io.github.hapjava.accessories.OccupancySensorAccessory
import io.github.hapjava.accessories.OutletAccessory
import io.github.hapjava.accessories.SmokeSensorAccessory
import io.github.hapjava.accessories.SwitchAccessory
import io.github.hapjava.accessories.TemperatureSensorAccessory
import io.github.hapjava.accessories.WindowCoveringAccessory
import io.github.hapjava.accessories.optionalcharacteristic.AccessoryWithBrightness
import io.github.hapjava.accessories.optionalcharacteristic.AccessoryWithPM25Density
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback
import io.github.hapjava.characteristics.impl.airquality.AirQualityEnum
import io.github.hapjava.characteristics.impl.contactsensor.ContactStateEnum
import io.github.hapjava.characteristics.impl.leaksensor.LeakDetectedStateEnum
import io.github.hapjava.characteristics.impl.occupancysensor.OccupancyDetectedEnum
import io.github.hapjava.characteristics.impl.smokesensor.SmokeDetectedStateEnum
import io.github.hapjava.characteristics.impl.windowcovering.PositionStateEnum
import java.util.concurrent.CompletableFuture

private fun <T> done(v: T): CompletableFuture<T> = CompletableFuture.completedFuture(v)
private val VOID: CompletableFuture<Void> get() = CompletableFuture.completedFuture(null)

/**
 * Ein Gerät aus einem der Dienste (Hue, homee, Shelly …) für die HomeKit-Brücke.
 * Werte werden bei jeder Abfrage frisch aus dem Zustand des Dienstes gelesen; [poll] meldet Apple Home Änderungen.
 */
abstract class Bridged(val key: String, private val label: String, private val maker: String) : HomekitAccessory {
    internal var hapId = 0
    private val callbacks = HashMap<String, HomekitCharacteristicChangeCallback>()
    private var last: Any? = null

    override fun getId() = hapId
    override fun getName(): CompletableFuture<String> = done(label)
    override fun identify() {}
    override fun getSerialNumber(): CompletableFuture<String> = done(key.take(60))
    override fun getModel(): CompletableFuture<String> = done(maker)
    override fun getManufacturer(): CompletableFuture<String> = done(maker)
    override fun getFirmwareRevision(): CompletableFuture<String> = done("1.0")

    protected fun sub(c: String, cb: HomekitCharacteristicChangeCallback) { synchronized(callbacks) { callbacks[c] = cb } }
    protected fun unsub(c: String) { synchronized(callbacks) { callbacks.remove(c) } }

    /** Alle Werte, die Apple Home zeigt; ändert sich etwas, werden die Abonnenten benachrichtigt. */
    protected abstract fun snapshot(): Any?

    fun poll() {
        val s = runCatching { snapshot() }.getOrNull()
        if (s != last) {
            last = s
            synchronized(callbacks) { callbacks.values.toList() }.forEach { it.changed() }
        }
    }

    /** Für die Konfigurationsnummer: ändert sich die Zusammenstellung, muss Apple Home neu einlesen. */
    val signature get() = "$key|${javaClass.simpleName}|$label"
}

class BSwitch(key: String, label: String, maker: String, val on: () -> Boolean, val set: (Boolean) -> Unit) : Bridged(key, label, maker), SwitchAccessory {
    override fun getSwitchState() = done(on())
    override fun setSwitchState(state: Boolean): CompletableFuture<Void> { set(state); return VOID }
    override fun subscribeSwitchState(cb: HomekitCharacteristicChangeCallback) = sub("on", cb)
    override fun unsubscribeSwitchState() = unsub("on")
    override fun snapshot() = on()
}

class BOutlet(key: String, label: String, maker: String, val on: () -> Boolean, val inUse: () -> Boolean, val set: (Boolean) -> Unit) : Bridged(key, label, maker), OutletAccessory {
    override fun getPowerState() = done(on())
    override fun getOutletInUse() = done(inUse())
    override fun setPowerState(state: Boolean): CompletableFuture<Void> { set(state); return VOID }
    override fun subscribePowerState(cb: HomekitCharacteristicChangeCallback) = sub("on", cb)
    override fun subscribeOutletInUse(cb: HomekitCharacteristicChangeCallback) = sub("use", cb)
    override fun unsubscribePowerState() = unsub("on")
    override fun unsubscribeOutletInUse() = unsub("use")
    override fun snapshot() = on() to inUse()
}

open class BLight(key: String, label: String, maker: String, val on: () -> Boolean, val set: (Boolean) -> Unit) : Bridged(key, label, maker), LightbulbAccessory {
    override fun getLightbulbPowerState() = done(on())
    override fun setLightbulbPowerState(state: Boolean): CompletableFuture<Void> { set(state); return VOID }
    override fun subscribeLightbulbPowerState(cb: HomekitCharacteristicChangeCallback) = sub("on", cb)
    override fun unsubscribeLightbulbPowerState() = unsub("on")
    override fun snapshot(): Any? = on()
}

/** Dimmbare Leuchte, Helligkeit in Prozent. */
class BDimLight(key: String, label: String, maker: String, on: () -> Boolean, set: (Boolean) -> Unit,
                val level: () -> Int, val setLevel: (Int) -> Unit) : BLight(key, label, maker, on, set), AccessoryWithBrightness {
    override fun getBrightness() = done(level().coerceIn(0, 100))
    override fun setBrightness(value: Int): CompletableFuture<Void> { setLevel(value); return VOID }
    override fun subscribeBrightness(cb: HomekitCharacteristicChangeCallback) = sub("bri", cb)
    override fun unsubscribeBrightness() = unsub("bri")
    override fun snapshot() = on() to level()
}

/** Rollladen; Positionen wie in HomeKit: 100 = offen, 0 = zu. */
class BCover(key: String, label: String, maker: String, val current: () -> Int, val target: () -> Int,
             val moving: () -> PositionStateEnum, val setTarget: (Int) -> Unit) : Bridged(key, label, maker), WindowCoveringAccessory {
    override fun getCurrentPosition() = done(current().coerceIn(0, 100))
    override fun getTargetPosition() = done(target().coerceIn(0, 100))
    override fun getPositionState() = done(moving())
    override fun setTargetPosition(value: Int): CompletableFuture<Void> { setTarget(value); return VOID }
    override fun subscribeCurrentPosition(cb: HomekitCharacteristicChangeCallback) = sub("cur", cb)
    override fun subscribeTargetPosition(cb: HomekitCharacteristicChangeCallback) = sub("tgt", cb)
    override fun subscribePositionState(cb: HomekitCharacteristicChangeCallback) = sub("state", cb)
    override fun unsubscribeCurrentPosition() = unsub("cur")
    override fun unsubscribeTargetPosition() = unsub("tgt")
    override fun unsubscribePositionState() = unsub("state")
    override fun snapshot() = Triple(current(), target(), moving())
}

class BTemperature(key: String, label: String, maker: String, val value: () -> Double) : Bridged(key, label, maker), TemperatureSensorAccessory {
    override fun getCurrentTemperature() = done(value())
    override fun subscribeCurrentTemperature(cb: HomekitCharacteristicChangeCallback) = sub("t", cb)
    override fun unsubscribeCurrentTemperature() = unsub("t")
    override fun snapshot() = value()
}

/**
 * Zahlenwert ohne passenden HomeKit-Typ (Leistung in W, Energie in kWh): als Lichtsensor, die Home-App zeigt die Zahl
 * mit „lx“. Negative Werte gibt es dort nicht, daher getrennte Sensoren für Bezug und Einspeisung.
 */
class BNumber(key: String, label: String, maker: String, val value: () -> Double) : Bridged(key, label, maker), LightSensorAccessory {
    override fun getCurrentAmbientLightLevel() = done(value().coerceIn(0.0001, 100000.0))
    override fun subscribeCurrentAmbientLightLevel(cb: HomekitCharacteristicChangeCallback) = sub("n", cb)
    override fun unsubscribeCurrentAmbientLightLevel() = unsub("n")
    override fun snapshot() = value()
}

/** Zahl mit Komma und Vorzeichen (Strompreis in ct, Kosten in €): als Temperatursensor, die Home-App zeigt „°“. */
class BDecimal(key: String, label: String, maker: String, val value: () -> Double) : Bridged(key, label, maker), TemperatureSensorAccessory {
    override fun getCurrentTemperature() = done(value().coerceIn(-100.0, 1000.0))
    override fun getMinCurrentTemperature() = -100.0
    override fun getMaxCurrentTemperature() = 1000.0
    override fun getMinStepCurrentTemperature() = 0.1
    override fun subscribeCurrentTemperature(cb: HomekitCharacteristicChangeCallback) = sub("d", cb)
    override fun unsubscribeCurrentTemperature() = unsub("d")
    override fun snapshot() = value()
}

class BHumidity(key: String, label: String, maker: String, val value: () -> Double) : Bridged(key, label, maker), HumiditySensorAccessory {
    override fun getCurrentRelativeHumidity() = done(value().coerceIn(0.0, 100.0))
    override fun subscribeCurrentRelativeHumidity(cb: HomekitCharacteristicChangeCallback) = sub("h", cb)
    override fun unsubscribeCurrentRelativeHumidity() = unsub("h")
    override fun snapshot() = value()
}

class BContact(key: String, label: String, maker: String, val open: () -> Boolean) : Bridged(key, label, maker), ContactSensorAccessory {
    override fun getCurrentState() = done(if (open()) ContactStateEnum.NOT_DETECTED else ContactStateEnum.DETECTED)
    override fun subscribeContactState(cb: HomekitCharacteristicChangeCallback) = sub("c", cb)
    override fun unsubscribeContactState() = unsub("c")
    override fun snapshot() = open()
}

class BLeak(key: String, label: String, maker: String, val wet: () -> Boolean) : Bridged(key, label, maker), LeakSensorAccessory {
    override fun getLeakDetected() = done(if (wet()) LeakDetectedStateEnum.LEAK_DETECTED else LeakDetectedStateEnum.LEAK_NOT_DETECTED)
    override fun subscribeLeakDetected(cb: HomekitCharacteristicChangeCallback) = sub("l", cb)
    override fun unsubscribeLeakDetected() = unsub("l")
    override fun snapshot() = wet()
}

class BSmoke(key: String, label: String, maker: String, val smoke: () -> Boolean) : Bridged(key, label, maker), SmokeSensorAccessory {
    override fun getSmokeDetectedState() = done(if (smoke()) SmokeDetectedStateEnum.DETECTED else SmokeDetectedStateEnum.NOT_DETECTED)
    override fun subscribeSmokeDetectedState(cb: HomekitCharacteristicChangeCallback) = sub("s", cb)
    override fun unsubscribeSmokeDetectedState() = unsub("s")
    override fun snapshot() = smoke()
}

class BMotion(key: String, label: String, maker: String, val motion: () -> Boolean) : Bridged(key, label, maker), MotionSensorAccessory {
    override fun getMotionDetected() = done(motion())
    override fun subscribeMotionDetected(cb: HomekitCharacteristicChangeCallback) = sub("m", cb)
    override fun unsubscribeMotionDetected() = unsub("m")
    override fun snapshot() = motion()
}

/** Belegungssensor als Ja/Nein-Signal für Automationen (z. B. „Strom günstig“, „Saugroboter läuft“). */
class BOccupancy(key: String, label: String, maker: String, val active: () -> Boolean) : Bridged(key, label, maker), OccupancySensorAccessory {
    override fun getOccupancyDetected() = done(if (active()) OccupancyDetectedEnum.DETECTED else OccupancyDetectedEnum.NOT_DETECTED)
    override fun subscribeOccupancyDetected(cb: HomekitCharacteristicChangeCallback) = sub("o", cb)
    override fun unsubscribeOccupancyDetected() = unsub("o")
    override fun snapshot() = active()
}

class BAirQuality(key: String, label: String, maker: String, val quality: () -> AirQualityEnum, val pm25: () -> Double) :
    Bridged(key, label, maker), AirQualityAccessory, AccessoryWithPM25Density {
    override fun getAirQuality() = done(quality())
    override fun subscribeAirQuality(cb: HomekitCharacteristicChangeCallback) = sub("q", cb)
    override fun unsubscribeAirQuality() = unsub("q")
    override fun getPM25Density() = done(pm25().coerceIn(0.0, 1000.0))
    override fun subscribePM25Density(cb: HomekitCharacteristicChangeCallback) = sub("pm", cb)
    override fun unsubscribePM25Density() = unsub("pm")
    override fun snapshot() = quality() to pm25()
}

/**
 * Welche Geräte der Dienste über die Brücke in Apple Home erscheinen: pro Dienst „In Apple Home zeigen“.
 * Luftentfeuchter und Kaffeevollautomat haben eigene Klassen (ComfeeAccessories, CoffeeAccessories).
 */
object BridgeCatalog {

    fun build(app: App): List<Bridged> {
        val p = app.prefs
        val m = app.modules.value
        val out = ArrayList<Bridged>()

        if (m.hue && p.hueHomeKit) app.hue.state.value.lights.values.sortedBy { it.name }.forEach { l ->
            val id = l.id
            fun light() = app.hue.state.value.lights[id]
            val k = "hue:$id"
            out += when {
                l.kind != HueKind.LIGHT -> BSwitch(k, l.name, "Philips Hue", { light()?.on == true }, { app.hue.setLightOn(id, it) })
                l.dimmable -> BDimLight(k, l.name, "Philips Hue", { light()?.on == true }, { app.hue.setLightOn(id, it) },
                    { ((light()?.brightness ?: 0) * 100 + 127) / 254 }, { v -> if (v <= 0) app.hue.setLightOn(id, false) else app.hue.setLightBrightness(id, (v * 254 + 50) / 100) })
                else -> BLight(k, l.name, "Philips Hue", { light()?.on == true }, { app.hue.setLightOn(id, it) })
            }
        }

        if (m.shelly && p.shellyHomeKit) app.shelly.state.value.channels.forEach { c ->
            val ck = c.key
            fun ch() = app.shelly.state.value.channels.firstOrNull { it.key == ck }
            if (c.roller) {
                out += BCover("shelly:$ck", c.name, "Shelly",
                    current = { ch()?.position ?: 50 },
                    target = { ch()?.let { when (it.rollerState) { "open" -> 100; "close" -> 0; else -> it.position ?: 50 } } ?: 50 },
                    moving = { when (ch()?.rollerState) { "open" -> PositionStateEnum.INCREASING; "close" -> PositionStateEnum.DECREASING; else -> PositionStateEnum.STOPPED } },
                    setTarget = { v -> ch()?.let { app.shelly.rollerTo(it, v) } })
            } else {
                out += BSwitch("shelly:$ck", c.name, "Shelly", { ch()?.on == true }, { v -> ch()?.let { app.shelly.set(it, v) } })
            }
        }

        if (m.meross && p.merossHomeKit) app.meross.state.value.channels.forEach { c ->
            val ck = c.key
            fun ch() = app.meross.state.value.channels.firstOrNull { it.key == ck }
            out += BOutlet("meross:$ck", c.name, "Meross", { ch()?.on == true }, { (ch()?.power ?: 0.0) > 1.0 }, { v -> ch()?.let { app.meross.set(it, v) } })
        }

        if (m.homee && p.homeeHomeKit) app.homee.state.value.nodes.values.sortedBy { it.name }.forEach { n -> out += homee(app, n) }

        if (m.sonoff && p.sonoffHomeKit) app.sonoff.state.value.devices.forEach { a ->
            val aid = a.id
            fun dev() = app.sonoff.state.value.devices.firstOrNull { it.id == aid }
            out += BAirQuality("sonoff:$aid", a.name, "Sonoff", { airQuality(dev()?.pm25, dev()?.co2) }, { dev()?.pm25 ?: 0.0 })
            if (a.temperature != null) out += BTemperature("sonoff:$aid:t", "${a.name} Temperatur", "Sonoff") { dev()?.temperature ?: 0.0 }
            if (a.humidity != null) out += BHumidity("sonoff:$aid:h", "${a.name} Luftfeuchtigkeit", "Sonoff") { dev()?.humidity ?: 0.0 }
        }

        // Bambu Lab: druckt, fertig, Störung (für Mitteilungen in Apple Home) und Fortschritt in Prozent
        if (m.bambu && p.bambuHomeKit) app.bambu.state.value.printers.forEach { d ->
            val serial = d.serial
            fun pr() = app.bambu.state.value.printers.firstOrNull { it.serial == serial }
            out += BOccupancy("bambu:$serial", "${d.name} druckt", "Bambu Lab") { pr()?.active == true }
            out += BContact("bambu:$serial:done", "${d.name} fertig", "Bambu Lab") { pr()?.finished == true }
            out += BOccupancy("bambu:$serial:err", "${d.name} Störung", "Bambu Lab") { pr()?.failed == true }
            out += BHumidity("bambu:$serial:pct", "${d.name} Fortschritt", "Bambu Lab") { (pr()?.percent ?: 0).toDouble() }
            out += BNumber("bambu:$serial:min", "${d.name} Restzeit (min)", "Bambu Lab") { (pr()?.remainingMin ?: 0).toDouble() }
        }
        // Roborock: alles, was die Kachel zeigt – saugt, an der Station, Störung, Akku
        if (m.roborock && p.roborockHomeKit) app.roborock.state.value.devices.forEach { d ->
            val duid = d.duid
            fun dev() = app.roborock.state.value.devices.firstOrNull { it.duid == duid }
            out += BOccupancy("roborock:$duid", "${d.name} saugt", "Roborock") { dev()?.state in CLEANING_STATES }
            out += BOccupancy("roborock:$duid:dock", "${d.name} an der Station", "Roborock") { dev()?.state in DOCKED_STATES }
            out += BOccupancy("roborock:$duid:err", "${d.name} Störung", "Roborock") { dev()?.let { it.state == 12 || (it.error ?: 0) > 0 } == true }
            out += BHumidity("roborock:$duid:bat", "${d.name} Akku", "Roborock") { (dev()?.battery ?: 0).toDouble() }
        }

        // Tibber: Preis (ct), günstig/teuer, mit Pulse Verbrauch/Einspeisung jetzt und heute
        if (m.tibber && p.tibberHomeKit) {
            fun t() = app.tibber.state.value
            out += BDecimal("tibber:price", "Strompreis ct", "Tibber") { (t().current?.total ?: 0.0) * 100 }
            out += BOccupancy("tibber", "Strom günstig", "Tibber") { t().current?.level in setOf("CHEAP", "VERY_CHEAP") }
            out += BOccupancy("tibber:expensive", "Strom teuer", "Tibber") { t().current?.level in setOf("EXPENSIVE", "VERY_EXPENSIVE") }
            if (t().liveEnabled) {
                out += BNumber("tibber:power", "Verbrauch jetzt W", "Tibber") { t().power ?: 0.0 }
                out += BNumber("tibber:prod", "Einspeisung jetzt W", "Tibber") { t().powerProduction ?: 0.0 }
                out += BNumber("tibber:today", "Verbrauch heute kWh", "Tibber") { t().consumptionToday ?: 0.0 }
                out += BDecimal("tibber:cost", "Kosten heute €", "Tibber") { t().costToday ?: 0.0 }
            }
        }

        // Anker: Solar, Akku (Stand, Laden, Entladen), Ausgang, Haus, Netz
        if (m.anker && p.ankerHomeKit) {
            fun a() = app.anker.state.value
            out += BNumber("anker:solar", "Solar W", "Anker SOLIX") { a().solarPower ?: 0.0 }
            out += BHumidity("anker:soc", "Akku", "Anker SOLIX") { a().batterySoc ?: 0.0 }
            out += BNumber("anker:charge", "Akku lädt W", "Anker SOLIX") { a().batteryCharge ?: 0.0 }
            out += BNumber("anker:discharge", "Akku entlädt W", "Anker SOLIX") { a().batteryDischarge ?: 0.0 }
            out += BNumber("anker:output", "Ausgang W", "Anker SOLIX") { a().outputPower ?: 0.0 }
            if (a().homeLoad != null) out += BNumber("anker:home", "Haus W", "Anker SOLIX") { a().homeLoad ?: 0.0 }
            if (a().gridPower != null) {
                out += BNumber("anker:grid", "Netzbezug W", "Anker SOLIX") { (a().gridPower ?: 0.0).coerceAtLeast(0.0) }
                out += BNumber("anker:feed", "Einspeisung W", "Anker SOLIX") { (-(a().gridPower ?: 0.0)).coerceAtLeast(0.0) }
            }
            out += BOccupancy("anker", "Solarstrom übrig", "Anker SOLIX") { (a().gridPower ?: 0.0) < -5 }
        }

        // Feste, eindeutige HomeKit-IDs aus dem Geräteschlüssel (1–9 gehören Brücke, Luftentfeuchter und Kaffee)
        val used = HashSet<Int>()
        out.forEach { b ->
            var id = 1000 + Math.floorMod(b.key.hashCode(), 2_000_000_000 - 1000)
            while (!used.add(id)) id++
            b.hapId = id
        }
        return out
    }

    /** Roborock: saugt, Teilreinigung, Zonen, Räume, manuell, fährt zum Ziel. */
    private val CLEANING_STATES = setOf(5, 7, 11, 16, 17, 18)
    /** Roborock: lädt, voll geladen. */
    private val DOCKED_STATES = setOf(8, 100)

    private fun airQuality(pm25: Double?, co2: Double?): AirQualityEnum {
        if (pm25 == null && co2 == null) return AirQualityEnum.UNKNOWN
        val a = when { pm25 == null -> 0; pm25 <= 10 -> 1; pm25 <= 25 -> 2; pm25 <= 50 -> 3; pm25 <= 75 -> 4; else -> 5 }
        val b = when { co2 == null -> 0; co2 <= 800 -> 1; co2 <= 1000 -> 2; co2 <= 1400 -> 3; co2 <= 2000 -> 4; else -> 5 }
        return when (maxOf(a, b)) { 1 -> AirQualityEnum.EXCELLENT; 2 -> AirQualityEnum.GOOD; 3 -> AirQualityEnum.FAIR; 4 -> AirQualityEnum.INFERIOR; else -> AirQualityEnum.POOR }
    }

    /** homee-Gerät nach seinen Attributen: Rollladen, Dimmer, Schalter, dazu Sensoren. */
    private fun homee(app: App, n: HomeeNode): List<Bridged> {
        val id = n.id
        fun node() = app.homee.state.value.nodes[id]
        fun v(type: Int) = node()?.attr(type)?.value ?: 0.0
        val out = ArrayList<Bridged>()
        val k = "homee:$id"
        val pos = n.attr(HomeeType.POSITION)
        val onOff = n.attr(HomeeType.ON_OFF)
        val dim = n.attr(HomeeType.DIMMING_LEVEL)
        when {
            // homee: Position 0 = offen, 100 = zu; HomeKit umgekehrt
            pos != null -> out += BCover(k, n.name, "homee",
                current = { 100 - v(HomeeType.POSITION).toInt() },
                target = { 100 - (node()?.attr(HomeeType.POSITION)?.target ?: 0.0).toInt() },
                moving = { when (v(HomeeType.UP_DOWN).toInt()) { 3 -> PositionStateEnum.INCREASING; 4 -> PositionStateEnum.DECREASING; else -> PositionStateEnum.STOPPED } },
                setTarget = { t -> app.homee.set(id, pos.id, (100 - t).toDouble()) })
            dim != null && dim.editable -> out += BDimLight(k, n.name, "homee",
                { (node()?.attr(HomeeType.ON_OFF)?.value ?: v(HomeeType.DIMMING_LEVEL)) > 0 },
                { on -> if (onOff != null) app.homee.set(id, onOff.id, if (on) 1.0 else 0.0) else app.homee.set(id, dim.id, if (on) 100.0 else 0.0) },
                { v(HomeeType.DIMMING_LEVEL).toInt() }, { l -> app.homee.set(id, dim.id, l.toDouble()) })
            de.oettlin.smarthometv.fanSwitches(app, n) != null -> out += BSwitch(k, n.name, "homee", { (node()?.let { de.oettlin.smarthometv.fanStage(app, it) } ?: 0) > 0 },
                { on -> node()?.let { if (on != ((de.oettlin.smarthometv.fanStage(app, it) ?: 0) > 0)) de.oettlin.smarthometv.setFanStage(app, it, if (on) 1 else 0) } })
            onOff != null && onOff.editable -> out += BSwitch(k, n.name, "homee", { v(HomeeType.ON_OFF) > 0 }, { on -> app.homee.set(id, onOff.id, if (on) 1.0 else 0.0) })
        }
        if (n.attr(HomeeType.OPEN_CLOSE) != null && pos == null) out += BContact("$k:c", n.name, "homee") { v(HomeeType.OPEN_CLOSE) > 0 }
        if (n.attr(HomeeType.TEMPERATURE) != null) out += BTemperature("$k:t", "${n.name} Temperatur", "homee") { v(HomeeType.TEMPERATURE) }
        if (n.attr(HomeeType.RELATIVE_HUMIDITY) != null) out += BHumidity("$k:h", "${n.name} Luftfeuchtigkeit", "homee") { v(HomeeType.RELATIVE_HUMIDITY) }
        val leakTypes = listOf(HomeeType.FLOOD_ALARM, HomeeType.LEAK_ALARM, HomeeType.WATER_ALARM)
        if (leakTypes.any { n.attr(it) != null }) out += BLeak("$k:l", "${n.name} Wasser", "homee") { leakTypes.any { v(it) > 0 } }
        if (n.attr(HomeeType.SMOKE_ALARM) != null) out += BSmoke("$k:s", "${n.name} Rauch", "homee") { v(HomeeType.SMOKE_ALARM) > 0 }
        if (n.attr(HomeeType.MOTION_ALARM) != null) out += BMotion("$k:m", "${n.name} Bewegung", "homee") { v(HomeeType.MOTION_ALARM) > 0 }
        if (n.attr(HomeeType.PRESENCE_ALARM) != null) out += BOccupancy("$k:p", "${n.name} Anwesenheit", "homee") { v(HomeeType.PRESENCE_ALARM) > 0 }
        return out
    }
}

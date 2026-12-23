package de.oettlin.smarthometv

import android.util.Log
import de.oettlin.smarthometv.anker.AnkerState
import de.oettlin.smarthometv.bambu.BambuState
import de.oettlin.smarthometv.homeconnect.HcState
import de.oettlin.smarthometv.homee.HomeeState
import de.oettlin.smarthometv.hue.HueState
import de.oettlin.smarthometv.meross.MerossState
import de.oettlin.smarthometv.midea.ComfeeState
import de.oettlin.smarthometv.roborock.RoborockState
import de.oettlin.smarthometv.shelly.ShellyState
import de.oettlin.smarthometv.sonoff.SonoffState
import de.oettlin.smarthometv.tibber.TibberState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable

/** Zustand aller Dienste auf einmal, so wie ihn die Startseite zeigt. */
data class HomeSnapshot(
    val comfee: ComfeeState, val hue: HueState, val hc: HcState, val tibber: TibberState, val anker: AnkerState,
    val homee: HomeeState, val robo: RoborockState, val shelly: ShellyState, val meross: MerossState,
    val sonoff: SonoffState, val bambu: BambuState, val tado: de.oettlin.smarthometv.tado.TadoState,
    val nuki: de.oettlin.smarthometv.nuki.NukiState, val ring: de.oettlin.smarthometv.ring.RingState,
)

fun App.liveSnapshot() = HomeSnapshot(comfee.state.value, hue.state.value, homeConnect.state.value, tibber.state.value, anker.state.value,
    homee.state.value, roborock.state.value, shelly.state.value, meross.state.value, sonoff.state.value, bambu.state.value, tado.state.value, nuki.state.value, ring.state.value)

/** [failed]: der Dienst hat schon einen Fehler gemeldet, sonst lädt er noch. */
data class Stale(val failed: Boolean)

/**
 * Letzter bekannter Stand der Startseite. Nach einem Neustart der App erscheinen die Kacheln damit sofort (gedimmt),
 * bis der jeweilige Dienst geantwortet hat. Nur für die Anzeige: Controller, HomeKit und Einblendungen sehen ihn nicht.
 */
class HomeCache(private val app: App) {
    private val file = File(app.filesDir, "home_cache")
    private val cached: Map<String, Any> by lazy { load() }

    /** Beim App-Start im Hintergrund lesen, damit die Startseite nicht darauf wartet. */
    fun preload() { cached.size }

    /** Lücken im Live-Stand mit dem gespeicherten füllen. Zweiter Wert: Dienste ("hue") oder Geräte ("hc:<id>") mit altem Stand. */
    fun fill(l: HomeSnapshot): Pair<HomeSnapshot, Map<String, Stale>> {
        val stale = HashMap<String, Stale>()
        fun <T : Any> pick(kind: String, live: T, missing: Boolean, error: String?, use: (T) -> T): T {
            @Suppress("UNCHECKED_CAST") val old = (if (missing) cached[kind] as? T else null) ?: return live
            stale[kind] = Stale(error != null)
            return use(old)
        }
        val out = HomeSnapshot(
            comfee = pick("comfee", l.comfee, l.comfee.configured && l.comfee.status == null, l.comfee.error) { it.copy(configured = true, error = l.comfee.error) },
            hue = pick("hue", l.hue, l.hue.configured && l.hue.lights.isEmpty(), l.hue.error) { it.copy(configured = true, error = l.hue.error, pairingHint = null) },
            hc = fillHc(l.hc, stale),
            tibber = pick("tibber", l.tibber, l.tibber.configured && l.tibber.prices.isEmpty(), l.tibber.error) { it.copy(configured = true, error = l.tibber.error) },
            anker = pick("anker", l.anker, l.anker.configured && l.anker.updated == 0L, l.anker.error) { it.copy(configured = true, error = l.anker.error) },
            homee = pick("homee", l.homee, l.homee.configured && l.homee.nodes.isEmpty(), l.homee.error) { it.copy(configured = true, connected = false, error = l.homee.error) },
            robo = pick("roborock", l.robo, l.robo.loggedIn && l.robo.devices.isEmpty(), l.robo.error) { it.copy(configured = true, loggedIn = true, error = l.robo.error) },
            shelly = pick("shelly", l.shelly, l.shelly.configured && l.shelly.channels.isEmpty(), l.shelly.error) { it.copy(configured = true, error = l.shelly.error) },
            meross = pick("meross", l.meross, l.meross.configured && l.meross.channels.isEmpty(), l.meross.error) { it.copy(configured = true, error = l.meross.error) },
            sonoff = pick("sonoff", l.sonoff, l.sonoff.configured && l.sonoff.devices.isEmpty(), l.sonoff.error) { it.copy(configured = true, error = l.sonoff.error) },
            bambu = pick("bambu", l.bambu, l.bambu.loggedIn && l.bambu.printers.isEmpty(), l.bambu.error) { it.copy(configured = true, loggedIn = true, connected = false, error = l.bambu.error) },
            tado = pick("tado", l.tado, l.tado.loggedIn && l.tado.rooms.isEmpty(), l.tado.error) { it.copy(configured = true, loggedIn = true, login = null, error = l.tado.error) },
            ring = l.ring,
            nuki = l.nuki,   // nie aus dem Speicher: ein altes „Verriegelt“ wäre irreführend
        )
        return out to stale
    }

    /** Home Connect meldet erst die Geräteliste, dann nacheinander die Werte: je Gerät auffüllen. */
    private fun fillHc(l: HcState, stale: MutableMap<String, Stale>): HcState {
        if (!l.loggedIn || l.loaded) return l
        val old = cached["hc"] as? HcState ?: return l
        val state = Stale(l.error != null)
        if (l.appliance == null && l.devices.isEmpty()) {
            stale["hc"] = state
            return old.copy(configured = l.configured, loggedIn = true, login = l.login, hidden = l.hidden, dismissed = l.dismissed, error = l.error)
        }
        var out = l
        val a = l.appliance
        if (a != null && a.connected && l.power == null && old.appliance?.haId == a.haId) {
            stale["hc:${a.haId}"] = state
            out = out.copy(power = old.power, operation = old.operation, activeProgram = old.activeProgram, progress = old.progress)
        }
        return out.copy(devices = l.devices.mapValues { (id, d) ->
            val o = old.devices[id]
            if (id == a?.haId || !d.appliance.connected || d.power != null || d.operation != null || o == null) d
            else { stale["hc:$id"] = state; o.copy(appliance = d.appliance) }
        })
    }

    /** Sichert, was gerade an echten Daten da ist; Dienste ohne Daten behalten den bisherigen Stand. */
    @Synchronized fun save() {
        val (s, stale) = fill(app.liveSnapshot())
        // Zugangscode, Rohdaten und laufende Anmeldung gehören nicht in den Zwischenspeicher
        val all = mapOf<String, Serializable>(
            "comfee" to s.comfee, "hue" to s.hue, "hc" to s.hc.copy(login = null, secretCheck = null), "tibber" to s.tibber, "anker" to s.anker.copy(rawKeys = ""),
            "homee" to s.homee, "roborock" to s.robo.copy(devices = s.robo.devices.map { it.copy(raw = "") }), "shelly" to s.shelly,
            "meross" to s.meross.copy(keyMessage = null), "sonoff" to s.sonoff.copy(rawKeys = ""),
            "bambu" to s.bambu.copy(printers = s.bambu.printers.map { it.copy(accessCode = "", rtspUrl = null) }, message = null),
            "tado" to s.tado.copy(login = null),
        )
        if (stale.size >= all.size) return
        runCatching {
            val out = HashMap<String, ByteArray>()
            all.forEach { (k, v) -> runCatching { out[k] = bytes(v) }.onFailure { Log.w(TAG, "Sichern $k", it) } }
            val tmp = File(file.path + ".tmp")
            tmp.writeBytes(bytes(out)); tmp.renameTo(file)
        }.onFailure { Log.w(TAG, "Sichern", it) }
    }

    private fun bytes(o: Serializable) = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(o) } }.toByteArray()

    /** Jeder Dienst einzeln: ändert ein Update eine Klasse, fehlt nur deren alter Stand. */
    private fun load(): Map<String, Any> {
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > MAX_AGE) return emptyMap()
        return runCatching {
            @Suppress("UNCHECKED_CAST") val raw = ObjectInputStream(ByteArrayInputStream(file.readBytes())).use { it.readObject() } as Map<String, ByteArray>
            raw.mapNotNull { (k, v) -> runCatching { k to ObjectInputStream(ByteArrayInputStream(v)).use { it.readObject() } }.getOrNull() }.toMap()
        }.onFailure { Log.w(TAG, "Laden", it) }.getOrDefault(emptyMap())
    }

    private companion object {
        const val TAG = "HomeCache"
        const val MAX_AGE = 2 * 24 * 3_600_000L
    }
}

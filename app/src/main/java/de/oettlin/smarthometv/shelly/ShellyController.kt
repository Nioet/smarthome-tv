package de.oettlin.smarthometv.shelly

import android.util.Log
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** One relay channel of a Shelly device (a Shelly 2PM or Pro 2 has two, a Shelly 1 one). */
data class ShellyChannel(
    val host: String,
    val index: Int,
    val name: String,
    val on: Boolean,
    /** Current power in watts, null when the device has no power meter. */
    val power: Double?,
    val reachable: Boolean,
    /** Gen1 Shelly 2.5 in roller (shutter) mode: one channel is one shutter, `on` is unused. */
    val roller: Boolean = false,
    /** Roller state: "stop", "open" or "close" (moving). */
    val rollerState: String = "stop",
    /** Roller position, 100 = fully open, null if the shutter is not calibrated. */
    val position: Int? = null,
    val lastDirection: String = "open",
) : java.io.Serializable {
    val key get() = "$host/$index"
}

data class ShellyState(
    val configured: Boolean = false,
    val channels: List<ShellyChannel> = emptyList(),
    val error: String? = null,
) : java.io.Serializable

/** What we learn once per device: generation and the names set in the Shelly app / web UI. */
/** gen 0 = community firmware "Shelly-HomeKit" (Mongoose OS RPC, components with id and type). */
private data class DeviceInfo(val gen: Int, val deviceName: String?, val channelNames: Map<Int, String>, val roller: Boolean = false, val types: Map<Int, Int> = emptyMap())

/**
 * Shelly devices (flush-mounted switches such as Plus 1/1PM/2PM, Pro 1/2/4PM, Gen1 Shelly 1/2.5) over the local network, no cloud.
 *  - Gen2+ (Plus/Pro/Gen3): JSON-RPC over HTTP, `Shelly.GetStatus` and `Switch.Set`.
 *  - Gen1: `/status`, `/settings` and `/relay/<n>?turn=on|off`.
 *  - Community firmware "Shelly-HomeKit": `Shelly.GetInfoExt` (components with state) and `Shelly.SetState`; has no `/shelly`.
 * The generation is detected per device through `/shelly` (Gen1 has no "gen" field).
 * Devices are polled every few seconds; a toggle updates the tile immediately and then re-reads the device.
 * Authentication (if enabled on the device, user "admin"): HTTP digest (Gen2+) or basic (Gen1), one password for all devices.
 */
class ShellyController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(ShellyState(configured = isConfigured()))
    val state: StateFlow<ShellyState> = _state.asStateFlow()
    private var pollJob: Job? = null
    private val info = HashMap<String, DeviceInfo>()
    private val http = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .authenticator(ShellyAuth { prefs.shellyPassword })
        .build()

    init { startPolling() }

    private fun hosts() = prefs.shellyHosts.split(',', ';', ' ', '\n').map { it.trim().removePrefix("http://").removePrefix("https://").trimEnd('/') }.filter { it.isNotEmpty() }.distinct()

    private fun isConfigured() = prefs.shellyEnabled && hosts().isNotEmpty()

    /** Called after settings changed: forget cached device info and restart polling. */
    fun applyEnabled() {
        info.clear()
        _state.value = ShellyState(configured = isConfigured())
        startPolling()
    }

    private fun startPolling() {
        pollJob?.cancel()
        if (!isConfigured()) return
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                delay(POLL_MS)
            }
        }
    }

    private suspend fun refresh() {
        val list = hosts()
        val results = coroutineScope { list.map { h -> async { h to runCatching { readHost(h) } } }.awaitAll() }
        val channels = ArrayList<ShellyChannel>()
        val errors = ArrayList<String>()
        results.forEach { (host, r) ->
            r.onSuccess { channels += it }.onFailure {
                Log.w(TAG, "Lesen $host", it)
                errors += "$host: ${it.message ?: it.javaClass.simpleName}"
                // Keep the last known channels but mark them unreachable
                channels += _state.value.channels.filter { c -> c.host == host }.map { c -> c.copy(reachable = false) }
            }
        }
        _state.value = ShellyState(configured = true, channels = channels, error = errors.firstOrNull())
    }

    /** Control a shutter: "open", "close" or "stop". */
    fun roller(channel: ShellyChannel, action: String) {
        _state.value = _state.value.copy(channels = _state.value.channels.map {
            if (it.key == channel.key) it.copy(rollerState = if (action == "stop") "stop" else action) else it
        })
        scope.launch {
            try {
                if ((info[channel.host] ?: detect(channel.host)).gen == 0) {
                    val tgt = when (action) {
                        "open" -> 100
                        "close" -> 0
                        // Stop: target = where it is right now
                        else -> hkComponents(channel.host).firstOrNull { it.optInt("id") == channel.index }?.optInt("cur_pos") ?: return@launch
                    }
                    hkSet(channel.host, channel.index, HK_WINDOW, JSONObject().put("tgt_pos", tgt))
                } else get(channel.host, "/roller/${channel.index}?go=$action")
            } catch (e: Exception) {
                Log.w(TAG, "Rollladen", e); de.oettlin.smarthometv.SwitchFeedback.fail("shelly:${channel.key}")
                _state.value = _state.value.copy(error = "${channel.host}: ${e.message ?: "Steuern fehlgeschlagen"}")
            }
            delay(500)
            refresh()
        }
    }

    /** Drive a shutter to a position (100 = open), e.g. from Apple Home. */
    fun rollerTo(channel: ShellyChannel, pos: Int) {
        scope.launch {
            try {
                if ((info[channel.host] ?: detect(channel.host)).gen == 0) hkSet(channel.host, channel.index, HK_WINDOW, JSONObject().put("tgt_pos", pos.coerceIn(0, 100)))
                else get(channel.host, "/roller/${channel.index}?go=to_pos&roller_pos=${pos.coerceIn(0, 100)}")
            } catch (e: Exception) {
                Log.w(TAG, "Rollladen", e); de.oettlin.smarthometv.SwitchFeedback.fail("shelly:${channel.key}")
                _state.value = _state.value.copy(error = "${channel.host}: ${e.message ?: "Steuern fehlgeschlagen"}")
            }
            delay(500)
            refresh()
        }
    }

    /** Switch one channel on or off. */
    fun set(channel: ShellyChannel, on: Boolean) {
        _state.value = _state.value.copy(channels = _state.value.channels.map { if (it.key == channel.key) it.copy(on = on) else it })
        scope.launch {
            try {
                val di = info[channel.host] ?: detect(channel.host)
                val gen = di.gen
                if (gen == 0) {
                    hkSet(channel.host, channel.index, di.types[channel.index] ?: 0, JSONObject().put("state", on))
                    refresh(); return@launch
                }
                val path = if (gen >= 2) "/rpc/Switch.Set?id=${channel.index}&on=$on" else "/relay/${channel.index}?turn=${if (on) "on" else "off"}"
                get(channel.host, path)
            } catch (e: Exception) {
                Log.w(TAG, "Schalten", e)
                de.oettlin.smarthometv.SwitchFeedback.fail("shelly:${channel.key}")
                _state.value = _state.value.copy(channels = _state.value.channels.map { if (it.key == channel.key) it.copy(on = !on) else it })
                _state.value = _state.value.copy(error = "${channel.host}: ${e.message ?: "Schalten fehlgeschlagen"}")
            }
            refresh()
        }
    }

    // ------------------------------------------------------------ Reading

    private fun get(host: String, path: String): JSONObject {
        val req = Request.Builder().url("http://$host$path").build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw Exception("Passwort falsch oder fehlt")
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} bei $path")
            return JSONObject(resp.body?.string() ?: "{}")
        }
    }

    private fun hkSet(host: String, id: Int, type: Int, state: JSONObject) {
        val body = JSONObject().put("id", id).put("type", type).put("state", state).toString()
        val req = Request.Builder().url("http://$host/rpc/Shelly.SetState").post(body.toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw Exception("Passwort falsch oder fehlt")
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} bei Shelly.SetState")
        }
    }

    private fun hkComponents(host: String): List<JSONObject> {
        val a = get(host, "/rpc/Shelly.GetInfoExt").optJSONArray("components") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    /** "EsszimmerDecke-E3810B" → "Esszimmer Decke": Shelly-HomeKit appends the device id and has no spaces. */
    private fun hkName(raw: String?): String? = raw?.takeIf { it.isNotBlank() }
        ?.replace(Regex("-[0-9A-Fa-f]{6}$"), "")
        ?.replace(Regex("(?<=[a-zäöüß])(?=[A-ZÄÖÜ])"), " ")

    private fun detect(host: String): DeviceInfo {
        // Community firmware "Shelly-HomeKit" has no /shelly at all, but answers Shelly.GetInfo with the stock model
        runCatching { get(host, "/rpc/Shelly.GetInfo") }.getOrNull()?.takeIf { it.has("stock_fw_model") }?.let { gi ->
            val comps = hkComponents(host)
            val types = comps.associate { it.optInt("id") to it.optInt("type") }
            val names = HashMap<Int, String>()
            comps.forEach { c -> c.optString("name").takeIf { it.isNotBlank() && !it.startsWith("Shelly ") && it != "null" }?.let { names[c.optInt("id")] = it } }
            return DeviceInfo(0, hkName(gi.optString("name")), names, types = types).also { info[host] = it }
        }
        // /shelly answers on all generations; if it is missing (old firmware, 404), fall back to probing the Gen2+ RPC endpoint
        val gen = try {
            get(host, "/shelly").optInt("gen", 1)
        } catch (e: Exception) {
            if (e.message?.startsWith("HTTP 404") != true) throw e
            if (runCatching { get(host, "/rpc/Shelly.GetDeviceInfo") }.isSuccess) 2 else 1
        }
        val di = if (gen >= 2) {
            val cfg = get(host, "/rpc/Shelly.GetConfig")
            val names = HashMap<Int, String>()
            cfg.keys().forEach { k ->
                if (k.startsWith("switch:")) {
                    val n = cfg.optJSONObject(k)?.optString("name").orEmpty()
                    if (n.isNotBlank() && n != "null") names[k.removePrefix("switch:").toInt()] = n
                }
            }
            val dn = cfg.optJSONObject("sys")?.optJSONObject("device")?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            DeviceInfo(gen, dn, names)
        } else {
            val st = get(host, "/settings")
            val names = HashMap<Int, String>()
            st.optJSONArray("relays")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }?.let { names[i] = it } }
            DeviceInfo(gen, st.optString("name").takeIf { it.isNotBlank() && it != "null" }, names, roller = st.optString("mode") == "roller")
        }
        info[host] = di
        return di
    }

    private fun readHost(host: String): List<ShellyChannel> {
        val di = info[host] ?: detect(host)
        val out = ArrayList<ShellyChannel>()
        if (di.gen == 0) {
            val comps = hkComponents(host).filter { it.optInt("type") in HK_SWITCHES || it.optInt("type") == HK_WINDOW }
            comps.forEach { c ->
                val id = c.optInt("id")
                // One component: device name (set in the Shelly-HomeKit web UI); several: own names
                val name = if (comps.size == 1) di.deviceName ?: di.channelNames[id] ?: "Shelly $host" else di.channelNames[id] ?: di.deviceName?.let { "$it $id" } ?: "Shelly $host $id"
                if (c.optInt("type") == HK_WINDOW) {
                    val st = c.optString("state_str")
                    out += ShellyChannel(host, id, name, false, null, true, roller = true,
                        rollerState = when { st.startsWith("open") -> "open"; st.startsWith("clos") -> "close"; else -> "stop" },
                        position = if (c.optBoolean("cal_done")) c.optInt("cur_pos") else null)
                } else {
                    out += ShellyChannel(host, id, name, c.optBoolean("state"), if (c.has("apower")) c.optDouble("apower") else null, true)
                }
            }
        } else if (di.gen >= 2) {
            val st = get(host, "/rpc/Shelly.GetStatus")
            val switchKeys = st.keys().asSequence().filter { it.startsWith("switch:") }.sortedBy { it.removePrefix("switch:").toIntOrNull() ?: 0 }.toList()
            switchKeys.forEach { k ->
                val i = k.removePrefix("switch:").toIntOrNull() ?: return@forEach
                val sw = st.getJSONObject(k)
                out += ShellyChannel(host, i, channelName(host, di, i, switchKeys.size),
                    sw.optBoolean("output"), if (sw.has("apower")) sw.optDouble("apower") else null, true)
            }
        } else {
            val st = get(host, "/status")
            val rollers = st.optJSONArray("rollers")
            if (di.roller && rollers != null) {
                for (i in 0 until rollers.length()) {
                    val r = rollers.getJSONObject(i)
                    val name = di.channelNames[i] ?: di.deviceName?.let { if (rollers.length() > 1) "$it ${i + 1}" else it } ?: "Shelly $host Rollladen ${i + 1}"
                    out += ShellyChannel(host, i, name, false, r.optDouble("power", 0.0).takeIf { r.has("power") }, true, roller = true,
                        rollerState = r.optString("state", "stop"), position = if (r.optBoolean("calibrating") || !r.has("current_pos")) null else r.optInt("current_pos"),
                        lastDirection = r.optString("last_direction", "open"))
                }
                return out
            }
            val relays = st.optJSONArray("relays")
            val meters = st.optJSONArray("meters")
            if (relays != null) for (i in 0 until relays.length()) {
                out += ShellyChannel(host, i, channelName(host, di, i, relays.length()),
                    relays.getJSONObject(i).optBoolean("ison"), meters?.optJSONObject(i)?.takeIf { it.has("power") }?.optDouble("power"), true)
            }
        }
        if (out.isEmpty()) throw Exception("Kein Schaltkanal gefunden")
        return out
    }

    /** Own channel name, else device name (with "2" etc. for multi-channel devices), else the address. */
    private fun channelName(host: String, di: DeviceInfo, index: Int, count: Int): String =
        di.channelNames[index] ?: di.deviceName?.let { if (count > 1) "$it ${index + 1}" else it } ?: if (count > 1) "Shelly $host ${index + 1}" else "Shelly $host"

    private companion object {
        const val TAG = "Shelly"
        const val POLL_MS = 5_000L
        /** Shelly-HomeKit component types: switch, outlet, light bulb; window covering. */
        val HK_SWITCHES = setOf(0, 1, 11)
        const val HK_WINDOW = 4
    }
}

/**
 * Answers a 401 from a Shelly: Gen1 asks for Basic, Gen2+ for Digest with SHA-256 (RFC 7616).
 * Gives up after one try, so a wrong password does not loop.
 */
private class ShellyAuth(private val password: () -> String) : Authenticator {
    private val random = SecureRandom()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header("Authorization") != null) return null
        val pw = password()
        if (pw.isEmpty()) return null
        val challenge = response.header("WWW-Authenticate") ?: return null
        if (challenge.startsWith("Basic", ignoreCase = true)) {
            return response.request.newBuilder().header("Authorization", Credentials.basic(USER, pw)).build()
        }
        if (!challenge.startsWith("Digest", ignoreCase = true)) return null
        val p = Regex("""(\w+)="?([^",]*)"?""").findAll(challenge.substringAfter(' ')).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
        val realm = p["realm"] ?: return null
        val nonce = p["nonce"] ?: return null
        val algo = p["algorithm"] ?: "SHA-256"
        val uri = response.request.url.encodedPath + (response.request.url.encodedQuery?.let { "?$it" } ?: "")
        val cnonce = ByteArray(8).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val nc = "00000001"
        fun h(s: String) = MessageDigest.getInstance(if (algo.equals("MD5", true)) "MD5" else "SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        val ha1 = h("$USER:$realm:$pw")
        val ha2 = h("${response.request.method}:$uri")
        val resp = h("$ha1:$nonce:$nc:$cnonce:auth:$ha2")
        val header = "Digest username=\"$USER\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", algorithm=$algo, qop=auth, nc=$nc, cnonce=\"$cnonce\", response=\"$resp\""
        return response.request.newBuilder().header("Authorization", header).build()
    }

    private companion object { const val USER = "admin" }
}

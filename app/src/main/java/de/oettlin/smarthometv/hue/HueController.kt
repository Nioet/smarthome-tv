package de.oettlin.smarthometv.hue

import android.os.Build
import android.util.Log
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Art eines Hue-Geräts; Hue selbst kennt keine Ventilatoren, daher auch über den Namen. */
enum class HueKind { LIGHT, FAN, SWITCH }

data class HueLight(
    val id: String,
    val name: String,
    val on: Boolean,
    val brightness: Int, // 1..254, nur bei dimmbaren Leuchten sinnvoll
    val dimmable: Boolean,
    val reachable: Boolean,
    val kind: HueKind,
)

/** Raum aus der Hue-App mit den IDs seiner Geräte (Zonen werden nicht gezeigt). */
data class HueRoom(val id: String, val name: String, val lightIds: List<String>)

data class HueState(
    val configured: Boolean = false,
    val lights: Map<String, HueLight> = emptyMap(),
    val rooms: List<HueRoom> = emptyList(),
    val error: String? = null,
    val pairingHint: String? = null,
)

/**
 * Steuert die Hue Bridge lokal über die v1-REST-Schnittstelle.
 * Gezeigt werden alle Geräte einzeln, sortiert nach den Räumen aus der Hue-App.
 */
class HueController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(HueState(configured = isConfigured()))
    val state: StateFlow<HueState> = _state.asStateFlow()
    private var pollJob: Job? = null

    init {
        startPolling()
    }

    private fun isConfigured() = prefs.hueEnabled && prefs.hueIp.isNotBlank() && prefs.hueUser.isNotBlank()

    private fun base() = "http://${prefs.hueIp}/api/${prefs.hueUser}"

    fun startPolling() {
        pollJob?.cancel()
        _state.value = _state.value.copy(configured = isConfigured())
        if (!isConfigured()) { _state.value = _state.value.copy(lights = emptyMap(), rooms = emptyList()); return }
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                delay(5_000)
            }
        }
    }

    /**
     * Koppelt die App mit der Bridge. Vorher den runden Knopf auf der
     * Bridge drücken, dann innerhalb von 30 Sekunden aufrufen.
     */
    fun pair() = scope.launch {
        try {
            val body = JSONObject().put("devicetype", "smarthome_tv#${Build.MODEL.take(19)}")
            val res = JSONArray(http("POST", "http://${prefs.hueIp}/api", body.toString()))
            val first = res.getJSONObject(0)
            if (first.has("success")) {
                prefs.hueUser = first.getJSONObject("success").getString("username")
                _state.value = HueState(configured = true, pairingHint = "Gekoppelt ✓")
                startPolling()
            } else {
                val desc = first.optJSONObject("error")?.optString("description") ?: "Fehler"
                _state.value = _state.value.copy(
                    pairingHint = if (desc.contains("link button")) "Erst den Knopf auf der Bridge drücken" else desc
                )
            }
        } catch (e: Exception) {
            _state.value = _state.value.copy(pairingHint = "Bridge nicht erreichbar: ${e.message}")
        }
    }

    suspend fun refresh() {
        try {
            val lj = JSONObject(http("GET", "${base()}/lights", null))
            val lights = lj.keys().asSequence().associateWith { id ->
                val l = lj.getJSONObject(id)
                val st = l.optJSONObject("state") ?: JSONObject()
                val name = l.optString("name")
                val dimmable = st.has("bri")
                HueLight(
                    id = id,
                    name = name,
                    on = st.optBoolean("on"),
                    brightness = st.optInt("bri", 254),
                    dimmable = dimmable,
                    reachable = st.optBoolean("reachable", true),
                    kind = kindOf(name, dimmable),
                )
            }
            val gj = JSONObject(http("GET", "${base()}/groups", null))
            val rooms = gj.keys().asSequence().mapNotNull { id ->
                val g = gj.getJSONObject(id)
                if (g.optString("type") != "Room") return@mapNotNull null
                val ids = g.optJSONArray("lights") ?: JSONArray()
                HueRoom(id, g.optString("name"), (0 until ids.length()).map { ids.getString(it) }.filter { it in lights })
            }.sortedBy { it.name }.toMutableList()
            // Geräte ohne Raum nicht verschlucken
            val inRooms = rooms.flatMap { it.lightIds }.toSet()
            val rest = lights.keys.filter { it !in inRooms }
            if (rest.isNotEmpty()) rooms += HueRoom("rest", "Weitere", rest)
            _state.value = _state.value.copy(configured = true, lights = lights, rooms = rooms, error = null)
        } catch (e: Exception) {
            Log.w("Hue", "Abfrage fehlgeschlagen", e)
            _state.value = _state.value.copy(error = e.message)
        }
    }

    private fun kindOf(name: String, dimmable: Boolean): HueKind {
        val n = name.lowercase()
        return when {
            listOf("ventilator", "lüfter", "luefter", "fan").any { it in n } -> HueKind.FAN
            !dimmable -> HueKind.SWITCH
            else -> HueKind.LIGHT
        }
    }

    fun setLightOn(id: String, on: Boolean) = lightState(id, JSONObject().put("on", on))

    fun setLightBrightness(id: String, bri: Int) =
        lightState(id, JSONObject().put("on", true).put("bri", bri.coerceIn(1, 254)))

    private fun lightState(id: String, body: JSONObject) = scope.launch {
        // Sofort anzeigen, dann von der Bridge bestätigen lassen
        _state.value.lights[id]?.let { l ->
            val upd = l.copy(on = body.optBoolean("on", l.on), brightness = body.optInt("bri", l.brightness))
            _state.value = _state.value.copy(lights = _state.value.lights + (id to upd))
        }
        try {
            http("PUT", "${base()}/lights/$id/state", body.toString())
            refresh()
        } catch (e: Exception) {
            _state.value = _state.value.copy(error = e.message)
        }
    }

    /** Bridge Pro redirects http to https (301); try https first, then plain http for old bridges. */
    private fun http(method: String, url: String, body: String?): String {
        if (!url.startsWith("http://")) return httpOnce(method, url, body)
        return try {
            httpOnce(method, "https://" + url.removePrefix("http://"), body)
        } catch (e: java.io.IOException) {
            httpOnce(method, url, body)
        }
    }

    private fun httpOnce(method: String, url: String, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        if (c is javax.net.ssl.HttpsURLConnection) {
            c.sslSocketFactory = trustAll.socketFactory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        c.requestMethod = method
        c.connectTimeout = 5000
        c.readTimeout = 5000
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    private val trustAll: javax.net.ssl.SSLContext by lazy {
        val tm = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<java.security.cert.X509Certificate>()
        }
        javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
    }

    /** Finds the bridge through Philips' discovery service and stores its IP. */
    fun discover(onResult: (String?) -> Unit) {
        scope.launch {
            val ip = try {
                val arr = JSONArray(java.net.URL("https://discovery.meethue.com").readText())
                if (arr.length() > 0) arr.getJSONObject(0).getString("internalipaddress") else null
            } catch (e: Exception) {
                Log.w("Hue", "Suche fehlgeschlagen", e); null
            }
            onResult(ip)
        }
    }
}

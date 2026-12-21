package de.oettlin.smarthometv.hue

import android.os.Build
import android.util.Log
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
) : java.io.Serializable

/** Raum aus der Hue-App mit den IDs seiner Geräte (Zonen werden nicht gezeigt). */
data class HueRoom(val id: String, val name: String, val lightIds: List<String>) : java.io.Serializable

/** Szene aus der Hue-App; [group] ist die ID ihres Raums. */
data class HueScene(val id: String, val name: String, val group: String) : java.io.Serializable

data class HueState(
    val configured: Boolean = false,
    val lights: Map<String, HueLight> = emptyMap(),
    val rooms: List<HueRoom> = emptyList(),
    val scenes: List<HueScene> = emptyList(),
    val error: String? = null,
    val pairingHint: String? = null,
) : java.io.Serializable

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
        eventJob?.cancel(); runCatching { eventConn?.disconnect() }
        _state.value = _state.value.copy(configured = isConfigured())
        if (!isConfigured()) { _state.value = _state.value.copy(lights = emptyMap(), rooms = emptyList()); return }
        pollJob = scope.launch {
            var scenesAt = 0L
            while (isActive) {
                refresh()
                val now = System.currentTimeMillis()
                if (now - scenesAt > 10 * 60_000) { scenesAt = now; loadScenes() }
                // Meldet die Bridge Änderungen selbst, reicht seltenes Nachfragen als Absicherung
                delay(if (eventsLive) 30_000 else 5_000)
            }
        }
        eventJob = scope.launch {
            val changed = Channel<Unit>(Channel.CONFLATED)
            launch { for (x in changed) { delay(80); refresh() } }
            while (isActive) {
                val pause = try { listen { changed.trySend(Unit) }; 5_000L }
                    catch (e: java.io.FileNotFoundException) { 30 * 60_000L }   // alte runde Bridge ohne Ereigniskanal
                    catch (e: Exception) { Log.i("Hue", "Ereigniskanal: ${e.message}"); 15_000L }
                eventsLive = false
                delay(pause)
            }
        }
    }

    private var eventJob: Job? = null
    @Volatile private var eventConn: HttpURLConnection? = null
    @Volatile private var eventsLive = false

    /** Ereigniskanal der Bridge (v2): meldet jede Änderung sofort, auch vom Lichtschalter oder aus der Hue-App. */
    private fun listen(onChange: () -> Unit) {
        val c = URL("https://${prefs.hueIp}/eventstream/clip/v2").openConnection() as javax.net.ssl.HttpsURLConnection
        c.sslSocketFactory = trustAll.socketFactory
        c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        c.setRequestProperty("hue-application-key", prefs.hueUser)
        c.setRequestProperty("Accept", "text/event-stream")
        c.connectTimeout = 5_000; c.readTimeout = 10 * 60_000
        eventConn = c
        try {
            if (c.responseCode == 404) throw java.io.FileNotFoundException()
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            eventsLive = true
            Log.i("Hue", "Ereigniskanal offen")
            c.inputStream.bufferedReader().use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    // Bewegungsmelder und Temperaturen melden sich oft; nur Lampen und Steckdosen zählen
                    if (line.startsWith("data:") && "\"type\":\"light\"" in line) onChange()
                }
            }
        } finally { c.disconnect() }
    }

    private fun loadScenes() {
        runCatching {
            val j = JSONObject(http("GET", "${base()}/scenes", null))
            val scenes = j.keys().asSequence().mapNotNull { id ->
                val s = j.getJSONObject(id)
                val g = s.optString("group")
                if (s.optString("type") != "GroupScene" || g.isBlank()) null else HueScene(id, s.optString("name"), g)
            }.sortedBy { it.name }.toList()
            _state.update { it.copy(scenes = scenes) }
        }.onFailure { Log.w("Hue", "Szenen", it) }
    }

    /** Gerade geschaltete Lampen: kurz nicht von einer Abfrage überschreiben lassen, die noch den alten Stand hat. */
    private val held = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun hold(ids: Collection<String>) { val t = System.currentTimeMillis() + 1_500; ids.forEach { held[it] = t } }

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
            val now = System.currentTimeMillis()
            _state.update { s ->
                s.copy(configured = true, rooms = rooms, error = null, lights = lights.mapValues { (id, l) ->
                    val old = s.lights[id]
                    if (old != null && (held[id] ?: 0L) > now) l.copy(on = old.on, brightness = old.brightness) else l
                })
            }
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

    private fun lightState(id: String, body: JSONObject) = scope.launch { send(listOf(id), body) }

    /** Mehrere Lampen zusammen schalten (Raum, „Alle Lichter aus“). */
    fun setLights(ids: Collection<String>, on: Boolean, bri: Int? = null) = scope.launch {
        if (ids.isEmpty()) return@launch
        send(ids.toList(), JSONObject().put("on", on).also { b -> if (bri != null) b.put("bri", bri.coerceIn(1, 254)) })
    }

    /** Sofort anzeigen, dann senden; klappt es nicht, zurück auf den alten Stand und an der Kachel melden. */
    private suspend fun send(ids: List<String>, body: JSONObject) {
        val before = _state.value.lights.filterKeys { it in ids }
        hold(ids)
        _state.update { s -> s.copy(lights = s.lights.mapValues { (id, l) ->
            if (id !in ids) l else l.copy(on = body.optBoolean("on", l.on), brightness = if (l.dimmable) body.optInt("bri", l.brightness) else l.brightness)
        }) }
        var failed = 0
        // Entsprechen die Lampen genau einem Raum der Bridge, schaltet sie alle im selben Moment
        val room = if (ids.size > 1) _state.value.rooms.firstOrNull { it.id != "rest" && it.lightIds.toSet() == ids.toSet() } else null
        if (room != null) {
            try { put("${base()}/groups/${room.id}/action", body) } catch (e: Exception) { Log.w("Hue", "Raum schalten", e); failed = ids.size; ids.forEach { revert(it, before[it]) } }
        } else ids.forEach { id ->
            try { put("${base()}/lights/$id/state", body.takeIf { !it.has("bri") || before[id]?.dimmable != false } ?: JSONObject().put("on", body.optBoolean("on", true))) }
            catch (e: Exception) { Log.w("Hue", "Schalten", e); failed++; revert(id, before[id]) }
        }
        if (failed < ids.size) { hold(ids.filter { held.containsKey(it) }); refresh() }
    }

    private fun revert(id: String, old: HueLight?) {
        held.remove(id)
        if (old != null) _state.update { it.copy(lights = it.lights + (id to old)) }
        de.oettlin.smarthometv.SwitchFeedback.fail("hue:$id")
    }

    fun recallScene(scene: HueScene) = scope.launch {
        try { put("${base()}/groups/${scene.group}/action", JSONObject().put("scene", scene.id)); delay(400); refresh() }
        catch (e: Exception) { Log.w("Hue", "Szene", e); _state.update { it.copy(error = "Szene: ${e.message}") } }
    }

    /** Die Bridge antwortet auch bei Fehlern mit HTTP 200; der Fehler steht im Text. */
    private fun put(url: String, body: JSONObject) {
        val r = JSONArray(http("PUT", url, body.toString()))
        for (i in 0 until r.length()) r.getJSONObject(i).optJSONObject("error")?.let { throw java.io.IOException(it.optString("description")) }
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

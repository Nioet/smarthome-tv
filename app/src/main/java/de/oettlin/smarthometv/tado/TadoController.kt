package de.oettlin.smarthometv.tado

import android.content.Context
import android.os.PowerManager
import android.util.Log
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.Prefs
import de.oettlin.smarthometv.SwitchFeedback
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Ein Raum (tado X) bzw. eine Zone (V3). */
data class TadoRoom(
    val id: Int,
    val name: String,
    val temperature: Double? = null,
    val humidity: Double? = null,
    /** Zieltemperatur; null = Heizung aus. */
    val target: Double? = null,
    /** Heizleistung in Prozent, 0 = heizt gerade nicht. */
    val heating: Int = 0,
    /** Von Hand eingestellt statt nach Zeitplan. */
    val manual: Boolean = false,
    val openWindow: Boolean = false,
    val online: Boolean = true,
    /** Heizung, die sich hier einstellen lässt (Klimaanlage und Warmwasser werden nur gezeigt). */
    val editable: Boolean = true,
) : java.io.Serializable

/** Laufende Anmeldung: Code, den man am Handy bestätigt. */
data class TadoLogin(val userCode: String, val uri: String, val uriComplete: String) : java.io.Serializable

data class TadoState(
    val configured: Boolean = false,
    val loggedIn: Boolean = false,
    val login: TadoLogin? = null,
    val home: String? = null,
    val rooms: List<TadoRoom> = emptyList(),
    /** Übrige Abfragen für heute, wie Tado sie meldet. */
    val remaining: Int? = null,
    val updated: Long = 0,
    val error: String? = null,
) : java.io.Serializable

/**
 * tado° über die Cloud, für V3/V3+ (my.tado.com) und tado X (hops.tado.com).
 *  - Anmeldung: Geräte-Code (OAuth), Bestätigung am Handy. Das Refresh-Token gilt nur einmal: das neue immer sofort sichern.
 *  - Ohne Auto-Assist erlaubt tado nur 100 Anfragen am Tag. Darum: eine Abfrage holt alle Räume, bei wenig Vorrat alle
 *    30 Minuten und nur bei eingeschaltetem Fernseher. Jede Antwort nennt den Rest im Header "ratelimit".
 * https://support.tado.com/en/articles/8565472 und /12165739; tado X nach PyTado und tado_hijack.
 */
class TadoController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(fresh())
    val state: StateFlow<TadoState> = _state.asStateFlow()
    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private val tokenLock = Mutex()
    private var access: String? = null
    private var accessUntil = 0L
    private var zones: List<Triple<Int, String, String>>? = null   // V3: Name und Art, ändern sich kaum
    private var resetIn = 0L
    private var job: Job? = null
    private var loginJob: Job? = null
    private val pending = java.util.concurrent.ConcurrentHashMap<Int, Job>()
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)

    init { if (_state.value.loggedIn) start() }

    private fun fresh() = TadoState(configured = prefs.tadoEnabled, loggedIn = prefs.tadoEnabled && prefs.tadoRefresh.isNotBlank())

    fun applyEnabled() {
        val f = fresh()
        // Läuft schon: nicht neu starten, jede Abfrage zählt aufs Tageslimit
        if (f.configured == _state.value.configured && f.loggedIn == _state.value.loggedIn) return
        job?.cancel(); loginJob?.cancel()
        _state.value = f
        if (f.loggedIn) start()
    }

    /** Fernseher an oder App geöffnet: neu laden, wenn der Stand älter als zehn Minuten ist. */
    fun wake() {
        val s = _state.value
        if (s.loggedIn && System.currentTimeMillis() - s.updated > 10 * 60_000L && (s.remaining ?: 100) > RESERVE) wakeUp.trySend(Unit)
    }

    private fun start() {
        job?.cancel()
        job = scope.launch {
            var fails = 0
            while (isActive) {
                val wait = try {
                    if (screenOn() || _state.value.updated == 0L) load()
                    fails = 0
                    pause()
                } catch (e: LoggedOut) {
                    _state.update { it.copy(loggedIn = false, rooms = emptyList(), error = "Anmeldung abgelaufen, bitte neu anmelden") }
                    return@launch
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w(TAG, "Laden", e)
                    fails++
                    _state.update { it.copy(error = if (it.remaining == 0) "Tageslimit von tado erreicht" else e.message ?: "Keine Verbindung") }
                    if (_state.value.remaining == 0) resetIn.coerceIn(10 * 60_000L, 6 * 3_600_000L) else (60_000L shl fails.coerceAtMost(5))
                }
                withTimeoutOrNull(wait) { wakeUp.receive() }
            }
        }
    }

    private fun screenOn() = (App.instance.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    private fun pause(): Long {
        val left = _state.value.remaining ?: 100
        return when {
            left == 0 -> resetIn.coerceIn(10 * 60_000L, 6 * 3_600_000L)
            left > 1000 -> 5 * 60_000L
            left > RESERVE -> 30 * 60_000L
            else -> 90 * 60_000L   // den Rest fürs Einstellen aufheben
        }
    }

    // ------------------------------------------------------------ Anmeldung

    fun startLogin() {
        if (loginJob?.isActive == true) return
        loginJob = scope.launch {
            try {
                val r = form("$AUTH/device_authorize", "client_id" to CLIENT, "scope" to "offline_access")
                if (r.code != 200) throw IOException("Anmeldung nicht möglich (HTTP ${r.code})")
                val o = JSONObject(r.body)
                val uri = o.getString("verification_uri")
                _state.update { it.copy(login = TadoLogin(o.getString("user_code"), uri, o.optString("verification_uri_complete", uri)), error = null) }
                var interval = o.optLong("interval", 5)
                val end = System.currentTimeMillis() + o.optLong("expires_in", 300) * 1000
                while (isActive) {
                    delay(interval * 1000)
                    if (System.currentTimeMillis() > end) throw IOException("Der Code ist abgelaufen, bitte noch einmal starten")
                    val t = try { form("$AUTH/token", "client_id" to CLIENT, "device_code" to o.getString("device_code"),
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code") } catch (e: IOException) { continue }
                    if (t.code == 200) { keep(JSONObject(t.body)); break }
                    when (val err = runCatching { JSONObject(t.body).optString("error") }.getOrDefault("")) {
                        "authorization_pending" -> Unit
                        "slow_down" -> interval += 5
                        else -> throw IOException(if (err == "expired_token") "Der Code ist abgelaufen, bitte noch einmal starten" else "Anmeldung abgelehnt")
                    }
                }
                prefs.tadoHome = 0; zones = null
                _state.value = TadoState(configured = true, loggedIn = true)
                start()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Anmeldung", e)
                _state.update { it.copy(login = null, error = e.message) }
            }
        }
    }

    fun cancelLogin() { loginJob?.cancel(); _state.update { it.copy(login = null) } }

    fun logout() {
        job?.cancel(); access = null; accessUntil = 0; zones = null
        prefs.tadoRefresh = ""; prefs.tadoHome = 0
        _state.value = fresh()
    }

    private fun keep(t: JSONObject) {
        prefs.tadoRefresh = t.getString("refresh_token")
        access = t.getString("access_token")
        // tado nennt 10 Minuten Gültigkeit, egal was expires_in sagt
        accessUntil = System.currentTimeMillis() + minOf(t.optLong("expires_in", 600), 600L) * 1000 - 45_000
    }

    private suspend fun token(): String = tokenLock.withLock {
        access?.takeIf { System.currentTimeMillis() < accessUntil }?.let { return it }
        val refresh = prefs.tadoRefresh.ifBlank { throw LoggedOut() }
        val r = form("$AUTH/token", "client_id" to CLIENT, "grant_type" to "refresh_token", "refresh_token" to refresh)
        if (r.code == 400 || r.code == 401) { prefs.tadoRefresh = ""; throw LoggedOut() }
        if (r.code != 200) throw IOException("tado antwortet nicht (HTTP ${r.code})")
        keep(JSONObject(r.body))
        access!!
    }

    // ------------------------------------------------------------ Laden

    private suspend fun load() {
        if (prefs.tadoHome == 0L) {
            val home = JSONObject(call("GET", "$MY/me")).optJSONArray("homes")?.optJSONObject(0) ?: throw IOException("Kein Zuhause im tado-Konto")
            val id = home.getLong("id")
            prefs.tadoX = JSONObject(call("GET", "$MY/homes/$id")).optString("generation") == "LINE_X"
            prefs.tadoHome = id
            _state.update { it.copy(home = home.optString("name")) }
        }
        val rooms = if (prefs.tadoX) loadX() else loadV3()
        _state.update { s ->
            // Was gerade eingestellt und noch nicht gesendet ist, nicht überschreiben
            s.copy(rooms = rooms.map { r -> if (pending[r.id]?.isActive == true) s.rooms.firstOrNull { it.id == r.id } ?: r else r }, updated = System.currentTimeMillis(), error = null)
        }
    }

    private suspend fun loadX(): List<TadoRoom> {
        val a = JSONArray(call("GET", "$HOPS/homes/${prefs.tadoHome}/rooms"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val sensor = o.optJSONObject("sensorDataPoints")
            val set = o.optJSONObject("setting")
            TadoRoom(o.getInt("id"), o.optString("name"), sensor?.optJSONObject("insideTemperature").num("value"), sensor?.optJSONObject("humidity").num("percentage"),
                target = set?.takeIf { it.optString("power") == "ON" }?.optJSONObject("temperature").num("value"),
                heating = o.optJSONObject("heatingPower").num("percentage")?.toInt() ?: 0,
                manual = !o.isNull("manualControlTermination"), openWindow = !o.isNull("openWindow"),
                online = o.optJSONObject("connection")?.optString("state") != "DISCONNECTED")
        }
    }

    private suspend fun loadV3(): List<TadoRoom> {
        val home = "$MY/homes/${prefs.tadoHome}"
        val list = zones ?: JSONArray(call("GET", "$home/zones")).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { Triple(it.getInt("id"), it.optString("name"), it.optString("type")) }
        }.also { zones = it }
        val states = JSONObject(call("GET", "$home/zoneStates")).getJSONObject("zoneStates")
        return list.filter { it.third != "HOT_WATER" }.mapNotNull { (id, name, type) ->
            val o = states.optJSONObject("$id") ?: return@mapNotNull null
            val sensor = o.optJSONObject("sensorDataPoints")
            val set = o.optJSONObject("setting")
            TadoRoom(id, name, sensor?.optJSONObject("insideTemperature").num("celsius"), sensor?.optJSONObject("humidity").num("percentage"),
                target = set?.takeIf { it.optString("power") == "ON" }?.optJSONObject("temperature").num("celsius"),
                heating = o.optJSONObject("activityDataPoints")?.optJSONObject("heatingPower").num("percentage")?.toInt() ?: 0,
                manual = !o.isNull("overlay"), openWindow = !o.isNull("openWindow"),
                online = o.optJSONObject("link")?.optString("state") != "OFFLINE", editable = type == "HEATING")
        }
    }

    // ------------------------------------------------------------ Einstellen

    /** Zieltemperatur bis zum nächsten Wechsel im Zeitplan; null = Heizung aus. Mehrere Schritte kurz nacheinander sind eine Anfrage. */
    fun setTarget(room: TadoRoom, target: Double?) = change(room, { it.copy(target = target, manual = true) }) { id ->
        val power = if (target == null) "OFF" else "ON"
        if (prefs.tadoX) call("POST", "$HOPS/homes/${prefs.tadoHome}/rooms/$id/manualControl", JSONObject()
            .put("setting", JSONObject().put("power", power).put("temperature", target?.let { JSONObject().put("value", it) }))
            .put("termination", JSONObject().put("type", "NEXT_TIME_BLOCK")))
        else call("PUT", "$MY/homes/${prefs.tadoHome}/zones/$id/overlay", JSONObject()
            .put("setting", JSONObject().put("type", "HEATING").put("power", power).put("temperature", target?.let { JSONObject().put("celsius", it) }))
            .put("termination", JSONObject().put("typeSkillBasedApp", "NEXT_TIME_BLOCK")))
    }

    /** Zurück zum Zeitplan. */
    fun resume(room: TadoRoom) = change(room, { it.copy(manual = false) }) { id ->
        if (prefs.tadoX) call("DELETE", "$HOPS/homes/${prefs.tadoHome}/rooms/$id/manualControl")
        else call("DELETE", "$MY/homes/${prefs.tadoHome}/zones/$id/overlay")
        delay(1500)
        pending.remove(id)
        load()   // die Zieltemperatur des Zeitplans kennt nur tado
    }

    private fun change(room: TadoRoom, show: (TadoRoom) -> TadoRoom, send: suspend (Int) -> Unit) {
        pending[room.id]?.cancel()
        _state.update { s -> s.copy(rooms = s.rooms.map { if (it.id == room.id) show(it) else it }) }
        pending[room.id] = scope.launch {
            delay(1200)
            try { send(room.id) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Einstellen", e)
                SwitchFeedback.fail("tado:${room.id}")
                _state.update { s -> s.copy(error = e.message, rooms = s.rooms.map { if (it.id == room.id) room else it }) }
            }
        }
    }

    // ------------------------------------------------------------ HTTP

    private class LoggedOut : IOException("Nicht angemeldet")
    private class Reply(val code: Int, val body: String)

    private fun form(url: String, vararg fields: Pair<String, String>): Reply {
        val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return http.newCall(Request.Builder().url(url).post(body).build()).execute().use { Reply(it.code, it.body?.string() ?: "") }
    }

    private suspend fun call(method: String, url: String, json: JSONObject? = null): String {
        for (attempt in 0..1) {
            val req = Request.Builder().url(url).header("Authorization", "Bearer ${token()}")
                .method(method, json?.toString()?.toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { r ->
                r.header("ratelimit")?.let { h ->
                    Regex("r=(\\d+)").find(h)?.let { m -> _state.update { it.copy(remaining = m.groupValues[1].toInt()) } }
                    Regex("t=(\\d+)").find(h)?.let { m -> resetIn = m.groupValues[1].toLong() * 1000 }
                }
                val text = r.body?.string() ?: ""
                if (r.isSuccessful) return text
                if (r.code == 429) { _state.update { it.copy(remaining = 0) }; throw IOException("Tageslimit von tado erreicht") }
                if (r.code == 401 && attempt == 0) accessUntil = 0
                else throw IOException("tado meldet Fehler ${r.code}")
            }
        }
        throw IOException("tado nimmt die Anmeldung nicht an")
    }

    private fun JSONObject?.num(key: String): Double? = this?.optDouble(key)?.takeUnless { it.isNaN() }

    private companion object {
        const val TAG = "Tado"
        const val AUTH = "https://login.tado.com/oauth2"
        const val MY = "https://my.tado.com/api/v2"
        const val HOPS = "https://hops.tado.com"
        /** Öffentliche Kennung, die tado für den Geräte-Code vorgibt. */
        const val CLIENT = "1bb50063-6b0c-4d11-bd99-387f4a91cc46"
        const val RESERVE = 25
    }
}

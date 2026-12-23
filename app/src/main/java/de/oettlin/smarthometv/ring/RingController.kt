package de.oettlin.smarthometv.ring

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.util.Log
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.Prefs
import de.oettlin.smarthometv.SwitchFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Türklingel/Kamera oder Gegensprechanlage (Ring Intercom). */
data class RingDevice(
    val id: Long, val name: String, val kind: String, val location: String,
    val battery: Int?, val online: Boolean, val ringEdge: Boolean = false,
) : java.io.Serializable {
    /** Gegensprechanlage: kann die Haustür öffnen. */
    val intercom get() = kind.startsWith("intercom_handset")
    /** Nur die Gegensprechanlage ohne Video (intercom_handset_audio) hat kein Bild. */
    val camera get() = kind != "intercom_handset_audio"
    /** Gegensprechanlagen liefern das Fernsehformat 720×576, gezeigt als 4:3. */
    val aspect get() = if (intercom) 4 / 3f else 16 / 9f
}

data class RingPlace(val id: String, val name: String) : java.io.Serializable

data class RingState(
    val configured: Boolean = false, val loggedIn: Boolean = false, val busy: Boolean = false,
    val places: List<RingPlace> = emptyList(), val devices: List<RingDevice> = emptyList(), val loaded: Boolean = false,
    /** Klingelt Ring auf diesem Fernseher? null = noch nicht angemeldet. */
    val push: Boolean? = null,
    val dings: Map<Long, Long> = emptyMap(), val error: String? = null,
) : java.io.Serializable

/**
 * Ring über die Schnittstelle der Ring-App (inoffiziell, wie ring-client-api). Angemeldet wird auf Rings
 * eigener Seite im Browser ([RingWebLogin]); gespeichert wird nur das Refresh-Token, das sich bei jeder Benutzung ändert.
 */
class RingController(private val app: App, private val prefs: Prefs, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(RingState())
    val state: StateFlow<RingState> = _state.asStateFlow()
    private var job: Job? = null
    @Volatile private var visible = false
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    @Volatile private var access: String? = null
    @Volatile private var accessUntil = 0L
    private var sessionAt = 0L
    @Volatile private var blocked = false
    private val subscribed = HashSet<Long>()

    fun setVisible(v: Boolean) { if (visible != v) { visible = v; if (v) applyEnabled() } }

    @Synchronized fun applyEnabled() {
        job?.cancel(); job = null
        if (!prefs.ringEnabled) { _state.value = RingState(); access = null; return }
        val on = prefs.ringRefresh.isNotBlank()
        _state.update { it.copy(configured = true, loggedIn = on, places = if (on) it.places else emptyList(), devices = if (on) it.devices else emptyList(), loaded = on && it.loaded) }
        if (on) job = scope.launch {
            while (isActive) {
                val ok = load()
                // Gesperrt: nicht weiter anklopfen, das verlängert eine Sperre nur
                delay(if (blocked) 30 * 60_000 else if (!ok) 60_000 else if (visible) 5 * 60_000 else 30 * 60_000)
            }
        }
    }

    // ------------------------------------------------------------ Anmeldung

    fun webLogin(done: () -> Unit) = RingWebLogin(hardwareId()) { l, code -> finishLogin(l, code); done() }

    /** Einmaligen Code von Rings Anmeldeseite gegen die Zugangstokens tauschen. */
    private fun finishLogin(login: RingWebLogin, code: String) {
        _state.update { it.copy(busy = true, error = null) }
        scope.launch {
            runCatching {
                val form = okhttp3.FormBody.Builder().add("client_id", RingWebLogin.CLIENT).add("grant_type", "authorization_code").add("code", code)
                    .add("code_verifier", login.verifier).add("redirect_uri", RingWebLogin.REDIRECT).build()
                exchange(form)
            }.onSuccess { (status, body) ->
                val refresh = body.optString("refresh_token")
                if (status in 200..299 && refresh.isNotBlank()) {
                    accept(body, refresh)
                    _state.update { it.copy(busy = false, error = null) }
                    applyEnabled()
                } else { Log.w(TAG, "Anmelden: Fehler $status"); _state.update { it.copy(busy = false, error = if (body.optString("error") == "invalid_grant") "Der Code war abgelaufen, bitte noch einmal" else if (status == 406) refused().message else "Ring meldet Fehler $status bei der Anmeldung") } }
            }.onFailure { e -> Log.w(TAG, "Anmelden: ${e.javaClass.simpleName}"); _state.update { it.copy(busy = false, error = "Ring ist nicht erreichbar") } }
        }
    }

    fun clearError() { _state.update { it.copy(error = null) } }

    fun logout() {
        job?.cancel()
        prefs.ringRefresh = ""; prefs.ringPlace = ""
        access = null; accessUntil = 0; sessionAt = 0; subscribed.clear()
        _state.value = RingState(configured = prefs.ringEnabled)
        scope.launch { RingPush.forget(app) }
    }

    fun choosePlace(id: String) { prefs.ringPlace = id; _state.update { it.copy(devices = emptyList(), loaded = false) }; applyEnabled() }

    fun retry() { _state.update { it.copy(error = null) }; applyEnabled() }

    /** 406 kommt vom Schutzfilter vor Ring, fast immer wegen einer VPN-Adresse. */
    private fun refused(): IOException {
        blocked = true
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val vpn = cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
        Log.w(TAG, "406, VPN: $vpn")
        return IOException(if (vpn) "Ring lehnt VPN-Verbindungen ab. Nimm Smarthome TV in deiner VPN-App vom VPN aus." else "Ring lehnt die Verbindung gerade ab (406), später noch einmal versuchen")
    }

    private fun hardwareId(): String = prefs.ringHardware.ifBlank { UUID.randomUUID().toString().also { prefs.ringHardware = it } }

    private fun exchange(body: okhttp3.RequestBody): Pair<Int, JSONObject> {
        val req = Request.Builder().url("https://oauth.ring.com/oauth/token").post(body).header("Accept", "application/json")
            .header("hardware_id", hardwareId()).header("User-Agent", AGENT).build()
        return http.newCall(req).execute().use { r -> r.code to (runCatching { JSONObject(r.body?.string() ?: "") }.getOrNull() ?: JSONObject()) }
    }

    private fun accept(body: JSONObject, refresh: String) {
        prefs.ringRefresh = refresh   // zuerst sichern: das alte Token gilt ab jetzt nicht mehr lange
        access = body.optString("access_token")
        accessUntil = System.currentTimeMillis() + (body.optLong("expires_in", 3600) - 60) * 1000
    }

    private suspend fun token(): String = lock.withLock {
        access?.takeIf { it.isNotBlank() && System.currentTimeMillis() < accessUntil }?.let { return it }
        val old = prefs.ringRefresh.ifBlank { throw IOException("Nicht bei Ring angemeldet") }
        val (status, body) = exchange(okhttp3.FormBody.Builder().add("client_id", RingWebLogin.CLIENT).add("scope", "client").add("grant_type", "refresh_token").add("refresh_token", old).build())
        val refresh = body.optString("refresh_token")
        if (status in 200..299 && refresh.isNotBlank()) { accept(body, refresh); return access!! }
        if (status in 400..401 && body.optString("error") == "invalid_grant") {
            prefs.ringRefresh = ""
            _state.update { it.copy(loggedIn = false, loaded = false, devices = emptyList()) }
            throw IOException("Ring hat den Fernseher abgemeldet, bitte neu anmelden")
        }
        throw if (status == 406) refused() else IOException("Ring meldet Fehler $status bei der Anmeldung")
    }

    // ------------------------------------------------------------ HTTP

    private suspend fun send(method: String, url: String, json: JSONObject? = null, accept: String = "application/json"): ByteArray {
        for (attempt in 0..1) {
            val body = json?.toString()?.toRequestBody(JSON) ?: if (method == "GET") null else ByteArray(0).toRequestBody(null)
            val req = Request.Builder().url(url).method(method, body).header("Authorization", "Bearer ${token()}")
                .header("hardware_id", hardwareId()).header("User-Agent", AGENT).header("Accept", accept).build()
            http.newCall(req).execute().use { r ->
                if (r.isSuccessful) return r.body?.bytes() ?: ByteArray(0)
                if (r.code == 401 && attempt == 0) accessUntil = 0
                else {
                    val why = runCatching { r.peekBody(400).string() }.getOrDefault("").replace(Regex("\\s+"), " ")
                    Log.w(TAG, "$method ${req.url.encodedPath.replace(Regex("[0-9]{4,}"), "#")}: ${r.code} ${r.header("Content-Type") ?: ""} ${r.header("Server") ?: ""} $why")
                    if (r.code == 404) sessionAt = 0   // Ring kennt die Sitzung nicht mehr: beim nächsten Laden neu
                    if (r.code == 406) throw refused()
                    throw IOException(if (r.code == 429) "Zu viele Anfragen an Ring" else "Ring meldet Fehler ${r.code}")
                }
            }
        }
        throw IOException("Ring nimmt die Anmeldung nicht an")
    }

    private suspend fun json(url: String) = JSONObject(String(send("GET", url)))

    private fun metadata() = JSONObject().put("api_version", 11).put("device_model", "Smarthome TV")

    /** Alle 12 Stunden erneuern, sonst stellt Ring außerhalb der USA die Push-Nachrichten ein. */
    private suspend fun session() {
        if (System.currentTimeMillis() - sessionAt < 12 * 3_600_000L) return
        send("POST", "${API}session", JSONObject().put("device", JSONObject().put("hardware_id", hardwareId()).put("metadata", metadata()).put("os", "android")))
        sessionAt = System.currentTimeMillis()
        subscribed.clear()
        registerPush()
    }

    private suspend fun registerPush() {
        val ok = runCatching {
            val token = RingPush.token(app)
            send("PATCH", "${API}device", JSONObject().put("device", JSONObject().put("os", "android").put("push_notification_token", token)
                .put("metadata", metadata().put("pn_dict_version", "2.0.0").put("pn_service", "fcm"))))
        }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Push: ${it.message}") }.isSuccess
        _state.update { it.copy(push = ok) }
    }

    /** Google hat die Push-Adresse geändert: Ring die neue nennen. */
    fun pushChanged() { if (prefs.ringEnabled && prefs.ringRefresh.isNotBlank() && sessionAt > 0) scope.launch { registerPush() } }

    private suspend fun load(): Boolean = try {
        blocked = false
        // Ohne Sitzung fehlt höchstens das Klingeln; Geräte und Livebild sollen trotzdem gehen
        runCatching { session() }.onFailure { if (it is CancellationException || blocked || prefs.ringRefresh.isBlank()) throw it; _state.update { s -> s.copy(push = false) } }
        val places = json("${DEVICES}locations").optJSONArray("user_locations").objects().map { RingPlace(it.optString("location_id"), it.optString("name").ifBlank { "Zuhause" }) }
        // Bei mehreren Standorten nie raten: sonst klingelt die falsche Tür
        if (places.size == 1 && prefs.ringPlace != places[0].id) prefs.ringPlace = places[0].id
        val place = prefs.ringPlace.takeIf { p -> places.any { it.id == p } }
        val list = if (place == null) emptyList() else parseDevices(json("${API}ring_devices")).filter { it.location == place }
        list.filter { it.id !in subscribed }.forEach { d ->
            runCatching { send("POST", "${API}doorbots/${d.id}/subscribe") }.onSuccess { subscribed += d.id }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Klingeln abonnieren: ${it.message}") }
        }
        _state.update { it.copy(places = places, devices = list, loaded = true, error = null) }
        true
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Laden: ${e.message}")
        _state.update { it.copy(error = e.message ?: "Ring ist nicht erreichbar") }
        false
    }

    // ------------------------------------------------------------ Klingeln

    /** Push-Nachricht von Ring. Jedes Feld ist für sich ein JSON-Text. */
    fun onPush(fields: Map<String, String>, sentAt: Long) {
        if (!prefs.ringEnabled) return
        val ding = parseDing(fields) ?: run { Log.i(TAG, "Push ohne Klingeln: ${describe(fields)}"); return }
        // Nach dem Einschalten des Fernsehers liefert Google Verpasstes nach
        if (sentAt > 0 && System.currentTimeMillis() - sentAt > 60_000) { Log.i(TAG, "Altes Klingeln übersprungen"); return }
        val place = prefs.ringPlace
        // Die Geräteliste enthält nur den gewählten Standort: Ist das Gerät darin, zählt die Standortangabe der Nachricht nicht
        val known = _state.value.devices.firstOrNull { it.id == ding.id }
        if (known == null && (place.isBlank() || ding.place.isNotBlank() && ding.place != place)) { Log.i(TAG, "Klingeln übersprungen: anderer Standort (gewählt: ${place.isNotBlank()}, Geräte geladen: ${_state.value.devices.size})"); return }
        val dev = known
            ?: RingDevice(ding.id, ding.name.ifBlank { "Haustür" }, ding.kind, place, null, true)
        val now = System.currentTimeMillis()
        if (now - (_state.value.dings[dev.id] ?: 0) < 5_000) return   // doppelt zugestellt
        _state.update { it.copy(dings = it.dings + (dev.id to now)) }
        Log.i(TAG, "Es klingelt")
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) RingOverlay.show(app, dev, ding.snapshot) else Log.i(TAG, "Fernseher ist aus, keine Meldung")
    }

    data class Ding(val id: Long, val name: String, val kind: String, val place: String, val snapshot: String?)

    // ------------------------------------------------------------ Bild, Livebild, Tür

    /** Standbild. Mit [uuid] das zum Klingeln, sonst ein frisches (bei Akku-Klingeln dauert das einige Sekunden). */
    suspend fun snapshot(d: RingDevice, uuid: String? = null): Bitmap? = runCatching {
        val bytes = if (uuid != null) send("GET", "${API}snapshots/uuid?uuid=$uuid", accept = "image/jpeg")
            else send("GET", "https://app-snaps.ring.com/snapshots/next/${d.id}?extras=force", accept = "image/jpeg")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.onFailure { if (it is CancellationException) throw it; Log.i(TAG, "Standbild: ${it.message}") }.getOrNull()

    /** Einmal-Schlüssel für das Livebild. */
    suspend fun ticket(): String = JSONObject(String(send("POST", "https://prd-api-us.prd.rings.solutions/api/v1/clap/ticket/request/signalsocket"))).getString("ticket")

    /** Haustür an der Gegensprechanlage öffnen. Die Oberfläche fragt vorher nach dem PIN. */
    fun openDoor(d: RingDevice, done: (Boolean) -> Unit) {
        if (!d.intercom) return
        scope.launch {
            val ok = runCatching {
                val rpc = JSONObject().put("jsonrpc", "2.0").put("method", "unlock_door").put("params", JSONObject().put("door_id", 0).put("user_id", 0))
                send("PUT", "https://api.ring.com/commands/v1/devices/${d.id}/device_rpc", JSONObject().put("command_name", "device_rpc").put("request", rpc))
            }.onFailure { e -> Log.w(TAG, "Tür: ${e.message}"); SwitchFeedback.fail("ring:${d.id}"); _state.update { it.copy(error = e.message) } }.isSuccess
            done(ok)
        }
    }

    companion object {
        const val TAG = "Ring"
        const val AGENT = "SmarthomeTV"
        private const val API = "https://api.ring.com/clients_api/"
        private const val DEVICES = "https://api.ring.com/devices/v1/"
        private val JSON = "application/json".toMediaType()

        private fun JSONArray?.objects() = this?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

        fun parseDevices(o: JSONObject): List<RingDevice> = listOf("doorbots", "authorized_doorbots", "stickup_cams", "other").flatMap { o.optJSONArray(it).objects() }
            .filter { it.optString("kind").let { k -> k.startsWith("intercom_handset") || k != "third_party_gdo" && it.has("settings") } }
            .map { d ->
                val levels = listOf("battery_life", "battery_life_2").mapNotNull { d.opt(it)?.toString()?.toDoubleOrNull()?.toInt() }
                RingDevice(d.getLong("id"), d.optString("description").ifBlank { "Ring" }, d.optString("kind"), d.optString("location_id"), levels.minOrNull(),
                    d.optJSONObject("alerts")?.optString("connection") != "offline",
                    d.optJSONObject("settings")?.optJSONObject("sheila_settings")?.optBoolean("local_storage_enabled") == true)
            }.distinctBy { it.id }

        private fun part(fields: Map<String, String>, k: String) = fields[k]?.let { runCatching { JSONObject(it) }.getOrNull() }

        /** Klingeln, auch wenn Ring die Art etwas anders benennt. Bewegung und „Tür geöffnet“ zählen nicht. */
        private fun isDing(category: String, subtype: String): Boolean {
            val c = category.lowercase()
            if ("motion" in c || "unlock" in c) return false
            return c.startsWith("com.ring.pn.live-event.") && ("ding" in c || "intercom" in c) || subtype.lowercase() in setOf("ding", "button_press", "intercom_ding")
        }

        fun parseDing(fields: Map<String, String>): Ding? {
            val data = part(fields, "data") ?: return null
            val subtype = data.optJSONObject("event")?.optJSONObject("ding")?.optString("subtype").orEmpty()
            if (!isDing(part(fields, "android_config")?.optString("category").orEmpty(), subtype)) return null
            val dev = data.optJSONObject("device") ?: return null
            val shot = part(fields, "img")?.optString("snapshot_uuid")?.substringBefore(':')?.takeIf { u -> u.any { it != '0' && it != '-' } && u.all { it.isLetterOrDigit() || it == '-' } }
            return Ding(dev.optLong("id"), dev.optString("name"), dev.optString("kind"), data.optJSONObject("location")?.optString("id") ?: "", shot)
        }

        /** Aufbau einer Nachricht fürs Protokoll: nur Art und Feldnamen, keine Inhalte. */
        fun describe(fields: Map<String, String>): String {
            val data = part(fields, "data")
            val art = part(fields, "android_config")?.optString("category")?.takeIf { it.startsWith("com.ring.") }
                ?: data?.optJSONObject("gcmData")?.optString("action")?.takeIf { it.startsWith("com.ring.") }
            return "Art ${art ?: "unbekannt"}, Unterart ${data?.optJSONObject("event")?.optJSONObject("ding")?.optString("subtype").orEmpty().ifBlank { "keine" }}, " +
                "Felder ${fields.keys.sorted()}, data ${data?.keys()?.asSequence()?.sorted()?.toList() ?: "kein JSON"}"
        }
    }
}

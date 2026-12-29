package de.oettlin.smarthometv.bambu

import android.util.Base64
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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Ein Bambu-Drucker mit dem zuletzt gemeldeten Zustand. */
data class BambuPrinter(
    val serial: String,
    val name: String,
    val model: String,
    val online: Boolean,
    val accessCode: String,
    val gcodeState: String? = null,
    val percent: Int? = null,
    val remainingMin: Int? = null,
    val file: String? = null,
    val layer: Int? = null,
    val totalLayers: Int? = null,
    val nozzle: Double? = null,
    val nozzleTarget: Double? = null,
    val nozzle2: Double? = null,
    val bed: Double? = null,
    val bedTarget: Double? = null,
    val chamber: Double? = null,
    val light: Boolean? = null,
    val printError: Int = 0,
    val hms: Int = 0,
    val rtspUrl: String? = null,
    /** Kameras fürs Livebild und die gerade gezeigte (4 = Hauptkamera, 5 = von oben). Der Drucker sendet immer nur eine. */
    val cameras: List<Int> = emptyList(),
    val camera: Int? = null,
    val ip: String? = null,
    val updated: Long = 0,
) : java.io.Serializable {
    val printing get() = gcodeState in setOf("RUNNING", "PREPARE", "SLICING", "INIT")
    val paused get() = gcodeState == "PAUSE"
    val active get() = printing || paused
    val finished get() = gcodeState == "FINISH"
    val failed get() = gcodeState == "FAILED" || printError != 0
    /** Die nächste Kamera zum Umschalten; null, wenn der Drucker nur eine hat. */
    val nextCamera get() = cameras.takeIf { it.size > 1 }?.let { it[(it.indexOf(camera) + 1) % it.size] }
    /** A1/P1 senden JPEG-Bilder über Port 6000, X1/P2S/H2 RTSPS über Port 322. */
    val jpegCamera get() = model.uppercase().let { it.startsWith("A1") || it.startsWith("P1") }
}

data class BambuState(
    val configured: Boolean = false,
    val loggedIn: Boolean = false,
    val needsCode: Boolean = false,
    val needsTfa: Boolean = false,
    val busy: Boolean = false,
    val connected: Boolean = false,
    val printers: List<BambuPrinter> = emptyList(),
    val message: String? = null,
    val error: String? = null,
) : java.io.Serializable

fun bambuCameraName(id: Int?): String = when (id) { 4 -> "Hauptkamera"; 5 -> "Kamera oben"; else -> "Kamera ${id ?: ""}".trim() }

fun bambuStateName(p: BambuPrinter): String = when {
    !p.online && p.gcodeState == null -> "Offline"
    else -> when (p.gcodeState) {
        null -> if (p.online) "Verbinde …" else "Offline"
        "IDLE" -> "Bereit"
        "PREPARE", "INIT", "SLICING" -> "Bereitet vor"
        "RUNNING" -> "Druckt"
        "PAUSE" -> "Pausiert"
        "FINISH" -> "Fertig"
        "FAILED" -> "Fehlgeschlagen"
        "OFFLINE" -> "Offline"
        else -> p.gcodeState.lowercase().replaceFirstChar { it.uppercase() }
    }
}

/** Restzeit als Stunden:Minuten, z. B. 1:05 oder 0:45. */
fun bambuRemaining(min: Int?): String? = min?.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60, it % 60) }

/**
 * Bambu Lab über die Bambu-Cloud (Konto wie in Bambu Handy/Studio, nachgebaut nach OpenBambuAPI und ha-bambulab):
 *  - Anmeldung mit E-Mail und Passwort, bei Bedarf mit Code aus der E-Mail oder Zwei-Faktor-Code; das Token gilt etwa 3 Monate.
 *  - Druckerliste mit Zugangscode, Zustand live über den Cloud-MQTT (device/<Seriennummer>/report).
 *  - Steht der Drucker im selben Netz (IP aus seinen Meldungen), laufen Kamera und notfalls Befehle direkt über das Heimnetz.
 * Das Passwort wird nicht gespeichert, nur das Token.
 */
class BambuController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(fresh())
    val state: StateFlow<BambuState> = _state.asStateFlow()
    private var job: Job? = null
    @Volatile private var mqtt: MiniMqtt? = null
    private val merged = HashMap<String, JSONObject>()
    /** Für den Selbsttest: Teil der letzten Meldung (ohne Zugangsdaten). */
    fun debugReport(serial: String, key: String): String? = merged[serial]?.opt(key)?.toString()
    fun debugKeys(serial: String): String = merged[serial]?.keys()?.asSequence()?.sorted()?.joinToString(",") ?: ""
    private var tfaKey = ""
    private var seq = 1000

    init { if (enabled() && prefs.bambuToken.isNotBlank()) start() }

    private fun enabled() = prefs.bambuEnabled
    private fun fresh() = BambuState(configured = enabled(), loggedIn = prefs.bambuToken.isNotBlank())
    private fun update(f: (BambuState) -> BambuState) { _state.value = f(_state.value) }

    fun applyEnabled() {
        stop()
        _state.value = fresh()
        if (enabled() && prefs.bambuToken.isNotBlank()) start()
    }

    private fun stop() { job?.cancel(); job = null; mqtt?.close(); mqtt = null }

    private val api get() = if (prefs.bambuChina) "https://api.bambulab.cn" else "https://api.bambulab.com"
    private val web get() = if (prefs.bambuChina) "https://bambulab.cn" else "https://bambulab.com"
    private val mqttHost get() = if (prefs.bambuChina) "cn.mqtt.bambulab.com" else "us.mqtt.bambulab.com"

    // ---------------------------------------------------------------- Anmeldung

    fun login(password: String) = scope.launch {
        update { it.copy(busy = true, error = null) }
        try {
            val r = post("$api/v1/user-service/user/login", JSONObject().put("account", prefs.bambuEmail).put("password", password))
            handleLogin(r)
        } catch (e: Exception) {
            update { it.copy(error = "Anmelden: ${e.message}") }
        } finally { update { it.copy(busy = false) } }
    }

    private fun handleLogin(r: JSONObject) {
        val token = r.optString("accessToken")
        when {
            token.isNotBlank() -> { saveToken(token); return }
            r.optString("loginType") == "verifyCode" -> { sendCode(); update { it.copy(needsCode = true, needsTfa = false, error = null) } }
            r.optString("loginType") == "tfa" -> { tfaKey = r.optString("tfaKey"); update { it.copy(needsTfa = true, needsCode = false, error = null) } }
            else -> throw IOException(r.optString("message").ifBlank { "keine Anmeldung erhalten" })
        }
    }

    fun requestCode() = scope.launch {
        update { it.copy(busy = true, error = null) }
        try { sendCode(); update { it.copy(needsCode = true) } } catch (e: Exception) { update { it.copy(error = "Code anfordern: ${e.message}") } }
        finally { update { it.copy(busy = false) } }
    }

    private fun sendCode() {
        post("$api/v1/user-service/user/sendemail/code", JSONObject().put("email", prefs.bambuEmail).put("type", "codeLogin"))
    }

    fun loginWithCode(code: String) = scope.launch {
        update { it.copy(busy = true, error = null) }
        try {
            val r = post("$api/v1/user-service/user/login", JSONObject().put("account", prefs.bambuEmail).put("code", code.trim()))
            handleLogin(r)
        } catch (e: HttpError) {
            val c = runCatching { JSONObject(e.body).optInt("code") }.getOrDefault(0)
            update { it.copy(error = when (c) { 1 -> "Code abgelaufen, bitte neu anfordern"; 2 -> "Code falsch"; else -> "Anmelden: ${e.message}" }) }
        } catch (e: Exception) {
            update { it.copy(error = "Anmelden: ${e.message}") }
        } finally { update { it.copy(busy = false) } }
    }

    fun loginWithTfa(code: String) = scope.launch {
        update { it.copy(busy = true, error = null) }
        try {
            // Zwei-Faktor läuft über die Webseite: erst ein CSRF-Cookie holen, das neue Token kommt als Cookie zurück
            val c1 = URL("$web/api/csrf").openConnection() as HttpURLConnection
            headers(c1)
            c1.responseCode
            val csrf = cookie(c1, "bbl_csrf_token") ?: throw IOException("kein CSRF-Cookie")
            val c2 = URL("$web/api/sign-in/tfa").openConnection() as HttpURLConnection
            c2.requestMethod = "POST"; c2.doOutput = true
            headers(c2)
            c2.setRequestProperty("x-bbl-csrf-token", csrf)
            c2.setRequestProperty("Cookie", "bbl_csrf_token=$csrf")
            c2.outputStream.use { it.write(JSONObject().put("tfaKey", tfaKey).put("tfaCode", code.trim()).toString().toByteArray()) }
            if (c2.responseCode !in 200..299) throw IOException(if (c2.responseCode == 400) "Code falsch" else "HTTP ${c2.responseCode}")
            val token = cookie(c2, "token") ?: throw IOException("kein Token erhalten")
            saveToken(token)
        } catch (e: Exception) {
            update { it.copy(error = "Zwei-Faktor: ${e.message}") }
        } finally { update { it.copy(busy = false) } }
    }

    private fun cookie(c: HttpURLConnection, name: String): String? =
        c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten()
            .firstOrNull { it.startsWith("$name=") }?.substringAfter("=")?.substringBefore(";")?.takeIf { it.isNotBlank() }

    private fun saveToken(token: String) {
        prefs.bambuToken = token
        prefs.bambuUid = ""
        update { it.copy(loggedIn = true, needsCode = false, needsTfa = false, error = null) }
        stop(); start()
    }

    fun logout() {
        stop()
        prefs.bambuToken = ""; prefs.bambuUid = ""
        merged.clear()
        _state.value = fresh()
    }

    fun refreshNow() = scope.launch {
        runCatching { loadDevices() }.onFailure { e -> update { it.copy(error = e.message) } }
        state.value.printers.forEach { requestPush(it.serial) }
    }

    // ---------------------------------------------------------------- Laufender Betrieb

    private fun start() {
        job = scope.launch {
            var backoff = 10_000L
            var lastDevices = 0L
            while (isActive) {
                try {
                    if (System.currentTimeMillis() - lastDevices > 30 * 60_000L || state.value.printers.isEmpty()) {
                        loadDevices(); lastDevices = System.currentTimeMillis()
                    }
                    runMqtt()
                    backoff = 10_000L
                } catch (e: AuthError) {
                    Log.w(TAG, "Anmeldung abgelaufen", e)
                    prefs.bambuToken = ""
                    update { it.copy(loggedIn = false, connected = false, error = "Anmeldung abgelaufen, bitte neu anmelden") }
                    return@launch
                } catch (e: Exception) {
                    if (!isActive) return@launch
                    Log.w(TAG, "Bambu", e)
                    update { it.copy(connected = false, error = e.message) }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(10 * 60_000L)
            }
        }
    }

    private fun loadDevices() {
        val r = get("$api/v1/iot-service/api/user/bind")
        val arr = r.optJSONArray("devices") ?: JSONArray()
        val ips = knownIps()
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }.map { d ->
            val serial = d.getString("dev_id")
            val old = state.value.printers.firstOrNull { it.serial == serial }
            (old ?: BambuPrinter(serial, "", "", false, "")).copy(
                name = d.optString("name").ifBlank { serial },
                model = d.optString("dev_product_name").ifBlank { d.optString("dev_model_name") },
                online = d.optBoolean("online"),
                accessCode = d.optString("dev_access_code").trim(),
                ip = old?.ip ?: ips[serial],
            )
        }
        update { it.copy(printers = list, error = null) }
    }

    private fun uid(): String {
        prefs.bambuUid.takeIf { it.isNotBlank() }?.let { return it }
        val token = prefs.bambuToken
        val fromJwt = runCatching {
            val part = token.split('.')[1]
            val json = String(Base64.decode(part, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
            JSONObject(json).optString("username").removePrefix("u_")
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val uid = fromJwt ?: get("$api/v1/design-user-service/my/preference").optString("uid").takeIf { it.isNotBlank() }
            ?: throw IOException("Benutzerkennung fehlt")
        prefs.bambuUid = uid
        return uid
    }

    private fun runMqtt() {
        val printers = state.value.printers
        if (printers.isEmpty()) throw IOException("Keine Drucker im Konto")
        val m = MiniMqtt(mqttHost, 8883, "smarthometv-${(100000..999999).random()}", "u_${uid()}", prefs.bambuToken, trustAll = false)
        try {
            try { m.connect() } catch (e: IOException) { if (e.message?.contains("abgelehnt") == true && "Anmeldung" in e.message!!) throw AuthError(); throw e }
            mqtt = m
            printers.forEach { m.subscribe("device/${it.serial}/report") }
            update { it.copy(connected = true, error = null) }
            printers.forEach { requestPush(it.serial) }
            val pinger = scope.launch {
                var n = 0
                while (isActive) {
                    delay(30_000)
                    runCatching { m.ping() }
                    // Alle 10 Minuten alles neu anfordern: P1/A1 senden sonst nur Änderungen
                    if (++n % 20 == 0) state.value.printers.forEach { requestPush(it.serial) }
                }
            }
            try {
                m.readLoop { topic, payload -> onReport(topic.removePrefix("device/").substringBefore('/'), payload) }
            } finally { pinger.cancel() }
        } finally {
            m.close(); if (mqtt === m) mqtt = null
            update { it.copy(connected = false) }
        }
    }

    private fun requestPush(serial: String) {
        publish(serial, JSONObject().put("pushing", JSONObject().put("sequence_id", "0").put("command", "pushall").put("version", 1).put("push_target", 1)))
    }

    private fun onReport(serial: String, payload: String) {
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return
        // Antworten auf Befehle (pause, resume, stop, ledctrl)
        for (k in listOf("print", "system")) {
            val o = json.optJSONObject(k) ?: continue
            val cmd = o.optString("command")
            if (cmd in setOf("pause", "resume", "stop", "ledctrl") && o.has("result")) {
                val ok = o.optString("result").equals("success", true)
                update { it.copy(message = if (ok) null else "Drucker lehnt „${commandName(cmd)}“ ab: ${o.optString("reason").ifBlank { o.optString("result") }}") }
            }
        }
        val print = json.optJSONObject("print") ?: return
        if (print.optString("command") != "push_status") return
        val all = merged.getOrPut(serial) { JSONObject() }
        deepMerge(all, print)
        val p = state.value.printers.firstOrNull { it.serial == serial } ?: return
        val updated = parse(p, all)
        if (updated.ip != null && updated.ip != p.ip) rememberIp(serial, updated.ip)
        // Der Drucker meldet sich beim Drucken etwa jede Sekunde, meist nur mit leicht anderen Temperaturen. Jede neue
        // Zustandsmeldung baut die Startseite neu auf (ruckelnde Animationen): Wichtiges sofort, Temperaturen höchstens alle 10 s.
        val now = System.currentTimeMillis()
        val important = updated.copy(nozzle = null, nozzle2 = null, bed = null, chamber = null, updated = 0) !=
            p.copy(nozzle = null, nozzle2 = null, bed = null, chamber = null, updated = 0)
        if (!important && now - p.updated < 10_000) return
        if (!important && updated.copy(updated = 0) == p.copy(updated = 0)) return
        update { s -> s.copy(printers = s.printers.map { if (it.serial == serial) updated else it }) }
    }

    private fun parse(p: BambuPrinter, o: JSONObject): BambuPrinter {
        fun d(k: String) = if (o.has(k)) o.optDouble(k).takeIf { !it.isNaN() } else null
        fun i(k: String) = if (o.has(k)) o.optInt(k) else null
        // H2D und neuere Firmware: Temperaturen gepackt (aktuell in den unteren 16 Bit, Ziel in den oberen)
        val ext = o.optJSONObject("device")?.optJSONObject("extruder")?.optJSONArray("info")
        val extTemps = ext?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optLong("temp") } } ?: emptyList()
        fun cur(v: Long) = (v and 0xFFFF).toDouble()
        fun tgt(v: Long) = ((v shr 16) and 0xFFFF).toDouble()
        val bedPacked = o.optJSONObject("device")?.optJSONObject("bed")?.optJSONObject("info")?.optLong("temp")
        val ctc = o.optJSONObject("device")?.optJSONObject("ctc")?.optJSONObject("info")?.optLong("temp")
        val lights = o.optJSONArray("lights_report")
        val light = lights?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("node") == "chamber_light" }?.optString("mode") }
        val ip = o.optJSONObject("net")?.optJSONArray("info")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optLong("ip") }.firstOrNull { it != 0L }
        }?.let { v -> "${v and 0xFF}.${(v shr 8) and 0xFF}.${(v shr 16) and 0xFF}.${(v shr 24) and 0xFF}" }
        return p.copy(
            gcodeState = o.optString("gcode_state").ifBlank { null } ?: p.gcodeState,
            percent = i("mc_percent") ?: p.percent,
            remainingMin = i("mc_remaining_time") ?: p.remainingMin,
            file = o.optString("subtask_name").ifBlank { null } ?: p.file,
            layer = i("layer_num") ?: p.layer,
            totalLayers = i("total_layer_num") ?: p.totalLayers,
            nozzle = d("nozzle_temper") ?: extTemps.getOrNull(0)?.let(::cur) ?: p.nozzle,
            nozzleTarget = d("nozzle_target_temper") ?: extTemps.getOrNull(0)?.let(::tgt) ?: p.nozzleTarget,
            nozzle2 = extTemps.getOrNull(1)?.let(::cur) ?: p.nozzle2,
            bed = d("bed_temper") ?: bedPacked?.let(::cur) ?: p.bed,
            bedTarget = d("bed_target_temper") ?: bedPacked?.let(::tgt) ?: p.bedTarget,
            chamber = d("chamber_temper") ?: ctc?.let(::cur) ?: p.chamber,
            light = light?.let { it == "on" } ?: p.light,
            printError = i("print_error") ?: p.printError,
            hms = o.optJSONArray("hms")?.length() ?: p.hms,
            rtspUrl = o.optJSONObject("ipcam")?.optString("rtsp_url")?.ifBlank { null } ?: p.rtspUrl,
            cameras = o.optJSONObject("ipcam")?.optJSONArray("support_liveview_cams")?.let { a -> (0 until a.length()).map { a.optInt(it) }.sorted() } ?: p.cameras,
            camera = o.optJSONObject("ipcam")?.takeIf { it.has("current_liveview") }?.optInt("current_liveview") ?: p.camera,
            ip = ip ?: p.ip,
            online = true,
            updated = System.currentTimeMillis(),
        )
    }

    private fun deepMerge(into: JSONObject, from: JSONObject) {
        for (k in from.keys()) {
            val v = from.get(k)
            val old = into.opt(k)
            if (v is JSONObject && old is JSONObject) deepMerge(old, v) else into.put(k, v)
        }
    }

    private fun knownIps(): Map<String, String> = runCatching {
        val o = JSONObject(prefs.bambuIps.ifBlank { "{}" }); o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun rememberIp(serial: String, ip: String) {
        val o = runCatching { JSONObject(prefs.bambuIps.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        prefs.bambuIps = o.put(serial, ip).toString()
    }

    // ---------------------------------------------------------------- Befehle

    fun pause(p: BambuPrinter) = command(p, "print", JSONObject().put("command", "pause").put("param", ""))
    fun resume(p: BambuPrinter) = command(p, "print", JSONObject().put("command", "resume").put("param", ""))
    fun stopPrint(p: BambuPrinter) = command(p, "print", JSONObject().put("command", "stop").put("param", ""))
    fun setLight(p: BambuPrinter, on: Boolean) = command(p, "system", JSONObject().put("command", "ledctrl")
        .put("led_node", "chamber_light").put("led_mode", if (on) "on" else "off")
        .put("led_on_time", 500).put("led_off_time", 500).put("loop_times", 1).put("interval_time", 1000))

    /** Andere Kamera zeigen. Gilt am Drucker selbst, also auch für Bambu Studio und Handy. Die Bestätigung kommt mit current_liveview. */
    fun setCamera(p: BambuPrinter, id: Int) = command(p, "camera", JSONObject().put("command", "change_liveview_cam_idx")
        .put("camera_id", id).put("peer_name", "studio").put("version", 1))

    private fun command(p: BambuPrinter, type: String, body: JSONObject) = scope.launch {
        body.put("sequence_id", (seq++).toString())
        val msg = JSONObject().put(type, body)
        update { it.copy(message = null) }
        try {
            if (mqtt != null) publish(p.serial, msg) else sendLocal(p, msg)
        } catch (e: Exception) {
            update { it.copy(message = "Befehl nicht gesendet: ${e.message}") }
        }
    }

    private fun publish(serial: String, msg: JSONObject) {
        val m = mqtt ?: return
        runCatching { m.publish("device/$serial/request", msg.toString()) }.onFailure { Log.w(TAG, "Senden", it) }
    }

    /** Ohne Cloud-Verbindung direkt an den Drucker im Heimnetz (Benutzer bblp, Zugangscode). */
    private fun sendLocal(p: BambuPrinter, msg: JSONObject) {
        val ip = p.ip ?: throw IOException("keine Verbindung zum Drucker")
        val m = MiniMqtt(ip, 8883, "smarthometv-${(100000..999999).random()}", "bblp", p.accessCode, trustAll = true)
        try {
            m.connect(5_000)
            m.subscribe("device/${p.serial}/report")
            m.publish("device/${p.serial}/request", msg.toString())
            // Kurz auf die Antwort warten
            val t = Thread { runCatching { m.readLoop { _, payload -> onReport(p.serial, payload) } } }
            t.start(); t.join(4_000)
        } finally { m.close() }
    }

    private fun commandName(c: String) = when (c) { "pause" -> "Pause"; "resume" -> "Fortsetzen"; "stop" -> "Stopp"; "ledctrl" -> "Licht"; else -> c }

    // ---------------------------------------------------------------- HTTP

    private class HttpError(val code: Int, val body: String, msg: String? = null) : IOException(msg ?: "HTTP $code")
    private class AuthError : IOException("Anmeldung abgelaufen")

    private fun headers(c: HttpURLConnection) {
        c.connectTimeout = 15_000; c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "SmarthomeTV")
        c.setRequestProperty("X-BBL-Client-Name", "SmarthomeTV")
        c.setRequestProperty("X-BBL-Client-Type", "homeautomation")
        c.setRequestProperty("X-BBL-Client-Version", "01.00.00.00")
        c.setRequestProperty("X-BBL-Language", "de-DE")
        c.setRequestProperty("X-BBL-OS-Type", "android")
        c.setRequestProperty("X-BBL-OS-Version", android.os.Build.VERSION.RELEASE)
        c.setRequestProperty("X-BBL-Agent-Version", "01.00.00.00")
        c.setRequestProperty("X-BBL-Agent-OS-Type", "android")
        c.setRequestProperty("X-BBL-Executable-info", "{}")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Content-Type", "application/json")
    }

    private fun get(url: String): JSONObject = request("GET", url, null)
    private fun post(url: String, body: JSONObject): JSONObject = request("POST", url, body)

    private fun request(method: String, url: String, body: JSONObject?): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        headers(c)
        prefs.bambuToken.takeIf { it.isNotBlank() && "/user/login" !in url && "sendemail" !in url }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (code == 401) throw AuthError()
        if (code == 403 && "cloudflare" in text.lowercase()) throw IOException("Bambu-Cloud blockiert die Anfrage (Cloudflare), später erneut versuchen")
        if (code !in 200..299) {
            val m = runCatching { JSONObject(text).optString("message").ifBlank { JSONObject(text).optString("error") } }.getOrNull()
            Log.w(TAG, "HTTP $code ${m.orEmpty()}")
            if (m?.contains("Incorrect account or password", true) == true) throw HttpError(code, text, "E-Mail oder Passwort falsch")
            throw HttpError(code, text, m?.takeIf { it.isNotBlank() })
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    companion object { private const val TAG = "Bambu" }
}

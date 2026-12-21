package de.oettlin.smarthometv.roborock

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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class RoborockDevice(val duid: String, val name: String, val online: Boolean, val state: Int?, val battery: Int?, val error: Int?, val raw: String) : java.io.Serializable

data class RoborockState(
    val configured: Boolean = false,
    val loggedIn: Boolean = false,
    val codeSent: Boolean = false,
    val devices: List<RoborockDevice> = emptyList(),
    val updated: Long = 0,
    val error: String? = null,
) : java.io.Serializable

/** Zustandscodes (python-roborock, RoborockStateCode). */
fun roborockStateName(code: Int?): String = when (code) {
    null -> "–"; 1 -> "Startet"; 2 -> "Nicht an der Station"; 3 -> "Bereit"; 4 -> "Fernsteuerung"; 5 -> "Saugt"
    6 -> "Fährt zur Station"; 7 -> "Manuell"; 8 -> "Lädt"; 9 -> "Ladeproblem"; 10 -> "Pausiert"; 11 -> "Spot-Reinigung"
    12 -> "Fehler"; 13 -> "Schaltet aus"; 14 -> "Update"; 15 -> "Dockt an"; 16 -> "Fährt zum Ziel"; 17 -> "Zonenreinigung"
    18 -> "Raumreinigung"; 22 -> "Leert Behälter"; 23, 25 -> "Wäscht Mopp"; 26 -> "Fährt zum Mopp-Waschen"; 29 -> "Kartiert"
    100 -> "Voll geladen"; 101 -> "Offline"; 103 -> "Gesperrt"
    in 6301..6310 -> "Wischt"
    else -> "Zustand $code"
}

/**
 * Roborock über die Cloud der Roborock-App (inoffiziell, nach python-roborock):
 *  - Anmeldung per Code aus der E-Mail (getUrlByEmail → sendEmailCode → loginWithCode).
 *  - Haus: getHomeDetail (rrHomeId), dann /v3/user/homes/{id} mit Hawk-Signatur (rriot.u/s/h).
 * Diese erste Stufe zeigt Zustand und Akku aus den Hausdaten. Steuern läuft bei Roborock nur über MQTT oder lokal
 * und kommt später. Die Cloud begrenzt die Abfragen stark, daher nur alle 20 Minuten (oder per „Neu laden“).
 * Welche Kennungen in deviceStatus Zustand/Akku sind, ist nicht dokumentiert: angenommen 121 und 122, die Rohwerte stehen in den Einstellungen.
 */
class RoborockController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(RoborockState(configured = enabled(), loggedIn = prefs.roborockUser.isNotBlank()))
    val state: StateFlow<RoborockState> = _state.asStateFlow()
    private var job: Job? = null
    private val deviceId = prefs.roborockDeviceId

    init { if (enabled() && prefs.roborockUser.isNotBlank()) start() }

    private fun enabled() = prefs.roborockEnabled && prefs.roborockEmail.isNotBlank()
    private fun update(f: (RoborockState) -> RoborockState) { _state.value = f(_state.value) }

    fun applyEnabled() {
        job?.cancel()
        _state.value = RoborockState(configured = enabled(), loggedIn = prefs.roborockUser.isNotBlank())
        if (enabled() && prefs.roborockUser.isNotBlank()) start()
    }

    // ---------------------------------------------------------------- Anmeldung per E-Mail-Code

    fun requestCode() = scope.launch {
        try {
            val base = baseUrl()
            val r = post("$base/api/v1/sendEmailCode", mapOf("username" to prefs.roborockEmail, "type" to "auth"))
            check(r.optInt("code") == 200) { msg(r) }
            update { it.copy(codeSent = true, error = null) }
        } catch (e: Exception) {
            update { it.copy(error = "Code anfordern: ${e.message}") }
        }
    }

    fun loginWithCode(code: String) = scope.launch {
        try {
            val base = baseUrl()
            val r = post("$base/api/v1/loginWithCode", mapOf("username" to prefs.roborockEmail, "verifycode" to code.trim(), "verifycodetype" to "AUTH_EMAIL_CODE"))
            check(r.optInt("code") == 200) { msg(r) }
            prefs.roborockUser = r.getJSONObject("data").toString()
            update { it.copy(loggedIn = true, codeSent = false, error = null) }
            start()
        } catch (e: Exception) {
            update { it.copy(error = "Anmelden: ${e.message}") }
        }
    }

    fun logout() {
        job?.cancel()
        prefs.roborockUser = ""; prefs.roborockHomeId = ""
        _state.value = RoborockState(configured = enabled())
    }

    private fun baseUrl(): String {
        prefs.roborockBase.takeIf { it.isNotBlank() }?.let { return it }
        for (b in listOf("https://euiot.roborock.com", "https://usiot.roborock.com", "https://cniot.roborock.com", "https://ruiot.roborock.com")) {
            val r = runCatching { post("$b/api/v1/getUrlByEmail", mapOf("email" to prefs.roborockEmail, "needtwostepauth" to "false")) }.getOrNull() ?: continue
            if (r.optInt("code") == 200) {
                val url = r.getJSONObject("data").getString("url")
                prefs.roborockBase = url
                return url
            }
        }
        throw java.io.IOException("Roborock-Konto nicht gefunden")
    }

    // ---------------------------------------------------------------- Hausdaten

    private fun start() {
        job?.cancel()
        job = scope.launch {
            var backoff = 60_000L
            while (isActive) {
                try { refresh(); backoff = 60_000L; delay(60_000L); continue } // jede Minute (vorher 20 min)
                catch (e: Exception) { Log.w(TAG, "Roborock", e); update { it.copy(error = e.message) } }
                delay(backoff); backoff = (backoff * 2).coerceAtMost(60 * 60_000L)
            }
        }
    }

    fun refreshNow() = scope.launch { runCatching { refresh() }.onFailure { e -> update { it.copy(error = e.message) } } }

    private fun refresh() {
        val user = JSONObject(prefs.roborockUser)
        val rriot = user.getJSONObject("rriot")
        if (prefs.roborockHomeId.isBlank()) {
            val c = URL("${baseUrl()}/api/v1/getHomeDetail").openConnection() as HttpURLConnection
            c.setRequestProperty("Authorization", user.getString("token"))
            val r = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            check(r.optInt("code") == 200) { msg(r) }
            prefs.roborockHomeId = r.getJSONObject("data").get("rrHomeId").toString()
        }
        val path = "/v3/user/homes/${prefs.roborockHomeId}"
        val c = URL(rriot.getJSONObject("r").getString("a") + path).openConnection() as HttpURLConnection
        c.setRequestProperty("Authorization", hawk(rriot, path))
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code == 401) { prefs.roborockUser = ""; update { it.copy(loggedIn = false) }; throw java.io.IOException("Anmeldung abgelaufen – neu anmelden") }
        if (code !in 200..299) throw java.io.IOException("HTTP $code")
        val res = JSONObject(text)
        check(res.optBoolean("success")) { res.optString("msg", "Fehler") }
        val home = res.getJSONObject("result")
        val devs = (home.optJSONArray("devices")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()) +
            (home.optJSONArray("receivedDevices")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList())
        val list = devs.map { d ->
            val st = d.optJSONObject("deviceStatus")
            fun n(k: String) = st?.opt(k)?.toString()?.toIntOrNull()
            RoborockDevice(d.getString("duid"), d.optString("name", "Saugroboter"), d.optBoolean("online"),
                n("121"), n("122"), n("120"), st?.toString()?.take(300) ?: "–")
        }
        update { it.copy(devices = list, updated = System.currentTimeMillis(), error = null) }
    }

    /** Hawk-Signatur wie python-roborock (_hawk.py): mac = Base64(HMAC-SHA256(h, "u:s:nonce:ts:md5(pfad)::")). */
    private fun hawk(rriot: JSONObject, path: String): String {
        val u = rriot.getString("u"); val s = rriot.getString("s"); val h = rriot.getString("h")
        val ts = System.currentTimeMillis() / 1000
        val nonce = Base64.encodeToString(ByteArray(6).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val pre = listOf(u, s, nonce, ts.toString(), md5(path), "", "").joinToString(":")
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(h.toByteArray(), "HmacSHA256")) }.doFinal(pre.toByteArray())
        return "Hawk id=\"$u\",s=\"$s\",ts=\"$ts\",nonce=\"$nonce\",mac=\"${Base64.encodeToString(mac, Base64.NO_WRAP)}\""
    }

    private fun post(url: String, params: Map<String, String>): JSONObject {
        val q = params.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val c = URL("$url?$q").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("header_clientid", clientId())
        c.doOutput = true; c.outputStream.close()
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        return JSONObject(text)
    }

    /** header_clientid = Base64(MD5(E-Mail + Geräte-ID)), wie python-roborock. */
    private fun clientId(): String {
        val md = MessageDigest.getInstance("MD5").apply { update(prefs.roborockEmail.toByteArray()); update(deviceId.toByteArray()) }.digest()
        return Base64.encodeToString(md, Base64.NO_WRAP)
    }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun msg(r: JSONObject) = when (r.optInt("code")) {
        2008, 3039 -> "Konto nicht gefunden"; 2018 -> "Code falsch"; 9002 -> "Zu viele Versuche, später noch einmal"
        3009, 3006 -> "Bitte zuerst in der Roborock-App die Nutzungsbedingungen bestätigen"
        else -> r.optString("msg").ifBlank { "Fehler ${r.optInt("code")}" }
    }

    companion object { private const val TAG = "Roborock" }
}

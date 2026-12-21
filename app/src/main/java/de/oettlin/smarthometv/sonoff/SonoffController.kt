package de.oettlin.smarthometv.sonoff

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
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// ============================================================================
// State
// ============================================================================

/** One Sonoff AirGuard (SAWF-07P PM2.5/PM10, SAWF-08P CO2). Values the device does not report stay null. */
data class AirGuard(
    val id: String,
    val name: String,
    val model: String,
    val online: Boolean,
    val co2: Double? = null,           // ppm
    val pm25: Double? = null,          // µg/m³
    val pm10: Double? = null,          // µg/m³
    val temperature: Double? = null,   // °C
    val humidity: Double? = null,      // %
) : java.io.Serializable

data class SonoffState(
    val configured: Boolean = false,
    val devices: List<AirGuard> = emptyList(),
    val updated: Long = 0,
    val rawKeys: String = "",   // for troubleshooting: which fields the cloud returned
    val error: String? = null,
) : java.io.Serializable

// ============================================================================
// Controller
// ============================================================================

/**
 * Sonoff AirGuard air quality monitors via the eWeLink cloud (OpenAPI v2, same API as the CoolKit developer platform).
 * The AirGuard speaks Matter over Wi-Fi and has no eWeLink LAN mode, so the cloud is the only non-Matter way to read it.
 *  - Login: POST /v2/user/login (email, password, country code), signed with the user's own developer app
 *    (AppID + AppSecret from dev.ewelink.cc): `Authorization: Sign base64(HMAC-SHA256(body, AppSecret))`.
 *  - Data: GET /v2/device/thing (all devices), GET /v2/device/thing/status (params of one device).
 * The parameter names of the AirGuard are not documented; they are matched tolerantly and the raw field names are
 * shown in the settings. The cloud rate limit is 300 calls / 5 min, so the app polls every 2 minutes.
 */
class SonoffController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(SonoffState(configured = enabled()))
    val state: StateFlow<SonoffState> = _state.asStateFlow()
    private var job: Job? = null
    private var token: String? = null
    private var region = "eu"

    init { if (enabled()) start() }

    private fun enabled() = prefs.sonoffEnabled && prefs.sonoffEmail.isNotBlank() && prefs.sonoffPassword.isNotBlank() &&
        prefs.sonoffAppId.isNotBlank() && prefs.sonoffAppSecret.isNotBlank()

    fun applyEnabled() {
        job?.cancel(); token = null; region = "eu"
        _state.value = SonoffState(configured = enabled())
        if (enabled()) start()
    }

    private fun start() {
        job = scope.launch {
            var backoff = 60_000L
            while (isActive) {
                try {
                    refresh()
                    backoff = 60_000L
                    delay(POLL_MS)
                    continue
                } catch (e: Exception) {
                    Log.w(TAG, "eWeLink", e)
                    _state.value = _state.value.copy(error = e.message)
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30 * 60_000L)
            }
        }
    }

    // ---------------------------------------------------------------- Login

    private fun login() {
        // Error 10004 means the account lives in another region: the response names it, then log in there.
        repeat(2) {
            val body = JSONObject().put("email", prefs.sonoffEmail).put("password", prefs.sonoffPassword)
                .put("countryCode", prefs.sonoffCountryCode).toString()
            val o = call("POST", "/v2/user/login", body, signed = true)
            when (o.optInt("error", -1)) {
                0 -> {
                    val d = o.getJSONObject("data")
                    token = d.getString("at")
                    d.optString("region").takeIf { it.isNotBlank() }?.let { region = it }
                    return
                }
                10004 -> region = o.optJSONObject("data")?.optString("region")?.takeIf { it.isNotBlank() } ?: region
                else -> throw java.io.IOException("eWeLink: ${o.optString("msg").ifBlank { "Fehler ${o.optInt("error")}" }}")
            }
        }
        throw java.io.IOException("eWeLink: Anmeldung in keiner Region möglich")
    }

    // ---------------------------------------------------------------- Data

    private fun refresh() {
        if (token == null) login()
        val list = authed("GET", "/v2/device/thing?num=0")
        val things = list.optJSONObject("data")?.optJSONArray("thingList") ?: throw java.io.IOException("eWeLink: keine Geräteliste")
        val out = mutableListOf<AirGuard>()
        val raw = StringBuilder()
        for (i in 0 until things.length()) {
            val item = things.getJSONObject(i)
            if (item.optInt("itemType") != 1 && item.optInt("itemType") != 2) continue
            val dev = item.optJSONObject("itemData") ?: continue
            val model = dev.optString("productModel")
            val uiid = dev.optJSONObject("extra")?.optJSONObject("extra")?.optInt("uiid") ?: dev.optJSONObject("extra")?.optInt("uiid") ?: 0
            if (!model.startsWith("SAWF") && uiid != AIRGUARD_UIID) continue
            val id = dev.getString("deviceId")
            val type = if (item.optInt("itemType") == 2) 2 else 1
            val st = authed("GET", "/v2/device/thing/status?type=$type&id=$id&params=")
            val p = st.optJSONObject("data")?.optJSONObject("params") ?: dev.optJSONObject("params") ?: JSONObject()
            out += parse(id, dev.optString("name").ifBlank { "AirGuard" }, model, dev.optBoolean("online", true), p)
            raw.append("$model: ").append(p.keys().asSequence().mapNotNull { k ->
                when (val v = p.opt(k)) { is Number, is String, is Boolean -> "$k=$v"; else -> null }
            }.joinToString(" ")).append(" | ")
            if (i < things.length() - 1) Thread.sleep(600) // API asks for >= 500 ms between calls
        }
        _state.value = SonoffState(configured = true, devices = out, updated = System.currentTimeMillis(), rawKeys = raw.toString().trimEnd(' ', '|'),
            error = if (out.isEmpty()) "Kein AirGuard im eWeLink-Konto gefunden" else null)
    }

    /** Tolerant mapping: the field names of the AirGuard are not documented (e.g. "co2", "pm2_5", "pm10", "temperature", "humidity"). */
    internal fun parse(id: String, name: String, model: String, online: Boolean, p: JSONObject): AirGuard {
        fun find(vararg parts: String, not: String? = null): Double? {
            for (k in p.keys()) {
                val l = k.lowercase().replace("_", "").replace("-", "")
                if (parts.any { l.contains(it) } && (not == null || !l.contains(not))) number(p.opt(k))?.let { return it }
            }
            return null
        }
        return AirGuard(
            id = id, name = name, model = model, online = online,
            co2 = find("co2", "carbondioxide"),
            pm25 = find("pm25"),
            pm10 = find("pm10"),
            temperature = find("temp", not = "unit"),
            humidity = find("humi"),
        )
    }

    private fun number(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }

    // ---------------------------------------------------------------- HTTP

    /** Authenticated call; one fresh login when the token was rejected (error 401 / 406). */
    private fun authed(method: String, path: String, retry: Boolean = true): JSONObject {
        val o = call(method, path, null, signed = false)
        val err = o.optInt("error", 0)
        if ((err == 401 || err == 406) && retry) { token = null; login(); return authed(method, path, retry = false) }
        if (err != 0) throw java.io.IOException("eWeLink: ${o.optString("msg").ifBlank { "Fehler $err" }}")
        return o
    }

    private fun call(method: String, path: String, body: String?, signed: Boolean): JSONObject {
        val c = URL("https://$region-apia.coolkit.cc$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("X-CK-Appid", prefs.sonoffAppId)
        if (signed && body != null) {
            c.setRequestProperty("X-CK-Nonce", nonce())
            c.setRequestProperty("Authorization", "Sign " + sign(body))
        } else token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (text.isBlank()) throw java.io.IOException("eWeLink: HTTP $code")
        return JSONObject(text)
    }

    private fun sign(body: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prefs.sonoffAppSecret.toByteArray(), "HmacSHA256")) }
        return Base64.encodeToString(mac.doFinal(body.toByteArray()), Base64.NO_WRAP)
    }

    private fun nonce() = (1..8).map { NONCE_CHARS.random() }.joinToString("")

    companion object {
        private const val TAG = "Sonoff"
        private const val POLL_MS = 120_000L
        private const val AIRGUARD_UIID = 266
        private const val NONCE_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"
    }
}

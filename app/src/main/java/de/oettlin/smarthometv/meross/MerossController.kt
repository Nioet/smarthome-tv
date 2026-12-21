package de.oettlin.smarthometv.meross

import android.util.Base64
import android.util.Log
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** One outlet of a Meross device (an MSS425 power strip has several, a plug such as MSS110 or MSS310 one). */
data class MerossChannel(
    val host: String,
    val channel: Int,
    val name: String,
    val on: Boolean,
    /** Current power in watts, null when the device has no power meter (e.g. MSS310 has one, MSS110 not). */
    val power: Double?,
    val reachable: Boolean,
) : java.io.Serializable {
    val key get() = "$host/$channel"
}

data class MerossState(
    val configured: Boolean = false,
    val channels: List<MerossChannel> = emptyList(),
    val error: String? = null,
    /** Result of the one-time key lookup in the settings. */
    val keyBusy: Boolean = false,
    val keyMessage: String? = null,
    val mfaNeeded: Boolean = false,
) : java.io.Serializable

/** What we learn once per device: model, how many outlets, which protocol variant, whether it can measure power. */
private data class DeviceInfo(val type: String, val channels: Int, val toggleX: Boolean, val hasPower: Boolean)

/**
 * Meross smart plugs and strips over the local network, no cloud at runtime.
 *
 * The devices speak a signed JSON protocol over plain HTTP (`POST http://<ip>/config`). Every message carries
 * `sign = md5(messageId + key + timestamp)`, where `key` is the account key Meross gives every account.
 * The key is only available from the Meross cloud: [fetchKey] signs in once (the password is never stored),
 * keeps the key and signs out again. After that everything runs locally.
 *
 *  - Read: `GET Appliance.System.All` (digest with `togglex` or, on old models, `toggle`).
 *  - Switch: `SET Appliance.Control.ToggleX` (or `Appliance.Control.Toggle` on old models).
 *  - Power: `GET Appliance.Control.Electricity` if the device lists it in `Appliance.System.Ability` (MSS310 etc.).
 */
class MerossController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(MerossState(configured = isConfigured()))
    val state: StateFlow<MerossState> = _state.asStateFlow()
    private var pollJob: Job? = null
    private val info = HashMap<String, DeviceInfo>()
    private val random = SecureRandom()
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    init { startPolling() }

    private fun hosts() = prefs.merossHosts.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun isConfigured() = prefs.merossEnabled && hosts().isNotEmpty()

    /** Called after settings changed: forget cached device info and restart polling. */
    fun applyEnabled() {
        info.clear()
        _state.value = _state.value.copy(configured = isConfigured(), channels = if (isConfigured()) _state.value.channels else emptyList(), error = null)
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
        val results = withContext(Dispatchers.IO) {
            coroutineScope { list.map { h -> async { h to runCatching { readHost(h) } } }.awaitAll() }
        }
        val channels = ArrayList<MerossChannel>()
        val errors = ArrayList<String>()
        results.forEach { (host, r) ->
            r.onSuccess { channels += it }.onFailure {
                Log.w(TAG, "Lesen $host", it)
                errors += "$host: ${it.message ?: it.javaClass.simpleName}"
                // Keep the last known channels but mark them unreachable
                channels += _state.value.channels.filter { c -> c.host == host }.map { c -> c.copy(reachable = false) }
            }
        }
        _state.value = _state.value.copy(configured = true, channels = channels, error = errors.firstOrNull())
    }

    /** Switch one outlet on or off: the tile updates at once, then the device is read again. */
    fun set(channel: MerossChannel, on: Boolean) {
        _state.value = _state.value.copy(channels = _state.value.channels.map { if (it.key == channel.key) it.copy(on = on) else it })
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val di = info[channel.host] ?: detect(channel.host)
                    if (di.toggleX) call(channel.host, "SET", "Appliance.Control.ToggleX",
                        JSONObject().put("togglex", JSONObject().put("channel", channel.channel).put("onoff", if (on) 1 else 0)))
                    else call(channel.host, "SET", "Appliance.Control.Toggle",
                        JSONObject().put("toggle", JSONObject().put("onoff", if (on) 1 else 0)))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Schalten", e)
                de.oettlin.smarthometv.SwitchFeedback.fail("meross:${channel.key}")
                _state.value = _state.value.copy(channels = _state.value.channels.map { if (it.key == channel.key) it.copy(on = !on) else it })
                _state.value = _state.value.copy(error = "${channel.host}: ${e.message ?: "Schalten fehlgeschlagen"}")
            }
            delay(300)
            refresh()
        }
    }

    // ------------------------------------------------------------ Local protocol

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Sends one signed message to the device and returns its payload. */
    private fun call(host: String, method: String, namespace: String, payload: JSONObject = JSONObject()): JSONObject {
        val key = prefs.merossKey
        if (key.isBlank()) throw Exception("Schlüssel fehlt")
        val messageId = md5(random.nextLong().toString() + System.nanoTime())
        val ts = System.currentTimeMillis() / 1000
        val header = JSONObject()
            .put("messageId", messageId).put("namespace", namespace).put("method", method).put("payloadVersion", 1)
            .put("from", "http://$host/config").put("timestamp", ts).put("timestampMs", 0)
            .put("sign", md5("$messageId$key$ts")).put("triggerSrc", "Android")
        val body = JSONObject().put("header", header).put("payload", payload).toString()
        val req = Request.Builder().url("http://$host/config").post(body.toRequestBody(json)).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            val out = JSONObject(resp.body?.string() ?: "{}")
            val h = out.optJSONObject("header")
            val p = out.optJSONObject("payload") ?: JSONObject()
            // The device answers a wrong signature with an ERROR message (error code 5001)
            if (h?.optString("method") == "ERROR") {
                val code = p.optJSONObject("error")?.optInt("code")
                throw Exception(if (code == 5001) "Schlüssel falsch" else "Gerätefehler ${code ?: ""}".trim())
            }
            return p
        }
    }

    private fun detect(host: String): DeviceInfo {
        val all = call(host, "GET", "Appliance.System.All").optJSONObject("all") ?: throw Exception("Keine Antwort")
        val type = all.optJSONObject("system")?.optJSONObject("hardware")?.optString("type").orEmpty().ifBlank { "Meross" }
        val digest = all.optJSONObject("digest")
        val tx = digest?.optJSONArray("togglex")
        val toggleX = tx != null
        // Ability is optional: if the device refuses, assume no power meter
        val hasPower = runCatching {
            call(host, "GET", "Appliance.System.Ability").optJSONObject("ability")?.has("Appliance.Control.Electricity") == true
        }.getOrDefault(false)
        val di = DeviceInfo(type.uppercase(), tx?.length() ?: 1, toggleX, hasPower)
        info[host] = di
        return di
    }

    private fun readHost(host: String): List<MerossChannel> {
        val di = info[host] ?: detect(host)
        val all = call(host, "GET", "Appliance.System.All").optJSONObject("all")?.optJSONObject("digest") ?: throw Exception("Keine Antwort")
        val power = if (di.hasPower) runCatching {
            // mW -> W; the strip/plug measures the whole device, so only the first outlet shows it
            call(host, "GET", "Appliance.Control.Electricity").optJSONObject("electricity")?.optDouble("power")?.div(1000.0)
        }.getOrNull() else null
        val out = ArrayList<MerossChannel>()
        val tx = all.optJSONArray("togglex")
        if (tx != null) {
            // The channel list of a power strip starts with channel 0 = master switch of all outlets on some models; keep what the device reports
            val single = tx.length() == 1
            for (i in 0 until tx.length()) {
                val t = tx.getJSONObject(i)
                val ch = t.optInt("channel", i)
                out += MerossChannel(host, ch, channelName(di, host, ch, single), t.optInt("onoff") == 1, if (ch == 0 || single) power else null, true)
            }
        } else {
            val t = all.optJSONObject("toggle") ?: throw Exception("Kein Schaltkanal gefunden")
            out += MerossChannel(host, 0, channelName(di, host, 0, true), t.optInt("onoff") == 1, power, true)
        }
        if (out.isEmpty()) throw Exception("Kein Schaltkanal gefunden")
        return out
    }

    /** The Meross app keeps names in the cloud only, so the tile shows the model (e.g. MSS315) and the address. */
    private fun channelName(di: DeviceInfo, host: String, ch: Int, single: Boolean) =
        if (single) "Steckdose ${di.type} ($host)" else "Meross ${di.type} $host · ${ch}"

    // ------------------------------------------------------------ One-time key lookup (cloud)

    /**
     * Signs in to the Meross cloud once to read the account key, stores only the key and signs out again.
     * [region]: "eu", "us" or "ap". Wrong region is corrected automatically when Meross says so.
     */
    fun fetchKey(email: String, password: String, region: String, mfaCode: String?) {
        if (_state.value.keyBusy) return
        _state.value = _state.value.copy(keyBusy = true, keyMessage = null)
        scope.launch {
            val msg = try {
                val key = withContext(Dispatchers.IO) { signInForKey(email.trim(), password, baseUrl(region), mfaCode?.trim()?.ifBlank { null }, true) }
                prefs.merossKey = key
                _state.value = _state.value.copy(mfaNeeded = false)
                applyEnabled()
                "Schlüssel gespeichert"
            } catch (e: MfaRequired) {
                _state.value = _state.value.copy(mfaNeeded = true)
                "Bitte den Code aus der Zwei-Faktor-App eintragen"
            } catch (e: Exception) {
                Log.w(TAG, "Schlüssel holen", e)
                e.message ?: "Anmeldung fehlgeschlagen"
            }
            _state.value = _state.value.copy(keyBusy = false, keyMessage = msg)
        }
    }

    private class MfaRequired : Exception()

    private fun baseUrl(region: String) = when (region) {
        "us" -> "https://iotx-us.meross.com"
        "ap" -> "https://iotx-ap.meross.com"
        else -> "https://iotx-eu.meross.com"
    }

    private fun signedPost(base: String, path: String, params: JSONObject, token: String?): JSONObject {
        val nonce = (1..16).map { NONCE_CHARS[random.nextInt(NONCE_CHARS.length)] }.joinToString("")
        val ts = System.currentTimeMillis()
        val encoded = Base64.encodeToString(params.toString().toByteArray(), Base64.NO_WRAP)
        val body = JSONObject().put("params", encoded).put("sign", md5("$CLOUD_SECRET$ts$nonce$encoded")).put("timestamp", ts).put("nonce", nonce)
        val req = Request.Builder().url("$base$path")
            .header("Authorization", if (token == null) "Basic" else "Basic $token")
            .header("vender", "meross").header("AppType", "Android").header("AppVersion", "3.20.0").header("AppLanguage", "EN")
            .post(body.toString().toRequestBody(json)).build()
        http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build().newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("Meross-Cloud: HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: "{}")
        }
    }

    private fun signInForKey(email: String, password: String, base: String, mfa: String?, retryRegion: Boolean): String {
        val params = JSONObject().put("email", email).put("password", md5(password)).put("accountCountryCode", "DE").put("encryption", 1).put("agree", 0)
            .put("mobileInfo", JSONObject().put("deviceModel", "Android").put("mobileOsVersion", "14").put("mobileOs", "Android")
                .put("uuid", md5(email)).put("carrier", ""))
        if (mfa != null) params.put("mfaCode", mfa)
        val res = signedPost(base, "/v1/Auth/signIn", params, null)
        val data = res.optJSONObject("data")
        when (val code = res.optInt("apiStatus", -1)) {
            0 -> {
                val key = data?.optString("key").orEmpty()
                val token = data?.optString("token").orEmpty()
                if (key.isBlank()) throw Exception("Meross lieferte keinen Schlüssel")
                // Sign out again so no stray login token stays on the account
                runCatching { signedPost(base, "/v1/Profile/logout", JSONObject(), token) }
                return key
            }
            1030 -> {
                val host = data?.optString("domain").orEmpty().removePrefix("https://").removePrefix("http://").trimEnd('/')
                // Only follow the redirect to a Meross host, never to an arbitrary address
                if (retryRegion && host.endsWith(".meross.com")) return signInForKey(email, password, "https://$host", mfa, false)
                throw Exception("Falsche Region")
            }
            1004, 1008 -> throw Exception("E-Mail oder Passwort falsch")
            1033 -> throw MfaRequired()
            1032 -> throw Exception("Zwei-Faktor-Code falsch")
            1301 -> throw Exception("Zu viele Anmeldungen, später noch einmal versuchen")
            else -> throw Exception("Meross-Cloud: Fehler $code")
        }
    }

    private companion object {
        const val TAG = "Meross"
        const val POLL_MS = 5_000L
        /** Public app secret used by every Meross client to sign cloud requests (as in the MerossIot library). */
        const val CLOUD_SECRET = "23x17ahWarFH6w29"
        const val NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    }
}

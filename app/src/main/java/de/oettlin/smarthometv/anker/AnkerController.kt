package de.oettlin.smarthometv.anker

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
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class AnkerState(
    val configured: Boolean = false,
    val siteName: String? = null,
    val solarPower: Double? = null,     // W von den Modulen
    val batterySoc: Double? = null,     // %
    val outputPower: Double? = null,    // W ins Haus / Netz
    val homeLoad: Double? = null,       // W Hausverbrauch (wenn Smart Meter/Plug vorhanden)
    val gridPower: Double? = null,      // W Netz (Smart Meter), + Bezug / − Einspeisung
    val batteryCharge: Double? = null,  // W, mit denen der Akku gerade lädt
    val batteryDischarge: Double? = null, // W, mit denen der Akku gerade entlädt
    val updated: Long = 0,
    val rawKeys: String = "",           // für die Fehlersuche: welche Felder kamen an
    val error: String? = null,
) : java.io.Serializable

/**
 * Anker SOLIX (Solarbank, Powerstation) über die inoffizielle Cloud-Schnittstelle der Anker-App.
 * Nachgebaut nach dem Open-Source-Projekt thomluther/anker-solix-api:
 *  - Anmeldung: POST /passport/login, Passwort mit ECDH (P-256) gegen den festen Serverschlüssel und AES-256-CBC verschlüsselt.
 *  - Daten: POST power_service/v1/site/get_site_list und .../get_scen_info {site_id}.
 * Die Anlage meldet höchstens etwa einmal pro Minute an die Cloud, daher Abfrage alle 2 Minuten.
 * Die Feldnamen der Antwort sind nicht offiziell dokumentiert; die App sucht sie tolerant und zeigt in den
 * Einstellungen, welche Felder ankamen.
 */
class AnkerController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(AnkerState(configured = enabled()))
    val state: StateFlow<AnkerState> = _state.asStateFlow()
    private var job: Job? = null
    private var token: String? = null
    private var gtoken: String? = null
    private var tokenExpires = 0L

    init { if (enabled()) start() }

    private fun enabled() = prefs.ankerEnabled && prefs.ankerEmail.isNotBlank() && prefs.ankerPassword.isNotBlank()

    private fun update(f: (AnkerState) -> AnkerState) { _state.value = f(_state.value) }

    fun applyEnabled() {
        job?.cancel(); token = null
        _state.value = AnkerState(configured = enabled())
        if (enabled()) start()
    }

    private fun start() {
        job = scope.launch {
            var backoff = 60_000L
            while (isActive) {
                try {
                    refresh()
                    backoff = 60_000L
                    delay(30_000L) // alle 30 s (vorher 2 min)
                    continue
                } catch (e: Exception) {
                    Log.w(TAG, "Anker", e)
                    update { it.copy(error = e.message) }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30 * 60_000L)
            }
        }
    }

    // ---------------------------------------------------------------- Anmeldung

    private fun login() {
        // Eigenes Schlüsselpaar auf P-256, gemeinsamer Schlüssel mit dem festen Serverschlüssel der Anker-App
        val kpg = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val kp = kpg.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val serverPub = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point(SERVER_PUBKEY), pub.params))
        val shared = KeyAgreement.getInstance("ECDH").run { init(kp.private); doPhase(serverPub, true); generateSecret() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(shared, "AES"), IvParameterSpec(shared.copyOf(16)))
        }
        val encPw = Base64.encodeToString(cipher.doFinal(prefs.ankerPassword.toByteArray()), Base64.NO_WRAP)

        val body = JSONObject()
            .put("ab", prefs.ankerCountry)
            .put("client_secret_info", JSONObject().put("public_key", uncompressedHex(pub.w)))
            .put("enc", 0)
            .put("email", prefs.ankerEmail)
            .put("password", encPw)
            .put("time_zone", TimeZone.getDefault().getOffset(System.currentTimeMillis()))
            .put("transaction", System.currentTimeMillis().toString())
        val d = post("passport/login", body, auth = false)
        token = d.getString("auth_token")
        gtoken = md5(d.get("user_id").toString())
        tokenExpires = d.optLong("token_expires_at", System.currentTimeMillis() / 1000 + 86_400) * 1000
    }

    private fun ensureLogin() {
        if (token == null || System.currentTimeMillis() > tokenExpires - 60_000) login()
    }

    // ---------------------------------------------------------------- Daten

    private fun refresh() {
        ensureLogin()
        val sites = post("power_service/v1/site/get_site_list", JSONObject())
        val list = sites.optJSONArray("site_list") ?: JSONArray()
        if (list.length() == 0) throw java.io.IOException("Keine Anlage im Anker-Konto gefunden")
        val site = list.getJSONObject(0)
        val siteId = site.getString("site_id")
        val info = post("power_service/v1/site/get_scen_info", JSONObject().put("site_id", siteId))

        val sb = info.optJSONObject("solarbank_info")
        val bank = sb?.optJSONArray("solarbank_list")?.optJSONObject(0)
        val solar = num(sb, "total_photovoltaic_power") ?: num(bank, "photovoltaic_power")
        var soc = num(bank, "battery_power") ?: num(sb, "total_battery_power")
        if (soc != null && soc <= 1.0) soc *= 100 // manche Felder liefern einen Anteil 0..1
        val output = num(sb, "total_output_power") ?: num(bank, "output_power")
        val homeLoad = num(info, "home_load_power") ?: num(info.optJSONObject("smart_plug_info"), "total_power")
        val gi = info.optJSONObject("grid_info")
        val toHome = num(gi, "grid_to_home_power")
        val toGrid = num(gi, "photovoltaic_to_grid_power")
        val grid = if (toHome != null || toGrid != null) (toHome ?: 0.0) - (toGrid ?: 0.0) else num(gi, "grid_power")
        val charge = num(sb, "total_charging_power")
        val discharge = num(sb, "battery_discharge_power")
        update {
            it.copy(
                siteName = site.optString("site_name").ifBlank { info.optJSONObject("home_info")?.optString("home_name") ?: "Anlage" },
                solarPower = solar, batterySoc = soc, outputPower = output, homeLoad = homeLoad, gridPower = grid,
                batteryCharge = charge, batteryDischarge = discharge,
                updated = System.currentTimeMillis(),
                rawKeys = scalars(sb, "solarbank_info") + " | " + scalars(info.optJSONObject("grid_info"), "grid_info") +
                    " | home_load_power=${info.opt("home_load_power")} other_loads_power=${info.opt("other_loads_power")}" +
                    " total_output_power_v2=${info.opt("total_output_power_v2")} grid_connected_power_v2=${info.opt("grid_connected_power_v2")}",
                error = null,
            )
        }
    }

    /** Einfache Werte eines Objekts als "a=1 b=2" (für die Fehlersuche in den Einstellungen). */
    private fun scalars(o: JSONObject?, name: String): String = o?.let { j ->
        "$name: " + j.keys().asSequence().mapNotNull { k ->
            when (val v = j.opt(k)) { is Number, is String, is Boolean -> "$k=$v"; else -> null }
        }.joinToString(" ")
    } ?: "$name: –"

    private fun num(o: JSONObject?, key: String): Double? {
        val v = o?.opt(key) ?: return null
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().removeSuffix("%").removeSuffix("W").trim().replace(',', '.').toDoubleOrNull()
            else -> null
        }
    }

    // ---------------------------------------------------------------- HTTP

    private fun post(path: String, body: JSONObject, auth: Boolean = true, retry: Boolean = true): JSONObject {
        val c = URL("$BASE/$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("model-type", "DESKTOP")
        c.setRequestProperty("app-name", "anker_power")
        c.setRequestProperty("os-type", "android")
        c.setRequestProperty("country", prefs.ankerCountry)
        c.setRequestProperty("timezone", gmtOffset())
        if (auth) {
            c.setRequestProperty("gtoken", gtoken ?: "")
            c.setRequestProperty("x-auth-token", token ?: "")
        }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if ((code == 401 || code == 403) && auth && retry) { token = null; ensureLogin(); return post(path, body, auth, retry = false) }
        if (code !in 200..299) throw java.io.IOException("HTTP $code: ${text.take(120)}")
        val o = JSONObject(text)
        val rc = o.optInt("code", 0)
        if (rc != 0) {
            if ((rc == 26084 || rc == 401) && auth && retry) { token = null; ensureLogin(); return post(path, body, auth, retry = false) }
            throw java.io.IOException("Anker: ${o.optString("msg").ifBlank { "Fehler $rc" }}")
        }
        return o.optJSONObject("data") ?: JSONObject()
    }

    private fun gmtOffset(): String {
        val m = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
        return String.format("GMT%s%02d:%02d", if (m >= 0) "+" else "-", kotlin.math.abs(m) / 60, kotlin.math.abs(m) % 60)
    }

    private fun point(hex: String): ECPoint {
        val b = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return ECPoint(BigInteger(1, b.copyOfRange(1, 33)), BigInteger(1, b.copyOfRange(33, 65)))
    }

    private fun uncompressedHex(p: ECPoint): String {
        fun fixed(x: BigInteger) = x.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }
        return (byteArrayOf(4) + fixed(p.affineX) + fixed(p.affineY)).joinToString("") { "%02x".format(it) }
    }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "Anker"
        private const val BASE = "https://ankerpower-api-eu.anker.com"
        /** Öffentlicher Serverschlüssel der Anker-App (aus anker-solix-api, session.py). */
        private const val SERVER_PUBKEY =
            "04c5c00c4f8d1197cc7c3167c52bf7acb054d722f0ef08dcd7e0883236e0d72a3868d9750cb47fa4619248f3d83f0f662671dadc6e2d31c2f41db0161651c7c076"
    }
}

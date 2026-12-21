package de.oettlin.smarthometv.homee

import android.util.Log
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Attribut-Typen von homee (aus pyHomee, const.py AttributeType). */
object HomeeType {
    const val ON_OFF = 1; const val DIMMING_LEVEL = 2; const val CURRENT_ENERGY_USE = 3; const val ACCUMULATED_ENERGY_USE = 4
    const val TEMPERATURE = 5; const val TARGET_TEMPERATURE = 6; const val RELATIVE_HUMIDITY = 7; const val BATTERY_LEVEL = 8
    const val BRIGHTNESS = 11; const val FLOOD_ALARM = 12; const val OPEN_CLOSE = 14; const val POSITION = 15
    const val SMOKE_ALARM = 16; const val MOTION_ALARM = 25; const val LEAK_ALARM = 68; const val WATER_ALARM = 80
    const val PRESENCE_ALARM = 76; const val UP_DOWN = 135
}

data class HomeeAttr(
    val id: Int, val type: Int, val value: Double, val target: Double, val unit: String,
    val editable: Boolean, val min: Double, val max: Double, val step: Double,
) : java.io.Serializable

data class HomeeNode(val id: Int, val name: String, val profile: Int, val available: Boolean, val group: String?, val attrs: List<HomeeAttr>) : java.io.Serializable {
    fun attr(type: Int) = attrs.firstOrNull { it.type == type }
}

data class HomeeState(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val nodes: Map<Int, HomeeNode> = emptyMap(),
    val error: String? = null,
) : java.io.Serializable

/**
 * homee (Würfel) lokal im Heimnetz. Nach pyHomee:
 *  - Token: POST http://<host>:7681/access_token, Basic-Auth mit Benutzer und SHA-512 (hex) des Passworts.
 *  - WebSocket ws://<host>:7681/connection?access_token=…, Unterprotokoll "v2", erste Nachricht "GET:all".
 *  - Schalten: "PUT:nodes/{node}/attributes/{attr}?target_value={wert}".
 * Änderungen schickt der homee von selbst ("attribute", "node" …).
 */
class HomeeController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(HomeeState(configured = enabled()))
    val state: StateFlow<HomeeState> = _state.asStateFlow()
    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(30, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var groups = mapOf<Int, String>()
    private var nodeGroup = mapOf<Int, Int>()
    private var retry = 0
    private var generation = 0

    init { if (enabled()) connect() }

    private fun enabled() = prefs.homeeEnabled && prefs.homeeHost.isNotBlank() && prefs.homeeUser.isNotBlank() && prefs.homeePassword.isNotBlank()

    private fun update(f: (HomeeState) -> HomeeState) { _state.value = f(_state.value) }

    fun applyEnabled() {
        generation++
        socket?.close(1000, null); socket = null
        _state.value = HomeeState(configured = enabled())
        if (enabled()) connect()
    }

    private fun connect() {
        val gen = generation
        scope.launch {
            try {
                val token = token()
                val req = Request.Builder().url("ws://${prefs.homeeHost}:7681/connection?access_token=$token")
                    .header("Sec-WebSocket-Protocol", "v2").build()
                socket = http.newWebSocket(req, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        retry = 0
                        update { it.copy(connected = true, error = null) }
                        webSocket.send("GET:all")
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) { runCatching { handle(JSONObject(text)) }.onFailure { Log.w(TAG, "Nachricht", it) } }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { lost(gen, t.message) }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { lost(gen, if (code == 1000) null else "Verbindung beendet ($code)") }
                })
            } catch (e: Exception) {
                Log.w(TAG, "Verbinden", e)
                lost(gen, e.message)
            }
        }
    }

    private fun lost(gen: Int, msg: String?) {
        if (gen != generation) return
        update { it.copy(connected = false, error = msg ?: it.error) }
        if (!enabled()) return
        scope.launch {
            retry++
            delay((5_000L * retry).coerceAtMost(5 * 60_000L))
            if (gen == generation) connect()
        }
    }

    /** Zugangs-Token holen (Passwort wird nur als SHA-512 übertragen). */
    private fun token(): String {
        val pw = MessageDigest.getInstance("SHA-512").digest(prefs.homeePassword.toByteArray()).joinToString("") { "%02x".format(it) }
        val body = FormBody.Builder()
            .add("device_name", "Smarthome TV").add("device_hardware_id", "smarthome-tv")
            .add("device_os", "5").add("device_type", "0").add("device_app", "1").build()
        val req = Request.Builder().url("http://${prefs.homeeHost}:7681/access_token").post(body)
            .header("Authorization", Credentials.basic(prefs.homeeUser, pw)).build()
        http.newBuilder().readTimeout(10, TimeUnit.SECONDS).build().newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw java.io.IOException(if (r.code == 401 || r.code == 403) "Benutzer oder Passwort falsch" else "homee: HTTP ${r.code}")
            return text.split('&').map { it.split('=', limit = 2) }.firstOrNull { it[0] == "access_token" }?.getOrNull(1)
                ?: throw java.io.IOException("Kein Token vom homee")
        }
    }

    private fun handle(m: JSONObject) {
        when (m.keys().asSequence().firstOrNull()) {
            "all" -> {
                val all = m.getJSONObject("all")
                groups = arr(all, "groups").associate { it.getInt("id") to decode(it.optString("name")) }
                nodeGroup = arr(all, "relationships").filter { it.optInt("node_id", 0) > 0 && it.optInt("group_id", 0) > 0 }
                    .associate { it.getInt("node_id") to it.getInt("group_id") }
                val nodes = arr(all, "nodes").mapNotNull { node(it) }.associateBy { it.id }
                update { it.copy(nodes = nodes, error = null) }
            }
            "attribute" -> {
                val a = m.getJSONObject("attribute")
                val nid = a.optInt("node_id")
                update { s ->
                    val n = s.nodes[nid] ?: return@update s
                    val na = attr(a)
                    s.copy(nodes = s.nodes + (nid to n.copy(attrs = n.attrs.map { if (it.id == na.id) na else it })))
                }
            }
            "node" -> node(m.getJSONObject("node"))?.let { n -> update { it.copy(nodes = it.nodes + (n.id to n)) } }
            "nodes" -> m.optJSONArray("nodes")?.let { a -> (0 until a.length()).mapNotNull { node(a.getJSONObject(it)) }.forEach { n -> update { it.copy(nodes = it.nodes + (n.id to n)) } } }
        }
    }

    private fun node(o: JSONObject): HomeeNode? {
        val id = o.optInt("id", -1)
        val profile = o.optInt("profile")
        if (id <= 0 || profile == 1) return null // homee selbst
        val attrs = o.optJSONArray("attributes")?.let { a -> (0 until a.length()).map { attr(a.getJSONObject(it)) } } ?: emptyList()
        return HomeeNode(id, decode(o.optString("name")), profile, o.optInt("state", 1) == 1, nodeGroup[id]?.let { groups[it] }, attrs)
    }

    private fun attr(a: JSONObject) = HomeeAttr(
        a.optInt("id"), a.optInt("type"), a.optDouble("current_value", 0.0), a.optDouble("target_value", 0.0),
        decode(a.optString("unit")), a.optInt("editable", 0) == 1, a.optDouble("minimum", 0.0), a.optDouble("maximum", 100.0),
        a.optDouble("step_value", 1.0),
    )

    /** Wert setzen; ganze Zahlen ohne Nachkommastelle. */
    fun set(nodeId: Int, attrId: Int, value: Double) {
        val v = if (value == Math.floor(value)) value.toLong().toString() else value.toString()
        if (socket?.send("PUT:nodes/$nodeId/attributes/$attrId?target_value=$v") != true) { de.oettlin.smarthometv.SwitchFeedback.fail("homee:$nodeId"); return }
        // Sofort anzeigen; die Bestätigung kommt als "attribute"
        update { s ->
            val n = s.nodes[nodeId] ?: return@update s
            s.copy(nodes = s.nodes + (nodeId to n.copy(attrs = n.attrs.map { 
                if (it.id != attrId) it
                // Schalter und Dimmer zeigen den neuen Wert sofort; Rollläden und Heizung brauchen Zeit, dort zählt der gemeldete Wert
                else if (it.type == HomeeType.ON_OFF || it.type == HomeeType.DIMMING_LEVEL) it.copy(target = value, value = value)
                else it.copy(target = value)
             })))
        }
    }

    private fun arr(o: JSONObject, k: String): List<JSONObject> = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    companion object { private const val TAG = "homee" }
}

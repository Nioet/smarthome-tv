package de.oettlin.smarthometv.tibber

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Ein Preisabschnitt (Stunde oder Viertelstunde). */
data class TibberPrice(val startsAt: OffsetDateTime, val total: Double, val level: String) : java.io.Serializable {
    /** Liegt der Abschnitt nach dem heutigen Tag? Verglichen in der Zeitzone der Preise (der TV läuft oft auf UTC). */
    val isTomorrow: Boolean get() = startsAt.toLocalDate().isAfter(OffsetDateTime.now(startsAt.offset).toLocalDate())
}

data class TibberState(
    val configured: Boolean = false,
    val homeName: String? = null,
    val currency: String = "EUR",
    val prices: List<TibberPrice> = emptyList(),   // heute und (ab Mittag) morgen
    val liveEnabled: Boolean = false,              // Pulse vorhanden
    val power: Double? = null,                     // aktueller Bezug in W (Pulse)
    val powerProduction: Double? = null,           // aktuelle Einspeisung in W
    val checked: Long = 0,                         // zuletzt geprüft (lässt Anzeige und HomeKit den aktuellen Preis neu lesen)
    val consumptionToday: Double? = null,          // kWh seit Mitternacht
    val costToday: Double? = null,
    val error: String? = null,
) : java.io.Serializable {
    /** Abschnitt, der gerade gilt. */
    val current: TibberPrice?
        get() {
            val now = OffsetDateTime.now()
            return prices.lastOrNull { !it.startsAt.isAfter(now) }
        }
    /** Günstigster noch kommender Abschnitt. */
    val cheapestAhead: TibberPrice?
        get() {
            val now = OffsetDateTime.now().minusHours(1)
            return prices.filter { it.startsAt.isAfter(now) }.minByOrNull { it.total }
        }
}

/**
 * Tibber über die offizielle GraphQL-Schnittstelle (api.tibber.com/v1-beta/gql) mit persönlichem Zugangs-Token.
 * Preise werden nur ein paarmal am Tag geholt (Tibber bittet darum), Live-Werte vom Pulse über WebSocket
 * (Unterprotokoll graphql-transport-ws), wenn das Zuhause einen Pulse hat.
 */
class TibberController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(TibberState(configured = enabled()))
    val state: StateFlow<TibberState> = _state.asStateFlow()
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).pingInterval(30, TimeUnit.SECONDS).build()
    private var job: Job? = null
    private var socket: WebSocket? = null
    private var homeId: String? = null

    init { if (enabled()) start() }

    private fun enabled() = prefs.tibberEnabled && prefs.tibberToken.isNotBlank()

    private fun update(f: (TibberState) -> TibberState) { _state.value = f(_state.value) }

    fun applyEnabled() {
        job?.cancel(); socket?.close(1000, null); socket = null
        _state.value = TibberState(configured = enabled())
        if (enabled()) start()
    }

    private fun start() {
        job = scope.launch {
            var backoff = 30_000L
            while (isActive) {
                try {
                    loadHome()
                    loadPrices()
                    backoff = 30_000L
                    if (_state.value.liveEnabled) openLive()
                    // Preise: stündlich prüfen, ob morgen schon da ist; sonst reicht der Zwischenspeicher
                    while (isActive) {
                        // Zur nächsten Viertelstunde aufwachen (dann wechselt der Preis) und die Anzeige auffrischen
                        val q = 15 * 60_000L
                        delay(q - System.currentTimeMillis() % q + 3_000L)
                        _state.value = _state.value.copy(checked = System.currentTimeMillis())
                        val haveTomorrow = _state.value.prices.any { it.isTomorrow }
                        val past = _state.value.prices.lastOrNull()?.startsAt?.isBefore(OffsetDateTime.now()) != false
                        val localHour = _state.value.prices.firstOrNull()?.let { OffsetDateTime.now(it.startsAt.offset).hour } ?: 0
                        if (past || (!haveTomorrow && localHour >= 14)) loadPrices()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Tibber", e)
                    update { it.copy(error = e.message) }
                }
                delay(backoff + Random.nextLong(0, 5_000))
                backoff = (backoff * 2).coerceAtMost(30 * 60_000L)
            }
        }
    }

    private fun gql(query: String): JSONObject {
        val body = JSONObject().put("query", query).toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(API).post(body)
            .header("Authorization", "Bearer ${prefs.tibberToken}")
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}: ${text.take(120)}")
            val o = JSONObject(text)
            o.optJSONArray("errors")?.let { if (it.length() > 0) throw java.io.IOException(it.getJSONObject(0).optString("message")) }
            return o.getJSONObject("data")
        }
    }

    private fun loadHome() {
        val homes = gql("{ viewer { homes { id appNickname address { address1 } features { realTimeConsumptionEnabled } } } }")
            .getJSONObject("viewer").getJSONArray("homes")
        if (homes.length() == 0) throw java.io.IOException("Kein Zuhause im Tibber-Konto")
        val h = (0 until homes.length()).map { homes.getJSONObject(it) }
            .firstOrNull { it.optJSONObject("features")?.optBoolean("realTimeConsumptionEnabled") == true } ?: homes.getJSONObject(0)
        homeId = h.getString("id")
        val name = h.optString("appNickname").ifBlank { h.optJSONObject("address")?.optString("address1") ?: "Zuhause" }
        update { it.copy(homeName = name, liveEnabled = h.optJSONObject("features")?.optBoolean("realTimeConsumptionEnabled") == true, error = null) }
    }

    private fun loadPrices() {
        val id = homeId ?: return
        val info = gql("{ viewer { home(id: \"$id\") { currentSubscription { priceInfo { " +
            "today { total level startsAt currency } tomorrow { total level startsAt currency } } } } } }")
            .getJSONObject("viewer").getJSONObject("home").optJSONObject("currentSubscription")
            ?.optJSONObject("priceInfo") ?: throw java.io.IOException("Kein aktiver Stromvertrag gefunden")
        val list = mutableListOf<TibberPrice>()
        var currency = "EUR"
        for (part in listOf("today", "tomorrow")) {
            val arr = info.optJSONArray(part) ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                currency = p.optString("currency", currency)
                list += TibberPrice(OffsetDateTime.parse(p.getString("startsAt")), p.getDouble("total"), p.optString("level"))
            }
        }
        update { it.copy(prices = list.sortedBy { p -> p.startsAt }, currency = currency, error = null) }
    }

    /** Live-Werte vom Pulse (graphql-transport-ws). */
    private fun openLive() {
        val id = homeId ?: return
        val url = gql("{ viewer { websocketSubscriptionUrl } }").getJSONObject("viewer").getString("websocketSubscriptionUrl")
        val req = Request.Builder().url(url)
            .header("Sec-WebSocket-Protocol", "graphql-transport-ws")
            .header("User-Agent", USER_AGENT)
            .build()
        socket?.close(1000, null)
        socket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "connection_init")
                    .put("payload", JSONObject().put("token", prefs.tibberToken)).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (m.optString("type")) {
                    "connection_ack" -> webSocket.send(JSONObject().put("id", "1").put("type", "subscribe")
                        .put("payload", JSONObject().put("query",
                            "subscription { liveMeasurement(homeId: \"$id\") { timestamp power powerProduction accumulatedConsumption accumulatedCost currency } }"))
                        .toString())
                    "next" -> m.optJSONObject("payload")?.optJSONObject("data")?.optJSONObject("liveMeasurement")?.let { l ->
                        update {
                            it.copy(
                                power = l.optDouble("power").takeUnless(Double::isNaN),
                                powerProduction = l.optDouble("powerProduction").takeUnless(Double::isNaN),
                                consumptionToday = l.optDouble("accumulatedConsumption").takeUnless(Double::isNaN),
                                costToday = l.optDouble("accumulatedCost").takeUnless(Double::isNaN),
                                error = null,
                            )
                        }
                    }
                    "ping" -> webSocket.send("{\"type\":\"pong\"}")
                    "error" -> update { it.copy(error = "Live: ${m.optJSONArray("payload")?.optJSONObject(0)?.optString("message")}") }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Live-Verbindung", t)
                reconnectLive()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code != 1000) reconnectLive()
            }
        })
    }

    private var liveRetry = 0
    private fun reconnectLive() {
        if (!enabled()) return
        scope.launch {
            liveRetry++
            delay((1_000L shl liveRetry.coerceAtMost(6)) * 5 + Random.nextLong(1_000, 60_000)) // Jitter, wie Tibber verlangt
            runCatching { openLive(); liveRetry = 0 }.onFailure { Log.w(TAG, "Live neu", it); reconnectLive() }
        }
    }

    companion object {
        private const val TAG = "Tibber"
        private const val API = "https://api.tibber.com/v1-beta/gql"
        private const val USER_AGENT = "AndroidTV/14 smarthome-tv/0.3.0"
    }
}

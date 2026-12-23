package de.oettlin.smarthometv.nuki

import android.util.Log
import de.oettlin.smarthometv.Prefs
import de.oettlin.smarthometv.SwitchFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Ein Nuki-Gerät. [state]/[doorState] wie in der Web API (api.nuki.io). */
data class NukiLock(
    val id: Long, val name: String, val type: Int, val state: Int, val doorState: Int,
    val batteryLow: Boolean, val battery: Int?, val online: Boolean,
) : java.io.Serializable {
    /** Der Opener an der Gegensprechanlage hat kein Schloss, das sich verriegeln lässt. */
    val opener get() = type == 2
    val locked get() = !opener && state == 1
    val moving get() = if (opener) state == 7 else state in setOf(2, 4, 7)
    val doorOpen get() = doorState == 3
    /** Meldet das Schloss etwas, das man sich ansehen muss? */
    val trouble get() = !opener && state in setOf(0, 254, 255)
}

data class NukiState(
    val configured: Boolean = false, val loaded: Boolean = false, val locks: List<NukiLock> = emptyList(), val error: String? = null,
) : java.io.Serializable

enum class NukiAction(val code: Int) { UNLOCK(1), LOCK(2), UNLATCH(3) }

/**
 * Nuki über die Web API mit dem Token des Nutzers. Fragt nur ab, solange die App vorne ist.
 * Der Stand wird absichtlich nicht zwischengespeichert: ein alter „Verriegelt“ wäre schlimmer als keiner.
 */
class NukiController(private val prefs: Prefs, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(NukiState())
    val state: StateFlow<NukiState> = _state.asStateFlow()
    private var job: Job? = null
    @Volatile private var visible = false
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    fun setVisible(v: Boolean) { if (visible != v) { visible = v; applyEnabled() } }

    @Synchronized fun applyEnabled() {
        job?.cancel(); job = null
        val on = prefs.nukiEnabled && prefs.nukiToken.isNotBlank()
        if (!on) { _state.value = NukiState(); return }
        // Beim Verlassen vergessen: nach der Rückkehr erst wieder zeigen, was wirklich gilt
        _state.value = NukiState(configured = true)
        if (visible) job = scope.launch { while (isActive) { load(); delay(20_000) } }
    }

    private suspend fun load() {
        try {
            val list = parse(JSONArray(call("GET", "/smartlock")))
            _state.update { if (it.configured) it.copy(loaded = true, locks = list, error = null) else it }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Laden: ${e.message}")
            _state.update { if (it.configured) it.copy(loaded = false, locks = it.locks.map { l -> l.copy(online = false) }, error = e.message ?: "Nuki nicht erreichbar") else it }
        }
    }

    fun act(lock: NukiLock, action: NukiAction) {
        scope.launch {
            try {
                call("POST", "/smartlock/${lock.id}/action", JSONObject().put("action", action.code))
                // Das Schloss braucht ein paar Sekunden; den Erfolg meldet erst der neue Stand
                repeat(4) { delay(2500); load() }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Schalten: ${e.message}")
                SwitchFeedback.fail("nuki:${lock.id}")
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun call(method: String, path: String, json: JSONObject? = null): String {
        val req = Request.Builder().url("https://api.nuki.io$path").header("Authorization", "Bearer ${prefs.nukiToken}").header("Accept", "application/json")
            .method(method, json?.toString()?.toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (r.isSuccessful) text else throw IOException(when (r.code) {
                401, 403 -> "Nuki lehnt den Token ab oder ihm fehlt ein Recht"
                402 -> "Nuki meldet: kein aktives Abo für das Schalten"
                429 -> "Zu viele Anfragen an Nuki"
                else -> "Nuki meldet Fehler ${r.code}"
            })
        }
    }

    companion object {
        private const val TAG = "Nuki"

        fun parse(a: JSONArray): List<NukiLock> = (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val s = o.optJSONObject("state") ?: JSONObject()
            NukiLock(o.getLong("smartlockId"), o.optString("name").ifBlank { "Schloss" }, o.optInt("type"), s.optInt("state", 255), s.optInt("doorState", 0),
                s.optBoolean("batteryCritical"), s.optInt("batteryCharge", -1).takeIf { it in 1..100 }, o.optInt("serverState") == 0)
        }
    }
}

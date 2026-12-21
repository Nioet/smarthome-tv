package de.oettlin.smarthometv.homeconnect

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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Laufende Anmeldung: Code, den man am Handy eingibt. */
data class HcLogin(val userCode: String, val verifyUri: String, val verifyUriComplete: String) : java.io.Serializable

/** Erinnerungen (Entkalken, Reinigen …) sind keine Störung. */
fun isReminder(key: String): Boolean {
    val s = key.substringAfterLast('.')
    return listOf("DescalingIn", "CleaningIn", "CalcNCleanIn", "ShouldBe", "WaterFilterShouldBeChanged").any { s.startsWith(it) || s.contains(it) }
}

data class HcAppliance(val haId: String, val name: String, val brand: String, val type: String, val connected: Boolean) : java.io.Serializable

/** Ein beliebiges Home-Connect-Gerät (Geschirrspüler, Waschmaschine …) mit den allgemeinen Werten. */
data class HcDevice(
    val appliance: HcAppliance,
    val power: String? = null,
    val operation: String? = null,
    val program: String? = null,
    /** Name des Programms in der Sprache des Kontos (Home Connect liefert ihn mit Accept-Language: de-DE). */
    val programName: String? = null,
    val progress: Int? = null,
    val remaining: Int? = null,   // Sekunden
    val door: String? = null,
    val finished: Boolean = false,
) : java.io.Serializable {
    val isOn get() = power?.endsWith(".On") == true
    val running get() = operation?.endsWith(".Run") == true
}

data class HcState(
    val configured: Boolean = false,
    val loggedIn: Boolean = false,
    val loaded: Boolean = false,        // Werte aller Geräte einmal vollständig geladen
    val login: HcLogin? = null,
    val appliance: HcAppliance? = null,
    val coffeeMakers: List<HcAppliance> = emptyList(), // alle Kaffeevollautomaten im Konto
    val devices: Map<String, HcDevice> = emptyMap(),   // alle Geräte im Konto (haId → Werte)
    val hidden: Set<String> = emptySet(),              // auf der Startseite ausgeblendet
    val power: String? = null,          // BSH.Common.EnumType.PowerState.On / Standby / Off
    val operation: String? = null,      // BSH.Common.EnumType.OperationState.Ready / Run / ...
    val remoteStart: Boolean = false,
    val programs: List<String> = emptyList(),
    val activeProgram: String? = null,
    val progress: Int? = null,
    val alerts: Map<String, String> = emptyMap(), // Ereignis-Schlüssel → EventPresentState
    val alertLevels: Map<String, String> = emptyMap(), // Ereignis-Schlüssel → hint / warning / alert / critical
    val dismissed: Set<String> = emptySet(),           // vom Nutzer weggedrückt
    val error: String? = null,
    val secretCheck: String? = null, // Ergebnis der Prüfung des Client Secret
) : java.io.Serializable {
    val isOn get() = power?.endsWith(".On") == true
    val running get() = operation?.endsWith(".Run") == true
    /** Aktive Meldungen (Wassertank leer usw.). */
    val activeAlerts get() = alerts.filterValues { it.endsWith(".Present") }.keys.filter { it !in dismissed }
    /** Echte Störungen (rot); Hinweise wie "bald entkalken" zählen nicht dazu. */
    val problems get() = activeAlerts.filter { alertLevels[it] != "hint" && !isReminder(it) }
    val hints get() = activeAlerts - problems.toSet()
}

/**
 * Home Connect (Bosch/Siemens) über die offizielle Cloud-Schnittstelle.
 * Anmeldung per OAuth Device Flow: Der TV zeigt einen Code, man bestätigt am Handy.
 * Damit die 1000 Anfragen pro Tag reichen, kommen Änderungen über den Ereignis-Kanal (SSE),
 * nicht durch ständiges Nachfragen.
 */
class HomeConnectController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(HcState(configured = enabled(), loggedIn = loggedIn(), dismissed = prefs.hcDismissed,
        hidden = prefs.hcHidden ?: emptySet()))
    val state: StateFlow<HcState> = _state.asStateFlow()
    private var job: Job? = null
    /** Wird aufgerufen, wenn das Gerät feststeht oder wechselt (HomeKit-Brücke neu aufbauen). */
    var onApplianceChanged: (() -> Unit)? = null
    private var loginJob: Job? = null

    init {
        if (enabled() && loggedIn()) start()
    }

    private fun enabled() = prefs.hcEnabled && prefs.hcClientId.isNotBlank()

    /** Ein- oder Ausschalten der Funktion übernehmen. */
    fun applyEnabled() {
        if (enabled()) {
            update { it.copy(configured = true) }
            if (loggedIn() && job?.isActive != true) start()
        } else {
            job?.cancel(); loginJob?.cancel()
            update { it.copy(configured = false, login = null) }
        }
    }

    private fun loggedIn() = prefs.hcRefreshToken.isNotBlank() || prefs.hcAccessToken.isNotBlank()

    private fun update(f: (HcState) -> HcState) {
        _state.value = f(_state.value)
    }

    fun reconfigure() {
        update { it.copy(configured = enabled(), error = null) }
    }

    // ---------------------------------------------------------------- Anmeldung

    fun startLogin() {
        loginJob?.cancel()
        loginJob = scope.launch {
            try {
                val res = JSONObject(form("$AUTH/device_authorization",
                    mapOf("client_id" to prefs.hcClientId, "scope" to SCOPES)))
                val login = HcLogin(
                    res.getString("user_code"),
                    res.getString("verification_uri"),
                    res.optString("verification_uri_complete", res.getString("verification_uri")),
                )
                update { it.copy(login = login, error = null) }
                var interval = res.optInt("interval", 5).coerceAtLeast(5)
                val deadline = System.currentTimeMillis() + res.optInt("expires_in", 300) * 1000L
                while (isActive && System.currentTimeMillis() < deadline) {
                    delay(interval * 1000L)
                    val r = try {
                        form("$AUTH/token", mapOf(
                            "grant_type" to "device_code",
                            "device_code" to res.getString("device_code"),
                            "client_id" to prefs.hcClientId,
                        ))
                    } catch (e: HttpError) {
                        when (errorCode(e.body)) {
                            "authorization_pending" -> continue
                            "slow_down" -> { interval += 5; continue }
                            else -> throw IOException(errorText(e.body))
                        }
                    }
                    saveTokens(JSONObject(r))
                    update { it.copy(login = null, loggedIn = true, error = null) }
                    start()
                    return@launch
                }
                update { it.copy(login = null, error = "Anmeldung abgelaufen – bitte neu starten") }
            } catch (e: Exception) {
                Log.w(TAG, "Anmeldung fehlgeschlagen", e)
                update { it.copy(login = null, error = "Anmeldung fehlgeschlagen: ${e.message}") }
            }
        }
    }

    /** Prüft das Client Secret, indem die Anmeldung einmal erneuert wird. */
    fun verifySecret() = scope.launch {
        if (prefs.hcClientSecret.isBlank() || prefs.hcRefreshToken.isBlank()) return@launch
        update { it.copy(secretCheck = "Prüfe Secret …") }
        try {
            token(force = true)
            update { it.copy(secretCheck = "Secret stimmt ✓ – die Anmeldung erneuert sich jetzt selbst", error = null) }
        } catch (e: HttpError) {
            update { it.copy(secretCheck = "Secret wird nicht angenommen: ${errorText(e.body)}") }
        } catch (e: Exception) {
            update { it.copy(secretCheck = "Prüfung fehlgeschlagen: ${e.message}") }
        }
    }

    /** Alle aktuellen Meldungen wegdrücken. Sie kommen erst wieder, wenn die Maschine sie aufhebt und neu meldet. */
    fun dismissAlerts() {
        val now = _state.value.alerts.filterValues { it.endsWith(".Present") }.keys
        val d = _state.value.dismissed + now
        prefs.hcDismissed = d
        update { it.copy(dismissed = d) }
    }

    fun logout() {
        job?.cancel(); loginJob?.cancel()
        prefs.hcAccessToken = ""; prefs.hcRefreshToken = ""; prefs.hcExpiresAt = 0; prefs.hcHaId = ""
        _state.value = HcState(configured = enabled())
    }

    private fun saveTokens(t: JSONObject) {
        prefs.hcAccessToken = t.getString("access_token")
        t.optString("refresh_token").takeIf { it.isNotBlank() }?.let { prefs.hcRefreshToken = it }
        prefs.hcExpiresAt = System.currentTimeMillis() + t.optLong("expires_in", 86400) * 1000L
    }

    /** Gültiges Zugangs-Token; erneuert es rechtzeitig (dafür ist das Client Secret nötig). */
    private fun token(force: Boolean = false): String {
        val soon = System.currentTimeMillis() > prefs.hcExpiresAt - 10 * 60_000L
        if ((force || soon) && prefs.hcRefreshToken.isNotBlank()) {
            if (prefs.hcClientSecret.isBlank()) {
                if (System.currentTimeMillis() > prefs.hcExpiresAt) throw IOException("Anmeldung abgelaufen – Client Secret eintragen, dann hält sie dauerhaft")
            } else {
                saveTokens(JSONObject(form("$AUTH/token", mapOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to prefs.hcRefreshToken,
                    "client_secret" to prefs.hcClientSecret,
                ))))
            }
        }
        return prefs.hcAccessToken
    }

    // ---------------------------------------------------------------- Gerät und Ereignisse

    /** Zeitpunkt, zu dem zuletzt alle Geräte frisch geladen wurden (für die Einblendungen nach dem Aufwachen). */
    @Volatile var freshAt = 0L

    /** Bildschirm wieder an: Der Ereigniskanal kann im Standby tot sein, ohne dass es auffällt – sofort neu verbinden und laden. */
    fun wake() { if (_state.value.loggedIn) start() }

    fun start() {
        job?.cancel()
        job = scope.launch {
            var backoff = 30_000L
            while (isActive) {
                try {
                    if (_state.value.appliance == null) findAppliance() ?: return@launch
                    loadAll()
                    freshAt = System.currentTimeMillis()
                    update { it.copy(loaded = true) }
                    backoff = 30_000L
                    stream() // läuft, bis die Verbindung abreißt
                } catch (e: Exception) {
                    Log.w(TAG, "Home Connect", e)
                    update { it.copy(error = e.message) }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(15 * 60_000L)
            }
        }
    }

    private fun findAppliance(): HcAppliance? {
        val list = JSONObject(api("GET", "/api/homeappliances")).getJSONObject("data").getJSONArray("homeappliances")
        val all = (0 until list.length()).map { list.getJSONObject(it) }
        all.forEach { Log.d(TAG, "Gerät ${it.optString("type")} '${it.optString("name")}' verbunden=${it.optBoolean("connected")}") }
        val makers = all.filter { it.optString("type") == "CoffeeMaker" }.map { o ->
            HcAppliance(o.getString("haId"), o.optString("name", "Kaffeevollautomat"), o.optString("brand"),
                o.optString("type"), o.optBoolean("connected"))
        }
        val apps = all.map { o ->
            HcAppliance(o.getString("haId"), o.optString("name", o.optString("type")), o.optString("brand"),
                o.optString("type"), o.optBoolean("connected"))
        }
        update { s -> s.copy(coffeeMakers = makers, devices = apps.associate { a -> a.haId to (s.devices[a.haId]?.copy(appliance = a) ?: HcDevice(a)) }) }
        // Gewähltes Gerät; sonst das mit „WT“ im Namen, sonst das erste
        val a = makers.firstOrNull { it.haId == prefs.hcHaId }
            ?: makers.firstOrNull { "WT" in it.name }
            ?: makers.firstOrNull()
        if (a == null) {
            update { it.copy(error = "Kein Kaffeevollautomat im Home-Connect-Konto gefunden (${all.size} Geräte)") }
            return null
        }
        if (prefs.hcHaId != a.haId) prefs.hcHaId = a.haId
        // Erstes Mal: weitere Kaffeevollautomaten (z. B. anderer Haushalt im selben Konto) ausblenden
        if (prefs.hcHidden == null) {
            val h = makers.filter { it.haId != a.haId }.map { it.haId }.toSet()
            prefs.hcHidden = h
            update { it.copy(hidden = h) }
        }
        update { it.copy(appliance = a, error = null) }
        onApplianceChanged?.invoke()
        return a
    }

    /** Anderes Gerät wählen: Zustand verwerfen und neu verbinden. */
    fun selectAppliance(haId: String) {
        if (haId == _state.value.appliance?.haId) return
        prefs.hcHaId = haId
        update {
            it.copy(appliance = null, power = null, operation = null, remoteStart = false, programs = emptyList(),
                activeProgram = null, progress = null, alerts = emptyMap(), alertLevels = emptyMap(), error = null)
        }
        start()
    }

    /** Gerät auf der Startseite zeigen oder ausblenden. */
    fun setHidden(haId: String, hide: Boolean) {
        val h = if (hide) _state.value.hidden + haId else _state.value.hidden - haId
        prefs.hcHidden = h
        update { it.copy(hidden = h) }
        if (!hide) scope.launch { runCatching { loadDevice(haId) } }
    }

    /** Allgemeine Werte eines (nicht gewählten) Geräts laden: Zustand, Einstellungen, laufendes Programm. */
    private fun loadDevice(ha: String) {
        val d = _state.value.devices[ha] ?: return
        if (!d.appliance.connected) return
        for ((path, field) in listOf("status" to "status", "settings" to "settings")) {
            runCatching {
                val arr = JSONObject(api("GET", "/api/homeappliances/$ha/$path")).getJSONObject("data").getJSONArray(field)
                for (i in 0 until arr.length()) arr.getJSONObject(i).let { applyDevice(ha, it.getString("key"), it.opt("value")) }
            }
        }
        runCatching {
            val p = JSONObject(api("GET", "/api/homeappliances/$ha/programs/active")).getJSONObject("data")
            applyDevice(ha, "BSH.Common.Root.ActiveProgram", p.optString("key"), p.optString("name").takeIf { it.isNotBlank() })
            p.optJSONArray("options")?.let { o -> for (i in 0 until o.length()) o.getJSONObject(i).let { applyDevice(ha, it.getString("key"), it.opt("value")) } }
        }
    }

    /** Deutschen Namen des laufenden Programms holen (eine Anfrage, nur wenn ein Ereignis ihn nicht mitbrachte). */
    private fun loadProgramName(ha: String) {
        val p = JSONObject(api("GET", "/api/homeappliances/$ha/programs/active")).getJSONObject("data")
        val name = p.optString("name").takeIf { it.isNotBlank() } ?: return
        update { s -> val d = s.devices[ha] ?: return@update s
            if (d.program != p.optString("key")) s else s.copy(devices = s.devices + (ha to d.copy(programName = name))) }
    }

    /** Allgemeine Werte für die Geräteliste (alle Geräte, auch der gewählte Kaffeevollautomat). */
    private fun applyDevice(ha: String, key: String, value: Any?, display: String? = null) {
        val v = value?.toString()
        update { s ->
            val d = s.devices[ha] ?: return@update s
            val n = when {
                key == "BSH.Common.Setting.PowerState" -> d.copy(power = v)
                key == "BSH.Common.Status.OperationState" -> d.copy(operation = v,
                    finished = v?.endsWith(".Finished") == true,
                    progress = if (v?.endsWith(".Run") == true) d.progress else null,
                    remaining = if (v?.endsWith(".Run") == true || v?.endsWith(".DelayedStart") == true) d.remaining else null)
                key == "BSH.Common.Status.DoorState" -> d.copy(door = v)
                key == "BSH.Common.Root.ActiveProgram" -> {
                    val prog = v?.takeIf { it.isNotBlank() && it != "null" }
                    // Ohne mitgelieferten Namen (Ereignis): einmal beim Gerät nachfragen
                    if (prog != null && display == null && prog != d.program) scope.launch { runCatching { loadProgramName(ha) } }
                    d.copy(program = prog, programName = if (prog == null) null else display ?: d.programName.takeIf { prog == d.program })
                }
                key == "BSH.Common.Option.ProgramProgress" -> d.copy(progress = (value as? Number)?.toInt())
                key == "BSH.Common.Option.RemainingProgramTime" -> d.copy(remaining = (value as? Number)?.toInt())
                key == "BSH.Common.Event.ProgramFinished" -> d.copy(finished = v?.endsWith(".Present") == true)
                else -> return@update s
            }
            s.copy(devices = s.devices + (ha to n))
        }
    }

    /** Ein anderes Gerät ein- oder ausschalten (Kaffeevollautomat: Standby, sonst Aus). */
    fun setDevicePower(ha: String, on: Boolean) = act {
        val d = _state.value.devices[ha] ?: return@act
        val value = if (on) "BSH.Common.EnumType.PowerState.On"
            else if (d.appliance.type == "CoffeeMaker") "BSH.Common.EnumType.PowerState.Standby" else "BSH.Common.EnumType.PowerState.Off"
        applyDevice(ha, "BSH.Common.Setting.PowerState", value)
        try {
            api("PUT", "/api/homeappliances/$ha/settings/BSH.Common.Setting.PowerState",
                JSONObject().put("data", JSONObject().put("key", "BSH.Common.Setting.PowerState").put("value", value)).toString())
        } catch (e: Exception) {
            applyDevice(ha, "BSH.Common.Setting.PowerState", d.power)
            de.oettlin.smarthometv.SwitchFeedback.fail("hc:$ha")
            throw e
        }
    }

    /** Einmal alles laden (nach dem Start und nach jedem Neuverbinden): wenige Anfragen. */
    private fun loadAll() {
        // Sichtbare weitere Geräte
        _state.value.devices.keys.filter { it != _state.value.appliance?.haId && it !in _state.value.hidden }
            .forEach { runCatching { loadDevice(it) } }
        val ha = _state.value.appliance?.haId ?: return
        tryItems("/api/homeappliances/$ha/status", "status")
        tryItems("/api/homeappliances/$ha/settings", "settings")
        runCatching {
            val arr = JSONObject(api("GET", "/api/homeappliances/$ha/programs/available")).getJSONObject("data").getJSONArray("programs")
            val keys = (0 until arr.length()).map { arr.getJSONObject(it).getString("key") }
            update { it.copy(programs = keys) }
        }
        runCatching {
            val d = JSONObject(api("GET", "/api/homeappliances/$ha/programs/active")).getJSONObject("data")
            apply("BSH.Common.Root.ActiveProgram", d.optString("key"))
        }.onFailure { update { it.copy(activeProgram = null, progress = null) } }
        update { it.copy(error = null) }
    }

    private fun tryItems(path: String, field: String) {
        try {
            val arr = JSONObject(api("GET", path)).getJSONObject("data").getJSONArray(field)
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { apply(it.getString("key"), it.opt("value")) }
        } catch (e: HttpError) {
            // 409: Gerät gerade offline – kommt über den Ereignis-Kanal nach
            if (e.code != 409) throw e
            update { s -> s.copy(appliance = s.appliance?.copy(connected = false)) }
        }
    }

    /** Server-Sent Events: ein offener Kanal zählt nur als eine Anfrage. */
    private fun stream() {
        val c = URL("$BASE/api/homeappliances/events").openConnection() as HttpURLConnection
        c.setRequestProperty("Authorization", "Bearer ${token()}")
        c.setRequestProperty("Accept", "text/event-stream")
        c.connectTimeout = 15_000
        c.readTimeout = 90_000 // Keep-Alive kommt etwa alle 55 s: länger still = Verbindung tot
        if (c.responseCode == 401) { token(force = true); throw IOException("Token erneuert") }
        if (c.responseCode !in 200..299) throw HttpError(c.responseCode, c.errorStream?.bufferedReader()?.readText() ?: "")
        // Der offene Kanal sagt nichts darüber, ob die Maschine online ist (das melden CONNECTED/DISCONNECTED)
        c.inputStream.bufferedReader().use { r ->
            // Kanal für alle Geräte: "id:" nennt das Gerät (haId), "data:" folgt danach
            var event = ""; var id = ""; val data = StringBuilder()
            while (true) {
                val line = r.readLine() ?: break
                when {
                    line.startsWith("event:") -> event = line.substring(6).trim()
                    line.startsWith("id:") -> id = line.substring(3).trim()
                    line.startsWith("data:") -> data.append(line.substring(5).trim())
                    line.isEmpty() -> {
                        if (event.isNotEmpty()) handle(event, data.toString(), id)
                        event = ""; id = ""; data.setLength(0)
                    }
                }
            }
        }
        c.disconnect()
    }

    private fun handle(event: String, data: String, ha: String) {
        if (event != "KEEP-ALIVE") Log.d(TAG, "Ereignis $event ${ha.takeLast(6)}")
        // Ereignisse anderer Geräte: nur die allgemeinen Werte
        if (ha.isNotEmpty() && ha != _state.value.appliance?.haId) {
            when (event) {
                "CONNECTED", "PAIRED", "DISCONNECTED", "DEPAIRED" -> update { s ->
                    val d = s.devices[ha] ?: return@update s
                    s.copy(devices = s.devices + (ha to d.copy(appliance = d.appliance.copy(connected = event == "CONNECTED" || event == "PAIRED"))))
                }.also { if (event == "CONNECTED" && ha !in _state.value.hidden) scope.launch { runCatching { loadDevice(ha) } } }
                "STATUS", "NOTIFY", "EVENT" -> runCatching {
                    val items = JSONObject(data).getJSONArray("items")
                    for (i in 0 until items.length()) items.getJSONObject(i).let {
                        applyDevice(ha, it.getString("key"), it.opt("value"), it.optString("displayvalue").takeIf { d -> d.isNotBlank() })
                    }
                }
            }
            return
        }
        when (event) {
            "CONNECTED", "PAIRED" -> { update { s -> s.copy(appliance = s.appliance?.copy(connected = true)) }; scope.launch { runCatching { loadAll() } } }
            "DISCONNECTED", "DEPAIRED" -> update { s -> s.copy(appliance = s.appliance?.copy(connected = false)) }
            "STATUS", "NOTIFY", "EVENT" -> runCatching {
                val items = JSONObject(data).getJSONArray("items")
                for (i in 0 until items.length()) items.getJSONObject(i).let { o ->
                    val key = o.getString("key")
                    o.optString("level").takeIf { it.isNotBlank() }?.let { lvl -> update { s -> s.copy(alertLevels = s.alertLevels + (key to lvl)) } }
                    apply(key, o.opt("value"))
                }
            }
        }
    }

    private fun apply(key: String, value: Any?) {
        _state.value.appliance?.haId?.let { applyDevice(it, key, value) }
        val v = value?.toString()
        Log.d(TAG, "Wert $key = $v")
        when {
            key == "BSH.Common.Setting.PowerState" -> update { it.copy(power = v) }
            key == "BSH.Common.Status.OperationState" -> update {
                it.copy(operation = v, progress = if (v?.endsWith(".Run") == true) it.progress else null)
            }
            key == "BSH.Common.Status.RemoteControlStartAllowed" -> update { it.copy(remoteStart = value == true || v == "true") }
            key == "BSH.Common.Root.ActiveProgram" -> update { it.copy(activeProgram = v?.takeIf { s -> s.isNotBlank() && s != "null" }) }
            key == "BSH.Common.Option.ProgramProgress" -> update { it.copy(progress = (value as? Number)?.toInt()) }
            ".Event." in key && v != null -> {
                // Hebt die Maschine eine weggedrückte Meldung auf, darf sie beim nächsten Mal wieder erscheinen
                if (!v.endsWith(".Present") && key in _state.value.dismissed) {
                    val d = _state.value.dismissed - key
                    prefs.hcDismissed = d
                    update { it.copy(dismissed = d) }
                }
                update { it.copy(alerts = it.alerts + (key to v)) }
            }
        }
    }

    // ---------------------------------------------------------------- Steuern

    fun setPower(on: Boolean) = act {
        val value = if (on) "BSH.Common.EnumType.PowerState.On" else "BSH.Common.EnumType.PowerState.Standby"
        val before = _state.value.power
        update { it.copy(power = value) }
        try {
            put("/settings/BSH.Common.Setting.PowerState",
                JSONObject().put("data", JSONObject().put("key", "BSH.Common.Setting.PowerState").put("value", value)))
            Log.d(TAG, "PowerState gesetzt: $value")
        } catch (e: Exception) {
            update { it.copy(power = before) }
            _state.value.appliance?.haId?.let { ha -> de.oettlin.smarthometv.SwitchFeedback.fail("hc:$ha") }
            throw e
        }
        // Den tatsächlichen Zustand nachlesen (die Maschine spült erst und braucht etwas)
        delay(8_000)
        reloadPower()
    }

    /** Aktuellen Ein/Aus-Zustand direkt beim Gerät nachfragen. */
    fun reloadPower() {
        val ha = _state.value.appliance?.haId ?: return
        runCatching {
            val d = JSONObject(api("GET", "/api/homeappliances/$ha/settings/BSH.Common.Setting.PowerState")).getJSONObject("data")
            apply(d.getString("key"), d.opt("value"))
        }.onFailure { Log.w(TAG, "PowerState lesen", it) }
        runCatching {
            val d = JSONObject(api("GET", "/api/homeappliances/$ha/status/BSH.Common.Status.OperationState")).getJSONObject("data")
            apply(d.getString("key"), d.opt("value"))
        }
    }

    fun refreshNow() = scope.launch { runCatching { loadAll(); reloadPower() }.onFailure { Log.w(TAG, "Neu laden", it) } }

    fun startProgram(key: String) = act {
        put("/programs/active", JSONObject().put("data", JSONObject().put("key", key)))
        update { it.copy(activeProgram = key) }
    }

    private fun put(path: String, body: JSONObject) {
        val ha = _state.value.appliance?.haId ?: throw IOException("Kein Gerät")
        api("PUT", "/api/homeappliances/$ha$path", body.toString())
    }

    private fun act(block: suspend () -> Unit) = scope.launch {
        try {
            block()
            update { it.copy(error = null) }
        } catch (e: HttpError) {
            Log.w(TAG, "Befehl abgelehnt: ${e.code} ${errorText(e.body)}")
            // 409 „offline“: Maschine ist nicht mit der Home-Connect-Cloud verbunden, auch so anzeigen
            val offline = e.code == 409 && "offline" in e.body.lowercase()
            update { s -> s.copy(error = errorText(e.body), appliance = if (offline) s.appliance?.copy(connected = false) else s.appliance) }
        } catch (e: Exception) {
            update { it.copy(error = e.message) }
        }
    }

    // ---------------------------------------------------------------- HTTP

    private class HttpError(val code: Int, val body: String) : IOException("HTTP $code")

    private fun api(method: String, path: String, body: String? = null, retry: Boolean = true): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("Authorization", "Bearer ${token()}")
        c.setRequestProperty("Accept", "application/vnd.bsh.sdk.v1+json")
        c.setRequestProperty("Accept-Language", "de-DE")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/vnd.bsh.sdk.v1+json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        if (code == 401 && retry) { c.disconnect(); token(force = true); return api(method, path, body, retry = false) }
        if (code !in 200..299) throw HttpError(code, c.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
        return (if (code == 204) "" else c.inputStream.bufferedReader().use { it.readText() }).also { c.disconnect() }
    }

    private fun form(url: String, params: Map<String, String>): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val body = params.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) throw HttpError(code, c.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    private fun errorCode(body: String) = runCatching { JSONObject(body).optString("error") }.getOrDefault("")

    private fun errorText(body: String): String = runCatching {
        val o = JSONObject(body)
        o.optJSONObject("error")?.let { it.optString("description").ifBlank { it.optString("key") } }
            ?: o.optString("error_description").ifBlank { o.optString("error") }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: body.take(120)

    companion object {
        private const val TAG = "HomeConnect"
        const val BASE = "https://api.home-connect.com"
        private const val AUTH = "$BASE/security/oauth"
        private const val SCOPES = "IdentifyAppliance Monitor Control Settings"
    }
}

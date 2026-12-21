package de.oettlin.smarthometv.midea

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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ComfeeState(
    val configured: Boolean = false,
    val online: Boolean = false,
    val status: DehumidifierProtocol.Status? = null,
    val error: String? = null,
    val lastUpdate: Long = 0,
) : java.io.Serializable

/**
 * Fragt den Comfee-Luftentfeuchter regelmäßig ab und nimmt Befehle von
 * Oberfläche und HomeKit-Brücke entgegen.
 */
class ComfeeController(private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(ComfeeState(configured = prefs.comfeeConfigured))
    val state: StateFlow<ComfeeState> = _state.asStateFlow()

    /** Wird bei jeder Änderung aufgerufen (für HomeKit-Benachrichtigungen). */
    var onChange: (() -> Unit)? = null

    private var client: MideaLanClient? = null
    private val lock = Mutex()
    private var pollJob: Job? = null

    init {
        startPolling()
    }

    fun reconfigure() {
        client?.close()
        client = null
        _state.value = ComfeeState(configured = prefs.comfeeConfigured)
        startPolling()
    }

    private fun startPolling() {
        pollJob?.cancel()
        if (!prefs.comfeeConfigured) return
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun clientOrCreate(): MideaLanClient =
        client ?: MideaLanClient(
            prefs.comfeeIp, MideaLanClient.PORT,
            prefs.comfeeId, prefs.comfeeToken, prefs.comfeeKey
        ).also { client = it }

    suspend fun refresh() = execute(DehumidifierProtocol.statusCommand())

    /** Befehle, die noch unterwegs sind: so lange überschreibt eine Abfrage die sofortige Anzeige nicht. */
    private val pending = java.util.concurrent.atomic.AtomicInteger(0)

    private suspend fun execute(frame: ByteArray, command: Boolean = false, onFail: () -> Unit = {}) = lock.withLock {
        if (command) pending.decrementAndGet()
        try {
            val frames = clientOrCreate().request(frame)
            val status = frames.firstNotNullOfOrNull { DehumidifierProtocol.parse(it) }
            if (status != null) {
                publish(status, null)
            } else {
                // Antwort ohne Status (z. B. nach Setzbefehl): Status nachladen
                val again = clientOrCreate().request(DehumidifierProtocol.statusCommand())
                publish(again.firstNotNullOfOrNull { DehumidifierProtocol.parse(it) }, null)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Comfee nicht erreichbar", e)
            onFail()
            _state.value = _state.value.copy(online = false, error = e.message ?: e.javaClass.simpleName)
            onChange?.invoke()
        }
    }

    private fun publish(status: DehumidifierProtocol.Status?, error: String?) {
        if (pending.get() > 0) return
        _state.value = ComfeeState(
            configured = true,
            online = status != null,
            status = status ?: _state.value.status,
            error = error ?: if (status == null) "Unbekannte Antwort" else null,
            lastUpdate = System.currentTimeMillis(),
        )
        onChange?.invoke()
    }

    // ---------- Befehle ----------

    private fun current() = _state.value.status

    private fun send(
        on: Boolean = current()?.on ?: false,
        mode: Int = current()?.mode?.takeIf { it in 1..4 } ?: DehumidifierProtocol.MODE_TARGET,
        fan: Int = current()?.fanSpeed?.takeIf { it > 0 } ?: DehumidifierProtocol.FAN_MEDIUM,
        target: Int = current()?.targetHumidity?.takeIf { it in 35..85 } ?: 55,
        ion: Boolean = current()?.ion ?: false,
    ) {
        val before = current()
        // Sofort anzeigen; die Antwort des Geräts bestätigt oder berichtigt es
        if (before != null) _state.value = _state.value.copy(status = before.copy().also {
            it.on = on; it.mode = mode; it.fanSpeed = fan; it.targetHumidity = target; it.ion = ion
        })
        pending.incrementAndGet()
        scope.launch {
            execute(DehumidifierProtocol.setCommand(on, mode, fan, target, ion), command = true) {
                if (before != null) _state.value = _state.value.copy(status = before)
                de.oettlin.smarthometv.SwitchFeedback.fail("comfee")
            }
        }
    }

    fun setPower(on: Boolean) = send(on = on)
    fun setMode(mode: Int) = send(on = true, mode = mode)
    fun setFan(speed: Int) = send(fan = speed)
    fun setTarget(humidity: Int) = send(target = humidity, mode = DehumidifierProtocol.MODE_TARGET)
    fun setIon(ion: Boolean) = send(ion = ion)

    companion object {
        private const val TAG = "Comfee"
        private const val POLL_INTERVAL_MS = 30_000L
    }
}

package de.oettlin.smarthometv

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Geräte, bei denen das Schalten gerade nicht geklappt hat: ihre Kachel meldet das ein paar Sekunden lang. */
object SwitchFeedback {
    private const val SHOW_MS = 4_000L
    /** Geräteschlüssel (wie [DeviceRef.key]) → Zeitpunkt des letzten Fehlers. */
    val failed = MutableStateFlow<Map<String, Long>>(emptyMap())

    fun fail(key: String) {
        val at = System.nanoTime()
        failed.update { it + (key to at) }
        App.instance.scope.launch { delay(SHOW_MS); failed.update { if (it[key] == at) it - key else it } }
    }
}

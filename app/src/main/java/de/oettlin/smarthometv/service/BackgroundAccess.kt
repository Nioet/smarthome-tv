package de.oettlin.smarthometv.service

import android.content.Context
import android.os.PowerManager
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Background access (battery-optimization exemption and RUN_ANY_IN_BACKGROUND).
 *
 * Some TV builds ship no system screen for this, so the app grants it to itself through the
 * TV's own network debugging on loopback (like adb on the computer). The first time, the TV
 * shows "Allow debugging?".
 */
object BackgroundAccess {

    private const val AUTH_TIMEOUT_S = 20L

    fun isAllowed(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)

    /** Runs the grant; returns null on success, otherwise a short user-facing error. */
    suspend fun grant(context: Context): String? = withContext(Dispatchers.IO) {
        val pkg = context.packageName
        try {
            val dir = File(context.filesDir, "adb").apply { mkdirs() }
            val priv = File(dir, "adbkey")
            val pub = File(dir, "adbkey.pub")
            if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
            // Dadb.create blocks until the TV user answers "Allow debugging?" (or forever if the
            // TV never shows it), so it runs on its own thread with a timeout.
            val task = java.util.concurrent.FutureTask {
                Dadb.create("127.0.0.1", 5555, AdbKeyPair.read(priv, pub)).use { adb ->
                    adb.shell("dumpsys deviceidle whitelist +$pkg")
                    adb.shell("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow")
                }
            }
            Thread(task, "bg-access").apply { isDaemon = true }.start()
            try {
                task.get(AUTH_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                return@withContext "Keine Freigabe erhalten. Der TV zeigt \"Debugging erlauben?\" nicht an. Bitte den TV neu starten."
            }
            if (isAllowed(context)) null else "Der TV hat die Ausnahme nicht übernommen."
        } catch (e: Exception) {
            "Keine Verbindung zum Debugging des TVs. Netzwerk-Debugging einschalten und auf dem TV " +
                "\"Debugging erlauben?\" bestätigen. (${e.javaClass.simpleName})"
        }
    }

    /** Runs one shell command through loopback adb and returns its output. Throws on failure. */
    suspend fun shell(context: Context, command: String): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "adb").apply { mkdirs() }
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        val task = java.util.concurrent.FutureTask {
            Dadb.create("127.0.0.1", 5555, AdbKeyPair.read(priv, pub)).use { it.shell(command).allOutput }
        }
        Thread(task, "adb-shell").apply { isDaemon = true }.start()
        try {
            task.get(AUTH_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw java.io.IOException("Keine Freigabe erhalten. Der TV zeigt \"Debugging erlauben?\" nicht an. Bitte den TV neu starten.")
        } catch (e: java.util.concurrent.ExecutionException) {
            throw java.io.IOException("Keine Verbindung zum Debugging des TVs. (${e.cause?.javaClass?.simpleName})")
        }
    }

    /** Manual route if the loopback connection is not possible. */
    fun adbHint(context: Context): String =
        "adb shell dumpsys deviceidle whitelist +${context.packageName}"
}

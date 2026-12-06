package de.oettlin.smarthometv.update

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import de.oettlin.smarthometv.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateState(
    val checking: Boolean = false,
    val latest: String? = null,      // z. B. "0.6.0"
    val newer: Boolean = false,
    val downloading: Int? = null,    // Prozent
    val message: String? = null,
)

/**
 * Sucht neue Versionen in den GitHub-Releases (Nioet/smarthome-tv) und installiert sie.
 * Das Repo ist privat: Dann braucht es einen GitHub-Token mit Leserecht (in den Einstellungen).
 * Installieren übernimmt Android selbst (Bestätigung am TV); Updates klappen nur mit derselben Signatur.
 */
class Updater(private val context: Context, private val prefs: Prefs, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var assetUrl: String? = null

    val currentVersion: String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    val currentCode: Long = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    }.getOrDefault(0)

    fun check() = scope.launch {
        _state.value = UpdateState(checking = true)
        try {
            val c = open("https://api.github.com/repos/$REPO/releases/latest", "application/vnd.github+json")
            when (c.responseCode) {
                200 -> Unit
                404 -> throw java.io.IOException(if (prefs.githubToken.isBlank()) "Repo ist privat: GitHub-Token eintragen" else "Kein Release gefunden oder Token ohne Leserecht")
                401 -> throw java.io.IOException("GitHub-Token wird nicht angenommen")
                else -> throw java.io.IOException("GitHub: HTTP ${c.responseCode}")
            }
            val r = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = r.getString("tag_name").removePrefix("v")
            val assets = r.optJSONArray("assets")
            assetUrl = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("url")
            val newer = compare(tag, currentVersion) > 0 && assetUrl != null
            _state.value = UpdateState(latest = tag, newer = newer,
                message = if (newer) "Version $tag ist verfügbar" else "Aktuell (neueste: $tag)")
        } catch (e: Exception) {
            Log.w(TAG, "Prüfen", e)
            _state.value = UpdateState(message = e.message)
        }
    }

    /** Lädt die APK und öffnet die Installation (Android fragt am TV nach). */
    fun install() = scope.launch {
        val url = assetUrl ?: return@launch
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "smarthome-tv.apk")
            val c = open(url, "application/octet-stream")
            if (c.responseCode !in 200..299) throw java.io.IOException("Download: HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: 1L
            c.inputStream.use { inp ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                    while (inp.read(buf).also { n = it } > 0) {
                        out.write(buf, 0, n); done += n
                        _state.value = _state.value.copy(downloading = (done * 100 / total).toInt().coerceAtMost(100))
                    }
                }
            }
            _state.value = _state.value.copy(downloading = null, message = "Installation läuft – bitte am TV bestätigen")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            context.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "Installieren", e)
            _state.value = _state.value.copy(downloading = null, message = "Fehler: ${e.message}")
        }
    }

    private fun open(url: String, accept: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "smarthome-tv")
        if (prefs.githubToken.isNotBlank()) c.setRequestProperty("Authorization", "Bearer ${prefs.githubToken}")
        return c
    }

    /** Vergleicht "0.10.1" mit "0.9.0" Zahl für Zahl. */
    private fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    companion object {
        private const val TAG = "Updater"
        const val REPO = "Nioet/smarthome-tv"
    }
}

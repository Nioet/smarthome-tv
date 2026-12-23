package de.oettlin.smarthometv.ring

import android.net.Uri
import android.util.Base64
import android.util.Log
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Anmeldung auf Rings eigener Seite (OAuth mit PKCE), in einem normalen Browser am Computer. Die direkte Anmeldung
 * mit Passwort weist Ring vielfach mit 406 ab (auch ohne VPN, siehe dgreif/ring#1883). Der Fernseher zeigt dafür eine kleine Hilfsseite im Heimnetz:
 * Link zu Ring, danach die Adresse der Schlussseite einfügen. Passwort und Code sieht die App nie. Der einmalige Code
 * aus der Adresse nützt ohne [verifier] niemandem, und der verlässt den Fernseher nur Richtung Ring.
 */
class RingWebLogin(hardwareId: String, private val done: (RingWebLogin, String) -> Unit) {
    val verifier = random(32)
    private val state = random(16)
    private val path = SecureRandom().let { r -> "/" + (1..4).map { LETTERS[r.nextInt(LETTERS.length)] }.joinToString("") }
    private val ring: String = Uri.parse("https://oauth.ring.com/oauth/v2/authorize").buildUpon()
        .appendQueryParameter("client_id", CLIENT).appendQueryParameter("response_type", "code").appendQueryParameter("scope", "client")
        .appendQueryParameter("redirect_uri", REDIRECT).appendQueryParameter("state", state).appendQueryParameter("prompt", "login")
        .appendQueryParameter("code_challenge", encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("hardware_id", hardwareId)
        .appendQueryParameter("app_brand", "ring").appendQueryParameter("device_model", "SmarthomeTV").build().toString()

    private var server: ServerSocket? = null
    /** Adresse der Hilfsseite, null ohne Netzwerk. */
    var address: String? = null
        private set
    @Volatile private var tries = 0

    fun open() {
        val ip = lanAddress() ?: return
        val s = runCatching { ServerSocket(PORT, 8, ip) }.recoverCatching { ServerSocket(0, 8, ip) }.getOrNull() ?: return
        server = s
        address = "http://${ip.hostAddress}:${s.localPort}$path"
        Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                Thread { runCatching { c.use { answer(it) } }.onFailure { Log.i("Ring", "Hilfsseite: ${it.javaClass.simpleName}") } }.start()
            }
        }.start()
    }

    fun close() { runCatching { server?.close() }; server = null }

    /** Einmaliger Code aus der eingefügten Adresse, nur wenn sie zu dieser Anmeldung gehört. */
    fun code(text: String): String? = runCatching {
        val u = Uri.parse(text.trim())
        if (u.scheme == "https" && u.host == "ring.com" && u.path == "/signin/callback" && u.getQueryParameter("state") == state)
            u.getQueryParameter("code")?.takeIf { it.isNotBlank() } else null
    }.getOrNull()

    private fun answer(c: Socket) {
        c.soTimeout = 10_000
        val input = c.getInputStream().buffered()
        fun line(): String { val b = StringBuilder(); while (b.length < 8192) { val ch = input.read(); if (ch < 0 || ch == '\n'.code) break; if (ch != '\r'.code) b.append(ch.toChar()) }; return b.toString() }
        val first = line().split(' ')
        var length = 0
        for (i in 0 until 100) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        if (first.size < 2 || first[1] != path || tries > 30) return send(c, 404, "<p>Diese Seite gibt es nicht. Prüfe die Adresse auf dem Fernseher.</p>")
        if (first[0] != "POST") return send(c, 200, form(""))
        tries++
        val body = ByteArray(length.coerceIn(0, 8192)); var n = 0
        while (n < body.size) { val r = input.read(body, n, body.size - n); if (r < 0) break; n += r }
        val pasted = Uri.parse("http://x/?" + String(body, 0, n)).getQueryParameter("adresse") ?: ""
        val code = code(pasted) ?: return send(c, 200, form("Das ist nicht die richtige Adresse. Sie beginnt mit https://ring.com/signin/callback?"))
        tries = 99   // der Code gilt nur einmal
        send(c, 200, "<h1>Fertig</h1><p>Schau auf den Fernseher. Dieses Fenster kannst du schließen.</p>")
        done(this, code)
    }

    private fun form(error: String) = """<h1>Fernseher bei Ring anmelden</h1>
<ol><li><a href="${ring.replace("&", "&amp;")}" target="_blank" rel="noreferrer">Bei Ring anmelden</a> (öffnet einen neuen Tab). E-Mail, Passwort und Code gibst du nur dort ein.</li>
<li>Am Ende steht dort „Browser wird nicht unterstützt“. Das ist richtig so. Kopiere die ganze Adresse oben aus der Adresszeile.</li>
<li>Füge sie hier gleich ein, sie gilt nur kurz:</li></ol>
${if (error.isEmpty()) "" else "<p class=e>$error</p>"}<form method="post"><input name="adresse" autocomplete="off" placeholder="https://ring.com/signin/callback?…" required><button>An den Fernseher senden</button></form>"""

    private fun send(c: Socket, status: Int, content: String) {
        val html = """<!doctype html><html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Ring am Fernseher</title>
<style>body{font:18px/1.5 system-ui;max-width:640px;margin:40px auto;padding:0 20px;color:#16171c}li{margin:12px 0}input{width:100%;box-sizing:border-box;font:inherit;padding:12px;margin:8px 0}button{font:inherit;padding:12px 20px}.e{color:#b3261e}</style>$content</html>""".toByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 $status ${if (status == 200) "OK" else "Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n".toByteArray())
            write(html); flush()
        }
    }

    companion object {
        const val CLIENT = "ring_official_android"
        const val REDIRECT = "https://ring.com/signin/callback"
        private const val PORT = 8377
        private const val LETTERS = "abcdefghkmnpqrstuvwxyz23456789"   // ohne leicht verwechselbare Zeichen
        private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        private fun random(n: Int) = encode(ByteArray(n).also { SecureRandom().nextBytes(it) })
        private fun lanAddress(): Inet4Address? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
        }.getOrNull()
    }
}

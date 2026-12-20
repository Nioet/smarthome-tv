package de.oettlin.smarthometv.bambu

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Kleinster MQTT-3.1.1-Client über TLS, genug für Bambu Lab: verbinden, abonnieren, senden (QoS 0), empfangen.
 * Die Bambu-Cloud hat ein gültiges Zertifikat (normale Prüfung); der Drucker im Heimnetz nur ein eigenes
 * (dann [trustAll], die Verbindung bleibt verschlüsselt, der Zugangscode schützt sie).
 */
class MiniMqtt(
    private val host: String,
    private val port: Int,
    private val clientId: String,
    private val user: String,
    private val password: String,
    private val trustAll: Boolean,
) {
    private var socket: SSLSocket? = null
    private var out: OutputStream? = null
    private var input: DataInputStream? = null
    private var nextId = 1
    @Volatile var lastReceived = 0L
        private set

    fun connect(timeoutMs: Int = 10_000) {
        val factory: SSLSocketFactory = if (trustAll) insecureFactory() else SSLSocketFactory.getDefault() as SSLSocketFactory
        val raw = java.net.Socket()
        raw.connect(InetSocketAddress(host, port), timeoutMs)
        val s = factory.createSocket(raw, host, port, true) as SSLSocket
        s.soTimeout = 90_000  // Ping alle 30 s: 90 s ohne Daten heißt Verbindung tot
        s.startHandshake()
        socket = s; out = s.outputStream; input = DataInputStream(s.inputStream.buffered())

        val body = java.io.ByteArrayOutputStream()
        body.writeStr("MQTT"); body.write(4) // Protokoll 3.1.1
        body.write(0xC2)                      // Benutzer, Passwort, saubere Sitzung
        body.write(0); body.write(60)         // Keep-Alive 60 s
        body.writeStr(clientId); body.writeStr(user); body.writeStr(password)
        send(0x10, body.toByteArray())
        val (type, payload) = readPacket()
        if (type != 0x20) throw IOException("MQTT: unerwartete Antwort $type")
        val rc = payload.getOrNull(1)?.toInt() ?: -1
        if (rc != 0) throw IOException(when (rc) { 4, 5 -> "MQTT: Anmeldung abgelehnt"; else -> "MQTT: Verbindung abgelehnt ($rc)" })
    }

    fun subscribe(topic: String) {
        val body = java.io.ByteArrayOutputStream()
        val id = nextId++
        body.write(id shr 8); body.write(id and 0xFF)
        body.writeStr(topic); body.write(0)
        send(0x82, body.toByteArray())
    }

    fun publish(topic: String, payload: String) {
        val body = java.io.ByteArrayOutputStream()
        body.writeStr(topic); body.write(payload.toByteArray())
        send(0x30, body.toByteArray())
    }

    fun ping() = send(0xC0, ByteArray(0))

    /** Liest bis zur Trennung; ruft [onMessage] für jede Nachricht auf. */
    fun readLoop(onMessage: (topic: String, payload: String) -> Unit) {
        while (true) {
            val (type, p) = readPacket()
            lastReceived = System.currentTimeMillis()
            if (type and 0xF0 == 0x30) {
                val tl = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
                val topic = String(p, 2, tl)
                var off = 2 + tl
                if ((type shr 1) and 3 > 0) off += 2 // Paket-ID bei QoS 1/2
                onMessage(topic, String(p, off, p.size - off))
            }
        }
    }

    fun close() { runCatching { socket?.close() } }

    @Synchronized private fun send(header: Int, body: ByteArray) {
        val o = out ?: throw IOException("MQTT nicht verbunden")
        val buf = java.io.ByteArrayOutputStream()
        buf.write(header)
        var len = body.size
        do { var b = len % 128; len /= 128; if (len > 0) b = b or 0x80; buf.write(b) } while (len > 0)
        buf.write(body)
        o.write(buf.toByteArray()); o.flush()
    }

    private fun readPacket(): Pair<Int, ByteArray> {
        val i = input ?: throw IOException("MQTT nicht verbunden")
        val type = i.read().takeIf { it >= 0 } ?: throw EOFException("MQTT getrennt")
        var mult = 1; var len = 0
        while (true) {
            val b = i.read().takeIf { it >= 0 } ?: throw EOFException("MQTT getrennt")
            len += (b and 0x7F) * mult; mult *= 128
            if (b and 0x80 == 0) break
        }
        val p = ByteArray(len); i.readFully(p)
        return type to p
    }

    private fun java.io.ByteArrayOutputStream.writeStr(s: String) {
        val b = s.toByteArray(); write(b.size shr 8); write(b.size and 0xFF); write(b)
    }

    companion object {
        /** TLS ohne Zertifikatsprüfung: nur für den Drucker im Heimnetz (eigenes Bambu-Zertifikat). */
        fun insecureFactory(): SSLSocketFactory {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            return SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), SecureRandom()) }.socketFactory
        }
    }
}

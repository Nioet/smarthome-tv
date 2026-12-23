package de.oettlin.smarthometv

import android.content.Context
import android.util.Base64
import de.oettlin.smarthometv.service.BackgroundAccess
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup of all settings (Hue, Home Connect, Comfee, HomeKit pairing, ...).
 *
 * File format: text "SHTV1:" + base64(salt[16] | iv[12] | AES-256-GCM ciphertext), key from
 * PBKDF2-HMAC-SHA256. The file is written to the shared Download folder through loopback adb
 * (shell storage access), so it survives uninstalling the app.
 */
object Backup {
    const val FILE = "/sdcard/Download/smarthome-tv-backup.enc"
    private const val MAGIC = "SHTV1:"
    private const val ITER = 120_000

    suspend fun save(context: Context, password: String): String {
        val b64 = encrypt(export(context).toString().toByteArray(), password)
        val out = BackgroundAccess.shell(context, "echo '$MAGIC$b64' > $FILE && echo ok")
        if (!out.trim().endsWith("ok")) throw Exception(out.trim().ifBlank { "Schreiben fehlgeschlagen" })
        return "Gespeichert in $FILE"
    }

    suspend fun restore(context: Context, password: String): String {
        val out = BackgroundAccess.shell(context, "cat $FILE").trim()
        if (!out.startsWith(MAGIC)) throw Exception("Kein Backup gefunden unter $FILE")
        val json = try {
            JSONObject(String(decrypt(out.removePrefix(MAGIC), password)))
        } catch (e: javax.crypto.AEADBadTagException) {
            throw Exception("Falsches Passwort oder beschädigte Datei")
        }
        val count = apply(context, json.getJSONObject("prefs"))
        return "$count Einstellungen wiederhergestellt"
    }

    private fun export(context: Context): JSONObject {
        val prefs = JSONObject()
        for ((k, v) in App.instance.prefs.raw.all) {
            if (k == PinLock.KEY || k == PinLock.LEN_KEY) continue // the PIN never leaves the device
            // gilt nur einmal: auf einem zweiten Fernseher meldete es beide ab
            if (k == "tado_refresh" || k == "ring_refresh" || k == "ring_hardware") continue
            val item = JSONObject()
            when (v) {
                is Boolean -> item.put("b", v)
                is Int -> item.put("i", v)
                is Long -> item.put("l", v)
                is Float -> item.put("f", v.toDouble())
                is Set<*> -> item.put("set", JSONArray(v))
                null -> continue
                else -> item.put("s", v.toString())
            }
            prefs.put(k, item)
        }
        return JSONObject().put("format", "smarthome-tv-backup").put("version", 1).put("prefs", prefs)
    }

    private fun apply(context: Context, prefs: JSONObject): Int {
        val raw = App.instance.prefs.raw
        val pinHash = raw.getString(PinLock.KEY, null)
        val pinLen = raw.getInt(PinLock.LEN_KEY, 0)
        val ed = raw.edit().clear()
        if (pinHash != null) { ed.putString(PinLock.KEY, pinHash); if (pinLen > 0) ed.putInt(PinLock.LEN_KEY, pinLen) }
        var n = 0
        for (k in prefs.keys()) {
            if (k == PinLock.KEY || k == PinLock.LEN_KEY) continue
            val it = prefs.getJSONObject(k)
            when {
                it.has("b") -> ed.putBoolean(k, it.getBoolean("b"))
                it.has("i") -> ed.putInt(k, it.getInt("i"))
                it.has("l") -> ed.putLong(k, it.getLong("l"))
                it.has("f") -> ed.putFloat(k, it.getDouble("f").toFloat())
                it.has("set") -> {
                    val a = it.getJSONArray("set")
                    ed.putStringSet(k, (0 until a.length()).map { i -> a.getString(i) }.toSet())
                }
                else -> ed.putString(k, it.optString("s"))
            }
            n++
        }
        ed.commit()
        return n
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(password.toCharArray(), salt, ITER, 256)).encoded, "AES")
    }

    private fun encrypt(data: ByteArray, password: String): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return Base64.encodeToString(salt + iv + c.doFinal(data), Base64.NO_WRAP)
    }

    private fun decrypt(b64: String, password: String): ByteArray {
        val raw = Base64.decode(b64, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, raw.copyOfRange(0, 16)), GCMParameterSpec(128, raw.copyOfRange(16, 28)))
        return c.doFinal(raw, 28, raw.size - 28)
    }
}

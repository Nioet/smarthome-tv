package de.oettlin.smarthometv

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN for the Settings screen. Only a salted PBKDF2 hash is stored (never the PIN itself).
 * Five wrong tries lock the entry for 60 seconds. This protects the UI only: anyone with adb
 * access to the TV can still read the preferences of a debug build.
 */
object PinLock {
    const val KEY = "pin_hash"
    const val MIN = 4
    const val MAX = 8
    private const val ITER = 60_000
    private const val MAX_TRIES = 5
    private const val LOCK_MS = 60_000L

    private var fails = 0
    private var lockedUntil = 0L

    fun isSet(prefs: Prefs) = prefs.raw.getString(KEY, null) != null

    fun set(prefs: Prefs, pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        prefs.raw.edit().putString(KEY, Base64.encodeToString(salt + hash(pin, salt), Base64.NO_WRAP)).apply()
        fails = 0
    }

    fun clear(prefs: Prefs) {
        prefs.raw.edit().remove(KEY).apply()
        fails = 0
    }

    /** Seconds left of the lockout, 0 if entry is allowed. */
    fun lockLeftSec(): Int = ((lockedUntil - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)

    fun verify(prefs: Prefs, pin: String): Boolean {
        if (lockLeftSec() > 0) return false
        val stored = prefs.raw.getString(KEY, null) ?: return true
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(raw.copyOfRange(16, raw.size), hash(pin, raw.copyOfRange(0, 16)))
        if (ok) fails = 0
        else if (++fails >= MAX_TRIES) { fails = 0; lockedUntil = System.currentTimeMillis() + LOCK_MS }
        return ok
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITER, 256)).encoded
}

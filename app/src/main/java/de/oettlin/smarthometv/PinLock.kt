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
    /** Length of the stored PIN (not secret enough to matter, lets the keypad confirm after the last digit). Never backed up. */
    const val LEN_KEY = "pin_len"
    const val MIN = 4
    const val MAX = 8 // still accepted for PINs set by older versions
    /** New PINs are always this long. */
    const val NEW_LEN = 4
    private const val ITER = 60_000
    private const val MAX_TRIES = 5
    private const val LOCK_MS = 60_000L

    private var fails = 0
    private var lockedUntil = 0L

    fun isSet(prefs: Prefs) = prefs.raw.getString(KEY, null) != null

    /** Length of the PIN if known (set since this was added, or confirmed by one correct entry), else null. */
    fun length(prefs: Prefs): Int? = prefs.raw.getInt(LEN_KEY, 0).takeIf { it in MIN..MAX && isSet(prefs) }

    fun set(prefs: Prefs, pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        prefs.raw.edit().putString(KEY, Base64.encodeToString(salt + hash(pin, salt), Base64.NO_WRAP)).putInt(LEN_KEY, pin.length).apply()
        fails = 0
    }

    fun clear(prefs: Prefs) {
        prefs.raw.edit().remove(KEY).remove(LEN_KEY).apply()
        fails = 0
    }

    /** Seconds left of the lockout, 0 if entry is allowed. */
    fun lockLeftSec(): Int = ((lockedUntil - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)

    fun verify(prefs: Prefs, pin: String): Boolean {
        if (lockLeftSec() > 0) return false
        val stored = prefs.raw.getString(KEY, null) ?: return true
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(raw.copyOfRange(16, raw.size), hash(pin, raw.copyOfRange(0, 16)))
        if (ok) { fails = 0; if (length(prefs) == null) prefs.raw.edit().putInt(LEN_KEY, pin.length).apply() }
        else if (++fails >= MAX_TRIES) { fails = 0; lockedUntil = System.currentTimeMillis() + LOCK_MS }
        return ok
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITER, 256)).encoded
}

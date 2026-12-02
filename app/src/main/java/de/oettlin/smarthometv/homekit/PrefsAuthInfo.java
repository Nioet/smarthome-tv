package de.oettlin.smarthometv.homekit;

import android.content.SharedPreferences;
import android.util.Base64;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;

import io.github.hapjava.server.HomekitAuthInfo;

/**
 * Speichert die HomeKit-Kopplungsdaten dauerhaft. Werden sie gelöscht,
 * muss die Brücke in der Home-App neu hinzugefügt werden.
 */
public final class PrefsAuthInfo implements HomekitAuthInfo {

    private static final String P = "hap_";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SharedPreferences prefs;

    public PrefsAuthInfo(SharedPreferences prefs) {
        this.prefs = prefs;
        ensureCreated(prefs);
    }

    /** Legt PIN, MAC, Salt und Schlüssel beim ersten Start an. */
    public static synchronized void ensureCreated(SharedPreferences prefs) {
        if (prefs.contains(P + "pin")) return;
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] key = new byte[32]; // Ed25519-Seed
        RANDOM.nextBytes(key);
        prefs.edit()
                .putString(P + "pin", generatePin())
                .putString(P + "mac", generateMac())
                .putString(P + "salt", new BigInteger(1, salt).toString())
                .putString(P + "key", Base64.encodeToString(key, Base64.NO_WRAP))
                .apply();
    }

    /** PIN für die Home-App, Format 123-45-678. */
    public static String pin(SharedPreferences prefs) {
        ensureCreated(prefs);
        return prefs.getString(P + "pin", "");
    }

    public static boolean isPaired(SharedPreferences prefs) {
        for (String k : prefs.getAll().keySet()) if (k.startsWith(P + "user_")) return true;
        return false;
    }

    /** Alle Kopplungsdaten löschen (Brücke danach in Home neu hinzufügen). */
    public static void resetAll(SharedPreferences prefs) {
        SharedPreferences.Editor e = prefs.edit();
        for (String k : prefs.getAll().keySet()) if (k.startsWith(P)) e.remove(k);
        e.apply();
    }

    private static String generatePin() {
        // Apple verbietet triviale Codes wie 111-11-111 oder 123-45-678
        while (true) {
            int n = RANDOM.nextInt(100_000_000);
            String d = String.format(Locale.ROOT, "%08d", n);
            if (d.equals("12345678") || d.equals("87654321") || d.chars().distinct().count() == 1) continue;
            return d.substring(0, 3) + "-" + d.substring(3, 5) + "-" + d.substring(5);
        }
    }

    private static String generateMac() {
        byte[] b = new byte[6];
        RANDOM.nextBytes(b);
        b[0] = (byte) ((b[0] & 0xFE) | 0x02); // lokal verwaltet, Unicast
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format(Locale.ROOT, "%02X", b[i] & 0xff));
        }
        return sb.toString();
    }

    // ---------- HomekitAuthInfo ----------

    @Override
    public String getPin() {
        return prefs.getString(P + "pin", "");
    }

    @Override
    public String getMac() {
        return prefs.getString(P + "mac", "");
    }

    @Override
    public BigInteger getSalt() {
        return new BigInteger(prefs.getString(P + "salt", "1"));
    }

    @Override
    public byte[] getPrivateKey() {
        return Base64.decode(prefs.getString(P + "key", ""), Base64.NO_WRAP);
    }

    public void createUser(String username, byte[] publicKey) {
        prefs.edit().putString(P + "user_" + username, Base64.encodeToString(publicKey, Base64.NO_WRAP)).apply();
    }

    // Neuere HAP-Java-Versionen rufen diese Variante auf (ohne @Override,
    // damit es mit beiden Versionen kompiliert).
    public void createUser(String username, byte[] publicKey, boolean isAdmin) {
        createUser(username, publicKey);
    }

    @Override
    public void removeUser(String username) {
        prefs.edit().remove(P + "user_" + username).apply();
    }

    @Override
    public byte[] getUserPublicKey(String username) {
        String v = prefs.getString(P + "user_" + username, null);
        return v == null ? null : Base64.decode(v, Base64.NO_WRAP);
    }

    // Ebenfalls versionsabhängig vorhanden
    public boolean hasUser() {
        Map<String, ?> all = prefs.getAll();
        for (String k : all.keySet()) if (k.startsWith(P + "user_")) return true;
        return false;
    }
}

package de.oettlin.smarthometv.midea;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verschlüsselung des lokalen Midea-Protokolls (Midea, Comfee, Inventor …).
 *
 * Nachgebaut nach den Open-Source-Projekten msmart-ng und midea-beautiful-air.
 * Zwei Ebenen:
 *  - innen: "5A5A"-Paket mit AES-128-ECB (fester Schlüssel) + MD5-Prüfsumme
 *  - außen (Protokoll V3): "8370"-Rahmen mit AES-128-CBC und SHA-256,
 *    Sitzungsschlüssel aus dem Handshake mit Token/Key des Geräts.
 */
public final class MideaSecurity {

    static final byte[] SIGN_KEY =
            "xhdiwjnchekd4d512chdjx5d8e4c394D2D7S".getBytes(StandardCharsets.US_ASCII);
    static final byte[] ENC_KEY = md5(SIGN_KEY);

    public static final int MSGTYPE_HANDSHAKE_REQUEST = 0x0;
    public static final int MSGTYPE_HANDSHAKE_RESPONSE = 0x1;
    public static final int MSGTYPE_ENCRYPTED_RESPONSE = 0x3;
    public static final int MSGTYPE_ENCRYPTED_REQUEST = 0x6;

    private static final SecureRandom RANDOM = new SecureRandom();

    private byte[] tcpKey;
    private int requestCount = 0;

    // ---------- Hilfsfunktionen ----------

    static byte[] md5(byte[] data) {
        try {
            return MessageDigest.getInstance("MD5").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    public static byte[] hex(String s) {
        String h = s.replaceAll("[^0-9a-fA-F]", "");
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    public static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    // ---------- Innere Ebene (5A5A + AA) ----------

    /** AES-128-ECB mit PKCS7-Padding, fester Midea-Schlüssel. */
    static byte[] aesEcbEncrypt(byte[] data) {
        try {
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(ENC_KEY, "AES"));
            return c.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] aesEcbDecrypt(byte[] data) {
        try {
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(ENC_KEY, "AES"));
            return c.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** MD5(data + SIGN_KEY), 16 Byte, hängt am Ende jedes 5A5A-Pakets. */
    static byte[] encode32(byte[] data) {
        return md5(concat(data, SIGN_KEY));
    }

    // ---------- Äußere Ebene (8370, nur Protokoll V3) ----------

    static byte[] aesCbc(int mode, byte[] data, byte[] key) {
        try {
            Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
            return c.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Wertet die Handshake-Antwort aus (64 Byte nach dem 8-Byte-Kopf)
     * und leitet daraus den Sitzungsschlüssel ab.
     */
    public void tcpKey(byte[] response64, byte[] key) {
        if (response64.length != 64) {
            throw new IllegalArgumentException("Handshake-Antwort hat " + response64.length + " statt 64 Byte");
        }
        byte[] payload = Arrays.copyOfRange(response64, 0, 32);
        byte[] sign = Arrays.copyOfRange(response64, 32, 64);
        byte[] plain = aesCbc(Cipher.DECRYPT_MODE, payload, key);
        if (!Arrays.equals(sha256(plain), sign)) {
            throw new IllegalStateException("Handshake-Signatur ungültig – Token oder Key falsch?");
        }
        byte[] k = new byte[32];
        for (int i = 0; i < 32; i++) k[i] = (byte) (plain[i] ^ key[i]);
        tcpKey = k;
        requestCount = 0;
    }

    public boolean hasSession() {
        return tcpKey != null;
    }

    public void reset() {
        tcpKey = null;
        requestCount = 0;
    }

    public byte[] encode8370(byte[] data, int msgType) {
        int size = data.length;
        int padding = 0;
        if (msgType == MSGTYPE_ENCRYPTED_RESPONSE || msgType == MSGTYPE_ENCRYPTED_REQUEST) {
            if ((size + 2) % 16 != 0) {
                padding = 16 - ((size + 2) & 0xF);
                size += padding + 32;
                byte[] pad = new byte[padding];
                RANDOM.nextBytes(pad);
                data = concat(data, pad);
            }
        }
        byte[] header = new byte[]{
                (byte) 0x83, 0x70,
                (byte) ((size >> 8) & 0xff), (byte) (size & 0xff),
                0x20, (byte) ((padding << 4) | msgType)
        };
        byte[] counter = new byte[]{(byte) ((requestCount >> 8) & 0xff), (byte) (requestCount & 0xff)};
        requestCount = (requestCount + 1) % 0xFFFF;
        byte[] body = concat(counter, data);
        if (msgType == MSGTYPE_ENCRYPTED_RESPONSE || msgType == MSGTYPE_ENCRYPTED_REQUEST) {
            byte[] sign = sha256(concat(header, body));
            body = concat(aesCbc(Cipher.ENCRYPT_MODE, body, tcpKey), sign);
        }
        return concat(header, body);
    }

    /** Ergebnis von decode8370: fertige Pakete + unvollständiger Rest. */
    public static final class Decoded {
        public final List<byte[]> packets = new ArrayList<>();
        public byte[] incomplete = new byte[0];
    }

    public Decoded decode8370(byte[] data) {
        Decoded result = new Decoded();
        while (true) {
            if (data.length < 6) {
                result.incomplete = data;
                return result;
            }
            if ((data[0] & 0xff) != 0x83 || (data[1] & 0xff) != 0x70) {
                throw new IllegalStateException("Kein 8370-Rahmen: " + toHex(Arrays.copyOf(data, 6)));
            }
            int size = (((data[2] & 0xff) << 8) | (data[3] & 0xff)) + 8;
            if (data.length < size) {
                result.incomplete = data;
                return result;
            }
            byte[] frame = Arrays.copyOfRange(data, 0, size);
            data = Arrays.copyOfRange(data, size, data.length);

            byte[] header = Arrays.copyOfRange(frame, 0, 6);
            if ((header[4] & 0xff) != 0x20) {
                throw new IllegalStateException("Unbekannter 8370-Kopf");
            }
            int padding = (header[5] & 0xff) >> 4;
            int msgType = header[5] & 0x0f;
            byte[] body = Arrays.copyOfRange(frame, 6, frame.length);
            if (msgType == MSGTYPE_ENCRYPTED_RESPONSE || msgType == MSGTYPE_ENCRYPTED_REQUEST) {
                byte[] sign = Arrays.copyOfRange(body, body.length - 32, body.length);
                body = aesCbc(Cipher.DECRYPT_MODE, Arrays.copyOfRange(body, 0, body.length - 32), tcpKey);
                if (!Arrays.equals(sha256(concat(header, body)), sign)) {
                    throw new IllegalStateException("8370-Signatur ungültig");
                }
                if (padding > 0) body = Arrays.copyOfRange(body, 0, body.length - padding);
            }
            // 2 Byte Zähler abschneiden
            result.packets.add(Arrays.copyOfRange(body, 2, body.length));
        }
    }
}

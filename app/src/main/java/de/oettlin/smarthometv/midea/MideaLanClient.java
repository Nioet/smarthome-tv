package de.oettlin.smarthometv.midea;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/**
 * Lokale TCP-Verbindung zu einem Midea-Gerät (Port 6444).
 * Unterstützt Protokoll V3 (mit Token/Key) und V2 (ohne).
 */
public final class MideaLanClient {

    public static final int PORT = 6444;
    private static final int TIMEOUT_MS = 8000;

    private final String ip;
    private final int port;
    private final long deviceId;
    private final byte[] token; // 64 Byte oder null (V2)
    private final byte[] key;   // 32 Byte oder null (V2)
    private final MideaSecurity security = new MideaSecurity();

    private Socket socket;

    public MideaLanClient(String ip, int port, String deviceId, String tokenHex, String keyHex) {
        this.ip = ip;
        this.port = port;
        this.deviceId = parseId(deviceId);
        boolean v3 = tokenHex != null && !tokenHex.isBlank() && keyHex != null && !keyHex.isBlank();
        this.token = v3 ? MideaSecurity.hex(tokenHex) : null;
        this.key = v3 ? MideaSecurity.hex(keyHex) : null;
    }

    static long parseId(String id) {
        String s = id.trim();
        if (s.startsWith("0x") || s.startsWith("0X")) return Long.parseLong(s.substring(2), 16);
        // msmart-ng zeigt die ID dezimal an
        return new BigInteger(s).longValue();
    }

    public boolean isV3() {
        return token != null;
    }

    // ---------- Verbindung ----------

    private synchronized void connect() throws IOException {
        if (socket != null && socket.isConnected() && !socket.isClosed()) return;
        close();
        Socket s = new Socket();
        s.connect(new InetSocketAddress(ip, port), TIMEOUT_MS);
        s.setSoTimeout(TIMEOUT_MS);
        socket = s;
        security.reset();
        if (isV3()) handshake();
    }

    public synchronized void close() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        socket = null;
        security.reset();
    }

    private void handshake() throws IOException {
        byte[] request = security.encode8370(token, MideaSecurity.MSGTYPE_HANDSHAKE_REQUEST);
        socket.getOutputStream().write(request);
        socket.getOutputStream().flush();

        byte[] response = readAtLeast(socket.getInputStream(), 72);
        if (response.length < 72) {
            throw new IOException("Handshake-Antwort zu kurz (" + response.length + " Byte) – falsches Token?");
        }
        security.tcpKey(Arrays.copyOfRange(response, 8, 72), key);
    }

    private static byte[] readAtLeast(InputStream in, int n) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        while (buf.size() < n) {
            int r = in.read(chunk);
            if (r < 0) break;
            buf.write(chunk, 0, r);
        }
        return buf.toByteArray();
    }

    // ---------- Anfragen ----------

    /**
     * Schickt einen AA-Befehlsrahmen und liefert alle AA-Antwortrahmen,
     * die innerhalb des Timeouts ankommen.
     */
    public synchronized List<byte[]> request(byte[] aaFrame) throws IOException {
        try {
            return requestOnce(aaFrame);
        } catch (IOException | RuntimeException first) {
            // Verbindung wird vom Gerät gern nach einer Weile geschlossen: einmal neu verbinden
            close();
            return requestOnce(aaFrame);
        }
    }

    private List<byte[]> requestOnce(byte[] aaFrame) throws IOException {
        connect();
        byte[] packet = buildPacket(aaFrame);
        OutputStream out = socket.getOutputStream();
        if (isV3()) {
            out.write(security.encode8370(packet, MideaSecurity.MSGTYPE_ENCRYPTED_REQUEST));
        } else {
            out.write(packet);
        }
        out.flush();

        List<byte[]> frames = new ArrayList<>();
        InputStream in = socket.getInputStream();
        byte[] pending = new byte[0];
        byte[] chunk = new byte[2048];
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (frames.isEmpty() && System.currentTimeMillis() < deadline) {
            int r;
            try {
                r = in.read(chunk);
            } catch (SocketTimeoutException e) {
                break;
            }
            if (r < 0) throw new IOException("Verbindung vom Gerät geschlossen");
            pending = MideaSecurity.concat(pending, Arrays.copyOf(chunk, r));

            List<byte[]> packets = new ArrayList<>();
            if (isV3()) {
                MideaSecurity.Decoded dec = security.decode8370(pending);
                packets.addAll(dec.packets);
                pending = dec.incomplete;
            } else {
                packets.add(pending);
                pending = new byte[0];
            }
            for (byte[] p : packets) {
                byte[] frame = unwrapPacket(p);
                if (frame != null) frames.add(frame);
            }
        }
        if (frames.isEmpty()) throw new IOException("Keine Antwort vom Gerät");
        return frames;
    }

    // ---------- 5A5A-Paket ----------

    byte[] buildPacket(byte[] aaFrame) {
        byte[] header = new byte[40];
        header[0] = 0x5A;
        header[1] = 0x5A;
        header[2] = 0x01;
        header[3] = 0x11;
        header[6] = 0x20;
        header[7] = 0x00;
        byte[] time = packetTime();
        System.arraycopy(time, 0, header, 12, 8);
        for (int i = 0; i < 8; i++) header[20 + i] = (byte) ((deviceId >> (8 * i)) & 0xff);

        byte[] encrypted = MideaSecurity.aesEcbEncrypt(aaFrame);
        int total = header.length + encrypted.length + 16;
        header[4] = (byte) (total & 0xff);
        header[5] = (byte) ((total >> 8) & 0xff);
        byte[] withoutSum = MideaSecurity.concat(header, encrypted);
        return MideaSecurity.concat(withoutSum, MideaSecurity.encode32(withoutSum));
    }

    /** Zeitstempel wie im Original: YYYYMMDDhhmmssff, paarweise, umgekehrt. */
    static byte[] packetTime() {
        Calendar c = Calendar.getInstance();
        int[] parts = new int[]{
                c.get(Calendar.YEAR) / 100, c.get(Calendar.YEAR) % 100,
                c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                c.get(Calendar.SECOND), c.get(Calendar.MILLISECOND) / 10
        };
        byte[] out = new byte[8];
        for (int i = 0; i < 8; i++) out[i] = (byte) parts[7 - i];
        return out;
    }

    /** Holt den AA-Rahmen aus einem 5A5A-Antwortpaket (oder null). */
    static byte[] unwrapPacket(byte[] p) {
        if (p.length > 0 && (p[0] & 0xff) == 0xAA) return p; // selten: Rahmen direkt
        if (p.length < 40 + 16 + 16) return null;
        if ((p[0] & 0xff) != 0x5A || (p[1] & 0xff) != 0x5A) return null;
        int len = Math.min(p.length, (p[4] & 0xff) | ((p[5] & 0xff) << 8));
        try {
            byte[] frame = MideaSecurity.aesEcbDecrypt(Arrays.copyOfRange(p, 40, len - 16));
            return DehumidifierProtocol.isValidFrame(frame) ? frame : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}

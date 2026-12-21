package de.oettlin.smarthometv.midea;

import java.util.Arrays;

/**
 * Befehle und Statusauswertung für Midea-Luftentfeuchter (Gerätetyp 0xA1),
 * z. B. Comfee CDDKE-16DEN7.
 *
 * Byte-Positionen stammen aus midea-beautiful-air / msmart. Sie sind für die
 * Comfee-16DEN7-Reihe dokumentiert, aber nicht für jedes Modell garantiert.
 * Die App zeigt die Rohdaten unter "Diagnose" an, damit Abweichungen
 * auffallen.
 */
public final class DehumidifierProtocol {

    public static final int DEVICE_TYPE = 0xA1;

    // Betriebsarten
    public static final int MODE_TARGET = 1;      // Zielfeuchte
    public static final int MODE_CONTINUOUS = 2;  // Dauerbetrieb
    public static final int MODE_SMART = 3;       // Automatik
    public static final int MODE_DRY = 4;         // Wäschetrocknen

    // Lüfterstufen
    public static final int FAN_LOW = 40;
    public static final int FAN_MEDIUM = 60;
    public static final int FAN_HIGH = 80;

    private static final int SEQUENCE_INDEX = 30;
    private static int sequence = 0;

    private DehumidifierProtocol() {
    }

    /** Statusabfrage. */
    public static byte[] statusCommand() {
        byte[] d = new byte[]{
                (byte) 0xAA, 0x20, (byte) 0xA1, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03, 0x03,
                0x41, (byte) 0x81, 0x00, (byte) 0xFF, 0x03, (byte) 0xFF, 0x00, 0x02, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, // Sequenz
                0x00, // CRC8
                0x00  // Prüfsumme
        };
        return finalizeFrame(d);
    }

    /** Setzbefehl mit dem kompletten gewünschten Zustand. */
    public static byte[] setCommand(boolean on, int mode, int fanSpeed, int targetHumidity, boolean ion) {
        byte[] d = new byte[]{
                (byte) 0xAA, 0x20, (byte) 0xA1, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03, 0x02,
                0x48, 0x00, 0x01, 0x32, 0x00, 0x00, 0x00, 0x32, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, // Sequenz
                0x00, // CRC8
                0x00  // Prüfsumme
        };
        d[11] = (byte) ((on ? 0x01 : 0x00) | 0x40); // 0x40 = Piepton
        d[12] = (byte) (mode & 0x0F);
        d[13] = (byte) (fanSpeed & 0x7F);
        d[17] = (byte) Math.max(35, Math.min(85, targetHumidity));
        d[19] = (byte) (ion ? 0x40 : 0x00);
        return finalizeFrame(d);
    }

    static synchronized byte[] finalizeFrame(byte[] d) {
        sequence = (sequence + 1) & 0xFF;
        d[SEQUENCE_INDEX] = (byte) sequence;
        d[d.length - 2] = crc8(d, 10, d.length - 2);
        int sum = 0;
        for (int i = 1; i < d.length - 1; i++) sum += d[i] & 0xff;
        d[d.length - 1] = (byte) ((~sum + 1) & 0xff);
        return d;
    }

    /** CRC-8/MAXIM (Dallas), wie im Midea-Protokoll. */
    static byte crc8(byte[] data, int from, int to) {
        int crc = 0;
        for (int i = from; i < to; i++) {
            crc ^= data[i] & 0xff;
            for (int b = 0; b < 8; b++) {
                if ((crc & 0x01) != 0) crc = (crc >>> 1) ^ 0x8C;
                else crc >>>= 1;
            }
        }
        return (byte) crc;
    }

    /** Prüft CRC und Prüfsumme eines AA-Rahmens. */
    public static boolean isValidFrame(byte[] frame) {
        if (frame.length < 13 || (frame[0] & 0xff) != 0xAA) return false;
        int sum = 0;
        for (int i = 1; i < frame.length - 1; i++) sum += frame[i] & 0xff;
        return (byte) ((~sum + 1) & 0xff) == frame[frame.length - 1];
    }

    /** Ausgewerteter Gerätestatus. */
    public static final class Status implements java.io.Serializable, Cloneable {
        /** Kopie, um einen Schaltbefehl sofort anzuzeigen. */
        public Status copy() {
            try { return (Status) clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); }
        }

        public boolean on;
        public int mode;
        public int fanSpeed;
        public int targetHumidity;
        public int currentHumidity;
        public int tankLevel;
        public boolean tankFull;
        public boolean ion;
        public boolean defrosting;
        public int errorCode;
        public double temperature;
        public String rawHex;

        @Override
        public String toString() {
            return "Status{on=" + on + ", mode=" + mode + ", fan=" + fanSpeed
                    + ", target=" + targetHumidity + ", current=" + currentHumidity
                    + ", tank=" + tankLevel + (tankFull ? " (voll)" : "") + ", err=" + errorCode + "}";
        }
    }

    /**
     * Wertet einen AA-Antwortrahmen aus. Gibt null zurück, wenn es keine
     * Statusantwort (0xC8) ist.
     */
    public static Status parse(byte[] frame) {
        if (frame.length < 10 + 22 + 2) return null;
        if ((frame[2] & 0xff) != DEVICE_TYPE) return null;
        byte[] d = Arrays.copyOfRange(frame, 10, frame.length - 2);
        if ((d[0] & 0xff) != 0xC8) return null;

        Status s = new Status();
        s.rawHex = MideaSecurity.toHex(frame);
        s.on = (d[1] & 0x01) != 0;
        s.mode = d[2] & 0x0F;
        s.fanSpeed = d[3] & 0x7F;
        int target = d[7] & 0xff;
        s.targetHumidity = target > 100 ? 99 : target;
        s.ion = (d[19] & 0x40) != 0;
        s.tankLevel = d[10] & 0x7F;
        s.tankFull = s.tankLevel >= 100;
        s.currentHumidity = d[16] & 0xff;
        s.defrosting = (d[20] & 0x80) != 0;
        s.errorCode = d[21] & 0xff;
        // Raumtemperatur wie midea-beautiful-air: (d17 - 50) / 2, Zehntel in d18
        double t = ((d[17] & 0xff) - 50) / 2.0;
        s.temperature = t + (t >= 0 ? 1 : -1) * (d[18] & 0x0F) * 0.1;
        return s;
    }
}

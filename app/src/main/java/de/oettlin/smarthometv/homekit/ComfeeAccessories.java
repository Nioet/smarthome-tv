package de.oettlin.smarthometv.homekit;

import java.util.concurrent.CompletableFuture;

import de.oettlin.smarthometv.midea.ComfeeController;
import de.oettlin.smarthometv.midea.ComfeeState;
import de.oettlin.smarthometv.midea.DehumidifierProtocol;
import io.github.hapjava.accessories.HomekitAccessory;
import io.github.hapjava.accessories.HumiditySensorAccessory;
import io.github.hapjava.accessories.LeakSensorAccessory;
import io.github.hapjava.accessories.SwitchAccessory;
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback;
import io.github.hapjava.characteristics.impl.leaksensor.LeakDetectedStateEnum;

/**
 * Der Comfee-Luftentfeuchter als drei HomeKit-Geräte:
 *  - Schalter "Luftentfeuchter" (an/aus) – für Automationen mit dem Eve-Sensor
 *  - Feuchtigkeitssensor (eingebauter Sensor des Geräts)
 *  - Lecksensor "Wassertank" – meldet einen vollen Tank als kritische Mitteilung
 *
 * Bewusst einfache Gerätetypen: Sie werden von HAP-Java und der Home-App
 * zuverlässig unterstützt. Zielfeuchte und Modus stellt man in der TV-App ein.
 */
public final class ComfeeAccessories {

    private ComfeeAccessories() {
    }

    private static DehumidifierProtocol.Status status(ComfeeController c) {
        ComfeeState s = c.getState().getValue();
        return s.getStatus();
    }

    /** Gemeinsame Stammdaten. */
    private abstract static class Base implements HomekitAccessory {
        final ComfeeController controller;
        private final int id;
        private final String name;

        Base(ComfeeController controller, int id, String name) {
            this.controller = controller;
            this.id = id;
            this.name = name;
        }

        @Override
        public int getId() {
            return id;
        }

        @Override
        public CompletableFuture<String> getName() {
            return CompletableFuture.completedFuture(name);
        }

        @Override
        public void identify() {
            // Kein sichtbares Signal am Gerät verfügbar
        }

        @Override
        public CompletableFuture<String> getSerialNumber() {
            return CompletableFuture.completedFuture("CDDKE16-" + id);
        }

        @Override
        public CompletableFuture<String> getModel() {
            return CompletableFuture.completedFuture("CDDKE-16DEN7");
        }

        @Override
        public CompletableFuture<String> getManufacturer() {
            return CompletableFuture.completedFuture("Comfee");
        }

        @Override
        public CompletableFuture<String> getFirmwareRevision() {
            return CompletableFuture.completedFuture("0.1.0");
        }
    }

    public static final class PowerSwitch extends Base implements SwitchAccessory {
        private volatile HomekitCharacteristicChangeCallback callback;

        public PowerSwitch(ComfeeController c) {
            super(c, 2, "Luftentfeuchter");
        }

        @Override
        public CompletableFuture<Boolean> getSwitchState() {
            DehumidifierProtocol.Status s = status(controller);
            return CompletableFuture.completedFuture(s != null && s.on);
        }

        @Override
        public CompletableFuture<Void> setSwitchState(boolean state) {
            controller.setPower(state);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void subscribeSwitchState(HomekitCharacteristicChangeCallback cb) {
            callback = cb;
        }

        @Override
        public void unsubscribeSwitchState() {
            callback = null;
        }

        public void notifyChanged() {
            HomekitCharacteristicChangeCallback cb = callback;
            if (cb != null) cb.changed();
        }
    }

    public static final class Humidity extends Base implements HumiditySensorAccessory {
        private volatile HomekitCharacteristicChangeCallback callback;

        public Humidity(ComfeeController c) {
            super(c, 3, "Luftfeuchte Entfeuchter");
        }

        @Override
        public CompletableFuture<Double> getCurrentRelativeHumidity() {
            DehumidifierProtocol.Status s = status(controller);
            return CompletableFuture.completedFuture(s == null ? 0.0 : (double) s.currentHumidity);
        }

        @Override
        public void subscribeCurrentRelativeHumidity(HomekitCharacteristicChangeCallback cb) {
            callback = cb;
        }

        @Override
        public void unsubscribeCurrentRelativeHumidity() {
            callback = null;
        }

        public void notifyChanged() {
            HomekitCharacteristicChangeCallback cb = callback;
            if (cb != null) cb.changed();
        }
    }

    public static final class TankFull extends Base implements LeakSensorAccessory {
        private volatile HomekitCharacteristicChangeCallback callback;

        public TankFull(ComfeeController c) {
            super(c, 4, "Wassertank");
        }

        @Override
        public CompletableFuture<LeakDetectedStateEnum> getLeakDetected() {
            DehumidifierProtocol.Status s = status(controller);
            return CompletableFuture.completedFuture(s != null && s.tankFull
                    ? LeakDetectedStateEnum.LEAK_DETECTED : LeakDetectedStateEnum.LEAK_NOT_DETECTED);
        }

        @Override
        public void subscribeLeakDetected(HomekitCharacteristicChangeCallback cb) {
            callback = cb;
        }

        @Override
        public void unsubscribeLeakDetected() {
            callback = null;
        }

        public void notifyChanged() {
            HomekitCharacteristicChangeCallback cb = callback;
            if (cb != null) cb.changed();
        }
    }
}

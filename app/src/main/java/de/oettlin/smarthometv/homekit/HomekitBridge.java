package de.oettlin.smarthometv.homekit;

import android.content.SharedPreferences;
import android.util.Log;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

import de.oettlin.smarthometv.App;
import de.oettlin.smarthometv.homeconnect.HcAppliance;
import de.oettlin.smarthometv.homeconnect.HomeConnectController;
import de.oettlin.smarthometv.midea.ComfeeController;
import io.github.hapjava.server.HomekitAccessoryCategories;
import io.github.hapjava.server.impl.HomekitRoot;
import io.github.hapjava.server.impl.HomekitServer;
import kotlin.Unit;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * HomeKit-Brücke: macht den Comfee-Luftentfeuchter in Apple Home sichtbar.
 * Die Home-App findet die Brücke per Bonjour unter dem Namen "Smarthome TV".
 */
public final class HomekitBridge {

    private static final String TAG = "HomekitBridge";
    public static final int PORT = 9123;

    private HomekitServer server;
    private HomekitRoot root;
    private CoffeeAccessories coffee;
    /** Name des Kaffeevollautomaten, mit dem die Brücke zuletzt gestartet wurde (null = ohne). */
    public volatile String coffeeName;
    /** Zusammenstellung der weiteren Geräte (Hue, homee …), mit der die Brücke läuft. */
    public volatile String signature = "";
    private ScheduledExecutorService poller;

    public synchronized void start(SharedPreferences prefs, ComfeeController comfee, HomeConnectController hc,
                                   boolean withComfee, boolean withCoffee, List<Bridged> extra) throws IOException {
        stop();
        InetAddress address = localIPv4();
        if (address == null) throw new IOException("Keine Netzwerkverbindung");

        PrefsAuthInfo auth = new PrefsAuthInfo(prefs);
        server = new HomekitServer(address, PORT);
        root = server.createBridge(auth, "Smarthome TV", HomekitAccessoryCategories.BRIDGES,
                "Smarthome TV", "SmarthomeTV", "TV-0001", "0.1.0", "1");

        // Luftentfeuchter, wenn eingerichtet und für Apple Home gewählt
        if (withComfee) {
            ComfeeAccessories.PowerSwitch power = new ComfeeAccessories.PowerSwitch(comfee);
            ComfeeAccessories.Humidity humidity = new ComfeeAccessories.Humidity(comfee);
            ComfeeAccessories.TankFull tank = new ComfeeAccessories.TankFull(comfee);
            root.addAccessory(power);
            root.addAccessory(humidity);
            root.addAccessory(tank);
            comfee.setOnChange(() -> {
                power.notifyChanged();
                humidity.notifyChanged();
                tank.notifyChanged();
                return Unit.INSTANCE;
            });
        }

        // Kaffeevollautomat (Home Connect), wenn angemeldet und für Apple Home gewählt
        coffeeName = null;
        if (withCoffee) {
            HcAppliance a = hc.getState().getValue().getAppliance();
            String name = a != null ? a.getName() : "Kaffeevollautomat";
            coffee = new CoffeeAccessories(hc, name);
            root.addAccessory(coffee.getPower());
            root.addAccessory(coffee.getAlert());
            coffee.start(App.Companion.getInstance().getScope());
            coffeeName = name;
        }
        // Weitere Geräte aus den Diensten (Hue, homee, Shelly …)
        StringBuilder sig = new StringBuilder();
        for (Bridged b : extra) { root.addAccessory(b); sig.append(b.getSignature()).append('\n'); }
        signature = sig.toString();
        if (!extra.isEmpty()) {
            poller = Executors.newSingleThreadScheduledExecutor();
            poller.scheduleWithFixedDelay(() -> { for (Bridged b : extra) b.poll(); }, 2, 2, TimeUnit.SECONDS);
        }
        // Jede Geräte-Zusammenstellung hat eine eigene Konfigurationsnummer, damit Apple Home Änderungen übernimmt
        // (Luftentfeuchter = 1, beide = 2, nur Kaffee = 3; mit weiteren Geräten aus deren Liste abgeleitet).
        int base = withComfee && coffeeName != null ? 2 : coffeeName != null ? 3 : 1;
        root.setConfigurationIndex(extra.isEmpty() ? base : 10 + Math.floorMod((signature + base).hashCode(), 60000));

        root.start();
        Log.i(TAG, "HomeKit-Brücke läuft auf " + address.getHostAddress() + ":" + PORT);
    }

    public synchronized void stop() {
        if (coffee != null) { coffee.stop(); coffee = null; }
        if (poller != null) { poller.shutdownNow(); poller = null; }
        try {
            if (root != null) root.stop();
        } catch (Exception e) {
            Log.w(TAG, "Stop root", e);
        }
        try {
            if (server != null) server.stop();
        } catch (Exception e) {
            Log.w(TAG, "Stop server", e);
        }
        root = null;
        server = null;
    }

    public synchronized boolean isRunning() {
        return root != null;
    }

    /** Erste IPv4-Adresse von LAN (eth) oder WLAN (wlan). */
    public static InetAddress localIPv4() {
        try {
            InetAddress wifi = null;
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress a : Collections.list(nif.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    if (nif.getName().startsWith("eth")) return a; // Kabel bevorzugen
                    if (wifi == null) wifi = a;
                }
            }
            return wifi;
        } catch (Exception e) {
            return null;
        }
    }
}

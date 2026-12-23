package de.oettlin.smarthometv

import android.app.Application
import de.oettlin.smarthometv.anker.AnkerController
import de.oettlin.smarthometv.homeconnect.HomeConnectController
import de.oettlin.smarthometv.tibber.TibberController
import de.oettlin.smarthometv.homee.HomeeController
import de.oettlin.smarthometv.roborock.RoborockController
import de.oettlin.smarthometv.bambu.BambuController
import de.oettlin.smarthometv.shelly.ShellyController
import de.oettlin.smarthometv.meross.MerossController
import de.oettlin.smarthometv.sonoff.SonoffController
import de.oettlin.smarthometv.update.Updater
import de.oettlin.smarthometv.hue.HueController
import de.oettlin.smarthometv.midea.ComfeeController
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import de.oettlin.smarthometv.summary.SummaryProvider

/**
 * Hält die Controller als Singletons, damit Oberfläche und
 * Hintergrund-Dienst denselben Zustand teilen.
 */
class App : Application() {

    lateinit var prefs: Prefs
        private set
    lateinit var comfee: ComfeeController
        private set
    lateinit var hue: HueController
        private set
    lateinit var homeConnect: HomeConnectController
        private set
    lateinit var tibber: TibberController
        private set
    lateinit var anker: AnkerController
        private set
    lateinit var updater: Updater
        private set
    lateinit var homee: HomeeController
        private set
    lateinit var roborock: RoborockController
    lateinit var bambu: BambuController
        private set
    lateinit var shelly: ShellyController
        private set
    lateinit var meross: MerossController
        private set
    lateinit var sonoff: SonoffController
        private set
    lateinit var nuki: de.oettlin.smarthometv.nuki.NukiController
        private set
    lateinit var ring: de.oettlin.smarthometv.ring.RingController
        private set
    lateinit var tado: de.oettlin.smarthometv.tado.TadoController
        private set
    /** Zählt hoch, wenn der Nutzer ein Gerät einem anderen Raum zuordnet (Startseite neu aufbauen). */
    val roomChanges = MutableStateFlow(0)
    /** Kacheln pro Reihe (für die Startseite beobachtbar). */
    val tilesPerRow by lazy { MutableStateFlow(prefs.tilesPerRow) }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Letzter Stand der Startseite, damit sie nach einem Neustart sofort etwas zeigt. */
    val homeCache by lazy { HomeCache(this) }

    /** Welche Funktionen eingeschaltet sind (für die Oberfläche). */
    data class Modules(val comfee: Boolean, val hue: Boolean, val homeConnect: Boolean, val homekit: Boolean,
                       val tibber: Boolean = false, val anker: Boolean = false,
                       val homee: Boolean = false, val roborock: Boolean = false, val shelly: Boolean = false,
                       val meross: Boolean = false, val sonoff: Boolean = false, val bambu: Boolean = false, val tado: Boolean = false, val nuki: Boolean = false, val ring: Boolean = false) {
        val any get() = comfee || hue || homeConnect || tibber || anker || homee || roborock || shelly || meross || sonoff || bambu || tado || nuki || ring
    }
    lateinit var modules: MutableStateFlow<Modules>
        private set

    private fun readModules() = Modules(prefs.comfeeEnabled, prefs.hueEnabled, prefs.hcEnabled, prefs.homekitEnabled,
        prefs.tibberEnabled, prefs.ankerEnabled, prefs.homeeEnabled, prefs.roborockEnabled, prefs.shellyEnabled, prefs.merossEnabled, prefs.sonoffEnabled, prefs.bambuEnabled, prefs.tadoEnabled, prefs.nukiEnabled, prefs.ringEnabled)

    /** Nach dem Ein- oder Ausschalten einer Funktion alles neu ausrichten. */
    fun applyModules() {
        modules.value = readModules()
        comfee.reconfigure()
        hue.startPolling()
        homeConnect.applyEnabled()
        tibber.applyEnabled()
        anker.applyEnabled()
        homee.applyEnabled()
        roborock.applyEnabled()
        shelly.applyEnabled()
        meross.applyEnabled()
        sonoff.applyEnabled()
        bambu.applyEnabled()
        tado.applyEnabled()
        nuki.applyEnabled()
        ring.applyEnabled()
        de.oettlin.smarthometv.bambu.PrinterOverlay.apply(this)
        BridgeService.restart(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        scope.launch { homeCache.preload() }
        prefs = Prefs(this)
        prefs.splitTiles()
        modules = MutableStateFlow(readModules())
        comfee = ComfeeController(prefs, scope)
        hue = HueController(prefs, scope)
        homeConnect = HomeConnectController(prefs, scope)
        tibber = TibberController(prefs, scope)
        anker = AnkerController(prefs, scope)
        updater = Updater(this, prefs, scope)
        homee = HomeeController(prefs, scope)
        roborock = RoborockController(prefs, scope)
        bambu = BambuController(prefs, scope)
        ring = de.oettlin.smarthometv.ring.RingController(this, prefs, scope)
        ring.applyEnabled()
        nuki = de.oettlin.smarthometv.nuki.NukiController(prefs, scope)
        shelly = ShellyController(prefs, scope)
        meross = MerossController(prefs, scope)
        sonoff = SonoffController(prefs, scope)
        tado = de.oettlin.smarthometv.tado.TadoController(prefs, scope)
        // Kaffeevollautomat gefunden oder gewechselt: HomeKit-Brücke mit dem richtigen Namen neu aufbauen
        homeConnect.onApplianceChanged = {
            val name = homeConnect.state.value.appliance?.name
            // Nur wenn der Kaffeevollautomat überhaupt in Apple Home sein soll; sonst blieb coffeeName leer
            // und jede Meldung von Home Connect startete die Brücke neu
            if (name != null && prefs.homekitEnabled && prefs.hcHomeKit && BridgeService.current?.coffeeName != name) BridgeService.restart(this)
        }
        BridgeService.start(this)
        // Bildschirm an (TV aus dem Standby): Verbindungen können tot sein, alles sofort frisch laden
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                de.oettlin.smarthometv.overlay.Island.wokeAt = System.currentTimeMillis()
                homeConnect.wake()
                hue.startPolling()
                bambu.refreshNow()
                tado.wake()
            }
        }, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON))
        de.oettlin.smarthometv.bambu.PrinterOverlay.apply(this)
        de.oettlin.smarthometv.overlay.Island.apply(this)
        watchSummary()
        watchBridgeDevices()
        scope.launch { while (true) { kotlinx.coroutines.delay(60_000); homeCache.save() } }
    }

    /** Best Seat liest die Kurzübersicht: bei Änderungen (höchstens alle 2 s) die Abfrager benachrichtigen. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun watchSummary() {
        scope.launch {
            merge(
                tibber.state.map { Unit }, anker.state.map { Unit }, hue.state.map { Unit },
                comfee.state.map { Unit }, homeConnect.state.map { Unit },
            ).debounce(2000).collect {
                contentResolver.notifyChange(SummaryProvider.URI, null)
            }
        }
    }

    /** Kommen Geräte für Apple Home hinzu oder fallen weg (z. B. Hue-Leuchten nach dem Start), die Brücke neu aufbauen. */
    private fun watchBridgeDevices() {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(20_000)
                if (!prefs.homekitEnabled) continue
                val sig = runCatching { de.oettlin.smarthometv.homekit.BridgeCatalog.build(this@App).joinToString("") { it.signature + "\n" } }.getOrNull() ?: continue
                val running = BridgeService.current
                if (running != null && running.signature != sig) BridgeService.restart(this@App)
            }
        }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

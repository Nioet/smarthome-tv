package de.oettlin.smarthometv

import android.app.Application
import de.oettlin.smarthometv.homeconnect.HomeConnectController
import de.oettlin.smarthometv.hue.HueController
import de.oettlin.smarthometv.midea.ComfeeController
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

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

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Welche Funktionen eingeschaltet sind (für die Oberfläche). */
    data class Modules(val comfee: Boolean, val hue: Boolean, val homeConnect: Boolean, val homekit: Boolean) {
        val any get() = comfee || hue || homeConnect
    }
    lateinit var modules: MutableStateFlow<Modules>
        private set

    private fun readModules() = Modules(prefs.comfeeEnabled, prefs.hueEnabled, prefs.hcEnabled, prefs.homekitEnabled)

    /** Nach dem Ein- oder Ausschalten einer Funktion alles neu ausrichten. */
    fun applyModules() {
        modules.value = readModules()
        comfee.reconfigure()
        hue.startPolling()
        homeConnect.applyEnabled()
        BridgeService.restart(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        modules = MutableStateFlow(readModules())
        comfee = ComfeeController(prefs, scope)
        hue = HueController(prefs, scope)
        homeConnect = HomeConnectController(prefs, scope)
        // Kaffeevollautomat gefunden oder gewechselt: HomeKit-Brücke mit dem richtigen Namen neu aufbauen
        homeConnect.onApplianceChanged = {
            val name = homeConnect.state.value.appliance?.name
            if (name != null && BridgeService.current?.coffeeName != name) BridgeService.restart(this)
        }
        BridgeService.start(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

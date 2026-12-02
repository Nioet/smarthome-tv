package de.oettlin.smarthometv.homekit

import de.oettlin.smarthometv.homeconnect.HomeConnectController
import de.oettlin.smarthometv.homeconnect.HcState
import io.github.hapjava.accessories.ContactSensorAccessory
import io.github.hapjava.accessories.HomekitAccessory
import io.github.hapjava.accessories.SwitchAccessory
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback
import io.github.hapjava.characteristics.impl.contactsensor.ContactStateEnum
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.CompletableFuture

/**
 * Der Kaffeevollautomat (Home Connect) als zwei HomeKit-Geräte:
 *  - Schalter: an / Standby
 *  - Kontaktsensor „Meldung“: „geöffnet“, solange eine Störung anliegt (Wassertank leer, Bohnen leer …).
 *    In der Home-App lässt sich dafür eine Mitteilung einschalten.
 */
class CoffeeAccessories(private val hc: HomeConnectController, name: String) {

    private val modelName: String = hc.state.value.appliance?.name ?: "Kaffeevollautomat"

    private abstract inner class Base(private val id: Int, private val label: String) : HomekitAccessory {
        var callback: HomekitCharacteristicChangeCallback? = null
        override fun getId() = id
        override fun getName(): CompletableFuture<String> = CompletableFuture.completedFuture(label)
        override fun identify() {}
        override fun getSerialNumber(): CompletableFuture<String> = CompletableFuture.completedFuture("HC-$id")
        override fun getModel(): CompletableFuture<String> = CompletableFuture.completedFuture(modelName)
        override fun getManufacturer(): CompletableFuture<String> =
            CompletableFuture.completedFuture(hc.state.value.appliance?.brand?.ifBlank { null } ?: "Home Connect")
        override fun getFirmwareRevision(): CompletableFuture<String> = CompletableFuture.completedFuture("0.1.0")
        fun notifyChanged() { callback?.changed() }
    }

    val power: HomekitAccessory = object : Base(ID_SWITCH, name), SwitchAccessory {
        override fun getSwitchState(): CompletableFuture<Boolean> =
            CompletableFuture.completedFuture(hc.state.value.let { it.isOn || it.running })
        override fun setSwitchState(state: Boolean): CompletableFuture<Void> {
            hc.setPower(state)
            return CompletableFuture.completedFuture(null)
        }
        override fun subscribeSwitchState(cb: HomekitCharacteristicChangeCallback) { callback = cb }
        override fun unsubscribeSwitchState() { callback = null }
    }

    val alert: HomekitAccessory = object : Base(ID_ALERT, "$name Meldung"), ContactSensorAccessory {
        override fun getCurrentState(): CompletableFuture<ContactStateEnum> = CompletableFuture.completedFuture(
            if (hc.state.value.problems.isEmpty()) ContactStateEnum.DETECTED else ContactStateEnum.NOT_DETECTED
        )
        override fun subscribeContactState(cb: HomekitCharacteristicChangeCallback) { callback = cb }
        override fun unsubscribeContactState() { callback = null }
    }

    private var job: Job? = null

    /** Änderungen aus Home Connect an Apple Home weitergeben. */
    fun start(scope: CoroutineScope) {
        job?.cancel()
        job = scope.launch {
            hc.state.map { Triple(it.isOn || it.running, it.problems.isEmpty(), it.appliance?.connected) }
                .distinctUntilChanged()
                .collect {
                    (power as Base).notifyChanged()
                    (alert as Base).notifyChanged()
                }
        }
    }

    fun stop() { job?.cancel() }

    companion object {
        const val ID_SWITCH = 5
        const val ID_ALERT = 6

        /** Nur einbinden, wenn Home Connect angemeldet ist. */
        fun wanted(s: HcState) = s.loggedIn
    }
}

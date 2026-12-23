package de.oettlin.smarthometv.bambu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import de.oettlin.smarthometv.App

/**
 * Schalter für das Drucker-Bild-in-Bild, z. B. aus dem Kontrollzentrum von Best Seat oder per Taste
 * (Best Seat Helper → „Enter intent…“, als Broadcast oder Activity mit derselben Aktion):
 *   Intent("de.oettlin.smarthometv.action.TOGGLE_PIP").setPackage("de.oettlin.smarthometv")  → umschalten
 *   … mit Extra "on" (Boolean)                                                               → gezielt an/aus
 * Zustand lesen: content://de.oettlin.smarthometv.summary/pip (Spalten on, mode, available).
 * An heißt: der zuletzt gewählte Modus (während des Drucks / alle N Minuten). Ohne laufenden Druck
 * erscheint es zur Bestätigung 20 s lang.
 */
class PipToggle : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = run(context, intent)

    companion object {
        private var lastToast: Toast? = null
        const val ACTION = "de.oettlin.smarthometv.action.TOGGLE_PIP"

        fun run(context: Context, intent: Intent) {
        val app = App.instance
        val on = PrinterOverlay.toggle(app, if (intent.hasExtra("on")) intent.getBooleanExtra("on", true) else null)
        // Den vorigen Hinweis ablösen, damit beim schnellen Umschalten der aktuelle Stand dasteht
        lastToast?.cancel()
        lastToast = Toast.makeText(context, if (on) "Einblendungen an" else "Kino-Modus: Einblendungen aus", Toast.LENGTH_SHORT).also { it.show() }
        if (on && app.prefs.bambuEnabled && app.bambu.state.value.printers.isNotEmpty() && app.bambu.state.value.printers.none { it.active }) PrinterOverlay.preview(app)
    }
    }
}

/**
 * Dasselbe als unsichtbare Activity (für Tastenbelegungen, die nur Activities starten). Eigene Aufgabe ohne
 * Verlauf, damit Smarthome TV nicht nach vorne kommt; schließt sich sofort wieder.
 * Hinweis: die App darunter wird dabei kurz pausiert, ein Broadcast stört gar nicht.
 */
class PipToggleActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        PipToggle.run(applicationContext, intent)
        finish()
        overridePendingTransition(0, 0)
    }
}

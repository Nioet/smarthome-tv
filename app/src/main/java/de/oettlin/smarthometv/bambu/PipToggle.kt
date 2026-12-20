package de.oettlin.smarthometv.bambu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import de.oettlin.smarthometv.App

/**
 * Schalter für das Drucker-Bild-in-Bild, z. B. aus dem Kontrollzentrum von Best Seat:
 *   Intent("de.oettlin.smarthometv.action.TOGGLE_PIP").setPackage("de.oettlin.smarthometv")  → umschalten
 *   … mit Extra "on" (Boolean)                                                               → gezielt an/aus
 * Zustand lesen: content://de.oettlin.smarthometv.summary/pip (Spalten on, mode, available).
 * An heißt: der zuletzt gewählte Modus (während des Drucks / alle N Minuten). Ohne laufenden Druck
 * erscheint es zur Bestätigung 20 s lang.
 */
class PipToggle : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = App.instance
        if (!app.prefs.bambuEnabled) {
            Toast.makeText(context, "Bambu Lab ist in Smarthome TV ausgeschaltet", Toast.LENGTH_SHORT).show(); return
        }
        val on = PrinterOverlay.toggle(app, if (intent.hasExtra("on")) intent.getBooleanExtra("on", true) else null)
        Toast.makeText(context, if (on) "Drucker-Bild-in-Bild an: ${PrinterOverlay.modeText(app)}" else "Drucker-Bild-in-Bild aus", Toast.LENGTH_SHORT).show()
        if (on && app.bambu.state.value.printers.none { it.active }) PrinterOverlay.preview(app)
    }
}

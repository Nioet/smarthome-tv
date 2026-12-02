package de.oettlin.smarthometv.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Startet die Brücke nach dem Einschalten des Fernsehers bzw. nach Updates. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // App.onCreate startet den Dienst; hier nur sicherstellen, dass der Prozess läuft
        BridgeService.start(context.applicationContext)
    }
}

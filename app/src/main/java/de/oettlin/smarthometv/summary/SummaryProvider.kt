package de.oettlin.smarthometv.summary

import de.oettlin.smarthometv.liveSnapshot
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import de.oettlin.smarthometv.App
import java.util.Locale

// ============================================================================
// Kurzübersicht für andere Apps (Best Seat zeigt sie als Pille neben der Uhr)
// ============================================================================

/**
 * Nur lesbar, ohne eigene Berechtigung (die Werte sind unkritisch).
 * `content://de.oettlin.smarthometv.summary/status` liefert eine Zeile pro Info:
 * key, label, text, icon, alert, updated. Nicht eingerichtete Dienste liefern nichts.
 * Best Seat wählt selbst, welche Zeilen es zeigt.
 */
class SummaryProvider : ContentProvider() {

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        // content://de.oettlin.smarthometv.summary/pip: Zustand des Drucker-Bild-in-Bilds (für eine Kachel in Best Seat)
        if (uri.lastPathSegment == "pip") {
            val app = de.oettlin.smarthometv.App.instance
            return MatrixCursor(arrayOf("on", "mode", "available")).apply {
                addRow(arrayOf<Any>(if (app.prefs.islandOn) 1 else 0, de.oettlin.smarthometv.bambu.PrinterOverlay.modeText(app),
                    if (app.prefs.bambuEnabled && app.bambu.state.value.printers.isNotEmpty()) 1 else 0))
                context?.contentResolver?.let { setNotificationUri(it, uri) }
            }
        }
        val cursor = MatrixCursor(COLUMNS)
        val app = context?.applicationContext as? App ?: return cursor
        val now = System.currentTimeMillis()
        for (i in items(app)) cursor.addRow(arrayOf(i.key, i.label, i.text, i.icon, i.alert, now))
        context?.contentResolver?.let { cursor.setNotificationUri(it, URI) }
        return cursor
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.de.oettlin.smarthometv.summary"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    data class Item(val key: String, val label: String, val text: String, val icon: String, val alert: String = "")

    companion object {
        const val AUTHORITY = "de.oettlin.smarthometv.summary"
        val URI: Uri = Uri.parse("content://$AUTHORITY/status")
        val COLUMNS = arrayOf("key", "label", "text", "icon", "alert", "updated")

        private fun num(v: Double, digits: Int = 0) = String.format(Locale.GERMANY, "%.${digits}f", v)

        fun items(app: App): List<Item> {
            val out = ArrayList<Item>()
            val alerts = ArrayList<String>()

            val t = app.tibber.state.value
            if (t.configured) {
                t.power?.let { out += Item("power", "Stromverbrauch", "${num(it)} W", "power") }
                t.powerProduction?.takeIf { it > 0 }?.let { out += Item("feedin", "Einspeisung", "${num(it)} W", "solar") }
                t.consumptionToday?.let { out += Item("kwh_today", "Verbrauch heute", "${num(it, 1)} kWh", "power") }
                t.costToday?.let { out += Item("cost_today", "Stromkosten heute", "${num(it, 2)} ${if (t.currency == "EUR") "€" else t.currency}", "cost") }
                t.current?.let { out += Item("price", "Strompreis", "${num(it.total * 100, 1)} ct", "price") }
            }

            val a = app.anker.state.value
            if (a.configured) {
                a.solarPower?.let { out += Item("solar", "Solarleistung", "${num(it)} W", "solar") }
                a.batterySoc?.let { out += Item("battery", "Akku", "${num(it)} %", "battery") }
                a.homeLoad?.let { out += Item("home_load", "Hausverbrauch", "${num(it)} W", "power") }
            }

            val h = app.hue.state.value
            if (h.configured && h.lights.isNotEmpty()) {
                val on = de.oettlin.smarthometv.allLamps(app, app.liveSnapshot()).count { it.on && it.reachable }
                out += Item("lights", "Lichter", if (on == 0) "Lichter aus" else if (on == 1) "1 Licht an" else "$on Lichter an", "light")
            }

            val c = app.comfee.state.value
            val s = c.status
            if (c.configured && c.online && s != null) {
                out += Item("humidity", "Luftfeuchte", "${s.currentHumidity} %", "humidity")
                out += Item("temperature", "Temperatur", "${num(s.temperature, 1)} °C", "temperature")
                if (s.tankFull) alerts += "Wassertank voll"
            }

            val k = app.homeConnect.state.value
            if (k.configured && k.loggedIn && k.appliance != null) {
                val text = when {
                    k.running -> "läuft"
                    k.isOn -> "an"
                    else -> "Standby"
                }
                // Im Standby nicht in der Pille zeigen (nur an oder bei laufendem Getränk)
                if (k.isOn || k.running) out += Item("coffee", "Kaffeemaschine", text, "coffee")
                // Nur echte Störungen (Wassertank leer …), keine Erinnerungen wie „Bald entkalken“
                k.problems.firstOrNull()?.let { alerts += "Kaffee: ${de.oettlin.smarthometv.ui.alertName(it)}" }
            }

            if (out.isNotEmpty() || alerts.isNotEmpty()) {
                out += Item("alert", "Störungen", "", "alert", alerts.joinToString(" · "))
            }
            return out
        }
    }
}

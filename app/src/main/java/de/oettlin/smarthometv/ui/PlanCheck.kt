package de.oettlin.smarthometv.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.homeRooms
import de.oettlin.smarthometv.liveSnapshot

/**
 * Hilfe beim Anlegen eines Grundrisses, nur per adb (android.permission.DUMP): welche Rollläden und Heizungen
 * in welchem Planraum landen und zu welchem Raum jedes Fenster gehört.
 *   adb shell am broadcast -n de.oettlin.smarthometv/.ui.PlanCheck
 */
class PlanCheck : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = App.instance
        val s = app.liveSnapshot()
        val plan = FloorPlan.saved(app) ?: return
        val rooms = planContents(app, s, homeRooms(app, s), plan)
        rooms.forEach { r -> if (r.covers.isNotEmpty() || r.heating) Log.i("PlanCheck", "${r.room.name}: ${r.covers.joinToString { "${it.name} ${(it.closed * 100).toInt()} % zu" }}${if (r.heating) " heizt" else ""}") }
        val placed = rooms.flatMap { r -> r.covers.map { it.key } }.toSet()
        de.oettlin.smarthometv.covers(app, s).filter { it.key !in placed }.forEach { Log.i("PlanCheck", "ohne Raum: ${it.name}") }
        s.tado.rooms.forEach { Log.i("PlanCheck", "Heizung ${it.name}: ${it.heating} %, Ziel ${it.target}, Stand vor ${(System.currentTimeMillis() - s.tado.updated) / 60_000} min") }
        val closed = windowsClosed(plan, rooms)
        plan.windows.forEachIndexed { i, w -> Log.i("PlanCheck", "Fenster $i ${w.rect.toList()} → ${plan.windowRooms[i]?.name}: ${closed[i]}") }
    }
}

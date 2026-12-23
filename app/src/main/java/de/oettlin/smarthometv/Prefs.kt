package de.oettlin.smarthometv

import android.content.Context
import android.content.SharedPreferences

/** Alle Einstellungen der App, gespeichert in SharedPreferences. */
class Prefs(context: Context) {
    val raw: SharedPreferences =
        context.getSharedPreferences("smarthome", Context.MODE_PRIVATE)

    // Comfee / Midea (Werte aus "msmart-ng discover", siehe README)
    var comfeeIp: String
        get() = raw.getString("comfee_ip", "") ?: ""
        set(v) = raw.edit().putString("comfee_ip", v.trim()).apply()
    var comfeeId: String
        get() = raw.getString("comfee_id", "") ?: ""
        set(v) = raw.edit().putString("comfee_id", v.trim()).apply()
    var comfeeToken: String
        get() = raw.getString("comfee_token", "") ?: ""
        set(v) = raw.edit().putString("comfee_token", v.trim()).apply()
    var comfeeKey: String
        get() = raw.getString("comfee_key", "") ?: ""
        set(v) = raw.edit().putString("comfee_key", v.trim()).apply()

    val comfeeConfigured: Boolean
        get() = comfeeEnabled && comfeeIp.isNotBlank() && comfeeId.isNotBlank()

    // ---- Welche Funktionen genutzt werden (alles optional). Ohne gespeicherten Wert: an, wenn schon eingerichtet.
    var comfeeEnabled: Boolean
        get() = raw.getBoolean("comfee_enabled", comfeeIp.isNotBlank())
        set(v) = raw.edit().putBoolean("comfee_enabled", v).apply()
    var hueEnabled: Boolean
        get() = raw.getBoolean("hue_enabled", hueUser.isNotBlank())
        set(v) = raw.edit().putBoolean("hue_enabled", v).apply()
    var hcEnabled: Boolean
        get() = raw.getBoolean("hc_enabled", hcClientId.isNotBlank())
        set(v) = raw.edit().putBoolean("hc_enabled", v).apply()

    // ---- Pro Gerät: über die HomeKit-Brücke in Apple Home zeigen?
    var comfeeHomeKit: Boolean
        get() = raw.getBoolean("comfee_homekit", true)
        set(v) = raw.edit().putBoolean("comfee_homekit", v).apply()
    var hueHomeKit: Boolean
        get() = raw.getBoolean("hue_homekit", false)
        set(v) = raw.edit().putBoolean("hue_homekit", v).apply()
    var shellyHomeKit: Boolean
        get() = raw.getBoolean("shelly_homekit", false)
        set(v) = raw.edit().putBoolean("shelly_homekit", v).apply()
    var merossHomeKit: Boolean
        get() = raw.getBoolean("meross_homekit", false)
        set(v) = raw.edit().putBoolean("meross_homekit", v).apply()
    var homeeHomeKit: Boolean
        get() = raw.getBoolean("homee_homekit", false)
        set(v) = raw.edit().putBoolean("homee_homekit", v).apply()
    var sonoffHomeKit: Boolean
        get() = raw.getBoolean("sonoff_homekit", false)
        set(v) = raw.edit().putBoolean("sonoff_homekit", v).apply()
    var roborockHomeKit: Boolean
        get() = raw.getBoolean("roborock_homekit", false)
        set(v) = raw.edit().putBoolean("roborock_homekit", v).apply()
    var tibberHomeKit: Boolean
        get() = raw.getBoolean("tibber_homekit", false)
        set(v) = raw.edit().putBoolean("tibber_homekit", v).apply()
    var ankerHomeKit: Boolean
        get() = raw.getBoolean("anker_homekit", false)
        set(v) = raw.edit().putBoolean("anker_homekit", v).apply()
    var hcHomeKit: Boolean
        get() = raw.getBoolean("hc_homekit", true)
        set(v) = raw.edit().putBoolean("hc_homekit", v).apply()

    // Philips Hue
    var hueIp: String
        get() = raw.getString("hue_ip", "") ?: ""
        set(v) = raw.edit().putString("hue_ip", v.trim()).apply()
    var hueUser: String
        get() = raw.getString("hue_user", "") ?: ""
        set(v) = raw.edit().putString("hue_user", v).apply()

    // Home Connect (Kaffeevollautomat); Client ID/Secret aus dem Home-Connect-Entwicklerportal
    var hcClientId: String
        get() = raw.getString("hc_client_id", "") ?: ""
        set(v) = raw.edit().putString("hc_client_id", v.trim()).apply()
    var hcClientSecret: String
        get() = raw.getString("hc_client_secret", "") ?: ""
        set(v) = raw.edit().putString("hc_client_secret", v.trim()).apply()
    var hcAccessToken: String
        get() = raw.getString("hc_access", "") ?: ""
        set(v) = raw.edit().putString("hc_access", v).apply()
    var hcRefreshToken: String
        get() = raw.getString("hc_refresh", "") ?: ""
        set(v) = raw.edit().putString("hc_refresh", v).apply()
    /** Gewähltes Home-Connect-Gerät (haId); leer = automatisch (Name mit „WT“ bevorzugt). */
    var hcHaId: String
        get() = raw.getString("hc_ha_id", "") ?: ""
        set(v) = raw.edit().putString("hc_ha_id", v).apply()
    /** Weggedrückte Kaffee-Meldungen (Ereignis-Schlüssel), bis die Maschine sie selbst aufhebt. */
    var hcDismissed: Set<String>
        get() = raw.getStringSet("hc_dismissed", emptySet()) ?: emptySet()
        set(v) = raw.edit().putStringSet("hc_dismissed", v.toSet()).apply()
    /** Home-Connect-Geräte, die nicht auf der Startseite erscheinen sollen (haId). null = noch nie gesetzt. */
    var hcHidden: Set<String>?
        get() = if (raw.contains("hc_hidden")) raw.getStringSet("hc_hidden", emptySet()) else null
        set(v) = raw.edit().putStringSet("hc_hidden", v ?: emptySet()).apply()
    var hcExpiresAt: Long
        get() = raw.getLong("hc_expires", 0L)
        set(v) = raw.edit().putLong("hc_expires", v).apply()

    // Tibber (persönlicher Zugangs-Token von developer.tibber.com)
    var tibberEnabled: Boolean
        get() = raw.getBoolean("tibber_enabled", false)
        set(v) = raw.edit().putBoolean("tibber_enabled", v).apply()
    var tibberToken: String
        get() = raw.getString("tibber_token", "") ?: ""
        set(v) = raw.edit().putString("tibber_token", v.trim()).apply()

    // Anker SOLIX (Konto der Anker-App; das Passwort braucht die App für die erneute Anmeldung alle paar Tage)
    var ankerEnabled: Boolean
        get() = raw.getBoolean("anker_enabled", false)
        set(v) = raw.edit().putBoolean("anker_enabled", v).apply()
    var ankerEmail: String
        get() = raw.getString("anker_email", "") ?: ""
        set(v) = raw.edit().putString("anker_email", v.trim()).apply()
    var ankerPassword: String
        get() = raw.getString("anker_password", "") ?: ""
        set(v) = raw.edit().putString("anker_password", v).apply()
    var ankerCountry: String
        get() = raw.getString("anker_country", "DE") ?: "DE"
        set(v) = raw.edit().putString("anker_country", v.trim().uppercase()).apply()

    /** GitHub-Token mit Leserecht, nur nötig, solange das Repo privat ist (Update-Suche). */
    var githubToken: String
        get() = raw.getString("github_token", "") ?: ""
        set(v) = raw.edit().putString("github_token", v.trim()).apply()

    /** Zuletzt ausgewählte Kachel der Startseite (dort beginnt sie wieder). */
    var lastTile: String
        get() = raw.getString("last_tile", "") ?: ""
        set(v) = raw.edit().putString("last_tile", v).apply()
    /** Kachel „Alle Lichter“ in Räumen mit mehreren Hue-Lampen. */
    var roomLightTile: Boolean
        get() = raw.getBoolean("room_light_tile", true)
        set(v) = raw.edit().putBoolean("room_light_tile", v).apply()

    /** Zuletzt passende Größe der Startseite: so startet sie gleich richtig und springt nicht. */
    var uiScale: Float
        get() = raw.getFloat("ui_scale", 1f)
        set(v) = raw.edit().putFloat("ui_scale", v).apply()

    /** Raum-Zuordnung einzelner Geräte (Geräte-Schlüssel → Raumname), z. B. "hue:4" → "Schlafzimmer". */
    fun roomOf(key: String): String? = raw.getString("room_$key", null)?.takeIf { it.isNotBlank() }
    fun setRoom(key: String, room: String?) = raw.edit().apply { if (room.isNullOrBlank()) remove("room_$key") else putString("room_$key", room) }.apply()

    /** Reihenfolge der Räume auf der Startseite (Raumnamen). Räume, die hier fehlen, folgen danach in der Standardreihenfolge. */
    var roomOrder: List<String>
        get() = (raw.getString("room_order", "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = raw.edit().putString("room_order", v.joinToString("\n")).apply()

    /** Auf der Startseite ausgeblendete Räume und Geräte (Geräte-Schlüssel wie im Katalog). */
    var hiddenRooms: Set<String>
        get() = (raw.getString("hidden_rooms", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(v) = raw.edit().putString("hidden_rooms", v.joinToString("\n")).apply()
    var hiddenDevices: Set<String>
        get() = (raw.getString("hidden_devices", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(v) = raw.edit().putString("hidden_devices", v.joinToString("\n")).apply()

    /** Reihenfolge der Kacheln (Geräte-Schlüssel über alle Räume); was fehlt, folgt in der Standardreihenfolge. */
    var deviceOrder: List<String>
        get() = (raw.getString("device_order", "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = raw.edit().putString("device_order", v.joinToString("\n")).apply()
    /** Schalter und Steckdosen, die als Licht erscheinen und zu „Alle Lichter“ zählen. */
    var asLight: Set<String>
        get() = (raw.getString("as_light", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(v) = raw.edit().putString("as_light", v.joinToString("\n")).apply()
    /** Schalter, die als Lüfter erscheinen. */
    var asFan: Set<String>
        get() = (raw.getString("as_fan", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(v) = raw.edit().putString("as_fan", v.joinToString("\n")).apply()
    /** Geräte, die die App am Namen für Lüfter hält, die aber Schalter sein sollen. */
    var asSwitch: Set<String>
        get() = (raw.getString("as_switch", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(v) = raw.edit().putString("as_switch", v.joinToString("\n")).apply()

    /** Startseite: Übersicht mit Grundriss oder alle Kacheln (zuletzt benutzt). */
    var homeOverview: Boolean
        get() = raw.getBoolean("home_overview", true)
        set(v) = raw.edit().putBoolean("home_overview", v).apply()

    /** Eigener Grundriss für die Übersicht (JSON, siehe docs/GRUNDRISS.md); leer = Raster aus den Räumen. */
    var floorPlan: String
        get() = raw.getString("floor_plan", "") ?: ""
        set(v) = raw.edit().putString("floor_plan", v).apply()

    // Nuki (Web API)
    var nukiEnabled: Boolean
        get() = raw.getBoolean("nuki_enabled", false)
        set(v) = raw.edit().putBoolean("nuki_enabled", v).apply()
    var nukiToken: String
        get() = raw.getString("nuki_token", "") ?: ""
        set(v) = raw.edit().putString("nuki_token", v.trim()).apply()
    /** Aufschließen am Fernseher erlaubt; wirkt nur mit gesetztem PIN. */
    var nukiUnlock: Boolean
        get() = raw.getBoolean("nuki_unlock", false)
        set(v) = raw.edit().putBoolean("nuki_unlock", v).apply()

    // Ring (inoffizielle Schnittstelle der App; das Passwort wird nie gespeichert)
    var ringEnabled: Boolean
        get() = raw.getBoolean("ring_enabled", false)
        set(v) = raw.edit().putBoolean("ring_enabled", v).apply()
    var ringRefresh: String
        get() = raw.getString("ring_refresh", "") ?: ""
        set(v) { raw.edit().putString("ring_refresh", v).commit() }
    var ringHardware: String
        get() = raw.getString("ring_hardware", "") ?: ""
        set(v) = raw.edit().putString("ring_hardware", v).apply()
    /** Standort, dessen Tür auf diesem Fernseher klingelt. */
    var ringPlace: String
        get() = raw.getString("ring_place", "") ?: ""
        set(v) = raw.edit().putString("ring_place", v).apply()
    /** Haustür über die Gegensprechanlage öffnen erlaubt; wirkt nur mit gesetztem PIN. */
    var ringOpen: Boolean
        get() = raw.getBoolean("ring_open", false)
        set(v) = raw.edit().putBoolean("ring_open", v).apply()

    // tado° (Anmeldung per Geräte-Code; das Refresh-Token wechselt bei jeder Benutzung)
    var tadoEnabled: Boolean
        get() = raw.getBoolean("tado_enabled", false)
        set(v) = raw.edit().putBoolean("tado_enabled", v).apply()
    var tadoRefresh: String
        get() = raw.getString("tado_refresh", "") ?: ""
        set(v) { raw.edit().putString("tado_refresh", v).commit() }
    var tadoHome: Long
        get() = raw.getLong("tado_home", 0L)
        set(v) = raw.edit().putLong("tado_home", v).apply()
    /** tado X (hops.tado.com) statt V3. */
    var tadoX: Boolean
        get() = raw.getBoolean("tado_x", false)
        set(v) = raw.edit().putBoolean("tado_x", v).apply()

    /** Früher galten Raum und Ausblenden für alle Kacheln von Anker, Tibber und Luftentfeuchter zusammen: einmal auf die einzelnen übertragen. */
    fun splitTiles() {
        if (raw.getBoolean("tiles_split", false)) return
        mapOf("anker" to listOf("solar", "battery", "output", "home"), "tibber" to listOf("live", "today"), "comfee" to listOf("humidity", "temperature", "tank")).forEach { (base, parts) ->
            val keys = parts.map { "$base#$it" }
            roomOf(base)?.let { r -> keys.forEach { setRoom(it, r) } }
            if (base in hiddenDevices) hiddenDevices = hiddenDevices + keys
        }
        raw.edit().putBoolean("tiles_split", true).apply()
    }

    /** Vom Nutzer angelegte Räume, auch solange sie noch leer sind (sonst gäbe es sie erst mit dem ersten Gerät). */
    var customRooms: List<String>
        get() = (raw.getString("custom_rooms", "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = raw.edit().putString("custom_rooms", v.joinToString("\n")).apply()

    // homee (Würfel im Heimnetz)
    var homeeEnabled: Boolean
        get() = raw.getBoolean("homee_enabled", false)
        set(v) = raw.edit().putBoolean("homee_enabled", v).apply()
    var homeeHost: String
        get() = raw.getString("homee_host", "") ?: ""
        set(v) = raw.edit().putString("homee_host", v.trim()).apply()
    var homeeUser: String
        get() = raw.getString("homee_user", "") ?: ""
        set(v) = raw.edit().putString("homee_user", v.trim()).apply()
    var homeePassword: String
        get() = raw.getString("homee_password", "") ?: ""
        set(v) = raw.edit().putString("homee_password", v).apply()

    // Shelly (local, no cloud): comma-separated IPs or host names, optional device password (user "admin")
    var shellyEnabled: Boolean
        get() = raw.getBoolean("shelly_enabled", false)
        set(v) = raw.edit().putBoolean("shelly_enabled", v).apply()
    var shellyHosts: String
        get() = raw.getString("shelly_hosts", "") ?: ""
        set(v) = raw.edit().putString("shelly_hosts", v.trim()).apply()
    var shellyPassword: String
        get() = raw.getString("shelly_password", "") ?: ""
        set(v) = raw.edit().putString("shelly_password", v).apply()

    // Meross (local after a one-time key lookup): comma-separated IPs, account key from the Meross cloud (the password is never stored)
    var merossEnabled: Boolean
        get() = raw.getBoolean("meross_enabled", false)
        set(v) = raw.edit().putBoolean("meross_enabled", v).apply()
    var merossHosts: String
        get() = raw.getString("meross_hosts", "") ?: ""
        set(v) = raw.edit().putString("meross_hosts", v.trim()).apply()
    var merossKey: String
        get() = raw.getString("meross_key", "") ?: ""
        set(v) = raw.edit().putString("meross_key", v.trim()).apply()

    // Sonoff AirGuard via the eWeLink cloud (own developer app: AppID + AppSecret from dev.ewelink.cc)
    var sonoffEnabled: Boolean
        get() = raw.getBoolean("sonoff_enabled", false)
        set(v) = raw.edit().putBoolean("sonoff_enabled", v).apply()
    var sonoffEmail: String
        get() = raw.getString("sonoff_email", "") ?: ""
        set(v) = raw.edit().putString("sonoff_email", v.trim()).apply()
    var sonoffPassword: String
        get() = raw.getString("sonoff_password", "") ?: ""
        set(v) = raw.edit().putString("sonoff_password", v).apply()
    var sonoffCountryCode: String
        get() = raw.getString("sonoff_country", "+49") ?: "+49"
        set(v) = raw.edit().putString("sonoff_country", v.trim().let { if (it.startsWith("+")) it else "+$it" }).apply()
    var sonoffAppId: String
        get() = raw.getString("sonoff_appid", "") ?: ""
        set(v) = raw.edit().putString("sonoff_appid", v.trim()).apply()
    var sonoffAppSecret: String
        get() = raw.getString("sonoff_appsecret", "") ?: ""
        set(v) = raw.edit().putString("sonoff_appsecret", v.trim()).apply()

    // Bambu Lab (Cloud-Konto; Kamera und notfalls Befehle direkt im Heimnetz)
    var bambuEnabled: Boolean
        get() = raw.getBoolean("bambu_enabled", false)
        set(v) = raw.edit().putBoolean("bambu_enabled", v).apply()
    var bambuEmail: String
        get() = raw.getString("bambu_email", "") ?: ""
        set(v) = raw.edit().putString("bambu_email", v.trim()).apply()
    var bambuToken: String
        get() = raw.getString("bambu_token", "") ?: ""
        set(v) = raw.edit().putString("bambu_token", v).apply()
    var bambuUid: String
        get() = raw.getString("bambu_uid", "") ?: ""
        set(v) = raw.edit().putString("bambu_uid", v).apply()
    var bambuChina: Boolean
        get() = raw.getBoolean("bambu_china", false)
        set(v) = raw.edit().putBoolean("bambu_china", v).apply()
    /** Zuletzt gemeldete IP je Drucker (JSON Seriennummer → IP). */
    var bambuIps: String
        get() = raw.getString("bambu_ips", "") ?: ""
        set(v) = raw.edit().putString("bambu_ips", v).apply()
    var bambuHomeKit: Boolean
        get() = raw.getBoolean("bambu_homekit", false)
        set(v) = raw.edit().putBoolean("bambu_homekit", v).apply()
    /** Bild-in-Bild über anderen Apps: "off", "print" (während des Drucks immer), "interval" (alle [bambuPipEvery] Minuten kurz). */
    var bambuPip: String
        get() = raw.getString("bambu_pip", "off") ?: "off"
        set(v) = raw.edit().putString("bambu_pip", v).apply()
    var bambuPipEvery: Int
        get() = raw.getInt("bambu_pip_every", 10)
        set(v) = raw.edit().putInt("bambu_pip_every", v).apply()
    /** Position: 0 oben links, 1 oben rechts, 2 unten links, 3 unten rechts, 4 links mittig, 5 rechts mittig. */
    var bambuPipCorner: Int
        get() = raw.getInt("bambu_pip_corner", 1)
        set(v) = raw.edit().putInt("bambu_pip_corner", v).apply()
    /** Größe in Prozent der Grundgröße (352 dp breit): 50, 75 oder 100. */
    var bambuPipSize: Int
        get() = raw.getInt("bambu_pip_size", 75)
        set(v) = raw.edit().putInt("bambu_pip_size", v).apply()
    /** Modus, den der Schalter (z. B. aus Best Seat) beim Einschalten wiederherstellt. */
    var bambuPipLast: String
        get() = raw.getString("bambu_pip_last", "print") ?: "print"
        set(v) = raw.edit().putString("bambu_pip_last", v).apply()
    /** Hauptschalter aller Einblendungen über anderen Apps (aus = Kino-Modus, auch per Taste). */
    var islandOn: Boolean
        get() = raw.getBoolean("island_on", true)
        set(v) = raw.edit().putBoolean("island_on", v).apply()
    /** Abgeschaltete Arten von Einblendungen (siehe Island.Kind). */
    var islandOff: Set<String>
        get() = raw.getStringSet("island_off", emptySet()) ?: emptySet()
        set(v) = raw.edit().putStringSet("island_off", v).apply()
    var islandPriceCt: Int
        get() = raw.getInt("island_price_ct", 20)
        set(v) = raw.edit().putInt("island_price_ct", v).apply()
    var islandSolarW: Int
        get() = raw.getInt("island_solar_w", 1000)
        set(v) = raw.edit().putInt("island_solar_w", v).apply()
    /** Keine Mitteilungen nachts (23–7 Uhr). */
    var islandQuiet: Boolean
        get() = raw.getBoolean("island_quiet", true)
        set(v) = raw.edit().putBoolean("island_quiet", v).apply()
    var bambuPipCamera: Boolean
        get() = raw.getBoolean("bambu_pip_camera", true)
        set(v) = raw.edit().putBoolean("bambu_pip_camera", v).apply()

    // Roborock (Cloud der Roborock-App, Anmeldung per E-Mail-Code)
    var roborockEnabled: Boolean
        get() = raw.getBoolean("roborock_enabled", false)
        set(v) = raw.edit().putBoolean("roborock_enabled", v).apply()
    var roborockEmail: String
        get() = raw.getString("roborock_email", "") ?: ""
        set(v) = raw.edit().putString("roborock_email", v.trim()).apply()
    var roborockUser: String
        get() = raw.getString("roborock_user", "") ?: ""
        set(v) = raw.edit().putString("roborock_user", v).apply()
    var roborockBase: String
        get() = raw.getString("roborock_base", "") ?: ""
        set(v) = raw.edit().putString("roborock_base", v).apply()
    var roborockHomeId: String
        get() = raw.getString("roborock_home", "") ?: ""
        set(v) = raw.edit().putString("roborock_home", v).apply()
    /** Zufällige, feste Geräte-ID für die Roborock-Anmeldung. */
    val roborockDeviceId: String
        get() = raw.getString("roborock_device", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(22)
            .also { raw.edit().putString("roborock_device", it).apply() }

    /** Kacheln pro Reihe auf der Startseite: 0 = automatisch (alles einpassen, höchstens so klein wie 7 pro Reihe). */
    var tilesPerRow: Int
        get() = raw.getInt("tiles_per_row", 0)
        set(v) = raw.edit().putInt("tiles_per_row", v).apply()

    // HomeKit-Brücke
    /** Mit Apple Home verbinden (HomeKit-Brücke). Ohne gespeicherten Wert: an, wenn schon gekoppelt. */
    var homekitEnabled: Boolean
        get() = raw.getBoolean("homekit_enabled", raw.all.keys.any { it.startsWith("hap_user_") })
        set(v) = raw.edit().putBoolean("homekit_enabled", v).apply()

    /** True once the user chose "Later" on the background-access prompt at startup. */
    var backgroundPromptDismissed: Boolean
        get() = raw.getBoolean("background_prompt_dismissed", false)
        set(v) = raw.edit().putBoolean("background_prompt_dismissed", v).apply()
}

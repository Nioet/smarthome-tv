# Smarthome TV

Eine Smarthome-Übersicht für Android TV / Google TV, gestaltet wie Apple Home und [Best Seat](https://github.com/burni2001/best-seat).
Geräte erscheinen als Kacheln, nach Räumen sortiert. OK schaltet ein Gerät, langes OK öffnet die Feinsteuerung oder das Menü der Kachel (ausblenden, verschieben, Raum, „Als Licht anzeigen“).

**Alles ist optional.** In den Einstellungen (Zahnrad oben rechts oder Menütaste) schaltest du nur ein, was du nutzt:

| Funktion | Verbindung | Was die App kann |
|---|---|---|
| **Philips Hue** | lokal über die Hue Bridge | alle Lampen und Schalter nach Räumen, Helligkeit; Geräte mit „Ventilator“/„Lüfter“ im Namen erscheinen als Ventilator |
| **tado° (V3, X)** | Cloud, Anmeldung mit Code am Handy | Temperatur, Luftfeuchtigkeit und Zieltemperatur je Raum; ohne Auto-Assist erlaubt tado 100 Abfragen am Tag, darum alle 30 Minuten |
| **Nuki** | Cloud, API-Token aus Nuki Web | Zustand von Schloss und Tür, Verriegeln; Aufschließen nur, wenn erlaubt, und immer mit PIN |
| **Ring** | Cloud, inoffiziell (nach [ring-client-api](https://github.com/dgreif/ring)), Anmeldung am Computer auf der Seite von Ring; die App sieht das Passwort nicht. Läuft auf dem Fernseher ein VPN, muss die App davon ausgenommen sein: Ring lehnt VPN-Adressen ab | Klingeln als Einblendung mit Livebild, Livebild in der Kachel, Akkustand (Türklingeln und Gegensprechanlage mit Video; die reine Audio-Anlage ohne Bild). Haustür über die Gegensprechanlage öffnen nur, wenn erlaubt, und immer mit PIN. Bei mehreren Standorten klingelt nur der gewählte |
| **Comfee-/Midea-Luftentfeuchter** | lokal im WLAN (Midea-Protokoll V3) | Ein/Aus, Zielfeuchte, Modus, Lüfter, Raumfeuchte, Temperatur, Tank |
| **Home Connect** (Bosch/Siemens) | Cloud | Kaffeevollautomat: Ein/Standby, Getränk starten, Meldungen (Wassertank leer …) |
| **Tibber** | Cloud (offizielle API) | Strompreis jetzt, Verlauf heute/morgen als Diagramm, günstigste Zeit; mit Pulse: Verbrauch/Einspeisung live, kWh und Kosten heute |
| **Anker SOLIX** (Solarbank/Powerstation) | Cloud (inoffiziell) | Solarleistung, Akkustand, Ausgang, Hausverbrauch – *experimentell* |
| **homee** | lokal über den homee-Würfel | Schalter, Dimmer, Thermostate, Rollos, Sensoren – *neu, zum Testen* |
| **Shelly** (Unterputz-Schalter) | lokal im WLAN, ohne Cloud (Gen2+ und Gen1) | Schalter an/aus pro Kanal, aktuelle Leistung, Namen aus der Shelly-App – *neu, zum Testen* |
| **Meross** (Steckdosen) | lokal im WLAN; Schlüssel einmalig aus dem Meross-Konto | Steckdose an/aus pro Anschluss, aktuelle Leistung bei Modellen mit Messung (z. B. MSS310) – *neu, zum Testen* |
| **Sonoff AirGuard** (Luftqualität) | Cloud (eWeLink, eigene Entwickler-App) | CO₂ bzw. PM2,5, Temperatur, Luftfeuchte als Kachel – *experimentell, zum Testen* |
| **Roborock** | Cloud (inoffiziell, Anmeldung per E-Mail-Code) | Saugroboter: Zustand und Akku (alle 20 min); Steuern folgt – *neu, zum Testen* |
| **Bambu Lab** | Cloud für den Zustand (Bambu-Konto), Kamera direkt im Heimnetz | 3D-Drucker: Fortschritt, Restzeit, Temperaturen, Pause/Stopp, Licht, Kamerabild, auch als Bild-in-Bild über anderen Apps; bei zwei Kameras umschaltbar. Getestet mit dem P3C; fürs Kamerabild am Drucker „LAN Only Liveview“ einschalten |
| **Apple Home** | HomeKit-Brücke auf dem TV | zeigt ausgewählte Geräte in der Home-App |

Für jedes Gerät gibt es den Schalter **„In Apple Home zeigen“**. Geräte, die sich selbst mit Apple Home verbinden (Hue, später Tado, IKEA), laufen nicht über die Brücke.
Ist **„Mit Apple Home verbinden“** aus, startet die Brücke gar nicht.

### Anzeige in Best Seat
Smarthome TV stellt eine Kurzübersicht bereit (Stromverbrauch, Stromkosten, Strompreis, Solar, Akku, Lichter, Luftfeuchte, Kaffeemaschine, Störungen).
[Best Seat](https://github.com/burni2001/best-seat) zeigt sie als Pille neben der Uhr; dort wählst du unter *Settings > Smarthome*, welche Infos erscheinen.
Schnittstelle: `content://de.oettlin.smarthometv.summary/status`, nur lesbar, eine Zeile pro Info (`key`, `label`, `text`, `icon`, `alert`, `updated`).

**Räume:** Jedes Gerät lässt sich in den Einstellungen unter *Geräte* einem anderen Raum zuordnen. Unter *Räume* legst du Räume an, benennst sie um, verschiebst sie (↑/↓) und löschst leere Räume.

**Startseite bearbeiten:** Stift-Symbol oben rechts. Jeder Raum ist eine Spalte mit seinen Kacheln. OK nimmt eine Kachel oder einen ganzen Raum auf, die Pfeiltasten verschieben, OK legt ab. OK halten blendet aus oder wieder ein, Zurück beendet.

**Schalter als Licht oder Lüfter:** Im Menü der Kachel wechselt „Anzeigen als“ zwischen Schalter, Licht und Lüfter (Hue, Shelly, Meross, homee). Lichter zählen zu „Alle Lichter“ und werden damit auch ausgeschaltet, Lüfter erscheinen in der Übersicht.

**Übersicht:** Grundriss mit Licht, Temperatur und Luftfeuchtigkeit je Raum, dazu Strom, Energie, Raumklima, Saugroboter, 3D-Druck und Lüfter. OK auf einen Raum zeigt seine Kacheln, OK halten schaltet sein Licht. Der Knopf oben rechts wechselt zwischen Übersicht und Kacheln, Zurück führt von den Kacheln zur Übersicht. Der Grundriss gehört zur Wohnung und liegt als eigene Datei auf dem Fernseher ([docs/GRUNDRISS.md](docs/GRUNDRISS.md)); ohne Datei erscheint ein Raster aus den Räumen.

Geplante Erweiterungen (IKEA Dirigera, Roborock-Steuerung): siehe [docs/INTEGRATIONEN.md](docs/INTEGRATIONEN.md).

---

## Installieren

1. APK aus den **Releases** dieses Repos herunterladen (`smarthome-tv-<version>.apk`).
2. Am Fernseher die Entwickleroptionen und **USB-/Netzwerk-Debugging** einschalten.
3. Mit den [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) am Computer:

```bash
adb connect <IP-des-Fernsehers>:5555
adb install -r smarthome-tv-<version>.apk
```

Damit die App im Hintergrund weiterläuft (Brücke, Meldungen):

```bash
adb shell dumpsys deviceidle whitelist +de.oettlin.smarthometv
adb shell cmd appops set de.oettlin.smarthometv RUN_ANY_IN_BACKGROUND allow
```

Am Fernseher außerdem „Netzwerk-Standby“ bzw. „Schnellstart“ einschalten, sonst ist der TV im Standby nicht erreichbar.

**Lange Werte eintippen** (Client Secret, Token): Am TV die Zeile mit OK öffnen, dann am Computer
`tools/tv-einfuegen.sh <IP-des-Fernsehers>` starten und **danach** den Wert kopieren. Das Skript tippt ihn per adb ein und leert die Zwischenablage.

---

## Einrichten

### Philips Hue
IP der Bridge eintragen (steht im Router), den runden Knopf auf der Bridge drücken, dann „Koppeln“.

### Comfee-/Midea-Luftentfeuchter
Die App braucht IP, Geräte-ID, Token und Key. Am Computer im selben WLAN:

```bash
python3 -m venv venv && venv/bin/pip install msmart-ng
venv/bin/python -I tools/comfee-schluessel-holen.py
```

Das Skript findet das Gerät, fragt nach dem MSmartHome-Konto (Passwort tippst du selbst, es wird nicht gespeichert), holt Token und Key und prüft sie am Gerät.
Konten mit „Mit Apple anmelden“ haben kein Passwort: dann in der App ein Passwort setzen bzw. ein Konto mit E-Mail und Passwort nutzen.

### Home Connect (Bosch/Siemens)
1. Im [Home Connect Developer Portal](https://developer.home-connect.com) eine Anwendung anlegen, Flow **Device Flow**.
2. In der TV-App **Client ID** und **Client Secret** eintragen, „Bei Home Connect anmelden“: Der TV zeigt einen QR-Code, Anmeldung am Handy.
3. Sind mehrere Kaffeevollautomaten im Konto, in den Einstellungen den richtigen wählen (✓).

Die App nutzt den Ereignis-Kanal von Home Connect und bleibt so unter dem Limit von 1000 Anfragen am Tag.
Einschalten geht aus **Standby**, nicht aus „Aus“.

### Tibber
Auf [developer.tibber.com](https://developer.tibber.com) einloggen → **Access Token** erstellen. In der TV-App „Tibber nutzen“ einschalten und den Token eintragen (am besten mit `tools/tv-einfuegen.sh`).
Preise holt die App nur ein paarmal am Tag (Tibber bittet darum); mit einem **Pulse** kommen Verbrauch und Einspeisung live über WebSocket.

### Anker SOLIX (experimentell)
„Anker nutzen“ einschalten, E-Mail und Passwort des Anker-App-Kontos eintragen, Land (z. B. `DE`).
Die Schnittstelle ist nicht offiziell; sie ist nach [anker-solix-api](https://github.com/thomluther/anker-solix-api) nachgebaut. Das Passwort bleibt auf dem TV gespeichert,
weil sich die Anmeldung alle paar Tage erneuert. Die Feldnamen der Anlage sind nicht dokumentiert: Stimmen Werte nicht, die Zeile „Felder“ in den Einstellungen abfotografieren.

### Shelly (Unterputz-Schalter)
Einstellungen → Shelly: einschalten, die IP-Adressen der Shellys eintragen (mit Komma getrennt, im Router am besten fest vergeben) und bei gesetztem Geräte-Passwort dieses eintragen (Benutzer `admin`, gilt für alle Shellys).
Die App erkennt Gen2+ (Plus, Pro, Gen3) und Gen1 selbst. Ein Shelly 2.5 im Rollermodus erscheint als Rollladen (OK: auf/zu, während der Fahrt: Stopp). Jeder Schaltkanal wird eine Kachel (OK schaltet, bei Messung steht die Leistung dabei) und lässt sich wie alle Geräte einem Raum zuordnen.

### Meross (Steckdosen)
Einstellungen → Meross: einschalten, die IP-Adressen der Steckdosen eintragen (mit Komma getrennt, im Router fest vergeben). Die Geräte reden lokal nur mit einem Konto-Schlüssel, den es nur bei Meross gibt:
E-Mail, Passwort und Region eingeben und „Schlüssel aus Meross-Konto holen“. Die App meldet sich einmal an, speichert nur den Schlüssel (nicht das Passwort) und meldet sich wieder ab. Danach läuft alles lokal ohne Cloud.
Jeder Anschluss wird eine Kachel (OK schaltet, bei Messmodellen steht die Leistung dabei). Namen aus der Meross-App liegen nur in der Cloud; die Kacheln heißen nach Modell und Adresse.

### Sonoff AirGuard (Luftqualität)
Der AirGuard (SAWF-07P mit PM2,5/PM10, SAWF-08P mit CO₂) spricht Matter über WLAN und hat keinen lokalen eWeLink-Modus; die App liest ihn deshalb über die eWeLink-Cloud (alle 2 Minuten).
Einstellungen → Sonoff AirGuard: E-Mail und Passwort der eWeLink-App, Ländervorwahl sowie AppID und AppSecret einer eigenen App von [dev.ewelink.cc](https://dev.ewelink.cc) (kostenlos) eintragen.
Jeder AirGuard wird eine Kachel mit Messwerten; bei CO₂ über 1000 ppm oder PM2,5 über 25 µg/m³ wird sie als Warnung markiert. Die Feldnamen der Cloud sind nicht dokumentiert: Zeigen sich keine Werte, die Zeile „Felder“ in den Einstellungen abfotografieren.

### Apple Home
„Mit Apple Home verbinden“ einschalten, dann am iPhone: Home-App → **+ → Gerät hinzufügen → Weitere Optionen …** → „Smarthome TV“ → Code vom TV eingeben.
Die Warnung „nicht zertifiziert“ bestätigen. HomePod bzw. Apple TV bleiben die Steuerzentrale.

---

## Selbst bauen

JDK 17 und Android SDK (Platform 35). Dann:

```bash
gradle assembleRelease      # oder in Android Studio öffnen
```

Die APK liegt unter `app/build/outputs/apk/release/`. Hinweis: HAP-Java bringt zwei Bibliotheken doppelt mit; die Ausschlüsse stehen in `app/build.gradle.kts`.

## Aufbau des Codes

```
app/src/main/java/de/oettlin/smarthometv/
├── App.kt, Prefs.kt         Start, Einstellungen, welche Funktionen an sind
├── midea/                   Comfee/Midea: Verschlüsselung, Protokoll, Abfrage
├── hue/                     Hue Bridge (lokale REST-API)
├── homeconnect/             Home Connect (Device Flow, Ereignis-Kanal)
├── tibber/                  Tibber (GraphQL, Pulse per WebSocket)
├── anker/                   Anker SOLIX (inoffizielle Cloud-API)
├── homekit/                 HomeKit-Brücke (HAP-Java) und die Geräte dafür
├── service/                 Hintergrund-Dienst + Autostart
└── ui/                      Oberfläche (Compose for TV)
```

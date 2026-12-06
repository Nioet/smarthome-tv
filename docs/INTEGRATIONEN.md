# Geplante Integrationen: Tado, Roborock, IKEA, homee

Stand: Plan, noch nicht gebaut und nicht an echten Geräten geprüft. Angaben zu fremden Schnittstellen bitte vor dem Bau gegen die aktuelle Doku bzw. die genannten Open-Source-Projekte prüfen, sie ändern sich häufig.

Grundsätze wie bei den vorhandenen Funktionen:

- Jede Integration ist **optional** (Schalter „… nutzen“ in den Einstellungen) und erscheint nur dann auf der Startseite.
- Pro Integration ein Schalter **„In Apple Home zeigen“**. Er ist **aus und ausgeblendet**, wenn das System sich selbst mit Apple Home verbindet (Tado, IKEA). Doppelte Geräte in der Home-App wollen wir nicht.
- Zugangsdaten tippt der Nutzer selbst ein (oder per `tools/tv-einfuegen.sh`), Passwörter werden nie gespeichert. Wo es geht: Anmeldung per Code am Handy.
- Rate-Limits beachten: Ereignisse statt Dauerabfrage, Abfrage nur, solange die App sichtbar ist, wenn kein Ereigniskanal existiert.
- Jede Integration bekommt in den Einstellungen eine Zeile „Zustand“ mit Rohwerten zur Fehlersuche.

---

## IKEA (Dirigera-Hub) – lokal, am einfachsten

| | |
|---|---|
| Verbindung | lokal im Heimnetz, HTTPS-REST auf dem Hub (Port 8443) plus WebSocket für Ereignisse |
| Anmeldung | Kopplung per Knopf am Hub (Ablauf wie OAuth mit PKCE), danach ein dauerhaftes Token |
| Geräte | Lampen (an/aus, Helligkeit, Farbtemperatur), Steckdosen, Rollos, Luftreiniger, Sensoren (Bewegung, Tür, Wasser, Luftqualität) |
| Apple Home | Dirigera ist selbst HomeKit-/Matter-fähig → **nicht** über die Brücke |
| Vorbild | Python-Bibliothek `dirigera` (Leggin/dirigera), Home-Assistant-Integration „IKEA Dirigera“ |

Umsetzung:
1. Hub per mDNS finden (oder IP eintragen), Kopplung: Code anfordern → „Bitte Knopf am Hub drücken“ → Token speichern.
2. `GET /v1/devices` beim Start, danach Änderungen über den WebSocket.
3. Räume aus dem Hub übernehmen und mit den Hue-Räumen gleichen Namens zusammenführen (eine Kachelreihe „Wohnzimmer“).
4. Kacheltypen: Lampe (wie Hue), Steckdose (Schalter), Rollo (Detailfenster mit Auf/Ab/Stopp, Position), Luftreiniger (Lüfterstufe), Sensoren (nur Anzeige).

Aufwand: mittel. Gut testbar, da lokal.

---

## Tado – Cloud, Anmeldung per Code

| | |
|---|---|
| Verbindung | Cloud. Klassisches Tado (V3+): `my.tado.com/api/v2`; **Tado X** nutzt eine andere Schnittstelle (`hops.tado.com`), muss getrennt behandelt werden |
| Anmeldung | Seit 2025 OAuth **Device Code Flow**: TV zeigt Code/QR, Anmeldung am Handy (wie Home Connect). Kein Passwort in der App |
| Limits | Tado begrenzt die Anfragen pro Tag stark (ohne Auto-Assist-Abo sehr wenig). Also: Abfrage nur bei sichtbarer App, Intervall ≥ 5 Minuten, Schalten sparsam |
| Geräte | Räume (Zonen): Ist-Temperatur, Luftfeuchte, Soll-Temperatur, Heizbedarf, offene Fenster, Anwesenheit (Home/Away) |
| Apple Home | Tado verbindet sich selbst mit Apple Home → **nicht** über die Brücke |
| Vorbild | Python `PyTado`, Home-Assistant-Integration „tado“ (beide mit Device Flow) |

Umsetzung:
1. Device Flow wie bei Home Connect (gleiches Login-Fenster mit QR-Code wiederverwenden).
2. `GET /homes/{id}/zones` und `.../zoneStates` (ein Aufruf für alle Räume).
3. Kachel je Raum: „21,5 °C · Soll 21 °C“; Detailfenster: Soll-Temperatur −/+, „Zurück zum Zeitplan“, Aus.
4. Oben in der Kopfzeile eine Pille „Heizung: 3 Räume heizen“.

Aufwand: mittel. Wichtig: Limits ernst nehmen, sonst sperrt Tado für den Rest des Tages.

---

## Roborock – Cloud + lokal, am aufwendigsten

| | |
|---|---|
| Verbindung | Inoffiziell. Anmeldung an der Roborock-Cloud (E-Mail + Code), daraus Gerätedaten inkl. lokalem Schlüssel; Steuerung dann **lokal** über das Roborock-Protokoll (TCP, verschlüsselt) oder per MQTT über die Cloud |
| Anmeldung | E-Mail-Code an das Roborock-Konto (der Code kommt per Mail, der Nutzer tippt ihn am TV ein) |
| Geräte | Saugroboter: Status, Akku, Fehler, Starten/Pause/Zur Station, Räume reinigen, Absaug-/Wischstatus |
| Apple Home | Roborock verbindet sich (je nach Modell) nicht selbst mit Apple Home. HomeKit kennt Saugroboter nur über Matter; HAP-Java nicht. Option „In Apple Home zeigen“ als **Schalter „Saugen“** (an = Reinigung läuft, aus = zur Station) |
| Vorbild | Python `python-roborock` (Home-Assistant-Integration „Roborock“) |

Umsetzung:
1. Cloud-Anmeldung per Mail-Code, Heimdaten laden (Geräte, lokaler Schlüssel, Räume).
2. Lokale Verbindung zum Roboter (Protokoll aus `python-roborock` nachbauen), Status regelmäßig abfragen.
3. Kachel „Saugroboter · Lädt 84 %“; Detailfenster: Start, Pause, Zur Station, Räume auswählen.

Aufwand: hoch (Protokoll nachbauen, modellabhängig). Erst angehen, wenn IKEA und Tado laufen.

---

## homee – lokal über den homee-Würfel (Brain Cube)

| | |
|---|---|
| Verbindung | lokal im Heimnetz: HTTP für die Anmeldung, danach eine WebSocket-Verbindung zum homee (Port 7681), über die Geräte und Änderungen laufen |
| Anmeldung | Benutzername und Passwort des homee-Kontos einmalig; der homee gibt ein Zugangs-Token zurück, das die App speichert (Passwort danach nicht mehr nötig) |
| Geräte | alles, was am homee hängt (Z-Wave, Zigbee, EnOcean …): Schalter, Dimmer, Steckdosen mit Verbrauch, Thermostate, Rollos, Sensoren (Temperatur, Feuchte, Tür/Fenster, Bewegung, Rauch, Wasser) |
| Apple Home | homee verbindet sich nicht selbst mit Apple Home → Schalter **„In Apple Home zeigen“** pro Gerät anbieten (HAP-Java kennt Schalter, Lampe, Steckdose, Thermostat, Rollo, Sensoren) |
| Vorbild | Python `pyHomee` (Home-Assistant-Integration „homee“): Anmeldung, Nachrichtenformat (`GET:nodes`, `PUT:attributes?…`), Attribut-Typen |

Umsetzung:
1. homee per IP eintragen (oder per Suche im Netz), Benutzer und Passwort, Token holen und speichern.
2. WebSocket öffnen, `GET:nodes` → alle Geräte mit Attributen; danach kommen Änderungen von selbst.
3. Attribut-Typen auf Kacheln abbilden: Schalten (an/aus), Dimmen (Helligkeit), Temperatur/Soll-Temperatur, Rollo-Position, Messwerte (W, kWh, °C, %).
4. Räume („Gruppen“ bzw. Räume im homee) mit gleichnamigen Hue-Räumen zusammenführen.
5. Pro Gerät „In Apple Home zeigen“; die Brücke bekommt dafür neue Gerätetypen.
6. Kurzübersicht für Best Seat: z. B. offene Fenster, Raumtemperatur, Verbrauch einer Steckdose.

Aufwand: mittel. Gut testbar, weil lokal – aber nur dort, wo ein homee steht.

## Reihenfolge (Vorschlag)

1. homee (lokal, viele Geräte auf einmal)
2. IKEA Dirigera (lokal, gut testbar)
3. Tado (Device Flow existiert schon in der App)
4. Roborock

Getestet werden muss am Philips-TV mit den echten Geräten; für Rückmeldungen jeweils die Zeile „Zustand“ in den Einstellungen abfotografieren.

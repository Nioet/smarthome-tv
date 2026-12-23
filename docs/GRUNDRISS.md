# Eigener Grundriss für die Übersicht

Der Grundriss gehört zur Wohnung und liegt deshalb nicht in diesem Repository. Jeder Fernseher bekommt seine eigene Datei.
Ohne Datei zeigt die Übersicht ein Raster aus den Räumen der App.

## Übertragen

```bash
adb push grundriss.json /sdcard/Android/data/de.oettlin.smarthometv/files/grundriss.json
```

Danach die App neu öffnen. Sie übernimmt die Datei in ihre Einstellungen (damit auch ins verschlüsselte Backup) und löscht sie
aus dem Ordner. Entfernen: Einstellungen → Darstellung → „Grundriss entfernen“.

## Aufbau

Alle Maße in einer beliebigen Einheit, Ursprung oben links, möglichst quer (etwa 1,8 : 1).
Rechtecke sind `[links, oben, rechts, unten]`, Umrisse `[x, y, x, y, …]`.

```json
{
  "width": 1000, "height": 550,
  "outline": [0, 0, 1000, 0, 1000, 480, 0, 480],
  "rooms": [
    { "name": "Küche", "aliases": ["küche"], "box": [20, 20, 480, 460] },
    { "name": "Wohnen", "aliases": ["wohnzimmer", "wohnen"], "box": [500, 20, 980, 460], "corners": [500, 20, 980, 20, 980, 460, 500, 460] },
    { "name": "Balkon", "aliases": ["balkon"], "box": [700, 490, 980, 545], "outdoor": true }
  ],
  "zones": [ { "rooms": ["Küche", "Wohnen"], "at": [490, 240] } ],
  "doors": [[478, 100, 502, 180]], "windows": [[100, 5, 200, 15]], "entrances": [], "walls": [],
  "furniture": [[600, 200, 800, 300, 8]]
}
```

- `aliases`: Namen, unter denen der Raum in der App vorkommt. Teil des Namens reicht.
- `zones`: offene Bereiche mit gemeinsamer Temperatur; `at` ist die Mitte der Anzeige.
- `windows`: `[links, oben, rechts, unten]` oder ausführlich
  `{ "rect": [100, 5, 200, 15], "room": "Küche", "shutter": "Küche links", "door": true, "hinge": "right" }`.
  Rollläden des Raums erscheinen von selbst auf seinen Fenstern. `shutter` (Teil des Gerätenamens) ordnet einen bestimmten zu,
  `door` zeichnet einen Flügel zum Öffnen, `"slide": "right"` (`left`, `up`, `down`) stattdessen eine Schiebetür, die in diese Richtung aufgeht. `contact` (Teil des Namens eines homee-Türkontakts) zeigt sie offen oder zu. Prüfen: `adb shell am broadcast -n de.oettlin.smarthometv/.ui.PlanCheck`, dann `adb logcat -d -s PlanCheck`.
- `solar`, `battery`: Rechtecke für Solarmodule und Akku; Module leuchten, wenn sie Strom liefern, der Akku füllt sich nach Ladestand.
- `entrances`: Wohnungstür; mit Nuki grün = verriegelt, orange = nicht verriegelt oder offen, rot = Schloss prüfen.
- `furniture`: fünfter Wert ist der Eckenradius.

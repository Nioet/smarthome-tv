#!/bin/zsh
# Tippt einen Wert, den du NACH dem Start kopierst, in das gerade offene Textfeld am TV.
# Ablauf: 1) Am TV die Zeile mit OK öffnen (Tastatur offen)  2) dieses Skript starten
#         3) innerhalb von 90 Sekunden den Wert kopieren (z. B. das Client Secret im Portal)
# TV-Adresse: erstes Argument oder Umgebungsvariable TV_IP, z. B.  ./tv-einfuegen.sh 192.168.1.50
TV_IP=${1:-$TV_IP}
[ -z "$TV_IP" ] && { echo "Aufruf: $0 <IP des Fernsehers>"; exit 1; }
ADB=${ADB:-adb}
export ANDROID_SERIAL=$TV_IP:5555
$ADB connect $TV_IP:5555 >/dev/null

VORHER=$(pbpaste | tr -d '\r\n')
WERT=""
for i in {1..180}; do
  JETZT=$(pbpaste | tr -d '\r\n')
  if [ -n "$JETZT" ] && [ "$JETZT" != "$VORHER" ] && [[ "$JETZT" != *tv-einfuegen.sh* ]]; then
    WERT=$JETZT; break
  fi
  sleep 0.5
done
[ -z "$WERT" ] && { echo "Nichts Neues kopiert (90 Sekunden gewartet). Erst starten, dann den Wert kopieren."; exit 1; }

# Feld vorher leeren (Strg+A, Löschen), dann einfügen; Leerzeichen als %s, Sonderzeichen schützen
$ADB shell input keycombination 113 29; $ADB shell input keyevent 67
ESC=$(/usr/bin/python3 -I -c 'import shlex,sys; print(shlex.quote(sys.argv[1].replace(" ", "%s")))' "$WERT")
$ADB shell input text "$ESC" && echo "Eingefügt (${#WERT} Zeichen). Jetzt am TV Zurück drücken, dann ist es gespeichert."
# Zwischenablage wieder leeren, damit der Wert nicht herumliegt
pbcopy < /dev/null

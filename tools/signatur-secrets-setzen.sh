#!/bin/zsh
# Legt die vier Repo-Secrets für die Release-Signatur (GitHub Actions) an – einmalig, vom Repo-Eigentümer auszuführen.
# Standard: der bisherige Schlüssel ~/.android/debug.keystore, damit installierte Geräte updatefähig bleiben.
# Anderer Keystore:  ./signatur-secrets-setzen.sh /pfad/zu/release.jks <alias>   (fragt dann nach den Passwörtern)
set -e
GH=${GH:-$(command -v gh || echo ~/.local/bin/gh)}
REPO=${REPO:-Nioet/smarthome-tv}
KS=${1:-$HOME/.android/debug.keystore}
[ -f "$KS" ] || { echo "Keystore nicht gefunden: $KS"; exit 1; }
if [ -z "$1" ]; then
  ALIAS=androiddebugkey; STOREPW=android; KEYPW=android
else
  ALIAS=${2:?Alias fehlt}
  read -rs "STOREPW?Keystore-Passwort: "; echo
  read -rs "KEYPW?Key-Passwort (Enter = gleich): "; echo
  KEYPW=${KEYPW:-$STOREPW}
fi
echo "Zertifikat:"; keytool -list -v -keystore "$KS" -storepass "$STOREPW" -alias "$ALIAS" | grep -m1 SHA256
base64 -i "$KS" | tr -d '\n' | "$GH" secret set SIGNING_KEYSTORE_BASE64 -R "$REPO"
printf %s "$STOREPW" | "$GH" secret set SIGNING_STORE_PASSWORD -R "$REPO"
printf %s "$ALIAS"   | "$GH" secret set SIGNING_KEY_ALIAS -R "$REPO"
printf %s "$KEYPW"   | "$GH" secret set SIGNING_KEY_PASSWORD -R "$REPO"
echo "Fertig. Prüfen: $GH secret list -R $REPO"

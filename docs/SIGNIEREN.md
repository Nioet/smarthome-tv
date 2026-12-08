# APK-Signatur

Android installiert ein Update nur, wenn die neue APK mit **demselben Schlüssel** signiert ist wie die installierte.
Bisher wurde mit dem Debug-Schlüssel des jeweiligen Rechners signiert (`~/.android/debug.keystore`, pro Rechner
verschieden). Ab jetzt signiert der Workflow `.github/workflows/release.yml` bei jedem Tag `v*` mit einem festen Schlüssel.

## Einmalig einrichten (Repo-Eigentümer)

**Empfohlen: den bisherigen Schlüssel weiterverwenden**, dann bleiben alle bereits mit deinem Rechner installierten
Versionen updatefähig (Standard-Debug-Keystore: Alias `androiddebugkey`, Passwörter `android`):

Am einfachsten mit dem Skript (braucht `gh`, angemeldet als Repo-Eigentümer), es legt alle vier Secrets an:

```bash
tools/signatur-secrets-setzen.sh
```

Oder von Hand: `base64 -i ~/.android/debug.keystore | pbcopy` (macOS; Linux: `base64 -w0 ...`) und die Secrets unten anlegen.

Alternativ neuen Schlüssel erzeugen (dann müssen alle Geräte einmal neu installiert werden):

```bash
keytool -genkeypair -v -keystore smarthome-tv.jks -alias smarthometv -keyalg RSA -keysize 4096 -validity 36500
base64 -i smarthome-tv.jks | pbcopy
```

Unter *Settings → Secrets and variables → Actions → New repository secret* anlegen:

| Secret | Inhalt |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | Keystore-Datei als Base64 (Ausgabe oben) |
| `SIGNING_STORE_PASSWORD` | Keystore-Passwort (Debug-Keystore: `android`) |
| `SIGNING_KEY_ALIAS` | Alias (Debug-Keystore: `androiddebugkey`) |
| `SIGNING_KEY_PASSWORD` | Key-Passwort (Debug-Keystore: `android`) |

Den Keystore **nie** ins Repo legen (`*.jks` ist ignoriert) und zusätzlich sicher sichern (Passwortmanager):
geht er verloren, können Geräte nur nach Deinstallation neu installieren.

## Release bauen

1. `versionCode` erhöhen (muss immer steigen) und `versionName` in `app/build.gradle.kts` anpassen.
2. `git tag v0.5.0 && git push origin v0.5.0` (Tag muss zu `versionName` passen).
3. Der Workflow erstellt das Release mit `smarthome-tv-<version>.apk`. Der SHA-256-Fingerabdruck des Zertifikats
   steht in der Job-Zusammenfassung und muss bei allen Releases gleich sein.

## Lokal mit demselben Schlüssel bauen (optional)

`keystore.properties` im Repo-Root anlegen (ist ignoriert):

```
storeFile=/pfad/zu/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

dann `gradle assembleRelease`. Ohne Schlüssel wird weiter mit dem Debug-Schlüssel signiert.

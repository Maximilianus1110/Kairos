# Kairos

Android-TV-Prototyp mit Kotlin Multiplatform und Compose. Die Startseite lädt Action, Thriller und Drama von Netzkino. Suchbegriffe gehen direkt an Netzkino. Es gibt keine eigene Anmeldung, Telemetrie oder Serverpflicht.

## Bauen und prüfen

JDK 17, Android SDK 35 und Build Tools 34.0.0 installieren. ANDROID_HOME auf das SDK setzen.

```sh
./gradlew assembleDebug desktopTest :kairos-engine:jvmTest
adb install -r build/outputs/apk/debug/Kairos-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

TV-Test ab Android 7. Eine Kategorie wählen, einen Film starten und mit Zurück zum Katalog wechseln. Danach einen Suchbegriff wie „Liebe“ ausprobieren. Unter „Update prüfen“ kann Android die Erlaubnis zur Installation aus dieser Quelle verlangen.

## Aufbau

- `engine/` ist ein eingebundener Stand der eigenständigen Kairos Engine. Der Quellcommit steht in `engine/UPSTREAM_COMMIT`. Die Engine lässt sich mit `./gradlew -p engine jvmTest` separat testen. Die lokale Engine-Kopie dient als Grundlage, bis das private GitHub-Repo verfügbar ist.
- Die Engine lädt Netzkino-Kategorien und durchsucht Netzkino und Internet Archive parallel. Suchergebnisse zeigen ihren Anbieter. Der Player erhält beim Öffnen eines Treffers die aufgelöste Stream-URL.
- `commonMain` enthält den Compose-Katalog und die Versionsprüfung. `androidMain` enthält VideoView, In-App-Updates und die verschlüsselte Tokenablage. Desktop ist ein Kompilier- und Testziel.
- Serien, weitere Anbieter, ResolveURL und Trakt sind offen. Die Bestandsaufnahme zur Portierung steht in `engine/README.md`.

## Private Entwicklungsupdates

Einmalig Kairos 0.1.2 per `adb install -r Kairos-0.1.2.apk` über die bisherige Debug-APK installieren. Den vorhandenen Signaturschlüssel weiterverwenden. In Kairos **GitHub-Token** öffnen und ein [Fine-grained Personal Access Token](https://github.com/settings/personal-access-tokens/new) für das Repository `Maximilianus1110/Kairos` mit **Contents → Read-only** hinterlegen. Das Token nur am TV eingeben.

Danach **Update prüfen** auswählen und den Android-Installationsdialog bestätigen. Falls Android die Installationsberechtigung anfordert, Kairos erlauben und die Prüfung wiederholen.

Private Entwicklungsstände verwenden einen Tag `vX.Y.Z`, eine höhere `versionCode` und eine `Kairos.apk`. Kairos unterstützt Release-Assets oder die Datei `vX.Y.Z/Kairos.apk` im privaten Branch `dev-apks` desselben Repos. Die APK vor dem GitHub-Release bereitstellen. Die Versionsnummer der APK muss zum Tag passen. Die APKs mit demselben lokalen Schlüssel signieren und diesen außerhalb von Git sichern. Kairos prüft Größe, Paketname, Version und Signatur vor dem Installationsdialog.

## Herkunft

GPLv3, siehe LICENSE. VersionUtils.kt stammt unverändert aus NuvioMedia/NuvioTV, Commit a883c2a972786347bc8a6b7a0b035e1fee4b2367, app/src/main/java/com/nuvio/tv/updater/VersionUtils.kt. Der Netzkino-Adapter basiert auf dem Python-Modul plugin.video.xstream/sites/netzkino.py aus dem Kodi-Setup (GPLv3), für Kotlin und die Kategorieabfragen angepasst.

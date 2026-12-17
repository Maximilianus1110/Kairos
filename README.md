# Kairos

Android-TV-Prototyp mit Kotlin Multiplatform und Compose. Die Startseite lädt Action, Thriller und Drama von Netzkino. Suchbegriffe gehen direkt an Netzkino. Es gibt keine eigene Anmeldung, Telemetrie oder Serverpflicht.

## Bauen und prüfen

JDK 17, Android SDK 35 und Build Tools 34.0.0 installieren. ANDROID_HOME auf das SDK setzen.

```sh
./gradlew assembleDebug desktopTest :provider:jvmTest
adb install -r build/outputs/apk/debug/Kairos-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

TV-Test ab Android 7. Eine Kategorie wählen, einen Film starten und mit Zurück zum Katalog wechseln. Danach einen Suchbegriff wie „Liebe“ ausprobieren. Unter „Update prüfen“ kann Android die Erlaubnis zur Installation aus dieser Quelle verlangen.

## Aufbau

- provider ist ein eigenes Kotlin-Modul. StreamService lädt Kategorien und Suchtreffer über einen injizierten HTTP-Adapter. Es läuft im App-Prozess und lässt sich mit `:provider:jvmTest` isoliert testen. Änderungen benötigen derzeit eine neue APK.
- commonMain enthält den Compose-Katalog und die Versionsprüfung. Desktop ist ein Kompilier- und Testziel.
- androidMain enthält den Netzkino-HTTP-Adapter, JSON-Verarbeitung, VideoView und GitHub-Updates.
- Bisher ist nur der direkte Netzkino-MP4-Zweig umgesetzt. Serien, weitere Anbieter, ResolveURL und Trakt sind offen.

## Veröffentlichungen

Die App liest das neueste stabile Release aus Maximilianus1110/Kairos-Releases. Tag vX.Y.Z, APK-Name Kairos.apk. versionName entsprechend setzen, versionCode immer erhöhen. Vor dem Installationsdialog prüft die App Paket, Version und Signatur. Android prüft die Signatur erneut. Debug-Builds nur lokal testen. Für öffentliche Builds mit `./gradlew assembleRelease` bauen und die unsignierte APK mit zipalign und apksigner mit einem dauerhaft gesicherten eigenen Schlüssel signieren. Beim Wechsel vom Debug-Schlüssel ist einmalig eine Deinstallation erforderlich.

Zum Release den passenden Quellstand mit `git archive --format=zip -o Kairos-source.zip HEAD` beilegen. Keine Schlüssel oder privaten Konfigurationen einchecken.

## Herkunft

GPLv3, siehe LICENSE. VersionUtils.kt stammt unverändert aus NuvioMedia/NuvioTV, Commit a883c2a972786347bc8a6b7a0b035e1fee4b2367, app/src/main/java/com/nuvio/tv/updater/VersionUtils.kt. Der Netzkino-Adapter basiert auf dem Python-Modul plugin.video.xstream/sites/netzkino.py aus dem Kodi-Setup (GPLv3), für Kotlin und die Kategorieabfragen angepasst.

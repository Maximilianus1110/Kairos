# Kairos

Private Film- und Serien-App für Google TV. Die Oberfläche orientiert sich an Arctic Fuse 2. Links führt die Seitenleiste zu Entdecken, Filmen, Serien, Suche, Watchlist und Einstellungen. Mit Rechts geht es zurück in die Posterreihen. Im Player öffnet Steuerkreuz oben die Wiedergabesteuerung.

## Fernbedienung

- In einer Posterreihe öffnet Links am Reihenanfang die Navigation. Rechts führt von der Navigation zur zuletzt fokussierten Karte der Seite. OK öffnet die Details. Zurück stellt den Fokus auf der letzten Karte wieder her.
- Im Player blenden Hoch oder OK die Steuerung ein. Hoch über der Symbolleiste fokussiert die Zeitleiste. Links und Rechts springen dort 10 Sekunden zurück oder 30 Sekunden vor. Unten geht es zurück zur Symbolleiste.
- **Quellen**, **Episoden**, **Tonspur** und **Untertitel** öffnen ein Auswahlfenster mit Fokus auf der aktiven Option. Zurück schließt erst das Auswahlfenster oder das OSD. Bei ausgeblendeter Steuerung beendet Zurück die Wiedergabe.

## Bauen und prüfen

JDK 17, Android SDK 35 und Build Tools 34.0.0 installieren. ANDROID_HOME auf das SDK setzen.

```sh
./gradlew assembleDebug desktopTest :kairos-engine:jvmTest
adb install -r build/outputs/apk/debug/Kairos-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

TV-Test ab Android 7. Einen Film und eine Serie öffnen, starten und mit Zurück zur gewählten Reihe wechseln. Im Player Wiedergabe, Staffelwechsel, Tonspuren und Episodenauswahl testen. Lokaler Verlauf und Watchlist stehen sofort bereit.

## Katalog, Player und Trakt

- Netzkino liefert Kategorien, Filme, Serien und Episoden. Internet Archive und die eingebundenen xStream-Provider erweitern die Suche. Kairos zeigt aufgelöste Hoster im Player unter **Quellen** an. Alternative Filmquellen erscheinen bei übereinstimmender IMDb-ID oder bei übereinstimmendem Titel und Produktionsjahr. Der Stand je Anbieter ist in `engine/README.md` dokumentiert.
- `engine/` ist ein eingebundener Stand der eigenständigen Kairos Engine. Der Quellcommit steht in `engine/UPSTREAM_COMMIT`. Die Engine lässt sich mit `./gradlew -p engine jvmTest` separat testen.
- Media3 übernimmt Wiedergabe, Ton- und Untertitelspuren, Quellenwechsel und das Fortsetzen. Der Nachtmodus verwendet die Android-Audioeffekte, sofern die aktive Audiokette sie unterstützt.
- Für Trakt in **Einstellungen** optional eine öffentliche Client-ID einer eigenen Trakt-App eingeben und den angezeigten Code am Handy bestätigen. Fortschritt und Watchlist synchronisieren sich für eindeutig zugeordnete Titel. Bei Bedarf einen TMDB API Read Access Token hinterlegen. TMDB ergänzt Metadaten und die Zuordnung für TheIntroDB.
- Der Import und Export enthält nur die Wiedergabeeinstellungen. Trakt-, TMDB- und GitHub-Zugangsdaten liegen verschlüsselt auf dem Gerät.

## Private Entwicklungsupdates

Einmalig Kairos 0.1.2 per `adb install -r Kairos-0.1.2.apk` über die bisherige Debug-APK installieren. Den vorhandenen Signaturschlüssel weiterverwenden. In Kairos **GitHub-Token** öffnen und ein [Fine-grained Personal Access Token](https://github.com/settings/personal-access-tokens/new) für das Repository `Maximilianus1110/Kairos` mit **Contents → Read-only** hinterlegen. Das Token nur am TV eingeben.

Danach **Update prüfen** auswählen und den Android-Installationsdialog bestätigen. Falls Android die Installationsberechtigung anfordert, Kairos erlauben und die Prüfung wiederholen.

Private Entwicklungsstände verwenden einen Tag `vX.Y.Z`, eine höhere `versionCode` und eine `Kairos.apk`. Kairos unterstützt Release-Assets oder die Datei `vX.Y.Z/Kairos.apk` im privaten Branch `dev-apks` desselben Repos. Die APK vor dem GitHub-Release bereitstellen. Die Versionsnummer der APK muss zum Tag passen. Die APKs mit demselben lokalen Schlüssel signieren und diesen außerhalb von Git sichern. Kairos prüft Größe, Paketname, Version und Signatur vor dem Installationsdialog.

## Herkunft

GPLv3, siehe LICENSE. Das TV-Layout und die Fokuswege orientieren sich an Arctic Fuse 2 von jurialmunkey und dem Kodi-Setup bei Commit b62d340. Die Figtree- und Font-Awesome-Free-Schriften stammen aus dessen Font-Ordner. Die Lizenztexte liegen in `third-party/`. Die Herkunft übernommener Nuvio-Bausteine steht in den Quellen. VersionUtils.kt stammt unverändert aus NuvioMedia/NuvioTV, Commit a883c2a972786347bc8a6b7a0b035e1fee4b2367, app/src/main/java/com/nuvio/tv/updater/VersionUtils.kt. Der Netzkino-Adapter basiert auf dem Python-Modul plugin.video.xstream/sites/netzkino.py aus dem Kodi-Setup (GPLv3), für Kotlin und die Kategorieabfragen angepasst.

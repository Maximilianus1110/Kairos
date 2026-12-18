# Kairos

Private Film- und Serien-App für **Android Mobile** und **Google TV / Android TV** auf Basis von Kotlin Multiplatform (`:shared`) und der clientseitigen xStream-Provider-Engine (`engine/`).

## Projektstruktur

- `engine/` (`:kairos-engine`) – Clientseitige KMP/JVM-Engine für Katalog, parallele Suche und Hoster-Auflösung (xStream-Anbieter, Netzkino, Internet Archive).
- `shared/` (`:shared`) – Gemeinsame Kotlin-Multiplatform-Schicht: TMDB-Katalog- & Detail-Client, TMDB→xStream Multi-Provider-Matcher, Trakt-Synchronisation, lokale Bibliothek (80-%-Gesehen-Regel), TheIntroDB-Segmente sowie verschlüsselte Einstellungen.
- `mobile/` (`de.kairos.mobile`) – Android-Mobile-App mit Jetpack Compose, Material 3 + eigenem Kairos-Designsystem, Coil und Media3 (Touch-Gesten, Landscape/Portrait-Wechsel, Intro-Skip, Nachtmodus, Nächste Episode, Bild-in-Bild).
- `tv/` (`de.kairos.tv`) – Google-TV-/Android-TV-App im Arctic-Fuse-2-Stil.

## Bauen und prüfen

JDK 17+, Android SDK 35 und Build Tools 34.0.0/35.0.0 installieren und `ANDROID_HOME` auf das SDK setzen.

```sh
# Alle Unit-Tests (Engine + Shared KMP) und beide Debug-APKs bauen
./gradlew :kairos-engine:jvmTest :shared:desktopTest :mobile:assembleDebug :tv:assembleDebug

# Android Mobile installieren und starten
adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
adb shell am start -n de.kairos.mobile/.MainActivity

# Android TV installieren und starten
adb install -r tv/build/outputs/apk/debug/tv-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

### TMDB-Einrichtung (Android Mobile)

Beim ersten Start der Mobile-App wird einmalig der **TMDB API Read Access Token (v4)** abgefragt, live gegen TMDB geprüft und über den Android Keystore verschlüsselt gespeichert. Der Token lässt sich jederzeit unter **Profil → TMDB API Read Access Token** ändern.

Für lokale Entwicklungs-Builds kann optional `KAIROS_TMDB_TOKEN=<token>` in `local.properties` (nicht in Git) oder als Umgebungsvariable gesetzt werden.

## Android Mobile (v1)

- **Vier feste Haupttabs**: **Start** (Filterchips *Für dich*, *Filme*, *Serien*, *Anime*, *Dokus*, 4:5-Hero-Karussell, *Weiterschauen*, TMDB-Posterreihen), **Entdecken** (Suche, letzte Suchanfragen, Typ-/Genre-/Jahr-/Sortierfilter, Postergrid), **Bibliothek** (*Meine Liste* 2-/3-spaltig & *Verlauf* mit Fortsetzen/Entfernen) und **Profil** (Wiedergabeeinstellungen, Quellenmodus, Trakt-Login per Gerätecode, TMDB-Token, aktivierbare xStream-Anbieter).
- **Quellenauswahl**: Der weiße Haupt-Button **Abspielen** startet direkt die beste verfügbare xStream-Quelle mit Auto-Failover; über **Quellen** (auf Detailseite & im Player) lassen sich alle aufgelösten Anbieter & Hoster gezielt im Bottom-Sheet auswählen. In den Einstellungen optional auf *„Immer zuerst Quelle wählen“* umschaltbar.
- **Touch-Videoplayer (Media3)**: Vollbild-Landscape mit Portrait-Toggle, Doppeltipp ±10 s, vertikales Wischen (links Helligkeit, rechts Lautstärke), Tonspur-/Untertitel-/Quellen-/Episoden-Sheets, TheIntroDB Intro-/Rückblick-Skip, Nachtmodus, 15-Sekunden-Countdown zur nächsten Episode und Picture-in-Picture (PiP).

## Android TV – Fernbedienung & Updates

- In einer Posterreihe öffnet Links am Reihenanfang die Navigation. Rechts führt von der Navigation zur zuletzt fokussierten Karte der Seite. OK öffnet die Details. Zurück stellt den Fokus auf der letzten Karte wieder her.
- **TV-Player bei ausgeblendeter Steuerung:** OK pausiert/setzt fort (bzw. überspringt ein eingeblendetes Intro), Hoch/Runter blendet die Steuerung ein, Links/Rechts spult. Medientasten Play/Pause, Vor-/Rücklauf und „Weiter“ (nächste Folge) werden unterstützt.
- **Spulen:** Links/Rechts auf der Zeitleiste verschiebt eine Vorschau (Zeit-Blase mit Sprungweite); gedrückt halten beschleunigt von 10 s über 30 s und 1 min auf 2 min. Gesprungen wird nach kurzer Pause oder sofort mit OK, Zurück bricht ab.
- **Steuerleiste:** links Wiedergabe, −10 s, +30 s und nächste Folge samt Zeit, rechts **Episoden**, **Quellen**, **Tonspur**, **Untertitel** und **Einstellungen** (Wiedergabetempo, Nachtmodus). Der fokussierte Button zeigt seine Beschriftung. Auswahlfenster öffnen mit Fokus auf der aktiven Option; Zurück schließt erst die Steuerung, dann den Player.
- Private TV-Entwicklungsupdates nutzen weiterhin ein Fine-grained Personal Access Token (Contents → Read-only) für `Maximilianus1110/Kairos` sowie Tags `vX.Y.Z` mit signierter `Kairos.apk`.

## Katalog, Player und Trakt

- `engine/` ist ein eingebundener Stand der eigenständigen Kairos Engine (`engine/UPSTREAM_COMMIT`). Der Status je Anbieter ist in `engine/README.md` dokumentiert.
- Media3 übernimmt Wiedergabe, Ton- und Untertitelspuren, Quellenwechsel und Fortsetzen. Der Nachtmodus verwendet Android `DynamicsProcessing` (ab Android 9), sofern die aktive Audiokette es unterstützt.
- Trakt synchronisiert Watchlist und Wiedergabefortschritt (ab 80 % als gesehen markiert) optional nach Eingabe einer eigenen öffentlichen Trakt Client-ID und Bestätigung des Gerätecodes.

## Herkunft

GPLv3, siehe LICENSE. Das TV-Layout und die Fokuswege orientieren sich an Arctic Fuse 2 von jurialmunkey und dem Kodi-Setup bei Commit b62d340. Die Figtree- und Font-Awesome-Free-Schriften stammen aus dessen Font-Ordner (`third-party/`). `VersionUtils.kt` stammt unverändert aus NuvioMedia/NuvioTV, Commit `a883c2a972786347bc8a6b7a0b035e1fee4b2367`. Der Netzkino-Adapter basiert auf `plugin.video.xstream/sites/netzkino.py` (GPLv3).

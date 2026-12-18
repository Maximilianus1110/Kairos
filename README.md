# Kairos

Kairos ist eine private Film- und Serien-App für Android Mobile und Android TV bzw. Google TV. Beide Apps laden Kataloge, Suche, Detailseiten und Folgeninformationen von TMDB. Beim Abspielen suchen sie auf dem Gerät nach passenden Streams in den aktivierten Anbietern und geben die gefundenen Quellen an Media3 weiter. Die [Engine-Dokumentation](engine/README.md) beschreibt die Adapter, den Titelabgleich und die Fehlermeldungen im Branch `dev`.

## Bauen und installieren

Der GitHub-Workflow verwendet JDK 21. Für einen lokalen Build werden außerdem Android SDK 35 und für die Installation `adb` benötigt. Setze `ANDROID_HOME` auf das SDK oder hinterlege dessen Pfad in `local.properties`. Beide Apps unterstützen Android ab API 24.

```sh
./gradlew :kairos-engine:jvmTest :shared:desktopTest :mobile:testDebugUnitTest
./gradlew :mobile:assembleDebug :tv:assembleDebug

adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
adb shell am start -n de.kairos.mobile/.MainActivity

adb install -r tv/build/outputs/apk/debug/tv-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

| Modul | Aufgabe |
| --- | --- |
| [`engine/`](engine/) | Separater Gradle-Build, als `:kairos-engine` eingebunden. Enthält Anbieteradapter, das gemeinsame Quellenmodell und die JVM-Auflösung von Player-Links. |
| [`shared/`](shared/) | Kotlin Multiplatform mit Android- und Desktop-JVM-Target. Enthält TMDB, den Titel- und Folgenabgleich, die Fortschrittsregeln und den TheIntroDB-Client. Die Android-Schicht speichert Einstellungen und Bibliothek, synchronisiert mit Trakt und installiert GitHub-Updates. |
| [`mobile/`](mobile/) | Android-App `de.kairos.mobile` mit Compose, Touch-Player und Cast-Sender. |
| [`tv/`](tv/) | Android-TV-App `de.kairos.tv` mit D-Pad-Navigation, Media3-Player, Cast-Empfänger und Einrichtung im LAN. |

## Erste Einrichtung und Einstellungen

Beim ersten Start benötigt der Katalog einen **TMDB API Read Access Token (v4)**. Beide Apps prüfen einen neu eingegebenen Token bei TMDB und speichern ihn mit einem Schlüssel aus dem Android Keystore. Er lässt sich auf Mobile im **Profil** und auf TV unter **Einstellungen → Konten & Katalog** ändern. Für lokale Entwicklungs-Builds kann `KAIROS_TMDB_TOKEN` in `local.properties` oder als Umgebungsvariable gesetzt werden. Der Build übernimmt diesen Wert in die APK. Der auf dem Gerät gespeicherte Token hat Vorrang. [Einstellungen](shared/src/androidMain/kotlin/de/kairos/shared/storage/KairosPreferences.kt) · [TMDB-Client](shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbClient.kt)

Auf TV ist **QR-Code öffnen** bei der Ersteinrichtung und unter **Konten & Katalog** verfügbar. Solange der Dialog offen ist, nimmt der TV über eine zufällige lokale HTTP-Adresse Einträge aus dem Smartphone-Browser entgegen. Beide Geräte müssen im selben lokalen Netz sein. Das Formular kann TMDB- und GitHub-Token, Trakt Client-ID und optionales Secret, Update-Kanal sowie DNS übernehmen. Trakt erfordert anschließend die Bestätigung des Gerätecodes. Schließen des Dialogs beendet den lokalen Server. Das Formular überträgt die Eingaben über HTTP ohne TLS. [TV-Einrichtung](tv/src/main/kotlin/de/kairos/tv/TvLanSetupServer.kt)

## Katalog und Navigation

- **Mobile.** **Start** bietet die Ansichten *Für dich*, *Filme*, *Serien*, *Anime* und *Dokus*. Unter **Entdecken** gibt es Suche, letzte Suchanfragen sowie Typ-, Genre-, Jahr- und Sortierfilter. **Bibliothek** enthält Merkliste und Verlauf. Im **Profil** befinden sich Wiedergabe-, Startseiten-, Konto-, Netzwerk-, Anbieter- und Update-Einstellungen. [Startseite](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeScreen.kt) · [Entdecken](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/discover/DiscoverViewModel.kt) · [Profil](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/profile/ProfileScreen.kt)
- **TV.** Die Navigation führt zu Start, Filmen, Serien, Suche, Bibliothek und Einstellungen. Unter **Design & Layout** stehen *Kairos Klassik*, *Spotlight Expand*, *Cinema Banner* und *Horizon Minimal* zur Wahl. Die Layouts unterscheiden sich in der Platzierung der Navigation und der Darstellung der fokussierten Karte. *Spotlight Expand* scrollt die Posterreihe horizontal und zeigt das gewählte Element als breite Fokuskarte. Ab der zweiten Karte der Reihe bleibt diese Fokuskarte beim Scrollen an zweiter sichtbarer Position. [TV-Katalog](tv/src/main/kotlin/de/kairos/tv/TvCatalog.kt) · [TV-Layouts](tv/src/main/kotlin/de/kairos/tv/TvLayouts.kt)

## Wiedergabe

Bei der standardmäßig automatischen Quellenauswahl startet **Abspielen** mit der ersten Quelle aus dem ersten sortierten Zwischenergebnis, das Quellen enthält. Weitere Quellen können noch eintreffen, während die Wiedergabe läuft. Über **Quellen** lässt sich ein verfügbarer Anbieter bzw. Hoster gezielt auswählen. Der Modus **Immer zuerst Quelle wählen** öffnet die Auswahl vor dem Start. Bei einem Media3-Wiedergabefehler können die Player weitere aufgelöste Quellen derselben Sitzung versuchen. [Mobile-Quellenauswahl](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/details/DetailsViewModel.kt) · [TV-Wiedergabeablauf](tv/src/main/kotlin/de/kairos/tv/MainActivity.kt)

- **Mobile.** Der Touch-Player bietet Vollbild mit Wechsel der Ausrichtung, Doppeltipp für ±10 Sekunden, vertikale Gesten für Helligkeit und Lautstärke sowie Auswahl von Tonspur, Untertiteln, Quelle und Episode. Bild-in-Bild verwendet den Android-Systemmodus. [Mobile-Player](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerScreen.kt)
- **TV.** Bei ausgeblendeter Steuerung schaltet OK zwischen Wiedergabe und Pause bzw. aktiviert eine angebotene Überspringen-Aktion. Hoch oder Runter öffnet die Steuerung, Links oder Rechts spult. Die Zeitleiste zeigt eine Vorschau und übernimmt die Position mit OK oder nach kurzer Pause. Zurück schließt zuerst ein geöffnetes Auswahlmenü bzw. bricht eine laufende Spulvorschau ab. Sonst schließt Zurück den Player. [TV-Player](tv/src/main/kotlin/de/kairos/tv/Media3Player.kt)
- **Beide Apps.** Wenn TheIntroDB für die Episode passende Zeitmarken liefert, erscheint im betreffenden Abschnitt eine Schaltfläche zum Überspringen des Rückblicks oder Intros. Der optionale Autoplay-Countdown läuft nach Wiedergabeende 15 Sekunden und verwendet den nächsten Eintrag in der geladenen Staffel. Am Staffelwechsel endet dieser automatische Ablauf. Der Nachtmodus setzt auf Androids `DynamicsProcessing` ab API 28 und hängt von der aktiven Audiokette ab. [TheIntroDB-Client](shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/IntroDbClient.kt)

## Bibliothek, Weiterschauen und Trakt

Die Apps speichern Merkliste und Wiedergabefortschritt lokal. Ein Film oder eine Folge gilt ab 80 Prozent als gesehen. **Weiterschauen** zeigt bis zu 20 bereits gestartete, ungesehene Einträge mit mehr als 0,5 Prozent Fortschritt, sortiert nach letzter Aktualisierung. Ohne passende Einträge bleibt die Reihe ausgeblendet.

Auf Mobile steht die Reihe auf **Start → Für dich**, sofern sie in den Startseiten-Einstellungen eingeblendet ist. Auf TV erscheint sie auf **Start** und in der **Bibliothek**. Die gefilterten Katalogansichten übernehmen die Reihe in diesem Stand nicht. Wenn eine Folge als gesehen markiert wird, fällt sie aus der Reihe. Ihre Nachfolgeepisode erscheint dort, sobald für sie eigener passender Fortschritt gespeichert wurde. [Fortschrittsregeln](shared/src/commonMain/kotlin/de/kairos/tv/SyncLibrary.kt) · [Mobile-Startseite](mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeViewModel.kt) · [TV-Bibliothek](tv/src/main/kotlin/de/kairos/tv/MainActivity.kt)

Trakt ist optional. Nach Eingabe einer eigenen Trakt Client-ID, bei Bedarf mit Client Secret, und Bestätigung des Gerätecodes gleicht das Repository die Merkliste und den Wiedergabestand anhand zuordenbarer IDs ab und lädt den jüngeren Trakt-Verlauf. Ausstehende lokale Änderungen bleiben bei Netzwerkfehlern gespeichert und können beim nächsten Abgleich erneut gesendet werden. [Trakt-Synchronisierung](shared/src/androidMain/kotlin/de/kairos/tv/SyncRepository.kt)

## Cast von Mobile aus

Im Mobile-Player lassen sich bereits aufgelöste Quellen an zwei Arten von Geräten übergeben. Beide Wege verwenden das lokale Netzwerk.

| Ziel | Ablauf |
| --- | --- |
| **Android TV mit laufendem Kairos** | Die Mobile-App entdeckt Kairos TV per Android Network Service Discovery und sendet Quellen, HTTP-Header und Startposition an den TV. Der aktive Stream kommt in der Liste zuerst. Der TV öffnet seinen eigenen Media3-Player und ruft die Quellen selbst ab. Dieser TV-Player schreibt für die Cast-Sitzung keinen Bibliotheksfortschritt und hat keine geladene Episodenliste. |
| **Google Cast** | Mobile übergibt die aktive Quelle und Startposition an den Google Cast Default Media Receiver. Das Smartphone stellt die Medien über einen lokalen Relay-Server bereit, der Quell-Header weitergibt und HLS-Verweise umschreibt. Der Cast-Dialog stellt für diese Sitzung Wiedergabesteuerung und Trennen bereit. |

[Mobile-Cast-Sender](mobile/src/main/kotlin/de/kairos/mobile/cast/KairosCastManager.kt) · [Media-Relay](mobile/src/main/kotlin/de/kairos/mobile/cast/MobileCastProxyServer.kt) · [TV-Cast-Empfänger](tv/src/main/kotlin/de/kairos/tv/TvCastReceiverServer.kt)

## In-App-Updates auf Mobile und TV

Mobile hat einen In-App-Updater unter **Profil → App-Updates (GitHub Actions)**. Auf TV steht er unter **Einstellungen → Updates & Info**. Für den Zugriff auf das private GitHub-Repository verwenden beide Apps ein Fine-grained Personal Access Token mit **Contents → Read-only**. Die Prüfung wird im Menü gestartet. Voreingestellt ist der Kanal `main`. `dev` steht ebenfalls zur Auswahl, weitere Kanäle können aus dem APK-Branch geladen werden.

Der Updater liest auf `dev-apks` das nach App getrennte Manifest `channels/<kanal>/mobile.json` bzw. `tv.json`. Er lädt die zugehörige APK, prüft die Dateigröße, die Paket-ID, die Signatur und den gegenüber der installierten App höheren `versionCode`. Bei einem Kanal-Build muss der Code außerdem dem Manifest entsprechen. Erst danach öffnet die App den Android-Paketinstaller. Die Installation benötigt dessen Freigabe und Bestätigung. TV kann auf Kanal `main` bei fehlendem Kanalmanifest zusätzlich den bisherigen Release-Pfad mit `vX.Y.Z/Kairos.apk` verwenden. [GitHub-Updater](shared/src/androidMain/kotlin/de/kairos/tv/GitHubUpdater.kt)

Der Workflow testet und baut beide Release-APKs bei relevanten Pushes auf `main` und `dev` sowie bei manueller Ausführung. Er veröffentlicht die APKs und Manifeste auf `dev-apks` und verwendet `10000 + GITHUB_RUN_NUMBER` als `versionCode`. Reine Markdown-Änderungen lösen den Workflow nicht aus. Ohne hinterlegten CI-Signaturschlüssel fällt der Build auf den Debug-Schlüssel des Runners zurück. Für Updates über mehrere Builds hinweg muss die Signatur gleich bleiben. [APK-Workflow](.github/workflows/build-apks.yml)

## Lizenz und Herkunft

Kairos steht unter [GPLv3](LICENSE). Das TV-Layout und die Fokuswege orientieren sich an Arctic Fuse 2 von jurialmunkey und dem Kodi-Setup bei Commit `b62d340`. Die Figtree- und Font-Awesome-Free-Schriften sind in [`third-party/`](third-party/) dokumentiert. `VersionUtils.kt` stammt aus NuvioMedia/NuvioTV, Commit `a883c2a972786347bc8a6b7a0b035e1fee4b2367`. Der Netzkino-Adapter basiert auf `plugin.video.xstream/sites/netzkino.py` (GPLv3). Der eingebundene Engine-Stand ist in [`engine/UPSTREAM_COMMIT`](engine/UPSTREAM_COMMIT) vermerkt.

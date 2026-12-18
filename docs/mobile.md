# Android Mobile

[Zum Handbuch](../README.md#handbuch) · [Player und Wiedergabe](wiedergabe.md) · [In-App-Updater](updates.md)

Die App `de.kairos.mobile` verwendet Jetpack Compose und eine untere Navigation mit **Start**, **Entdecken**, **Bibliothek** und **Profil**. Die `MainActivity` erstellt den App-Container. Der Navigationshost hält die ViewModels und Scrollpositionen der Hauptansichten über Tab-Wechsel hinweg. Details haben eine Route aus Medientyp und TMDB-ID. Der Player hat eine eigene Route und bezieht die aktuelle Sitzung aus dem App-Container. [Activity](../mobile/src/main/kotlin/de/kairos/mobile/MainActivity.kt) · [Navigationshost](../mobile/src/main/kotlin/de/kairos/mobile/ui/navigation/AppNavHost.kt) · [Routen](../mobile/src/main/kotlin/de/kairos/mobile/ui/navigation/Routes.kt)

## Erster Start

Wenn kein wirksamer TMDB-Token verfügbar ist, startet die Einrichtung vor den vier Tabs. Der eingegebene Token wird bei TMDB geprüft. Bei Erfolg speichert die App ihn, leert den TMDB-Cache, lädt Start und Entdecken neu und öffnet **Start**. Ein vorhandener Entwicklungs-Token erfüllt bereits die Startbedingung. Im **Profil → TMDB API Read Access Token** lässt sich der Token später ändern. [Navigationshost](../mobile/src/main/kotlin/de/kairos/mobile/ui/navigation/AppNavHost.kt) · [TMDB-Zugang](katalog-bibliothek.md#tmdb-zugang)

## Startseite

| Ansicht | Inhalt und Verhalten |
| --- | --- |
| **Für dich** | Hero-Karussell mit bis zu sechs TMDB-Trends mit Artwork. Darunter folgen anpassbare Reihen, darunter Vorschläge, Genres und **Weiterschauen**, wenn passende Einträge vorliegen. |
| **Filme** und **Serien** | Eigene Trends im Hero-Bereich und typbezogene TMDB-Reihen. Film- und Serienansichten verwenden getrennte Endpunkte für beliebte, aktuelle und bestbewertete Titel. |
| **Anime** und **Dokus** | Eigene TMDB-Abfragen mit Genre- und bei Anime zusätzlich Sprachfiltern. Der jeweilige Katalog liefert auch das Material für die Hero-Karten. |

Für **Für dich** lässt sich die Reihenfolge der Kategorien verändern, einzelne Reihen lassen sich ausblenden. Die App speichert diese Auswahl. In den gefilterten Startansichten erscheint **Weiterschauen** über den Katalogreihen, sobald Einträge zum Film-, Serien-, Anime- oder Doku-Filter passen. Katalogreihen können beim Scrollen zusätzliche Seiten laden. Genre-Verweise auf der Startseite öffnen **Entdecken** mit dem passenden Typ- oder Genre-Filter. [Startseite](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeScreen.kt) · [Startseitenlogik](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeViewModel.kt) · [Weiterschauen-Filter](katalog-bibliothek.md#fortschritt-und-weiterschauen)

## Entdecken

Ohne Suchtext nutzt die Ansicht TMDB-Discover und übergibt Typ, Genre, Jahr und Sortierung. Wenn ein Typ- oder Genre-Filter aktiv ist und es Katalogtreffer gibt, können passende Einträge aus **Weiterschauen** oberhalb der Treffer erscheinen. Mit Suchtext verwendet die App den Film-, Serien- oder kombinierten Suchendpunkt. Dabei filtert sie Genre und Jahr lokal auf jeder geladenen Ergebnisseite. Die Auswahl der Sortierung wird in diesem Suchpfad nicht an TMDB übergeben. Die Eingabe wird bei Texteingaben um 320 Millisekunden verzögert, eine ausdrücklich abgeschickte Suche startet direkt. Abgeschickte Suchbegriffe können später erneut ausgewählt oder gelöscht werden. [Entdecken-Logik](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/discover/DiscoverViewModel.kt)

## Details und Bibliothek

- **Filmdetails.** Die App lädt Metadaten wie Beschreibung, Besetzung und ähnliche Titel. Liegt ein ungesehener Fortschritt über 0,5 Prozent vor, kann der Film fortgesetzt werden. Alternativ lässt er sich von vorn starten. **Quellen** zeigt den Stand der Suche nach Anbieter und erlaubt die gezielte Auswahl.
- **Seriendetails.** Die App lädt die Episoden der zuerst angezeigten Staffel und ruft bei einem Staffelwechsel die gewählte Staffel ab. Für den Haupt-Button sucht sie in der geladenen Staffel zuerst eine angefangene, ungesehene Folge. Danach nimmt sie die erste ungesehene Folge oder, wenn alle gesehen sind, die erste Folge der geladenen Liste. Einzelne Folgen lassen sich direkt auswählen.
- **Bibliothek.** **Meine Liste** enthält gemerkte Filme und Serien. Das Raster kann kompakter eingestellt werden. **Verlauf** nutzt lokale Fortschrittseinträge. Von dort lassen sich die zugehörigen Details öffnen oder einzelne Einträge aus dem lokalen Verlauf entfernen.

[Detail-UI](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/details/DetailsScreen.kt) · [Detail-Zustand und Episodenauswahl](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/details/DetailsViewModel.kt) · [Bibliotheksansicht](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/library/LibraryScreen.kt) · [Fortschrittsregeln](katalog-bibliothek.md#fortschritt-und-weiterschauen)

## Profil und Player

Im Profil stehen Autoplay, Nachtmodus, Quellenauswahl, DNS, TMDB-Token, Trakt, Anbieter und App-Updates zur Verfügung. Beim Wechsel der Quelle sowie beim Schließen des Players bleibt der Titel in der Bibliothek über seine Film- oder Episodenidentität zugeordnet. Bild-in-Bild gehört zum Android-Player-Fenster und ist ab API 26 verfügbar. Auf Android 12 oder höher setzt die Activity zusätzlich die automatische PiP-Option, solange ein Video läuft. [Profil](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/profile/ProfileScreen.kt) · [PiP](../mobile/src/main/kotlin/de/kairos/mobile/MainActivity.kt)

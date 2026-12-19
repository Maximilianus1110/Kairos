# Katalog, Bibliothek und Trakt

[Zum Handbuch](../README.md#handbuch) · [Player und Wiedergabe](wiedergabe.md)

## TMDB-Zugang

Die Apps zeigen den **TMDB API Read Access Token (v4)** als Einrichtungsschritt. Die Prüfung ruft TMDBs `configuration`-Endpunkt auf. Intern erkennt der Client auch ältere 32-stellige Hex-API-Schlüssel und verwendet dafür den TMDB-Parameter `api_key`. Andernfalls sendet er den Token als Bearer-Header. Der auf dem Gerät hinterlegte Token hat Vorrang vor `BuildConfig.DEV_TMDB_TOKEN`. Ein vorhandener Entwicklungs-Token erfüllt beim ersten Start bereits die Bedingung für den Katalog. [TMDB-Client](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbClient.kt) · [Zugangsdaten und Priorität](../shared/src/androidMain/kotlin/de/kairos/shared/storage/KairosPreferences.kt)

## Katalog und Detaildaten

- **Sprache, Typ und IDs.** TMDB-Anfragen nutzen überwiegend `de-DE`, bei einigen Film-Listen zusätzlich Region `DE`. Der Parser unterscheidet Filme und Serien. TMDB-ID, Originaltitel, Jahr und verfügbare IMDb-ID sind die Eingaben für die spätere Quellensuche.
- **Details und Folgen.** Filmdetails bündeln Besetzung, Videos, ähnliche Titel, externe IDs und Freigaben. Serien verwenden die entsprechenden TV-Daten und Altersfreigaben. Folgen werden pro Staffel separat abgefragt. Für ClearLogos ruft `TmdbClient.logoUrl(...)` auf TV und Mobile (Startseiten-Hero und Detailseite) zusätzliche Bilder mit deutschen, englischen und sprachneutralen Varianten ab.
- **Vorschläge.** Beide Apps wählen bis zu drei unterschiedliche TMDB-Titel aus zuletzt aktualisiertem Fortschritt und der Merkliste. Der Client mischt die Empfehlungen je Titel abwechselnd, filtert die Ausgangstitel aus und ergänzt bei weniger als zwölf kombinierten Treffern TMDB-Trends derselben Seite. Doppelte Titel werden am Ende entfernt.
- **Cache.** Der TMDB-Client hält HTTP-Antworten pro Anfragepfad zehn Minuten im Arbeitsspeicher. Wenn der Token über die App-Einrichtung geändert wird, leert die UI den Cache. HTTP 401 und 403 behandelt der Client als fehlende oder ungültige Autorisierung.

[TMDB-Client](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbClient.kt) · [TMDB-Parser](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbJsonParser.kt) · [Mobile-Vorschläge](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeViewModel.kt) · [TV-Vorschläge](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt)

## Lokale Speicherung

Mobile und TV haben eigene Android-Paket-IDs und damit getrennte App-Daten. Beide nutzen dieselbe gemeinsame Speicherschicht; Mobile ergänzt diese um den lokalen Offline-Download-Speicher.

| Daten | Ablage und Inhalt |
| --- | --- |
| App-Einstellungen | Private `SharedPreferences` unter `kairos-mobile-prefs`. Darin liegen unter anderem Quellenauswahl, Autoplay, Nachtmodus, Tempo, DNS, Startseitenreihen, letzte Suchen, Update-Kanal und deaktivierte Anbieter-IDs. |
| Bibliothek | Ein JSON-Zustand in `SharedPreferences` unter `kairos-library`. Er enthält Merkliste, Fortschritt, anstehende Trakt-Änderungen und die zuletzt bekannte Remote-Merkliste. Bei nicht lesbarem Gesamtzustand wird ein leerer Zustand geladen. |
| TMDB-, GitHub- und Trakt-Zugangsdaten | Jeweils eigener verschlüsselter Datensatz im privaten `noBackupFilesDir`. `UpdateToken` schreibt mit `AtomicFile` und nutzt AES-GCM mit einem Schlüssel aus dem Android Keystore. |
| Download-Metadaten (Mobile) | Private `SharedPreferences` unter `kairos-downloads` (`DownloadMetadataStore`). Speichert Titel-Metadaten, `LibraryItem`-Zuordnungen und pro Download benötigte HTTP-Header als JSON. |
| Offline-Mediendaten (Mobile) | Media3-`SimpleCache` mit `NoOpCacheEvictor` unter `<externalFilesDir\|filesDir>/kairos-downloads` samt `StandaloneDatabaseProvider` und `DefaultDownloadIndex` (`KairosDownloadHub`). |

[Einstellungen](../shared/src/androidMain/kotlin/de/kairos/shared/storage/KairosPreferences.kt) · [Bibliotheksspeicher](../shared/src/androidMain/kotlin/de/kairos/tv/SyncLibraryStorage.kt) · [Token-Speicher](../shared/src/androidMain/kotlin/de/kairos/tv/UpdateToken.kt) · [Trakt-Zugangsdaten](../shared/src/androidMain/kotlin/de/kairos/tv/TraktCredentialStore.kt) · [Download-Metadaten](../mobile/src/main/kotlin/de/kairos/mobile/downloads/DownloadMetadataStore.kt) · [Download-Cache](../mobile/src/main/kotlin/de/kairos/mobile/downloads/KairosDownloadHub.kt)

## Fortschritt und Weiterschauen

Fortschritt gehört zu einem Film oder zu einer konkreten Episode. Eine Serie als Ganzes kann auf der Merkliste stehen. Für Episoden umfasst die Zuordnung bei Bedarf auch Serien-ID, Staffel und Folge. Die Bibliothek führt zusammenpassende Einträge über ihre Identitäten zusammen und verwendet bei zeitlich verschiedenen Fortschrittsständen den neueren. Sie behält bis zu 500 nach Aktualisierungszeit sortierte Fortschrittseinträge.

Ein Wiedergabeeintrag gilt ab **80 Prozent** als gesehen. Für **Weiterschauen** gruppiert der gemeinsame `ContinueWatchingPlanner` die Einträge nach Film bzw. Serie und verwendet pro Gruppe die zuletzt aktualisierte Aktivität. Ein ungesehener Film oder eine ungesehene Folge braucht mehr als **0,5 Prozent** Fortschritt. Gesehene Filme fallen aus der Reihe. Die Anzeige ist auf 20 aufbereitete Einträge begrenzt, neueste Aktivität zuerst.

Bei einer gesehenen Folge lädt der Planner die Serieninformationen und sucht die nächste ungesehene Folge. Zuerst prüft er höhere Folgennummern derselben Staffel, dann spätere Staffeln mit Episoden. Folgen mit einem Ausstrahlungsdatum nach dem heutigen Datum werden übersprungen. Folgen ohne Datum kommen als Kandidaten infrage. Die Karte **Nächste Folge** hat keinen Fortschrittsbalken. Sie entsteht für die Anzeige und erzeugt keinen neuen Eintrag im gespeicherten Verlauf. Ohne passende Folge oder die nötigen Serieninformationen entfällt die Karte.

Vor der Anzeige können die Ansichten nach Medientyp und TMDB-Genre filtern. Der Planner behandelt verwandte Film- und Seriengenres wie Action/Abenteuer und Sci-Fi/Fantasy als Gruppen. Bei einem Genre-Filter brauchen die Einträge passende Genre-IDs aus den TMDB-Details.

| Ort | Regel |
| --- | --- |
| Mobile **Start → Für dich** | Die Reihe erscheint an der gespeicherten Position, sofern sie eingeblendet ist und Einträge enthält. |
| Mobile **Start → Filme, Serien, Anime, Dokus** | Die Reihe erscheint bei passenden Einträgen. Filme und Serien filtern nach Medientyp, Anime nach Genre 16 und Dokus nach Genre 99. Die Sichtbarkeitseinstellung für die Reihe in **Für dich** greift hier nicht. |
| Mobile **Entdecken** | Die Reihe steht über den Katalogtreffern, wenn der Suchtext leer ist, ein Typ- oder Genre-Filter gesetzt ist und sowohl Katalogtreffer als auch passende Fortschrittseinträge vorliegen. Jahr und Sortierung gelten für den Katalog, nicht für die Reihe. |
| TV **Start** | Die gespeicherte Sichtbarkeit für die Startseite gilt auch für Weiterschauen. |
| TV **Filme**, **Serien** und **Bibliothek** | Filme und Serien zeigen die Reihe nach Medientyp gefiltert, die Bibliothek zeigt alle aufbereiteten Einträge. Leere Reihen bleiben ausgeblendet. |

Ein **Verlauf entfernen** auf Mobile löscht den Eintrag lokal. Beim nächsten Trakt-Abruf kann er wieder auftauchen, wenn Trakt ihn weiterhin liefert. [Bibliotheksmodell](../shared/src/commonMain/kotlin/de/kairos/tv/SyncLibrary.kt) · [Weiterschauen-Logik](../shared/src/commonMain/kotlin/de/kairos/shared/catalog/ContinueWatchingPlanner.kt) · [Mobile-Startseite](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/home/HomeScreen.kt) · [Entdecken](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/discover/DiscoverScreen.kt) · [TV-Regale](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) · [Lokales Entfernen](../shared/src/androidMain/kotlin/de/kairos/tv/SyncRepository.kt)

## Trakt-Synchronisierung

1. **Verbinden.** Für eine eigene Trakt Client-ID und ein optionales Secret fordert die App einen Gerätecode an. Nach der Nutzerbestätigung speichert sie den erhaltenen Zugang verschlüsselt. Bei einer bald ablaufenden Sitzung erneuert das Repository den Token. Nach HTTP 401 wiederholt es die Anfrage einmal mit erneuertem Zugang.
2. **Lokale Aktionen.** Das Repository speichert Änderungen an Merkliste und Fortschritt zuerst lokal. Bei verbundenem Konto und zuordenbaren IDs stellt es Merkliste und geeignete Wiedergabeereignisse zur Übertragung bereit. Regelmäßige Positionsmessungen sind lokale Ereignisse. Für Trakt werden Start und gegebenenfalls Pause oder Stopp übertragen. Pause und Stopp erfordern dabei mindestens ein Prozent Fortschritt.
3. **Abgleichen.** Ein Abruf kombiniert Trakt-Fortschritt mit bis zu 100 aktuellen Historieneinträgen. Der Abgleich verarbeitet ausstehende Aktionen, führt aktuelle Remote-Einträge mit dem lokalen Zustand zusammen und schützt anstehende lokale Änderungen an der Merkliste. Ausstehende Aktionen können nach einem Netzwerkfehler beim nächsten Abgleich erneut verarbeitet werden. Ältere lokale Fortschrittsänderungen werden gegen den dann bekannten neueren Remote-Stand geprüft.
4. **Trennen.** Das Repository entfernt den Zugang sowie ausstehende und remote-spezifische Synchronisierungsdaten. Es versucht, den Token bei Trakt zu widerrufen. Merkliste und lokaler Fortschritt bleiben in der Bibliothek verfügbar.

[Repository und Konfliktauflösung](../shared/src/androidMain/kotlin/de/kairos/tv/SyncRepository.kt) · [Trakt-API und Ereignisse](../shared/src/androidMain/kotlin/de/kairos/tv/TraktClient.kt)

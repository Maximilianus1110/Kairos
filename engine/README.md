# Kairos Engine

Kotlin-Multiplatform-Bibliothek für Katalog, parallele Suche und Stream-Auflösung. Die JVM-Provider laufen in der Kairos-App lokal auf Android und können auf der Desktop-JVM getestet werden.

```sh
./gradlew jvmTest
```

Der direkte Netzkino-MP4-Zweig basiert auf `plugin.video.xstream/sites/netzkino.py`. Internet Archive verwendet wie das entsprechende xStream-Modul die Suche unter `advancedsearch.php`. Kairos beschränkt den Adapter auf entsprechend gekennzeichnete Public-Domain- oder CC0-Titel aus der Prelinger-Sammlung und prüft beim Auflösen erneut die Metadaten.

## Bestand aus dem Kodi-Setup

| Bereich | Ergebnis der Prüfung |
| --- | --- |
| Netzkino | Direkte MP4-Suche und Kategorien portiert. GraphQL-Ergänzung, Serien und YouTube-Ausweichquelle offen. |
| Internet Archive | Titel-Suche und öffentliche MP4-Dateien portiert. Sammlungsmenüs, Sprachfilter und mehrteilige Einträge offen. |
| Einschalten, Filmo, Kellerkino | Suche und Hoster-Auswahl führen über Kodi-Handler. Staffel- und Episodenansichten sind in diesen Modulen nicht vorhanden. |
| Aniworld, Burning Series, Serienstream | Eigene Suche, Staffelmenüs und Episodenlisten. Die Kodi-GUI liefert aktuell die Parameter für die Hoster-Auswahl. |
| Animetoast, API-Sites | Staffel- und Episodenfunktionen, direkter ResolveURL-Import. Animetoast enthält zusätzlich parallele Suche und AJAX-Mechanismen. |
| Filmpalast, HDFilme, KinoGer, Streamcloud | Episoden und paginierte Suche. KinoGer verwendet zusätzlich Python-Cookie-Verwaltung. |
| Megakino, Moflix-Stream, Movie2k | Episodenfunktionen und Hoster-Auswahl. Megakino durchsucht mehrere Seiten, Moflix gleicht mehrere Suchtitel ab, Movie2k baut seine Hosterliste separat auf. |
| Gemeinsame Kodi-Abhängigkeit | Alle 17 Dateien in `sites/` referenzieren `cGui`. Anbietereinstellungen, HTTP-Handler und übergebene Menüparameter separat erfassen. |
| Hoster | xStream und der separate Scraper verwenden ResolveURL. Hoster einzeln auf direkte oder dokumentierte Schnittstellen prüfen. |
| Episoden und Vorausladen | Staffel- und Episodenzuordnung sowie Quellenauswahl liegen im Scraper. Vorausladen und Kodi-Playerereignisse gehören in die Wiedergabeintegration. |

GPLv3. Siehe LICENSE.

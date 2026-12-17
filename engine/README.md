# Kairos Engine

Kotlin-Multiplatform-Bibliothek für Katalog, parallele Suche und Stream-Auflösung. Die JVM-Provider laufen in der Kairos-App lokal auf Android und können auf der Desktop-JVM getestet werden.

```sh
./gradlew jvmTest
```

Die Kataloge und die direkte MP4-Auflösung für Netzkino basieren auf `plugin.video.xstream/sites/netzkino.py`. Die Filmsuche kombiniert die vorhandene CAPI mit der GraphQL-Titelsuche. Netzkino liefert Poster, Hintergrundbilder und IMDb-IDs, soweit verfügbar. Internet Archive verwendet wie das entsprechende xStream-Modul die Suche unter `advancedsearch.php`. Kairos beschränkt den Adapter auf entsprechend gekennzeichnete Public-Domain- oder CC0-Titel aus der Prelinger-Sammlung und prüft beim Auflösen erneut die Metadaten.

Filme und Serien lassen sich zusammen suchen. Der Serienkatalog liefert unabhängig von einer Suchanfrage Titel. Folgen sind nach Staffel und Folge sortiert und verwenden dieselbe Auflösung wie Filme. `movieSources` bietet alternative Filmquellen bei übereinstimmender IMDb-ID oder bei übereinstimmendem Titel und Produktionsjahr.

## xStream-Quellen

Kairos durchsucht die eingebundenen Anbieter parallel. Der Player erhält eine Liste direkter URLs samt Hostername und den HTTP-Headern des jeweiligen Players. Hoster liefern verschiedene Formate und ändern ihre Schnittstellen. Die Liste zeigt nur aufgelöste Links. Wenn ein Link beim Start fehlschlägt, probiert Media3 weitere aufgelöste Links.

| Anbieter | Anbindung |
| --- | --- |
| Netzkino, Internet Archive | Bestehende Kataloge und direkte Streams. |
| Filmpalast, HDFilme | Filmsuche und Hoster-Auswahl. Filmpalast wertet zusätzlich Folgenpfade aus. In Live-Tests lieferte „Batman Begins“ bei beiden Anbietern Mediendaten. |
| Streamcloud | Suchseite der aktuellen Domain, Filme, Serien und veröffentlichte Embed-Links. |
| AniWorld, Serienstream | Suche, Staffeln, Folgen und Player-Links, nach Sprache geordnet. |
| AnimeToast, Moflix | Suche, Folgen und die beim Anbieter veröffentlichten Player-Endpunkte. |
| Einschalten, Filmo, Kellerkino, Movie2k | Filmsuche und Auflösung der Quellen, deren Player oder API eine Medienadresse liefern. |
| Burning Series | Die Kodi-Auflösung verlangt eine CAPTCHA-Prüfung. |
| KinoGer | Die Suchanfragen lieferten beim Test HTTP 403. |
| Megakino und API-Sites | Megakino lieferte eine Browser-Vorschaltseite. Der konfigurierte API-Suchendpunkt antwortete mit HTTP 404. |

Die Hoster-Unterstützung umfasst direkte MP4-, HLS- und DASH-Links, öffentliche Player-APIs von Vidara und FireStream, Streamtape-Links aus der Player-Seite sowie VOE-Playerdaten, wenn die Seite sie bereitstellt. Die entsprechenden GPLv3-ResolveURL-Adapter dienen als Grundlage. Einzelne Titel können Quellen haben, die Kairos noch nicht auflösen kann.

GPLv3. Siehe LICENSE.

# Streaming-Engine und Anbieter

[Zum Handbuch](../README.md#handbuch) · [Wiedergabe](wiedergabe.md) · [Entwicklung und Tests](entwicklung.md)

Die Engine ist eine Kotlin-Multiplatform-Bibliothek mit JVM-Target. Auf Mobile und TV läuft sie im App-Prozess. Sie liefert für einen Anbieter-Titel oder eine Folge eine Liste von Medienadressen mit Hoster-Bezeichnung, optionalem MIME-Typ und HTTP-Headern. Die Apps verwenden TMDB als Metadatenkatalog und wählen die Quellen über einen separaten Resolver in `shared/` aus. [Provider-Schnittstelle](../engine/src/commonMain/kotlin/StreamService.kt) · [Resolver der Apps](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/stream/KairosStreamResolver.kt)

## Registrierte Anbieter in `dev`

Die Tabelle beschreibt, welche Medientypen die Adapter tatsächlich durchsuchen und wie sie die Quellen beziehen. Ob eine Domain antwortet, ein bestimmter Titel zugeordnet wird und ein Stream beim Abspielen läuft, hängt jeweils von der aktuellen Antwort des Anbieters und des Hosters ab.

| Anbieter | Medientyp im Code | Quelle der Stream-Adressen |
| --- | --- | --- |
| Netzkino | Film, Serie | Filmkatalog und Filmsuche über CAPI, zusätzlich GraphQL-Titelsuche. Serien und Folgen kommen aus GraphQL. Der Adapter baut MP4-Adressen aus zulässigen Pfaden und filtert bei der Filmauswahl DRM-Einträge aus. |
| Internet Archive | Film | Suche in der Prelinger-Sammlung mit Lizenzfilter. Beim Auflösen lädt der Adapter die Metadaten erneut und wählt die erste passende öffentliche MP4-Datei, wenn die Lizenz in der Public-Domain- bzw. CC0-Liste steht. |
| Einschalten | Film | Liest die Stream-Adresse aus der Watch-API zum gefundenen Filmtitel. |
| Filmo | Film | Lädt die Player-Endpunkte des Films und gibt die daraus gewonnenen Embed-Adressen an den gemeinsamen Resolver. |
| Filmpalast | Film, Serie | Liest Film- und Folgenpfade sowie Player-Links aus der Seite. |
| HDFilme | Film | Wertet Filmkarten und hinterlegte Player-Links aus. |
| Kellerkino | Film | Liest Player-Frames aus den Vorlagen der Filmseite. |
| Movie2k | Film | Sucht Filmtitel und liest Player-Adressen aus der Hoster-Auswahl. |
| Streamcloud | Film, Serie | Liest bei Filmen Player-Frames. Bei Serien übernimmt der Adapter Staffeln, Folgen und Player-Adressen aus den erkannten Embed-Daten. |
| Serienstream | Serie | Sucht Serientitel, liest Staffel- und Folgenpfade und übergibt die Player-Adressen aus den Hoster-Schaltflächen an den Resolver. |
| AniWorld | Serie | Filtert den Anime-Index nach Titel und liest Staffel-, Folgen- sowie Player-Links aus den Seiten. |
| Moflix | Film, Serie | Lädt Titel und Folgen über JSON-Endpunkte und wertet die Player-Daten aus. |
| AnimeToast | Serie | Lädt Folgen und Player-Adressen aus den Folgenseiten und deren AJAX-Antworten. |

[Registrierung und Internet Archive](../engine/src/jvmMain/kotlin/Providers.kt) · [Netzkino](../engine/src/jvmMain/kotlin/NetzkinoProvider.kt) · [HTML-Adapter und Basis-URLs](../engine/src/jvmMain/kotlin/XStreamSites.kt) · [Filmo](../engine/src/jvmMain/kotlin/FilmoPlayer.kt) · [Moflix](../engine/src/jvmMain/kotlin/MoflixProvider.kt) · [AnimeToast](../engine/src/jvmMain/kotlin/AnimeToastProvider.kt)

Die meisten HTML-Adapter teilen `HtmlStreamProvider`. Pro Anbieter ist festgelegt, welche Suchkarten, Titelpfade und Player-Markierungen der Adapter erkennt. Die Anbieter-ID in einer `MediaId` bestimmt, an welchen Adapter ein späterer Episoden- oder Quellenaufruf delegiert wird. Die ID ist von der TMDB-ID des Katalogeintrags getrennt. [HTML-Anbieter-Konfiguration](../engine/src/jvmMain/kotlin/XStreamSites.kt)

## Zwei Einstiegspunkte

- **`localStreamService()`** erstellt einen eigenständigen `StreamService`. `catalog(category, query)` lädt bei gewählter Kategorie die Kataloge der passenden Provider. Ohne Kategorie und mit Suchtext fragt der Service Filme und Serien parallel ab und meldet fehlgeschlagene Provider getrennt. `movieSources(movie)` sucht bei den anderen Providern nach Alternativen. Wenn beide IMDb-IDs vorliegen, müssen sie übereinstimmen. Sonst vergleicht der Service normalisierten Titel und Jahr. `episodes(id)` und `streams(id)` delegieren anhand der Provider-ID an den jeweiligen Adapter. [StreamService](../engine/src/commonMain/kotlin/StreamService.kt)
- **`KairosStreamResolver`** ist der Weg aus den beiden Apps. Er sucht parallel bei den aktivierten Anbietern. Für Folgen berücksichtigt er nur Adapter mit `hasSeries`. Jeder Anbieter erhält bis zu zwei deduplizierte Suchbegriffe aus lokalisiertem Titel, Originaltitel und gegebenenfalls einem gekürzten Titel. Der Matcher bewertet Kandidaten nach IMDb-ID, normalisiertem Titel und verfügbarem Jahr. Die Auflösung verarbeitet bis zu zwei passende Titel je Anbieter. Bei Serien lädt sie die Staffel und prüft die exakte Staffel- und Folgennummer. Das Zeitlimit beträgt 11 Sekunden je Such- oder Staffelanfrage und 20 Sekunden je Aufruf zur Stream-Auflösung. [App-Resolver](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/stream/KairosStreamResolver.kt) · [Matcher](../shared/src/commonMain/kotlin/de/kairos/shared/stream/StreamMatcher.kt)

Sobald ein Anbieter Quellen liefert, sendet der App-Resolver einen Zwischenstand. Er entfernt doppelte URLs und sortiert nach erkennbarer Sprache (Deutsch, OmU, Englisch, übrige), danach nach Format (HLS vor MP4 und DASH) und zuletzt nach Anbietername. Die erste Quelle dieses Zwischenstands ist als empfohlen markiert. [Matcher](../shared/src/commonMain/kotlin/de/kairos/shared/stream/StreamMatcher.kt)

### Unterschied zwischen Film- und Folgensuche

- **Film.** Sind auf beiden Seiten IMDb-IDs vorhanden, entscheidet deren Übereinstimmung. Ohne beidseitige ID vergleicht der Matcher Titel in normalisierter Form. Er berücksichtigt unter anderem deutsche Umlaute, Titelzusätze, führende Artikel und Zahlwörter. Liegen beide Jahre vor, wird ein Treffer ohne beidseitige IMDb-ID bei mehr als zwei Jahren Abweichung ausgeschlossen. Ein exakt übereinstimmender Titel wird höher bewertet als ein ähnlicher Titel.
- **Folge.** Die Titelsuche muss zur Serie führen. Danach lädt der Adapter die gewünschte Staffel oder, bei Verwendung der Standardimplementierung, seine vollständige Episodenliste. Die App akzeptiert daraus nur die angefragte Staffel- und Folgennummer.
- **Anbieterspezifische Folgenpfade.** Serienstream und AniWorld leiten die Koordinaten aus zugehörigen Staffel- und Folgenlinks ab. Filmpalast erkennt die Staffel und Folge aus dem Titellink. Streamcloud übernimmt Episoden aus erkannten Player-Daten und übernimmt dort nur Folgen, zu denen bereits Embed-Verweise gefunden wurden. Dadurch kann beim selben TMDB-Titel der eine Anbieter einen Folgentreffer liefern, während der andere keine Folge meldet.

[Titel- und Folgenmatcher](../shared/src/commonMain/kotlin/de/kairos/shared/stream/StreamMatcher.kt) · [Staffel- und Folgenparser](../engine/src/jvmMain/kotlin/XStreamSites.kt)

## Auflösung und Netzwerk

`WebPlayer` verarbeitet pro Aufruf bis zu zehn unterschiedliche Embed-Adressen in Fünfergruppen. Pro Embed gelten 8,5 Sekunden und eine begrenzte Tiefe für verschachtelte Player. Er erkennt direkte MP4-, WebM-, HLS- und DASH-Adressen und liest Quellen aus Videoelementen, bekannten Skriptfeldern und unterstützten Embed-Typen. Es gibt eigene Zweige für Vidara/Streamix, FireStream sowie für bestimmte VOE- und Streamtape-Formate. Doodstream und Filemoon haben in diesem Stand keine eigenen Resolver-Zweige. Sie können nur über die generische Erkennung Quellen liefern. `WebPlayer` verarbeitet HTTP-Antworten als Daten und führt die Skripte einer Seite nicht als Browser aus. Für CAPTCHA-Seiten gibt es in diesem Ablauf keinen Lösungsschritt. [WebPlayer](../engine/src/jvmMain/kotlin/WebPlayer.kt) · [Embed-Auswertung](../engine/src/jvmMain/kotlin/CatalogEmbeds.kt)

Der Client für Anbieter- und Player-Seiten prüft HTTPS-Adressen und Weiterleitungen und weist DNS-Ergebnisse für lokale bzw. private Adressen zurück. Der in der App gewählte DNS-Modus wirkt auf die Engine-Clients für Webseiten und Medien. Voreingestellt ist Cloudflare DNS-over-HTTPS. Google, Quad9 und System-DNS sind wählbar. Im DoH-Modus probiert der Client bei ausbleibender Adressantwort weitere konfigurierte DoH-Endpunkte und zuletzt System-DNS. Andere Clients wie TMDB, Trakt und der GitHub-Updater bringen eigene Netzwerkanfragen mit. Anbieter-Basis-URLs und erkannte Hoster-Domains sind im Code hinterlegt. In den Apps können Anbieter ein- und ausgeschaltet werden. Eine editierbare Domainliste pro Anbieter gibt es in `dev` nicht. [Netzwerk-Konfiguration](../engine/src/jvmMain/kotlin/KairosDns.kt) · [Basis-URLs](../engine/src/jvmMain/kotlin/XStreamSites.kt)

## Was die Quellenmeldung bedeutet

| Ergebnis | Bedingung im App-Resolver |
| --- | --- |
| Quelle gefunden | Mindestens eine vom Adapter gelieferte Medienadresse. Eine erkennbare direkte Adresse kann übernommen werden, bevor Media3 sie zum ersten Mal abruft. |
| Kein passender Treffer | Der Matcher findet keinen passenden Titel oder die verlangte Folge fehlt in den geladenen Staffeldaten. Auch eine fehlgeschlagene Staffelanfrage kann zu dieser Meldung führen. |
| Treffer, Hoster nicht auflösbar | Der Titel bzw. die konkrete Folge wurde gefunden, aber beim Auflösen kam keine Medienadresse zurück. Fehler oder Zeitlimits in diesem Schritt können ebenfalls als leere Quellenliste enden. |
| Anbieter nicht erreichbar | Alle Anfragen für die Titelsuche dieses Anbieters sind fehlgeschlagen. Der Resolver kann beispielsweise HTTP 403 als „Blockiert“ oder einen DNS- bzw. Zeitüberschreitungsfehler anzeigen. |

Ein **HTTP 403** während der Titelsuche bei HDFilme ist damit ein anderer Zustand als **„1 Treffer, Hoster nicht auflösbar“** nach der Suche bei Movie2k oder Streamcloud. Die Meldungen beschreiben den jeweiligen Aufruf. Aus ihnen lässt sich bei einem gefundenen Titel allein nicht ableiten, ob ein Hoster-Link fehlt, ein Parser ihn nicht erkennt oder ein Netzwerkabruf gescheitert ist. Ein Seitenbesuch mit sichtbarer Folge bei Serienstream kann deshalb mit einer leeren Quellenliste in der App zusammenfallen. [Ergebnisbildung und Fehlerklassifikation](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/stream/KairosStreamResolver.kt)

### Wo die Diagnose ansetzt

| Fehlerbild | Eingrenzung |
| --- | --- |
| Anbieter erscheint gar nicht in der Prüfung | Aktivierte Anbieter-IDs prüfen. Bei einer Episode werden Film-Adapter durch den Serienfilter gar nicht erst aufgerufen. |
| Anbieter meldet keinen Titel | Anhand von lokalisiertem Titel, Originaltitel, Jahr und verfügbarer IMDb-ID prüfen, welche Kandidaten der Adapter liefert und welche davon der Matcher akzeptiert. |
| Serie wird gefunden, Folge fehlt | Prüfen, ob der Adapter die gesuchte Staffel- und Folgennummer zurückgibt. Ein Fehler beim Staffelladen kann zu derselben Anzeige führen wie eine leere Episodenliste. |
| Folge oder Film gefunden, keine Quelle | Prüfen, ob der Adapter Embed-Kandidaten an `WebPlayer` übergibt und ob daraus `ResolvedStream` entsteht. Fehler oder Zeitlimits pro Kandidat können als leeres Ergebnis enden. |
| Quelle wird angeboten, Media3 meldet Fehler | Die Medienadresse hat die Auflösung passiert. Maßgeblich sind jetzt der tatsächliche Medienabruf und der Media3-Fehlercode. [Wiedergabe und Ersatzquellen](wiedergabe.md#von-abspielen-zur-ersten-quelle) |

## Tests

```sh
# Aus dem Repository-Hauptverzeichnis
./gradlew :kairos-engine:jvmTest :shared:desktopTest

# Aus engine/ im eigenständigen Build
./gradlew jvmTest
```

Die Engine-Tests prüfen unter anderem Netzkino-Daten, das Zusammenführen von Provider-Ergebnissen, HTML-Auszüge für Film- und Folgenauflösung, Player-API-Antworten und DoH-JSON. Die Shared-Tests prüfen unter anderem den Titelabgleich und die Ergebnisstände des App-Resolvers. Die Testdaten belegen diese Codepfade. Für eine Prüfung gegen eine Live-Site sind passende Film- oder Folgenabfragen und ein tatsächlicher Wiedergabestart pro geprüftem Anbieter erforderlich. [Engine-Tests](../engine/src/jvmTest/kotlin/) · [Gemeinsame Tests](../shared/src/commonTest/kotlin/) · [Desktop-Tests](../shared/src/desktopTest/kotlin/)

Der Netzkino-Code basiert auf `plugin.video.xstream/sites/netzkino.py`. Teile der Hoster-Adapter orientieren sich an GPLv3-ResolveURL-Code. [Lizenz](../engine/LICENSE)

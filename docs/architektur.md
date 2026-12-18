# Architektur

[Zum Handbuch](../README.md#handbuch)

Kairos besteht aus zwei Android-Anwendungen und zwei gemeinsam genutzten Bibliotheken. Mobile und TV nutzen dieselben Modelle und Netzwerkdienste. Navigation, zugehöriger UI-Zustand und Media3-Player sind je Plattform implementiert.

## Module und Quellenverzeichnisse

| Modul | Gradle-Target und Einstieg | Verantwortung |
| --- | --- | --- |
| [`mobile/`](../mobile/) | Android `de.kairos.mobile` · [MainActivity](../mobile/src/main/kotlin/de/kairos/mobile/MainActivity.kt) | Compose mit Haupttabs, Navigation und ViewModels. Baut gemeinsame Dienste im `KairosAppContainer` auf und hält dort die aktive Wiedergabeanforderung als `StateFlow`. |
| [`tv/`](../tv/) | Android `de.kairos.tv` · [MainActivity](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) | Compose für D-Pad und TV-Layouts. Hält Katalog, Detailstapel, Quellenauswahl und Wiedergabesitzung als Zustände im TV-Bildschirm. |
| [`shared/`](../shared/) | Android und Desktop-JVM · [Build-Konfiguration](../shared/build.gradle.kts) | `commonMain` enthält Modelle und Regeln, `jvmSharedMain` enthält TMDB, TheIntroDB und die anbieterübergreifende Quellensuche. In `androidMain` liegen Persistenz, Trakt und der Paket-Updater. |
| [`engine/`](../engine/) | KMP/JVM · [Build-Konfiguration](../engine/build.gradle.kts) | Anbieter-Schnittstelle und Basisdatentypen in `commonMain`, registrierte Adapter, HTML- und JSON-Auswertung sowie DNS in `jvmMain`. Der Hauptbuild bindet `engine` über `includeBuild` ein. |

[Gradle-Projektstruktur](../settings.gradle.kts) · [Mobile-Container](../mobile/src/main/kotlin/de/kairos/mobile/KairosAppContainer.kt)

## Datenfluss eines Titels

```mermaid
flowchart LR
    TMDB --> Catalog[Katalog und Details]
    Catalog --> Resolver[Quellensuche in shared]
    Resolver --> Providers[Adapter und WebPlayer in engine]
    Providers --> Resolver
    Resolver --> Player[Media3 auf Mobile oder TV]
    Player --> Library[Lokale Bibliothek]
    Library -. optionaler Abgleich .-> Trakt
```

1. **Katalog und Details.** Die App übernimmt Titel, Artwork, Jahr und IDs aus TMDB. Die Ansichten und Routen unterscheiden Filme und Serien über `MediaKind`. Eine Episode hat zusätzlich Staffel- und Folgennummer.
2. **Zuordnung.** Die Detailseite ruft `resolveMovie` oder `resolveEpisode` auf. Dieser Resolver verwendet die gelieferten Titel und IDs, um bei den aktivierten Adaptern Kandidaten zu suchen. Für eine Episode muss der passende Adapter die konkrete Staffel- und Folgennummer finden.
3. **Auflösung.** Ein gefundener Provider-Eintrag hat eine `MediaId` aus Anbieter-ID und einem anbieterspezifischen Wert. Die Engine liefert je Eintrag null bis mehrere `ResolvedStream`-Objekte. Eine URL kann zusätzlich einen MIME-Typ, einen Hoster-Namen und Abruf-Header enthalten.
4. **Übergabe.** `shared` ergänzt Anbieter, erkennbares Format und Sprache in `ResolvedMediaSource`. Die UI erhält fortlaufend `SourceResolutionUpdate` mit Quellen und Ergebnissen je Provider. Die Auswahl wird für den Player in `PlaybackSource` übersetzt.
5. **Fortschritt.** Während der Player läuft, kann die Bibliothek Positionsdaten für den Film oder die Episode speichern. Die Identität für den Verlauf hängt am Titel bzw. an der Folge und bleibt beim Hoster-Wechsel erhalten.

[Katalogmodelle](../shared/src/commonMain/kotlin/de/kairos/shared/model/CatalogModels.kt) · [Engine-Typen](../engine/src/commonMain/kotlin/StreamService.kt) · [Quellensuche](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/stream/KairosStreamResolver.kt) · [Player-Typen](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt)

## Wo Änderungen ansetzen

| Verhalten | Einstieg |
| --- | --- |
| Ein Titel erscheint in der falschen Katalogansicht | [TmdbClient](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbClient.kt), Mobile-ViewModel oder TV-Katalog |
| Anbieter liefert bei vorhandenem Titel keinen Treffer | [StreamMatcher](../shared/src/commonMain/kotlin/de/kairos/shared/stream/StreamMatcher.kt), danach der konkrete Anbieteradapter |
| Treffer ist vorhanden, aber die Quellenauswahl bleibt leer | [Anbieteradapter und WebPlayer](streaming.md#registrierte-anbieter-in-dev) |
| Wiederaufnahme, Autoplay oder Media3-Fehler | [Plattform-Player und Speicherregeln](wiedergabe.md) |
| App-Update erscheint oder installiert sich nicht | [Workflow, Manifest und Updater](updates.md) |

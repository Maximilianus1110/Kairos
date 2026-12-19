# Architektur

[Zum Handbuch](../README.md#handbuch)

Kairos besteht aus zwei Android-Anwendungen und zwei gemeinsam genutzten Bibliotheken. Mobile und TV nutzen dieselben Modelle und Netzwerkdienste. Navigation, zugehöriger UI-Zustand und Media3-Player sind je Plattform implementiert.

## Module und Quellenverzeichnisse

| Modul | Gradle-Target und Einstieg | Verantwortung |
| --- | --- | --- |
| [`mobile/`](../mobile/) | Android `de.kairos.mobile` · [MainActivity](../mobile/src/main/kotlin/de/kairos/mobile/MainActivity.kt) | Compose mit Haupttabs, ClearLogos, Navigation und ViewModels. Baut gemeinsame Dienste im `KairosAppContainer` auf, hält dort die aktive `MobilePlaybackRequest` als `StateFlow`, verwaltet Media3-Offline-Downloads über `KairosDownloadHub`/`KairosDownloadService` und bindet `NightModeAudioProcessor` in ExoPlayer ein. |
| [`tv/`](../tv/) | Android `de.kairos.tv` · [MainActivity](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) | Compose für D-Pad und vier TV-Layouts. Hält Katalog, Detailstapel, Quellenauswahl, `NextEpisodePreloader` und Wiedergabesitzung als Zustände im TV-Bildschirm und bindet `NightModeAudioProcessor` in ExoPlayer ein. |
| [`shared/`](../shared/) | Android und Desktop-JVM · [Build-Konfiguration](../shared/build.gradle.kts) | `commonMain` enthält Modelle, Abspann-/UpNext-Regeln (`PlaybackModels`), `NextEpisodeResolver` und den Echtzeit-PCM-Kern `NightModeDsp`. `jvmSharedMain` enthält TMDB, TheIntroDB v4 (`IntroDbClient`), `NextEpisodePreloader`, LAN-Setup-Modelle und `KairosStreamResolver`. In `androidMain` liegen Persistenz, Trakt und der Paket-Updater. |
| [`engine/`](../engine/) | KMP/JVM · [Build-Konfiguration](../engine/build.gradle.kts) | Anbieter-Schnittstelle und Basisdatentypen in `commonMain`, registrierte Adapter, HTML- und JSON-Auswertung sowie DNS in `jvmMain`. Der Hauptbuild bindet `engine` über `includeBuild` ein. |

[Gradle-Projektstruktur](../settings.gradle.kts) · [Mobile-Container](../mobile/src/main/kotlin/de/kairos/mobile/KairosAppContainer.kt)

## Datenfluss eines Titels

```mermaid
flowchart LR
    TMDB --> Catalog[Katalog, ClearLogos & Details]
    Catalog --> Resolver[Quellensuche & Preloader in shared]
    Resolver --> Providers[Adapter & WebPlayer in engine]
    Providers --> Resolver
    Resolver --> Downloads[Offline-Cache auf Mobile]
    Resolver --> Player[Media3 + NightModeDsp auf Mobile/TV]
    Downloads -. Offline-Start .-> Player
    IntroDB[TheIntroDB v4] --> Player
    Player --> Library[Lokale Bibliothek]
    Library -. optionaler Abgleich .-> Trakt
```

1. **Katalog und Details.** Die App übernimmt Titel, Artwork, ClearLogos, Jahr und IDs aus TMDB. Die Ansichten und Routen unterscheiden Filme und Serien über `MediaKind`. Eine Episode hat zusätzlich Staffel- und Folgennummer.
2. **Zuordnung.** Die Detailseite ruft `resolveMovie` oder `resolveEpisode` auf (oder startet auf Mobile bei vorhandenem Download direkt offline über `KairosDownloadHub`). Der Resolver sucht bei den aktivierten Adaptern passende Kandidaten. Für eine Episode muss der passende Adapter die konkrete Staffel- und Folgennummer finden.
3. **Auflösung.** Ein gefundener Provider-Eintrag hat eine `MediaId` aus Anbieter-ID und einem anbieterspezifischen Wert. Die Engine liefert je Eintrag null bis mehrere `ResolvedStream`-Objekte samt optionalem MIME-Typ, Hoster-Namen und HTTP-Headern.
4. **Übergabe & Preloading.** `shared` ergänzt Anbieter, erkennbares Format und Sprache in `ResolvedMediaSource`. Die UI erhält fortlaufend `SourceResolutionUpdate` und übersetzt die Auswahl in `PlaybackSource`. Während laufender Serienfolgen ermittelt `NextEpisodeResolver` die nächste Folge (inkl. Staffelwechsel) und `NextEpisodePreloader` löst deren Quellen sowie TheIntroDB-v4-Segmente im Hintergrund vorab auf.
5. **Wiedergabe & Fortschritt.** Media3 spielt Online-Streams oder (auf Mobile) Offline-Downloads über `NightModeAudioProcessor` (`NightModeDsp`) ab. Die Bibliothek speichert Positionsdaten anhand der kanonischen Film- oder Episodenidentität unabhängig von Hoster oder Offline-Cache.

[Katalogmodelle](../shared/src/commonMain/kotlin/de/kairos/shared/model/CatalogModels.kt) · [Engine-Typen](../engine/src/commonMain/kotlin/StreamService.kt) · [Quellensuche](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/stream/KairosStreamResolver.kt) · [Player-Typen](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt) · [Staffelwechsel](../shared/src/commonMain/kotlin/de/kairos/shared/player/NextEpisodeResolver.kt) · [Preloader](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/player/NextEpisodePreloader.kt) · [Nachtmodus-DSP](../shared/src/commonMain/kotlin/de/kairos/shared/player/NightModeDsp.kt)

## Wo Änderungen ansetzen

| Verhalten | Einstieg |
| --- | --- |
| Ein Titel erscheint in der falschen Katalogansicht oder ClearLogos fehlen | [TmdbClient](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/TmdbClient.kt), [MobileTitleOrLogo](../mobile/src/main/kotlin/de/kairos/mobile/ui/components/TitleOrLogo.kt), Mobile-ViewModel oder TV-Katalog |
| Anbieter liefert bei vorhandenem Titel keinen Treffer | [StreamMatcher](../shared/src/commonMain/kotlin/de/kairos/shared/stream/StreamMatcher.kt), danach der konkrete Anbieteradapter |
| Treffer ist vorhanden, aber die Quellenauswahl bleibt leer | [Anbieteradapter und WebPlayer](streaming.md#registrierte-anbieter-in-dev) |
| Abspannerkennung, UpNext, Staffelwechsel, Preloading oder Media3-Fehler | [PlaybackModels](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt), [NextEpisodeResolver](../shared/src/commonMain/kotlin/de/kairos/shared/player/NextEpisodeResolver.kt), [NextEpisodePreloader](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/player/NextEpisodePreloader.kt), [Wiedergabe](wiedergabe.md) |
| Nachtmodus-Klangbild oder Media3-Audio-Pipeline | [NightModeDsp](../shared/src/commonMain/kotlin/de/kairos/shared/player/NightModeDsp.kt), [MobilePlayerAudio](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerAudio.kt), [PlayerAudio](../tv/src/main/kotlin/de/kairos/tv/PlayerAudio.kt) |
| Mobile Offline-Downloads, Cache oder Vordergrunddienst | [KairosDownloadHub](../mobile/src/main/kotlin/de/kairos/mobile/downloads/KairosDownloadHub.kt), [KairosDownloadService](../mobile/src/main/kotlin/de/kairos/mobile/downloads/KairosDownloadService.kt), [Mobile-Handbuch](mobile.md#offline-downloads) |
| App-Update erscheint oder installiert sich nicht | [Workflow, Manifest und Updater](updates.md) |

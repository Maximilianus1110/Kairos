# Wiedergabe

[Zum Handbuch](../README.md#handbuch) · [Stream-Diagnose](streaming.md#was-die-quellenmeldung-bedeutet)

## Von Abspielen zur ersten Quelle

1. **Offline-Vorrang (Mobile).** Liegt auf Android Mobile ein abgeschlossener Offline-Download für den gewählten Film oder die Episode vor, startet der Player ohne Netzwerkanfrage direkt aus dem lokalen Media3-`SimpleCache` über eine schreibgeschützte `CacheDataSource.Factory` (`completedDownload.request.toMediaItem()`). Im Overlay erscheint das Badge **Offline**. Über den Quellenwähler bleibt ein manueller Wechsel auf Online-Mirrors weiterhin möglich.
2. **Automatische Quellensuche.** Ohne passenden Offline-Download löst **Abspielen** die Suche bei den aktivierten Anbietern aus. Im voreingestellten automatischen Quellenmodus startet der Player mit der ersten Quelle aus dem ersten sortierten, nicht leeren Zwischenergebnis, während weitere Anbieter im Hintergrund weiter geprüft werden.
3. **Manuelle Quellenwahl.** **Quellen** oder der Modus **Immer zuerst Quelle wählen** öffnet auf der Detailseite die Auswahl vor dem Start. Bei manueller Wahl brechen beide Apps die laufende Suche ab und starten mit der ausgewählten Quelle vor den bis dahin bekannten Alternativen. Liefert eine automatische Suche keine Quelle, zeigen die Apps den Quellen- bzw. Diagnosestand an.
4. **Nachlaufende Ergebnisse & Failover.** Treffen bei einer laufenden automatischen Suche weitere Ergebnisse ein, ergänzt die App die aktuelle Sitzung um die neuen URLs (`distinctBy(PlaybackSource::url)`), ohne die laufende Quelle auszutauschen. Bei einem Media3-Fehler merkt sich der Player die fehlerhafte Quell-ID und startet die erste noch nicht fehlgeschlagene Quelle der Sitzung (`nextPlaybackSource`) – war der Player bereits bereit, übernimmt er die letzte Position, sonst die ursprünglich angeforderte Startposition. Taucht eine weitere Quelle nach einer Fehlermeldung auf, setzt der Player automatisch damit fort.

[Mobile-Start und Quellenwahl](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/details/DetailsViewModel.kt) · [Ergänzen der Sitzung & Offline-Start](../mobile/src/main/kotlin/de/kairos/mobile/KairosAppContainer.kt) · [Offline-Download-Hub](../mobile/src/main/kotlin/de/kairos/mobile/downloads/KairosDownloadHub.kt) · [TV-Start und Quellenwahl](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) · [Fehlerbehandlung Mobile](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerScreen.kt) · [Fehlerbehandlung TV](../tv/src/main/kotlin/de/kairos/tv/Media3Player.kt)

## Fortsetzen, UpNext und automatischer Staffelwechsel

### Fortsetzen und Fortschrittsmeldung

Der Player verwendet beim Fortsetzen die gespeicherte Position in Millisekunden. Bei normalen Starts aus der Detailansicht oder bei Offline-Starts kann ein importierter Fortschritt ohne bekannte Dauer als Prozentwert übernommen werden, sobald Media3 eine Dauer gemeldet hat. **Von Anfang an** verwendet die Startposition null. Auf Mobile geht die Auswahl **Von Anfang an** verloren, wenn zuvor der Quellenwähler geöffnet wird; auf TV wird sie im Quellenwähler mitgeführt. Die Oberfläche liest Position und Dauer alle 500 Millisekunden. Während laufender Wiedergabe melden beide Player alle 15 Sekunden einen lokalen Zwischenstand und senden je nach Zustand Start, Pause oder Stopp (sowie einen sofortigen Fortschritts-Flush beim frühen Episodenwechsel während des Abspanns auf TV).

### Abspannerkennung und UpNext-Auslöser

Beide Player nutzen gemeinsame Regeln aus `PlaybackModels.kt`, um die nächste Folge bereits beim Abspann statt erst am harten Dateiende anzubieten:

- **`resolveCreditsStartMs(segments, durationMs)`** sucht das früheste `PlaybackSegmentKind.CREDITS`-Segment mit `startMs > 0`. Bei bekannter Gesamtdauer greift eine Plausibilitätsprüfung: Der Abspann muss in den letzten 45 % des Videos (`>= 55 %`) und mindestens 2 Sekunden vor dem Ende beginnen.
- **`resolveUpNextTriggerMs(segments, durationMs)`** bevorzugt den erkannten Abspannstart. Fehlt ein plausibles Abspann-Segment, greift ab **5 Minuten** Gesamtdauer ein dynamisches Outro-Fenster von **6 % der Laufzeit, begrenzt auf 25 bis 60 Sekunden** vor dem Ende. Für sehr kurze Clips (`< 5 Min.`) liefert die Funktion `null`, sodass UpNext erst am Wiedergabeende erscheint.
- **UpNext-Glaskarte (`UpNextCard` auf TV, `UpNextGlassCard` auf Mobile):** Sobald der Auslösezeitpunkt oder das Episodenende erreicht ist und eine nächste Folge existiert, erscheint die UpNext-Karte mit 16:9-Episoden-Still (oder Serien-Artwork als Fallback), `SxxEyy`, Episodentitel, Badge **„Nächste Episode“** bzw. **„Neue Staffel“** bei Staffelübergang und dem Vorbereitungsstatus (**„Sofort bereit“** / **„Wird vorbereitet …“**).
- **Countdown und Steuerung:** Bei aktivem `autoPlayNext` startet ein pausierbarer Countdown (`min(15, Restsekunden)`, mindestens 8 Sekunden, sofern im Abspann noch mehr als 5 Sekunden verbleiben; am Ende 15 Sekunden). Der Countdown pausiert, solange die Wiedergabe pausiert ist, ein Menü/Sheet offen ist oder gespult wird. Ist `autoPlayNext` deaktiviert, erscheint dieselbe Karte ohne automatischen Countdown. Ein Zurückspulen vor `upNextTriggerMs` setzt Ausblendung und Countdown sauber zurück; **Zurück** blendet die UpNext-Karte aus, bevor der Player geschlossen wird. Auf TV startet **OK** bei ausgeblendeter Steuerung direkt die nächste Folge.

### Automatischer Staffelwechsel

`NextEpisodeResolver.resolveNext(...)` ermittelt für jede laufende Seriensitzung die nächste abspielbare Episode:

1. Zuerst sucht der Resolver die nächste ausgestrahlte Episode derselben Staffel in der aktuellen Episodenliste.
2. Am Staffelende prüft er nacheinander spätere Staffeln mit `episodeCount > 0` über TMDB und wählt die erste ausgestrahlte Folge.
3. **Specials-Schutz & Ausstrahlungsdatum:** Episoden aus Staffel 0 (Specials) verbleiben strikt innerhalb von Staffel 0 und springen niemals in Staffel 1+. Folgen mit einem `airDate` nach dem heutigen Datum werden übersprungen; Folgen ohne Datum bleiben zulässige Kandidaten.
4. **Zustandsabgleich beim Übergang:** Beim Wechsel in Staffel `N+1` aktualisiert TV sowohl die neue Wiedergabesitzung als auch `seasonEpisodesMap` und `selectedSeason` der Detailansicht (sofern dieselbe Serie geöffnet ist). Mobile übernimmt `target.seasonEpisodes` in die neue `MobilePlaybackRequest`.

### Hintergrundvorbereitung der nächsten Folge

`NextEpisodePreloader` löst Quellen und TheIntroDB-Segmente für die nächste Folge vorab im Hintergrund auf, damit der Übergang verzögerungsfrei startet:

- **Auslösezeitpunkt (`shouldStartNextEpisodePreload`):** Startet einmal pro Sitzung ab **70 % Fortschritt**, spätestens **3 Minuten (180 s) vor Ende**, **90 Sekunden vor `upNextTriggerMs`** oder beim direkten Eintritt in das Abspann-/Endfenster.
- **Parallele Auflösung & Cache:** Startet `KairosStreamResolver.resolveEpisode(...)` und `IntroDbClient.fetchSegments(...)` parallel auf `Dispatchers.IO`. Doppelte Anfragen für dieselbe Episode und Anbieterauswahl werden dedupliziert; fertige Ergebnisse bleiben **12 Minuten** (`DEFAULT_TTL_MS`) frisch.
- **Nahtlose Übergabe:** Sobald der erste Anbieter eine Quelle liefert, wechselt der Status auf `PreloadStatus.READY`, während weitere Backup-Anbieter weiter gesammelt werden (`isStillCollecting`). Beim Episodenwechsel greifen TV (`playNextTarget`) und Mobile (`switchToEpisode`) über `awaitReadyOrNull(...)` / `consumeOrAttach(...)` auf das Ergebnis samt vorab geladenen `initialSegments` zu und führen später eintreffende Backup-Quellen sowie Segmente race-frei über `onLateSources` / `onLateSegments` in die neue Sitzung ein. Schlägt das Preloading fehl oder fehlt es, startet die normale Auflösung (auf Mobile inkl. fortlaufendem Sammeln aller Backup-Anbieter über `updatePlaybackSources`).
- **Abbruch & Mobile-Offline-Skip:** Beim Schließen des Players, bei eingehendem Cast, bei manueller Episodenwahl einer anderen Folge oder bei neuer Kaltauflösung wird der Preloader abgebrochen. Ist die nächste Folge auf Mobile bereits offline heruntergeladen, überspringt der Player das Netzwerk-Preloading vollständig, meldet sofort `PreloadStatus.READY` und startet beim Wechsel direkt über `startOfflinePlayback`.

[Wiedergabemodelle & Regeln](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt) · [Staffelwechsel-Resolver](../shared/src/commonMain/kotlin/de/kairos/shared/player/NextEpisodeResolver.kt) · [Hintergrund-Preloader](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/player/NextEpisodePreloader.kt) · [Bibliotheksregeln](katalog-bibliothek.md#fortschritt-und-weiterschauen)

## Android Mobile

| Bedienung | Verhalten |
| --- | --- |
| Tippen | Blendet die Wiedergabesteuerung ein oder aus. |
| Doppeltipp | Springt links 10 Sekunden zurück oder rechts 10 Sekunden vor. |
| Vertikales Wischen | Regelt links die Bildschirmhelligkeit und rechts die Medienlautstärke. |
| Player-Leiste & Menüs | Direkter Nachtmodus-Schalter (mit 2-Sekunden-HUD-Hinweis), sowie Sheets für Quellen, Audio, Untertitel, Tempo und bei Serien die geladenen Episoden. |
| Kopfleisten-Badges | Zeigt **Offline** bei lokaler Cache-Wiedergabe und **Nachtmodus** bei aktivem DSP. |
| Bild-in-Bild | Verkleinert die laufende Wiedergabe in das Android-Systemfenster. |
| Zurück | Schließt zuerst ein geöffnetes Sheet, blendet sonst eine aktive UpNext-Karte aus und schließt erst danach den Player. |

Der Player wechselt frei zwischen Quer- und Hochformat. Die Media3-Steuerung ist in Compose umgesetzt und unterstützt TheIntroDB-Skip-Aktionen, die `UpNextGlassCard`, Offline-Wiedergabe, Echtzeit-Nachtmodus und Cast. [Touch- und Wiedergabelogik](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerScreen.kt) · [Steuerung & UpNextGlassCard](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerOverlay.kt)

## Android TV

| Taste oder Aktion | Verhalten bei regulärer Wiedergabe |
| --- | --- |
| **OK** bei ausgeblendeter Steuerung | Startet bei sichtbarer UpNext-Karte direkt die nächste Folge. Ist sonst eine Überspringen-Aktion (Intro/Rückblick/Vorschau) aktiv, springt OK ans Ende des Segments. Andernfalls pausiert oder setzt OK fort. |
| **Hoch** oder **Runter** bei ausgeblendeter Steuerung | Blendet die Steuerung ein. |
| **Links** oder **Rechts** bei ausgeblendeter Steuerung oder fokussierter Zeitleiste | Öffnet bzw. verschiebt die Spulvorschau. Die Position wird nach 900 Millisekunden ohne weitere Eingabe oder mit OK übernommen. |
| **Medientasten** | Unterstützen Wiedergabe, Pause, Vor- und Rücklauf und bei vorhandener nächster Folge den sofortigen Wechsel. |
| **Zurück** | Schließt zuerst ein Auswahlmenü, bricht sonst die Spulvorschau ab, blendet dann eine aktive UpNext-Karte aus und schließt erst danach den Player. |

Der TV-Player bietet in der Steuerleiste einen direkten Schnellschalter für den Nachtmodus (`TvSymbol.MOON`, hervorgehoben bei Aktivierung, mit **Nachtmodus**-Badge in der Kopfleiste und flüchtigem HUD-Hinweis) sowie Menüs für Quelle, Tonspur, Untertitel, Episode, Tempo und Nachtmodus. Die `UpNextCard` schwebt bei ausgeblendeter Steuerung kompakt unten rechts (mit `[OK]`-Hinweis) und integriert sich bei sichtbarer Steuerung vollständig in den D-Pad-Fokusgraphen über der Zeitleiste. Bei laufender Wiedergabe blendet die Steuerung nach fünf Sekunden ohne Eingabe aus, sofern kein Menü oder Fehler anliegt. [Tasten, Fortschritt und Anzeigelogik](../tv/src/main/kotlin/de/kairos/tv/Media3Player.kt) · [Steuerleiste & UpNextCard](../tv/src/main/kotlin/de/kairos/tv/PlayerOverlay.kt)

## TheIntroDB v4 und Nachtmodus-Audio (DSP)

### Segmenterkennung (TheIntroDB v4)

Für Serienepisoden fragt `IntroDbClient` die TheIntroDB-v4-API anhand von Serien-TMDB-ID, Staffel und Folge ab (`parseSegments`). Unterstützt werden alle vier Segmenttypen aus `PlaybackSegmentKind`:

- **`recap`** (*Rückblick überspringen*) und **`intro`** (*Intro überspringen*): erlauben ein fehlendes `start_ms` (wird als `0` interpretiert), benötigen aber ein gültiges `end_ms > start_ms`.
- **`credits`** (*Abspann überspringen*) und **`preview`** (*Vorschau überspringen*): benötigen `start_ms > 0` und erlauben ein offenes `end_ms = null` („bis zum Videoende“).

Pro Typ wählt der Client das gültige Segment mit dem höchsten `confidence`-Wert. `findActiveSegment` liefert ausschließlich Nicht-`CREDITS`-Segmente mit gesetztem `endMs` für die Überspringen-Schaltfläche; `CREDITS`-Segmente steuern stattdessen die UpNext-Einblendung. Ein thread-sicherer `ConcurrentHashMap`-In-Memory-Cache hält 2xx- und 404-Antworten **30 Minuten** (`DEFAULT_CACHE_TTL_MS`) im Speicher; transiente Netzwerk- oder 5xx-Fehler werden nicht gecacht.

### Nachtmodus (Echtzeit-PCM-DSP auf TV & Mobile)

Der Nachtmodus arbeitet vollständig plattformunabhängig in reinem Kotlin (`NightModeDsp`) und wird als Media3-`NightModeAudioProcessor : BaseAudioProcessor` über eine eigene `DefaultRenderersFactory.buildAudioSink(...)`-Konfiguration (`DefaultAudioSink.Builder.setAudioProcessors`) direkt in die ExoPlayer-Audio-Pipeline von **Android TV und Android Mobile** eingehängt. Er funktioniert deterministisch von **Android API 24 bis 35** für **1 bis 8 lineare PCM-Kanäle** (Mono, Stereo und Mehrkanal) ohne Abhängigkeit von gerätespezifischen Android-AudioEffekt-HALs.

Signalkette pro Audio-Frame (kanalverkoppelt für stabiles Stereo-/Surround-Klangbild):

1. **Bass-Rumble-Absenkung:** Biquad-Low-Shelf-Filter bei **~120 Hz (-4,5 dB)** dämpft dröhnende Explosionen und tiefe LFE-Anteile, während Stimmen neutral bleiben.
2. **Dynamikkompressor:** RMS/Peak-Hüllkurvendetektor (**Threshold -24 dBFS, Ratio 4:1, Soft-Knee 6 dB, Attack 8 ms, Release 180 ms, Makeup-Gain +5,5 dB**) hebt leise Dialoge an und bändigt plötzliche Effekte.
3. **Soft-Peak-Limiter:** Weiche `tanh`-Sättigung ab 80 % des Ceilings (**-1,5 dBFS**) verhindert Clipping und Lautstärkespitzen.
4. **Klickfreies Live-Umschalten:** Eine **20-ms-Wet/Dry-Rampe** blendet beim Umschalten im laufenden Betrieb ohne Knacken oder Audio-Session-Neuaufbau über; im deaktivierten Ruhezustand erfolgt ein verlustfreier 1:1-Passthrough.

[TheIntroDB-Client](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/IntroDbClient.kt) · [Segmentregeln](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt) · [Nachtmodus-DSP](../shared/src/commonMain/kotlin/de/kairos/shared/player/NightModeDsp.kt) · [Mobile-AudioProcessor](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerAudio.kt) · [TV-AudioProcessor](../tv/src/main/kotlin/de/kairos/tv/PlayerAudio.kt)

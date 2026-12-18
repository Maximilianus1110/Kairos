# Wiedergabe

[Zum Handbuch](../README.md#handbuch) · [Stream-Diagnose](streaming.md#was-die-quellenmeldung-bedeutet)

## Von Abspielen zur ersten Quelle

1. **Abspielen** löst die Suche für den gewählten Film oder die Folge aus. Im voreingestellten automatischen Quellenmodus startet der Player mit der ersten Quelle aus dem ersten sortierten, nicht leeren Zwischenergebnis. Der zuerst verfügbare Hoster kann dadurch beginnen, während andere Anbieter noch geprüft werden.
2. **Quellen** oder der Modus **Immer zuerst Quelle wählen** öffnet auf der Detailseite die Auswahl vor dem Start. Sie zeigt gefundene Quellen und Anbieter-Ergebnisse. Bei manueller Wahl brechen beide Apps die laufende Suche ab und starten mit der ausgewählten Quelle vor den bis dahin bekannten Alternativen. Liefert eine automatische Suche keine Quelle, zeigen die Apps den Quellen- bzw. Diagnosestand an.
3. Treffen bei einer laufenden automatischen Suche weitere Ergebnisse ein, ergänzt die App die aktuelle Sitzung um die neuen URLs. Sie erhält die bisherige Reihenfolge und entfernt doppelte URLs. Die laufende Quelle wird dadurch nicht automatisch ausgewechselt.
4. Bei einem Media3-Fehler merkt sich der Player die fehlerhafte Quell-ID und versucht die erste noch nicht fehlgeschlagene Quelle der Sitzung. Wenn der Player bereits bereit war, übernimmt er die letzte Position. Andernfalls verwendet er die ursprünglich angeforderte Startposition. Taucht eine weitere Quelle nach der Fehlermeldung auf, kann der Player damit automatisch fortsetzen.

[Mobile-Start und Quellenwahl](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/details/DetailsViewModel.kt) · [Ergänzen der Sitzung](../mobile/src/main/kotlin/de/kairos/mobile/KairosAppContainer.kt) · [TV-Start und Quellenwahl](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) · [Fehlerbehandlung Mobile](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerScreen.kt) · [Fehlerbehandlung TV](../tv/src/main/kotlin/de/kairos/tv/Media3Player.kt)

## Fortsetzen und Folgenwechsel

Der Player verwendet beim Fortsetzen die gespeicherte Position in Millisekunden. Bei den normalen Starts aus der Detailansicht kann ein importierter Fortschritt ohne bekannte Dauer als Prozentwert übernommen werden, sobald Media3 eine Dauer gemeldet hat. **Von Anfang an** verwendet die Startposition null. Auf Mobile geht die Auswahl **Von Anfang an** verloren, wenn zuvor der Quellenwähler geöffnet wird. Der Start aus dem Quellenwähler verwendet den gespeicherten Fortschritt, sofern er ungesehen ist. Auf TV wird die Auswahl im Quellenwähler mitgeführt. Die Oberfläche liest Position und Dauer etwa alle 500 Millisekunden. Während der Wiedergabe melden die Player etwa alle 15 Sekunden einen lokalen Zwischenstand und melden je nach Zustand auch Start, Pause oder Stopp.

Die nächste Folge im Player ergibt sich aus der Position in der **bereits geladenen Episodenliste der Staffel**. Wenn sie vorhanden ist und Autoplay aktiv ist, starten beide Player beim Media3-Wiedergabeende einen abbrechbaren Countdown von 15 Sekunden. Bei einem Klick auf die nächste Folge oder nach Ablauf des Countdowns startet ihre Quellensuche. Der TV verwendet dafür den eingestellten Quellenmodus. Mobile übernimmt beim Wechsel im Player das erste Ergebnis mit Quellen und beendet damit diese Suche. Am Ende der geladenen Staffel endet der Autoplay-Ablauf. Die Reihe **Weiterschauen** kann über eine eigene TMDB-Abfrage auch eine Folge aus einer späteren Staffel anzeigen. [Wiedergabemodelle](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt) · [Bibliotheksregeln](katalog-bibliothek.md#fortschritt-und-weiterschauen)

## Android Mobile

| Bedienung | Verhalten |
| --- | --- |
| Tippen | Blendet die Wiedergabesteuerung ein oder aus. |
| Doppeltipp | Springt links 10 Sekunden zurück oder rechts 10 Sekunden vor. |
| Vertikales Wischen | Regelt links die Bildschirmhelligkeit und rechts die Medienlautstärke. |
| Player-Menüs | Öffnen Auswahl für Quellen, Audio, Untertitel und bei Serien die geladenen Episoden. |
| Bild-in-Bild | Verkleinert die laufende Wiedergabe in das Android-Systemfenster. |
| Zurück | Schließt zuerst ein geöffnetes Player-Menü, sonst den Player. |

Der Player kann zwischen Quer- und Hochformat wechseln. Die Media3-Steuerung ist in Compose umgesetzt. Im regulären Player sind außerdem TheIntroDB-Aktionen und Cast verfügbar. [Touch- und Wiedergabelogik](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerScreen.kt) · [Steuerung](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerOverlay.kt)

## Android TV

| Taste oder Aktion | Verhalten bei regulärer Wiedergabe |
| --- | --- |
| **OK** bei ausgeblendeter Steuerung | Pausiert oder setzt fort. Wenn eine Überspringen-Aktion angezeigt wird, springt OK direkt ans Ende des betreffenden Segments. |
| **Hoch** oder **Runter** bei ausgeblendeter Steuerung | Blendet die Steuerung ein. |
| **Links** oder **Rechts** bei ausgeblendeter Steuerung oder fokussierter Zeitleiste | Öffnet bzw. verschiebt die Spulvorschau. Die Position wird nach 900 Millisekunden ohne weitere Eingabe oder mit OK übernommen. |
| **Medientasten** | Unterstützen Wiedergabe, Pause, Vor- und Rücklauf und bei vorhandener Folge den Wechsel zur nächsten Folge. |
| **Zurück** | Schließt ein Auswahlmenü oder bricht die Spulvorschau ab. Außerhalb dieser Zustände schließt die Taste den Player. |

Der TV-Player bietet Menüs für Quelle, Tonspur, Untertitel, Episode sowie Tempo und Nachtmodus. Bei laufender Wiedergabe blendet er die Steuerung nach fünf Sekunden ohne Eingabe aus, sofern kein Menü oder Fehler anliegt. [Tasten, Fortschritt und Anzeigelogik](../tv/src/main/kotlin/de/kairos/tv/Media3Player.kt) · [Steuerleiste](../tv/src/main/kotlin/de/kairos/tv/PlayerOverlay.kt)

## Intro, Rückblick und Audio

Für eine Episode fragt die App TheIntroDB anhand von Serien-TMDB-ID, Staffel und Folge ab. Pro Typ **Intro** und **Rückblick** wählt der Client das gültige Segment mit dem höchsten Konfidenzwert. Der Player zeigt die Aktion nur während des Segments und springt beim Auslösen ans Ende. Fehlende Segmente oder ein fehlgeschlagener Abruf ergeben eine normale Wiedergabe ohne diese Aktion.

Der optionale Nachtmodus hängt einen `DynamicsProcessing`-Effekt an die Android-Audiositzung, wenn API 28 und eine unterstützte Audio-Session verfügbar sind. Der Effekt wird entfernt, wenn der Modus ausgeschaltet oder der Player geschlossen wird. [TheIntroDB-Client](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/catalog/IntroDbClient.kt) · [Segmentregeln](../shared/src/commonMain/kotlin/de/kairos/tv/PlaybackModels.kt) · [Mobile-Audio](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobilePlayerAudio.kt) · [TV-Audio](../tv/src/main/kotlin/de/kairos/tv/PlayerAudio.kt)

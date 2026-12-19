# Android TV

[Zum Handbuch](../README.md#handbuch) · [TV-Player](wiedergabe.md#android-tv) · [In-App-Updater](updates.md)

Die App `de.kairos.tv` baut Katalog, Details und Player in einer Compose-Activity auf. Das aktive Regal, der Detailstapel, der Quellendialog und der Player sind getrennte UI-Zustände. Die Detailansicht lädt TMDB-Metadaten und bei Serien die Folgen der angewählten Staffel. Das Öffnen eines verwandten Titels legt einen weiteren Eintrag auf den Detailstapel. [TV-Einstieg und Zustandsverwaltung](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) · [Details](../tv/src/main/kotlin/de/kairos/tv/TvDetailsScreen.kt)

## Einrichtung mit Fernbedienung oder QR-Code

Die Einrichtung erscheint nur, wenn weder ein eigener noch ein mitgelieferter TMDB-Token verfügbar ist. Die TV-Einrichtung nimmt den Token direkt an oder zeigt einen QR-Code. Später ist **QR-Code öffnen** unter **Einstellungen → Konten & Katalog** verfügbar.

Der QR-Code verweist auf ein Formular im selben lokalen Netz. Der Dialog startet dafür einen lokalen HTTP-Server mit zufälligem URL-Token. Schließen des Dialogs beendet den Server. Das Formular zeigt vorhandene Zugangsdaten als Status an und bietet folgende Eingaben.

| Eingabe | Verarbeitung auf dem TV |
| --- | --- |
| TMDB-Token | Prüft den Token bei TMDB. Bei Erfolg speichert die App ihn verschlüsselt, leert den Cache und stößt die Aktualisierung des Katalogs an. |
| GitHub-Token | Prüft lokal das Präfix `github_pat_` und speichert den Token verschlüsselt. Zugriff auf den privaten APK-Branch wird beim Abruf geprüft. |
| Trakt Client-ID und optionales Secret | Fordert einen Gerätecode an, den der Nutzer bei Trakt bestätigt. Die App wartet auf die Bestätigung und startet danach die Synchronisierung. |
| Update-Kanal, DNS & Wiedergabe | Übernimmt einen angegebenen Kanal, gültigen DNS-Modus sowie bei Übertragung aus Kairos Mobile optional `autoPlayNext`, `nightMode`, `playbackSpeed`, Quellenauswahl und deaktivierte Anbieter. |

Die Verbindung zum Formular läuft über lokales HTTP ohne TLS. Auf Android-Smartphones mit installierter Kairos-Mobile-App öffnet der QR-Link automatisch die App über `kairos://tv-setup` (`TvSetupLink`, mit strikter privater IPv4-LAN-Validierung) und überträgt Tokens, Anbieter-Logins und Einstellungen per `/api`; alternativ bleibt die Eingabe direkt im Smartphone-Browser verfügbar. [Einrichtungsansicht](../tv/src/main/kotlin/de/kairos/tv/TvCatalog.kt) · [QR-Dialog und Server](../tv/src/main/kotlin/de/kairos/tv/TvLanSetupServer.kt) · [Transfer-Protokoll](../shared/src/jvmSharedMain/kotlin/de/kairos/shared/model/TvSetupPayload.kt)

## Navigation und Regale

| Bereich | Was der Code anzeigt |
| --- | --- |
| **Start** | Anhand der gespeicherten Reihenfolge und Sichtbarkeit sortierte Katalogregale. **Weiterschauen** erscheint, sobald mindestens ein passender Eintrag vorliegt. |
| **Filme** | Weiterschauen mit passenden Filmen, beliebte, neue und bestbewertete Filme sowie Action- und Sci-Fi-Regale. |
| **Serien** | Weiterschauen mit passenden Serien, beliebte, laufende und bestbewertete Serien, Anime und Dokumentationen. |
| **Suche** | TMDB-Treffer, gruppiert in Filme und Serien. Abgeschickte Suchbegriffe landen in der Liste der letzten Suchen. |
| **Bibliothek** | Weiterschauen, Merkliste und zuletzt gesehene Inhalte. Die TV-Layouts filtern leere Regale aus. |

Die App lädt weitere TMDB-Seiten je Katalog- oder Suchregal bis maximal Seite 25. **Einstellungen → Startseite** verändert die Reihen auf **Start**. Die Bereiche **Filme** und **Serien** verwenden eigene Regallisten. [Regale und Paging](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt) · [Katalog und Fokus](../tv/src/main/kotlin/de/kairos/tv/TvCatalog.kt)

## Darstellung und Fernbedienung

| Stil | Verhalten |
| --- | --- |
| **Kairos Klassik** | Seitennavigation links. Links am Beginn eines Regals führt zur Navigation, Rechts von dort in den Inhalt. |
| **Spotlight Expand** | Obere Navigation mit horizontal bewegter Posterreihe und breiter Fokuskarte. Ab der zweiten Karte der Reihe ist die Fokuskarte an der zweiten sichtbaren Position verankert. |
| **Cinema Banner** | Obere Navigation, großes Banner und eine direkte Abspielaktion für den hervorgehobenen Titel. |
| **Horizon Minimal** | Obere Minimalnavigation, bildbetonte Poster und Uhr in der Vollbildansicht. |

Die Layouts speichern die fokussierte Kachel und versuchen beim Zurückkehren aus Details, den Fokus wiederherzustellen. Die Einstellungen sind zweispaltig. Die linke Seite wählt einen Abschnitt, die rechte Seite enthält dessen Einstellungen und Aktionen. **Zurück** aus der rechten Spalte führt zum Abschnittsfokus zurück. [TV-Layouts](../tv/src/main/kotlin/de/kairos/tv/TvLayouts.kt) · [Einstellungen und Fokus](../tv/src/main/kotlin/de/kairos/tv/TvPreferences.kt)

## Einstellungen und Zurück-Verhalten

**Design & Layout** wählt den Stil. **Wiedergabe** zeigt in der linken Kategorie-Unterzeile neben dem Tempo auch **„Nachtmodus“**, sobald dieser aktiv ist (z. B. `Tempo 1,0× · Nachtmodus`), und bietet eigene Karten für **Autoplay nächste Folge** (inkl. automatischem Staffelwechsel), **Quellenauswahl**, den Echtzeit-DSP-**Nachtmodus** (leise Dialoge anheben, laute Effekte und tiefe Bässe dämpfen, im Player zusätzlich per `TvSymbol.MOON`-Schnellschalter erreichbar) sowie **Standard-Geschwindigkeit**. **Netzwerk & DNS** setzt den DNS-Modus. **Konten & Katalog** verwaltet TMDB, Trakt und QR-Einrichtung. **xStream-Anbieter** schaltet die registrierten Adapter einzeln ein oder aus. **Updates & Info** enthält Kanal, GitHub-Token und Updateprüfung.

Oberhalb des Players schließt **Zurück** den jeweils aktiven Zustand. Der QR-Dialog oder Quellenwähler wird geschlossen, beim Quellenwähler wird die laufende Suche abgebrochen. Zurück aus einem Detail entfernt das oberste Element des Detailstapels. Aus einer Hauptansicht außerhalb von **Start** springt die App zurück zu **Start**, soweit das dargestellte Layout den Tastendruck nicht bereits für den Fokuswechsel verwendet. Die Player-Taste **Zurück** (inkl. Ausblenden der `UpNextCard`), Abspannerkennung, Hintergrundvorbereitung und der `TvSymbol.MOON`-Schnellschalter sind unter [Wiedergabe](wiedergabe.md#android-tv) dokumentiert. [TV-Zustandswechsel](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt)

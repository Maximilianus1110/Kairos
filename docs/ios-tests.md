# Prüfbericht für Kairos auf iPhone und iPad

Die Android-Referenz ist der Stand `6c30aa4` von `dev`. Die Änderungen liegen auf `feature/ios-ipados`. Der bestehende Android-Build und die Produktionsquellen für Android Mobile und TV blieben unverändert.

## Native App für iOS und iPadOS

Der [Build für `4ab6af7`](https://github.com/Maximilianus1110/Kairos/actions/runs/50415494480) erstellt mit Xcode 26.3 eine [unsignierte IPA für iPhone und iPad](https://github.com/Maximilianus1110/Kairos/actions/runs/50415494480/artifacts/17279706628). Geprüft wurden das Archiv, das ausführbare arm64-Programm, die Gerätefamilien 1 und 2, die eingebetteten Figtree-Schriften und die Mindestversion 17.0. Der Testfilm ist ausschließlich im Testpaket enthalten. Die SHA-256-Prüfsumme der entpackten Datei `Kairos-iOS.ipa` lautet `0290dfd4c19c276650cb25962698250aa0299b390d576eaad72c0c7b96e4a066`.

| Simulator | Ergebnis |
| --- | --- |
| iPhone 17 Pro mit iOS 26.2 | 10 von 10 Tests bestanden |
| iPad Pro 13 Zoll (M5) mit iPadOS 26.2 | 10 von 10 Tests bestanden |

Die Mindestversion 17.0 wurde im Archiv geprüft. Für die Laufzeittests standen Simulatoren der Version 26.2 zur Verfügung.

Die automatischen Tests decken unter anderem den Swift-Kotlin-Abgleich, den Fortschritt von Filmen und Serien, die Verarbeitung von HLS-Wiedergabelisten und die Prüfung von TV-Adressen ab. AVPlayer spielt eine lokale H.264-Datei ab und springt an die angegebene Position. Die Tests für die 13 Anbieter verwenden vorbereitete Antworten. Dazu gehören Negativfälle für DRM und private Dateien.

Die [16 Simulatoraufnahmen](https://github.com/Maximilianus1110/Kairos/actions/runs/50415494480/artifacts/17279957786) zeigen Einrichtung und Filmdetails in jeweils vier Fenstergrößen pro Simulator. Der Test prüft die Maße sowie helle und dunkle Bildbereiche. Die Sichtprüfung zeigte einspaltige Details auf den schmalen Ansichten (375 × 667 und 430 × 932 Punkte) und ein Poster neben dem Text auf den breiten Ansichten (768 × 1024 und 1194 × 834 Punkte). Ohne persönlichen TMDB-Zugang erscheinen das Kairos-Logo als Platzhalter und ein Einrichtungshinweis. Die Aufnahmen erlauben keinen vollständigen Vergleich der Startseite mit Android.

## Swift Playground auf dem iPad

Der [separate iPad-Build](https://github.com/Maximilianus1110/Kairos/actions/runs/50414259515) hat das Projekt aus `8d5df2f` verpackt, das ZIP erneut entpackt und mit Xcode für ein generisches iOS-Gerät erfolgreich kompiliert. Alle 29 Archiveinträge aus dem [Download](https://github.com/Maximilianus1110/Kairos/actions/runs/50414259515/artifacts/17277439363) stimmen inhaltlich mit dem lokalen Paket überein. Die SHA-256-Prüfsumme der inneren Datei `Kairos-iPad.zip` ist `507488fa57d08deed1b5959431ed31ed1e79004be72eebbe62b2fa728bf49553`.

Die Playground-Variante verwendet die gemeinsamen SwiftUI-Ansichten. Das Projekt läuft in der Vorschau, verwendet vereinfachte Swift-Regeln für die Titelsuche und behält TMDB- und Trakt-Zugangsdaten nur im Arbeitsspeicher. Google Cast, Kairos TV und die Bild-in-Bild-Schaltfläche sind ausgeblendet. Der Import und der Start in Swift Playground auf einem physischen iPad sind noch zu prüfen.

## Gemeinsame Logik und Android

| Prüfung | Ergebnis |
| --- | --- |
| Gemeinsame Kotlin-Tests im iOS-Projekt | 25 bestanden |
| Engine auf der JVM | 26 bestanden |
| Gemeinsames Desktop-Target | 28 bestanden |
| Android Mobile | 3 bestanden |
| Debug-APKs für Mobile und TV | Beide erfolgreich gebaut |

Die 82 Testausführungen umfassen auch dieselben Regeln auf verschiedenen Targets. Darunter sind Titelabgleich, Reihenfolge der Quellen, Verlauf, Wiedergabefortschritt und die Auswahl der nächsten Folge. Die gemeinsamen Tests im iOS-Projekt laufen auf der JVM. Die Schnittstelle zwischen Swift und Kotlin wird zusätzlich auf den iOS-Simulatoren geprüft.

## Stichproben mit echten Daten

- Die Netzkino-Suche lieferte 20 Ergebnisse für „Liebe“. Der Server antwortete für den Film „Liebe im Schatten des Drachen“ auf eine Anforderung der ersten 32 Bytes mit HTTP 206 und dem Typ `video/mp4`.
- Die Suche in der Prelinger-Sammlung von Internet Archive lieferte zehn Treffer für „Safety“. Für „Your Safety First“ wurden die Lizenzangabe und ein öffentlicher MP4-Eintrag geprüft. Die Abfrage der ersten 32 Bytes lieferte ebenfalls HTTP 206 und `video/mp4`.

Diese Stichproben liefen aus der Entwicklungsumgebung. Sie bestätigen die Erreichbarkeit zum Prüfzeitpunkt. Für die übrigen Anbieter gibt es keinen Live-Nachweis. Änderungen der Anbieter, Sitzungen, Geobeschränkungen, Nutzungsrechte sowie das jeweilige Medienformat können einzelne Quellen unbrauchbar machen.

## Noch auf echten Geräten zu prüfen

1. IPA unter Windows auf beiden Geräten mit Sideloadly signieren. Die App starten und nach der ersten Erneuerung die lokalen Daten kontrollieren.
2. Eigenen TMDB-Token einrichten. Startseite, Suche, Detailseiten und Listen mit realem Artwork auf dem iPhone und im Hochformat, Querformat und geteilten Fenster auf dem iPad prüfen.
3. Film und Serie aus verfügbaren Quellen abspielen, Tonspuren und Untertitel wechseln, Bild-in-Bild starten und wiederherstellen. Eine fehlerhafte Quelle wechseln und die Zeitposition kontrollieren. Die nächste Folge automatisch starten und den Countdown abbrechen.
4. Mit einem eigenen Trakt-Konto auf einem Gerät pausieren und auf dem anderen fortsetzen. Änderungen der Merkliste in beide Richtungen prüfen.
5. Mit kompatiblen Empfängern AirPlay, Chromecast und Kairos TV im WLAN ausprobieren. QR-Einrichtung und Übertragung der ausgewählten Einstellungen bestätigen.
6. Bei Bedarf Anbieteranmeldung und manuelle Browserbestätigung testen. Im Profil die Sitzung wieder entfernen.

## Unterschiede zu Android

- Der iOS-Player verwendet AVPlayer. Unterstützt werden vor allem HLS und MP4 mit kompatiblen Codecs. Für WebM, DASH und einzelne spezialisierte Hoster gibt es keine vollständige Gleichwertigkeit mit dem Android-Player.
- Der Nachtmodus begrenzt die Player-Lautstärke. Android kann zusätzlich den Dynamikumfang komprimieren.
- Anbieteranmeldungen nutzen die jeweilige Website und ihre Sitzung. Kairos speichert keine Anbieterpasswörter für die TV-Übertragung. TMDB und Trakt können auf Wunsch über das lokale TV-Setup übertragen werden.
- iOS kann eigene Netzwerkrichtlinien anwenden. Das DNS-Menü wählt einen Rückfallresolver für verschlüsselte Namensauflösung. Bei Chromecast muss der lokale Medienserver auf dem iPhone oder iPad erreichbar bleiben.
- Für Versionsupdates eine neue IPA installieren. Sideloadly übernimmt die Signierung. Die [Windows-Anleitung](ios.md) beschreibt beide Schritte.

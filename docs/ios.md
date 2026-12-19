# Kairos auf iPhone und iPad

## Welche Version passt zu deinem Gerät?

| Gerät | Was du brauchst | Ergebnis |
| --- | --- | --- |
| iPad ohne Computer | Kostenlose App Swift Playground, Internet und ein kompatibles iPad | Kairos in der App-Vorschau starten |
| iPhone oder iPad mit Windows-PC | Kostenloser Apple-Account, Sideloadly und USB-Datenkabel | Eigenständige App auf dem Home-Bildschirm |

Die IPA aus GitHub ist unsigniert. Du kannst sie in „Dateien“ speichern, aber durch Antippen lässt sie sich auf keinem der beiden Geräte installieren. Für das iPhone gibt es keine Swift-Playground-App und derzeit keinen Kairos-Download über TestFlight oder den App Store.

## Nur mit dem iPad starten

1. Installiere [Swift Playground von Apple](https://apps.apple.com/de/app/id908519492). Das Projekt setzt iPadOS 17 voraus. Die aktuelle Version von Swift Playground kann ein neueres iPadOS erfordern.
2. Wenn du bereits **Kairos-iPad.zip** hast, gehe zu Schritt 3. Alternativ melde dich in Safari bei GitHub an, öffne den [letzten erfolgreichen iPad-Build](https://github.com/Maximilianus1110/Kairos/actions/workflows/ipad-playground.yml?query=branch%3Afeature%2Fios-ipados+is%3Asuccess) und lade unter **Artifacts** das Paket **Kairos-iPad** herunter.
3. Öffne **Dateien → Downloads**. Tippe auf das ZIP-Archiv, um es zu entpacken. GitHub verpackt den Download noch einmal. Falls du darin eine weitere **Kairos-iPad.zip** siehst, entpacke auch diese. Du brauchst das Projekt **Kairos.swiftpm**.
4. Öffne **Kairos.swiftpm** in Swift Playground. Falls es in „Dateien“ als Ordner erscheint, öffne Swift Playground und wähle es über **Durchsuchen** aus. Lasse die App beim ersten Start das Paket SwiftSoup von GitHub laden. Tippe anschließend oben auf **▶︎**.
5. Kopiere in Safari deinen [TMDB API Read Access Token (v4)](https://www.themoviedb.org/settings/api). Füge ihn in das Eingabefeld der laufenden App ein und tippe auf **Verbinden**. Gib Anmeldedaten nur in der Oberfläche von Kairos ein. Halte den Quelltext frei von Zugangsdaten.

Starte Kairos künftig aus Swift Playground. Beim Beenden der Vorschau gehen die im Arbeitsspeicher gehaltenen TMDB- und Trakt-Zugangsdaten verloren. Diese Version hat eine vereinfachte Titelsuche und Quellensortierung. Chromecast, Kairos TV und die Bild-in-Bild-Schaltfläche sind nur in der vollständigen App enthalten. Der [Prüfbericht](ios-tests.md) nennt die getesteten Funktionen und die offenen Gerätetests.

## Eigenständige App mit Windows

Mit einem Windows-PC und einem kostenlosen Apple-Account kannst du dieselbe IPA auf beiden Geräten installieren. Plane für die erste Einrichtung ein USB-Datenkabel ein. Danach kann Sideloadly die Signierung im WLAN erneuern. Ein Mac oder ein kostenpflichtiger Entwickleraccount ist dafür nicht erforderlich.

### 1. Kairos herunterladen

1. Melde dich auf dem PC bei GitHub an und öffne die [Kairos-iOS-Builds für diesen Branch](https://github.com/Maximilianus1110/Kairos/actions/workflows/ios.yml?query=branch%3Afeature%2Fios-ipados+is%3Asuccess).
2. Öffne den neuesten erfolgreichen Lauf mit dem grünen Häkchen. Scrolle zu **Artifacts** und klicke auf **Kairos-iOS**. Wenn ein älterer Lauf keinen Download enthält, wähle einen neueren Lauf. GitHub löscht Artefakte nach Ablauf der Aufbewahrungsfrist.
3. Entpacke die heruntergeladene ZIP-Datei einmal. Hebe **Kairos-iOS.ipa** auf. Die IPA bleibt gepackt und wird im nächsten Schritt auf deinem PC signiert.

### 2. Windows vorbereiten

- Prüfe auf beiden Geräten unter **Einstellungen → Allgemein → Info** die Systemversion. Erforderlich sind iOS oder iPadOS 17 oder neuer.
- Lade [Sideloadly](https://sideloadly.io/) von der offiziellen Website. Beachte dort die Hinweise für Windows zu den Apple-Treibern, iTunes und iCloud. Der Anbieter empfiehlt die dort verlinkten Windows-Webversionen. Installiere bei Bedarf auch Bonjour für WLAN.
- Das Programm eines Drittanbieters benötigt Zugriff auf deinen Apple-Account zum Signieren. Prüfe die Herkunft des Installers. Du kannst einen separaten kostenlosen Apple-Account verwenden. Gib Passwort und Bestätigungscode ausschließlich lokal für die Anmeldung ein. Kairos, GitHub und der Build-Workflow benötigen diese Daten nicht.

### 3. Zuerst das iPad, dann das iPhone installieren

1. Schließe das entsperrte iPad über USB an. Tippe auf **Diesem Computer vertrauen** und bestätige mit dem Gerätecode.
2. Öffne Sideloadly, wähle das iPad unter **iDevice** und ziehe die Datei **Kairos-iOS.ipa** in das IPA-Feld. Verwende die normale Apple-ID-Signierung.
3. Gib deinen Apple-Account ein, aktiviere die automatische Erneuerung und klicke auf **Start**. Folge den Anmeldehinweisen einschließlich Zwei-Faktor-Bestätigung. Warte, bis Sideloadly die Installation als abgeschlossen meldet.
4. Öffne auf dem iPad bei Bedarf **Einstellungen → Datenschutz & Sicherheit → Entwicklermodus**. Aktiviere ihn, starte das Gerät neu und bestätige die Aktivierung. Die Option erscheint unter Umständen erst nach dem ersten Installationsversuch.
5. Erscheint „Nicht vertrauenswürdiger Entwickler“, öffne **Einstellungen → Allgemein → VPN und Geräteverwaltung → Entwickler-App**. Wähle deinen eigenen Account und bestätige das Vertrauen bei bestehender Internetverbindung.
6. Öffne Kairos auf dem Home-Bildschirm. Wiederhole die Schritte für das iPhone mit derselben IPA und demselben Apple-Account.

### 4. Kairos einrichten

- Melde dich in Safari bei [TMDB](https://www.themoviedb.org/settings/api) an. Kopiere deinen persönlichen **API Read Access Token (v4)** in Kairos und tippe auf **Verbinden**. Das ist der Zugang zum Filmkatalog. Die tatsächliche Wiedergabe hängt von den aktivierten Anbietern, verfügbaren Inhalten und dem unterstützten Format ab.
- Für gemeinsamen Fortschritt öffne auf beiden Geräten **Profil → Trakt**. Verwende deine [Trakt-Client-ID und gegebenenfalls das Client-Secret](https://trakt.tv/oauth/applications), fordere jeweils einen Gerätecode an und bestätige ihn mit demselben Trakt-Konto. Ohne Trakt bleiben Merkliste und Fortschritt lokal.
- Im Profil kannst du Anbieter deaktivieren oder dich über die jeweilige Anbieterseite anmelden. Tippe nach erfolgreicher Anmeldung auf **Fertig**. Verwende nur Inhalte, für die du die Wiedergaberechte hast.
- Erlaube den Zugriff aufs lokale Netzwerk, wenn du Kairos TV oder Google Cast nutzt. Erlaube die Kamera für die QR-Einrichtung oder gib die TV-Adresse manuell ein. Bestätige sensible Übertragungen ausschließlich im eigenen vertrauenswürdigen WLAN. Die vorhandene Kairos-TV-Schnittstelle arbeitet über lokales HTTP.

### 5. Alle sieben Tage automatisch verlängern

[Apple begrenzt die kostenlose Signierung](https://developer.apple.com/support/compare-memberships/) auf sieben Tage. Zur Verlängerung muss Sideloadly die App auf **jedem Gerät** erneut signieren.

1. Wähle bei angeschlossenem Gerät in iTunes die Geräteübersicht. Aktiviere **Mit diesem Gerät über WLAN synchronisieren** und klicke auf **Anwenden**. Wiederhole das für das zweite Gerät.
2. Ziehe das Kabel ab. Prüfe, dass Sideloadly das Gerät weiterhin im gleichen WLAN erkennt. Prüfe im Hintergrundprogramm von Sideloadly, dass Kairos für beide Geräte zur automatischen Erneuerung vorgesehen ist.
3. Lass den PC mit laufendem Sideloadly-Hintergrunddienst rechtzeitig vor Ablauf jeder Woche eingeschaltet und mit dem gleichen Netzwerk wie beide Geräte verbunden. Prüfe vor dem ersten Ablauf, ob die Erneuerung tatsächlich stattgefunden hat.

**Falls Kairos abgelaufen ist**, schließe das Gerät per USB an und installiere die IPA mit demselben Account und derselben App-ID erneut über die vorhandene App. Lass Kairos installiert, damit die lokalen Daten möglichst erhalten bleiben. Verwende dasselbe Verfahren für eine neuere IPA. Eine automatische Signaturverlängerung lädt keine neue Kairos-Version herunter.

## Fehler beheben

| Problem | Lösung |
|---|---|
| Das Gerät fehlt in Sideloadly | Datenkabel, entsperrtes Gerät, Vertrauensabfrage und Erkennung in iTunes prüfen. Bei WLAN-Problemen zuerst per USB erneuern. |
| Apple meldet ein Limit | Ein kostenloses Team erlaubt bis zu drei Geräte, drei Apps pro Gerät und zehn App-IDs innerhalb der jeweiligen Gültigkeitsfrist. Keine ständig wechselnden App-IDs erzeugen. |
| Die App öffnet sich nicht | Entwicklermodus, Vertrauen und Ablaufdatum prüfen. Bei abgelaufener Signatur Schritt 3 wiederholen. |
| Der Katalog bleibt leer | Unter **Profil** den TMDB-Token erneut prüfen. Netzwerk und DNS-Einstellung kontrollieren. |
| Ein Video startet nicht | Unter **Quellen** die Anbietermeldungen prüfen und eine andere HLS- oder MP4-Quelle auswählen. Manche Anbieter erfordern eine manuelle Browserbestätigung. |
| Kein TV wird gefunden | TV-App öffnen, Berechtigung für das lokale Netzwerk prüfen und beide Geräte ins gleiche WLAN bringen. Für Google Cast den Kairos-Player während der Übertragung geöffnet lassen. |

## Zum selbst Bauen auf einem Apple-Silicon-Mac

Benötigt werden Xcode 26 mit iPhone- und iPad-Simulatoren, JDK 21 und XcodeGen. Führe im Repository aus

```sh
./gradlew -p ios/core jvmTest linkDebugFrameworkIosSimulatorArm64 linkDebugFrameworkIosArm64
cd ios
bash build.sh
```

XcodeGen erzeugt das Xcode-Projekt aus [project.yml](../ios/project.yml). Der Build lädt SwiftSoup und das Google Cast SDK per Swift Package Manager. Das Skript erstellt die unsignierte Geräte-App, prüft das IPA-Archiv und startet die Simulator-Tests auf beiden Gerätefamilien. Der [Workflow](../.github/workflows/ios.yml) lädt die IPA nach der Archivprüfung hoch. Verwende für die Installation die grün markierten Läufe, bei denen auch beide Simulatorprüfungen erfolgreich waren.

Das Swift-Playground-Projekt lässt sich unabhängig davon mit `bash ios/Playground/package.sh` als `ios/build/Kairos-iPad.zip` erzeugen. Der [iPad-Workflow](../.github/workflows/ipad-playground.yml) entpackt und kompiliert es separat.

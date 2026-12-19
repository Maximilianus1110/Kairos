# Kairos

Kairos ist eine private Film- und Serien-App für Android Mobile, Android TV, iPhone und iPad. Die Apps laden Kataloge, Suche und Folgeninformationen aus TMDB. Beim Abspielen suchen sie auf dem Gerät nach Medienquellen bei den aktivierten Anbietern. Android nutzt Media3 für die Wiedergabe, iOS und iPadOS nutzen AVPlayer.

## iPhone und iPad

Die native iOS-App läuft ab iOS und iPadOS 17. Auf einem kompatiblen iPad kannst du Kairos ohne Computer in Swift Playground ausprobieren. Mit Windows kannst du die IPA über Sideloadly installieren und die kostenlose Signatur per WLAN verlängern.

**[Download und Anleitung für iPad und iPhone](docs/ios.md)** · [Prüfbericht](docs/ios-tests.md) · [iOS-Builds](https://github.com/Maximilianus1110/Kairos/actions/workflows/ios.yml?query=branch%3Afeature%2Fios-ipados+is%3Asuccess)

## Installation auf Android TV / Google TV

Kairos TV setzt **Android TV oder Google TV ab Android 7.0 (API 24)** voraus. Die aktuelle APK ist direkt über GitHub abrufbar:

| Kanal | Direkter APK-Download |
| --- | --- |
| **Stabil (`main`)** | https://github.com/Maximilianus1110/Kairos/raw/dev-apks/channels/main/Kairos-TV.apk |
| **Entwicklung (`dev`)** | https://github.com/Maximilianus1110/Kairos/raw/dev-apks/channels/dev/Kairos-TV.apk |

Alternativ sind alle Release-Builds auch auf der [Releases-Seite](https://github.com/Maximilianus1110/Kairos/releases) verlinkt.

### Methode 1: Mit „Downloader“ direkt auf dem TV (empfohlen)

1. Installiere **Downloader by AFTVnews** aus dem Google Play Store auf deinem TV.
2. Erlaube **Downloader** die Installation unbekannter Apps:
   - Öffne auf dem TV **Einstellungen → Apps → Spezieller App-Zugriff → Unbekannte Apps installieren** und aktiviere **Downloader**.
   - *Hinweis:* Falls der Menüpunkt fehlt, aktiviere zuerst die Entwickleroptionen unter **Einstellungen → System → Info** (7-mal auf **Android TV-OS-Build** drücken).
3. Öffne **Downloader**, gib im Adressfeld die direkte APK-URL für den gewünschten Kanal ein (z. B. `https://github.com/Maximilianus1110/Kairos/raw/dev-apks/channels/main/Kairos-TV.apk`) oder rufe `https://github.com/Maximilianus1110/Kairos/releases` im integrierten Browser auf, und wähle **Go**.
4. Nach dem Download öffnet sich der Android-Installer – bestätige mit **Installieren**.
5. Optional kannst du die heruntergeladene APK anschließend in **Downloader** wieder löschen.

### Methode 2: Per Smartphone mit „Send Files to TV“ oder „LocalSend“

1. Lade die `Kairos-TV.apk` über einen der obigen Links auf dein Smartphone herunter.
2. Installiere **Send Files to TV** (oder **LocalSend**) auf Smartphone und TV. Beide Geräte müssen sich im selben WLAN befinden.
3. Wähle auf dem TV **Receive**, auf dem Smartphone **Send** und übertrage die `Kairos-TV.apk`.
4. Öffne auf dem TV einen Dateimanager (z. B. **File Manager+**, **Cx Datei Explorer** oder **FX File Explorer**), wechsle in den Ordner `Download` und starte die `Kairos-TV.apk`.
5. Erlaube dem verwendeten Dateimanager bei Nachfrage unter **Unbekannte Apps installieren** die Installation und bestätige mit **Installieren**.

### Methode 3: Per USB-Stick

1. Kopiere die heruntergeladene `Kairos-TV.apk` am PC auf einen USB-Stick (FAT32 oder exFAT) und stecke ihn an den TV an.
2. Öffne die Datei auf dem TV mit einem Dateimanager, erlaube dem Dateimanager ggf. **Unbekannte Apps installieren** und installiere die App.

### Methode 4: Per ADB vom PC

1. Aktiviere auf dem TV die **Entwickleroptionen** sowie **USB-/Netzwerk-Debugging** und lies unter **Einstellungen → Netzwerk & Internet** die IP-Adresse des TVs ab.
2. Verbinde dich vom PC mit `adb` und installiere die heruntergeladene APK:

```sh
adb connect <TV-IP>:5555
adb install -r Kairos-TV.apk
```

*Hinweis:* Bei einem Wechsel zwischen unterschiedlich signierten Builds (z. B. lokaler Debug-Build und Release-APK) muss die vorherige Installation zuerst deinstalliert werden.

### Erste Einrichtung und Updates

Beim ersten Start richtest du deinen TMDB-Token direkt per Fernbedienung oder bequem per Smartphone über den [QR-Code im lokalen WLAN](docs/tv.md#einrichtung-mit-fernbedienung-oder-qr-code) ein. Spätere Aktualisierungen lassen sich direkt in der App unter **Einstellungen → Updates & Info** laden ([Releases und In-App-Updates](docs/updates.md)).

## Handbuch

Die Kapitel beschreiben den Code von `dev` und verlinken auf die jeweiligen Implementierungen. Der letzte ausgewertete Anwendungsstand ist `fafe028`.

| Kapitel | Inhalt |
| --- | --- |
| [Architektur](docs/architektur.md) | Module, Abhängigkeiten, Datenfluss und Einstiegspunkte im Code |
| [Android Mobile](docs/mobile.md) | Einrichtung, Navigation, Startseite, Entdecken, Details und Profil |
| [Android TV](docs/tv.md) | Einrichtung per Fernbedienung oder QR-Code, Ansichten, Fokus und Einstellungen |
| [Wiedergabe](docs/wiedergabe.md) | Quellenwahl, Fortsetzen, Wechsel zur nächsten Folge, Fehlerbehandlung und Bedienung |
| [Streaming-Engine und Anbieter](docs/streaming.md) | Unterstützte Medientypen, Titelabgleich, Hoster-Auflösung, Domains und Diagnose |
| [Katalog, Bibliothek und Trakt](docs/katalog-bibliothek.md) | TMDB, Speicherorte, Fortschrittsregeln, Weiterschauen und Synchronisierung |
| [Netzwerk und Cast](docs/netzwerk-cast.md) | DNS, Netzwerkgrenzen und die beiden Wege vom Handy zum TV |
| [Releases und In-App-Updates](docs/updates.md) | GitHub Actions, Versionscodes, Signaturen, Updateprüfung und Installation |
| [Entwicklung und Tests](docs/entwicklung.md) | Lokal bauen und installieren, Testabdeckung und manuelle Prüfungen |

## Lokal starten

Mit JDK 21, Android SDK 35 und gesetztem `ANDROID_HOME` lassen sich beide Debug-APKs bauen.

```sh
./gradlew :mobile:assembleDebug :tv:assembleDebug
```

[Installation, Startbefehle und Tests](docs/entwicklung.md) · [TMDB-Einrichtung](docs/katalog-bibliothek.md#tmdb-zugang)

# Kairos

Kairos ist eine private Film- und Serien-App für Android Mobile und Android TV bzw. Google TV. Beide Apps laden Kataloge, Suche und Folgeninformationen aus TMDB. Beim Abspielen suchen sie auf dem Gerät nach Medienquellen bei den aktivierten Anbietern. Media3 übernimmt die Wiedergabe der gefundenen URLs.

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

## Lizenz und Herkunft

Kairos steht unter [GPLv3](LICENSE). Das TV-Layout und die Fokuswege orientieren sich an Arctic Fuse 2 von jurialmunkey und dem Kodi-Setup bei Commit `b62d340`. Hinweise zu Figtree und Font Awesome Free stehen in [`third-party/`](third-party/). `VersionUtils.kt` stammt aus NuvioMedia/NuvioTV, Commit `a883c2a972786347bc8a6b7a0b035e1fee4b2367`. Der Netzkino-Adapter basiert auf `plugin.video.xstream/sites/netzkino.py` (GPLv3). Der eingebundene Engine-Stand ist in [`engine/UPSTREAM_COMMIT`](engine/UPSTREAM_COMMIT) vermerkt.

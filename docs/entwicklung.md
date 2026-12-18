# Entwicklung und Tests

[Zum Handbuch](../README.md#handbuch) · [Architektur](architektur.md) · [Releases und In-App-Updates](updates.md)

## Umgebung und lokaler Build

Der GitHub-Workflow verwendet **JDK 21**. Die Android-Module sind mit **SDK 35** konfiguriert und unterstützen Android ab **API 24**. Kotlin und Java zielen in den Android-Modulen auf JVM 17. Führe die Befehle mit dem eingecheckten Gradle-Wrapper aus dem Repository-Hauptverzeichnis aus. Für Android setze `ANDROID_HOME` auf das SDK-Verzeichnis oder hinterlege `sdk.dir` in `local.properties`. Für die Installation auf einem Gerät oder Emulator brauchst du `adb` aus den Platform Tools.

```sh
./gradlew :mobile:assembleDebug :tv:assembleDebug
```

| App | Paketname | Ausgabe |
| --- | --- | --- |
| Mobile | `de.kairos.mobile` | `mobile/build/outputs/apk/debug/mobile-debug.apk` |
| TV | `de.kairos.tv` | `tv/build/outputs/apk/debug/tv-debug.apk` |

```sh
adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
adb shell am start -n de.kairos.mobile/.MainActivity

adb install -r tv/build/outputs/apk/debug/tv-debug.apk
adb shell am start -n de.kairos.tv/.MainActivity
```

Bei mehreren angeschlossenen Geräten lässt sich das Ziel mit `adb -s <seriennummer>` wählen. Eine bestehende Installation lässt sich nur ersetzen, wenn Paket und Signatur zusammenpassen und der Versionscode die Installation erlaubt.

Optional kann `KAIROS_TMDB_TOKEN` für lokale Builds in `local.properties` oder als Umgebungsvariable gesetzt werden. Der Gradle-Build liest zuerst die Datei und verwendet die Umgebungsvariable, wenn der Eintrag fehlt. Der Wert wird in die APK eingebettet. Für das normale Einrichten auf einem Gerät speichert die App den eingegebenen Token im privaten App-Speicher. [Mobile-Gradle](../mobile/build.gradle.kts) · [TV-Gradle](../tv/build.gradle.kts) · [TMDB-Einrichtung](katalog-bibliothek.md#tmdb-zugang)

## Automatische Prüfungen

Diese drei Testaufgaben laufen auch vor dem Release-Build in GitHub Actions.

```sh
./gradlew :kairos-engine:jvmTest :shared:desktopTest :mobile:testDebugUnitTest
```

Die Engine ist zugleich ein eigenständiger Build. Nach `cd engine` lässt sie sich mit `./gradlew jvmTest` testen.

| Suite | Abgedeckte Codepfade |
| --- | --- |
| [Engine JVM](../engine/src/jvmTest/kotlin/) · [Engine Common](../engine/src/commonTest/kotlin/) | Parallelität und Teilfehler von Anbietern, direkte Netzkino- und Archive-Auflösung, Filme und Folgen aus HTML- und JSON-Testdaten, Player-Antworten und DoH-Parsing |
| [Shared Desktop](../shared/src/desktopTest/kotlin/) · [Shared Common](../shared/src/commonTest/kotlin/) | Anbieterfilter und Titel-/Folgenabgleich mit simulierten Anbietern, TMDB- und TheIntroDB-Parsing, Quellensortierung, Fortschritt, Weiterschauen mit Folgennachfolge und Genre-Filter, APK-Identität, Player-Hilfsregeln und QR-Erzeugung |
| [Mobile](../mobile/src/test/kotlin/de/kairos/mobile/KairosRoutesTest.kt) | Vier Haupttabs und eindeutige Routen, Aufbau der Detailroute sowie Formatierung und Standardwerte für Tempo und Startseite |

Die Unit-Tests verwenden lokale oder simulierte Daten. Der Android-Build prüft zusätzlich Kompilierung und Zusammenstellung der APK. Gerätebedienung, verbundene Dienste und die tatsächliche Stream-Wiedergabe brauchen jeweils eigene Laufzeitprüfungen.

## Manuelle Prüfung nach betroffenem Ablauf

Wähle für eine Anbieterprüfung einen Titel, der beim jeweiligen Anbieter vorhanden und zum Testzeitpunkt für dich abspielbar ist. Für duale Adapter sind Film und Serienfolge unterschiedliche Prüfpfade. Die Statuswerte sollten je Anbieter und Prüffall bis zum letzten erreichten Schritt festgehalten werden.

| Bereich | Prüffall und getrennt zu beobachtende Ergebnisse |
| --- | --- |
| **Film-Adapter** | Bei einem Film-Adapter wie HDFilme, Kellerkino oder Movie2k einen vorhandenen Film wählen. Suche, Titelabgleich, Quellauflösung und Wiedergabestart separat beobachten. |
| **Serien-Adapter** | Bei Serienstream, AniWorld oder AnimeToast eine konkrete bekannte Staffel und Folge prüfen. Suchtreffer, Staffel, Folgennummer, Medienquelle und Start separat prüfen. |
| **Gemischte Adapter** | Bei Filmpalast, Streamcloud, Moflix oder Netzkino jeweils einen Film und eine Folge verwenden. Die jeweiligen Medienpfade verwenden teilweise unterschiedliche Endpunkte oder Parser. |
| **Bibliothek und Autoplay** | Eine Folge starten und ihren Fortschritt im Verlauf und in Weiterschauen prüfen. Nach dem Sehen den Nachfolgeeintrag auch am Staffelwechsel prüfen. Den Autoplay-Countdown bis zur nächsten Folge derselben Staffel und die Typ- oder Genre-Filter für Weiterschauen separat prüfen. |
| **TV-D-Pad und Cast** | Vom Regal in die Details und zurück navigieren. Im Player OK, Zeitleiste und Zurück prüfen. Für Cast den Pfad zur Kairos-TV-App und den Pfad zum Google-Cast-Empfänger separat überprüfen. |
| **In-App-Updates** | In Mobile und TV den gewünschten Kanal wählen und die Manifest-Prüfung prüfen. Ein erfolgreicher Download, die Übergabe an den Paketinstaller und die durch Android abgeschlossene Installation sind eigene Ergebnisse. |

[Welche Anbieter welchen Medientyp implementieren](streaming.md#registrierte-anbieter-in-dev) · [Quellendiagnose](streaming.md#was-die-quellenmeldung-bedeutet)

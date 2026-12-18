# Releases und In-App-Updates

[Zum Handbuch](../README.md#handbuch) · [Lokale Builds](entwicklung.md)

## Update in der App

- **Mobile:** Im **Profil → App-Updates (GitHub Actions)**.
- **TV:** Unter **Einstellungen → Updates & Info**.

Beide Apps benötigen für das private Repository `Maximilianus1110/Kairos` ein Fine-grained Personal Access Token mit **Contents → Read-only**. Die App speichert es mit einem Schlüssel aus dem Android Keystore. Die Auswahl ist anfangs `main`. Beide Apps kennen auch `dev` und können mit dem Token weitere Kanäle aus dem Verzeichnis `channels/` auf Branch `dev-apks` abrufen. Mobile zeigt die ersten vier Einträge der Kanalliste, TV zeigt sämtliche zurückgegebenen Kanäle. Der ausgewählte Kanal wird lokal gespeichert. Die eigentliche Updateprüfung startet bei der Aktion im Menü. [Mobile-Profil](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/profile/ProfileScreen.kt) · [TV-Einstellungen](../tv/src/main/kotlin/de/kairos/tv/TvPreferences.kt) · [Gemeinsamer Updater](../shared/src/androidMain/kotlin/de/kairos/tv/GitHubUpdater.kt)

## Prüfung und Installation

1. Der Updater normalisiert den Kanalnamen und liest sein Manifest über die GitHub Contents API auf `dev-apks`. Für Mobile ist das `channels/<kanal>/mobile.json`, für TV `channels/<kanal>/tv.json`. Er verwendet die im Manifest angegebene APK-Adresse und Dateigröße.
2. Ein Kanal-Build kommt nur dann zum Download, wenn sein `versionCode` höher ist als der installierte. Für TV auf `main` gibt es bei fehlendem verwertbarem Manifest einen weiteren Pfad über den neuesten GitHub-Release mit Tag `vX.Y.Z` und APK unter `vX.Y.Z/Kairos.apk` auf `dev-apks`.
3. Der Download schreibt eine temporäre Datei unter `cacheDir/updates`. Die gelesene Größe muss genau der erwarteten Größe entsprechen und liegt bei höchstens 150.000.000 Bytes.
4. Android liest die Identität der APK. Paketname und Signaturen müssen zur installierten App passen. Die Signaturliste darf nicht leer sein. Bei Kanal-Updates muss der Versionscode exakt dem Manifest entsprechen und größer als der installierte Code sein. Der TV-Release-Pfad prüft zusätzlich den Versionsnamen gegen den Tag.
5. Die App öffnet den Paketinstaller über ihren `FileProvider`. Falls Android ab API 26 die Installation durch Kairos noch nicht erlaubt, öffnet die App stattdessen die entsprechende Systemeinstellung. Danach ist die Updateprüfung erneut auszuführen. Die Installation bestätigt der Nutzer im Android-Installer.

[Download und Installationsübergabe](../shared/src/androidMain/kotlin/de/kairos/tv/GitHubUpdater.kt) · [APK-Identität](../shared/src/commonMain/kotlin/de/kairos/tv/Release.kt)

## GitHub Actions

Der Workflow **Build & Publish Kairos APKs** startet bei Pushes auf `main` und `dev` sowie über den manuellen Workflow-Aufruf. Änderungen, die ausschließlich die ausgeschlossenen Pfade `**.md` oder `third-party/**` betreffen, lösen bei Push keinen Build aus. Auf demselben Branch kann ein neuer Lauf den vorherigen Lauf abbrechen.

| Schritt | Ergebnis |
| --- | --- |
| Test und Build | GitHub Actions richtet JDK 21 ein, führt die Engine-, Shared- und Mobile-Unit-Tests aus und baut die beiden Release-APKs. |
| Versionierung | Beide Pakete verwenden im selben Lauf `10000 + GITHUB_RUN_NUMBER` als Versionscode. `main` nutzt den Versionsnamen aus dem jeweiligen Gradle-Modul. Andere Kanäle erhalten `<basis>-<kanal>.<laufnummer>`. |
| Signierung | Ist das CI-Keystore-Secret hinterlegt, verwendet der Build diesen Schlüssel. Sonst verwendet Gradle den Debug-Keystore des Runners. Für Aktualisierungen muss die Signatur zwischen installierter und neuer APK übereinstimmen. |
| Veröffentlichung | Auf `dev-apks` entstehen unter `channels/<kanal>/` je eine Datei `Kairos-TV.apk` und `Kairos-Mobile.apk` sowie die beiden Manifeste. Die GitHub-Workflow-Artefakte werden für 14 Tage gespeichert. |
| GitHub-Release | Für `main` wird zusätzlich der bisherige TV-APK-Pfad geschrieben. Ein Main-Push oder der dafür konfigurierte manuelle Lauf legt den Release-Eintrag an oder aktualisiert ihn. |

Die Manifeste enthalten unter anderem Kanal, App, Commit, Buildzeit, APK-Pfad, Größe und Versionsdaten. Für die Installationsprüfung sind vor allem `versionCode`, `apkPath` und `apkSize` entscheidend. Der Versionscode gilt auch beim Wechsel des gewählten Kanals. Ein Wechsel zu einem älteren Build ist über den Updater deshalb nicht möglich. [Workflow und Manifest-Erzeugung](../.github/workflows/build-apks.yml)

## Diagnose

| Meldung oder Beobachtung | Prüfung im Code |
| --- | --- |
| Aufforderung, einen GitHub-Lesetoken zu hinterlegen | Der Updater findet keinen lesbaren gespeicherten Token und öffnet die Eingabe. |
| Noch kein Build für den Branch vorhanden | Das entsprechende Manifest fehlt oder enthält für den Download unbrauchbare Felder. |
| Aktuell auf Branch | Der vorhandene Manifest-Code ist gleich oder kleiner als der installierte Versionscode. |
| Signatur oder Version passt nicht | Paket-ID, Signaturliste oder Versionsdaten der heruntergeladenen APK passen nicht zur erwarteten Aktualisierung. |
| Installation aus unbekannten Quellen erlauben | Download und Paketprüfung sind abgeschlossen. Android verlangt die Berechtigung vor der Übergabe an den Installer. |

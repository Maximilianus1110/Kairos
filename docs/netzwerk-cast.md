# Netzwerk und Cast

[Zum Handbuch](../README.md#handbuch) · [Provider und Fehlermeldungen](streaming.md) · [TV-Einrichtung](tv.md#einrichtung-mit-fernbedienung-oder-qr-code)

## Welche Anfragen den eingestellten DNS-Modus verwenden

| Client | Verwendung | DNS-Pfad |
| --- | --- | --- |
| Engine-`siteClient` | HTML-Anbieter, Player- und Embed-Seiten | Der in der App gewählte Resolver. Weiterleitungen im Seitenabruf werden einzeln verarbeitet und geprüft. |
| Engine-`mediaClient` | Media3 auf Mobile und TV, Mobile-Offline-Downloads (`KairosDownloadHub`) sowie der Mobile-Relayserver für Google Cast | Der in der App gewählte Resolver. Der Medienclient erlaubt automatische Weiterleitungen. |
| Eigene HTTP-Clients | TMDB, TheIntroDB, Trakt, GitHub und der separate JSON-Zugriff für Netzkino und Internet Archive | Die jeweiligen `HttpURLConnection`-Aufrufe nutzen nicht den Engine-Resolver. |
| Lokales Netzwerk | QR-Einrichtung (inkl. `kairos://tv-setup`-Transfer aus Mobile) und direkte Cast-Übergabe | Lokale IP-Adressen (private IPv4-Validierung) und Android Network Service Discovery für die Kairos-Gerätesuche. |

Voreingestellt ist **Cloudflare DNS-over-HTTPS**. Unter den Netzwerkeinstellungen stehen außerdem Google, Quad9 und System-DNS zur Wahl. Im DoH-Modus fragt der Resolver den gewählten Dienst an. Bei einer leeren oder fehlgeschlagenen Antwort folgen Google und Quad9, soweit noch nicht versucht, und am Ende System-DNS. Erfolgreiche DoH-Antworten bleiben mit ihrer begrenzten Gültigkeit im Arbeitsspeicher. Ein Moduswechsel leert diesen Cache. [DNS und HTTP-Clients](../engine/src/jvmMain/kotlin/KairosDns.kt) · [JSON-Anfragen](../engine/src/jvmMain/kotlin/Providers.kt) · [Download-Hub](../mobile/src/main/kotlin/de/kairos/mobile/downloads/KairosDownloadHub.kt)

## Cast auf ein laufendes Kairos TV

1. Der TV-Empfänger startet mit der eingerichteten TV-Anwendung und meldet sich im lokalen Netz an. Ein Handy im selben Netz kann ihn im Cast-Dialog der Mobile-App als **Kairos TV** sehen.
2. Mobile überträgt den Titel, die aktuelle Position und die bereits aufgelösten Medienquellen samt HTTP-Headern über lokales HTTP. Die aktive Quelle steht an erster Stelle. Nach erfolgreicher Übergabe pausiert die lokale Wiedergabe.
3. Der TV erstellt eine eigene Media3-Sitzung und ruft die Medien selbst ab. Die Sitzung kann die mitgesendeten Quellen verwenden. Sie hat keine TMDB-Episodendaten für Intro oder automatische Folge. Fortschritt dieser TV-Sitzung wird von der lokalen Bibliothek und vom Trakt-Abgleich ausgenommen.

Die direkte Übergabe startet einen TV-Player. Die Fernsteuerung im Mobile-Cast-Dialog gehört zur Google-Cast-Sitzung. [Cast-Sender](../mobile/src/main/kotlin/de/kairos/mobile/cast/KairosCastManager.kt) · [TV-Empfänger](../tv/src/main/kotlin/de/kairos/tv/TvCastReceiverServer.kt) · [Sitzungsaufbau auf TV](../tv/src/main/kotlin/de/kairos/tv/MainActivity.kt)

## Cast über Google Cast

1. Die Mobile-App wählt eine verfügbare Google-Cast-Route und verbindet sich mit dem **Default Media Receiver**.
2. Für die aktive Quelle startet das Handy ein lokales Relay. Nur diese Quelle wird an Google Cast übergeben. Position, Titel und vorhandenes Artwork gehen als Medieninformationen mit.
3. Der Empfänger lädt das Medium über das Relay auf dem Handy. Das Handy leitet Quell-Header und Range-Anfragen weiter. HLS-Wiedergabelisten erhalten umgeschriebene Verweise, damit Segmente und weitere Playlists über dasselbe Gerät abrufbar bleiben.
4. Die Mobile-App fragt den Google-Cast-Wiedergabestand ab und unterstützt Wiedergabe, Pause, Spulen und Trennen über den Cast-Dialog.

Dieser Weg benötigt während der Wiedergabe ein erreichbares Handy mit funktionierendem Relay. Die Geräteübergabe und der eigentliche Start der Medienwiedergabe sind getrennte Schritte. [Google-Cast-Konfiguration](../mobile/src/main/kotlin/de/kairos/mobile/cast/KairosCastOptionsProvider.kt) · [Relay](../mobile/src/main/kotlin/de/kairos/mobile/cast/MobileCastProxyServer.kt) · [Cast-Dialog](../mobile/src/main/kotlin/de/kairos/mobile/ui/screens/player/MobileCastSheet.kt)

## Cast-Zustände prüfen

| Beobachtung | Relevanter Codepfad |
| --- | --- |
| Kein Kairos-TV-Ziel sichtbar | Die TV-App muss im eingerichteten Bereich laufen. Der Empfänger muss sich im selben lokalen Netz registrieren können und Mobile muss die Geräteankündigung empfangen. |
| Google-Cast-Ziel sichtbar, Relay meldet fehlendes WLAN | Der Manager sucht nach einer lokalen IPv4-Adresse. Ohne passende Adresse erstellt er keine Relay-URL für den Empfänger. |
| Übergabe gemeldet, auf TV startet das Video nicht | Bei direkter Übergabe ruft der TV die Quell-URL ab. Bei Google Cast kommen die Daten vom Relay. Der Status der Übergabe bestätigt den Quellenabruf und die Decodierung noch nicht. |

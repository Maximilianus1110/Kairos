# Kairos Engine

Die Engine ist eine Kotlin-Multiplatform-Bibliothek mit JVM-Target. Sie implementiert Anbietersuche, Episodenabruf und Stream-Auflösung. Das Projekt bindet sie als eigenen Gradle-Build `:kairos-engine` ein.

- [Registrierte Anbieter, unterstützte Medientypen und Resolver-Ablauf](../docs/streaming.md)
- [App-Integration und Datenmodelle](../docs/architektur.md)
- [Tests und lokale Installation](../docs/entwicklung.md)

Aus diesem Verzeichnis starten die Engine-Tests mit `./gradlew jvmTest`. Vom Hauptverzeichnis aus lautet der Aufruf `./gradlew :kairos-engine:jvmTest`.

[Engine-Lizenz](LICENSE) · [Upstream-Stand](UPSTREAM_COMMIT) · [Zum Handbuch](../README.md#handbuch)

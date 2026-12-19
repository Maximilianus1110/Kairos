package de.kairos.tv

data class PlaybackSource(
    val id: String,
    val label: String,
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<PlaybackSubtitle> = emptyList(),
)

data class PlaybackSubtitle(
    val url: String,
    val mimeType: String,
    val language: String? = null,
    val label: String? = null,
)

data class PlaybackEpisode(val id: String, val title: String, val active: Boolean)

/**
 * Art eines erkannten Wiedergabesegments (z. B. aus TheIntroDB v4).
 */
enum class PlaybackSegmentKind {
    RECAP,
    INTRO,
    CREDITS,
    PREVIEW,
}

/**
 * Status der Hintergrundvorbereitung (Pre-Resolution) für die nächste Episode.
 */
enum class PreloadStatus {
    IDLE,
    RESOLVING,
    READY,
    FAILED,
}

/**
 * Zeitsegment innerhalb eines Videos (z. B. Rückblick, Intro, Abspann oder Vorschau).
 * Bei offenen End-Segmenten wie TheIntroDB-v4-Abspännen kann [endMs] `null` sein
 * („läuft bis zum Ende der Wiedergabe“).
 */
data class PlaybackSegment(
    val label: String,
    val startMs: Long,
    val endMs: Long? = null,
    val kind: PlaybackSegmentKind = PlaybackSegmentKind.INTRO,
)

/**
 * Aufbereitete Darstellungsinformationen für die „Nächste Episode“-Einblendung (UpNext)
 * auf TV und Mobile.
 */
data class UpNextEpisodeInfo(
    val episodeCode: String,
    val title: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val stillUrl: String? = null,
    val isSeasonTransition: Boolean = false,
    val preloadStatus: PreloadStatus = PreloadStatus.IDLE,
)

enum class PlaybackEvent { START, PAUSE, PROGRESS, STOP }
data class PlaybackProgress(val positionMs: Long, val durationMs: Long)

/**
 * Liefert das aktuell aktive Überspringen-Segment (Rückblick, Intro oder begrenztes Vorschau-Segment).
 * Abspann-Segmente ([PlaybackSegmentKind.CREDITS]) werden hier bewusst nicht als generische
 * Skip-Pille geliefert, da sie über die UpNext-Einblendung behandelt werden.
 */
fun findActiveSegment(
    segments: List<PlaybackSegment>,
    positionMs: Long,
    durationMs: Long = 0L,
): PlaybackSegment? {
    // Adapted from findActiveSkipInterval in NuvioTV (GPLv3), a883c2a972786347bc8a6b7a0b035e1fee4b2367,
    // app/src/main/java/com/nuvio/tv/ui/screens/player/SkipIntroVisibilityRules.kt.
    return segments.find { segment ->
        if (segment.kind == PlaybackSegmentKind.CREDITS) return@find false
        val end = segment.endMs ?: return@find false
        segment.startMs >= 0L &&
            end > segment.startMs &&
            positionMs >= segment.startMs &&
            positionMs < end &&
            (durationMs <= 0L || end <= durationMs)
    }
}

/**
 * Bestimmt den plausiblen Startzeitpunkt eines erkannten Abspanns ([PlaybackSegmentKind.CREDITS]).
 * Bei bekannter Gesamtdauer [durationMs] muss der Abspann in den letzten 45 % des Videos
 * und mindestens 2 Sekunden vor dem Ende beginnen.
 */
fun resolveCreditsStartMs(
    segments: List<PlaybackSegment>,
    durationMs: Long,
): Long? {
    return segments
        .asSequence()
        .filter { it.kind == PlaybackSegmentKind.CREDITS && it.startMs > 0L }
        .sortedBy { it.startMs }
        .firstOrNull { segment ->
            durationMs <= 0L ||
                (segment.startMs >= (durationMs * 0.55).toLong() && segment.startMs < durationMs - 2_000L)
        }
        ?.startMs
}

/**
 * Berechnet den Auslösezeitpunkt (in Millisekunden) für die UpNext-Einblendung.
 * Bevorzugt einen erkannten Abspann ([resolveCreditsStartMs]); falls keiner vorliegt,
 * greift ab 5 Minuten Gesamtdauer ein dynamisches Outro-Fenster (6 % der Laufzeit,
 * begrenzt auf 25–60 Sekunden vor Ende). Für sehr kurze Clips (< 5 Min.) wird `null` geliefert.
 */
fun resolveUpNextTriggerMs(
    segments: List<PlaybackSegment>,
    durationMs: Long,
): Long? {
    resolveCreditsStartMs(segments, durationMs)?.let { return it }
    if (durationMs < 5L * 60_000L) return null
    val outroWindowMs = (durationMs * 0.06).toLong().coerceIn(25_000L, 60_000L)
    return (durationMs - outroWindowMs).coerceAtLeast(0L)
}

/**
 * Prüft, ob die Hintergrundvorbereitung (Pre-Resolution) für die nächste Episode starten sollte.
 * Aktiviert ab 70 % Fortschritt, spätestens 180 Sekunden vor Episodenende oder
 * 90 Sekunden vor dem berechneten UpNext-Auslöser [upNextTriggerMs].
 */
fun shouldStartNextEpisodePreload(
    positionMs: Long,
    durationMs: Long,
    upNextTriggerMs: Long?,
): Boolean {
    if (durationMs <= 0L || positionMs < 0L) return false
    if (positionMs >= (durationMs * 0.70).toLong()) return true
    if (durationMs - positionMs <= 180_000L) return true
    if (upNextTriggerMs != null && positionMs >= (upNextTriggerMs - 90_000L).coerceAtLeast(0L)) return true
    return false
}

fun nextPlaybackSource(sources: List<PlaybackSource>, failedIds: Set<String>): PlaybackSource? =
    sources.firstOrNull { it.id !in failedIds }

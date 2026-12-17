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

data class PlaybackSegment(val label: String, val startMs: Long, val endMs: Long)

enum class PlaybackEvent { START, PAUSE, PROGRESS, STOP }
data class PlaybackProgress(val positionMs: Long, val durationMs: Long)

fun findActiveSegment(
    segments: List<PlaybackSegment>, positionMs: Long, durationMs: Long,
): PlaybackSegment? {
    // Adapted from findActiveSkipInterval in NuvioTV (GPLv3), a883c2a972786347bc8a6b7a0b035e1fee4b2367,
    // app/src/main/java/com/nuvio/tv/ui/screens/player/SkipIntroVisibilityRules.kt.
    return segments.find {
        it.startMs >= 0L && positionMs >= it.startMs && positionMs < it.endMs &&
            (durationMs <= 0L || it.endMs <= durationMs)
    }
}

fun nextPlaybackSource(sources: List<PlaybackSource>, failedIds: Set<String>): PlaybackSource? =
    sources.firstOrNull { it.id !in failedIds }

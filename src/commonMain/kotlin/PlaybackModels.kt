package de.kairos.tv

internal data class PlaybackSource(
    val id: String,
    val label: String,
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<PlaybackSubtitle> = emptyList(),
)

internal data class PlaybackSubtitle(
    val url: String,
    val mimeType: String,
    val language: String? = null,
    val label: String? = null,
)

internal data class PlaybackEpisode(val id: String, val title: String, val active: Boolean)

internal data class PlaybackSegment(val label: String, val startMs: Long, val endMs: Long)

internal enum class PlaybackEvent { START, PAUSE, PROGRESS, STOP }
internal data class PlaybackProgress(val positionMs: Long, val durationMs: Long)

internal fun findActiveSegment(
    segments: List<PlaybackSegment>, positionMs: Long, durationMs: Long,
): PlaybackSegment? {
    // Adapted from findActiveSkipInterval in NuvioTV (GPLv3), a883c2a972786347bc8a6b7a0b035e1fee4b2367,
    // app/src/main/java/com/nuvio/tv/ui/screens/player/SkipIntroVisibilityRules.kt.
    return segments.find {
        it.startMs >= 0L && positionMs >= it.startMs && positionMs < it.endMs &&
            (durationMs <= 0L || it.endMs <= durationMs)
    }
}

internal fun nextPlaybackSource(sources: List<PlaybackSource>, failedIds: Set<String>): PlaybackSource? =
    sources.firstOrNull { it.id !in failedIds }

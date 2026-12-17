package de.kairos.shared.player

/**
 * Gemeinsame Zeit- und Fortschrittsformatierungen für Player und Karten.
 */
object PlayerFormatters {

    fun formatDurationMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        } else {
            "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        }
    }

    fun formatRuntimeMinutes(minutes: Int?): String? {
        if (minutes == null || minutes <= 0) return null
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours > 0 && rest > 0 -> "$hours Std. $rest Min."
            hours > 0 -> "$hours Std."
            else -> "$rest Min."
        }
    }

    fun remainingMinutes(positionMs: Long, durationMs: Long): Int? {
        if (durationMs <= 0L || positionMs < 0L) return null
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        return ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }

    fun episodeCode(season: Int?, episode: Int?): String? {
        if (season == null || episode == null) return null
        return "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
    }
}

package de.kairos.shared.player

import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.PreloadStatus
import de.kairos.tv.UpNextEpisodeInfo
import kotlinx.coroutines.CancellationException

/**
 * Aufgelöstes Ziel für die darauffolgende Serienepisode – inklusive vollständiger Staffelliste
 * und Markierung, ob ein automatischer Staffelwechsel stattfindet.
 */
data class NextEpisodeTarget(
    val episode: TmdbEpisode,
    val seasonEpisodes: List<TmdbEpisode>,
    val isSeasonTransition: Boolean,
) {
    /**
     * Erzeugt ein [UpNextEpisodeInfo]-Modell für TV- und Mobile-Overlays.
     */
    fun toUpNextInfo(
        preloadStatus: PreloadStatus = PreloadStatus.IDLE,
        fallbackArtworkUrl: String? = null,
    ): UpNextEpisodeInfo {
        val code = PlayerFormatters.episodeCode(episode.seasonNumber, episode.episodeNumber)
            ?: "S${episode.seasonNumber}E${episode.episodeNumber}"
        return UpNextEpisodeInfo(
            episodeCode = code,
            title = episode.name.ifBlank { "Folge ${episode.episodeNumber}" },
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber,
            stillUrl = episode.stillUrl ?: fallbackArtworkUrl,
            isSeasonTransition = isSeasonTransition,
            preloadStatus = preloadStatus,
        )
    }
}

/**
 * Ermittelt die nächste ausgestrahlte Episode einer Serie – sowohl innerhalb der aktuellen Staffel
 * als auch automatisch über Staffelgrenzen hinweg (mit Schutz für Specials / Staffel 0 und noch
 * unausgestrahlte Folgen).
 */
object NextEpisodeResolver {

    /**
     * Sucht die nächste abspielbare Episode nach [currentEpisode]:
     * 1. Nächste ausgestrahlte Episode in [currentSeasonEpisodes] (selbe Staffel).
     * 2. Falls am Staffelende und nicht in Staffel 0 (Specials): erste ausgestrahlte Episode
     *    der nächstfolgenden Staffel mit `episodeCount > 0` via [fetchSeasonEpisodes].
     *
     * Nicht-Abbruch-Fehler beim Nachladen einzelner Staffeln werden abgefangen; [CancellationException]
     * wird stets weitergereicht.
     */
    suspend fun resolveNext(
        seriesDetails: TmdbDetails,
        currentEpisode: TmdbEpisode,
        currentSeasonEpisodes: List<TmdbEpisode>,
        fetchSeasonEpisodes: suspend (Int, Int) -> List<TmdbEpisode>,
        todayIsoDate: String? = null,
    ): NextEpisodeTarget? {
        val sortedCurrentSeason = currentSeasonEpisodes
            .filter { it.seasonNumber == currentEpisode.seasonNumber }
            .sortedBy { it.episodeNumber }

        val sameSeasonNext = sortedCurrentSeason.firstOrNull { ep ->
            ep.episodeNumber > currentEpisode.episodeNumber && isAired(ep, todayIsoDate)
        }
        if (sameSeasonNext != null) {
            return NextEpisodeTarget(
                episode = sameSeasonNext,
                seasonEpisodes = sortedCurrentSeason,
                isSeasonTransition = false,
            )
        }

        // Specials (Staffel 0) verbleiben innerhalb von Staffel 0 und springen niemals in Staffel 1+.
        if (currentEpisode.seasonNumber <= 0) return null
        if (seriesDetails.id <= 0) return null

        val laterSeasons = seriesDetails.seasons
            .filter { it.seasonNumber > currentEpisode.seasonNumber && it.seasonNumber > 0 && it.episodeCount > 0 }
            .sortedBy { it.seasonNumber }

        for (season in laterSeasons) {
            val fetched = try {
                fetchSeasonEpisodes(seriesDetails.id, season.seasonNumber)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            if (fetched.isEmpty()) continue

            val sortedNextSeason = fetched
                .filter { it.seasonNumber == season.seasonNumber }
                .ifEmpty { fetched }
                .sortedBy { it.episodeNumber }

            val firstAired = sortedNextSeason.firstOrNull { ep -> isAired(ep, todayIsoDate) }
            if (firstAired != null) {
                return NextEpisodeTarget(
                    episode = firstAired,
                    seasonEpisodes = sortedNextSeason,
                    isSeasonTransition = true,
                )
            }
        }

        return null
    }

    internal fun isAired(episode: TmdbEpisode, todayIsoDate: String?): Boolean {
        if (todayIsoDate.isNullOrBlank() || episode.airDate.isBlank()) return true
        return episode.airDate <= todayIsoDate
    }
}

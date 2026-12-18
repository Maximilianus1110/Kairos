package de.kairos.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import de.kairos.mobile.cast.KairosCastManager
import de.kairos.shared.catalog.IntroDbClient
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.stream.KairosStreamResolver
import de.kairos.tv.AndroidSyncRepository
import de.kairos.tv.LibraryItem
import de.kairos.tv.PlaybackSource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Repräsentiert eine aktive mobile Wiedergabesitzung (Film oder Serienepisode).
 */
data class MobilePlaybackRequest(
    val sessionId: Long = System.nanoTime(),
    val title: String,
    val subtitle: String? = null,
    val libraryItem: LibraryItem,
    val sources: List<PlaybackSource>,
    val initialSourceIndex: Int = 0,
    val initialPositionMs: Long = 0L,
    val initialProgressFraction: Float? = null,
    val seriesDetails: TmdbDetails? = null,
    val seasonEpisodes: List<TmdbEpisode> = emptyList(),
    val activeEpisode: TmdbEpisode? = null
)

/**
 * Zentraler App-Container für manuelle Dependency Injection im Mobile-Modul.
 */
class KairosAppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val preferences = KairosPreferences(appContext, BuildConfig.DEV_TMDB_TOKEN)
    val tmdb = TmdbClient { preferences.effectiveTmdbToken() }
    val resolver = KairosStreamResolver()
    val introDb = IntroDbClient()
    val sync: AndroidSyncRepository = AndroidSyncRepository.get(appContext)
    val castManager = KairosCastManager(appContext)

    private val _playback = MutableStateFlow<MobilePlaybackRequest?>(null)
    val playback: StateFlow<MobilePlaybackRequest?> = _playback.asStateFlow()

    fun startPlayback(request: MobilePlaybackRequest) {
        _playback.value = request
    }

    fun updatePlaybackSources(sessionId: Long, sources: List<ResolvedMediaSource>) {
        val current = _playback.value ?: return
        if (current.sessionId != sessionId) return
        val merged = (current.sources + sources.map(ResolvedMediaSource::toPlaybackSource))
            .distinctBy(PlaybackSource::url)
        _playback.value = current.copy(sources = merged)
    }

    fun closePlayback() {
        _playback.value = null
    }

    fun isOnlineFlow(): Flow<Boolean> = callbackFlow {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun check(): Boolean {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        trySend(check())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(true) }
            override fun onLost(network: Network) { trySend(check()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()
}

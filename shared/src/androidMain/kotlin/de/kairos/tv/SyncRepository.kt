package de.kairos.tv

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/** Local playback and watchlist are available even if Trakt is disconnected. */
class AndroidSyncRepository private constructor(context: Context) {
    companion object {
        @Volatile
        private var instance: AndroidSyncRepository? = null

        fun get(context: Context): AndroidSyncRepository = instance ?: synchronized(this) {
            instance ?: AndroidSyncRepository(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    private val storage = SyncLibraryStorage(appContext)
    private val tokens = TraktCredentialStore(appContext)
    private val api = TraktClient()
    private val network = Mutex()
    private val stateLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var snapshot = storage.read()
    private var credentials = runCatching(tokens::read).getOrNull()
    private val libraryState = MutableStateFlow(snapshot.library)
    private val connectedState = MutableStateFlow(credentials != null)

    val library = libraryState.asStateFlow()
    val traktConnected = connectedState.asStateFlow()

    fun saveProgress(
        item: LibraryItem,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean = false,
        event: SyncPlaybackEvent = SyncPlaybackEvent.LOCAL
    ) {
        if (item.mediaType == "series") return
        val now = System.currentTimeMillis()
        val accepted = synchronized(stateLock) {
            val current = snapshot.library
            val updated = current.withProgress(item, positionMs, durationMs, now, completed)
            val canPush = event != SyncPlaybackEvent.LOCAL && connectedState.value && durationMs > 0 &&
                item.canonical?.canSync == true
            val pushProgress = when {
                !canPush -> null
                event == SyncPlaybackEvent.START -> {
                    val position = positionMs.coerceIn(0L, durationMs)
                    LibraryProgress(item, position, durationMs, now, false, 100.0 * position / durationMs)
                }
                updated === current -> null
                else -> updated.progressFor(item)?.takeIf { it.progressPercent >= 1 }
            }
            val change = pushProgress?.let {
                SyncMutation(UUID.randomUUID().toString(), it.item, progress = it, event = event)
            }
            if (updated != current || change != null) store(snapshot.copy(library = updated).queue(change))
            change != null
        }
        if (accepted) syncInBackground()
    }

    fun toggleWatchlist(item: LibraryItem) {
        val accepted = synchronized(stateLock) {
            val listed = !snapshot.library.contains(item)
            val previous = snapshot.library.watchlist.firstOrNull(item::matches)
            val target = previous?.let { item.preferredOver(it) } ?: item
            val change = if (target.canonical?.canSync == true && connectedState.value) {
                SyncMutation(UUID.randomUUID().toString(), target, listed = listed)
            } else null
            store(snapshot.copy(library = snapshot.library.withWatchlist(target, listed)).queue(change))
            change != null
        }
        if (accepted) syncInBackground()
    }

    /** Entfernt einen Titel lokal aus dem Verlauf (Weiterschauen / Verlauf). */
    fun removeProgress(item: LibraryItem) {
        synchronized(stateLock) {
            val updated = snapshot.library.removeProgress(item)
            if (updated != snapshot.library) {
                store(snapshot.copy(library = updated))
            }
        }
    }

    suspend fun beginTrakt(clientId: String, clientSecret: String = ""): TraktDeviceCode = withContext(Dispatchers.IO) {
        api.begin(clientId, clientSecret)
    }

    fun exportTraktCredentials(): de.kairos.shared.model.TraktTransferCredentials? {
        val current = credentials ?: runCatching(tokens::read).getOrNull() ?: return null
        if (current.clientId.isBlank() || current.accessToken.isBlank()) return null
        return de.kairos.shared.model.TraktTransferCredentials(
            clientId = current.clientId,
            clientSecret = current.clientSecret,
            accessToken = current.accessToken,
            refreshToken = current.refreshToken,
            expiresAtMs = current.expiresAtMs
        )
    }

    suspend fun importTraktCredentials(payload: de.kairos.shared.model.TraktTransferCredentials) = withContext(Dispatchers.IO) {
        val imported = TraktCredentials(
            clientId = payload.clientId.trim(),
            clientSecret = payload.clientSecret.trim(),
            accessToken = payload.accessToken.trim(),
            refreshToken = payload.refreshToken.trim(),
            expiresAtMs = payload.expiresAtMs
        )
        require(imported.clientId.isNotBlank() && imported.accessToken.isNotBlank()) { "Ungültige Trakt-Zugangsdaten" }
        network.withLock {
            tokens.write(imported)
            credentials = imported
            synchronized(stateLock) {
                store(snapshot.copy(pending = emptyList(), remoteWatchlist = emptyList()))
                connectedState.value = true
            }
        }
    }

    suspend fun connectTrakt(clientId: String, code: TraktDeviceCode) = withContext(Dispatchers.IO) {
        val new = api.connect(clientId, code)
        network.withLock {
            tokens.write(new)
            credentials = new
            synchronized(stateLock) {
                store(snapshot.copy(pending = emptyList(), remoteWatchlist = emptyList()))
                connectedState.value = true
            }
        }
    }

    suspend fun disconnectTrakt() = withContext(Dispatchers.IO) {
        network.withLock {
            val before = credentials
            tokens.clear()
            credentials = null
            synchronized(stateLock) {
                connectedState.value = false
                store(snapshot.copy(pending = emptyList(), remoteWatchlist = emptyList()))
            }
            if (before != null) runCatching { api.revoke(before) }
            Unit
        }
    }

    suspend fun identifyEpisode(show: TraktMediaId, season: Int, episode: Int, title: String): TraktMediaId? =
        withContext(Dispatchers.IO) {
            network.withLock {
                try {
                    withCredentials { api.identifyEpisode(it, show, season, episode, title) }
                } catch (error: TraktHttpError) {
                    if (error.status == 404) null else throw error
                }
            }
        }

    suspend fun refreshTrakt() = withContext(Dispatchers.IO) {
        network.withLock {
            withCredentials { account ->
                val remoteProgress = api.progress(account) + api.recentHistory(account)
                flush(account, remoteProgress)
                val remoteWatchlist = api.watchlist(account)
                synchronized(stateLock) {
                    var merged = snapshot.library
                    val remoteIds = remoteWatchlist.mapNotNull { it.canonical }
                    val pendingWatchlist = snapshot.pending.filter { it.listed != null }.map { it.item }
                    for (item in merged.watchlist) {
                        val id = item.canonical ?: continue
                        if (snapshot.remoteWatchlist.any(id::matches) && remoteIds.none(id::matches) &&
                            pendingWatchlist.none(item::matches)
                        ) merged = merged.withWatchlist(item, false)
                    }
                    remoteWatchlist.asReversed().filter { item -> pendingWatchlist.none(item::matches) }
                        .forEach { merged = merged.withWatchlist(it, true) }
                    remoteProgress.forEach { merged = merged.withProgressRecord(it) }
                    store(snapshot.copy(library = merged, remoteWatchlist = remoteIds))
                }
            }
        }
    }

    private fun syncInBackground() {
        scope.launch {
            try {
                network.withLock { withCredentials { flush(it) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Pending changes survive outages and are retried on the next change or refresh.
            }
        }
    }

    private fun <T> withCredentials(action: (TraktCredentials) -> T): T? {
        var current = credentials ?: return null
        if (current.expiresAtMs < System.currentTimeMillis() + 60_000) {
            current = renew(current)
        }
        return try {
            action(current)
        } catch (error: TraktHttpError) {
            if (error.status != 401) throw error
            action(renew(current))
        }
    }

    private fun renew(current: TraktCredentials): TraktCredentials {
        val next = api.renew(current)
        tokens.write(next)
        credentials = next
        return next
    }

    private fun flush(account: TraktCredentials, knownRemoteProgress: List<LibraryProgress>? = null) {
        // Snapshot the pending IDs so a newer change can replace them without being removed.
        val entries = synchronized(stateLock) { snapshot.pending }
        val retryCutoff = System.currentTimeMillis() - 30_000
        val remote = knownRemoteProgress ?: if (entries.any { (it.progress?.updatedAtMs ?: Long.MAX_VALUE) < retryCutoff }) {
            api.progress(account) + api.recentHistory(account)
        } else emptyList()
        for (change in entries) {
            if (!synchronized(stateLock) { snapshot.pending.any { it.id == change.id } }) continue
            val progress = change.progress
            try {
                if (change.listed != null) {
                    val id = requireNotNull(change.item.canonical)
                    api.sendWatchlist(account, id, change.listed)
                } else if (progress != null && remote.none {
                    it.item.matches(change.item) && it.updatedAtMs > progress.updatedAtMs
                }) {
                    api.sendProgress(account, progress, change.event)
                }
            } catch (error: TraktHttpError) {
                if (error.status !in setOf(404, 420, 422)) throw error
            }
            synchronized(stateLock) {
                store(snapshot.copy(pending = snapshot.pending.filterNot { it.id == change.id }))
            }
        }
    }

    private fun store(next: SyncSnapshot) {
        snapshot = next
        libraryState.value = next.library
        storage.write(next)
    }

    private fun SyncSnapshot.queue(change: SyncMutation?): SyncSnapshot =
        if (change == null) this else copy(pending = pending.filterNot(change::replaces) + change)
}

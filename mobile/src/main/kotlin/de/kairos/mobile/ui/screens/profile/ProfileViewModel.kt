package de.kairos.mobile.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.downloads.DownloadStorageSummary
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.storage.KairosSettingsSnapshot
import de.kairos.tv.KairosProviderAccounts
import de.kairos.tv.ProviderCredentials
import de.kairos.tv.ProviderDescriptor
import de.kairos.tv.TraktDeviceCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val settings: KairosSettingsSnapshot = KairosSettingsSnapshot(),
    val traktConnected: Boolean = false,
    val traktBusy: Boolean = false,
    val traktDeviceCode: TraktDeviceCode? = null,
    val traktMessage: String? = null,
    val tmdbValidating: Boolean = false,
    val tmdbMessage: String? = null,
    val providerAccountBusy: Boolean = false,
    val providerAccountMessage: String? = null,
    val providers: List<ProviderDescriptor> = emptyList(),
    val downloadStorageSummary: DownloadStorageSummary = DownloadStorageSummary()
)

/**
 * ViewModel für Profil & Einstellungen: Wiedergabepräferenzen, Speicherverwaltung, Trakt-Sync, TMDB-Token und xStream-Anbieter.
 */
class ProfileViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ProfileUiState(providers = container.resolver.availableProviders())
    )
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private var traktJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                container.preferences.state,
                container.sync.traktConnected,
                container.downloads.storageSummary
            ) { settings, connected, storageSummary ->
                Triple(settings, connected, storageSummary)
            }.collect { (settings, connected, storageSummary) ->
                _uiState.update {
                    it.copy(
                        settings = settings,
                        traktConnected = connected,
                        downloadStorageSummary = storageSummary
                    )
                }
            }
        }
    }

    fun setAutoPlayNext(enabled: Boolean) = container.preferences.setAutoPlayNext(enabled)
    fun setNightMode(enabled: Boolean) = container.preferences.setNightMode(enabled)
    fun setSourceSelectionMode(mode: SourceSelectionMode) = container.preferences.setSourceSelectionMode(mode)
    fun setDnsMode(mode: de.kairos.tv.KairosDnsMode) = container.preferences.setDnsMode(mode)
    fun setUpdateBranch(branch: String) = container.preferences.setUpdateBranch(branch)
    fun toggleProvider(providerId: String, enabled: Boolean) = container.preferences.toggleProvider(providerId, enabled)
    fun clearAllDownloads() = container.downloads.removeAll()

    fun saveProviderAccount(
        providerId: String,
        providerName: String,
        email: String,
        password: String,
        onDone: () -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        val cleanPassword = password.trim()
        if (cleanEmail.isBlank() || cleanPassword.isBlank()) {
            _uiState.update { it.copy(providerAccountMessage = "Bitte E-Mail und Passwort für $providerName eingeben.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(providerAccountBusy = true, providerAccountMessage = null) }
            container.preferences.saveProviderAccount(providerId, cleanEmail, cleanPassword)
            val result = KairosProviderAccounts.verifyLogin(providerId, ProviderCredentials(cleanEmail, cleanPassword))
            val message = result.fold(
                onSuccess = { "$providerName-Login geprüft und verschlüsselt gespeichert." },
                onFailure = { err ->
                    "$providerName-Zugangsdaten gespeichert (${err.message ?: "Anmeldeprüfung fehlgeschlagen"})."
                }
            )
            _uiState.update { it.copy(providerAccountBusy = false, providerAccountMessage = message) }
            onDone()
        }
    }

    fun clearProviderAccount(providerId: String, providerName: String) {
        container.preferences.clearProviderAccount(providerId)
        _uiState.update { it.copy(providerAccountMessage = "$providerName-Zugangsdaten entfernt.") }
    }

    fun clearTmdbToken() {
        container.preferences.clearTmdbToken()
        container.tmdb.clearCache()
        _uiState.update { it.copy(tmdbMessage = null) }
    }

    fun saveTmdbToken(rawToken: String, onSuccess: () -> Unit = {}) {
        val trimmed = rawToken.trim()
        if (trimmed.isBlank()) {
            _uiState.update { it.copy(tmdbMessage = "Bitte einen gültigen TMDB-Token eingeben.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(tmdbValidating = true, tmdbMessage = null) }
            val valid = container.tmdb.validateToken(trimmed)
            if (valid) {
                container.preferences.saveTmdbToken(trimmed)
                container.tmdb.clearCache()
                _uiState.update {
                    it.copy(tmdbValidating = false, tmdbMessage = "TMDB-Token erfolgreich gespeichert.")
                }
                onSuccess()
            } else {
                _uiState.update {
                    it.copy(
                        tmdbValidating = false,
                        tmdbMessage = "Token ungültig. Bitte TMDB API Read Access Token (v4) prüfen."
                    )
                }
            }
        }
    }

    fun syncTraktNow() {
        if (_uiState.value.traktBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(traktBusy = true, traktMessage = null) }
            try {
                container.sync.refreshTrakt()
                _uiState.update { it.copy(traktBusy = false, traktMessage = "Trakt erfolgreich synchronisiert.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(traktBusy = false, traktMessage = e.message ?: "Trakt ist derzeit nicht erreichbar.")
                }
            }
        }
    }

    fun startTraktConnect(clientId: String, clientSecret: String = "") {
        traktJob?.cancel()
        traktJob = viewModelScope.launch {
            _uiState.update { it.copy(traktBusy = true, traktMessage = null, traktDeviceCode = null) }
            try {
                val code = container.sync.beginTrakt(clientId, clientSecret)
                _uiState.update { it.copy(traktDeviceCode = code) }
                container.sync.connectTrakt(clientId, code)
                container.sync.refreshTrakt()
                _uiState.update {
                    it.copy(
                        traktBusy = false,
                        traktDeviceCode = null,
                        traktMessage = "Trakt erfolgreich verbunden."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        traktBusy = false,
                        traktDeviceCode = null,
                        traktMessage = e.message ?: "Trakt-Verbindung fehlgeschlagen."
                    )
                }
            }
        }
    }

    fun cancelTraktConnect() {
        traktJob?.cancel()
        _uiState.update { it.copy(traktBusy = false, traktDeviceCode = null) }
    }

    fun disconnectTrakt() {
        viewModelScope.launch {
            _uiState.update { it.copy(traktBusy = true, traktMessage = null) }
            try {
                container.sync.disconnectTrakt()
                _uiState.update { it.copy(traktBusy = false, traktMessage = "Trakt getrennt.") }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(traktBusy = false, traktMessage = "Trennen fehlgeschlagen.") }
            }
        }
    }
}

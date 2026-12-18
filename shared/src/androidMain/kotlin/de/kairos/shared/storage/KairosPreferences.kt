package de.kairos.shared.storage

import android.content.Context
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.model.TvUiStyle
import de.kairos.tv.KairosDnsMode
import de.kairos.tv.KairosNetworkConfig
import de.kairos.tv.KairosProviderAccounts
import de.kairos.tv.ProviderCredentials
import de.kairos.tv.UpdateToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class KairosSettingsSnapshot(
    val autoPlayNext: Boolean = true,
    val nightMode: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val sourceSelectionMode: SourceSelectionMode = SourceSelectionMode.AUTO_PLAY,
    val dnsMode: KairosDnsMode = KairosDnsMode.CLOUDFLARE,
    val tvUiStyle: TvUiStyle = TvUiStyle.CLASSIC,
    val updateBranch: String = "main",
    val homeSectionOrder: List<HomeSectionId> = HomeSectionId.DefaultOrder,
    val hiddenHomeSections: Set<HomeSectionId> = HomeSectionId.DefaultHidden,
    val compactLibraryGrid: Boolean = false,
    val disabledProviderIds: Set<String> = emptySet(),
    val recentSearches: List<String> = emptyList(),
    val hasCustomTmdbToken: Boolean = false,
    val hasEffectiveTmdbToken: Boolean = false,
    val providerAccountEmails: Map<String, String> = emptyMap()
)

/**
 * Zentrale Einstellungs- und verschlüsselte Zugangsdaten-Verwaltung für Kairos Android.
 */
class KairosPreferences(
    context: Context,
    private val devDefaultTmdbToken: String = ""
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("kairos-mobile-prefs", Context.MODE_PRIVATE)
    private val encryptedTmdb = UpdateToken(appContext, "tmdb-token")

    private val _state = MutableStateFlow(
        loadSnapshot().also {
            KairosNetworkConfig.dnsMode = it.dnsMode
            syncProviderAccountsToEngine()
        }
    )
    val state: StateFlow<KairosSettingsSnapshot> = _state.asStateFlow()

    fun saveProviderAccount(providerId: String, email: String, password: String) {
        val cleanId = sanitizeProviderId(providerId) ?: return
        val cleanEmail = email.trim()
        val cleanPassword = password.trim()
        if (cleanEmail.isBlank() || cleanPassword.isBlank()) {
            clearProviderAccount(cleanId)
            return
        }
        val payload = JSONObject()
            .put("email", cleanEmail)
            .put("password", cleanPassword)
            .toString()
        accountTokenStore(cleanId).save(payload)
        val ids = prefs.getStringSet(KEY_PROVIDER_ACCOUNT_IDS, emptySet()).orEmpty().toMutableSet()
        ids.add(cleanId)
        prefs.edit().putStringSet(KEY_PROVIDER_ACCOUNT_IDS, ids).apply()
        KairosProviderAccounts.setCredentials(cleanId, ProviderCredentials(cleanEmail, cleanPassword))
        refresh()
    }

    fun clearProviderAccount(providerId: String) {
        val cleanId = sanitizeProviderId(providerId) ?: return
        runCatching { accountTokenStore(cleanId).clear() }
        val ids = prefs.getStringSet(KEY_PROVIDER_ACCOUNT_IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(cleanId)
        prefs.edit().putStringSet(KEY_PROVIDER_ACCOUNT_IDS, ids).apply()
        KairosProviderAccounts.setCredentials(cleanId, null)
        refresh()
    }

    fun readProviderCredentials(providerId: String): ProviderCredentials? {
        val cleanId = sanitizeProviderId(providerId) ?: return null
        val raw = runCatching { accountTokenStore(cleanId).read() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val email = json.optString("email").trim()
            val password = json.optString("password").trim()
            ProviderCredentials(email, password).takeIf { it.isValid }
        }.getOrNull()
    }

    private fun syncProviderAccountsToEngine() {
        val ids = prefs.getStringSet(KEY_PROVIDER_ACCOUNT_IDS, emptySet()).orEmpty()
        ids.forEach { id ->
            val creds = readProviderCredentials(id)
            KairosProviderAccounts.setCredentials(id, creds)
        }
    }

    private fun accountTokenStore(providerId: String): UpdateToken =
        UpdateToken(appContext, "provider-account-$providerId")

    private fun sanitizeProviderId(raw: String): String? =
        raw.trim().lowercase().takeIf { it.matches(Regex("[a-z0-9_-]{1,40}")) }

    fun effectiveTmdbToken(): String? {
        val stored = runCatching { encryptedTmdb.read() }.getOrNull()?.trim()
        if (!stored.isNullOrBlank()) return stored
        return devDefaultTmdbToken.trim().takeIf { it.isNotBlank() }
    }

    fun saveTmdbToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isBlank()) {
            encryptedTmdb.clear()
        } else {
            encryptedTmdb.save(cleaned)
        }
        refresh()
    }

    fun clearTmdbToken() {
        encryptedTmdb.clear()
        refresh()
    }

    fun setAutoPlayNext(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY, enabled).apply()
        refresh()
    }

    fun setNightMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NIGHT_MODE, enabled).apply()
        refresh()
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        prefs.edit().putFloat(KEY_PLAYBACK_SPEED, clamped).apply()
        refresh()
    }

    fun setSourceSelectionMode(mode: SourceSelectionMode) {
        prefs.edit().putString(KEY_SOURCE_MODE, mode.name).apply()
        refresh()
    }

    fun setDnsMode(mode: KairosDnsMode) {
        prefs.edit().putString(KEY_DNS_MODE, mode.name).apply()
        KairosNetworkConfig.dnsMode = mode
        refresh()
    }

    fun setTvUiStyle(style: TvUiStyle) {
        prefs.edit().putString(KEY_TV_UI_STYLE, style.name).apply()
        refresh()
    }

    fun setUpdateBranch(branch: String) {
        val cleaned = branch.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "-").ifBlank { "main" }
        prefs.edit().putString(KEY_UPDATE_BRANCH, cleaned).apply()
        refresh()
    }

    fun setHomeSectionVisible(section: HomeSectionId, visible: Boolean) {
        val next = _state.value.hiddenHomeSections.toMutableSet()
        if (visible) next.remove(section) else next.add(section)
        prefs.edit().putStringSet(KEY_HIDDEN_HOME_SECTIONS, next.mapTo(HashSet()) { it.name }).apply()
        refresh()
    }

    fun moveHomeSection(section: HomeSectionId, delta: Int) {
        val list = _state.value.homeSectionOrder.toMutableList()
        val index = list.indexOf(section)
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (index < 0 || index == target) return
        list.removeAt(index)
        list.add(target, section)
        val array = JSONArray().apply { list.forEach { put(it.name) } }
        prefs.edit().putString(KEY_HOME_SECTION_ORDER, array.toString()).apply()
        refresh()
    }

    fun resetHomeSections() {
        prefs.edit()
            .remove(KEY_HOME_SECTION_ORDER)
            .remove(KEY_HIDDEN_HOME_SECTIONS)
            .apply()
        refresh()
    }

    fun setCompactLibraryGrid(compact: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT_GRID, compact).apply()
        refresh()
    }

    fun toggleProvider(providerId: String, enabled: Boolean) {
        val next = _state.value.disabledProviderIds.toMutableSet()
        if (enabled) next.remove(providerId) else next.add(providerId)
        prefs.edit().putStringSet(KEY_DISABLED_PROVIDERS, next).apply()
        refresh()
    }

    fun setDisabledProviders(disabledIds: Set<String>) {
        prefs.edit().putStringSet(KEY_DISABLED_PROVIDERS, disabledIds.toSet()).apply()
        refresh()
    }

    fun enabledProviderIds(allIds: Collection<String>): Set<String> {
        val disabled = _state.value.disabledProviderIds
        return allIds.filterTo(LinkedHashSet()) { it !in disabled }
    }

    fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val updated = (listOf(trimmed) + _state.value.recentSearches.filterNot {
            it.equals(trimmed, ignoreCase = true)
        }).take(MAX_RECENT_SEARCHES)
        val array = JSONArray().apply { updated.forEach(::put) }
        prefs.edit().putString(KEY_RECENT_SEARCHES, array.toString()).apply()
        refresh()
    }

    fun clearRecentSearches() {
        prefs.edit().remove(KEY_RECENT_SEARCHES).apply()
        refresh()
    }

    private fun refresh() {
        _state.value = loadSnapshot()
    }

    private fun loadSnapshot(): KairosSettingsSnapshot {
        val storedToken = runCatching { encryptedTmdb.read() }.getOrNull()?.trim()
        val hasCustom = !storedToken.isNullOrBlank()
        val hasEffective = hasCustom || devDefaultTmdbToken.isNotBlank()
        val mode = prefs.getString(KEY_SOURCE_MODE, SourceSelectionMode.AUTO_PLAY.name)
            ?.let { runCatching { SourceSelectionMode.valueOf(it) }.getOrNull() }
            ?: SourceSelectionMode.AUTO_PLAY
        val dns = prefs.getString(KEY_DNS_MODE, KairosDnsMode.CLOUDFLARE.name)
            ?.let { runCatching { KairosDnsMode.valueOf(it) }.getOrNull() }
            ?: KairosDnsMode.CLOUDFLARE
        val tvStyle = prefs.getString(KEY_TV_UI_STYLE, TvUiStyle.CLASSIC.name)
            ?.let { runCatching { TvUiStyle.valueOf(it) }.getOrNull() }
            ?: TvUiStyle.CLASSIC
        val updateBranch = prefs.getString(KEY_UPDATE_BRANCH, "main")?.trim()?.ifBlank { "main" } ?: "main"

        val savedOrder = runCatching {
            val raw = prefs.getString(KEY_HOME_SECTION_ORDER, null) ?: return@runCatching null
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching { HomeSectionId.valueOf(arr.optString(i)) }.getOrNull()
            }
        }.getOrNull()
        val fullOrder = if (savedOrder != null) {
            val merged = savedOrder.toMutableList()
            if (HomeSectionId.RECOMMENDATIONS !in merged) {
                val insertAt = (merged.indexOf(HomeSectionId.CONTINUE_WATCHING) + 1).coerceIn(0, merged.size)
                merged.add(insertAt, HomeSectionId.RECOMMENDATIONS)
            }
            (merged + HomeSectionId.DefaultOrder).distinct()
        } else {
            HomeSectionId.DefaultOrder
        }

        val hiddenSections = if (prefs.contains(KEY_HIDDEN_HOME_SECTIONS)) {
            prefs.getStringSet(KEY_HIDDEN_HOME_SECTIONS, emptySet()).orEmpty()
                .mapNotNull { runCatching { HomeSectionId.valueOf(it) }.getOrNull() }
                .toSet()
        } else {
            HomeSectionId.DefaultHidden
        }

        val recent = runCatching {
            val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return@runCatching emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList())

        val accountIds = prefs.getStringSet(KEY_PROVIDER_ACCOUNT_IDS, emptySet()).orEmpty()
        val accountEmails = buildMap {
            accountIds.forEach { id ->
                readProviderCredentials(id)?.let { creds -> put(id, creds.email) }
            }
        }

        return KairosSettingsSnapshot(
            autoPlayNext = prefs.getBoolean(KEY_AUTOPLAY, true),
            nightMode = prefs.getBoolean(KEY_NIGHT_MODE, false),
            playbackSpeed = prefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            sourceSelectionMode = mode,
            dnsMode = dns,
            tvUiStyle = tvStyle,
            updateBranch = updateBranch,
            homeSectionOrder = fullOrder,
            hiddenHomeSections = hiddenSections,
            compactLibraryGrid = prefs.getBoolean(KEY_COMPACT_GRID, false),
            disabledProviderIds = prefs.getStringSet(KEY_DISABLED_PROVIDERS, emptySet()).orEmpty().toSet(),
            recentSearches = recent,
            hasCustomTmdbToken = hasCustom,
            hasEffectiveTmdbToken = hasEffective,
            providerAccountEmails = accountEmails
        )
    }

    private companion object {
        const val KEY_AUTOPLAY = "autoplay_next"
        const val KEY_NIGHT_MODE = "night_mode"
        const val KEY_PLAYBACK_SPEED = "playback_speed"
        const val KEY_SOURCE_MODE = "source_selection_mode"
        const val KEY_DNS_MODE = "dns_mode"
        const val KEY_TV_UI_STYLE = "tv_ui_style"
        const val KEY_UPDATE_BRANCH = "update_branch"
        const val KEY_HOME_SECTION_ORDER = "home_section_order"
        const val KEY_HIDDEN_HOME_SECTIONS = "hidden_home_sections"
        const val KEY_COMPACT_GRID = "compact_library_grid"
        const val KEY_DISABLED_PROVIDERS = "disabled_providers"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_PROVIDER_ACCOUNT_IDS = "provider_account_ids"
        const val MAX_RECENT_SEARCHES = 10
    }
}

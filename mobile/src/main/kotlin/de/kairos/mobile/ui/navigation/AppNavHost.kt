package de.kairos.mobile.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.ui.screens.details.DetailsScreen
import de.kairos.mobile.ui.screens.details.DetailsViewModel
import de.kairos.mobile.ui.screens.discover.DiscoverScreen
import de.kairos.mobile.ui.screens.discover.DiscoverViewModel
import de.kairos.mobile.ui.screens.home.HomeScreen
import de.kairos.mobile.ui.screens.home.HomeViewModel
import de.kairos.mobile.ui.screens.library.LibraryScreen
import de.kairos.mobile.ui.screens.library.LibraryViewModel
import de.kairos.mobile.ui.screens.onboarding.TmdbSetupScreen
import de.kairos.mobile.ui.screens.player.MobilePlayerScreen
import de.kairos.mobile.ui.screens.profile.ProfileScreen
import de.kairos.mobile.ui.screens.profile.ProfileViewModel
import de.kairos.mobile.ui.screens.profile.TvSetupTransferDialog
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.shared.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Haupt-Navigationshost für Kairos Android Mobile:
 * Verwaltet Start-Einrichtung, die 4 festen Bottom-Tabs inkl. Scroll-Erhalt, Detailseiten und Vollbild-Player.
 */
@Composable
fun KairosAppNavHost(
    container: KairosAppContainer,
    inPipMode: Boolean,
    pendingTvSetupUrl: String? = null,
    onDismissTvSetup: () -> Unit = {},
    onEnterPip: () -> Unit,
    onPlayerPlayingChanged: (Boolean) -> Unit
) {
    var manualTvTransferOpen by remember { mutableStateOf(false) }
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val settings by container.preferences.state.collectAsStateWithLifecycle()
    val traktConnected by container.sync.traktConnected.collectAsStateWithLifecycle()
    val isOnline by remember(container) { container.isOnlineFlow() }
        .collectAsStateWithLifecycle(initialValue = true)
    val activePlayback by container.playback.collectAsStateWithLifecycle()

    // Scrollzustände der vier Haupttabs bleiben über Tab-Wechsel erhalten
    val homeListState = rememberLazyListState()
    val discoverGridState = rememberLazyGridState()
    val watchlistGridState = rememberLazyGridState()
    val downloadsListState = rememberLazyListState()
    val historyListState = rememberLazyListState()
    val profileListState = rememberLazyListState()

    val factory = remember(container) { KairosViewModelFactory(container) }
    val homeViewModel: HomeViewModel = viewModel(factory = factory)
    val discoverViewModel: DiscoverViewModel = viewModel(factory = factory)
    val libraryViewModel: LibraryViewModel = viewModel(factory = factory)
    val profileViewModel: ProfileViewModel = viewModel(factory = factory)

    // Trakt bei bestehender Verbindung einmalig beim App-Start im Hintergrund aktualisieren
    LaunchedEffect(traktConnected) {
        if (traktConnected) {
            try {
                container.sync.refreshTrakt()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Lokale Bibliothek bleibt unabhängig nutzbar
            }
        }
    }

    val startDestination = remember {
        if (container.preferences.state.value.hasEffectiveTmdbToken) {
            KairosTab.HOME.route
        } else {
            KairosRoutes.SETUP
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentTab = KairosTab.entries.firstOrNull { it.route == currentRoute }
    val showBottomBar = currentTab != null && !inPipMode

    fun navigateToTab(tab: KairosTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openDetails(kind: MediaKind, tmdbId: Int) {
        navController.navigate(KairosRoutes.details(kind.routeValue, tmdbId))
    }

    fun openPlayer() {
        navController.navigate(KairosRoutes.PLAYER) {
            launchSingleTop = true
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(KairosColors.Background),
        containerColor = KairosColors.Background,
        bottomBar = {
            if (showBottomBar) {
                KairosBottomBar(
                    currentTab = currentTab!!,
                    onSelectTab = ::navigateToTab
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (showBottomBar) innerPadding.calculateBottomPadding() else innerPadding.calculateBottomPadding() * 0f)
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = { fadeIn(animationSpec = tween(240)) },
                exitTransition = { fadeOut(animationSpec = tween(220)) },
                popEnterTransition = { fadeIn(animationSpec = tween(240)) },
                popExitTransition = { fadeOut(animationSpec = tween(220)) }
            ) {
                composable(KairosRoutes.SETUP) {
                    var verifying by remember { mutableStateOf(false) }
                    var error by remember { mutableStateOf<String?>(null) }

                    TmdbSetupScreen(
                        isVerifying = verifying,
                        errorMessage = error,
                        onSubmitToken = { candidate ->
                            if (candidate.isBlank()) {
                                error = "Bitte einen gültigen TMDB-Token eingeben."
                                return@TmdbSetupScreen
                            }
                            scope.launch {
                                verifying = true
                                error = null
                                val ok = container.tmdb.validateToken(candidate)
                                verifying = false
                                if (ok) {
                                    container.preferences.saveTmdbToken(candidate)
                                    container.tmdb.clearCache()
                                    homeViewModel.refresh()
                                    discoverViewModel.retry()
                                    navController.navigate(KairosTab.HOME.route) {
                                        popUpTo(KairosRoutes.SETUP) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                } else {
                                    error = "TMDB hat den Token abgelehnt. Bitte API Read Access Token (v4) prüfen."
                                }
                            }
                        }
                    )
                }

                composable(KairosTab.HOME.route) {
                    HomeScreen(
                        viewModel = homeViewModel,
                        listState = homeListState,
                        isOnline = isOnline,
                        onOpenSearch = { navigateToTab(KairosTab.DISCOVER) },
                        onOpenDetails = ::openDetails,
                        onOpenDiscoverFilter = { kind, genreId ->
                            discoverViewModel.applyExternalFilter(kind, genreId)
                            navigateToTab(KairosTab.DISCOVER)
                        },
                        onOpenSetup = {
                            navController.navigate(KairosRoutes.SETUP) {
                                popUpTo(KairosTab.HOME.route) { inclusive = true }
                            }
                        }
                    )
                }

                composable(KairosTab.DISCOVER.route) {
                    DiscoverScreen(
                        viewModel = discoverViewModel,
                        gridState = discoverGridState,
                        isOnline = isOnline,
                        onOpenDetails = ::openDetails
                    )
                }

                composable(KairosTab.LIBRARY.route) {
                    LibraryScreen(
                        viewModel = libraryViewModel,
                        watchlistGridState = watchlistGridState,
                        downloadsListState = downloadsListState,
                        historyListState = historyListState,
                        onOpenDetails = ::openDetails,
                        onOpenPlayer = ::openPlayer,
                        onOpenDiscover = { navigateToTab(KairosTab.DISCOVER) }
                    )
                }

                composable(KairosTab.PROFILE.route) {
                    ProfileScreen(
                        viewModel = profileViewModel,
                        listState = profileListState,
                        onTmdbTokenUpdated = {
                            homeViewModel.refresh()
                            discoverViewModel.retry()
                        },
                        onOpenTvTransfer = { manualTvTransferOpen = true }
                    )
                }

                composable(
                    route = KairosRoutes.DETAILS_PATTERN,
                    arguments = listOf(
                        navArgument("mediaType") { type = NavType.StringType },
                        navArgument("tmdbId") { type = NavType.IntType }
                    )
                ) { entry ->
                    val kind = MediaKind.fromRoute(entry.arguments?.getString("mediaType").orEmpty())
                    val tmdbId = entry.arguments?.getInt("tmdbId") ?: 0
                    val detailsViewModel: DetailsViewModel = viewModel(
                        key = "details_${kind.routeValue}_$tmdbId",
                        factory = DetailsViewModelFactory(container, kind, tmdbId)
                    )
                    DetailsScreen(
                        viewModel = detailsViewModel,
                        onBack = { navController.popBackStack() },
                        onOpenDetails = ::openDetails,
                        onOpenPlayer = ::openPlayer
                    )
                }

                composable(KairosRoutes.PLAYER) {
                    val playback = activePlayback
                    if (playback == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        MobilePlayerScreen(
                            container = container,
                            request = playback,
                            inPipMode = inPipMode,
                            onEnterPip = onEnterPip,
                            onPlayingChanged = onPlayerPlayingChanged,
                            onClose = {
                                container.closePlayback()
                                navController.popBackStack()
                            }
                        )
                    }
                }
            }
        }
    }

    if (pendingTvSetupUrl != null || manualTvTransferOpen) {
        TvSetupTransferDialog(
            container = container,
            initialTvUrl = pendingTvSetupUrl,
            onDismiss = {
                manualTvTransferOpen = false
                onDismissTvSetup()
            }
        )
    }

    // Falls Token gelöscht wurde und kein Dev-Token vorliegt, zurück zum Setup
    LaunchedEffect(settings.hasEffectiveTmdbToken) {
        if (!settings.hasEffectiveTmdbToken && currentRoute != KairosRoutes.SETUP) {
            navController.navigate(KairosRoutes.SETUP) {
                popUpTo(0) { inclusive = true }
            }
        }
    }
}

private class KairosViewModelFactory(
    private val container: KairosAppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(HomeViewModel::class.java) -> HomeViewModel(container) as T
        modelClass.isAssignableFrom(DiscoverViewModel::class.java) -> DiscoverViewModel(container) as T
        modelClass.isAssignableFrom(LibraryViewModel::class.java) -> LibraryViewModel(container) as T
        modelClass.isAssignableFrom(ProfileViewModel::class.java) -> ProfileViewModel(container) as T
        else -> error("Unbekanntes ViewModel: ${modelClass.name}")
    }
}

private class DetailsViewModelFactory(
    private val container: KairosAppContainer,
    private val kind: MediaKind,
    private val tmdbId: Int
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        DetailsViewModel(container, kind, tmdbId) as T
}

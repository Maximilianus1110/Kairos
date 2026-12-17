package de.kairos.mobile.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.ui.graphics.vector.ImageVector
import de.kairos.mobile.R

/**
 * Die vier festen Hauptbereiche gemäß DESIGN.md Abschnitt 6.
 */
enum class KairosTab(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(
        route = "tab/home",
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    DISCOVER(
        route = "tab/discover",
        labelRes = R.string.nav_discover,
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore
    ),
    LIBRARY(
        route = "tab/library",
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.Bookmark,
        unselectedIcon = Icons.Outlined.BookmarkBorder
    ),
    PROFILE(
        route = "tab/profile",
        labelRes = R.string.nav_profile,
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.Person
    )
}

object KairosRoutes {
    const val SETUP = "setup"
    const val DETAILS_PATTERN = "details/{mediaType}/{tmdbId}"
    const val PLAYER = "player"

    fun details(mediaType: String, tmdbId: Int): String = "details/$mediaType/$tmdbId"
}

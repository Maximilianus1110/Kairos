package de.kairos.tv

import android.app.Activity
import android.content.Context

internal fun Context.hasUpdateToken(): Boolean = hasGitHubUpdateToken()

internal fun Activity.editUpdateToken(onChanged: () -> Unit = {}) = editGitHubUpdateToken(onChanged)

internal suspend fun Activity.checkUpdate(branch: String = "main"): String =
    checkChannelUpdate(KairosAppTarget.TV, branch)

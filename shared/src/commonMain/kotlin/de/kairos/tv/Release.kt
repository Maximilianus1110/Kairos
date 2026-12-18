package de.kairos.tv

import com.nuvio.tv.updater.VersionUtils

fun isUpdate(tag: String, local: String) =
    Regex("v[0-9]+[.][0-9]+[.][0-9]+").matches(tag) && VersionUtils.isRemoteNewer(tag, local)

data class ApkIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signers: Set<String>
)

fun ApkIdentity.isUpgradeOf(installed: ApkIdentity, releaseTag: String): Boolean =
    packageName == installed.packageName &&
        versionName == releaseTag.removePrefix("v") &&
        versionCode > installed.versionCode &&
        signers.isNotEmpty() &&
        signers == installed.signers

/**
 * Verifiziert ein Kanal-Update (z. B. `main` oder `dev`) über Paketname,
 * exakt übereinstimmenden Ziel-VersionCode, Monotonie und identische Signatur.
 */
fun ApkIdentity.isChannelUpgradeOf(installed: ApkIdentity, expectedVersionCode: Long): Boolean =
    packageName == installed.packageName &&
        versionCode == expectedVersionCode &&
        versionCode > installed.versionCode &&
        signers.isNotEmpty() &&
        signers == installed.signers

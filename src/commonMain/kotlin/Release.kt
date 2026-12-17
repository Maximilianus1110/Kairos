package de.kairos.tv

import com.nuvio.tv.updater.VersionUtils

fun isUpdate(tag: String, local: String) =
    Regex("v[0-9]+[.][0-9]+[.][0-9]+").matches(tag) && VersionUtils.isRemoteNewer(tag, local)

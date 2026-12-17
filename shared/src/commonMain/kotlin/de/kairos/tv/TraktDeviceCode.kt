package de.kairos.tv

class TraktDeviceCode internal constructor(
    internal val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    internal val expiresAtMs: Long,
    internal val intervalMs: Long,
    internal val clientId: String,
    internal val clientSecret: String = ""
) {
    override fun toString(): String = "TraktDeviceCode(verificationUrl=$verificationUrl)"
}

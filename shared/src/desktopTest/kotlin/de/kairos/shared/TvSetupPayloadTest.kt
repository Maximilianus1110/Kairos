package de.kairos.shared

import de.kairos.shared.model.ProviderAccountTransfer
import de.kairos.shared.model.TraktTransferCredentials
import de.kairos.shared.model.TvSetupLink
import de.kairos.shared.model.TvSetupTransferPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvSetupPayloadTest {

    @Test
    fun payloadRoundTripsAllTokensLoginsAndSettings() {
        val original = TvSetupTransferPayload(
            tmdbToken = "tmdb-v4-token",
            githubToken = "github_pat_example",
            traktCredentials = TraktTransferCredentials(
                clientId = "cid",
                clientSecret = "csec",
                accessToken = "acc",
                refreshToken = "ref",
                expiresAtMs = 1_900_000_000_000L
            ),
            providerAccounts = listOf(
                ProviderAccountTransfer("serienstream", "user@example.com", "secret123"),
                ProviderAccountTransfer("aniworld", "anime@example.com", "pw456")
            ),
            updateBranch = "dev",
            dnsMode = "QUAD9",
            autoPlayNext = false,
            nightMode = true,
            playbackSpeed = 1.25f,
            sourceSelectionMode = "ALWAYS_ASK",
            disabledProviderIds = listOf("filmo", "hdfilme")
        )

        val decoded = assertNotNull(TvSetupTransferPayload.fromJson(original.toJson()))
        assertEquals(original, decoded)
    }

    @Test
    fun intentHandoffBuildsFallbackUrlAndExtractsOnlyPrivateLanTargets() {
        val tvUrl = "http://192.168.178.42:41234/s/abc987"
        val intentUrl = TvSetupLink.buildAndroidIntentUrl(tvUrl)
        assertTrue(intentUrl.startsWith("intent://tv-setup?url="))
        assertTrue("package=de.kairos.mobile;" in intentUrl)
        assertTrue("S.browser_fallback_url=" in intentUrl)
        assertTrue("manual%3D1" in intentUrl)

        val deepLink = "kairos://tv-setup?url=http%3A%2F%2F192.168.178.42%3A41234%2Fs%2Fabc987"
        assertEquals(tvUrl, TvSetupLink.extractTvSetupUrl(deepLink))
        assertEquals(tvUrl, TvSetupLink.extractTvSetupUrl("$tvUrl?manual=1"))

        // Externe Hosts, falsche Pfade und nicht-lokale Ziele müssen abgelehnt werden.
        assertNull(TvSetupLink.extractTvSetupUrl("kairos://tv-setup?url=https%3A%2F%2Fevil.example.com%2Fs%2Fabc987"))
        assertNull(TvSetupLink.extractTvSetupUrl("http://8.8.8.8:41234/s/abc987"))
        assertNull(TvSetupLink.extractTvSetupUrl("http://192.168.1.5:41234/other/path"))
    }
}

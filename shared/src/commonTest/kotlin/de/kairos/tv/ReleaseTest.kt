package de.kairos.tv
import kotlin.test.*

class ReleaseTest {
    @Test fun stableUpdates() {
        assertTrue(isUpdate("v0.10.0", "0.9.0"))
        for (tag in listOf("v0.1.0", "v0.9.0", "v1.0.0-beta", "../main"))
            assertFalse(isUpdate(tag, "0.9.0"))
    }

    @Test fun onlyMatchingSignedUpgradeIsAccepted() {
        val installed = ApkIdentity("de.kairos.tv", "0.1.2", 3, setOf("kairos"))
        val next = installed.copy(versionName = "0.1.3", versionCode = 4)
        assertTrue(next.isUpgradeOf(installed, "v0.1.3"))
        assertFalse(next.copy(signers = setOf("other")).isUpgradeOf(installed, "v0.1.3"))
        assertFalse(next.copy(signers = emptySet()).isUpgradeOf(installed, "v0.1.3"))
        assertFalse(next.copy(packageName = "other").isUpgradeOf(installed, "v0.1.3"))
        assertFalse(next.copy(versionCode = 3).isUpgradeOf(installed, "v0.1.3"))
        assertFalse(next.isUpgradeOf(installed, "v0.1.4"))
    }

    @Test fun channelUpgradeRequiresHigherMatchingCodeAndSigner() {
        val installed = ApkIdentity("de.kairos.tv", "0.5.0", 11, setOf("kairos"))
        val devNext = installed.copy(versionName = "0.6.0-dev.14", versionCode = 10014)
        assertTrue(devNext.isChannelUpgradeOf(installed, 10014))
        assertFalse(devNext.isChannelUpgradeOf(installed, 10015))
        assertFalse(devNext.copy(versionCode = 11).isChannelUpgradeOf(installed, 11))
        assertFalse(devNext.copy(signers = setOf("tampered")).isChannelUpgradeOf(installed, 10014))
        assertFalse(devNext.copy(packageName = "de.kairos.mobile").isChannelUpgradeOf(installed, 10014))
    }
}

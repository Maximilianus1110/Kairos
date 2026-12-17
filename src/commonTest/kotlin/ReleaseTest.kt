package de.kairos.tv
import kotlin.test.*

class ReleaseTest {
    @Test fun stableUpdates() {
        assertTrue(isUpdate("v0.10.0", "0.9.0"))
        for (tag in listOf("v0.1.0", "v0.9.0", "v1.0.0-beta", "../main"))
            assertFalse(isUpdate(tag, "0.9.0"))
    }
}

package de.kairos.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QrCodeGeneratorTest {

    @Test
    fun encodesLanSetupUrlIntoValidVersion3Matrix() {
        val url = "http://192.168.178.42:49152/s/k7m2p9"
        val qr = QrCodeGenerator.encode(url)
        // 36 Bytes -> Version 3 (29x29)
        assertEquals(29, qr.size)

        // Suchmuster oben links (7x7 Rahmen + 3x3 Kern)
        for (i in 0..6) {
            assertTrue(qr.get(i, 0), "Top-left finder top border at x=$i")
            assertTrue(qr.get(i, 6), "Top-left finder bottom border at x=$i")
            assertTrue(qr.get(0, i), "Top-left finder left border at y=$i")
            assertTrue(qr.get(6, i), "Top-left finder right border at y=$i")
        }
        assertTrue(qr.get(3, 3), "Top-left finder center")
        assertFalse(qr.get(7, 0), "Top-left separator")
        assertFalse(qr.get(0, 7), "Top-left separator")

        // Festes dunkles Modul bei (8, size - 8)
        assertTrue(qr.get(8, qr.size - 8))

        // Timing-Muster (Zeile 6 & Spalte 6)
        assertTrue(qr.get(8, 6))
        assertFalse(qr.get(9, 6))
        assertTrue(qr.get(10, 6))
        assertTrue(qr.get(6, 8))
        assertFalse(qr.get(6, 9))
        assertTrue(qr.get(6, 10))
    }

    @Test
    fun scalesUpToVersion6ForLongerUrls() {
        val longUrl = "http://192.168.178.123:54321/s/abcdefgh?device=google-tv-living-room-4k-hdr"
        val qr = QrCodeGenerator.encode(longUrl)
        assertTrue(qr.size in listOf(37, 41))
        assertTrue(qr.get(8, qr.size - 8))
    }
}

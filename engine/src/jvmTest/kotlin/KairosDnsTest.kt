package de.kairos.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class KairosDnsTest {

    @Test
    fun parsesDohJsonARecordsAndClampsTtl() {
        val json = """
            {
              "Status": 0,
              "Answer": [
                {"name": "example.org", "type": 5, "TTL": 300, "data": "alias.example.org."},
                {"name": "alias.example.org", "type": 1, "TTL": 20, "data": "93.184.216.34"},
                {"name": "alias.example.org", "type": 1, "TTL": 900, "data": "93.184.216.35"}
              ]
            }
        """.trimIndent()
        val result = KairosDohDns.parseDohJson(json)
        assertNotNull(result)
        assertEquals(listOf("93.184.216.34", "93.184.216.35"), result.addresses.map { it.hostAddress })
        // TTL unter 60s wird auf 60s geklemmt
        assertEquals(60_000L, result.ttlMs)
    }

    @Test
    fun returnsNullOnEmptyOrInvalidDohPayload() {
        assertNull(KairosDohDns.parseDohJson("""{"Status":3}"""))
        assertNull(KairosDohDns.parseDohJson("not json"))
    }
}

package dev.hopline.p2p.relay

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RelayMapTest {
    private val heroku = "https://permalan-relay-us-dc67cf0360c9.herokuapp.com"

    private fun withProperties(relays: String?, token: String?, block: () -> Unit) {
        val previousRelays = System.getProperty("hopline.relays")
        val previousToken = System.getProperty("hopline.relay.token")
        if (relays == null) System.clearProperty("hopline.relays") else System.setProperty("hopline.relays", relays)
        if (token == null) System.clearProperty("hopline.relay.token") else System.setProperty("hopline.relay.token", token)
        try {
            block()
        } finally {
            if (previousRelays == null) System.clearProperty("hopline.relays") else System.setProperty("hopline.relays", previousRelays)
            if (previousToken == null) System.clearProperty("hopline.relay.token") else System.setProperty("hopline.relay.token", previousToken)
        }
    }

    @Test
    fun `built-in tokens go only to the built-in relay that owns them`() {
        withProperties(relays = null, token = null) {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
            for (n0 in RelayMap.N0_PUBLIC_RELAYS) assertNull(RelayMap.tokenFor(n0))
            assertNull(RelayMap.tokenFor("https://evil.example"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("$heroku/"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("$heroku/some/path"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("wss://permalan-relay-us-dc67cf0360c9.herokuapp.com:443/relay"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("HTTPS://PERMALAN-RELAY-US-DC67CF0360C9.HEROKUAPP.COM"))
            assertNull(RelayMap.tokenFor("${heroku}evil.example"))
        }
    }

    @Test
    fun `configured relay list gets its token and nothing else`() {
        withProperties(relays = "http://127.0.0.1:18080", token = "t") {
            assertEquals("t", RelayMap.tokenFor("http://127.0.0.1:18080"))
            assertEquals("t", RelayMap.tokenFor("http://127.0.0.1:18080/"))
            assertNull(RelayMap.tokenFor(RelayMap.N0_PUBLIC_RELAYS.first()))
            assertNull(RelayMap.tokenFor("http://127.0.0.1:18081"))
            assertNull(RelayMap.tokenFor("https://evil.example"))
        }
    }

    @Test
    fun `built-in relay keeps its built-in token when the property is not set`() {
        withProperties(relays = "http://127.0.0.1:18080,$heroku", token = null) {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
            assertNull(RelayMap.tokenFor("http://127.0.0.1:18080"))
            assertNull(RelayMap.tokenFor(RelayMap.N0_PUBLIC_RELAYS.first()))
        }
        withProperties(relays = "http://127.0.0.1:18080", token = "t") {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
        }
    }

    @Test
    fun `choose prefers the relay in the PC's region for near ties`() {
        val latencies = linkedMapOf(heroku to 40L, "https://euc1-1.relay.n0.iroh.link" to 45L)
        assertEquals(heroku, RelayMap.choose(latencies, "America/New_York"))
        assertEquals("https://euc1-1.relay.n0.iroh.link", RelayMap.choose(latencies, "Europe/Madrid"))
        val clear = linkedMapOf(heroku to 30L, "https://euc1-1.relay.n0.iroh.link" to 120L)
        assertEquals(heroku, RelayMap.choose(clear, "Europe/Madrid"))
    }

    @Test
    fun `relay in the PC's timezone wins a near tie`() {
        // 30 vs 40 ms is 10 ms apart, inside max(15 ms, 15 %): EU wins from Madrid even though use1 is faster.
        val latencies = linkedMapOf<String, Long?>("use1" to 30L, "euc1" to 40L)
        assertEquals("euc1", RelayMap.choose(latencies, "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(latencies, "America/New_York"))
        assertEquals("use1", RelayMap.choose(latencies, "Asia/Tokyo"))
    }

    @Test
    fun `timezone regions map to relay regions`() {
        val latencies = linkedMapOf<String, Long?>("euc1" to 30L, "aps1" to 40L)
        assertEquals("aps1", RelayMap.choose(latencies, "Asia/Tokyo"))
        assertEquals("aps1", RelayMap.choose(latencies, "Australia/Sydney"))
        assertEquals("aps1", RelayMap.choose(latencies, "Pacific/Auckland"))
        assertEquals("euc1", RelayMap.choose(latencies, "Africa/Cairo"))
        assertEquals("euc1", RelayMap.choose(latencies, "America/New_York"))
    }

    @Test
    fun `n0 relay URLs are matched by region and other relays have no region`() {
        val n0 = linkedMapOf<String, Long?>(
            "https://use1-1.relay.n0.iroh.link" to 30L,
            "https://euc1-1.relay.n0.iroh.link" to 40L,
        )
        assertEquals("https://euc1-1.relay.n0.iroh.link", RelayMap.choose(n0, "Europe/Madrid"))
        val custom = linkedMapOf<String, Long?>(
            "https://relay.example.com" to 30L,
            "https://use1-1.relay.n0.iroh.link" to 40L,
        )
        assertEquals("https://use1-1.relay.n0.iroh.link", RelayMap.choose(custom, "America/New_York"))
    }

    @Test
    fun `a clearly faster relay wins regardless of timezone`() {
        assertEquals("use1", RelayMap.choose(linkedMapOf("euc1" to 200L, "use1" to 40L), "Europe/Madrid"))
        // 200 vs 240 ms is 20 %, outside the 15 % band.
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to 200L, "euc1" to 240L), "Europe/Madrid"))
        // 200 vs 230 ms is 15 %, inside the band.
        assertEquals("euc1", RelayMap.choose(linkedMapOf("use1" to 200L, "euc1" to 230L), "Europe/Madrid"))
        // 10 vs 24 ms is inside the 15 ms floor, 10 vs 26 ms is outside it.
        assertEquals("euc1", RelayMap.choose(linkedMapOf("use1" to 10L, "euc1" to 24L), "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to 10L, "euc1" to 26L), "Europe/Madrid"))
    }

    @Test
    fun `none answered uses the first relay`() {
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to null, "euc1" to null), "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(linkedMapOf("euc1" to null, "use1" to 40L), "Europe/Madrid"))
        assertNull(RelayMap.choose(emptyMap(), "Europe/Madrid"))
    }
}

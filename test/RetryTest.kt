package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test

class RetryTest {
    private fun errors(online: Boolean, heard: Boolean) = (1..10_000).takeWhile { Retry.load(it, online, heard) }

    @Test fun waitsForTheInternetWithoutAnError() {
        assertEquals(10_000, errors(online = false, heard = false).size)
        assertEquals(10_000, errors(online = false, heard = true).size)
    }

    @Test fun deadSourceIsGivenUpSoonerThanAnInterruptedOne() {
        assertEquals(10_000L, errors(online = true, heard = false).sumOf(Retry::delayMs))
        assertEquals(60_000L, errors(online = true, heard = true).sumOf(Retry::delayMs))
    }

    @Test fun retriesOftenAtFirstAndRarelyAfterALongOutage() {
        assertEquals(listOf(1000L, 2000L, 3000L, 4000L, 5000L, 5000L), (1..6).map(Retry::delayMs))
        assertEquals(15_000L, Retry.delayMs(131))
        assertTrue((1..130).sumOf(Retry::delayMs) >= Retry.WAIT_MS)
    }

    private fun view(kind: String, items: Int, more: Boolean = false, type: String = "Snimak") = Finder.View("k", "Lista", "https://a", kind,
        List(items) { Pipes.Entry("t$it", "https://a/$it", type, "", "") }, if (more) Pipes.More { throw IllegalStateException() } else null)

    @Test fun onlyLongListsAskBeforeTheDownload() {
        assertFalse(many(view("Lista", 30)))
        assertTrue(many(view("Lista", 31)))
        assertTrue(many(view("Lista", 20, more = true)))
        // Only the loaded page of a channel is saved, so its other pages do not count.
        assertFalse(many(view("Kanal", 30, more = true)))
        assertTrue(many(view("RSS", 200, type = "Podcast")))
        assertFalse(many(view("Kanal", 50, type = "Lista")))
    }
}

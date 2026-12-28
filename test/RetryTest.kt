package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test

class RetryTest {
    @Test fun deadSourceIsGivenUpSoonerThanLostNetwork() {
        assertEquals(4, (1..20).takeWhile { Retry.load(it, true) }.size)
        assertEquals(8, (1..20).takeWhile { Retry.load(it, false) }.size)
    }

    @Test fun interruptedSongGetsMoreAttemptsThanOneThatNeverStarted() {
        assertEquals(1, (0..20).takeWhile { Retry.again(it, false) }.size)
        assertEquals(3, (0..20).takeWhile { Retry.again(it, true) }.size)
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

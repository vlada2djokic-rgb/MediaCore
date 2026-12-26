package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test

class SongBufferTest {
    private val sec = 1_000_000L

    @Test fun onlyUnmeteredWifiGetsThreeMinutes() {
        assertEquals(180 * sec, SongBuffer.target(true, false))
        assertEquals(90 * sec, SongBuffer.target(true, true))
        assertEquals(90 * sec, SongBuffer.target(false, true))
        assertEquals(90 * sec, SongBuffer.target(false, false))
        assertEquals(500_000_000L, SongBuffer.CACHE_BYTES)
    }

    @Test fun startAndRebufferUsePlayoutTime() {
        assertFalse(SongBuffer.ready(2_499_999, 1f, false))
        assertTrue(SongBuffer.ready(2_500_000, 1f, false))
        assertFalse(SongBuffer.ready(7_999_999, 1f, true))
        assertTrue(SongBuffer.ready(8 * sec, 1f, true))
        assertFalse(SongBuffer.ready(8 * sec, 2f, true))
        assertTrue(SongBuffer.ready(16 * sec, 2f, true))
    }

    @Test fun refillsInBatchesAndReactsToNetworkChanges() {
        fun load(seconds: Int, wifi: Boolean, filling: Boolean) =
            SongBuffer.load(0, seconds * sec, SongBuffer.target(wifi, !wifi), true, filling, 0)
        assertTrue(load(179, true, true))
        assertFalse(load(180, true, true))
        assertFalse(load(179, true, false))
        assertTrue(load(164, true, false))
        assertFalse(load(130, false, true))
        assertFalse(load(90, false, true))
        assertTrue(load(90, true, false))
        assertTrue(load(74, false, false))
    }

    @Test fun onlyTheFollowingTracksOwnDurationCountsTowardPreload() {
        // 40s remaining in the first track, plus the first 14 or 15s of its successor.
        assertTrue(SongBuffer.load(-40 * sec, 54 * sec, SongBuffer.WIFI_US, true, true, 0))
        assertFalse(SongBuffer.load(-40 * sec, 55 * sec, SongBuffer.WIFI_US, true, true, 0))
        assertFalse(SongBuffer.load(-40 * sec, 40 * sec, SongBuffer.WIFI_US, false, true, 0))
        assertFalse(SongBuffer.load(0, 15 * sec, SongBuffer.WIFI_US, false, true, 0))
        assertFalse(SongBuffer.load(0, 21 * sec, SongBuffer.WIFI_US, true, true, SongBuffer.MEMORY_LIMIT))
        assertTrue(SongBuffer.load(0, sec, SongBuffer.WIFI_US, true, true, SongBuffer.MEMORY_LIMIT))
    }

    @Test fun bufferedWaveIsClippedToCurrentSongAndClearsOnSeek() {
        assertEquals(0f, SongBuffer.fraction(0, 20, 0), 0f)
        assertEquals(.5f, SongBuffer.fraction(15, 50, 100), 0f)
        assertEquals(0f, SongBuffer.fraction(65, 50, 100), 0f)
        assertEquals(1f, SongBuffer.fraction(20, 130, 100), 0f)
    }
}

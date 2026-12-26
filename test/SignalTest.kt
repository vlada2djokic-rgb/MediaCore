package rs.mediacore.alpha

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class SignalTest {
    private fun pcm(frames: Int, value: Int): ByteBuffer =
        ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(frames) { putShort(value.toShort()); putShort((-value).toShort()) }
            flip()
        }

    @Test fun rmsKeepsSilenceAndMissingDataSeparate() {
        val wave = Envelope("one", 7600)
        val signal = pcm(4800, 16000)
        wave.accept(signal, 0, 48000, 2)
        assertEquals(0, signal.position())
        wave.accept(pcm(4800, 0), 1_000_000, 48000, 2)
        val bars = wave.bars()
        assertEquals(1f, bars[0], .001f)
        assertEquals(-1f, bars[4], 0f)
        assertEquals(0f, bars[10], 0f)
    }

    @Test fun seekingDoesNotMoveExistingSamples() {
        val wave = Envelope("two", 7600)
        wave.accept(pcm(4800, 16000), 5_000_000, 48000, 2)
        wave.accept(pcm(4800, 8000), 2_000_000, 48000, 2)
        val before = wave.bars()
        assertEquals(.5f, before[20], .001f)
        assertEquals(1f, before[50], .001f)
        wave.accept(pcm(4800, 8000), 2_000_000, 48000, 2)
        assertArrayEquals(before, wave.bars(), 0f)
    }

    @Test fun liveWindowFollowsSound() {
        val live = Envelope("radio", 0)
        live.accept(pcm(48000, 32767), 0, 48000, 2)
        assertTrue(live.bars().last() > 0)
        live.accept(pcm(48000, 0), 1_000_000, 48000, 2)
        assertEquals(0f, live.bars().last(), 0f)
    }

    @Test fun duplicateComparisonRespectsRequestedFormat() {
        val d = Download(1, "https://test/a", "a:128:m4a", "Song", "", "", "", false, false, 1)
        assertTrue(sameFormat(d, wishes[1]))
        assertFalse(sameFormat(d, wishes.first()))
        assertFalse(sameFormat(d, wishes.last()))
        assertTrue(sameFormat(d.copy(mp3 = true), wishes.first()))
        assertTrue(sameFormat(d.copy(choice = "a:160:opus"), wishes.last()))
        assertTrue(sameFormat(d.copy(choice = "v:720:mp4+", video = true), wishes[3]))
        assertFalse(sameFormat(d.copy(choice = "v:720:mp4+", video = true), wishes[2]))
    }

    @Test fun podcastsPreserveTheOriginal() {
        val episode = Pipes.Entry("Example","https://example.org/1","Podcast","","")
        assertEquals("", preference(episode, wishes[2]).key)
    }
}

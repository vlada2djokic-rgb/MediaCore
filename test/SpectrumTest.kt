package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class SpectrumTest {
    @Test fun newAndExistingSettings() {
        assertEquals(WaveMode.DYNAMIC, WaveMode.saved(null))
        assertEquals(WaveMode.DYNAMIC, WaveMode.saved("invalid"))
        for (m in WaveMode.entries) {
            assertEquals(m, WaveMode.saved(m.name))
            assertEquals(m, m.next().next().next().next())
        }
    }

    @Test fun separatesBassVocalsTrebleAndSilence() {
        val fft = Spectrum()
        for (rate in listOf(8000, 44100, 48000, 96000, 192000)) {
            fun peak(freq: Int): Int {
                for (i in fft.input.indices) fft.input[i] = (.6 * sin(2 * PI * i * freq / rate)).toFloat()
                fft.analyze(rate)
                assertTrue(fft.levels.all { it in 0f..1f })
                assertTrue(fft.levels.max() > .75f)
                return fft.levels.indices.maxBy { fft.levels[it] }
            }
            val bass = peak(100)
            val voice = peak(1000)
            val treble = peak(min(3000, rate / 3))
            assertTrue(bass < voice && voice < treble)
            fft.input.fill(0f)
            fft.analyze(rate)
            assertTrue(fft.levels.all { it == 0f })
        }
    }

    @Test fun timelineBufferFollowsAudiblePositionAndSeeks() {
        val source = PcmWindow()
        val out = FloatArray(Spectrum.N)
        val data = ByteBuffer.allocate(48000 * 4 + 4).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(42)
        repeat(48000) { data.putShort(0); data.putShort(if (it < 24000) 8192 else -16384) }
        data.flip()
        data.position(4)
        source.push(data, 0, 48000, 2)
        assertEquals(4, data.position())
        assertEquals(48000, source.read(150, false, out))
        assertTrue(out.all { it == .25f })
        assertEquals(48000, source.read(800, false, out))
        assertTrue(out.all { it == -.5f })
        assertEquals(0, source.read(3000, false, out))
        source.push(data, 20_000_000, 48000, 2)
        assertEquals(0, source.read(800, false, out))
        assertEquals(48000, source.read(20150, false, out))
        source.clear()
        assertEquals(0, source.read(20150, false, out))
    }

    @Test fun radioWrapsAndKeepsLatestSamples() {
        val ring = PcmWindow()
        val out = FloatArray(Spectrum.N)
        repeat(4) { n ->
            val input = ByteBuffer.allocate(48000 * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(48000) { input.putShort((n * 4096).toShort()) }
            input.flip()
            // Android PCM data stays little-endian even if the buffer view defaults to big-endian.
            input.order(ByteOrder.BIG_ENDIAN)
            ring.push(input, n * 1_000_000L, 48000, 1)
        }
        assertEquals(48000, ring.read(0, true, out))
        assertTrue(out.all { it == .375f })
        assertEquals(0, ring.read(100, false, out))
    }
}

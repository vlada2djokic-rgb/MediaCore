package rs.mediacore.alpha

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

enum class WaveMode {
    DYNAMIC, SPECTRUM, MIRROR, STATIC;

    fun next() = entries[(ordinal + 1) % entries.size]
    companion object {
        fun saved(key: String?) = entries.firstOrNull { it.name == key } ?: DYNAMIC
    }
}

/**
 * Short stereo history from the active player. The renderer often writes hundreds of
 * milliseconds ahead. Read the samples around the audible position, not the newest ones.
 * One producer (audio renderer), one reader (FFT worker). Never block playback.
 */
class PcmWindow {
    companion object {
        val listening = AtomicReference<PcmWindow?>(null)
        private const val SIZE = 131072
        private const val MASK = SIZE - 1
    }
    private val samples = IntArray(SIZE)
    private var written = 0L
    private var endUs = 0L
    private var rate = 0
    @Volatile private var generation = 0

    fun clear() {
        generation++
        written = 0
        rate = 0
        generation++
    }

    fun push(input: ByteBuffer, timeUs: Long, hz: Int, channels: Int) {
        if (hz !in 8000..384000 || channels !in 1..32) return
        val stride = channels * 2
        val frames = input.remaining() / stride
        if (frames == 0) return
        val little = input.order() == ByteOrder.LITTLE_ENDIAN
        generation++
        if (hz != rate || abs(timeUs - endUs) > 60_000) written = 0
        rate = hz
        var cursor = written.toInt()
        var p = input.position()
        repeat(frames) {
            val a = input.getShort(p)
            val b = if (channels > 1) input.getShort(p + 2) else a
            val left = if (little) a else java.lang.Short.reverseBytes(a)
            val right = if (little) b else java.lang.Short.reverseBytes(b)
            samples[cursor++ and MASK] = (left.toInt() shl 16) or (right.toInt() and 65535)
            p += stride
        }
        written += frames
        endUs = timeUs + frames * 1_000_000L / hz
        generation++
    }

    /** Returns the sampling rate, or zero when there is no current window yet. */
    fun read(positionMs: Long, live: Boolean, out: FloatArray): Int {
        val stamp = generation
        if ((stamp and 1) != 0) return 0
        val hz = rate
        val total = written
        if (total < out.size || hz <= 0) return 0
        val behind = if (live) 0L else (endUs - positionMs * 1000) * hz / 1_000_000
        if (!live && (behind < -hz / 5 || behind > SIZE)) return 0
        val end = total - max(0L, behind - out.size / 2)
        if (end < out.size || end - out.size < total - SIZE) return 0
        var cursor = (end - out.size).toInt()
        var l = 0L
        var r = 0L
        // Select the stronger channel to avoid cancellation on opposite-phase stereo.
        for (i in out.indices step 8) {
            val pair = samples[(cursor + i) and MASK]
            l += abs(pair shr 16)
            r += abs(pair.toShort().toInt())
        }
        for (i in out.indices) {
            val pair = samples[cursor++ and MASK]
            out[i] = (if (l >= r) pair shr 16 else pair.toShort().toInt()) / 32768f
        }
        return if (stamp == generation) hz else 0
    }
}

/** Hann-windowed radix-2 FFT. Reuse all arrays, including the frequency mapping. */
class Spectrum {
    companion object {
        const val N = 2048
        const val BANDS = 38
    }
    val input = FloatArray(N)
    val levels = FloatArray(BANDS)
    private val real = FloatArray(N)
    private val imag = FloatArray(N)
    private val order = IntArray(N) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(N)) }
    private val hann = FloatArray(N) { (.5 - .5 * cos(2 * PI * it / (N - 1))).toFloat() }
    private val cosine = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val sine = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    private val edges = IntArray(BANDS + 1)
    private var sampleRate = 0

    fun analyze(hz: Int) {
        if (hz <= 0) { levels.fill(0f); return }
        if (sampleRate != hz) {
            sampleRate = hz
            val limit = min(N / 2, 18000 * N / hz).coerceAtLeast(BANDS + 1)
            edges[0] = 1
            for (i in 1..BANDS) {
                val bin = ((limit + 6.0).div(7).pow(i.toDouble() / BANDS) * 7 - 6).roundToInt()
                edges[i] = bin.coerceIn(edges[i-1] + 1, limit - BANDS + i)
            }
        }
        for (i in input.indices) real[order[i]] = input[i] * hann[i]
        imag.fill(0f)
        var span = 2
        while (span <= N) {
            val half = span / 2
            val stride = N / span
            for (base in 0 until N step span) {
                for (j in 0 until half) {
                    val i = base + j
                    val k = i + half
                    val c = cosine[j * stride]
                    val s = sine[j * stride]
                    val x = real[k] * c - imag[k] * s
                    val y = real[k] * s + imag[k] * c
                    real[k] = real[i] - x
                    imag[k] = imag[i] - y
                    real[i] += x
                    imag[i] += y
                }
            }
            span *= 2
        }
        for (band in levels.indices) {
            var power = 0f
            for (i in edges[band] until edges[band+1]) power += real[i]*real[i] + imag[i]*imag[i]
            val db = 10f * log10(max(1e-10f, power * (16f / (N*N))))
            levels[band] = ((db + 68f) / 63f).coerceIn(0f, 1f)
        }
    }
}

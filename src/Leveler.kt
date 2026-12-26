package rs.mediacore.alpha

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.*

/**
 * Integrated loudness in LUFS after ITU-R BS.1770: a filter that follows the ear, then the average of
 * 400 ms blocks without the quiet ones. Bass-heavy and bright songs are compared fairly this way.
 */
class Loudness(rate: Int, private val channels: Int) {
    private val b = DoubleArray(6)
    private val a = DoubleArray(4)
    private val past = DoubleArray(channels * 4)
    private val length = rate * 2 / 5
    private var frames = 0
    private var sum = 0.0
    private val energy = DoubleArray(160)
    private val count = IntArray(160)
    /** 0 until something audible was heard. */
    @Volatile var level = 0f; private set
    @Volatile var seconds = 0f; private set

    init {
        var k = tan(PI * 1681.974450955533 / rate); var q = 0.7071752369554196
        val high = 10.0.pow(3.999843853973347 / 20); val mid = high.pow(0.4996667741545416); var n = 1 + k / q + k * k
        b[0] = (high + mid * k / q + k * k) / n; b[1] = 2 * (k * k - high) / n; b[2] = (high - mid * k / q + k * k) / n
        a[0] = 2 * (k * k - 1) / n; a[1] = (1 - k / q + k * k) / n
        k = tan(PI * 38.13547087602444 / rate); q = 0.5003270373238773; n = 1 + k / q + k * k
        b[3] = 1.0; b[4] = -2.0; b[5] = 1.0
        a[2] = 2 * (k * k - 1) / n; a[3] = (1 - k / q + k * k) / n
    }
    fun add(channel: Int, value: Double) {
        val i = channel * 4
        val x = b[0] * value + past[i]
        past[i] = b[1] * value - a[0] * x + past[i + 1]; past[i + 1] = b[2] * value - a[1] * x
        val y = b[3] * x + past[i + 2]
        past[i + 2] = b[4] * x - a[2] * y + past[i + 3]; past[i + 3] = b[5] * x - a[3] * y
        sum += y * y
        if (channel == channels - 1 && ++frames == length) close()
    }
    /** Called after a jump in the sound. The measurement so far stays. */
    fun rest() { past.fill(0.0); frames = 0; sum = 0.0 }

    private fun lufs(power: Double) = -0.691 + 10 * log10(power)
    private fun close() {
        val power = sum / length
        frames = 0; sum = 0.0
        if (power <= 0 || lufs(power) < -70) return
        val at = ((lufs(power) + 70) * 2).toInt().coerceIn(0, energy.size - 1)
        energy[at] += power; count[at]++
        val gate = ((lufs(energy.sum() / count.sum()) - 10 + 70) * 2).toInt().coerceAtLeast(0)
        var total = 0.0; var blocks = 0
        for (i in gate until energy.size) { total += energy[i]; blocks += count[i] }
        if (blocks > 0) level = lufs(total / blocks).toFloat()
        seconds += .4f
    }
}

/**
 * Brings songs to a similar loudness. The first time a song plays, it is measured on the way and
 * corrected gently. The result is stored, so later the right volume is there from the first second.
 */
@OptIn(UnstableApi::class)
class Leveler : BaseAudioProcessor() {
    companion object {
        private const val TARGET = -16f
        private const val CHUNK = 64
        @Volatile var on = true
        /** Correction in dB. A song is never raised much, because that also raises its noise. */
        fun correction(level: Float, seconds: Float, known: Boolean): Float = when {
            level == 0f || !known && seconds < 1f -> 0f
            // A quiet intro says little about the rest of the song.
            !known && seconds < 10f -> (TARGET - level).coerceIn(-14f, 0f)
            else -> (TARGET - level).coerceIn(-14f, 6f)
        }
    }
    private class Start(val level: Float, val gain: Float?)
    @Volatile private var start: Start? = null
    @Volatile private var meter: Loudness? = null
    private var known = 0f
    private var limit = 1f
    private var jump = true

    /** Correction in use, in dB. */
    @Volatile var gain = 0f; private set
    /** Keeps the correction taken over from a crossfade until this player has measured something itself. */
    private var handed = false

    /**
     * A new song begins.
     * @param level stored loudness, or 0
     * @param from correction with which the song is already heard, or null
     */
    fun begin(level: Float, from: Float? = null) { start = Start(level, from) }
    /** What was measured so far, or 0 when the song was not heard long enough. */
    fun measured(needed: Float): Float = meter?.let { if (start == null && it.seconds >= needed) it.level else 0f } ?: 0f

    override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (format.encoding == C.ENCODING_PCM_16BIT) format else AudioProcessor.AudioFormat.NOT_SET

    private var format: AudioProcessor.AudioFormat? = null
    /** After a seek the song is the same, so its measurement stays. */
    override fun onFlush() {
        if (format != inputAudioFormat) { format = inputAudioFormat; meter = null } else meter?.rest()
        jump = true
    }

    override fun queueInput(input: ByteBuffer) {
        val bytes = input.remaining()
        if (bytes == 0) return
        val rate = inputAudioFormat.sampleRate; val channels = inputAudioFormat.channelCount
        start?.let { known = it.level; meter = Loudness(rate, channels); handed = it.gain != null; if (it.gain != null) gain = it.gain; start = null }
        val m = meter ?: Loudness(rate, channels).also { meter = it }
        val out = replaceOutputBuffer(bytes)
        val enabled = on
        // Keep measuring known tracks for the longest interval requested by Transitions.
        val measure = enabled && (known >= 0f || m.seconds < 60f)
        if (!measure && (!enabled || known == TARGET) && gain == 0f) {
            out.put(input)
            out.flip()
            return
        }
        val release = 1f / (rate * .15f)
        var left = bytes / 2 / channels
        while (left > 0) {
            val part = min(left, CHUNK)
            left -= part
            val wanted = if (!enabled) 0f else if (known < 0) correction(known, 0f, true) else if (handed && m.seconds < 1f) gain else correction(m.level, m.seconds, false)
            // Slow enough not to be heard as a change of volume, faster when something is too loud.
            val step = part.toFloat() / rate * (if (known < 0 || !enabled) 30f else if (wanted < gain) 12f else 1.5f)
            gain = if (jump) wanted else if (wanted > gain) min(wanted, gain + step) else max(wanted, gain - step)
            jump = false
            val factor = 10f.pow(gain / 20)
            repeat(part) {
                val at = input.position()
                var peak = 0f
                for (c in 0 until channels) { val v = input.getShort(at + c * 2) / 32768f; if (measure) m.add(c, v.toDouble()); peak = max(peak, abs(v)) }
                // Raised peaks would otherwise be cut off and crackle.
                limit = min(1f, limit + release)
                if (gain > 0 && peak * factor * limit > .98f) limit = .98f / (peak * factor)
                val f = if (gain > 0) factor * limit else factor
                for (c in 0 until channels) out.putShort((input.getShort(at + c * 2) * f).roundToInt().coerceIn(-32768, 32767).toShort())
                input.position(at + channels * 2)
            }
        }
        out.flip()
    }
}

@OptIn(UnstableApi::class)
class LevelRenderers(context: Context, private val leveler: Leveler, private val waveform: Boolean = false) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).setAudioProcessors(arrayOf(leveler)).build().let { if (waveform) MeteredSink(it) else it }
}

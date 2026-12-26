package rs.mediacore.alpha

import android.media.MediaFormat
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.math.*

/** RMS of actual decoded samples, divided into time slots. Replaying a slot replaces it
 * rather than increasing its weight. Missing data remains distinct from silence. */
class Envelope(val id: String, val durationMs: Long) {
    companion object { const val BARS = 76; private const val PARTS = 12 }
    private val slots = AtomicIntegerArray(BARS * PARTS)
    @Volatile private var tail = -1L
    @Volatile var complete = false
    @Volatile var scanning = false

    fun accept(input: ByteBuffer, startUs: Long, rate: Int, channels: Int) {
        if (rate <= 0 || channels !in 1..32 || complete || startUs < 0) return
        val frames = input.remaining() / (channels * 2)
        val unit = if (durationMs > 0) max(1L, durationMs * 1000 / slots.length()) else 10_000L
        val little = input.order() == ByteOrder.LITTLE_ENDIAN
        var frame = 0
        while (frame < frames) {
            val us = startUs + frame * 1_000_000L / rate
            val slot = us / unit
            if (durationMs > 0 && slot >= slots.length()) break
            val end = min(frames, frame + max(1, (((unit - us % unit) * rate + 999999) / 1_000_000).toInt()))
            var sum = 0L
            var count = 0
            // Sample both channels, even for out-of-phase stereo. No buffer copies or position changes.
            var f = frame
            while (f < end) {
                var p = input.position() + f * channels * 2
                repeat(channels) {
                    val v = input.getShort(p)
                    val x = (if (little) v else java.lang.Short.reverseBytes(v)).toInt()
                    sum += x.toLong() * x
                    count++
                    p += 2
                }
                f += 4
            }
            val index = (slot % slots.length()).toInt()
            val energy = (sum / count).toInt() + 1
            if (durationMs <= 0 || energy > slots.get(index)) slots.set(index, energy)
            tail = slot
            frame = end
        }
    }

    fun bars(): FloatArray {
        val first = if (durationMs > 0) 0 else ((tail + 1) % slots.length()).toInt()
        val result = FloatArray(BARS) { i ->
            var sum = 0L
            var n = 0
            repeat(PARTS) { j ->
                val energy = slots.get((first + i * PARTS + j) % slots.length())
                if (energy > 0) { sum += energy - 1; n++ }
            }
            if (n == 0) -1f else sqrt(sum.toFloat() / n)
        }
        val peak = result.maxOrNull()!!.coerceAtLeast(1f)
        for (i in result.indices) if (result[i] >= 0) result[i] /= peak
        return result
    }
}

/** The main renderer only. Stream offsets keep timestamps relative to the current song. */
@OptIn(UnstableApi::class)
class MeteredSink(delegate: AudioSink) : ForwardingAudioSink(delegate) {
    private var pcm: Format? = null
    private var offset = 0L
    private var retry = false

    override fun flush() {
        retry = false
        PcmWindow.listening.get()?.clear()
        super.flush()
    }
    override fun configure(format: Format, bufferSize: Int, channels: IntArray?) {
        super.configure(format, bufferSize, channels)
        pcm = format.takeIf { it.pcmEncoding == C.ENCODING_PCM_16BIT && it.sampleMimeType == "audio/raw" }
    }
    override fun setOutputStreamOffsetUs(offsetUs: Long) {
        super.setOutputStreamOffsetUs(offsetUs)
        offset = offsetUs
    }
    override fun handleBuffer(buffer: ByteBuffer, timeUs: Long, count: Int): Boolean {
        val f = pcm
        val active = Waves.active
        // Media3 may retry the unconsumed part of a buffer. Capture each block only once.
        if (f != null && !retry && buffer.hasRemaining()) {
            if (active != null && !active.complete) active.accept(buffer, timeUs - offset, f.sampleRate, f.channelCount)
            PcmWindow.listening.get()?.push(buffer, timeUs - offset, f.sampleRate, f.channelCount)
        }
        val consumed = super.handleBuffer(buffer, timeUs, count)
        retry = !consumed
        return consumed
    }
}

object Waves {
    // At most 48 small envelopes in process memory. No audio or URL is written to disk.
    private val cache = android.util.LruCache<Pair<String, Long>, Envelope>(48)
    @Volatile var active: Envelope? = null
    fun select(id: String, duration: Long) {
        val length = duration.coerceAtLeast(0)
        if (active?.id == id && active?.durationMs == length) return
        val key = id to length
        active = if (id.isEmpty()) null else if (length == 0L) Envelope(id, 0)
            else cache.get(key) ?: Envelope(id, length).also { cache.put(key, it) }
    }

    /** Only precompute short local audio. Never open an internet stream a second time. */
    suspend fun fill(track: Track, wave: Envelope) {
        if (track.video || wave.durationMs !in 1L..900_000L || wave.complete ||
            track.uri.substringBefore(':') !in listOf("file", "content", "android.resource")) return
        val power = Hub.app.getSystemService(PowerManager::class.java)
        if (power.isPowerSaveMode) return
        delay(800)
        withContext(Dispatchers.IO) {
            try {
                decodePcm(Hub.app, Uri.parse(track.uri), { !isActive || wave !== active }) { format, buffer, us, _ ->
                    wave.accept(buffer, us, format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                }
                wave.complete = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Unseekable or unsupported: the playback sink still measures it. */ }
        }
    }
}

@Composable fun Main.waveBars(allowScan: Boolean): FloatArray {
    val t = Now.track
    val duration = Now.duration
    val wave = Waves.active?.takeIf { it.id == t.uri && (it.durationMs == duration || it.durationMs == 0L) }
    var loaded by remember(wave) { mutableStateOf(false) }
    LaunchedEffect(wave, allowScan) {
        if (wave != null && allowScan && !wave.scanning) {
            wave.scanning = true
            try { Waves.fill(t, wave); loaded = true } finally { wave.scanning = false }
        }
    }
    // Reuse the playback position pulse. No timer on the audio thread or while paused.
    return remember(wave, loaded, if (wave?.complete == true) 0L else Now.position) {
        wave?.bars() ?: FloatArray(Envelope.BARS) { -1f }
    }
}

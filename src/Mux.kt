package rs.mediacore.alpha

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer

/** Copies encoded picture and sound into one file without quality loss. */
object Mux {
    private class Source(file: File, prefix: String) {
        val extractor = MediaExtractor()
        val format: MediaFormat
        var track = -1
        var start = 0L
        init {
            try {
                extractor.setDataSource(file.path)
                val index = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true }
                    ?: throw IOException("No $prefix track")
                extractor.selectTrack(index)
                format = extractor.getTrackFormat(index)
            } catch (e: Exception) { extractor.release(); throw e }
        }
    }

    fun join(picture: File?, sound: File?, target: File, ext: String, stopped: () -> Boolean) {
        val sources = mutableListOf<Source>()
        var muxer: MediaMuxer? = null
        try {
            picture?.let { sources += Source(it, "video/") }
            sound?.let { sources += Source(it, "audio/") }
            // A direct video file carries its own sound.
            if (sound == null && picture != null) runCatching { Source(picture, "audio/") }.onSuccess { sources += it }
            val out = MediaMuxer(target.path, when (ext) {
                "webm" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                "ogg" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            })
            muxer = out
            var room = 1 shl 20
            sources.forEach {
                it.track = out.addTrack(it.format)
                if (it.format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) room = maxOf(room, it.format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            out.start()
            // Playlist segments may start at a nonzero time. Move both tracks by the same amount.
            val origin = sources.minOf { it.extractor.sampleTime.coerceAtLeast(0) }
            var buffer = ByteBuffer.allocateDirect(maxOf(room, 4 shl 20))
            val info = MediaCodec.BufferInfo()
            var written = 0L
            while (true) {
                if (stopped()) throw InterruptedIOException()
                val next = sources.filter { it.extractor.sampleTime >= 0 }.minByOrNull { it.extractor.sampleTime } ?: break
                val x = next.extractor
                if (x.sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(x.sampleSize.toInt() + 4096)
                val n = x.readSampleData(buffer, 0)
                if (n < 0) break
                val key = if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, n, (x.sampleTime - origin).coerceAtLeast(0), key)
                out.writeSampleData(next.track, buffer, info)
                written++
                x.advance()
            }
            if (written == 0L) throw IOException("No samples")
            out.stop()
        } catch (e: Exception) {
            target.delete()
            throw if (e is IOException) e else IOException("Cannot join tracks", e)
        } finally {
            runCatching { muxer?.release() }
            sources.forEach { it.extractor.release() }
        }
    }
}

package rs.mediacore.alpha

import android.content.Context
import android.media.*
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.*
import java.io.*

/** Exports a library track to an MP3 file that the user picked. Continues when the screen is closed. */
fun export(source: Track, target: Uri, rate: Int) {
    if (Hub.busy) { Hub.say("Sačekaj završetak prethodnog zadatka"); return }
    Hub.busy = true
    Hub.status = text("Pravi MP3…")
    val tags = Hub.info[source.uri]
    Hub.scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val temp = File.createTempFile("export", ".mp3", Hub.app.cacheDir)
                try {
                    val cover = tags?.image?.takeIf { it.startsWith("file:") }?.let { File(Uri.parse(it).path!!) }
                    transcode(Hub.app, Uri.parse(source.uri), temp, rate, source.title.substringBeforeLast('.'), tags?.artist.orEmpty(), cover, { false }) { p -> Hub.scope.launch { Hub.status = "MP3 • $p%" } }
                    Hub.app.contentResolver.openOutputStream(target, "wt")!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
                } finally { temp.delete() }
            }.onFailure { runCatching { DocumentsContract.deleteDocument(Hub.app.contentResolver, target) } }
        }
        Hub.busy = false
        Hub.status = ""
        Hub.say(if (result.isSuccess) "MP3 je sačuvan" else "Konverzija nije uspela. Proveri format i slobodan prostor.")
    }
}

/** Decodes any supported audio and writes a tagged MP3. */
fun transcode(context: Context, source: Uri, target: File, rate: Int, title: String, artist: String, cover: File?, stopped: () -> Boolean, progress: (Int) -> Unit) {
    var complete = false
    try {
        var shown = -1
        target.outputStream().buffered(1 shl 16).use { out ->
            out.write(id3(title, artist, cover))
            var encoder: Encoder? = null
            try {
                decodePcm(context, source, stopped) { fmt, pcm, timestamp, length ->
                    val e = encoder ?: run {
                        val channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (channels !in 1..2) throw IOException("Channels: $channels")
                        Encoder(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels, rate, out).also { encoder = it }
                    }
                    e.push(pcm)
                    if (length > 0) {
                        val p = (timestamp * 100 / length).toInt().coerceIn(0, 100)
                        if (p != shown) { shown = p; progress(p) }
                    }
                }
            } finally { encoder?.close() }
        }
        complete = true
    } finally {
        if (!complete) target.delete()
    }
}

fun decodePcm(context: Context, source: Uri, stopped: () -> Boolean, consume: (MediaFormat, java.nio.ByteBuffer, Long, Long) -> Unit) {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        ex.setDataSource(context, source, null)
        val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("No audio")
        ex.selectTrack(i)
        val f = ex.getTrackFormat(i)
        val length = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 0
        val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        codec = c
        c.configure(f, null, null, 0)
        c.start()
        val info = MediaCodec.BufferInfo()
        var eos = false
        var frames = 0
        while (true) {
            if (stopped()) throw InterruptedIOException()
            if (!eos) {
                val ix = c.dequeueInputBuffer(10000)
                if (ix >= 0) {
                    val n = ex.readSampleData(c.getInputBuffer(ix)!!, 0)
                    eos = n < 0
                    c.queueInputBuffer(ix, 0, n.coerceAtLeast(0), ex.sampleTime.coerceAtLeast(0), if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (!eos) ex.advance()
                }
            }
            val ox = c.dequeueOutputBuffer(info, 10000)
            if (ox < 0) continue
            if (info.size > 0) {
                val format = c.outputFormat
                if (format.containsKey(MediaFormat.KEY_PCM_ENCODING) && format.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) throw IOException("PCM")
                consume(format, c.getOutputBuffer(ox)!!, info.presentationTimeUs, length)
                frames++
            }
            c.releaseOutputBuffer(ox, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        if (frames == 0) throw IOException("No sound")
    } finally {
        codec?.release()
        ex.release()
    }
}

/** ID3v2.3 header with title, artist and cover, which other players read. */
fun id3(title: String, artist: String, cover: File?): ByteArray {
    val body = ByteArrayOutputStream()
    fun frame(id: String, data: ByteArray) {
        body.write(id.toByteArray(Charsets.ISO_8859_1))
        for (s in listOf(24, 16, 8, 0)) body.write(data.size ushr s and 0xff)
        body.write(0); body.write(0); body.write(data)
    }
    fun text(id: String, value: String) {
        if (value.isNotBlank()) frame(id, byteArrayOf(1, 0xff.toByte(), 0xfe.toByte()) + value.toByteArray(Charsets.UTF_16LE))
    }
    text("TIT2", title)
    text("TPE1", artist)
    cover?.takeIf { it.length() in 1..2_000_000 }?.let { frame("APIC", byteArrayOf(0) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0) + it.readBytes()) }
    if (body.size() == 0) return ByteArray(0)
    val n = body.size()
    return "ID3".toByteArray() + byteArrayOf(3, 0, 0, (n ushr 21 and 0x7f).toByte(), (n ushr 14 and 0x7f).toByte(), (n ushr 7 and 0x7f).toByte(), (n and 0x7f).toByte()) + body.toByteArray()
}

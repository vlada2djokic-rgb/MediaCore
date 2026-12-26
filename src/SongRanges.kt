package rs.mediacore.alpha

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import java.io.EOFException
import java.io.IOException

/**
 * A paused extractor can still receive megabytes in socket buffers. On servers supporting
 * ranges, fetch small blocks of the next song and larger blocks of the current one. Keep
 * one logical resource for the cache and extractor, including after a seek or cache miss.
 */
@OptIn(UnstableApi::class)
internal class SongRanges(private val source: DataSource, private val current: (Uri) -> Boolean) : DataSource by source {
    private lateinit var request: DataSpec
    private var position = 0L
    private var end = 0L
    private var blockEnd = 0L
    private var ranged = false

    override fun open(dataSpec: DataSpec): Long {
        request = dataSpec
        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) Long.MAX_VALUE else position + dataSpec.length
        ranged = false
        if (dataSpec.length in 1..blockSize()) return source.open(dataSpec)
        return openBlock()
    }

    private fun blockSize() = if (current(request.uri)) 512L * 1024 else 64L * 1024

    private fun openBlock(): Long {
        val count = minOf(end - position, blockSize())
        val block = request.subrange(position - request.position, count)
        try {
            source.open(block)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            if (e.responseCode != 416) throw e
            return unbounded()
        }
        val header = source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
            ?.value?.firstOrNull()
        val range = header?.let { CONTENT_RANGE.matchEntire(it) } ?: return unbounded()
        val start = range.groupValues[1].toLongOrNull()
        val last = range.groupValues[2].toLongOrNull()
        val size = range.groupValues[3].toLongOrNull()
        if (start != position || last == null || size == null || last < position || last >= size) {
            throw IOException("Invalid audio range")
        }
        end = minOf(end, size)
        blockEnd = minOf(end, position + count, last + 1)
        ranged = true
        return end - position
    }

    /** Sources that ignore Range must be read once, without skipping the prefix on every block. */
    private fun unbounded(): Long {
        source.close()
        ranged = false
        return source.open(request.subrange(position - request.position))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!ranged) return source.read(buffer, offset, length)
        if (position == end) return C.RESULT_END_OF_INPUT
        if (position == blockEnd) {
            source.close()
            openBlock()
            if (!ranged) return source.read(buffer, offset, length)
        }
        val read = source.read(buffer, offset, minOf(length.toLong(), blockEnd - position).toInt())
        if (read == C.RESULT_END_OF_INPUT) throw EOFException("Incomplete audio range")
        position += read
        return read
    }

    private companion object {
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)
    }
}

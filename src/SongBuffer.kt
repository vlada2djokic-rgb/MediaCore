package rs.mediacore.alpha

/** Durations in media microseconds, except for the two startup thresholds (playout time). */
internal object SongBuffer {
    const val CACHE_BYTES = 500_000_000L
    const val NEXT_US = 15_000_000L
    const val WIFI_US = 180_000_000L
    const val MOBILE_US = 90_000_000L
    const val MEMORY_LIMIT = 24 * 1024 * 1024

    fun target(wifi: Boolean, metered: Boolean) = if (wifi && !metered) WIFI_US else MOBILE_US

    fun ready(bufferUs: Long, speed: Float, rebuffer: Boolean): Boolean =
        bufferUs >= ((if (rebuffer) 8_000_000L else 2_500_000L) * speed).toLong()

    // A negative position means that the queue has already advanced its loader to a
    // following song. The total includes what remains of the playing song.
    fun load(positionUs: Long, bufferUs: Long, targetUs: Long, playing: Boolean,
             filling: Boolean, bytes: Int): Boolean {
        if (bytes >= MEMORY_LIMIT && bufferUs >= 8_000_000L) return false
        if (positionUs < 0) {
            return bufferUs < 8_000_000L || (playing && bufferUs + positionUs < NEXT_US)
        }
        // Refill in batches instead of waking the connection for each small deficit.
        val limit = if (playing) targetUs else NEXT_US
        return bufferUs < if (filling || !playing) limit else limit - 15_000_000L
    }

    fun fraction(position: Long, buffered: Long, duration: Long): Float =
        if (duration <= 0 || buffered <= position) 0f else buffered.coerceAtMost(duration).toFloat() / duration
}

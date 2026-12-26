package rs.mediacore.alpha

import android.os.*
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** Position worth returning to, or 0. Short items and those heard almost to the end start over. */
fun resumeAt(at: Long, length: Long) = if (length < 600_000 || at < 30_000 || at > length - maxOf(60_000, length / 33)) 0 else at

/** Measures listening time, remembers where long items were left and overlaps the end of one local song with the start of the next. */
@OptIn(UnstableApi::class)
class Transitions(val service: Playback, val player: ExoPlayer, private val leveler: Leveler) : Runnable, Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var overlap: ExoPlayer? = null
    private var overlapLevel: Leveler? = null
    /** Last known position and length of the item in [lastId]. */
    private var spot = 0L
    private var length = 0L
    private var expected = -1
    private var base = 1f
    private var previous = 0L
    private var lastId = ""
    private var pending = 0L
    /** Time spent on the current item. It counts as played after 10 seconds, so skipping does not count. */
    private var spent = 0L
    private var counted = false
    private var retry = 0
    private var retryTask: Runnable? = null
    private val prefs = service.store

    init { player.addListener(this); handler.post(this) }

    private fun count() {
        val now = SystemClock.elapsedRealtime()
        if (Hub.privateMode) {
            previous = 0
            pending = 0
            spent = 0
            if (lastId != player.currentMediaItem?.mediaId.orEmpty()) counted = false
            lastId = player.currentMediaItem?.mediaId.orEmpty()
            look()
            return
        }
        if (previous > 0) { val step = (now - previous).coerceIn(0, 1500); pending += step; spent += step }
        val id = player.currentMediaItem?.mediaId.orEmpty()
        val listened = !counted && lastId.isNotEmpty() && spent >= 10_000
        if (listened || pending >= 15_000 || id != lastId || !player.isPlaying) {
            if (lastId.isNotEmpty() && pending > 0 && Hub.loaded) {
                val add = pending
                if (id == lastId) look()
                val level = leveler.measured(minOf(60f, length / 2500f)).takeIf { length > 0 && it != 0f }
                Hub.update(lastId) {
                    val tags = it.copy(heard = it.heard + add, plays = it.plays + if (listened) 1 else 0, played = if (listened) System.currentTimeMillis() else it.played, level = level ?: it.level)
                    // A few seconds after a wrong tap must not erase the place.
                    if (spent < 5000 || length <= 0) tags else tags.copy(at = resumeAt(spot, length), length = length)
                }
                Hub.elapsed += add
                Daily.add(add)
                if (listened) counted = true
                pending = 0
            }
        }
        if (id != lastId) { spent = 0; counted = false; pending = 0 }
        lastId = id
        look()
        previous = if (player.isPlaying) now else 0
    }
    private fun look() { spot = player.currentPosition; length = if (player.isCurrentMediaItemLive) 0 else player.duration.coerceAtLeast(0) }
    private fun reset() {
        if (overlap != null) { overlap?.release(); overlap = null; overlapLevel = null; player.volume = base }
        expected = -1
    }
    private fun local(t: MediaItem?) = t != null && t.localConfiguration?.uri?.scheme in listOf("file", "content", "android.resource") && t.mediaMetadata.mediaType != MediaMetadata.MEDIA_TYPE_VIDEO

    override fun run() {
        count()
        val id = player.currentMediaItem?.mediaId
        if (id != null && player.isPlaying) Skips.next(id, player.currentPosition, player.duration)?.let { to ->
            val from = player.currentPosition
            player.seekTo(to)
            Hub.say("Preskočen označeni deo", "Vrati") { Skips.undo(id, from); if (player.currentMediaItem?.mediaId == id) player.seekTo(from) }
        }
        val period = prefs.getInt("cross", 0) * 1000L
        val left = player.duration - player.currentPosition
        val next = player.nextMediaItemIndex
        if (period == 0L || SleepTimer.atEnd || !player.isPlaying || left > period + 2000 || left < 0 || next < 0 || next == player.currentMediaItemIndex || player.playbackParameters.speed != 1f || player.duration < period * 2 || !local(player.currentMediaItem) || !local(player.getMediaItemAt(next))) {
            reset()
        } else {
            if (expected != next) {
                reset(); base = player.volume; expected = next
                val level = Leveler().also { it.begin(Hub.info[player.getMediaItemAt(next).mediaId]?.level ?: 0f) }
                overlapLevel = level
                overlap = ExoPlayer.Builder(service, LevelRenderers(service, level)).setAudioAttributes(AudioAttributes.DEFAULT, false).build().apply { volume = 0f; setMediaItem(player.getMediaItemAt(next)); prepare() }
            }
            val aux = overlap
            if (left <= period && aux != null && aux.playbackState == Player.STATE_READY) {
                if (!aux.playWhenReady) aux.play()
                val blend = (1f - left.toFloat() / period).coerceIn(0f, 1f)
                player.volume = base * (1f - blend); aux.volume = base * blend
            }
        }
        // Nothing to measure while paused. onIsPlayingChanged starts the clock again.
        if (player.isPlaying || overlap != null) handler.postDelayed(this, when { overlap != null -> 80L; Skips.on || period > 0L && left <= period + 4000 -> 500L; else -> 1000L })
    }
    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
        val other = overlap
        val pos = other?.currentPosition ?: 0L
        val match = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && expected == player.currentMediaItemIndex && other?.currentMediaItem?.mediaId == item?.mediaId
        val heard = if (match) overlapLevel?.gain else null
        reset()
        // The same item after a repeat or a changed queue keeps its measurement.
        val fresh = item?.mediaId != lastId
        count(); retry = 0; cancelRetry()
        val tags = Hub.info[item?.mediaId]
        if (fresh) leveler.begin(tags?.level ?: 0f, heard)
        if (match && pos > 0) player.seekTo(pos)
        else if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && (tags?.at ?: 0) > 0 && player.currentPosition < 1000) {
            player.seekTo(tags!!.at)
            Hub.say(text("Nastavljeno od ") + clock(tags.at), "Od početka") { if (player.currentMediaItem?.mediaId == item?.mediaId) player.seekTo(0) }
        }
    }
    override fun onIsPlayingChanged(value: Boolean) {
        count()
        handler.removeCallbacks(this)
        if (value) { retry = 0; handler.post(this) } else reset()
    }
    private fun cancelRetry() { retryTask?.let { handler.removeCallbacks(it) }; retryTask = null }
    override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) { if (!ready) cancelRetry() }
    override fun onPlayerError(error: PlaybackException) {
        if (error.errorCode !in listOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)) return
        val item = player.currentMediaItem ?: return
        if (item.localConfiguration?.uri?.scheme != "https") return
        if (retry >= 4) { Hub.say("Veza je prekinuta. Proveri internet pa pritisni reprodukciju."); return }
        cancelRetry()
        retryTask = Runnable { if (player.playWhenReady && player.currentMediaItem == item && player.playbackState == Player.STATE_IDLE) player.prepare() }
        handler.postDelayed(retryTask!!, 2000L shl retry++)
    }
    fun finish() { count(); previous = 0; pending = 0; reset(); handler.removeCallbacksAndMessages(null); player.removeListener(this) }
}

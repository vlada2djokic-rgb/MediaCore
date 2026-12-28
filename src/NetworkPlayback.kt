package rs.mediacore.alpha

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.EOFException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private fun networkCode(code: Int) = code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
    code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

@OptIn(UnstableApi::class)
private fun Throwable.isNetworkFailure() = generateSequence(this) { it.cause }.any {
    when (it) {
        is SocketException, is SocketTimeoutException, is UnknownHostException, is EOFException -> true
        is HttpDataSource.InvalidResponseCodeException -> it.responseCode in setOf(408, 500, 502, 503, 504)
        is DataSourceException -> networkCode(it.reason)
        else -> false
    }
}

/** How long to insist. With a working connection the fault is in the source, so the queue should move on soon. */
internal object Retry {
    /** @param heard whether this item was already playing, so an interruption is more likely than a dead address */
    fun load(errors: Int, online: Boolean, heard: Boolean) = !online || errors <= if (heard) 14 else 4
    fun delayMs(errors: Int) = if (errors > LONG) 15_000L else (errors * 1000L).coerceIn(0L, 5000L)
    /** Failed items in a row after which the queue stops. */
    const val ITEMS = 3
    /** Playback pauses after waiting this long, so the phone can sleep. */
    const val WAIT_MS = 10 * 60_000L
    private const val LONG = 130
}

/** Keeps the player buffering for as long as there is no internet. After an error the player would be idle, and then Media3
 * removes the notification and the service leaves the foreground. Android may not let it return from the background. */
@OptIn(UnstableApi::class)
internal class StreamLoadErrors(private val network: AudioNetwork) : DefaultLoadErrorHandlingPolicy() {
    /** The current item was already playing. */
    @Volatile var heard = false

    // Only getRetryDelayMsFor decides when to give up.
    override fun getMinimumLoadableRetryCount(dataType: Int) = Int.MAX_VALUE

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (!network.connected || info.exception.isNetworkFailure()) {
            network.doubt()
            return if (Retry.load(info.errorCount, network.validated, heard)) Retry.delayMs(info.errorCount) else C.TIME_UNSET
        }
        if (info.errorCount > super.getMinimumLoadableRetryCount(info.mediaLoadData.dataType)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(info)
    }
}

/** Continues the current item after an interruption and tells the listener what the player waits for. */
@OptIn(UnstableApi::class)
internal class NetworkPlayback(private val player: ExoPlayer, private val network: AudioNetwork, private val errors: StreamLoadErrors) : Player.Listener {
    private val handler = Handler(player.applicationLooper)
    private var attempts = 0
    private var waiting = false
    /** The last item that was ready to play. */
    private var played: MediaItem? = null
    private var current: MediaItem? = null
    /** The last error was left to the caller, because the source does not answer over a working connection. */
    var gaveUp = false
        private set

    private val notice = object : Runnable {
        override fun run() {
            if (!network.validated) Hub.say(label("Nema interneta. Reprodukcija se nastavlja kad se veza vrati.", "No internet. Playback continues when the connection returns."))
            else handler.postDelayed(this, NOTICE_MS)
        }
    }
    private val rest = Runnable {
        player.pause()
        Hub.say(label("Dugo nema interneta. Reprodukcija je pauzirana.", "No internet for a long time. Playback is paused."))
    }

    init { player.addListener(this) }

    /** Prepares the player again in the same call, so its session never shows an idle player. Returns false when the item should be given up. */
    fun recover(error: PlaybackException, item: MediaItem): Boolean {
        gaveUp = false
        if (!remote(item)) return false
        // The live stream went on during the interruption.
        val late = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
            generateSequence<Throwable>(error) { it.cause }.any { it is HlsPlaylistTracker.PlaylistStuckException || it is HlsPlaylistTracker.PlaylistResetException }
        if (late) {
            if (attempts++ >= 3) return false
            player.seekToDefaultPosition()
            player.prepare()
            return true
        }
        // Without a network every reading error counts, but a damaged file does not.
        if (!networkCode(error.errorCode) && !error.isNetworkFailure() && (network.connected || error.errorCode !in 2000..2999)) return false
        if (!player.playWhenReady) return true
        // The loader already waits for the internet, so an error without it is rare and must not repeat for ever.
        if (attempts++ >= if (network.validated) 1 else 3) {
            gaveUp = true
            return false
        }
        player.prepare()
        return true
    }

    private fun remote(item: MediaItem?): Boolean {
        val uri = item?.localConfiguration?.uri ?: return false
        return uri.scheme in listOf("https", "http") || Streams.owns(uri)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        val item = player.currentMediaItem
        if (current != item) {
            current = item
            attempts = 0
        }
        if (player.playbackState == Player.STATE_READY) {
            played = item
            attempts = 0
            // Only the end of a wait proves that the network works. The rest may come from the buffer.
            if (waiting) network.works()
        }
        errors.heard = item != null && item == played
        val wait = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING && remote(item)
        if (wait == waiting) return
        waiting = wait
        handler.removeCallbacks(notice)
        handler.removeCallbacks(rest)
        if (wait) {
            handler.postDelayed(notice, NOTICE_MS)
            handler.postDelayed(rest, Retry.WAIT_MS)
        }
    }

    fun close() {
        player.removeListener(this)
        handler.removeCallbacksAndMessages(null)
    }

    private companion object { const val NOTICE_MS = 4000L }
}

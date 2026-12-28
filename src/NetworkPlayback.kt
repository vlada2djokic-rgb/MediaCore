package rs.mediacore.alpha

import android.content.Context
import android.os.Handler
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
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
    fun load(errors: Int, online: Boolean) = errors <= if (online) 4 else 8
    /** @param played whether this item was already heard, so an interruption is more likely than a dead address */
    fun again(attempts: Int, played: Boolean) = attempts < if (played) 3 else 1
    /** Failed items in a row after which the queue stops. */
    const val ITEMS = 3
}

/** Keep Media3 buffering through a short outage, with its playback notification and wake lock. */
@OptIn(UnstableApi::class)
internal class StreamLoadErrors(private val online: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {
    private val attempts = 8
    override fun getMinimumLoadableRetryCount(dataType: Int) = attempts

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (info.exception.isNetworkFailure()) {
            return if (Retry.load(info.errorCount, online())) (info.errorCount * 1000L).coerceAtMost(5000L)
            else C.TIME_UNSET
        }
        if (info.errorCount > super.getMinimumLoadableRetryCount(info.mediaLoadData.dataType)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(info)
    }
}

/** Reprepare the current item if a temporary failure outlasts the loader's retries. */
@OptIn(UnstableApi::class)
internal class NetworkPlayback(context: Context, private val player: ExoPlayer, private val network: AudioNetwork) : Player.Listener {
    private val handler = Handler(player.applicationLooper)
    private val wake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaCore:reconnect").apply { setReferenceCounted(false) }
    private var pending: MediaItem? = null
    private var attempts = 0
    private var told = false
    /** The last item that was ready to play. */
    private var played: MediaItem? = null
    /** The last error was left to the caller, because the source does not answer over a working connection. */
    var gaveUp = false
        private set
    private val retry = Runnable {
        if (pending != null && player.currentMediaItem == pending && player.playWhenReady &&
            player.playbackState == Player.STATE_IDLE && player.playerError != null && network.connected) {
            attempts++
            player.prepare()
        }
    }

    init {
        player.addListener(this)
        network.onConnection = ::connectionRestored
    }

    /** Returns false when the item should be given up. */
    fun recover(error: PlaybackException, item: MediaItem): Boolean {
        gaveUp = false
        val uri = item.localConfiguration?.uri ?: return false
        if (uri.scheme !in listOf("https", "http") && !Streams.owns(uri)) return false
        if (!networkCode(error.errorCode) && !error.isNetworkFailure()) {
            cancel()
            return false
        }
        if (!player.playWhenReady) {
            cancel()
            return true
        }
        if (pending != item) {
            cancel()
            pending = item
            if (!wake.isHeld) wake.acquire(60_000L)
        }
        handler.removeCallbacks(retry)
        if (network.connected && Retry.again(attempts, played == item)) handler.postDelayed(retry, 2000L shl attempts)
        else if (network.validated) {
            cancel()
            gaveUp = true
            return false
        } else if (!told) {
            told = true
            Hub.say(label("Nema interneta. Reprodukcija se nastavlja kad se veza vrati.", "No internet. Playback continues when the connection returns."))
        }
        return true
    }

    private fun connectionRestored() {
        if (pending == null) return
        attempts = 0
        handler.removeCallbacks(retry)
        handler.post(retry)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player.playbackState == Player.STATE_READY) played = player.currentMediaItem
        if (pending != null && (!player.playWhenReady || player.currentMediaItem != pending ||
            events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
            (player.playbackState == Player.STATE_IDLE && player.playerError == null) ||
            player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED)) cancel()
    }

    private fun cancel() {
        handler.removeCallbacks(retry)
        pending = null
        attempts = 0
        told = false
        if (wake.isHeld) wake.release()
    }

    fun close() {
        network.onConnection = null
        player.removeListener(this)
        cancel()
    }
}

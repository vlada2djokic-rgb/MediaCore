package rs.mediacore.alpha

import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Callable

/** Pauses playback later. It belongs to the player, so closing the screen does not cancel it. */
object SleepTimer {
    private val handler = Handler(Looper.getMainLooper())
    private val fire = Runnable { until = 0; player?.pause() }
    var player: ExoPlayer? = null
    /** Moment of the pause in [SystemClock.elapsedRealtime], or 0. */
    var until by mutableLongStateOf(0L)
        private set
    var atEnd by mutableStateOf(false)
        private set

    fun set(minutes: Int) {
        clear()
        until = SystemClock.elapsedRealtime() + minutes * 60_000L
        handler.postDelayed(fire, minutes * 60_000L)
    }
    @OptIn(UnstableApi::class)
    fun endOfTrack() { clear(); atEnd = true; player?.pauseAtEndOfMediaItems = true }
    @OptIn(UnstableApi::class)
    fun clear() { handler.removeCallbacks(fire); until = 0; atEnd = false; player?.pauseAtEndOfMediaItems = false }
}

@OptIn(UnstableApi::class)
class Playback : MediaLibraryService() {
    private lateinit var networkState: AudioNetwork
    private lateinit var recovery: NetworkPlayback
    private lateinit var transitions: Transitions
    private lateinit var session: MediaLibrarySession
    val store by lazy { getSharedPreferences("library", 0) }

    companion object { var eq by mutableStateOf<Equalizer?>(null) }

    /** Reads the database, so call it from [Catalog.serial]. */
    private fun catalog(): List<Track> {
        val rows = Catalog.get(this).entries().all().map { Track(it.uri, it.title ?: "", it.kind ?: "") }
        return listOf(Hub.demo) + rows.filterNot { it.video }
    }
    private fun find(words: String): List<Track> {
        val parts = normalize(words).split(" ").filter { it.isNotBlank() }
        val tags = Catalog.get(this).entries().info().associateBy { it.uri }
        return catalog().filter { t -> normalize(t.title + " " + tags[t.uri]?.artist.orEmpty() + " " + tags[t.uri]?.album.orEmpty()).let { full -> parts.all { it in full } } }
    }

    inner class Browse : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.uid != applicationInfo.uid && !controller.isTrusted && controller.packageName != "com.google.android.projection.gearhead") return MediaSession.ConnectionResult.reject()
            return super.onConnect(session, controller)
        }
        private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build()

        override fun onGetLibraryRoot(s: MediaLibrarySession, c: MediaSession.ControllerInfo, p: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder("root", "MediaCore"), p))

        override fun onGetChildren(s: MediaLibrarySession, c: MediaSession.ControllerInfo, id: String, page: Int, size: Int, p: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.submit(Callable {
                val hearts = store.getStringSet("hearts", emptySet())!!
                val all = when (id) {
                    "root" -> listOf(folder("hearts", text("Omiljeno")), folder("downloads", text("Preuzeto")), folder("all", text("Sve")))
                    "hearts" -> catalog().filter { it.uri in hearts }.map { it.item() }
                    "downloads" -> catalog().filter { it.downloaded }.map { it.item() }
                    "all" -> catalog().map { it.item() }
                    else -> return@Callable LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                }
                LibraryResult.ofItemList(all.drop((page.toLong() * size).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()).take(size.coerceAtLeast(0)), p)
            }, Catalog.serial)

        override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> {
            if (c.uid == applicationInfo.uid && items.all { it.localConfiguration != null }) return Futures.immediateFuture(items)
            return Futures.submit(Callable {
                val words = items.singleOrNull()?.requestMetadata?.searchQuery
                if (words != null) find(words).take(100).map { it.item() }
                else { val known = catalog().associateBy { it.uri }; items.mapNotNull { known[it.mediaId]?.item() } }
            }, Catalog.serial)
        }

        /** A car or watch sends one item. Continue with the rest of the library after it. */
        override fun onSetMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: List<MediaItem>, index: Int, position: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val only = items.singleOrNull()
            if (c.uid == applicationInfo.uid || only == null || only.requestMetadata.searchQuery != null) return super.onSetMediaItems(s, c, items, index, position)
            return Futures.submit(Callable {
                val all = catalog()
                val at = all.indexOfFirst { it.uri == only.mediaId }
                if (at < 0) MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0) else MediaSession.MediaItemsWithStartPosition(all.drop(at).take(200).map { it.item() }, 0, position)
            }, Catalog.serial)
        }
    }

    fun bindEq(id: Int) {
        if (id <= 0) return
        runCatching { eq?.release() }
        eq = null
        runCatching {
            val e = Equalizer(0, id)
            for (i in 0 until e.numberOfBands.toInt()) e.setBandLevel(i.toShort(), store.getInt("band$i", 0).toShort())
            e.enabled = store.getBoolean("eq", false)
            eq = e
        }
    }

    override fun onCreate() {
        super.onCreate()
        Hub.start(this)
        val http = DefaultHttpDataSource.Factory().setUserAgent(Pipes.USER_AGENT).setConnectTimeoutMs(12000).setReadTimeoutMs(15000)
        val sources = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), Streams)
        networkState = AudioNetwork(this)
        val buffers = SongLoadControl(networkState)
        val leveler = Leveler()
        val loadErrors = StreamLoadErrors(networkState)
        val media = SongSources(sources, loadErrors)
        val player = ExoPlayer.Builder(this, LevelRenderers(this, leveler, waveform = true))
            .setMediaSourceFactory(media).setLoadControl(buffers)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            // Only a network source needs a Wi-Fi lock.
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        recovery = NetworkPlayback(player, networkState, loadErrors)
        player.addListener(object : Player.Listener {
            private var refused = ""
            private var tries = 0
            /** Items skipped in a row without a sound. */
            private var skipped = 0
            override fun onAudioSessionIdChanged(id: Int) = bindEq(id)
            override fun onEvents(player: Player, events: Player.Events) {
                buffers.updateQueue(player as ExoPlayer)
                Waves.select(player.currentMediaItem?.mediaId.orEmpty(), if (player.isCurrentMediaItemLive) 0L else player.duration)
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                media.currentUri = item?.localConfiguration?.uri
                val local = item?.localConfiguration?.uri?.scheme in listOf("file", "content", "android.resource")
                player.setWakeMode(if (local || item == null) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
                if (item?.mediaId != refused) { refused = ""; tries = 0 }
                if (!Hub.privateMode) store.edit().putString("last", item?.mediaId ?: return).apply()
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) skipped = 0 }
            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.clear()
            }
            override fun onPlayerError(error: PlaybackException) {
                val item = player.currentMediaItem ?: return
                val uri = item.localConfiguration?.uri
                if (recovery.recover(error, item)) return
                if (Streams.owns(uri)) Streams.forget(uri!!)
                if (Streams.owns(uri) && !recovery.gaveUp) {
                    if (refused != item.mediaId) { refused = item.mediaId; tries = 0 }
                    if (player.playWhenReady && tries++ < 3) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (player.playWhenReady && player.currentMediaItem == item &&
                                player.playbackState == Player.STATE_IDLE && player.playerError === error) player.prepare()
                        }, 600L * tries)
                        return
                    }
                }
                // One broken item must not stop the queue, but a queue without a single working item must end.
                val most = if (recovery.gaveUp) minOf(Retry.ITEMS, player.mediaItemCount) else player.mediaItemCount
                if (player.hasNextMediaItem() && player.playWhenReady && ++skipped < most) {
                    Hub.say(text("Preskočeno: ") + (item.mediaMetadata.title ?: ""))
                    player.seekToNextMediaItem()
                    player.prepare()
                } else { skipped = 0; Hub.say(if (Streams.owns(uri)) "Izvor trenutno ne odgovara. Pokušaj ponovo." else "Ne mogu da otvorim snimak. Proveri fajl ili vezu.") }
            }
        })
        SleepTimer.player = player
        transitions = Transitions(this, player, leveler)
        bindEq(player.audioSessionId)
        val open = android.app.PendingIntent.getActivity(this, 0, android.content.Intent(this, Main::class.java).setAction(Main.PLAYER).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        session = MediaLibrarySession.Builder(this, player, Browse()).setSessionActivity(open).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        SleepTimer.clear()
        SleepTimer.player = null
        transitions.finish()
        recovery.close()
        networkState.close()
        Waves.active = null
        runCatching { eq?.release() }
        eq = null
        session.player.release()
        session.release()
        super.onDestroy()
    }
}

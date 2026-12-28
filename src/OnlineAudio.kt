package rs.mediacore.alpha

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.*
import java.io.File

internal fun MediaItem?.isSongStream(): Boolean {
    if (this == null || mediaMetadata.mediaType != MediaMetadata.MEDIA_TYPE_MUSIC) return false
    return mediaId.startsWith("https://", true) || mediaId.startsWith("http://", true)
}

/** Observe only the default network and only for the lifetime of the playback service. */
internal class AudioNetwork(context: Context) : ConnectivityManager.NetworkCallback() {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    @Volatile var targetUs = SongBuffer.MOBILE_US
        private set
    @Volatile var connected = manager.activeNetwork != null
        private set
    /** Android has reached the internet over this network. */
    @Volatile var validated = false
        private set
    @Volatile private var active: Network? = null
    @Volatile private var doubted = 0L
    private val registered = runCatching {
        manager.registerDefaultNetworkCallback(this, Handler(Looper.getMainLooper()))
    }.isSuccess

    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
        targetUs = SongBuffer.target(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        active = network
        connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun onLost(network: Network) {
        if (active != network) return
        active = null
        connected = false
        validated = false
        targetUs = SongBuffer.MOBILE_US
    }

    /** Android can take minutes to notice that Wi-Fi has lost the internet. Ask it to check now, at most every 15 seconds. */
    fun doubt() {
        val network = active ?: return
        val now = SystemClock.elapsedRealtime()
        if (!validated || doubted != 0L && now - doubted < 15_000L) return
        doubted = now
        runCatching { manager.reportNetworkConnectivity(network, false) }
    }

    /** After a failed check Android waits longer and longer before the next one. */
    fun works() {
        val network = active ?: return
        if (!validated) runCatching { manager.reportNetworkConnectivity(network, true) }
    }

    fun close() { if (registered) manager.unregisterNetworkCallback(this) }
}

@OptIn(UnstableApi::class)
internal class SongLoadControl(private val network: AudioNetwork) : DefaultLoadControl() {
    private val period = Timeline.Period()
    private val window = Timeline.Window()
    private var filling = false
    @Volatile private var nextId: String? = null

    // Use the existing playlist and renderer. No second HTTP download or shadow player.
    fun updateQueue(player: ExoPlayer) {
        val index = player.nextMediaItemIndex
        val next = if (index == C.INDEX_UNSET) null else player.getMediaItemAt(index)
        val allow = player.playWhenReady && !player.isCurrentMediaItemLive &&
            player.repeatMode != Player.REPEAT_MODE_ONE && !player.pauseAtEndOfMediaItems &&
            player.currentMediaItem.isSongStream() && next.isSongStream() &&
            next?.mediaId != player.currentMediaItem?.mediaId
        nextId = if (allow) next?.mediaId else null
        val target = if (allow) SongBuffer.NEXT_US else C.TIME_UNSET
        if (player.preloadConfiguration.targetPreloadDurationUs != target) {
            player.preloadConfiguration = ExoPlayer.PreloadConfiguration(target)
        }
    }

    private fun song(timeline: Timeline, id: MediaSource.MediaPeriodId): MediaItem? {
        val index = timeline.getIndexOfPeriod(id.periodUid)
        if (index == C.INDEX_UNSET) return null
        timeline.getWindow(timeline.getPeriod(index, period).windowIndex, window)
        return window.mediaItem.takeIf { !window.isLive && it.isSongStream() }
    }

    override fun shouldContinueLoading(p: LoadControl.Parameters): Boolean {
        val item = song(p.timeline, p.mediaPeriodId) ?: return super.shouldContinueLoading(p)
        val active = p.playWhenReady && (p.playbackPositionUs >= 0 || item.mediaId == nextId)
        filling = SongBuffer.load(p.playbackPositionUs, p.bufferedDurationUs, network.targetUs,
            active, filling, allocator.totalBytesAllocated)
        return filling
    }

    override fun shouldStartPlayback(p: LoadControl.Parameters): Boolean {
        if (song(p.timeline, p.mediaPeriodId) == null) return super.shouldStartPlayback(p)
        return SongBuffer.ready(p.bufferedDurationUs, p.playbackSpeed, p.rebuffering) ||
            allocator.totalBytesAllocated >= SongBuffer.MEMORY_LIMIT
    }

    override fun shouldContinuePreloading(timeline: Timeline, id: MediaSource.MediaPeriodId, bufferedDurationUs: Long): Boolean {
        val next = nextId ?: return false
        return !filling && bufferedDurationUs in 0L until SongBuffer.NEXT_US &&
            allocator.totalBytesAllocated < SongBuffer.MEMORY_LIMIT && song(timeline, id)?.mediaId == next
    }
}

/** One cache per process. The stable page URI is the progressive stream key, so
 * renewed signed links do not invalidate the cached bytes or require a new lookup on a hit. */
@OptIn(UnstableApi::class)
private object AudioCache {
    val disk by lazy {
        val app = Hub.app
        runCatching {
            SimpleCache(File(app.cacheDir, "online-audio"), LeastRecentlyUsedCacheEvictor(SongBuffer.CACHE_BYTES),
                StandaloneDatabaseProvider(app))
        }.getOrNull()
    }
}

/** Closing a partial span commits only the bytes received before private mode.
 * Disk errors (for example a full phone) must not interrupt the network stream. */
@OptIn(UnstableApi::class)
private class SongCacheSink(private val sink: DataSink) : DataSink {
    private var writing = false

    override fun open(dataSpec: DataSpec) {
        if (Hub.privateMode) return
        writing = true
        try {
            val fragmented = dataSpec.buildUpon()
                .setFlags(dataSpec.flags or DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
            sink.open(fragmented)
        } catch (_: java.io.IOException) { close() }
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (!writing) return
        if (Hub.privateMode) return close()
        try { sink.write(buffer, offset, length) } catch (_: java.io.IOException) { close() }
    }

    override fun close() {
        if (!writing) return
        writing = false
        try { sink.close() } catch (_: java.io.IOException) { /* keep playback running */ }
    }
}

@OptIn(UnstableApi::class)
internal class SongSources(
    private val upstream: DataSource.Factory,
    loadErrors: StreamLoadErrors,
    private val standard: MediaSource.Factory = DefaultMediaSourceFactory(upstream)
) : MediaSource.Factory by standard {
    @Volatile var currentUri: android.net.Uri? = null
    private val progressive = DataSource.Factory { SongRanges(upstream.createDataSource()) { it == currentUri } }

    private fun cached(source: DataSource.Factory) = DataSource.Factory {
        val disk = if (Hub.privateMode) null else AudioCache.disk
        if (disk == null) source.createDataSource()
        else CacheDataSource.Factory().setCache(disk).setUpstreamDataSourceFactory(source)
            .setCacheWriteDataSinkFactory(DataSink.Factory {
                SongCacheSink(CacheDataSink.Factory().setCache(disk).createDataSink())
            })
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
    }

    // HLS manifests and encryption keys must always come from the live source.
    private val online = DefaultMediaSourceFactory(upstream).setLoadErrorHandlingPolicy(loadErrors)
    private val segments = cached(upstream)
    private val hls = HlsMediaSource.Factory(HlsDataSourceFactory { type ->
        if (type == C.DATA_TYPE_MEDIA || type == C.DATA_TYPE_MEDIA_INITIALIZATION) segments.createDataSource()
        else upstream.createDataSource()
    }).setLoadErrorHandlingPolicy(loadErrors)
    // The standard 1 MiB read interval can exceed a minute of compressed audio.
    private val songs = ProgressiveMediaSource.Factory(cached(progressive)).setContinueLoadingCheckIntervalBytes(16 * 1024)
        .setLoadErrorHandlingPolicy(loadErrors)

    override fun createMediaSource(item: MediaItem): MediaSource {
        if (!item.isSongStream()) {
            val uri = item.localConfiguration?.uri
            val source = if (uri?.scheme in listOf("https", "http") || Streams.owns(uri)) online else standard
            return source.createMediaSource(item)
        }
        return if (item.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8) hls.createMediaSource(item)
        else songs.createMediaSource(item)
    }
}

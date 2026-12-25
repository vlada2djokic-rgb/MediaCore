package rs.mediacore.alpha

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import java.io.IOException

/**
 * Turns a page address into a playable stream at the moment the player needs it. Stream addresses
 * expire, so queues and playlists keep the page address and this class looks up the rest.
 */
@OptIn(UnstableApi::class)
object Streams : ResolvingDataSource.Resolver {
    private const val SCHEME = "mediacore"
    private const val KEEP = 2 * 3600_000L
    private class Hit(val url: String, val time: Long)
    private val known = HashMap<String, Hit>()

    fun address(page: String, video: Boolean): Uri =
        Uri.Builder().scheme(SCHEME).authority(if (video) "video" else "audio").appendQueryParameter("page", page).build()

    fun owns(uri: Uri?) = uri?.scheme == SCHEME

    /** Forgets a refused address, so the next attempt asks for a new one. */
    @Synchronized fun forget(uri: Uri) { known.remove(uri.toString()) }
    @Synchronized private fun cached(key: String) = known[key]?.takeIf { System.currentTimeMillis() - it.time < KEEP }?.url
    @Synchronized private fun keep(key: String, url: String) { known[key] = Hit(url, System.currentTimeMillis()) }

    override fun resolveDataSpec(spec: DataSpec): DataSpec {
        val target = if (owns(spec.uri)) Uri.parse(find(spec.uri)) else spec.uri
        val next = if (target == spec.uri) spec else spec.withUri(target)
        // Without a range YouTube sends audio at about playback speed, which stutters.
        val slow = target.host.orEmpty().endsWith("googlevideo.com") && target.path == "/videoplayback"
        return if (slow && next.position == 0L && next.length == -1L) next.withAdditionalHeaders(mapOf("Range" to "bytes=0-")) else next
    }

    private fun find(uri: Uri): String {
        val key = uri.toString()
        cached(key)?.let { return it }
        val page = uri.getQueryParameter("page") ?: throw IOException("No page")
        val video = uri.authority == "video"
        val media = try { Pipes.media(page) } catch (e: IOException) { throw e } catch (e: Exception) { throw IOException(e) } catch (e: LinkageError) { throw IOException(e) }
        val hls = video || Uri.parse(page).host.orEmpty().endsWith("soundcloud.com")
        val options = media.play.filter { it.video == video && it.hls == hls }
        // M4A decodes on every phone. Prefer it to a slightly higher Opus bitrate.
        val best = options.firstOrNull { it.ext == "m4a" } ?: options.firstOrNull() ?: throw IOException("No stream")
        keep(key, best.url)
        return best.url
    }
}

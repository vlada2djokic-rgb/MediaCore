package rs.mediacore.alpha

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Covers and thumbnails, kept in memory and, when they come from the network, on disk. */
object Images {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    private val none = LruCache<String, Boolean>(500)

    fun cached(key: String, size: Int): Bitmap? = memory.get("$size $key")

    /** Loads a picture from an https or file address. Call from a background thread. */
    fun load(address: String, size: Int): Bitmap? = once(address, size) {
        val data = when {
            address.startsWith("https://") -> download(address)
            address.startsWith("file:") -> File(Uri.parse(address).path!!).takeIf { it.length() in 1..8_000_000 }?.readBytes()
            else -> null
        }
        data?.let { decode(it, size) }
    }

    /** Reads the picture inside a media file. For a video, takes one frame. */
    fun embedded(track: Track, size: Int): Bitmap? = once(track.uri, size) {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(Hub.app, Uri.parse(track.uri))
            m.embeddedPicture?.let { decode(it, size) }
                ?: if (track.video) m.getScaledFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size) else null
        } finally { m.release() }
    }

    private fun once(name: String, size: Int, read: () -> Bitmap?): Bitmap? {
        val key = "$size $name"
        memory.get(key)?.let { return it }
        if (none.get(key) == true) return null
        val b = runCatching(read).getOrNull()
        // A network picture may appear later. A file without a cover stays without one.
        if (b != null) memory.put(key, b) else if (!name.startsWith("https://")) none.put(key, true)
        return b
    }
    private fun decode(data: ByteArray, size: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        o.inSampleSize = (maxOf(o.outWidth, o.outHeight) / size).coerceAtLeast(1).takeHighestOneBit()
        o.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(data, 0, data.size, o)
    }
    private fun download(address: String): ByteArray {
        val folder = File(Hub.app.cacheDir, "images").apply { mkdirs() }
        val file = File(folder, java.security.MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) })
        if (file.length() > 0) return file.readBytes()
        val c = URL(address).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 6000; c.readTimeout = 8000
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val b = ByteArray(16384)
                while (true) { val n = input.read(b); if (n < 0) break; require(out.size() + n < 4_000_000); out.write(b, 0, n) }
            }
            val data = out.toByteArray()
            val temp = File.createTempFile("img", null, folder)
            temp.writeBytes(data)
            temp.renameTo(file)
            return data
        } finally { c.disconnect() }
    }
}

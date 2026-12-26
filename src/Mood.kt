package rs.mediacore.alpha

import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val moods = LruCache<String, Int>(300)

/** The color of a cover, dark enough for white text. Falls back to the color of the placeholder. */
@Composable fun mood(t: Track): Color {
    if (!Hub.dynamic) return Color(0xff29292e)
    if (t == Hub.demo) return Color(0xff493657)
    val key = Images.key(t)
    val found by produceState(moods.get(key), key) {
        value = moods.get(key) ?: withContext(Dispatchers.IO) {
            Images.of(t, 200)?.let { b ->
                val small = android.graphics.Bitmap.createScaledBitmap(b, 24, 24, true)
                mood(IntArray(576).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) })
            }
        }?.also { moods.put(key, it) }
    }
    return animateColorAsState(Color(found ?: deep(plain(t.title))), label = "mood").value
}

/** Finds the strongest hue in a picture. An average of all pixels would turn most covers into mud. */
fun mood(pixels: IntArray): Int {
    val sum = Array(12) { DoubleArray(4) }
    val all = DoubleArray(3)
    for (p in pixels) {
        val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
        all[0] += r.toDouble(); all[1] += g.toDouble(); all[2] += b.toDouble()
        val top = maxOf(r, g, b); val span = top - minOf(r, g, b)
        if (span < 24) continue
        val hue = when (top) { r -> (g - b).toDouble() / span; g -> 2 + (b - r).toDouble() / span; else -> 4 + (r - g).toDouble() / span }
        val weight = span / 255.0
        sum[Math.floorMod(Math.round(hue * 2).toInt(), 12)].let { it[0] += r * weight; it[1] += g * weight; it[2] += b * weight; it[3] += weight }
    }
    val best = sum.maxBy { it[3] }
    // A few colored pixels do not speak for a black and white picture.
    val (from, by) = if (best[3] > pixels.size * .03) best to best[3] else all to pixels.size.toDouble()
    return deep(rgb(from[0] / by, from[1] / by, from[2] / by))
}
private fun rgb(r: Double, g: Double, b: Double) = 255 shl 24 or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)

/** Brightness as the eye sees it, from 0 to 1. */
fun bright(c: Int): Double {
    fun line(v: Int) = (v / 255.0).let { if (it <= .04045) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) }
    return .2126 * line(c shr 16 and 255) + .7152 * line(c shr 8 and 255) + .0722 * line(c and 255)
}
/** Moves a color into the range where white text is readable and the color still differs from the background. */
fun deep(color: Int): Int {
    var c = color
    fun each(change: (Double) -> Double) { c = rgb(change((c shr 16 and 255).toDouble()), change((c shr 8 and 255).toDouble()), change((c and 255).toDouble())) }
    while (bright(c) > .09) each { it * .94 }
    while (bright(c) < .03) each { it + (255 - it) * .04 + 1 }
    return c
}

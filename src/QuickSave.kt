package rs.mediacore.alpha

import kotlinx.coroutines.*

/** A format is captured when the user taps, before any network or database work. */
fun preference(e: Pipes.Entry, wish: Wish): Wish = when {
    e.kind == "Podcast" -> Wish("", "Fajl")
    wish.video && videoId(e.url) == null -> wishes[1]
    else -> wish
}

fun sameFormat(d: Download, w: Wish): Boolean {
    if (d.video != w.video) return false
    if (d.direct || w.key.isEmpty()) return d.direct && w.key.isEmpty()
    val ext = d.choice.split(':').getOrNull(2)?.removeSuffix("+")
    return when {
        w.mp3 -> d.mp3 || ext == "mp3"
        d.mp3 -> false
        w.video -> d.choice == w.key || d.choice.substringAfter(':').substringBefore(':') == w.key.substringAfterLast(':')
        else -> d.choice == w.key || ext == w.key.substringAfterLast(':')
    }
}

fun quickSave(items: List<Pipes.Entry>, wish: Wish, name: String = "", notify: Boolean = true) {
    if (name.isNotEmpty()) {
        val existing = Downloads.jobs.filter { it.stage == Stage.DONE }.groupBy { it.source }
        items.forEach { e ->
            val format = preference(e, wish)
            existing[e.url]?.firstOrNull { sameFormat(it, format) }?.let { Hub.collect(name, it.uri, it.id, emptyMap()) }
        }
    }
    val n = Downloads.addAll(items, wish, name, quick = true)
    if (notify) {
        val message = if (n > 0) text("Dodato u preuzimanja") + ": $n" else label("Već preuzeto ili u redu", "Already saved or queued")
        Hub.say(message, "Prikaži") { Ui.page = 2; Ui.player = false }
    }
}

private val expanding = mutableSetOf<String>()

/** Start the first page now. Only finite playlists expand automatically, like the manual picker. */
fun saveView(view: Finder.View, wish: Wish) {
    if (!expanding.add(view.key)) return
    val playlist = view.kind == "Lista"
    val name = if (playlist) view.title.trim().take(60).ifBlank { "Lista" } else ""
    val seen = HashSet<String>()
    fun page(entries: List<Pipes.Entry>, first: Boolean) {
        val fresh = entries.filter { (it.kind == "Snimak" || it.kind == "Podcast") && seen.size < MOST && seen.add(it.url) }
        if (fresh.isNotEmpty()) quickSave(fresh, wish, name, first)
    }
    page(view.items, true)
    Hub.scope.launch {
        try {
            var next = view.more
            while (playlist && next != null && seen.size < MOST) {
                val request = next
                val found = withContext(Dispatchers.IO) { request.load() }
                val old = seen.size
                page(found.items, false)
                if (seen.size == old) break
                next = found.more
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Hub.say(label("Ostatak liste nije učitan", "Could not load the rest of the playlist")) }
        finally { expanding.remove(view.key) }
    }
}

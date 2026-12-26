package rs.mediacore.alpha

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val MOST = 500
val wishes = listOf(
    Wish(Pipes.ANY_SOUND, "MP3 192 kbps", mp3 = true),
    Wish(Pipes.ANY_SOUND, "M4A"),
    Wish(Pipes.anyPicture(1080), "Video 1080p", video = true),
    Wish(Pipes.anyPicture(720), "Video 720p", video = true),
    Wish(Pipes.anyPicture(480), "Video 480p", video = true),
)

/** SoundCloud and Bandcamp have no video. */
fun offered(items: List<Pipes.Entry>) = if (items.all { it.kind == "Podcast" || videoId(it.url) != null }) wishes else wishes.filter { !it.video }

/** Which items are ticked: everything not saved yet, except where the user chose otherwise. */
fun ticked(urls: List<String>, saved: Set<String>, flipped: Set<String>) = urls.filter { (it !in saved) != (it in flipped) }

/** @param items chosen items, or null for everything in the opened list */
class Batch(val title: String, val items: List<Pipes.Entry>?)

/** Saves many items: one format, a list of items and one button. */
@Composable fun Main.BulkSheet(batch: Batch, close: () -> Unit) {
    val view = Finder.views.lastOrNull()?.takeIf { batch.items == null } ?: remember(batch) { Finder.View("", batch.title, "", "", batch.items.orEmpty()) }
    val items = remember(view) { view.items.filter { it.kind == "Snimak" || it.kind == "Podcast" }.take(MOST) }
    val podcast = items.all { it.kind == "Podcast" }
    val offered = remember(items) { offered(items) }
    var chosen by remember { mutableIntStateOf(Hub.prefs.getInt("bulk", 0)) }
    val wish = if (podcast) Wish("", "Fajl") else offered.getOrElse(chosen) { offered[0] }
    var flipped by remember { mutableStateOf(setOf<String>()) }
    var list by remember { mutableStateOf(view.kind == "Lista") }
    fun kept(e: Pipes.Entry) = Downloads.saved(e.url, wish.video && e.kind != "Podcast")
    val saved = remember(items, wish.video, Downloads.jobs.size) { items.filter { kept(it) != null }.mapTo(HashSet()) { it.url } }
    val on = remember(items, saved, flipped) { ticked(items.map { it.url }, saved, flipped).toHashSet() }
    // A playlist is loaded to its end. A channel can hold thousands of items, so it grows on request.
    LaunchedEffect(view) { if (view.kind == "Lista" && items.size < MOST) Finder.more() }

    Sheet(close, if (batch.items == null) "Preuzmi listu" else "Preuzmi izabrano") {
        if (view.title.isNotBlank()) Hint(view.title, Modifier.padding(horizontal = 20.dp))
        if (!podcast) Chips(Modifier.padding(vertical = 6.dp)) { offered.forEachIndexed { i, w -> Chip(w.label, w == wish) { chosen = i; Hub.prefs.edit().putInt("bulk", i).apply() } } }
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val seconds = items.filter { it.url in on }.sumOf { it.seconds.coerceAtLeast(0) }
            val about = if (podcast || wish.video || seconds == 0L) "" else " • ~" + size(seconds * (if (wish.mp3) 24_000 else 16_000))
            Text("${on.size} / ${items.size}$about", Modifier.weight(1f), color = muted)
            val all = on.size == items.size
            TextButton({ flipped = if (all) items.map { it.url }.toSet() - saved else saved }) { Text(text(if (all) "Poništi izbor" else "Izaberi sve")) }
        }
        LazyColumn(Modifier.weight(1f, false)) {
            items(items, key = { it.url }) { e ->
                Row(Modifier.fillMaxWidth().clickable { flipped = if (e.url in flipped) flipped - e.url else flipped + e.url }.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val note = if (e.url in saved) text(if (kept(e)?.stage == Stage.DONE) "Već je preuzeto" else "Već je u redu za preuzimanje") else ""
                        Text(listOf(if (e.seconds > 0) clock(e.seconds * 1000) else "", e.author, note).filter { it.isNotBlank() }.joinToString(" • "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Checkbox(e.url in on, null, Modifier.padding(8.dp))
                }
            }
            if (view.more != null && items.size < MOST) item {
                Box(Modifier.fillMaxWidth().padding(8.dp), Alignment.Center) {
                    if (Finder.growing) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    else TextButton({ Finder.more() }) { Text(text(if (Finder.stuck) "Pokušaj ponovo" else "Učitaj još")) }
                }
            }
            if (items.size >= MOST) item { Hint("Može najviše 500 stavki odjednom.", Modifier.padding(20.dp, 8.dp)) }
        }
        if (!podcast && view.title.isNotBlank()) Line(Icons.Queue, "Napravi plejlistu u biblioteci", trailing = { Switch(list, null) }) { list = !list }
        Button({
            askNotifications()
            val name = if (list && !podcast) view.title.trim().take(60).ifBlank { "Lista" } else ""
            // Items saved earlier belong to the playlist too.
            if (name.isNotEmpty()) items.filter { it.url !in on }.mapNotNull { kept(it) }.filter { it.stage == Stage.DONE }.forEach { Hub.collect(name, it.uri, it.id, emptyMap()) }
            val chosenItems = items.filter { it.url in on }
            Downloads.addAll(chosenItems, wish, name)
            Hub.say(text("Dodato u preuzimanja") + ": ${chosenItems.size}", "Prikaži") { Ui.page = 2; Ui.player = false }
            Pick.clear()
            close()
        }, Modifier.fillMaxWidth().padding(20.dp, 6.dp), enabled = on.isNotEmpty()) { Text(text("Preuzmi") + " (${on.size})") }
        Hint("Preuzimaj samo sadržaj za koji imaš dozvolu.", Modifier.padding(horizontal = 20.dp))
    }
}

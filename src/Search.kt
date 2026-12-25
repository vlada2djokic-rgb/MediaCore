package rs.mediacore.alpha

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray

/** Search state. Kept outside the screen, so results stay when switching tabs or playing something. */
object Finder {
    private val services = listOf("YouTube", "SoundCloud", "Bandcamp")
    val sources = services + listOf("Radio", "Podcast", "PeerTube")
    class View(val title: String, val url: String, val items: List<Pipes.Entry>)

    var query by mutableStateOf("")
    var source by mutableStateOf("YouTube")
    var views by mutableStateOf(listOf<View>())
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var recent by mutableStateOf(listOf<String>())
    private var job: Job? = null
    private var again: () -> Unit = {}
    private val cache = android.util.LruCache<String, List<Pipes.Entry>>(20)
    private var restored = false

    fun restore() { if (!restored) { restored = true; recent = JSONArray(Hub.prefs.getString("recent", "[]")).strings() } }
    fun forget() { recent = emptyList(); Hub.prefs.edit().remove("recent").apply() }
    fun clear() { job?.cancel(); busy = false; failed = false; views = emptyList() }
    fun back() { job?.cancel(); busy = false; failed = false; views = views.dropLast(1) }
    fun retry() = again()

    fun search() {
        val q = query.trim()
        if (q.isEmpty() && source != "Radio") { clear(); return }
        if (q.isNotEmpty()) { recent = (listOf(q) + recent.filter { !it.equals(q, true) }).take(10); Hub.prefs.edit().putString("recent", JSONArray(recent).toString()).apply() }
        val from = source
        load(emptyList(), q, "", "$from:$q") { if (from in services) Pipes.search(from, q).let { r -> if (from == "YouTube") r else r.sortedBy { it.kind != "Snimak" } } else online(from, q) }
    }
    /** Opens a channel, playlist or podcast on top of the current results. */
    fun open(e: Pipes.Entry) = load(views, e.title, e.url, e.url) { if (e.kind == "RSS") feed(fetch(e.url), e.image, e.title) else Pipes.open(e) }

    private fun load(under: List<View>, title: String, url: String, key: String, find: () -> List<Pipes.Entry>) {
        job?.cancel()
        again = { load(under, title, url, key, find) }
        failed = false
        cache.get(key)?.let { busy = false; views = under + View(title, url, it); return }
        busy = true
        views = under + View(title, url, emptyList())
        job = Hub.scope.launch {
            val found = try { withContext(Dispatchers.IO) { find() } } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("MediaCore", "Search failed", e); null } catch (e: LinkageError) { null }
            busy = false
            if (found == null) failed = true else { views = under + View(title, url, found); if (found.isNotEmpty()) cache.put(key, found) }
        }
    }
}

private val playable = listOf("Snimak", "Radio", "Podcast")
private fun Pipes.Entry.track() = Track(url, title, kind)

@Composable fun Main.Search() {
    LaunchedEffect(Unit) { Finder.restore() }
    val view = Finder.views.lastOrNull()
    val address = link(Finder.query)
    androidx.activity.compose.BackHandler(Finder.views.isNotEmpty()) { Finder.back() }
    Column(Modifier.fillMaxSize()) {
        Field(Finder.query, { Finder.query = it; if (it.isEmpty()) Finder.clear() }, "Pesma, izvođač ili link", Modifier.padding(16.dp, 8.dp)) { if (address == null) Finder.search() }
        Chips { Finder.sources.forEach { s -> Chip(s, s == Finder.source) { Finder.source = s; if (address == null) Finder.search() } } }
        if (address != null) LinkCard(address)
        when {
            view == null -> Suggestions(address != null)
            else -> {
                if (Finder.views.size > 1) Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { Tool(Icons.Back, "Nazad") { Finder.back() }; Title(view.title, Modifier.weight(1f)); if (view.url.startsWith("https://")) Tool(Icons.Open, "Otvori u pregledaču") { web(view.url) } }
                when {
                    Finder.busy -> Waiting()
                    Finder.failed -> Empty(Icons.Retry, "Izvor trenutno ne odgovara", "Proveri internet pa pokušaj ponovo.", "Pokušaj ponovo") { Finder.retry() }
                    view.items.isEmpty() -> Empty(Icons.Search, "Nema rezultata", "Probaj drugi pojam ili drugi izvor.")
                    else -> key(view) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)) { items(view.items, key = { it.url }) { Result(it, view.items) } } }
                }
            }
        }
    }
}

@Composable private fun Main.Result(e: Pipes.Entry, all: List<Pipes.Entry>) {
    val current = Now.id == e.url
    Row(Modifier.fillMaxWidth().clickable {
        when (e.kind) {
            "Snimak" -> playOnline(e, false, all)
            "Radio", "Podcast" -> { remember(e); start(e.track(), all.filter { it.kind == e.kind && (e.kind == "Podcast" || it.url == e.url) }.map { it.track() }) }
            "PeerTube" -> web(e.url)
            else -> Finder.open(e)
        }
    }.padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Remote(e.image, e.title, Modifier.size(if (e.kind == "Snimak") 104.dp else 58.dp, 58.dp))
            if (e.seconds > 0) Text(clock(e.seconds * 1000), Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xcc000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp), style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (current) violet else MaterialTheme.colorScheme.onSurface)
            Text(listOf(if (e.kind == "Snimak") "" else text(if (e.kind == "RSS") "Podcast" else e.kind), e.author).filter { it.isNotBlank() }.joinToString(" • "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        when (e.kind) {
            "Snimak" -> Tool(Icons.Download, "Preuzmi", tint = violet) { Ui.source = e }
            "Podcast" -> Tool(Icons.Download, "Preuzmi", tint = violet) { askNotifications(); Downloads.add(e.url, e.title, e.author, e.image, null); Hub.say("Dodato u preuzimanja", "Prikaži") { Ui.page = 2 } }
        }
        if (e.kind in playable) Tool(Icons.More, "Opcije", tint = muted) { if (e.kind == "Snimak") Ui.source = e else { remember(e); Ui.options = e.track() } }
        else Tool(Icons.Bookmark, "Sačuvaj obeleživač", tint = muted) { bookmark(e) }
    }
}
@Composable private fun Main.LinkCard(address: String) {
    val known = Pipes.supported(address)
    val feed = Regex("(rss|feed|\\.xml)", RegexOption.IGNORE_CASE).containsMatchIn(address)
    Row(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(address, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted)
        when {
            known -> Button({ Ui.source = Pipes.Entry("", address, "Snimak", "", "") }) { Text(text("Opcije")) }
            feed -> Button({ Finder.open(Pipes.Entry("Podcast", address, "RSS", "", "")) }) { Text(text("Podcast")) }
            else -> Button({ val t = Track(address, android.net.Uri.parse(address).lastPathSegment ?: address, "Radio"); start(t) }) { Text(text("Pusti")) }
        }
    }
}
@Composable private fun Main.Suggestions(link: Boolean) {
    val saved = remember(Ui.source, Finder.views) { bookmarks() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        if (Finder.recent.isNotEmpty()) {
            item { Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Title("Nedavne pretrage", Modifier.weight(1f)); TextButton({ Finder.forget() }) { Text(text("Obriši istoriju")) } } }
            items(Finder.recent) { q -> Line(Icons.History, q) { Finder.query = q; if (link(q) == null) Finder.search() } }
        }
        if (saved.isNotEmpty()) { item { Title("Obeleživači", Modifier.padding(16.dp, 12.dp)) }; items(saved, key = { it.url }) { Result(it, saved) } }
        if (Finder.recent.isEmpty() && saved.isEmpty() && !link) item { Empty(Icons.Search, "Pronađi muziku i video", "Upiši pojam ili nalepi link sa YouTube-a, SoundCloud-a ili Bandcamp-a.") }
    }
}
/** Placeholder rows keep the layout still while results load. */
@Composable private fun Waiting() {
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "wait").animate()
    Column(Modifier.padding(top = 6.dp)) {
        repeat(6) {
            Row(Modifier.padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                val c = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = pulse)
                Box(Modifier.size(104.dp, 58.dp).clip(RoundedCornerShape(10.dp)).background(c))
                Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(8.dp)) { Box(Modifier.fillMaxWidth(.85f).height(14.dp).background(c, RoundedCornerShape(6.dp))); Box(Modifier.fillMaxWidth(.45f).height(11.dp).background(c, RoundedCornerShape(6.dp))) }
            }
        }
    }
}
@Composable private fun androidx.compose.animation.core.InfiniteTransition.animate() = animateFloat(.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(800), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")

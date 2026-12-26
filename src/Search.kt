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
    private val services = listOf("YouTube", Pipes.SONGS, "SoundCloud", "Bandcamp")
    val sources = services + listOf("Radio", "Podcast", "PeerTube")
    /** @param key identifies the request, so more results do not move the list */
    class View(val key: String, val title: String, val url: String, val kind: String = "", val items: List<Pipes.Entry> = emptyList(), val more: Pipes.More? = null, val list: LazyListState = LazyListState(), val image: String = "")

    var query by mutableStateOf("")
    var source by mutableStateOf("YouTube")
    var views by mutableStateOf(listOf<View>())
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    /** The next page is loading, or could not be loaded. */
    var growing by mutableStateOf(false)
    var stuck by mutableStateOf(false)
    var recent by mutableStateOf(listOf<String>())
    private var job: Job? = null
    private var again: () -> Unit = {}
    private val cache = android.util.LruCache<String, View>(20)
    private var restored = false

    fun restore() { if (!restored) { restored = true; recent = JSONArray(Hub.prefs.getString("recent", "[]")).strings() } }
    fun forget() { recent = emptyList(); Hub.prefs.edit().remove("recent").apply() }
    private fun stop() { job?.cancel(); busy = false; failed = false; growing = false; stuck = false }
    fun clear() { stop(); views = emptyList() }
    fun back() { stop(); views = views.dropLast(1) }
    fun retry() = again()

    fun search() {
        val q = query.trim()
        if (q.isEmpty() && source != "Radio") { clear(); return }
        if (!Hub.privateMode && q.isNotEmpty()) { recent = (listOf(q) + recent.filter { !it.equals(q, true) }).take(10); Hub.prefs.edit().putString("recent", JSONArray(recent).toString()).apply() }
        val from = source
        load(emptyList(), View("$from:$q", q, "")) { if (from in services) Pipes.search(from, q).let { r -> if (from == "YouTube") r else Pipes.Found(r.name, r.items.sortedBy { it.kind != "Snimak" }, r.more) } else online(from, q) }
    }
    /** Opens a channel, playlist or podcast on top of the current results. */
    fun open(e: Pipes.Entry) = load(views, View(e.url, e.title, e.url, e.kind, image = e.image).also { Follows.opened(e.url) }) { if (e.kind == "RSS") Pipes.Found("", feed(fetch(e.url), e.image, e.title), null) else Pipes.open(e) }

    private suspend fun ask(find: () -> Pipes.Found): Pipes.Found? =
        try { withContext(Dispatchers.IO) { find() } } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("MediaCore", "Search failed", e); null } catch (e: LinkageError) { null }

    private fun load(under: List<View>, target: View, find: () -> Pipes.Found) {
        stop()
        again = { load(under, target, find) }
        cache.get(target.key)?.let { views = under + View(it.key, it.title, it.url, it.kind, it.items, it.more, image = it.image); return }
        busy = true
        views = under + target
        job = Hub.scope.launch {
            val found = ask(find)
            busy = false
            if (found == null) failed = true
            else show(under, View(target.key, target.title.ifBlank { found.name }, target.url, target.kind, found.items, found.more, image = target.image))
        }
    }
    private fun show(under: List<View>, view: View) { views = under + view; if (view.items.isNotEmpty()) cache.put(view.key, view) }

    /** Adds the next page to the current results. */
    fun more() {
        val view = views.lastOrNull() ?: return
        var next = view.more ?: return
        if (busy || growing) return
        growing = true
        stuck = false
        job = Hub.scope.launch {
            val under = views.dropLast(1)
            val known = view.items.mapTo(HashSet()) { it.url }
            // A page can hold only items that are already shown. Look a little further before giving up.
            repeat(3) {
                val found = ask { next.load() }
                if (found == null) { growing = false; stuck = true; return@launch }
                val fresh = found.items.filter { known.add(it.url) }
                val rest = found.more
                if (fresh.isNotEmpty() || rest == null || it == 2) {
                    growing = false
                    show(under, View(view.key, view.title, view.url, view.kind, view.items + fresh, if (fresh.isEmpty()) null else rest, view.list, view.image))
                    return@launch
                }
                next = rest
            }
        }
    }
}

private val playable = listOf("Snimak", "Radio", "Podcast")
private fun Pipes.Entry.track() = Track(url, title, if (kind == "Snimak") "Internet" else kind)

@Composable fun Main.Search() {
    LaunchedEffect(Unit) { Finder.restore() }
    val view = Finder.views.lastOrNull()
    var lists by remember { mutableStateOf<List<Track>?>(null) }
    val open = view?.items.orEmpty().filter { it.kind in playable }
    Pickable(open, { it.url }, 72.dp, { chosen ->
        fun tracks() = chosen.onEach { if (it.kind == "Snimak") Hub.info[it.url] = (Hub.info[it.url] ?: Tags()).copy(artist = it.author, image = it.image, scanned = true) else remember(it) }.map { it.track() }
        val files = chosen.filter { it.kind != "Radio" }
        listOfNotNull(
            Act(Icons.Play, "Pusti") { tracks().let { start(it.first(), it) }; Pick.clear() },
            Act(Icons.Queue, "U red") { enqueue(tracks()); Pick.clear() },
            if (files.isNotEmpty()) Act(Icons.Download, "Preuzmi") { download(files) } else null,
            Act(Icons.Library, "Plejlista") { lists = tracks() },
        )
    }) { Results(view) }
    lists?.let { ListsSheet(it) { lists = null; Pick.clear() } }
}
@Composable private fun Main.Results(view: Finder.View?) {
    val address = link(Finder.query)
    androidx.activity.compose.BackHandler(Finder.views.isNotEmpty()) { Finder.back() }
    Column(Modifier.fillMaxSize()) {
        Field(Finder.query, { Finder.query = it; if (it.isEmpty()) Finder.clear() }, "Pesma, izvođač ili link", Modifier.padding(16.dp, 8.dp)) { if (address == null) Finder.search() }
        Chips { Finder.sources.forEach { s -> Chip(s, s == Finder.source) { Finder.source = s; if (address == null) Finder.search() } } }
        if (address != null && view?.url != address) LinkCard(address)
        when {
            view == null -> Suggestions(address)
            else -> {
                if (view.url.isNotEmpty()) Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { Tool(Icons.Back, "Nazad") { Finder.back() }; Title(view.title, Modifier.weight(1f)); if ((view.kind == "Kanal" || view.kind == "RSS") && view.items.isNotEmpty()) Follows.find(view.url).let { f -> Tool(if (f == null) Icons.BellEmpty else Icons.Bell, "Prati", tint = if (f == null) MaterialTheme.colorScheme.onSurface else accent) { Ui.follow = view } }; if (view.items.any { it.kind == "Snimak" || it.kind == "Podcast" }) Tool(Icons.Download, "Preuzmi listu") { Ui.bulk = Batch(view.title, null) }; if (view.url.startsWith("https://")) Tool(Icons.Open, "Otvori u pregledaču") { web(view.url) } }
                when {
                    Finder.busy -> Waiting()
                    Finder.failed -> Empty(Icons.Retry, "Izvor trenutno ne odgovara", "Proveri internet pa pokušaj ponovo.", "Pokušaj ponovo") { Finder.retry() }
                    view.items.isEmpty() -> Empty(Icons.Search, "Nema rezultata", "Probaj drugi pojam ili drugi izvor.")
                    else -> key(view.list) {
                        LazyColumn(Modifier.fillMaxSize(), view.list, PaddingValues(top = 6.dp, bottom = 20.dp)) {
                            items(view.items, key = { it.url }) { Result(it, view.items) }
                            // Reaching the end loads the next page.
                            if (view.more != null) item("more") {
                                LaunchedEffect(view) { Finder.more() }
                                Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                                    if (Finder.stuck) TextButton({ Finder.more() }) { Text(text("Pokušaj ponovo")) } else CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Main.Result(e: Pipes.Entry, all: List<Pipes.Entry>) {
    val current = Now.id == e.url
    val can = e.kind in playable
    val click = {
        when (e.kind) {
            "Snimak" -> playOnline(e, false, all)
            "Radio", "Podcast" -> { remember(e); start(e.track(), all.filter { it.kind == e.kind && (e.kind == "Podcast" || it.url == e.url) }.map { it.track() }) }
            "PeerTube" -> web(e.url)
            else -> Finder.open(e)
        }
    }
    Row(Modifier.fillMaxWidth().then(if (can) Modifier.pick(e.url, { all.filter { it.kind in playable }.map { it.url } }, click) else Modifier.clickable(enabled = !Pick.active, onClick = click)).padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(10.dp))) {
            Remote(e.image, e.title, Modifier.size(if (e.kind == "Snimak") 104.dp else 58.dp, 58.dp))
            Heard(e.url, Modifier.align(Alignment.BottomStart).width(if (e.kind == "Snimak") 104.dp else 58.dp))
            if (e.seconds > 0) Text(clock(e.seconds * 1000), Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xcc000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp), style = MaterialTheme.typography.labelSmall, color = Color.White)
            if (can) PickMark(e.url)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (current) accent else MaterialTheme.colorScheme.onSurface)
            Text(listOf(if (e.kind == "Snimak") "" else text(if (e.kind == "RSS") "Podcast" else e.kind), e.author).filter { it.isNotBlank() }.joinToString(" • "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (Pick.active) return@Row
        when (e.kind) {
            "Snimak" -> Tool(Icons.Download, "Preuzmi") { Ui.source = e }
            "Podcast" -> Tool(Icons.Download, "Preuzmi") { askNotifications(); Downloads.add(e.url, e.title, e.author, e.image, null); Hub.say("Dodato u preuzimanja", "Prikaži") { Ui.page = 2 } }
        }
        if (e.kind in playable) Tool(Icons.More, "Opcije", tint = muted) { if (e.kind == "Snimak") Ui.source = e else { remember(e); Ui.options = e.track() } }
        else Tool(Icons.Bookmark, "Sačuvaj obeleživač", tint = muted) { bookmark(e) }
    }
}
/** How far a long item was played. */
@Composable fun Heard(uri: String, modifier: Modifier) {
    val i = Hub.info[uri] ?: return
    if (i.at > 0 && i.length > 0) Box(modifier.height(4.dp).background(Color(0xb3000000))) { Box(Modifier.fillMaxHeight().fillMaxWidth((i.at.toFloat() / i.length).coerceIn(0f, 1f)).background(love)) }
}
@Composable private fun Main.LinkCard(address: String) {
    val known = Pipes.supported(address)
    val kind = remember(address) { if (known) Pipes.kind(address) else "" }
    val feed = Regex("(rss|feed|\\.xml)", RegexOption.IGNORE_CASE).containsMatchIn(address)
    Row(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(address, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted)
        when {
            spotify(address) != null -> Button({ openSpotify(address) }) { Text(text("Pronađi")) }
            kind == "Lista" || kind == "Kanal" -> Button({ Finder.open(Pipes.Entry("", address, kind, "", "")) }) { Text(text(kind)) }
            known -> Button({ Ui.source = Pipes.Entry("", address, "Snimak", "", "") }) { Text(text("Opcije")) }
            feed -> Button({ Finder.open(Pipes.Entry("Podcast", address, "RSS", "", "")) }) { Text(text("Podcast")) }
            else -> Button({ val t = Track(address, android.net.Uri.parse(address).lastPathSegment ?: address, "Radio"); start(t) }) { Text(text("Pusti")) }
        }
    }
}
@Composable private fun Main.Suggestions(address: String?) {
    val link = address != null
    val saved = remember(Ui.source, Finder.views) { bookmarks() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        if (Follows.all.isNotEmpty()) {
            item { Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("Pratiš", Modifier.weight(1f))
                if (Follows.busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.5.dp) else Tool(Icons.Retry, "Proveri novo") { Hub.scope.launch { val n = Follows.check()?.sumOf { it.second.size }; Hub.say(if (n == null) "Izvor trenutno ne odgovara. Pokušaj ponovo." else if (n == 0) "Nema ničeg novog" else text("Novo: ") + n) } }
            } }
            items(Follows.all, key = { "f" + it.url }) { f ->
                Row(Modifier.fillMaxWidth().clickable { Finder.open(Pipes.Entry(f.title, f.url, f.kind, "", f.image)) }.padding(16.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Remote(f.image, f.title, Modifier.size(44.dp), corner = 22.dp)
                    Text(f.title, Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (f.fresh.isNotEmpty()) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text("${f.fresh.size}") }
                }
            }
        }
        if (Finder.recent.isNotEmpty()) {
            item { Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Title("Nedavne pretrage", Modifier.weight(1f)); TextButton({ Finder.forget() }) { Text(text("Obriši istoriju")) } } }
            items(Finder.recent) { q -> Line(Icons.History, q) { Finder.query = q; if (link(q) == null) Finder.search() } }
        }
        if (saved.isNotEmpty()) { item { Title("Obeleživači", Modifier.padding(16.dp, 12.dp)) }; items(saved, key = { it.url }) { Result(it, saved) } }
        if (Finder.recent.isEmpty() && saved.isEmpty() && Follows.all.isEmpty() && !link) item { Empty(Icons.Search, "Pronađi muziku i video", "Upiši pojam ili nalepi link sa YouTube-a, SoundCloud-a ili Bandcamp-a.") }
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

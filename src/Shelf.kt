package rs.mediacore.alpha

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val tabs = listOf("Sve", "Plejliste", "Pametne", "Video", "Preuzeto")
private val others = listOf("Započeto", "Istorija", "Najslušanije", "Novo", "Zaboravljeno", "Duplikati", "Statistika")
/** Lists that keep their own order. */
private val sorted = tabs - "Plejliste"

@Composable fun Main.Library() {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf("Redosled dodavanja") }
    var adding by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val category = Ui.category
    val special = category == "Plejliste" || category == "Pametne"
    val songs = Hub.songs.toList()
    // Filtering runs in the background, so typing stays smooth with 20,000 tracks.
    val info = Hub.info.toMap()
    val list by produceState<List<Track>?>(null, songs, category, query, order, info) {
        if (special) { value = emptyList(); return@produceState }
        value = withContext(Dispatchers.Default) {
            val base = when (category) {
                "Sve", "Plejliste" -> songs
                "Preuzeto" -> songs.filter { it.downloaded }
                "Video" -> songs.filter { it.video }
                "Statistika" -> songs.filter { (info[it.uri]?.heard ?: 0) > 0 }.sortedByDescending { info[it.uri]?.heard ?: 0 }.take(10)
                else -> smart(category, songs, info, emptySet())
            }
            val found = matching(base, info, query)
            if (category in sorted) when (order) {
                "Naziv" -> found.sortedBy { normalize(it.title) }
                "Izvođač" -> found.sortedWith(compareBy({ info[it.uri]?.artist.isNullOrBlank() }, { normalize(info[it.uri]?.artist.orEmpty()) }, { normalize(it.title) }))
                else -> found
            } else found
        }
    }
    val shown = list
    BackHandler(searching) { searching = false; query = "" }
    PickTracks(if (special) emptyList() else shown.orEmpty()) { Column(Modifier.fillMaxSize()) {
        Top(if (category == "Statistika") category else "Biblioteka") {
            if (!special) Tool(if (searching) Icons.Close else Icons.Search, if (searching) "Zatvori pretragu" else "Pretraži biblioteku") { searching = !searching; query = "" }
            Tool(Icons.Add, "Dodaj") { adding = true }
        }
        if (searching && !special) Field(query, { query = it }, "Pretraži biblioteku", Modifier.padding(16.dp, 4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
            tabs.forEach { n -> Tab(n, n == category) { Ui.category = n } }
            var more by remember { mutableStateOf(false) }
            Box {
                Tab(if (category in others) category else "Još", category in others, true) { more = true }
                DropdownMenu(more, { more = false }) { others.forEach { o -> DropdownMenuItem({ Text(text(o)) }, { Ui.category = o; more = false }, trailingIcon = { if (o == category) Icon(Icons.Check, null) }) } }
            }
        }
        if (category == "Pametne") SmartLists()
        else if (category == "Plejliste") Lists { naming = true }
        else key(category) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
                if (category == "Statistika") item {
                    Column(Modifier.padding(16.dp, 10.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(20.dp)) {
                        ListeningChart()
                        Hint("Slušanje na uređaju")
                        Text(listeningTime(Hub.elapsed), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Hint("${amount(songs.size, "stavka", "stavke", "stavki")}, ${text("omiljeno")}: ${Hub.hearts.size}")
                    }
                }
                if (category == "Statistika") item { TopArtists(songs, info) }
                if (!shown.isNullOrEmpty()) item {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        val count = amount(shown.size, "stavka", "stavke", "stavki")
                        if (category in sorted) Sort(count, order, listOf("Redosled dodavanja", "Naziv", "Izvođač"), Modifier.weight(1f)) { order = it } else Hint(count, Modifier.weight(1f))
                        Tool(Icons.Checks, "Izaberi više", tint = muted) { Pick.begin() }
                        Tool(Icons.Shuffle, "Nasumično", tint = muted) { shuffled(shown) }
                        FilledIconButton({ start(shown.first(), shown) }, Modifier.padding(start = 4.dp).size(44.dp)) { Icon(Icons.Play, text("Pusti sve"), Modifier.size(26.dp)) }
                    }
                }
                items(shown.orEmpty(), key = { it.uri }) { t ->
                    if (category == "Statistika") Row(verticalAlignment = Alignment.CenterVertically) { TrackRow(t, shown.orEmpty(), Modifier.weight(1f)); Text(clock(Hub.info[t.uri]?.heard ?: 0), Modifier.padding(end = 16.dp), color = muted) }
                    else TrackRow(t, shown.orEmpty())
                }
                if (shown != null && shown.isEmpty()) item {
                    if (query.isNotBlank()) Empty(Icons.Search, "Nema rezultata", "Probaj drugi pojam ili drugi izvor.")
                    else Empty(Icons.Library, "Ovde još nema ničega", "Stavke će se pojaviti kad počneš da koristiš aplikaciju.")
                }
                if (category == "Sve" && query.isBlank() && songs.size == 1) item { Empty(Icons.Folder, "Biblioteka je prazna", "Uvezi fajlove ili skeniraj folder sa muzikom.", "Skeniraj folder") { pickFolder() } }
            }
        }
    } }
    if (adding) Sheet({ adding = false }, "Dodaj u biblioteku") {
        Line(Icons.Folder, "Skeniraj folder", "Muzika i video sa telefona") { adding = false; pickFolder() }
        Line(Icons.Note, "Uvezi fajlove") { adding = false; pickFiles() }
        Line(Icons.Add, "Nova plejlista") { adding = false; naming = true }
        Line(Icons.Queue, "Uvezi sa Spotify-ja", "Tvoje plejliste, bez naloga i reklama") { adding = false; Ui.spotify = true }
        Line(Icons.Queue, "Uvezi M3U", "Pravi novu plejlistu od fajla") { adding = false; pickList() }
    }
    if (naming) NameDialog("Nova plejlista", "Napravi", { naming = false }) { Hub.chooseList(it); Ui.shelf("Plejliste", it) }
}
@Composable private fun Tab(name: String, on: Boolean, more: Boolean = false, action: () -> Unit) {
    Column(Modifier.width(IntrinsicSize.Max).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Tab, onClick = action).heightIn(min = 48.dp).padding(horizontal = 10.dp), Arrangement.Center) {
        Row(Modifier.padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text(name), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) MaterialTheme.colorScheme.onSurface else muted, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (more) Icon(Icons.Down, null, Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.onSurface else muted)
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (on) accent else Color.Transparent, CircleShape))
    }
}
@Composable private fun Sort(count: String, order: String, all: List<String>, modifier: Modifier, choose: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = text("Poređaj")) { menu = true }.padding(vertical = 4.dp)) {
            Text(count, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) { Text(text(order), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1); Icon(Icons.Down, null, Modifier.size(18.dp), tint = muted) }
        }
        DropdownMenu(menu, { menu = false }) { all.forEach { o -> DropdownMenuItem({ Text(text(o)) }, { choose(o); menu = false }, trailingIcon = { if (o == order) Icon(Icons.Check, null) }) } }
    }
}
/** Starts at a random track and keeps the order random. */
fun Main.shuffled(tracks: List<Track>) { if (tracks.isEmpty()) return; start(tracks.random(), tracks); controller?.shuffleModeEnabled = true }

// ---- Playlists ----

@Composable private fun Main.Lists(create: () -> Unit) {
    var order by rememberSaveable { mutableStateOf("Poslednje slušano") }
    val byUri = remember(Hub.songs.toList()) { Hub.songs.associateBy { it.uri } }
    val loved = remember(byUri, Hub.hearts) { Hub.songs.filter { it.uri in Hub.hearts } }
    val lists = remember(byUri, Hub.lists, order) {
        val all = Hub.lists.map { (name, uris) -> name to uris.mapNotNull { byUri[it] } }
        when (order) { "Naziv" -> all.sortedBy { normalize(it.first) }; "Poslednje slušano" -> all.sortedByDescending { (_, t) -> t.maxOfOrNull { Hub.info[it.uri]?.played ?: 0 } ?: 0 }; else -> all }
    }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 28.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Sort(amount(lists.size, "plejlista", "plejliste", "plejlista"), order, listOf("Poslednje slušano", "Naziv", "Redosled dodavanja"), Modifier.padding(start = 4.dp, top = 6.dp)) { order = it } }
        item("hearts") { Tile("Omiljeno", loved.size, { Ui.list = Ui.HEARTS }) { Hearts(it) } }
        items(lists, key = { "list " + it.first }) { (name, tracks) -> Tile(name, tracks.size, { Hub.chooseList(name); Ui.list = name }) { Mosaic(tracks, name, it) } }
        item("new") {
            Tile("Nova plejlista", -1, create) { Box(it.background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) { Icon(Icons.Add, null, Modifier.size(48.dp), tint = muted) } }
        }
    }
}
@Composable private fun Tile(name: String, count: Int, open: () -> Unit, picture: @Composable (Modifier) -> Unit) {
    Column(Modifier.clickable(onClick = open)) {
        picture(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
        Text(text(name), Modifier.padding(start = 2.dp, top = 8.dp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (count < 0) "" else amount(count, "stavka", "stavke", "stavki"), Modifier.padding(start = 2.dp, bottom = 2.dp), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}
@Composable private fun Hearts(modifier: Modifier) = Box(modifier.background(love), Alignment.Center) { Icon(Icons.Heart, null, Modifier.fillMaxSize(.38f), tint = Color.White) }
/** Four covers of a playlist, or one when there are fewer. */
@Composable private fun Mosaic(tracks: List<Track>, name: String, modifier: Modifier) {
    val four = remember(tracks) { tracks.asSequence().distinctBy { Images.key(it) }.take(4).toList() }
    when {
        four.isEmpty() -> Picture(null, name, Icons.Queue, modifier, 0.dp)
        four.size < 4 -> Cover(four[0], modifier, 320, 0.dp)
        else -> Column(modifier) { four.chunked(2).forEach { two -> Row(Modifier.weight(1f)) { two.forEach { Cover(it, Modifier.weight(1f).fillMaxHeight(), corner = 0.dp) } } } }
    }
}

/** One playlist, or the favorites. */
@Composable fun Main.ListPage(name: String) {
    val hearts = name == Ui.HEARTS
    val songs = Hub.songs.toList()
    var query by rememberSaveable(name) { mutableStateOf("") }
    var searching by rememberSaveable(name) { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    BackHandler { if (searching) { searching = false; query = "" } else Ui.list = "" }
    LaunchedEffect(name in Hub.lists) { if (!hearts && name !in Hub.lists) Ui.list = "" }
    val all by produceState<List<Track>?>(null, songs, name, Hub.lists, Hub.hearts) {
        val uris = Hub.lists[name].orEmpty(); val loved = Hub.hearts
        value = withContext(Dispatchers.Default) { if (hearts) songs.filter { it.uri in loved } else songs.associateBy { it.uri }.let { by -> uris.mapNotNull { by[it] } } }
    }
    val tracks = all.orEmpty()
    val shown = remember(tracks, query) { matching(tracks, Hub.info, query) }
    val title = if (hearts) text("Omiljeno") else name
    val first = tracks.firstOrNull()
    val color = if (hearts || first == null) Color(deep(if (hearts) 0xffd0453a.toInt() else plain(name))) else mood(first)
    val light = LocalLight.current
    val back = MaterialTheme.colorScheme.background
    val glow = if (light) lerp(color, Color.White, .72f) else lerp(color, back, .1f)
    val state = rememberLazyListState()
    val status = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current)
    // The color reaches behind the status bar and leaves together with the header.
    Box(Modifier.fillMaxSize().drawBehind {
        val moved = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else Float.MAX_VALUE
        val tall = status + 330.dp.toPx()
        if (moved < tall && !Pick.active) drawRect(Brush.verticalGradient(listOf(glow, back), -status - moved, tall - status - moved), Offset(0f, -status.toFloat()), Size(size.width, (tall - moved).coerceAtLeast(0f)))
    }) {
        PickTracks(shown, if (hearts) "" else name) { Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(Icons.Back, "Nazad") { Ui.list = "" }
                val passed by remember { derivedStateOf { state.firstVisibleItemIndex > 0 } }
                Text(if (passed) title else "", Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tracks.isNotEmpty()) Tool(if (searching) Icons.Close else Icons.Search, if (searching) "Zatvori pretragu" else "Pretraži") { searching = !searching; query = "" }
                var menu by remember { mutableStateOf(false) }
                Box {
                    Tool(Icons.More, "Opcije") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        @Composable fun option(s: String, on: Boolean = true, run: () -> Unit) = DropdownMenuItem({ Text(text(s)) }, { menu = false; run() }, enabled = on)
                        option("Izaberi više", shown.isNotEmpty()) { Pick.begin() }
                        option("Dodaj u red", tracks.isNotEmpty()) { enqueue(tracks) }
                        if (!hearts) {
                            option("Uvezi M3U") { pickList(name) }
                            option("Izvezi M3U", tracks.isNotEmpty()) { Hub.chooseList(name); createList() }
                            option("Obriši plejlistu") { delete = true }
                        }
                    }
                }
            }
            if (searching) Field(query, { query = it }, "Pretraži", Modifier.padding(16.dp, 4.dp))
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = 28.dp)) {
                item("head") {
                    Column(Modifier.padding(20.dp, 8.dp, 20.dp, 10.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            val art = Modifier.size(132.dp).clip(RoundedCornerShape(18.dp))
                            if (hearts) Hearts(art) else Mosaic(tracks, name, art)
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(amount(tracks.size, "stavka", "stavke", "stavki"), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .75f), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (tracks.isNotEmpty()) Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
                            // On a dark page the buttons need to stand out from the glow of the same color.
                            val main = if (light) color else Color.White; val on = if (light) Color.White else color
                            val soft = if (light) color.copy(alpha = .1f) else Color.White.copy(alpha = .14f); val ink = if (light) color else Color.White
                            Button({ start(shown.firstOrNull() ?: tracks.first(), shown.ifEmpty { tracks }) }, Modifier.weight(1f).height(50.dp), colors = ButtonDefaults.buttonColors(main, on)) { Icon(Icons.Play, null, Modifier.size(24.dp)); Spacer(Modifier.width(6.dp)); Text(text("Pusti"), style = MaterialTheme.typography.titleMedium) }
                            FilledIconButton({ shuffled(tracks) }, Modifier.size(50.dp), colors = IconButtonDefaults.filledIconButtonColors(soft, ink)) { Icon(Icons.Shuffle, text("Nasumično")) }
                            val online = tracks.filter { it.online || it.type == "Podcast" }
                            if (online.isNotEmpty()) FilledIconButton({ download(online.map(::entry)) }, Modifier.size(50.dp), colors = IconButtonDefaults.filledIconButtonColors(soft, ink)) { Icon(Icons.Download, text("Preuzmi listu")) }
                        }
                    }
                }
                items(shown, key = { it.uri }) { TrackRow(it, shown) }
                if (all != null && tracks.isEmpty()) item { if (hearts) Empty(Icons.HeartEmpty, "Još nema omiljenih", "Dodirni srce u plejeru da sačuvaš pesmu ovde.") else Empty(Icons.Queue, "Plejlista je prazna", "Otvori opcije neke pesme i izaberi „Dodaj u plejlistu“.", "Pretraži internet") { Ui.page = 1 } }
                else if (query.isNotBlank() && shown.isEmpty()) item { Empty(Icons.Search, "Nema rezultata", "Probaj drugi pojam.") }
            }
        } }
    }
    if (delete) AlertDialog({ delete = false }, { TextButton({ delete = false; Ui.list = ""; Hub.deleteList(name) }) { Text(text("Obriši"), color = MaterialTheme.colorScheme.error) } },
        title = { Text(text("Obriši plejlistu")) }, text = { Text("$name\n\n" + text("Pesme ostaju u biblioteci.")) }, dismissButton = { TextButton({ delete = false }) { Text(text("Otkaži")) } })
}

package rs.mediacore.alpha

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun Main.TrackRow(t: Track, queue: List<Track>, modifier: Modifier = Modifier) {
    val current = Now.id == t.uri
    Row(modifier.fillMaxWidth().pick(t.uri, { queue.map { it.uri } }) { if (current && controller?.currentMediaItem != null) Ui.player = true else start(t, queue) }
        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(10.dp))) { Cover(t, Modifier.size(52.dp)); Heard(t.uri, Modifier.align(Alignment.BottomStart).width(52.dp)); PickMark(t.uri) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) violet else MaterialTheme.colorScheme.onSurface, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
            // The same item can be saved in several formats, so a download also shows which one it is.
            val format = if (t.downloaded) Downloads.jobs.firstOrNull { it.uri == t.uri }?.label else null
            Text(listOfNotNull(format, Hub.info[t.uri]?.line?.takeIf { it.isNotBlank() } ?: text(if (t.online) "Internet" else t.type)).joinToString(" • "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (t.uri in Hub.hearts) Icon(Icons.Heart, text("Omiljeno"), Modifier.size(16.dp), tint = violet)
        if (!Pick.active) Tool(Icons.More, "Opcije", tint = muted) { Ui.options = t }
    }
}

@Composable private fun Header(title: String, action: String? = null, run: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Title(title, Modifier.weight(1f))
        if (action != null) TextButton(run) { Text(text(action)) }
    }
}

// ---- Home ----

@Composable fun Main.Home() {
    val songs = Hub.songs.toList()
    // Sorting thousands of tracks on every progress tick would drop frames.
    val recent by remember { derivedStateOf { smart("Istorija", Hub.songs, Hub.info, Hub.hearts).take(12) } }
    val picks = remember(songs.size, Hub.hearts) { smart("Za tebe", songs, Hub.info, Hub.hearts).take(20) }
    PickTracks(picks) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Media", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Core", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = violet)
                Tool(Icons.Car, "Vožnja") { Ui.drive = true }
                Tool(Icons.Settings, "Podešavanja") { Ui.settings = true }
            }
        }
        Hub.release?.let { r ->
            item {
                Card(Modifier.padding(16.dp, 8.dp).fillMaxWidth()) {
                    Text(text("Dostupno je novo izdanje") + " ${r.version}", Modifier.padding(16.dp, 14.dp, 16.dp, 0.dp), fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(horizontal = 4.dp)) { TextButton({ openRelease() }, enabled = !Hub.busy) { Text(text("Preuzmi i instaliraj")) }; TextButton({ web(r.page) }) { Text(text("Šta je novo")) } }
                }
            }
        }
        item {
            val last = Now.track
            val resume = last != Hub.demo && !Now.playing
            Box(Modifier.padding(16.dp, 10.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(Color(0xff4a2f96), Color(0xff164a5a)))).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text(if (resume) "Nastavi slušanje" else "Tvoj miks"), style = MaterialTheme.typography.labelLarge, color = Color(0xffd9ccff))
                        Text(if (resume) last.title else picks.firstOrNull()?.title ?: Hub.demo.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                            if (resume) Button({ toggle() }) { Icon(Icons.Play, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(text("Nastavi")) }
                            if (resume) FilledTonalButton({ mix() }) { Text(text("Pusti miks")) }
                            else Button({ mix() }) { Icon(Icons.Play, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(text("Pusti miks")) }
                        }
                    }
                    Cover(if (resume) last else picks.firstOrNull() ?: Hub.demo, Modifier.padding(start = 12.dp).size(92.dp), corner = 18.dp)
                }
            }
        }
        if (songs.size == 1) item {
            Column(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(24.dp)).padding(vertical = 14.dp)) {
                Title("Dobro došao u MediaCore", Modifier.padding(horizontal = 20.dp))
                Hint("Dodaj muziku sa telefona ili pronađi nešto na internetu.", Modifier.padding(20.dp, 4.dp))
                Line(Icons.Folder, "Skeniraj folder") { pickFolder() }
                Line(Icons.Add, "Uvezi fajlove") { pickFiles() }
                Line(Icons.Search, "Pretraži internet") { Ui.page = 1 }
            }
        }
        item { News() }
        if (recent.isNotEmpty()) {
            item { Header("Nedavno slušano", "Vidi sve") { Ui.category = "Istorija"; Ui.page = 3 } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent, key = { it.uri }) { t ->
                        Column(Modifier.width(124.dp).clip(RoundedCornerShape(14.dp)).clickable { start(t, recent) }) {
                            Box(Modifier.clip(RoundedCornerShape(14.dp))) { Cover(t, Modifier.size(124.dp), 320, 14.dp); Heard(t.uri, Modifier.align(Alignment.BottomStart).width(124.dp)) }
                            Text(t.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text(Hub.info[t.uri]?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
            }
        }
        item { Header("Za tebe", if (picks.isNotEmpty()) "Pusti sve" else null) { start(picks.first(), picks) } }
        items(picks, key = { it.uri }) { TrackRow(it, picks) }
    } }
}

// ---- Library ----

@Composable fun Main.Library() {
    val names = listOf("Sve", "Omiljeno", "Plejliste", "Preuzeto", "Video", "Započeto", "Istorija", "Najslušanije", "Novo", "Zaboravljeno", "Duplikati", "Statistika")
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("Redosled dodavanja") }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val category = Ui.category
    val songs = Hub.songs.toList()
    // Filtering runs in the background, so typing stays smooth with 20,000 tracks.
    val list by produceState<List<Track>?>(null, songs, category, query, order, Hub.hearts, Hub.lists, Hub.activeList) {
        val info = Hub.info.toMap(); val hearts = Hub.hearts; val mix = Hub.mix
        value = withContext(Dispatchers.Default) {
            val base = when (category) {
                "Sve" -> songs
                "Omiljeno" -> songs.filter { it.uri in hearts }
                "Plejliste" -> songs.associateBy { it.uri }.let { all -> mix.mapNotNull { all[it] } }
                "Preuzeto" -> songs.filter { it.downloaded }
                "Video" -> songs.filter { it.video }
                "Statistika" -> songs.filter { (info[it.uri]?.heard ?: 0) > 0 }.sortedByDescending { info[it.uri]?.heard ?: 0 }.take(10)
                else -> smart(category, songs, info, hearts)
            }
            val found = matching(base, info, query)
            if (category == "Sve" || category == "Omiljeno" || category == "Preuzeto" || category == "Video") when (order) {
                "Naziv" -> found.sortedBy { normalize(it.title) }
                "Izvođač" -> found.sortedWith(compareBy({ info[it.uri]?.artist.isNullOrBlank() }, { normalize(info[it.uri]?.artist.orEmpty()) }, { normalize(it.title) }))
                else -> found
            } else found
        }
    }
    val shown = list
    PickTracks(shown.orEmpty(), if (category == "Plejliste") Hub.activeList else "") { Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text("Biblioteka"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Box {
                Tool(Icons.Queue, "Poređaj") { menu = true }
                DropdownMenu(menu, { menu = false }) { listOf("Redosled dodavanja", "Naziv", "Izvođač").forEach { o -> DropdownMenuItem({ Text(text(o)) }, { order = o; menu = false }, trailingIcon = { if (o == order) Icon(Icons.Check, null) }) } }
            }
            if (!shown.isNullOrEmpty()) Tool(Icons.Checks, "Izaberi više") { Pick.begin() }
            Tool(Icons.Folder, "Skeniraj folder") { pickFolder() }
            Tool(Icons.Add, "Uvezi fajlove") { pickFiles() }
        }
        Field(query, { query = it }, "Pretraži biblioteku", Modifier.padding(16.dp, 6.dp))
        Chips(Modifier.padding(vertical = 4.dp)) { names.forEach { n -> Chip(n, n == category) { Ui.category = n } } }
        key(category) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
                if (category == "Plejliste") item {
                    Column {
                        Chips { Hub.lists.keys.forEach { n -> Chip(n, n == Hub.activeList) { Hub.chooseList(n) } }; Chip("Nova plejlista", icon = Icons.Add) { naming = true } }
                        Chips { AssistChip({ pickList() }, { Text(text("Uvezi M3U")) }); AssistChip({ Ui.spotify = true }, { Text(text("Uvezi sa Spotify-ja")) }); AssistChip({ createList() }, { Text(text("Izvezi M3U")) }, enabled = Hub.mix.isNotEmpty()); AssistChip({ Hub.deleteList(Hub.activeList) }, { Text(text("Obriši plejlistu")) }) }
                    }
                }
                if (category == "Statistika") item {
                    val minutes = Hub.elapsed / 60000
                    Column(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(20.dp)) {
                        Text(text("Slušanje na uređaju"), color = violet)
                        Text("${minutes / 60} h ${minutes % 60} min", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Hint("${songs.size}  ♫   •   ${Hub.hearts.size}  ♥")
                    }
                }
                if (!shown.isNullOrEmpty()) item { Header("${text(if (category == "Plejliste") Hub.activeList else category)}  ·  ${shown.size}", "Pusti sve") { start(shown.first(), shown) } }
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
    if (naming) NameDialog("Nova plejlista", "Napravi", { naming = false }) { Hub.chooseList(it) }
}

@Composable fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onSearch: (() -> Unit)? = null) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    TextField(value, change, modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
        placeholder = { Text(text(hint)) }, leadingIcon = { Icon(Icons.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) Tool(Icons.Close, "Obriši tekst") { change("") } },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus(); onSearch?.invoke() }),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
}
@Composable fun NameDialog(title: String, confirm: String, close: () -> Unit, done: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(close, { TextButton({ done(name.trim()); close() }, enabled = name.isNotBlank()) { Text(text(confirm)) } }, title = { Text(text(title)) },
        text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text(text("Naziv")) }) }, dismissButton = { TextButton(close) { Text(text("Otkaži")) } })
}

// ---- Downloads ----

@Composable fun Main.DownloadList() {
    var link by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf(false) }
    val active = Downloads.jobs.filter { it.stage != Stage.DONE }
    val done = Hub.songs.filter { it.downloaded }.asReversed()
    PickTracks(done) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text("Preuzimanja"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (done.isNotEmpty()) Tool(Icons.Checks, "Izaberi više") { Pick.begin() }
                Tool(Icons.Add, "Dodaj link") { link = true }
            }
            Line(Icons.Download, "Samo Wi-Fi", trailing = { Switch(Hub.wifi, null) }) { Hub.wifi = !Hub.wifi; Hub.prefs.edit().putBoolean("wifi", Hub.wifi).apply(); Downloads.kick() }
        }
        if (active.isNotEmpty()) item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Title(text("Aktivna preuzimanja") + if (active.size > 1) "  ·  ${active.size}" else "", Modifier.weight(1f))
                if (active.size > 1) {
                    if (active.any { it.active }) Tool(Icons.Pause, "Pauziraj sve") { Downloads.pauseAll() } else Tool(Icons.Play, "Nastavi sve", tint = violet) { Downloads.resumeAll() }
                    Tool(Icons.Close, "Otkaži sve", tint = muted) { cancel = true }
                }
            }
        }
        items(active, key = { "job${it.id}" }) { JobRow(it, Modifier.animateItem()) }
        if (done.isNotEmpty()) item { Header("${text("Preuzeto")}  ·  ${done.size}", "Pusti sve") { val same = done.filter { it.video == done.first().video }; start(same.first(), same) } }
        items(done, key = { it.uri }) { TrackRow(it, done.filter { x -> x.video == it.video }, Modifier.animateItem()) }
        if (done.isNotEmpty() && android.os.Build.VERSION.SDK_INT >= 29) item { Hint("Fajlovi su u folderima Music/MediaCore i Movies/MediaCore.", Modifier.padding(16.dp, 12.dp)) }
        if (active.isEmpty() && done.isEmpty()) item { Empty(Icons.Download, "Nema preuzimanja", "Pronađi snimak u pretrazi i dodirni strelicu za preuzimanje.", "Pretraži internet") { Ui.page = 1 } }
    } }
    if (link) LinkDialog { link = false }
    if (cancel) AlertDialog({ cancel = false }, { TextButton({ Downloads.cancelAll(); cancel = false }) { Text(text("Otkaži sve"), color = MaterialTheme.colorScheme.error) } },
        title = { Text(text("Otkaži sve")) }, text = { Text(text("Nedovršena preuzimanja će biti uklonjena. Gotovi fajlovi ostaju.")) }, dismissButton = { TextButton({ cancel = false }) { Text(text("Nazad")) } })
}
@Composable private fun JobRow(job: Download, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Remote(job.image, job.title, Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), Arrangement.spacedBy(5.dp)) {
            Text(job.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (job.stage == Stage.JOINING && job.total <= 1 || job.stage == Stage.RUNNING && job.total <= 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (job.total > 0) LinearProgressIndicator({ (job.done.toFloat() / job.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = if (job.stage == Stage.RUNNING || job.stage == Stage.JOINING) violet else muted, drawStopIndicator = {})
            Text(if (job.stage == Stage.RUNNING) describe(job) else job.label + " • " + describe(job), style = MaterialTheme.typography.bodySmall, color = if (job.stage == Stage.FAILED) MaterialTheme.colorScheme.error else muted)
        }
        if (job.active) Tool(Icons.Pause, "Pauziraj") { Downloads.pause(job.id) }
        else Tool(if (job.stage == Stage.FAILED) Icons.Retry else Icons.Play, if (job.stage == Stage.FAILED) "Pokušaj ponovo" else "Nastavi", tint = violet) { Downloads.resume(job.id) }
        Tool(Icons.Close, "Otkaži", tint = muted) { Downloads.cancel(job.id) }
    }
}
@Composable private fun Main.LinkDialog(close: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var video by remember { mutableStateOf(false) }
    val address = link(url)
    val page = address != null && Pipes.supported(address)
    val many = remember(url) { links(url).filter { Pipes.supported(it) && Pipes.kind(it) == "Snimak" } }
    AlertDialog(close, {
        TextButton({
            if (many.size > 1) openLinks(many)
            else if (page) Pipes.kind(address!!).let { kind ->
                if (kind == "Snimak") Ui.source = Pipes.Entry(name.trim(), address, kind, "", "")
                else { Finder.query = address; Finder.open(Pipes.Entry(name.trim(), address, kind, "", "")); Ui.page = 1 }
            }
            else { askNotifications(); Downloads.add(address!!, name.ifBlank { Uri.parse(address).lastPathSegment?.substringBeforeLast('.') ?: "Snimak" }, Uri.parse(address).host.orEmpty(), "", null, video = video || Regex("\\.(mp4|webm|mkv)$").containsMatchIn(Uri.parse(address).path.orEmpty().lowercase())) }
            close()
        }, enabled = address != null) { Text(text(if (page) "Izaberi format" else "Preuzmi") + if (many.size > 1) " (${many.size})" else "") }
    }, title = { Text(text("Dodaj link")) }, dismissButton = { TextButton(close) { Text(text("Otkaži")) } }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(url, { url = it }, label = { Text("https://…") }, maxLines = 5)
            if (page) Hint("Može i više linkova, svaki u novom redu.")
            if (!page) {
                OutlinedTextField(name, { name = it }, label = { Text(text("Naziv")) }, singleLine = true)
                Row { Chip("Zvuk", !video) { video = false }; Spacer(Modifier.width(8.dp)); Chip("Video", video) { video = true } }
            }
            Hint("Preuzimaj samo sadržaj za koji imaš dozvolu.")
        }
    })
}

// ---- Mini player and driving mode ----

@Composable fun Main.MiniPlayer() {
    val t = Now.track
    Column(Modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClickLabel = t.title) { Ui.player = true }) {
        Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(t, Modifier.size(42.dp), corner = 8.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Hub.info[t.uri]?.artist?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted) }
            }
            PlayButton(Modifier.size(48.dp))
            Tool(Icons.Next, "Sledeća", enabled = controller?.currentMediaItem != null) { controller?.seekToNextMediaItem() }
        }
        val part = if (Now.duration > 0) (Now.position.toFloat() / Now.duration).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth(part).height(2.dp).background(violet))
    }
}
/** Shows a spinner while an online stream is being prepared, so a tap never looks ignored. */
@Composable fun Main.PlayButton(modifier: Modifier, filled: Boolean = false) {
    val tint = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val name = text(if (Now.playing || Now.loading) "Pauza" else "Pusti")
    Box(modifier.clip(CircleShape).then(if (filled) Modifier.background(violet) else Modifier).clickable { toggle() }.semantics { contentDescription = name }, Alignment.Center) {
        if (Now.loading) CircularProgressIndicator(Modifier.fillMaxSize(.5f), tint, strokeWidth = 2.5.dp)
        else Icon(if (Now.playing) Icons.Pause else Icons.Play, null, Modifier.fillMaxSize(if (filled) .5f else .56f), tint = tint)
    }
}
@Composable fun Main.Drive() {
    val t = Now.track
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        FilledTonalButton({ Ui.drive = false }, Modifier.heightIn(min = 60.dp)) { Icon(Icons.Close, null); Spacer(Modifier.width(8.dp)); Text(text("Izađi iz režima vožnje")) }
        Cover(t, Modifier.weight(1f, false).padding(20.dp).aspectRatio(1f), 640, 28.dp)
        Text(t.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            FilledTonalIconButton({ controller?.seekToPrevious() }, Modifier.size(88.dp)) { Icon(Icons.Previous, text("Prethodna"), Modifier.size(44.dp)) }
            PlayButton(Modifier.size(112.dp), true)
            FilledTonalIconButton({ controller?.seekToNextMediaItem() }, Modifier.size(88.dp)) { Icon(Icons.Next, text("Sledeća"), Modifier.size(44.dp)) }
        }
    }
}

package rs.mediacore.alpha

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) accent else MaterialTheme.colorScheme.onSurface, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
            // The same item can be saved in several formats, so a download also shows which one it is.
            val format = if (t.downloaded) Downloads.jobs.firstOrNull { it.uri == t.uri }?.label else null
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.downloaded) Icon(Icons.Check, text("Preuzeto"), Modifier.padding(end = 4.dp).size(14.dp), tint = Color(0xff2fa37f))
                Text(listOfNotNull(format, Hub.info[t.uri]?.line?.takeIf { it.isNotBlank() } ?: text(if (t.online) "Internet" else t.type)).joinToString(" • "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        if (t.uri in Hub.hearts) Icon(Icons.Heart, text("Omiljeno"), Modifier.size(16.dp), tint = love)
        if (!Pick.active) Tool(Icons.More, "Opcije", tint = muted) { Ui.options = t }
    }
}

@Composable fun Header(title: String, action: String? = null, run: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Title(title, Modifier.weight(1f))
        if (action != null) TextButton(run) { Text(text(action), color = muted) }
    }
}
/** The name of a screen with its actions. */
@Composable fun Top(title: String, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 4.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

// ---- Home ----

@Composable fun Main.Home() {
    val songs = Hub.songs.toList()
    // Sorting thousands of tracks on every progress tick would drop frames.
    val recent by remember { derivedStateOf { smart("Istorija", Hub.songs, Hub.info, Hub.hearts).take(12) } }
    val begun by remember { derivedStateOf { Hub.songs.count { (Hub.info[it.uri]?.at ?: 0) > 0 } } }
    val picks = remember(songs.size, Hub.hearts) { smart("Za tebe", songs, Hub.info, Hub.hearts).take(20) }
    PickTracks(picks) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 6.dp, top = 4.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Media", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Core", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = accent)
                Tool(Icons.History, "Statistika") { Ui.shelf("Statistika") }
                Tool(Icons.Car, "Vožnja") { Ui.drive = true }
                Tool(Icons.Settings, "Podešavanja") { Ui.settings = true }
            }
        }
        Hub.release?.let { r ->
            item {
                Column(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp))) {
                    Text(text("Dostupno je novo izdanje") + " ${r.version}", Modifier.padding(16.dp, 14.dp, 16.dp, 0.dp), fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(horizontal = 4.dp)) { TextButton({ openRelease() }, enabled = !Hub.busy) { Text(text("Preuzmi i instaliraj")) }; TextButton({ web(r.page) }) { Text(text("Šta je novo")) } }
                }
            }
        }
        item {
            Chips {
                Chip("Za tebe", true) { mix() }
                Chip("Pametne") { Ui.shelf("Pametne") }
                listOf("Radio","Podcast").forEach { s -> Chip(s) { Finder.query = ""; Finder.source = s; Finder.search(); Ui.page = 1 } }
                Chip("Statistika", icon = Icons.History) { Ui.shelf("Statistika") }
            }
            Hero(picks)
        }
        if (songs.size == 1) item {
            Column(Modifier.padding(16.dp, 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(24.dp)).padding(vertical = 14.dp)) {
                Title("Dobro došli u MediaCore", Modifier.padding(horizontal = 20.dp))
                Hint("Dodaj muziku sa telefona ili pronađi nešto na internetu.", Modifier.padding(20.dp, 4.dp))
                Line(Icons.Folder, "Skeniraj folder") { pickFolder() }
                Line(Icons.Add, "Uvezi fajlove") { pickFiles() }
                Line(Icons.Search, "Pretraži internet") { Ui.page = 1 }
            }
        } else item {
            Column(Modifier.padding(16.dp, 6.dp), Arrangement.spacedBy(10.dp)) {
                Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                    Quick(Icons.Heart, love, "Omiljeno", amount(Hub.hearts.size, "stavka", "stavke", "stavki")) { Ui.shelf("Plejliste", Ui.HEARTS) }
                    Quick(Icons.Shuffle, Color(0xfff0a93a), "Tvoj miks", text("Na osnovu slušanja")) { mix() }
                }
                Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                    Quick(Icons.Download, Color(0xff3fb294), "Preuzeto", amount(songs.count { it.downloaded }, "stavka", "stavke", "stavki")) { Ui.shelf("Preuzeto") }
                    Quick(Icons.History, Color(0xff6f9bf0), "Započeto", amount(begun, "stavka", "stavke", "stavki")) { Ui.shelf("Započeto") }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { Header("Nedavno slušano", "Vidi sve") { Ui.shelf("Istorija") } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent, key = { it.uri }) { t ->
                        Column(Modifier.width(132.dp).clickable { start(t, recent) }) {
                            Box(Modifier.clip(RoundedCornerShape(14.dp))) { Cover(t, Modifier.size(132.dp), 320, 14.dp); Heard(t.uri, Modifier.align(Alignment.BottomStart).width(132.dp)) }
                            Text(t.title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(Hub.info[t.uri]?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
            }
        }
        item { News() }
        item { Header("Za tebe", if (picks.isNotEmpty()) "Pusti sve" else null) { start(picks.first(), picks) } }
        items(picks, key = { it.uri }) { TrackRow(it, picks) }
    } }
}
/** The last item with its whole cover, one tap from playing on. */
@Composable private fun Main.Hero(picks: List<Track>) {
    val last = Now.track
    val fresh = last == Hub.demo
    val t = if (fresh) picks.firstOrNull() ?: last else last
    val color = mood(t)
    val shape = RoundedCornerShape(26.dp)
    Box(Modifier.padding(16.dp, 8.dp).fillMaxWidth().height(if (Hub.songs.size == 1) 186.dp else 216.dp).clip(shape).background(color).clickable { if (controller?.currentMediaItem != null && !fresh) Ui.player = true else if (fresh) mix() else toggle() }) {
        Cover(t, Modifier.fillMaxSize(), 720, 0.dp)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to color.copy(alpha = .1f), .4f to color.copy(alpha = .55f), 1f to color)))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp, 16.dp)) {
            Text(text(if (fresh) "Tvoj miks" else if (Now.playing) "Sada svira" else "Nastavi slušanje"), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = .9f))
            Text(t.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Hub.info[t.uri]?.artist?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(highlight(false)).clickable { if (fresh) mix() else toggle() }.semantics { contentDescription = text(if (Now.playing) "Pauza" else "Pusti") }, Alignment.Center) {
                    if (Now.loading) CircularProgressIndicator(Modifier.size(24.dp), color, strokeWidth = 2.5.dp) else Icon(if (Now.playing) Icons.Pause else Icons.Play, null, Modifier.size(28.dp), tint = color)
                }
                if (Now.duration > 0 && !fresh) {
                    Box(Modifier.weight(1f).height(4.dp).background(Color.White.copy(alpha = .3f), CircleShape)) { Box(Modifier.fillMaxHeight().fillMaxWidth((Now.position.toFloat() / Now.duration).coerceIn(0f, 1f)).background(Color.White, CircleShape)) }
                    Text("${clock(Now.position)} / ${clock(Now.duration)}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
        }
    }
}
@Composable private fun RowScope.Quick(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, name: String, detail: String, action: () -> Unit) {
    Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = action).padding(13.dp, 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(icon, null, tint = color)
        Column {
            Text(text(name), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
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
            Top("Preuzimanja") {
                if (done.isNotEmpty()) Tool(Icons.Checks, "Izaberi više") { Pick.begin() }

            }
            Button({ link = true }, Modifier.fillMaxWidth().padding(horizontal = 18.dp)) { Icon(Icons.Add, null); Text(text("Dodaj link")) }
            Line(Icons.Download, "Samo Wi-Fi", wishes[Hub.defaultFormat].label, trailing = { Switch(Hub.wifi, null) }) { Hub.wifi = !Hub.wifi; Hub.prefs.edit().putBoolean("wifi", Hub.wifi).apply(); Downloads.kick() }
        }
        if (active.isNotEmpty()) item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Title(text("Aktivna preuzimanja") + if (active.size > 1) "  ·  ${active.size}" else "", Modifier.weight(1f))
                if (active.size > 1) {
                    if (active.any { it.active }) Tool(Icons.Pause, "Pauziraj sve") { Downloads.pauseAll() } else Tool(Icons.Play, "Nastavi sve") { Downloads.resumeAll() }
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
            else if (job.total > 0) LinearProgressIndicator({ (job.done.toFloat() / job.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = if (job.stage == Stage.RUNNING || job.stage == Stage.JOINING) MaterialTheme.colorScheme.primary else muted, drawStopIndicator = {})
            Text(if (job.stage == Stage.RUNNING) describe(job) else job.label + " • " + describe(job), style = MaterialTheme.typography.bodySmall, color = if (job.stage == Stage.FAILED) MaterialTheme.colorScheme.error else muted)
        }
        if (job.active) Tool(Icons.Pause, "Pauziraj") { Downloads.pause(job.id) }
        else Tool(if (job.stage == Stage.FAILED) Icons.Retry else Icons.Play, if (job.stage == Stage.FAILED) "Pokušaj ponovo" else "Nastavi") { Downloads.resume(job.id) }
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
    val color = mood(t)
    var pull by remember { mutableFloatStateOf(0f) }
    val far = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color).clickable(onClickLabel = t.title) { Ui.player = true }
        // A swipe changes the song, because the bar has no room for more buttons.
        .draggable(rememberDraggableState { pull += it }, Orientation.Horizontal, onDragStopped = { if (pull < -far) controller?.seekToNextMediaItem() else if (pull > far) controller?.seekToPreviousMediaItem(); pull = 0f })
        .semantics { customActions = listOf(CustomAccessibilityAction(text("Sledeća")) { controller?.seekToNextMediaItem(); true }, CustomAccessibilityAction(text("Prethodna")) { controller?.seekToPreviousMediaItem(); true }) }) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp).offset { androidx.compose.ui.unit.IntOffset((pull / 3).toInt(), 0) }, verticalAlignment = Alignment.CenterVertically) {
            Cover(t, Modifier.size(46.dp), corner = 11.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Hub.info[t.uri]?.artist?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .8f)) }
            }
            Loved(t)
            PlayButton(Modifier.size(48.dp))
        }
        val part = if (Now.duration > 0) (Now.position.toFloat() / Now.duration).coerceIn(0f, 1f) else 0f
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(part).height(3.dp).background(highlight(false)))
    } }
}
/** The heart of the current track. Loving something from the internet also saves it. */
@Composable fun Loved(t: Track, modifier: Modifier = Modifier) {
    val on = t.uri in Hub.hearts
    Tool(if (on) Icons.Heart else Icons.HeartEmpty, if (on) "Ukloni iz omiljenog" else "Dodaj u omiljeno", modifier, tint = if (on) highlight(false) else Color.White) { if (Hub.songs.none { it.uri == t.uri }) { Hub.add(listOf(t)); keep(t) }; Hub.heart(t.uri) }
}
/** Shows a spinner while an online stream is being prepared, so a tap never looks ignored. */
@Composable fun Main.PlayButton(modifier: Modifier, filled: Boolean = false) {
    val tint = if (filled) MaterialTheme.colorScheme.onPrimary else LocalContentColor.current
    val name = text(if (Now.playing || Now.loading) "Pauza" else "Pusti")
    Box(modifier.clip(CircleShape).then(if (filled) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier).clickable { toggle() }.semantics { contentDescription = name }, Alignment.Center) {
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
        if (Now.duration > 0) LinearProgressIndicator({ (Now.position.toFloat() / Now.duration.coerceAtLeast(1)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 10.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            FilledTonalIconButton({ controller?.seekToPrevious() }, Modifier.size(88.dp)) { Icon(Icons.Previous, text("Prethodna"), Modifier.size(44.dp)) }
            PlayButton(Modifier.size(112.dp), true)
            FilledTonalIconButton({ controller?.seekToNextMediaItem() }, Modifier.size(88.dp)) { Icon(Icons.Next, text("Sledeća"), Modifier.size(44.dp)) }
        }
    }
}

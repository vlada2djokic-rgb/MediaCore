package rs.mediacore.alpha

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Items ticked on the current screen. A long press starts the selection, a tap adds or removes an
 * item, and another long press adds everything between it and the last touched item.
 */
object Pick {
    var active by mutableStateOf(false)
        private set
    var on by mutableStateOf(setOf<String>())
        private set
    private var last = ""

    fun begin(id: String? = null) { active = true; on = setOfNotNull(id); last = id.orEmpty() }
    fun clear() { active = false; on = emptySet(); last = "" }
    fun toggle(id: String) { last = id; on = if (id in on) on - id else on + id; if (on.isEmpty()) active = false }
    fun press(id: String, all: List<String>) { if (!active) begin(id) else { on = on + between(all, last, id); last = id } }
    fun all(ids: List<String>) { on = if (on.containsAll(ids)) emptySet() else ids.toSet() }
}
/** Everything from one item to the other, in either direction. */
fun between(all: List<String>, from: String, to: String): List<String> {
    val a = all.indexOf(from); val b = all.indexOf(to)
    return if (a < 0 || b < 0) listOf(to) else all.subList(minOf(a, b), maxOf(a, b) + 1)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun Modifier.pick(id: String, all: () -> List<String>, click: () -> Unit): Modifier {
    val touch = LocalHapticFeedback.current
    val on = Pick.active && id in Pick.on
    return (if (on) background(accent.copy(alpha = .16f)) else this)
        .combinedClickable(onLongClickLabel = text("Izaberi više"), onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); Pick.press(id, all()) }) { if (Pick.active) Pick.toggle(id) else click() }
        .then(if (Pick.active) Modifier.semantics { selected = on } else Modifier)
}
/** The tick drawn over a cover. */
@Composable fun BoxScope.PickMark(id: String) {
    if (!Pick.active) return
    val on = id in Pick.on
    Box(Modifier.matchParentSize().background(Color(if (on) 0x99000000 else 0x55000000)), Alignment.Center) {
        Box(Modifier.size(26.dp).background(if (on) accent else Color.Transparent, CircleShape).border(2.dp, if (on) accent else Color.White, CircleShape), Alignment.Center) {
            if (on) Icon(Icons.Check, null, Modifier.size(18.dp), tint = if (LocalLight.current) Color.White else Color(0xff1b1a1d))
        }
    }
}

class Act(val icon: ImageVector, val name: String, val danger: Boolean = false, val run: () -> Unit)

/** Covers the screen header with the number of ticked items and puts the actions within reach of the thumb. */
@Composable fun <T> Main.Pickable(items: List<T>, id: (T) -> String, height: Dp, actions: (List<T>) -> List<Act>, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            content()
            if (Pick.active) Row(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.background).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = remember(items, Pick.on) { items.count { id(it) in Pick.on } }
                Tool(Icons.Close, "Završi izbor") { Pick.clear() }
                Text(text("Izabrano: ") + count, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                TextButton({ Pick.all(items.map(id)) }) { Text(text(if (count == items.size && count > 0) "Poništi izbor" else "Izaberi sve")) }
            }
        }
        if (Pick.active) {
            val chosen = remember(items, Pick.on) { items.filter { id(it) in Pick.on } }
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 4.dp)) {
                if (chosen.isEmpty()) Hint("Dodirni stavke. Dug pritisak bira sve do te stavke.", Modifier.padding(20.dp, 18.dp))
                else actions(chosen).forEach { a ->
                    val tint = if (a.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    Column(Modifier.weight(1f).clickable { a.run() }.padding(2.dp, 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(a.icon, null, tint = tint)
                        Text(text(a.name), Modifier.padding(top = 4.dp), color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    BackHandler(Pick.active) { Pick.clear() }
}

/** What can be done with several library tracks. */
@Composable fun Main.PickTracks(items: List<Track>, list: String = "", content: @Composable () -> Unit) {
    var sheet by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(listOf<Track>()) }
    fun open(name: String, tracks: List<Track>) { chosen = tracks; sheet = name }
    fun discard(tracks: List<Track>) {
        if (tracks.any { it.downloaded }) open("delete", tracks) else { Hub.remove(tracks); Pick.clear() }
    }
    Pickable(items, { it.uri }, 54.dp, { tracks ->
        val online = tracks.filter { it.online || it.type == "Podcast" }
        listOfNotNull(
            Act(Icons.Play, "Pusti") { start(tracks.first(), tracks); Pick.clear() },
            Act(Icons.Queue, "Plejlista") { open("lists", tracks) },
            if (online.isNotEmpty()) Act(Icons.Download, "Preuzmi") { download(online.map(::entry)) }
            else if (tracks.all { it.uri.startsWith("content:") }) Act(Icons.Share, "Podeli") { shareFiles(tracks); Pick.clear() } else null,
            Act(Icons.Delete, if (tracks.any { it.downloaded }) "Obriši" else "Ukloni", true) { discard(tracks) },
            Act(Icons.More, "Još") { open("more", tracks) },
        )
    }, content)
    val close = { sheet = "" }
    when (sheet) {
        "tags" -> BatchTags(chosen) { close(); Pick.clear() }
        "lists" -> ListsSheet(chosen) { close(); Pick.clear() }
        "delete" -> {
            val files = chosen.filter { it.downloaded }
            AlertDialog(close, { TextButton({ close(); Pick.clear(); if (files.any { it.uri == Now.id }) controller?.let { it.stop(); it.clearMediaItems() }; Hub.deleteFiles(files); Hub.remove(chosen - files.toSet()) }) { Text(text("Obriši"), color = MaterialTheme.colorScheme.error) } },
                title = { Text(text("Obriši izabrano")) }, dismissButton = { TextButton(close) { Text(text("Otkaži")) } },
                text = { Text(text("Trajno se brišu sa telefona: ") + files.size + if (files.size < chosen.size) "\n" + text("Uklanjaju se samo iz biblioteke: ") + (chosen.size - files.size) else "") })
        }
        "more" -> Sheet(close, text("Izabrano: ") + chosen.size) {
            fun done(run: () -> Unit) { run(); close(); Pick.clear() }
            Line(Icons.Edit, label("Uredi oznake", "Edit tags")) { sheet = "tags" }
            Line(Icons.Queue, "Pusti sledeće") { done { enqueue(chosen, true) } }
            Line(Icons.Add, "Dodaj u red") { done { enqueue(chosen) } }
            val loved = chosen.all { it.uri in Hub.hearts }
            Line(if (loved) Icons.Heart else Icons.HeartEmpty, if (loved) "Ukloni iz omiljenog" else "Dodaj u omiljeno") { done { Hub.heart(chosen.map { it.uri }, !loved) } }
            if (list.isNotEmpty()) Line(Icons.Close, "Ukloni iz ove plejliste") { done { Hub.leave(list, chosen.map { it.uri }) } }
            if (chosen.all { it.uri.startsWith("content:") }) Line(Icons.Share, "Podeli fajlove") { done { shareFiles(chosen) } }
            val links = chosen.filter { it.uri.startsWith("https://") }
            if (links.isNotEmpty()) Line(Icons.Share, "Podeli linkove") { done { shareLink(links.joinToString("\n") { it.uri }) } }
        }
    }
}

/** Puts the tracks into one of the playlists. */
@Composable fun Main.ListsSheet(tracks: List<Track>, close: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    fun into(name: String) {
        Hub.add(tracks); tracks.forEach { if (it.uri.startsWith("https://")) keep(it) }
        Hub.join(name, tracks.map { it.uri })
        Hub.say(text("Dodato u plejlistu") + ": $name")
        close()
    }
    if (naming) NameDialog("Nova plejlista", "Napravi", { naming = false }, ::into)
    else Sheet(close, "Dodaj u plejlistu") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Line(Icons.Add, "Nova plejlista") { naming = true }
            Hub.lists.forEach { (name, uris) -> Line(Icons.Queue, name, "${uris.size}") { into(name) } }
        }
    }
}

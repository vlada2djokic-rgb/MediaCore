package rs.mediacore.alpha

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.*
import java.io.InputStream

/** A song named in a list from another service. */
data class Wanted(val title: String, val artist: String, val seconds: Long = -1)

// ---- Reading lists ----

fun csv(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
    val first = text.lineSequence().firstOrNull().orEmpty()
    val split = listOf(',', ';', '\t').maxBy { c -> first.count { it == c } }
    fun end() { row.add(cell.toString()); cell.clear() }
    while (i < text.length) {
        val c = text[i++]
        when {
            quoted && c == '"' -> if (i < text.length && text[i] == '"') { cell.append('"'); i++ } else quoted = false
            quoted -> cell.append(c)
            c == '"' -> quoted = true
            c == split -> end()
            c == '\n' -> { end(); if (row.any { it.isNotBlank() }) rows.add(row); row = mutableListOf() }
            c != '\r' -> cell.append(c)
        }
    }
    end(); if (row.any { it.isNotBlank() }) rows.add(row)
    return rows
}
/** Finds songs in a JSON, CSV or plain text list. The result is grouped by playlist name. */
fun readSongs(name: String, raw: String): Map<String, List<Wanted>> {
    val text = raw.removePrefix("\uFEFF").trim()
    val fallback = name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Spotify" }
    val out = LinkedHashMap<String, MutableList<Wanted>>()
    fun put(list: String, title: String, artist: String, seconds: Long = -1) { if (title.isNotBlank()) out.getOrPut(list.trim().take(60).ifBlank { fallback }) { mutableListOf() }.add(Wanted(title.trim(), artist.trim(), seconds)) }
    if (text.startsWith("{") || text.startsWith("[")) {
        fun JSONObject.word(vararg keys: String) = keys.firstNotNullOfOrNull { k -> (opt(k) as? String)?.takeIf { it.isNotBlank() } }
        fun walk(x: Any?, list: String) {
            when (x) {
                is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i), list)
                is JSONObject -> {
                    val title = x.word("trackName", "track", "title"); val artist = x.word("artistName", "artist")
                    if (title != null && artist != null) put(list, title, artist)
                    else x.keys().forEach { k -> if (k != "episode") walk(x.opt(k), if (x.opt("items") is JSONArray) x.word("name") ?: list else list) }
                }
            }
        }
        walk(JSONTokener(text).nextValue(), if (fallback.startsWith("YourLibrary")) "Spotify • Sačuvane pesme" else fallback)
        return out
    }
    val rows = csv(text)
    val head = rows.firstOrNull().orEmpty().map { it.trim().lowercase() }
    fun column(vararg names: String) = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } } ?: -1
    val title = column("track name", "title", "song", "name", "naziv")
    val artist = column("artist name(s)", "artist name", "artist", "artists", "izvođač")
    if (title >= 0 && artist >= 0) {
        val list = column("playlist name", "playlist"); val ms = column("track duration (ms)", "duration (ms)", "duration_ms")
        rows.drop(1).forEach { r -> put(r.getOrNull(list).orEmpty(), r.getOrNull(title).orEmpty(), r.getOrNull(artist).orEmpty(), r.getOrNull(ms)?.trim()?.toLongOrNull()?.div(1000) ?: -1) }
    } else text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && "://" !in it }.forEach { l ->
        val p = l.split(Regex("\\s+[-–—]\\s+"), 2)
        if (p.size == 2) put(fallback, p[1], p[0])
    }
    return out
}
/** Spotify sends account data as a ZIP. Other tools give one file, or a ZIP with a file for each playlist. */
fun readSongs(name: String, input: InputStream): Map<String, List<Wanted>> {
    val source = input.buffered()
    source.mark(4)
    val zip = source.read() == 'P'.code && source.read() == 'K'.code
    source.reset()
    fun limited(s: InputStream): String { val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16384); while (true) { val n = s.read(b); if (n < 0) break; require(out.size() + n < 30_000_000); out.write(b, 0, n) }; return out.toString("UTF-8") }
    if (!zip) return readSongs(name, limited(source))
    val out = LinkedHashMap<String, List<Wanted>>()
    val z = java.util.zip.ZipInputStream(source)
    var files = 0
    while (true) {
        val e = z.nextEntry ?: break
        // Some programs write Windows separators into the archive.
        val file = e.name.replace('\\', '/').substringAfterLast('/')
        // The rest of the account data, such as listening history and payments, is not read.
        if (e.isDirectory || files >= 500 || !(file.endsWith(".csv", true) || file.startsWith("Playlist") && file.endsWith(".json") || file.startsWith("YourLibrary") && file.endsWith(".json"))) continue
        files++
        runCatching { readSongs(file, limited(z)) }.getOrNull()?.forEach { (list, songs) -> out[list] = out[list].orEmpty() + songs }
    }
    return out
}

// ---- Finding the songs ----

private val variants = listOf("live", "cover", "karaoke", "instrumental", "remix", "sped", "slowed", "nightcore", "8d", "tribute", "uzivo", "acoustic", "demo")
private fun words(s: String) = normalize(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
/** Title without "(feat. X)" and "- Remastered 2011", which other services write differently. */
private fun core(title: String) = title.replace(Regex("\\s[-–]\\s.*(remaster|version|edit|mix|mono|stereo|single|live|deluxe).*$", RegexOption.IGNORE_CASE), "").replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ").trim().ifBlank { title }

/** The result that is surely the same song, or null. A missing song is better than a wrong one. */
fun best(want: Wanted, items: List<Pipes.Entry>): Pipes.Entry? {
    val title = words(core(want.title)); val asked = words(want.title).toSet()
    val artists = want.artist.split(Regex("[,;&]|\\sfeat\\.?\\s")).map { words(it) }.filter { it.isNotEmpty() }
    return items.filter { it.kind == "Snimak" }.mapIndexedNotNull { i, e ->
        val name = words(e.title); val by = words(e.author)
        if (!name.containsAll(title)) return@mapIndexedNotNull null
        // "Đorđe" and "Djordje" are written both ways, and channel names join words, such as ColdplayVEVO.
        val joined = by.joinToString("")
        if (artists.isNotEmpty() && artists.none { a -> by.containsAll(a) || name.containsAll(a) || a.joinToString("") in joined }) return@mapIndexedNotNull null
        val off = if (want.seconds > 0 && e.seconds > 0) kotlin.math.abs(want.seconds - e.seconds) else -1
        if (off > 45) return@mapIndexedNotNull null
        val wrong = variants.count { (it in name) != (it in asked) }
        val extra = (name.toSet() - title.toSet() - artists.flatten().toSet()).size
        e to (if (off in 0..3) 0.0 else if (off < 0) 2.0 else 1 + off / 10.0) + wrong * 6 + extra * .3 + i * .2
    }.minByOrNull { it.second }?.takeIf { it.second < 6 }?.first
}
private fun find(want: Wanted): Pipes.Entry? {
    val q = "${want.artist.split(',', ';').first()} ${core(want.title)}".trim()
    return best(want, Pipes.search(Pipes.SONGS, q).items) ?: best(want, Pipes.search("YouTube", q).items)
}

/** Finds the songs of the chosen lists online and builds library playlists. Continues when the screen is closed. */
object Importer {
    const val MOST = 1000
    var lists by mutableStateOf(mapOf<String, List<Wanted>>())
    var chosen by mutableStateOf(setOf<String>())
    var running by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var missing by mutableStateOf(listOf<Wanted>())
        private set
    /** Shown inside the sheet, because it covers the usual messages. */
    var problem by mutableStateOf("")
        private set
    /** The outcome of the last import: a sentence and the first playlist. */
    var result by mutableStateOf<Pair<String, String>?>(null)
        private set
    private var job: Job? = null
    /** Answers stay for the next try, so an import that was stopped continues quickly. */
    private val known = java.util.concurrent.ConcurrentHashMap<Wanted, Pipes.Entry>()

    fun read(source: Uri) {
        problem = ""
        Hub.scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    val name = Hub.app.contentResolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Spotify"
                    readSongs(name, Hub.app.contentResolver.openInputStream(source)!!)
                }.getOrNull()
            }.orEmpty().filterValues { it.isNotEmpty() }
            if (found.isEmpty()) problem = "U fajlu nema pesama koje mogu da se pročitaju" else { missing = emptyList(); result = null; lists = found; chosen = if (found.size == 1) found.keys else emptySet() }
        }
    }
    fun stop() { job?.cancel() }
    fun start() {
        if (running) return
        val work = lists.filterKeys { it in chosen }.flatMap { (name, songs) -> songs.distinct().map { name to it } }.take(MOST)
        if (work.isEmpty()) return
        running = true; done = 0; total = work.size; missing = emptyList(); result = null
        job = Hub.scope.launch {
            var refused = false; var count = 0
            try {
                for (part in work.chunked(8)) {
                    val got = withContext(Dispatchers.IO) {
                        part.chunked(4).flatMap { four -> four.map { (_, want) -> async {
                            known[want] ?: try { find(want)?.also { known[want] = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { if (Pipes.reason(e) == "captcha") refused = true; null } catch (e: LinkageError) { null }
                        } }.awaitAll() }
                    }
                    val pairs = part.zip(got)
                    val songs = pairs.mapNotNull { (p, e) -> e?.let { p.first to it } }
                    songs.forEach { (_, e) -> Hub.info[e.url].let { now -> if (now == null || !now.scanned) Hub.update(e.url) { it.copy(artist = e.author, image = e.image, scanned = true) } } }
                    Hub.add(songs.map { (_, e) -> Track(e.url, e.title, "Internet") })
                    songs.groupBy({ it.first }, { it.second.url }).forEach { (name, urls) -> Hub.join(name, urls) }
                    missing = missing + pairs.filter { it.second == null }.map { it.first.second }
                    done += part.size; count += songs.size
                    if (refused) break
                    delay(300)
                }
            } finally {
                running = false
                val name = work.first().first
                val line = (if (refused) text("Izvor traži proveru. Pokušaj ponovo kasnije.") + " " else "") + text("Pronađeno pesama: ") + "$count / $total"
                result = line to if (count > 0) name else ""
                // A list that is done should not be started again by accident.
                if (done >= total) chosen = emptySet()
                if (!Ui.spotify) Hub.say(line, if (count > 0) "Prikaži" else null) { show(name) }
            }
        }
    }
    fun show(name: String) { Ui.spotify = false; Ui.player = false; Hub.chooseList(name); Ui.category = "Plejliste"; Ui.page = 3 }
}

@Composable fun Main.ImportSheet(close: () -> Unit) = Sheet(close, "Uvezi sa Spotify-ja") {
    val lists = Importer.lists
    Column(Modifier.verticalScroll(rememberScrollState())) {
        when {
            Importer.running -> Column(Modifier.padding(20.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                Text(text("Tražim pesme: ") + "${Importer.done} / ${Importer.total}")
                LinearProgressIndicator({ if (Importer.total == 0) 0f else Importer.done.toFloat() / Importer.total }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                Hint("Možeš da zatvoriš ovaj prozor. Pronađene pesme se odmah dodaju u plejlistu.")
                OutlinedButton({ Importer.stop() }) { Text(text("Zaustavi")) }
            }
            lists.isEmpty() -> {
                Hint("Pesme se ne preuzimaju sa Spotify-ja. MediaCore čita spisak iz tvoje plejliste i traži iste pesme na YouTube Music-u, gde se slušaju bez naloga.", Modifier.padding(20.dp, 4.dp))
                Line(Icons.Open, "1. Zatraži svoje podatke", "Na Spotify nalogu izaberi „Account data“. ZIP stiže mejlom za nekoliko dana.") { web("https://www.spotify.com/account/privacy/") }
                Line(Icons.Folder, "2. Izaberi fajl", "ZIP ili JSON sa Spotify-ja, CSV iz drugog alata ili TXT sa redovima „Izvođač - Pesma“") { pickSongs() }
                if (Importer.problem.isNotEmpty()) Text(text(Importer.problem), Modifier.padding(20.dp, 8.dp), color = MaterialTheme.colorScheme.error)
            }
            else -> {
                Importer.result?.let { (line, name) ->
                    Text(line, Modifier.padding(20.dp, 4.dp), style = MaterialTheme.typography.titleMedium)
                    if (name.isNotEmpty()) Button({ Importer.show(name) }, Modifier.padding(20.dp, 4.dp)) { Text(text("Prikaži plejlistu")) }
                }
                if (Importer.missing.isNotEmpty()) {
                    Hint(text("Nije pronađeno: ") + Importer.missing.size, Modifier.padding(20.dp, 4.dp))
                    Importer.missing.take(50).forEach { w -> Text("${w.artist} - ${w.title}", Modifier.padding(20.dp, 2.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                lists.forEach { (name, songs) -> Line(Icons.Queue, name, "${songs.size}", trailing = { Checkbox(name in Importer.chosen, null) }) { Importer.chosen = if (name in Importer.chosen) Importer.chosen - name else Importer.chosen + name } }
                val count = lists.filterKeys { it in Importer.chosen }.values.sumOf { it.size }
                Button({ Importer.start() }, Modifier.fillMaxWidth().padding(20.dp, 8.dp), enabled = count > 0) { Text(text("Pronađi pesme") + " (${count.coerceAtMost(Importer.MOST)})") }
                if (count > Importer.MOST) Hint("Može najviše 1000 pesama odjednom.", Modifier.padding(horizontal = 20.dp))
                TextButton({ Importer.lists = emptyMap() }, Modifier.padding(horizontal = 12.dp)) { Text(text("Izaberi drugi fajl")) }
            }
        }
    }
}

// ---- Shared Spotify links ----

/** The kind of a Spotify address, such as track or playlist, or null. */
fun spotify(address: String): String? {
    val u = runCatching { java.net.URI(address) }.getOrNull() ?: return null
    if (u.host != "open.spotify.com") return null
    return u.path.orEmpty().split('/').firstOrNull { it in listOf("track", "album", "playlist", "artist", "episode", "show") }
}
/** Opens the same song from a source that needs no account. Spotify tells only the title, so the user picks the artist. */
fun openSpotify(address: String) {
    Ui.page = 1; Ui.player = false; Ui.official = ""
    if (spotify(address) == "playlist") { Ui.spotify = true; return }
    Hub.scope.launch {
        val title = withContext(Dispatchers.IO) { runCatching { JSONObject(String(fetch("https://open.spotify.com/oembed?url=${Uri.encode(address)}"), Charsets.UTF_8)).optString("title") }.getOrNull() }
        if (title.isNullOrBlank()) { Hub.say("Spotify link nije pročitan. Upiši naziv pesme."); return@launch }
        Finder.source = Pipes.SONGS; Finder.query = title; Finder.search()
    }
}

/** Reads names of several pasted links, then opens the format choice for all of them. */
fun openLinks(links: List<String>) {
    if (Hub.busy) { Hub.say("Sačekaj završetak prethodnog zadatka"); return }
    Hub.busy = true; Hub.status = text("Učitavam linkove…")
    Hub.scope.launch {
        val found = try {
            withContext(Dispatchers.IO) { links.take(50).chunked(3).flatMap { part -> part.map { u -> async {
                try { Pipes.media(u).let { Pipes.Entry(it.title, u, "Snimak", it.author, it.image, it.seconds) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null } catch (e: LinkageError) { null }
            } }.awaitAll() } }.filterNotNull()
        } finally { Hub.busy = false; Hub.status = "" }
        if (found.size < links.size) Hub.say(text("Nedostupnih linkova: ") + (links.size - found.size))
        if (found.isNotEmpty()) Ui.bulk = Batch("", found)
    }
}

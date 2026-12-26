package rs.mediacore.alpha

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

// ---- Lyrics ----

private val extras = Regex("[(\\[][^)\\]]*(official|video|audio|lyric|remaster|visuali[sz]er|\\bhd\\b|\\b4k\\b|\\bmv\\b|spot|tekst|\\bfeat|\\bft\\b)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
private val guests = Regex("\\s(feat\\.?|ft\\.?)\\s.*$", RegexOption.IGNORE_CASE)

/** Song and artist without what video titles add to them. */
fun songName(title: String, artist: String): Pair<String, String> {
    val whole = title.replace(Regex("\\.(mp3|m4a|flac|ogg|opus|wav|webm|mp4|mkv)$", RegexOption.IGNORE_CASE), "").replace(extras, " ").replace(Regex("\\s+"), " ").trim()
    val by = artist.removeSuffix(" - Topic").replace(Regex("VEVO$"), "").trim()
    val parts = whole.split(Regex("\\s[-–—]\\s"), 2)
    val (name, who) = if (parts.size == 2) parts[1] to parts[0] else whole to by
    return name.substringBefore(" | ").replace(guests, "").trim() to who.replace(guests, "").trim()
}
/** Lyrics that fit the length of the song. Lines with times are useful only when the recording is the same. */
fun chooseWords(found: JSONArray, seconds: Long): String? {
    val all = List(found.length()) { found.getJSONObject(it) }.filter { !it.optBoolean("instrumental") }
    fun JSONObject.off() = if (seconds <= 0) 0.0 else kotlin.math.abs(optDouble("duration", 0.0) - seconds)
    fun JSONObject.words(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    return (if (seconds > 0) all.filter { it.off() <= 3 && it.words("syncedLyrics") != null }.minByOrNull { it.off() }?.words("syncedLyrics") else null)
        ?: all.filter { it.off() <= 20 }.sortedBy { it.off() }.firstNotNullOfOrNull { it.words("plainLyrics") }
}
fun findWords(title: String, artist: String, seconds: Long): String? {
    val (name, who) = songName(title, artist)
    if (name.isBlank()) return null
    fun ask(query: String) = chooseWords(JSONArray(String(fetch("https://lrclib.net/api/search?$query"), Charsets.UTF_8)), seconds)
    return (if (who.isNotBlank()) ask("track_name=${Uri.encode(name)}&artist_name=${Uri.encode(who)}") else null) ?: if (who.isNotBlank()) ask("q=${Uri.encode("$who $name")}") else null
}

// ---- Subtitles ----

class Cue(val from: Long, val to: Long, val text: String)

fun vtt(source: String): List<Cue> {
    fun time(s: String): Long { val p = s.trim().split(':', '.', ','); return p.dropLast(1).fold(0L) { a, x -> a * 60 + (x.toLongOrNull() ?: 0) } * 1000 + (p.last().padEnd(3, '0').take(3).toLongOrNull() ?: 0) }
    return source.replace("\r", "").split(Regex("\n{2,}")).mapNotNull { block ->
        val lines = block.trim('\n').lines()
        val at = lines.indexOfFirst { "-->" in it }
        if (at < 0) return@mapNotNull null
        val (a, b) = lines[at].split("-->").map { it.trim().substringBefore(' ') }
        val words = lines.drop(at + 1).map { it.replace(Regex("<[^>]*>"), "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&quot;", "\"").replace("&amp;", "&").trim() }.filter { it.isNotEmpty() }
        if (words.isEmpty()) null else Cue(time(a), time(b), words.joinToString("\n"))
    }
}

/** Subtitles of the video on screen. Those of a saved video are kept with it, so they work offline. */
object Subs {
    var lines by mutableStateOf(listOf<Cue>())
        private set
    private var uri = ""
    /** Language used without asking, or empty. */
    var language by mutableStateOf("")

    fun key(uri: String) = "vtt:$uri"
    fun at(ms: Long) = lines.lastOrNull { ms >= it.from && ms < it.to }?.text.orEmpty()
    /** The page a video came from, or null for a file added by the user. */
    fun page(uri: String) = if (uri.startsWith("https://")) uri.takeIf { Pipes.supported(it) } else Downloads.jobs.find { it.uri == uri && !it.direct }?.source

    suspend fun load(t: Track) {
        if (uri == t.uri) return
        uri = t.uri; lines = emptyList()
        if (!t.video || language.isEmpty()) return
        val saved = saved(t.uri)
        val text = saved ?: page(t.uri)?.let { page -> withContext(Dispatchers.IO) { runCatching { find(page) }.getOrNull() } }
        if (text != null && uri == t.uri) { lines = vtt(text); if (saved == null && t.downloaded) keep(t.uri, text) }
    }
    /** Only subtitles written by people are taken without asking. */
    private fun find(page: String) = Pipes.media(page).subs.firstOrNull { !it.auto && it.code == language }?.let { Pipes.read(it.url) }
    fun keep(uri: String, text: String) = Hub.write { put(Catalog.Lyric(key(uri), text)) }
    /** Saves subtitles with a video that has just been downloaded. */
    fun attach(uri: String, page: String) { if (language.isNotEmpty()) Hub.scope.launch(Dispatchers.IO) { runCatching { find(page) }.getOrNull()?.let { keep(uri, it) } } }

    suspend fun saved(uri: String) = withContext(Hub.disk) { runCatching { Catalog.get(Hub.app).entries().lyrics(key(uri)) }.getOrNull() }
    fun use(t: Track, text: String) { uri = t.uri; lines = vtt(text); if (language.isEmpty()) prefer("saved") }
    suspend fun choose(t: Track, sub: Pipes.Sub): Boolean {
        val text = withContext(Dispatchers.IO) { runCatching { Pipes.read(sub.url) }.getOrNull() } ?: return false
        val parsed = vtt(text)
        if (parsed.isEmpty()) return false
        uri = t.uri; lines = parsed
        if (t.downloaded) keep(t.uri, text)
        prefer(sub.code)
        return true
    }
    fun off() { lines = emptyList(); prefer("") }
    private fun prefer(code: String) { language = code; Hub.prefs.edit().putString("subs", code).apply() }
}
@Composable fun Main.SubsSheet(t: Track, close: () -> Unit) {
    var all by remember { mutableStateOf<List<Pipes.Sub>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val page = remember(t.uri) { Subs.page(t.uri) }
    val saved by produceState<String?>(null, t.uri) { value = Subs.saved(t.uri) }
    LaunchedEffect(t.uri) { if (page == null) all = emptyList() else { all = withContext(Dispatchers.IO) { try { Pipes.media(page).subs } catch (e: CancellationException) { throw e } catch (e: Exception) { null } catch (e: LinkageError) { null } }; failed = all == null } }
    Sheet(close, "Titl") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Line(Icons.Close, "Bez titla", trailing = { if (Subs.lines.isEmpty()) Icon(Icons.Check, null, tint = violet) }) { Subs.off(); close() }
            saved?.let { s -> Line(Icons.Lyrics, "Sačuvani titl", "Radi i bez interneta") { Subs.use(t, s); close() } }
            val list = all
            when {
                failed -> Hint("Izvor trenutno ne odgovara", Modifier.padding(20.dp, 8.dp))
                list == null -> Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Hint("Tražim titlove…") }
                list.isEmpty() -> Hint("Ovaj video nema titlove.", Modifier.padding(20.dp, 8.dp))
                else -> list.forEach { s -> Line(Icons.Lyrics, s.name, if (s.auto) "Automatski prepoznat govor" else "", trailing = { if (Subs.lines.isNotEmpty() && Subs.language == s.code) Icon(Icons.Check, null, tint = violet) }) { close(); Hub.scope.launch { if (!Subs.choose(t, s)) Hub.say("Titl nije učitan") } } }
            }
        }
    }
}

// ---- Sponsored parts ----

/** Parts of YouTube videos that viewers marked as ads or not music. Data: SponsorBlock, CC BY-NC-SA 4.0. */
object Skips {
    var on by mutableStateOf(false)
    private val known = HashMap<String, List<LongRange>>()
    private val back = HashSet<String>()
    private val asked = HashMap<String, Long>()

    /** Where to continue when [position] is inside such a part, or null. Runs on the main thread twice a second. */
    fun next(uri: String, position: Long, length: Long): Long? {
        if (!on || length <= 0) return null
        val list = known[uri]
        if (list == null) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - (asked[uri] ?: -600_000L) < 600_000) return null
            asked[uri] = now
            val id = videoId(Subs.page(uri) ?: return null) ?: return null
            Hub.scope.launch { known[uri] = withContext(Dispatchers.IO) { runCatching { ask(id, length) }.getOrNull() } ?: return@launch }
            return null
        }
        return list.firstOrNull { position >= it.first && position < it.last - 500 && "$uri ${it.first}" !in back }?.last?.coerceAtMost(length - 1)
    }
    /** The user wants to hear the part after all. */
    fun undo(uri: String, position: Long) { known[uri]?.firstOrNull { position in it }?.let { back.add("$uri ${it.first}") } }
    /** Only the first characters of a hash are sent, so the service does not learn which video is played. */
    private fun ask(id: String, length: Long): List<LongRange> {
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(4)
        val kinds = Uri.encode("[\"sponsor\",\"selfpromo\",\"interaction\",\"music_offtopic\"]")
        // The service answers 404 when it knows no such part.
        return try { parts(String(fetch("https://sponsor.ajay.app/api/skipSegments/$hash?categories=$kinds"), Charsets.UTF_8), id, length) } catch (e: java.io.FileNotFoundException) { emptyList() }
    }
}
fun parts(json: String, id: String, length: Long): List<LongRange> {
    val all = JSONArray(json)
    val mine = (0 until all.length()).map { all.getJSONObject(it) }.firstOrNull { it.getString("videoID") == id }?.getJSONArray("segments") ?: return emptyList()
    val out = (0 until mine.length()).map { mine.getJSONObject(it) }.filter { s ->
        // Marks made for another cut of the video would skip the wrong part.
        s.optString("actionType", "skip") == "skip" && s.optInt("votes") >= 0 && s.optDouble("videoDuration", 0.0).let { it == 0.0 || kotlin.math.abs(it * 1000 - length) < 2500 }
    }.map { s -> s.getJSONArray("segment").let { (it.getDouble(0) * 1000).toLong()..(it.getDouble(1) * 1000).toLong() } }.filter { it.last - it.first >= 1000 }.sortedBy { it.first }
    val joined = mutableListOf<LongRange>()
    out.forEach { r -> val l = joined.lastOrNull(); if (l != null && r.first <= l.last + 500) joined[joined.size - 1] = l.first..maxOf(l.last, r.last) else joined += r }
    return joined
}

// ---- Editing ----

@Composable fun Main.EditSheet(t: Track, close: () -> Unit) {
    val tags = Hub.info[t.uri] ?: Tags()
    var title by remember { mutableStateOf(t.title) }
    var artist by remember { mutableStateOf(tags.artist) }
    var album by remember { mutableStateOf(tags.album) }
    var genre by remember { mutableStateOf(tags.genre) }
    Sheet(close, "Uredi podatke") {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Cover(t, Modifier.size(72.dp)); TextButton({ pickCover(t) }, Modifier.padding(start = 10.dp)) { Text(text("Promeni sliku")) } }
            listOf(Triple("Naziv", title) { s: String -> title = s }, Triple("Izvođač", artist) { s: String -> artist = s }, Triple("Album", album) { s: String -> album = s }, Triple("Žanr", genre) { s: String -> genre = s }).forEach { (name, value, set) ->
                OutlinedTextField(value, { set(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text(text(name)) }, singleLine = true)
            }
            Hint("Menja se samo prikaz u MediaCore-u. Fajl ostaje isti.")
            Button({
                Hub.rename(t.uri, title.trim())
                Hub.update(t.uri) { it.copy(artist = artist.trim(), album = album.trim(), genre = genre.trim(), scanned = true) }
                renamed(t.uri)
                close()
            }, Modifier.fillMaxWidth(), enabled = title.isNotBlank()) { Text(text("Sačuvaj")) }
        }
    }
}
/** Keeps a small copy of the picture, so it stays when the original is moved. */
fun setCover(t: Track, source: Uri) {
    Hub.scope.launch {
        val image = withContext(Dispatchers.IO) {
            runCatching {
                val b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(Hub.app.contentResolver, source)) { d, info, _ -> d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 900).coerceAtLeast(1)) }
                val file = java.io.File(java.io.File(Hub.app.filesDir, "covers").apply { mkdirs() }, "own-${System.currentTimeMillis()}.jpg")
                file.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                Uri.fromFile(file).toString()
            }.getOrNull()
        }
        if (image == null) { Hub.say("Slika nije učitana"); return@launch }
        val old = Hub.info[t.uri]?.image.orEmpty()
        Hub.update(t.uri) { it.copy(image = image, scanned = true) }
        if (old.startsWith("file:")) withContext(Dispatchers.IO) { runCatching { java.io.File(Uri.parse(old).path!!).delete() } }
    }
}

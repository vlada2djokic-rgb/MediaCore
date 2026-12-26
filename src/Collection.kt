package rs.mediacore.alpha

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.*
import org.json.*
import java.io.File

fun bookmarks(): List<Pipes.Entry> = runCatching { JSONArray(Hub.prefs.getString("bookmarks", "[]")).entries() }.getOrDefault(emptyList())
fun JSONArray.entries() = List(length()) { val x = getJSONArray(it); Pipes.Entry(x.getString(0), x.getString(1), x.getString(2), x.getString(3), x.getString(4), x.optLong(5, -1)) }
fun List<Pipes.Entry>.json() = JSONArray().also { a -> forEach { a.put(JSONArray(listOf(it.title, it.url, it.kind, it.author, it.image, it.seconds))) } }.toString()
fun bookmark(e: Pipes.Entry) {
    val list = bookmarks()
    val add = list.none { it.url == e.url }
    Hub.prefs.edit().putString("bookmarks", (if (add) listOf(e) + list else list.filter { it.url != e.url }).json()).apply()
    Hub.say(if (add) "Sačuvano u obeleživačima" else "Uklonjeno iz obeleživača")
}

fun backup(target: Uri) {
    val root = JSONObject().put("format", 1).put("smart", Rules.encode())
        .put("tracks", JSONArray().also { a -> Hub.songs.drop(1).forEach { a.put(JSONArray(listOf(it.uri, it.title, it.type))) } })
        .put("favorites", JSONArray(Hub.hearts))
        .put("tags", JSONArray().also { a -> Hub.songs.drop(1).forEach { t -> Hub.info[t.uri]?.takeIf { it.line.isNotEmpty() }?.let { a.put(JSONArray(listOf(t.uri, it.artist, it.album, it.genre, it.image.takeIf { i -> i.startsWith("https://") }.orEmpty()))) } } })
    val prefs = JSONObject().put("active", Hub.activeList).put("bookmarks", bookmarks().json()).put("follows", Follows.json())
    Hub.lists.forEach { (name, uris) -> prefs.put("list:$name", JSONArray(uris).toString()) }
    root.put("prefs", prefs)
    Hub.scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { Hub.app.contentResolver.openOutputStream(target, "wt")!!.bufferedWriter().use { it.write(root.toString()) } }.isSuccess }
        Hub.say(if (ok) "Kopija je sačuvana" else "Upis kopije nije uspeo")
    }
}

class Restored(val tracks: List<Track>, val skipped: Int, val lists: Map<String, List<String>>, val favorites: List<String>, val pins: List<Pipes.Entry>, val tags: Map<String, Tags>, val follows: List<Follow>, val rules: List<Rule> = emptyList())

/** Checks a backup before anything is changed. [reachable] tells whether a local address can be opened here. */
fun readBackup(text: String, reachable: (String) -> Boolean): Restored {
    val root = JSONObject(text)
    require(root.getInt("format") == 1)
    val a = root.getJSONArray("tracks")
    val all = List(a.length()) { i -> val t = a.getJSONArray(i); Track(t.getString(0), t.getString(1), t.getString(2)) }
    val tracks = all.filter { if (it.uri.startsWith("https://")) it.uri.length > 8 else reachable(it.uri) }
    val p = root.getJSONObject("prefs")
    val lists = p.keys().asSequence().filter { it.startsWith("list:") }.associate { it.removePrefix("list:") to JSONArray(p.getString(it)).strings() }
    return Restored(tracks, all.size - tracks.size, lists, root.getJSONArray("favorites").strings(), JSONArray(p.optString("bookmarks", "[]")).entries().filter { it.url.startsWith("https://") },
        (root.optJSONArray("tags") ?: JSONArray()).let { x -> List(x.length()) { x.getJSONArray(it) } }.associate { it.getString(0) to Tags(it.getString(1), it.getString(2), it.getString(3), it.getString(4), scanned = true) },
        Follows.parse(p.optString("follows", "[]")).filter { it.url.startsWith("https://") }, Rules.parse(root.optString("smart", "[]")))
}

fun restore(source: Uri) {
    Hub.scope.launch {
        val data = withContext(Dispatchers.IO) {
            runCatching {
                val size = Hub.app.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length } ?: -1
                require(size < 100_000_000)
                val text = Hub.app.contentResolver.openInputStream(source)!!.bufferedReader().use { it.readText() }
                val granted = Hub.app.contentResolver.persistedUriPermissions.map { it.uri }
                val own = listOfNotNull(Hub.app.getExternalFilesDir(null)).map { it.canonicalPath }
                readBackup(text) { address ->
                    val u = Uri.parse(address)
                    when (u.scheme) {
                        "content" -> granted.any { it == u || DocumentsContract.isTreeUri(it) && address.startsWith("$it/") } ||
                            u.authority == MediaStore.AUTHORITY && runCatching { Hub.app.contentResolver.openFileDescriptor(u, "r")!!.close() }.isSuccess
                        "file" -> File(u.path!!).canonicalFile.let { f -> f.exists() && own.any { f.path.startsWith("$it/") } }
                        else -> false
                    }
                }
            }.getOrNull()
        }
        if (data == null) { Hub.say("Fajl nije ispravna MediaCore kopija"); return@launch }
        Hub.ready {
            val fresh = Hub.add(data.tracks)
            val known = Hub.songs.mapTo(HashSet()) { it.uri }
            // Only new items take the names from the copy. Later changes on this phone stay.
            fresh.mapNotNull { t -> data.tags[t.uri]?.let { t.uri to it } }.toMap().let { if (it.isNotEmpty()) Hub.update(it) }
            Follows.restore(data.follows)
            Rules.store(Rules.saved + data.rules)
            Hub.hearts = Hub.hearts + data.favorites.filter { it in known }
            Hub.lists = Hub.lists + data.lists.mapValues { (name, uris) -> (Hub.lists[name].orEmpty() + uris.filter { it in known }).distinct() }
            Hub.saveLists()
            Hub.prefs.edit().putString("bookmarks", (bookmarks() + data.pins).distinctBy { it.url }.json()).apply()
            Hub.say("Vraćeno stavki: ${fresh.size}" + if (data.skipped > 0) ". Bez pristupa: ${data.skipped}. Dodaj foldere pa ponovi." else "")
        }
    }
}

// ---- M3U ----

fun writeM3u(target: Uri) {
    val byUri = Hub.songs.associateBy { it.uri }
    val text = buildString {
        appendLine("#EXTM3U")
        Hub.mix.forEach { uri -> byUri[uri]?.let { appendLine("#EXTINF:-1," + it.title.replace(Regex("[\\r\\n]+"), " ")); appendLine(uri) } }
    }
    Hub.scope.launch {
        // "wt" also truncates a longer file that already exists under this name.
        val ok = withContext(Dispatchers.IO) { runCatching { Hub.app.contentResolver.openOutputStream(target, "wt")!!.bufferedWriter().use { it.write(text) } }.isSuccess }
        Hub.say(if (ok) "Plejlista je sačuvana" else "Izvoz nije uspeo")
    }
}

/** Returns new tracks and the addresses of all recognized entries, in file order. */
fun parseM3u(lines: Sequence<String>, songs: List<Track>): Pair<List<Track>, List<String>> {
    val byUri = songs.associateBy { it.uri }
    val byTitle = songs.asReversed().associateBy { it.title }
    val fresh = LinkedHashMap<String, Track>()
    val entries = mutableListOf<String>()
    var title = ""
    lines.take(50_000).forEach { raw ->
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.startsWith("#EXTINF")) title = line.substringAfter(",", "")
        else if (line.isNotBlank() && !line.startsWith("#")) {
            val found = byUri[line] ?: byTitle[line.substringAfterLast('/').substringAfterLast('\\')]
            if (found != null) entries += found.uri
            else if (line.startsWith("https://")) { fresh.getOrPut(line) { Track(line, title.ifBlank { line.take(50) }, if (Pipes.supported(line)) "Internet" else "Radio") }; entries += line }
            title = ""
        }
    }
    return fresh.values.toList() to entries.distinct()
}
/** @param into the playlist to fill. When empty, the file name becomes a playlist. */
fun readM3u(source: Uri, into: String) {
    Hub.ready {
        val songs = Hub.songs.toList()
        Hub.scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Hub.app.contentResolver.openInputStream(source)!!.bufferedReader().useLines { parseM3u(it, songs) } }.getOrNull() }
            val name = into.ifEmpty { withContext(Dispatchers.IO) { runCatching { Hub.app.contentResolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() }?.substringBeforeLast('.')?.trim()?.take(40)?.ifEmpty { null } ?: "M3U" }
            if (result == null) { Hub.say("Greška pri uvozu"); return@launch }
            if (result.second.isEmpty()) { Hub.say("U fajlu nema stavki koje mogu da se puste"); return@launch }
            Hub.add(result.first)
            Hub.join(name, result.second)
            Ui.shelf("Plejliste", name)
            Hub.say(text("Učitano stavki: ") + result.second.size)
        }
    }
}

// ---- Import and tags ----

fun importFiles(uris: List<Uri>) {
    Hub.scope.launch {
        val found = withContext(Dispatchers.IO) {
            uris.mapNotNull { u ->
                runCatching {
                    Hub.app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val name = Hub.app.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: u.lastPathSegment ?: "Snimak"
                    Track(u.toString(), name, if (Hub.app.contentResolver.getType(u)?.startsWith("video") == true) "Video" else "Muzika")
                }.getOrNull()
            }
        }
        Hub.ready {
            val fresh = Hub.add(found)
            Hub.say(if (found.size < uris.size) "Neki fajlovi nisu dostupni. Dodato: ${fresh.size}" else "Dodato stavki: ${fresh.size}")
            scanTags()
        }
    }
}

fun importFolder(root: Uri) {
    if (Hub.busy) { Hub.say("Sačekaj završetak prethodnog zadatka"); return }
    Hub.busy = true
    Hub.status = text("Čitam folder…")
    Hub.scope.launch {
        var skipped = 0
        val found = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = Hub.app.contentResolver
                resolver.takePersistableUriPermission(root, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(root)))
                val visited = HashSet<String>()
                val out = mutableListOf<Track>()
                while (folders.isNotEmpty() && out.size < 20000) {
                    val id = folders.removeFirst()
                    if (!visited.add(id)) continue
                    // One unreadable subfolder must not cancel the rest.
                    runCatching {
                        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(root, id), arrayOf("document_id", "mime_type", "_display_name"), null, null, null)!!.use { c ->
                            while (c.moveToNext() && out.size < 20000) {
                                val key = c.getString(0); val type = c.getString(1) ?: ""; val name = c.getString(2) ?: key
                                if (type == DocumentsContract.Document.MIME_TYPE_DIR) folders.add(key)
                                else if (type.startsWith("audio/") && !type.contains("mpegurl") || type.startsWith("video/")) out += Track(DocumentsContract.buildDocumentUriUsingTree(root, key).toString(), name, if (type.startsWith("audio/")) "Muzika" else "Video")
                            }
                        }
                    }.onFailure { if (visited.size == 1) throw it; skipped++ }
                }
                out
            }.getOrNull()
        }
        Hub.busy = false
        Hub.status = ""
        if (found == null) { Hub.say("Ne mogu da pročitam folder"); return@launch }
        Hub.ready {
            val fresh = Hub.add(found)
            Hub.say("Dodato stavki: ${fresh.size}" + (if (skipped > 0) ". Nedostupnih foldera: $skipped" else "") + if (found.size >= 20000) ". Dostignuto je ograničenje od 20.000." else "")
            scanTags()
        }
    }
}

private var scanning: Job? = null
/** Reads missing tags. Also called at start, so an interrupted scan continues. */
fun scanTags() {
    if (scanning?.isActive == true) return
    scanning = Hub.scope.launch {
        while (true) {
            val todo = Hub.songs.filter { (it.type == "Muzika" || it.type == "Video") && it.uri.startsWith("content:") && Hub.info[it.uri]?.scanned != true }
            if (todo.isEmpty()) break
            for (part in todo.chunked(50)) {
                val found = withContext(Dispatchers.IO) {
                    part.associate { t ->
                        val m = android.media.MediaMetadataRetriever()
                        t.uri to try {
                            m.setDataSource(Hub.app, Uri.parse(t.uri))
                            fun tag(key: Int) = m.extractMetadata(key)?.trim().orEmpty()
                            Triple(tag(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST), tag(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM), tag(android.media.MediaMetadataRetriever.METADATA_KEY_GENRE))
                        } catch (e: Exception) { Triple("", "", "") } finally { m.release() }
                    }
                }
                Hub.update(found.mapValues { (uri, tag) -> (Hub.info[uri] ?: Tags()).copy(artist = tag.first, album = tag.second, genre = tag.third, scanned = true) })
            }
        }
    }
}

// ---- Search and smart lists ----

private val marks = Regex("\\p{Mn}+")
fun normalize(value: String) = java.text.Normalizer.normalize(value.lowercase().replace("đ", "dj"), java.text.Normalizer.Form.NFD).replace(marks, "")

fun matching(songs: List<Track>, info: Map<String, Tags>, query: String): List<Track> {
    val parts = normalize(query).split(" ").filter { it.isNotBlank() }
    if (parts.isEmpty()) return songs
    return songs.filter { t -> normalize(t.title + " " + (info[t.uri]?.line ?: "")).let { full -> parts.all { it in full } } }
}

fun smart(category: String, songs: List<Track>, info: Map<String, Tags>, hearts: Set<String>): List<Track> {
    val music = songs.filterNot { it.video || it.type == "Radio" || it.type == "Podcast" }
    fun plays(t: Track) = info[t.uri]?.plays ?: 0
    fun artist(t: Track) = info[t.uri]?.artist?.takeIf { it.isNotBlank() }
    return when (category) {
        "Duplikati" -> songs.groupBy { normalize(it.title.substringBeforeLast('.')).trim() + "|" + artist(it).orEmpty() }.values.filter { it.size > 1 }.flatten()
        "Zaboravljeno" -> music.filter { plays(it) > 0 }.sortedBy { info[it.uri]?.played ?: 0 }
        "Novo" -> songs.drop(1).asReversed().take(50)
        "Započeto" -> songs.filter { (info[it.uri]?.at ?: 0) > 0 }.sortedByDescending { info[it.uri]?.played ?: 0 }
        "Istorija" -> songs.filter { (info[it.uri]?.played ?: 0) > 0 }.sortedByDescending { info[it.uri]?.played ?: 0 }
        "Najslušanije" -> songs.filter { plays(it) > 0 }.sortedByDescending { plays(it) }
        else -> {
            val liked = music.filter { it.uri in hearts || plays(it) > 1 }.mapNotNull { artist(it) }.toSet()
            music.sortedByDescending { (if (it.uri in hearts) 5 else 0) + (if (artist(it) in liked) 4 else 0) + plays(it).coerceAtMost(6) + (if (plays(it) == 0) 2 else 0) }.take(30)
        }
    }
}

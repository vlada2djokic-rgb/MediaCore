package rs.mediacore.alpha

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import java.io.File

data class Track(val uri: String, val title: String, val type: String) {
    val video get() = type.startsWith("Video")
    /** A page on YouTube, SoundCloud or Bandcamp. Its stream address is looked up when playback starts. */
    val online get() = type == "Internet" || type == "Video • Internet"
    val downloaded get() = type == "Preuzeto" || type == "Video offline"

    fun item(): MediaItem {
        val tags = Hub.info[uri]
        val meta = MediaMetadata.Builder().setTitle(title)
            .setArtist(tags?.artist?.takeIf { it.isNotBlank() } ?: "MediaCore")
            .setAlbumTitle(tags?.album?.takeIf { it.isNotBlank() })
            .setIsBrowsable(false).setIsPlayable(true)
            .setMediaType(when { video -> MediaMetadata.MEDIA_TYPE_VIDEO; type == "Radio" -> MediaMetadata.MEDIA_TYPE_RADIO_STATION; type == "Podcast" -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE; else -> MediaMetadata.MEDIA_TYPE_MUSIC })
        tags?.image?.takeIf { it.startsWith("https://") }?.let { meta.setArtworkUri(Uri.parse(it)) }
        val item = MediaItem.Builder().setMediaId(uri).setUri(uri)
        if (online) {
            item.setUri(Streams.address(uri, video))
            if (video || Uri.parse(uri).host.orEmpty().endsWith("soundcloud.com")) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        return item.setMediaMetadata(meta.build()).build()
    }
}

data class Tags(
    val artist: String = "", val album: String = "", val genre: String = "", val image: String = "",
    val plays: Int = 0, val played: Long = 0, val heard: Long = 0, val scanned: Boolean = false,
    val at: Long = 0, val length: Long = 0, val level: Float = 0f,
) {
    val line get() = listOf(artist, album, genre).filter { it.isNotBlank() }.joinToString(" • ")
}

class Notice(val text: String, val action: String? = null, val run: () -> Unit = {})

/**
 * Library state shared by the screen, the player and the download service. It lives as long as the
 * process, so rotating or closing the screen neither loses nor duplicates anything.
 * Everything here is read and changed on the main thread. The database runs on [Catalog.serial].
 */
object Hub {
    lateinit var app: Context private set
    val prefs: SharedPreferences by lazy { app.getSharedPreferences("library", 0) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val disk = Catalog.serial.asCoroutineDispatcher()
    val notices = Channel<Notice>(Channel.BUFFERED)

    var loaded by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val songs = mutableStateListOf<Track>()
    val info = mutableStateMapOf<String, Tags>()
    var hearts by mutableStateOf(setOf<String>())
    var lists by mutableStateOf(mapOf("Moja plejlista" to listOf<String>()))
    var activeList by mutableStateOf("Moja plejlista")
    var elapsed by mutableLongStateOf(0L)
    val mix get() = lists[activeList].orEmpty()

    var english by mutableStateOf(false)
    var waveMode by mutableStateOf(WaveMode.DYNAMIC)
    var waveFps by mutableIntStateOf(30)
    var palette by mutableIntStateOf(0)
    var dynamic by mutableStateOf(true)
    var privateMode by mutableStateOf(false)
    var dark by mutableStateOf(false)
    /** "dark", "light" or "auto", which follows the phone. */
    var look by mutableStateOf("dark")
    var defaultFormat by mutableIntStateOf(0)
    var wifi by mutableStateOf(false)
    var level by mutableStateOf(true)
    /** Look up lyrics when the lyrics page opens. */
    var words by mutableStateOf(true)
    /** Progress of a long task such as a folder scan or an MP3 export, or empty. */
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var release by mutableStateOf<Release?>(null)

    val demo by lazy { Track("android.resource://${app.packageName}/" + R.raw.aurora, "Aurora", "Muzika") }
    private var started = false
    private var stored: List<Track>? = null
    private val waiting = mutableListOf<() -> Unit>()

    fun start(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        waveMode = WaveMode.saved(prefs.getString("waveMode", null))
        waveFps = if (prefs.getInt("waveFps", 30) == 60) 60 else 30
        palette = prefs.getInt("palette", 0).coerceIn(0, 4)
        dynamic = prefs.getBoolean("dynamic", true)
        privateMode = prefs.getBoolean("private", false)
        Rules.load()
        english = prefs.getBoolean("english", false)
        dark = prefs.getBoolean("dark", false)
        look = prefs.getString("look", "dark")!!
        defaultFormat = prefs.getInt("downloadFormat", prefs.getInt("bulk", 0)).coerceIn(wishes.indices)
        wifi = prefs.getBoolean("wifi", false)
        elapsed = prefs.getLong("elapsed", 0)
        level = prefs.getBoolean("level", true)
        Leveler.on = level
        words = prefs.getBoolean("words", true)
        Skips.on = prefs.getBoolean("skip", false)
        Subs.language = prefs.getString("subs", "")!!
        Follows.load()
        Tv.load()
        // Checked again, because the stored one may be installed by now.
        release = prefs.getString("found", null)?.let { newer(it, version()) }
        hearts = prefs.getStringSet("hearts", emptySet())!!.toSet()
        activeList = prefs.getString("active", "Moja plejlista")!!
        val order = JSONArray(prefs.getString("listOrder", "[]")).strings()
        val names = (order + prefs.getStringSet("lists", emptySet())!!.sorted() + activeList).distinct()
        lists = names.associateWith { JSONArray(prefs.getString("list:$it", null) ?: if (it == activeList) prefs.getString("mix", "[]") else "[]").strings() }
        load()
    }

    fun version() = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()

    fun load() {
        failed = false
        scope.launch {
            val data = runCatching {
                withContext(disk) {
                    val db = Catalog.get(app).entries()
                    Upgrade.run(app, prefs, db)
                    Triple(db.all().map { Track(it.uri, it.title ?: "", it.kind ?: "Muzika") }, db.info(), db.jobs())
                }
            }.getOrElse { failed = true; return@launch }
            info.putAll(data.second.associate { it.uri to it.tags() })
            songs.add(demo)
            songs.addAll(data.first.filter { it.uri != demo.uri }.distinctBy { it.uri })
            stored = songs.drop(1)
            Downloads.restore(data.third)
            loaded = true
            waiting.forEach { it() }
            waiting.clear()
        }
    }

    /** Runs once the library is ready. A file picker can answer before that when Android restarted the app. */
    fun ready(task: () -> Unit) { if (loaded) task() else waiting.add(task) }

    fun say(text: String, action: String? = null, run: () -> Unit = {}) { notices.trySend(Notice(text, action, run)) }

    // ---- Tracks ----

    fun add(tracks: List<Track>): List<Track> {
        val seen = songs.mapTo(HashSet()) { it.uri }
        val fresh = tracks.filter { seen.add(it.uri) }
        if (fresh.isNotEmpty()) { songs.addAll(fresh); saveTracks() }
        return fresh
    }

    fun remove(tracks: List<Track>) {
        val gone = tracks.filter { it.uri != demo.uri }.mapTo(HashSet()) { it.uri }
        // Places from before the removal, so an undo restores the exact order.
        val places = songs.withIndex().filter { it.value.uri in gone }
        if (places.isEmpty()) return
        val loved = hearts.filter { it in gone }
        val inside = lists.mapValues { (_, uris) -> uris.withIndex().filter { it.value in gone } }
        songs.removeAll { it.uri in gone }
        hearts = hearts - gone
        lists = lists.mapValues { (_, uris) -> uris.filter { it !in gone } }
        saveTracks(); saveLists()
        say(text("Uklonjeno iz biblioteke") + if (places.size > 1) ": ${places.size}" else "", "Vrati") {
            val known = songs.mapTo(HashSet()) { it.uri }
            places.forEach { (at, t) -> if (known.add(t.uri)) songs.add(at.coerceAtMost(songs.size), t) }
            hearts = hearts + loved
            lists = lists.mapValues { (name, uris) -> putBack(uris, inside[name].orEmpty()) }
            saveTracks(); saveLists()
        }
    }

    /** Deletes the files of downloads together with their library entries. */
    fun deleteFiles(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        scope.launch {
            val gone = withContext(Dispatchers.IO) {
                tracks.filter { track ->
                    runCatching {
                        val uri = Uri.parse(track.uri)
                        if (uri.scheme == "file") File(uri.path!!).let { !it.exists() || it.delete() }
                        else app.contentResolver.delete(uri, null, null) >= 0
                    }.getOrDefault(false)
                }.mapTo(HashSet()) { it.uri }
            }
            songs.removeAll { it.uri in gone }
            hearts = hearts - gone
            lists = lists.mapValues { (_, uris) -> uris.filter { it !in gone } }
            gone.forEach { uri -> info.remove(uri)?.image?.takeIf { it.startsWith("file:") }?.let { File(Uri.parse(it).path!!).delete() } }
            write { gone.forEach { forget(it); forgetLyrics(it); forgetLyrics(Subs.key(it)) } }
            Downloads.forget(gone)
            saveTracks(); saveLists()
            say(when {
                gone.size < tracks.size -> text("Fajl nije obrisan. Proveri dozvole u podešavanjima telefona.") + if (tracks.size > 1) " (${tracks.size - gone.size})" else ""
                tracks.size > 1 -> text("Obrisano fajlova: ") + gone.size
                else -> "Fajl je obrisan"
            })
        }
    }

    fun rename(uri: String, title: String) {
        val at = songs.indexOfFirst { it.uri == uri }
        if (at < 1 || songs[at].title == title) return
        songs[at] = songs[at].copy(title = title)
        saveTracks()
    }

    private fun saveTracks() {
        if (!loaded) return
        val now = songs.drop(1)
        if (now == stored) return
        stored = now
        write { replace(now.mapIndexed { i, t -> Catalog.Row(t.uri, t.title, t.type, i) }) }
    }

    fun write(task: Catalog.Library.() -> Unit) {
        Catalog.serial.execute {
            runCatching { Catalog.get(app).entries().task() }.onFailure { scope.launch { stored = null; say("Upis u biblioteku nije uspeo. Proveri slobodan prostor.") } }
        }
    }

    // ---- Tags and history ----

    fun update(uri: String, change: (Tags) -> Tags) {
        val next = change(info[uri] ?: Tags())
        info[uri] = next
        write { put(listOf(next.row(uri))) }
    }
    fun update(all: Map<String, Tags>) {
        info.putAll(all)
        write { put(all.map { (uri, tags) -> tags.row(uri) }) }
    }
    private fun Tags.row(key: String) = Catalog.Info().also {
        it.uri = key; it.artist = artist; it.album = album; it.genre = genre; it.image = image
        it.plays = plays; it.played = played; it.heard = heard; it.scanned = scanned
        it.at = at; it.length = length; it.level = level
    }
    private fun Catalog.Info.tags() = Tags(artist ?: "", album ?: "", genre ?: "", image ?: "", plays, played, heard, scanned, at, length, level)

    // ---- Favorites and playlists ----

    fun heart(uri: String) {
        hearts = if (uri in hearts) hearts - uri else hearts + uri
        saveLists()
    }
    fun heart(uris: List<String>, on: Boolean) {
        hearts = if (on) hearts + uris else hearts - uris.toSet()
        saveLists()
    }
    fun join(name: String, uris: List<String>) { lists = lists + (name to (lists[name].orEmpty() + uris).distinct()); saveLists() }
    fun leave(name: String, uris: List<String>) {
        val before = lists[name].orEmpty()
        lists = lists + (name to before - uris.toSet())
        saveLists()
        say("Uklonjeno iz plejliste", "Vrati") { if (name in lists) { lists = lists + (name to (before + lists[name].orEmpty()).distinct()); saveLists() } }
    }
    fun toggleInList(name: String, uri: String) {
        val now = lists[name].orEmpty()
        lists = lists + (name to if (uri in now) now - uri else now + uri)
        saveLists()
    }
    /** Puts a finished download into its playlist, in the order of the original list. */
    fun collect(name: String, uri: String, id: Long, order: Map<String, Long>) {
        lists = lists + (name to placed(lists[name].orEmpty(), uri, id, order))
        saveLists()
    }
    fun chooseList(name: String) {
        if (name !in lists) lists = lists + (name to emptyList())
        activeList = name
        saveLists()
    }
    fun deleteList(name: String) {
        val old = lists
        val was = activeList
        lists = (lists - name).ifEmpty { mapOf("Moja plejlista" to emptyList()) }
        if (activeList !in lists) activeList = lists.keys.first()
        saveLists()
        say("Plejlista je obrisana", "Vrati") { lists = old; activeList = was; saveLists() }
    }
    fun saveLists() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("list:") && it.removePrefix("list:") !in lists }.forEach { edit.remove(it) }
        lists.forEach { (name, uris) -> edit.putString("list:$name", JSONArray(uris).toString()) }
        edit.putString("active", activeList).putStringSet("lists", lists.keys.toSet())
            .putString("listOrder", JSONArray(lists.keys.toList()).toString())
            .putString("mix", JSONArray(mix).toString()).putStringSet("hearts", hearts).apply()
    }
}

/** Returns removed items to the places they had. */
fun putBack(now: List<String>, removed: List<IndexedValue<String>>): List<String> {
    if (removed.isEmpty()) return now
    val out = now.toMutableList(); val known = now.toHashSet()
    removed.forEach { (at, uri) -> if (known.add(uri)) out.add(at.coerceAtMost(out.size), uri) }
    return out
}
/** @param order download numbers of the files that belong to the same list */
fun placed(now: List<String>, uri: String, id: Long, order: Map<String, Long>): List<String> {
    val rest = now - uri
    val at = rest.indexOfFirst { (order[it] ?: -1) > id }
    return if (at < 0) rest + uri else rest.toMutableList().apply { add(at, uri) }
}
fun JSONArray.strings() = List(length()) { getString(it) }

/** Moves tags, history, lyrics and old downloads out of the preferences file used up to version 1.0. */
private object Upgrade {
    fun run(app: Context, prefs: SharedPreferences, db: Catalog.Library) {
        if (!prefs.getBoolean("roomReady", false)) {
            val a = JSONArray(prefs.getString("songs", "[]"))
            db.replace(List(a.length()) { i -> val t = a.getJSONArray(i); Catalog.Row(t.getString(0), t.getString(1), t.getString(2), i) })
            check(prefs.edit().putBoolean("roomReady", true).commit())
        }
        if (prefs.getBoolean("infoReady", false)) return
        val rows = HashMap<String, Catalog.Info>()
        val old = mutableListOf<String>()
        for ((key, value) in prefs.all) {
            val kind = listOf("artist", "album", "genre", "plays", "time", "words", "ms").firstOrNull { key.startsWith(it) && key.contains("://") } ?: continue
            val uri = key.removePrefix(kind)
            old += key
            if (kind == "words") { db.put(Catalog.Lyric(uri, value as? String)); continue }
            val row = rows.getOrPut(uri) { Catalog.Info().also { it.uri = uri } }
            when (kind) {
                "artist" -> { row.artist = value as? String; row.scanned = true }
                "album" -> row.album = value as? String
                "genre" -> row.genre = value as? String
                "plays" -> row.plays = value as? Int ?: 0
                "time" -> row.played = value as? Long ?: 0
                "ms" -> row.heard = value as? Long ?: 0
            }
        }
        db.put(rows.values.toList())
        val tracks = db.all().toMutableList()
        for ((key, value) in prefs.all) {
            if (!key.startsWith("job") || key.drop(3).toLongOrNull() == null) continue
            old += key
            val a = runCatching { JSONArray(value as String) }.getOrNull() ?: continue
            val file = File(app.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), a.optString(0))
            val manager = app.getSystemService(android.app.DownloadManager::class.java)
            val complete = manager.query(android.app.DownloadManager.Query().setFilterById(key.drop(3).toLong()))?.use {
                it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS)) == android.app.DownloadManager.STATUS_SUCCESSFUL
            } == true
            if (complete && file.length() > 0) {
                val video = !a.isNull(3) && a.optBoolean(3) || file.extension in listOf("mp4", "mkv", "webm") && a.isNull(3)
                tracks += Catalog.Row(Uri.fromFile(file).toString(), a.optString(1), if (video) "Video offline" else "Preuzeto", tracks.size)
            } else manager.remove(key.drop(3).toLong())
        }
        db.replace(tracks)
        val edit = prefs.edit()
        old.forEach { edit.remove(it) }
        check(edit.putBoolean("infoReady", true).commit())
    }
}

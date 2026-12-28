package rs.mediacore.alpha

import android.Manifest
import android.app.PictureInPictureParams
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.*

/** What the screen shows. Kept outside the activity, so a rotation or theme change returns to the same place. */
object Ui {
    /** 0 home, 1 search, 2 downloads, 3 library */
    var page by mutableIntStateOf(0)
    var player by mutableStateOf(false)
    var full by mutableStateOf(false)
    var drive by mutableStateOf(false)
    var settings by mutableStateOf(false)
    var studio by mutableStateOf(false)
    var artist by mutableStateOf("")
    var official by mutableStateOf("")
    var category by mutableStateOf("Sve")
    /** The playlist whose page is open in the library, [HEARTS] for the favorites, or empty. */
    var list by mutableStateOf("")
    const val HEARTS = "\u0000"
    /** The playlist that a chosen M3U file goes to. Empty makes a new one with the name of the file. */
    var listFor = ""
    /** Opens one part of the library. */
    fun shelf(category: String, list: String = "") { this.category = category; this.list = list; page = 3; player = false }
    /** Grows when a notification or another app opens a part of the app. Sheets opened before that close. */
    var arrival by mutableIntStateOf(0)
    /** A long list that waits for a confirmation before the download. */
    var confirm by mutableStateOf<Finder.View?>(null)
    var options by mutableStateOf<Track?>(null)
    var source by mutableStateOf<Pipes.Entry?>(null)
    /** The sheet that saves a whole playlist, channel or podcast. */
    var bulk by mutableStateOf<Batch?>(null)
    var follow by mutableStateOf<Finder.View?>(null)
    var edit by mutableStateOf<Track?>(null)
    /** The import of lists from Spotify. */
    var spotify by mutableStateOf(false)
    var coverFor: Track? = null
    var lyricsFor: Track? = null
    var exporting: Pair<Track, Int>? = null
    /** The sheet of the television. */
    var tv by mutableStateOf(false)
}

/** What the player reports. */
object Now {
    var id by mutableStateOf("")
    var item by mutableStateOf<MediaItem?>(null)
    var playing by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var buffered by mutableLongStateOf(0L)
    fun readProgress(c: MediaController) {
        position = c.currentPosition.coerceAtLeast(0)
        buffered = if (c.currentMediaItem.isSongStream() && !c.isCurrentMediaItemLive) c.bufferedPosition else 0
    }
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(0)
    var speed by mutableFloatStateOf(1f)
    var ratio by mutableFloatStateOf(16f / 9)
    var captions by mutableStateOf("")
    /** The playlist that is being played, or empty. */
    var from by mutableStateOf("")
    /** The current track, also when it is played from the internet without being saved. */
    val track: Track get() = Hub.songs.firstOrNull { it.uri == id }
        ?: item?.let { m -> Track(m.mediaId, m.mediaMetadata.title?.toString() ?: "", when (m.mediaMetadata.mediaType) { MediaMetadata.MEDIA_TYPE_VIDEO -> "Video • Internet"; MediaMetadata.MEDIA_TYPE_RADIO_STATION -> "Radio"; MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE -> "Podcast"; else -> "Internet" }) }
        ?: Hub.demo
}

class Main : ComponentActivity() {
    companion object { const val PLAYER = "rs.mediacore.PLAYER" }

    var controller by mutableStateOf<MediaController?>(null)
    var pip by mutableStateOf(false)
    private val future by lazy { MediaController.Builder(this, SessionToken(this, ComponentName(this, Playback::class.java))).buildAsync() }

    private val files = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) importFiles(it) }
    private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(::importFolder) }
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(::backup) }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::restore) }
    private val saveList = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { u -> if (u != null) Hub.ready { writeM3u(u) } }
    private val openList = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> readM3u(u, Ui.listFor) } }
    private val saveMp3 = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { u ->
        val job = Ui.exporting
        Ui.exporting = null
        if (u != null && job != null) export(job.first, u, job.second)
        // Android restarted the app and the choice is lost. Do not leave an empty file behind.
        else if (u != null) { runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, u) }; Hub.say("Pokušaj ponovo") }
    }
    private val openLyrics = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        val t = Ui.lyricsFor
        if (u != null && t != null) Hub.scope.launch {
            val words = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(u)!!.use { it.readNBytesCompat(262_144) }.toString(Charsets.UTF_8).removePrefix("\uFEFF") }.getOrNull() }
            if (words.isNullOrBlank()) Hub.say("Tekst nije učitan") else { Hub.write { put(Catalog.Lyric(t.uri, words)) }; lyricsVersion++ }
        }
    }
    private val openCover = registerForActivityResult(ActivityResultContracts.GetContent()) { u -> val t = Ui.coverFor; if (u != null && t != null) setCover(t, u) }
    private val openSongs = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(Importer::read) }
    var lyricsVersion by mutableIntStateOf(0)
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun pickFiles() = files.launch(arrayOf("audio/*", "video/*"))
    fun pickFolder() = folder.launch(null)
    fun createBackup() = saveBackup.launch("MediaCore-backup.json")
    fun pickBackup() = openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    fun createList() = saveList.launch("${Hub.activeList}.m3u")
    fun pickList(name: String = "") { Ui.listFor = name; openList.launch(arrayOf("*/*")) }
    fun createMp3(t: Track, rate: Int) { Ui.exporting = t to rate; saveMp3.launch(t.title.substringBeforeLast('.') + ".mp3") }
    fun pickCover(t: Track) { Ui.coverFor = t; openCover.launch("image/*") }
    fun pickSongs() = openSongs.launch(arrayOf("*/*"))
    /** Shows a changed title or artist in the player and in its notification too. */
    fun renamed(uri: String) {
        val c = controller ?: return
        val t = Hub.songs.find { it.uri == uri } ?: return
        for (i in 0 until c.mediaItemCount) if (c.getMediaItemAt(i).mediaId == uri) c.replaceMediaItem(i, t.item())
    }
    fun pickLyrics(t: Track) { Ui.lyricsFor = t; openLyrics.launch(arrayOf("text/*", "application/octet-stream", "application/x-subrip")) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        Hub.start(this)
        if (state == null) open(intent)
        if (Now.id.isEmpty()) Now.id = Hub.prefs.getString("last", "")!!
        future.addListener({
            if (!isDestroyed) runCatching { future.get() }.onSuccess { c -> controller = c; watch(c); speak() }.onFailure { Hub.say("Plejer nije dostupan") }
        }, mainExecutor)
        checkUpdates(false)
        Hub.ready { scanTags(); Downloads.kick(); Follows.refresh() }
        setContent { Theme { App() } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); open(intent) }

    private fun open(intent: Intent) {
        // A sheet that was left open would cover what the user asked for.
        if (intent.action != Intent.ACTION_MAIN) {
            Ui.arrival++
            Ui.settings = false; Ui.tv = false; Ui.studio = false; Ui.spotify = false; Ui.follow = null; Ui.edit = null; Ui.bulk = null
            Ui.options = null; Ui.source = null; Ui.confirm = null; Ui.artist = ""; Ui.official = ""
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> Tv.asked = tvLink(intent.dataString.orEmpty()).also { if (it == null) Hub.say(label("Ovaj link nije ispravan", "This link is not valid")) }
            DownloadService.OPEN -> { Ui.page = 2; Ui.player = false }
            PLAYER -> Ui.player = true
            FollowJob.NEWS -> { Ui.page = 0; Ui.player = false }
            android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> { spoken = intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty(); speak() }
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.take(8000).orEmpty()
                Ui.page = 1; Ui.player = false; Ui.official = ""
                // A shared link goes straight to the format choice. Other text becomes a search.
                val link = link(shared)
                val many = links(shared).filter { Pipes.supported(it) && Pipes.kind(it) == "Snimak" }
                if (many.size > 1) openLinks(many)
                else if (link != null && spotify(link) != null) openSpotify(link)
                else if (link != null && Pipes.supported(link)) {
                    val kind = Pipes.kind(link)
                    Finder.query = link
                    if (kind == "Snimak") Ui.source = Pipes.Entry("", link, kind, "", "") else Finder.open(Pipes.Entry("", link, kind, "", ""))
                } else Finder.query = link ?: shared.take(200)
            }
        }
    }

    private var spoken: String? = null
    /** "Play X" from an assistant. Waits for the player and the library, whichever comes last. */
    private fun speak() {
        val q = spoken ?: return
        if (controller == null) return
        spoken = null
        Hub.ready { val found = matching(Hub.songs, Hub.info, q); if (q.isBlank()) mix() else if (found.isNotEmpty()) start(found.first(), found) else { Finder.query = q; Ui.page = 1; Finder.search() } }
    }

    private fun watch(c: MediaController) {
        fun sync() {
            c.currentMediaItem?.let { Now.item = it; Now.id = it.mediaId }
            Now.playing = c.isPlaying
            Now.loading = c.playWhenReady && c.playbackState == Player.STATE_BUFFERING
            Now.shuffle = c.shuffleModeEnabled; Now.repeat = c.repeatMode; Now.speed = c.playbackParameters.speed
            Now.duration = c.duration.coerceAtLeast(0)
            Now.buffering = c.isLoading
            Now.readProgress(c)
        }
        c.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = sync()
            override fun onCues(group: androidx.media3.common.text.CueGroup) { Now.captions = group.cues.mapNotNull { it.text }.joinToString("\n") }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) Now.ratio = v.width * v.pixelWidthHeightRatio / v.height }
        })
        sync()
    }

    var screenVisible by mutableStateOf(false)
        private set
    override fun onStart() { super.onStart(); screenVisible = true }
    override fun onStop() {
        screenVisible = false
        super.onStop()
        val c = controller
        if (!Hub.privateMode && c?.currentMediaItem != null) Hub.prefs.edit().putString("last", Now.id).putLong("pos", c.currentPosition).apply()
    }
    override fun onDestroy() { MediaController.releaseFuture(future); controller = null; super.onDestroy() }
    override fun onPictureInPictureModeChanged(on: Boolean, config: android.content.res.Configuration) { super.onPictureInPictureModeChanged(on, config); pip = on }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (Build.VERSION.SDK_INT < 31 && Ui.player && Now.track.video && Now.playing) shrink() }
    private fun shape() = PictureInPictureParams.Builder().setAspectRatio(Rational((Now.ratio.coerceIn(.42f, 2.39f) * 1000).toInt(), 1000))
    fun shrink() { runCatching { enterPictureInPictureMode(shape().build()) }.onFailure { Hub.say("Mali prozor nije dostupan") } }
    /** Leaving a playing video keeps it screenVisible in a small window. */
    fun autoShrink(on: Boolean) { if (Build.VERSION.SDK_INT >= 31) runCatching { setPictureInPictureParams(shape().setAutoEnterEnabled(on).build()) } }

    // ---- Playback ----

    fun start(t: Track, queue: List<Track> = listOf(t), offset: Long = 0) {
        val c = controller ?: return Hub.say("Plejer se pokreće")
        val at = queue.indexOfFirst { it.uri == t.uri }.coerceAtLeast(0)
        // Items cross a process boundary, so a queue holds 300, with some before the chosen one.
        val from = (at - 50).coerceAtMost(queue.size - 300).coerceAtLeast(0)
        val part = queue.ifEmpty { listOf(t) }.drop(from).take(300)
        c.setMediaItems(part.map { it.item() }, at - from, offset)
        c.prepare(); c.play()
        Now.buffered = 0
        Now.id = t.uri
        Now.from = if (Ui.page == 3 && !Ui.player && queue.size > 1) (if (Ui.list == Ui.HEARTS) "Omiljeno" else Ui.list) else ""
        if (t.video) Ui.player = true
    }
    fun mix() {
        val all = smart("Za tebe", Hub.songs, Hub.info, Hub.hearts).ifEmpty { listOf(Hub.demo) }
        start(all.first(), all)
    }
    fun toggle() {
        val c = controller ?: return
        when {
            c.currentMediaItem == null -> Now.track.let { t ->
                val queue = Hub.songs.filter { it.type != "Radio" && it.video == t.video }
                start(t, if (queue.any { it.uri == t.uri }) queue else listOf(t), if (Hub.prefs.getString("last", "") == t.uri) Hub.prefs.getLong("pos", 0) else 0)
            }
            c.playWhenReady && (c.isPlaying || c.playbackState == Player.STATE_BUFFERING) -> c.pause()
            else -> { if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0); if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
        }
    }
    /** Queues without saving to the library. */
    fun enqueue(tracks: List<Track>, next: Boolean = false) {
        val c = controller ?: return Hub.say("Plejer se pokreće")
        if (c.mediaItemCount == 0) { start(tracks.first(), tracks); return }
        // Items cross a process boundary, so they go in small parts.
        tracks.take(300).map { it.item() }.chunked(100).forEachIndexed { i, part -> if (next) c.addMediaItems(c.currentMediaItemIndex + 1 + i * 100, part) else c.addMediaItems(part) }
        Hub.say("Dodato u red")
    }
    fun download(items: List<Pipes.Entry>) {
        askNotifications()
        quickSave(items, wishes[Hub.defaultFormat])
        Pick.clear()
    }
    fun downloadView(view: Finder.View, sure: Boolean = false) {
        if (!sure && many(view)) { Ui.confirm = view; return }
        askNotifications()
        saveView(view, wishes[Hub.defaultFormat])
    }
    fun remember(e: Pipes.Entry) = Hub.run { if (e.image.isNotEmpty() || e.author.isNotEmpty()) update(e.url) { it.copy(artist = e.author, image = e.image, scanned = true) } }
    fun playOnline(e: Pipes.Entry, video: Boolean, queue: List<Pipes.Entry> = listOf(e)) {
        val type = if (video) "Video • Internet" else "Internet"
        val list = queue.filter { it.kind == "Snimak" }
        list.forEach { x -> val now = Hub.info[x.url]; Hub.info[x.url] = (now ?: Tags()).copy(artist = x.author, image = x.image, scanned = true) }
        start(Track(e.url, e.title, type), list.map { Track(it.url, it.title, type) })
    }

    fun save(e: Pipes.Entry, choice: Pipes.Choice, mp3: Boolean = false) {
        askNotifications()
        Downloads.add(e.url, e.title, e.author, e.image, choice, mp3)
        Hub.say("Dodato u preuzimanja", "Prikaži") { Ui.page = 2; Ui.player = false }
    }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED && !Hub.prefs.getBoolean("askedNotify", false)) {
            Hub.prefs.edit().putBoolean("askedNotify", true).apply()
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun web(url: String) {
        if (Uri.parse(url).scheme != "https") return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { Hub.say("Nema odgovarajuće aplikacije") }
    }
    fun shareLink(url: String) { runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) } }
    fun shareFiles(tracks: List<Track>) {
        val uris = ArrayList(tracks.map { Uri.parse(it.uri) }.filter { it.scheme == "content" }.take(100))
        val type = if (tracks.all { it.video }) "video/*" else if (tracks.none { it.video }) "audio/*" else "*/*"
        // The clip carries the read permission for every file, also on older versions of Android.
        val clip = ClipData.newRawUri("", uris.firstOrNull() ?: return).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = clip }, null)) }.onFailure { Hub.say("Ovi fajlovi ne mogu da se podele") }
    }
    fun shareFile(t: Track) {
        val uri = Uri.parse(t.uri)
        if (uri.scheme != "content") { Hub.say("Ovaj fajl ne može da se podeli"); return }
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(contentResolver.getType(uri) ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }.onFailure { Hub.say("Ovaj fajl ne može da se podeli") }
    }

    // ---- Frame ----

    @Composable private fun App() {
        val bar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) {
            for (n in Hub.notices) launch {
                bar.currentSnackbarData?.dismiss()
                if (bar.showSnackbar(text(n.text), n.action?.let { text(it) }, duration = if (n.action != null) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed) n.run()
            }
        }
        LaunchedEffect(controller, Now.playing, Now.buffering, screenVisible, Ui.player) {
            if (!screenVisible) return@LaunchedEffect
            val c = controller ?: return@LaunchedEffect
            while (true) {
                Now.readProgress(c)
                if (!Now.playing && !(Ui.player && Now.buffering)) break
                delay(if (Ui.player) 350L else 1000L)
            }
        }
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        // The keyboard must not stay over the player, a sheet or another tab.
        LaunchedEffect(Ui.player, Ui.page, Ui.source, Ui.options, Ui.bulk, Pick.active, Now.id) { keyboard?.hide(); focus.clearFocus(true) }
        val video = Ui.player && Now.track.video
        LaunchedEffect(video, Now.playing, Now.ratio) { autoShrink(video && Now.playing) }
        if (pip) { Box(Modifier.fillMaxSize().background(Color.Black)) { Screen() }; return }

        // The player and the driving mode are dark in both themes.
        val lightBars = LocalLight.current && !(Ui.player && Hub.loaded) && !Ui.drive
        SideEffect { androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = lightBars; isAppearanceLightNavigationBars = lightBars } }
        val labels = listOf("Početna" to Icons.Home, "Pretraga" to Icons.Search, "Preuzimanja" to Icons.Download, "Biblioteka" to Icons.Library)
        BackHandler(Ui.page != 0) { Ui.page = 0 }
        // Another screen shows other items.
        LaunchedEffect(Ui.page, Ui.category, Ui.list, Finder.views.lastOrNull()?.key) { Pick.clear() }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { Notices(bar) },
            bottomBar = {
                // The actions for the ticked items take this place.
                if (!Pick.active) Column {
                    if (Hub.loaded) MiniPlayer()
                    NavigationBar(containerColor = Color.Transparent) {
                        listOf(0, 1, 3, 2).forEach { i ->
                            val (name, icon) = labels[i]
                            val active = if (i == 2) Downloads.jobs.count { it.active } else 0
                            NavigationBarItem(Ui.page == i, { if (Ui.page == i && i == 3) { if (Ui.list.isEmpty()) Ui.category = "Sve"; Ui.list = "" }; Ui.page = i }, { BadgedBox({ if (active > 0) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text("$active") } }) { Icon(icon, null) } }, label = { Text(text(name), maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent, selectedIconColor = accent, selectedTextColor = accent, unselectedIconColor = muted, unselectedTextColor = muted))
                        }
                    }
                }
            },
        ) { space ->
            Column(Modifier.fillMaxSize().padding(space).consumeWindowInsets(space).imePadding()) {
                AnimatedVisibility(Hub.status.isNotEmpty()) {
                    Column { LinearProgressIndicator(Modifier.fillMaxWidth()); Hint(Hub.status, Modifier.padding(16.dp, 6.dp)) }
                }
                when {
                    Hub.failed -> Empty(Icons.Library, "Biblioteka nije učitana", "Proveri slobodan prostor pa pokušaj ponovo.", "Pokušaj ponovo") { Hub.load() }
                    !Hub.loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    else -> Box(Modifier.weight(1f)) {
                        when (Ui.page) { 0 -> Home(); 1 -> Search(); 2 -> DownloadList(); else -> if (Ui.list.isEmpty()) Library() else ListPage(Ui.list) }
                        // Rows fade out above the player instead of being cut.
                        if (!Pick.active) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
                    }
                }
            }
        }
        AnimatedVisibility(Ui.player && Hub.loaded, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            BackHandler { if (Ui.full) Ui.full = false else Ui.player = false }
            Theme(false) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                PlayerPage()
                Box(Modifier.fillMaxSize().safeDrawingPadding(), Alignment.BottomCenter) { Notices(bar) }
            } }
        }
        if (Ui.drive) { BackHandler { Ui.drive = false }; Theme(false) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Drive() } } }
        if (Ui.official.isNotEmpty()) { BackHandler { Ui.official = "" }; Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Official(Ui.official) } }
        // A sheet that the arrival itself opened is a new one, so it stays.
        key(Ui.arrival) {
            if (Ui.artist.isNotBlank()) ArtistSheet(Ui.artist) { Ui.artist = "" }
            Ui.options?.let { TrackSheet(it) { Ui.options = null } }
            if (Ui.tv) TvSheet { Ui.tv = false }
            Tv.asked?.let { TvQuestion(it) }
            Ui.source?.let { SourceSheet(it) { Ui.source = null } }
            Ui.bulk?.let { BulkSheet(it) { Ui.bulk = null } }
            Ui.follow?.let { FollowSheet(it) { Ui.follow = null } }
            Ui.edit?.let { EditSheet(it) { Ui.edit = null } }
            if (Ui.spotify) ImportSheet { Ui.spotify = false }
            if (Ui.settings) SettingsSheet { Ui.settings = false }
            if (Ui.studio) StudioSheet { Ui.studio = false }
            Ui.confirm?.let { ConfirmDownload(it) { Ui.confirm = null } }
        }
    }
}

@Composable private fun Notices(bar: SnackbarHostState) = SnackbarHost(bar) { Snackbar(it, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) }
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val b = ByteArray(8192)
    while (out.size() < limit) { val n = read(b, 0, minOf(b.size, limit - out.size())); if (n < 0) break; out.write(b, 0, n) }
    return out.toByteArray()
}
/** First https address in shared or typed text. */
fun link(s: String): String? = links(s).firstOrNull()
fun links(s: String): List<String> = Regex("https://\\S+").findAll(s).map { it.value.trimEnd('.', ',', ')', '"') }.distinct().toList()

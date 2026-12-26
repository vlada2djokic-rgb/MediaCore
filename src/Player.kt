package rs.mediacore.alpha

import android.os.SystemClock
import android.view.SurfaceView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.*
import kotlinx.coroutines.*

/** The video surface alone. Used in the page, in full screen and in the small window. */
@Composable fun Main.Screen(tap: () -> Unit = {}) {
    val c = controller ?: return
    val surface = remember { SurfaceView(this) }
    Box(Modifier.fillMaxSize().pointerInput(c) {
        detectTapGestures(onTap = { tap() }, onDoubleTap = { c.seekTo((c.currentPosition + if (it.x > size.width / 2) 10_000L else -10_000L).coerceAtLeast(0)) })
    }, Alignment.Center) {
        AndroidView({ surface }, Modifier.aspectRatio(Now.ratio.coerceIn(.3f, 4f), Now.ratio < 1f))
        // The position is asked for more often than the page needs it, so subtitles are not late.
        val line by produceState("", Subs.lines, Now.playing) { while (true) { value = Subs.at(if (c.isConnected) c.currentPosition else 0); if (Subs.lines.isEmpty()) break; delay(if (Now.playing) 120 else 500) } }
        val words = line.ifBlank { Now.captions }
        if (words.isNotBlank()) Text(words, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).background(Color(0x99000000)).padding(6.dp, 2.dp), color = Color.White)
    }
    DisposableEffect(c, surface) { c.setVideoSurfaceView(surface); onDispose { c.clearVideoSurfaceView(surface) } }
}

@Composable fun Main.PlayerPage() {
    val t = Now.track
    val video = t.video
    LaunchedEffect(t.uri, video) { Subs.load(t) }
    LaunchedEffect(t.uri, lyricsVersion) {
        Lyrics.load(t)
        if (!Lyrics.wanted(t)) return@LaunchedEffect
        // Skipped songs are not looked up. The length helps to find the right version of the song.
        delay(1200)
        withTimeoutOrNull(5000) { while (Now.duration <= 0) delay(200) }
        // Mixes and shows have no lyrics to find.
        if (Now.duration < 15 * 60_000) Lyrics.look(t, Now.duration / 1000) { lyricsVersion++ }
    }
    var sheet by remember { mutableStateOf("") }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(video && Now.playing) { view.keepScreenOn = video && Now.playing; onDispose { view.keepScreenOn = false } }
    if (Ui.full && video) {
        DisposableEffect(Unit) {
            val bars = WindowCompat.getInsetsController(window, view)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = if (Now.ratio >= 1f) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            onDispose { bars.show(WindowInsetsCompat.Type.systemBars()); requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
        var controls by remember { mutableStateOf(true) }
        LaunchedEffect(controls, Now.playing) { if (controls && Now.playing) { delay(3500); controls = false } }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Screen { controls = !controls }
            if (controls) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xcc000000)))).padding(24.dp, 8.dp)) {
                Seek()
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Tool(Icons.Previous, "Prethodna") { controller?.seekToPrevious() }
                    PlayButton(Modifier.size(56.dp), true)
                    Tool(Icons.Next, "Sledeća") { controller?.seekToNextMediaItem() }
                    Tool(Icons.Close, "Zatvori") { Ui.full = false }
                }
            }
        }
        return
    }
    val picture = Images.key(t)
    val bitmap by produceState(Images.cached(picture, 720), picture) { value = Images.cached(picture, 720) ?: if (video) null else withContext(Dispatchers.IO) { Images.of(t, 720) } }
    val color = mood(t)
    val low = if (Hub.dark) Color.Black else Color(0xff101113)
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to lerp(color, Color.White, .07f), .5f to if (Hub.dark) Color.Black else lerp(color, Color(0xff26141b), .55f), 1f to low))) {
        val wide = maxWidth > maxHeight && maxWidth > 560.dp
        // On a low screen the cover is more useful than the lyrics.
        val roomy = maxHeight > 710.dp
        val art: @Composable (Modifier) -> Unit = { m ->
            if (video) Box(m.aspectRatio(Now.ratio.coerceIn(.75f, 2.4f)).background(Color.Black)) { Screen { toggle() } }
            else {
                // A wide picture, as on YouTube, is shown whole.
                val shape = bitmap?.let { it.width.toFloat() / it.height }?.takeIf { it > 1.2f }?.coerceAtMost(2f) ?: 1f
                Picture(bitmap, t.title, Icons.Note, m.aspectRatio(shape).pointerInput(t.uri) {
                    var distance = 0f
                    detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                        if (distance < -70.dp.toPx()) controller?.seekToNextMediaItem()
                        if (distance > 70.dp.toPx()) controller?.seekToPrevious()
                    }) { change, dx -> change.consume(); distance += dx }
                }.shadow(24.dp, RoundedCornerShape(24.dp)), 24.dp)
            }
        }
        val head: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).pointerInput(Unit) { var y = 0f; detectVerticalDragGestures({ y = 0f }, { if (y > 80.dp.toPx()) Ui.player = false }) { _, d -> y += d } }, verticalAlignment = Alignment.CenterVertically) {
                Tool(Icons.Down, "Zatvori plejer") { Ui.player = false }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if ((Now.from.isEmpty() || Hub.privateMode) && !video) {
                        Text(if (Hub.privateMode) label("PRIVATNO", "PRIVATE") else text("Sada svira").uppercase(),
                            letterSpacing = 1.8.sp, style = MaterialTheme.typography.labelMedium, color = soft)
                    } else if (!video) {
                        Text(text("Pušta se sa plejliste"), style = MaterialTheme.typography.bodySmall, color = soft, maxLines = 1)
                        Text(text(Now.from), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (video) { Tool(Icons.Window, "Mali prozor") { shrink() }; Tool(Icons.Fullscreen, "Ceo ekran") { Ui.full = true } }
                Tool(Icons.More, "Opcije") { if (t.online) Ui.source = entry(t) else Ui.options = t }
            }
        }
        val controls: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, Modifier.basicMarquee(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                        val artist = Hub.info[t.uri]?.artist.orEmpty()
                        Text(Hub.info[t.uri]?.line?.takeIf { it.isNotBlank() } ?: text(t.type), Modifier.clickable(enabled = artist.isNotBlank()) { Ui.artist = artist }, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                    Loved(t)
                }
                Box(Modifier.padding(14.dp, 14.dp, 14.dp, 8.dp)) { Seek() }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Switchable(Icons.Shuffle, "Nasumično", Now.shuffle) { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
                    Big(Icons.Previous, "Prethodna") { controller?.seekToPrevious() }
                    PlayButton(Modifier.size(74.dp), true)
                    Big(Icons.Next, "Sledeća") { controller?.seekToNextMediaItem() }
                    Switchable(if (Now.repeat == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, "Ponavljanje", Now.repeat != 0) { controller?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } } }
                }
                Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Switchable(Icons.Timer, "Tajmer", SleepTimer.until > 0 || SleepTimer.atEnd) { sheet = "timer" }
                    Switchable(Icons.Equalizer, "Zvuk", false) { Ui.studio = true }
                    val speed = text("Brzina")
                    Box(Modifier.size(48.dp).clip(CircleShape).background(if (Now.speed != 1f) Color.White.copy(alpha = .18f) else Color.Transparent).clickable { sheet = "speed" }.semantics { contentDescription = speed }, Alignment.Center) { Text("${Now.speed.toString().removeSuffix(".0")}×", fontWeight = FontWeight.SemiBold, color = if (Now.speed != 1f) Color.White else soft) }
                    if (t.uri.startsWith("https://")) Switchable(Icons.Share, "Podeli link", false) { shareLink(t.uri) } else if (t.uri.startsWith("content:")) Switchable(Icons.Share, "Podeli fajl", false) { shareFile(t) }
                    Switchable(Icons.Queue, "Red", false) { sheet = "queue" }
                }
                if (video) Card("Titl", Subs.lines.isNotEmpty()) { sheet = "subs" } else if (t.type != "Radio" && t.type != "Podcast") Card("Tekst", false, if (roomy) t else null) { sheet = "lyrics" }
            }
        }
        if (wide) Row(Modifier.fillMaxSize().safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(20.dp), Alignment.Center) { art(Modifier) }
            Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState())) { head(); controls() }
        } else Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            head()
            Box(Modifier.weight(1f).fillMaxWidth().padding(if (video) 0.dp else 21.dp, 12.dp), Alignment.Center) { art(Modifier) }
            controls()
            Spacer(Modifier.height(10.dp))
        }
    }
    when (sheet) { "queue" -> QueueSheet { sheet = "" }; "lyrics" -> LyricsSheet(t) { sheet = "" }; "subs" -> SubsSheet(t) { sheet = "" }; "timer" -> TimerSheet { sheet = "" }; "speed" -> SpeedSheet { sheet = "" } }
}
private val soft = Color.White.copy(alpha = .78f)
/** Stores tags of an online track, so its artist and cover stay after a restart. */
fun keep(t: Track) { Hub.info[t.uri]?.let { tags -> Hub.update(t.uri) { tags } } }
fun entry(t: Track) = Hub.info[t.uri].let { Pipes.Entry(t.title, t.uri, if (t.type == "Podcast") "Podcast" else "Snimak", it?.artist.orEmpty(), it?.image.orEmpty()) }

/** A round button that is filled while its function is on. */
@Composable private fun Switchable(icon: ImageVector, name: String, on: Boolean, action: () -> Unit) {
    IconButton(action, Modifier.background(if (on) Color.White.copy(alpha = .18f) else Color.Transparent, CircleShape)) { Icon(icon, text(name), tint = if (on) accent else soft) }
}
@Composable private fun Big(icon: ImageVector, name: String, action: () -> Unit) = IconButton(action, Modifier.size(60.dp)) { Icon(icon, text(name), Modifier.size(42.dp), tint = Color.White) }

/** Opens the lyrics or the subtitles. For a song it also shows the line that is being sung. */
@Composable private fun Main.Card(name: String, on: Boolean, track: Track? = null, open: () -> Unit) {
    Column(Modifier.padding(12.dp, 4.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = .1f)).clickable(onClick = open).animateContentSize().padding(18.dp, 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text(name) + if (on) ": " + text("uključen") else "", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Up, null, Modifier.size(22.dp))
        }
        if (track == null) return@Column
        val lines = Lyrics.lines
        if (Lyrics.uri != track.uri || lines.isEmpty()) {
            if (Lyrics.asking) Text(text("Tražim tekst…"), color = soft, style = MaterialTheme.typography.bodyMedium)
        } else {
            val now = Lyrics.at(lines, Now.position)
            val from = if (now >= 0) now else lines.indexOfFirst { it.second.isNotBlank() }.coerceAtLeast(0)
            Text(lines[from].second.ifBlank { "♪" }, color = accent, modifier = Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(lines.drop(from + 1).firstOrNull { it.second.isNotBlank() }?.second.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = .55f))
        }
    }
}
/** The handle follows the finger and the player seeks once, on release. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Main.Seek() {
    var drag by remember { mutableStateOf<Float?>(null) }
    val length = Now.duration
    val at = drag ?: if (length > 0) (Now.position.toFloat() / length).coerceIn(0f, 1f) else 0f
    Column {
        val lime = accent
        val bars = remember(Now.id) {
            val random = kotlin.random.Random(Now.id.hashCode())
            List(76) { i -> .15f + (.25f + random.nextFloat() * .6f) * kotlin.math.abs(kotlin.math.cos(i * .12f)) }
        }
        Slider(at, { drag = it }, Modifier.height(44.dp).semantics { contentDescription = text("Premotavanje") }, enabled = length > 0, onValueChangeFinished = { drag?.let { val to = (length * it).toLong(); controller?.seekTo(to); Now.position = to }; drag = null },
            thumb = { Box(Modifier.size(20.dp), Alignment.Center) { Box(Modifier.size(if (drag != null) 16.dp else 0.dp).background(lime, CircleShape)) } },
            track = {
                Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                    val step = size.width / bars.size
                    bars.forEachIndexed { i, v ->
                        val x = step * (i + .5f)
                        val y = center.y * (if (length > 0) v else .08f)
                        drawLine(if (x <= at * size.width) lime else Color.White.copy(.32f),
                            androidx.compose.ui.geometry.Offset(x, center.y - y), androidx.compose.ui.geometry.Offset(x, center.y + y),
                            step * .56f, androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            })
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), Arrangement.SpaceBetween) {
            Text(clock((length * at).toLong().takeIf { length > 0 } ?: Now.position), style = MaterialTheme.typography.labelMedium, color = soft)
            Text(if (length > 0) clock(length) else "—", style = MaterialTheme.typography.labelMedium, color = soft)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(close: () -> Unit, title: String = "", content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        // The sheet is a window of its own, with its own bars.
        val light = LocalLight.current
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            SideEffect {
                if (android.os.Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
                WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = light
            }
        }
        if (title.isNotEmpty()) Title(title, Modifier.padding(20.dp, 0.dp, 20.dp, 8.dp))
        content()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable private fun Main.QueueSheet(close: () -> Unit) {
    val c = controller ?: return
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(c) {
        val l = object : Player.Listener { override fun onTimelineChanged(timeline: Timeline, reason: Int) { version++ } }
        c.addListener(l); onDispose { c.removeListener(l) }
    }
    val items = remember(version) { List(c.mediaItemCount) { c.getMediaItemAt(it) } }
    val current = remember(version, Now.id) { c.currentMediaItemIndex }
    Sheet(close, "Red") {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(Now.track, Modifier.size(56.dp))
            Text(Now.track.title, Modifier.weight(1f).padding(12.dp), color = accent, maxLines = 2)
            PlayButton(Modifier.size(48.dp), true)
        }
        LazyColumn(Modifier.heightIn(max = 480.dp), rememberLazyListState((current - 2).coerceAtLeast(0))) {
            itemsIndexed(items) { i, m ->
                Row(Modifier.fillMaxWidth().clickable { if (i < c.mediaItemCount) { c.seekToDefaultPosition(i); c.play() } }.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(m.mediaMetadata.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (i == current) accent else MaterialTheme.colorScheme.onSurface)
                        Text(m.mediaMetadata.artist?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    if (i > 0) Tool(Icons.Up, "Pomeri gore", tint = muted) { if (i < c.mediaItemCount) c.moveMediaItem(i, i - 1) }
                    Tool(Icons.Close, "Ukloni iz reda", tint = muted) { if (i < c.mediaItemCount) c.removeMediaItem(i) }
                }
            }
        }
    }
}
/** Lyrics of the current track, shared by the player page and the lyrics sheet. */
object Lyrics {
    var uri by mutableStateOf("")
        private set
    /** Null while the saved text is being read, empty when there is none. */
    var text by mutableStateOf<String?>(null)
        private set
    var asking by mutableStateOf(false)
        private set
    var missing by mutableStateOf(false)
        private set
    val lines by derivedStateOf { lrc(text.orEmpty()) }
    /** Not looked up again by itself until the app restarts. */
    private val tried = HashSet<String>()

    suspend fun load(t: Track) {
        if (uri != t.uri) { text = null; asking = false; missing = t.uri in tried }
        uri = t.uri
        text = withContext(Hub.disk) { runCatching { Catalog.get(Hub.app).entries().lyrics(t.uri) }.getOrNull() } ?: ""
    }
    fun wanted(t: Track) = text == "" && Hub.words && t.uri !in tried && t != Hub.demo && !t.video && t.type != "Radio" && t.type != "Podcast"
    fun look(t: Track, seconds: Long, done: () -> Unit) {
        if (asking) return
        asking = true; missing = false
        Hub.scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { findWords(t.title, Hub.info[t.uri]?.artist.orEmpty(), seconds) }.getOrNull() }
            tried += t.uri
            if (found != null) Hub.write { put(Catalog.Lyric(t.uri, found)) }
            if (uri == t.uri) { asking = false; missing = found == null }
            if (found != null) done()
        }
    }
    /** The line at this time, or -1 when the text has no times. */
    fun at(lines: List<Pair<Long, String>>, position: Long) = if (lines.any { it.first >= 0 }) lines.indexOfLast { it.first in 0..position + 200 } else -1
}
@Composable private fun Main.LyricsSheet(t: Track, close: () -> Unit) {
    val words = Lyrics.text
    val lines = Lyrics.lines
    val asking = Lyrics.asking
    val missing = Lyrics.missing
    fun look() = Lyrics.look(t, if (Now.id == t.uri) Now.duration / 1000 else 0) { lyricsVersion++ }
    val timed = lines.any { it.first >= 0 }
    val now = Lyrics.at(lines, Now.position)
    val list = rememberLazyListState()
    LaunchedEffect(now) { if (now >= 0) list.animateScrollToItem((now - 3).coerceAtLeast(0)) }
    Sheet(close, t.title) {
        if (asking) Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Hint("Tražim tekst…") }
        else if (words != null && lines.isEmpty()) Hint(if (missing) "Tekst nije pronađen. Možeš da uvezeš TXT ili LRC fajl." else "Još nema teksta. Uvezi TXT ili LRC fajl.", Modifier.padding(20.dp, 8.dp))
        LazyColumn(Modifier.weight(1f, false).heightIn(max = 440.dp).padding(horizontal = 20.dp), list) {
            itemsIndexed(lines) { i, (at, s) ->
                Text(s, Modifier.fillMaxWidth().then(if (at >= 0) Modifier.clickable { controller?.seekTo(at) } else Modifier).padding(vertical = 5.dp),
                    color = if (i == now) accent else if (!timed) MaterialTheme.colorScheme.onSurface else muted, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            }
        }
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayButton(Modifier.size(46.dp), true)
            Box(Modifier.weight(1f).padding(start = 8.dp)) { Seek() }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            if (words != null && lines.isEmpty() && !asking) TextButton({ look() }) { Text(text("Potraži")) }
            TextButton({ pickLyrics(t) }) { Text(text("Uvezi tekst")) }
            // One space means that the user does not want lyrics for this song, so they are not looked up again.
            if (lines.isNotEmpty()) TextButton({ Hub.write { put(Catalog.Lyric(t.uri, " ")) }; lyricsVersion++ }) { Text(text("Obriši tekst pesme")) }
        }
    }
}
/** Splits LRC into lines with times. Lines without a time get -1. */
fun lrc(words: String): List<Pair<Long, String>> {
    val stamp = Regex("\\[(\\d+):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    val out = words.lines().flatMap { raw ->
        val times = stamp.findAll(raw).toList()
        val s = raw.replace(stamp, "").trim()
        when {
            times.isNotEmpty() -> times.map { m -> m.groupValues.let { (_, a, b, c) -> a.toLong() * 60000 + b.toLong() * 1000 + (if (c.isEmpty()) 0 else c.padEnd(3, '0').toLong()) } to s }
            Regex("\\[[a-z]+:.*]").matches(raw.trim()) -> emptyList()
            else -> listOf(-1L to raw)
        }
    }
    return if (out.any { it.first >= 0 }) out.filter { it.first >= 0 }.sortedBy { it.first } else if (words.isBlank()) emptyList() else out
}
@Composable private fun TimerSheet(close: () -> Unit) = Sheet(close, "Tajmer") {
    val left by produceState(0L, SleepTimer.until) { while (SleepTimer.until > 0) { value = SleepTimer.until - SystemClock.elapsedRealtime(); delay(1000) }; value = 0 }
    if (left > 0) Text(clock(left), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineMedium, color = accent)
    Chips(Modifier.padding(vertical = 8.dp)) { listOf(10, 15, 30, 45, 60, 90).forEach { m -> Chip("$m min") { SleepTimer.set(m); close() } } }
    Line(Icons.Note, "Do kraja pesme", trailing = { if (SleepTimer.atEnd) Icon(Icons.Check, null, tint = accent) }) { SleepTimer.endOfTrack(); close() }
    if (SleepTimer.until > 0 || SleepTimer.atEnd) Line(Icons.Close, "Isključi tajmer") { SleepTimer.clear(); close() }
}
@Composable private fun Main.SpeedSheet(close: () -> Unit) = Sheet(close, "Brzina") {
    Chips(Modifier.padding(vertical = 8.dp)) { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s -> Chip("$s×", s == Now.speed) { controller?.setPlaybackSpeed(s); close() } } }
}

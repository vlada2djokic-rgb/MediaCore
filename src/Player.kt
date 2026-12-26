package rs.mediacore.alpha

import android.os.SystemClock
import android.view.SurfaceView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val bitmap by produceState<android.graphics.Bitmap?>(null, t.uri) {
        val image = Hub.info[t.uri]?.image.orEmpty()
        value = if (video) null else withContext(Dispatchers.IO) { if (image.isNotEmpty()) Images.load(image, 200) else if (t.uri.startsWith("content:") || t.uri.startsWith("file:")) Images.embedded(t, 200) else null }
    }
    val tint by animateColorAsState(if (Hub.dark) Color.Black else bitmap?.let { b -> Color(android.graphics.Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)) } ?: Color(0xff50338a), label = "cover")
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint.copy(alpha = .55f), Color.Transparent)))) {
        val wide = maxWidth > maxHeight && maxWidth > 560.dp
        val art: @Composable (Modifier) -> Unit = { m ->
            if (video) Box(m.aspectRatio(Now.ratio.coerceIn(.75f, 2.4f)).background(Color.Black)) { Screen { toggle() } }
            else Cover(t, m.aspectRatio(1f), 720, 26.dp)
        }
        val head: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).pointerInput(Unit) { var y = 0f; detectVerticalDragGestures({ y = 0f }, { if (y > 80.dp.toPx()) Ui.player = false }) { _, d -> y += d } }, verticalAlignment = Alignment.CenterVertically) {
                Tool(Icons.Down, "Zatvori plejer") { Ui.player = false }
                Spacer(Modifier.weight(1f))
                if (video) { Tool(Icons.Window, "Mali prozor") { shrink() }; Tool(Icons.Fullscreen, "Ceo ekran") { Ui.full = true } }
                Tool(Icons.More, "Opcije") { if (t.online) Ui.source = entry(t) else Ui.options = t }
            }
        }
        val controls: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, Modifier.basicMarquee(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(Hub.info[t.uri]?.line?.takeIf { it.isNotBlank() } ?: text(t.type), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val loved = t.uri in Hub.hearts
                    Tool(if (loved) Icons.Heart else Icons.HeartEmpty, if (loved) "Ukloni iz omiljenog" else "Dodaj u omiljeno", tint = violet) { if (Hub.songs.none { it.uri == t.uri }) { Hub.add(listOf(t)); keep(t) }; Hub.heart(t.uri) }
                }
                Seek()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Tool(Icons.Shuffle, "Nasumično", tint = if (Now.shuffle) violet else muted) { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
                    Tool(Icons.Previous, "Prethodna", Modifier.size(56.dp)) { controller?.seekToPrevious() }
                    PlayButton(Modifier.size(76.dp), true)
                    Tool(Icons.Next, "Sledeća", Modifier.size(56.dp)) { controller?.seekToNextMediaItem() }
                    Tool(if (Now.repeat == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, "Ponavljanje", tint = if (Now.repeat != 0) violet else muted) { controller?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } } }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Extra(Icons.Queue, "Red") { sheet = "queue" }
                    if (video) Extra(Icons.Lyrics, "Titl", Subs.lines.isNotEmpty()) { sheet = "subs" } else Extra(Icons.Lyrics, "Tekst") { sheet = "lyrics" }
                    Extra(Icons.Timer, "Tajmer", SleepTimer.until > 0 || SleepTimer.atEnd) { sheet = "timer" }
                    Extra(Icons.Speed, if (Now.speed == 1f) "Brzina" else "${Now.speed}×", Now.speed != 1f) { sheet = "speed" }
                    Extra(Icons.Equalizer, "Zvuk") { Ui.studio = true }
                }
            }
        }
        if (wide) Row(Modifier.fillMaxSize().safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(20.dp), Alignment.Center) { art(Modifier) }
            Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState())) { head(); controls() }
        } else Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            head()
            Box(Modifier.weight(1f).fillMaxWidth().padding(if (video) 0.dp else 28.dp, 8.dp), Alignment.Center) { art(Modifier) }
            controls()
            Spacer(Modifier.height(20.dp))
        }
    }
    when (sheet) { "queue" -> QueueSheet { sheet = "" }; "lyrics" -> LyricsSheet(t) { sheet = "" }; "subs" -> SubsSheet(t) { sheet = "" }; "timer" -> TimerSheet { sheet = "" }; "speed" -> SpeedSheet { sheet = "" } }
}
/** Stores tags of an online track, so its artist and cover stay after a restart. */
fun keep(t: Track) { Hub.info[t.uri]?.let { tags -> Hub.update(t.uri) { tags } } }
fun entry(t: Track) = Hub.info[t.uri].let { Pipes.Entry(t.title, t.uri, if (t.type == "Podcast") "Podcast" else "Snimak", it?.artist.orEmpty(), it?.image.orEmpty()) }

@Composable private fun Extra(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean = false, action: () -> Unit) {
    Column(Modifier.widthIn(min = 56.dp).clickable(onClick = action).padding(4.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (on) violet else muted)
        Text(text(name), style = MaterialTheme.typography.labelMedium, color = if (on) violet else muted)
    }
}
/** The handle follows the finger and the player seeks once, on release. */
@Composable private fun Main.Seek() {
    var drag by remember { mutableStateOf<Float?>(null) }
    val length = Now.duration
    val at = drag ?: if (length > 0) (Now.position.toFloat() / length).coerceIn(0f, 1f) else 0f
    Column {
        Slider(at, { drag = it }, enabled = length > 0, onValueChangeFinished = { drag?.let { val to = (length * it).toLong(); controller?.seekTo(to); Now.position = to }; drag = null })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(clock((length * at).toLong().takeIf { length > 0 } ?: Now.position), style = MaterialTheme.typography.labelMedium, color = muted)
            Text(if (length > 0) clock(length) else "—", style = MaterialTheme.typography.labelMedium, color = muted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(close: () -> Unit, title: String = "", content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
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
        LazyColumn(Modifier.heightIn(max = 480.dp), rememberLazyListState((current - 2).coerceAtLeast(0))) {
            itemsIndexed(items) { i, m ->
                Row(Modifier.fillMaxWidth().clickable { if (i < c.mediaItemCount) { c.seekToDefaultPosition(i); c.play() } }.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(m.mediaMetadata.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (i == current) violet else MaterialTheme.colorScheme.onSurface)
                        Text(m.mediaMetadata.artist?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    if (i > 0) Tool(Icons.Up, "Pomeri gore", tint = muted) { if (i < c.mediaItemCount) c.moveMediaItem(i, i - 1) }
                    Tool(Icons.Close, "Ukloni iz reda", tint = muted) { if (i < c.mediaItemCount) c.removeMediaItem(i) }
                }
            }
        }
    }
}
@Composable private fun Main.LyricsSheet(t: Track, close: () -> Unit) {
    val words by produceState<String?>(null, t.uri, lyricsVersion) { value = withContext(Hub.disk) { runCatching { Catalog.get(Hub.app).entries().lyrics(t.uri) }.getOrNull() } ?: "" }
    val lines = remember(words) { lrc(words.orEmpty()) }
    var asking by remember(t.uri) { mutableStateOf(false) }
    var missing by remember(t.uri) { mutableStateOf(false) }
    fun look() {
        if (asking) return
        asking = true; missing = false
        val seconds = if (Now.id == t.uri) Now.duration / 1000 else 0
        Hub.scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { findWords(t.title, Hub.info[t.uri]?.artist.orEmpty(), seconds) }.getOrNull() }
            if (found != null) { Hub.write { put(Catalog.Lyric(t.uri, found)) }; lyricsVersion++ } else missing = true
            asking = false
        }
    }
    LaunchedEffect(words) { if (words == "" && Hub.words && t.type != "Radio" && t.type != "Podcast") look() }
    val timed = lines.any { it.first >= 0 }
    val now = if (timed) lines.indexOfLast { it.first in 0..Now.position + 200 } else -1
    val list = rememberLazyListState()
    LaunchedEffect(now) { if (now >= 0) list.animateScrollToItem((now - 3).coerceAtLeast(0)) }
    Sheet(close, t.title) {
        if (asking) Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Hint("Tražim tekst…") }
        else if (words != null && lines.isEmpty()) Hint(if (missing) "Tekst nije pronađen. Možeš da uvezeš TXT ili LRC fajl." else "Još nema teksta. Uvezi TXT ili LRC fajl.", Modifier.padding(20.dp, 8.dp))
        LazyColumn(Modifier.heightIn(max = 480.dp).padding(horizontal = 20.dp), list) {
            itemsIndexed(lines) { i, (at, s) ->
                Text(s, Modifier.fillMaxWidth().then(if (at >= 0) Modifier.clickable { controller?.seekTo(at) } else Modifier).padding(vertical = 5.dp),
                    color = if (!timed || i == now) MaterialTheme.colorScheme.onSurface else muted, fontWeight = if (i == now) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodyLarge)
            }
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
    if (left > 0) Text(clock(left), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineMedium, color = violet)
    Chips(Modifier.padding(vertical = 8.dp)) { listOf(10, 15, 30, 45, 60, 90).forEach { m -> Chip("$m min") { SleepTimer.set(m); close() } } }
    Line(Icons.Note, "Do kraja pesme", trailing = { if (SleepTimer.atEnd) Icon(Icons.Check, null, tint = violet) }) { SleepTimer.endOfTrack(); close() }
    if (SleepTimer.until > 0 || SleepTimer.atEnd) Line(Icons.Close, "Isključi tajmer") { SleepTimer.clear(); close() }
}
@Composable private fun Main.SpeedSheet(close: () -> Unit) = Sheet(close, "Brzina") {
    Chips(Modifier.padding(vertical = 8.dp)) { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s -> Chip("$s×", s == Now.speed) { controller?.setPlaybackSpeed(s); close() } } }
}

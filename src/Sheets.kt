package rs.mediacore.alpha

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

/** Actions for one library track. */
@Composable fun Main.TrackSheet(t: Track, close: () -> Unit) {
    var delete by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf(false) }
    var mp3 by remember { mutableStateOf(false) }
    val saved = Hub.songs.any { it.uri == t.uri }
    if (delete) {
        AlertDialog({ delete = false }, { TextButton({ if (Now.id == t.uri) controller?.let { it.stop(); it.clearMediaItems() }; Hub.deleteFiles(listOf(t)); close() }) { Text(text("Obriši"), color = MaterialTheme.colorScheme.error) } },
            title = { Text(text("Obriši fajl")) }, text = { Text(t.title + "\n\n" + text("Fajl će biti trajno obrisan sa telefona.")) }, dismissButton = { TextButton({ delete = false }) { Text(text("Otkaži")) } })
        return
    }
    Sheet(close) {
        Row(Modifier.padding(20.dp, 0.dp, 20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(t, Modifier.size(56.dp))
            Column(Modifier.padding(start = 14.dp)) { Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Hint(Hub.info[t.uri]?.line?.takeIf { it.isNotBlank() } ?: t.type) }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when {
                lists -> { Hub.lists.forEach { (name, uris) -> Line(Icons.Queue, name, "${uris.size}", trailing = { if (t.uri in uris) Icon(Icons.Check, null, tint = accent) }) { if (!saved) { Hub.add(listOf(t)); keep(t) }; Hub.toggleInList(name, t.uri) } } }
                mp3 -> listOf(128, 192, 256, 320).forEach { r -> Line(Icons.Note, "$r kbps") { createMp3(t, r); close() } }
                else -> {
                    if (!Ui.player) Line(Icons.Checks, "Izaberi više") { Pick.begin(t.uri); close() }
                    if (Tv.address(t) != null) Line(Icons.Tv, label("Pusti na TV-u", "Play on TV")) { toTv(t); close() }
                    Line(Icons.Queue, "Pusti sledeće") { enqueue(listOf(t), true); close() }
                    Line(Icons.Add, "Dodaj u red") { enqueue(listOf(t)); close() }
                    val loved = t.uri in Hub.hearts
                    if (saved) Line(if (loved) Icons.Heart else Icons.HeartEmpty, if (loved) "Ukloni iz omiljenog" else "Dodaj u omiljeno") { Hub.heart(t.uri); close() }
                    Line(Icons.Library, "Dodaj u plejlistu") { lists = true }
                    Hub.info[t.uri]?.artist?.takeIf { it.isNotBlank() }?.let { name -> Line(Icons.Note, name, text("Izvođač")) { close(); Ui.artist = name } }
                    if (saved && t != Hub.demo) Line(Icons.Edit, "Uredi podatke") { close(); Ui.edit = t }
                    if (!saved) Line(Icons.Add, "Dodaj u biblioteku") { Hub.add(listOf(t)); keep(t); Hub.say("Dodato u biblioteku"); close() }
                    if (t.online) { Line(Icons.Download, "Preuzmi") { close(); download(listOf(entry(t))) }; Line(Icons.Share, "Podeli link") { shareLink(t.uri); close() } }
                    if (t.type == "Podcast") Line(Icons.Download, "Preuzmi") { download(listOf(entry(t))); close() }
                    if (t.uri.startsWith("content:")) Line(Icons.Share, "Podeli fajl") { shareFile(t); close() }
                    if (!t.uri.startsWith("https://")) Line(Icons.Note, "Sačuvaj kao MP3") { mp3 = true }
                    if (t.downloaded) Line(Icons.Delete, "Obriši fajl", tint = MaterialTheme.colorScheme.error) { delete = true }
                    else if (saved && t != Hub.demo) Line(Icons.Delete, "Ukloni iz biblioteke") { Hub.remove(listOf(t)); close() }
                }
            }
        }
    }
}

/** Play and download choices for an online item. The best choice is one tap away, the rest is folded. */
@Composable fun Main.SourceSheet(given: Pipes.Entry, close: () -> Unit) {
    var lists by remember { mutableStateOf(false) }
    var media by remember(given.url) { mutableStateOf<Pipes.Media?>(null) }
    var failed by remember(given.url) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(false) }
    LaunchedEffect(given.url, attempt) {
        failed = false
        media = try { withContext(Dispatchers.IO) { Pipes.media(given.url) } } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("MediaCore", "Formats failed", e); null } catch (e: LinkageError) { null }
        failed = media == null
    }
    val m = media
    val e = Pipes.Entry(given.title.ifBlank { m?.title ?: "" }, given.url, "Snimak", given.author.ifBlank { m?.author ?: "" }, given.image.ifBlank { m?.image ?: "" }, if (given.seconds > 0) given.seconds else m?.seconds ?: -1)
    if (lists) { ListsSheet(listOf(Track(e.url, e.title, "Internet")), close); return }
    Sheet(close) {
        Row(Modifier.padding(20.dp, 0.dp, 20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Remote(e.image, e.title, Modifier.size(104.dp, 58.dp))
            Column(Modifier.padding(start = 14.dp)) { Text(e.title.ifBlank { e.url }, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Hint(listOf(e.author, if (e.seconds > 0) clock(e.seconds * 1000) else "").filter { it.isNotBlank() }.joinToString(" • ")) }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val sheetVideo = m == null || m.play.any { it.video }
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Button({ playOnline(e, false); close() }, Modifier.weight(1f), enabled = e.title.isNotBlank()) { Icon(Icons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(text("Pusti zvuk"), maxLines = 1) }
                if (sheetVideo) FilledTonalButton({ playOnline(e, true); close() }, Modifier.weight(1f), enabled = e.title.isNotBlank()) { Icon(Icons.Movie, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(text("Pusti video"), maxLines = 1) }
            }
            Track(e.url, e.title, "Internet").let { t ->
                if (Tv.box != null && Tv.address(t) != null) FilledTonalButton({ if (e.title.isNotBlank()) this@SourceSheet.remember(e); toTv(t); close() }, Modifier.padding(20.dp, 8.dp, 20.dp, 0.dp).fillMaxWidth()) { Icon(Icons.Tv, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(label("Pusti na TV-u", "Play on TV"), maxLines = 1) }
            }
            Title("Preuzmi", Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp))
            when {
                failed -> Column(Modifier.padding(horizontal = 20.dp)) { Hint("Izvor trenutno ne odgovara"); TextButton({ attempt++ }) { Text(text("Pokušaj ponovo")) } }
                m == null -> Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Hint("Tražim dostupne formate…") }
                m.save.isEmpty() -> Hint("Nema formata za preuzimanje.", Modifier.padding(horizontal = 20.dp))
                else -> {
                    val audio = m.save.filter { !it.video }
                    val video = m.save.filter { it.video }
                    val ready = audio.firstOrNull { it.ext == "mp3" }
                    val aac = Pipes.sound(audio)
                    // Higher resolutions are in the full list.
                    val good = Pipes.picture(video, 1080)
                    val small = Pipes.picture(video, 480)?.takeIf { it.quality in 1..480 && it != good }
                    if (aac != null) {
                        // Encoding an MP3 again would only lose quality.
                        if (ready == null) Option(Icons.Note, "MP3 • 192 kbps", text("Radi u svakom plejeru, uz naslov i sliku")) { save(e, aac, true); close() }
                        Option(Icons.Note, "${text("Zvuk")} • ${aac.label}", text("Bez dodatnog kodiranja") + estimate(aac, e.seconds)) { save(e, aac); close() }
                    }
                    if (good != null) Option(Icons.Movie, "${text("Video")} • ${good.label}", text("Preporučeno")) { save(e, good); close() }
                    if (small != null) Option(Icons.Movie, "${text("Video")} • ${small.label}", "") { save(e, small); close() }
                    val rest = m.save.filter { it != aac && it != good && it != small }
                    if (rest.isNotEmpty() && !all) TextButton({ all = true }, Modifier.padding(horizontal = 12.dp)) { Text(text("Prikaži sve kvalitete") + " (${rest.size})") }
                    if (all) rest.forEach { c -> Option(if (c.video) Icons.Movie else Icons.Note, "${text(if (c.video) "Video" else "Zvuk")} • ${c.label}", estimate(c, e.seconds).removePrefix(" • ")) { save(e, c); close() } }
                    Hint("Preuzimaj samo sadržaj za koji imaš dozvolu.", Modifier.padding(20.dp, 6.dp))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val track = Track(e.url, e.title, "Internet")
            if (!Ui.player && Ui.page == 1 && Finder.views.lastOrNull()?.items.orEmpty().any { it.url == e.url }) Line(Icons.Checks, "Izaberi više") { Pick.begin(e.url); close() }
            if (Tv.box == null && Tv.address(track) != null) Line(Icons.Tv, label("Pusti na TV-u", "Play on TV")) { Ui.tv = true; close() }
            if (e.title.isNotBlank()) {
                Line(Icons.Queue, "Dodaj u red") { this@SourceSheet.remember(e); enqueue(listOf(track)); close() }
                Line(Icons.Library, "Dodaj u plejlistu") { this@SourceSheet.remember(e); lists = true }
                Hub.songs.find { it.uri == e.url }?.let { t -> Line(Icons.Edit, "Uredi podatke") { close(); Ui.edit = t } }
                if (Hub.songs.none { it.uri == e.url }) Line(Icons.Add, "Dodaj u biblioteku") { this@SourceSheet.remember(e); Hub.add(listOf(track)); Hub.say("Dodato u biblioteku"); close() }
                Line(Icons.Bookmark, if (bookmarks().any { it.url == e.url }) "Ukloni obeleživač" else "Sačuvaj obeleživač") { bookmark(e); close() }
            }
            videoId(e.url)?.let { id -> Line(Icons.Movie, "Zvanični YouTube plejer") { controller?.pause(); Ui.official = id; close() } }
            Line(Icons.Share, "Podeli link") { shareLink(e.url); close() }
            Line(Icons.Open, "Otvori u pregledaču") { web(e.url); close() }
        }
    }
}
private fun estimate(c: Pipes.Choice, seconds: Long) = if (!c.video && c.quality > 0 && seconds > 0) " • ~" + size(c.quality * 125L * seconds) else ""
@Composable private fun Option(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, action: () -> Unit) {
    Row(Modifier.padding(16.dp, 4.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(16.dp)).clickable(onClick = action).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = muted)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(title, fontWeight = FontWeight.Medium); if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = muted) }
        Icon(Icons.Download, text("Preuzmi"))
    }
}

// ---- Settings ----

@Composable private fun Group(s: String) = Text(text(s), Modifier.padding(20.dp, 14.dp, 20.dp, 2.dp), style = MaterialTheme.typography.labelLarge, color = muted)
@Composable fun Main.SettingsSheet(close: () -> Unit) = Sheet(close, "Podešavanja") {
    var auto by remember { mutableStateOf(Hub.prefs.getBoolean("autoUpdate", true)) }
    fun flag(key: String, value: Boolean) = Hub.prefs.edit().putBoolean(key, value).apply()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Group("Izgled")
        PalettePicker()
        Line(Icons.Note, label("Boje omota", "Cover colors"), trailing = { Switch(Hub.dynamic, null) }) { Hub.dynamic = !Hub.dynamic; flag("dynamic", Hub.dynamic) }
        Chips(Modifier.padding(vertical = 4.dp)) { listOf("dark" to "Tamna", "light" to "Svetla", "auto" to "Kao na telefonu").forEach { (key, name) -> Chip(name, Hub.look == key) { Hub.look = key; Hub.prefs.edit().putString("look", key).apply() } } }
        if (Hub.look != "light") Line(Icons.Settings, "Crna pozadina", "Štedi bateriju na OLED ekranima", trailing = { Switch(Hub.dark, null) }) { Hub.dark = !Hub.dark; flag("dark", Hub.dark) }
        Line(Icons.Lyrics, "English", trailing = { Switch(Hub.english, null) }) { Hub.english = !Hub.english; flag("english", Hub.english) }
        Group(label("Talas u plejeru", "Player waveform"))
        WaveOptions()
        Group("Zvuk i reprodukcija")
        Line(Icons.Equalizer, "Ekvilajzer") { close(); Ui.studio = true }
        LevelLine()
        Line(Icons.Lyrics, "Automatski tekst pesme", "Naziv i izvođač se šalju servisu LRCLIB", trailing = { Switch(Hub.words, null) }) { Hub.words = !Hub.words; flag("words", Hub.words) }
        Line(Icons.Next, "Preskoči sponzorisane delove", "I delove bez muzike na YouTube-u, prema servisu SponsorBlock", trailing = { Switch(Skips.on, null) }) { Skips.on = !Skips.on; flag("skip", Skips.on) }
        Group(label("Format preuzimanja", "Download format"))
        Chips {
            wishes.forEachIndexed { index, w ->
                Chip(w.label, index == Hub.defaultFormat) {
                    Hub.defaultFormat = index
                    Hub.prefs.edit().putInt("downloadFormat", index).apply()
                }
            }
        }
        Hint(label("Strelica odmah preuzima izabrani format. Ako nije dostupan, koristi se najbliži podržani kvalitet. Podkasti i direktni fajlovi ostaju u izvornom formatu.",
            "Tap the arrow to download. If unavailable, the closest supported quality is used. Podcasts and direct files keep their original format."), Modifier.padding(20.dp, 6.dp))
        Line(Icons.Download, "Samo Wi-Fi", trailing = { Switch(Hub.wifi, null) }) { Hub.wifi = !Hub.wifi; flag("wifi", Hub.wifi); Downloads.kick() }
        Group(label("Televizor", "Television"))
        Line(Icons.Tv, "MediaCore TV", Tv.box?.let { label("Povezano: ", "Connected: ") + it.name } ?: label("Puštaj snimke sa telefona na TV-u", "Play videos from the phone on a TV")) { close(); Ui.tv = true }
        Group("Podaci")
        Line(Icons.History, label("Privatno slušanje", "Private listening"), label("Pauziraj istoriju slušanja, poziciju i statistiku", "Pause listening history, positions and statistics"), trailing = { Switch(Hub.privateMode, null) }) { Hub.privateMode = !Hub.privateMode; flag("private", Hub.privateMode) }
        Line(Icons.Folder, "Rezervna kopija", "Čuva liste i veze do fajlova, ne i muziku") { createBackup(); close() }
        Line(Icons.Queue, "Uvezi sa Spotify-ja", "Tvoje plejliste, bez naloga i reklama") { close(); Ui.spotify = true }
        Line(Icons.Retry, "Vrati iz kopije", "Postojeće stavke ostaju") { pickBackup(); close() }
        if (updatable) {
            Group("Ažuriranje")
            Line(Icons.Retry, "Proveri automatski", "Jednom dnevno, sa GitHub-a", trailing = { Switch(auto, null) }) { auto = !auto; flag("autoUpdate", auto) }
            val release = Hub.release
            if (release == null) Line(Icons.Search, "Proveri sada") { checkUpdates(true); close() }
            else Line(Icons.Download, "Preuzmi i instaliraj", release.version) { openRelease(); close() }
        }
        Group("O aplikaciji")
        Hint("MediaCore ${packageManager.getPackageInfo(packageName, 0).versionName} • GPLv3\nNewPipeExtractor v0.27.2 • GPLv3\nJump3r 1.0.5 • LGPL 2.1+\nMaterial Symbols • Apache 2.0\nOnest • OFL 1.1\nSponsorBlock • CC BY-NC-SA 4.0\nLRCLIB", Modifier.padding(20.dp, 6.dp))
        TextButton({ web("https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/") }, Modifier.padding(horizontal = 12.dp)) { Text("Jump3r") }
    }
}

@Composable private fun LevelLine() = Line(Icons.Speed, "Ujednačena jačina", "Tihe i glasne pesme zvuče približno isto", trailing = { Switch(Hub.level, null) }) { Hub.level = !Hub.level; Leveler.on = Hub.level; Hub.prefs.edit().putBoolean("level", Hub.level).apply() }

@Composable fun Main.StudioSheet(close: () -> Unit) = Sheet(close, "Zvuk i reprodukcija") {
    val e = Playback.eq
    val bands = remember(e) { runCatching { e?.numberOfBands?.toInt() ?: 0 }.getOrDefault(0) }
    val range = remember(e) { runCatching { e!!.bandLevelRange.let { it[0].toFloat()..it[1].toFloat() } }.getOrDefault(-1200f..1200f) }
    var enabled by remember { mutableStateOf(Hub.prefs.getBoolean("eq", false)) }
    var levels by remember(e) { mutableStateOf(List(bands) { Hub.prefs.getInt("band$it", 0).toFloat() }) }
    var cross by remember { mutableIntStateOf(Hub.prefs.getInt("cross", 0)) }
    fun apply(next: List<Float>, store: Boolean = true) {
        levels = next.map { it.coerceIn(range) }
        runCatching { levels.forEachIndexed { i, v -> e!!.setBandLevel(i.toShort(), v.toInt().toShort()) }; e!!.enabled = true; enabled = true }
        if (store) Hub.prefs.edit().apply { levels.forEachIndexed { i, v -> putInt("band$i", v.toInt()) }; putBoolean("eq", true) }.apply()
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        LevelLine()
        Group("Prelaz između pesama")
        Chips { listOf(0, 2, 4, 6).forEach { s -> Chip(if (s == 0) "Bez prelaza" else "$s s", cross == s) { cross = s; Hub.prefs.edit().putInt("cross", s).apply() } } }
        if (bands == 0) Hint("Pusti pesmu da bi ekvilajzer bio dostupan.", Modifier.padding(20.dp, 14.dp))
        else {
            Line(Icons.Equalizer, "Ekvilajzer", trailing = { Switch(enabled, null) }) { runCatching { e!!.enabled = !enabled; enabled = !enabled; Hub.prefs.edit().putBoolean("eq", enabled).apply() } }
            Chips {
                listOf("Ravno", "Bas", "Rock", "Glas", "Auto", "Slušalice").forEachIndexed { i, s ->
                    Chip(s) { apply(List(bands) { j -> val x = j.toFloat() / (bands - 1).coerceAtLeast(1); when (i) { 1 -> 600f * (1 - 3 * x).coerceAtLeast(0f); 2 -> 900f * kotlin.math.abs(x - .5f) - 80; 3 -> 450f - 1100f * kotlin.math.abs(x - .6f); 4 -> 300f - 300f * x; 5 -> 200f - 150f * kotlin.math.sin(x * 3.14f); else -> 0f } }) }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp, 12.dp)) {
              levels.forEachIndexed { i, v ->
                val hz = remember(e, i) { runCatching { e!!.getCenterFreq(i.toShort()) / 1000 }.getOrDefault(0) }
                val freq = if (hz >= 1000) "%.1f kHz".format(hz / 1000f) else "$hz Hz"
                Column(Modifier.width(66.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("%+.0f dB".format(v / 100), color = accent, style = MaterialTheme.typography.labelMedium)
                    Slider(v.coerceIn(range), { x -> apply(levels.toMutableList().apply { set(i, x) }, false) },
                        Modifier.size(52.dp, 190.dp).semantics { contentDescription = freq }
                            .graphicsLayer { rotationZ = -90f }
                            .layout { measurable, constraints ->
                                val child = measurable.measure(Constraints.fixed(constraints.maxHeight, constraints.maxWidth))
                                layout(child.height, child.width) {
                                    child.place((child.height - child.width) / 2, (child.width - child.height) / 2)
                                }
                            },
                        valueRange = range, onValueChangeFinished = { apply(levels) })
                    Text(freq, style = MaterialTheme.typography.labelMedium)
                }
              }
            }
        }
    }
}

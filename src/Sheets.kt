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
        AlertDialog({ delete = false }, { TextButton({ if (Now.id == t.uri) controller?.let { it.stop(); it.clearMediaItems() }; Hub.deleteFile(t); close() }) { Text(text("Obriši"), color = MaterialTheme.colorScheme.error) } },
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
                lists -> { Hub.lists.forEach { (name, uris) -> Line(Icons.Queue, name, "${uris.size}", trailing = { if (t.uri in uris) Icon(Icons.Check, null, tint = violet) }) { if (!saved) { Hub.add(listOf(t)); keep(t) }; Hub.toggleInList(name, t.uri) } } }
                mp3 -> listOf(128, 192, 256, 320).forEach { r -> Line(Icons.Note, "$r kbps") { createMp3(t, r); close() } }
                else -> {
                    Line(Icons.Queue, "Pusti sledeće") { enqueue(t, true); close() }
                    Line(Icons.Add, "Dodaj u red") { enqueue(t); close() }
                    val loved = t.uri in Hub.hearts
                    if (saved) Line(if (loved) Icons.Heart else Icons.HeartEmpty, if (loved) "Ukloni iz omiljenog" else "Dodaj u omiljeno") { Hub.heart(t.uri); close() }
                    Line(Icons.Library, "Dodaj u plejlistu") { lists = true }
                    if (!saved) Line(Icons.Add, "Dodaj u biblioteku") { Hub.add(listOf(t)); keep(t); Hub.say("Dodato u biblioteku"); close() }
                    if (t.online) { Line(Icons.Download, "Preuzmi") { close(); Ui.source = entry(t) }; Line(Icons.Share, "Podeli link") { shareLink(t.uri); close() } }
                    if (t.type == "Podcast") Line(Icons.Download, "Preuzmi") { askNotifications(); val i = Hub.info[t.uri]; Downloads.add(t.uri, t.title, i?.artist.orEmpty(), i?.image.orEmpty(), null); Hub.say("Dodato u preuzimanja", "Prikaži") { Ui.page = 2 }; close() }
                    if (t.uri.startsWith("content:")) Line(Icons.Share, "Podeli fajl") { shareFile(t); close() }
                    if (!t.uri.startsWith("https://")) Line(Icons.Note, "Sačuvaj kao MP3") { mp3 = true }
                    if (t.downloaded) Line(Icons.Delete, "Obriši fajl", tint = MaterialTheme.colorScheme.error) { delete = true }
                    else if (saved && t != Hub.demo) Line(Icons.Delete, "Ukloni iz biblioteke") { Hub.remove(t); close() }
                }
            }
        }
    }
}

/** Play and download choices for an online item. The best choice is one tap away, the rest is folded. */
@Composable fun Main.SourceSheet(given: Pipes.Entry, close: () -> Unit) {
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
            Title("Preuzmi", Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp))
            when {
                failed -> Column(Modifier.padding(horizontal = 20.dp)) { Hint("Izvor trenutno ne odgovara"); TextButton({ attempt++ }) { Text(text("Pokušaj ponovo")) } }
                m == null -> Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Hint("Tražim dostupne formate…") }
                m.save.isEmpty() -> Hint("Nema formata za preuzimanje.", Modifier.padding(horizontal = 20.dp))
                else -> {
                    val audio = m.save.filter { !it.video }
                    val video = m.save.filter { it.video }
                    val ready = audio.firstOrNull { it.ext == "mp3" }
                    val aac = ready ?: audio.firstOrNull { it.ext == "m4a" } ?: audio.firstOrNull()
                    // 1080p H.264 plays on every phone. Higher resolutions are in the full list.
                    val good = video.firstOrNull { it.quality in 1..1080 && it.ext == "mp4" } ?: video.firstOrNull()
                    val small = video.firstOrNull { it.quality in 1..480 && it.ext == "mp4" && it != good }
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
            if (e.title.isNotBlank()) {
                Line(Icons.Queue, "Dodaj u red") { this@SourceSheet.remember(e); enqueue(track); close() }
                if (Hub.songs.none { it.uri == e.url }) Line(Icons.Library, "Dodaj u biblioteku") { this@SourceSheet.remember(e); Hub.add(listOf(track)); Hub.say("Dodato u biblioteku"); close() }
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
        Icon(icon, null, tint = violet)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(title, fontWeight = FontWeight.Medium); if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = muted) }
        Icon(Icons.Download, text("Preuzmi"), tint = violet)
    }
}

// ---- Settings ----

@Composable private fun Group(s: String) = Text(text(s), Modifier.padding(20.dp, 14.dp, 20.dp, 2.dp), style = MaterialTheme.typography.labelLarge, color = violet)
@Composable fun Main.SettingsSheet(close: () -> Unit) = Sheet(close, "Podešavanja") {
    var endpoint by remember { mutableStateOf(Hub.prefs.getString("updates", "")!!) }
    fun flag(key: String, value: Boolean) = Hub.prefs.edit().putBoolean(key, value).apply()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Group("Izgled")
        Line(Icons.Settings, "Crna pozadina", "Štedi bateriju na OLED ekranima", trailing = { Switch(Hub.dark, null) }) { Hub.dark = !Hub.dark; flag("dark", Hub.dark) }
        Line(Icons.Lyrics, "English", trailing = { Switch(Hub.english, null) }) { Hub.english = !Hub.english; flag("english", Hub.english) }
        Group("Zvuk i reprodukcija")
        Line(Icons.Equalizer, "Ekvilajzer") { close(); Ui.studio = true }
        Line(Icons.Download, "Samo Wi-Fi", trailing = { Switch(Hub.wifi, null) }) { Hub.wifi = !Hub.wifi; flag("wifi", Hub.wifi); Downloads.kick() }
        Group("Podaci")
        Line(Icons.Folder, "Rezervna kopija", "Čuva liste i veze do fajlova, ne i muziku") { createBackup(); close() }
        Line(Icons.Retry, "Vrati iz kopije", "Postojeće stavke ostaju") { pickBackup(); close() }
        Group("Ažuriranje")
        OutlinedTextField(endpoint, { endpoint = it.trim() }, Modifier.fillMaxWidth().padding(20.dp, 4.dp), label = { Text("HTTPS JSON") }, singleLine = true,
            trailingIcon = { Tool(Icons.Check, "Gotovo") { if (endpoint.isBlank()) { Hub.prefs.edit().remove("updates").remove("release").apply(); Hub.release = "" } else if (link(endpoint) == endpoint) { Hub.prefs.edit().putString("updates", endpoint).apply(); checkUpdates(true) } else Hub.say("Unesi HTTPS adresu") } })
        if (Hub.release.isNotEmpty()) Line(Icons.Download, "Preuzmi i instaliraj") { openRelease(); close() }
        Group("O aplikaciji")
        Hint("MediaCore ${packageManager.getPackageInfo(packageName, 0).versionName} • GPLv3\nNewPipeExtractor v0.27.2 • GPLv3\nJump3r 1.0.5 • LGPL 2.1+\nMaterial Symbols • Apache 2.0", Modifier.padding(20.dp, 6.dp))
        TextButton({ web("https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/") }, Modifier.padding(horizontal = 12.dp)) { Text("Jump3r") }
    }
}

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
            levels.forEachIndexed { i, v ->
                val hz = remember(e, i) { runCatching { e!!.getCenterFreq(i.toShort()) / 1000 }.getOrDefault(0) }
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hz >= 1000) "%.1f kHz".format(hz / 1000f) else "$hz Hz", Modifier.width(70.dp), style = MaterialTheme.typography.labelMedium)
                    Slider(v.coerceIn(range), { x -> apply(levels.toMutableList().apply { set(i, x) }, false) }, Modifier.weight(1f), valueRange = range, onValueChangeFinished = { apply(levels) })
                    Text("%+.0f dB".format(v / 100), Modifier.width(56.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

// ---- Updates ----

/** Compares with a release document chosen by the user: {"versionCode": 12, "url": "https://same-host/app.apk"}. */
fun Main.checkUpdates(asked: Boolean) {
    val endpoint = Hub.prefs.getString("updates", "")!!
    if (!endpoint.startsWith("https://") || !asked && System.currentTimeMillis() - Hub.prefs.getLong("checked", 0) < 86_400_000) return
    val mine = packageManager.getPackageInfo(packageName, 0).longVersionCode
    Hub.scope.launch {
        val found = withContext(Dispatchers.IO) {
            runCatching {
                val o = JSONObject(String(fetch(endpoint), Charsets.UTF_8))
                val url = o.getString("url")
                require(url.startsWith("https://") && Uri.parse(url).authority == Uri.parse(endpoint).authority)
                if (o.getLong("versionCode") > mine) url else ""
            }.getOrNull()
        }
        if (found != null) { Hub.release = found; Hub.prefs.edit().putString("release", found).putLong("checked", System.currentTimeMillis()).apply() }
        if (asked) Hub.say(if (found == null) "Provera nije uspela" else if (found.isEmpty()) "Imaš najnoviju verziju" else "Dostupno je novo izdanje")
    }
}
fun Main.openRelease() {
    val address = Hub.release
    if (!Uri.parse(address).path.orEmpty().endsWith(".apk", true)) { web(address); return }
    if (Hub.busy) return
    Hub.busy = true
    Hub.status = text("Preuzimanje ažuriranja…")
    Hub.scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val target = File(File(cacheDir, "updates").apply { mkdirs() }, "new.apk")
                val c = java.net.URL(address).openConnection() as javax.net.ssl.HttpsURLConnection
                try {
                    c.connectTimeout = 12000; c.readTimeout = 30000; c.instanceFollowRedirects = false
                    require(c.responseCode == 200)
                    c.inputStream.use { src -> target.outputStream().use { out -> var total = 0; val b = ByteArray(65536); while (true) { val n = src.read(b); if (n < 0) break; total += n; require(total < 180_000_000); out.write(b, 0, n) } } }
                } finally { c.disconnect() }
                val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                val current = packageManager.getPackageInfo(packageName, flags)
                val next = packageManager.getPackageArchiveInfo(target.path, flags) ?: error("APK")
                require(next.packageName == packageName && next.longVersionCode > current.longVersionCode)
                val cert = current.signingInfo!!.apkContentsSigners.toSet()
                // Android 9 does not report the archive certificate. The installer still refuses a different one.
                val signer = next.signingInfo?.apkContentsSigners?.toSet()
                require(cert.isNotEmpty() && (signer == cert || signer == null && android.os.Build.VERSION.SDK_INT < 29))
                androidx.core.content.FileProvider.getUriForFile(Hub.app, "$packageName.updates", target)
            }
        }
        Hub.busy = false
        Hub.status = ""
        result.onSuccess { uri -> runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { Hub.say("Instalacija nije dostupna") } }
            .onFailure { Hub.say("Preuzimanje ili provera potpisa nije uspela") }
    }
}

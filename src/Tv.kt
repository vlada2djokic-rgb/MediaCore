package rs.mediacore.alpha

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** MediaCore on a television in the same network. The key comes from the code on its screen. */
data class TvBox(val host: String, val port: Int, val key: String, val name: String = "TV")

/** Reads mediacore://tv?host=…&port=…&key=…. Any web page can open such a link, so only home addresses pass. */
fun tvLink(link: String): TvBox? = runCatching {
    val u = URI(link)
    require(u.scheme == "mediacore" && u.host == "tv")
    val q = u.rawQuery.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
    val host = q.getValue("host")
    val port = q.getValue("port").toInt()
    val key = q.getValue("key")
    require(Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(host) && host.split('.').all { it.toInt() < 256 } && home(InetAddress.getByName(host)))
    require(port in 1..65535 && Regex("[A-Za-z0-9_-]{16,64}").matches(key))
    TvBox(host, port, key)
}.getOrNull()
private fun home(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress

fun tvSign(key: String, vararg parts: String): String =
    Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key.toByteArray(), "HmacSHA256")); doFinal(parts.joinToString("\n").toByteArray()) }.joinToString("") { "%02x".format(it) }

/** Signed commands. The key is never sent, and an answer without the right signature is not from that television. */
class TvClient(private val host: String, private val port: Int, private val key: String) {
    class Stranger : IOException("Signature")

    fun send(command: JSONObject): JSONObject {
        val hello = JSONObject(ask("GET", "/hello", "", emptyMap()).body)
        val session = hello.getString("session")
        val body = command.toString()
        val count = synchronized(TvClient) { last = maxOf(last + 1, System.currentTimeMillis()); last }.toString()
        val a = ask("POST", "/api", body, mapOf("X-Client" to client, "X-Count" to count, "X-Sign" to tvSign(key, session, client, count, body)))
        if (a.code == 401) throw Stranger()
        if (a.code != 200) throw IOException("HTTP ${a.code}")
        if (a.sign != tvSign(key, "answer", session, client, count, a.body)) throw Stranger()
        return JSONObject(a.body).put("name", hello.optString("name"))
    }

    private class Answer(val code: Int, val sign: String, val body: String)
    /** Android does not allow plain web requests in this app. This one stays in the home network and carries a signature. */
    private fun ask(method: String, path: String, body: String, fields: Map<String, String>): Answer = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), 3000)
        s.soTimeout = 9000
        val data = body.toByteArray()
        val head = "$method $path HTTP/1.1\r\nHost: $host:$port\r\nContent-Length: ${data.size}\r\nConnection: close\r\n" + fields.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
        s.getOutputStream().run { write(head.toByteArray()); write(data); flush() }
        val out = ByteArrayOutputStream()
        val b = ByteArray(16384)
        val input = s.getInputStream()
        while (true) { val n = input.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > 1_000_000) throw IOException("Size") }
        val text = out.toString("UTF-8")
        val lines = text.substringBefore("\r\n\r\n").split("\r\n")
        Answer(lines[0].split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Answer"), lines.firstOrNull { it.startsWith("X-Sign: ", true) }?.substring(8).orEmpty(), text.substringAfter("\r\n\r\n", ""))
    }
    private companion object {
        val client = "app-" + java.util.UUID.randomUUID()
        var last = 0L
    }
}

object Tv {
    var box by mutableStateOf<TvBox?>(null); private set
    /** A scanned television that waits for a confirmation. */
    var asked by mutableStateOf<TvBox?>(null)
    var busy by mutableStateOf(false); private set

    fun load() { box = runCatching { JSONObject(Hub.prefs.getString("tv", "")!!).let { TvBox(it.getString("host"), it.getInt("port"), it.getString("key"), it.getString("name")) } }.getOrNull() }
    private fun keep(b: TvBox?) {
        box = b
        Hub.prefs.edit().apply { if (b == null) remove("tv") else putString("tv", JSONObject().put("host", b.host).put("port", b.port).put("key", b.key).put("name", b.name).toString()) }.apply()
    }
    fun forget() = keep(null)

    /** The television plays only YouTube addresses. A downloaded item is played from its page. */
    fun address(t: Track): String? = Subs.page(t.uri)?.takeIf { videoId(it) != null }

    /** Sends a command and tells the user when it did not work. Returns null in that case. */
    suspend fun send(command: JSONObject, to: TvBox? = box): JSONObject? {
        val b = to ?: return null
        busy = true
        try {
            val answer = withContext(Dispatchers.IO) {
                try { TvClient(b.host, b.port, b.key).send(command).also { a -> withContext(Dispatchers.Main) { keep(b.copy(name = a.optString("name").ifBlank { "TV" })) } } }
                catch (e: TvClient.Stranger) { throw e }
                catch (e: IOException) {
                    // The router can give the television another address.
                    val (host, port) = withTimeoutOrNull(6000) { find(b) } ?: throw e
                    TvClient(host, port, b.key).send(command).also { a -> withContext(Dispatchers.Main) { keep(b.copy(host = host, port = port, name = a.optString("name").ifBlank { "TV" })) } }
                }
            }
            val error = answer.optString("error")
            if (error.isNotEmpty()) { Hub.say(error); return null }
            return answer
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            android.util.Log.w("MediaCore", "Television failed", e)
            Hub.say(if (e is TvClient.Stranger) label("Veza sa TV-om više ne važi. Skeniraj kod ponovo.", "The TV link is no longer valid. Scan the code again.") else label("TV ne odgovara. Otvori MediaCore TV i proveri Wi-Fi.", "The TV does not answer. Open MediaCore TV and check the Wi-Fi."))
            return null
        } finally { busy = false }
    }

    /** Looks for the television in the network by the name made from its key. */
    @Suppress("DEPRECATION") // The new function exists only since Android 14.
    private suspend fun find(b: TvBox): Pair<String, Int>? {
        val manager = Hub.app.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = CompletableDeferred<Pair<String, Int>?>()
        val name = "MediaCore-" + tvSign(b.key, "name").take(8)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) {
                if (!i.serviceName.startsWith(name)) return
                manager.resolveService(i, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(r: NsdServiceInfo) { r.host?.hostAddress?.let { found.complete(it to r.port) } }
                    override fun onResolveFailed(r: NsdServiceInfo, code: Int) { found.complete(null) }
                })
            }
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { found.complete(null) }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        }
        manager.discoverServices("_mediacore._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        return try { found.await() } finally { runCatching { manager.stopServiceDiscovery(listener) } }
    }

    fun json(url: String, title: String, kind: String, author: String, image: String): JSONObject =
        JSONObject().put("url", url).put("title", title).put("kind", kind).put("author", author).put("image", image)
    fun json(t: Track): JSONObject? = address(t)?.let { url -> Hub.info[t.uri].let { json(url, t.title, "Snimak", it?.artist.orEmpty(), it?.image.orEmpty()) } }

    /** Everything from the library that the television can play. */
    fun library(): JSONObject {
        val byUri = Hub.songs.associateBy { it.uri }
        fun List<Track>.all() = JSONArray(mapNotNull { json(it) }.distinctBy { it.getString("url") })
        val lists = JSONArray(Hub.lists.map { (name, uris) -> JSONObject().put("name", name).put("items", uris.mapNotNull { byUri[it] }.all()) }.filter { it.getJSONArray("items").length() > 0 })
        val loved = Hub.songs.filter { it.uri in Hub.hearts }.all()
        if (loved.length() > 0) lists.put(JSONObject().put("name", text("Omiljeno")).put("items", loved))
        val follows = Follows.all.filter { it.kind == "Kanal" && runCatching { URI(it.url).host.endsWith("youtube.com") }.getOrDefault(false) }
        return JSONObject().put("do", "library").put("saved", Hub.songs.toList().all()).put("follows", JSONArray(follows.map { json(it.url, it.title, it.kind, "", it.image) })).put("lists", lists)
    }
}

/** Continues on the television. A track that is playing takes its queue and place with it, and the phone goes quiet. */
fun Main.toTv(t: Track) {
    if (Tv.box == null) { Ui.tv = true; return }
    val c = controller
    val now = c != null && c.currentMediaItem?.mediaId == t.uri
    val queue = if (!now) listOf(t) else {
        val known = Hub.songs.associateBy { it.uri }
        (c!!.currentMediaItemIndex until minOf(c.mediaItemCount, c.currentMediaItemIndex + 100)).map { i -> c.getMediaItemAt(i).let { m -> known[m.mediaId] ?: Track(m.mediaId, m.mediaMetadata.title?.toString().orEmpty(), "Internet") } }
    }
    val command = JSONObject().put("do", "play").put("items", JSONArray(queue.mapNotNull { Tv.json(it) })).put("index", 0).put("at", if (now) c!!.currentPosition else -1)
    Hub.scope.launch {
        if (Tv.send(command) == null) return@launch
        if (now) c?.pause()
        Hub.say(label("Pušteno na: ", "Playing on: ") + Tv.box?.name.orEmpty())
    }
}

@Composable fun TvQuestion(b: TvBox) = AlertDialog({ Tv.asked = null }, {
    TextButton({
        Tv.asked = null
        Hub.scope.launch { if (Tv.send(JSONObject().put("do", "state"), b) != null) { Hub.say(label("Povezano: ", "Connected: ") + Tv.box?.name.orEmpty()); Ui.tv = true } }
    }) { Text(label("Poveži", "Connect")) }
}, title = { Text(label("Poveži sa TV-om", "Connect to the TV")) }, text = { Text(label("Poveži samo ako je kod upravo skeniran sa tvog TV-a.", "Connect only if you have just scanned the code on your TV.") + "\n\n${b.host}") },
    dismissButton = { TextButton({ Tv.asked = null }) { Text(text("Otkaži")) } })

@Composable fun Main.TvSheet(close: () -> Unit) = Sheet(close, "MediaCore TV") {
    val b = Tv.box
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        if (b == null) {
            listOf(
                label("Na TV-u otvori MediaCore TV, pa Podešavanja.", "Open MediaCore TV on the TV, then Settings (Podešavanja)."),
                label("Kamerom telefona skeniraj kod sa ekrana. Telefon i TV treba da budu na istom Wi-Fi-ju.", "Scan the code on the screen with the phone camera. Both must be on the same Wi-Fi."),
                label("Na stranici koja se otvori pritisni „Poveži aplikaciju MediaCore”.", "On the page that opens, tap “Poveži aplikaciju MediaCore”."),
            ).forEachIndexed { i, s -> Text("${i + 1}.  $s", Modifier.padding(20.dp, 6.dp)) }
            Line(Icons.Download, label("Preuzmi MediaCore TV", "Get MediaCore TV"), "GitHub") { web("https://github.com/vlada2djokic-rgb/MediaCore-TV/releases/latest"); close() }
            return@Column
        }
        var title by remember { mutableStateOf("") }
        var playing by remember { mutableStateOf(false) }
        fun show(a: JSONObject?) { if (a != null && a.has("playing")) { title = a.optString("title"); playing = a.optBoolean("playing") } }
        fun run(o: JSONObject) { Hub.scope.launch { show(Tv.send(o)) } }
        LaunchedEffect(Unit) { show(Tv.send(JSONObject().put("do", "state"))) }
        Text(b.name, Modifier.padding(horizontal = 20.dp), fontWeight = FontWeight.SemiBold)
        Text(title.ifEmpty { if (Tv.busy) label("Povezujem…", "Connecting…") else label("Izaberi snimak pa „Pusti na TV-u”.", "Choose a video, then “Play on TV”.") }, Modifier.padding(20.dp, 2.dp, 20.dp, 10.dp), color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (title.isNotEmpty()) Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            FilledTonalButton({ run(JSONObject().put("do", "skip").put("by", -10_000)) }) { Text("−10") }
            Button({ run(JSONObject().put("do", "toggle")); playing = !playing }, Modifier.weight(1f)) { Icon(if (playing) Icons.Pause else Icons.Play, text(if (playing) "Pauza" else "Pusti")) }
            FilledTonalButton({ run(JSONObject().put("do", "skip").put("by", 10_000)) }) { Text("+10") }
            FilledTonalButton({ run(JSONObject().put("do", "stop")); title = "" }) { Icon(Icons.Close, label("Zaustavi", "Stop")) }
        }
        Line(Icons.Library, label("Prenesi biblioteku na TV", "Copy the library to the TV"), label("YouTube snimci, plejliste i kanali koje pratiš", "YouTube videos, playlists and followed channels")) {
            Hub.ready { Hub.scope.launch { Tv.send(Tv.library())?.let { Hub.say(label("Preneto na TV: ", "Copied to the TV: ") + it.optInt("added")) } } }
            close()
        }
        Line(Icons.Delete, label("Raskini vezu", "Disconnect"), tint = MaterialTheme.colorScheme.error) { Tv.forget(); close() }
    }
}

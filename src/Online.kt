package rs.mediacore.alpha

import android.net.Uri
import android.util.Xml
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.json.*
import org.xmlpull.v1.XmlPullParser
import java.net.URL

/** Reads a small text document over HTTPS. Call from a background thread. */
fun fetch(address: String): ByteArray {
    require(address.startsWith("https://"))
    val con = URL(address).openConnection() as javax.net.ssl.HttpsURLConnection
    con.connectTimeout = 10000; con.readTimeout = 15000; con.setRequestProperty("User-Agent", "MediaCore Android")
    try {
        val out = java.io.ByteArrayOutputStream()
        con.inputStream.use { input -> val b = ByteArray(16384); while (true) { val n = input.read(b); if (n < 0) break; require(out.size() + n < 8_000_000); out.write(b, 0, n) } }
        return out.toByteArray()
    } finally { con.disconnect() }
}
private fun json(address: String) = String(fetch(address), Charsets.UTF_8)

/** Reads podcast episodes. The parser finds the encoding from the document itself. */
fun feed(xml: ByteArray, image: String = "", show: String = ""): List<Pipes.Entry> {
    val x = Xml.newPullParser()
    x.setInput(xml.inputStream(), null)
    val items = mutableListOf<Pipes.Entry>()
    var active = false; var title = ""; var url = ""; var seconds = -1L; var cover = image
    while (x.eventType != XmlPullParser.END_DOCUMENT && items.size < 1000) {
        if (x.eventType == XmlPullParser.START_TAG) when {
            x.name == "item" -> { active = true; title = ""; url = ""; seconds = -1 }
            // A prefixed media:title or itunes:title must not replace the real one.
            active && x.name == "title" && x.namespace.isNullOrEmpty() -> title = x.nextText().trim()
            active && x.name == "duration" -> seconds = seconds(x.nextText())
            active && x.name == "enclosure" -> url = x.getAttributeValue(null, "url") ?: ""
            !active && x.name == "image" && cover.isEmpty() -> cover = x.getAttributeValue(null, "href")?.takeIf { it.startsWith("https://") } ?: ""
        }
        if (x.eventType == XmlPullParser.END_TAG && x.name == "item") {
            // Android blocks plain HTTP. Podcast hosts serve the same file over HTTPS.
            val safe = if (url.startsWith("http://")) "https://" + url.drop(7) else url
            if (safe.startsWith("https://")) items.add(Pipes.Entry(title.ifBlank { "Epizoda" }, safe, "Podcast", show, cover, seconds))
            active = false
        }
        x.next()
    }
    return items.distinctBy { it.url }
}
fun seconds(s: String): Long = s.trim().split(":").map { it.toLongOrNull() ?: return -1 }.fold(0L) { a, b -> a * 60 + b }

/** @param from number of results already read from the source */
fun online(kind: String, q: String, from: Int = 0): Pipes.Found {
    val s = Uri.encode(q.trim())
    fun JSONArray.each(full: Int = Int.MAX_VALUE, make: (JSONObject) -> Pipes.Entry) = Pipes.Found("", List(length()) { make(getJSONObject(it)) }.filter { it.url.startsWith("https://") }.distinctBy { it.url },
        if (length() < full) null else Pipes.More { online(kind, q, from + full) })
    fun safe(u: String) = u.takeIf { it.startsWith("https://") } ?: ""
    return when (kind) {
        "Radio" -> JSONArray(json("https://de1.api.radio-browser.info/json/stations/search?hidebroken=true&is_https=true&limit=60&offset=$from&order=clickcount&reverse=true&name=$s"))
            .each(60) { Pipes.Entry(it.optString("name").trim(), it.optString("url_resolved"), "Radio", listOf(it.optString("country"), it.optString("tags").split(",").first()).filter { t -> t.isNotBlank() }.joinToString(" • "), safe(it.optString("favicon"))) }
        "Podcast" -> JSONObject(json("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=100&term=$s")).getJSONArray("results")
            .each { Pipes.Entry(it.optString("collectionName"), it.optString("feedUrl"), "RSS", it.optString("artistName"), safe(it.optString("artworkUrl600"))) }
        else -> JSONObject(json("https://sepiasearch.org/api/v1/search/videos?search=$s&count=20&start=$from")).getJSONArray("data")
            .each(20) { Pipes.Entry(it.getString("name"), it.getString("url"), "PeerTube", it.optJSONObject("channel")?.optString("displayName").orEmpty(), safe(it.optString("thumbnailUrl")), it.optLong("duration", -1)) }
    }
}

fun videoId(raw: String): String? {
    val u = Uri.parse(link(raw) ?: return null)
    val id = when (u.host?.lowercase()) {
        "youtu.be" -> u.pathSegments.firstOrNull()
        "youtube.com", "m.youtube.com", "www.youtube.com", "music.youtube.com" -> u.getQueryParameter("v") ?: if (u.pathSegments.firstOrNull() in listOf("shorts", "live", "embed")) u.pathSegments.getOrNull(1) else null
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{11}")) }
}

/** The official embedded YouTube player, for items that cannot be played directly. */
@Composable fun Main.Official(id: String) {
    val view = remember(id) {
        android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                    if (!r.isForMainFrame) return false
                    if (r.hasGesture() && r.url.scheme == "https") web(r.url.toString())
                    return true
                }
            }
            loadDataWithBaseURL("https://$packageName/", """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="margin:0;background:black"><iframe title="YouTube" width="100%" height="100%" style="position:absolute;border:0" src="https://www.youtube.com/embed/$id?playsinline=1" allow="encrypted-media; picture-in-picture" allowfullscreen></iframe></body>""", "text/html", "UTF-8", null)
        }
    }
    DisposableEffect(view) { onDispose { view.stopLoading(); view.destroy() } }
    // Background playback of the embedded player is not allowed, so it stops with the screen.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { Ui.official = "" }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Tool(Icons.Back, "Nazad") { Ui.official = "" }
            TextButton({ Ui.official = ""; web("https://www.youtube.com/watch?v=$id") }) { Text(text("Otvori u pregledaču")) }
        }
        androidx.compose.ui.viewinterop.AndroidView({ view }, Modifier.fillMaxWidth().weight(1f))
    }
}

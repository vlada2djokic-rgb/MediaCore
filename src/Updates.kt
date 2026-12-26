package rs.mediacore.alpha

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val RELEASES = "https://api.github.com/repos/vlada2djokic-rgb/MediaCore/releases/latest"

/** @param page release notes */
class Release(val version: String, val file: String, val page: String)

/** Reads a GitHub release and returns it when it is newer than [mine] and has a signed APK. */
fun newer(json: String, mine: String): Release? {
    fun parts(s: String) = s.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val version = o.optString("tag_name").removePrefix("v")
    val a = parts(version); val b = parts(mine)
    val differs = (0 until maxOf(a.size, b.size)).firstOrNull { a.getOrElse(it) { 0 } != b.getOrElse(it) { 0 } } ?: return null
    if (a.getOrElse(differs) { 0 } < b.getOrElse(differs) { 0 }) return null
    val files = o.optJSONArray("assets") ?: JSONArray()
    val file = List(files.length()) { files.getJSONObject(it).optString("browser_download_url") }
        .firstOrNull { it.startsWith("https://github.com/") && it.endsWith(".apk") && !it.endsWith("-test.apk") } ?: return null
    return Release(version, file, o.optString("html_url"))
}

/** Saves a release file. GitHub forwards to its storage, so only its own addresses are followed. */
fun grab(address: String, out: OutputStream, progress: (Int) -> Unit) {
    var next = address
    repeat(5) {
        val url = URL(next)
        if (url.protocol != "https" || url.host != "github.com" && !url.host.endsWith(".githubusercontent.com")) throw IOException("Address")
        val c = url.openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 12000; c.readTimeout = 30000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "MediaCore Android")
            if (c.responseCode in 300..399) { next = URL(url, c.getHeaderField("Location") ?: throw IOException("Address")).toString(); return@repeat }
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val size = c.contentLength
            c.inputStream.use { input ->
                val b = ByteArray(65536); var total = 0
                while (true) { val n = input.read(b); if (n < 0) break; total += n; if (total > 180_000_000) throw IOException("Size"); out.write(b, 0, n); if (size > 0) progress((total * 100L / size).toInt()) }
                if (size > 0 && total != size) throw IOException("Incomplete")
            }
            return
        } finally { c.disconnect() }
    }
    throw IOException("Address")
}

/** A test build has its own package and key, so a signed release cannot replace it. */
val Main.updatable get() = packageName == "rs.mediacore.mobile"

/** Asks GitHub once a day, or when the user [asked]. */
fun Main.checkUpdates(asked: Boolean) {
    if (!updatable) return
    val prefs = Hub.prefs
    if (!asked && (!prefs.getBoolean("autoUpdate", true) || System.currentTimeMillis() - prefs.getLong("checked", 0) < 86_400_000)) return
    Hub.scope.launch {
        val answer = withContext(Dispatchers.IO) { runCatching { String(fetch(RELEASES), Charsets.UTF_8).also { JSONObject(it).getString("tag_name") } }.getOrNull() }
        if (answer != null) {
            Hub.release = newer(answer, Hub.version())
            prefs.edit().putLong("checked", System.currentTimeMillis()).apply { if (Hub.release == null) remove("found") else putString("found", answer) }.remove("updates").remove("release").apply()
        }
        if (asked) Hub.say(if (answer == null) "Provera nije uspela" else if (Hub.release == null) "Imaš najnoviju verziju" else "Dostupno je novo izdanje")
    }
}

fun Main.openRelease() {
    val release = Hub.release ?: return
    if (Hub.busy) return
    Hub.busy = true
    Hub.status = text("Preuzimanje ažuriranja…")
    Hub.scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val target = File(File(cacheDir, "updates").apply { mkdirs() }, "new.apk")
                var shown = 0
                target.outputStream().use { out -> grab(release.file, out) { p -> if (p != shown) { shown = p; launch(Dispatchers.Main) { if (Hub.busy) Hub.status = text("Preuzimanje ažuriranja…") + " $p%" } } } }
                val flags = PackageManager.GET_SIGNING_CERTIFICATES
                val current = packageManager.getPackageInfo(packageName, flags)
                val next = packageManager.getPackageArchiveInfo(target.path, flags) ?: error("APK")
                require(next.packageName == packageName && next.longVersionCode > current.longVersionCode)
                val cert = current.signingInfo!!.apkContentsSigners.toSet()
                // Android 9 does not report the archive certificate. The installer still refuses a different one.
                val signer = next.signingInfo?.apkContentsSigners?.toSet()
                require(cert.isNotEmpty() && (signer == cert || signer == null && Build.VERSION.SDK_INT < 29))
                androidx.core.content.FileProvider.getUriForFile(Hub.app, "$packageName.updates", target)
            }
        }
        Hub.busy = false
        Hub.status = ""
        result.onSuccess { uri -> runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { Hub.say("Instalacija nije dostupna") } }
            .onFailure { android.util.Log.w("MediaCore", "Update failed", it); Hub.say("Preuzimanje ili provera potpisa nije uspela") }
    }
}

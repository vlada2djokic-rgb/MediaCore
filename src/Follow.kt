package rs.mediacore.alpha

import android.app.*
import android.app.job.*
import android.content.*
import android.os.IBinder
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import org.json.*

/**
 * A followed channel or podcast.
 * @param save what to do with new items: -1 notifications, -2 global preference, otherwise an explicit [wishes] override
 * @param seen marks of the items that are already known
 * @param fresh new items the user has not opened yet
 */
data class Follow(val url: String, val title: String, val kind: String, val image: String, val save: Int = -1, val seen: Set<Int> = emptySet(), val fresh: List<Pipes.Entry> = emptyList())

/** Podcast hosts change the part after "?" on every request, so it does not count when the rest is enough. */
fun marks(items: List<Pipes.Entry>): List<Int> {
    val short = items.map { it.url.substringBefore('?') }
    return if (short.toSet().size == items.size) short.map { it.hashCode() } else items.map { it.url.hashCode() }
}
/** Items published since the last check, newest first as the source lists them. */
fun news(kind: String, items: List<Pipes.Entry>, seen: Set<Int>): List<Pipes.Entry> {
    val marks = marks(items)
    // A channel shows only its newest items. When one is deleted, an old one appears at the end, and that is not news.
    val end = if (kind == "RSS") items.size else marks.indexOfLast { it in seen }.let { if (it < 0) items.size else it }
    // The kind of mark can change with the list, so both kinds count as known.
    return items.take(end).filter { it.url.hashCode() !in seen && it.url.substringBefore('?').hashCode() !in seen }
}

object Follows {
    const val JOB = 41
    var all by mutableStateOf(listOf<Follow>())
        private set
    var busy by mutableStateOf(false)
        private set

    fun load() { all = runCatching { parse(Hub.prefs.getString("follows", "[]")!!) }.getOrDefault(emptyList()) }
    fun parse(text: String) = JSONArray(text).let { a -> List(a.length()) { i ->
        val o = a.getJSONObject(i)
        val seen = o.optJSONArray("seen") ?: JSONArray()
        Follow(o.getString("url"), o.getString("title"), o.getString("kind"), o.optString("image"), o.optInt("save", -1), List(seen.length()) { seen.getInt(it) }.toSet(), (o.optJSONArray("fresh") ?: JSONArray()).entries())
    } }
    fun json() = JSONArray().also { a -> all.forEach { f -> a.put(JSONObject().put("url", f.url).put("title", f.title).put("kind", f.kind).put("image", f.image).put("save", f.save).put("seen", JSONArray(f.seen)).put("fresh", JSONArray(f.fresh.json()))) } }.toString()
    private fun store(next: List<Follow>) { all = next; Hub.prefs.edit().putString("follows", json()).apply(); plan() }

    fun find(url: String) = all.find { it.url == url }
    fun add(view: Finder.View) = store(all.filter { it.url != view.url } + Follow(view.url, view.title, view.kind, view.image.ifBlank { view.items.firstOrNull()?.image.orEmpty() }, seen = marks(view.items).toSet()))
    fun remove(url: String) = store(all.filter { it.url != url })
    fun change(url: String, edit: (Follow) -> Follow) = store(all.map { if (it.url == url) edit(it) else it })
    fun restore(more: List<Follow>) = store((all + more).distinctBy { it.url })
    fun opened(url: String) { if (find(url)?.fresh?.isNotEmpty() == true) change(url) { it.copy(fresh = emptyList()) } }
    fun clear(only: String? = null) = store(all.map { f -> f.copy(fresh = if (only == null) emptyList() else f.fresh.filter { it.url != only }) })

    /** Checks run in the background about four times a day, when the phone is online. */
    fun plan() {
        val jobs = Hub.app.getSystemService(JobScheduler::class.java)
        if (all.isEmpty()) { jobs.cancel(JOB); return }
        if (jobs.getPendingJob(JOB)?.isRequireBatteryNotLow != true) jobs.schedule(JobInfo.Builder(JOB, ComponentName(Hub.app, FollowJob::class.java)).setRequiresBatteryNotLow(true).setPeriodic(6 * 3600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    /** Asks every source for its list. Returns what is new, or null when no source answered. New items go into the download queue when the user chose so. */
    suspend fun check(): List<Pair<Follow, List<Pipes.Entry>>>? {
        if (busy) return emptyList()
        busy = true
        var answers = 0
        val out = mutableListOf<Pair<Follow, List<Pipes.Entry>>>()
        try {
            for (f in all) {
                val items = withContext(Dispatchers.IO) {
                    try { if (f.kind == "RSS") feed(fetch(f.url), f.image, f.title) else Pipes.open(Pipes.Entry(f.title, f.url, f.kind, "", "")).items }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { null } catch (e: LinkageError) { null }
                }
                // An empty answer is an error of the source. Remembering it would make every old item look new.
                if (items.isNullOrEmpty()) continue
                answers++
                // The user may have stopped following in the meantime.
                val now = find(f.url) ?: continue
                val new = news(f.kind, items, now.seen).map { Pipes.Entry(it.title, it.url, it.kind, it.author.ifBlank { f.title }, it.image.ifBlank { f.image }, it.seconds) }
                val marks = marks(items)
                change(f.url) { it.copy(seen = if (f.kind == "RSS") marks.toSet() else (marks + it.seen).take(400).toSet(), fresh = (new + it.fresh).distinctBy { e -> e.url }.take(30)) }
                if (new.isEmpty()) continue
                out += now to new
                if (now.save == -2) Downloads.addAll(new.take(30), wishes[Hub.defaultFormat], "", quick = true)
                else if (now.save >= 0) Downloads.addAll(new.take(30), wishes.getOrElse(now.save) { wishes[0] }, "")
                delay(400)
            }
            if (answers > 0) Hub.prefs.edit().putLong("followed", System.currentTimeMillis()).apply()
        } finally { busy = false }
        return if (answers > 0 || all.isEmpty()) out else null
    }
    /** When the app opens after a longer pause. */
    fun refresh() {
        plan()
        if (all.isNotEmpty() && System.currentTimeMillis() - Hub.prefs.getLong("followed", 0) > 2 * 3600_000L) Hub.scope.launch { check() }
    }
}

class FollowJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var link: ServiceConnection? = null

    override fun onStartJob(params: JobParameters): Boolean {
        Hub.start(this)
        scope.launch {
            try {
                withTimeoutOrNull(20_000) { while (!Hub.loaded) delay(100) } ?: return@launch
                tell(Follows.check().orEmpty())
                // Android does not let a hidden app start a download service, but a running job may use it.
                if (Downloads.next() != null && DownloadService.online(this@FollowJob)) save()
            } finally { release(); jobFinished(params, false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { scope.coroutineContext.cancelChildren(); release(); return false }
    override fun onDestroy() { scope.cancel(); release(); super.onDestroy() }
    private fun release() { link?.let { runCatching { unbindService(it) } }; link = null }

    private suspend fun save() {
        val worker = CompletableDeferred<Job?>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { worker.complete((binder as? DownloadService.Handle)?.job) }
            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        link = c
        if (bindService(Intent(this, DownloadService::class.java), c, Context.BIND_AUTO_CREATE)) withTimeoutOrNull(10_000) { worker.await() }?.join()
    }

    private fun tell(found: List<Pair<Follow, List<Pipes.Entry>>>) {
        val items = found.flatMap { (f, new) -> new.map { f.title to it.title } }
        if (items.isEmpty()) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("news", text("Novo od onih koje pratiš"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(this, 2, Intent(this, Main::class.java).setAction(NEWS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(this, "news").setSmallIcon(R.drawable.ic_download).setContentIntent(open).setAutoCancel(true)
        if (items.size == 1) b.setContentTitle(items[0].first).setContentText(items[0].second)
        else {
            val style = NotificationCompat.InboxStyle()
            items.take(6).forEach { (who, what) -> style.addLine("$who: $what") }
            b.setContentTitle(text("Novo: ") + items.size).setContentText(found.joinToString(", ") { it.first.title }).setStyle(style)
        }
        manager.notify(998, b.build())
    }
    companion object { const val NEWS = "rs.mediacore.NEWS" }
}

/** New items from everything the user follows. */
@Composable fun Main.News() {
    val fresh = Follows.all.flatMap { it.fresh }.distinctBy { it.url }
    if (fresh.isEmpty()) return
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Title("Novo od onih koje pratiš", Modifier.weight(1f))
            TextButton({ Follows.clear() }) { Text(text("Skloni"), color = muted) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(fresh, key = { it.url }) { e ->
                Column(Modifier.width(236.dp).clickable {
                    if (e.kind == "Podcast") { remember(e); start(Track(e.url, e.title, e.kind)) } else playOnline(e, false)
                    Follows.clear(e.url)
                }) {
                    Remote(e.image, e.title, Modifier.size(236.dp, 132.dp), 480, 14.dp)
                    Text(e.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(e.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
        }
    }
}

@Composable fun Main.FollowSheet(view: Finder.View, close: () -> Unit) = Sheet(close, view.title) {
    val f = Follows.find(view.url)
    Line(if (f == null) Icons.BellEmpty else Icons.Bell, "Prati", "Obaveštenje kad izađe nešto novo", trailing = { Switch(f != null, null) }) {
        if (f == null) { askNotifications(); Follows.add(view) } else Follows.remove(view.url)
    }
    if (f != null) {
        Hint("Kad izađe nešto novo", Modifier.padding(20.dp, 8.dp))
        Chips {
            Chip("Samo obavesti", f.save == -1) { Follows.change(f.url) { it.copy(save = -1) } }
            if (f.kind == "RSS") Chip("Preuzmi", f.save >= 0) { Follows.change(f.url) { it.copy(save = 0) } }
            else {
                Chip(label("Podrazumevano", "Default") + " · " + wishes[Hub.defaultFormat].label, f.save == -2) { Follows.change(f.url) { it.copy(save = -2) } }
                offered(view.items).forEach { w -> val i = wishes.indexOf(w); Chip(w.label, f.save == i) { Follows.change(f.url) { it.copy(save = i) } } }
            }
        }
        Hint("Provera je nekoliko puta dnevno. Vreme bira Android, da bi štedeo bateriju.", Modifier.padding(20.dp, 10.dp))
    }
}

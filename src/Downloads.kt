package rs.mediacore.alpha

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.Network
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import android.os.*
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateListOf
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

enum class Stage { QUEUED, WAITING, RUNNING, JOINING, PAUSED, FAILED, DONE }

data class Download(
    val id: Long, val source: String, val choice: String, val title: String, val author: String, val image: String,
    val label: String, val video: Boolean, val mp3: Boolean, val created: Long,
    val stage: Stage = Stage.QUEUED, val done: Long = 0, val total: Long = -1, val speed: Long = 0,
    val error: String = "", val uri: String = "", val list: String = "",
) {
    val direct get() = choice.isEmpty()
    val active get() = stage == Stage.QUEUED || stage == Stage.WAITING || stage == Stage.RUNNING || stage == Stage.JOINING
}

/** What to save when the formats of an item are not known yet. */
class Wish(val key: String, val label: String, val video: Boolean = false, val mp3: Boolean = false)

/** The download queue. Changed on the main thread and stored, so it survives a restart. */
object Downloads {
    val jobs = mutableStateListOf<Download>()

    fun restore(rows: List<Catalog.Job>) {
        jobs.clear()
        jobs.addAll(rows.map {
            // A job that was running when the process ended continues from its finished parts.
            val stage = Stage.entries.getOrElse(it.state) { Stage.FAILED }
            Download(it.id, it.source ?: "", it.choice ?: "", it.title ?: "", it.author ?: "", it.image ?: "", it.label ?: "", it.video, it.mp3, it.created,
                if (stage == Stage.RUNNING || stage == Stage.JOINING || stage == Stage.WAITING) Stage.QUEUED else stage, it.done, it.total, 0, it.error ?: "", it.uri ?: "", it.list ?: "")
        })
    }

    /** @param choice null to save the file at [source] itself */
    fun add(source: String, title: String, author: String, image: String, choice: Pipes.Choice?, mp3: Boolean = false, video: Boolean = choice?.video == true) {
        val key = choice?.key() ?: ""
        val same = jobs.find { it.source == source && it.choice == key && it.mp3 == mp3 }
        if (same != null && same.stage != Stage.FAILED) {
            Hub.say(if (same.stage == Stage.DONE) "Već je preuzeto" else "Već je u redu za preuzimanje")
            return
        }
        val label = when { mp3 -> "MP3 192 kbps"; choice != null -> choice.label; else -> "Fajl" }
        val name = title.ifBlank { "Snimak" }.trim()
        val now = System.currentTimeMillis()
        Hub.scope.launch {
            if (same != null) drop(same)
            val id = withContext(Hub.disk) { runCatching { Catalog.get(Hub.app).entries().put(Download(0, source, key, name, author, image, label, video, mp3, now).row()) }.getOrNull() }
            if (id == null) { Hub.say("Upis nije uspeo. Proveri slobodan prostor."); return@launch }
            jobs.add(Download(id, source, key, name, author, image, label, video, mp3, now))
            DownloadService.start(Hub.app)
        }
    }

    /** A finished or waiting download of the same item, whatever its format. */
    fun saved(source: String, video: Boolean) = jobs.find { it.source == source && it.video == video && it.stage != Stage.FAILED }

    private val pending = mutableSetOf<Pair<String, Boolean>>()

    /**
     * Adds many items at once. Their formats are looked up later, one by one, from the [wish].
     * @param list library playlist for the finished files, or empty
     */
    fun addAll(items: List<Pipes.Entry>, wish: Wish, list: String, quick: Boolean = false): Int {
        val now = System.currentTimeMillis()
        val sources = items.mapTo(HashSet()) { it.url }
        // A podcast episode is a ready file, also when it is chosen together with videos.
        val file = Wish("", "Fajl")
        val fresh = items.distinctBy { it.url }.map { it to if (it.kind == "Podcast") file else if (quick) preference(it, wish) else wish }
            .filter { (e, w) -> jobs.none { it.source == e.url && it.video == w.video && it.stage != Stage.FAILED &&
                (it.stage != Stage.DONE || quick && sameFormat(it, w)) } && pending.add(e.url to w.video) }
            .map { (e, w) -> Download(0, e.url, w.key, e.title.ifBlank { "Snimak" }.trim(), e.author, e.image, w.label, w.video, w.mp3, now, list = list) }
        if (fresh.isEmpty()) return 0
        Hub.scope.launch {
            jobs.filter { j -> j.stage == Stage.FAILED && j.source in sources && fresh.any { it.source == j.source && it.video == j.video } }.forEach { drop(it) }
            val ids = withContext(Hub.disk) {
                runCatching { Catalog.get(Hub.app).let { db -> db.runInTransaction(java.util.concurrent.Callable { fresh.map { db.entries().put(it.row()) } }) } }.getOrNull()
            }
            fresh.forEach { pending.remove(it.source to it.video) }
            if (ids == null) { Hub.say("Upis nije uspeo. Proveri slobodan prostor."); return@launch }
            jobs.addAll(fresh.mapIndexed { i, d -> d.copy(id = ids[i]) })
            DownloadService.start(Hub.app)
        }
        return fresh.size
    }
    fun pauseAll(only: (Download) -> Boolean = { it.active }) = jobs.filter(only).forEach { pause(it.id) }
    fun resumeAll() {
        jobs.filter { it.stage == Stage.PAUSED || it.stage == Stage.FAILED }.forEach { j -> change(j.id) { it.copy(stage = Stage.QUEUED, error = "") } }
        DownloadService.start(Hub.app)
    }
    fun cancelAll() = jobs.filter { it.stage != Stage.DONE }.forEach { drop(it) }

    /** Also called from worker threads, so it reads a fixed copy. Going through the live list would fail when it changes. */
    fun find(id: Long) = jobs.toList().find { it.id == id }
    fun next() = jobs.firstOrNull { it.stage == Stage.QUEUED || it.stage == Stage.WAITING }

    fun change(id: Long, store: Boolean = true, edit: (Download) -> Download) {
        val i = jobs.indexOfFirst { it.id == id }
        if (i < 0) return
        val next = edit(jobs[i])
        jobs[i] = next
        if (store) Hub.write { put(next.row()) }
    }
    fun pause(id: Long) = change(id) { if (it.active) it.copy(stage = Stage.PAUSED, speed = 0) else it }
    fun resume(id: Long) {
        change(id) { if (it.stage == Stage.PAUSED || it.stage == Stage.FAILED) it.copy(stage = Stage.QUEUED, error = "") else it }
        DownloadService.start(Hub.app)
    }
    fun cancel(id: Long) { find(id)?.let { drop(it) } }
    private fun drop(job: Download) {
        jobs.removeAll { it.id == job.id }
        Hub.write { remove(job.id) }
        // The worker clears its own files when it notices that the job is gone.
        if (job.stage != Stage.RUNNING && job.stage != Stage.JOINING) Hub.scope.launch(Dispatchers.IO) { DownloadService.clear(Hub.app, job.id) }
    }
    fun forget(uris: Set<String>) { jobs.filter { it.uri in uris }.forEach { drop(it) } }
    fun kick() { if (next() != null) DownloadService.start(Hub.app) }

    private fun Download.row() = Catalog.Job().also {
        it.id = id; it.source = source; it.choice = choice; it.title = title; it.author = author; it.image = image; it.label = label
        it.error = error; it.uri = uri; it.video = video; it.mp3 = mp3; it.state = stage.ordinal; it.done = done; it.total = total; it.created = created; it.list = list
    }
}

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private var shown = 0L

    /** Lets [FollowJob] use the queue in the background, where Android does not allow a visible service to start. */
    inner class Handle : Binder() { val job get() = worker }
    override fun onBind(intent: Intent?): IBinder { Hub.start(this); begin(); return Handle() }
    private fun begin() { if (worker?.isActive != true) worker = scope.launch { work() } }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Hub.start(this)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try { ServiceCompat.startForeground(this, NOTE, notification(front()), type) } catch (e: IllegalStateException) { stopSelf(); return START_NOT_STICKY }
        val id = intent?.getLongExtra("id", -1) ?: -1
        when (intent?.action) { "pause" -> Downloads.pause(id); "cancel" -> Downloads.cancel(id) }
        begin()
        return START_NOT_STICKY
    }

    /** Android 15 limits this kind of service to 6 hours a day. The rest continues when the app is opened. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        requeue()
        worker?.cancel()
        stopSelf()
    }
    private fun requeue() = Downloads.jobs.filter { it.stage == Stage.RUNNING || it.stage == Stage.JOINING }.forEach { j -> Downloads.change(j.id) { it.copy(stage = Stage.QUEUED, speed = 0) } }
    override fun onDestroy() { requeue(); scope.cancel(); getSystemService(NotificationManager::class.java).cancel(NOTE); super.onDestroy() }

    private lateinit var power: PowerManager.WakeLock

    private suspend fun work() {
        while (!Hub.loaded) { if (Hub.failed) { finish(); return }; delay(100) }
        power = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaCore:download").apply { setReferenceCounted(false) }

        // Two at a time: one can convert or join while the other downloads.
        try { coroutineScope { repeat(2) { launch { serve() } } } } finally { rest() }
        // A job added while the last one was finishing would otherwise wait for the next start.
        if (Downloads.next()?.stage == Stage.QUEUED) work() else { summary(); finish() }
    }
    private fun rest() { if (power.isHeld) power.release() }

    // React to connectivity, queue cancellation and Wi-Fi preference changes without polling.
    private suspend fun awaitNetwork() = coroutineScope {
        val net = getSystemService(ConnectivityManager::class.java)
        val signal = MutableStateFlow(0)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { signal.value++ }
            override fun onLost(network: Network) { signal.value++ }
        }
        val registered = runCatching { net.registerDefaultNetworkCallback(callback) }.isSuccess
        val observer = launch {
            snapshotFlow { Hub.wifi to (waiting() != null) }.collect { signal.value++ }
        }
        try {
            if (registered) signal.first { online() || waiting() == null }
            else while (!online() && waiting() != null) delay(30_000L)
        } finally {
            observer.cancel()
            if (registered) runCatching { net.unregisterNetworkCallback(callback) }
        }
    }
    private suspend fun serve() {
        while (true) {
            val job = waiting() ?: return
            if (!online()) {
                if (Downloads.jobs.none { it.stage == Stage.RUNNING || it.stage == Stage.JOINING }) rest()
                if (job.stage != Stage.WAITING) Downloads.change(job.id) { it.copy(stage = Stage.WAITING) }
                show(true)
                // Give up after 15 minutes. The queue continues when the app is opened again.
                withTimeoutOrNull(15 * 60_000L) { awaitNetwork(); true } ?: return
                continue
            }
            if (!power.isHeld) power.acquire(6 * 3600_000L)
            busy.add(job.id)
            try { run(job) } finally { busy.remove(job.id); if (busy.isEmpty()) rest() }
        }
    }
    /** Jobs still winding down after a pause. A quick resume must not start a second worker on the same files. */
    private val busy = HashSet<Long>()
    private fun waiting() = Downloads.jobs.firstOrNull { (it.stage == Stage.QUEUED || it.stage == Stage.WAITING) && it.id !in busy }
    private fun finish() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); getSystemService(NotificationManager::class.java).cancel(NOTE); stopSelf() }
    private fun online() = online(this)

    private suspend fun run(job: Download) {
        val id = job.id
        Downloads.change(id) { it.copy(stage = Stage.RUNNING, error = "") }
        show(true)
        val stopped = { Downloads.find(id)?.stage.let { it != Stage.RUNNING && it != Stage.JOINING } }
        val result = runCatching { withContext(Dispatchers.IO) { Task(this@DownloadService, job, { !isActive || stopped() }, { report(id, it) }, { pin(id, it) }).run() } }
        val now = Downloads.find(id)
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        when {
            now == null -> withContext(Dispatchers.IO) { clear(this@DownloadService, id); result.getOrNull()?.let { discard(it.uri) } }
            result.isSuccess -> {
                val saved = result.getOrThrow()
                val uri = saved.uri.toString()
                Hub.add(listOf(Track(uri, job.title, if (job.video) "Video offline" else "Preuzeto")))
                Hub.update(uri) { it.copy(artist = job.author, image = saved.image, scanned = true) }
                Downloads.change(id) { it.copy(stage = Stage.DONE, uri = uri, speed = 0, done = saved.size, total = saved.size) }
                withContext(Dispatchers.IO) { clear(this@DownloadService, id) }
                if (job.video && !job.direct) Subs.attach(uri, job.source)
                if (job.list.isNotEmpty()) Hub.collect(job.list, uri, id, Downloads.jobs.filter { it.list == job.list && it.uri.isNotEmpty() }.associate { it.uri to it.id })
                refused = 0
                // A long queue reports once, at the end.
                if (quiet > 0 || Downloads.jobs.count { it.active } > 2) quiet++
                else { Hub.say("Preuzeto: ${job.title}"); complete(1000 + (id % 100000).toInt(), job.title) }
            }
            now.stage == Stage.PAUSED || now.stage == Stage.QUEUED -> Unit
            !online() -> Downloads.change(id) { it.copy(stage = Stage.WAITING, speed = 0) }
            // Android reports a lost network a moment after the connection breaks, and phones switch between
            // Wi-Fi and mobile data. Such a break is not a failure, so wait a little and continue.
            passing(error) && (tries[id] ?: 0) < 4 -> {
                val n = (tries[id] ?: 0) + 1
                tries[id] = n
                if (busy.size == 1) rest()
                delay(2500L * n)
                if (Downloads.find(id)?.stage.let { it == Stage.RUNNING || it == Stage.JOINING }) Downloads.change(id) { it.copy(stage = if (online()) Stage.QUEUED else Stage.WAITING, speed = 0) }
                if (!online()) tries.remove(id)
            }
            else -> {
                tries.remove(id)
                android.util.Log.w("MediaCore", "Download failed", error)
                Downloads.change(id) { it.copy(stage = Stage.FAILED, speed = 0, error = explain(error)) }
                // A source that keeps refusing would refuse the rest as well. Asking again and again only makes it worse.
                val reason = Pipes.reason(error)
                if (reason != "unavailable" && error !is Fetch.Unsupported && error !is NoSpace) refused++
                if (refused >= 3 || reason == "captcha") {
                    refused = 0
                    val host = Uri.parse(job.source).host
                    val rest = Downloads.jobs.count { it.stage == Stage.QUEUED && Uri.parse(it.source).host == host }
                    if (rest > 0) { Downloads.pauseAll { it.stage == Stage.QUEUED && Uri.parse(it.source).host == host }; Hub.say("Izvor trenutno odbija. Ostatak je pauziran, nastavi kasnije.") }
                }
            }
        }
    }
    private val tries = HashMap<Long, Int>()
    /** Failures in a row, and finished items that were not reported yet. */
    private var refused = 0
    private var quiet = 0
    private fun summary() {
        if (quiet == 0) return
        val s = text("Preuzeto stavki: ") + quiet
        quiet = 0
        Hub.say(s)
        complete(999, s)
    }
    /** Remembers the format found for a [Wish], so an interrupted download continues with the same one. */
    private fun pin(id: Long, c: Pipes.Choice) {
        scope.launch { Downloads.change(id) { it.copy(choice = c.key(), label = if (it.mp3 && c.ext != "mp3") it.label else c.label) } }
    }
    private fun passing(e: Throwable?) = e is IOException && e !is Fetch.Expired && e !is Fetch.Unsupported && e !is NoSpace && Pipes.reason(e).isEmpty() && e.message?.contains("ENOSPC") != true
    private fun discard(uri: Uri) { runCatching { if (uri.scheme == "file") File(uri.path!!).delete() else contentResolver.delete(uri, null, null) } }

    private fun explain(e: Throwable?): String = when {
        e is Fetch.Expired -> "Izvor odbija preuzimanje. Pokušaj kasnije ili izaberi drugi kvalitet."
        e is Fetch.Unsupported -> when (e.message) {
            "Protected content" -> "Sadržaj je zaštićen i ne može da se preuzme."
            "Live stream" -> "Prenos uživo ne može da se preuzme."
            else -> "Adresa ne vodi do audio ili video fajla."
        }
        e is NoSpace || e?.message?.contains("ENOSPC") == true -> "Nema dovoljno slobodnog prostora."
        Pipes.reason(e) == "unavailable" -> "Snimak nije dostupan (privatan, uklonjen ili ograničen)."
        Pipes.reason(e) == "captcha" -> "Izvor traži proveru. Pokušaj ponovo kasnije."
        e is IOException -> "Veza je prekinuta. Preuzeti deo je sačuvan."
        else -> "Preuzimanje nije uspelo. Pokušaj ponovo."
    }

    /** Called from worker threads several times a second. */
    private fun report(id: Long, p: Progress) {
        scope.launch {
            val now = Downloads.find(id) ?: return@launch
            if (now.stage != Stage.RUNNING && now.stage != Stage.JOINING) return@launch
            Downloads.change(id, false) { it.copy(stage = if (p.joining) Stage.JOINING else Stage.RUNNING, done = p.done, total = p.total, speed = p.speed) }
            show(false)
        }
    }

    // ---- Notifications ----

    /** The job shown in the notification: one that is moving, otherwise the next in line. */
    private fun front() = Downloads.jobs.let { all -> all.firstOrNull { it.stage == Stage.RUNNING } ?: all.firstOrNull { it.stage == Stage.JOINING } ?: Downloads.next() }
    private fun show(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - shown < 900) return
        shown = now
        getSystemService(NotificationManager::class.java).notify(NOTE, notification(front()))
    }
    private fun channel(): String {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("downloads", text("Preuzimanja"), NotificationManager.IMPORTANCE_LOW))
        return "downloads"
    }
    private fun open() = PendingIntent.getActivity(this, 1, Intent(this, Main::class.java).setAction(OPEN).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun action(name: String, id: Long) = PendingIntent.getService(this, name.hashCode() + id.toInt(), Intent(this, DownloadService::class.java).setAction(name).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(job: Download?): Notification {
        val b = NotificationCompat.Builder(this, channel()).setSmallIcon(R.drawable.ic_download).setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (job == null) return b.setContentTitle(text("Priprema preuzimanja…")).build()
        val more = Downloads.jobs.count { it.active } - 1
        b.setContentTitle(job.title).setContentText(describe(job)).setSubText(if (more > 0) "+$more" else null)
        if (job.total > 1 && (job.stage == Stage.RUNNING || job.stage == Stage.JOINING)) b.setProgress(1000, (job.done * 1000 / job.total).toInt(), false) else if (job.stage != Stage.WAITING) b.setProgress(0, 0, true)
        return b.addAction(0, text("Pauziraj"), action("pause", job.id)).addAction(0, text("Otkaži"), action("cancel", job.id)).build()
    }
    private fun complete(id: Int, title: String) {
        val n = NotificationCompat.Builder(this, channel()).setSmallIcon(R.drawable.ic_download).setContentIntent(open()).setAutoCancel(true)
            .setContentTitle(text("Preuzeto")).setContentText(title).build()
        getSystemService(NotificationManager::class.java).notify(id, n)
    }

    companion object {
        const val OPEN = "rs.mediacore.DOWNLOADS"
        fun online(context: Context): Boolean {
            val net = context.getSystemService(ConnectivityManager::class.java)
            val caps = net.getNetworkCapabilities(net.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && (!Hub.wifi || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        }
        private const val NOTE = 7
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
        }
        fun folder(context: Context) = File(context.filesDir, "downloads").apply { mkdirs() }
        fun clear(context: Context, id: Long) { folder(context).listFiles()?.filter { it.name.startsWith("$id-") }?.forEach { it.deleteRecursively() } }
    }
}

fun describe(job: Download): String = when (job.stage) {
    Stage.QUEUED -> text("U redu")
    Stage.WAITING -> text(if (Hub.wifi) "Čeka Wi-Fi" else "Čeka mrežu")
    Stage.JOINING -> if (job.mp3) text("Pravi MP3…") + (if (job.total > 1) " ${job.done * 100 / job.total}%" else "") else text("Završna obrada…")
    Stage.PAUSED -> text("Pauzirano")
    Stage.FAILED -> text(job.error)
    Stage.DONE -> size(job.total)
    Stage.RUNNING -> if (job.total > 0) "${job.done * 100 / job.total}% • ${size(job.done)} / ${size(job.total)}" + (if (job.speed > 0) " • ${size(job.speed)}/s" else "") else text("Povezivanje…")
}
fun size(bytes: Long) = when {
    bytes < 1 shl 20 -> "${bytes / 1024} KB"
    bytes < 1 shl 30 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}

class Progress(val done: Long, val total: Long, val speed: Long, val joining: Boolean)
class Saved(val uri: Uri, val size: Long, val image: String)
class NoSpace : IOException("No space")

/** One download from address to finished file. Runs on a background thread. */
private class Task(val context: Context, val job: Download, val stopped: () -> Boolean, val report: (Progress) -> Unit, val pin: (Pipes.Choice) -> Unit) {
    private val folder = DownloadService.folder(context)
    private var told = 0L
    private var mark = 0L
    private var markTime = 0L
    private var speed = 0L

    private fun file(name: String) = File(folder, "${job.id}-" + name.replace(Regex("[^A-Za-z0-9.+-]"), "_"))

    fun run(): Saved {
        val (picture, sound, ext) = if (job.direct) direct() else stream()
        report(Progress(1, 1, 0, true))
        val image = cover()
        var result = picture ?: sound!!
        var type = ext
        val out = file("out")
        when {
            job.mp3 && ext != "mp3" -> { transcode(context, Uri.fromFile(result), out, 192, job.title, job.author, image, stopped) { p -> report(Progress(p.toLong(), 100, 0, true)) }; result = out; type = "mp3" }
            picture != null && sound != null -> { Mux.join(picture, sound, out, ext, stopped); result = out }
            // A plain container opens in every player. If the phone cannot rewrite it, keep the original.
            !job.direct && ext != "mp3" -> {
                val target = if (ext == "opus" && Build.VERSION.SDK_INT >= 29) "ogg" else if (ext == "opus") "webm" else ext
                val done = runCatching { if (job.video) Mux.join(result, null, out, target, stopped) else Mux.join(null, result, out, target, stopped) }
                if (stopped()) throw InterruptedIOException()
                if (done.isSuccess) { result = out; type = target } else { out.delete(); if (ext == "opus") type = "webm" }
            }
        }
        if (result.length() == 0L) throw Fetch.Unsupported("Empty")
        val size = result.length()
        return Saved(publish(result, type), size, image?.let { Uri.fromFile(it).toString() } ?: "")
    }

    private fun direct(): Triple<File?, File?, String> {
        val name = Uri.parse(job.source).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        val ext = name.takeIf { it in AUDIO || it in VIDEO } ?: if (job.video) "mp4" else "mp3"
        val target = file("direct")
        Fetch().run(job.source, false, target, control { d, t -> tell(d, t) })
        return if (job.video) Triple(target, null, ext) else Triple(null, target, ext)
    }

    private fun stream(): Triple<File?, File?, String> {
        var last: IOException? = null
        var wish = job.choice
        // A refused address is replaced by a fresh one, and finished parts are kept. If the source
        // keeps refusing, use the adaptive playlist that it offers for the same item.
        for (attempt in 0 until 5) {
            if (stopped()) throw InterruptedIOException()
            if (attempt > 0) Thread.sleep(800L * attempt)
            val media = Pipes.media(job.source)
            val fetch = Fetch()
            val control = control { _, _ -> }
            var choice = Pipes.again(media.save, wish)
            if (wish.startsWith("auto:")) choice?.let { wish = it.key(); pin(it) }
            if (attempt >= 3 || choice == null) media.play.firstOrNull { it.hls && it.video }?.let { choice = fetch.adaptive(it.url, if (wish == "auto:opus" || wish == "auto:m4a") "a" else wish.removePrefix("auto:"), control) ?: choice }
            val pick = choice ?: throw Fetch.Unsupported(if (media.save.isEmpty()) "Live stream" else "No stream")
            try {
                var base = 0L
                val sound = pick.sound?.let { s ->
                    file("sound-${s.key()}").also { f -> if (!ready(f)) { fetch.run(s.url, s.hls, f, control { _, _ -> tell(0, -1) }); finish(f) }; base = f.length() }
                }
                val main = file("main-${pick.key()}")
                if (!ready(main)) { fetch.run(pick.url, pick.hls, main, control { d, t -> tell(base + d, if (t > 0) base + t else -1) }); finish(main) }
                return if (pick.video) Triple(main, sound, pick.ext) else Triple(null, main, pick.ext)
            } catch (e: Fetch.Expired) { last = e }
        }
        throw last!!
    }
    private fun ready(f: File) = File(f.path + ".ok").exists() && f.length() > 0
    private fun finish(f: File) { File(f.path + ".ok").createNewFile() }

    private fun control(progress: (Long, Long) -> Unit) = object : Fetch.Control {
        override fun cancelled() = stopped()
        override fun progress(done: Long, total: Long) {
            if (total > 0 && folder.usableSpace < (total - done) + total / 4 + 20_000_000) throw NoSpaceError()
            progress(done, total)
        }
    }
    private fun tell(done: Long, total: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - told < 600) return
        told = now
        if (markTime == 0L || done < mark) { mark = done; markTime = now }
        else if (now - markTime > 1500) { speed = (done - mark) * 1000 / (now - markTime); mark = done; markTime = now }
        report(Progress(done, total, speed, false))
    }

    private fun cover(): File? {
        if (!job.image.startsWith("https://")) return null
        val target = File(File(context.filesDir, "covers").apply { mkdirs() }, "${job.id}.jpg")
        return runCatching {
            val bitmap = Images.load(job.image, 720) ?: return null
            target.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            target
        }.getOrNull()
    }

    /** Saves to the shared Music or Movies folder, so the file is visible to other apps and survives an uninstall. */
    private fun publish(file: File, ext: String): Uri {
        val name = job.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(100).ifBlank { "MediaCore" }
        if (Build.VERSION.SDK_INT >= 29) runCatching { return shared(file, name, ext) }.onFailure { if (stopped()) throw it }
        val target = File(context.getExternalFilesDir(if (job.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC) ?: context.filesDir, "$name-${job.id}.$ext")
        file.copyTo(target, true)
        return Uri.fromFile(target)
    }
    @androidx.annotation.RequiresApi(29)
    private fun shared(file: File, name: String, ext: String): Uri {
        val resolver = context.contentResolver
        val collection = if (job.video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, (if (job.video) VIDEO else AUDIO)[ext] ?: throw IOException("Type"))
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (job.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC) + "/MediaCore")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("MediaStore")
        try {
            resolver.openOutputStream(uri, "w")!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
    }

    private companion object {
        val AUDIO = mapOf("mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg", "flac" to "audio/flac", "wav" to "audio/x-wav", "opus" to "audio/ogg")
        val VIDEO = mapOf("mp4" to "video/mp4", "webm" to "video/webm", "mkv" to "video/x-matroska")
    }
}
/** Thrown through [Fetch.Control], which cannot declare checked exceptions. */
private class NoSpaceError : RuntimeException("ENOSPC", NoSpace())

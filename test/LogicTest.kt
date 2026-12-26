package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private val songs = listOf(Track("content://a/1", "Đorđe - Pesma.mp3", "Muzika"), Track("content://a/2", "Čaša vina.mp3", "Muzika"), Track("content://a/3", "Film.mp4", "Video"), Track("https://r.example/x", "Radio", "Radio"))
    private val info = mapOf("content://a/1" to Tags(artist = "Đorđe", plays = 3, played = 20), "content://a/2" to Tags(artist = "Šaban", plays = 1, played = 30))

    @Test fun searchIgnoresAccentsAndOrder() {
        assertEquals(listOf(songs[0]), matching(songs, info, "pesma djordje"))
        assertEquals(listOf(songs[1]), matching(songs, info, "  saban CASA "))
        assertEquals(songs, matching(songs, info, " "))
        assertTrue(matching(songs, info, "nema").isEmpty())
    }
    @Test fun smartLists() {
        assertEquals(listOf(songs[1], songs[0]), smart("Istorija", songs, info, emptySet()))
        assertEquals(listOf(songs[0], songs[1]), smart("Najslušanije", songs, info, emptySet()))
        assertEquals("no video or radio in the mix", 2, smart("Za tebe", songs, info, emptySet()).size)
        val twins = songs + Track("content://b/9", "ČAŠA VINA.flac", "Muzika")
        assertEquals("another artist is not a duplicate", 0, smart("Duplikati", twins, info, emptySet()).size)
        assertEquals(2, smart("Duplikati", twins, info + ("content://b/9" to Tags(artist = "Šaban")), emptySet()).size)
    }
    @Test fun playlistFile() {
        val text = "\uFEFF#EXTM3U\n#EXTINF:12,Ime\nhttps://r.example/new\nC:\\Muzika\\Čaša vina.mp3\nMusic/Film.mp4\nmissing.mp3\nhttps://youtu.be/aqz-KE-bpKQ\nhttps://r.example/new\n"
        val (fresh, all) = parseM3u(text.lineSequence(), songs)
        assertEquals(listOf(Track("https://r.example/new", "Ime", "Radio"), Track("https://youtu.be/aqz-KE-bpKQ", "https://youtu.be/aqz-KE-bpKQ", "Internet")), fresh)
        assertEquals(listOf("https://r.example/new", "content://a/2", "content://a/3", "https://youtu.be/aqz-KE-bpKQ"), all)
    }
    @Test fun backupLargerThanOldLimit() {
        val tracks = (1..31_000).joinToString(",") { "[\"https://e.example/$it\",\"T$it\",\"Radio\"]" }
        val text = """{"format":1,"tracks":[$tracks,["content://gone/1","G","Muzika"]],"favorites":["https://e.example/1"],"prefs":{"active":"A","list:A":"[\"https://e.example/2\"]","bookmarks":"[[\"N\",\"https://y.example\",\"Kanal\",\"\",\"\"],[\"X\",\"file:///x\",\"Kanal\",\"\",\"\"]]"}}"""
        val r = readBackup(text) { false }
        assertEquals(31_000, r.tracks.size); assertEquals(1, r.skipped); assertEquals(1, r.pins.size)
        assertEquals(listOf("https://e.example/2"), r.lists["A"])
        assertTrue(runCatching { readBackup("""{"format":9}""") { true } }.isFailure)
    }
    @Test fun timedLyrics() {
        assertEquals(listOf(1500L to "a", 61000L to "b", 62000L to "a"), lrc("[ar:X]\n[00:01.50][01:02]a\n[01:01.00]b"))
        assertEquals(listOf(-1L to "obican", -1L to "tekst"), lrc("obican\ntekst"))
        assertTrue(lrc("").isEmpty())
    }
    @Test fun durationsAndSizes() {
        assertEquals(3723L, seconds("1:02:03")); assertEquals(75L, seconds("75")); assertEquals(-1L, seconds("x"))
        assertEquals("1:02:03", clock(3_723_000)); assertEquals("0:07", clock(7_900))
        assertEquals("512 KB", size(524_288))
    }
    @Test fun sharedLink() {
        assertEquals("https://youtu.be/aqz-KE-bpKQ", link("Pogledaj (https://youtu.be/aqz-KE-bpKQ)."))
        assertNull(link("http://example.org"))
    }
    @Test fun mp3Header() {
        val h = id3("Čaša", "", null)
        assertEquals("ID3", String(h, 0, 3)); assertEquals(h.size - 10, h[8] * 128 + h[9])
        assertEquals("Čaša", String(h, 23, 8, Charsets.UTF_16LE)); assertEquals(0, id3("", "", null).size)
    }
    @Test fun queueIsReadWhileItChanges() {
        Downloads.jobs.clear()
        repeat(50) { Downloads.jobs.add(Download(it.toLong(), "s", "", "t", "", "", "", false, false, 0)) }
        val failed = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val reader = Thread { try { repeat(100_000) { assertNotNull(Downloads.find(49)) } } catch (e: Throwable) { failed.set(e) } }
        reader.start()
        var i = 0
        while (reader.isAlive) { Downloads.jobs.removeAt(0); Downloads.jobs.add(0, Download(i++.toLong() + 100, "s", "", "t", "", "", "", false, false, 0)) }
        Downloads.jobs.clear()
        assertNull(failed.get())
    }
    @Test fun listOrderAndSelection() {
        val order = mapOf("a" to 1L, "c" to 3L)
        assertEquals(listOf("x", "a", "b", "c"), placed(listOf("x", "a", "c"), "b", 2, order))
        assertEquals(listOf("x", "a", "c", "d"), placed(listOf("x", "a", "c"), "d", 4, order))
        val urls = listOf("1", "2", "3")
        assertEquals(listOf("1", "3"), ticked(urls, setOf("2"), emptySet()))
        assertEquals("saved item can be chosen again", listOf("2", "3"), ticked(urls, setOf("2"), setOf("1", "2")))
    }
    @Test fun placeInLongItems() {
        val hour = 3_600_000L
        assertEquals(hour / 2, resumeAt(hour / 2, hour))
        assertEquals("a song starts over", 0, resumeAt(100_000, 240_000))
        assertEquals(0, resumeAt(10_000, hour)); assertEquals(0, resumeAt(hour - 70_000, hour)); assertEquals(0, resumeAt(5000, 0))
    }
    @Test fun newRelease() {
        fun json(tag: String, vararg files: String) = """{"tag_name":"$tag","html_url":"https://github.com/o/r/releases/tag/$tag","assets":[${files.joinToString { """{"browser_download_url":"$it"}""" }}]}"""
        val apk = "https://github.com/o/r/releases/download/v1.10.0/MediaCore-1.10.0.apk"
        assertEquals(apk, newer(json("v1.10.0", "$apk.sha256", apk), "1.9.5")!!.file)
        assertNull(newer(json("v1.10.0", apk), "1.10.0")); assertNull(newer(json("v1.2.0", apk), "1.10.0"))
        assertNull("test build", newer(json("v2.0.0", "https://github.com/o/r/x-test.apk"), "1.0.0"))
        assertNull("foreign address", newer(json("v2.0.0", "https://example.org/x.apk"), "1.0.0")); assertNull(newer("x", "1.0.0"))
    }
    /** Contacts GitHub: ./gradlew testDebugUnitTest -Plive */
    @Test fun releaseDownload() {
        org.junit.Assume.assumeTrue(java.lang.Boolean.getBoolean("live"))
        val out = java.io.ByteArrayOutputStream(); var last = 0
        grab("https://github.com/JunkFood02/Seal/releases/download/v1.13.1/Seal-1.13.1-armeabi-v7a-release.apk", out) { last = it }
        assertEquals("PK", String(out.toByteArray(), 0, 2)); assertEquals(100, last)
        assertThrows(java.io.IOException::class.java) { grab("https://example.org/x.apk", out) {} }
    }
    private fun tone(loudness: Loudness, rate: Int, seconds: Int, size: Double, channels: Int, only: Int = -1) {
        for (i in 0 until rate * seconds) { val v = size * kotlin.math.sin(2 * Math.PI * 997 * i / rate); for (c in 0 until channels) loudness.add(c, if (only < 0 || only == c) v else 0.0) }
    }
    @Test fun loudnessFollowsTheStandard() {
        // BS.1770: a full-scale 997 Hz tone in one channel reads -3.01 LUFS.
        for (rate in listOf(44100, 48000)) { val l = Loudness(rate, 2); tone(l, rate, 5, 1.0, 2, 0); assertEquals(-3.01f, l.level, .1f) }
        val l = Loudness(48000, 2); tone(l, 48000, 10, .1, 2); val loud = l.level
        tone(l, 48000, 10, .0005, 2)
        assertEquals("silence between songs does not count", loud, l.level, .1f)
    }
    private fun play(leveler: Leveler, seconds: Int, size: Double): Double {
        var peak = 0.0; var n = 0
        repeat(seconds * 10) {
            val b = java.nio.ByteBuffer.allocateDirect(4800 * 4).order(java.nio.ByteOrder.nativeOrder())
            repeat(4800) { val v = (32767 * size * kotlin.math.sin(2 * Math.PI * 997 * n++ / 48000)).toInt().toShort(); b.putShort(v); b.putShort(v) }
            b.flip(); leveler.queueInput(b); assertEquals(0, b.remaining())
            val out = leveler.output; assertEquals(4800 * 4, out.remaining()); peak = 0.0
            while (out.hasRemaining()) peak = maxOf(peak, kotlin.math.abs(out.short / 32768.0))
        }
        return peak
    }
    @Test fun loudAndQuietSongsMeet() {
        fun leveler(known: Float) = Leveler().apply { configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48000, 2, 2)); begin(known); flush() }
        Leveler.on = true
        val target = Math.pow(10.0, -16 / 20.0)
        assertEquals("loud song is lowered while it is measured", target, play(leveler(0f), 15, .5), .01)
        assertEquals("quiet song is raised by 6 dB at most", .02 * 1.995, play(leveler(0f), 25, .02), .001)
        val again = leveler(-6f); assertEquals("known song is right at once", target, play(again, 1, .5), .005)
        assertEquals(0f, again.measured(30f)); play(again, 30, .5); assertEquals(-6f, again.measured(30f), .2f)
        Leveler.on = false
        assertEquals(.9, play(leveler(0f), 3, .9), .001)
        Leveler.on = true
    }
}

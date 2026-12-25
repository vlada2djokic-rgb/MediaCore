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
}

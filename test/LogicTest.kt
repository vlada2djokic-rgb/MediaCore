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
    @Test fun televisionLinkMustPointToTheHomeNetwork() {
        val key = "abcdefghijklmnopqrstuvwx"
        val b = tvLink("mediacore://tv?host=192.168.1.20&port=8765&key=$key")!!
        assertEquals(listOf("192.168.1.20", 8765, key), listOf(b.host, b.port, b.key))
        for (bad in listOf("host=8.8.8.8&port=1&key=$key", "host=tv.example.com&port=1&key=$key", "host=192.168.1.2&port=0&key=$key", "host=192.168.1.2&port=80&key=kratak", "host=192.168.1.2&port=80", "host=192.168.1.999&port=80&key=$key")) assertNull(bad, tvLink("mediacore://tv?$bad"))
        assertNull(tvLink("https://tv?host=192.168.1.20&port=8765&key=$key"))
    }
    @Test fun televisionAnswerIsAcceptedOnlyWithItsSignature() {
        val key = "abcdefghijklmnopqrstuvwx"
        // The same value is computed by the television and by its page for a browser.
        assertEquals("68eb97c8f1ea58d68a8aae99db525f62fd04de34ffedcc921e4ad3942f94ae4c", tvSign(key, "answer", "s", "5", "čć"))
        fun answer(real: Boolean): Result<org.json.JSONObject> {
            val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
            val t = Thread {
                runCatching {
                    repeat(2) {
                        server.accept().use { c ->
                            val r = c.getInputStream().bufferedReader()
                            val head = generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                            fun field(n: String) = head.first { it.startsWith("$n: ") }.substringAfter(": ")
                            val out = if (head[0].startsWith("GET")) """{"session":"s","name":"Dnevna soba","id":"x"}""" else {
                                val body = CharArray(field("Content-Length").toInt()).also { r.read(it) }.concatToString()
                                assertEquals(tvSign(key, "s", field("X-Client"), field("X-Count"), body), field("X-Sign"))
                                """{"title":"Čudo"}"""
                            }
                            val sign = if (head[0].startsWith("GET")) "" else "X-Sign: ${tvSign(if (real) key else "drugi", "answer", "s", field("X-Client"), field("X-Count"), out)}\r\n"
                            c.getOutputStream().write("HTTP/1.1 200 OK\r\n$sign\r\n$out".toByteArray())
                        }
                    }
                }
            }.apply { start() }
            return runCatching { TvClient("127.0.0.1", server.localPort, key).send(org.json.JSONObject().put("do", "state")) }.also { server.close(); t.join(2000) }
        }
        assertEquals("Čudo", answer(true).getOrThrow().getString("title"))
        assertTrue(answer(false).exceptionOrNull() is TvClient.Stranger)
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
    @Test fun severalItems() {
        val all = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "d"), between(all, "b", "d")); assertEquals(listOf("a", "b"), between(all, "b", "a")); assertEquals(listOf("c"), between(all, "gone", "c"))
        val removed = all.withIndex().filter { it.value != "b" }
        assertEquals("undo restores the order", all, putBack(listOf("b"), removed))
        assertEquals("added in the meantime", listOf("a", "b", "c", "d", "x"), putBack(listOf("b", "x"), removed))
        assertEquals(listOf("https://a.rs/1", "https://b.rs/2"), links("https://a.rs/1\n https://b.rs/2, https://a.rs/1"))
    }
    private fun entry(url: String, title: String = url, author: String = "", seconds: Long = -1) = Pipes.Entry(title, url, "Snimak", author, "", seconds)
    @Test fun newItemsOnly() {
        val old = listOf("c", "b", "a").map { entry("https://y.rs/$it") }
        val seen = marks(old).toSet()
        assertEquals(listOf("https://y.rs/d"), news("Kanal", listOf(entry("https://y.rs/d")) + old, seen).map { it.url })
        assertEquals("an old item after a deletion is not news", 0, news("Kanal", old.drop(1) + entry("https://y.rs/0"), seen).size)
        assertEquals("a podcast can list the oldest first", 1, news("RSS", old + entry("https://y.rs/z"), seen).size)
        val pods = listOf(entry("https://p.rs/1.mp3?t=1"), entry("https://p.rs/2.mp3?t=1"))
        assertEquals(0, news("RSS", listOf(entry("https://p.rs/1.mp3?t=9"), entry("https://p.rs/2.mp3?t=9")), marks(pods).toSet()).size)
        assertEquals("the address differs only after ?", 1, news("RSS", listOf(entry("https://p.rs/e?id=1"), entry("https://p.rs/e?id=2"), entry("https://p.rs/e?id=3")), marks(listOf(entry("https://p.rs/e?id=1"), entry("https://p.rs/e?id=2"))).toSet()).size)
    }
    @Test fun followedFeedChangesItsMarks() {
        val one = listOf(entry("https://p.rs/e?id=1")); val two = listOf(entry("https://p.rs/e?id=2")) + one
        assertEquals("old items never come back as new", 0, news("RSS", one, marks(two).toSet()).size)
        assertTrue(news("RSS", two, marks(one).toSet()).none { it.url.endsWith("id=1") })
    }
    @Test fun lyricsForTheSameRecording() {
        assertEquals("Yellow" to "Coldplay", songName("Coldplay - Yellow (Official Video)", "Coldplay"))
        assertEquals("Song" to "Band", songName("Song [Lyrics] feat. X", "Band - Topic")); assertEquals("Čaša vina" to "Šaban", songName("Čaša vina.mp3", "Šaban"))
        val found = org.json.JSONArray("""[{"duration":300,"syncedLyrics":"[00:01.00]live","plainLyrics":"live"},{"duration":267,"syncedLyrics":"[00:02.00]a","plainLyrics":"a"},{"duration":266,"syncedLyrics":null,"plainLyrics":"p"}]""")
        assertEquals("[00:02.00]a", chooseWords(found, 266)); assertEquals("times of another recording are not used", "a", chooseWords(found, 275)); assertNull(chooseWords(found, 100))
    }
    @Test fun subtitles() {
        val c = vtt("WEBVTT\nKind: captions\n\n00:00:01.500 --> 00:00:03.000 align:start\n<c>Tom</c> &amp; Jerry\n\n1\n01:02.000 --> 01:03.000\nb\nc\n\n00:09.000 --> 00:10.000\n \n")
        assertEquals(listOf(1500L, 62000L), c.map { it.from }); assertEquals("Tom & Jerry", c[0].text); assertEquals("b\nc", c[1].text)
    }
    @Test fun sponsoredParts() {
        fun s(a: Int, b: Int, d: Int = 0, v: Int = 0) = """{"segment":[$a,$b],"videoDuration":$d,"votes":$v,"actionType":"skip"}"""
        val json = """[{"videoID":"other","segments":[${s(0, 99)}]},{"videoID":"me","segments":[${s(30, 40, 100)},${s(10, 20)},${s(20, 25)},${s(50, 60, 300)},${s(70, 80, 0, -2)}]}]"""
        assertEquals(listOf(10_000L..25_000L, 30_000L..40_000L), parts(json, "me", 100_000)); assertEquals(0, parts(json, "none", 100_000).size)
    }
    @Test fun listsFromSpotify() {
        val json = """{"playlists":[{"name":"Put","items":[{"track":{"trackName":"Yellow","artistName":"Coldplay"},"episode":null},{"track":null,"episode":{"episodeName":"E","showName":"S"}}]},{"name":"Drugi","items":[{"track":{"trackName":"One","artistName":"U2"}}]}]}"""
        assertEquals(mapOf("Put" to listOf(Wanted("Yellow", "Coldplay")), "Drugi" to listOf(Wanted("One", "U2"))), readSongs("Playlist1.json", json))
        assertEquals(listOf(Wanted("One", "U2")), readSongs("YourLibrary.json", """{"tracks":[{"artist":"U2","album":"A","track":"One"}],"albums":[]}""").values.single())
        assertEquals(mapOf("moja lista" to listOf(Wanted("A, \"b\"", "X;Y", 201))), readSongs("moja_lista.csv", "\uFEFF\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Track Duration (ms)\"\r\n\"u\",\"A, \"\"b\"\"\",\"X;Y\",\"201500\"\r\n"))
        assertEquals(listOf(Wanted("Pesma", "Neko")), readSongs("a.txt", "Neko - Pesma\nhttps://x.rs - y\n\n").values.single())
        val zip = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zip).use { z -> for ((n, t) in listOf("Spotify Account Data/Playlist1.json" to json, "Spotify Account Data/Payments.json" to """{"title":"no","artist":"no"}""")) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        assertEquals(setOf("Put", "Drugi"), readSongs("x.zip", zip.toByteArray().inputStream()).keys)
    }
    @Test fun sameSongOnly() {
        val want = Wanted("Yellow - Remastered 2011", "Coldplay", 267)
        val live = entry("1", "Yellow (Live)", "Coldplay", 268); val other = entry("2", "Yellow", "Someone", 267); val right = entry("3", "Yellow", "Coldplay", 266); val clip = entry("4", "Coldplay - Yellow (Official Video)", "ColdplayVEVO", 273)
        assertEquals("3", best(want, listOf(live, other, right, clip))?.url); assertEquals("4", best(want, listOf(other, clip))?.url); assertNull(best(want, listOf(live, other)))
        assertEquals("1", best(Wanted("Yellow (Live)", "Coldplay", 268), listOf(right, live))?.url)
        assertEquals("track", spotify("https://open.spotify.com/intl-de/track/3AJ?si=1")); assertNull(spotify("https://example.org/track/3AJ"))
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
    private fun pixels(vararg parts: Pair<Int, Int>) = parts.flatMap { (n, c) -> List(n) { c } }.toIntArray()
    private fun rgb(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)
    @Test fun coverColorFollowsTheStrongestHue() {
        // Half red and half blue on white: an average would be a grey violet.
        val (r, g, b) = rgb(mood(pixels(300 to 0xffd02020.toInt(), 100 to 0xff2030c0.toInt(), 176 to -1)))
        assertTrue("$r $g $b", r > 2 * g && r > 2 * b)
        val (x, y, z) = rgb(mood(pixels(570 to 0xff808080.toInt(), 6 to 0xffff0000.toInt())))
        assertTrue("a few red pixels in a grey picture: $x $y $z", x - minOf(y, z) < 16)
    }
    @Test fun whiteTextIsReadableOnEveryCoverColor() {
        for (c in listOf(0, -1, 0xffffff00.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0xfff2c230.toInt(), 0xff050608.toInt())) {
            val light = bright(deep(c))
            assertTrue("contrast ${1.05 / (light + .05)}", 1.05 / (light + .05) >= 7)
            assertTrue("differs from the background", light >= .029)
        }
    }
    @Test fun nounForms() {
        fun f(n: Int) = form(n, "pesma", "pesme", "pesama")
        assertEquals(listOf("pesama", "pesma", "pesme", "pesama", "pesama", "pesama", "pesma", "pesme", "pesama"), listOf(0, 1, 2, 5, 11, 12, 21, 104, 111).map(::f))
    }
    @Test fun lyricsLine() {
        val timed = listOf(1000L to "a", 5000L to "b")
        assertEquals(listOf(-1, 0, 1), listOf(0L, 1000L, 9000L).map { Lyrics.at(timed, it) })
        assertEquals(-1, Lyrics.at(listOf(-1L to "a"), 9000))
    }
}

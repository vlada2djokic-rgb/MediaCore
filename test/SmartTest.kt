package rs.mediacore.alpha

import org.junit.Assert.*
import org.junit.Test

class SmartTest {
    private val old = Track("content://song", "Sećanje", "Muzika")
    private val stream = Track("https://example.org/audio", "Live", "Internet")
    private val video = Track("file:///clip.mp4", "Vid", "Video offline")
    private val songs = listOf(old, stream, video)
    private val now = 100L * 86400000L
    private val tags = Tags(artist = "Đorđe", plays = 3, played = now - 90L * 86400000L)
    private val info = mapOf(old.uri to tags)
    private val rule = Rule("Izbor", favorite = true, offline = true, days = 90, query = "djordje secanje", kind = "Muzika", minimum = 3)

    @Test fun filtersCombineAndRefresh() {
        assertEquals(listOf(old), rule.select(songs, info, setOf(old.uri), now))
        assertTrue(rule.select(songs, info, emptySet(), now).isEmpty())
        assertTrue(rule.select(songs, info, setOf(old.uri), now - 1).isEmpty())
        assertFalse(rule.matches(old, tags.copy(plays = 2), setOf(old.uri), now))
        assertFalse(rule.matches(old, tags.copy(played = now), setOf(old.uri), now))
    }
    @Test fun neverPlayedIsDistinctFromForgotten() {
        assertEquals(listOf(stream, video), Rule(days = -1).select(songs, info, emptySet(), now))
        assertEquals(listOf(old), Rule(days = 7).select(songs, info, emptySet(), now))
    }
    @Test fun localAndMediaType() {
        assertEquals(listOf(old, video), Rule(offline = true).select(songs, info, emptySet(), now))
        assertEquals(listOf(video), Rule(kind = "Video").select(songs, info, emptySet(), now))
        assertEquals(listOf(old, stream), Rule(kind = "Muzika").select(songs, info, emptySet(), now))
    }
    @Test fun rulesRoundTripWithBackup() {
        val json = org.json.JSONObject("""{"format":1,"tracks":[],"prefs":{},"favorites":[]}""")
        assertTrue(readBackup(json.toString()) { true }.rules.isEmpty())
        json.put("smart", Rules.encode(listOf(rule, rule.copy(name = "izbor"))))
        assertEquals(listOf(rule), readBackup(json.toString()) { true }.rules)
    }
}

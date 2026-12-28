package rs.mediacore.alpha

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

fun label(sr: String, en: String) = if (Hub.english) en else sr

data class Rule(
    val name: String = "", val favorite: Boolean = false, val offline: Boolean = false,
    val days: Int = 0, val query: String = "", val kind: String = "Sve", val minimum: Int = 0
) {
    fun matches(t: Track, tags: Tags, hearts: Set<String>, now: Long): Boolean {
        if (favorite && t.uri !in hearts) return false
        if (offline && t.uri.substringBefore(':') !in listOf("content", "file", "android.resource")) return false
        if (minimum > tags.plays) return false
        if (days == -1 && tags.plays > 0) return false
        if (days > 0 && (tags.played <= 0 || now - tags.played < days * 86400000L)) return false
        return when (kind) {
            "Video" -> t.video
            "Muzika" -> !t.video && t.type != "Radio" && t.type != "Podcast"
            "Podcast", "Radio" -> t.type == kind
            else -> true
        }
    }

    fun select(songs: List<Track>, info: Map<String, Tags>, hearts: Set<String>, now: Long): List<Track> =
        matching(songs.filter { matches(it, info[it.uri] ?: Tags(), hearts, now) }, info, query)
}

object Rules {
    var saved by mutableStateOf(emptyList<Rule>())
        private set
    fun encode(items: List<Rule> = saved) = JSONArray().also { out ->
        items.forEach { r -> out.put(JSONObject().put("name", r.name).put("favorite", r.favorite)
            .put("offline", r.offline).put("days", r.days).put("query", r.query)
            .put("kind", r.kind).put("minimum", r.minimum)) }
    }.toString()

    fun parse(raw: String): List<Rule> {
        val array = JSONArray(raw)
        return List(array.length()) { i ->
            val r = array.getJSONObject(i)
            Rule(r.getString("name").trim(), r.optBoolean("favorite"), r.optBoolean("offline"),
                r.optInt("days"), r.optString("query"), r.optString("kind", "Sve"), r.optInt("minimum"))
        }.filter { it.name.isNotEmpty() }.distinctBy { it.name.lowercase() }
    }
    fun load() {
        saved = runCatching { parse(Hub.prefs.getString("rules", "[]")!!) }.getOrDefault(emptyList())
    }
    fun store(items: List<Rule>) {
        saved = items.distinctBy { it.name.lowercase() }
        Hub.prefs.edit().putString("rules", encode()).apply()
    }
}

@Composable fun Main.SmartLists() {
    var editor by remember { mutableStateOf<Rule?>(null) }
    var open by remember { mutableStateOf<Rule?>(null) }
    val rules = Rules.saved
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(22.dp)).padding(18.dp)) {
                Title(label("Pametne plejliste", "Smart playlists"))
                Hint(label("Pesme se automatski biraju prema tvojim pravilima.", "Songs update automatically based on your rules."), Modifier.padding(vertical = 10.dp))
                Button({ editor = Rule() }) { Icon(Icons.Add, null); Text(label(" Nova pametna lista", " New smart playlist")) }
            }
        }
        items(rules) { rule ->
            Line(Icons.Queue, rule.name, rule.query, tint = accent, trailing = {
                Tool(Icons.Edit, "Izmeni") { editor = rule }
            }) { open = rule }
        }
        item {
            Header(label("Predlozi", "Ideas"))
            Line(Icons.Heart, label("Zaboravljene omiljene", "Forgotten favorites"), label("Bez slušanja 90 dana", "Last played at least 90 days ago")) {
                editor = Rule(label("Zaboravljene omiljene", "Forgotten favorites"), favorite = true, days = 90)
            }
            Line(Icons.Car, label("Za put", "Road trip"), label("Omiljena muzika na telefonu", "Favorite music on this device")) {
                editor = Rule(label("Za put", "Road trip"), favorite = true, offline = true, kind = "Muzika")
            }
            Line(Icons.Note, label("Neodslušano", "Unplayed")) {
                editor = Rule(label("Neodslušano", "Unplayed"), days = -1)
            }
        }
    }
    val original = editor ?: open ?: return
    val editing = editor != null
    var rule by remember(original) { mutableStateOf(original) }
    var deleting by remember { mutableStateOf(false) }
    val songs = Hub.songs.toList()
    val info = Hub.info.toMap()
    val hearts = Hub.hearts
    // Playback changes the tags every few seconds. The shown list stays until the next one is ready, otherwise it would jump to its start.
    val found by produceState<Pair<Rule, List<Track>>?>(null, rule, songs, info, hearts, screenVisible) {
        if (!screenVisible) return@produceState
        while (true) {
            value = rule to withContext(Dispatchers.Default) { rule.select(songs, info, hearts, System.currentTimeMillis()) }
            if (rule.days <= 0) break
            delay(60000)
        }
    }
    val result = found?.takeIf { it.first == rule }?.second
    val tracks = result.orEmpty()
    val old = rules.indexOfFirst { it === original }
    val close: () -> Unit = { editor = null; open = null }
    Sheet(close, if (editing) label("Pametna lista", "Smart playlist") else original.name) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, false).imePadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (editing) item {
                Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(rule.name, { rule = rule.copy(name = it.take(80)) }, Modifier.fillMaxWidth(), label = { Text(text("Naziv")) }, singleLine = true)
                    OutlinedTextField(rule.query, { rule = rule.copy(query = it) }, Modifier.fillMaxWidth(), label = { Text(label("Naziv, izvođač, album ili žanr", "Title, artist, album or genre")) }, singleLine = true)
                }
                Chips { listOf("Sve","Muzika","Video","Radio","Podcast").forEach { k -> Chip(k, rule.kind == k) { rule = rule.copy(kind = k) } } }
                Line(Icons.Heart, text("Omiljeno"), trailing = { Switch(rule.favorite, null) }) { rule = rule.copy(favorite = !rule.favorite) }
                Line(Icons.Folder, label("Samo na uređaju", "On device only"), trailing = { Switch(rule.offline, null) }) { rule = rule.copy(offline = !rule.offline) }
                Hint(label("Poslednje slušanje", "Last played"), Modifier.padding(horizontal = 18.dp))
                Chips { listOf(0,-1,7,30,90,180).forEach { d ->
                    Chip(when (d) { 0 -> "Sve"; -1 -> label("Nikad", "Never"); else -> label("$d+ dana", "$d+ days ago") }, rule.days == d) { rule = rule.copy(days = d, minimum = if (d == -1) 0 else rule.minimum) }
                } }
                if (rule.days != -1) {
                    Hint(label("Najmanje slušanja", "Minimum plays"), Modifier.padding(horizontal = 18.dp))
                    Chips { listOf(0,1,3,5,10,20).forEach { n -> Chip("$n", rule.minimum == n) { rule = rule.copy(minimum = n) } } }
                }
            }
            item {
                val duplicate = rules.filterIndexed { i, _ -> i != old }.any { it.name.equals(rule.name.trim(), true) }
                if (editing && duplicate) Hint(label("Ovaj naziv već postoji", "Name already in use"), Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Hint(if (result == null) "…" else amount(tracks.size, "stavka","stavke","stavki"), Modifier.weight(1f))
                    if (editing) {
                        if (old >= 0) Tool(Icons.Delete, "Obriši") { deleting = true }
                        Button({
                            val clean = rule.copy(name = rule.name.trim(), query = rule.query.trim())
                            Rules.store(if (old < 0) rules + clean else rules.toMutableList().apply { set(old, clean) })
                            close()
                        }, enabled = !duplicate && rule.name.isNotBlank()) { Text(text("Sačuvaj")) }
                    } else {
                        Tool(Icons.Edit, "Izmeni") { editor = original }
                        Tool(Icons.Shuffle, "Nasumično", enabled = tracks.isNotEmpty()) { shuffled(tracks); Now.from = original.name; close() }
                        FilledIconButton({ start(tracks.first(), tracks); Now.from = original.name; close() }, enabled = tracks.isNotEmpty()) { Icon(Icons.Play, text("Pusti")) }
                    }
                }
            }
            items(tracks, key = { it.uri }) { t ->
                Line(Icons.Note, t.title, info[t.uri]?.line.orEmpty()) { start(t, tracks); Now.from = original.name; close() }
            }
        }
    }
    if (deleting) AlertDialog({ deleting = false }, { TextButton({ Rules.store(rules - original); close() }) { Text(text("Obriši")) } },
        title = { Text(original.name) }, text = { Text(label("Obriši pravilo? Pesme ostaju u biblioteci.", "Delete rule? Songs stay in your library.")) },
        dismissButton = { TextButton({ deleting = false }) { Text(text("Otkaži")) } })
}

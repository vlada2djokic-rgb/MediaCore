package rs.mediacore.alpha

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable fun Main.ArtistSheet(name: String, close: () -> Unit) {
    val info = Hub.info.toMap()
    val songs = Hub.songs.toList()
    val works = remember(name, songs, info) {
        songs.filter { info[it.uri]?.artist?.trim().equals(name.trim(), true) }
            .sortedByDescending { info[it.uri]?.plays ?: 0 }
    }
    val albums = remember(works, info) { works.mapNotNull { info[it.uri]?.album?.takeIf(String::isNotBlank) }.distinct() }
    var album by remember(name) { mutableStateOf("") }
    val tracks = if (album.isBlank()) works else works.filter { info[it.uri]?.album == album }
    Sheet(close) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, false)) {
            item {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(176.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(22.dp))) {
                    works.firstOrNull()?.let { Cover(it, Modifier.fillMaxSize(), 720, 22.dp) }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.88f))), RoundedCornerShape(22.dp)))
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        Text(name, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(amount(works.size, "stavka","stavke","stavki"), color = Color.White)
                    }
                }
                if (albums.isNotEmpty()) Chips {
                    Chip("Sve", album.isBlank()) { album = "" }
                    albums.forEach { a -> Chip(a, album == a) { album = a } }
                }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({
                        Finder.query = name
                        Finder.source = Pipes.SONGS
                        Finder.search()
                        Ui.page = 1
                        Ui.player = false
                        close()
                    }) { Text(text("Pretraži internet")) }
                    Spacer(Modifier.weight(1f))
                    Tool(Icons.Shuffle, "Nasumično", enabled = tracks.isNotEmpty()) { shuffled(tracks); close() }
                    FilledIconButton({ start(tracks.first(), tracks); close() }, enabled = tracks.isNotEmpty()) { Icon(Icons.Play, text("Pusti")) }
                }
            }
            items(tracks, key = { it.uri }) { t ->
                Line(Icons.Note, t.title, info[t.uri]?.album.orEmpty()) { start(t, tracks); close() }
            }
        }
    }
}

@Composable fun TopArtists(songs: List<Track>, info: Map<String, Tags>) {
    val top = remember(songs, info) {
        songs.mapNotNull { info[it.uri] }.filter { it.artist.isNotBlank() && it.heard > 0 }
            .groupBy { it.artist.trim() }.map { (name, entries) -> name to entries.sumOf { it.heard } }
            .sortedByDescending { it.second }.take(5)
    }
    if (top.isNotEmpty()) {
        Header(label("Najslušaniji izvođači", "Top artists"))
        top.forEach { (name, ms) -> Line(Icons.Note, name, clock(ms)) { Ui.artist = name } }
    }
}

package rs.mediacore.alpha

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.*

@Composable fun PalettePicker() {
    Row(Modifier.fillMaxWidth().padding(18.dp, 8.dp), Arrangement.SpaceBetween) {
        val names = if (Hub.english) listOf("Lime","Coral","Violet","Mint","Gold") else listOf("Limeta","Koral","Ljubičasta","Menta","Zlatna")
        highlights.forEachIndexed { i, c ->
            Box(Modifier.size(44.dp).clip(CircleShape).background(c).semantics {
                contentDescription = names[i]; selected = i == Hub.palette
            }.clickable {
                Hub.palette = i
                Hub.prefs.edit().putInt("palette", i).apply()
            }, Alignment.Center) {
                if (Hub.palette == i) Icon(Icons.Check, null, tint = Color.Black)
            }
        }
    }
}

// Original artwork for the built-in demo, drawn at the size of the cover.
@Composable fun Sunset(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xff42347d), Color(0xffff846e), Color(0xff21152f))))
        drawCircle(Color(0xffffdda0), min(w,h)*.18f, Offset(w*.62f,h*.4f))
        val random = kotlin.random.Random(19)
        repeat(85) { drawCircle(Color.White.copy(.75f), w*.0012f, Offset(w*random.nextFloat(), h*.26f*random.nextFloat())) }
        repeat(6) { j ->
            val path = Path()
            path.moveTo(0f,h)
            for (i in 0..100) {
                val x = i*.01f
                path.lineTo(x*w,h*(.5f+j*.059f-abs(x-.54f)*.36f+sin(x*9+j*5)*.05f+cos(x*31+j)*.013f+random.nextFloat()*.012f))
            }
            path.lineTo(w,h)
            path.close()
            drawPath(path, Color(0xff17112c).copy(.27f+j*.13f))
        }
        val river = Path().apply {
            moveTo(.23f*w,h)
            cubicTo(.78f*w,.81f*h,.32f*w,.84f*h,.55f*w,.72f*h)
            cubicTo(.36f*w,.83f*h,.89f*w,.8f*h,.53f*w,h)
            close()
        }
        drawPath(river, Brush.horizontalGradient(listOf(Color(0xffffae77),Color(0xff774b68)),.26f*w,.6f*w))
    }
}

fun listeningTime(ms: Long) = if (ms < 60000) "${ms / 1000} s" else "${ms / 3600000} h ${ms / 60000 % 60} min"

object Daily {
    var tick by mutableIntStateOf(0)
    fun add(ms: Long) {
        val today = LocalDate.now()
        val key = "day:$today"
        Hub.prefs.edit().putLong(key, Hub.prefs.getLong(key, 0) + ms).putLong("elapsed", Hub.elapsed).apply()
        tick++
    }
}

@Composable fun ListeningChart() {
    var weekly by remember { mutableStateOf(true) }
    val today = LocalDate.now()
    val values = remember(weekly, Daily.tick, today) {
        val prefs = Hub.prefs.all
        if (weekly) (6 downTo 0).map { i ->
            val d = today.minusDays(i.toLong())
            d to (prefs["day:$d"] as? Long ?: 0L)
        } else (11 downTo 0).map { i ->
            val d = today.withDayOfMonth(1).minusMonths(i.toLong())
            d to (1..d.lengthOfMonth()).sumOf { prefs["day:${d.withDayOfMonth(it)}"] as? Long ?: 0L }
        }
    }
    Row {
        TextButton({ weekly = true }) { Text(label("7 dana","7 days"), color = if (weekly) accent else muted) }
        TextButton({ weekly = false }) { Text(label("12 meseci","12 months"), color = if (!weekly) accent else muted) }
    }
    val total = values.sumOf { it.second }
    Text(listeningTime(total), style = MaterialTheme.typography.headlineMedium, color = accent)
    val max = values.maxOf { it.second }.coerceAtLeast(1)
    var selectedDay by remember(weekly) { mutableIntStateOf(values.lastIndex) }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, (d, ms) ->
            Column(Modifier.weight(1f).clickable { selectedDay = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(.6f).height((3 + 94f * ms / max).dp).background(if (i == selectedDay) accent else accent.copy(.4f), CircleShape))
                Text(if (weekly) d.dayOfWeek.getDisplayName(TextStyle.NARROW, if (Hub.english) Locale.ENGLISH else Locale.forLanguageTag("sr-Latn")) else d.monthValue.toString(), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    val (date, ms) = values[selectedDay]
    Hint((if (weekly) "$date" else "$date".take(7)) + "   ·   " + clock(ms), Modifier.padding(bottom = 14.dp))
}

@Composable fun BatchTags(items: List<Track>, close: () -> Unit) {
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    Sheet(close, label("Oznake u biblioteci", "Library tags") + " · " + items.size) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hint(label("Prazna polja i originalni fajlovi ostaju nepromenjeni.", "Blank fields and original files are left unchanged."))
            OutlinedTextField(artist, { artist = it }, label = { Text(text("Izvođač")) }, singleLine = true)
            OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
            OutlinedTextField(genre, { genre = it }, label = { Text(text("Žanr")) }, singleLine = true)
            Button({
                Hub.update(items.associate { t ->
                    val old = Hub.info[t.uri] ?: Tags()
                    t.uri to old.copy(artist = artist.trim().ifEmpty { old.artist }, album = album.trim().ifEmpty { old.album },
                        genre = genre.trim().ifEmpty { old.genre }, scanned = true)
                })
                close()
            }, enabled = listOf(artist,album,genre).any { it.isNotBlank() }) { Text(text("Sačuvaj")) }
        }
    }
}

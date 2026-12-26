package rs.mediacore.alpha

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** True when the light theme is shown. The player and the driving mode are always dark. */
val LocalLight = staticCompositionLocalOf { false }
/** Marks what is chosen or playing. Everything else is neutral, so the covers give the color. */
val highlights = listOf(Color(0xffcefa83), Color(0xffff967f), Color(0xffb99fff), Color(0xff63dce0), Color(0xffffcb55))
fun highlight(light: Boolean): Color {
    val c = highlights[Hub.palette]
    return if (light) lerp(c, Color.Black, .58f) else c
}
val accent: Color @Composable @ReadOnlyComposable get() = highlight(LocalLight.current)
val muted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val love = Color(0xffff6f5e)
private val palettes = listOf(0xffc4553bL, 0xff17808aL, 0xff3a6ea8L, 0xff8a4a74L, 0xffb07c1fL, 0xff4f8468L)
/** The color of the placeholder for an item without a cover. */
fun plain(title: String) = palettes[(title.hashCode() and Int.MAX_VALUE) % palettes.size].toInt()

/** Interface text. Serbian is the source language and the key for the English translation. */
fun text(s: String) = if (Hub.english) translations[s] ?: when (s) { "Pametne" -> "Smart"; "Izmeni" -> "Edit"; else -> s } else s
/** A number with the right form of the noun: 1 pesma, 2 pesme, 5 pesama. */
fun amount(n: Int, one: String, few: String, many: String) = "$n " + text(if (Hub.english) (if (n == 1) one else many) else form(n, one, few, many))
fun form(n: Int, one: String, few: String, many: String) = when {
    n % 10 == 1 && n % 100 != 11 -> one
    n % 10 in 2..4 && n % 100 !in 12..14 -> few
    else -> many
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val onest = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.onest, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
private val letters = Typography().run {
    fun TextStyle.own(tight: Boolean = false) = copy(fontFamily = onest, letterSpacing = if (tight) (-.02).em else 0.sp)
    Typography(displayLarge.own(true), displayMedium.own(true), displaySmall.own(true), headlineLarge.own(true), headlineMedium.own(true), headlineSmall.own(true),
        titleLarge.own(true).copy(fontSize = 20.sp), titleMedium.own(), titleSmall.own(), bodyLarge.own(), bodyMedium.own(), bodySmall.own(), labelLarge.own(), labelMedium.own(), labelSmall.own())
}

@Composable fun Theme(light: Boolean = when (Hub.look) { "light" -> true; "auto" -> !isSystemInDarkTheme(); else -> false }, content: @Composable () -> Unit) {
    val ink = Color(0xff1b1a1d); val paper = Color(0xfff6f4f2)
    val back = if (light) Color.White else if (Hub.dark) Color.Black else Color(0xff101113)
    val scheme = if (light) lightColorScheme(
        primary = highlight(true), onPrimary = Color.White, primaryContainer = Color(0xffe4e0dd), onPrimaryContainer = ink,
        secondary = ink, onSecondary = Color.White, secondaryContainer = Color(0xffe8e5e3), onSecondaryContainer = ink, tertiary = Color(0xff5f43c9),
        background = back, onBackground = ink, surface = back, onSurface = ink, onSurfaceVariant = Color(0xff64616a), surfaceVariant = Color(0xffebe8e6),
        surfaceContainerLowest = back, surfaceContainerLow = Color(0xfff8f6f5), surfaceContainer = Color(0xfff6f4f3), surfaceContainerHigh = Color(0xfff3f1f0), surfaceContainerHighest = Color(0xffe8e5e3),
        inverseSurface = Color(0xff2b2a2d), inverseOnSurface = paper, inversePrimary = Color(0xffb9a4ff), outline = Color(0xff8a868c), outlineVariant = Color(0xffd9d5d3), error = Color(0xffb3261e),
    ) else darkColorScheme(
        primary = highlight(false), onPrimary = ink, primaryContainer = Color(0xff34343a), onPrimaryContainer = paper,
        secondary = paper, onSecondary = ink, secondaryContainer = Color(0xff303035), onSecondaryContainer = paper, tertiary = Color(0xffb9a4ff),
        background = back, onBackground = paper, surface = back, onSurface = paper, onSurfaceVariant = Color(0xffaaa7a9), surfaceVariant = Color(0xff28282c),
        surfaceContainerLowest = back, surfaceContainerLow = Color(0xff171719), surfaceContainer = Color(0xff1a1a1d), surfaceContainerHigh = Color(0xff1e1e21), surfaceContainerHighest = Color(0xff2a2a2e),
        inverseSurface = paper, inverseOnSurface = ink, inversePrimary = Color(0xff5f43c9), outline = Color(0xff777479), outlineVariant = Color(0xff38373b), error = Color(0xffffb4ab),
    )
    CompositionLocalProvider(LocalLight provides light) { MaterialTheme(scheme, typography = letters, content = { CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content) }) }
}

@Composable fun Title(s: String, modifier: Modifier = Modifier) = Text(text(s), modifier, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
@Composable fun Hint(s: String, modifier: Modifier = Modifier) = Text(text(s), modifier, style = MaterialTheme.typography.bodyMedium, color = muted)

/** Icon button with a spoken name for TalkBack. The touch target is at least 48 dp. */
@Composable fun Tool(icon: ImageVector, name: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface, enabled: Boolean = true, action: () -> Unit) {
    IconButton(action, modifier, enabled) { Icon(icon, text(name), tint = if (enabled) tint else tint.copy(alpha = .35f)) }
}
@Composable fun Chip(s: String, on: Boolean = false, icon: ImageVector? = null, action: () -> Unit) {
    FilterChip(on, action, { Text(text(s)) }, leadingIcon = icon?.let { { Icon(it, null, Modifier.size(18.dp)) } }, shape = CircleShape, border = null,
        colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, labelColor = MaterialTheme.colorScheme.onSurface, iconColor = muted,
            selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary, selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary))
}
/** Horizontally scrolling chips that reach the screen edge. */
@Composable fun Chips(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)
}
@Composable fun Line(icon: ImageVector, s: String, detail: String = "", tint: Color = MaterialTheme.colorScheme.onSurface, trailing: @Composable () -> Unit = {}, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == MaterialTheme.colorScheme.onSurface) muted else tint)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(text(s), color = tint)
            if (detail.isNotEmpty()) Text(text(detail), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        trailing()
    }
}
@Composable fun Empty(icon: ImageVector, title: String, hint: String, action: String? = null, run: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(76.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), tint = muted) }
        Text(text(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(text(hint), style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center)
        if (action != null) FilledTonalButton(run) { Text(text(action)) }
    }
}

/** Cover of a track: its own picture, the one inside the file, or a colored placeholder. */
@Composable fun Cover(track: Track, modifier: Modifier, size: Int = 200, corner: Dp = 10.dp) {
    val key = Images.key(track)
    val bitmap by produceState(Images.cached(key, size), key, size) { value = Images.cached(key, size) ?: withContext(Dispatchers.IO) { Images.of(track, size) } }
    Picture(bitmap, track.title, if (track.video) Icons.Movie else Icons.Note, modifier, corner)
}
@Composable fun Remote(address: String, title: String, modifier: Modifier, size: Int = 320, corner: Dp = 10.dp) {
    val bitmap by produceState(Images.cached(address, size), address, size) {
        value = Images.cached(address, size) ?: if (address.isEmpty()) null else withContext(Dispatchers.IO) { Images.load(address, size) }
    }
    Picture(bitmap, title, Icons.Note, modifier, corner)
}
@Composable fun Picture(bitmap: android.graphics.Bitmap?, title: String, icon: ImageVector, modifier: Modifier, corner: Dp) {
    val shape = modifier.clip(RoundedCornerShape(corner))
    if (bitmap == null && title == "Aurora") { Sunset(shape); return }
    if (bitmap != null) Image(bitmap.asImageBitmap(), null, shape, contentScale = ContentScale.Crop)
    else {
        val color = Color(plain(title)); val dark = lerp(color, Color.Black, .45f)
        Box(shape.background(Brush.linearGradient(listOf(color, dark))), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = this.size.width; val h = this.size.height
                repeat(3) { i ->
                    val wave = Path().apply { moveTo(0f, h); lineTo(0f, h * (.52f + i * .15f)); cubicTo(w * .32f, h * (.3f + i * .2f), w * .55f, h * (1.08f - i * .06f), w, h * (.46f + i * .16f)); lineTo(w, h); close() }
                    drawPath(wave, if (i % 2 == 0) color.copy(alpha = .75f) else dark.copy(alpha = .55f))
                }
            }
            Icon(icon, null, Modifier.fillMaxSize(.42f), tint = Color.White.copy(alpha = .75f))
        }
    }
}

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private val translations = mapOf(
    "pesma" to "song", "stavka" to "item", "stavki" to "items", "plejlista" to "playlists", "omiljeno" to "favorites", "Na osnovu slušanja" to "Based on your listening", "Sada svira" to "Now playing", "Premotavanje" to "Position", "uključen" to "on", "Pušta se sa plejliste" to "Playing from playlist",
    "Pretraži" to "Search", "Zatvori pretragu" to "Close search", "Poslednje slušano" to "Last played", "Muzika i video sa telefona" to "Music and video on the phone", "Pravi novu plejlistu od fajla" to "Makes a new playlist from the file", "Pesme ostaju u biblioteci." to "The songs stay in the library.",
    "Još nema omiljenih" to "No favorites yet", "Dodirni srce u plejeru da sačuvaš pesmu ovde." to "Tap the heart in the player to keep a song here.", "Plejlista je prazna" to "The playlist is empty", "Otvori opcije neke pesme i izaberi „Dodaj u plejlistu“." to "Open the options of a song and choose \"Add to playlist\".", "Probaj drugi pojam." to "Try another term.",
    "Učitano stavki: " to "Items loaded: ", "U fajlu nema stavki koje mogu da se puste" to "The file has no items that can be played", "Dodato stavki: " to "Items added: ",
    "Početna" to "Home", "Pretraga" to "Search", "Preuzeto" to "Downloaded", "Preuzimanja" to "Downloads", "Biblioteka" to "Library", "Muzika" to "Music", "Sve" to "All",
    "Za tebe" to "For you", "Omiljeno" to "Favorites", "Plejliste" to "Playlists", "Najslušanije" to "Most played", "Statistika" to "Statistics", "Istorija" to "History", "Novo" to "New", "Duplikati" to "Duplicates", "Zaboravljeno" to "Rediscover",
    "Nedavno slušano" to "Recently played", "Vidi sve" to "See all", "Pusti miks" to "Play mix", "Nastavi slušanje" to "Continue listening", "Tvoj miks" to "Your mix", "Pusti sve" to "Play all", "Pusti" to "Play", "Pauza" to "Pause", "Sledeća" to "Next", "Prethodna" to "Previous", "Nasumično" to "Shuffle", "Ponavljanje" to "Repeat",
    "Uvezi fajlove" to "Import files", "Skeniraj folder" to "Scan folder", "Pretraži internet" to "Search online", "Podešavanja" to "Settings", "Vožnja" to "Driving", "Izađi iz režima vožnje" to "Leave driving mode",
    "Dobro došli u MediaCore" to "Welcome to MediaCore", "Dodaj muziku sa telefona ili pronađi nešto na internetu." to "Add music from your phone or find something online.",
    "Pesma, izvođač ili link" to "Song, artist or link", "Obriši tekst" to "Clear text", "Nedavne pretrage" to "Recent searches", "Obriši istoriju" to "Clear history", "Pronađi muziku i video" to "Find music and video", "Upiši pojam ili nalepi link sa YouTube-a, SoundCloud-a ili Bandcamp-a." to "Type a term or paste a YouTube, SoundCloud or Bandcamp link.",
    "Obeleživači" to "Bookmarks", "Nema rezultata" to "No results", "Probaj drugi pojam ili drugi izvor." to "Try another term or source.", "Izvor trenutno ne odgovara" to "The source is not responding", "Proveri internet pa pokušaj ponovo." to "Check your connection and try again.", "Pokušaj ponovo" to "Try again", "Otvori u pregledaču" to "Open in browser", "Nazad" to "Back",
    "Kanal" to "Channel", "Lista" to "Playlist", "Snimak" to "Video", "Preuzmi" to "Download", "Opcije" to "Options", "Pusti zvuk" to "Play audio", "Pusti video" to "Play video", "Dodaj u biblioteku" to "Add to library", "Dodaj u red" to "Add to queue", "Pusti sledeće" to "Play next", "Zvanični YouTube plejer" to "Official YouTube player", "Podeli link" to "Share link", "Sačuvaj obeleživač" to "Save bookmark", "Ukloni obeleživač" to "Remove bookmark",
    "Izaberi format" to "Choose a format", "Tražim dostupne formate…" to "Looking for available formats…", "Zvuk" to "Audio", "Video" to "Video", "Preporučeno" to "Recommended", "Radi u svakom plejeru, uz naslov i sliku" to "Works in every player, with title and cover", "Bez dodatnog kodiranja" to "No re-encoding", "Preuzimaj samo sadržaj za koji imaš dozvolu." to "Only download content you have permission to save.", "Nema formata za preuzimanje." to "No downloadable format.", "Prikaži sve kvalitete" to "Show all qualities",
    "Aktivna preuzimanja" to "Active downloads", "Samo Wi-Fi" to "Wi-Fi only", "Dodaj link" to "Add link", "Nema preuzimanja" to "No downloads yet", "Pronađi snimak u pretrazi i dodirni strelicu za preuzimanje." to "Find something in Search and tap the download arrow.", "Fajlovi su u folderima Music/MediaCore i Movies/MediaCore." to "Files are saved in Music/MediaCore and Movies/MediaCore.",
    "U redu" to "Queued", "Čeka Wi-Fi" to "Waiting for Wi-Fi", "Čeka mrežu" to "Waiting for network", "Pravi MP3…" to "Creating MP3…", "Završna obrada…" to "Finishing…", "Pauzirano" to "Paused", "Povezivanje…" to "Connecting…", "Pauziraj" to "Pause", "Nastavi" to "Resume", "Otkaži" to "Cancel", "Priprema preuzimanja…" to "Preparing download…", "Dodato u preuzimanja" to "Added to downloads", "Prikaži" to "Show", "Već je preuzeto" to "Already downloaded", "Već je u redu za preuzimanje" to "Already queued",
    "Izvor odbija preuzimanje. Pokušaj kasnije ili izaberi drugi kvalitet." to "The source refuses the download. Try later or choose another quality.", "Sadržaj je zaštićen i ne može da se preuzme." to "This content is protected and cannot be downloaded.", "Prenos uživo ne može da se preuzme." to "A live stream cannot be downloaded.", "Adresa ne vodi do audio ili video fajla." to "The address does not lead to a media file.", "Nema dovoljno slobodnog prostora." to "Not enough free space.", "Snimak nije dostupan (privatan, uklonjen ili ograničen)." to "Unavailable (private, removed or restricted).", "Izvor traži proveru. Pokušaj ponovo kasnije." to "The source asks for verification. Try later.", "Veza je prekinuta. Preuzeti deo je sačuvan." to "Connection lost. The downloaded part is kept.", "Preuzimanje nije uspelo. Pokušaj ponovo." to "Download failed. Try again.",
    "Pretraži biblioteku" to "Search library", "Poređaj" to "Sort", "Redosled dodavanja" to "Date added", "Naziv" to "Name", "Izvođač" to "Artist", "Biblioteka je prazna" to "Your library is empty", "Uvezi fajlove ili skeniraj folder sa muzikom." to "Import files or scan a music folder.", "Ovde još nema ničega" to "Nothing here yet", "Stavke će se pojaviti kad počneš da koristiš aplikaciju." to "Items appear as you use the app.",
    "Nova plejlista" to "New playlist", "Napravi" to "Create", "Uvezi M3U" to "Import M3U", "Izvezi M3U" to "Export M3U", "Obriši plejlistu" to "Delete playlist", "Dodaj u plejlistu" to "Add to playlist", "Dodaj u omiljeno" to "Add to favorites", "Ukloni iz omiljenog" to "Remove from favorites", "Sačuvaj kao MP3" to "Save as MP3", "Ukloni iz biblioteke" to "Remove from library", "Obriši fajl" to "Delete file", "Fajl će biti trajno obrisan sa telefona." to "The file will be permanently deleted from the phone.", "Podeli fajl" to "Share file", "Otvori izvor" to "Open source",
    "Slušanje na uređaju" to "Listening on this device", "Red" to "Queue", "Tekst" to "Lyrics", "Tajmer" to "Timer", "Brzina" to "Speed", "Ceo ekran" to "Full screen", "Mali prozor" to "Mini window", "Uvezi tekst" to "Import lyrics", "Još nema teksta. Uvezi TXT ili LRC fajl." to "No lyrics yet. Import a TXT or LRC file.", "Zatvori" to "Close", "Gotovo" to "Done", "Dodaj" to "Add", "Obriši" to "Delete", "Vrati" to "Undo", "Isključi tajmer" to "Turn timer off", "Do kraja pesme" to "End of track", "Zatvori plejer" to "Close player", "Pomeri gore" to "Move up", "Ukloni iz reda" to "Remove from queue",
    "Tamna" to "Dark", "Svetla" to "Light", "Kao na telefonu" to "Same as phone", "Izgled" to "Appearance", "Zvuk i reprodukcija" to "Sound and playback", "Podaci" to "Data", "Ažuriranje" to "Updates", "O aplikaciji" to "About", "Crna pozadina" to "Black background", "Štedi bateriju na OLED ekranima" to "Saves battery on OLED screens", "Rezervna kopija" to "Back up", "Čuva liste i veze do fajlova, ne i muziku" to "Saves lists and file references, not the music", "Vrati iz kopije" to "Restore backup", "Postojeće stavke ostaju" to "Existing items stay",
    "Prelaz između pesama" to "Crossfade", "Bez prelaza" to "Off", "Ekvilajzer" to "Equalizer", "Ravno" to "Flat", "Bas" to "Bass", "Glas" to "Voice", "Auto" to "Car", "Slušalice" to "Headphones", "Pusti pesmu da bi ekvilajzer bio dostupan." to "Play a song to enable the equalizer.", "Dostupno je novo izdanje" to "Update available", "Preuzmi i instaliraj" to "Download and install",
    "Uklonjeno iz biblioteke" to "Removed from library", "Dodato u biblioteku" to "Added to library", "Dodato u red" to "Added to queue", "Fajl je obrisan" to "File deleted", "Plejlista je obrisana" to "Playlist deleted", "Kopija je sačuvana" to "Backup saved", "MP3 je sačuvan" to "MP3 saved", "Plejlista je sačuvana" to "Playlist saved", "Čitam folder…" to "Reading folder…", "Plejer se pokreće" to "The player is starting",
    "Biblioteka nije učitana" to "The library did not load", "Proveri slobodan prostor pa pokušaj ponovo." to "Check free space and try again.", "Preskočeno: " to "Skipped: ", "Internet" to "Online", "Preuzimanje ažuriranja…" to "Downloading update…",
    "Preuzmi listu" to "Download list", "Izaberi sve" to "Select all", "Poništi izbor" to "Clear selection", "Učitaj još" to "Load more", "Može najviše 500 stavki odjednom." to "Up to 500 items at once.", "Napravi plejlistu u biblioteci" to "Create a library playlist", "Preuzeto stavki: " to "Items downloaded: ", "Izvor trenutno odbija. Ostatak je pauziran, nastavi kasnije." to "The source is refusing. The rest is paused, resume later.",
    "Pauziraj sve" to "Pause all", "Nastavi sve" to "Resume all", "Otkaži sve" to "Cancel all", "Nedovršena preuzimanja će biti uklonjena. Gotovi fajlovi ostaju." to "Unfinished downloads will be removed. Finished files stay.",
    "Započeto" to "In progress", "Nastavljeno od " to "Resumed at ", "Od početka" to "Start over", "Ujednačena jačina" to "Even loudness", "Tihe i glasne pesme zvuče približno isto" to "Quiet and loud songs sound about the same",
    "Proveri automatski" to "Check automatically", "Jednom dnevno, sa GitHub-a" to "Once a day, from GitHub", "Proveri sada" to "Check now", "Šta je novo" to "What's new", "Imaš najnoviju verziju" to "You have the latest version", "Provera nije uspela" to "The check failed", "Preuzimanje ili provera potpisa nije uspela" to "The download or signature check failed", "Instalacija nije dostupna" to "The installer is not available",
    "Fajl nije ispravna MediaCore kopija" to "This is not a MediaCore backup", "Greška pri uvozu" to "Import failed", "Izvoz nije uspeo" to "Export failed", "Ne mogu da pročitam folder" to "The folder cannot be read", "Sačuvano u obeleživačima" to "Bookmarked", "Uklonjeno iz obeleživača" to "Bookmark removed", "Upis kopije nije uspeo" to "The backup was not saved", "Konverzija nije uspela. Proveri format i slobodan prostor." to "Conversion failed. Check the format and free space.",
    "Upis nije uspeo. Proveri slobodan prostor." to "Saving failed. Check free space.", "Upis u biblioteku nije uspeo. Proveri slobodan prostor." to "The library was not saved. Check free space.", "Mali prozor nije dostupan" to "The mini window is not available", "Nema odgovarajuće aplikacije" to "No suitable app", "Ovaj fajl ne može da se podeli" to "This file cannot be shared", "Plejer nije dostupan" to "The player is not available", "Tekst nije učitan" to "The lyrics did not load",
    "Veza je prekinuta. Proveri internet pa pritisni reprodukciju." to "Connection lost. Check the internet and press play.", "Izvor trenutno ne odgovara. Pokušaj ponovo." to "The source is not responding. Try again.", "Ne mogu da otvorim snimak. Proveri fajl ili vezu." to "The item cannot be opened. Check the file or connection.",
    "Izaberi više" to "Select several", "Završi izbor" to "Finish selecting", "Izabrano: " to "Selected: ", "Dodirni stavke. Dug pritisak bira sve do te stavke." to "Tap items. A long press selects everything up to that item.", "Plejlista" to "Playlist", "U red" to "Queue", "Još" to "More", "Podeli" to "Share", "Ukloni" to "Remove", "Preuzmi izabrano" to "Download selected",
    "Obriši izabrano" to "Delete selected", "Trajno se brišu sa telefona: " to "Permanently deleted from the phone: ", "Uklanjaju se samo iz biblioteke: " to "Only removed from the library: ", "Obrisano fajlova: " to "Files deleted: ", "Ukloni iz ove plejliste" to "Remove from this playlist", "Uklonjeno iz plejliste" to "Removed from the playlist", "Podeli fajlove" to "Share files", "Podeli linkove" to "Share links", "Dodato u plejlistu" to "Added to playlist", "Ovi fajlovi ne mogu da se podele" to "These files cannot be shared", "Fajl nije obrisan. Proveri dozvole u podešavanjima telefona." to "The file was not deleted. Check the permissions in the phone settings.",
    "Može i više linkova, svaki u novom redu." to "Several links also work, one per line.", "Učitavam linkove…" to "Reading links…", "Nedostupnih linkova: " to "Unavailable links: ", "Sačekaj završetak prethodnog zadatka" to "Wait for the previous task to finish",
    "Prati" to "Follow", "Pratiš" to "Following", "Obaveštenje kad izađe nešto novo" to "A notification when something new comes out", "Kad izađe nešto novo" to "When something new comes out", "Samo obavesti" to "Only notify", "Provera je nekoliko puta dnevno. Vreme bira Android, da bi štedeo bateriju." to "Checked several times a day. Android picks the time to save battery.", "Novo od onih koje pratiš" to "New from those you follow", "Skloni" to "Dismiss", "Novo: " to "New: ", "Proveri novo" to "Check for new items", "Nema ničeg novog" to "Nothing new",
    "Tražim tekst…" to "Looking for lyrics…", "Tekst nije pronađen. Možeš da uvezeš TXT ili LRC fajl." to "No lyrics found. You can import a TXT or LRC file.", "Potraži" to "Look up", "Obriši tekst pesme" to "Delete lyrics", "Automatski tekst pesme" to "Automatic lyrics", "Naziv i izvođač se šalju servisu LRCLIB" to "Title and artist are sent to LRCLIB",
    "Titl" to "Subtitles", "Bez titla" to "No subtitles", "Tražim titlove…" to "Looking for subtitles…", "Ovaj video nema titlove." to "This video has no subtitles.", "Automatski prepoznat govor" to "Automatic speech recognition", "Titl nije učitan" to "The subtitles did not load", "Sačuvani titl" to "Saved subtitles", "Radi i bez interneta" to "Works offline",
    "Preskoči sponzorisane delove" to "Skip sponsored parts", "I delove bez muzike na YouTube-u, prema servisu SponsorBlock" to "And parts without music on YouTube, using SponsorBlock", "Preskočen označeni deo" to "Skipped a marked part",
    "Uredi podatke" to "Edit details", "Promeni sliku" to "Change picture", "Album" to "Album", "Žanr" to "Genre", "Menja se samo prikaz u MediaCore-u. Fajl ostaje isti." to "Only changes what MediaCore shows. The file stays the same.", "Sačuvaj" to "Save", "Slika nije učitana" to "The picture did not load",
    "Uvezi sa Spotify-ja" to "Import from Spotify", "Tvoje plejliste, bez naloga i reklama" to "Your playlists, without an account or ads", "Tražim pesme: " to "Finding songs: ", "Možeš da zatvoriš ovaj prozor. Pronađene pesme se odmah dodaju u plejlistu." to "You can close this window. Songs are added to the playlist as they are found.", "Zaustavi" to "Stop", "Prikaži plejlistu" to "Show playlist",
    "Pesme se ne preuzimaju sa Spotify-ja. MediaCore čita spisak iz tvoje plejliste i traži iste pesme na YouTube Music-u, gde se slušaju bez naloga." to "Songs are not taken from Spotify. MediaCore reads the list from your playlist and finds the same songs on YouTube Music, where they play without an account.",
    "1. Zatraži svoje podatke" to "1. Request your data", "Na Spotify nalogu izaberi „Account data“. ZIP stiže mejlom za nekoliko dana." to "Choose \"Account data\" in your Spotify account. The ZIP arrives by email in a few days.", "2. Izaberi fajl" to "2. Choose the file", "ZIP ili JSON sa Spotify-ja, CSV iz drugog alata ili TXT sa redovima „Izvođač - Pesma“" to "ZIP or JSON from Spotify, CSV from another tool, or TXT with \"Artist - Song\" lines",
    "Nije pronađeno: " to "Not found: ", "Pronađi pesme" to "Find songs", "Pronađi" to "Find", "Može najviše 1000 pesama odjednom." to "Up to 1000 songs at once.", "Izaberi drugi fajl" to "Choose another file", "Pronađeno pesama: " to "Songs found: ", "U fajlu nema pesama koje mogu da se pročitaju" to "The file has no readable songs", "Spotify link nije pročitan. Upiši naziv pesme." to "The Spotify link could not be read. Type the song title.",
)

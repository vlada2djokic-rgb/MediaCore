package rs.mediacore.alpha
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
private val translations=mapOf(
 "Početna" to "Home","Pretraga" to "Search","Muzika" to "Music","Preuzeto" to "Downloads","Biblioteka" to "Library",
 "Početni miks" to "Home mix","Za tebe" to "For you","Sve" to "All","Omiljeno" to "Favorites","Plejlista" to "Playlist","Najslušanije" to "Top plays","Statistika" to "Statistics","Istorija" to "History","Novo" to "New","Duplikati" to "Duplicates","Zaboravljeno" to "Rediscover",
 "Istraži muziku" to "Discover music","Istraži" to "Explore","Za slušanje i gledanje" to "Listen and watch","＋ Uvezi" to "＋ Import","＋ Skeniraj folder" to "＋ Scan folder","Dodaj fajlove" to "Add files",
 "Pusti sve" to "Play all","▶   Pusti miks" to "▶   Play mix","Vožnja" to "Drive","Režim vožnje" to "Driving mode","Zatvori režim vožnje" to "Close driving mode",
 "Rezervna kopija" to "Backup","Spoji iz kopije" to "Merge backup","Kopija čuva liste i veze do fajlova. Ne sadrži muziku." to "Backup includes lists and file references only.",
 "Sačuvano" to "Saved","Otvori izvor" to "Open source","Osveži" to "Refresh","Otvori" to "Open","Gotovo" to "Done","Zatvori" to "Close","Dodaj" to "Add","Otkaži" to "Cancel","Uvezi tekst" to "Import lyrics","Tekst" to "Lyrics","Uvezi svoj TXT ili LRC fajl." to "Choose your TXT or LRC file.",
 "Red" to "Queue","Red reprodukcije" to "Play queue","Zvuk" to "Sound","Nasumično" to "Shuffle","Ponovi" to "Repeat","Jednu" to "One","Mali prozor" to "Mini window","Ceo ekran" to "Full screen","Isključi tajmer" to "Cancel timer",
 "Samo Wi-Fi" to "Wi-Fi only","Slušanje na uređaju" to "Listening time","Sačuvaj kao MP3" to "Export MP3","Dodaj u omiljene" to "Favorite","Ukloni iz omiljenih" to "Unfavorite","Dodaj u plejlistu" to "Add to playlist","Ukloni iz plejliste" to "Remove from playlist","Dodaj u red reprodukcije" to "Add to queue","Ukloni iz biblioteke" to "Remove from library",
 "Preuzmi" to "Download","Preuzmi epizodu" to "Download episode","＋ Preuzmi fajl" to "＋ Download file","＋ Dodaj stanicu" to "＋ Add station","Napravi" to "Create","Uvezi M3U" to "Import M3U","Izvezi M3U" to "Export M3U","Ostali izvori" to "More sources","Prikaži još" to "Show more",
 "Dostupno je novo izdanje" to "Update available","Veza je prekinuta" to "Connection lost","Pesma, izvođač ili link" to "Song, artist or link","Nova plejlista" to "New playlist","Naziv" to "Name","Još nema stavki u ovom prikazu." to "No items here yet.","Otvori original" to "Open original","Strim nije dostupan" to "Stream unavailable","Bez prelaza" to "Off","Slušalice" to "Headphones","Glas" to "Voice","Ravno" to "Flat","Automatski" to "Auto","M E D I A C O R E    /    M I K S" to "M E D I A C O R E    /    M I X"
)
fun Main.tr(s:String)=if(english)translations[s]?:s else s
private val images=android.util.LruCache<String,android.graphics.Bitmap>(8)
@Composable fun Main.Cover(t:Track,m:Modifier){
 val bmp by produceState(images.get(t.uri),t.uri){
  value=images.get(t.uri)?:artwork(t)?.also{images.put(t.uri,it)}
 }
 val image=bmp
 if(image==null)Art(t,m) else Image(image.asImageBitmap(),t.title,m.clip(RoundedCornerShape(15.dp)),contentScale=ContentScale.Crop)
}

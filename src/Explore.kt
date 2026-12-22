package rs.mediacore.alpha

import android.net.Uri
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.MimeTypes
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL

private val searchLinks=mapOf(
 "YouTube" to "https://www.youtube.com/results?search_query=",
 "SoundCloud" to "https://soundcloud.com/search?q=",
 "Bandcamp" to "https://bandcamp.com/search?q="
)
class Explorer {
 var results by mutableStateOf(listOf<Pipes.Entry>())
 var previous by mutableStateOf(listOf<Pipes.Entry>())
 var selected by mutableStateOf<Pipes.Entry?>(null)
 var options by mutableStateOf(listOf<Pipes.Choice>())
 var title by mutableStateOf("")
 var note by mutableStateOf("")
 var fallback by mutableStateOf("")
 var busy by mutableStateOf(false)
 var job:Job?=null
 val cache=android.util.LruCache<String,List<Pipes.Entry>>(12)
 val pictures=android.util.LruCache<String,ImageBitmap>(20)
 fun run(scope:CoroutineScope,task:suspend ()->Unit){
  job?.cancel()
  note="";busy=true
  job=scope.launch{
   try{task()}
   catch(e:CancellationException){throw e}
   catch(e:Exception){note="Izvor trenutno ne odgovara. Pokušaj ponovo ili otvori original."}
   catch(e:LinkageError){note="Izvor nije kompatibilan sa ovim uređajem. Otvori original."}
   finally{if(isActive)busy=false}
  }
 }
 fun stop(){job?.cancel();busy=false;selected=null;options=emptyList();note=""}
}
fun Main.savedEntries():List<Pipes.Entry>{
 val a=JSONArray(prefs.getString("bookmarks","[]"))
 return List(a.length()){val x=a.getJSONArray(it);Pipes.Entry(x.getString(0),x.getString(1),x.getString(2),x.getString(3),x.getString(4))}
}
fun Main.pin(e:Pipes.Entry){
 val list=savedEntries()
 val add=list.none{it.url==e.url}
 val next=if(add)listOf(e)+list else list.filter{it.url!=e.url}
 val a=JSONArray()
 next.forEach{a.put(JSONArray(listOf(it.title,it.url,it.kind,it.author,it.image)))}
 prefs.edit().putString("bookmarks",a.toString()).apply()
 if(explorer.title=="Sačuvano")explorer.results=next
 msg(if(add)"Sačuvano u internet kolekciji" else "Uklonjeno iz kolekcije")
}
fun Main.playChoice(e:Pipes.Entry,choice:Pipes.Choice){
 val c=controller?:return msg("Plejer se pokreće")
 val t=Track(e.url,e.title,if(choice.video)"Video • Internet" else "Internet")
 onlineTrack=t
 val item=t.item().buildUpon().setUri(choice.url)
 if(choice.hls)item.setMimeType(MimeTypes.APPLICATION_M3U8)
 c.setMediaItem(item.build());c.prepare();c.play();current=t.uri;detail=true
}
@Composable private fun Main.Thumb(e:Pipes.Entry){
 val img by produceState<ImageBitmap?>(explorer.pictures.get(e.image),e.image){
  if(value==null&&e.image.startsWith("https://"))value=withContext(Dispatchers.IO){
   runCatching{
    val con=URL(e.image).openConnection() as javax.net.ssl.HttpsURLConnection
    try{
     con.connectTimeout=5000;con.readTimeout=6000
     val data=con.inputStream.use{input->
      val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
      while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<1500000);out.write(b,0,n)}
      out.toByteArray()
     }
     val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
     BitmapFactory.decodeByteArray(data,0,data.size,opts)
     opts.inSampleSize=(maxOf(opts.outWidth,opts.outHeight)/240).coerceAtLeast(1);opts.inJustDecodeBounds=false
     BitmapFactory.decodeByteArray(data,0,data.size,opts)?.asImageBitmap()?.also{explorer.pictures.put(e.image,it)}
    }finally{con.disconnect()}
   }.getOrNull()
  }
 }
 val m=Modifier.size(88.dp,60.dp).clip(RoundedCornerShape(12.dp))
 val bitmap=img
 if(bitmap!=null)Image(bitmap,null,m,contentScale=ContentScale.Crop) else Art(Track(e.url,e.title,e.kind),m)
}
@Composable fun Main.Explore(query:String){
 val x=explorer
 val scope=rememberCoroutineScope()
 val q=query.trim()
 fun find(service:String){
  x.stop();x.previous=emptyList();x.results=emptyList();x.title=service
  if(service=="Sačuvano"){x.fallback="";x.results=savedEntries();return}
  x.fallback=""
  if(q.isEmpty()){msg("Unesi pojam za pretragu");return}
  x.fallback=searchLinks.getValue(service)+Uri.encode(q)
  val key="$service:$q"
  x.run(scope){
   x.results=x.cache.get(key)?:withContext(Dispatchers.IO){Pipes.search(service,q)}
   if(x.results.isEmpty())x.note="Nema dostupnih rezultata." else x.cache.put(key,x.results)
  }
 }
 fun open(e:Pipes.Entry){
  x.stop()
  if(e.kind=="Snimak"){
   x.selected=e
   x.run(scope){
    x.options=withContext(Dispatchers.IO){Pipes.streams(e.url)}
    if(x.options.isEmpty())x.note="Nema direktnog strima. Otvori originalni plejer."
   }
  }else{
   x.previous=x.results;x.results=emptyList();x.fallback=e.url;x.title=e.title
   x.run(scope){x.results=withContext(Dispatchers.IO){Pipes.open(e)};if(x.results.isEmpty())x.note="Nema dostupnih snimaka."}
  }
 }
 DisposableEffect(Unit){onDispose{x.stop()}}
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   Label("Istraži",20,Color.White,true);Label("NewPipe  •  0.27.2",12,violet)
  }
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
   (listOf("YouTube","Sačuvano","SoundCloud","Bandcamp")).forEach{s->Pill(s,x.title==s){find(s)}}
  }
  if(videoId(q)!=null)Pill("Izaberi audio ili video",true){open(Pipes.Entry("YouTube","https://www.youtube.com/watch?v="+videoId(q),"Snimak","",""))}
  if(x.title.isNotEmpty()){
   Label(x.title+"  ·  "+x.results.size,14,violet,true)
   Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    if(x.previous.isNotEmpty())Pill("‹ Nazad"){x.stop();x.results=x.previous;x.previous=emptyList();x.title="Rezultati";x.fallback=""}
    if(x.fallback.isNotBlank())Pill("Otvori izvor"){web(x.fallback)}
    if(x.title in searchLinks)Pill("Osveži"){x.cache.evictAll();find(x.title)}
    Pill("Zatvori"){x.stop();x.results=emptyList();x.title=""}
   }
  }
  if(x.selected==null){
   if(x.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
   if(x.note.isNotEmpty())Text(x.note,color=muted)
  }
  var count by remember(x.results){mutableIntStateOf(8)}
  x.results.take(count).forEach{e->key(e.url){
   Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(panel).clickable{open(e)}.padding(9.dp),verticalAlignment=Alignment.CenterVertically){
    Thumb(e)
    Column(Modifier.weight(1f).padding(horizontal=10.dp)){
     Text(e.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold,fontSize=14.sp,color=Color.White)
     Label(listOf(e.kind,e.author).filter{it.isNotBlank()}.joinToString(" • "),11,violet)
    }
    TextButton({pin(e)},Modifier.width(42.dp),contentPadding=PaddingValues(0.dp)){Text(if(x.title=="Sačuvano")"−" else "＋",fontSize=21.sp)}
   }
  }}
  if(count<x.results.size)Pill("Prikaži još"){count+=8}
 }
 x.selected?.let{e->
  AlertDialog(onDismissRequest={x.stop()},title={Text(e.title,maxLines=2,overflow=TextOverflow.Ellipsis)},text={
   Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
    if(x.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(x.note.isNotEmpty())Text(x.note)
    if(videoId(e.url)!=null)Pill("YouTube plejer"){x.stop();controller?.pause();yt=videoId(e.url)!!}
    if(x.options.isNotEmpty())Text(tr("Preuzimaj samo sadržaj za koji imaš dozvolu."),fontSize=12.sp,color=muted)
    if(x.options.isNotEmpty()){
     val metered=getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
     val candidates=x.options
     val auto=if(metered)candidates.filter{!it.video}.minByOrNull{kotlin.math.abs((it.label.substringBefore(" ").toIntOrNull()?:128)-96)}
       else candidates.firstOrNull{it.hls}?:candidates.firstOrNull{it.video}?:candidates.lastOrNull()
     val selected=auto?:candidates.first()
     Pill(tr("Automatski")+" • "+selected.label,true){playChoice(e,selected);x.stop()}
    }
    x.options.forEach{choice->
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
      TextButton({playChoice(e,choice);x.stop()},Modifier.weight(1f)){Text((if(choice.video)"▶ Video " else "♫ Audio ")+choice.label)}
      if(!choice.hls)TextButton({enqueue(Uri.parse(choice.url),e.title,choice.ext,choice.video);x.stop();page=3}){Text(tr("Preuzmi"))}
     }
    }
   }
  },confirmButton={TextButton({web(e.url)}){Text(tr("Otvori izvor"))}},dismissButton={TextButton({x.stop()}){Text(tr("Zatvori"))}})
 }
}

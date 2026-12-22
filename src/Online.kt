package rs.mediacore.alpha
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.*
import java.net.URL
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

fun Main.web(url:String){
 if(Uri.parse(url).scheme!="https")return
 runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{msg("Nema odgovarajuće aplikacije")}
}
fun fetch(address:String):String{
 require(address.startsWith("https://"))
 val con=URL(address).openConnection() as javax.net.ssl.HttpsURLConnection
 con.connectTimeout=10000;con.readTimeout=15000;con.setRequestProperty("User-Agent","MediaCore/1.0 Android")
 try{
  return con.inputStream.bufferedReader().use{reader->
   val b=CharArray(8192);val data=StringBuilder()
   while(true){val n=reader.read(b);if(n<0)break;require(data.length+n<4000000);data.append(b,0,n)}
   data.toString()
  }
 }finally{con.disconnect()}
}
fun feed(xml:String):List<Track>{
 val x=Xml.newPullParser()
 x.setInput(xml.reader())
 val items=mutableListOf<Track>()
 var active=false;var title="";var url=""
 while(x.eventType!=XmlPullParser.END_DOCUMENT&&items.size<60){
  if(x.eventType==XmlPullParser.START_TAG)when(x.name){
   "item"->{active=true;title="";url=""}
   "title"->if(active)title=x.nextText()
   "enclosure"->if(active)url=x.getAttributeValue(null,"url")?:""
  }
  if(x.eventType==XmlPullParser.END_TAG&&x.name=="item"){
   if(url.startsWith("https://"))items.add(Track(url,title.ifBlank{"Epizoda"},"Podcast"))
   active=false
  }
  x.next()
 }
 return items
}
fun online(kind:String,q:String,key:String):List<Track>{
 val s=Uri.encode(q.trim())
 if(kind=="RSS")return feed(fetch(q.trim()))
 if(kind=="Radio"){
  val a=JSONArray(fetch("https://de1.api.radio-browser.info/json/stations/search?hidebroken=true&limit=50&order=clickcount&reverse=true&name=$s"))
  return List(a.length()){val o=a.getJSONObject(it);Track(o.optString("url_resolved"),o.optString("name"),kind)}.filter{it.uri.startsWith("https://")}
 }
 if(kind=="YouTube"){
  val a=JSONObject(fetch("https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=15&q=$s&key="+Uri.encode(key))).getJSONArray("items")
  return List(a.length()){val o=a.getJSONObject(it);Track("https://www.youtube.com/watch?v="+o.getJSONObject("id").getString("videoId"),o.getJSONObject("snippet").getString("title"),kind)}
 }
 if(kind=="Podcast"){
  val a=JSONObject(fetch("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=20&term=$s")).getJSONArray("results")
  return List(a.length()){val o=a.getJSONObject(it);Track(o.optString("feedUrl"),o.optString("collectionName"),"RSS")}.filter{it.uri.startsWith("https://")}
 }
 val a=JSONObject(fetch("https://sepiasearch.org/api/v1/search/videos?search=$s&count=15")).getJSONArray("data")
 return List(a.length()){val o=a.getJSONObject(it);Track(o.getString("url"),o.getString("name"),"PeerTube")}.filter{it.uri.startsWith("https://")}
}
@Composable fun Main.Discover(query:String){
 val scope=rememberCoroutineScope()
 var items by remember{mutableStateOf(listOf<Track>())}
 var note by remember{mutableStateOf("")}
 var job by remember{mutableStateOf<Job?>(null)}
 fun search(kind:String,text:String=query){
  if(text.isBlank()&&kind!="Radio"){msg("Unesi pojam u pretragu");return}
  val term=Uri.encode(text.trim())
  val links=mapOf("YouTube" to "https://www.youtube.com/results?search_query=","YT Music" to "https://music.youtube.com/search?q=","SoundCloud" to "https://soundcloud.com/search?q=","Bandcamp" to "https://bandcamp.com/search?q=","Spotify" to "https://open.spotify.com/search/")
  if(kind in links&&!(kind=="YouTube"&&youtubeKey.isNotBlank())){web(links.getValue(kind)+term);return}
  job?.cancel()
  job=scope.launch{
   note="Tražim • $kind";items=emptyList()
   try{items=withContext(Dispatchers.IO){online(kind,text,youtubeKey)};note=if(items.isEmpty())"Nema rezultata" else "$kind • ${items.size}"}
   catch(e:CancellationException){throw e}
   catch(e:Exception){note="Izvor nije dostupan. Proveri mrežu, adresu ili API ključ."}
  }
 }
 Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
  Label("Ostali izvori",16,violet,true)
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
   listOf("Radio","Podcast","PeerTube","RSS","YT Music","Spotify").forEach{kind->Pill(kind){search(kind)}};if(youtubeKey.isNotBlank())Pill("YouTube API"){search("YouTube")}
  }
  val id=videoId(query)
  if(id!=null)Pill("▶   Gledaj u MediaCore • YouTube",true){controller?.pause();yt=id}
  else if(query.startsWith("https://"))Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
   Pill("Otvori link"){web(query)}
   Pill("Pusti direktan audio"){val t=Track(query,Uri.parse(query).host?:"Strim","Radio");add(t);start(t,listOf(t))}
  }
  if(note.isNotBlank())Text(note,color=muted)
  items.forEach{r->
   Row(Modifier.fillMaxWidth()){
    Info(r,Modifier.weight(1f).clickable{
     when(r.type){
      "RSS"->search("RSS",r.uri)
      "YouTube"->{controller?.pause();yt=videoId(r.uri)?:""}
      "PeerTube"->web(r.uri)
      else->{add(r);start(r,listOf(r))}
     }
    }.padding(vertical=9.dp))
    TextButton({when(r.type){
     "RSS"->search("RSS",r.uri)
     "Radio","Podcast"->{add(r);msg("Dodato u biblioteku")}
     "YouTube"->{controller?.pause();yt=videoId(r.uri)?:""}
     else->web(r.uri)
    }}){Text(when(r.type){"Radio","Podcast"->"＋";"RSS"->"Epizode";else->"Otvori"})}
   }
  }
 }
}

fun videoId(raw:String):String?{
 val link=raw.split(Regex("\\s+")).firstOrNull{it.startsWith("https://")}?:return null
 val u=Uri.parse(link)
 val id=when(u.host?.lowercase()){
  "youtu.be"->u.pathSegments.firstOrNull()
  "youtube.com","m.youtube.com","www.youtube.com","music.youtube.com"->u.getQueryParameter("v")?:if(u.pathSegments.firstOrNull() in listOf("shorts","live","embed"))u.pathSegments.getOrNull(1) else null
  else->null
 }
 return id?.takeIf{it.matches(Regex("[a-zA-Z0-9_-]{11}"))}
}
@Composable fun Main.YouTube(id:String){
 val view=remember(id){
  android.webkit.WebView(this).apply{
   settings.javaScriptEnabled=true
   settings.domStorageEnabled=true
   settings.allowFileAccess=false
   settings.allowContentAccess=false
   settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
   webViewClient=object:android.webkit.WebViewClient(){
    override fun shouldOverrideUrlLoading(v:android.webkit.WebView,r:android.webkit.WebResourceRequest):Boolean{
     if(!r.isForMainFrame)return false
     if(r.hasGesture()&&r.url.scheme=="https")web(r.url.toString())
     return true
    }
   }
   loadDataWithBaseURL("https://${this@YouTube.packageName}/","""<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="margin:0;background:black"><iframe title="YouTube" width="100%" height="100%" style="position:absolute;border:0" src="https://www.youtube.com/embed/$id?playsinline=1" allow="encrypted-media; picture-in-picture" allowfullscreen></iframe></body>""","text/html","UTF-8",null)
  }
 }
 DisposableEffect(view){onDispose{view.stopLoading();view.destroy()}}
 Column(Modifier.fillMaxSize()){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   TextButton({yt=""}){Text(tr("‹ Nazad"))}
   TextButton({yt="";web("https://www.youtube.com/watch?v=$id")}){Text(tr("Otvori u YouTube-u"))}
  }
  androidx.compose.ui.viewinterop.AndroidView(factory={view},modifier=Modifier.fillMaxWidth().weight(1f))
 }
}

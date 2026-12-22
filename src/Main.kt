package rs.mediacore.alpha
import android.app.PictureInPictureParams
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.SurfaceView
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File

data class Track(val uri:String,val title:String,val type:String){
 fun item()=MediaItem.Builder().setUri(uri).setMediaId(uri).setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("MediaCore • $type").setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()
}
val violet=Color(0xffb29aff)
val muted=Color(0xffacabc0)
val panel=Color(0xff1c1b29)
val bg=Color(0xff0b0b13)
val palettes=listOf(0xff663abcL,0xff006876L,0xffbc4b56L,0xff3252acL,0xff783652L)
class Main:ComponentActivity(){
 var loaded by mutableStateOf(false)
 var lastStored:List<Track>?=null
 var english by mutableStateOf(false)
 var hero by mutableStateOf(true)
 var shared by mutableStateOf("")
 var lyricsFor by mutableStateOf<Track?>(null)
 val saveBackup=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){it?.let{u->backup(u)}}
 val importBackup=registerForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{u->restore(u)}}
 val lyricImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){u->
  val t=lyricsFor
  if(t!=null&&u!=null)runCatching{
   val buf=CharArray(65536)
   val size=contentResolver.openInputStream(u)!!.bufferedReader().use{it.read(buf)}
   require(size>0)
   prefs.edit().putString("words"+t.uri,String(buf,0,size)).apply();tagVersion++
  }.onFailure{msg("Tekst nije učitan")}
 }
 override fun onNewIntent(i:Intent){super.onNewIntent(i);setIntent(i);if(i.action==Intent.ACTION_SEND){
  shared=i.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.take(1000)?:"";page=1;detail=false;yt=""
 }}
 var captions by mutableStateOf("")
 var tagVersion by mutableIntStateOf(0)
 var release by mutableStateOf("")
 val folder=registerForActivityResult(ActivityResultContracts.OpenDocumentTree()){it?.let{u->indexTree(u)}}
 val explorer=Explorer()
 var failedOnline by mutableStateOf("")
 var onlineTrack by mutableStateOf<Track?>(null)
 var yt by mutableStateOf("")
 override fun onPause(){yt="";super.onPause()}
 var busy by mutableStateOf(false)
 var status by mutableStateOf("")
 var wifi by mutableStateOf(false)
 var youtubeKey by mutableStateOf("")
 var exportTrack:Track?=null
 var rate=192
 var activeList by mutableStateOf("Moja plejlista")
 var names by mutableStateOf(listOf("Moja plejlista"))
 val export=registerForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")){uri->
  val t=exportTrack
  if(uri!=null&&t!=null)convert(t,uri,rate)
 }
 val writeList=registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")){u->
  if(u!=null)runCatching{contentResolver.openOutputStream(u)!!.bufferedWriter().use{out->
   out.appendLine("#EXTM3U");mix.forEach{uri->songs.find{it.uri==uri}?.let{out.appendLine("#EXTINF:-1,"+it.title.replace("\n"," "));out.appendLine(uri)}}
  };msg("Plejlista sačuvana")}.onFailure{msg("Izvoz nije uspeo")}
 }
 val readList=registerForActivityResult(ActivityResultContracts.OpenDocument()){u->
  if(u!=null)runCatching{
   contentResolver.openInputStream(u)!!.bufferedReader().useLines{lines->
    var title=""
    val entries=mutableListOf<String>()
    lines.take(10000).forEach{l->
     val v=l.trim()
     if(v.startsWith("#EXTINF"))title=v.substringAfter(",")
     else if(v.isNotBlank()&&!v.startsWith("#")){
      val found=songs.find{it.uri==v||it.title==v.substringAfterLast('/')}
      if(found!=null)entries.add(found.uri)
      else if(v.startsWith("https://")){songs.add(Track(v,title.ifBlank{v.take(50)},"Radio"));entries.add(v)}
      title=""
     }
    }
    mix=(mix+entries).distinct();save();msg("Učitano: "+entries.size)
   }
  }.onFailure{msg("Greška pri uvozu")}
 }
 fun chooseList(n:String){
  activeList=n;names=(names+n).distinct()
  val a=JSONArray(prefs.getString("list:$n","[]"))
  mix=List(a.length()){a.getString(it)};save()
 }
 val prefs by lazy {getSharedPreferences("library",0)}
 val songs=mutableStateListOf<Track>()
 var hearts by mutableStateOf(setOf<String>())
 var mix by mutableStateOf(listOf<String>())
 var page by mutableIntStateOf(0)
 var detail by mutableStateOf(false)
 var pip by mutableStateOf(false)
 var dark by mutableStateOf(false)
 var current by mutableStateOf("")
 var playing by mutableStateOf(false)
 var pos by mutableLongStateOf(0L)
 var duration by mutableLongStateOf(0L)
 val sleepHandler=android.os.Handler(android.os.Looper.getMainLooper())
 val pauseLater=Runnable{controller?.pause()}
 var ratio by mutableFloatStateOf(1.78f)
 var controller by mutableStateOf<MediaController?>(null)
 val future by lazy {MediaController.Builder(this,SessionToken(this,ComponentName(this,Playback::class.java))).buildAsync()}
 val demo by lazy {Track("android.resource://$packageName/"+R.raw.aurora,"Aurora","MediaCore • MP3")}
 fun msg(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
 fun save(){
  persistTracks()
  prefs.edit().putString("active",activeList).putStringSet("lists",names.toSet()).putString("list:$activeList",JSONArray(mix).toString()).putStringSet("hearts",hearts).putString("mix",JSONArray(mix).toString()).putBoolean("dark",dark).apply()
 }
 fun add(t:Track){if(songs.none{it.uri==t.uri})songs.add(t);save()}
 fun read(u:Uri):Track{
  val name=contentResolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:u.lastPathSegment?:"Snimak"
  return Track(u.toString(),name,if(contentResolver.getType(u)?.startsWith("video")==true)"Video" else "Muzika")
 }
 val pick=registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
  Thread{
   val found=uris.mapNotNull{u->runCatching{contentResolver.takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);read(u)}.getOrNull()}
   runOnUiThread{songs.addAll(found.distinctBy{it.uri}.filter{t->songs.none{it.uri==t.uri}});save();indexTags(found);page=4;if(found.size<uris.size)msg("Neki fajlovi nisu dostupni")}
  }.start()
 }
 fun browse()=pick.launch(arrayOf("audio/*","video/*"))
 override fun onCreate(b:Bundle?){
  super.onCreate(b)
  if(intent.action==Intent.ACTION_SEND){page=1;shared=intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.take(1000)?:""}
  wifi=prefs.getBoolean("wifi",false)
  activeList=prefs.getString("active","Moja plejlista")!!
  names=prefs.getStringSet("lists",names.toSet())!!.toList()
  val endpoint=prefs.getString("updates","")!!
  if(endpoint.isNotBlank()&&System.currentTimeMillis()-prefs.getLong("checked",0)>86400000)checkRelease(endpoint)
  songs.add(demo)
  english=prefs.getBoolean("english",false);hero=prefs.getBoolean("hero",true)
  loadDatabase()
  hearts=prefs.getStringSet("hearts",emptySet())!!.toSet()
  val m=JSONArray(prefs.getString("mix","[]"));mix=List(m.length()){m.getString(it)}
  dark=prefs.getBoolean("dark",false)
  current=prefs.getString("last",demo.uri)!!
  future.addListener({
   if(!isDestroyed)runCatching{
    val c=future.get()
    controller=c
    c.addListener(object:Player.Listener{
     override fun onCues(group:androidx.media3.common.text.CueGroup){captions=group.cues.mapNotNull{it.text}.joinToString("\n")}
     override fun onPlayerError(error:PlaybackException){
      val id=c.currentMediaItem?.mediaId
      if(error.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED||error.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT){msg(tr("Veza je prekinuta"));return}
      if(id!=null&&id==onlineTrack?.uri)failedOnline=id
      else msg("Ne mogu da otvorim snimak. Proveri fajl ili vezu.")
     }
     override fun onVideoSizeChanged(v:VideoSize){if(v.height>0)ratio=v.width.toFloat()/v.height}
    })
   }.onFailure{msg("Plejer nije dostupan")}
  },mainExecutor)
  setContent{MaterialTheme(colorScheme=darkColorScheme(primary=violet,background=bg,surface=panel)){App()}}
 }
 override fun onPictureInPictureModeChanged(value:Boolean,config:android.content.res.Configuration){super.onPictureInPictureModeChanged(value,config);pip=value}
 override fun onStop(){super.onStop();prefs.edit().putString("last",current).putLong("pos",pos).apply()}
 override fun onDestroy(){sleepHandler.removeCallbacks(pauseLater);MediaController.releaseFuture(future);super.onDestroy()}
 fun start(t:Track,queue:List<Track>,offset:Long=0){
  val c=controller?:return msg("Plejer se pokreće")
  val source=queue.ifEmpty{listOf(t)}
  val index=source.indexOf(t).coerceAtLeast(0)
  val q=if(source.size>300)source.drop(index).take(300) else source
  c.setMediaItems(q.map{it.item()},q.indexOf(t).coerceAtLeast(0),offset)
  c.prepare();c.play();current=t.uri;detail=true
 }
 fun toggle(t:Track){
  val c=controller?:return
  if(c.currentMediaItem==null)start(t,songs.toList(),if(prefs.getString("last","")==t.uri)prefs.getLong("pos",0) else 0)
  else if(c.isPlaying||c.playWhenReady&&c.playbackState==Player.STATE_BUFFERING)c.pause()
  else {if(c.playbackState==Player.STATE_ENDED)c.seekTo(0);if(c.playbackState==Player.STATE_IDLE)c.prepare();c.play()}
 }
 @Composable fun Art(t:Track,mod:Modifier){
  val color=Color(palettes[(t.title.hashCode() and Int.MAX_VALUE)%palettes.size])
  Canvas(mod.clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(color,Color(0xff191432))))){
   val w=size.width;val h=size.height
   drawCircle(Color(0xffffc89c),h*.23f,Offset(w*.69f,h*.37f))
   repeat(4){i->
    val path=Path().apply{moveTo(0f,h);lineTo(0f,h*(.4f+i*.14f));cubicTo(w*.32f,h*(.12f+i*.21f),w*.55f,h*(1.1f-i*.1f),w,h*(.34f+i*.16f));lineTo(w,h);close()}
    drawPath(path,if(i%2==0)color.copy(alpha=.85f) else Color(0xaa100d2c))
   }
  }
 }
 @Composable fun Label(s:String,size:Int=16,color:Color=Color.White,bold:Boolean=false){
  Text(tr(s),fontSize=size.sp,color=color,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
 @Composable fun Pill(s:String,on:Boolean=false,action:()->Unit){
  Box(Modifier.clip(CircleShape).background(if(on)Color(0xff7448d8) else panel).clickable{action()}.padding(15.dp,11.dp)){Label(s,14)}
 }
 @Composable fun Info(t:Track,mod:Modifier){
  Column(mod){Label(t.title,15,Color.White,true);Label(if(tagVersion>=0)tags(t).ifBlank{t.type} else t.type,12,muted)}
 }
 @Composable fun App(){
  if(!loaded){Box(Modifier.fillMaxSize().background(bg),contentAlignment=Alignment.Center){if(status.isEmpty())CircularProgressIndicator() else Text(status)};return}
  val c=controller
  var q by remember(shared){mutableStateOf(shared)}
  var studio by remember{mutableStateOf(false)}
  var drive by remember{mutableStateOf(false)}
  var listName by remember{mutableStateOf("")}
  var mp3 by remember{mutableStateOf<Track?>(null)}
  var cat by remember{mutableStateOf("Sve")}
  var option by remember{mutableStateOf<Track?>(null)}
  var link by remember{mutableStateOf(false)}
  var settings by remember{mutableStateOf(false)}
  var url by remember{mutableStateOf("")}
  var name by remember{mutableStateOf("")}
  val labels=listOf("Početna","Pretraga","Muzika","Preuzeto","Biblioteka")
  LaunchedEffect(c){if(c!=null)while(true){
   c.currentMediaItem?.let{current=it.mediaId}
   playing=c.isPlaying;pos=c.currentPosition.coerceAtLeast(0);duration=c.duration.coerceAtLeast(0);delay(350)
  }}
  val t=onlineTrack?.takeIf{it.uri==current}?:songs.firstOrNull{it.uri==current}?:demo
  BackHandler(yt.isNotBlank()||drive||detail||page!=0){if(yt.isNotBlank())yt="" else if(drive)drive=false else if(detail)detail=false else page=0}
  val queue=when(page){
   0->if(cat=="Za tebe")smart(cat) else songs.filter{cat=="Sve"||it.type==cat||cat=="Video"&&it.type.startsWith("Video")||cat=="Muzika"&&it==demo}
   1->songs.filter{lookup(it,q)}
   2->songs.filter{it.type=="Muzika"||it.type=="Preuzeto"||it==demo}
   3->songs.filter{it.type=="Preuzeto"||it.type=="Video offline"}
   else->when(cat){
    "Duplikati","Zaboravljeno","Novo","Za tebe"->smart(cat)
    "Najslušanije"->songs.filter{prefs.getInt("plays"+it.uri,0)>0}.sortedByDescending{prefs.getInt("plays"+it.uri,0)}
    "Istorija"->songs.filter{prefs.getLong("time"+it.uri,0)>0}.sortedByDescending{prefs.getLong("time"+it.uri,0)}
    "Omiljeno"->songs.filter{it.uri in hearts}
    "Plejlista"->mix.mapNotNull{uri->songs.find{it.uri==uri}}
    else->songs.toList()
   }
  }
  Column(Modifier.fillMaxSize().background(if(dark)Color.Black else bg).safeDrawingPadding().imePadding()){
   if(yt.isNotBlank())YouTube(yt) else if(drive&&c!=null)Drive(t,c){drive=false} else if(detail&&c!=null)PlayerView(t,c){option=t}
   else {
    Row(Modifier.fillMaxWidth().padding(18.dp,10.dp),verticalAlignment=Alignment.CenterVertically){
     Label("▥ ",26,violet,true);Label("Media",24,Color.White,true);Label("Core",24,violet,true)
     Spacer(Modifier.weight(1f));Pill("＋ Uvezi"){browse()};TextButton({settings=true}){Label("⚙",22)}
    }
    if(release.isNotBlank())TextButton({openRelease()}){Text(tr("Dostupno je novo izdanje"))}
    if(status.isNotBlank())Text(status,color=violet,modifier=Modifier.padding(horizontal=18.dp).clickable{if(!busy)status=""})
    var drag by remember{mutableFloatStateOf(0f)}
    key(page,cat){
     LazyColumn(Modifier.weight(1f).fillMaxWidth().pointerInput(page){detectHorizontalDragGestures(onDragStart={drag=0f},onDragEnd={if(kotlin.math.abs(drag)>95.dp.toPx()){page=(page+if(drag<0)1 else -1).coerceIn(0,4);cat="Sve"}}){_,dx->drag+=dx}},contentPadding=PaddingValues(horizontal=17.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
      if(page!=0)item{Label(labels[page],27,Color.White,true)}
      if(page==1)item{OutlinedTextField(q,{q=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text(tr("Pesma, izvođač ili link"))})}
      if(page==1)item{Explore(q)}
      if(page==1)item{Discover(q)}
      if(page==4)item{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){Pill("＋ Skeniraj folder",true){folder.launch(null)};Pill("Dodaj fajlove"){browse()}}}
      if(page==3)item{Jobs()}
      if(page==4&&cat=="Statistika")item{Statistics()}
      if(page==4&&cat=="Plejlista")item{
       Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){names.forEach{n->Pill(n,n==activeList){chooseList(n)}}}
        OutlinedTextField(listName,{listName=it.take(40)},singleLine=true,label={Text(tr("Nova plejlista"))})
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
         Pill("Napravi",true){if(listName.isNotBlank()){chooseList(listName.trim());listName=""}}
         Pill("Uvezi M3U"){readList.launch(arrayOf("*/*"))}
         Pill("Izvezi M3U"){writeList.launch("$activeList.m3u")}
        }
       }
      }
      if(page==0||page==4)item{
       Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        val cats=if(page==0)listOf("Sve","Za tebe","Muzika","Video","Radio","Podcast") else listOf("Sve","Omiljeno","Plejlista","Statistika","Istorija","Najslušanije","Novo","Duplikati","Zaboravljeno")
        cats.forEach{s->Pill(s,cat==s){cat=s}}
       }
      }
      if(page==0&&cat=="Sve")item{
       Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(0xff312365),Color(0xff123948)))).clickable{page=1}.padding(17.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){Label("Istraži muziku",21,Color.White,true);Label("YouTube   •   Radio   •   Podcast",13,Color(0xffadedef))}
        Label("→",26,Color.White,true)
       }
      }
      if(page==0&&cat=="Sve"&&hero)item{
       val t=songs.firstOrNull{it.uri==current}?:demo
       Box(Modifier.fillMaxWidth().height(183.dp).clickable{start(t,songs.toList())}){
        Cover(t,Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Brush.horizontalGradient(listOf(Color(0xe51b0e35),Color.Transparent))).padding(19.dp),verticalArrangement=Arrangement.SpaceBetween){
         Label("M E D I A C O R E    /    M I K S",11,violet,true)
         Label(t.title,26,Color.White,true)
         Label(t.type,13)
         Pill("▶   Pusti miks",true){start(t,songs.toList())}
        }
       }
      }
      if(page==0)item{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
       Pill("Audio Studio"){studio=true};Pill("Vožnja"){drive=true};Pill("Internet"){page=1};Pill("Plejlista"){page=4;cat="Plejlista"}
      }}
      if(page==3||page==0&&cat=="Radio")item{
       Text(if(page==3)"Direktan HTTPS link do audio ili video fajla. Koristi izvore koji dozvoljavaju preuzimanje." else "Dodaj direktnu HTTPS adresu radio-strima.",color=muted,fontSize=14.sp)
       Spacer(Modifier.height(10.dp));Pill(if(page==3)"＋ Preuzmi fajl" else "＋ Dodaj stanicu",true){link=true}
      }
      item{Row(verticalAlignment=Alignment.CenterVertically){
       Label(if(page==0)"Za slušanje i gledanje" else "Stavke  ·  ${queue.size}",17,Color.White,true)
       Spacer(Modifier.weight(1f))
       if(queue.isNotEmpty())TextButton({start(queue.first(),queue)}){Text(tr("Pusti sve"))}
      }}
      items(queue,key={it.uri}){s->
       Row(Modifier.fillMaxWidth().clickable{start(s,queue)},verticalAlignment=Alignment.CenterVertically){
        Cover(s,Modifier.size(54.dp));Info(s,Modifier.weight(1f).padding(horizontal=12.dp))
        if(current==s.uri&&playing)Label("▥",18,violet)
        TextButton({option=s}){Label("•••",15,muted)}
       }
      }
      if(queue.isEmpty())item{Label("Još nema stavki u ovom prikazu.",14,muted)}
      if(page==0&&songs.size==1)item{Text(tr("Za početak pusti melodiju Aurora ili izaberi svoje pesme i video-snimke preko dugmeta Uvezi."),color=muted,fontSize=14.sp)}
     }
    }
    Row(Modifier.padding(10.dp,5.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xff31264c)).clickable{detail=true}.padding(9.dp),verticalAlignment=Alignment.CenterVertically){
     val pulse=rememberInfiniteTransition(label="Now playing")
     val zoom by pulse.animateFloat(0.93f,1f,infiniteRepeatable(tween(950),RepeatMode.Reverse),label="Pulse")
     Cover(t,Modifier.size(43.dp).scale(if(playing)zoom else 1f));AnimatedContent(t,Modifier.weight(1f),label="Track"){track->Info(track,Modifier.padding(horizontal=10.dp))}
     TextButton({toggle(t)}){Label(if(playing)"Ⅱ" else "▶",20)}
     TextButton({c?.seekToNextMediaItem()}){Label("▶│",15)}
    }
    Row(Modifier.fillMaxWidth().padding(bottom=9.dp)){
     labels.forEachIndexed{i,s->Column(Modifier.weight(1f).clickable{page=i;cat="Sve"}.padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally){
      val color=if(i==page)violet else muted
      Label(listOf("⌂","⌕","♫","↓","▥")[i],22,color,true);Label(s,11,color)
     }}
    }
   }
  }
  if(option!=null&&option==onlineTrack){
   val s=option!!
   AlertDialog(onDismissRequest={option=null},title={Text(s.title)},text={Text(tr("Sačuvaj originalni link kako bi pri sledećem otvaranju dobio aktuelne strimove."))},confirmButton={TextButton({pin(Pipes.Entry(s.title,s.uri,"Snimak","",""));option=null}){Text(tr("Sačuvaj / ukloni"))}},dismissButton={TextButton({web(s.uri);option=null}){Text(tr("Otvori izvor"))}})
  }else option?.let{s->
   AlertDialog(onDismissRequest={option=null},title={Label(s.title,18)},text={Column(Modifier.verticalScroll(rememberScrollState())){
    if(!s.uri.startsWith("https://"))TextButton({option=null;mp3=s}){Text(tr("Sačuvaj kao MP3"))}
    if(s.type=="Podcast")TextButton({enqueue(Uri.parse(s.uri),s.title);option=null;page=3;detail=false}){Text(tr("Preuzmi epizodu"))}
    Text("Plejlista • "+activeList,color=muted)
    TextButton({hearts=if(s.uri in hearts)hearts-s.uri else hearts+s.uri;save();option=null}){Text(tr(if(s.uri in hearts)"Ukloni iz omiljenih" else "Dodaj u omiljene"))}
    TextButton({mix=if(s.uri in mix)mix-s.uri else mix+s.uri;save();option=null}){Text(tr(if(s.uri in mix)"Ukloni iz plejliste" else "Dodaj u plejlistu"))}
    TextButton({c?.addMediaItem(s.item());option=null}){Text(tr("Dodaj u red reprodukcije"))}
    if(s!=demo&&s.type!="Preuzeto"&&s.type!="Video offline")TextButton({songs.remove(s);mix=mix-s.uri;hearts=hearts-s.uri;save();option=null}){Text(tr("Ukloni iz biblioteke"))}
   }},confirmButton={TextButton({option=null}){Text(tr("Zatvori"))}})
  }
  if(failedOnline.isNotBlank())AlertDialog(onDismissRequest={failedOnline=""},title={Text(tr("Strim nije dostupan"))},text={Text(tr("Servis je odbio ili prekinuo vezu. Probaj drugi kvalitet ili otvori originalni plejer."))},confirmButton={
   TextButton({val address=failedOnline;failedOnline="";val id=videoId(address);if(id!=null){controller?.pause();yt=id}else web(address)}){Text(tr("Otvori original"))}
  },dismissButton={TextButton({failedOnline="";detail=false;page=1}){Text(tr("Pretraga"))}})
  if(studio)Studio{studio=false}
  mp3?.let{x->AlertDialog(onDismissRequest={mp3=null},title={Text(tr("Izvoz u MP3"))},text={Column{
   Text(tr("Izaberi kvalitet. Ostavi aplikaciju otvorenu do završetka."))
   listOf(128,192,256,320).forEach{b->TextButton({if(!busy){rate=b;exportTrack=x;export.launch(x.title.substringBeforeLast('.')+".mp3");mp3=null}else msg("Sačekaj prethodnu konverziju")}){Text("$b kbps")}}
  }},confirmButton={TextButton({mp3=null}){Text(tr("Zatvori"))}})}
  if(settings)AlertDialog(onDismissRequest={settings=false},title={Text(tr("MediaCore 1.0"))},text={Column(Modifier.verticalScroll(rememberScrollState())){
   TextButton({settings=false;studio=true}){Text(tr("Audio Studio"))}
   TextButton({settings=false;drive=true}){Text(tr("Režim vožnje"))}
   OutlinedTextField(youtubeKey,{youtubeKey=it.trim()},singleLine=true,label={Text(tr("YouTube API ključ"))},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
   Text(tr("Opcioni ključ za zvaničnu API pretragu. NewPipe radi bez ključa."),fontSize=13.sp)
   Row(verticalAlignment=Alignment.CenterVertically){Text(tr("English     "));Switch(english,{english=it;prefs.edit().putBoolean("english",it).apply()})}
   Row(verticalAlignment=Alignment.CenterVertically){Text(tr("Početni miks")+"   ");Switch(hero,{hero=it;prefs.edit().putBoolean("hero",it).apply()})}
   TextButton({saveBackup.launch("MediaCore-backup.json")}){Text(tr("Rezervna kopija"))}
   TextButton({importBackup.launch(arrayOf("application/json","text/plain"));settings=false}){Text(tr("Spoji iz kopije"))}
   Text(tr("Kopija čuva liste i veze do fajlova. Ne sadrži muziku."),fontSize=12.sp)
   Updates()
   Text(tr("MediaCore • GPLv3 • NewPipeExtractor v0.27.2"),fontSize=12.sp)
   Text(tr("MP3 • Jump3r 1.0.5 • LGPL 2.1+"),fontSize=12.sp)
   TextButton({web("https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/")}){Text(tr("Izvorni kod MP3 biblioteke"))}
   Row(verticalAlignment=Alignment.CenterVertically){Text(tr("AMOLED crna   "));Switch(dark,{dark=it;save()})}
   Text(tr("Lokalna biblioteka • Bez naloga"),fontSize=13.sp)
  }},confirmButton={TextButton({settings=false}){Text(tr("Gotovo"))}})
  if(link)AlertDialog(onDismissRequest={link=false},title={Text(if(page==3)"Preuzimanje" else "Internet radio")},text={Column{
   OutlinedTextField(name,{name=it},label={Text(tr("Naziv"))},singleLine=true)
   OutlinedTextField(url,{url=it},label={Text(tr("https://…"))},singleLine=true)
  }},confirmButton={TextButton({
   val u=Uri.parse(url.trim())
   if(u.scheme!="https"||u.host.isNullOrEmpty()||name.isBlank())msg("Unesi naziv i HTTPS link")
   else{if(page==3)enqueue(u,name) else add(Track(u.toString(),name,"Radio"));name="";url="";link=false}
  }){Text(tr("Dodaj"))}},dismissButton={TextButton({link=false}){Text(tr("Otkaži"))}})
 }
 fun stamp(v:Long)="%d:%02d".format(v/60000,v/1000%60)
 @Composable fun PlayerView(t:Track,c:MediaController,options:()->Unit){
  var shuffle by remember{mutableStateOf(c.shuffleModeEnabled)}
  var repeat by remember{mutableIntStateOf(c.repeatMode)}

  var queueOpen by remember{mutableStateOf(false)}
  var full by remember{mutableStateOf(false)}
  val video=t.type.startsWith("Video")
  if(queueOpen)Queue(c){queueOpen=false}
  BackHandler(full){full=false}
  val cover by produceState<android.graphics.Bitmap?>(null,t.uri){value=null;if(!video)value=artwork(t)}
  val compact=pip||full&&video
  val tint by animateColorAsState(if(dark)Color.Black else cover?.let{Color(it.getPixel(it.width/2,it.height/3))}?:Color(0xff50338a),label="Album")
  var words by remember(t.uri){mutableStateOf(false)}
  if(words)AlertDialog(onDismissRequest={words=false},title={Label(t.title,18)},text={Column(Modifier.verticalScroll(rememberScrollState())){
   Text(remember(tagVersion,t.uri){prefs.getString("words"+t.uri,null)?:tr("Uvezi svoj TXT ili LRC fajl.")})
  }},confirmButton={TextButton({lyricsFor=t;lyricImport.launch(arrayOf("text/*","application/octet-stream","application/x-subrip"))}){Text(tr("Uvezi tekst"))}},dismissButton={TextButton({words=false}){Text(tr("Zatvori"))}})
  Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint.copy(alpha=.5f),Color.Transparent))).then(if(compact)Modifier else Modifier.verticalScroll(rememberScrollState()).padding(18.dp)),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
   if(!compact)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
    TextButton({detail=false}){Label("⌄",24)}
    Label("M E D I A C O R E",12,violet,true)
    TextButton(options){Label("•••")}
   }
   if(video){
    val surface=remember{SurfaceView(this@Main)}
    Box(if(compact)Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(ratio),contentAlignment=Alignment.Center){
     AndroidView(factory={surface},modifier=Modifier.aspectRatio(ratio).pointerInput(full){detectTapGestures(
      onTap={if(full)full=false else toggle(t)},
      onDoubleTap={c.seekTo((c.currentPosition+if(it.x>size.width/2)10000L else -10000L).coerceAtLeast(0))}
     )})
     if(captions.isNotBlank())Text(captions,color=Color.White,modifier=Modifier.align(Alignment.BottomCenter).background(Color(0x99000000)).padding(5.dp))
    }
    DisposableEffect(c,surface){c.setVideoSurfaceView(surface);onDispose{c.clearVideoSurfaceView(surface)}}
   }else if(!compact){
    val mod=Modifier.widthIn(max=330.dp).fillMaxWidth(.92f).aspectRatio(1f)
    val coverNow=cover
    if(coverNow==null)Art(t,mod) else Image(coverNow.asImageBitmap(),t.title,mod.clip(RoundedCornerShape(22.dp)),contentScale=ContentScale.Crop)
   }
   if(!compact){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     if(video)Pill("Ceo ekran"){full=true}
     if(!video)Pill("Tekst"){words=true}
     Pill("Red"){queueOpen=true}
     Pill("− 10 s"){c.seekTo((c.currentPosition-10000).coerceAtLeast(0))}
     Pill("+ 10 s"){c.seekTo(c.currentPosition+10000)}
     Pill("Zvuk"){android.content.Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply{putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME,packageName);runCatching{startActivity(this)}.onFailure{msg("Koristi Audio Studio na početnoj strani")}}}
    }
    Row(verticalAlignment=Alignment.CenterVertically){
     Info(t,Modifier.weight(1f))
     TextButton({hearts=if(t.uri in hearts)hearts-t.uri else hearts+t.uri;save()}){Label(if(t.uri in hearts)"♥" else "♡",30,violet)}
    }
    Column{
     Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f) else 0f,onValueChange={c.seekTo((duration*it).toLong())},enabled=duration>0)
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Label(stamp(pos),13,muted);Label(if(duration>0)stamp(duration) else "—",13,muted)}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
     TextButton({c.seekToPrevious()}){Label("│◀",21)}
     Box(Modifier.size(74.dp).background(violet,CircleShape).clickable{toggle(t)},contentAlignment=Alignment.Center){Label(if(playing)"Ⅱ" else "▶",28,bg,true)}
     TextButton({c.seekToNextMediaItem()}){Label("▶│",21)}
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Pill("Nasumično",shuffle){shuffle=!shuffle;c.shuffleModeEnabled=shuffle}
     Pill(listOf("Ponovi","Jednu","Sve")[repeat],repeat!=0){repeat=(repeat+1)%3;c.repeatMode=repeat}
     if(video)Pill("Mali prozor"){runCatching{enterPictureInPictureMode(PictureInPictureParams.Builder().build())}.onFailure{msg("PiP nije dostupan")}}
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     listOf(15,30,60,0).forEach{minutes->Pill(if(minutes>0)"Pauza za $minutes min" else "Isključi tajmer"){
      sleepHandler.removeCallbacks(pauseLater)
      if(minutes>0)sleepHandler.postDelayed(pauseLater,minutes*60000L)
      msg(if(minutes>0)"Pauza za $minutes min" else "Tajmer isključen")
     }}
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     listOf(.75f,1f,1.25f,1.5f,2f).forEach{speed->Pill("$speed×"){c.setPlaybackSpeed(speed);msg("Brzina $speed×")}}
    }
   }
  }
 }
}

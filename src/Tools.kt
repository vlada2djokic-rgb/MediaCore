package rs.mediacore.alpha
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import org.json.*
import java.io.File
import androidx.media3.session.MediaController

fun Main.enqueue(u:Uri,title:String,format:String?=null,asVideo:Boolean?=null){
 if(prefs.all.any{(k,v)->k.startsWith("job")&&runCatching{JSONArray(v as String).optString(2)==u.toString()}.getOrDefault(false)}){msg("Preuzimanje je već dodato");return}
 val d=getSystemService(DownloadManager::class.java)
 val token="dl"+System.currentTimeMillis()
 val ext=(format?:u.lastPathSegment?.substringAfterLast('.'))?.lowercase()?.takeIf{it in listOf("mp3","aac","mp4","m4a","ogg","flac","webm","opus","wav","mkv")} ?: "media"
 val file="$token.$ext"
 runCatching{
  val r=DownloadManager.Request(u).setTitle(title).setAllowedOverMetered(!wifi).setAllowedOverRoaming(false)
   .setDestinationInExternalFilesDir(this,Environment.DIRECTORY_DOWNLOADS,file)
  if(wifi)r.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
  val id=d.enqueue(r)
  prefs.edit().putString("job$id",JSONArray(listOf(file,title,u.toString(),asVideo)).toString()).apply()
  msg("Zahtev je dodat u preuzimanja")
 }.onFailure{msg("Ne mogu da pokrenem preuzimanje")}
}
@Composable fun Main.Jobs(){
 val d=remember{getSystemService(DownloadManager::class.java)}
 var jobs by remember{mutableStateOf(mapOf<Long,String>())}
 LaunchedEffect(Unit){
  while(true){
   val text=mutableMapOf<Long,String>()
   prefs.all.filterKeys{it.startsWith("job")}.forEach{(k,v)->
    val id=k.drop(3).toLongOrNull()?:return@forEach
    val a=JSONArray(v as String)
    runCatching{d.query(DownloadManager.Query().setFilterById(id))?.use{x->
     if(!x.moveToFirst()){prefs.edit().remove(k).apply();return@use}
     fun n(s:String)=x.getLong(x.getColumnIndexOrThrow(s))
     val total=n(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
     val done=n(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
     val title=a.getString(1)
     val filename=a.getString(0)
     when(n(DownloadManager.COLUMN_STATUS).toInt()){
      DownloadManager.STATUS_SUCCESSFUL->{
       val f=File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),filename)
       val mime=x.getString(x.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE))?:""
       if(f.length()>0&&!mime.startsWith("text/")&&!mime.contains("json")){
        val video=if(!a.isNull(3))a.getBoolean(3) else mime.startsWith("video/")||filename.substringAfterLast('.') in listOf("mp4","mkv","webm")
        add(Track(Uri.fromFile(f).toString(),title,if(video)"Video offline" else "Preuzeto"))
        prefs.edit().remove(k).apply()
       }else text[id]="$title • Neispravan fajl"
      }
      DownloadManager.STATUS_FAILED->text[id]="$title • Greška"
      DownloadManager.STATUS_PAUSED->text[id]="$title • Čeka mrežu"
      else->text[id]=title+" • "+if(total>0)"${100*done/total}%" else "${done/1024} KB"
     }
    }}
   }
   jobs=text;delay(1300)
  }
 }
 Column{
  Row(verticalAlignment=Alignment.CenterVertically){Text(tr("Samo Wi-Fi"),Modifier.weight(1f));Switch(wifi,{wifi=it;prefs.edit().putBoolean("wifi",it).apply()})}
  jobs.forEach{(id,s)->
   Text(s)
   Row{
    TextButton({val a=JSONArray(prefs.getString("job$id","[]"));if(a.length()>=3){d.remove(id);prefs.edit().remove("job$id").apply();enqueue(Uri.parse(a.getString(2)),a.getString(1),a.getString(0).substringAfterLast('.'),if(a.isNull(3))null else a.getBoolean(3))}}){Text(tr("Ponovi"))}
    TextButton({d.remove(id);prefs.edit().remove("job$id").apply()}){Text(tr("Otkaži"))}
   }
  }
 }
}
@Composable fun Main.Studio(close:()->Unit){
 val e=Playback.eq
 var enabled by remember{mutableStateOf(prefs.getBoolean("eq",false))}
 val bands=runCatching{e?.numberOfBands?.toInt()?:0}.getOrDefault(0)
 var levels by remember(e){mutableStateOf(List(bands){prefs.getInt("band$it",0).toFloat()})}
 fun apply(l:List<Float>){
  runCatching{
   val range=e!!.bandLevelRange
   levels=l.map{it.coerceIn(range[0].toFloat(),range[1].toFloat())}
   val edit=prefs.edit()
   levels.forEachIndexed{i,v->e.setBandLevel(i.toShort(),v.toInt().toShort());edit.putInt("band$i",v.toInt())}
   e.enabled=true;enabled=true;edit.putBoolean("eq",true).apply()
  }.onFailure{msg("Ekvilajzer nije dostupan")}
 }
 AlertDialog(onDismissRequest=close,title={Text(tr("Audio Studio"))},text={Column(Modifier.verticalScroll(rememberScrollState())){
  var cross by remember{mutableIntStateOf(prefs.getInt("cross",0))}
  Label("Crossfade",15,violet,true)
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   listOf(0,2,4,6).forEach{sec->Pill(if(sec==0)"Bez prelaza" else "$sec s",cross==sec){cross=sec;prefs.edit().putInt("cross",sec).apply()}}
  }
  if(bands==0)Text(tr("Pusti pesmu, pa ponovo otvori Audio Studio. Podrška zavisi od telefona."))
  else{
   Switch(enabled,{v->runCatching{e!!.enabled=v;enabled=v;prefs.edit().putBoolean("eq",v).apply()}})
   Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    listOf("Ravno","Bas","Rock","Glas","Auto","Slušalice").forEachIndexed{i,s->Pill(s){apply(List(bands){j->
     val x=j.toFloat()/(bands-1).coerceAtLeast(1)
     when(i){1->600f*(1-3*x).coerceAtLeast(0f);2->900f*kotlin.math.abs(x-.5f)-80;3->450f-1100f*kotlin.math.abs(x-.6f);4->300f-300f*x;5->200f-150f*kotlin.math.sin(x*3.14f);else->0f}
    })}}
   }
   levels.forEachIndexed{i,f->
    val hz=runCatching{e!!.getCenterFreq(i.toShort())/1000}.getOrDefault(0)
    Text("$hz Hz   ${f.toInt()/100} dB");Slider(f.coerceIn(-1200f,1200f),{v->apply(levels.toMutableList().apply{set(i,v)})},valueRange=-1200f..1200f,steps=23)
   }
  }
 }},confirmButton={TextButton(close){Text(tr("Gotovo"))}})
}
@Composable fun Main.Drive(t:Track,c:MediaController,close:()->Unit){
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(22.dp)){
  Pill("Zatvori režim vožnje"){close()}
  Art(t,Modifier.size(175.dp));Label(t.title,24,violet,true)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
   listOf("│◀",if(playing)"Ⅱ" else "▶","▶│").forEachIndexed{i,s->Button({when(i){0->c.seekToPrevious();1->toggle(t);else->c.seekToNextMediaItem()}},Modifier.size(82.dp),contentPadding=PaddingValues(0.dp)){Text(s,fontSize=27.sp)}}
  }
 }
}

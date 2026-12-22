package rs.mediacore.alpha
import android.net.Uri
import org.json.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun Main.loadDatabase(){
 Catalog.serial.execute{
  val result=runCatching{
   val db=Catalog.get(this).entries()
   if(!prefs.getBoolean("roomReady",false)){
    val a=JSONArray(prefs.getString("songs","[]"))
    val old=List(a.length()){i->val t=a.getJSONArray(i);Catalog.Row(t.getString(0),t.getString(1),t.getString(2),i)}
    db.replace(old)
    prefs.edit().putBoolean("roomReady",true).commit()
   }
   db.all().map{Track(it.uri,it.title,it.kind)}
  }
  runOnUiThread{
   if(!isDestroyed){
    result.onSuccess{songs.addAll(it);loaded=true}.onFailure{status="Biblioteka nije učitana. Ponovo pokreni aplikaciju."}
   }
  }
 }
}
fun Main.persistTracks(){
 if(!loaded)return
 val snapshot=songs.drop(1)
 if(snapshot==lastStored)return
 lastStored=snapshot
 Catalog.serial.execute{
  runCatching{
   Catalog.get(this).entries().replace(snapshot.mapIndexed{i,t->Catalog.Row(t.uri,t.title,t.type,i)})
  }.onFailure{runOnUiThread{lastStored=null;msg("Upis u biblioteku nije uspeo.")}}
 }
}
fun Main.backup(destination:Uri){
 val tracks=songs.drop(1)
 val saved=prefs.all.filterKeys{it.startsWith("list:")||it in setOf("mix","active","bookmarks")}
 val favorites=hearts
 Thread{
  val ok=runCatching{
   val a=JSONArray()
   for(t in tracks)a.put(JSONArray(listOf(t.uri,t.title,t.type)))
   val info=JSONObject().put("format",1).put("tracks",a).put("favorites",JSONArray(favorites)).put("prefs",JSONObject(saved))
   contentResolver.openOutputStream(destination,"wt")!!.bufferedWriter().use{it.write(info.toString())}
  }.isSuccess
  runOnUiThread{msg(if(ok)"Kopija je sačuvana" else "Upis kopije nije uspeo")}
 }.start()
}
fun Main.restore(source:Uri){
 Thread{
  val result=runCatching{
   val buf=StringBuilder()
   contentResolver.openInputStream(source)!!.bufferedReader().use{reader->
    val bytes=CharArray(8192)
    while(true){val n=reader.read(bytes);if(n<0)break;require(buf.length+n<=16000000);buf.append(bytes,0,n)}
   }
   val obj=JSONObject(buf.toString());require(obj.getInt("format")==1)
   val a=obj.getJSONArray("tracks");require(a.length()<=30000)
   val tracks=List(a.length()){i->val t=a.getJSONArray(i);Track(t.getString(0),t.getString(1),t.getString(2))}.filter{
    val u=Uri.parse(it.uri)
    when(u.scheme){
     "https"->!u.host.isNullOrBlank()
     "content"->contentResolver.persistedUriPermissions.any{p->p.uri==u||android.provider.DocumentsContract.isTreeUri(p.uri)&&u.toString().startsWith(p.uri.toString()+"/")}
     "file"->java.io.File(u.path!!).canonicalFile.parentFile==getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)?.canonicalFile
     else->false
    }
   }
   val p=obj.getJSONObject("prefs")
   val lists=p.keys().asSequence().filter{it.startsWith("list:")}.associate{key->key.removePrefix("list:") to JSONArray(p.getString(key)).strings()}
   val b=JSONArray(p.optString("bookmarks","[]"))
   val pins=List(b.length()){i->val x=b.getJSONArray(i);Pipes.Entry(x.getString(0),x.getString(1),x.getString(2),x.getString(3),x.getString(4))}.filter{it.url.startsWith("https://")}
   val fav=obj.getJSONArray("favorites").strings()
   runOnUiThread{
    val existing=songs.map{it.uri}.toMutableSet()
    val extra=tracks.filter{existing.add(it.uri)}
    songs.addAll(extra)
    hearts=hearts+fav.filter{it in existing}
    val editor=prefs.edit()
    lists.forEach{(key,ids)->
     val prev=JSONArray(prefs.getString("list:$key","[]")).strings()
     val combined=(prev+ids.filter{it in existing}).distinct()
     editor.putString("list:$key",JSONArray(combined).toString())
     if(key==activeList)mix=combined
    }
    val all=JSONArray()
    (savedEntries()+pins).distinctBy{it.url}.forEach{all.put(JSONArray(listOf(it.title,it.url,it.kind,it.author,it.image)))}
    editor.putString("bookmarks",all.toString()).apply()
    names=(names+lists.keys).distinct();save();status="Obnova • dodato ${extra.size}, ukupno lista ${names.size}"
   }
  }
  if(result.isFailure)runOnUiThread{msg("Neispravna ili prevelika kopija")}
 }.start()
}
fun JSONArray.strings()=List(length()){getString(it)}
fun Main.smart(category:String):List<Track>{
 val tracks=songs.filterNot{it.type.startsWith("Video")||it.type=="Radio"}
 fun plays(t:Track)=prefs.getInt("plays"+t.uri,0)
 val artists=tracks.filter{it.uri in hearts||plays(it)>1}.mapNotNull{prefs.getString("artist"+it.uri,null)?.takeIf{a->a.isNotBlank()}}.toSet()
 return when(category){
  "Duplikati"->songs.groupBy{normalize(it.title.substringBeforeLast('.')).trim()}.values.filter{it.size>1}.flatten()
  "Zaboravljeno"->tracks.filter{plays(it)>0}.sortedBy{prefs.getLong("time"+it.uri,0)}
  "Novo"->tracks.asReversed().take(40)
  else->tracks.sortedByDescending{(if(it.uri in hearts)5 else 0)+(if(prefs.getString("artist"+it.uri,null) in artists)4 else 0)+plays(it).coerceAtMost(6)+(if(plays(it)==0)2 else 0)}.take(30)
 }
}
@Composable fun Main.Statistics(){
 val entries=songs.sortedByDescending{prefs.getLong("ms"+it.uri,0)}
 Column(Modifier.fillMaxWidth().background(panel,androidx.compose.foundation.shape.RoundedCornerShape(20.dp)).padding(16.dp)){
  Label("Slušanje na uređaju",17,violet,true)
  val minutes=prefs.getLong("elapsed",0)/60000
  Label("${minutes/60} h ${minutes%60} min  •  ${hearts.size} omiljenih",20)
  entries.filter{prefs.getLong("ms"+it.uri,0)>0}.take(5).forEach{Label("${prefs.getLong("ms"+it.uri,0)/1000} s   ·   ${it.title}",13,muted)}
  Text(tr("Vreme reprodukcije od verzije 1.0"),fontSize=12.sp,color=muted)
 }
}

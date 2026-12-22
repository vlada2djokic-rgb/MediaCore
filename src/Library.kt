package rs.mediacore.alpha
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as D
import android.media.MediaMetadataRetriever as M
import org.json.JSONObject
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp

fun Main.indexTree(root:Uri){
 status="Čitam folder…"
 Thread{
  val result=runCatching{
   contentResolver.takePersistableUriPermission(root,Intent.FLAG_GRANT_READ_URI_PERMISSION)
   val folders=java.util.ArrayDeque<String>()
   val visited=mutableSetOf<String>()
   val out=mutableListOf<Track>()
   folders.add(D.getTreeDocumentId(root))
   while(folders.isNotEmpty()&&out.size<20000){
    val id=folders.removeFirst()
    if(!visited.add(id))continue
    contentResolver.query(D.buildChildDocumentsUriUsingTree(root,id),arrayOf(D.Document.COLUMN_DOCUMENT_ID,D.Document.COLUMN_MIME_TYPE,D.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{c->
     while(c.moveToNext()&&out.size<20000){
      val key=c.getString(0);val type=c.getString(1)?:"";val name=c.getString(2)?:key
      if(type==D.Document.MIME_TYPE_DIR)folders.add(key)
      else if(type.startsWith("audio/")||type.startsWith("video/"))out.add(Track(D.buildDocumentUriUsingTree(root,key).toString(),name,if(type.startsWith("audio/"))"Muzika" else "Video"))
     }
    }
   }
   out
  }
  runOnUiThread{
   val seen=songs.map{it.uri}.toMutableSet()
   val more=result.getOrNull()?.filter{seen.add(it.uri)}
   if(more==null)status="Ne mogu da pročitam folder" else{
    songs.addAll(more);save();status="Dodato: "+more.size;page=4
    indexTags(more)
   }
  }
 }.start()
}
fun Main.indexTags(list:List<Track>){
 Thread{
  list.chunked(40).forEach{batch->
   val edit=prefs.edit()
   batch.forEach{t->runCatching{
    val m=M()
    try{
     m.setDataSource(this,Uri.parse(t.uri))
     edit.putString("artist"+t.uri,m.extractMetadata(M.METADATA_KEY_ARTIST)?:"")
     edit.putString("album"+t.uri,m.extractMetadata(M.METADATA_KEY_ALBUM)?:"")
     edit.putString("genre"+t.uri,m.extractMetadata(M.METADATA_KEY_GENRE)?:"")
    }finally{m.release()}
   }}
   edit.apply()
   runOnUiThread{tagVersion++}
  }
 }.start()
}
fun normalize(value:String)=java.text.Normalizer.normalize(value.lowercase().replace("đ","dj"),java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"),"")
fun Main.lookup(track:Track,q:String):Boolean{
 if(q.isBlank())return true
 val full=normalize(track.title+" "+track.type+" "+tags(track))
 return normalize(q).split(" ").all{full.contains(it)}
}
fun Main.tags(t:Track)=listOf("artist","album","genre").mapNotNull{prefs.getString(it+t.uri,null)?.takeIf{v->v.isNotBlank()}}.joinToString(" • ")
fun Main.checkRelease(endpoint:String){
 if(!endpoint.startsWith("https://")){msg("Unesi HTTPS adresu izdanja");return}
 prefs.edit().putString("updates",endpoint).putLong("checked",System.currentTimeMillis()).apply()
 Thread{
  val r=runCatching{
   val o=JSONObject(fetch(endpoint))
   val url=o.getString("url")
   require(Uri.parse(url).authority==Uri.parse(endpoint).authority&&url.startsWith("https://"))
   if(o.getInt("versionCode")>packageManager.getPackageInfo(packageName,0).longVersionCode)url else ""
  }
  runOnUiThread{release=r.getOrDefault("");msg(if(r.isFailure)"Provera nije uspela" else if(release.isBlank())"Nema nove verzije" else "Novo izdanje u podešavanjima")}
 }.start()
}
@Composable fun Main.Updates(){
 var endpoint by remember{mutableStateOf(prefs.getString("updates","")!!)}
 OutlinedTextField(endpoint,{endpoint=it.trim()},label={Text(tr("HTTPS adresa izdanja (JSON)"))},singleLine=true)
 Text(tr("Provera pri otvaranju, najviše jednom dnevno. Unesi samo pouzdan izvor."),fontSize=12.sp)
 TextButton({if(endpoint.isBlank()){prefs.edit().remove("updates").apply();release="";msg("Provera isključena")}else checkRelease(endpoint)}){Text(if(endpoint.isBlank())"Isključi proveru" else "Sačuvaj i proveri")}
 if(release.isNotBlank())TextButton({openRelease()}){Text(tr("Otvori novo izdanje"))}
}

fun Main.openRelease(){
 val address=release
 if(!Uri.parse(address).path.orEmpty().endsWith(".apk",true)){web(address);return}
 if(busy)return
 busy=true;status="Preuzimanje ažuriranja…"
 Thread{
  val result=runCatching{
   val folder=java.io.File(cacheDir,"updates")
   folder.mkdirs()
   val target=java.io.File(folder,"new.apk")
   val c=java.net.URL(address).openConnection() as javax.net.ssl.HttpsURLConnection
   try{
    c.connectTimeout=12000;c.readTimeout=30000;c.instanceFollowRedirects=false
    require(c.responseCode==200)
    c.inputStream.use{src->target.outputStream().use{out->
     var total=0;val b=ByteArray(65536)
     while(true){val n=src.read(b);if(n<0)break;total+=n;require(total<180000000);out.write(b,0,n)}
    }}
   }finally{c.disconnect()}
   val flags=android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
   val current=packageManager.getPackageInfo(packageName,flags)
   val next=packageManager.getPackageArchiveInfo(target.path,flags)?:error("APK")
   require(next.packageName==packageName&&next.longVersionCode>current.longVersionCode)
   val cert=current.signingInfo!!.apkContentsSigners.toSet()
   require(cert.isNotEmpty()&&cert==next.signingInfo!!.apkContentsSigners.toSet())
   androidx.core.content.FileProvider.getUriForFile(this,"$packageName.updates",target)
  }
  runOnUiThread{
   busy=false;status=""
   result.onSuccess{uri->
    runCatching{startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}.onFailure{msg("Instalacija nije dostupna")}
   }.onFailure{msg("Preuzimanje ili provera potpisa nije uspela")}
  }
 }.start()
}

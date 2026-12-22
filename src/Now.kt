package rs.mediacore.alpha
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import androidx.media3.common.*
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import kotlinx.coroutines.*

@Composable fun Main.Queue(c:MediaController,close:()->Unit){
 var version by remember{mutableIntStateOf(0)}
 DisposableEffect(c){
  val listener=object:Player.Listener{
   override fun onTimelineChanged(timeline:Timeline,reason:Int){version++}
   override fun onMediaItemTransition(item:MediaItem?,reason:Int){version++}
  }
  c.addListener(listener);onDispose{c.removeListener(listener)}
 }
 val items=remember(version){List(c.mediaItemCount){c.getMediaItemAt(it)}}
 AlertDialog(onDismissRequest=close,title={Text(tr("Red reprodukcije"))},text={
  LazyColumn(Modifier.heightIn(max=430.dp)){
   itemsIndexed(items){i,s->
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
     Column(Modifier.weight(1f).clickable{if(i<c.mediaItemCount){c.seekToDefaultPosition(i);c.play()}}){
      Label(s.mediaMetadata.title?.toString()?:"Stavka",14,if(i==c.currentMediaItemIndex)violet else muted)
     }
     if(i>0)TextButton({if(i<c.mediaItemCount)c.moveMediaItem(i,i-1)}){Text(tr("↑"))}
     TextButton({if(i<c.mediaItemCount)c.removeMediaItem(i)}){Text(tr("×"))}
    }
   }
  }
 },confirmButton={TextButton(close){Text(tr("Gotovo"))}})
}
suspend fun Main.artwork(t:Track):Bitmap?=withContext(Dispatchers.IO){
 if(!t.uri.startsWith("content:")&&!t.uri.startsWith("file:"))return@withContext null
 runCatching{
  val m=MediaMetadataRetriever()
  try{
   m.setDataSource(this@artwork,Uri.parse(t.uri))
   val a=m.embeddedPicture?:return@runCatching null
   val o=BitmapFactory.Options().apply{inJustDecodeBounds=true}
   BitmapFactory.decodeByteArray(a,0,a.size,o)
   o.inSampleSize=(maxOf(o.outWidth,o.outHeight)/640).coerceAtLeast(1);o.inJustDecodeBounds=false
   BitmapFactory.decodeByteArray(a,0,a.size,o)
  }finally{m.release()}
 }.getOrNull()
}

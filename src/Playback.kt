package rs.mediacore.alpha
import androidx.media3.session.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.util.concurrent.Futures
import android.media.audiofx.Equalizer
import org.json.JSONArray

class Playback:MediaLibraryService(){
 private lateinit var transitions:Transitions
 private lateinit var session:MediaLibrarySession
 val store by lazy{getSharedPreferences("library",0)}
 companion object {var eq:Equalizer?=null}
 fun catalog():List<MediaItem>{
  val tracks=if(store.getBoolean("roomReady",false)){
   Catalog.get(this).entries().all().map{Track(it.uri,it.title,it.kind)}
  }else{
   val a=JSONArray(store.getString("songs","[]"))
   List(a.length()){i->val x=a.getJSONArray(i);Track(x.getString(0),x.getString(1),x.getString(2))}
  }
  return (listOf(Track("android.resource://$packageName/"+R.raw.aurora,"Aurora","Muzika"))+tracks.filterNot{it.type.startsWith("Video")}).map{it.item()}
 }
 inner class Browse:MediaLibrarySession.Callback{
  override fun onConnect(session:MediaSession,controller:MediaSession.ControllerInfo):MediaSession.ConnectionResult{
   if(controller.uid!=applicationInfo.uid && !controller.isTrusted && controller.packageName!="com.google.android.projection.gearhead")return MediaSession.ConnectionResult.reject()
   return super.onConnect(session,controller)
  }
  override fun onGetLibraryRoot(s:MediaLibrarySession,c:MediaSession.ControllerInfo,p:LibraryParams?)=
   Futures.immediateFuture(LibraryResult.ofItem(MediaItem.Builder().setMediaId("root").setMediaMetadata(MediaMetadata.Builder().setTitle("MediaCore").setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build(),p))
  override fun onGetChildren(s:MediaLibrarySession,c:MediaSession.ControllerInfo,id:String,page:Int,size:Int,p:LibraryParams?)=
   Futures.submit(java.util.concurrent.Callable{LibraryResult.ofItemList(catalog().drop((page.toLong()*size).coerceIn(0,Int.MAX_VALUE.toLong()).toInt()).take(size.coerceAtLeast(0)),p)},Catalog.serial)
  override fun onAddMediaItems(s:MediaSession,c:MediaSession.ControllerInfo,items:List<MediaItem>):com.google.common.util.concurrent.ListenableFuture<List<MediaItem>>{
   if(c.uid==applicationInfo.uid&&items.all{it.localConfiguration!=null})return Futures.immediateFuture(items)
   return Futures.submit(java.util.concurrent.Callable{
    val known=catalog().associateBy{it.mediaId}
    items.mapNotNull{known[it.mediaId]}
   },Catalog.serial)
  }
 }
 fun bindEq(id:Int){
  if(id<=0)return
  runCatching{eq?.release()};eq=null
  runCatching{
   val e=Equalizer(0,id);eq=e
   for(i in 0 until e.numberOfBands.toInt()) e.setBandLevel(i.toShort(),store.getInt("band$i",0).toShort())
   e.enabled=store.getBoolean("eq",false)
  }
 }
 override fun onCreate(){
  super.onCreate()
  val player=ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT,true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
  player.addListener(object:Player.Listener{
   override fun onAudioSessionIdChanged(id:Int){bindEq(id)}
   override fun onMediaItemTransition(item:MediaItem?,reason:Int){
    val u=item?.mediaId?:return
    val k="plays$u"
    store.edit().putInt(k,store.getInt(k,0)+1).putString("last",u).putLong("time$u",System.currentTimeMillis()).apply()
   }
  })
  transitions=Transitions(this,player)
  bindEq(player.audioSessionId)
  session=MediaLibrarySession.Builder(this,player,Browse()).build()
 }
 override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
 override fun onDestroy(){transitions.finish();runCatching{eq?.release()};eq=null;session.player.release();session.release();super.onDestroy()}
}

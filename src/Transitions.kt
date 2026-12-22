package rs.mediacore.alpha
import android.os.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer

class Transitions(val service:Playback,val player:ExoPlayer):Runnable,Player.Listener{
 private val handler=Handler(Looper.getMainLooper())
 private var overlap:ExoPlayer?=null
 private var expected=-1
 private var base=1f
 private var previous=0L
 private var lastId=""
 private var pending=0L
 private var retry=0
 private var retryTask:Runnable?=null
 private val prefs=service.store
 init{player.addListener(this);handler.post(this)}
 private fun count(){
  val now=SystemClock.elapsedRealtime()
  if(previous>0)pending+=(now-previous).coerceIn(0,1500)
  val id=player.currentMediaItem?.mediaId.orEmpty()
  if(pending>=5000||id!=lastId||!player.isPlaying){
   if(lastId.isNotEmpty()&&pending>0){
    val key="ms$lastId"
    prefs.edit().putLong(key,prefs.getLong(key,0)+pending).putLong("elapsed",prefs.getLong("elapsed",0)+pending).apply()
   }
   pending=0
  }
  lastId=id;previous=if(player.isPlaying)now else 0
 }
 private fun reset(){
  if(overlap!=null){overlap?.release();overlap=null;player.volume=base}
  expected=-1
 }
 private fun local(t:MediaItem?)=t!=null&&t.localConfiguration?.uri?.scheme in listOf("file","content","android.resource")&&t.mediaMetadata.artist?.contains("Video")!=true
 override fun run(){
  count()
  val period=prefs.getInt("cross",0)*1000L
  val left=player.duration-player.currentPosition
  val next=player.nextMediaItemIndex
  if(period==0L||!player.isPlaying||left>period+2000||left<0||next<0||next==player.currentMediaItemIndex||player.playbackParameters.speed!=1f||player.duration<period*2||!local(player.currentMediaItem)||!local(player.getMediaItemAt(next))){
   reset()
  }else{
   if(expected!=next){
    reset();base=player.volume;expected=next
    overlap=ExoPlayer.Builder(service).setAudioAttributes(AudioAttributes.DEFAULT,false).build().apply{
     volume=0f;setMediaItem(player.getMediaItemAt(next));prepare()
    }
   }
   val aux=overlap
   if(left<=period&&aux!=null&&aux.playbackState==Player.STATE_READY){
    if(!aux.playWhenReady)aux.play()
    val blend=(1f-left.toFloat()/period).coerceIn(0f,1f)
    player.volume=base*(1f-blend);aux.volume=base*blend
   }
  }
  handler.postDelayed(this,if(overlap!=null)80 else 500)
 }
 override fun onMediaItemTransition(item:MediaItem?,reason:Int){
  val other=overlap
  val pos=other?.currentPosition?:0L
  val match=reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO&&expected==player.currentMediaItemIndex&&other?.currentMediaItem?.mediaId==item?.mediaId
  reset();count();retry=0;cancelRetry()
  if(match&&pos>0)player.seekTo(pos)
 }
 override fun onIsPlayingChanged(value:Boolean){count();if(!value)reset()}
 private fun cancelRetry(){retryTask?.let{handler.removeCallbacks(it)};retryTask=null}
 override fun onPlayWhenReadyChanged(ready:Boolean,reason:Int){if(!ready)cancelRetry()}
 override fun onPlayerError(error:PlaybackException){
  if(error.errorCode !in listOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)||retry>=3)return
  val item=player.currentMediaItem?:return
  if(item.localConfiguration?.uri?.scheme!="https")return
  cancelRetry()
  retryTask=Runnable{if(player.playWhenReady&&player.currentMediaItem==item&&player.playbackState==Player.STATE_IDLE)player.prepare()}
  handler.postDelayed(retryTask!!,2000L shl retry++)
 }
 fun finish(){count();previous=0;pending=0;reset();handler.removeCallbacksAndMessages(null);player.removeListener(this)}
}

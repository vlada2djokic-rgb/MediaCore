package rs.mediacore.alpha
import android.media.*
import android.net.Uri
import java.io.*
fun Main.convert(source:Track,target:Uri,rate:Int){
 if(busy){msg("Sačekaj završetak prethodnog zadatka");return}
 busy=true;status="MP3 • priprema"
 Thread{
  val ex=MediaExtractor()
  val result=runCatching{
   ex.setDataSource(this,Uri.parse(source.uri),null)
   val i=(0 until ex.trackCount).first{ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
   ex.selectTrack(i)
   val f=ex.getTrackFormat(i)
   val codec=MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
   val length=if(f.containsKey(MediaFormat.KEY_DURATION))f.getLong(MediaFormat.KEY_DURATION) else 0
   try{
    codec.configure(f,null,null,0);codec.start()
    val info=MediaCodec.BufferInfo()
    var eos=false
    var frames=0
    contentResolver.openOutputStream(target,"wt")!!.buffered().use{out->
     var encoder:Encoder?=null
     try{
      while(true){
       if(!eos){
        val ix=codec.dequeueInputBuffer(10000)
        if(ix>=0){
         val n=ex.readSampleData(codec.getInputBuffer(ix)!!,0)
         eos=n<0
         codec.queueInputBuffer(ix,0,n.coerceAtLeast(0),ex.sampleTime.coerceAtLeast(0),if(eos)MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
         if(!eos)ex.advance()
        }
       }
       val ox=codec.dequeueOutputBuffer(info,10000)
       if(ox>=0){
        if(info.size>0){
         if(encoder==null){
          val fmt=codec.outputFormat
          val channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          require(channels in 1..2)
          require(!fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)||fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT)
          encoder=Encoder(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE),channels,rate,out)
         }
         encoder.push(codec.getOutputBuffer(ox)!!)
         if(++frames%50==0&&length>0){val pct=info.presentationTimeUs*100/length;runOnUiThread{status="MP3 • $pct%"}}
        }
        codec.releaseOutputBuffer(ox,false)
        if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)break
       }
      }
      require(frames>0)
     }finally{encoder?.close()}
    }
   }finally{codec.release()}
  }
  ex.release()
  runOnUiThread{busy=false;status=if(result.isSuccess)"MP3 sačuvan • $rate kbps" else "Konverzija nije uspela • proveri format i prostor";msg(status)}
 }.start()
}

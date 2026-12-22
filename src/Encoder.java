package rs.mediacore.alpha;
import de.sciss.jump3r.mp3.*;
import de.sciss.jump3r.mpg.MPGLib;
import java.io.*;
import java.nio.*;
public final class Encoder implements AutoCloseable {
 final Lame lame=new Lame();
 final LameGlobalFlags flags;
 final int ch;
 final OutputStream stream;
 final int[] left=new int[4096], right=new int[4096];
 final byte[] data=new byte[32768];
 public Encoder(int hz,int channels,int rate,OutputStream out){
  stream=out;ch=channels;
  var bits=new BitStream();var gain=new GainAnalysis();var presets=new Presets();
  var pvt=new QuantizePVT();var q=new Quantize();var v=new VBRTag();var version=new Version();
  var id=new ID3Tag();var r=new Reservoir();var t=new Takehiro();var m=new MPGLib();
  lame.setModules(gain,bits,presets,pvt,q,v,version,id,m);
  bits.setModules(gain,m,version,v);presets.setModules(lame);id.setModules(bits,version);
  q.setModules(bits,r,pvt,t);pvt.setModules(t,r,lame.enc.psy);t.setModules(pvt);
  r.setModules(bits);v.setModules(lame,bits,version);
  flags=lame.lame_init();flags.num_channels=ch;flags.in_samplerate=hz;flags.brate=rate;
  flags.quality=4;flags.bWriteVbrTag=false;flags.mode=ch==1?MPEGMode.MONO:MPEGMode.JOINT_STEREO;
  id.id3tag_init(flags);
  if(lame.lame_init_params(flags)<0)throw new IllegalArgumentException();
 }
 void emit(int n)throws IOException{if(n<0)throw new IOException();stream.write(data,0,n);}
 public void push(ByteBuffer pcm)throws IOException{
  pcm.order(ByteOrder.LITTLE_ENDIAN);
  while(pcm.remaining()>=2*ch){
   int n=Math.min(4096,pcm.remaining()/(2*ch));
   for(int i=0;i<n;i++){left[i]=pcm.getShort()<<16;right[i]=ch==1?left[i]:pcm.getShort()<<16;}
   emit(lame.lame_encode_buffer_int(flags,left,right,n,data,0,data.length));
  }
 }
 public void close()throws IOException{try{emit(lame.lame_encode_flush(flags,data,0,data.length));}finally{lame.lame_close(flags);}}
}

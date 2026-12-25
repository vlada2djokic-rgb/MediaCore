package rs.mediacore.alpha;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Resumable media downloader.
 *
 * <p>Files are read in bounded byte ranges: some hosts throttle a plain GET to about playback speed
 * while serving ranges at full speed. Completed parts are recorded next to the target, so an
 * interrupted download continues where it stopped, also after the process is killed.
 */
public final class Fetch {
 /** The address no longer works (expired or refused). Resolve it again and call {@link #run} again. */
 public static final class Expired extends IOException {
  public final int code;
  Expired(int code){super("HTTP "+code);this.code=code;}
 }
 /** Retrying cannot help: the content is missing, protected or not media. */
 public static final class Unsupported extends IOException {
  public Unsupported(String message){super(message);}
 }
 public interface Control {
  boolean cancelled();
  /** @param total bytes, or -1 when unknown. Called from worker threads, one at a time. */
  void progress(long done,long total);
 }
 interface Opener {HttpURLConnection open(String url)throws IOException;}

 static final int PART=2*1024*1024;
 private static final int WORKERS=3,TRIES=4;
 private final Opener opener;
 private final long backoff;

 public Fetch(){
  this(url->{
   if(!Pipes.valid(url))throw new Unsupported("HTTPS required");
   return (HttpURLConnection)new URL(url).openConnection();
  },700);
 }
 Fetch(Opener opener,long backoff){this.opener=opener;this.backoff=backoff;}

 /** Downloads {@code url} to {@code target}. Safe to call again with the same target to resume. */
 public void run(String url,boolean hls,File target,Control control)throws IOException{
  if(hls)segments(url,target,control);else ranged(url,target,control);
 }
 /** Removes a partial download and its bookkeeping. */
 public static void discard(File target){target.delete();state(target).delete();}

 private static File state(File target){return new File(target.getPath()+".state");}

 private HttpURLConnection connect(String url,String range)throws IOException{
  HttpURLConnection c=opener.open(url);
  c.setConnectTimeout(12000);c.setReadTimeout(20000);
  c.setRequestProperty("User-Agent",Pipes.USER_AGENT);
  c.setRequestProperty("Accept","*/*");
  c.setRequestProperty("Accept-Encoding","identity");
  if(range!=null)c.setRequestProperty("Range",range);
  return c;
 }
 private static void check(int code)throws IOException{
  if(code==403||code==410)throw new Expired(code);
  if(code==404||code==401||code==451)throw new Unsupported("HTTP "+code);
  if(code>=400)throw new IOException("HTTP "+code);
 }
 private static void media(HttpURLConnection c)throws IOException{
  String type=c.getContentType();
  if(type!=null&&(type.startsWith("text/html")||type.contains("json")))throw new Unsupported("Not a media file: "+type);
 }

 // ---- Progressive files ----

 private void ranged(String url,File target,Control control)throws IOException{
  long total=-1;
  IOException last=null;
  boolean probed=false;
  for(int attempt=0;attempt<TRIES&&!probed;attempt++){
   stop(control);
   HttpURLConnection c=connect(url,"bytes=0-0");
   try{
    int code=c.getResponseCode();
    check(code);media(c);
    if(code==206)total=length(c.getHeaderField("Content-Range"));
    probed=true;
   }catch(Expired|Unsupported e){throw e;}
   catch(IOException e){last=e;pause(attempt,control);}
   finally{c.disconnect();}
  }
  if(!probed)throw last;
  if(total<=0){whole(url,target,control);return;}

  int count=(int)((total+PART-1)/PART);
  BitSet done=load(target,"r"+total,count);
  if(done.isEmpty())target.delete();
  AtomicLong bytes=new AtomicLong();
  for(int i=done.nextSetBit(0);i>=0;i=done.nextSetBit(i+1))bytes.addAndGet(size(i,total));
  control.progress(bytes.get(),total);
  final long length=total;
  Object lock=new Object();
  try(RandomAccessFile file=new RandomAccessFile(target,"rw")){
   if(file.length()!=length)file.setLength(length);
   parallel(count,done,control,(i,abort)->{
    long start=(long)i*PART;int want=size(i,length);
    byte[] part=attempt(control,abort,()->{
     HttpURLConnection c=connect(url,"bytes="+start+"-"+(start+want-1));
     try{
      int code=c.getResponseCode();check(code);
      if(code!=206)throw new IOException("Range ignored: "+code);
      if(length(c.getHeaderField("Content-Range"))!=length)throw new Unsupported("The file changed on the server");
      return read(c.getInputStream(),want,want,control,abort,n->{
       synchronized(lock){control.progress(bytes.addAndGet(n),length);}
      });
     }finally{c.disconnect();}
    },n->bytes.addAndGet(-n));
    synchronized(lock){
     file.seek(start);file.write(part);
     done.set(i);save(target,"r"+length,count,done);
    }
   });
   file.getFD().sync();
  }
  state(target).delete();
 }
 private static int size(int part,long total){return (int)Math.min(PART,total-(long)part*PART);}

 /** For servers without range support. It cannot resume, so it starts over. */
 private void whole(String url,File target,Control control)throws IOException{
  attempt(control,new AtomicBoolean(),()->{
   HttpURLConnection c=connect(url,null);
   try{
    check(c.getResponseCode());media(c);
    long total=c.getContentLengthLong(),done=0;
    try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(target)){
     byte[] b=new byte[65536];int n;
     while((n=in.read(b))!=-1){stop(control);out.write(b,0,n);done+=n;control.progress(done,total);}
    }
    if(done==0||total>=0&&done!=total)throw new EOFException("Incomplete response");
    return null;
   }finally{c.disconnect();}
  },n->{});
 }

 // ---- HLS ----

 static final class Playlist {
  final List<String> parts=new ArrayList<>();
  String best;
 }
 /** Reads a media playlist, or picks the highest bandwidth from a master playlist. */
 static Playlist parse(String base,String text)throws IOException{
  if(!text.startsWith("#EXTM3U"))throw new Unsupported("Not a playlist");
  Playlist p=new Playlist();
  long top=-1,bandwidth=-1;boolean variant=false,ended=false;
  for(String raw:text.split("\\r?\\n")){
   String line=raw.trim();
   if(line.startsWith("#EXT-X-KEY")||line.startsWith("#EXT-X-SESSION-KEY")){
    if(!"NONE".equals(attribute(line,"METHOD")))throw new Unsupported("Protected content");
   }else if(line.startsWith("#EXT-X-BYTERANGE"))throw new Unsupported("Byte-range playlist");
   else if(line.startsWith("#EXT-X-MAP")){
    if(attribute(line,"BYTERANGE")!=null)throw new Unsupported("Byte-range playlist");
    String uri=attribute(line,"URI");
    if(uri==null)throw new Unsupported("Missing initialization segment");
    p.parts.add(resolve(base,uri));
   }else if(line.startsWith("#EXT-X-STREAM-INF")){
    variant=true;
    try{bandwidth=Long.parseLong(String.valueOf(attribute(line,"BANDWIDTH")));}catch(NumberFormatException e){bandwidth=0;}
   }else if(line.startsWith("#EXT-X-ENDLIST"))ended=true;
   else if(!line.isEmpty()&&!line.startsWith("#")){
    if(variant){if(bandwidth>top){top=bandwidth;p.best=resolve(base,line);}variant=false;}
    else p.parts.add(resolve(base,line));
   }
  }
  if(p.best==null){
   if(!ended)throw new Unsupported("Live stream");
   if(p.parts.isEmpty())throw new Unsupported("Empty playlist");
  }
  return p;
 }
 private static String attribute(String line,String name){
  java.util.regex.Matcher m=java.util.regex.Pattern.compile("[:,]"+name+"=(?:\"([^\"]*)\"|([^,]*))").matcher(line);
  return m.find()?m.group(1)!=null?m.group(1):m.group(2):null;
 }
 private static String resolve(String base,String uri)throws IOException{
  try{return URI.create(base).resolve(uri).toString();}
  catch(IllegalArgumentException e){throw new Unsupported("Bad address in playlist");}
 }
 private String text(String url,Control control)throws IOException{
  byte[] data=attempt(control,new AtomicBoolean(),()->{
   HttpURLConnection c=connect(url,null);
   try{check(c.getResponseCode());return read(c.getInputStream(),-1,8*1024*1024,control,new AtomicBoolean(),n->{});}
   finally{c.disconnect();}
  },n->{});
  return new String(data,StandardCharsets.UTF_8);
 }
 private void segments(String url,File target,Control control)throws IOException{
  Playlist p=parse(url,text(url,control));
  if(p.best!=null){
   p=parse(p.best,text(p.best,control));
   if(p.best!=null)throw new Unsupported("Nested playlist");
  }
  List<String> list=p.parts;
  int count=list.size();
  File folder=new File(target.getPath()+".parts");
  folder.mkdirs();
  BitSet done=load(target,"h"+count,count);
  AtomicLong bytes=new AtomicLong();AtomicInteger ready=new AtomicInteger();
  for(int i=0;i<count;i++){
   File f=new File(folder,Integer.toString(i));
   if(done.get(i)&&f.length()>0){bytes.addAndGet(f.length());ready.incrementAndGet();}else done.clear(i);
  }
  Object lock=new Object();
  parallel(count,done,control,(i,abort)->{
   byte[] part=attempt(control,abort,()->{
    HttpURLConnection c=connect(list.get(i),null);
    try{check(c.getResponseCode());return read(c.getInputStream(),-1,64*1024*1024,control,abort,n->{});}
    finally{c.disconnect();}
   },n->{});
   if(part.length==0)throw new EOFException("Empty segment");
   try(OutputStream out=new FileOutputStream(new File(folder,Integer.toString(i)))){out.write(part);}
   synchronized(lock){
    done.set(i);save(target,"h"+count,count,done);
    // The real size is unknown up front. Estimate it from the finished segments.
    long b=bytes.addAndGet(part.length);int r=ready.incrementAndGet();
    control.progress(b,b*count/r);
   }
  });
  try(OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){
   byte[] b=new byte[65536];
   for(int i=0;i<count;i++)try(InputStream in=new FileInputStream(new File(folder,Integer.toString(i)))){
    int n;while((n=in.read(b))!=-1)out.write(b,0,n);
   }
  }
  clear(target);
 }
 private static void clear(File target){
  File folder=new File(target.getPath()+".parts");
  File[] files=folder.listFiles();
  if(files!=null)for(File f:files)f.delete();
  folder.delete();state(target).delete();
 }
 /** Rebuilds a refused choice from the adaptive playlist of the same item, or returns null. */
 public Pipes.Choice adaptive(String master,String key,Control control)throws IOException{
  return variant(master,text(master,control),key);
 }
 static Pipes.Choice variant(String base,String text,String key)throws IOException{
  boolean video=key.startsWith("v");int wanted=0;
  try{wanted=Integer.parseInt(key.split(":")[1]);}catch(RuntimeException ignored){}
  Map<String,String> sounds=new HashMap<>();
  String info=null,url=null,group=null,only=null;int height=0;long rate=-1,top=-1;
  for(String raw:text.split("\\r?\\n")){
   String line=raw.trim();
   if(line.startsWith("#EXT-X-MEDIA:")&&"AUDIO".equals(attribute(line,"TYPE"))&&attribute(line,"URI")!=null)
    sounds.putIfAbsent(attribute(line,"GROUP-ID"),resolve(base,attribute(line,"URI")));
   else if(line.startsWith("#EXT-X-STREAM-INF"))info=line;
   else if(info!=null&&!line.isEmpty()&&!line.startsWith("#")){
    long b=number(attribute(info,"BANDWIDTH"));
    String size=attribute(info,"RESOLUTION"),codecs=String.valueOf(attribute(info,"CODECS"));
    int h=size==null?0:(int)number(size.substring(size.indexOf('x')+1));
    if(b>top&&attribute(info,"AUDIO")!=null){top=b;only=attribute(info,"AUDIO");}
    boolean closer=url==null||Math.abs(h-wanted)<Math.abs(height-wanted)||h==height&&b>rate;
    if(codecs.contains("avc1")&&closer){url=resolve(base,line);height=h;rate=b;group=attribute(info,"AUDIO");}
    info=null;
   }
  }
  if(!video)return sounds.get(only)==null?null:new Pipes.Choice("Audio • M4A",sounds.get(only),"m4a",false,true,wanted,null);
  if(url==null)return null;
  String sound=sounds.get(group);
  return new Pipes.Choice(height+"p • MP4",url,"mp4",true,true,height,sound==null?null:new Pipes.Choice("Audio",sound,"m4a",false,true,0,null));
 }
 private static long number(String s){try{return Long.parseLong(s);}catch(NumberFormatException e){return 0;}}

 /** Removes every trace of an unfinished download. */
 public static void remove(File target){clear(target);discard(target);}

 // ---- Shared machinery ----

 private interface Work{void run(int part,AtomicBoolean abort)throws IOException;}
 private interface Call<T>{T run()throws IOException;}
 private interface Count{void add(int n);}
 /** Carries how much a failed read already reported, so progress can be taken back. */
 private static final class Partial extends IOException{
  final int reported;
  Partial(int reported,IOException cause){super(cause);this.reported=reported;}
 }

 private void parallel(int count,BitSet finished,Control control,Work work)throws IOException{
  Queue<Integer> todo=new ConcurrentLinkedQueue<>();
  for(int i=finished.nextClearBit(0);i<count;i=finished.nextClearBit(i+1))todo.add(i);
  AtomicBoolean abort=new AtomicBoolean();
  AtomicReference<IOException> failure=new AtomicReference<>();
  ExecutorService pool=Executors.newFixedThreadPool(Math.max(1,Math.min(WORKERS,todo.size())));
  for(int w=0;w<WORKERS;w++)pool.execute(()->{
   Integer i;
   while(!abort.get()&&(i=todo.poll())!=null){
    try{work.run(i,abort);}
    catch(IOException e){failure.compareAndSet(null,e);abort.set(true);}
    catch(RuntimeException e){failure.compareAndSet(null,new IOException(e));abort.set(true);}
   }
  });
  pool.shutdown();
  try{while(!pool.awaitTermination(200,TimeUnit.MILLISECONDS))if(control.cancelled())abort.set(true);}
  catch(InterruptedException e){abort.set(true);pool.shutdownNow();Thread.currentThread().interrupt();throw new InterruptedIOException();}
  stop(control);
  if(failure.get()!=null)throw failure.get();
 }
 private <T> T attempt(Control control,AtomicBoolean abort,Call<T> call,Count undo)throws IOException{
  for(int n=0;;n++){
   stop(control);
   if(abort.get())throw new InterruptedIOException();
   try{return call.run();}
   catch(IOException e){
    IOException cause=e;
    if(e instanceof Partial){undo.add(((Partial)e).reported);cause=(IOException)e.getCause();}
    if(cause instanceof Expired||cause instanceof Unsupported||cause instanceof InterruptedIOException&&!(cause instanceof SocketTimeoutException)||n+1>=TRIES)throw cause;
    pause(n,control);
   }
  }
 }
 /** @param exact expected size, or -1 */
 private static byte[] read(InputStream source,int exact,int limit,Control control,AtomicBoolean abort,Count report)throws IOException{
  int seen=0;
  try(InputStream in=source){
   ByteArrayOutputStream out=new ByteArrayOutputStream(exact>0?exact:65536);
   byte[] b=new byte[32768];int n;
   while((exact<0||seen<exact)&&(n=in.read(b))!=-1){
    stop(control);
    if(out.size()+n>limit)throw new Unsupported("Response too large");
    out.write(b,0,n);seen+=n;report.add(n);
   }
   if(exact>=0&&seen!=exact)throw new EOFException("Connection closed early");
   return out.toByteArray();
  }catch(IOException e){throw new Partial(seen,e);}
 }
 private static void stop(Control control)throws InterruptedIOException{
  if(control.cancelled())throw new InterruptedIOException("Cancelled");
 }
 private void pause(int attempt,Control control)throws IOException{
  long until=System.nanoTime()+(backoff<<attempt)*1_000_000L;
  while(System.nanoTime()<until){
   stop(control);
   try{Thread.sleep(Math.min(100,backoff));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
  }
 }
 private static long length(String range){
  if(range==null)return -1;
  try{return Long.parseLong(range.substring(range.lastIndexOf('/')+1).trim());}catch(NumberFormatException e){return -1;}
 }
 private static BitSet load(File target,String key,int count){
  File f=state(target);
  BitSet none=new BitSet(count);
  if(!f.exists())return none;
  if(key.startsWith("r")&&!target.exists())return none;
  try(DataInputStream in=new DataInputStream(new FileInputStream(f))){
   if(!in.readUTF().equals(key+"/"+count))return none;
   byte[] b=new byte[in.readInt()];in.readFully(b);
   return BitSet.valueOf(b);
  }catch(IOException|RuntimeException e){return none;}
 }
 private static void save(File target,String key,int count,BitSet done)throws IOException{
  File next=new File(state(target).getPath()+".new");
  try(DataOutputStream out=new DataOutputStream(new FileOutputStream(next))){
   byte[] b=done.toByteArray();
   out.writeUTF(key+"/"+count);out.writeInt(b.length);out.write(b);
  }
  if(!next.renameTo(state(target))){state(target).delete();if(!next.renameTo(state(target)))throw new IOException("Cannot save progress");}
 }
}

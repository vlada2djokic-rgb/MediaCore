package rs.mediacore.alpha;
import com.sun.net.httpserver.*;
import org.junit.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public class FetchTest{
 HttpServer server;String base;Path dir;byte[] song;
 final List<String> ranges=Collections.synchronizedList(new ArrayList<>());
 final Fetch fetch=new Fetch(u->(HttpURLConnection)new URL(u).openConnection(),5);
 static class Watch implements Fetch.Control{
  volatile boolean stop;volatile long done,total,stopAt=Long.MAX_VALUE;
  public boolean cancelled(){return stop;}
  public void progress(long d,long t){done=d;total=t;if(d>=stopAt)stop=true;}
 }
 @Before public void start()throws Exception{
  dir=Files.createTempDirectory("fetch");
  song=new byte[Fetch.PART*4+12345];new Random(7).nextBytes(song);
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.setExecutor(Executors.newFixedThreadPool(6));server.start();
  base="http://127.0.0.1:"+server.getAddress().getPort();
 }
 @After public void stop()throws Exception{
  server.stop(0);((ExecutorService)server.getExecutor()).shutdownNow();
  try(var s=Files.walk(dir)){s.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());}
 }
 File target(){return dir.resolve("song.m4a").toFile();}
 void range(HttpExchange x,byte[] data)throws IOException{
  String r=x.getRequestHeaders().getFirst("Range");ranges.add(String.valueOf(r));
  String[] p=r.substring(6).split("-");int a=Integer.parseInt(p[0]),b=Math.min(data.length-1,Integer.parseInt(p[1]));
  x.getResponseHeaders().add("Content-Range","bytes "+a+"-"+b+"/"+data.length);
  x.sendResponseHeaders(206,b-a+1);
  try(OutputStream o=x.getResponseBody()){o.write(data,a,b-a+1);}
 }
 static void send(HttpExchange x,int code,byte[] data)throws IOException{
  x.sendResponseHeaders(code,data.length==0?-1:data.length);try(OutputStream o=x.getResponseBody()){o.write(data);}
 }
 @Test public void readsBoundedRanges()throws Exception{
  server.createContext("/s",x->range(x,song));Watch w=new Watch();
  fetch.run(base+"/s",false,target(),w);
  assertArrayEquals(song,Files.readAllBytes(target().toPath()));
  assertEquals(song.length,w.done);assertEquals(song.length,w.total);
  assertEquals(6,ranges.size());assertFalse(ranges.contains("null"));
  assertEquals("bookkeeping removed",1,dir.toFile().list().length);
 }
 @Test public void resumesAfterStop()throws Exception{
  server.createContext("/s",x->range(x,song));Watch w=new Watch();w.stopAt=Fetch.PART*3L;
  try{fetch.run(base+"/s",false,target(),w);fail();}catch(InterruptedIOException expected){}
  ranges.clear();fetch.run(base+"/s",false,target(),new Watch());
  assertArrayEquals(song,Files.readAllBytes(target().toPath()));
  assertTrue("only missing parts: "+ranges,ranges.size()<6);
 }
 @Test public void expiredAddressContinuesWithNewOne()throws Exception{
  AtomicInteger n=new AtomicInteger();
  server.createContext("/old",x->{if(n.incrementAndGet()>3)send(x,403,new byte[0]);else range(x,song);});
  server.createContext("/new",x->range(x,song));
  try{fetch.run(base+"/old",false,target(),new Watch());fail();}catch(Fetch.Expired e){assertEquals(403,e.code);}
  ranges.clear();fetch.run(base+"/new",false,target(),new Watch());
  assertArrayEquals(song,Files.readAllBytes(target().toPath()));assertTrue(ranges.size()<6);
 }
 @Test public void retriesTemporaryFailure()throws Exception{
  AtomicInteger n=new AtomicInteger();
  server.createContext("/s",x->{if(n.incrementAndGet()%3==0)send(x,503,new byte[0]);else range(x,song);});
  Watch w=new Watch();fetch.run(base+"/s",false,target(),w);
  assertArrayEquals(song,Files.readAllBytes(target().toPath()));assertEquals(song.length,w.done);
 }
 @Test public void worksWithoutRangeSupport()throws Exception{
  server.createContext("/s",x->send(x,200,song));
  fetch.run(base+"/s",false,target(),new Watch());
  assertArrayEquals(song,Files.readAllBytes(target().toPath()));
 }
 @Test public void rejectsWebPage()throws Exception{
  server.createContext("/s",x->{x.getResponseHeaders().add("Content-Type","text/html");send(x,200,"<html>".getBytes());});
  try{fetch.run(base+"/s",false,target(),new Watch());fail();}catch(Fetch.Unsupported expected){}
  assertFalse(target().exists());
 }
 @Test public void joinsPlaylist()throws Exception{
  server.createContext("/master",x->send(x,200,("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nlow\n#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=9,BANDWIDTH=900\nlist\n").getBytes()));
  server.createContext("/list",x->send(x,200,("#EXTM3U\n#EXT-X-MAP:URI=\"p0\"\n#EXTINF:1,\np1\n#EXTINF:1,\np2\n#EXT-X-ENDLIST\n").getBytes()));
  for(int i=0;i<3;i++){byte[] b=("part"+i+";").getBytes();server.createContext("/p"+i,x->send(x,200,b));}
  fetch.run(base+"/master",true,target(),new Watch());
  assertEquals("part0;part1;part2;",Files.readString(target().toPath()));
  assertEquals(1,dir.toFile().list().length);
 }
 @Test public void refusesProtectedAndLive(){
  for(String s:new String[]{"#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\na\n#EXT-X-ENDLIST","#EXTM3U\n#EXTINF:1,\na\n","<html>"})
   try{Fetch.parse("https://example.org/l",s);fail(s);}catch(Fetch.Unsupported expected){}catch(IOException e){fail();}
 }
 @Test public void picksMatchingVariant()throws Exception{
  String m="#EXTM3U\n#EXT-X-MEDIA:URI=\"lo\",TYPE=AUDIO,GROUP-ID=\"1\"\n#EXT-X-MEDIA:URI=\"hi\",TYPE=AUDIO,GROUP-ID=\"2\"\n"
   +"#EXT-X-STREAM-INF:BANDWIDTH=3,CODECS=\"avc1.4D,mp4a.40.5\",RESOLUTION=640x360,AUDIO=\"1\"\nv360\n"
   +"#EXT-X-STREAM-INF:BANDWIDTH=9,CODECS=\"avc1.4D,mp4a.40.2\",RESOLUTION=1280x720,AUDIO=\"2\"\nv720\n"
   +"#EXT-X-STREAM-INF:BANDWIDTH=99,CODECS=\"vp09.00,mp4a.40.2\",RESOLUTION=1280x720,AUDIO=\"2\"\nvp9\n";
  var c=Fetch.variant("https://example.org/m",m,"v:720:mp4+");
  assertEquals("https://example.org/v720",c.url);assertEquals("https://example.org/hi",c.sound.url);assertTrue(c.hls);
  assertEquals("https://example.org/v360",Fetch.variant("https://example.org/m",m,"v:240:mp4+").url);
  assertEquals("https://example.org/hi",Fetch.variant("https://example.org/m",m,"a:128:m4a").url);
 }
 @Test public void onlyHttps()throws Exception{
  try{new Fetch().run("http://example.org/a.mp3",false,target(),new Watch());fail();}catch(Fetch.Unsupported expected){}
 }
}

package rs.mediacore.alpha;
import org.junit.Test;
import java.util.*;
import org.schabi.newpipe.extractor.MediaFormat;
import static org.junit.Assert.*;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.stream.*;
public class PipesTest{
 @Test public void httpsOnly(){
  assertTrue(Pipes.valid("https://example.org/music.mp3"));
  for(String s:new String[]{null,"","http://example.org","file:///tmp/song","https://user@example.org","https:///file"})assertFalse(Pipes.valid(s));
 }
 @Test public void distinctResults(){
  var song=new StreamInfoItem(0,"https://www.youtube.com/watch?v=aqz-KE-bpKQ","Film",StreamType.VIDEO_STREAM);
  var playlist=new PlaylistInfoItem(0,"https://www.youtube.com/playlist?list=PLabc","Lista");
  var bad=new PlaylistInfoItem(0,"file:///tmp","Other");
  var out=Pipes.collect(Arrays.asList(song,playlist,song,bad));
  assertEquals(2,out.size());assertEquals("Snimak",out.get(0).kind);assertEquals("Lista",out.get(1).kind);
 }
 @Test public void pageLimit(){
  var items=new ArrayList<PlaylistInfoItem>();
  for(int i=0;i<50;i++)items.add(new PlaylistInfoItem(0,"https://example.org/"+i,"List "+i));
  assertEquals(32,Pipes.collect(items).size());
 }
 static VideoStream video(int itag,String res,String codec,MediaFormat f)throws Exception{
  var i=org.schabi.newpipe.extractor.services.youtube.ItagItem.getItag(itag);i.setCodec(codec);
  return new VideoStream.Builder().setId(""+itag).setContent("https://example.org/"+itag,true).setIsVideoOnly(true).setMediaFormat(f).setResolution(res).setItagItem(i).build();
 }
 static AudioStream audio(String id,int rate,MediaFormat f){
  return new AudioStream.Builder().setId(id).setContent("https://example.org/"+id,true).setAverageBitrate(rate).setMediaFormat(f).build();
 }
 @Test public void pairsPictureWithSound()throws Exception{
  var all=Pipes.choices(List.of(),List.of(video(248,"1080p","vp9",MediaFormat.WEBM),video(137,"1080p","avc1.640028",MediaFormat.MPEG_4),video(313,"2160p","vp9",MediaFormat.WEBM)),
   List.of(audio("a48",48,MediaFormat.M4A),audio("a128",128,MediaFormat.M4A),audio("o160",160,MediaFormat.WEBMA_OPUS)));
  assertEquals("v:2160:webm+",all.get(0).key());assertEquals("https://example.org/o160",all.get(0).sound.url);
  assertEquals("v:1080:mp4+",all.get(1).key());assertEquals("https://example.org/a128",all.get(1).sound.url);
  assertEquals("a:160:opus",all.get(2).key());assertEquals(5,all.size());
  assertSame(all.get(1),Pipes.again(all,"v:1080:mp4+"));assertSame(all.get(1),Pipes.again(all,"v:720:mp4+"));
  assertEquals(128,Pipes.again(all,"a:130:m4a").quality);
 }
 /** Contacts real services: ./gradlew :provider:test -Plive */
 @Test public void live()throws Exception{
  org.junit.Assume.assumeTrue(Boolean.getBoolean("live"));
  for(String url:new String[]{"https://www.youtube.com/watch?v=aqz-KE-bpKQ",Pipes.search("SoundCloud","creative commons music").stream().filter(e->e.kind.equals("Snimak")).findFirst().get().url}){
   var m=Pipes.media(url);System.out.println("LIVE "+m.title+" play="+m.play.size());
   for(var c:m.save)System.out.println("LIVE   "+c.label+" "+c.key());
   var c=Pipes.again(m.save,"a:128:m4a");
   var f=java.io.File.createTempFile("live",".m4a");long t=System.nanoTime();
   new Fetch().run(c.url,c.hls,f,new Fetch.Control(){public boolean cancelled(){return false;}public void progress(long d,long n){}});
   System.out.printf("LIVE   saved %s %d KB in %.1f s%n",c.label,f.length()/1024,(System.nanoTime()-t)/1e9);
   assertTrue(f.length()>500000);f.delete();
  }
 }
 @Test(expected=IllegalArgumentException.class) public void unknownProvider()throws Exception{Pipes.search("invalid","test");}
}

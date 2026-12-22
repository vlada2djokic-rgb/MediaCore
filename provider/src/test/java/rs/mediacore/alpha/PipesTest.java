package rs.mediacore.alpha;
import org.junit.Test;
import java.util.*;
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
 @Test(expected=IllegalArgumentException.class) public void unknownProvider()throws Exception{Pipes.search("invalid","test");}
}

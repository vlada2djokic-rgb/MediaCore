package rs.mediacore.alpha;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.*;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.*;
import org.schabi.newpipe.extractor.channel.*;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo;
import org.schabi.newpipe.extractor.playlist.*;

public final class Pipes {
 private Pipes(){}
 public static final class Entry {
  public final String title,url,kind,author,image;
  public Entry(String t,String u,String k,String a,String img){
   title=t==null?"":t;url=u;kind=k;author=a==null?"":a;image=img;
  }
 }
 public static final class Choice{
  public final String label,url,ext;
  public final boolean video,hls;
  public Choice(String l,String u,String e,boolean v,boolean h){
   label=l;url=u;ext=e;video=v;hls=h;
  }
 }
 static boolean valid(String url){
  if(url==null)return false;
  try{URI u=URI.create(url);return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null;}
  catch(IllegalArgumentException e){return false;}
 }
 static class Net extends Downloader{
  @Override public Response execute(Request r)throws IOException,ReCaptchaException{
   if(!valid(r.url()))throw new IOException("HTTPS required");
   HttpsURLConnection c=(HttpsURLConnection)new URL(r.url()).openConnection();
   try{
    c.setConnectTimeout(10000);c.setReadTimeout(18000);
    c.setRequestMethod(r.httpMethod());
    c.setRequestProperty("User-Agent","Mozilla/5.0 (Android 14; Mobile; rv:130.0) Gecko/130.0 Firefox/130.0");
    for(Map.Entry<String,List<String>> h:r.headers().entrySet()){
     c.setRequestProperty(h.getKey(),String.join(", ",h.getValue()));
    }
    c.setRequestProperty("Accept-Encoding","gzip");
    if(r.dataToSend()!=null){
     c.setDoOutput(true);
     try(OutputStream out=c.getOutputStream()){out.write(r.dataToSend());}
    }
    int n=c.getResponseCode();
    if(n==429)throw new ReCaptchaException("Too many requests",r.url());
    InputStream raw=n>=400?c.getErrorStream():c.getInputStream();
    ByteArrayOutputStream body=new ByteArrayOutputStream();
    if(raw!=null)try(InputStream in="gzip".equalsIgnoreCase(c.getContentEncoding())?new GZIPInputStream(raw):raw){
     byte[] b=new byte[16384];int k;
     while((k=in.read(b))!=-1){
      if(body.size()+k>16*1024*1024)throw new IOException("Response too large");
      body.write(b,0,k);
     }
    }
    Map<String,List<String>> headers=new HashMap<>(c.getHeaderFields());headers.remove(null);
    return new Response(n,c.getResponseMessage(),headers,new String(body.toByteArray(),StandardCharsets.UTF_8),c.getURL().toString());
   }finally{c.disconnect();}
  }
 }
 private static boolean ready;
 private static synchronized void init(){if(!ready){NewPipe.init(new Net());ready=true;}}
 static List<Entry> collect(List<? extends InfoItem> source){
  Map<String,Entry> map=new LinkedHashMap<>();
  for(InfoItem i:source){
   if(!valid(i.getUrl()))continue;
   String type=i instanceof StreamInfoItem?"Snimak":i instanceof ChannelInfoItem?"Kanal":i instanceof PlaylistInfoItem?"Lista":"";
   if(type.isEmpty())continue;
   String image="";
   for(Image im:i.getThumbnails())if(valid(im.getUrl())){image=im.getUrl();if(im.getWidth()>=180)break;}
   map.put(i.getUrl(),new Entry(i.getName(),i.getUrl(),type,i instanceof StreamInfoItem?((StreamInfoItem)i).getUploaderName():"",image));
   if(map.size()>=32)break;
  }
  return new ArrayList<>(map.values());
 }
 public static List<Entry> search(String provider,String query)throws Exception{
  init();
  StreamingService s;
  switch(provider){
   case "YouTube":s=ServiceList.YouTube;break;
   case "SoundCloud":s=ServiceList.SoundCloud;break;
   case "Bandcamp":s=ServiceList.Bandcamp;break;
   default:throw new IllegalArgumentException();
  }
  var extractor=s.getSearchExtractor(query);extractor.fetchPage();return collect(SearchInfo.getInfo(extractor).getRelatedItems());
 }
 public static List<Entry> open(Entry e)throws Exception{
  init();
  if(e.kind.equals("Lista"))return collect(PlaylistInfo.getInfo(e.url).getRelatedItems());
  ChannelInfo channel=ChannelInfo.getInfo(e.url);
  if(channel.getTabs().isEmpty())return Collections.emptyList();
  return collect(ChannelTabInfo.getInfo(NewPipe.getServiceByUrl(e.url),channel.getTabs().get(0)).getRelatedItems());
 }
 public static List<Choice> streams(String url)throws Exception{
  init();
  StreamInfo info=StreamInfo.getInfo(url);
  List<Choice> result=new ArrayList<>();
  if(valid(info.getHlsUrl()))result.add(new Choice("Adaptivni HLS",info.getHlsUrl(),"m3u8",true,true));
  for(VideoStream s:info.getVideoStreams())append(result,s,s.getResolution(),true);
  for(AudioStream s:info.getAudioStreams())append(result,s,s.getAverageBitrate()>0?s.getAverageBitrate()+" kbps":"Audio",false);
  return result;
 }
 static void append(List<Choice> result,Stream s,String label,boolean video){
  if(!s.isUrl()||!valid(s.getContent()))return;
  boolean hls=s.getDeliveryMethod()==DeliveryMethod.HLS;
  if(!hls&&s.getDeliveryMethod()!=DeliveryMethod.PROGRESSIVE_HTTP)return;
  String ext=hls?"m3u8":s.getFormat()==null?"media":s.getFormat().getSuffix();
  for(Choice c:result)if(c.url.equals(s.getContent()))return;
  result.add(new Choice(label+" • "+ext.toUpperCase(Locale.ROOT),s.getContent(),ext,video,hls));
 }
}

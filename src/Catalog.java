package rs.mediacore.alpha;

import android.content.Context;
import androidx.room.*;
import androidx.annotation.NonNull;
import java.util.*;
import java.util.concurrent.*;

@Database(entities={Catalog.Row.class},version=1,exportSchema=false)
public abstract class Catalog extends RoomDatabase{
 @Entity(tableName="tracks")
 public static class Row{
  @PrimaryKey @NonNull public String uri;
  public String title,kind;
  public int position;
  public Row(@NonNull String uri,String title,String kind,int position){
   this.uri=uri;this.title=title;this.kind=kind;this.position=position;
  }
 }
 @Dao public interface Library{
  @Query("SELECT * FROM tracks ORDER BY position") List<Row> all();
  @Query("DELETE FROM tracks") void clear();
  @Insert(onConflict=OnConflictStrategy.REPLACE) void insert(List<Row> tracks);
  @Transaction default void replace(List<Row> tracks){clear();insert(tracks);}
 }
 public abstract Library entries();
 public static final ExecutorService serial=Executors.newSingleThreadExecutor();
 private static Catalog instance;
 public static synchronized Catalog get(Context ctx){
  if(instance==null) instance=Room.databaseBuilder(ctx.getApplicationContext(),Catalog.class,"media.db").build();
  return instance;
 }
}

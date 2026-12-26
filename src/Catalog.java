package rs.mediacore.alpha;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.*;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import java.util.*;
import java.util.concurrent.*;

@Database(entities={Catalog.Row.class,Catalog.Info.class,Catalog.Lyric.class,Catalog.Job.class},version=3,exportSchema=false)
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
 /** Tags and listening history of one track. Stored per row, so playback never rewrites the library. */
 @Entity(tableName="info")
 public static class Info{
  @PrimaryKey @NonNull public String uri="";
  public String artist,album,genre,image;
  public int plays;
  public long played,heard;
  /** Where a long item was left and its length, in milliseconds. */
  public long at,length;
  /** Measured loudness in LUFS, or 0 when unknown. */
  public float level;
  public boolean scanned;
 }
 @Entity(tableName="lyrics")
 public static class Lyric{
  @PrimaryKey @NonNull public String uri;
  public String text;
  public Lyric(@NonNull String uri,String text){this.uri=uri;this.text=text;}
 }
 @Entity(tableName="downloads")
 public static class Job{
  @PrimaryKey(autoGenerate=true) public long id;
  /** Page address, or the file itself when {@link #choice} is empty. */
  public String source;
  public String choice,title,author,image,label,error,uri;
  public boolean video,mp3;
  public int state;
  public long done,total,created;
  /** Library playlist that gets the finished file, or empty. */
  public String list;
 }
 @Dao public interface Library{
  @Query("SELECT * FROM tracks ORDER BY position") List<Row> all();
  @Query("DELETE FROM tracks") void clear();
  @Insert(onConflict=OnConflictStrategy.REPLACE) void insert(List<Row> tracks);
  @Transaction default void replace(List<Row> tracks){clear();insert(tracks);}

  @Query("SELECT * FROM info") List<Info> info();
  @Insert(onConflict=OnConflictStrategy.REPLACE) void put(List<Info> info);
  @Query("DELETE FROM info WHERE uri=:uri") void forget(String uri);

  @Query("SELECT text FROM lyrics WHERE uri=:uri") String lyrics(String uri);
  @Insert(onConflict=OnConflictStrategy.REPLACE) void put(Lyric lyric);
  @Query("DELETE FROM lyrics WHERE uri=:uri") void forgetLyrics(String uri);

  @Query("SELECT * FROM downloads ORDER BY id") List<Job> jobs();
  @Insert(onConflict=OnConflictStrategy.REPLACE) long put(Job job);
  @Query("DELETE FROM downloads WHERE id=:id") void remove(long id);
 }
 public abstract Library entries();
 public static final ExecutorService serial=Executors.newSingleThreadExecutor();
 private static Catalog instance;
 static final Migration V2=new Migration(1,2){
  @Override public void migrate(@NonNull SupportSQLiteDatabase db){
   db.execSQL("CREATE TABLE IF NOT EXISTS `info` (`uri` TEXT NOT NULL, `artist` TEXT, `album` TEXT, `genre` TEXT, `image` TEXT, `plays` INTEGER NOT NULL, `played` INTEGER NOT NULL, `heard` INTEGER NOT NULL, `scanned` INTEGER NOT NULL, PRIMARY KEY(`uri`))");
   db.execSQL("CREATE TABLE IF NOT EXISTS `lyrics` (`uri` TEXT NOT NULL, `text` TEXT, PRIMARY KEY(`uri`))");
   db.execSQL("CREATE TABLE IF NOT EXISTS `downloads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `source` TEXT, `choice` TEXT, `title` TEXT, `author` TEXT, `image` TEXT, `label` TEXT, `error` TEXT, `uri` TEXT, `video` INTEGER NOT NULL, `mp3` INTEGER NOT NULL, `state` INTEGER NOT NULL, `done` INTEGER NOT NULL, `total` INTEGER NOT NULL, `created` INTEGER NOT NULL)");
  }
 };
 static final Migration V3=new Migration(2,3){
  @Override public void migrate(@NonNull SupportSQLiteDatabase db){
   db.execSQL("ALTER TABLE `info` ADD COLUMN `at` INTEGER NOT NULL DEFAULT 0");
   db.execSQL("ALTER TABLE `info` ADD COLUMN `length` INTEGER NOT NULL DEFAULT 0");
   db.execSQL("ALTER TABLE `info` ADD COLUMN `level` REAL NOT NULL DEFAULT 0");
   db.execSQL("ALTER TABLE `downloads` ADD COLUMN `list` TEXT");
  }
 };
 public static synchronized Catalog get(Context ctx){
  if(instance==null)instance=Room.databaseBuilder(ctx.getApplicationContext(),Catalog.class,"media.db").addMigrations(V2,V3).build();
  return instance;
 }
}

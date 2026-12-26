package com.platines.android;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import com.platines.core.HistoryEntry;
import com.platines.core.Lyrics;
import com.platines.core.Schema;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** La base du téléphone : le même schéma que sur PC ({@code schema.sql} et ses migrations). */
final class AndroidStore implements Store {
  /** Un fichier de musique trouvé sur le téléphone. */
  record Found(
      String path,
      long size,
      long mtime,
      String artist,
      String title,
      String album,
      double duration) {}

  private final SQLiteDatabase db;

  AndroidStore(Context context) {
    // Pas de SQLiteOpenHelper : il tient lui-même user_version, qui sert aux migrations.
    db = context.openOrCreateDatabase("platines.db", Context.MODE_PRIVATE, null);
    db.enableWriteAheadLogging();
    for (String sql : schema().split(";")) if (!sql.isBlank()) db.execSQL(sql);
    for (int i = db.getVersion(); i < Schema.MIGRATIONS.size(); i++) {
      db.beginTransaction();
      try {
        db.execSQL(Schema.MIGRATIONS.get(i));
        db.setVersion(i + 1);
        db.setTransactionSuccessful();
      } finally {
        db.endTransaction();
      }
    }
  }

  private static String schema() {
    try (InputStream in = Store.class.getResourceAsStream("/schema.sql")) {
      // Les commentaires d'abord : ils contiennent des points-virgules en puissance.
      // InputStream.readAllBytes n'existe qu'à partir d'Android 13.
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] chunk = new byte[4096];
      for (int n; (n = in.read(chunk)) >= 0; ) bytes.write(chunk, 0, n);
      return new String(bytes.toByteArray(), StandardCharsets.UTF_8).replaceAll("--[^\n]*", "");
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Aligne la bibliothèque sur les fichiers présents ; renvoie le nombre de nouveautés. */
  synchronized int sync(List<Found> files) {
    Map<String, long[]> known = new HashMap<>();
    try (Cursor c = query("SELECT path_key,size,mtime,missing FROM tracks")) {
      while (c.moveToNext())
        known.put(c.getString(0), new long[] {c.getLong(1), c.getLong(2), c.getLong(3)});
    }
    int changed = 0;
    db.beginTransaction();
    try {
      for (Found f : files) {
        String key = Track.key(f.path());
        long[] state = known.remove(key);
        if (state != null && state[0] == f.size() && state[1] == f.mtime() && state[2] == 0)
          continue;
        changed++;
        run("DELETE FROM maps WHERE track_id IN (SELECT id FROM tracks WHERE path_key=?)", key);
        run(
            "INSERT INTO tracks(path,path_key,size,mtime,artist,title,album,duration)"
                + " VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(path_key) DO UPDATE SET"
                + " path=excluded.path, size=excluded.size, mtime=excluded.mtime, missing=0,"
                + " artist=excluded.artist, title=excluded.title, album=excluded.album,"
                + " duration=excluded.duration, wave=NULL",
            f.path(),
            key,
            f.size(),
            f.mtime(),
            f.artist(),
            f.title(),
            f.album(),
            f.duration());
      }
      for (String gone : known.keySet()) run("UPDATE tracks SET missing=1 WHERE path_key=?", gone);
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
    return changed;
  }

  private Cursor query(String sql, Object... args) {
    String[] text = new String[args.length];
    for (int i = 0; i < args.length; i++) text[i] = String.valueOf(args[i]);
    return db.rawQuery(sql, text);
  }

  private void bind(SQLiteStatement statement, Object[] args) {
    for (int i = 0; i < args.length; i++) {
      Object a = args[i];
      if (a == null) statement.bindNull(i + 1);
      else if (a instanceof byte[] bytes) statement.bindBlob(i + 1, bytes);
      else if (a instanceof Double || a instanceof Float)
        statement.bindDouble(i + 1, ((Number) a).doubleValue());
      else if (a instanceof Number n) statement.bindLong(i + 1, n.longValue());
      else statement.bindString(i + 1, a.toString());
    }
  }

  private int run(String sql, Object... args) {
    try (SQLiteStatement statement = db.compileStatement(sql)) {
      bind(statement, args);
      return statement.executeUpdateDelete();
    }
  }

  private static final String TRACK_COLUMNS =
      "t.id,t.path,t.artist,t.title,t.album,t.duration,t.bpm,t.key_id,t.gain,t.sound_start,"
          + "t.sound_end,t.analysis,t.starts+t.mixxx_plays,t.fulls,t.mixxx_plays,t.thumbs";

  private static Track track(Cursor c) {
    return new Track(
        c.getLong(0),
        c.getString(1),
        c.getString(2),
        c.getString(3),
        c.getString(4),
        c.getDouble(5),
        c.getDouble(6),
        c.getInt(7),
        c.getDouble(8),
        c.getDouble(9),
        c.getDouble(10),
        c.getString(11),
        c.getInt(12),
        c.getInt(13),
        c.getInt(14),
        c.getInt(15));
  }

  @Override
  public synchronized List<Track> tracks() {
    List<Track> out = new ArrayList<>();
    try (Cursor c =
        query(
            "SELECT "
                + TRACK_COLUMNS
                + " FROM tracks t WHERE t.missing=0 ORDER BY t.artist COLLATE NOCASE,"
                + " t.album COLLATE NOCASE, t.title COLLATE NOCASE")) {
      while (c.moveToNext()) out.add(track(c));
    }
    return out;
  }

  @Override
  public synchronized List<HistoryEntry> history(int limit, int offset) {
    List<HistoryEntry> out = new ArrayList<>();
    try (Cursor c =
        query(
            "SELECT "
                + TRACK_COLUMNS
                + ",p.started_at,p.full,p.source FROM plays p JOIN tracks t ON t.id=p.track_id"
                + " WHERE t.missing=0 ORDER BY replace(p.started_at,'T',' ') DESC, p.id DESC"
                + " LIMIT "
                + limit
                + " OFFSET "
                + offset)) {
      while (c.moveToNext())
        out.add(
            new HistoryEntry(
                track(c), c.getString(16), c.isNull(17) ? -1 : c.getInt(17), c.getString(18)));
    }
    return out;
  }

  @Override
  public synchronized List<Long> queue(Side side) {
    List<Long> out = new ArrayList<>();
    try (Cursor c =
        query(
            "SELECT q.track_id FROM queue q JOIN tracks t ON t.id=q.track_id"
                + " WHERE q.side=? AND t.missing=0 ORDER BY q.position",
            side.ordinal())) {
      while (c.moveToNext()) out.add(c.getLong(0));
    }
    return out;
  }

  @Override
  public synchronized void saveQueue(Side side, List<Long> ids) {
    db.beginTransaction();
    try {
      run("DELETE FROM queue WHERE side=?", side.ordinal());
      // Une seule requête préparée : une file répartie compte plus de mille lignes.
      try (SQLiteStatement insert = db.compileStatement("INSERT INTO queue VALUES(?,?,?)")) {
        for (int i = 0; i < ids.size(); i++) {
          bind(insert, new Object[] {side.ordinal(), i, ids.get(i)});
          insert.executeInsert();
        }
      }
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  @Override
  public synchronized long playStarted(long trackId) {
    Instant at = Instant.now();
    long id;
    // executeInsert rend le numéro de la ligne créée. « SELECT last_insert_rowid() » ne convient
    // pas : avec le journal WAL, la lecture passe par une autre connexion, qui répond 0.
    try (SQLiteStatement insert =
        db.compileStatement(
            "INSERT OR IGNORE INTO plays(track_id,started_at,source) VALUES(?,?,'platines')")) {
      while (true) {
        bind(insert, new Object[] {trackId, at.toString()});
        id = insert.executeInsert();
        if (id != -1) break;
        at = at.plusNanos(1000);
      }
    }
    run("UPDATE tracks SET starts=starts+1 WHERE id=?", trackId);
    return id;
  }

  @Override
  public synchronized void playFinished(long playId, boolean full) {
    int n = run("UPDATE plays SET full=? WHERE id=? AND full IS NULL", full ? 1 : 0, playId);
    if (n > 0 && full)
      run(
          "UPDATE tracks SET fulls=fulls+1 WHERE id=(SELECT track_id FROM plays WHERE id=?)",
          playId);
  }

  @Override
  public synchronized void saveAnalysis(
      long id, double bpm, int keyId, double gain, double start, double end, String analysis) {
    run(
        "UPDATE tracks SET bpm=?, key_id=?, gain=?, sound_start=?, sound_end=?, analysis=?"
            + " WHERE id=?",
        bpm,
        keyId,
        gain,
        start,
        end,
        analysis,
        id);
  }

  @Override
  public synchronized byte[] wave(long id) {
    try (Cursor c = query("SELECT wave FROM tracks WHERE id=?", id)) {
      return c.moveToNext() ? c.getBlob(0) : null;
    }
  }

  @Override
  public synchronized void saveWave(long id, byte[] wave) {
    run("UPDATE tracks SET wave=? WHERE id=?", wave, id);
  }

  @Override
  public synchronized byte[] songMap(long id, double bpm) {
    try (Cursor c = query("SELECT bpm,body FROM maps WHERE track_id=?", id)) {
      return c.moveToNext() && c.getDouble(0) == bpm ? c.getBlob(1) : null;
    }
  }

  @Override
  public synchronized void saveSongMap(long id, double bpm, byte[] map) {
    run("INSERT OR REPLACE INTO maps(track_id,bpm,body) VALUES(?,?,?)", id, bpm, map);
  }

  @Override
  public synchronized Lyrics lyrics(long trackId) {
    try (Cursor c =
        query("SELECT failed,body,edited,hidden FROM lyrics WHERE track_id=?", trackId)) {
      if (!c.moveToNext()) return null;
      boolean failed = c.getInt(0) != 0;
      return new Lyrics(
          failed,
          failed ? List.of() : Lyrics.decode(c.getString(1)).lines(),
          c.getInt(2) != 0,
          c.getInt(3) != 0);
    }
  }

  @Override
  public synchronized void saveLyrics(long trackId, Lyrics lyrics) {
    run(
        "INSERT OR REPLACE INTO lyrics(track_id,failed,body,edited,hidden) VALUES(?,?,?,?,?)",
        trackId,
        lyrics.failed() ? 1 : 0,
        lyrics.encode(),
        lyrics.edited() ? 1 : 0,
        lyrics.hidden() ? 1 : 0);
  }

  @Override
  public synchronized Map<Long, String> lyricsTexts() {
    Map<Long, String> out = new HashMap<>();
    try (Cursor c = query("SELECT track_id,body FROM lyrics WHERE failed=0 AND hidden=0")) {
      while (c.moveToNext()) out.put(c.getLong(0), Lyrics.decode(c.getString(1)).text());
    }
    return out;
  }

  @Override
  public synchronized Set<Long> lyricsDone() {
    Set<Long> out = new HashSet<>();
    try (Cursor c = query("SELECT track_id FROM lyrics")) {
      while (c.moveToNext()) out.add(c.getLong(0));
    }
    return out;
  }

  @Override
  public synchronized void setThumbs(long trackId, int thumbs) {
    run("UPDATE tracks SET thumbs=? WHERE id=?", thumbs, trackId);
  }

  @Override
  public synchronized int record(long trackId, int level) {
    try (Cursor c =
        query("SELECT points FROM records WHERE track_id=? AND level=?", trackId, level)) {
      return c.moveToNext() ? c.getInt(0) : 0;
    }
  }

  @Override
  public synchronized void saveRecord(long trackId, int level, int points, int combo) {
    run(
        "INSERT INTO records(track_id,level,points,combo,day) VALUES(?,?,?,?,date('now'))"
            + " ON CONFLICT(track_id,level) DO UPDATE SET points=excluded.points,"
            + " combo=excluded.combo, day=excluded.day WHERE excluded.points > records.points",
        trackId,
        level,
        points,
        combo);
  }

  @Override
  public synchronized String setting(String key, String fallback) {
    try (Cursor c = query("SELECT v FROM settings WHERE k=?", key)) {
      return c.moveToNext() ? c.getString(0) : fallback;
    }
  }

  @Override
  public synchronized void setSetting(String key, String value) {
    run("INSERT INTO settings VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", key, value);
  }
}

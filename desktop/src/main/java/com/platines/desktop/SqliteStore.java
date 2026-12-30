package com.platines.desktop;

import com.platines.core.HistoryEntry;
import com.platines.core.Lyrics;
import com.platines.core.Schema;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SqliteStore implements Store, AutoCloseable {
  private final Connection db;
  private volatile long revision;

  public SqliteStore(Path file) {
    try {
      Files.createDirectories(file.toAbsolutePath().getParent());
      db = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
      String schema;
      try (InputStream in = Store.class.getResourceAsStream("/schema.sql")) {
        schema = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
      try (Statement s = db.createStatement()) {
        s.execute("PRAGMA journal_mode=WAL");
        s.execute("PRAGMA synchronous=NORMAL");
        for (String sql : schema.split(";")) if (!sql.isBlank()) s.execute(sql);
        int applied;
        try (ResultSet r = s.executeQuery("PRAGMA user_version")) {
          applied = r.next() ? r.getInt(1) : 0;
        }
        for (int i = applied; i < Schema.MIGRATIONS.size(); i++) {
          int version = i + 1;
          transaction(
              () -> {
                run(Schema.MIGRATIONS.get(version - 1));
                run("PRAGMA user_version=" + version);
              });
        }
      }
    } catch (SQLException | IOException e) {
      throw new IllegalStateException("Base illisible : " + file, e);
    }
  }

  private PreparedStatement prep(String sql, Object... args) throws SQLException {
    PreparedStatement p = db.prepareStatement(sql);
    for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
    return p;
  }

  /**
   * Change à chaque écriture qui touche ce que montre la bibliothèque (morceaux, écoutes, paroles)
   * : l'interface ne relit la base que si ce nombre a bougé. Réglages, files et records n'y
   * comptent pas : l'état des platines s'enregistre chaque seconde.
   */
  public long revision() {
    return revision;
  }

  private static boolean shown(String sql) {
    return !sql.startsWith("INSERT INTO settings")
        && !sql.startsWith("INSERT INTO queue")
        && !sql.startsWith("DELETE FROM queue")
        && !sql.startsWith("INSERT INTO records")
        && !sql.startsWith("UPDATE tracks SET wave")
        && !sql.startsWith("INSERT OR REPLACE INTO maps");
  }

  synchronized int run(String sql, Object... args) {
    if (shown(sql)) revision++;
    try (PreparedStatement p = prep(sql, args)) {
      return p.executeUpdate();
    } catch (SQLException e) {
      throw new IllegalStateException(sql, e);
    }
  }

  synchronized void transaction(Runnable work) {
    try {
      db.setAutoCommit(false);
      try {
        work.run();
        db.commit();
      } catch (RuntimeException e) {
        db.rollback();
        throw e;
      } finally {
        db.setAutoCommit(true);
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final String TRACK_COLUMNS =
      "t.id,t.path,t.artist,t.title,t.album,t.duration,t.bpm,t.key_id,t.gain,t.sound_start,"
          + "t.sound_end,t.analysis,t.starts+t.mixxx_plays,t.fulls,t.mixxx_plays,t.thumbs";

  /** Les seize colonnes de {@link #TRACK_COLUMNS}, à partir de la première. */
  private static Track track(ResultSet r) throws SQLException {
    return new Track(
        r.getLong(1),
        r.getString(2),
        r.getString(3),
        r.getString(4),
        r.getString(5),
        r.getDouble(6),
        r.getDouble(7),
        r.getInt(8),
        r.getDouble(9),
        r.getDouble(10),
        r.getDouble(11),
        r.getString(12),
        r.getInt(13),
        r.getInt(14),
        r.getInt(15),
        r.getInt(16));
  }

  @Override
  public synchronized List<Track> tracks() {
    String sql =
        "SELECT "
            + TRACK_COLUMNS
            + " FROM tracks t WHERE t.missing=0 "
            + "ORDER BY t.artist COLLATE NOCASE, t.album COLLATE NOCASE, t.title COLLATE NOCASE";
    List<Track> out = new ArrayList<>();
    try (PreparedStatement p = prep(sql);
        ResultSet r = p.executeQuery()) {
      while (r.next()) out.add(track(r));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  @Override
  public synchronized List<HistoryEntry> history(int limit, int offset) {
    // Les dates de Platines ont un T (ISO), celles de Mixxx une espace : on les compare pareil.
    String sql =
        "SELECT "
            + TRACK_COLUMNS
            + ",p.started_at,p.full,p.source FROM plays p JOIN tracks t ON t.id=p.track_id "
            + "WHERE t.missing=0 ORDER BY replace(p.started_at,'T',' ') DESC, p.id DESC LIMIT ? OFFSET ?";
    List<HistoryEntry> out = new ArrayList<>();
    try (PreparedStatement p = prep(sql, limit, offset);
        ResultSet r = p.executeQuery()) {
      while (r.next()) {
        int full = r.getObject(18) == null ? -1 : r.getInt(18);
        out.add(new HistoryEntry(track(r), r.getString(17), full, r.getString(19)));
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  /** État connu d'un fichier, pour le scan incrémental : {taille, date}, ou null. */
  synchronized long[] fileState(String path) {
    try (PreparedStatement p =
            prep("SELECT size,mtime FROM tracks WHERE path_key=? AND missing=0", Track.key(path));
        ResultSet r = p.executeQuery()) {
      return r.next() ? new long[] {r.getLong(1), r.getLong(2)} : null;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Fichier nouveau ou modifié : tags relus, analyse à refaire, compteurs conservés. */
  void putFile(
      String path, long size, long mtime, String artist, String title, String album, double dur) {
    run(
        "DELETE FROM lyrics WHERE edited=0 AND hidden=0"
            + " AND track_id IN (SELECT id FROM tracks WHERE path_key=?)",
        Track.key(path));
    run(
        "DELETE FROM maps WHERE track_id IN (SELECT id FROM tracks WHERE path_key=?)",
        Track.key(path));
    run(
        "DELETE FROM stems WHERE track_id IN (SELECT id FROM tracks WHERE path_key=?)",
        Track.key(path));
    run(
        "INSERT INTO tracks(path,path_key,size,mtime,artist,title,album,duration)"
            + " VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(path_key) DO UPDATE SET path=excluded.path,"
            + " size=excluded.size, mtime=excluded.mtime, missing=0, artist=excluded.artist,"
            + " title=excluded.title, album=excluded.album, duration=excluded.duration,"
            + " analysis='', bpm=0, key_id=0, gain=0, sound_start=0, sound_end=0, wave=NULL",
        path,
        Track.key(path),
        size,
        mtime,
        artist,
        title,
        album,
        dur);
  }

  /**
   * Platines vient d'écrire des tags dans ce fichier : on retient sa nouvelle taille et sa date,
   * sinon le prochain scan le croirait changé et jetterait son analyse et ses paroles.
   */
  void fileRewritten(String path, long size, long mtime) {
    run("UPDATE tracks SET size=?, mtime=? WHERE path_key=?", size, mtime, Track.key(path));
  }

  synchronized List<String> knownPaths() {
    List<String> out = new ArrayList<>();
    try (PreparedStatement p = prep("SELECT path FROM tracks WHERE missing=0");
        ResultSet r = p.executeQuery()) {
      while (r.next()) out.add(r.getString(1));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  void markMissing(String path) {
    run("UPDATE tracks SET missing=1 WHERE path_key=?", Track.key(path));
  }

  synchronized long idOf(String path) {
    try (PreparedStatement p = prep("SELECT id FROM tracks WHERE path_key=?", Track.key(path));
        ResultSet r = p.executeQuery()) {
      return r.next() ? r.getLong(1) : -1;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void saveAnalysis(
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
    try (PreparedStatement p = prep("SELECT wave FROM tracks WHERE id=?", id);
        ResultSet r = p.executeQuery()) {
      return r.next() ? r.getBytes(1) : null;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void saveWave(long id, byte[] wave) {
    run("UPDATE tracks SET wave=? WHERE id=?", wave, id);
  }

  @Override
  public synchronized byte[] songMap(long id, double bpm) {
    try (PreparedStatement p = prep("SELECT bpm,body FROM maps WHERE track_id=?", id);
        ResultSet r = p.executeQuery()) {
      return r.next() && r.getDouble(1) == bpm ? r.getBytes(2) : null;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void saveSongMap(long id, double bpm, byte[] map) {
    run("INSERT OR REPLACE INTO maps(track_id,bpm,body) VALUES(?,?,?)", id, bpm, map);
  }

  /** Les morceaux dont la séparation des pistes a réussi ; voir {@link Stems#ready}. */
  synchronized Set<Long> stems() {
    return stems(false);
  }

  /** Les morceaux qui n'ont pas pu être séparés. */
  public synchronized Set<Long> failedStems() {
    return stems(true);
  }

  private Set<Long> stems(boolean failed) {
    Set<Long> ids = new HashSet<>();
    try (PreparedStatement p = prep("SELECT track_id FROM stems WHERE failed=?", failed ? 1 : 0);
        ResultSet r = p.executeQuery()) {
      while (r.next()) ids.add(r.getLong(1));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return ids;
  }

  void saveStems(long trackId, boolean failed) {
    run("INSERT OR REPLACE INTO stems(track_id,failed) VALUES(?,?)", trackId, failed ? 1 : 0);
  }

  void forgetStems(List<Long> trackIds) {
    for (long id : trackIds) run("DELETE FROM stems WHERE track_id=?", id);
  }

  void clearStems() {
    run("DELETE FROM stems");
  }

  @Override
  public synchronized Lyrics lyrics(long trackId) {
    try (PreparedStatement p =
            prep("SELECT failed,body,edited,hidden FROM lyrics WHERE track_id=?", trackId);
        ResultSet r = p.executeQuery()) {
      if (!r.next()) return null;
      boolean failed = r.getInt(1) != 0;
      return new Lyrics(
          failed,
          failed ? List.of() : Lyrics.decode(r.getString(2)).lines(),
          r.getInt(3) != 0,
          r.getInt(4) != 0);
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void saveLyrics(long trackId, Lyrics lyrics) {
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
    try (PreparedStatement p =
            prep("SELECT track_id,body FROM lyrics WHERE failed=0 AND hidden=0");
        ResultSet r = p.executeQuery()) {
      while (r.next()) out.put(r.getLong(1), Lyrics.decode(r.getString(2)).text());
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  @Override
  public synchronized Set<Long> lyricsDone() {
    Set<Long> out = new HashSet<>();
    try (PreparedStatement p = prep("SELECT track_id FROM lyrics");
        ResultSet r = p.executeQuery()) {
      while (r.next()) out.add(r.getLong(1));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  @Override
  public synchronized List<Long> queue(Side side) {
    List<Long> out = new ArrayList<>();
    try (PreparedStatement p =
            prep(
                "SELECT q.track_id FROM queue q JOIN tracks t ON t.id=q.track_id"
                    + " WHERE q.side=? AND t.missing=0 ORDER BY q.position",
                side.ordinal());
        ResultSet r = p.executeQuery()) {
      while (r.next()) out.add(r.getLong(1));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return out;
  }

  @Override
  public synchronized void saveQueue(Side side, List<Long> ids) {
    transaction(
        () -> {
          run("DELETE FROM queue WHERE side=?", side.ordinal());
          for (int i = 0; i < ids.size(); i++)
            run("INSERT INTO queue VALUES(?,?,?)", side.ordinal(), i, ids.get(i));
        });
  }

  @Override
  public synchronized long playStarted(long trackId) {
    // Deux lancements peuvent tomber sur le même instant d'horloge, alors que la date est unique.
    Instant at = Instant.now();
    while (run(
            "INSERT OR IGNORE INTO plays(track_id,started_at,source) VALUES(?,?,'platines')",
            trackId,
            at.toString())
        == 0) at = at.plusNanos(1000);
    long id;
    try (PreparedStatement p = prep("SELECT last_insert_rowid()");
        ResultSet r = p.executeQuery()) {
      id = r.next() ? r.getLong(1) : -1;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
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
  public void setThumbs(long trackId, int thumbs) {
    run("UPDATE tracks SET thumbs=? WHERE id=?", thumbs, trackId);
  }

  @Override
  public synchronized int record(long trackId, int level) {
    try (PreparedStatement p =
            prep("SELECT points FROM records WHERE track_id=? AND level=?", trackId, level);
        ResultSet r = p.executeQuery()) {
      return r.next() ? r.getInt(1) : 0;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void saveRecord(long trackId, int level, int points, int combo) {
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
  public synchronized String setting(String k, String fallback) {
    try (PreparedStatement p = prep("SELECT v FROM settings WHERE k=?", k);
        ResultSet r = p.executeQuery()) {
      return r.next() ? r.getString(1) : fallback;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void setSetting(String k, String v) {
    run("INSERT INTO settings VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, v);
  }

  @Override
  public synchronized void close() {
    try {
      db.close();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }
}

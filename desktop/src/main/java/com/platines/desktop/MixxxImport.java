package com.platines.desktop;

import com.platines.core.Track;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.stream.Stream;

/** Reprend BPM, tonalité, volume, silences et historique d'une base Mixxx, lue sur une copie. */
public final class MixxxImport {
  record Result(int tracks, int history, int skipped) {}

  private MixxxImport() {}

  public static Path defaultDatabase() {
    String local = System.getenv("LOCALAPPDATA");
    return Path.of(local == null ? "." : local, "Mixxx", "mixxxdb.sqlite");
  }

  static Result run(Path mixxxDb, Path root, SqliteStore store) throws IOException, SQLException {
    Path dir = Files.createTempDirectory("platines-mixxx");
    try {
      Path copy = dir.resolve("mixxx.db");
      Files.copy(mixxxDb, copy, StandardCopyOption.REPLACE_EXISTING);
      for (String suffix : new String[] {"-wal", "-shm"}) {
        Path side = mixxxDb.resolveSibling(mixxxDb.getFileName() + suffix);
        if (Files.exists(side)) Files.copy(side, dir.resolve("mixxx.db" + suffix));
      }
      try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + copy)) {
        check(db, mixxxDb);
        int[] n = new int[3];
        store.transaction(
            () -> {
              try {
                tracks(db, root, store, n);
                history(db, root, store, n);
              } catch (SQLException | IOException e) {
                throw new IllegalStateException(e);
              }
            });
        return new Result(n[0], n[1], n[2]);
      }
    } finally {
      try (Stream<Path> files = Files.walk(dir)) {
        files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
      }
    }
  }

  /** Chemin à enregistrer pour ce fichier, ou null s'il n'existe plus. */
  private static String stored(Path root, String location) {
    Path file = Path.of(location);
    return Files.isRegularFile(file) ? Scanner.stored(root, file) : null;
  }

  private static void check(Connection db, Path file) throws SQLException, IOException {
    try (Statement s = db.createStatement();
        ResultSet r =
            s.executeQuery(
                "SELECT count(*) FROM sqlite_master WHERE name IN ('library', 'track_locations')")) {
      if (r.next() && r.getInt(1) == 2) return;
    } catch (SQLException e) {
      // Pas une base SQLite du tout : même message.
    }
    throw new UserException("error.notMixxx", file.getFileName());
  }

  private static void tracks(Connection db, Path root, SqliteStore store, int[] n)
      throws SQLException, IOException {
    String sql =
        "SELECT t.location, l.artist, l.title, l.album, l.duration, l.bpm, l.key_id, l.replaygain,"
            + " l.timesplayed, l.samplerate, l.channels, c.position, c.length"
            + " FROM library l JOIN track_locations t ON t.id = l.location"
            + " LEFT JOIN cues c ON c.track_id = l.id AND c.type = 8"
            + " WHERE coalesce(l.mixxx_deleted, 0) = 0 AND coalesce(t.fs_deleted, 0) = 0";
    try (Statement s = db.createStatement();
        ResultSet r = s.executeQuery(sql)) {
      while (r.next()) {
        String path = stored(root, r.getString(1));
        if (path == null) {
          n[2]++;
          continue;
        }
        Path file = root.resolve(path);
        if (store.idOf(path) < 0) {
          String title = r.getString(3);
          if (title == null || title.isBlank())
            title = file.getFileName().toString().replaceFirst("\\.[^.]+$", "");
          store.putFile(
              path,
              Files.size(file),
              Files.getLastModifiedTime(file).toMillis(),
              text(r.getString(2)),
              title,
              text(r.getString(4)),
              r.getDouble(5));
        }
        // Les positions de cue Mixxx sont en échantillons entrelacés.
        double rate = r.getDouble(10) * Math.max(1, r.getInt(11));
        double start = 0, end = 0;
        if (rate > 0 && r.getDouble(13) > 0) {
          start = Math.max(0, r.getDouble(12)) / rate;
          end = start + r.getDouble(13) / rate;
        }
        double bpm = r.getDouble(6), gain = r.getDouble(8);
        int key = r.getInt(7);
        String pathKey = Track.key(path);
        store.run(
            "UPDATE tracks SET mixxx_plays=?, missing=0 WHERE path_key=?", r.getInt(9), pathKey);
        // Une analyse faite par Platines n'est jamais écrasée.
        if (bpm > 0 || key > 0 || gain > 0 || end > 0)
          store.run(
              "UPDATE tracks SET bpm=?, key_id=?, gain=?, sound_start=?, sound_end=?,"
                  + " analysis='mixxx' WHERE path_key=? AND analysis<>'platines'",
              bpm,
              key,
              gain,
              start,
              end,
              pathKey);
        n[0]++;
      }
    }
  }

  private static void history(Connection db, Path root, SqliteStore store, int[] n)
      throws SQLException {
    String sql =
        "SELECT t.location, pt.pl_datetime_added FROM PlaylistTracks pt"
            + " JOIN Playlists p ON p.id = pt.playlist_id AND p.hidden = 2"
            + " JOIN library l ON l.id = pt.track_id JOIN track_locations t ON t.id = l.location"
            + " WHERE pt.pl_datetime_added IS NOT NULL";
    try (Statement s = db.createStatement();
        ResultSet r = s.executeQuery(sql)) {
      while (r.next()) {
        String path = stored(root, r.getString(1));
        if (path == null) continue;
        n[1] +=
            store.run(
                "INSERT OR IGNORE INTO plays(track_id,started_at,source)"
                    + " SELECT id, ?, 'mixxx' FROM tracks WHERE path_key=?",
                r.getString(2),
                Track.key(path));
      }
    }
  }

  private static String text(String s) {
    return s == null ? "" : s;
  }
}

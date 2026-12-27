package com.platines.desktop;

import static org.junit.jupiter.api.Assertions.*;

import com.platines.core.Output;
import com.platines.core.Output.Role;
import com.platines.core.Side;
import com.platines.core.Track;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Aucun de ces tests n'ouvre de vraie sortie audio. */
public class DesktopTest {
  @TempDir Path tmp;

  private Path db() {
    return tmp.resolve("test.db");
  }

  @Test
  public void countsFullAndPartialPlaysAcrossRestarts() {
    try (SqliteStore s = new SqliteStore(db())) {
      s.putFile("a.mp3", 1, 1, "A", "a", "", 60);
      long id = s.idOf("a.mp3");
      s.playFinished(s.playStarted(id), true);
      s.playFinished(s.playStarted(id), false);
    }
    try (SqliteStore s = new SqliteStore(db())) {
      Track t = s.tracks().get(0);
      assertEquals(2, t.starts());
      assertEquals(1, t.fulls());
      assertEquals(1, t.partials());
    }
  }

  @Test
  public void aDatabaseFromBeforeThumbsIsUpgradedOnce() throws Exception {
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db());
        var st = c.createStatement()) {
      st.execute(
          "CREATE TABLE tracks (id INTEGER PRIMARY KEY, path TEXT NOT NULL, path_key TEXT NOT NULL"
              + " UNIQUE, size INTEGER NOT NULL DEFAULT 0, mtime INTEGER NOT NULL DEFAULT 0,"
              + " missing INTEGER NOT NULL DEFAULT 0, artist TEXT NOT NULL DEFAULT '',"
              + " title TEXT NOT NULL DEFAULT '', album TEXT NOT NULL DEFAULT '',"
              + " duration REAL NOT NULL DEFAULT 0, bpm REAL NOT NULL DEFAULT 0,"
              + " key_id INTEGER NOT NULL DEFAULT 0, gain REAL NOT NULL DEFAULT 0,"
              + " sound_start REAL NOT NULL DEFAULT 0, sound_end REAL NOT NULL DEFAULT 0,"
              + " analysis TEXT NOT NULL DEFAULT '', starts INTEGER NOT NULL DEFAULT 0,"
              + " fulls INTEGER NOT NULL DEFAULT 0, mixxx_plays INTEGER NOT NULL DEFAULT 0,"
              + " wave BLOB)");
      st.execute("INSERT INTO tracks(path,path_key,fulls) VALUES('a.mp3','a.mp3',7)");
    }
    try (SqliteStore s = new SqliteStore(db())) {
      assertEquals(7, s.tracks().get(0).fulls());
      assertEquals(0, s.tracks().get(0).thumbs());
      s.setThumbs(s.idOf("a.mp3"), 1);
    }
    try (SqliteStore s = new SqliteStore(db())) {
      assertEquals(1, s.tracks().get(0).thumbs());
    }
  }

  @Test
  public void gameNotesAreKeptUntilTheFileOrItsBpmChanges() throws Exception {
    Path music = tmp.resolve("clics.wav");
    byte[] pcm = new byte[44100 * 2 * 4];
    for (int i = 0; i < pcm.length; i += 2) pcm[i + 1] = (byte) (i / 2 % 22050 < 800 ? 90 : 0);
    var format = new javax.sound.sampled.AudioFormat(44100, 16, 1, true, false);
    javax.sound.sampled.AudioSystem.write(
        new javax.sound.sampled.AudioInputStream(
            new java.io.ByteArrayInputStream(pcm), format, pcm.length / 2),
        javax.sound.sampled.AudioFileFormat.Type.WAVE,
        music.toFile());
    Path broken = java.nio.file.Files.writeString(tmp.resolve("x.mp3"), "rien");
    try (SqliteStore s = new SqliteStore(db())) {
      s.putFile("clics.wav", 1, 1, "", "clics", "", 4);
      s.putFile("x.mp3", 1, 1, "", "x", "", 4);
      Track clicks = s.tracks().get(0), unreadable = s.tracks().get(1);
      SongMaps.of(s, broken, unreadable);
      assertNull(s.songMap(unreadable.id(), 0));
      SongMaps.of(s, music, clicks);
      assertNotNull(s.songMap(clicks.id(), 0));
    }
    try (SqliteStore s = new SqliteStore(db())) {
      Track clicks = s.tracks().get(0);
      // Relues sans le fichier : un chemin absent suffit à le prouver.
      var again = SongMaps.of(s, broken, clicks);
      assertTrue(again.levels()[0].length > 0);
      assertNull(s.songMap(clicks.id(), 120));
      s.fileRewritten("clics.wav", 2, 2);
      assertNotNull(s.songMap(clicks.id(), 0));
      s.putFile("clics.wav", 3, 3, "", "clics", "", 4);
      assertNull(s.songMap(clicks.id(), 0));
    }
  }

  @Test
  public void revisionMovesOnlyWhenTheLibraryViewWould() {
    try (SqliteStore s = new SqliteStore(db())) {
      s.putFile("a.mp3", 1, 1, "", "a", "", 60);
      long id = s.idOf("a.mp3"), before = s.revision();
      s.setSetting("crossfader", "0.5");
      s.saveQueue(Side.LEFT, List.of(id));
      s.saveWave(id, new byte[] {1});
      s.saveRecord(id, 0, 10, 2);
      s.saveSongMap(id, 0, new byte[] {1});
      assertEquals(before, s.revision());
      long play = s.playStarted(id);
      assertTrue(s.revision() > before);
      before = s.revision();
      s.playFinished(play, true);
      assertTrue(s.revision() > before);
      before = s.revision();
      s.setThumbs(id, 1);
      assertTrue(s.revision() > before);
    }
  }

  @Test
  public void queueOrderSurvivesRestart() {
    long a, b;
    try (SqliteStore s = new SqliteStore(db())) {
      s.putFile("a.mp3", 1, 1, "", "a", "", 60);
      s.putFile("b.mp3", 1, 1, "", "b", "", 60);
      a = s.idOf("a.mp3");
      b = s.idOf("b.mp3");
      s.saveQueue(Side.LEFT, List.of(b, a, b));
    }
    try (SqliteStore s = new SqliteStore(db())) {
      assertEquals(List.of(b, a, b), s.queue(Side.LEFT));
    }
  }

  @Test
  public void changedFileKeepsItsCountersButLosesItsAnalysis() {
    try (SqliteStore s = new SqliteStore(db())) {
      s.putFile("a.mp3", 1, 1, "", "a", "", 60);
      long id = s.idOf("a.mp3");
      s.saveAnalysis(id, 120, 3, 1, 0, 59, "platines");
      s.playFinished(s.playStarted(id), true);
      s.setThumbs(id, -1);
      s.putFile("A.MP3", 2, 2, "", "a", "", 61);
      Track t = s.tracks().get(0);
      assertEquals(-1, t.thumbs());
      assertEquals(1, s.tracks().size());
      assertEquals(1, t.fulls());
      assertEquals("", t.analysis());
    }
  }

  @Test
  public void splitCablePutsMixLeftAndHeadphonesRight() {
    float[] out = {0.2f, 0.4f}, cue = {0.6f, 0.8f}, dst = new float[2];
    Role.SPLIT.route(out, cue, dst, 1);
    assertEquals(0.3f, dst[0], 1e-6f);
    assertEquals(0.7f, dst[1], 1e-6f);
  }

  @Test
  public void readsTagsFromTheFileLevel() {
    Scanner.Tags t =
        Scanner.parse(
            """
            Input #0, mp3, from 'x.mp3':
              Metadata:
                title           : Titre : la suite
                artist          : Été Polaire
                album           : Les saisons
              Duration: 00:06:05.25, start: 0.025057, bitrate: 192 kb/s
              Stream #0:0: Audio: mp3, 44100 Hz, stereo, fltp, 192 kb/s
              Stream #0:1: Video: mjpeg, yuvj420p, 300x300
                Metadata:
                  title           : pochette
            """);
    assertEquals(new Scanner.Tags("Été Polaire", "Titre : la suite", "Les saisons", 365.25), t);
  }

  @Test
  public void readsTagsFromTheAudioStream() {
    Scanner.Tags t =
        Scanner.parse(
            """
            Input #0, ogg, from 'x.ogg':
              Duration: 01:00:02.50, start: 0.000000, bitrate: 160 kb/s
              Stream #0:0: Audio: vorbis, 44100 Hz, stereo, fltp, 160 kb/s
                Metadata:
                  ARTIST          : -X-
                  TITLE           : La Marée
            """);
    assertEquals(new Scanner.Tags("-X-", "La Marée", "", 3602.5), t);
  }

  @Test
  public void windowsDefaultIsSkippedNextToANamedMainOutput() {
    Output def = new Output("Périphérique audio principal", Role.MASTER, 0);
    Output casque = new Output("Casque (Realtek(R) Audio)", Role.MASTER, 0);
    assertEquals(List.of(casque), AudioEngine.withoutDuplicates(List.of(def, casque)));
  }

  @Test
  public void windowsDefaultIsKeptAloneOrNextToAHeadphoneOutput() {
    Output def = new Output("Périphérique audio principal", Role.MASTER, 0);
    Output cue = new Output("Casque USB", Role.CUE, 0);
    assertEquals(List.of(def), AudioEngine.withoutDuplicates(List.of(def)));
    assertEquals(List.of(def, cue), AudioEngine.withoutDuplicates(List.of(def, cue)));
  }

  private static Path wav(Path file) throws Exception {
    java.nio.file.Files.createDirectories(file.getParent());
    var format = new javax.sound.sampled.AudioFormat(8000f, 16, 1, true, false);
    try (var in =
        new javax.sound.sampled.AudioInputStream(
            new java.io.ByteArrayInputStream(new byte[16000]), format, 8000)) {
      javax.sound.sampled.AudioSystem.write(
          in, javax.sound.sampled.AudioFileFormat.Type.WAVE, file.toFile());
    }
    return file;
  }

  private static List<String> paths(SqliteStore s) {
    return s.tracks().stream().map(Track::path).sorted().toList();
  }

  private static String full(Path file) {
    return file.toAbsolutePath().normalize().toString().replace('\\', '/');
  }

  @Test
  public void musicIsStoredRelativeAndOtherFoldersInFull() throws Exception {
    Path root = Files.createDirectory(tmp.resolve("Music")),
        usb = Files.createDirectory(tmp.resolve("usb"));
    wav(root.resolve("a.wav"));
    Path b = wav(usb.resolve("album/b.wav"));
    try (SqliteStore s = new SqliteStore(db())) {
      Scanner.add(root, List.of(usb), s, m -> {});
      assertEquals(java.util.stream.Stream.of("a.wav", full(b)).sorted().toList(), paths(s));
      // Le dossier ajouté est surveillé : un nouveau fichier apparaît au scan suivant.
      Path c = wav(usb.resolve("c.wav"));
      Scanner.scan(root, s, m -> {});
      assertTrue(paths(s).contains(full(c)));
    }
  }

  @Test
  public void aSingleAddedFileStaysUntilItIsDeleted() throws Exception {
    Path root = Files.createDirectory(tmp.resolve("Music"));
    Path one = wav(Files.createDirectory(tmp.resolve("ailleurs")).resolve("seul.wav"));
    wav(one.resolveSibling("pas-demande.wav"));
    try (SqliteStore s = new SqliteStore(db())) {
      Scanner.add(root, List.of(one), s, m -> {});
      Scanner.scan(root, s, m -> {});
      assertEquals(List.of(full(one)), paths(s));
      java.nio.file.Files.delete(one);
      Scanner.scan(root, s, m -> {});
      assertEquals(List.of(), paths(s));
    }
  }

  @Test
  public void anUnpluggedFolderKeepsItsTracks() throws Exception {
    Path root = Files.createDirectory(tmp.resolve("Music")),
        usb = Files.createDirectory(tmp.resolve("usb"));
    wav(usb.resolve("b.wav"));
    try (SqliteStore s = new SqliteStore(db())) {
      Scanner.add(root, List.of(usb), s, m -> {});
      Path away = usb.resolveSibling("debranche");
      java.nio.file.Files.move(usb, away);
      Scanner.scan(root, s, m -> {});
      assertEquals(1, s.tracks().size());
    }
  }

  @Test
  public void mixxxTracksOutsideMusicAreImportedToo() throws Exception {
    Path root = Files.createDirectory(tmp.resolve("Music"));
    Path far = wav(Files.createDirectory(tmp.resolve("disque")).resolve("loin.wav"));
    Path mixxx = tmp.resolve("mixxxdb.sqlite");
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + mixxx);
        var st = c.createStatement()) {
      st.execute(
          "CREATE TABLE library(id, artist, title, album, duration, bpm, key_id, replaygain,"
              + " timesplayed, samplerate, channels, location, mixxx_deleted)");
      st.execute("CREATE TABLE track_locations(id, location, fs_deleted)");
      st.execute("CREATE TABLE cues(track_id, type, position, length)");
      st.execute("CREATE TABLE Playlists(id, hidden)");
      st.execute("CREATE TABLE PlaylistTracks(playlist_id, track_id, pl_datetime_added)");
      st.execute("INSERT INTO track_locations VALUES(1, '" + full(far) + "', 0)");
      st.execute("INSERT INTO library VALUES(1,'A','Loin','',1,120,3,0.5,2,8000,1,1,0)");
    }
    try (SqliteStore s = new SqliteStore(db())) {
      assertEquals(1, MixxxImport.run(mixxx, root, s).tracks());
      assertEquals(List.of(full(far)), paths(s));
      assertEquals(120, s.tracks().get(0).bpm(), 0);
      // Les 2 lectures de Mixxx comptent dans les lancements, et un deuxième import ne les double
      // pas.
      assertEquals(2, s.tracks().get(0).starts());
      MixxxImport.run(mixxx, root, s);
      assertEquals(2, s.tracks().get(0).starts());
      s.playFinished(s.playStarted(s.idOf(full(far))), true);
      assertEquals(3, s.tracks().get(0).starts());
      assertEquals(1, s.tracks().get(0).fulls());
      assertEquals(2, s.tracks().get(0).partials());
    }
  }

  @Test
  public void aFileThatIsNotAMixxxDatabaseIsRefused() throws Exception {
    Path fake = Files.createFile(tmp.resolve("notes.sqlite"));
    java.nio.file.Files.writeString(fake, "bonjour");
    try (SqliteStore s = new SqliteStore(db())) {
      MixxxImport.run(fake, tmp, s);
      fail();
    } catch (java.io.IOException e) {
      assertEquals("error.notMixxx", ((UserException) e).key());
      assertEquals("notes.sqlite", ((UserException) e).argument());
    }
  }

  @Test
  public void outputsRoundTrip() {
    List<Output> o =
        List.of(
            new Output("Haut-parleurs (Bluetooth | x)", Role.MASTER, 0),
            new Output("B", Role.CUE, 180));
    assertEquals(o, Output.parse(Output.format(o)));
  }

  @Test
  public void driftBufferStaysBoundedWithAFastProducer() {
    DriftBuffer b = new DriftBuffer(44100, 5512, 2205);
    float[] in = new float[514 * 2], out = new float[512 * 2];
    for (int i = 0; i < 200_000; i++) {
      b.push(in, i % 2 == 0 ? 513 : 512);
      if (b.size() > 5512 || i > 20) b.pull(out, 512);
      assertTrue(b.size() < 5512 + 2205 + 2000);
    }
  }

  @Test
  public void driftBufferKeepsPlayingWithASlowProducer() {
    DriftBuffer b = new DriftBuffer(44100, 5512, 2205);
    float[] in = new float[512 * 2], out = new float[512 * 2];
    java.util.Arrays.fill(in, 0.5f);
    for (int i = 0; i < 15; i++) b.push(in, 512);
    int silent = 0;
    for (int i = 0; i < 2_000; i++) {
      b.push(in, i % 4 == 0 ? 511 : 512);
      b.pull(out, 512);
      if (out[0] == 0f) silent++;
    }
    assertEquals(0, silent);
  }
}

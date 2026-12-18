package com.platines.desktop;

import static org.junit.Assert.*;

import com.platines.core.Lyrics;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Paroles : base et dialogue avec le transcripteur, sans lancer Python. */
public class LyricsStoreTest {
  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  @Test
  public void lyricsAreKeptUntilTheFileChanges() {
    var db = tmp.getRoot().toPath().resolve("test.db");
    Lyrics words = new Lyrics(false, List.of(new Lyrics.Line(1.5, 3, "été déjà là")));
    long id;
    try (SqliteStore s = new SqliteStore(db)) {
      s.putFile("a.mp3", 1, 1, "", "a", "", 60);
      id = s.idOf("a.mp3");
      assertNull(s.lyrics(id));
      s.saveLyrics(id, words);
    }
    try (SqliteStore s = new SqliteStore(db)) {
      assertEquals(words, s.lyrics(id));
      assertEquals(Set.of(id), s.lyricsDone());
      s.saveLyrics(id, Lyrics.FAILED);
      assertEquals(Lyrics.FAILED, s.lyrics(id));
      s.putFile("a.mp3", 2, 2, "", "a", "", 60);
      assertNull(s.lyrics(id));
    }
  }

  @Test
  public void readsOneAnswerAtATime() throws IOException {
    var answers =
        new BufferedReader(
            new StringReader(
                "P\t0.000\nP\t0.500\nS\t1.00\t2.50\tun mot\nOK\nERR\tillisible\nS\t0\t1\tcoupé\n"));
    List<Double> progress = new java.util.ArrayList<>();
    assertEquals(
        List.of(new Lyrics.Line(1, 2.5, "un mot")),
        LyricsWorker.read(answers, progress::add).lines());
    assertEquals(List.of(0.0, 0.5), progress);
    assertEquals(Lyrics.FAILED, LyricsWorker.read(answers, progress::add));
    assertThrows(IOException.class, () -> LyricsWorker.read(answers, progress::add));
  }

  @Test
  public void correctedOrHiddenLyricsSurviveAFileChange() {
    var db = tmp.getRoot().toPath().resolve("test.db");
    List<Lyrics.Line> lines = List.of(new Lyrics.Line(1, 3, "corrigée"));
    try (SqliteStore s = new SqliteStore(db)) {
      s.putFile("a.mp3", 1, 1, "", "a", "", 60);
      s.putFile("b.mp3", 1, 1, "", "b", "", 60);
      long a = s.idOf("a.mp3"), b = s.idOf("b.mp3");
      s.saveLyrics(a, new Lyrics(false, lines, true, false));
      s.saveLyrics(b, new Lyrics(false, lines, false, true));
      assertEquals(Set.of(a), s.lyricsTexts().keySet());
      s.putFile("a.mp3", 2, 2, "", "a", "", 60);
      s.putFile("b.mp3", 2, 2, "", "b", "", 60);
      assertEquals(new Lyrics(false, lines, true, false), s.lyrics(a));
      assertEquals(new Lyrics(false, lines, false, true), s.lyrics(b));
    }
  }
}

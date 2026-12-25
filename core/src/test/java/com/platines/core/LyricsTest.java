package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

public class LyricsTest {
  private final SessionTest.MemStore store = new SessionTest.MemStore();
  private final Lyrics words =
      new Lyrics(
          false,
          List.of(
              new Lyrics.Line(10, 12, "un deux trois"), new Lyrics.Line(20, 23.5, "four five")));
  private final List<Long> asked = new ArrayList<>();
  private final List<Progress> said = new ArrayList<>();

  private void run(LyricsRun.Transcriber transcriber, List<Long> wanted, boolean[] go)
      throws Exception {
    LyricsRun.run(store, transcriber, () -> wanted, said::add, () -> go[0], () -> {});
  }

  private void tracks(int n) {
    for (int i = 1; i <= n; i++) store.all.add(SessionTest.track(i, 100));
  }

  @Test
  public void linesSurviveStorageAndFollowTheHead() {
    assertEquals(words, Lyrics.decode(words.encode()));
    assertEquals(-1, words.lineAt(9.9));
    assertEquals(0, words.lineAt(10));
    assertEquals(0, words.lineAt(19));
    assertEquals(1, words.lineAt(500));
  }

  @Test
  public void wantedTracksComeFirstAndNothingIsDoneTwice() throws Exception {
    tracks(4);
    store.saveLyrics(2, words);
    run(
        t -> {
          asked.add(t.id());
          return words;
        },
        List.of(2L, 3L),
        new boolean[] {true});
    assertEquals(List.of(3L, 1L, 4L), asked);
    assertEquals(new Progress.LyricsDone(3), said.get(said.size() - 1));
  }

  @Test
  public void stoppingMidTrackSavesNothing() throws Exception {
    tracks(2);
    boolean[] go = {true};
    run(
        t -> {
          go[0] = false;
          throw new IOException("coupé");
        },
        List.of(),
        go);
    assertTrue(store.lyricsDone().isEmpty());
    assertEquals(new Progress.LyricsStopped(0, 2), said.get(said.size() - 1));
  }

  @Test
  public void aBrokenTranscriberStopsInsteadOfMarkingEveryTrack() {
    tracks(3);
    assertThrows(
        IOException.class,
        () ->
            run(
                t -> {
                  throw new IOException("pas de Python");
                },
                List.of(),
                new boolean[] {true}));
    assertTrue(store.lyricsDone().isEmpty());
  }

  @Test
  public void typedLinesAreTidiedUp() {
    Lyrics tidy =
        Lyrics.of(
            List.of(
                new Lyrics.Line(20, 30, "  trop   long  "),
                new Lyrics.Line(10, 10, "ajoutée\tà la main"),
                new Lyrics.Line(12, 14, "   "),
                new Lyrics.Line(25, 27, "après")),
            true,
            false);
    assertEquals(
        List.of(
            new Lyrics.Line(10, 14, "ajoutée à la main"),
            new Lyrics.Line(20, 25, "trop long"),
            new Lyrics.Line(25, 27, "après")),
        tidy.lines());
    assertTrue(tidy.chosen());
  }

  @Test
  public void aTranscriptionNeverReplacesWhatWasTypedMeanwhile() throws Exception {
    tracks(1);
    Lyrics typed = Lyrics.of(words.lines(), true, false);
    run(
        t -> {
          store.saveLyrics(1, typed);
          return words;
        },
        List.of(),
        new boolean[] {true});
    assertEquals(typed, store.lyrics(1));
  }
}

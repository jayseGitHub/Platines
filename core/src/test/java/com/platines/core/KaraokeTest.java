package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

public class KaraokeTest {
  private final Track track = new Track(1, "a.mp3", "A", "T", "", 100, 0, 0, 1, 0, 0, "", 0, 0, 0);
  private final Lyrics lyrics =
      new Lyrics(
          false,
          List.of(
              new Lyrics.Line(10, 14, "un"),
              new Lyrics.Line(14, 16, "deux"),
              new Lyrics.Line(30, 34, "trois")));

  private Karaoke.Frame at(double time) {
    return Karaoke.at(track, lyrics, time, 0, true);
  }

  @Test
  public void theLineFillsWhileItIsSung() {
    Karaoke.Frame frame = at(11);
    assertTrue(frame.words());
    assertEquals("un", frame.now());
    assertEquals(0.25, frame.sung(), 1e-9);
    assertEquals("deux", frame.next());
    assertEquals("", frame.before());
    assertEquals("un", at(15).before());
  }

  @Test
  public void aLongSilenceShowsTheTitleThenCountsDown() {
    // Introduction de 10 s : le titre, puis trois points qui s'éteignent un à un.
    assertTrue(at(1).title());
    assertEquals("un", at(4).next());
    assertEquals(0, at(4).dots());
    assertEquals(3, at(7.5).dots());
    assertEquals(1, at(9.5).dots());
    assertFalse(at(7.5).title());
    // De 16 à 30 s : la ligne chantée reste 2 s, puis le titre.
    assertEquals("deux", at(17).now());
    assertEquals(1, at(17).sung(), 0);
    assertEquals("", at(20).now());
    assertTrue(at(20).title());
    assertEquals(2, at(28.5).dots());
    // Après la dernière ligne.
    assertEquals("trois", at(35).now());
    assertTrue(at(50).title());
    assertEquals("", at(50).next());
    assertEquals(0, at(50).dots());
  }

  /** Entre deux lignes proches, le milieu de l'écran ne se vide jamais. */
  @Test
  public void aShortGapKeepsTheLineOnScreen() {
    Lyrics close =
        new Lyrics(false, List.of(new Lyrics.Line(1, 3, "un"), new Lyrics.Line(3.4, 5, "deux")));
    for (double time = 1; time <= 5; time += 0.05) {
      Karaoke.Frame frame = Karaoke.at(track, close, time, 0, true);
      assertFalse(frame.now().isEmpty(), "Vide à " + time);
      assertEquals(0, frame.dots());
      assertFalse(frame.title());
    }
  }

  @Test
  public void hiddenOrMissingLyricsAreNotShown() {
    assertFalse(Karaoke.at(track, null, 11, 0, true).words());
    assertFalse(Karaoke.at(track, Lyrics.FAILED, 11, 0, true).words());
    assertFalse(
        Karaoke.at(track, new Lyrics(false, lyrics.lines(), false, true), 11, 0, true).words());
  }
}

package com.platines.core.analysis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.game.SongMap;
import java.util.List;
import org.junit.jupiter.api.Test;

public class NoteFinderTest {
  private static final double[] FREQUENCIES = {60, 300, 1500, 6000};
  private static final int HITS = 76;

  private static double time(int i) {
    return 0.5 + i * 0.5;
  }

  private static int lane(int i) {
    return (i * 3 + i / 4) % 4;
  }

  /** Des salves à 120 BPM, une bande à la fois, à des instants connus. */
  private static SongMap bursts(double known) {
    float[] signal = new float[NoteFinder.RATE * 40];
    for (int i = 0; i < HITS; i++) {
      int start = (int) Math.round(time(i) * NoteFinder.RATE);
      for (int k = 0; k < 0.12 * NoteFinder.RATE; k++) {
        double envelope =
            Math.min(1, k / (0.004 * NoteFinder.RATE)) * Math.exp(-k / (0.035 * NoteFinder.RATE));
        signal[start + k] +=
            (float)
                (0.7
                    * envelope
                    * Math.sin(2 * Math.PI * FREQUENCIES[lane(i)] * k / NoteFinder.RATE));
      }
    }
    NoteFinder finder = new NoteFinder();
    for (float x : signal) finder.feed(x);
    return finder.finish(known);
  }

  @Test
  public void theStoredMapPlaysTheSameGame() {
    SongMap map = bursts(0), stored = SongMap.decode(map.encode());
    assertEquals(map.bpm(), stored.bpm(), 0);
    assertArrayEquals(map.beats(), stored.beats(), 0);
    assertEquals(map.onsets(), stored.onsets());
    for (int b = 0; b < 4; b++) assertArrayEquals(map.levels()[b], stored.levels()[b], 0);
    for (SongMap.Difficulty level : SongMap.Difficulty.values())
      assertEquals(map.notes(level), stored.notes(level));
    assertNull(SongMap.decode(null));
    assertNull(SongMap.decode(new byte[] {1, 2, 3}));
  }

  @Test
  public void findsEveryHitInItsLaneOnTime() {
    SongMap map = bursts(0);
    assertEquals(120, map.bpm(), 0.5);
    List<SongMap.Note> notes = map.notes(SongMap.Difficulty.NORMAL);
    assertEquals(HITS, notes.size());
    for (int i = 0; i < HITS; i++) {
      assertEquals(time(i), notes.get(i).time(), 0.010, "instant " + i);
      assertEquals(lane(i), notes.get(i).lane(), "piste " + i);
    }
    // Difficile permet les accords : une attaque qui déborde sur une autre bande en fait un.
    List<SongMap.Note> hard = map.notes(SongMap.Difficulty.HARD);
    for (int i = 0; i < HITS; i++) {
      int wanted = i;
      assertTrue(
          hard.stream()
              .anyMatch(
                  n -> n.lane() == lane(wanted) && Math.abs(n.time() - time(wanted)) <= 0.010),
          "frappe " + i);
    }
    // Facile s'arrête à 1,2 note par seconde.
    assertEquals(50, map.notes(SongMap.Difficulty.EASY).size());
  }

  @Test
  public void followsTheBeatsFromAKnownTempo() {
    SongMap map = bursts(120);
    assertEquals(120, map.bpm(), 0);
    int first = map.beatAt(10.001);
    assertEquals(10, map.beats()[first], 0.02);
    assertEquals(10.5, map.beats()[first + 1], 0.02);
  }

  @Test
  public void aSustainedSoundMakesAHeldNote() {
    NoteFinder finder = new NoteFinder();
    for (int i = 0; i < NoteFinder.RATE * 12; i++) {
      double t = (double) i / NoteFinder.RATE;
      // Une nappe de 4 à 5,5 s, des frappes brèves avant et après.
      double x = 0;
      if (t >= 4 && t < 5.5) x = 0.5 * Math.sin(2 * Math.PI * 1500 * t);
      else if ((t < 3 || t > 7) && t % 0.5 < 0.12)
        x = 0.5 * Math.exp(-(t % 0.5) / 0.035) * Math.sin(2 * Math.PI * 1500 * t);
      finder.feed((float) x);
    }
    List<SongMap.Note> notes = finder.finish(120).notes(SongMap.Difficulty.NORMAL);
    List<SongMap.Note> held = notes.stream().filter(n -> n.length() > 0).toList();
    assertEquals(1, held.size(), notes.toString());
    assertEquals(4, held.get(0).time(), 0.02);
    assertEquals(2, held.get(0).lane());
    assertEquals(1.5, held.get(0).length(), 0.12);
  }

  @Test
  public void silenceGivesNoNotes() {
    NoteFinder finder = new NoteFinder();
    for (int i = 0; i < NoteFinder.RATE * 3; i++) finder.feed(0);
    assertEquals(0, finder.finish(0).notes(SongMap.Difficulty.HARD).size());
  }
}

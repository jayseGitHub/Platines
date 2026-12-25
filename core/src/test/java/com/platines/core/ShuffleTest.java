package com.platines.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

public class ShuffleTest {
  private static List<Track> library(int artists, int each) {
    List<Track> out = new ArrayList<>();
    for (int a = 0; a < artists; a++)
      for (int i = 0; i < each; i++) {
        long id = out.size() + 1;
        out.add(
            new Track(id, id + ".mp3", "artiste " + a, "t", "", 60, 0, 0, 1, 0, 60, "", 0, 0, 0));
      }
    return out;
  }

  @Test
  public void keepsEveryTrackExactlyOnce() {
    List<Track> all = library(30, 7), mixed = Shuffle.order(all, 5);
    assertEquals(all.size(), mixed.size());
    assertEquals(new HashSet<>(all), new HashSet<>(mixed));
  }

  @Test
  public void sameSeedSameOrder() {
    assertEquals(Shuffle.order(library(30, 7), 42), Shuffle.order(library(30, 7), 42));
  }

  @Test
  public void anotherSeedChangesAlmostEverything() {
    List<Track> all = library(100, 10);
    for (long seed = 1; seed <= 20; seed++) {
      List<Track> a = Shuffle.order(all, seed), b = Shuffle.order(all, seed + 1000);
      int same = 0;
      for (int i = 0; i < a.size(); i++) if (a.get(i).equals(b.get(i))) same++;
      assertTrue(same < a.size() / 20, "places identiques : " + same);
    }
  }

  @Test
  public void anArtistNeverFollowsThemself() {
    for (long seed = 1; seed <= 20; seed++) {
      List<Track> mixed = Shuffle.order(library(10, 20), seed);
      // Les tout derniers peuvent n'avoir plus personne d'autre à intercaler.
      for (int i = 1; i < mixed.size() - 5; i++)
        assertNotEquals(mixed.get(i - 1).artist(), mixed.get(i).artist());
    }
  }

  @Test
  public void likedTracksComeEarlierAndDislikedOnesLater() {
    List<Track> all = new ArrayList<>();
    for (long id = 1; id <= 300; id++)
      all.add(
          new Track(
              id,
              id + ".mp3",
              "a" + id,
              "t",
              "",
              60,
              0,
              0,
              1,
              0,
              60,
              "",
              0,
              0,
              0,
              (int) (id % 3) - 1));
    double[] rank = new double[3];
    for (long seed = 1; seed <= 200; seed++) {
      List<Track> mixed = Shuffle.order(all, seed);
      assertEquals(300, mixed.size());
      for (int i = 0; i < mixed.size(); i++) rank[mixed.get(i).thumbs() + 1] += i / (100.0 * 200);
    }
    double down = rank[0], none = rank[1], up = rank[2];
    assertTrue(up < none - 20, up + " < " + none);
    assertTrue(none < down - 20, none + " < " + down);
  }

  @Test
  public void tracksWithoutArtistAreNotOneBigArtist() {
    List<Track> all = new ArrayList<>();
    for (long id = 1; id <= 200; id++)
      all.add(new Track(id, id + ".mp3", "", "t", "", 60, 0, 0, 1, 0, 60, "", 0, 0, 0));
    assertEquals(200, Shuffle.order(all, 3).size());
  }
}

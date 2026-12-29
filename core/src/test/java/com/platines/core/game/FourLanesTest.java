package com.platines.core.game;

import static org.junit.jupiter.api.Assertions.*;

import com.platines.core.Decoder;
import com.platines.core.HistoryEntry;
import com.platines.core.Lyrics;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class FourLanesTest {
  private static final Decoder SILENCE =
      (track, from) ->
          new PcmSource() {
            public int read(float[] dst, int frames) {
              java.util.Arrays.fill(dst, 0, frames * 2, 0f);
              return frames;
            }

            public void close() {}
          };

  private final Map<String, String> settings = new HashMap<>();
  private final Map<Integer, Integer> records = new HashMap<>();
  private final Mixer mixer = new Mixer(SILENCE);
  private final Track track =
      new Track(1, "a.mp3", "A", "T", "", 100, 120, 0, 1, 0, 0, "", 0, 0, 0);

  /** Une attaque toutes les demi-secondes, sur la piste 0 puis 1, 2, 3. */
  private static SongMap map() {
    double[] beats = new double[200];
    List<SongMap.Onset> onsets = new ArrayList<>();
    for (int i = 0; i < beats.length; i++) {
      beats[i] = i * 0.5;
      onsets.add(new SongMap.Onset(i * 0.5, i % 4, 1));
    }
    return new SongMap(120, beats, onsets, new float[4][2000], 20);
  }

  private FourLanes lanes() {
    Store store = new QuietStore(settings, records);
    FourLanes lanes =
        new FourLanes(
            mixer,
            new Session(mixer, store),
            store,
            t -> map(),
            Runnable::run,
            Runnable::run,
            side -> 0,
            new FourLanes.Words() {
              public String verdict(Game.Verdict v) {
                return v.name();
              }

              public String banner(String title, int points, boolean record) {
                return points + (record ? " record" : "");
              }
            });
    mixer.load(mixer.deck(Side.LEFT), track);
    mixer.seek(mixer.deck(Side.LEFT), 9.99);
    return lanes;
  }

  private void start(FourLanes lanes) {
    lanes.tick();
    mixer.setPlaying(mixer.deck(Side.LEFT), true);
    lanes.tick();
  }

  @Test
  public void eachPlayerScoresWithTheirOwnKeysAndLevel() {
    FourLanes lanes = lanes();
    lanes.setPlayers(3);
    lanes.setLevel(1, SongMap.Difficulty.EASY);
    start(lanes);
    // La note de 10,0 s est sur la piste 0 : seul le deuxième joueur la frappe.
    lanes.press(1, 0, 0);
    assertEquals(0, lanes.scene(0).score.points());
    assertEquals(100, lanes.scene(1).score.points());
    assertEquals(0, lanes.scene(2).score.points());
    assertTrue(lanes.scene(1).held[0]);
    assertFalse(lanes.scene(0).held[0]);
    assertEquals("PERFECT", lanes.scene(1).verdict);
    assertEquals(SongMap.Difficulty.EASY, lanes.scene(1).level);
    assertEquals("0", settings.get("gameLevel2"));
    assertNotSame(lanes.scene(0).game, lanes.scene(2).game);
    lanes.releaseAll();
    assertFalse(lanes.scene(1).held[0]);
  }

  /** Arrivé en cours de morceau, un joueur part de là, sans rien compter de manqué. */
  @Test
  public void aPlayerCanJoinDuringATrack() {
    FourLanes lanes = lanes();
    start(lanes);
    lanes.setPlayers(2);
    lanes.tick();
    assertNotNull(lanes.scene(1).game);
    assertEquals(lanes.scene(0).time, lanes.scene(1).time, 0);
    assertEquals(0, lanes.scene(1).score.missed());
    lanes.setPlayers(9);
    assertEquals(FourLanes.PLAYERS_MAX, lanes.players());
  }

  @Test
  public void aLeavingPlayerKeepsTheirRecord() {
    FourLanes lanes = lanes();
    lanes.setPlayers(2);
    start(lanes);
    lanes.press(1, 0, 0);
    lanes.setPlayers(1);
    assertEquals(1, lanes.players());
    assertEquals(100, records.get(SongMap.Difficulty.NORMAL.ordinal()));
  }

  /** Deux joueurs au même niveau battent le record : seul le meilleur l'annonce. */
  @Test
  public void onlyTheBestAnnouncesTheRecord() {
    records.put(SongMap.Difficulty.NORMAL.ordinal(), 10);
    FourLanes lanes = lanes();
    lanes.setPlayers(2);
    start(lanes);
    lanes.press(0, 0, 0);
    lanes.press(1, 0, 0);
    lanes.endRun();
    assertEquals("100 record", lanes.scene(0).banner);
    assertEquals("100", lanes.scene(1).banner);
  }

  /** Le strict nécessaire de {@link Store} : des réglages et des records. */
  private record QuietStore(Map<String, String> settings, Map<Integer, Integer> records)
      implements Store {
    public String setting(String k, String f) {
      return settings.getOrDefault(k, f);
    }

    public void setSetting(String k, String v) {
      settings.put(k, v);
    }

    public int record(long trackId, int level) {
      return records.getOrDefault(level, 0);
    }

    public void saveRecord(long trackId, int level, int points, int combo) {
      records.merge(level, points, Math::max);
    }

    public List<Track> tracks() {
      return List.of();
    }

    public List<Long> queue(Side s) {
      return List.of();
    }

    public void saveQueue(Side s, List<Long> ids) {}

    public List<HistoryEntry> history(int limit, int offset) {
      return List.of();
    }

    public long playStarted(long trackId) {
      return 1;
    }

    public void playFinished(long playId, boolean full) {}

    public void saveAnalysis(
        long id, double bpm, int keyId, double gain, double start, double end, String analysis) {}

    public byte[] wave(long id) {
      return null;
    }

    public void saveWave(long id, byte[] wave) {}

    public byte[] songMap(long id, double bpm) {
      return null;
    }

    public void saveSongMap(long id, double bpm, byte[] map) {}

    public Lyrics lyrics(long id) {
      return null;
    }

    public void saveLyrics(long id, Lyrics lyrics) {}

    public Map<Long, String> lyricsTexts() {
      return Map.of();
    }

    public Set<Long> lyricsDone() {
      return Set.of();
    }

    public void setThumbs(long id, int thumbs) {}
  }
}

package com.platines.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Track;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Le passage de l'original aux pistes, avec des flux inventés : chaque trame dit sa place. */
public class StemDecoderTest {
  private static final int BLOCK = 512;
  private static final float SCALE = 1e-7f;

  private final Track track = new Track(7, "a.mp3", "", "a", "", 200, 0, 0, 1, 0, 0, "", 0, 0, 0);
  private final StemMix mix = new StemMix();
  private final List<Fake> opened = new ArrayList<>();
  // Ce qu'un flux nouvellement ouvert a d'avance, et s'il reste muet à vie.
  private int ahead = 1 << 16;
  private boolean stemsBroken;
  // Un saut qui tombe à côté, et un son qu'on peut reconnaître plutôt qu'une rampe.
  private int originalSkew;
  private boolean noise;

  /**
   * La trame n vaut n. Sur les pistes, la ligne i en porte une part (i + 1) / 10 : toutes ensemble,
   * elles redonnent l'original.
   */
  private class Fake implements StemDecoder.Feed {
    final boolean stems;
    long at;
    int cap = ahead, ready = ahead;
    boolean closed;

    Fake(double from, boolean stems) {
      at = Math.round(from * Mixer.RATE) + (stems ? 0 : originalSkew);
      this.stems = stems;
    }

    @Override
    public int read(float[] dst, int frames) {
      if (stems && stemsBroken) return -1;
      int n = Math.min(frames, ready);
      for (int i = 0; i < n; i++, at++) {
        float value = noise ? noiseAt(at) : at * SCALE;
        if (!stems) dst[2 * i] = dst[2 * i + 1] = value;
        else
          for (int lane = 0; lane < StemMix.LANES; lane++)
            dst[8 * i + 2 * lane] = dst[8 * i + 2 * lane + 1] = value * (lane + 1) / 10;
      }
      ready -= n;
      return n;
    }

    @Override
    public int peek(float[] dst, int frames) {
      long place = at;
      int left = ready;
      int n = read(dst, frames);
      at = place;
      ready = left;
      return n;
    }

    @Override
    public int available() {
      return stems && stemsBroken ? 0 : ready;
    }

    @Override
    public boolean ended() {
      return stems && stemsBroken;
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static float noiseAt(long frame) {
    // Bien mélangé (splitmix64) : un bruit qui se répéterait tromperait le calage.
    long h = (frame + 1) * 0x9E3779B97F4A7C15L;
    h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
    h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
    return ((h >>> 40) & 0xffff) / 65536f - 0.5f;
  }

  private PcmSource open(double from) {
    mix.ready(Set.of(7L));
    return new StemDecoder(
            (t, at, stems) -> {
              Fake f = new Fake(at, stems);
              opened.add(f);
              return f;
            },
            mix)
        .open(track, from);
  }

  // Lit des blocs en laissant les flux se remplir, et rend la voie gauche.
  private List<Float> play(PcmSource source, int blocks) {
    List<Float> out = new ArrayList<>();
    float[] block = new float[BLOCK * 2];
    for (int b = 0; b < blocks; b++) {
      int got = source.read(block, BLOCK);
      for (int i = 0; i < got; i++) out.add(block[2 * i]);
      for (Fake f : opened) if (!f.closed) f.ready = Math.min(f.cap, f.ready + BLOCK * 8);
    }
    return out;
  }

  private static void assertFollows(List<Float> out, long firstFrame, float share) {
    for (int i = 0; i < out.size(); i++)
      assertEquals((firstFrame + i) * SCALE * share, out.get(i), 2e-6f, "trame " + i);
  }

  @Test
  public void theOriginalPlaysUntilAViewAsksForStems() {
    PcmSource source = open(1);
    assertFollows(play(source, 20), Mixer.RATE, 1);
    assertEquals(1, opened.size());
    assertTrue(!opened.get(0).stems);
  }

  @Test
  public void switchingKeepsThePlaceToTheFrame() {
    PcmSource source = open(1);
    List<Float> out = play(source, 10);
    mix.wanted(true);
    out.addAll(play(source, 20));
    assertEquals(2, opened.size());
    assertTrue(opened.get(1).stems && opened.get(0).closed);
    mix.wanted(false);
    out.addAll(play(source, 20));
    assertEquals(3, opened.size());
    // Ni trou, ni saut, ni répétition : chaque trame est à sa place, avant, pendant et après.
    assertFollows(out, Mixer.RATE, 1);
    assertEquals(50 * BLOCK, out.size());
  }

  @Test
  public void aSlowStreamIsWaitedForWithoutASilence() {
    PcmSource source = open(0);
    List<Float> out = play(source, 4);
    ahead = 0;
    mix.wanted(true);
    out.addAll(play(source, 8));
    assertTrue(!opened.get(0).closed, "L'ancien flux joue tant que le nouveau n'est pas prêt");
    opened.get(1).cap = 1 << 16;
    out.addAll(play(source, 20));
    assertTrue(opened.get(0).closed);
    assertFollows(out, 0, 1);
    assertEquals(32 * BLOCK, out.size());
  }

  @Test
  public void aMisplacedSeekIsPutRight() {
    noise = true;
    // L'original joue depuis un endroit décalé de 90 ms par rapport à ce qui était demandé.
    originalSkew = 3956;
    PcmSource source = open(1);
    List<Float> out = play(source, 40);
    mix.wanted(true);
    out.addAll(play(source, 60));
    assertTrue(opened.get(0).closed, "Passé sur les pistes");
    // Le saut vers les pistes tombait juste : on les a calées sur ce qu'on entendait.
    for (int i = 0; i < out.size(); i++)
      assertEquals(noiseAt(Mixer.RATE + 3956 + i), out.get(i), 1e-5f, "trame " + i);
  }

  @Test
  public void mutingAndSoloingChangeWhatIsHeard() {
    mix.wanted(true);
    PcmSource source = open(1);
    assertTrue(opened.get(0).stems, "Ouvert directement sur les pistes");
    mix.toggle(StemMix.VOICE);
    List<Float> fading = play(source, 2);
    // Le volume descend sans marche : un clic s'entendrait.
    for (int i = 1; i < fading.size(); i++)
      assertTrue(Math.abs(fading.get(i) - fading.get(i - 1)) < 1e-4f, "trame " + i);
    assertFollows(play(source, 4), Mixer.RATE + 2 * BLOCK, 0.6f);
    mix.toggleSolo(StemMix.BASS);
    play(source, 2);
    assertFollows(play(source, 4), Mixer.RATE + 8 * BLOCK, 0.2f);
    mix.reset();
    assertTrue(!mix.off(StemMix.VOICE) && mix.solo() < 0);
  }

  @Test
  public void unreadableStemsLeaveTheOriginalPlaying() {
    stemsBroken = true;
    mix.wanted(true);
    PcmSource source = open(1);
    assertFollows(play(source, 10), Mixer.RATE, 1);
    assertEquals(2, opened.size());

    // Et en cours de route : on n'essaie qu'une fois.
    mix.wanted(false);
    opened.clear();
    source = open(1);
    play(source, 2);
    mix.wanted(true);
    play(source, 20);
    assertEquals(2, opened.size());
  }
}

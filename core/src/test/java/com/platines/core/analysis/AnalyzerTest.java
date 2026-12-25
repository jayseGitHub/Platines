package com.platines.core.analysis;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class AnalyzerTest {
  private static final int RATE = 44100;

  interface Signal {
    double at(double t);
  }

  private static Analyzer.Result analyse(double seconds, Signal s) {
    Analyzer a = new Analyzer(RATE);
    float[] buf = new float[4096 * 2];
    int total = (int) (seconds * RATE);
    for (int done = 0; done < total; ) {
      int n = Math.min(4096, total - done);
      for (int f = 0; f < n; f++)
        buf[2 * f] = buf[2 * f + 1] = (float) s.at((double) (done + f) / RATE);
      a.feed(buf, n);
      done += n;
    }
    return a.finish();
  }

  @Test
  public void findsTheSoundBetweenTwoSilences() {
    Analyzer.Result r =
        analyse(10, t -> t > 2 && t < 7 ? 0.3 * Math.sin(2 * Math.PI * 440 * t) : 0);
    assertEquals(2, r.soundStart(), 0.02);
    assertEquals(7, r.soundEnd(), 0.02);
  }

  @Test
  public void gainBringsAToneToMinus18Lufs() {
    // Une sinusoïde à 997 Hz d'amplitude a, sur les deux canaux, mesure 20·log10(a) LUFS.
    double amplitude = Math.pow(10, -12 / 20.0);
    Analyzer.Result r = analyse(10, t -> amplitude * Math.sin(2 * Math.PI * 997 * t));
    assertEquals(-6, 20 * Math.log10(r.gain()), 0.3);
  }

  @Test
  public void clickTrackAt120() {
    Analyzer.Result r =
        analyse(
            40,
            t -> {
              double p = t % 0.5;
              return 0.8 * Math.exp(-p * 60) * Math.sin(2 * Math.PI * 1500 * t);
            });
    assertEquals(120, r.bpm(), 1.5);
  }

  @Test
  public void aMinor() {
    double[] notes = {220, 261.63, 329.63, 440};
    Analyzer.Result r =
        analyse(
            20,
            t -> {
              double v = 0;
              for (double hz : notes) v += 0.15 * Math.sin(2 * Math.PI * hz * t);
              return v;
            });
    assertEquals(22, r.keyId());
  }

  @Test
  public void silenceOnlyDoesNotCrash() {
    Analyzer.Result r = analyse(3, t -> 0);
    assertEquals(0, r.bpm(), 0);
    assertEquals(0, r.keyId());
  }

  @Test
  public void emptyStreamGivesNull() {
    assertNull(new Analyzer(RATE).finish());
  }
}

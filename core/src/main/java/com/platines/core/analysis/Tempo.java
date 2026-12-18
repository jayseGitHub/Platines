package com.platines.core.analysis;

/** BPM : enveloppe d'attaques par flux spectral, puis autocorrélation pondérée autour de 120. */
final class Tempo {
  private static final int SIZE = 512, HOP = 128;

  private final double frameRate;
  private final Fft fft = new Fft(SIZE);
  private final float[] frame = new float[SIZE],
      mag = new float[SIZE / 2],
      prev = new float[SIZE / 2];
  private int filled;
  private float[] onset = new float[4096];
  private int count;

  Tempo(double rate) {
    frameRate = rate / HOP;
  }

  void feed(float[] x, int n) {
    for (int i = 0; i < n; i++) {
      frame[filled++] = x[i];
      if (filled == SIZE) {
        fft.magnitudes(frame, mag);
        float flux = 0;
        for (int k = 0; k < mag.length; k++) {
          float m = (float) Math.log1p(10 * mag[k]);
          flux += Math.max(0, m - prev[k]);
          prev[k] = m;
        }
        if (count == onset.length) onset = java.util.Arrays.copyOf(onset, count * 2);
        onset[count++] = flux;
        System.arraycopy(frame, HOP, frame, 0, SIZE - HOP);
        filled = SIZE - HOP;
      }
    }
  }

  double bpm() {
    return estimate(onset, count, frameRate);
  }

  /** Même estimation pour une enveloppe d'attaques calculée ailleurs ({@link NoteFinder}). */
  static double estimate(float[] onset, int count, double frameRate) {
    int maxLag = (int) Math.ceil(frameRate * 60 / 55) * 4 + 2;
    if (count < maxLag * 2) return 0;
    // On retire la moyenne locale : ne restent que les attaques.
    float[] env = new float[count];
    int half = (int) (frameRate / 2);
    double[] cum = new double[count + 1];
    for (int i = 0; i < count; i++) cum[i + 1] = cum[i] + onset[i];
    double energy = 0;
    for (int i = 0; i < count; i++) {
      int a = Math.max(0, i - half), b = Math.min(count, i + half);
      env[i] = (float) Math.max(0, onset[i] - (cum[b] - cum[a]) / (b - a));
      energy += env[i] * env[i];
    }
    if (energy <= 1e-9) return 0;
    double[] ac = new double[maxLag + 1];
    for (int lag = 1; lag <= maxLag; lag++) {
      double s = 0;
      for (int i = lag; i < count; i++) s += env[i] * env[i - lag];
      ac[lag] = s / (count - lag);
    }
    double best = 0, bestScore = -1;
    for (double bpm = 60; bpm <= 190; bpm += 0.05) {
      double lag = frameRate * 60 / bpm;
      double s = at(ac, lag) + 0.5 * at(ac, 2 * lag) + 0.25 * at(ac, 4 * lag);
      double octave = Math.log(bpm / 120) / Math.log(2);
      s *= Math.exp(-0.5 * octave * octave / (0.9 * 0.9));
      if (s > bestScore) {
        bestScore = s;
        best = bpm;
      }
    }
    return Math.round(best * 10) / 10.0;
  }

  private static double at(double[] ac, double lag) {
    int i = (int) lag;
    if (i + 1 >= ac.length) return 0;
    double f = lag - i;
    return ac[i] * (1 - f) + ac[i + 1] * f;
  }
}

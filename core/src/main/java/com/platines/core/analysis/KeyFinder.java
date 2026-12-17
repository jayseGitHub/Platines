package com.platines.core.analysis;

/** Tonalité : chromagramme corrélé aux profils majeur et mineur de Temperley. */
final class KeyFinder {
  private static final int SIZE = 4096, HOP = 2048;
  private static final double[] MAJOR = {
    5.0, 2.0, 3.5, 2.0, 4.5, 4.0, 2.0, 4.5, 2.0, 3.5, 1.5, 4.0
  };
  private static final double[] MINOR = {
    5.0, 2.0, 3.5, 4.5, 2.0, 4.0, 2.0, 4.5, 3.5, 2.0, 1.5, 4.0
  };

  private final double rate;
  private final Fft fft = new Fft(SIZE);
  private final float[] frame = new float[SIZE], mag = new float[SIZE / 2];
  private final double[] chroma = new double[12];
  private int filled;

  KeyFinder(double rate) {
    this.rate = rate;
  }

  void feed(float[] x, int n) {
    for (int i = 0; i < n; i++) {
      frame[filled++] = x[i];
      if (filled == SIZE) {
        fft.magnitudes(frame, mag);
        accumulate();
        System.arraycopy(frame, HOP, frame, 0, SIZE - HOP);
        filled = SIZE - HOP;
      }
    }
  }

  private void accumulate() {
    double[] local = new double[12];
    double total = 0;
    int from = (int) (55 * SIZE / rate), to = (int) (2000 * SIZE / rate);
    for (int k = Math.max(2, from); k < to && k + 1 < mag.length; k++) {
      // Seuls les pics spectraux comptent, avec une fréquence affinée par parabole.
      if (mag[k] <= mag[k - 1] || mag[k] < mag[k + 1]) continue;
      double a = mag[k - 1], b = mag[k], c = mag[k + 1], den = a - 2 * b + c;
      double offset = den == 0 ? 0 : 0.5 * (a - c) / den;
      double hz = (k + offset) * rate / SIZE;
      double midi = 69 + 12 * Math.log(hz / 440) / Math.log(2);
      int pc = Math.floorMod((int) Math.round(midi), 12);
      double closeness = 1 - 2 * Math.abs(midi - Math.round(midi));
      double w = Math.sqrt(b) * closeness;
      local[pc] += w;
      total += w;
    }
    if (total < 0.5) return;
    for (int i = 0; i < 12; i++) chroma[i] += local[i] / total;
  }

  int keyId() {
    double sum = 0;
    for (double v : chroma) sum += v;
    if (sum <= 0) return 0;
    int best = 0;
    double bestR = -2;
    for (int tonic = 0; tonic < 12; tonic++) {
      double maj = correlate(MAJOR, tonic), min = correlate(MINOR, tonic);
      if (maj > bestR) {
        bestR = maj;
        best = 1 + tonic;
      }
      if (min > bestR) {
        bestR = min;
        best = 13 + tonic;
      }
    }
    return best;
  }

  private double correlate(double[] profile, int tonic) {
    double mx = 0, my = 0;
    for (int i = 0; i < 12; i++) {
      mx += chroma[i] / 12;
      my += profile[i] / 12;
    }
    double num = 0, dx = 0, dy = 0;
    for (int i = 0; i < 12; i++) {
      double x = chroma[(i + tonic) % 12] - mx, y = profile[i] - my;
      num += x * y;
      dx += x * x;
      dy += y * y;
    }
    return dx == 0 ? -1 : num / Math.sqrt(dx * dy);
  }
}

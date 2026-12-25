package com.platines.core.analysis;

import com.platines.core.game.SongMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Cherche les notes d'un morceau pour le jeu : flux d'attaques dans quatre bandes de fréquences,
 * puis suivi des temps. Le signal mono à {@value #RATE} Hz est donné au fil de l'eau.
 */
public final class NoteFinder {
  public static final int RATE = 22050;
  private static final int SIZE = 1024, HOP = 256;
  private static final double FPS = (double) RATE / HOP;
  private static final int[][] BANDS = {{30, 150}, {150, 600}, {600, 3000}, {3000, 11000}};

  private final Fft fft = new Fft(SIZE);
  private final float[] frame = new float[SIZE], magnitudes = new float[SIZE / 2];
  // Les fenêtres sont centrées sur leur instant : la première commence avant le fichier.
  private int filled = SIZE / 2;
  private long samples;
  private int count;
  private final float[][] history = new float[3][SIZE / 2];
  private float[][] flux = new float[BANDS.length][4096], level = new float[BANDS.length][4096];

  public void feed(float sample) {
    samples++;
    push(sample);
  }

  private void push(float sample) {
    frame[filled++] = sample;
    if (filled < SIZE) return;
    measure();
    System.arraycopy(frame, HOP, frame, 0, SIZE - HOP);
    filled = SIZE - HOP;
  }

  private void measure() {
    if (count == flux[0].length)
      for (int b = 0; b < BANDS.length; b++) {
        flux[b] = Arrays.copyOf(flux[b], count * 2);
        level[b] = Arrays.copyOf(level[b], count * 2);
      }
    fft.magnitudes(frame, magnitudes);
    // Comparé à l'avant-dernière trame : une attaque étalée sur deux trames compte en entier.
    float[] now = history[count % 3], before = history[(count + 1) % 3];
    for (int b = 0; b < BANDS.length; b++) {
      int low = Math.max(1, Math.round(BANDS[b][0] * (float) SIZE / RATE));
      int high = Math.min(SIZE / 2, Math.round(BANDS[b][1] * (float) SIZE / RATE));
      double rise = 0, power = 0;
      for (int k = low; k < high; k++) {
        double m = magnitudes[k] / (SIZE / 4.0);
        float value = (float) Math.log1p(100 * m);
        if (count >= 2) rise += Math.max(0, value - before[k]);
        now[k] = value;
        power += m * m;
      }
      flux[b][count] = (float) (rise / (high - low));
      level[b][count] = (float) Math.sqrt(power);
    }
    count++;
  }

  /**
   * Termine l'analyse.
   *
   * @param known le BPM déjà connu du morceau, ou 0 pour l'estimer
   */
  public SongMap finish(double known) {
    int frames = (int) (samples / HOP);
    while (count < frames) push(0);
    float[][] x = new float[BANDS.length][], power = new float[BANDS.length][];
    float[] envelope = new float[frames];
    for (int b = 0; b < BANDS.length; b++) {
      x[b] = Arrays.copyOf(flux[b], frames);
      power[b] = Arrays.copyOf(level[b], frames);
      float scale = percentile(x[b], 0.98);
      if (scale <= 0) scale = 1;
      for (int i = 0; i < frames; i++) envelope[i] += x[b][i] / scale;
    }
    double bpm = known > 0 ? known : Tempo.estimate(envelope, frames, FPS);
    double[] beats = bpm > 0 ? beats(envelope, bpm) : new double[0];
    List<SongMap.Onset> onsets = onsets(x, power);
    for (float[] band : power) {
      float top = percentile(band, 0.97);
      // Au 255e près, comme une fois enregistré : la partie relue est la même que la première.
      for (int i = 0; i < band.length; i++)
        band[i] = top > 0 ? Math.round(Math.min(1, band[i] / top) * 255) / 255f : 0;
    }
    return new SongMap(bpm, beats, onsets, power, FPS);
  }

  /** Suit les temps par programmation dynamique : le tempo peut légèrement dériver. */
  private static double[] beats(float[] envelope, double bpm) {
    int n = envelope.length;
    double period = FPS * 60 / bpm, mean = 0, variance = 0;
    for (float v : envelope) mean += v / (double) n;
    for (float v : envelope) variance += (v - mean) * (v - mean) / n;
    double deviation = variance > 0 ? Math.sqrt(variance) : 1;
    double[] score = new double[n];
    int[] back = new int[n];
    int near = (int) Math.round(period / 2), far = (int) Math.round(period * 2);
    for (int t = 0; t < n; t++) {
      double best = 0;
      int from = -1;
      for (int p = Math.max(0, t - far); p <= t - near; p++) {
        double drift = Math.log((t - p) / period);
        double v = score[p] - 100 * drift * drift;
        if (v > best) {
          best = v;
          from = p;
        }
      }
      score[t] = envelope[t] / deviation + best;
      back[t] = from;
    }
    if (n == 0) return new double[0];
    int t = n - 1;
    for (int i = Math.max(0, n - far); i < n; i++) if (score[i] > score[t]) t = i;
    List<Double> found = new ArrayList<>();
    for (; t >= 0; t = back[t]) found.add(t / FPS);
    double[] out = new double[found.size()];
    for (int i = 0; i < out.length; i++) out[i] = found.get(out.length - 1 - i);
    return out;
  }

  private static List<SongMap.Onset> onsets(float[][] flux, float[][] level) {
    int frames = flux[0].length;
    float[] loud = new float[frames];
    for (int i = 0; i < frames; i++) {
      double sum = 0;
      for (float[] band : level) sum += band[i] * (double) band[i];
      loud[i] = (float) Math.sqrt(sum);
    }
    // Rien dans les silences.
    float gate = percentile(loud, 0.95) * 0.03f;
    List<SongMap.Onset> found = new ArrayList<>();
    for (int lane = 0; lane < flux.length; lane++) {
      float[] x = flux[lane];
      float scale = percentile(x, 0.98);
      if (scale <= 0) continue;
      double[] sum = new double[frames + 1];
      for (int i = 0; i < frames; i++) sum[i + 1] = sum[i] + x[i];
      int radius = (int) Math.round(FPS / 2);
      for (int i = 5; i < frames - 5; i++) {
        int a = Math.max(0, i - radius), b = Math.min(frames, i + radius + 1);
        double local = (sum[b] - sum[a]) / (b - a);
        if (x[i] < local * 1.4 + scale * 0.12 || loud[Math.min(frames - 1, i + 4)] < gate) continue;
        boolean peak = true;
        for (int k = 1; k <= 5 && peak; k++) peak = x[i] >= x[i - k] && x[i] > x[i + k];
        if (peak) found.add(new SongMap.Onset(i / FPS, lane, (x[i] - local) / scale));
      }
    }
    found.sort(Comparator.comparingDouble(SongMap.Onset::time));
    return List.copyOf(found);
  }

  private static float percentile(float[] values, double p) {
    if (values.length == 0) return 0;
    float[] sorted = values.clone();
    Arrays.sort(sorted);
    return sorted[Math.min(sorted.length - 1, (int) (p * sorted.length))];
  }
}

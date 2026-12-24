package com.platines.core;

import java.util.Arrays;

/**
 * Change la fréquence d'un flux PCM entrelacé, avec un filtre (sinus cardinal fenêtré) qui évite
 * les replis. La trame de sortie n correspond au même instant que la trame d'entrée n × from / to :
 * le début du fichier reste le début.
 */
public final class Resampler {
  private static final int HALF = 16, PHASES = 512;

  private final int channels;
  private final double step;
  private final float[][] kernel;
  private float[] held;
  private int frames;
  private double position;

  public Resampler(int from, int to, int channels) {
    this.channels = channels;
    step = (double) from / to;
    kernel = from == to ? null : kernel(Math.min(1, (double) to / from) * 0.94);
    held = new float[8192 * channels];
    // Le silence d'avant le fichier.
    frames = HALF - 1;
    position = HALF - 1;
  }

  /** Les trames de sortie que ces trames d'entrée permettent de calculer. */
  public float[] process(float[] in, int count) {
    if (kernel == null) return Arrays.copyOf(in, count * channels);
    append(in, count);
    int most = (int) Math.max(0, (frames - HALF - position) / step) + 2;
    float[] out = new float[most * channels];
    int made = 0;
    while ((int) position + HALF < frames) {
      int i = (int) position;
      float[] taps = kernel[(int) Math.round((position - i) * PHASES)];
      int first = (i - HALF + 1) * channels;
      for (int c = 0; c < channels; c++) {
        float sum = 0;
        for (int k = 0; k < taps.length; k++) sum += held[first + k * channels + c] * taps[k];
        out[made * channels + c] = sum;
      }
      made++;
      position += step;
    }
    int drop = Math.min(frames, (int) position - HALF + 1);
    if (drop > 0) {
      System.arraycopy(held, drop * channels, held, 0, (frames - drop) * channels);
      frames -= drop;
      position -= drop;
    }
    return made == most ? out : Arrays.copyOf(out, made * channels);
  }

  /** À la fin du flux : les dernières trames, que le filtre retenait. */
  public float[] flush() {
    return kernel == null ? new float[0] : process(new float[HALF * channels], HALF);
  }

  private void append(float[] in, int count) {
    int needed = (frames + count) * channels;
    if (needed > held.length) held = Arrays.copyOf(held, Math.max(needed, held.length * 2));
    System.arraycopy(in, 0, held, frames * channels, count * channels);
    frames += count;
  }

  private static float[][] kernel(double cutoff) {
    float[][] table = new float[PHASES + 1][2 * HALF];
    for (int p = 0; p <= PHASES; p++) {
      double sum = 0;
      for (int k = 0; k < 2 * HALF; k++) {
        double x = k - HALF + 1 - (double) p / PHASES;
        double sinc = x == 0 ? cutoff : Math.sin(Math.PI * cutoff * x) / (Math.PI * x);
        double w = Math.PI * x / HALF;
        double window = Math.abs(x) >= HALF ? 0 : 0.42 + 0.5 * Math.cos(w) + 0.08 * Math.cos(2 * w);
        table[p][k] = (float) (sinc * window);
        sum += sinc * window;
      }
      for (int k = 0; k < 2 * HALF; k++) table[p][k] /= (float) sum;
    }
    return table;
  }
}

package com.platines.core.analysis;

/** FFT radix 2 et fenêtre de Hann, pour une taille fixe (puissance de 2). */
final class Fft {
  private final int n;
  private final double[] window, cos, sin, re, im;

  Fft(int n) {
    this.n = n;
    window = new double[n];
    cos = new double[n / 2];
    sin = new double[n / 2];
    re = new double[n];
    im = new double[n];
    for (int i = 0; i < n; i++) window[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / n);
    for (int i = 0; i < n / 2; i++) {
      cos[i] = Math.cos(2 * Math.PI * i / n);
      sin[i] = -Math.sin(2 * Math.PI * i / n);
    }
  }

  /** Écrit les modules des n/2 premières raies du signal fenêtré dans {@code out}. */
  void magnitudes(float[] frame, float[] out) {
    int bits = Integer.numberOfTrailingZeros(n);
    for (int i = 0; i < n; i++) {
      int j = Integer.reverse(i) >>> (32 - bits);
      re[j] = frame[i] * window[i];
      im[j] = 0;
    }
    for (int size = 2; size <= n; size <<= 1) {
      int half = size / 2, stride = n / size;
      for (int start = 0; start < n; start += size)
        for (int k = 0; k < half; k++) {
          double wr = cos[k * stride], wi = sin[k * stride];
          int a = start + k, b = a + half;
          double tr = re[b] * wr - im[b] * wi, ti = re[b] * wi + im[b] * wr;
          re[b] = re[a] - tr;
          im[b] = im[a] - ti;
          re[a] += tr;
          im[a] += ti;
        }
    }
    for (int i = 0; i < n / 2; i++) out[i] = (float) Math.hypot(re[i], im[i]);
  }
}

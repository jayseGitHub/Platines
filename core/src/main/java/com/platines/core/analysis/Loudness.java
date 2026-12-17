package com.platines.core.analysis;

import java.util.ArrayList;
import java.util.List;

/** Volume intégré selon ITU-R BS.1770-4 : pondération K, blocs de 400 ms, double seuil. */
final class Loudness {
  private final Biquad[] shelf = new Biquad[2], highpass = new Biquad[2];
  private final int step;
  private int inStep;
  private double sum;
  private final List<Double> steps = new ArrayList<>(); // énergie par tranche de 100 ms

  Loudness(int rate) {
    step = rate / 10;
    for (int c = 0; c < 2; c++) {
      shelf[c] = Biquad.shelf(rate);
      highpass[c] = Biquad.highpass(rate);
    }
  }

  void feed(float[] pcm, int n) {
    for (int f = 0; f < n; f++) {
      for (int c = 0; c < 2; c++) {
        double y = highpass[c].run(shelf[c].run(pcm[2 * f + c]));
        sum += y * y;
      }
      if (++inStep == step) {
        steps.add(sum / step);
        sum = 0;
        inStep = 0;
      }
    }
  }

  double integrated() {
    int blocks = steps.size() - 3;
    if (blocks <= 0) {
      double e = sum;
      for (double s : steps) e += s * step;
      int total = steps.size() * step + inStep;
      return total == 0 ? Double.NEGATIVE_INFINITY : lufs(e / total);
    }
    double[] energy = new double[blocks];
    for (int i = 0; i < blocks; i++)
      energy[i] = (steps.get(i) + steps.get(i + 1) + steps.get(i + 2) + steps.get(i + 3)) / 4;
    double absolute = gatedMean(energy, -70);
    return lufs(gatedMean(energy, lufs(absolute) - 10));
  }

  private static double gatedMean(double[] energy, double threshold) {
    double total = 0;
    int n = 0;
    for (double e : energy)
      if (lufs(e) > threshold) {
        total += e;
        n++;
      }
    return n == 0 ? 0 : total / n;
  }

  private static double lufs(double energy) {
    return -0.691 + 10 * Math.log10(energy);
  }

  private static final class Biquad {
    final double b0, b1, b2, a1, a2;
    double z1, z2;

    Biquad(double b0, double b1, double b2, double a1, double a2) {
      this.b0 = b0;
      this.b1 = b1;
      this.b2 = b2;
      this.a1 = a1;
      this.a2 = a2;
    }

    static Biquad shelf(int rate) {
      double f0 = 1681.974450955533, g = 3.999843853973347, q = 0.7071752369554196;
      double k = Math.tan(Math.PI * f0 / rate);
      double vh = Math.pow(10, g / 20), vb = Math.pow(vh, 0.4996667741545416);
      double a0 = 1 + k / q + k * k;
      return new Biquad(
          (vh + vb * k / q + k * k) / a0,
          2 * (k * k - vh) / a0,
          (vh - vb * k / q + k * k) / a0,
          2 * (k * k - 1) / a0,
          (1 - k / q + k * k) / a0);
    }

    static Biquad highpass(int rate) {
      double f0 = 38.13547087602444, q = 0.5003270373238773;
      double k = Math.tan(Math.PI * f0 / rate);
      double a0 = 1 + k / q + k * k;
      return new Biquad(1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0);
    }

    double run(double x) {
      double y = b0 * x + z1;
      z1 = b1 * x - a1 * y + z2;
      z2 = b2 * x - a2 * y;
      return y;
    }
  }
}

package com.platines.core.analysis;

/**
 * Forme d'onde d'un morceau pour l'affichage : par tranche, la crête totale, la crête de tout ce
 * qui dépasse les graves (médiums et aigus) et la crête des aigus seuls. On lui donne des
 * échantillons mono, peu importe d'où ils viennent.
 */
public final class Waveform {
  public static final int BINS = 1600;

  /** Octets par tranche : crête totale, médiums, aigus. */
  public static final int BANDS = 3;

  public static final int SIZE = BINS * BANDS;

  private static final double BASS_HZ = 250, TREBLE_HZ = 2500;

  private final byte[] peaks = new byte[SIZE];
  private final long perBin;
  private final HighPass aboveBass, treble;
  private long sample;

  public Waveform(int rate, double durationSeconds) {
    perBin = Math.max(1, Math.round(durationSeconds * rate / BINS));
    aboveBass = new HighPass(BASS_HZ, rate);
    treble = new HighPass(TREBLE_HZ, rate);
  }

  /**
   * @param x échantillon mono entre -1 et 1
   */
  public void feed(float x) {
    int at = (int) Math.min(BINS - 1, sample / perBin) * BANDS;
    peak(at, x);
    peak(at + 1, aboveBass.filter(x));
    peak(at + 2, treble.filter(x));
    sample++;
  }

  /** Passe-haut de Butterworth du second ordre (formules de R. Bristow-Johnson). */
  private static final class HighPass {
    private final double b0, b1, a1, a2;
    private double x1, x2, y1, y2;

    HighPass(double hz, int rate) {
      double w = 2 * Math.PI * hz / rate, cos = Math.cos(w), alpha = Math.sin(w) / Math.sqrt(2);
      double a0 = 1 + alpha;
      b0 = (1 + cos) / 2 / a0;
      b1 = -(1 + cos) / a0;
      a1 = -2 * cos / a0;
      a2 = (1 - alpha) / a0;
    }

    double filter(double x) {
      double y = b0 * x + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2;
      x2 = x1;
      x1 = x;
      y2 = y1;
      y1 = y;
      return y;
    }
  }

  private void peak(int i, double value) {
    int amp = (int) Math.min(255, Math.abs(value) * 255);
    if (amp > (peaks[i] & 0xff)) peaks[i] = (byte) amp;
  }

  public byte[] peaks() {
    return peaks.clone();
  }
}

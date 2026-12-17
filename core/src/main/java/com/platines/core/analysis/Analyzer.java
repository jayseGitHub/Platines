package com.platines.core.analysis;

/**
 * Analyse d'un morceau en flux : silences de début et de fin (-60 dB), volume (BS.1770, gain vers
 * -18 LUFS comme ReplayGain 2), BPM (flux spectral + autocorrélation) et tonalité (chroma +
 * profils). Écrit d'après les méthodes publiées, sans code repris de Mixxx.
 */
public final class Analyzer {
  public record Result(double bpm, int keyId, double gain, double soundStart, double soundEnd) {}

  private static final float SILENCE = 0.001f; // -60 dB

  private final int rate;
  private long frames, firstSound = -1, lastSound = -1;
  private final Loudness loudness;
  private final Tempo tempo;
  private final KeyFinder key;
  // Décimation par 4 (moyenne) du signal mono : 44,1 kHz -> 11,025 kHz pour tempo et tonalité.
  private float acc;
  private int accN;
  private final float[] low = new float[4096];
  private int lowN;

  public Analyzer(int rate) {
    this.rate = rate;
    loudness = new Loudness(rate);
    tempo = new Tempo(rate / 4.0);
    key = new KeyFinder(rate / 4.0);
  }

  /** Ajoute {@code n} trames stéréo entrelacées. */
  public void feed(float[] pcm, int n) {
    loudness.feed(pcm, n);
    for (int f = 0; f < n; f++) {
      float l = pcm[2 * f], r = pcm[2 * f + 1];
      if (Math.abs(l) > SILENCE || Math.abs(r) > SILENCE) {
        if (firstSound < 0) firstSound = frames + f;
        lastSound = frames + f;
      }
      acc += (l + r) * 0.5f;
      if (++accN == 4) {
        low[lowN++] = acc / 4;
        acc = 0;
        accN = 0;
        if (lowN == low.length) flush();
      }
    }
    frames += n;
  }

  private void flush() {
    tempo.feed(low, lowN);
    key.feed(low, lowN);
    lowN = 0;
  }

  /** Résultat, ou null si le flux était vide. */
  public Result finish() {
    if (frames == 0) return null;
    flush();
    if (firstSound < 0) return new Result(0, 0, 1, 0, (double) frames / rate);
    double lufs = loudness.integrated();
    double gain = Double.isFinite(lufs) ? Math.pow(10, (-18 - lufs) / 20) : 1;
    return new Result(
        tempo.bpm(),
        key.keyId(),
        gain,
        (double) firstSound / rate,
        (double) (lastSound + 1) / rate);
  }
}

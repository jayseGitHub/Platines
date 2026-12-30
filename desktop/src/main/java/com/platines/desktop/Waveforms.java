package com.platines.desktop;

import com.platines.core.analysis.Waveform;
import java.io.IOException;
import java.nio.file.Path;

/** Calcule la forme d'onde d'un fichier sur PC : ffmpeg décode, le core mesure. */
public final class Waveforms {
  private static final int RATE = 22050;

  private Waveforms() {}

  public static byte[] compute(Path file, double duration) throws IOException {
    Waveform wave = new Waveform(RATE, duration);
    Ffmpeg.mono(file, RATE, wave::feed);
    return wave.peaks();
  }

  /** La forme d'onde de chaque ligne d'un fichier de pistes, dans l'ordre de ses flux. */
  public static byte[][] stems(Path file, double duration) throws IOException {
    Waveform[] waves = new Waveform[StemMix.LANES];
    for (int i = 0; i < waves.length; i++) waves[i] = new Waveform(RATE, duration);
    try {
      Ffmpeg.drain(
          Ffmpeg.startStems(file, 0, RATE),
          2 * StemMix.LANES,
          (chunk, floats) -> {
            for (int at = 0; at < floats; at += 2 * StemMix.LANES)
              for (int lane = 0; lane < StemMix.LANES; lane++)
                waves[lane].feed((chunk[at + 2 * lane] + chunk[at + 2 * lane + 1]) / 2);
            return true;
          });
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Arrêté", e);
    }
    return java.util.Arrays.stream(waves).map(Waveform::peaks).toArray(byte[][]::new);
  }
}

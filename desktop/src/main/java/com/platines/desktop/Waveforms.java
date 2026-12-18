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
}

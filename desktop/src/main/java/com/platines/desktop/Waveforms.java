package com.platines.desktop;

import com.platines.core.analysis.Waveform;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/** Calcule la forme d'onde d'un fichier sur PC : ffmpeg décode, le core mesure. */
public final class Waveforms {
  private static final int RATE = 22050;

  private Waveforms() {}

  public static byte[] compute(Path file, double duration) throws IOException {
    Waveform wave = new Waveform(RATE, duration);
    Process p =
        new ProcessBuilder(
                System.getProperty("platines.ffmpeg", "ffmpeg"),
                "-nostdin",
                "-v",
                "error",
                "-i",
                file.toString(),
                "-vn",
                "-f",
                "s16le",
                "-ac",
                "1",
                "-ar",
                Integer.toString(RATE),
                "-")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    try (InputStream in = p.getInputStream()) {
      byte[] buf = new byte[16384];
      int n;
      while ((n = in.readNBytes(buf, 0, buf.length)) >= 2)
        for (int i = 0; i + 1 < n; i += 2)
          wave.feed((short) ((buf[i] & 0xff) | buf[i + 1] << 8) / 32768f);
    } finally {
      p.destroyForcibly();
    }
    return wave.peaks();
  }
}

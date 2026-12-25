package com.platines.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

public class ResamplerTest {
  @Test
  public void sameRateChangesNothing() {
    float[] in = {0.1f, -0.2f, 0.3f, -0.4f};
    assertArrayEquals(in, new Resampler(44100, 44100, 2).process(in, 2), 0f);
  }

  /** En petits paquets, comme un décodeur : même hauteur, même instant, même durée. */
  @Test
  public void keepsPitchAndTime() {
    float[] out = convert(48000, 44100, 1000, 48000);
    assertEquals(44100, out.length, 2);
    for (int i = 100; i < 44000; i++)
      assertEquals(Math.sin(2 * Math.PI * 1000 * i / 44100.0), out[i], 0.01);
  }

  @Test
  public void removesWhatTheNewRateCannotHold() {
    float peak = 0;
    float[] out = convert(44100, 22050, 16000, 44100);
    for (int i = 100; i < out.length - 100; i++) peak = Math.max(peak, Math.abs(out[i]));
    assertTrue(peak < 0.05f, "Repli : " + peak);
  }

  private static float[] convert(int from, int to, double hz, int count) {
    Resampler resampler = new Resampler(from, to, 1);
    float[] out = new float[count * 2];
    int made = 0;
    for (int at = 0; at < count; at += 1152) {
      float[] chunk = new float[Math.min(1152, count - at)];
      for (int i = 0; i < chunk.length; i++)
        chunk[i] = (float) Math.sin(2 * Math.PI * hz * (at + i) / from);
      float[] part = resampler.process(chunk, chunk.length);
      System.arraycopy(part, 0, out, made, part.length);
      made += part.length;
    }
    float[] last = resampler.flush();
    System.arraycopy(last, 0, out, made, last.length);
    return Arrays.copyOf(out, made + last.length);
  }
}

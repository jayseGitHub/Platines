package com.platines.core.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class WaveformTest {
  private static int[] bin(double hz) {
    int rate = 11025;
    Waveform w = new Waveform(rate, 120);
    for (int i = 0; i < 120 * rate; i++)
      w.feed((float) (0.8 * Math.sin(2 * Math.PI * hz * i / rate)));
    byte[] p = w.peaks();
    int at = Waveform.bins(120) / 2 * Waveform.BANDS;
    return new int[] {p[at] & 0xff, p[at + 1] & 0xff, p[at + 2] & 0xff};
  }

  @Test
  public void sizeFollowsDuration() {
    assertEquals(50 * 3 * 120, Waveform.size(120));
    assertEquals(Waveform.size(180.2), new Waveform(11025, 180.2).peaks().length);
  }

  @Test
  public void aBassNoteIsMostlyBass() {
    int[] b = bin(60);
    assertTrue(b[0] > 150);
    assertTrue(b[1] < b[0] / 3);
    assertTrue(b[2] < b[0] / 10);
  }

  @Test
  public void aVoiceIsMostlyMids() {
    int[] b = bin(900);
    assertTrue(b[1] > b[0] * 0.6);
    assertTrue(b[2] < b[1] / 2);
  }

  @Test
  public void aHiHatIsMostlyTreble() {
    int[] b = bin(5000);
    assertTrue(b[2] > b[0] / 3);
  }
}

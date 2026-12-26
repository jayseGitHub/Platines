package com.platines.desktop.ui;

import com.platines.core.Side;
import com.platines.core.WaveStyle;
import com.platines.core.analysis.Waveform;
import java.awt.Color;
import java.awt.Graphics;

/** Dessine les colonnes de {@link WaveStyle}. Commun à la vue zoomée et à la vue d'ensemble. */
final class WavePainter {
  static final Color BACKGROUND = new Color(WaveStyle.BACKGROUND);
  static final Color HEAD = new Color(WaveStyle.HEAD_COLOR);

  private final Color[] tones = new Color[Waveform.BANDS], played = new Color[Waveform.BANDS];
  private int[] limits = new int[0];

  WavePainter(Side side) {
    for (int band = 0; band < Waveform.BANDS; band++) {
      tones[band] = new Color(WaveStyle.tone(side, band));
      played[band] = new Color(WaveStyle.played(side, band));
    }
  }

  Color line() {
    return tones[1].darker();
  }

  /**
   * @param t0 temps (s) de la colonne 0, peut être négatif ou dépasser la fin
   * @param pxPerSec colonnes par seconde
   * @param head instant de lecture : ce qui est avant est assombri
   */
  void columns(
      Graphics g,
      byte[] peaks,
      int w,
      int h,
      double t0,
      double pxPerSec,
      double head,
      double duration) {
    int mid = h / 2, bins = peaks.length / Waveform.BANDS;
    if (limits.length < w) limits = new int[w];
    java.util.Arrays.fill(limits, 0, w, 255);
    // Couche par couche plutôt que colonne par colonne : changer de couleur coûte cher à Java2D.
    for (int band = 0; band < Waveform.BANDS; band++) {
      Color current = null;
      for (int x = 0; x < w; x++) {
        double a = t0 + x / pxPerSec, b = t0 + (x + 1) / pxPerSec;
        if (b < 0 || a > duration) continue;
        int from = Math.max(0, (int) Math.floor(a * Waveform.PER_SECOND));
        int to = Math.min(bins, Math.max(from + 1, (int) Math.ceil(b * Waveform.PER_SECOND)));
        int p = 0;
        for (int i = from; i < to; i++) p = Math.max(p, peaks[i * Waveform.BANDS + band] & 0xff);
        limits[x] = WaveStyle.layer(p, band, limits[x]);
        int half = limits[x] * (mid - 3) / 255;
        Color tone = (a < head ? played : tones)[band];
        if (tone != current) g.setColor(current = tone);
        g.drawLine(x, mid - half, x, mid + half);
      }
    }
  }
}

package com.platines.desktop.ui;

import com.platines.core.Side;
import com.platines.core.analysis.Waveform;
import java.awt.Color;
import java.awt.Graphics;

/**
 * Dessine des colonnes de forme d'onde : trois couches de tons, les graves en foncé, les médiums
 * par-dessus, les aigus en clair au centre. Commun à la vue zoomée et à la vue d'ensemble.
 */
final class WavePainter {
  private static final Color[] PINKS = {
    new Color(0x8e2c93), new Color(0xe0569a), new Color(0xffc0a8)
  };
  private static final Color[] BLUES = {
    new Color(0x3b3fbf), new Color(0x2f8fff), new Color(0x8ff0ee)
  };
  // Hauteur de chaque couche, réglée à l'œil pour que les trois tons restent visibles.
  private static final float[] BOOST = {1f, 0.85f, 0.65f};
  static final Color BACKGROUND = new Color(0x0f0f0f);
  static final Color HEAD = new Color(0xff8c1a);

  private final Color[] tones, played;
  private int[] limits = new int[0];

  WavePainter(Side side) {
    tones = side == Side.LEFT ? PINKS : BLUES;
    played = new Color[tones.length];
    for (int i = 0; i < tones.length; i++) played[i] = tones[i].darker().darker();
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
        // Une couche ne dépasse jamais celle qui est dessous.
        limits[x] = Math.min(limits[x], (int) (p * BOOST[band]));
        int half = limits[x] * (mid - 3) / 255;
        Color tone = (a < head ? played : tones)[band];
        if (tone != current) g.setColor(current = tone);
        g.drawLine(x, mid - half, x, mid + half);
      }
    }
  }
}

package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.DoubleConsumer;
import javax.swing.JComponent;

/**
 * Forme d'onde d'un morceau entier, avec tête de lecture. Un clic déplace la lecture. Trois couches
 * de tons : les graves en foncé, les médiums par-dessus, les aigus en clair au centre.
 */
final class WaveView extends JComponent {
  private static final Color[] PINKS = {
    new Color(0x8e2c93), new Color(0xe0569a), new Color(0xffc0a8)
  };
  private static final Color[] BLUES = {
    new Color(0x3b3fbf), new Color(0x2f8fff), new Color(0x8ff0ee)
  };
  // Hauteur de chaque couche, réglée à l'œil pour que les trois tons restent visibles.
  private static final float[] BOOST = {1f, 0.85f, 0.65f};

  private final Deck deck;
  private final Color[] tones, played;
  private byte[] peaks;

  WaveView(Deck deck, Side side, DoubleConsumer seek) {
    this.deck = deck;
    this.tones = side == Side.LEFT ? PINKS : BLUES;
    played = new Color[tones.length];
    for (int i = 0; i < tones.length; i++) played[i] = tones[i].darker().darker();
    setPreferredSize(new Dimension(400, 110));
    addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            Track t = deck.track();
            if (t != null && getWidth() > 0) seek.accept(t.duration() * e.getX() / getWidth());
          }
        });
  }

  void setPeaks(byte[] peaks) {
    this.peaks = peaks;
    repaint();
  }

  @Override
  protected void paintComponent(Graphics g) {
    int w = getWidth(), h = getHeight(), mid = h / 2;
    g.setColor(new Color(0x0f0f0f));
    g.fillRect(0, 0, w, h);
    Track t = deck.track();
    if (t == null || t.duration() <= 0) return;
    int head = (int) (w * deck.position() / t.duration());
    if (peaks == null || peaks.length != Waveform.SIZE) {
      g.setColor(tones[1].darker());
      g.drawLine(0, mid, w, mid);
    } else {
      for (int x = 0; x < w; x++) {
        int from = (int) ((long) x * Waveform.BINS / w);
        int to = Math.max(from + 1, (int) ((long) (x + 1) * Waveform.BINS / w));
        int limit = 255;
        for (int band = 0; band < Waveform.BANDS; band++) {
          int p = 0;
          for (int i = from; i < to && i < Waveform.BINS; i++)
            p = Math.max(p, peaks[i * Waveform.BANDS + band] & 0xff);
          // Une couche ne dépasse jamais celle qui est dessous.
          limit = Math.min(limit, (int) (p * BOOST[band]));
          int half = limit * (mid - 4) / 255;
          g.setColor((x < head ? played : tones)[band]);
          g.drawLine(x, mid - half, x, mid + half);
        }
      }
    }
    int end = (int) (w * t.end() / t.duration());
    g.setColor(new Color(255, 255, 255, 50));
    g.drawLine(end, 0, end, h);
    g.setColor(new Color(0xff8c1a));
    g.fillRect(Math.min(head, w - 2), 0, 2, h);
  }
}

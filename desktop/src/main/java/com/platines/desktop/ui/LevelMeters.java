package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Mixer;
import com.platines.core.Side;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JComponent;

/**
 * Niveaux des deux platines : deux barres par platine (canal gauche, canal droit) en segments, une
 * échelle en dB commune au milieu, un trait qui retient la dernière crête et un témoin rouge quand
 * le signal atteint le maximum.
 */
final class LevelMeters extends JComponent {
  private static final float FLOOR_DB = -48;
  private static final int[] MARKS = {0, -12, -24, -48};
  private static final long HOLD_NANOS = 1_500_000_000L;
  private static final float HOLD_FALL_DB_PER_SECOND = 24;

  private static final int BAR = 12, BAR_GAP = 3, SCALE = 26, SCALE_GAP = 5;
  private static final int TOP = 14, BOTTOM = 18, SEGMENT = 3, STEP = 4;

  /** Du bas vers le haut : foncé, couleur de la platine, clair, puis rouge tout en haut. */
  private static final Color[] PINKS = {
    new Color(0x8e2c93), new Color(0xe0569a), new Color(0xffc0a8)
  };

  private static final Color[] BLUES = {
    new Color(0x3b3fbf), new Color(0x2f8fff), new Color(0x8ff0ee)
  };
  private static final Color HOT = new Color(0xff4535);

  private final Channel[] channels;

  LevelMeters(Mixer mixer) {
    Deck l = mixer.deck(Side.LEFT), r = mixer.deck(Side.RIGHT);
    channels =
        new Channel[] {
          new Channel(l, false), new Channel(l, true), new Channel(r, false), new Channel(r, true)
        };
    setPreferredSize(new Dimension(4 * BAR + 2 * BAR_GAP + SCALE + 2 * SCALE_GAP, 100));
  }

  /** Lit les niveaux et fait vivre les crêtes retenues ; à appeler à chaque image. */
  void refresh() {
    long now = System.nanoTime();
    for (Channel c : channels) c.update(now);
    repaint();
  }

  private static float db(float level) {
    return level <= 0 ? FLOOR_DB : Math.max(FLOOR_DB, (float) (20 * Math.log10(level)));
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    int segments = Math.max(1, (getHeight() - TOP - BOTTOM) / STEP);
    int height = segments * STEP, bottom = TOP + height;
    int pair = 2 * BAR + BAR_GAP;
    int x0 = (getWidth() - (2 * pair + SCALE + 2 * SCALE_GAP)) / 2;
    int[] xs = {
      x0,
      x0 + BAR + BAR_GAP,
      x0 + pair + 2 * SCALE_GAP + SCALE,
      x0 + pair + 2 * SCALE_GAP + SCALE + BAR + BAR_GAP
    };

    for (int i = 0; i < channels.length; i++) {
      Channel c = channels[i];
      Color[] tones = i < 2 ? PINKS : BLUES;
      int x = xs[i];
      g.setColor(new Color(0x101010));
      g.fillRoundRect(x - 1, TOP - 1, BAR + 2, height + 1, 4, 4);
      float level = db(c.level);
      for (int s = 0; s < segments; s++) {
        float at = FLOOR_DB - FLOOR_DB * (s + 0.5f) / segments;
        Color colour = at >= -3 ? HOT : at >= -12 ? tones[2] : at >= -24 ? tones[1] : tones[0];
        // Éteint, un segment reste à peine visible : on voit l'échelle même en silence.
        boolean lit = level > FLOOR_DB && at <= level;
        g.setColor(
            lit ? colour : new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), 28));
        g.fillRect(x, bottom - (s + 1) * STEP, BAR, SEGMENT);
      }
      if (c.hold > FLOOR_DB) {
        int y = bottom - Math.round(height * (c.hold - FLOOR_DB) / -FLOOR_DB);
        g.setColor(new Color(255, 255, 255, 210));
        g.fillRect(x, Math.min(y, bottom - 2), BAR, 2);
      }
      g.setColor(c.clipping ? HOT : new Color(0x3a1c1c));
      g.fillRoundRect(x, 4, BAR, 6, 3, 3);
    }

    g.setFont(getFont().deriveFont(10f));
    FontMetrics fm = g.getFontMetrics();
    int left = x0 + pair + SCALE_GAP;
    for (int mark : MARKS) {
      int y = bottom - Math.round(height * (mark - FLOOR_DB) / -FLOOR_DB);
      g.setColor(new Color(0x4a4a4a));
      g.fillRect(left, y, 3, 1);
      g.fillRect(left + SCALE - 3, y, 3, 1);
      String text = Integer.toString(Math.abs(mark));
      g.setColor(new Color(0x8c8c8c));
      g.drawString(text, left + (SCALE - fm.stringWidth(text)) / 2, y + fm.getAscent() / 2 - 1);
    }
    g.setColor(new Color(0x6f6f6f));
    g.drawString("dB", left + (SCALE - fm.stringWidth("dB")) / 2, bottom + fm.getAscent() + 4);
    g.dispose();
  }

  private static final class Channel {
    final Deck deck;
    final boolean right;
    float level, hold = FLOOR_DB;
    boolean clipping;
    long heldAt, clippedAt, last;

    Channel(Deck deck, boolean right) {
      this.deck = deck;
      this.right = right;
    }

    void update(long now) {
      level = right ? deck.levelRight() : deck.levelLeft();
      float now_db = db(level);
      if (now_db >= hold) {
        hold = now_db;
        heldAt = now;
      } else if (now - heldAt > HOLD_NANOS)
        hold = Math.max(now_db, hold - HOLD_FALL_DB_PER_SECOND * (now - last) / 1e9f);
      if (level >= 1) clippedAt = now;
      clipping = clippedAt != 0 && now - clippedAt < HOLD_NANOS;
      last = now;
    }
  }
}

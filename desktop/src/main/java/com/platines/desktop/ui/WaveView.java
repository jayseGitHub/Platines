package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Lyrics;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.function.DoubleConsumer;
import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Forme d'onde d'une platine en deux étages : en haut l'onde zoomée qui défile sous une tête de
 * lecture fixe, avec une ligne par seconde ; en bas le morceau entier, où un clic ou un glissé
 * déplace la lecture.
 */
final class WaveView extends JPanel {
  static final double MIN_SPAN = 4, MAX_SPAN = 40;
  // Même zoom pour les deux platines : on compare ce qu'on entend.
  private static volatile double span = 12;
  private static final double HEAD = 0.33;

  private final Deck deck;
  private final WavePainter painter;
  private final DoubleConsumer seek;
  private final Zoomed zoomed = new Zoomed();
  private final Overview overview = new Overview();
  private byte[] peaks;
  private Lyrics lyrics;
  // Position lissée : le moteur ne la met à jour qu'à chaque tampon audio.
  private double shown, seen;
  private long seenAt;

  WaveView(Deck deck, Side side, DoubleConsumer seek) {
    super(new BorderLayout(0, 5));
    this.deck = deck;
    this.seek = seek;
    painter = new WavePainter(side);
    setOpaque(false);
    add(zoomed, BorderLayout.CENTER);
    add(overview, BorderLayout.SOUTH);
  }

  static double span() {
    return span;
  }

  static void setSpan(double seconds) {
    span = Math.max(MIN_SPAN, Math.min(MAX_SPAN, seconds));
  }

  void setTips(String zoom, String whole) {
    zoomed.setToolTipText(zoom);
    overview.setToolTipText(whole);
  }

  void setPeaks(byte[] peaks) {
    Track t = deck.track();
    this.peaks =
        peaks != null && t != null && peaks.length == Waveform.size(t.duration()) ? peaks : null;
    repaint();
  }

  void setLyrics(Lyrics lyrics) {
    this.lyrics = lyrics;
    repaint();
  }

  boolean hasLyrics() {
    return lyrics != null;
  }

  /** La ligne chantée et celle qui vient. */
  String[] sung(double position) {
    return lyrics == null ? new String[] {"", ""} : lyrics.sung(position);
  }

  /** Position à l'écran : celle du moteur, prolongée au fil du temps entre deux tampons. */
  private double position() {
    double now = deck.position();
    long t = System.nanoTime();
    if (now != seen) {
      seen = now;
      seenAt = t;
    }
    double estimate = deck.playing() ? now + Math.min(0.1, (t - seenAt) / 1e9) : now;
    // Jamais en arrière tant que ça joue, sauf si on a sauté ailleurs.
    shown = deck.playing() && estimate < shown && shown - estimate < 0.2 ? shown : estimate;
    return shown;
  }

  private double duration() {
    Track t = deck.track();
    return t == null ? 0 : t.duration();
  }

  private final class Zoomed extends JComponent {
    private double dragFrom, dragStart;

    Zoomed() {
      setPreferredSize(new Dimension(400, 112));
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
              dragFrom = e.getX();
              dragStart = position();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              double d = duration();
              if (d <= 0 || getWidth() <= 0) return;
              double to = dragStart - (e.getX() - dragFrom) * span / getWidth();
              seek.accept(Math.max(0, Math.min(d - 0.05, to)));
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
              setSpan(span * Math.pow(1.2, e.getPreciseWheelRotation()));
              repaint();
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
      addMouseWheelListener(mouse);
    }

    @Override
    protected void paintComponent(Graphics g) {
      int w = getWidth(), h = getHeight();
      g.setColor(WavePainter.BACKGROUND);
      g.fillRect(0, 0, w, h);
      Track t = deck.track();
      if (t == null || t.duration() <= 0) return;
      double pos = position(), px = w / span, t0 = pos - HEAD * span;
      if (peaks == null) {
        g.setColor(painter.line());
        g.drawLine(0, h / 2, w, h / 2);
      } else {
        painter.columns(g, peaks, w, h, t0, px, pos, t.duration());
      }
      seconds(g, w, h, t0, px, t.duration());
      int end = (int) Math.round((t.end() - t0) * px);
      if (t.end() < t.duration() && end >= 0 && end < w) {
        g.setColor(new Color(255, 255, 255, 50));
        g.drawLine(end, 0, end, h);
      }
      int x = (int) Math.round(HEAD * w);
      g.setColor(WavePainter.HEAD);
      g.fillRect(x - 1, 0, 2, h);
      g.fillPolygon(new Polygon(new int[] {x - 5, x + 5, x}, new int[] {0, 0, 7}, 3));
      words(g, w, h, sung(pos));
    }

    /** Les paroles en bas de l'onde, sur un voile pour rester lisibles. */
    private void words(Graphics g, int w, int h, String[] sung) {
      if (sung[0].isEmpty() && sung[1].isEmpty()) return;
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setColor(new Color(0, 0, 0, 175));
      g2.fillRect(0, h - 42, w, 42);
      centred(g2, sung[0], getFont().deriveFont(Font.BOLD, 16f), Color.WHITE, w, h - 23);
      centred(
          g2, sung[1], getFont().deriveFont(Font.PLAIN, 12f), new Color(170, 170, 170), w, h - 7);
      g2.dispose();
    }

    private void centred(Graphics2D g, String text, Font font, Color color, int w, int y) {
      font = Glyphs.fit(font, text);
      // Une ligne trop large rétrécit plutôt que d'être coupée.
      int wide = g.getFontMetrics(font).stringWidth(text);
      if (wide > w - 12) font = font.deriveFont(font.getSize2D() * (w - 12) / wide);
      g.setFont(font);
      g.setColor(color);
      g.drawString(text, (w - g.getFontMetrics().stringWidth(text)) / 2, y);
    }

    /** Une ligne par seconde, plus marquée toutes les 5 et 10 s, avec des repères aux bords. */
    private void seconds(Graphics g, int w, int h, double t0, double px, double duration) {
      g.setFont(getFont().deriveFont(Font.PLAIN, 10f));
      for (int s = Math.max(0, (int) Math.ceil(t0)); s <= t0 + span && s <= duration; s++) {
        int x = (int) Math.round((s - t0) * px);
        boolean big = s % 10 == 0, five = s % 5 == 0;
        g.setColor(new Color(255, 255, 255, big ? 105 : five ? 76 : 43));
        g.drawLine(x, 0, x, h);
        g.setColor(new Color(255, 255, 255, big ? 240 : 165));
        int tick = big ? 12 : five ? 9 : 6;
        g.drawLine(x, 0, x, tick);
        g.drawLine(x, h - tick, x, h);
        if (big || (span <= 14 && five)) {
          g.setColor(new Color(255, 255, 255, 190));
          g.drawString(DeckPanel.clock(s), x + 3, 12);
        }
      }
    }
  }

  private final class Overview extends JComponent {
    // Le morceau entier ne change pas pendant la lecture : dessiné une fois, en clair et en
    // assombri, puis recollé de part et d'autre de la tête.
    private BufferedImage ahead, behind;
    private byte[] drawn;
    private double drawnScale;

    private void whole(Graphics g, int w, int h, double px, double pos, double duration) {
      double scale = ((Graphics2D) g).getTransform().getScaleX();
      int iw = (int) Math.ceil(w * scale), ih = (int) Math.ceil(h * scale);
      if (drawn != peaks
          || drawnScale != scale
          || ahead.getWidth() != iw
          || ahead.getHeight() != ih) {
        ahead = image(iw, ih, scale, w, h, px, -1, duration);
        behind = image(iw, ih, scale, w, h, px, duration + 1, duration);
        drawn = peaks;
        drawnScale = scale;
      }
      int split = Math.max(0, Math.min(w, (int) Math.ceil(pos * px)));
      Graphics left = g.create(0, 0, split, h), right = g.create(split, 0, w - split, h);
      left.drawImage(behind, 0, 0, w, h, null);
      right.drawImage(ahead, -split, 0, w, h, null);
      left.dispose();
      right.dispose();
    }

    private BufferedImage image(
        int iw, int ih, double scale, int w, int h, double px, double head, double duration) {
      BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.scale(scale, scale);
      g.setColor(WavePainter.BACKGROUND);
      g.fillRect(0, 0, w, h);
      painter.columns(g, peaks, w, h, 0, px, head, duration);
      g.dispose();
      return img;
    }

    Overview() {
      setPreferredSize(new Dimension(400, 44));
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
              go(e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              go(e);
            }

            private void go(MouseEvent e) {
              double d = duration();
              if (d <= 0 || getWidth() <= 0) return;
              double to = d * e.getX() / getWidth();
              seek.accept(Math.max(0, Math.min(d - 0.05, to)));
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
    }

    @Override
    protected void paintComponent(Graphics g) {
      int w = getWidth(), h = getHeight();
      g.setColor(WavePainter.BACKGROUND);
      g.fillRect(0, 0, w, h);
      Track t = deck.track();
      if (t == null || t.duration() <= 0) return;
      double pos = position(), px = w / t.duration();
      if (peaks == null) {
        g.setColor(painter.line());
        g.drawLine(0, h / 2, w, h / 2);
      } else {
        whole(g, w, h, px, pos, t.duration());
      }
      int end = (int) (t.end() * px);
      g.setColor(new Color(255, 255, 255, 50));
      g.drawLine(end, 0, end, h);
      // La fenêtre que montre la vue zoomée.
      int x0 = (int) Math.round((pos - HEAD * span) * px);
      int x1 = (int) Math.round((pos + (1 - HEAD) * span) * px);
      g.setColor(new Color(255, 255, 255, 26));
      g.fillRect(x0, 0, x1 - x0, h);
      g.setColor(new Color(255, 255, 255, 140));
      g.drawRect(x0, 0, x1 - x0, h - 1);
      g.setColor(WavePainter.HEAD);
      g.fillRect(Math.min((int) Math.round(pos * px) - 1, w - 2), 0, 2, h);
    }
  }
}

package com.platines.desktop.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.function.DoubleConsumer;
import javax.swing.JComponent;

/**
 * Potard horizontal, comme un crossfader de table de mixage. On le fait glisser ou on utilise la
 * molette ; un double-clic le remet au milieu. {@code onSlide} n'est appelé que pour un geste de la
 * personne, jamais par {@link #setValue}.
 */
final class Fader extends JComponent {
  private static final int CAP_W = 34, CAP_H = 28, MARGIN = CAP_W / 2 + 2;
  private final double min, max;
  private final DoubleConsumer onSlide;
  private final String leftLabel, rightLabel;
  private final Color leftColor, rightColor;
  private double value;
  private boolean dragging;

  Fader(
      double min,
      double max,
      double value,
      DoubleConsumer onSlide,
      String leftLabel,
      Color leftColor,
      String rightLabel,
      Color rightColor) {
    this.min = min;
    this.max = max;
    this.value = value;
    this.onSlide = onSlide;
    this.leftLabel = leftLabel;
    this.leftColor = leftColor;
    this.rightLabel = rightLabel;
    this.rightColor = rightColor;
    setPreferredSize(new Dimension(200, CAP_H + 20));
    MouseAdapter mouse =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            if (!isEnabled()) return;
            if (e.getClickCount() == 2) {
              slideTo((min + max) / 2);
              return;
            }
            dragging = true;
            slideTo(valueAt(e.getX()));
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            dragging = false;
          }

          @Override
          public void mouseDragged(MouseEvent e) {
            if (dragging) slideTo(valueAt(e.getX()));
          }

          @Override
          public void mouseWheelMoved(MouseWheelEvent e) {
            slideTo(Fader.this.value - e.getPreciseWheelRotation() * (max - min) * 0.04);
          }
        };
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
    addMouseWheelListener(mouse);
  }

  double value() {
    return value;
  }

  /** Affiche une position venue d'ailleurs (fondu en cours). Ignoré pendant qu'on le tient. */
  void setValue(double v) {
    if (dragging || v == value) return;
    value = v;
    repaint();
  }

  /** Geste de la personne. Sans effet quand le potard est grisé. */
  void slideTo(double v) {
    if (!isEnabled()) return;
    value = Math.max(min, Math.min(max, v));
    onSlide.accept(value);
    repaint();
  }

  private double valueAt(int x) {
    return min + (max - min) * (x - MARGIN) / Math.max(1, getWidth() - 2 * MARGIN);
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    boolean on = isEnabled();
    int w = getWidth(), span = w - 2 * MARGIN, mid = CAP_H / 2;

    g.setColor(new Color(0x1b1b1b));
    g.fillRoundRect(MARGIN - 4, mid - 3, span + 8, 6, 6, 6);
    g.setColor(new Color(0x6a6a6a));
    for (int i = 0; i <= 4; i++) {
      int x = MARGIN + span * i / 4, h = i == 2 ? 9 : 6;
      g.drawLine(x, mid - 5 - h, x, mid - 5);
    }

    int cx = MARGIN + (int) Math.round(span * (value - min) / (max - min));
    g.setColor(new Color(on ? 0x2a2a2a : 0x3a3a3a));
    g.fillRoundRect(cx - CAP_W / 2, 0, CAP_W, CAP_H, 8, 8);
    g.setColor(new Color(on ? 0x8a8a8a : 0x555555));
    g.drawRoundRect(cx - CAP_W / 2, 0, CAP_W - 1, CAP_H - 1, 8, 8);
    for (int dx : new int[] {-9, 9}) g.drawLine(cx + dx, 7, cx + dx, CAP_H - 8);
    g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(new Color(on ? 0xff8c1a : 0x6a6a6a));
    g.drawLine(cx, 5, cx, CAP_H - 6);

    g.setFont(getFont().deriveFont(java.awt.Font.BOLD, 11f));
    FontMetrics fm = g.getFontMetrics();
    int base = CAP_H + fm.getAscent() + 3;
    g.setColor(on ? leftColor : new Color(0x666666));
    g.drawString(leftLabel, 2, base);
    g.setColor(on ? rightColor : new Color(0x666666));
    g.drawString(rightLabel, w - 2 - fm.stringWidth(rightLabel), base);
    g.dispose();
  }
}

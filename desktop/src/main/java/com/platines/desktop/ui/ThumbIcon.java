package com.platines.desktop.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;

/** Un pouce, dessiné : les emoji ne s'affichent pas de façon fiable dans Swing. */
final class ThumbIcon implements Icon {
  static final Color UP = new Color(0x4cc26b), DOWN = new Color(0xe5604f);
  private static final Color IDLE = new Color(0x8c8c8c), DISABLED = new Color(0x5c5c5c);

  private final boolean up;
  private final int size;

  ThumbIcon(boolean up, int size) {
    this.up = up;
    this.size = size;
  }

  @Override
  public int getIconWidth() {
    return size;
  }

  @Override
  public int getIconHeight() {
    return size;
  }

  @Override
  public void paintIcon(Component c, Graphics graphics, int x, int y) {
    Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.translate(x, y);
    g.scale(size / 24.0, size / 24.0);
    if (!up) {
      g.translate(0, 24);
      g.scale(1, -1);
    }
    // Un bouton pas encore enfoncé est gris ; dans la liste, le pouce est toujours en couleur.
    boolean coloured = !(c instanceof AbstractButton b) || b.isSelected();
    g.setColor(!c.isEnabled() ? DISABLED : coloured ? (up ? UP : DOWN) : IDLE);
    g.fill(new RoundRectangle2D.Double(1.5, 10, 4.5, 12, 2, 2));
    Path2D hand = new Path2D.Double();
    hand.moveTo(8, 22);
    hand.lineTo(18, 22);
    hand.curveTo(19.5, 22, 20.3, 21, 20.6, 19.8);
    hand.lineTo(22.6, 12);
    hand.curveTo(23, 10.3, 22, 9, 20.3, 9);
    hand.lineTo(14.6, 9);
    hand.lineTo(15.6, 4.6);
    hand.curveTo(16.2, 1.8, 13.4, 0.6, 12.2, 2.8);
    hand.lineTo(8, 10);
    hand.closePath();
    g.fill(hand);
    g.dispose();
  }
}

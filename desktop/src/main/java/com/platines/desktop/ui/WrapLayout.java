package com.platines.desktop.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/**
 * Un {@link FlowLayout} dont la hauteur compte les retours à la ligne : sans elle, ce qui ne tient
 * pas dans une fenêtre étroite reste caché sous le bord.
 */
final class WrapLayout extends FlowLayout {
  WrapLayout() {
    super(FlowLayout.LEFT, 8, 4);
  }

  @Override
  public Dimension preferredLayoutSize(Container target) {
    synchronized (target.getTreeLock()) {
      Insets in = target.getInsets();
      int margins = in.left + in.right + 2 * getHgap();
      // Pas encore placé : tout sur une ligne.
      int room = target.getWidth() > 0 ? target.getWidth() - margins : Integer.MAX_VALUE;
      int x = 0, row = 0, widest = 0, height = in.top + in.bottom + getVgap();
      for (Component c : target.getComponents()) {
        if (!c.isVisible()) continue;
        Dimension size = c.getPreferredSize();
        if (x > 0 && x + getHgap() + size.width > room) {
          height += row + getVgap();
          x = 0;
          row = 0;
        }
        x += (x > 0 ? getHgap() : 0) + size.width;
        row = Math.max(row, size.height);
        widest = Math.max(widest, x);
      }
      return new Dimension(widest + margins, height + row + getVgap());
    }
  }
}

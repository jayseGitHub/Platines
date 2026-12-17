package com.platines.desktop.ui;

import java.awt.Rectangle;
import java.util.List;

/** Taille et position de la fenêtre, telles qu'elles sont gardées dans les réglages. */
final class WindowPlace {
  private WindowPlace() {}

  static String encode(Rectangle r, int state) {
    boolean max = (state & java.awt.Frame.MAXIMIZED_BOTH) != 0;
    return r.x + "," + r.y + "," + r.width + "," + r.height + "," + max;
  }

  /** La place enregistrée, ou null s'il n'y en a pas ou si aucun écran ne la montre plus. */
  static Rectangle bounds(String saved, List<Rectangle> screens) {
    String[] p = saved.split(",");
    if (p.length != 5) return null;
    Rectangle r =
        new Rectangle(
            Integer.parseInt(p[0]),
            Integer.parseInt(p[1]),
            Integer.parseInt(p[2]),
            Integer.parseInt(p[3]));
    // Il faut pouvoir attraper la barre de titre.
    Rectangle title = new Rectangle(r.x + 40, r.y, Math.max(1, r.width - 80), 30);
    return r.width > 200 && r.height > 200 && screens.stream().anyMatch(title::intersects)
        ? r
        : null;
  }

  static boolean maximized(String saved) {
    return saved.endsWith(",true");
  }
}

package com.platines.desktop.ui;

import java.awt.Insets;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JToggleButton;

/** Boutons à picto : un nom stable, une infobulle (titre + explication) et le nom accessible. */
final class IconButtons {
  static final int SIZE = 18;

  private IconButtons() {}

  static JButton plain(Pictos.Kind kind, String id) {
    return set(new JButton(new Pictos(kind, SIZE)), id);
  }

  static JToggleButton toggle(Pictos.Kind kind, String id) {
    return set(new JToggleButton(new Pictos(kind, SIZE)), id);
  }

  private static <T extends AbstractButton> T set(T b, String id) {
    b.setName(id);
    b.setToolTipText(Texts.tip(id));
    b.getAccessibleContext().setAccessibleName(Texts.title(id));
    b.setFocusable(false);
    // Aussi étroit que son picto : FlatLaf impose sinon 72 px par bouton.
    b.putClientProperty("JComponent.minimumWidth", 0);
    b.setMargin(new Insets(2, 8, 2, 8));
    return b;
  }
}

package com.platines.desktop.ui;

import com.platines.core.Session;
import com.platines.core.Track;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;

/** Les deux pouces du clic droit, communs à la bibliothèque et à l'historique. */
final class TrackMenu {
  private TrackMenu() {}

  /** Ajoute « Pouce en haut » et « Pouce en bas » au menu ; coché quand toute la sélection l'a. */
  static void addThumbs(
      JPopupMenu menu, Session session, Supplier<List<Track>> selection, Runnable changed) {
    for (boolean up : new boolean[] {true, false}) {
      JCheckBoxMenuItem item =
          new JCheckBoxMenuItem(Texts.title(up ? "like" : "dislike"), new ThumbIcon(up, 15));
      item.setName(up ? "like" : "dislike");
      item.addActionListener(
          e -> {
            session.vote(selection.get(), up ? 1 : -1);
            changed.run();
          });
      menu.add(item);
    }
  }

  /** À appeler juste avant d'ouvrir le menu : coche les pouces que toute la sélection a déjà. */
  static void showThumbs(JPopupMenu menu, Session session, List<Track> selection) {
    for (var c : menu.getComponents()) {
      if (!(c instanceof JCheckBoxMenuItem item) || item.getName() == null) continue;
      int thumb = "like".equals(item.getName()) ? 1 : -1;
      item.setSelected(
          !selection.isEmpty() && selection.stream().allMatch(t -> session.thumbs(t) == thumb));
    }
  }
}

package com.platines.desktop.ui;

import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/**
 * Le clic droit sur des morceaux, le même dans la liste et dans l'historique : une entrée ajoutée
 * ici apparaît dans les deux.
 */
final class TrackMenu {
  private TrackMenu() {}

  /**
   * @param selection les morceaux choisis, chacun une fois
   * @param thumbsChanged à appeler après un pouce, pour réafficher la liste
   * @param lyrics ouvre les paroles d'un morceau
   * @param tagger l'écriture dans les fichiers, fournie par la fenêtre
   */
  static void fill(
      JPopupMenu menu,
      Session session,
      Supplier<List<Track>> selection,
      Runnable thumbsChanged,
      Consumer<Track> lyrics,
      Supplier<LibraryPanel.Tagger> tagger) {
    for (Side side : Side.values()) {
      menu.add(
          item(
              "load" + name(side),
              () -> {
                List<Track> s = selection.get();
                if (!s.isEmpty()) session.load(side, s.get(0));
              }));
    }
    menu.addSeparator();
    for (Side side : Side.values())
      menu.add(item("queue" + name(side), () -> session.enqueue(side, selection.get())));
    menu.add(item("splitSelection", () -> session.split(selection.get())));
    menu.addSeparator();
    addThumbs(menu, session, selection, thumbsChanged);
    menu.addSeparator();
    menu.add(
        named(
            "editLyrics",
            item(
                "lyrics",
                () -> {
                  List<Track> s = selection.get();
                  if (!s.isEmpty()) lyrics.accept(s.get(0));
                })));
    menu.add(named("writeTags", item("writeTags", () -> tagger.get().write(selection.get()))));
    menu.add(item("separate", () -> tagger.get().separate(selection.get())));
  }

  /** À appeler juste avant d'ouvrir le menu : ce qui dépend de la sélection et du moment. */
  static void show(JPopupMenu menu, Session session, List<Track> selection, boolean tagging) {
    for (var c : menu.getComponents()) {
      if (!(c instanceof JMenuItem item) || item.getName() == null) continue;
      switch (item.getName()) {
        case "like", "dislike" -> {
          int thumb = item.getName().equals("like") ? 1 : -1;
          item.setSelected(
              !selection.isEmpty() && selection.stream().allMatch(t -> session.thumbs(t) == thumb));
        }
        case "editLyrics" -> item.setEnabled(selection.size() == 1);
        case "writeTags" ->
            item.setText(Texts.t(tagging ? "library.stopTags" : "library.writeTags"));
        default -> {}
      }
    }
  }

  private static String name(Side side) {
    return side == Side.LEFT ? "Left" : "Right";
  }

  private static JMenuItem item(String key, Runnable action) {
    JMenuItem i = new JMenuItem(Texts.t("library." + key));
    i.addActionListener(e -> action.run());
    return i;
  }

  private static JMenuItem named(String name, JMenuItem item) {
    item.setName(name);
    return item;
  }

  private static void addThumbs(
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
}

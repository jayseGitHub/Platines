package com.platines.desktop.ui;

import com.platines.core.HistoryEntry;
import com.platines.core.Keys;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

/**
 * L'historique d'écoute : la liste de la bibliothèque, avec les mêmes colonnes, mais une ligne par
 * écoute, la plus récente en haut. La date et le type d'écoute sont dans l'infobulle d'une ligne.
 * La barre du haut (recherche, boutons) est celle de la bibliothèque. Le clic droit charge, met en
 * file, donne un pouce ou retrouve le morceau dans la bibliothèque.
 */
final class HistoryPanel extends JPanel {
  private static final String[] COLUMNS = {
    "artist", "title", "album", "key", "bpm", "duration", "fulls", "partials", "thumbs"
  };
  private static final int[] WIDTHS = {160, 230, 160, 62, 48, 50, 62, 70, 42};

  /** Écoutes chargées d'un coup ; la suite vient en descendant dans la liste. */
  static int pageSize = 500;

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

  private final Model model = new Model();
  private final JTable table =
      new JTable(model) {
        @Override
        public String getToolTipText(MouseEvent e) {
          int row = rowAtPoint(e.getPoint());
          if (row < 0) return null;
          HistoryEntry entry = model.rows.get(convertRowIndexToModel(row));
          String how = how(entry);
          return Texts.t("history.listened", date(entry.startedAt()))
              + (how.isEmpty() ? "" : " · " + how);
        }
      };
  private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
  private String query = "";
  private final Store store;
  private final Session session;
  final JPopupMenu menu = new JPopupMenu();

  HistoryPanel(Session session, Store store, Consumer<Track> reveal) {
    super(new BorderLayout());
    this.session = session;
    this.store = store;
    table.setRowSorter(sorter);
    table.setRowHeight(22);
    table.setFillsViewportHeight(true);
    for (int i = 0; i < WIDTHS.length; i++)
      table.getColumnModel().getColumn(i).setPreferredWidth(WIDTHS[i]);
    table
        .getColumnModel()
        .getColumn(5)
        .setCellRenderer(
            new DefaultTableCellRenderer() {
              @Override
              protected void setValue(Object v) {
                setHorizontalAlignment(RIGHT);
                setText(DeckPanel.clock((Double) v));
              }
            });
    table.getColumnModel().getColumn(8).setCellRenderer(LibraryPanel.thumbRenderer());

    JScrollPane scroll = new JScrollPane(table);
    // Près du bas : la page suivante.
    scroll
        .getVerticalScrollBar()
        .addAdjustmentListener(
            e -> {
              var bar = scroll.getVerticalScrollBar();
              if (bar.getValue() + bar.getVisibleAmount()
                  >= bar.getMaximum() - 5 * table.getRowHeight()) loadMore();
            });
    // Trier ne vaut que sur tout l'historique : on charge le reste.
    sorter.addRowSorterListener(
        e -> {
          if (e.getType() == javax.swing.event.RowSorterEvent.Type.SORT_ORDER_CHANGED) loadAll();
        });
    add(scroll, BorderLayout.CENTER);

    menu.add(item("library.loadLeft", () -> load(Side.LEFT)));
    menu.add(item("library.loadRight", () -> load(Side.RIGHT)));
    menu.addSeparator();
    menu.add(item("library.queueLeft", () -> session.enqueue(Side.LEFT, selection())));
    menu.add(item("library.queueRight", () -> session.enqueue(Side.RIGHT, selection())));
    menu.addSeparator();
    TrackMenu.addThumbs(menu, session, this::selection, this::reload);
    menu.addSeparator();
    menu.add(
        item(
            "history.reveal",
            () -> {
              List<Track> s = selection();
              if (!s.isEmpty()) reveal.accept(s.get(0));
            }));
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            popup(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            popup(e);
          }

          private void popup(MouseEvent e) {
            if (!e.isPopupTrigger()) return;
            int row = table.rowAtPoint(e.getPoint());
            if (row >= 0 && !table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
            if (table.getSelectedRowCount() == 0) return;
            TrackMenu.showThumbs(menu, session, selection());
            menu.show(table, e.getX(), e.getY());
          }
        });
    reload();
  }

  private JMenuItem item(String key, Runnable action) {
    JMenuItem i = new JMenuItem(Texts.t(key));
    i.addActionListener(e -> action.run());
    return i;
  }

  private void load(Side side) {
    List<Track> s = selection();
    if (!s.isEmpty()) session.load(side, s.get(0));
  }

  /** Les morceaux choisis, chacun une fois même s'il a plusieurs lignes. */
  List<Track> selection() {
    Map<Long, Track> out = new LinkedHashMap<>();
    for (int row : table.getSelectedRows()) {
      Track t = model.rows.get(table.convertRowIndexToModel(row)).track();
      out.putIfAbsent(t.id(), t);
    }
    return new ArrayList<>(out.values());
  }

  private static String key(HistoryEntry e) {
    return e.track().id() + "@" + e.startedAt();
  }

  /** Fin de l'historique atteinte : plus rien à charger. */
  private boolean complete;

  /** Charge la page suivante, s'il en reste une. */
  void loadMore() {
    if (complete) return;
    List<HistoryEntry> page = store.history(pageSize, model.rows.size());
    complete = page.size() < pageSize;
    // Une écoute arrivée entre deux pages décale tout : on écarte ce qu'on a déjà.
    Set<String> known = new HashSet<>();
    for (HistoryEntry e : model.rows) known.add(key(e));
    List<HistoryEntry> fresh = page.stream().filter(e -> !known.contains(key(e))).toList();
    if (fresh.isEmpty()) return;
    int from = model.rows.size();
    List<HistoryEntry> all = new ArrayList<>(model.rows);
    all.addAll(fresh);
    model.rows = all;
    model.fireTableRowsInserted(from, all.size() - 1);
  }

  /** Tout le reste, d'un coup : pour la recherche et le tri. */
  void loadAll() {
    while (!complete) {
      int before = model.rows.size();
      loadMore();
      if (model.rows.size() == before && !complete) break;
    }
  }

  boolean isComplete() {
    return complete;
  }

  int loaded() {
    return model.rows.size();
  }

  /**
   * Relit l'historique : les écoutes déjà chargées (au moins une page), pour voir les nouvelles en
   * haut. Garde la sélection et la place de défilement si rien n'a bougé.
   */
  void reload() {
    int want = Math.max(pageSize, model.rows.size());
    List<HistoryEntry> now = store.history(want, 0);
    complete = now.size() < want;
    if (now.equals(model.rows)) return;
    Set<String> selected = new HashSet<>();
    for (int row : table.getSelectedRows())
      selected.add(key(model.rows.get(table.convertRowIndexToModel(row))));
    model.rows = now;
    model.fireTableDataChanged();
    for (int i = 0; i < now.size(); i++)
      if (selected.contains(key(now.get(i))))
        table.addRowSelectionInterval(
            table.convertRowIndexToView(i), table.convertRowIndexToView(i));
  }

  private static String fold(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }

  /** La recherche de la barre : elle porte sur tout l'historique, qu'on charge donc en entier. */
  void setQuery(String text) {
    query = text.trim();
    if (!query.isEmpty()) loadAll();
    String[] words = fold(query).split("\\s+");
    sorter.setRowFilter(
        new javax.swing.RowFilter<Model, Integer>() {
          @Override
          public boolean include(Entry<? extends Model, ? extends Integer> entry) {
            Track t = model.rows.get(entry.getIdentifier()).track();
            String text = fold(t.artist() + " " + t.title() + " " + t.album() + " " + t.path());
            for (String w : words) if (!text.contains(w)) return false;
            return true;
          }
        });
  }

  /** Date lisible, à l'heure du PC : Platines garde l'heure UTC, Mixxx celle qu'il a écrite. */
  static String date(String startedAt) {
    try {
      if (startedAt.indexOf('T') > 0) return DATE.format(Instant.parse(startedAt));
    } catch (java.time.format.DateTimeParseException e) {
      // on garde le texte
    }
    return startedAt.length() >= 16 ? startedAt.substring(0, 16) : startedAt;
  }

  private static String how(HistoryEntry e) {
    if (e.source().equals("mixxx")) return Texts.t("history.mixxx");
    return switch (e.full()) {
      case 1 -> Texts.t("library.fulls");
      case 0 -> Texts.t("library.partials");
      default -> "";
    };
  }

  private final class Model extends AbstractTableModel {
    List<HistoryEntry> rows = List.of();

    public int getRowCount() {
      return rows.size();
    }

    public int getColumnCount() {
      return COLUMNS.length;
    }

    @Override
    public String getColumnName(int c) {
      return Texts.t("library." + COLUMNS[c]);
    }

    @Override
    public Class<?> getColumnClass(int c) {
      return switch (c) {
        case 4, 6, 7, 8 -> Integer.class;
        case 5 -> Double.class;
        default -> String.class;
      };
    }

    public Object getValueAt(int r, int c) {
      Track t = rows.get(r).track();
      return switch (c) {
        case 0 -> t.artist();
        case 1 -> t.title();
        case 2 -> t.album();
        case 3 -> Keys.name(t.keyId());
        case 4 -> t.bpm() > 0 ? (Integer) (int) Math.round(t.bpm()) : null;
        case 5 -> t.duration();
        case 6 -> t.fulls() > 0 ? (Integer) t.fulls() : null;
        case 7 -> t.partials() > 0 ? (Integer) t.partials() : null;
        default -> (Integer) session.thumbs(t);
      };
    }
  }
}

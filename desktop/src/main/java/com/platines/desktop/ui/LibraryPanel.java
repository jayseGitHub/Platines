package com.platines.desktop.ui;

import com.platines.core.Keys;
import com.platines.core.Mixer;
import com.platines.core.Search;
import com.platines.core.Session;
import com.platines.core.Shuffle;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

/** La liste des morceaux, avec recherche, tri et envoi vers les files. */
final class LibraryPanel extends JPanel {
  private static final String[] COLUMNS = {
    "artist", "title", "album", "key", "bpm", "duration", "fulls", "partials", "thumbs"
  };
  private static final int[] WIDTHS = {160, 230, 160, 62, 48, 50, 62, 70, 42};

  /**
   * Artiste, titre et album absorbent le manque de place ; les colonnes étroites gardent leur titre
   * entier, plus ou moins long selon la langue.
   */
  static void sizeColumns(JTable table) {
    for (int i = 0; i < WIDTHS.length; i++) {
      var column = table.getColumnModel().getColumn(i);
      int header =
          table
              .getTableHeader()
              .getDefaultRenderer()
              .getTableCellRendererComponent(table, column.getHeaderValue(), false, false, -1, i)
              .getPreferredSize()
              .width;
      if (i > 2) column.setMinWidth(header);
      column.setPreferredWidth(Math.max(WIDTHS[i], header));
    }
  }

  private final Model model = new Model();
  private final JTable table =
      new JTable(model) {
        @Override
        public String getToolTipText(MouseEvent e) {
          int row = rowAtPoint(e.getPoint());
          return row < 0 ? null : model.rows.get(convertRowIndexToModel(row)).path();
        }

        @Override
        public java.awt.Component prepareRenderer(
            javax.swing.table.TableCellRenderer renderer, int row, int column) {
          java.awt.Component c = super.prepareRenderer(renderer, row, column);
          if (getValueAt(row, column) instanceof String text)
            c.setFont(Glyphs.fit(getFont(), text));
          return c;
        }
      };
  private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
  private final JTextField search = new JTextField(11);
  private final JButton orderMain;
  final JPopupMenu orderMenu = new JPopupMenu();
  private final Store store;
  private final Search finder;
  // Place de chaque morceau dans le mélange en cours ; vide = ordre alphabétique, celui de la base.
  // L'ordre est figé au clic : donner un pouce ne doit pas faire bouger la liste.
  private final Map<Long, Integer> rank = new HashMap<>();
  private final JToggleButton listen = IconButtons.toggle(Pictos.Kind.PREVIEW, "preview");
  private final JToggleButton historyToggle = IconButtons.toggle(Pictos.Kind.HISTORY, "history");
  private JButton orderChoiceButton;
  private final java.awt.CardLayout views = new java.awt.CardLayout();
  private final JPanel center = new JPanel(views);
  final HistoryPanel history;
  private boolean showsHistory;
  private final Mixer mixer;
  private final Session session;
  final JPopupMenu menu = new JPopupMenu();

  /** L'écriture des tags dans les fichiers, confiée à la fenêtre. */
  interface Tagger {
    boolean running();

    /** Lance l'écriture pour ces morceaux, ou arrête celle qui tourne. */
    void write(List<Track> tracks);
  }

  private final JMenuItem writeTags = new JMenuItem();
  private final JMenuItem editLyrics = new JMenuItem(Texts.t("library.lyrics"));
  java.util.function.Consumer<Track> lyricsOf;
  Tagger tagger;

  LibraryPanel(Mixer mixer, Session session, Store store) {
    super(new BorderLayout(0, 4));
    this.mixer = mixer;
    this.session = session;
    this.store = store;
    finder = new Search(store);
    finder.refresh();
    history =
        new HistoryPanel(
            session,
            store,
            finder,
            track -> {
              showHistory(false);
              reveal(track);
            });
    readOrder();
    setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));
    table.setRowSorter(sorter);
    table.setRowHeight(22);
    table.setFillsViewportHeight(true);
    sizeColumns(table);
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
    table.getColumnModel().getColumn(8).setCellRenderer(thumbRenderer());

    search.putClientProperty("JTextField.placeholderText", Texts.t("library.search"));
    search
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              public void insertUpdate(DocumentEvent e) {
                filter();
              }

              public void removeUpdate(DocumentEvent e) {
                filter();
              }

              public void changedUpdate(DocumentEvent e) {
                filter();
              }
            });

    JPanel top = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));
    search.setToolTipText(Texts.tip("search"));
    top.add(search);
    top.add(icon(Pictos.Kind.TO_LEFT, "toLeft", () -> session.enqueue(Side.LEFT, selection())));
    top.add(icon(Pictos.Kind.SPLIT, "split", () -> session.split(selection())));
    top.add(icon(Pictos.Kind.TO_RIGHT, "toRight", () -> session.enqueue(Side.RIGHT, selection())));
    listen.addActionListener(e -> preview());
    top.add(listen);

    // Un seul bouton pour l'ordre : le clic mélange, la flèche choisit mélangé ou alphabétique.
    orderMain =
        icon(rank.isEmpty() ? Pictos.Kind.SORT : Pictos.Kind.SHUFFLE, "order", () -> reorder(true));
    JButton orderChoice = IconButtons.plain(Pictos.Kind.CARET, "orderMenu");
    orderChoice.setMargin(new java.awt.Insets(2, 3, 2, 3));
    orderChoiceButton = orderChoice;
    JRadioButtonMenuItem shuffled = orderItem("shuffle", Pictos.Kind.SHUFFLE, true);
    JRadioButtonMenuItem alphabetical = orderItem("alpha", Pictos.Kind.SORT, false);
    ButtonGroup oneOrder = new ButtonGroup();
    for (JRadioButtonMenuItem i : List.of(shuffled, alphabetical)) {
      oneOrder.add(i);
      orderMenu.add(i);
    }
    orderChoice.addActionListener(
        e -> {
          shuffled.setSelected(!rank.isEmpty());
          alphabetical.setSelected(rank.isEmpty());
          orderMenu.show(orderMain, 0, orderMain.getHeight());
        });
    JPanel order = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    order.add(orderMain);
    order.add(orderChoice);
    top.add(order);
    // L'historique prend la place de la liste, avec les mêmes colonnes et la même barre.
    historyToggle.setToolTipText(Texts.tip("history"));
    historyToggle.addActionListener(e -> showHistory(historyToggle.isSelected()));
    top.add(historyToggle);
    add(top, BorderLayout.NORTH);
    center.add(new JScrollPane(table), "list");
    center.add(history, "history");
    add(center, BorderLayout.CENTER);

    menu.add(item(Texts.t("library.loadLeft"), () -> load(session, Side.LEFT)));
    menu.add(item(Texts.t("library.loadRight"), () -> load(session, Side.RIGHT)));
    menu.addSeparator();
    menu.add(item(Texts.t("library.queueLeft"), () -> session.enqueue(Side.LEFT, selection())));
    menu.add(item(Texts.t("library.queueRight"), () -> session.enqueue(Side.RIGHT, selection())));
    menu.add(item(Texts.t("library.splitSelection"), () -> session.split(selection())));
    menu.addSeparator();
    TrackMenu.addThumbs(menu, session, this::selection, this::thumbsChanged);
    menu.addSeparator();
    editLyrics.setName("editLyrics");
    editLyrics.addActionListener(
        e -> {
          List<Track> s = selection();
          if (!s.isEmpty()) lyricsOf.accept(s.get(0));
        });
    menu.add(editLyrics);
    writeTags.setName("writeTags");
    writeTags.addActionListener(e -> tagger.write(selection()));
    menu.add(writeTags);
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
            if (table.getSelectedRowCount() > 0) {
              TrackMenu.showThumbs(menu, session, selection());
              editLyrics.setEnabled(selection().size() == 1);
              writeTags.setText(
                  Texts.t(tagger.running() ? "library.stopTags" : "library.writeTags"));
              menu.show(table, e.getX(), e.getY());
            }
          }
        });
  }

  /** La colonne des avis : un pouce vert ou rouge, rien sans avis. */
  static DefaultTableCellRenderer thumbRenderer() {
    return new DefaultTableCellRenderer() {
      private final ThumbIcon up = new ThumbIcon(true, 15), down = new ThumbIcon(false, 15);

      @Override
      protected void setValue(Object v) {
        int thumb = (Integer) v;
        setHorizontalAlignment(CENTER);
        setIcon(thumb > 0 ? up : thumb < 0 ? down : null);
        setText("");
      }
    };
  }

  /** Bascule la zone centrale entre la liste des morceaux et l'historique d'écoute. */
  void showHistory(boolean on) {
    showsHistory = on;
    historyToggle.setSelected(on);
    views.show(center, on ? "history" : "list");
    if (on) history.reload();
    // L'ordre mélangé ou alphabétique ne vaut que pour la liste des morceaux.
    orderMain.setEnabled(!on);
    orderChoiceButton.setEnabled(!on);
  }

  boolean showsHistory() {
    return showsHistory;
  }

  /** À rappeler de temps en temps : de nouvelles écoutes arrivent en haut de l'historique. */
  void refreshHistory() {
    if (showsHistory) history.reload();
  }

  /** Sélectionne ce morceau dans la liste (en vidant la recherche s'il la masquait). */
  void reveal(Track track) {
    search.setText("");
    for (int i = 0; i < model.rows.size(); i++) {
      if (model.rows.get(i).id() != track.id()) continue;
      int view = table.convertRowIndexToView(i);
      if (view < 0) return;
      table.setRowSelectionInterval(view, view);
      table.scrollRectToVisible(table.getCellRect(view, 0, true));
      return;
    }
  }

  private void thumbsChanged() {
    setTracks(store.tracks());
  }

  private JButton icon(Pictos.Kind kind, String id, Runnable action) {
    JButton b = IconButtons.plain(kind, id);
    b.addActionListener(e -> action.run());
    return b;
  }

  private JRadioButtonMenuItem orderItem(String id, Pictos.Kind kind, boolean shuffle) {
    JRadioButtonMenuItem i = new JRadioButtonMenuItem(Texts.t("order." + id), new Pictos(kind, 16));
    i.setName(id);
    i.addActionListener(e -> reorder(shuffle));
    return i;
  }

  private JMenuItem item(String text, Runnable action) {
    JMenuItem i = new JMenuItem(text);
    i.addActionListener(e -> action.run());
    return i;
  }

  private void load(Session session, Side side) {
    List<Track> s = selection();
    if (!s.isEmpty()) session.load(side, s.get(0));
  }

  private void preview() {
    List<Track> s = selection();
    if (listen.isSelected() && !s.isEmpty()) {
      mixer.load(mixer.preview(), s.get(0));
      mixer.setPlaying(mixer.preview(), true);
    } else {
      mixer.eject(mixer.preview());
      listen.setSelected(false);
    }
  }

  private List<Track> selection() {
    if (showsHistory) return history.selection();
    List<Track> out = new ArrayList<>();
    for (int row : table.getSelectedRows())
      out.add(model.rows.get(table.convertRowIndexToModel(row)));
    return out;
  }

  private static long newSeed() {
    long s = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    return s == 0 ? 1 : s;
  }

  private void readOrder() {
    long seed = Long.parseLong(store.setting("shuffle", "0"));
    if (seed != 0) {
      // Mélange fait en 0.4.1, qui ne gardait que la graine.
      saveOrder(Shuffle.order(store.tracks(), seed));
      store.setSetting("shuffle", "0");
    }
    rank.clear();
    for (String id : store.setting("shuffle.order", "").split(","))
      if (!id.isEmpty()) rank.put(Long.parseLong(id), rank.size());
  }

  private void saveOrder(List<Track> order) {
    store.setSetting(
        "shuffle.order", String.join(",", order.stream().map(t -> Long.toString(t.id())).toList()));
  }

  private void reorder(boolean shuffled) {
    saveOrder(shuffled ? Shuffle.order(store.tracks(), newSeed()) : List.of());
    readOrder();
    // Un tri par colonne resterait par-dessus le mélange.
    sorter.setSortKeys(null);
    setTracks(store.tracks());
    table.clearSelection();
    table.scrollRectToVisible(new java.awt.Rectangle(0, 0, 1, 1));
    orderMain.setIcon(
        new Pictos(shuffled ? Pictos.Kind.SHUFFLE : Pictos.Kind.SORT, IconButtons.SIZE));
    revalidate();
  }

  private List<Track> inChosenOrder(List<Track> fromStore) {
    if (rank.isEmpty()) return fromStore;
    // Les morceaux arrivés depuis le mélange vont à la fin.
    List<Track> out = new ArrayList<>(fromStore);
    out.sort(Comparator.comparingInt(t -> rank.getOrDefault(t.id(), Integer.MAX_VALUE)));
    return out;
  }

  /** Reçoit les morceaux dans l'ordre de la base et les affiche dans l'ordre choisi. */
  void setTracks(List<Track> fromStore) {
    List<Track> tracks = inChosenOrder(fromStore);
    boolean sameRows =
        tracks.size() == model.rows.size()
            && java.util.stream.IntStream.range(0, tracks.size())
                .allMatch(i -> tracks.get(i).id() == model.rows.get(i).id());
    model.rows = tracks;
    // Simple mise à jour des compteurs : on garde la sélection et la position de défilement.
    if (sameRows && !tracks.isEmpty()) model.fireTableRowsUpdated(0, tracks.size() - 1);
    else model.fireTableDataChanged();
  }

  void setHeadphonesAvailable(boolean available) {
    listen.setEnabled(available);
    listen.setToolTipText(
        available ? Texts.tip("preview") : Texts.tipInfo("preview", Texts.t("headphones.none")));
    if (!available && listen.isSelected()) {
      listen.setSelected(false);
      mixer.eject(mixer.preview());
    }
  }

  void refresh() {
    if (listen.isSelected() && mixer.preview().ended()) {
      mixer.eject(mixer.preview());
      listen.setSelected(false);
    }
  }

  /** Les paroles connues ont changé : appelable depuis un fil de fond. */
  void refreshLyrics() {
    finder.refresh();
    javax.swing.SwingUtilities.invokeLater(
        () -> {
          if (!search.getText().isBlank()) filter();
        });
  }

  private void filter() {
    history.setQuery(search.getText());
    var found = finder.matching(search.getText());
    sorter.setRowFilter(
        new javax.swing.RowFilter<Model, Integer>() {
          @Override
          public boolean include(Entry<? extends Model, ? extends Integer> entry) {
            return found.test(model.rows.get(entry.getIdentifier()));
          }
        });
  }

  private static final class Model extends AbstractTableModel {
    List<Track> rows = List.of();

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
      Track t = rows.get(r);
      return switch (c) {
        case 0 -> t.artist();
        case 1 -> t.title();
        case 2 -> t.album();
        case 3 -> Keys.name(t.keyId());
        case 4 -> t.bpm() > 0 ? (Integer) (int) Math.round(t.bpm()) : null;
        case 5 -> t.duration();
        case 6 -> t.fulls() > 0 ? (Integer) t.fulls() : null;
        case 7 -> t.partials() > 0 ? (Integer) t.partials() : null;
        default -> (Integer) t.thumbs();
      };
    }
  }
}

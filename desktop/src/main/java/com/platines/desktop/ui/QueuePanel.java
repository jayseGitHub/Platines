package com.platines.desktop.ui;

import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;

/** File d'attente d'une platine. */
final class QueuePanel extends JPanel {
  private final Session session;
  private final Side side;
  private final DefaultListModel<String> model = new DefaultListModel<>();
  private final JList<String> list = new JList<>(model);
  private final JLabel header = new JLabel();
  private List<Track> shown;

  QueuePanel(Side side, Session session) {
    super(new BorderLayout(0, 4));
    this.side = side;
    this.session = session;
    setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
    setPreferredSize(new Dimension(250, 300));
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setFixedCellHeight(22);
    add(header, BorderLayout.NORTH);
    add(new JScrollPane(list), BorderLayout.CENTER);
    JPanel buttons = new JPanel(new GridLayout(2, 2, 4, 4));
    buttons.add(button("up", () -> move(-1)));
    buttons.add(button("down", () -> move(1)));
    buttons.add(
        button(
            "remove",
            () -> {
              if (list.getSelectedIndex() >= 0) session.remove(side, list.getSelectedIndex());
            }));
    buttons.add(button("clear", () -> session.clear(side)));
    add(buttons, BorderLayout.SOUTH);
  }

  private JButton button(String id, Runnable action) {
    JButton b = new JButton(Texts.t("queue." + id));
    b.setName(id);
    b.setToolTipText(Texts.tip(id));
    b.setFocusable(false);
    b.addActionListener(
        e -> {
          action.run();
          refresh();
        });
    return b;
  }

  private void move(int by) {
    int i = list.getSelectedIndex(), to = i + by;
    if (i < 0 || to < 0 || to >= model.size()) return;
    session.move(side, i, to);
    refresh();
    list.setSelectedIndex(to);
  }

  void refresh() {
    List<Track> q = session.queue(side);
    if (q.equals(shown)) return;
    shown = q;
    int selected = list.getSelectedIndex();
    model.clear();
    for (Track t : q)
      model.addElement(t.artist().isEmpty() ? t.title() : t.artist() + " — " + t.title());
    if (selected >= 0 && selected < model.size()) list.setSelectedIndex(selected);
    header.setText(Texts.t(side == Side.LEFT ? "queue.left" : "queue.right", q.size()));
  }
}

package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Lyrics;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.Jobs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Correction des paroles d'un morceau : une ligne par vers, qu'on écoute sur une platine. Rien
 * n'est gardé avant « Enregistrer ».
 */
final class LyricsEditor extends JPanel {
  private static final String[] LANGUAGES = {"fr", "en", ""};

  /** Lance une retranscription et rend de quoi l'annuler tant qu'elle n'a pas commencé. */
  interface Transcriber {
    Runnable start(String language, Jobs.Follow follow, Consumer<Lyrics> done);
  }

  private final class Row extends JPanel {
    final double start, end;
    final JButton time;
    final JTextField text;
    private final java.awt.Font plain;
    private Boolean marked;

    Row(Lyrics.Line line) {
      super(new BorderLayout(6, 0));
      start = line.start();
      end = line.end();
      time = new JButton(DeckPanel.clock(start));
      time.setName("time");
      time.setFocusable(false);
      time.setToolTipText(Texts.t("lyrics.listen"));
      time.addActionListener(e -> listenFrom(this));
      text = new JTextField(line.text());
      plain = text.getFont();
      refit();
      text.addFocusListener(
          new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
              selected = Row.this;
              highlight();
            }
          });
      text.getDocument()
          .addDocumentListener(
              new DocumentListener() {
                public void insertUpdate(DocumentEvent e) {
                  changedUpdate(e);
                }

                public void removeUpdate(DocumentEvent e) {
                  changedUpdate(e);
                }

                public void changedUpdate(DocumentEvent e) {
                  refit();
                  typed();
                }
              });
      JButton remove = IconButtons.plain(Pictos.Kind.REMOVE, "lyricsRemove");
      remove.addActionListener(e -> drop(this));
      add(time, BorderLayout.WEST);
      add(text, BorderLayout.CENTER);
      add(remove, BorderLayout.EAST);
      setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
      mark(false);
    }

    private void refit() {
      java.awt.Font wanted = Glyphs.fit(plain, text.getText());
      if (!wanted.equals(text.getFont())) text.setFont(wanted);
    }

    void mark(boolean on) {
      // Appelée dix fois par seconde : on ne refait la bordure que si elle change.
      if (marked != null && marked == on) return;
      marked = on;
      setBorder(
          BorderFactory.createCompoundBorder(
              BorderFactory.createLineBorder(on ? new Color(0x4a88c7) : new Color(0, 0, 0, 0), 2),
              BorderFactory.createEmptyBorder(1, 4, 1, 4)));
    }
  }

  private final Track track;
  private final Mixer mixer;
  private final Session session;
  private final Consumer<Lyrics> onSave;
  private final List<Row> rows = new ArrayList<>();
  private final JPanel list = new JPanel();
  private final JButton play = IconButtons.plain(Pictos.Kind.PLAY, "lyricsPlay");
  private final JComboBox<String> deck =
      new JComboBox<>(new String[] {Texts.t("lyrics.deckLeft"), Texts.t("lyrics.deckRight")});
  private final JComboBox<String> language =
      new JComboBox<>(
          new String[] {
            Texts.t("lyrics.lang.fr"), Texts.t("lyrics.lang.en"), Texts.t("lyrics.lang.auto")
          });
  private final JButton redo = button("redo");
  private final JButton save = button("save");
  private final JCheckBox hidden = new JCheckBox(Texts.t("lyrics.hide"));
  private final JLabel status = new JLabel();
  private final Transcriber transcribe;
  private final JProgressBar progress = new JProgressBar(0, 1000);
  // Début de la transcription proprement dite, pour estimer ce qui reste.
  private long startedAt;
  private Runnable cancelRedo = () -> {};
  private Row selected;
  private boolean edited, dirty, filling, closed;
  private boolean showsPause;

  /**
   * @param current paroles connues, ou null
   * @param transcribe relance dans une langue et rend de quoi annuler ; null si la transcription
   *     n'est pas installée
   */
  LyricsEditor(
      Track track,
      Lyrics current,
      Mixer mixer,
      Session session,
      Transcriber transcribe,
      Consumer<Lyrics> onSave,
      Runnable onClose) {
    super(new BorderLayout(0, 8));
    this.track = track;
    this.mixer = mixer;
    this.session = session;
    this.transcribe = transcribe;
    this.onSave = onSave;
    setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

    deck.setName("deck");
    deck.setSelectedIndex(bestDeck().ordinal());
    play.addActionListener(e -> togglePlay());
    language.setName("language");
    redo.setToolTipText(Texts.t("lyrics.redoTip"));
    redo.setEnabled(transcribe != null);
    redo.addActionListener(e -> redo());
    JPanel listen = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    listen.add(play);
    listen.add(deck);
    JPanel again = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    again.add(language);
    again.add(redo);
    JPanel top = new JPanel(new BorderLayout());
    top.add(listen, BorderLayout.WEST);
    top.add(again, BorderLayout.EAST);
    progress.setName("progress");
    progress.setStringPainted(true);
    progress.setVisible(false);
    top.add(progress, BorderLayout.SOUTH);
    add(top, BorderLayout.NORTH);

    list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
    JPanel held = new JPanel(new BorderLayout());
    held.add(list, BorderLayout.NORTH);
    JScrollPane scroll = new JScrollPane(held);
    scroll.getVerticalScrollBar().setUnitIncrement(17);
    add(scroll, BorderLayout.CENTER);

    JButton add = button("add");
    add.addActionListener(e -> addLine());
    JButton cancel = button("cancel");
    cancel.addActionListener(e -> onClose.run());
    save.addActionListener(e -> save());
    // L'état sur la ligne la plus libre : à côté des boutons, une longue langue le faisait
    // déborder.
    JPanel first = new JPanel(new BorderLayout());
    first.add(add, BorderLayout.WEST);
    status.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
    first.add(status, BorderLayout.EAST);
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    right.add(cancel);
    right.add(save);
    JPanel last = new JPanel(new BorderLayout());
    last.add(hidden, BorderLayout.WEST);
    last.add(right, BorderLayout.EAST);
    Box bottom = Box.createVerticalBox();
    for (JPanel line : new JPanel[] {first, last}) {
      line.setAlignmentX(Component.LEFT_ALIGNMENT);
      bottom.add(line);
      bottom.add(Box.createVerticalStrut(8));
    }
    add(bottom, BorderLayout.SOUTH);

    hidden.setName("hidden");
    hidden.setSelected(current != null && current.hidden());
    edited = current != null && current.edited();
    fill(current == null ? List.of() : current.lines());
    hidden.addActionListener(e -> changed(Texts.t("lyrics.state.unsaved")));
    status.setText(
        Texts.t(
            current == null
                ? "lyrics.state.none"
                : current.failed()
                    ? "lyrics.state.failed"
                    : current.edited() ? "lyrics.state.edited" : "lyrics.state.auto"));
    save.setEnabled(false);
  }

  private static JButton button(String id) {
    JButton b = new JButton(Texts.t("lyrics." + id));
    b.setName(id);
    return b;
  }

  /** Vrai s'il y a des modifications non enregistrées. */
  boolean dirty() {
    return dirty;
  }

  /** La fenêtre se ferme : une relance pas encore commencée est abandonnée. */
  void closed() {
    closed = true;
    cancelRedo.run();
  }

  private void changed(String state) {
    dirty = true;
    save.setEnabled(true);
    status.setText(state);
  }

  private void typed() {
    if (filling) return;
    edited = true;
    changed(Texts.t("lyrics.state.unsaved"));
  }

  private void fill(List<Lyrics.Line> lines) {
    filling = true;
    rows.clear();
    selected = null;
    lines.forEach(l -> rows.add(new Row(l)));
    layoutRows();
    filling = false;
  }

  private void layoutRows() {
    list.removeAll();
    rows.forEach(list::add);
    list.revalidate();
    list.repaint();
  }

  private void drop(Row row) {
    rows.remove(row);
    if (selected == row) selected = null;
    layoutRows();
    typed();
  }

  /** Une ligne vide à l'endroit qu'on écoute, ou après la ligne choisie. */
  void addLine() {
    Deck d = chosenDeck();
    double at = holds(d) ? d.position() : selected == null ? 0 : selected.start + 1;
    Row row = new Row(new Lyrics.Line(at, at, ""));
    int i = 0;
    while (i < rows.size() && rows.get(i).start <= at) i++;
    rows.add(i, row);
    selected = row;
    layoutRows();
    highlight();
    typed();
    SwingUtilities.invokeLater(
        () -> {
          row.scrollRectToVisible(new java.awt.Rectangle(row.getSize()));
          row.text.requestFocusInWindow();
        });
  }

  private Lyrics lyrics() {
    List<Lyrics.Line> lines =
        rows.stream().map(r -> new Lyrics.Line(r.start, r.end, r.text.getText())).toList();
    return Lyrics.of(lines, edited, hidden.isSelected());
  }

  private void save() {
    onSave.accept(lyrics());
    dirty = false;
    save.setEnabled(false);
    status.setText(Texts.t("lyrics.state.saved"));
  }

  private void redo() {
    redo.setEnabled(false);
    status.setText(Texts.t("lyrics.state.running"));
    startedAt = 0;
    show(Texts.t("lyrics.progress.queued"), -1);
    progress.setVisible(true);
    revalidate();
    cancelRedo =
        transcribe.start(
            LANGUAGES[language.getSelectedIndex()],
            new Jobs.Follow() {
              @Override
              public void waiting(double other) {
                SwingUtilities.invokeLater(() -> LyricsEditor.this.waiting(other));
              }

              @Override
              public void running(double done) {
                SwingUtilities.invokeLater(() -> LyricsEditor.this.running(done));
              }
            },
            found -> SwingUtilities.invokeLater(() -> transcribed(found)));
  }

  /** Un autre morceau passe d'abord. */
  void waiting(double other) {
    if (startedAt == 0) show(Texts.t("lyrics.progress.waiting", percent(other)), other);
  }

  /** La relance travaille ; {@code done} négatif : pas encore de mesure. */
  void running(double done) {
    if (done < 0) {
      show(Texts.t("lyrics.progress.preparing"), -1);
      return;
    }
    if (startedAt == 0) startedAt = System.nanoTime();
    String text = Texts.t("lyrics.progress.running", percent(done));
    // Une estimation trop tôt serait fantaisiste.
    if (done > 0.15 && done < 1) {
      double left = (System.nanoTime() - startedAt) / 1e9 * (1 - done) / done;
      if (left >= 1) text += " · " + Texts.t("lyrics.progress.left", clockLeft(left));
    }
    show(text, done);
  }

  private void show(String text, double done) {
    progress.setIndeterminate(done < 0);
    progress.setValue((int) Math.round(Math.max(0, done) * 1000));
    progress.setString(text);
  }

  private static int percent(double done) {
    return (int) Math.round(done * 100);
  }

  private static String clockLeft(double seconds) {
    return DeckPanel.clock(Math.ceil(seconds));
  }

  /** Le résultat d'une relance : à relire, puis à enregistrer ou abandonner. */
  void transcribed(Lyrics found) {
    if (closed) return;
    redo.setEnabled(true);
    progress.setVisible(false);
    progress.setIndeterminate(false);
    revalidate();
    if (found.failed()) {
      status.setText(Texts.t("lyrics.state.failed"));
      return;
    }
    fill(found.lines());
    edited = false;
    changed(Texts.t("lyrics.state.redone"));
  }

  private Side bestDeck() {
    for (Side side : Side.values()) if (holds(mixer.deck(side))) return side;
    for (Side side : Side.values()) if (mixer.deck(side).track() == null) return side;
    for (Side side : Side.values()) if (!mixer.deck(side).playing()) return side;
    return Side.LEFT;
  }

  private Side chosen() {
    return Side.values()[deck.getSelectedIndex()];
  }

  private Deck chosenDeck() {
    return mixer.deck(chosen());
  }

  private boolean holds(Deck d) {
    return d.track() != null && d.track().id() == track.id();
  }

  /** Met le morceau sur la platine choisie, sauf si elle en joue un autre. */
  private boolean onDeck() {
    Deck d = chosenDeck();
    if (holds(d)) return true;
    if (d.playing()) {
      status.setText(Texts.t("lyrics.state.busy", deck.getSelectedItem()));
      return false;
    }
    session.load(chosen(), track);
    return true;
  }

  private void listenFrom(Row row) {
    selected = row;
    highlight();
    if (!onDeck()) return;
    mixer.seek(chosenDeck(), row.start);
    if (!chosenDeck().playing()) session.togglePlay(chosen());
  }

  private void togglePlay() {
    if (onDeck()) session.togglePlay(chosen());
  }

  private void highlight() {
    Row current = selected;
    Deck d = chosenDeck();
    if (holds(d) && d.playing()) {
      current = null;
      for (Row r : rows) if (r.start <= d.position() + 0.05) current = r;
    }
    for (Row r : rows) r.mark(r == current);
  }

  /** À appeler souvent : suit la lecture. */
  void tick() {
    Deck d = chosenDeck();
    boolean playing = holds(d) && d.playing();
    if (playing != showsPause) {
      showsPause = playing;
      play.setIcon(new Pictos(playing ? Pictos.Kind.PAUSE : Pictos.Kind.PLAY, IconButtons.SIZE));
    }
    highlight();
  }
}

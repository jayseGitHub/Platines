package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Keys;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import com.platines.desktop.Waveforms;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

final class DeckPanel extends JPanel {
  private final Deck deck;
  private final WaveView wave;
  private final JLabel title = new JLabel(" "), artist = new JLabel(" ");
  private final Font titleFont, artistFont;
  private final JLabel time = new JLabel(" "), info = new JLabel(" ");
  private final JButton play = IconButtons.plain(Pictos.Kind.PLAY, "play");
  private final JToggleButton cue = IconButtons.toggle(Pictos.Kind.HEADPHONES, "cue");
  private final JButton next = IconButtons.plain(Pictos.Kind.NEXT, "next");
  private boolean showsPause;
  private final String mainOutput = Texts.t("deck.mainOutput");
  private final JComboBox<String> output = new JComboBox<>();
  private final JToggleButton like = thumb(true), dislike = thumb(false);
  private final Side side;
  private final java.util.Map<String, javax.swing.AbstractButton> buttons =
      new java.util.HashMap<>();
  private final Session session;
  private boolean headphones = true;
  private final Store store;
  private final Supplier<Path> root;
  private final ExecutorService background;
  private Track shown;

  DeckPanel(
      Side side,
      Mixer mixer,
      Session session,
      Store store,
      Supplier<Path> root,
      ExecutorService background,
      List<String> devices,
      Consumer<String> onOutput,
      Runnable onVote) {
    super(new BorderLayout(0, 4));
    this.side = side;
    this.session = session;
    this.deck = mixer.deck(side);
    this.store = store;
    this.root = root;
    this.background = background;
    wave = new WaveView(deck, side, s -> mixer.seek(deck, s));
    wave.setTips(Texts.keyed(Texts.tip("wave"), "+ -"), Texts.tip("overview"));
    setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

    title.setFont(title.getFont().deriveFont(Font.PLAIN, 17f));
    artist.setFont(artist.getFont().deriveFont(Font.PLAIN, 14f));
    titleFont = title.getFont();
    artistFont = artist.getFont();
    time.setFont(time.getFont().deriveFont(Font.PLAIN, 14f));
    info.setFont(info.getFont().deriveFont(Font.BOLD, 14f));
    time.setHorizontalAlignment(JLabel.RIGHT);
    info.setHorizontalAlignment(JLabel.RIGHT);
    JPanel names = new JPanel(new GridLayout(2, 1));
    names.add(title);
    names.add(artist);
    JPanel numbers = new JPanel(new GridLayout(2, 1));
    numbers.add(info);
    numbers.add(time);
    JPanel head = new JPanel(new BorderLayout(8, 0));
    head.add(names, BorderLayout.CENTER);
    JPanel thumbs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 4));
    like.addActionListener(e -> vote(1, onVote));
    dislike.addActionListener(e -> vote(-1, onVote));
    thumbs.add(like);
    thumbs.add(dislike);
    JPanel right = new JPanel(new BorderLayout(6, 0));
    right.add(thumbs, BorderLayout.WEST);
    right.add(numbers, BorderLayout.EAST);
    head.add(right, BorderLayout.EAST);
    add(head, BorderLayout.NORTH);
    add(wave, BorderLayout.CENTER);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
    JButton start = IconButtons.plain(Pictos.Kind.START, "start"),
        out = IconButtons.plain(Pictos.Kind.EJECT, "eject");
    play.addActionListener(e -> session.togglePlay(side));
    start.addActionListener(
        e -> {
          if (deck.track() != null) mixer.seek(deck, deck.track().start());
        });
    next.addActionListener(e -> session.loadNext(side));
    out.addActionListener(e -> session.eject(side));
    cue.addActionListener(e -> deck.setPfl(cue.isSelected()));
    for (var b : new javax.swing.AbstractButton[] {play, start, next, out, cue}) {
      buttons.add(b);
      this.buttons.put(b.getName(), b);
      if (b != play) b.setToolTipText(keyed(b.getName(), Texts.tip(b.getName())));
    }
    this.buttons.put("like", like);
    this.buttons.put("dislike", dislike);
    like.setToolTipText(keyed("like", Texts.tip("like")));
    dislike.setToolTipText(keyed("dislike", Texts.tip("dislike")));
    play.setToolTipText(keyed("play", Texts.tip("play")));
    output.addItem(mainOutput);
    devices.forEach(output::addItem);
    showOutput();
    output.setFocusable(false);
    output.addActionListener(
        e -> {
          String chosen = output.getSelectedIndex() <= 0 ? "" : (String) output.getSelectedItem();
          if (chosen.equals(deck.route())) return;
          deck.setRoute(chosen);
          onOutput.accept(chosen);
        });
    JPanel south = new JPanel(new BorderLayout(3, 0));
    south.add(buttons, BorderLayout.WEST);
    south.add(output, BorderLayout.CENTER);
    add(south, BorderLayout.SOUTH);
  }

  private String keyed(String action, String tip) {
    return Texts.keyed(tip, Shortcuts.key(side, action));
  }

  /** Appui sur un bouton de la platine, comme à la souris (sans effet s'il est grisé). */
  void press(String action) {
    javax.swing.AbstractButton b = buttons.get(action);
    if (b != null && b.isEnabled()) b.doClick();
  }

  private static JToggleButton thumb(boolean up) {
    JToggleButton b = new JToggleButton(new ThumbIcon(up, 18));
    b.setName(up ? "like" : "dislike");
    b.setToolTipText(Texts.tip(up ? "like" : "dislike"));
    b.setFocusable(false);
    b.putClientProperty("JComponent.minimumWidth", 0);
    b.setMargin(new java.awt.Insets(3, 3, 3, 3));
    return b;
  }

  private void vote(int thumb, Runnable onVote) {
    session.vote(side, thumb);
    showThumbs();
    onVote.run();
  }

  private void showThumbs() {
    int now = session.thumbs(side);
    like.setSelected(now > 0);
    dislike.setSelected(now < 0);
    like.setEnabled(deck.track() != null);
    dislike.setEnabled(deck.track() != null);
  }

  /** Aligne la liste sur la sortie réelle de la platine (elle change si un périphérique refuse). */
  void showOutput() {
    String route = deck.route();
    output.setSelectedItem(route.isEmpty() ? mainOutput : route);
    output.setToolTipText(Texts.tip("output", output.getSelectedItem()));
  }

  void setHeadphonesAvailable(boolean available) {
    headphones = available;
    cue.setToolTipText(
        keyed(
            "cue",
            available ? Texts.tip("cue") : Texts.tipInfo("cue", Texts.t("headphones.none"))));
  }

  void refresh() {
    Track t = deck.track();
    if (t != shown) {
      shown = t;
      wave.setPeaks(null);
      wave.setLyrics(t == null ? null : store.lyrics(t.id()));
      if (t == null) {
        title.setText(Texts.t("deck.empty"));
        artist.setText(" ");
        info.setText(" ");
      } else {
        title.setText(t.title());
        title.setFont(Glyphs.fit(titleFont, t.title()));
        artist.setText(t.artist().isEmpty() ? " " : t.artist());
        artist.setFont(Glyphs.fit(artistFont, t.artist()));
        String bpm = t.bpm() > 0 ? String.format("%.0f BPM", t.bpm()) : "";
        info.setText((Keys.name(t.keyId()) + "   " + bpm).trim());
        loadPeaks(t);
      }
    }
    time.setText(
        t == null ? " " : clock(deck.position()) + "   -" + clock(t.duration() - deck.position()));
    if (deck.playing() != showsPause) {
      showsPause = deck.playing();
      play.setIcon(new Pictos(showsPause ? Pictos.Kind.PAUSE : Pictos.Kind.PLAY, IconButtons.SIZE));
      play.setToolTipText(keyed("play", Texts.tip(showsPause ? "pause" : "play")));
      play.getAccessibleContext().setAccessibleName(Texts.title(showsPause ? "pause" : "play"));
    }
    showThumbs();
    cue.setSelected(deck.pfl());
    cue.setEnabled(headphones);
    next.setEnabled(!session.queue(side).isEmpty());
    wave.repaint();
  }

  /** On vient de les corriger. */
  void lyricsChanged() {
    if (shown != null) wave.setLyrics(store.lyrics(shown.id()));
  }

  /** Les paroles ont pu être transcrites depuis le chargement du morceau. */
  void reloadLyrics() {
    if (shown != null && !wave.hasLyrics()) wave.setLyrics(store.lyrics(shown.id()));
  }

  private void loadPeaks(Track t) {
    background.execute(
        () -> {
          byte[] peaks = store.wave(t.id());
          // Les formes d'onde d'avant la 0.7 étaient plus grossières : on les recalcule.
          if (peaks == null || peaks.length != Waveform.size(t.duration())) {
            try {
              peaks = Waveforms.compute(root.get().resolve(t.path()), t.duration());
            } catch (IOException e) {
              return;
            }
            store.saveWave(t.id(), peaks);
          }
          byte[] result = peaks;
          SwingUtilities.invokeLater(
              () -> {
                if (shown == t) wave.setPeaks(result);
              });
        });
  }

  static String clock(double seconds) {
    int s = (int) Math.max(0, seconds);
    return String.format("%d:%02d", s / 60, s % 60);
  }
}

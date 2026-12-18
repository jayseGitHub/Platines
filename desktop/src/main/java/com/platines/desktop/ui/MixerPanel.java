package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.util.function.DoubleConsumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;

/** Volumes gauche/droite, crossfader, Auto DJ, volume principal et casque. */
final class MixerPanel extends JPanel {
  private final Mixer mixer;
  private final Session session;
  private final Fader crossfader;
  private JSlider headphones;
  private Fader headMix;
  private final JToggleButton auto = new JToggleButton(Texts.t("mixer.auto"));
  private final JButton fade = new JButton(Texts.t("mixer.fade"));
  private final LevelMeters meters;

  MixerPanel(Mixer mixer, Session session) {
    super(new BorderLayout(0, 6));
    this.mixer = mixer;
    this.session = session;
    setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
    setPreferredSize(new Dimension(300, 260));

    meters = new LevelMeters(mixer);
    meters.setToolTipText(Texts.tip("meters"));
    JPanel faders = new JPanel(new BorderLayout());
    faders.add(volume(mixer.deck(Side.LEFT), Texts.t("mixer.left")), BorderLayout.WEST);
    faders.add(meters, BorderLayout.CENTER);
    faders.add(volume(mixer.deck(Side.RIGHT), Texts.t("mixer.right")), BorderLayout.EAST);
    add(faders, BorderLayout.CENTER);

    JPanel south = new JPanel();
    south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
    crossfader =
        new Fader(
            -1,
            1,
            mixer.crossfader(),
            session::manualCrossfader,
            Texts.t("mixer.left"),
            new Color(0xe0569a),
            Texts.t("mixer.right"),
            new Color(0x3d7dff));
    crossfader.setToolTipText(Texts.keyed(Texts.tip("crossfader"), "\u2190 \u2192"));
    south.add(crossfader);

    JPanel autoRow = new JPanel();
    auto.setFocusable(false);
    auto.setToolTipText(Texts.keyed(Texts.tip("auto"), "D"));
    auto.addActionListener(e -> session.setAuto(auto.isSelected()));
    JSpinner seconds = new JSpinner(new SpinnerNumberModel((int) session.fadeSeconds(), 1, 60, 1));
    seconds.addChangeListener(e -> session.setFadeSeconds((Integer) seconds.getValue()));
    seconds.setToolTipText(Texts.tip("seconds"));
    ((JSpinner.DefaultEditor) seconds.getEditor())
        .getTextField()
        .setToolTipText(Texts.tip("seconds"));
    fade.setFocusable(false);
    fade.setToolTipText(Texts.keyed(Texts.tip("fade"), "F"));
    fade.addActionListener(e -> session.fadeNow());
    autoRow.add(auto);
    autoRow.add(seconds);
    autoRow.add(new JLabel(Texts.t("mixer.seconds")));
    autoRow.add(fade);
    south.add(autoRow);
    south.add(Box.createVerticalStrut(2));
    JSlider master = slider(mixer.master(), mixer::setMaster);
    master.setToolTipText(Texts.tip("master"));
    south.add(row(Texts.t("mixer.master"), master));
    headphones = slider(mixer.headphones(), mixer::setHeadphones);
    south.add(row(Texts.t("mixer.headphones"), headphones));
    Color muted = new Color(0x9a9a9a);
    headMix =
        new Fader(
            0,
            1,
            mixer.headMix(),
            mixer::setHeadMix,
            Texts.t("mixer.headMix.cue"),
            muted,
            Texts.t("mixer.headMix.speakers"),
            muted);
    setHeadphonesAvailable(true);
    south.add(Box.createVerticalStrut(6));
    south.add(new JLabel(Texts.t("mixer.headMix")));
    south.add(headMix);
    add(south, BorderLayout.SOUTH);
  }

  void toggleAuto() {
    auto.doClick();
  }

  void fadeNow() {
    fade.doClick();
  }

  /** Pousse le crossfader à la main, comme en le glissant. */
  void nudge(double delta) {
    session.manualCrossfader(Math.max(-1, Math.min(1, mixer.crossfader() + delta)));
    crossfader.setValue(mixer.crossfader());
  }

  /** Sans sortie « Casque » ni « Câble en Y », ces réglages n'ont aucun effet : on les grise. */
  void setHeadphonesAvailable(boolean available) {
    for (JComponent s : new JComponent[] {headphones, headMix}) s.setEnabled(available);
    String why = Texts.t("headphones.none");
    headphones.setToolTipText(
        available ? Texts.tip("headphones") : Texts.tipInfo("headphones", why));
    headMix.setToolTipText(available ? Texts.tip("headMix") : Texts.tipInfo("headMix", why));
  }

  private JSlider slider(double value, DoubleConsumer set) {
    JSlider s = new JSlider(0, 100, (int) Math.round(value * 100));
    s.addChangeListener(e -> set.accept(s.getValue() / 100.0));
    return s;
  }

  private JComponent volume(Deck deck, String name) {
    JSlider s = new JSlider(JSlider.VERTICAL, 0, 100, (int) Math.round(deck.volume() * 100));
    s.addChangeListener(e -> deck.setVolume(s.getValue() / 100.0));
    s.setToolTipText(Texts.tip("volume"));
    JPanel p = new JPanel(new BorderLayout());
    p.setPreferredSize(new Dimension(66, 100));
    p.add(s, BorderLayout.CENTER);
    p.add(new JLabel(name, JLabel.CENTER), BorderLayout.SOUTH);
    return p;
  }

  private JComponent row(String name, JSlider s) {
    JPanel p = new JPanel(new BorderLayout(6, 0));
    JLabel label = new JLabel(name);
    label.setPreferredSize(new Dimension(88, 20));
    p.add(label, BorderLayout.WEST);
    p.add(s, BorderLayout.CENTER);
    return p;
  }

  void refresh() {
    crossfader.setValue(mixer.crossfader());
    auto.setSelected(session.auto());
    meters.refresh();
  }
}

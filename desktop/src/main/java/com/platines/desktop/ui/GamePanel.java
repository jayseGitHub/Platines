package com.platines.desktop.ui;

import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.game.FourLanes;
import com.platines.core.game.Game;
import com.platines.core.game.Scene;
import com.platines.core.game.SongMap;
import com.platines.desktop.SqliteStore;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.MenuSelectionManager;

/**
 * « Quatre pistes » : un jeu de rythme qui suit la platine qu'on entend ({@link FourLanes}). Il ne
 * joue aucun son et ne commande pas les platines, hormis lecture et pause à la barre d'espace.
 */
final class GamePanel extends JPanel {
  private static final int[] KEYS = {KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_J, KeyEvent.VK_K};

  private final FourLanes lanes;
  private final Consumer<Side> playPause;
  private final Runnable close;
  private final Set<Integer> down = new HashSet<>();
  final Scene scene;
  final GameView view;

  private final JComboBox<String> level;
  private final JCheckBox auto = new JCheckBox(), backdrop = new JCheckBox();
  private final JSlider delay = new JSlider(-FourLanes.DELAY_MAX, FourLanes.DELAY_MAX, 0);
  private final JLabel delayValue = new JLabel();
  private final JButton apply = new JButton();

  GamePanel(
      Mixer mixer,
      Session session,
      SqliteStore store,
      FourLanes.Maps maps,
      Executor worker,
      Executor ui,
      ToDoubleFunction<Side> latency,
      Consumer<Side> playPause,
      Runnable close) {
    super(new BorderLayout());
    this.playPause = playPause;
    this.close = close;
    lanes = new FourLanes(mixer, session, store, maps, worker, ui, latency, words());
    scene = lanes.scene();
    view = new GameView(scene);
    add(view, BorderLayout.CENTER);

    level =
        new JComboBox<>(
            new String[] {
              Texts.t("game.level.easy"), Texts.t("game.level.normal"), Texts.t("game.level.hard")
            });
    level.setName("level");
    level.setSelectedIndex(scene.level.ordinal());
    level.addActionListener(
        e -> lanes.setLevel(SongMap.Difficulty.values()[level.getSelectedIndex()]));
    auto.setText(Texts.t("game.auto"));
    auto.setName("auto");
    auto.addActionListener(e -> lanes.setAuto(auto.isSelected()));
    backdrop.setText(Texts.t("game.backdrop"));
    backdrop.setName("backdrop");
    backdrop.setSelected(lanes.backdrop());
    backdrop.addActionListener(e -> lanes.setBackdrop(backdrop.isSelected()));
    delay.setName("latency");
    delay.setSnapToTicks(false);
    delay.setPreferredSize(new java.awt.Dimension(140, delay.getPreferredSize().height));
    delay.setValue(lanes.delay());
    delayValue.setText(delay.getValue() + " ms");
    delay.addChangeListener(
        e -> {
          delayValue.setText(delay.getValue() + " ms");
          lanes.setDelay(delay.getValue());
        });
    JButton reset = new JButton(Texts.t("game.reset"));
    reset.setName("reset");
    reset.addActionListener(e -> lanes.endRun());
    apply.setName("apply");
    apply.setVisible(false);
    apply.addActionListener(
        e -> {
          lanes.takeSuggestion();
          delay.setValue(lanes.delay());
          apply.setVisible(false);
        });

    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    JLabel delayLabel = new JLabel(Texts.t("game.latency"));
    delayLabel.setToolTipText(Texts.t("game.latency.tip"));
    delay.setToolTipText(Texts.t("game.latency.tip"));
    for (var c : List.of(level, auto, backdrop, delayLabel, delay, delayValue, reset)) {
      // Les touches restent au jeu.
      c.setFocusable(false);
      bar.add(c);
    }
    add(bar, BorderLayout.SOUTH);
    // Posé sur la scène : en prenant sa place à côté, il la faisait trembler en allant et venant.
    apply.setFocusable(false);
    view.add(apply);
    setFocusable(true);
  }

  private static FourLanes.Words words() {
    return new FourLanes.Words() {
      @Override
      public String verdict(Game.Verdict verdict) {
        return Texts.t(
            switch (verdict) {
              case PERFECT -> "game.perfect";
              case GOOD -> "game.good";
              case MISS -> "game.miss";
            });
      }

      @Override
      public String banner(String title, int points, boolean record) {
        return Texts.t(record ? "game.banner.record" : "game.banner", title, points);
      }
    };
  }

  /** Une image : suit la platine, fait avancer la partie et redessine. */
  void tick() {
    lanes.setAuto(auto.isSelected());
    lanes.tick();
    boolean drifting = lanes.offersDelay();
    if (drifting) {
      String text = Texts.t("game.apply", lanes.suggestedDelay());
      if (!text.equals(apply.getText()) || !apply.isVisible()) {
        apply.setText(text);
        view.revalidate();
      }
    }
    if (apply.isVisible() != drifting) apply.setVisible(drifting);
    view.repaint();
  }

  /** Termine la manche : on ferme. */
  void endRun() {
    lanes.endRun();
  }

  /** On vient de corriger les paroles. */
  void lyricsChanged() {
    lanes.lyricsChanged();
  }

  /** Les paroles ont pu être transcrites depuis le chargement du morceau. */
  void reloadLyrics() {
    lanes.reloadLyrics();
  }

  /**
   * Une frappe ou un relâchement ; {@code age} : secondes écoulées depuis la touche. Vrai si la
   * touche est au jeu.
   */
  boolean key(KeyEvent e, double age) {
    if (e.isControlDown() || e.isAltDown() || e.isMetaDown() || e.isAltGraphDown()) return false;
    if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) return false;
    int code = e.getKeyCode();
    int lane = -1;
    for (int i = 0; i < KEYS.length; i++) if (KEYS[i] == code) lane = i;
    if (e.getID() == KeyEvent.KEY_TYPED) return true;
    if (lane < 0 && code != KeyEvent.VK_SPACE && code != KeyEvent.VK_ESCAPE) return false;
    if (e.getID() == KeyEvent.KEY_RELEASED) {
      down.remove(code);
      if (lane >= 0) lanes.release(lane, age);
      return true;
    }
    if (!down.add(code)) return true; // La répétition d'une touche gardée enfoncée.
    if (code == KeyEvent.VK_ESCAPE) close.run();
    else if (code == KeyEvent.VK_SPACE) playPause.accept(lanes.follow());
    else lanes.press(lane, age);
    return true;
  }

  /** La fenêtre n'a plus le clavier : rien ne reste enfoncé. */
  void release() {
    down.clear();
    lanes.releaseAll();
  }
}

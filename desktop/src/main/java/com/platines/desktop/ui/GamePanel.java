package com.platines.desktop.ui;

import com.platines.core.Announce;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.game.FourLanes;
import com.platines.core.game.Game;
import com.platines.core.game.Scene;
import com.platines.core.game.SongMap;
import com.platines.desktop.SqliteStore;
import java.awt.BorderLayout;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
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
 * Jusqu'à trois joueurs partagent le clavier, chacun avec ses quatre touches.
 */
final class GamePanel extends JPanel {
  private static final int[] SOLO = {KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_J, KeyEvent.VK_K};
  private static final int[] ARROWS = {
    KeyEvent.VK_LEFT, KeyEvent.VK_DOWN, KeyEvent.VK_UP, KeyEvent.VK_RIGHT
  };
  // À plusieurs : la main gauche, le milieu et les flèches, selon la disposition du clavier.
  private static final int[][] AZERTY = {
    {KeyEvent.VK_Q, KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_F},
    {KeyEvent.VK_J, KeyEvent.VK_K, KeyEvent.VK_L, KeyEvent.VK_M},
    ARROWS
  };
  private static final int[][] QWERTY = {
    {KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_F},
    {KeyEvent.VK_H, KeyEvent.VK_J, KeyEvent.VK_K, KeyEvent.VK_L},
    ARROWS
  };

  private final SqliteStore store;
  private final FourLanes lanes;
  private final Consumer<Side> playPause;
  private final Runnable close;
  private final Set<Integer> down = new HashSet<>();
  final Scene scene;
  final GameView view;

  // Les touches de chaque joueur, et pendant leur choix celles déjà tapées (null hors choix).
  private int[][] keys;
  private int[] picked;
  private int count;

  private final List<JComboBox<String>> levels = new ArrayList<>();
  private final List<JLabel> names = new ArrayList<>();
  private final JComboBox<String> players = new JComboBox<>(new String[] {"1", "2", "3"});
  private final JCheckBox auto = new JCheckBox(), backdrop = new JCheckBox();
  private final JSlider delay = new JSlider(-FourLanes.DELAY_MAX, FourLanes.DELAY_MAX, 0);
  private final JLabel delayValue = new JLabel();
  private final JButton apply = new JButton();
  private final JButton screen = new JButton();
  private final JPanel bar = new JPanel();
  private Runnable changeScreen = () -> {};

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
    this.store = store;
    this.playPause = playPause;
    this.close = close;
    lanes = new FourLanes(mixer, session, store, maps, worker, ui, latency, words());
    String saved = store.setting("gamePlayers", "1");
    lanes.setPlayers(saved.equals("3") ? 3 : saved.equals("2") ? 2 : 1);
    scene = lanes.scene();
    view = new GameView(scene);
    add(view, BorderLayout.CENTER);

    JPanel first = new JPanel(new WrapLayout());
    JPanel second = new JPanel(new WrapLayout());
    players.setName("players");
    players.setSelectedIndex(lanes.players() - 1);
    players.addActionListener(e -> setPlayers(players.getSelectedIndex() + 1));
    JButton choose = new JButton(Texts.t("game.keys"));
    choose.setName("keys");
    choose.addActionListener(e -> chooseKeys());
    addTo(first, new JLabel(Texts.t("game.players")), players, choose);
    for (int p = 0; p < FourLanes.PLAYERS_MAX; p++) {
      int player = p;
      JComboBox<String> level =
          new JComboBox<>(
              new String[] {
                Texts.t("game.level.easy"), Texts.t("game.level.normal"), Texts.t("game.level.hard")
              });
      level.setName(p == 0 ? "level" : "level" + (p + 1));
      if (p < lanes.players()) level.setSelectedIndex(lanes.scene(p).level.ordinal());
      level.addActionListener(
          e -> lanes.setLevel(player, SongMap.Difficulty.values()[level.getSelectedIndex()]));
      levels.add(level);
      names.add(new JLabel(Texts.t("game.player", p + 1)));
      addTo(first, names.get(p), level);
    }
    screen.setName("screen");
    screen.addActionListener(e -> changeScreen.run());
    addTo(first, screen);
    showFullScreen(true);
    JButton leave = new JButton(Texts.t("game.close"));
    leave.setName("close");
    leave.addActionListener(e -> close.run());
    addTo(first, leave);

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
    JLabel delayLabel = new JLabel(Texts.t("game.latency"));
    delayLabel.setToolTipText(Texts.t("game.latency.tip"));
    delay.setToolTipText(Texts.t("game.latency.tip"));
    addTo(second, auto, backdrop, delayLabel, delay, delayValue, reset);

    bar.setLayout(new javax.swing.BoxLayout(bar, javax.swing.BoxLayout.Y_AXIS));
    // La hauteur des lignes dépend de la largeur : à refaire quand elle change.
    bar.addComponentListener(
        new java.awt.event.ComponentAdapter() {
          @Override
          public void componentResized(java.awt.event.ComponentEvent e) {
            bar.revalidate();
          }
        });
    bar.add(first);
    bar.add(second);
    add(bar, BorderLayout.SOUTH);
    // Posé sur la scène : en prenant sa place à côté, il la faisait trembler en allant et venant.
    apply.setFocusable(false);
    view.add(apply);
    setFocusable(true);
    showPlayers();
  }

  // Les touches restent au jeu : rien dans les barres ne prend le clavier.
  private static void addTo(JPanel row, javax.swing.JComponent... parts) {
    for (javax.swing.JComponent c : parts) {
      c.setFocusable(false);
      row.add(c);
    }
  }

  private void setPlayers(int wanted) {
    picked = null;
    release();
    lanes.setPlayers(wanted);
    store.setSetting("gamePlayers", Integer.toString(lanes.players()));
    for (int p = 0; p < lanes.players(); p++)
      levels.get(p).setSelectedIndex(lanes.scene(p).level.ordinal());
    showPlayers();
  }

  private void showPlayers() {
    keys = loadKeys();
    int n = lanes.players();
    for (int p = 0; p < FourLanes.PLAYERS_MAX; p++) {
      levels.get(p).setVisible(p < n);
      names.get(p).setVisible(p < n && n > 1);
    }
    List<Scene> scenes = new ArrayList<>();
    List<String[]> labels = new ArrayList<>();
    for (int p = 0; p < n; p++) {
      scenes.add(lanes.scene(p));
      labels.add(
          java.util.Arrays.stream(keys[p]).mapToObj(GamePanel::label).toArray(String[]::new));
    }
    view.setPlayers(scenes, labels);
    revalidate();
  }

  // Seul, on garde D F J K (ou les touches choisies pour jouer seul).
  private String setting(int player) {
    return lanes.players() == 1 ? "gameKeys.solo" : "gameKeys." + (player + 1);
  }

  private int[][] loadKeys() {
    int n = lanes.players();
    int[][] usual = azerty() ? AZERTY : QWERTY;
    int[][] loaded = new int[n][];
    for (int p = 0; p < n; p++) {
      int[] fallback = n == 1 ? SOLO : usual[p];
      loaded[p] = parse(store.setting(setting(p), ""), fallback);
    }
    // Deux fois la même touche (réglage abîmé) : on revient aux touches habituelles.
    long distinct =
        java.util.Arrays.stream(loaded).flatMapToInt(java.util.Arrays::stream).distinct().count();
    if (distinct != 4L * n) for (int p = 0; p < n; p++) loaded[p] = n == 1 ? SOLO : usual[p];
    return loaded;
  }

  private static int[] parse(String saved, int[] fallback) {
    try {
      int[] read = java.util.Arrays.stream(saved.split(",")).mapToInt(Integer::parseInt).toArray();
      return read.length == 4 ? read : fallback;
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private static boolean azerty() {
    java.awt.im.InputContext context = java.awt.im.InputContext.getInstance();
    java.util.Locale layout = context == null ? null : context.getLocale();
    if (layout == null) layout = java.util.Locale.getDefault();
    return layout.getCountry().equals("FR") || layout.getCountry().equals("BE");
  }

  /** Ce qui est écrit sous une cible. */
  static String label(int code) {
    // Les touches sans code propre (ù, é…) en portent un bâti sur leur caractère.
    if (code > 0x01000000) return Character.toString(code - 0x01000000).toUpperCase();
    if (code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9)
      return Integer.toString(code - KeyEvent.VK_NUMPAD0);
    return switch (code) {
      case KeyEvent.VK_LEFT -> "←";
      case KeyEvent.VK_DOWN -> "↓";
      case KeyEvent.VK_UP -> "↑";
      case KeyEvent.VK_RIGHT -> "→";
      case KeyEvent.VK_SEMICOLON -> ";";
      case KeyEvent.VK_COMMA -> ",";
      case KeyEvent.VK_PERIOD -> ".";
      case KeyEvent.VK_SLASH -> "/";
      case KeyEvent.VK_COLON -> ":";
      case KeyEvent.VK_DOLLAR -> "$";
      case KeyEvent.VK_EXCLAMATION_MARK -> "!";
      case KeyEvent.VK_MINUS -> "-";
      case KeyEvent.VK_EQUALS -> "=";
      default -> KeyEvent.getKeyText(code);
    };
  }

  /** Demande les touches l'une après l'autre ; un second appui sur le bouton renonce. */
  private void chooseKeys() {
    release();
    picked = picked == null ? new int[4 * lanes.players()] : null;
    count = 0;
  }

  private void pick(int code) {
    if (code == KeyEvent.VK_ESCAPE) {
      picked = null;
      return;
    }
    switch (code) {
      case KeyEvent.VK_UNDEFINED,
          KeyEvent.VK_SPACE,
          KeyEvent.VK_F11,
          KeyEvent.VK_SHIFT,
          KeyEvent.VK_CONTROL,
          KeyEvent.VK_ALT,
          KeyEvent.VK_ALT_GRAPH,
          KeyEvent.VK_META,
          KeyEvent.VK_WINDOWS,
          KeyEvent.VK_CONTEXT_MENU,
          KeyEvent.VK_CAPS_LOCK,
          KeyEvent.VK_TAB -> {
        return;
      }
      default -> {}
    }
    for (int i = 0; i < count; i++) if (picked[i] == code) return;
    picked[count++] = code;
    if (count < picked.length) return;
    for (int p = 0; p < lanes.players(); p++) {
      int from = 4 * p;
      store.setSetting(
          setting(p),
          java.util.Arrays.stream(picked, from, from + 4)
              .mapToObj(Integer::toString)
              .collect(java.util.stream.Collectors.joining(",")));
    }
    picked = null;
    showPlayers();
  }

  /** 4 × joueur + piste, ou -1. */
  private int slot(int code) {
    for (int p = 0; p < keys.length; p++)
      for (int lane = 0; lane < 4; lane++) if (keys[p][lane] == code) return 4 * p + lane;
    return -1;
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
    view.prompt = picked == null ? "" : Texts.t("game.keys.prompt", count / 4 + 1, count % 4 + 1);
    view.repaint();
  }

  /** Ce que fait le bouton (et F11) : la fenêtre change de cadre. */
  void onScreenButton(Runnable change) {
    changeScreen = change;
  }

  /** Le bouton propose l'autre état. */
  void showFullScreen(boolean full) {
    screen.setText(Texts.t(full ? "game.window" : "game.fullscreen"));
  }

  /** La scène d'un joueur, le premier étant 0. */
  Scene sceneOf(int player) {
    return lanes.scene(player);
  }

  /** Le morceau à annoncer en grand dans le jeu, ou null. */
  void announce(Announce.Card card) {
    view.announce(card);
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
    int code = e.getKeyCode() != KeyEvent.VK_UNDEFINED ? e.getKeyCode() : e.getExtendedKeyCode();
    // Un relâchement compte même si Ctrl est enfoncé : sinon la touche resterait « morte ».
    if (e.getID() == KeyEvent.KEY_RELEASED) {
      boolean mine = down.remove(code);
      // Au relâchement : une touche gardée enfoncée se répète, la fenêtre clignoterait.
      if (code == KeyEvent.VK_F11) {
        changeScreen.run();
        return true;
      }
      int slot = slot(code);
      if (slot >= 0) lanes.release(slot / 4, slot % 4, age);
      return mine || slot >= 0;
    }
    if (e.isControlDown() || e.isAltDown() || e.isMetaDown() || e.isAltGraphDown()) return false;
    if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) return false;
    if (e.getID() == KeyEvent.KEY_TYPED) return true;
    if (picked != null) {
      down.add(code);
      pick(code);
      return true;
    }
    if (code == KeyEvent.VK_F11) return true;
    int slot = slot(code);
    if (slot < 0 && code != KeyEvent.VK_SPACE && code != KeyEvent.VK_ESCAPE) return false;
    if (!down.add(code)) return true; // La répétition d'une touche gardée enfoncée.
    if (code == KeyEvent.VK_ESCAPE) close.run();
    else if (code == KeyEvent.VK_SPACE) playPause.accept(lanes.follow());
    else lanes.press(slot / 4, slot % 4, age);
    return true;
  }

  /** La fenêtre n'a plus le clavier : rien ne reste enfoncé. */
  void release() {
    down.clear();
    lanes.releaseAll();
  }
}

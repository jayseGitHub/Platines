package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.game.Game;
import com.platines.core.game.GameClock;
import com.platines.core.game.Score;
import com.platines.core.game.SongMap;
import com.platines.desktop.SqliteStore;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * « Quatre pistes » : un jeu de rythme qui suit la platine qu'on entend. Il ne joue aucun son et ne
 * commande pas les platines, hormis lecture et pause à la barre d'espace.
 */
final class GamePanel extends JPanel {
  /** Trouve les notes d'un morceau ; long, appelé hors de l'interface. */
  interface Maps {
    SongMap compute(Track t) throws Exception;
  }

  private static final int KEPT = 6;
  // Après un saut pendant la lecture, les notes déjà trop proches ne sont pas proposées.
  private static final double LEAD = 0.6;
  private static final int[] KEYS = {KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_J, KeyEvent.VK_K};
  private static final SongMap NOTHING =
      new SongMap(0, new double[0], List.of(), new float[4][0], 1);

  private final Mixer mixer;
  private final Session session;
  private final SqliteStore store;
  private final Maps maps;
  private final Executor worker, ui;
  private final ToDoubleFunction<Side> latency;
  private final Consumer<Side> playPause;
  private final Runnable close;

  private final Map<Long, SongMap> known =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, SongMap> eldest) {
          return size() > KEPT;
        }
      };
  private final Set<Long> pending = new HashSet<>();
  private final Set<Integer> down = new HashSet<>();
  private final GameClock clock = new GameClock();
  private final Score score = new Score();
  final GameView.Scene scene = new GameView.Scene();
  final GameView view = new GameView(scene);
  private Side followed;
  // La manche en cours : un morceau à un niveau. -1 : aucune.
  private long runTrack = -1;
  private SongMap.Difficulty runLevel;
  private String runName = "";
  // Le jeu a frappé à la place de la personne : la manche ne compte pas.
  private boolean assisted;

  private final JComboBox<String> level;
  private final JCheckBox auto = new JCheckBox(), backdrop = new JCheckBox();
  private final JSlider delay = new JSlider(-250, 250, 0);
  private final JLabel delayValue = new JLabel();
  private final JButton apply = new JButton();

  GamePanel(
      Mixer mixer,
      Session session,
      SqliteStore store,
      Maps maps,
      Executor worker,
      Executor ui,
      ToDoubleFunction<Side> latency,
      Consumer<Side> playPause,
      Runnable close) {
    super(new BorderLayout());
    this.mixer = mixer;
    this.session = session;
    this.store = store;
    this.maps = maps;
    this.worker = worker;
    this.ui = ui;
    this.latency = latency;
    this.playPause = playPause;
    this.close = close;
    scene.score = score;
    add(view, BorderLayout.CENTER);

    level =
        new JComboBox<>(
            new String[] {
              Texts.t("game.level.easy"), Texts.t("game.level.normal"), Texts.t("game.level.hard")
            });
    level.setName("level");
    level.setSelectedIndex(Math.clamp(number("gameLevel", 1), 0, 2));
    scene.level = SongMap.Difficulty.values()[level.getSelectedIndex()];
    level.addActionListener(
        e -> {
          store.setSetting("gameLevel", String.valueOf(level.getSelectedIndex()));
          scene.level = SongMap.Difficulty.values()[level.getSelectedIndex()];
          scene.game = null;
        });
    auto.setText(Texts.t("game.auto"));
    auto.setName("auto");
    auto.addActionListener(e -> endRun());
    backdrop.setText(Texts.t("game.backdrop"));
    backdrop.setName("backdrop");
    backdrop.setSelected(!store.setting("gameBackdrop", "true").equals("false"));
    backdrop.addActionListener(
        e -> store.setSetting("gameBackdrop", String.valueOf(backdrop.isSelected())));
    delay.setName("latency");
    delay.setSnapToTicks(false);
    delay.setPreferredSize(new java.awt.Dimension(140, delay.getPreferredSize().height));
    delay.setValue(Math.clamp(number("gameLatency", 0), -250, 250));
    delayValue.setText(delay.getValue() + " ms");
    delay.addChangeListener(
        e -> {
          delayValue.setText(delay.getValue() + " ms");
          store.setSetting("gameLatency", String.valueOf(delay.getValue()));
        });
    JButton reset = new JButton(Texts.t("game.reset"));
    reset.setName("reset");
    reset.addActionListener(e -> endRun());
    apply.setName("apply");
    apply.setVisible(false);
    apply.addActionListener(
        e -> {
          delay.setValue(suggested());
          score.forgetDrift();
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

  private int number(String key, int fallback) {
    try {
      return Integer.parseInt(store.setting(key, String.valueOf(fallback)));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private int suggested() {
    int wanted = delay.getValue() + (int) Math.round(score.drift() * 200) * 5;
    return Math.clamp(wanted, delay.getMinimum(), delay.getMaximum());
  }

  private double late() {
    return delay.getValue() / 1000.0;
  }

  /** Une image : suit la platine, fait avancer la partie et redessine. */
  void tick() {
    long now = System.nanoTime();
    Side side = follow();
    Track t = mixer.deck(side).track();
    // Les notes des deux platines et de la suite des files sont prêtes à l'avance.
    request(t);
    request(mixer.deck(side.other()).track());
    for (Side s : Side.values()) {
      List<Track> queue = session.queue(s);
      if (!queue.isEmpty()) request(queue.get(0));
    }
    if (!same(t, scene.track)) {
      endRun();
      score.restart();
      scene.record = 0;
      scene.track = t;
      scene.game = null;
      scene.lyrics = t == null ? null : store.lyrics(t.id());
      scene.verdict = "";
      clock.restart();
    }
    scene.now = now;
    scene.auto = auto.isSelected();
    scene.backdrop = backdrop.isSelected();
    scene.map = t == null ? null : known.get(t.id());
    if (t == null) {
      scene.game = null;
      scene.playing = false;
      scene.time = 0;
    } else {
      Deck deck = mixer.deck(side);
      if (scene.playing && !deck.playing()) persist();
      scene.playing = deck.playing();
      double before = scene.time;
      boolean jumped =
          clock.update(deck.position() - latency.applyAsDouble(side), scene.playing, now);
      scene.time = clock.time();
      // Revenu en arrière : sinon on engrangerait deux fois les mêmes notes.
      if (jumped && runTrack == t.id() && scene.time < before - 0.5) {
        endRun();
        scene.game = null;
      }
      if (scene.map != null && (runTrack != t.id() || runLevel != scene.level)) startRun(t);
      if (auto.isSelected()) assisted = true;
      if (scene.map != null && (scene.game == null || jumped)) {
        if (scene.game == null) scene.game = new Game(scene.map.notes(scene.level), score);
        scene.game.jump(scene.time + (scene.playing ? LEAD : 0));
      }
      if (scene.game != null && scene.playing) advance(now);
    }
    // Une fois proposé, il reste tant que l'écart n'est pas nettement revenu : pas de clignotement.
    double off = Math.abs(score.drift());
    boolean drifting = off > (apply.isVisible() ? 0.02 : 0.03) && suggested() != delay.getValue();
    if (drifting) {
      String text = Texts.t("game.apply", suggested());
      if (!text.equals(apply.getText()) || !apply.isVisible()) {
        apply.setText(text);
        view.revalidate();
      }
    }
    if (apply.isVisible() != drifting) apply.setVisible(drifting);
    view.repaint();
  }

  private void startRun(Track t) {
    endRun();
    score.restart();
    runTrack = t.id();
    runLevel = scene.level;
    runName = t.title();
    assisted = auto.isSelected();
    scene.record = store.record(runTrack, runLevel.ordinal());
  }

  /** Garde le score de la manche en cours s'il dépasse le record. */
  private void persist() {
    if (runTrack >= 0 && !assisted && score.points() > 0)
      store.saveRecord(runTrack, runLevel.ordinal(), score.points(), score.best());
  }

  /** Termine la manche : on change de morceau, de niveau, ou on ferme. */
  void endRun() {
    if (runTrack < 0) return;
    persist();
    if (score.points() > 0) {
      boolean beaten = !assisted && scene.record > 0 && score.points() > scene.record;
      scene.banner =
          Texts.t(beaten ? "game.banner.record" : "game.banner", runName, score.points());
      scene.bannerAt = System.nanoTime();
    }
    runTrack = -1;
  }

  private void advance(long now) {
    Game game = scene.game;
    int from = game.next();
    Game.Verdict verdict = game.advance(scene.time, late(), scene.auto);
    if (verdict != null) say(verdict, now);
    for (int i = from; i < game.next(); i++)
      if (game.verdict(i) == Game.Verdict.PERFECT && scene.auto)
        scene.flashes[game.notes().get(i).lane()] = now;
  }

  private void say(Game.Verdict verdict, long now) {
    scene.verdict =
        Texts.t(
            switch (verdict) {
              case PERFECT -> "game.perfect";
              case GOOD -> "game.good";
              case MISS -> "game.miss";
            });
    scene.verdictAt = now;
  }

  private static boolean same(Track a, Track b) {
    return a == null ? b == null : b != null && a.id() == b.id();
  }

  /** La platine qu'on entend ; on ne change pas pour un rien au milieu d'un fondu. */
  private Side follow() {
    Side wanted = session.currentSide();
    if (followed != null && wanted != followed) {
      boolean both = mixer.deck(followed).playing() && mixer.deck(wanted).playing();
      if (both && gain(wanted) <= gain(followed) * 1.15) return followed;
    }
    followed = wanted;
    return followed;
  }

  private double gain(Side side) {
    return mixer.deck(side).volume() * Mixer.fadeGain(mixer.crossfader(), side);
  }

  private void request(Track t) {
    if (t == null || known.containsKey(t.id()) || !pending.add(t.id())) return;
    worker.execute(
        () -> {
          SongMap map;
          try {
            map = maps.compute(t);
          } catch (Exception e) {
            map = NOTHING; // Fichier illisible : pas de notes.
          }
          SongMap found = map;
          ui.execute(
              () -> {
                pending.remove(t.id());
                known.put(t.id(), found);
              });
        });
  }

  /** On vient de corriger les paroles. */
  void lyricsChanged() {
    if (scene.track != null) scene.lyrics = store.lyrics(scene.track.id());
  }

  /** Les paroles ont pu être transcrites depuis le chargement du morceau. */
  void reloadLyrics() {
    if (scene.lyrics == null) lyricsChanged();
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
      if (lane >= 0) let(lane, age);
      return true;
    }
    if (!down.add(code)) return true; // La répétition d'une touche gardée enfoncée.
    if (code == KeyEvent.VK_ESCAPE) close.run();
    else if (code == KeyEvent.VK_SPACE) playPause.accept(follow());
    else {
      scene.held[lane] = true;
      press(lane, age);
    }
    return true;
  }

  private void press(int lane, double age) {
    Game game = scene.game;
    if (game == null || !scene.playing || scene.auto) return;
    long now = System.nanoTime();
    Game.Verdict verdict = game.press(lane, clock.at(now) - age - late());
    if (verdict == null) return;
    say(verdict, now);
    scene.flashes[lane] = now;
  }

  private void let(int lane, double age) {
    scene.held[lane] = false;
    if (scene.game != null && !scene.auto)
      scene.game.release(lane, clock.at(System.nanoTime()) - age - late());
  }

  /** La fenêtre n'a plus le clavier : rien ne reste enfoncé. */
  void release() {
    down.clear();
    for (int lane = 0; lane < KEYS.length; lane++) if (scene.held[lane]) let(lane, 0);
  }
}

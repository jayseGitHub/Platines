package com.platines.desktop.ui;

import com.platines.core.Deck;
import com.platines.core.Follower;
import com.platines.core.Mixer;
import com.platines.core.Playhead;
import com.platines.core.Progress;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import com.platines.desktop.StemMix;
import java.awt.GraphicsDevice;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import javax.swing.SwingUtilities;

/**
 * « Vue par pistes » : les lignes du morceau qu'on entend. {@code 1} à {@code 4} coupent ou
 * remettent une ligne, {@code Espace} met en pause, {@code F11} passe en fenêtre, {@code Échap}
 * ferme.
 */
final class StemsWindow extends StageWindow {
  // Les ondes de quelques morceaux : les deux platines et de quoi revenir en arrière.
  private static final int KEPT = 4;
  // Les touches du haut : avec ou sans majuscule, sur un clavier français ou anglais.
  private static final int[][] KEYS = {
    {KeyEvent.VK_1, KeyEvent.VK_NUMPAD1, KeyEvent.VK_AMPERSAND},
    {KeyEvent.VK_2, KeyEvent.VK_NUMPAD2, KeyEvent.getExtendedKeyCodeForChar('é')},
    {KeyEvent.VK_3, KeyEvent.VK_NUMPAD3, KeyEvent.VK_QUOTEDBL},
    {KeyEvent.VK_4, KeyEvent.VK_NUMPAD4, KeyEvent.VK_QUOTE}
  };

  /** Calcule les ondes des lignes d'un morceau prêt ; long. */
  interface Waves extends Function<Track, byte[][]> {}

  final StemsView view;
  private final Mixer mixer;
  private final Follower follower;
  private final StemMix mix;
  private final Waves compute;
  private final Executor worker;
  private final ToDoubleFunction<Side> latency;
  private final Consumer<Side> playPause;
  private final Playhead playhead = new Playhead();
  private final Set<Integer> down = new HashSet<>();
  private final Map<Long, byte[][]> waves =
      new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, byte[][]> eldest) {
          return size() > KEPT;
        }
      };
  private final Set<Long> computing = new HashSet<>();
  private final Set<Long> asked = new HashSet<>();
  private String separating = "";
  private int percent = -1;

  StemsWindow(
      SqliteStore store,
      GraphicsDevice home,
      Mixer mixer,
      Session session,
      StemMix mix,
      Waves compute,
      Executor worker,
      ToDoubleFunction<Side> latency,
      Consumer<Side> playPause,
      Consumer<Track> separate,
      Consumer<StemsWindow> closed) {
    super(Texts.t("lanes.title"), store, home, "stems");
    this.mixer = mixer;
    this.follower = new Follower(mixer, session);
    this.mix = mix;
    this.compute = compute;
    this.worker = worker;
    this.latency = latency;
    this.playPause = playPause;
    view =
        new StemsView(
            mix,
            () -> {
              Track t = mixer.deck(follower.side()).track();
              if (t == null) return;
              asked.add(t.id());
              separate.accept(t);
            });
    view.setFocusable(true);
    start(view, () -> closed.accept(this));
  }

  /** Où en est la séparation, pour le dire si c'est le morceau qu'on regarde. */
  void progress(Progress progress) {
    if (progress instanceof Progress.Separating p) {
      separating = p.title();
      percent = (int) (p.fraction() * 100);
    } else if (progress instanceof Progress.SeparationDone
        || progress instanceof Progress.SeparationStopped
        || progress instanceof Progress.Failed) {
      separating = "";
      asked.clear();
    }
  }

  @Override
  void frame() {
    Side side = follower.side();
    Deck deck = mixer.deck(side);
    Track t = deck.track();
    view.track(t);
    if (t == null) {
      view.waiting(" ", false);
    } else if (!mix.isReady(t.id())) {
      boolean running = t.title().equals(separating);
      boolean pending = asked.contains(t.id());
      view.waiting(
          running
              ? Texts.t("lanes.separating", percent)
              : Texts.t(pending ? "lanes.waiting" : "lanes.notReady"),
          !running && !pending);
    } else {
      asked.remove(t.id());
      double head = playhead.at(deck.position(), deck.playing(), System.nanoTime());
      if (deck.playing()) head -= latency.applyAsDouble(side);
      view.rows(wavesOf(t), head, t.duration());
      // Celles de l'autre platine aussi : un fondu les montrera sans attendre.
      Track other = mixer.deck(side.other()).track();
      if (other != null && mix.isReady(other.id())) wavesOf(other);
    }
  }

  private byte[][] wavesOf(Track t) {
    byte[][] known = waves.get(t.id());
    if (known == null && computing.add(t.id()))
      worker.execute(
          () -> {
            byte[][] found = compute.apply(t);
            SwingUtilities.invokeLater(
                () -> {
                  computing.remove(t.id());
                  if (found != null) waves.put(t.id(), found);
                });
          });
    return known;
  }

  @Override
  boolean key(KeyEvent e, double age) {
    int code = e.getKeyCode(), lane = -1;
    for (int i = 0; i < KEYS.length; i++)
      for (int key : KEYS[i]) if (code == key) lane = StemsView.ORDER[i];
    if (lane < 0
        && code != KeyEvent.VK_ESCAPE
        && code != KeyEvent.VK_SPACE
        && code != KeyEvent.VK_F11) return false;
    if (e.getID() == KeyEvent.KEY_RELEASED) {
      down.remove(code);
      // Au relâchement : une touche gardée enfoncée se répète, la fenêtre clignoterait.
      if (code == KeyEvent.VK_F11) setFullScreen(!isUndecorated());
    } else if (e.getID() == KeyEvent.KEY_PRESSED && code != KeyEvent.VK_F11 && down.add(code)) {
      if (lane >= 0) {
        mix.toggle(lane);
        view.refresh();
      } else if (code == KeyEvent.VK_ESCAPE) dispose();
      else playPause.accept(follower.side());
    }
    return true;
  }

  @Override
  void release() {
    down.clear();
  }
}

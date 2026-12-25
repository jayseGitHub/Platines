package com.platines.core.game;

import com.platines.core.Deck;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.ToDoubleFunction;

/**
 * « Quatre pistes » sans écran : suit la platine qu'on entend, prépare les notes, juge les frappes
 * et garde les records. Il ne joue aucun son. Toutes les méthodes sont appelées depuis le même fil.
 */
public final class FourLanes {
  /** Trouve les notes d'un morceau ; long, appelé hors de l'interface. */
  public interface Maps {
    SongMap compute(Track t) throws Exception;
  }

  /** Les notes gardées dans la base, ou null s'il n'y en a pas de valables. */
  public static SongMap saved(Store store, Track t) {
    try {
      return SongMap.decode(store.songMap(t.id(), t.bpm()));
    } catch (RuntimeException e) {
      return null; // Base indisponible : on recalculera.
    }
  }

  /** Garde les notes d'un morceau lu en entier ; un échec ne les fait pas perdre. */
  public static void keep(Store store, Track t, SongMap map) {
    try {
      store.saveSongMap(t.id(), t.bpm(), map.encode());
    } catch (RuntimeException e) {
      // Base indisponible : elles restent en mémoire.
    }
  }

  /** Les phrases que le jeu affiche, dans la langue de l'interface. */
  public interface Words {
    String verdict(Game.Verdict verdict);

    String banner(String title, int points, boolean record);
  }

  /** Le plus grand réglage de latence, dans un sens ou dans l'autre, en millisecondes. */
  public static final int DELAY_MAX = 250;

  private static final int KEPT = 6;
  // Après un saut pendant la lecture, les notes déjà trop proches ne sont pas proposées.
  private static final double LEAD = 0.6;
  private static final SongMap NOTHING =
      new SongMap(0, new double[0], List.of(), new float[4][0], 1);

  private final Mixer mixer;
  private final Session session;
  private final Store store;
  private final Maps maps;
  private final Executor worker, ui;
  private final ToDoubleFunction<Side> latency;
  private final Words words;

  private final Map<Long, SongMap> known =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, SongMap> eldest) {
          return size() > KEPT;
        }
      };
  private final Set<Long> pending = new HashSet<>();
  private final GameClock clock = new GameClock();
  private final Score score = new Score();
  private final Scene scene = new Scene();
  private Side followed;
  // La manche en cours : un morceau à un niveau. -1 : aucune.
  private long runTrack = -1;
  private SongMap.Difficulty runLevel;
  private String runName = "";
  // Le jeu a frappé à la place de la personne : la manche ne compte pas.
  private boolean assisted;
  private boolean auto, backdrop, offered;
  private int delay;

  public FourLanes(
      Mixer mixer,
      Session session,
      Store store,
      Maps maps,
      Executor worker,
      Executor ui,
      ToDoubleFunction<Side> latency,
      Words words) {
    this.mixer = mixer;
    this.session = session;
    this.store = store;
    this.maps = maps;
    this.worker = worker;
    this.ui = ui;
    this.latency = latency;
    this.words = words;
    scene.score = score;
    scene.level = SongMap.Difficulty.values()[Math.max(0, Math.min(2, number("gameLevel", 1)))];
    backdrop = !store.setting("gameBackdrop", "true").equals("false");
    delay = Math.max(-DELAY_MAX, Math.min(DELAY_MAX, number("gameLatency", 0)));
  }

  private int number(String key, int fallback) {
    try {
      return Integer.parseInt(store.setting(key, String.valueOf(fallback)));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  public Scene scene() {
    return scene;
  }

  public void setLevel(SongMap.Difficulty level) {
    store.setSetting("gameLevel", String.valueOf(level.ordinal()));
    scene.level = level;
    scene.game = null;
  }

  public boolean auto() {
    return auto;
  }

  /** Le jeu frappe tout seul ; la manche en cours s'arrête au changement. */
  public void setAuto(boolean on) {
    if (on == auto) return;
    endRun();
    auto = on;
  }

  public boolean backdrop() {
    return backdrop;
  }

  public void setBackdrop(boolean on) {
    backdrop = on;
    store.setSetting("gameBackdrop", String.valueOf(on));
  }

  public int delay() {
    return delay;
  }

  public void setDelay(int millis) {
    delay = Math.max(-DELAY_MAX, Math.min(DELAY_MAX, millis));
    store.setSetting("gameLatency", String.valueOf(delay));
  }

  /** Les frappes sont régulièrement décalées : un autre réglage est à proposer. */
  public boolean offersDelay() {
    return offered;
  }

  public int suggestedDelay() {
    int wanted = delay + (int) Math.round(score.drift() * 200) * 5;
    return Math.max(-DELAY_MAX, Math.min(DELAY_MAX, wanted));
  }

  public void takeSuggestion() {
    setDelay(suggestedDelay());
    score.forgetDrift();
    offered = false;
  }

  private double late() {
    return delay / 1000.0;
  }

  /** Une image : suit la platine et fait avancer la partie. */
  public void tick() {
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
    scene.auto = auto;
    scene.backdrop = backdrop;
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
      if (auto) assisted = true;
      if (scene.map != null && (scene.game == null || jumped)) {
        if (scene.game == null) scene.game = new Game(scene.map.notes(scene.level), score);
        scene.game.jump(scene.time + (scene.playing ? LEAD : 0));
      }
      if (scene.game != null && scene.playing) advance(now);
    }
    // Une fois proposé, il reste tant que l'écart n'est pas nettement revenu : pas de clignotement.
    double off = Math.abs(score.drift());
    offered = off > (offered ? 0.02 : 0.03) && suggestedDelay() != delay;
  }

  private void startRun(Track t) {
    endRun();
    score.restart();
    runTrack = t.id();
    runLevel = scene.level;
    runName = t.title();
    assisted = auto;
    scene.record = store.record(runTrack, runLevel.ordinal());
  }

  /** Garde le score de la manche en cours s'il dépasse le record. */
  private void persist() {
    if (runTrack >= 0 && !assisted && score.points() > 0)
      store.saveRecord(runTrack, runLevel.ordinal(), score.points(), score.best());
  }

  /** Termine la manche : on change de morceau, de niveau, ou on ferme. */
  public void endRun() {
    if (runTrack < 0) return;
    persist();
    if (score.points() > 0) {
      boolean beaten = !assisted && scene.record > 0 && score.points() > scene.record;
      scene.banner = words.banner(runName, score.points(), beaten);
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
    scene.verdict = words.verdict(verdict);
    scene.verdictAt = now;
  }

  private static boolean same(Track a, Track b) {
    return a == null ? b == null : b != null && a.id() == b.id();
  }

  /** La platine qu'on entend ; on ne change pas pour un rien au milieu d'un fondu. */
  public Side follow() {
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
  public void lyricsChanged() {
    if (scene.track != null) scene.lyrics = store.lyrics(scene.track.id());
  }

  /** Les paroles ont pu être transcrites depuis le chargement du morceau. */
  public void reloadLyrics() {
    if (scene.lyrics == null) lyricsChanged();
  }

  /** Une frappe ; {@code age} : secondes écoulées depuis le geste. */
  public void press(int lane, double age) {
    scene.held[lane] = true;
    Game game = scene.game;
    if (game == null || !scene.playing || scene.auto) return;
    long now = System.nanoTime();
    Game.Verdict verdict = game.press(lane, clock.at(now) - age - late());
    if (verdict == null) return;
    say(verdict, now);
    scene.flashes[lane] = now;
  }

  public void release(int lane, double age) {
    scene.held[lane] = false;
    if (scene.game != null && !scene.auto)
      scene.game.release(lane, clock.at(System.nanoTime()) - age - late());
  }

  /** L'écran n'a plus la main : rien ne reste enfoncé. */
  public void releaseAll() {
    for (int lane = 0; lane < scene.held.length; lane++) if (scene.held[lane]) release(lane, 0);
  }
}

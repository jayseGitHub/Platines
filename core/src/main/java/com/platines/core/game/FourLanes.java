package com.platines.core.game;

import com.platines.core.Deck;
import com.platines.core.Lyrics;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import java.util.ArrayList;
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
 *
 * <p>Jusqu'à {@link #PLAYERS_MAX} joueurs jouent le même morceau, chacun avec sa {@link Scene} (son
 * niveau, son score, ses touches enfoncées). Les méthodes sans numéro de joueur visent le premier.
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

  public static final int PLAYERS_MAX = 3;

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
  private final List<Player> players = new ArrayList<>();
  private Side followed;
  private String runName = "";
  private boolean auto, backdrop, offered;
  private int delay;

  /** Ce qui est propre à un joueur ; ce qui est commun est recopié dans sa scène à chaque image. */
  private static final class Player {
    final Score score = new Score();
    final Scene scene = new Scene();
    // La manche en cours : un morceau à un niveau. -1 : aucune.
    long runTrack = -1;
    SongMap.Difficulty runLevel;
    // Le jeu a frappé à la place de la personne : la manche ne compte pas.
    boolean assisted;
  }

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
    backdrop = !store.setting("gameBackdrop", "true").equals("false");
    delay = Math.max(-DELAY_MAX, Math.min(DELAY_MAX, number("gameLatency", 0)));
    setPlayers(1);
  }

  private int number(String key, int fallback) {
    try {
      return Integer.parseInt(store.setting(key, String.valueOf(fallback)));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  /** La scène du premier joueur. */
  public Scene scene() {
    return scene(0);
  }

  public Scene scene(int player) {
    return players.get(player).scene;
  }

  public int players() {
    return players.size();
  }

  /** De 1 à {@link #PLAYERS_MAX}. Un joueur arrivé en cours de morceau joue à partir de là. */
  public void setPlayers(int count) {
    int wanted = Math.max(1, Math.min(PLAYERS_MAX, count));
    while (players.size() > wanted) {
      endRun(players.get(players.size() - 1));
      players.remove(players.size() - 1);
    }
    while (players.size() < wanted) {
      Player p = new Player();
      p.scene.score = p.score;
      int level = number(levelKey(players.size()), 1);
      p.scene.level = SongMap.Difficulty.values()[Math.max(0, Math.min(2, level))];
      if (!players.isEmpty()) p.scene.lyrics = scene().lyrics;
      players.add(p);
    }
  }

  // Le premier joueur garde le réglage d'avant.
  private static String levelKey(int player) {
    return player == 0 ? "gameLevel" : "gameLevel" + (player + 1);
  }

  public void setLevel(SongMap.Difficulty level) {
    setLevel(0, level);
  }

  public void setLevel(int player, SongMap.Difficulty level) {
    store.setSetting(levelKey(player), String.valueOf(level.ordinal()));
    scene(player).level = level;
    scene(player).game = null;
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
    int wanted = delay + (int) Math.round(players.get(0).score.drift() * 200) * 5;
    return Math.max(-DELAY_MAX, Math.min(DELAY_MAX, wanted));
  }

  public void takeSuggestion() {
    setDelay(suggestedDelay());
    players.get(0).score.forgetDrift();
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
    // La scène du premier joueur sert de mémoire à ce qui est commun.
    Scene first = scene();
    if (!same(t, first.track)) {
      endRun();
      Lyrics lyrics = t == null ? null : store.lyrics(t.id());
      for (Player p : players) {
        p.score.restart();
        p.scene.record = 0;
        p.scene.track = t;
        p.scene.game = null;
        p.scene.lyrics = lyrics;
        p.scene.verdict = "";
      }
      clock.restart();
    }
    SongMap map = t == null ? null : known.get(t.id());
    boolean playing = false, jumped = false;
    double time = 0;
    if (t != null) {
      Deck deck = mixer.deck(side);
      if (first.playing && !deck.playing()) players.forEach(this::persist);
      playing = deck.playing();
      double before = first.time;
      jumped = clock.update(deck.position() - latency.applyAsDouble(side), playing, now);
      time = clock.time();
      // Revenu en arrière : sinon on engrangerait deux fois les mêmes notes.
      if (jumped && first.track != null && time < before - 0.5) {
        for (Player p : players) {
          if (p.runTrack != t.id()) continue;
          endRun(p);
          p.scene.game = null;
        }
      }
    }
    for (Player p : players) {
      Scene scene = p.scene;
      scene.now = now;
      scene.auto = auto;
      scene.backdrop = backdrop;
      scene.track = t;
      scene.map = map;
      scene.playing = playing;
      scene.time = time;
      if (t == null) {
        scene.game = null;
        continue;
      }
      if (map != null && (p.runTrack != t.id() || p.runLevel != scene.level)) startRun(p, t);
      if (auto) p.assisted = true;
      if (map != null && (scene.game == null || jumped)) {
        if (scene.game == null) scene.game = new Game(map.notes(scene.level), p.score);
        scene.game.jump(time + (playing ? LEAD : 0));
      }
      if (scene.game != null && playing) advance(scene, now);
    }
    // Une fois proposé, il reste tant que l'écart n'est pas nettement revenu : pas de clignotement.
    // À plusieurs, chacun a son décalage : on ne propose rien.
    double off = Math.abs(players.get(0).score.drift());
    offered = players.size() == 1 && off > (offered ? 0.02 : 0.03) && suggestedDelay() != delay;
  }

  private void startRun(Player p, Track t) {
    endRun(p);
    p.score.restart();
    p.runTrack = t.id();
    p.runLevel = p.scene.level;
    runName = t.title();
    p.assisted = auto;
    p.scene.record = store.record(p.runTrack, p.runLevel.ordinal());
  }

  /** Garde le score de la manche en cours s'il dépasse le record. */
  private void persist(Player p) {
    if (p.runTrack >= 0 && !p.assisted && p.score.points() > 0)
      store.saveRecord(p.runTrack, p.runLevel.ordinal(), p.score.points(), p.score.best());
  }

  /** Termine les manches : on change de morceau, ou on ferme. */
  public void endRun() {
    players.forEach(this::endRun);
  }

  private void endRun(Player p) {
    if (p.runTrack < 0) return;
    persist(p);
    if (p.score.points() > 0) {
      boolean beaten =
          !p.assisted && p.scene.record > 0 && p.score.points() > p.scene.record && leads(p);
      p.scene.banner = words.banner(runName, p.score.points(), beaten);
      p.scene.bannerAt = System.nanoTime();
    }
    p.runTrack = -1;
  }

  // Deux joueurs au même niveau : un seul record, au meilleur des deux (au premier si égalité).
  private boolean leads(Player p) {
    boolean earlier = true;
    for (Player other : players) {
      if (other == p) {
        earlier = false;
        continue;
      }
      if (other.scene.level != p.scene.level || other.assisted) continue;
      if (other.score.points() > p.score.points()) return false;
      if (earlier && other.score.points() == p.score.points()) return false;
    }
    return true;
  }

  private void advance(Scene scene, long now) {
    Game game = scene.game;
    int from = game.next();
    Game.Verdict verdict = game.advance(scene.time, late(), scene.auto);
    if (verdict != null) say(scene, verdict, now);
    for (int i = from; i < game.next(); i++)
      if (game.verdict(i) == Game.Verdict.PERFECT && scene.auto)
        scene.flashes[game.notes().get(i).lane()] = now;
  }

  private void say(Scene scene, Game.Verdict verdict, long now) {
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
    Track t = scene().track;
    if (t == null) return;
    Lyrics lyrics = store.lyrics(t.id());
    for (Player p : players) p.scene.lyrics = lyrics;
  }

  /** Les paroles ont pu être transcrites depuis le chargement du morceau. */
  public void reloadLyrics() {
    if (scene().lyrics == null) lyricsChanged();
  }

  /** Une frappe ; {@code age} : secondes écoulées depuis le geste. */
  public void press(int lane, double age) {
    press(0, lane, age);
  }

  public void press(int player, int lane, double age) {
    Scene scene = scene(player);
    scene.held[lane] = true;
    Game game = scene.game;
    if (game == null || !scene.playing || scene.auto) return;
    long now = System.nanoTime();
    Game.Verdict verdict = game.press(lane, clock.at(now) - age - late());
    if (verdict == null) return;
    say(scene, verdict, now);
    scene.flashes[lane] = now;
  }

  public void release(int lane, double age) {
    release(0, lane, age);
  }

  public void release(int player, int lane, double age) {
    Scene scene = scene(player);
    scene.held[lane] = false;
    if (scene.game != null && !scene.auto)
      scene.game.release(lane, clock.at(System.nanoTime()) - age - late());
  }

  /** L'écran n'a plus la main : rien ne reste enfoncé. */
  public void releaseAll() {
    for (int p = 0; p < players.size(); p++)
      for (int lane = 0; lane < 4; lane++) if (scene(p).held[lane]) release(p, lane, 0);
  }
}

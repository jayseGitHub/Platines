package com.platines.core;

import com.platines.core.game.GameClock;
import java.util.function.ToDoubleFunction;

/**
 * Le karaoké sans écran : suit la platine qu'on entend et dit quelle ligne est chantée, où elle en
 * est, et ce qui vient. Toutes les méthodes sont appelées depuis le même fil.
 */
public final class Karaoke {
  /**
   * Ce qu'il y a à montrer. {@code words} : le morceau a des paroles à afficher. {@code now} est la
   * ligne du milieu (vide pendant un long silence), {@code sung} la part déjà chantée. {@code dots}
   * compte les points avant une reprise (0 à 3). {@code title} : un silence assez long pour montrer
   * le titre. {@code progress} est la place dans le morceau, de 0 à 1.
   */
  public record Frame(
      Track track,
      boolean words,
      String before,
      String now,
      double sung,
      String next,
      int dots,
      boolean title,
      double progress,
      boolean playing) {}

  // Un silence plus court que LONG laisse la ligne en place ; au-delà, elle reste HOLD secondes,
  // puis des points annoncent la reprise, et le titre s'affiche s'il dure au moins TITLE.
  private static final double LONG = 5, HOLD = 2, TITLE = 8, DOTS = 3;

  private final Mixer mixer;
  private final Store store;
  private final ToDoubleFunction<Side> latency;
  private final Follower follower;
  private final GameClock clock = new GameClock();
  private long shown = -1;
  private Lyrics lyrics;

  public Karaoke(Mixer mixer, Session session, Store store, ToDoubleFunction<Side> latency) {
    this.mixer = mixer;
    this.store = store;
    this.latency = latency;
    this.follower = new Follower(mixer, session);
  }

  /** La platine suivie. */
  public Side follow() {
    return follower.side();
  }

  /** Les paroles ont pu être corrigées ou transcrites. */
  public void reload() {
    if (shown >= 0) lyrics = store.lyrics(shown);
  }

  /** Une image, à l'instant {@code nanos}. */
  public Frame tick(long nanos) {
    Side side = follow();
    Deck deck = mixer.deck(side);
    Track t = deck.track();
    if (t == null) {
      shown = -1;
      lyrics = null;
      return new Frame(null, false, "", "", 0, "", 0, false, 0, false);
    }
    if (t.id() != shown) {
      shown = t.id();
      lyrics = store.lyrics(shown);
      clock.restart();
    }
    clock.update(deck.position() - latency.applyAsDouble(side), deck.playing(), nanos);
    double time = clock.time();
    double progress = t.duration() > 0 ? Math.max(0, Math.min(1, time / t.duration())) : 0;
    return at(t, lyrics, time, progress, deck.playing());
  }

  static Frame at(Track t, Lyrics lyrics, double time, double progress, boolean playing) {
    if (lyrics == null || lyrics.hidden() || lyrics.lines().isEmpty())
      return new Frame(t, false, "", "", 0, "", 0, false, progress, playing);
    var lines = lyrics.lines();
    int i = lyrics.lineAt(time);
    var line = i >= 0 ? lines.get(i) : null;
    var coming = i + 1 < lines.size() ? lines.get(i + 1) : null;
    String next = coming == null ? "" : coming.text();
    // La ligne en cours, ou celle qu'on vient de chanter quand la suite ne tarde pas.
    if (line != null) {
      // Le silence qui la suit ; sans fin après la dernière.
      double gap = coming == null ? Double.MAX_VALUE : coming.start() - line.end();
      if (time <= line.end() || gap < LONG || time <= line.end() + HOLD) {
        double length = line.end() - line.start();
        double sung = length > 0 ? Math.max(0, Math.min(1, (time - line.start()) / length)) : 1;
        String before = i > 0 ? lines.get(i - 1).text() : "";
        return new Frame(t, true, before, line.text(), sung, next, 0, false, progress, playing);
      }
    }
    // Avant la première ligne, le silence se compte depuis le début du morceau.
    double gap =
        coming == null ? Double.MAX_VALUE : coming.start() - (line == null ? 0 : line.end());
    double left = coming == null ? Double.MAX_VALUE : coming.start() - time;
    int dots = gap >= LONG && left <= DOTS ? (int) Math.max(1, Math.ceil(left)) : 0;
    boolean title = gap >= TITLE && left > DOTS;
    return new Frame(t, true, "", "", 0, next, dots, title, progress, playing);
  }
}

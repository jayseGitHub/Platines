package com.platines.core;

/**
 * Quel morceau annoncer en grand : au début et à la fin, avec de la marge autour des fondus, et
 * jamais deux à la fois. Rien pendant un fondu ni quand on entend les deux platines. {@link #tick}
 * est appelé après {@link Session#tick}, sur le même fil.
 */
public final class Announce {
  /** Le morceau à montrer, et son opacité (de 0 à 1) pour apparaître et disparaître en douceur. */
  public record Card(Track track, double alpha) {}

  /** Secondes entre l'arrivée d'un morceau (le fondu fini) et son annonce. */
  static final double DELAY = 2;

  /** Durée d'une annonce. */
  static final double SHOW = 8;

  /** Secondes entre la fin de la dernière annonce et le fondu (ou la fin du morceau). */
  static final double BEFORE = 3;

  private static final double FADE = 0.8;

  private final Mixer mixer;
  private final Session session;
  // Le morceau entendu seul en dernier, et depuis combien de secondes il l'est.
  private Side side;
  private long id = -1;
  private double alone;

  public Announce(Mixer mixer, Session session) {
    this.mixer = mixer;
    this.session = session;
  }

  /** L'annonce du moment après {@code dt} secondes de plus, ou null. */
  public Card tick(double dt) {
    boolean left = heard(Side.LEFT), right = heard(Side.RIGHT);
    if (session.fading() || left == right) return null;
    Side now = left ? Side.LEFT : Side.RIGHT;
    Deck deck = mixer.deck(now);
    Track t = deck.track();
    if (now != side || t.id() != id) {
      side = now;
      id = t.id();
      alone = 0;
    }
    alone += dt;
    double length = t.end() - t.start();
    double fade = session.auto() ? Math.min(session.fadeSeconds(), length / 3) : 0;
    double beforeChange = t.end() - deck.position() - fade;
    double alpha =
        Math.max(window(alone, DELAY, DELAY + SHOW), window(beforeChange, BEFORE, BEFORE + SHOW));
    return alpha > 0 ? new Card(t, alpha) : null;
  }

  private boolean heard(Side s) {
    Deck d = mixer.deck(s);
    return d.track() != null
        && d.playing()
        && !d.ended()
        && d.volume() * Mixer.fadeGain(mixer.crossfader(), s) > 0.05;
  }

  private static double window(double x, double from, double to) {
    // Pas Math.clamp : core sert aussi sur Android, qui ne l'a que depuis la version 15.
    return Math.max(0, Math.min(1, Math.min(x - from, to - x) / FADE));
  }
}

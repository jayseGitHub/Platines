package com.platines.core;

/** La platine qu'on entend, pour ce qui la suit à l'écran (le jeu, le karaoké). */
public final class Follower {
  private final Mixer mixer;
  private final Session session;
  private Side followed;

  public Follower(Mixer mixer, Session session) {
    this.mixer = mixer;
    this.session = session;
  }

  /** La platine entendue ; on ne change pas pour un rien au milieu d'un fondu. */
  public Side side() {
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
}

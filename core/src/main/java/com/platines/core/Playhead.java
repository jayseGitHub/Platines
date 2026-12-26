package com.platines.core;

/**
 * La position de lecture à l'écran : celle du moteur, qui n'avance qu'à chaque tampon audio,
 * prolongée au fil du temps pour que l'onde défile sans saccades.
 */
public final class Playhead {
  private double shown, seen;
  private long seenAt;
  private boolean wasPlaying;

  /**
   * @param position la position du moteur, en secondes
   * @param nanos l'heure, comme {@link System#nanoTime}
   */
  public double at(double position, boolean playing, long nanos) {
    // Au départ aussi : après une pause, l'ancienne heure ferait bondir la tête.
    if (position != seen || playing != wasPlaying) {
      seen = position;
      seenAt = nanos;
      wasPlaying = playing;
    }
    double estimate = playing ? position + Math.min(0.1, (nanos - seenAt) / 1e9) : position;
    // Jamais en arrière tant que ça joue, sauf si on a sauté ailleurs.
    shown = playing && estimate < shown && shown - estimate < 0.2 ? shown : estimate;
    return shown;
  }
}

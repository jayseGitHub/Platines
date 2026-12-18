package com.platines.core.game;

/**
 * Le temps du jeu. La position d'une platine avance par paquets ; on la prolonge avec l'horloge du
 * PC et on la recale doucement, sauf quand elle saute.
 */
public final class GameClock {
  private static final double JUMP = 0.3, PULL = 0.08;

  private double time;
  private long at;
  private boolean started, running;

  /** L'instant entendu, d'après la dernière mise à jour. */
  public double time() {
    return time;
  }

  /** L'instant entendu maintenant, entre deux mises à jour. */
  public double at(long nanos) {
    return time + (running ? (nanos - at) / 1e9 : 0);
  }

  /**
   * @param measured la position de la platine, moins le retard de la sortie
   * @return vrai si on a sauté ailleurs depuis la dernière fois
   */
  public boolean update(double measured, boolean playing, long nanos) {
    double expected = time + (playing ? (nanos - at) / 1e9 : 0);
    boolean jumped = !started || Math.abs(measured - expected) > JUMP;
    // En pause le temps ne bouge pas : le retard estimé de la sortie, lui, oscille toujours.
    if (jumped) time = measured;
    else if (playing) time = expected + (measured - expected) * PULL;
    else time = expected;
    at = nanos;
    started = true;
    running = playing;
    return jumped;
  }

  /** Nouveau morceau : la prochaine mise à jour comptera comme un saut. */
  public void restart() {
    started = false;
  }
}

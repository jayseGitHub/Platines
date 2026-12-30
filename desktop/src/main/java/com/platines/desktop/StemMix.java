package com.platines.desktop;

import java.util.Set;

/**
 * Ce qu'on entend des pistes séparées : quelles lignes jouent, pour les deux platines. Réglé par
 * l'interface, lu par le fil audio.
 */
public final class StemMix {
  /** L'ordre des flux dans le fichier. */
  public static final int DRUMS = 0, BASS = 1, OTHER = 2, VOICE = 3, LANES = 4;

  private final boolean[] off = new boolean[LANES];
  private int solo = -1;
  private volatile float[] gains = {1, 1, 1, 1};
  private volatile boolean wanted;
  private volatile Set<Long> ready = Set.of();

  /** Les morceaux dont les pistes sont prêtes. */
  public void ready(Set<Long> trackIds) {
    ready = Set.copyOf(trackIds);
  }

  public boolean isReady(long trackId) {
    return ready.contains(trackId);
  }

  /** Une vue a besoin des pistes : les morceaux prêts se lisent depuis leur fichier séparé. */
  public void wanted(boolean on) {
    wanted = on;
  }

  /** Vrai si ce morceau doit se lire depuis ses pistes. */
  boolean plays(long trackId) {
    return wanted && ready.contains(trackId);
  }

  public synchronized boolean off(int lane) {
    return off[lane];
  }

  public synchronized int solo() {
    return solo;
  }

  public synchronized void toggle(int lane) {
    off[lane] = !off[lane];
    solo = -1;
    mix();
  }

  public synchronized void setOff(int lane, boolean silent) {
    off[lane] = silent;
    solo = -1;
    mix();
  }

  /** Cette ligne seule, ou de nouveau comme avant. */
  public synchronized void toggleSolo(int lane) {
    solo = solo == lane ? -1 : lane;
    mix();
  }

  /** Tout rejoue, et les fichiers d'origine reviennent. */
  public synchronized void reset() {
    java.util.Arrays.fill(off, false);
    solo = -1;
    wanted = false;
    mix();
  }

  /** Le volume voulu de chaque ligne ; le tableau n'est jamais modifié après coup. */
  float[] gains() {
    return gains;
  }

  public boolean audible(int lane) {
    return gains[lane] > 0;
  }

  private void mix() {
    float[] next = new float[LANES];
    for (int i = 0; i < LANES; i++) next[i] = (solo >= 0 ? i == solo : !off[i]) ? 1 : 0;
    gains = next;
  }
}

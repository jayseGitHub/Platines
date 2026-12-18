package com.platines.core.game;

import java.util.ArrayDeque;
import java.util.Arrays;

/** Les points de la manche en cours (un morceau), et la régularité des frappes. */
public final class Score {
  private static final int KEPT = 60, ENOUGH = 20;
  private int points, combo, best, hits, missed;
  private final ArrayDeque<Double> errors = new ArrayDeque<>();

  public int points() {
    return points;
  }

  public int combo() {
    return combo;
  }

  public int best() {
    return best;
  }

  public int hits() {
    return hits;
  }

  public int missed() {
    return missed;
  }

  /** De 1 à 4 : un cran toutes les dix notes d'affilée. */
  public int multiplier() {
    return 1 + Math.min(3, combo / 10);
  }

  void add(Game.Verdict verdict) {
    if (verdict == Game.Verdict.MISS) {
      missed++;
      combo = 0;
      return;
    }
    hits++;
    combo++;
    best = Math.max(best, combo);
    points += (verdict == Game.Verdict.PERFECT ? 100 : 50) * multiplier();
  }

  /** Une note tenue : 100 points par seconde, multipliés comme le reste. */
  void held(double seconds) {
    points += (int) Math.round(seconds * 100) * multiplier();
  }

  void error(double seconds) {
    errors.add(seconds);
    if (errors.size() > KEPT) errors.remove();
  }

  /** Le retard médian des dernières frappes (négatif : en avance), ou 0 s'il y en a trop peu. */
  public double drift() {
    if (errors.size() < ENOUGH) return 0;
    double[] sorted = errors.stream().mapToDouble(Double::doubleValue).toArray();
    Arrays.sort(sorted);
    return sorted[sorted.length / 2];
  }

  /** Le réglage de latence vient de changer : les frappes d'avant ne disent plus rien. */
  public void forgetDrift() {
    errors.clear();
  }

  /** Nouvelle manche. La régularité des frappes, elle, vaut pour toute la partie. */
  public void restart() {
    points = combo = best = hits = missed = 0;
  }
}

package com.platines.core.game;

import java.util.Arrays;
import java.util.List;

/**
 * La partie sur un morceau : quelles notes ont été frappées, tenues ou manquées. Le temps vient de
 * l'extérieur, en secondes depuis le début du fichier ; il peut sauter.
 */
public final class Game {
  public static final double PERFECT = 0.05, GOOD = 0.12;

  public enum Verdict {
    PERFECT,
    GOOD,
    MISS
  }

  private final List<SongMap.Note> notes;
  private final Verdict[] judged;
  // Une note tenue lâchée avant la fin.
  private final boolean[] dropped;
  private final int[] holding = {-1, -1, -1, -1};
  private final Score score;
  private int next;

  public Game(List<SongMap.Note> notes, Score score) {
    this.notes = notes;
    this.score = score;
    judged = new Verdict[notes.size()];
    dropped = new boolean[notes.size()];
  }

  public List<SongMap.Note> notes() {
    return notes;
  }

  /** Le rang de la première note encore à frapper. */
  public int next() {
    return next;
  }

  /** Le verdict d'une note, ou null si elle n'en a pas. */
  public Verdict verdict(int i) {
    return judged[i];
  }

  /** La note tenue en ce moment sur une piste, ou -1. */
  public int holding(int lane) {
    return holding[lane];
  }

  public boolean dropped(int i) {
    return dropped[i];
  }

  /**
   * On a sauté ailleurs dans le morceau : la partie reprend à cet instant. Les notes d'avant ne
   * comptent ni pour ni contre.
   */
  public void jump(double time) {
    int low = 0, high = notes.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (notes.get(middle).time() < time) low = middle + 1;
      else high = middle;
    }
    next = low;
    for (int i = next; i < judged.length; i++) {
      judged[i] = null;
      dropped[i] = false;
    }
    Arrays.fill(holding, -1);
  }

  /**
   * Fait avancer le temps : les notes trop vieilles sont manquées, les notes tenues jusqu'au bout
   * sont payées.
   *
   * @param heard ce qu'on entend
   * @param late le retard habituel des frappes, qui repousse d'autant le moment de les compter
   * @param auto le jeu frappe tout seul
   * @return le dernier verdict rendu, ou null
   */
  public Verdict advance(double heard, double late, boolean auto) {
    Verdict last = null;
    while (next < notes.size()) {
      double time = notes.get(next).time();
      if (auto ? time > heard : time >= heard - late - GOOD) break;
      if (judged[next] == null) {
        last = judge(next, auto ? Verdict.PERFECT : Verdict.MISS);
        if (auto) hold(next);
      }
      next++;
    }
    double now = auto ? heard : heard - late;
    for (int lane = 0; lane < holding.length; lane++) {
      int i = holding[lane];
      if (i >= 0 && now >= notes.get(i).end()) {
        score.held(notes.get(i).length());
        holding[lane] = -1;
      }
    }
    return last;
  }

  /**
   * Une frappe sur une piste, à l'instant {@code time} (retard déjà retiré).
   *
   * @return le verdict, ou null s'il n'y avait pas de note à frapper
   */
  public Verdict press(int lane, double time) {
    int hit = -1;
    for (int i = next; i < notes.size() && notes.get(i).time() <= time + GOOD; i++) {
      SongMap.Note n = notes.get(i);
      if (judged[i] == null
          && n.lane() == lane
          && Math.abs(n.time() - time) <= GOOD
          && (hit < 0 || Math.abs(n.time() - time) < Math.abs(notes.get(hit).time() - time)))
        hit = i;
    }
    if (hit < 0) return null;
    double error = time - notes.get(hit).time();
    score.error(error);
    Verdict verdict = judge(hit, Math.abs(error) <= PERFECT ? Verdict.PERFECT : Verdict.GOOD);
    hold(hit);
    return verdict;
  }

  /** La touche est lâchée : une note tenue rapporte ce qu'on a tenu. */
  public void release(int lane, double time) {
    int i = holding[lane];
    if (i < 0) return;
    SongMap.Note n = notes.get(i);
    boolean whole = time >= n.end() - GOOD;
    score.held(whole ? n.length() : Math.max(0, time - n.time()));
    dropped[i] = !whole;
    holding[lane] = -1;
  }

  private void hold(int i) {
    if (notes.get(i).length() > 0) holding[notes.get(i).lane()] = i;
  }

  private Verdict judge(int i, Verdict verdict) {
    judged[i] = verdict;
    score.add(verdict);
    return verdict;
  }
}

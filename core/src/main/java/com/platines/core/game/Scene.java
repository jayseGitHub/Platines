package com.platines.core.game;

import com.platines.core.Lyrics;
import com.platines.core.Track;

/** Ce que le jeu a à montrer : rempli par {@link FourLanes}, dessiné par l'interface. */
public final class Scene {
  public Track track;
  public SongMap map;
  public Game game;
  public Score score;
  public SongMap.Difficulty level = SongMap.Difficulty.NORMAL;
  public Lyrics lyrics;
  public double time;
  public boolean playing, backdrop = true, auto;
  public String verdict = "";
  public long verdictAt;
  // Le meilleur score d'avant la manche, et l'annonce de la manche qui vient de finir.
  public int record;
  public String banner = "";
  public long bannerAt;
  public final long[] flashes = new long[4];
  public final boolean[] held = new boolean[4];
  public long now = System.nanoTime();

  /** 0 à 3 : un cran de flammes par cran du multiplicateur. */
  public static int heat(int combo) {
    return Math.min(3, combo / 10);
  }
}

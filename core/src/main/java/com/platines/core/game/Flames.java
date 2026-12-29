package com.platines.core.game;

import java.util.Random;

/**
 * Les flammes du jeu : des braises qui montent des cibles et, à chaud, des bords de la piste. Ici
 * leur vie ; chaque interface les dessine en halos dont les lumières s'additionnent.
 */
public final class Flames {
  /** La piste telle que l'écran la dessine : z vaut 0 sur la ligne de frappe, 1 à l'apparition. */
  public interface Road {
    double x(double position, double z);

    double y(double z);

    double scale(double z);

    /** La largeur d'une piste sur la ligne de frappe. */
    double lane();
  }

  private static final int MOST = 260;

  private final float[] x = new float[MOST],
      y = new float[MOST],
      vx = new float[MOST],
      vy = new float[MOST],
      age = new float[MOST],
      life = new float[MOST],
      size = new float[MOST];
  private final long[] burst = new long[4];
  private final double[] owed = new double[5];
  private final Random random = new Random(11);
  private int count;
  private long last;

  /**
   * Une image. En pause, les flammes se figent avec le reste.
   *
   * @param unit la taille d'un point de l'écran, à laquelle se mesurent les vitesses
   */
  public void step(Scene scene, Road road, float unit) {
    float dt = scene.playing && last != 0 ? Math.min(0.05f, (scene.now - last) / 1e9f) : 0;
    last = scene.now;
    move(dt);
    int heat = scene.score == null ? 0 : Scene.heat(scene.score.combo());
    float lane = (float) road.lane(), hit = (float) road.y(0);
    for (int i = 0; i < 4; i++) {
      float cx = (float) road.x(i + 0.5, 0);
      boolean holding = scene.game != null && scene.game.holding(i) >= 0;
      double rate = (heat == 0 ? 0 : 6 + 10 * heat) + (holding ? 40 : 0);
      owed[i] += rate * dt;
      for (; owed[i] >= 1; owed[i]--) add(cx, hit, lane * 0.32f, lane * 0.16f, 0.55f, unit);
      if (scene.flashes[i] != burst[i]) {
        burst[i] = scene.flashes[i];
        if (burst[i] != 0)
          for (int k = 0; k < 4 + 4 * heat; k++)
            add(cx, hit, lane * 0.3f, lane * 0.18f, 0.6f, unit);
      }
    }
    owed[4] += (heat < 2 ? 0 : heat == 2 ? 30 : 70) * dt;
    for (; owed[4] >= 1; owed[4]--) {
      double z = random.nextDouble() * 0.9;
      float edge = (float) road.x(random.nextBoolean() ? 0 : 4, z);
      float radius = lane * 0.2f * (float) road.scale(z);
      add(edge, (float) road.y(z), 6 * unit, radius, 0.6f, unit);
    }
  }

  /** Éteint tout : les braises gardent leur place à l'écran, qui vient de changer. */
  public void clear() {
    count = 0;
  }

  public int count() {
    return count;
  }

  /**
   * Le halo de la braise {@code i} : de {@code x - r} à {@code x + r}, et de {@code y - 1,8 r} à
   * {@code y + 1,2 r}.
   */
  public float x(int i) {
    return x[i];
  }

  public float y(int i) {
    return y[i];
  }

  public float radius(int i) {
    return size[i] * (1 - 0.5f * age[i] / life[i]);
  }

  /** Sa couleur et son intensité (ARGB) : jaune, puis orange, puis rouge en s'éteignant. */
  public int color(int i) {
    float t = age[i] / life[i];
    int rgb = t < 0.25f ? 0xffe066 : t < 0.55f ? 0xff8c1a : 0xd92d17;
    return Math.max(0, (int) (220 * (1 - t))) << 24 | rgb;
  }

  private void add(float cx, float cy, float spread, float radius, float seconds, float unit) {
    if (count == MOST) return;
    int i = count++;
    x[i] = cx + (random.nextFloat() * 2 - 1) * spread;
    y[i] = cy;
    vx[i] = (random.nextFloat() * 2 - 1) * 18 * unit;
    vy[i] = -(50 + random.nextFloat() * 110) * unit;
    age[i] = 0;
    life[i] = seconds * (0.5f + random.nextFloat());
    size[i] = radius * (0.5f + random.nextFloat() * 0.7f);
  }

  private void move(float dt) {
    if (dt <= 0) return;
    for (int i = 0; i < count; i++) {
      age[i] += dt;
      if (age[i] >= life[i]) {
        // La dernière prend la place de celle qui s'éteint.
        count--;
        x[i] = x[count];
        y[i] = y[count];
        vx[i] = vx[count];
        vy[i] = vy[count];
        age[i] = age[count];
        life[i] = life[count];
        size[i] = size[count];
        i--;
        continue;
      }
      x[i] += vx[i] * dt;
      y[i] += vy[i] * dt;
    }
  }
}

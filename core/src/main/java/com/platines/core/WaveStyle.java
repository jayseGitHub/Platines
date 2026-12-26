package com.platines.core;

/**
 * L'aspect de la forme d'onde, le même sur PC et sur Android : trois couches de tons par platine,
 * les graves en foncé, les médiums par-dessus, les aigus en clair au centre.
 */
public final class WaveStyle {
  /** Couleurs en 0xRRGGBB. */
  public static final int BACKGROUND = 0x0f0f0f, HEAD_COLOR = 0xff8c1a;

  /** Secondes montrées par la vue zoomée à l'ouverture. */
  public static final double SPAN = 12;

  /** Place de la tête de lecture dans la vue zoomée, de 0 (à gauche) à 1. */
  public static final double HEAD = 0.33;

  private static final int[] PINKS = {0x8e2c93, 0xe0569a, 0xffc0a8};
  private static final int[] BLUES = {0x3b3fbf, 0x2f8fff, 0x8ff0ee};
  // Hauteur de chaque couche, réglée à l'œil pour que les trois tons restent visibles.
  private static final float[] BOOST = {1f, 0.85f, 0.65f};

  private WaveStyle() {}

  public static int tone(Side side, int band) {
    return (side == Side.LEFT ? PINKS : BLUES)[band];
  }

  /** Le même ton, assombri : ce qui est déjà joué. */
  public static int played(Side side, int band) {
    int tone = tone(side, band);
    return dim(tone >> 16) << 16 | dim(tone >> 8) << 8 | dim(tone);
  }

  private static int dim(int channel) {
    return (int) ((int) ((channel & 0xff) * 0.7) * 0.7);
  }

  /**
   * Hauteur d'une couche, de 0 à 255 : elle ne dépasse jamais celle qui est dessous.
   *
   * @param peak la crête de la bande
   * @param below la hauteur de la couche du dessous, 255 pour la première
   */
  public static int layer(int peak, int band, int below) {
    return Math.min(below, (int) (peak * BOOST[band]));
  }
}

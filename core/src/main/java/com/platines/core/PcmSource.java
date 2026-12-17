package com.platines.core;

/** Flux PCM stéréo entrelacé, flottant, à {@link Mixer#RATE} Hz. */
public interface PcmSource extends AutoCloseable {
  /**
   * Copie jusqu'à {@code frames} trames dans {@code dst} sans jamais bloquer. Renvoie le nombre de
   * trames copiées (0 si rien n'est encore prêt), ou -1 quand le flux est terminé.
   */
  int read(float[] dst, int frames);

  @Override
  void close();
}

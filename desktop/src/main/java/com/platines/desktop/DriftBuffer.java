package com.platines.desktop;

/**
 * Tampon stéréo entre le mixer et une sortie secondaire. Quand le remplissage s'écarte de la cible
 * (horloges différentes), il saute ou répète une trame par bloc : inaudible, et ça ne s'accumule
 * pas.
 */
final class DriftBuffer {
  private final float[] ring;
  private final int target, band;
  private int head, size; // en trames
  // Remplissage lissé : la taille instantanée saute d'un bloc à l'autre selon les deux fils.
  private double average;
  private boolean primed;

  DriftBuffer(int capacity, int target, int band) {
    this.ring = new float[capacity * 2];
    this.target = target;
    this.band = band;
  }

  synchronized int size() {
    return size;
  }

  /** Vide le tampon : il se remplit de nouveau jusqu'à sa cible avant de redonner du son. */
  synchronized void reset() {
    head = 0;
    size = 0;
    primed = false;
  }

  synchronized void push(float[] src, int frames) {
    int cap = ring.length / 2;
    if (size + frames > cap) drop(size + frames - target);
    for (int f = 0; f < frames; f++) {
      int at = (head + size + f) % cap;
      ring[2 * at] = src[2 * f];
      ring[2 * at + 1] = src[2 * f + 1];
    }
    size += frames;
  }

  private void drop(int frames) {
    int n = Math.min(frames, size);
    head = (head + n) % (ring.length / 2);
    size -= n;
  }

  /** Remplit toujours {@code frames} trames, avec du silence si le tampon n'est pas prêt. */
  synchronized void pull(float[] dst, int frames) {
    if (!primed && size >= target) {
      primed = true;
      average = size;
    }
    average += (size - average) * 0.05;
    if (!primed || size < frames + 1) {
      primed = false;
      java.util.Arrays.fill(dst, 0, frames * 2, 0f);
      return;
    }
    int take = frames;
    if (average > target + band) take = frames + 1;
    else if (average < target - band) take = frames - 1;
    int cap = ring.length / 2;
    for (int f = 0; f < frames; f++) {
      int at = (head + Math.min(f, take - 1)) % cap;
      dst[2 * f] = ring[2 * at];
      dst[2 * f + 1] = ring[2 * at + 1];
    }
    drop(take);
  }
}

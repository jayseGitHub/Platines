package com.platines.core;

/** Tonalités numérotées comme dans Mixxx : 1..12 = do..si majeur, 13..24 = do..si mineur. */
public final class Keys {
  private static final String[] MAJOR = {
    "C", "Db", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"
  };
  private static final String[] MINOR = {
    "Cm", "C#m", "Dm", "Ebm", "Em", "Fm", "F#m", "Gm", "G#m", "Am", "Bbm", "Bm"
  };

  private Keys() {}

  public static String name(int id) {
    if (id >= 1 && id <= 12) return MAJOR[id - 1];
    if (id >= 13 && id <= 24) return MINOR[id - 13];
    return "";
  }

  /** Tonalité relative (do majeur ↔ la mineur), 0 si inconnue. */
  public static int relative(int id) {
    if (id >= 1 && id <= 12) return 13 + (id - 1 + 9) % 12;
    if (id >= 13 && id <= 24) return 1 + (id - 13 + 3) % 12;
    return 0;
  }
}

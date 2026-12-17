package com.platines.core;

/**
 * Un morceau de la bibliothèque. {@code path} utilise des '/' ; il est relatif au dossier de
 * musique si le fichier s'y trouve, complet sinon. {@code gain} est linéaire (0 = inconnu). {@code
 * analysis} vaut "", "mixxx", "platines" ou "erreur".
 */
public record Track(
    long id,
    String path,
    String artist,
    String title,
    String album,
    double duration,
    double bpm,
    int keyId,
    double gain,
    double soundStart,
    double soundEnd,
    String analysis,
    int starts,
    int fulls,
    int mixxxPlays,
    int thumbs) {

  /** Un morceau sans avis. */
  public Track(
      long id,
      String path,
      String artist,
      String title,
      String album,
      double duration,
      double bpm,
      int keyId,
      double gain,
      double soundStart,
      double soundEnd,
      String analysis,
      int starts,
      int fulls,
      int mixxxPlays) {
    this(
        id,
        path,
        artist,
        title,
        album,
        duration,
        bpm,
        keyId,
        gain,
        soundStart,
        soundEnd,
        analysis,
        starts,
        fulls,
        mixxxPlays,
        0);
  }

  /** Clé d'unicité d'un chemin, la colonne {@code path_key} du schéma. */
  public static String key(String path) {
    return path.toLowerCase(java.util.Locale.ROOT);
  }

  public double start() {
    return Math.max(0, soundStart);
  }

  public double end() {
    return soundEnd > start() ? soundEnd : duration;
  }

  /** Lancements qui ne sont pas allés au bout. */
  public int partials() {
    return Math.max(0, starts - fulls);
  }
}

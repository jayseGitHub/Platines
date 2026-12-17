package com.platines.core;

import java.util.List;

/** Persistance. JDBC sur PC, android.database sur Android ; le schéma est {@code schema.sql}. */
public interface Store {
  List<Track> tracks();

  List<Long> queue(Side side);

  void saveQueue(Side side, List<Long> ids);

  /** Enregistre un lancement et renvoie son identifiant. */
  long playStarted(long trackId);

  void playFinished(long playId, boolean full);

  /** {@code analysis} dit d'où vient le résultat : "platines", "mixxx" ou "erreur". */
  void saveAnalysis(
      long id, double bpm, int keyId, double gain, double start, double end, String analysis);

  /** Crêtes de la forme d'onde, ou null si elles n'ont pas encore été calculées. */
  byte[] wave(long id);

  void saveWave(long id, byte[] wave);

  /** Avis sur un morceau : 1 pouce en haut, -1 pouce en bas, 0 sans avis. */
  void setThumbs(long trackId, int thumbs);

  String setting(String key, String fallback);

  void setSetting(String key, String value);
}

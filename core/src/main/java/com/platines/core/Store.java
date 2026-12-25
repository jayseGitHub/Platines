package com.platines.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Persistance. JDBC sur PC, android.database sur Android ; le schéma est {@code schema.sql}. */
public interface Store {
  List<Track> tracks();

  List<Long> queue(Side side);

  void saveQueue(Side side, List<Long> ids);

  /**
   * Les écoutes passées (Platines et Mixxx), la plus récente d'abord, par pages : {@code limit}
   * écoutes à partir de la {@code offset}-ième.
   */
  List<HistoryEntry> history(int limit, int offset);

  /** Enregistre un lancement et renvoie son identifiant. */
  long playStarted(long trackId);

  void playFinished(long playId, boolean full);

  /** {@code analysis} dit d'où vient le résultat : "platines", "mixxx" ou "erreur". */
  void saveAnalysis(
      long id, double bpm, int keyId, double gain, double start, double end, String analysis);

  /** Crêtes de la forme d'onde, ou null si elles n'ont pas encore été calculées. */
  byte[] wave(long id);

  void saveWave(long id, byte[] wave);

  /** Les notes du jeu calculées avec ce BPM (0 : inconnu), encodées, ou null. */
  byte[] songMap(long id, double bpm);

  void saveSongMap(long id, double bpm, byte[] map);

  /** Paroles d'un morceau, ou null si elles n'ont pas encore été cherchées. */
  Lyrics lyrics(long trackId);

  void saveLyrics(long trackId, Lyrics lyrics);

  /** Le texte des paroles de chaque morceau qui en a, pour la recherche. */
  Map<Long, String> lyricsTexts();

  /** Les morceaux dont les paroles ont déjà été cherchées. */
  Set<Long> lyricsDone();

  /** Avis sur un morceau : 1 pouce en haut, -1 pouce en bas, 0 sans avis. */
  void setThumbs(long trackId, int thumbs);

  /** Le meilleur score au jeu sur un morceau, à un niveau donné ; 0 s'il n'y en a pas. */
  int record(long trackId, int level);

  /** Garde ce score s'il dépasse le précédent. */
  void saveRecord(long trackId, int level, int points, int combo);

  String setting(String key, String fallback);

  void setSetting(String key, String value);
}

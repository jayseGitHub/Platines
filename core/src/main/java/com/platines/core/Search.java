package com.platines.core;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * La recherche de la liste : chaque mot tapé doit se trouver dans l'artiste, le titre, l'album ou
 * le chemin, ou à défaut dans les paroles. Sans tenir compte des accents.
 */
public final class Search {
  // En dessous, un bout de mot se trouverait dans presque toutes les chansons.
  private static final int LYRICS_FROM = 3;

  private final Store store;
  // Paroles prêtes à comparer, remplacées d'un bloc : refresh() peut tourner sur un autre fil.
  private volatile Map<Long, String> heard = Map.of();

  public Search(Store store) {
    this.store = store;
  }

  /** Relit les paroles connues ; à rappeler quand il en arrive ou qu'il en disparaît. */
  public void refresh() {
    Map<Long, String> next = new HashMap<>();
    store.lyricsTexts().forEach((id, text) -> next.put(id, plain(text)));
    heard = next;
  }

  public Predicate<Track> matching(String typed) {
    String[] words = fold(typed.trim()).split("\\s+");
    boolean inLyrics = typed.trim().length() >= LYRICS_FROM;
    Map<Long, String> lyrics = heard;
    return track -> {
      String about =
          fold(track.artist() + " " + track.title() + " " + track.album() + " " + track.path());
      String sung = inLyrics ? lyrics.getOrDefault(track.id(), "") : "";
      for (String word : words) {
        if (about.contains(word)) continue;
        // Dans les paroles, seulement au début d'un mot : « our » ne trouve pas « amour ».
        String start = plain(word);
        if (start.length() < 2 || !sung.contains(start)) return false;
      }
      return true;
    };
  }

  private static String fold(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }

  /** Les mots seuls, chacun précédé d'une espace : ni ponctuation ni apostrophes. */
  private static String plain(String s) {
    return " " + fold(s).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
  }
}

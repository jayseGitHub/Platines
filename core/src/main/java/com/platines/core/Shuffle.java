package com.platines.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mélange qui étale les artistes. Un tirage uniforme colle souvent trois morceaux du même artiste ;
 * ici les n morceaux d'un artiste reçoivent chacun un n-ième de la liste, à une place tirée au sort
 * dans ce n-ième. Le résultat ne dépend que des morceaux et de {@code seed}.
 */
public final class Shuffle {
  private Shuffle() {}

  private record Placed(Track track, String artist, double at) {}

  public static List<Track> order(List<Track> tracks, long seed) {
    Map<String, List<Track>> byArtist = new HashMap<>();
    for (Track t : tracks) byArtist.computeIfAbsent(artist(t), k -> new ArrayList<>()).add(t);

    List<Placed> placed = new ArrayList<>(tracks.size());
    byArtist.forEach(
        (artist, own) -> {
          own.sort(Comparator.comparingLong(t -> mix(seed ^ mix(t.id()))));
          double offset = unit(mix(seed ^ artist.hashCode()));
          int n = own.size();
          for (int k = 0; k < n; k++) {
            double jitter = 0.6 * (unit(mix(~seed ^ mix(own.get(k).id()))) - 0.5);
            double at = biased((k + offset + jitter) / n, own.get(k).thumbs());
            placed.add(new Placed(own.get(k), artist, at));
          }
        });
    placed.sort(
        Comparator.comparingDouble(Placed::at).thenComparingLong(p -> mix(seed ^ p.track.id())));

    // Les hasards de placement laissent quelques voisins du même artiste : on avance le suivant.
    for (int i = 1; i < placed.size(); i++) {
      String before = placed.get(i - 1).artist;
      if (!placed.get(i).artist.equals(before)) continue;
      for (int j = i + 1; j < placed.size(); j++)
        if (!placed.get(j).artist.equals(before)) {
          placed.add(i, placed.remove(j));
          break;
        }
    }
    return placed.stream().map(Placed::track).toList();
  }

  /**
   * Un pouce en haut tire sa place dans les 60 premiers %, un pouce en bas dans les 60 derniers.
   */
  private static double biased(double at, int thumbs) {
    if (thumbs > 0) return at * 0.6;
    if (thumbs < 0) return 0.4 + at * 0.6;
    return at;
  }

  /** Sans artiste connu, un morceau ne ressemble à aucun autre. */
  private static String artist(Track t) {
    String a = t.artist().trim().toLowerCase(Locale.ROOT);
    return a.isEmpty() ? "\0" + t.id() : a;
  }

  /** Brassage de bits de SplitMix64. */
  private static long mix(long x) {
    x += 0x9e3779b97f4a7c15L;
    x = (x ^ (x >>> 30)) * 0xbf58476d1ce4e5b9L;
    x = (x ^ (x >>> 27)) * 0x94d049bb133111ebL;
    return x ^ (x >>> 31);
  }

  private static double unit(long x) {
    return (x >>> 11) * 0x1.0p-53;
  }
}

package com.platines.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Paroles transcrites d'un morceau, en lignes horodatées (secondes depuis le début du fichier).
 * {@code failed} : la transcription a échoué ; sans échec ni ligne, rien n'a été entendu.
 */
public record Lyrics(boolean failed, List<Line> lines) {
  public record Line(double start, double end, String text) {}

  public static final Lyrics FAILED = new Lyrics(true, List.of());

  /** La dernière ligne commencée à cet instant, ou -1 avant la première. */
  public int lineAt(double position) {
    int low = 0, high = lines.size() - 1, found = -1;
    while (low <= high) {
      int middle = (low + high) / 2;
      if (lines.get(middle).start() <= position) {
        found = middle;
        low = middle + 1;
      } else high = middle - 1;
    }
    return found;
  }

  /** Les paroles seules, sans les heures. */
  public String text() {
    return String.join(" ", lines.stream().map(Line::text).toList());
  }

  /** Une ligne de texte par ligne : début, fin et paroles séparés par des tabulations. */
  public String encode() {
    StringBuilder out = new StringBuilder();
    for (Line l : lines)
      out.append(l.start()).append('\t').append(l.end()).append('\t').append(l.text()).append('\n');
    return out.toString();
  }

  public static Lyrics decode(String body) {
    List<Line> lines = new ArrayList<>();
    for (String row : body.split("\n")) {
      String[] part = row.split("\t", 3);
      if (part.length == 3)
        lines.add(new Line(Double.parseDouble(part[0]), Double.parseDouble(part[1]), part[2]));
    }
    return new Lyrics(false, List.copyOf(lines));
  }
}

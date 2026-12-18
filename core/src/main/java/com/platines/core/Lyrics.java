package com.platines.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Paroles transcrites d'un morceau, en lignes horodatées (secondes depuis le début du fichier).
 * {@code failed} : la transcription a échoué ; sans échec ni ligne, rien n'a été entendu. {@code
 * edited} : corrigées à la main. {@code hidden} : à ne pas montrer. Corrigées ou masquées, on ne
 * les efface ni ne les retranscrit.
 */
public record Lyrics(boolean failed, List<Line> lines, boolean edited, boolean hidden) {
  public record Line(double start, double end, String text) {}

  // Durée d'une ligne ajoutée à la main, en secondes, quand rien ne la borne.
  private static final double LENGTH = 4;

  public Lyrics(boolean failed, List<Line> lines) {
    this(failed, lines, false, false);
  }

  /** Vrai si un choix de la personne est à préserver. */
  public boolean chosen() {
    return edited || hidden;
  }

  /**
   * Remet des lignes saisies dans l'ordre : les vides disparaissent, et chacune finit au plus tard
   * au début de la suivante.
   */
  public static Lyrics of(List<Line> rows, boolean edited, boolean hidden) {
    List<Line> sorted =
        rows.stream()
            .map(l -> new Line(l.start(), l.end(), l.text().replaceAll("\\s+", " ").strip()))
            .filter(l -> !l.text().isEmpty())
            .sorted(java.util.Comparator.comparingDouble(Line::start))
            .toList();
    List<Line> out = new ArrayList<>();
    for (int i = 0; i < sorted.size(); i++) {
      Line l = sorted.get(i);
      double end = l.end() > l.start() ? l.end() : l.start() + LENGTH;
      if (i + 1 < sorted.size()) end = Math.min(end, sorted.get(i + 1).start());
      out.add(new Line(l.start(), end, l.text()));
    }
    return new Lyrics(false, List.copyOf(out), edited, hidden);
  }

  public static final Lyrics FAILED = new Lyrics(true, List.of());

  // Une ligne reste affichée un peu après la fin du chant.
  private static final double LINGER = 2;

  /**
   * La ligne chantée à cet instant (vide pendant un passage instrumental) et celle qui vient ; deux
   * vides si les paroles sont masquées.
   */
  public String[] sung(double position) {
    if (hidden || lines.isEmpty()) return new String[] {"", ""};
    int i = lineAt(position);
    String now = i >= 0 && position <= lines.get(i).end() + LINGER ? lines.get(i).text() : "";
    String next = i + 1 < lines.size() ? lines.get(i + 1).text() : "";
    return new String[] {now, next};
  }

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

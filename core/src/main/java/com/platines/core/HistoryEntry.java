package com.platines.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Une écoute passée.
 *
 * @param startedAt date de début telle que la base la garde (ISO 8601 pour Platines, "aaaa-mm-jj
 *     hh:mm:ss" pour Mixxx)
 * @param full 1 en entier, 0 lancé seul, -1 inconnu (en cours, ou interrompu avant la fin)
 * @param source "platines" ou "mixxx"
 */
public record HistoryEntry(Track track, String startedAt, int full, String source) {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  /**
   * Date lisible, à l'heure de l'appareil : Platines garde l'heure UTC, Mixxx celle qu'il a écrite.
   */
  public String date() {
    try {
      if (startedAt.indexOf('T') > 0)
        return DATE.withZone(ZoneId.systemDefault()).format(Instant.parse(startedAt));
    } catch (DateTimeParseException e) {
      // on garde le texte
    }
    return startedAt.length() >= 16 ? startedAt.substring(0, 16) : startedAt;
  }
}

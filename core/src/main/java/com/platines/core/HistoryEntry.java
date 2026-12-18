package com.platines.core;

/**
 * Une écoute passée.
 *
 * @param startedAt date de début telle que la base la garde (ISO 8601 pour Platines, "aaaa-mm-jj
 *     hh:mm:ss" pour Mixxx)
 * @param full 1 en entier, 0 lancé seul, -1 inconnu (en cours, ou interrompu avant la fin)
 * @param source "platines" ou "mixxx"
 */
public record HistoryEntry(Track track, String startedAt, int full, String source) {}

package com.platines.core;

/**
 * Où en est un travail de fond. Des faits, pas des phrases : chaque interface les écrit dans sa
 * langue.
 */
public sealed interface Progress {
  record Scanning(int done, int total) implements Progress {}

  record Scanned(int files, int changed) implements Progress {}

  record Imported(int tracks) implements Progress {}

  record Analysing(int current, int total, String title) implements Progress {}

  record AnalysisStopped(int done, int total) implements Progress {}

  record AnalysisDone(int done) implements Progress {}

  /** {@code hoursLeft} vaut -1 tant qu'aucun morceau ne permet de l'estimer. */
  record Transcribing(int current, int total, String title, double hoursLeft) implements Progress {}

  record LyricsStopped(int done, int total) implements Progress {}

  record LyricsDone(int done) implements Progress {}

  record Tagging(int current, int total, String title) implements Progress {}

  record Tagged(int written, int unchanged, int skipped, int failed) implements Progress {}

  /**
   * Séparation des pistes ; {@code fraction} dit où en est le morceau en cours, {@code hoursLeft}
   * vaut -1 tant qu'aucun morceau ne permet de l'estimer.
   */
  record Separating(int current, int total, String title, double fraction, double hoursLeft)
      implements Progress {}

  record SeparationStopped(int done, int total) implements Progress {}

  record SeparationDone(int done, int failed) implements Progress {}

  record Failed(Exception error) implements Progress {}
}

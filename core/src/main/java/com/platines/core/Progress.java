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

  record Failed(Exception error) implements Progress {}
}

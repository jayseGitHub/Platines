package com.platines.core;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Transcrit les paroles des morceaux qui n'en ont pas, un par un : d'abord ceux qu'on attend
 * (platines puis files), ensuite le reste de la bibliothèque. Chaque résultat est enregistré
 * aussitôt, on peut donc arrêter et reprendre quand on veut.
 */
public final class LyricsRun {
  private LyricsRun() {}

  /** Transcrit un morceau avec les moyens de la plateforme ; une IOException arrête tout. */
  public interface Transcriber {
    Lyrics transcribe(Track track) throws IOException, InterruptedException;
  }

  public static void run(
      Store store,
      Transcriber transcriber,
      Supplier<List<Long>> wanted,
      Consumer<Progress> progress,
      BooleanSupplier go,
      Runnable saved)
      throws IOException, InterruptedException {
    int done = 0;
    double spent = 0, heard = 0;
    while (true) {
      Set<Long> known = store.lyricsDone();
      List<Track> todo = store.tracks().stream().filter(t -> !known.contains(t.id())).toList();
      if (todo.isEmpty()) break;
      if (!go.getAsBoolean()) {
        progress.accept(new Progress.LyricsStopped(done, done + todo.size()));
        return;
      }
      Track next = first(todo, wanted.get());
      double left =
          heard > 0 ? todo.stream().mapToDouble(Track::duration).sum() * spent / heard / 3600 : -1;
      progress.accept(new Progress.Transcribing(done + 1, done + todo.size(), next.title(), left));
      long start = System.nanoTime();
      Lyrics found;
      try {
        found = transcriber.transcribe(next);
      } catch (IOException e) {
        // Arrêté à la demande : le travail coupé en route n'est pas une erreur.
        if (go.getAsBoolean()) throw e;
        found = null;
      }
      if (!go.getAsBoolean()) {
        progress.accept(new Progress.LyricsStopped(done, done + todo.size()));
        return;
      }
      // Saisies à la main pendant qu'on transcrivait : elles restent.
      Lyrics now = store.lyrics(next.id());
      if (now == null || !now.chosen()) store.saveLyrics(next.id(), found);
      spent += (System.nanoTime() - start) / 1e9;
      heard += next.duration();
      done++;
      saved.run();
    }
    progress.accept(new Progress.LyricsDone(done));
  }

  private static Track first(List<Track> todo, List<Long> wanted) {
    for (long id : wanted) for (Track t : todo) if (t.id() == id) return t;
    return todo.get(0);
  }
}

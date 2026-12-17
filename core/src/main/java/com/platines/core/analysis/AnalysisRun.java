package com.platines.core.analysis;

import com.platines.core.Progress;
import com.platines.core.Store;
import com.platines.core.Track;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Analyse les morceaux en attente, un par un ; chaque résultat est enregistré aussitôt. */
public final class AnalysisRun {
  private AnalysisRun() {}

  /** Décode et analyse un morceau, avec les moyens de la plateforme ; null s'il est muet. */
  public interface TrackAnalyser {
    Analyzer.Result analyse(Track track) throws IOException, InterruptedException;
  }

  public static void run(
      Store store,
      TrackAnalyser analyser,
      Consumer<Progress> progress,
      BooleanSupplier go,
      Runnable changed)
      throws InterruptedException {
    List<Track> todo = store.tracks().stream().filter(t -> t.analysis().isEmpty()).toList();
    int done = 0;
    for (Track t : todo) {
      if (!go.getAsBoolean()) {
        progress.accept(new Progress.AnalysisStopped(done, todo.size()));
        return;
      }
      progress.accept(new Progress.Analysing(done + 1, todo.size(), t.title()));
      try {
        Analyzer.Result r = analyser.analyse(t);
        if (r == null) store.saveAnalysis(t.id(), 0, 0, 0, 0, 0, "erreur");
        else
          store.saveAnalysis(
              t.id(), r.bpm(), r.keyId(), r.gain(), r.soundStart(), r.soundEnd(), "platines");
      } catch (IOException e) {
        store.saveAnalysis(t.id(), 0, 0, 0, 0, 0, "erreur");
      }
      if (++done % 10 == 0) changed.run();
    }
    progress.accept(new Progress.AnalysisDone(done));
  }
}

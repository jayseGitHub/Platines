package com.platines.desktop;

import com.platines.core.Progress;
import com.platines.core.analysis.AnalysisRun;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Scan, import et analyse, un travail à la fois, hors du fil de l'interface. */
public final class Jobs {
  private final SqliteStore store;
  private final Path root;
  private final Consumer<Progress> status;
  private final Runnable changed;
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-travaux");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
          });
  private final ExecutorService analyser =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-analyse");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
          });
  private final AtomicBoolean analysing = new AtomicBoolean();

  public Jobs(SqliteStore store, Path root, Consumer<Progress> status, Runnable changed) {
    this.store = store;
    this.root = root;
    this.status = status;
    this.changed = changed;
  }

  interface Work {
    void run() throws Exception;
  }

  private void submit(Work work) {
    submit(worker, work);
  }

  private void submit(ExecutorService executor, Work work) {
    executor.execute(
        () -> {
          try {
            work.run();
          } catch (Exception e) {
            e.printStackTrace();
            status.accept(new Progress.Failed(e));
          }
          changed.run();
        });
  }

  public void scan() {
    submit(
        () -> {
          Scanner.scan(root, store, status);
          analyseNewTracks();
        });
  }

  /** Ajoute des dossiers ou des morceaux choisis dans l'explorateur ou déposés sur la fenêtre. */
  public void add(List<Path> paths) {
    submit(
        () -> {
          Scanner.add(root, paths, store, status);
          analyseNewTracks();
        });
  }

  // Les nouveaux morceaux s'analysent d'eux-mêmes.
  private void analyseNewTracks() {
    if (store.tracks().stream().anyMatch(t -> t.analysis().isEmpty())
        && analysing.compareAndSet(false, true)) submit(analyser, this::runAnalysis);
  }

  public void importMixxx(Path database) {
    submit(
        () -> {
          MixxxImport.Result r = MixxxImport.run(database, root, store);
          status.accept(new Progress.Imported(r.tracks()));
        });
  }

  public void firstRun() {
    if (java.nio.file.Files.isRegularFile(MixxxImport.defaultDatabase()))
      importMixxx(MixxxImport.defaultDatabase());
    scan();
  }

  public boolean analysing() {
    return analysing.get();
  }

  public void stop() {
    analysing.set(false);
  }

  /** Lance l'analyse des morceaux non analysés, ou l'arrête si elle tourne. */
  public void analyse() {
    if (analysing.getAndSet(false)) return;
    analysing.set(true);
    submit(analyser, this::runAnalysis);
  }

  private void runAnalysis() throws InterruptedException {
    changed.run();
    try {
      AnalysisRun.run(
          store, t -> AnalysisJob.analyse(root.resolve(t.path())), status, analysing::get, changed);
    } finally {
      analysing.set(false);
    }
  }
}

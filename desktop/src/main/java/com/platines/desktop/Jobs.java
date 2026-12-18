package com.platines.desktop;

import com.platines.core.LyricsRun;
import com.platines.core.Progress;
import com.platines.core.analysis.AnalysisRun;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Scan, import, analyse et paroles, hors du fil de l'interface. */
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
  private final ExecutorService lyricist =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-paroles");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
          });
  private final AtomicBoolean analysing = new AtomicBoolean();
  private final AtomicBoolean transcribing = new AtomicBoolean();
  // Change à chaque arrêt : un travail d'avant l'arrêt ne doit pas repartir avec le suivant.
  private final AtomicInteger round = new AtomicInteger();
  private volatile LyricsWorker lyrics;
  private volatile List<Long> wanted = List.of();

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

  /** Vrai tant que le bouton Analyser doit proposer d'arrêter. */
  public boolean running() {
    return LyricsWorker.available() ? transcribing.get() : analysing.get();
  }

  /** Les morceaux dont on attend les paroles en premier : ceux des platines, puis des files. */
  public void want(List<Long> ids) {
    wanted = List.copyOf(ids);
  }

  public void stop() {
    analysing.set(false);
    transcribing.set(false);
    round.incrementAndGet();
    LyricsWorker worker = lyrics;
    if (worker != null) worker.close();
  }

  /** Lance l'analyse puis les paroles de ce qui manque, ou arrête tout si ça tourne. */
  public void analyse() {
    if (running()) {
      stop();
      return;
    }
    if (analysing.compareAndSet(false, true)) submit(analyser, this::runAnalysis);
    if (LyricsWorker.available() && transcribing.compareAndSet(false, true)) {
      int mine = round.get();
      submit(lyricist, () -> runLyrics(mine));
    }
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

  private void runLyrics(int mine) throws IOException, InterruptedException {
    changed.run();
    try (LyricsWorker worker = new LyricsWorker()) {
      lyrics = worker;
      LyricsRun.run(
          store,
          t -> worker.transcribe(root.resolve(t.path())),
          () -> wanted,
          status,
          () -> transcribing.get() && mine == round.get(),
          changed);
    } finally {
      if (mine == round.get()) transcribing.set(false);
    }
  }
}

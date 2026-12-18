package com.platines.desktop;

import com.platines.core.Lyrics;
import com.platines.core.LyricsRun;
import com.platines.core.Progress;
import com.platines.core.Track;
import com.platines.core.analysis.AnalysisRun;
import com.platines.core.tags.TagValues;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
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
  private final AtomicBoolean tagging = new AtomicBoolean();
  // Change à chaque arrêt : un travail d'avant l'arrêt ne doit pas repartir avec le suivant.
  private final AtomicInteger round = new AtomicInteger();
  private volatile LyricsWorker lyrics;
  private final Deque<Redo> redos = new ConcurrentLinkedDeque<>();

  /** Où en est une relance. Les fractions vont de 0 à 1 ; appelé sur un fil de fond. */
  public interface Follow {
    /** Elle attend : le morceau de la bibliothèque en cours en est là. */
    void waiting(double other);

    /** Elle travaille ; -1 tant que le modèle se charge et que la langue se cherche. */
    void running(double done);
  }

  /** Une retranscription demandée pour un morceau, dans une langue donnée. */
  private record Redo(Track track, String language, Follow follow, Consumer<Lyrics> done) {}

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

  public boolean tagging() {
    return tagging.get();
  }

  public void stopTagging() {
    tagging.set(false);
  }

  /**
   * Écrit BPM, tonalité et volume dans les fichiers de ces morceaux, sauf ceux de {@code busy}. Sur
   * le même fil que le scan : ils ne peuvent pas se croiser.
   */
  public void writeTags(List<Track> tracks, Set<Long> busy) {
    if (!tagging.compareAndSet(false, true)) return;
    submit(() -> runTags(tracks, busy));
  }

  private void runTags(List<Track> tracks, Set<Long> busy)
      throws IOException, InterruptedException {
    int[] count = new int[TagFile.Outcome.values().length];
    try {
      for (int i = 0; i < tracks.size() && tagging.get(); i++) {
        Track t = tracks.get(i);
        status.accept(new Progress.Tagging(i + 1, tracks.size(), t.title()));
        Path file = root.resolve(t.path());
        TagFile.Outcome done =
            busy.contains(t.id()) ? TagFile.Outcome.SKIPPED : TagFile.write(file, TagValues.of(t));
        if (done == TagFile.Outcome.WRITTEN)
          store.fileRewritten(
              t.path(), Files.size(file), Files.getLastModifiedTime(file).toMillis());
        count[done.ordinal()]++;
      }
    } finally {
      tagging.set(false);
      status.accept(new Progress.Tagged(count[0], count[1], count[2], count[3]));
    }
  }

  /**
   * Retranscrit ce morceau ({@code language} vide : détectée). {@code done} reçoit le résultat, sur
   * un fil de fond ; rien n'est enregistré. Passe avant le reste de la bibliothèque. Renvoie de
   * quoi annuler tant que ça n'a pas commencé.
   */
  public Runnable redo(Track track, String language, Follow follow, Consumer<Lyrics> done) {
    Redo redo = new Redo(track, language, follow, done);
    redos.add(redo);
    // Si la bibliothèque est en cours, la demande passe entre deux morceaux ; sinon ce travail-ci
    // la prend.
    submit(
        lyricist,
        () -> {
          if (redos.isEmpty()) return;
          try (LyricsWorker worker = new LyricsWorker()) {
            redoWith(worker);
          }
        });
    return () -> redos.remove(redo);
  }

  private void redoWith(LyricsWorker worker) throws IOException {
    for (Redo r = redos.poll(); r != null; r = redos.poll()) {
      status.accept(new Progress.Transcribing(1, 1, r.track().title(), -1));
      try {
        r.follow().running(-1);
        r.done()
            .accept(
                worker.transcribe(
                    root.resolve(r.track().path()), r.language(), r.follow()::running));
      } catch (IOException e) {
        // Arrêt demandé : on la garde pour le travail suivant. Sinon c'est un échec.
        if (worker.isClosed()) redos.addFirst(r);
        else r.done().accept(Lyrics.FAILED);
        throw e;
      }
    }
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
    tagging.set(false);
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
          t -> {
            redoWith(worker);
            return worker.transcribe(
                root.resolve(t.path()), "", done -> redos.forEach(r -> r.follow().waiting(done)));
          },
          () -> wanted,
          status,
          () -> transcribing.get() && mine == round.get(),
          changed);
    } finally {
      if (mine == round.get()) transcribing.set(false);
    }
  }
}

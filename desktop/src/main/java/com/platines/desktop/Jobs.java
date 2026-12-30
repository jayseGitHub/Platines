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
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
  private final AtomicBoolean separating = new AtomicBoolean();
  // Change à chaque arrêt : un travail d'avant l'arrêt ne doit pas repartir avec le suivant.
  private final AtomicInteger analysisRound = new AtomicInteger();
  private final AtomicInteger lyricsRound = new AtomicInteger();
  private final AtomicInteger stemsRound = new AtomicInteger();
  private volatile LyricsWorker lyrics;
  private volatile StemsWorker stems;
  private final Deque<Redo> redos = new ConcurrentLinkedDeque<>();
  // Les morceaux demandés au clic droit : ils passent devant le reste de la bibliothèque.
  private final Map<Long, Track> toSeparate = Collections.synchronizedMap(new LinkedHashMap<>());
  private volatile boolean wholeLibrary;
  private final AtomicBoolean stemsScheduled = new AtomicBoolean();
  private final AtomicInteger stemsDone = new AtomicInteger();
  private final AtomicInteger stemsFailed = new AtomicInteger();
  private volatile int stemsTotal;
  // Ce qui suit ne sert qu'au fil des paroles et des pistes.
  private final List<Long> failedInARow = new ArrayList<>();
  private double stemsSpent, stemsHeard;
  Supplier<StemsWorker> separators = StemsWorker::new;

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
    if (store.tracks().stream().anyMatch(t -> t.analysis().isEmpty())) startAnalysis();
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
          restStems();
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

  public boolean analysing() {
    return analysing.get();
  }

  public boolean transcribing() {
    return transcribing.get();
  }

  public boolean separating() {
    return separating.get();
  }

  /** Les morceaux dont on attend les paroles en premier : ceux des platines, puis des files. */
  public void want(List<Long> ids) {
    wanted = List.copyOf(ids);
  }

  /** Arrête tout, à la fermeture. */
  public void stop() {
    stopAnalysis();
    stopLyrics();
    stopSeparation();
    tagging.set(false);
  }

  /** Lance l'analyse (BPM, tonalité, volume) de ce qui manque, ou l'arrête si elle tourne. */
  public void analyse() {
    if (analysing()) stopAnalysis();
    else startAnalysis();
  }

  private void startAnalysis() {
    if (!analysing.compareAndSet(false, true)) return;
    int mine = analysisRound.get();
    submit(analyser, () -> runAnalysis(mine));
  }

  private void stopAnalysis() {
    analysing.set(false);
    analysisRound.incrementAndGet();
  }

  /** Lance les paroles de ce qui manque, ou les arrête si elles tournent. */
  public void transcribe() {
    if (transcribing()) {
      stopLyrics();
    } else if (LyricsWorker.available() && transcribing.compareAndSet(false, true)) {
      int mine = lyricsRound.get();
      submit(lyricist, () -> runLyrics(mine));
    }
  }

  private void stopLyrics() {
    transcribing.set(false);
    lyricsRound.incrementAndGet();
    LyricsWorker worker = lyrics;
    if (worker != null) worker.close();
  }

  // Autant d'échecs à la suite : ce n'est plus le morceau, c'est la séparation qui ne marche pas.
  private static final int FAILURES = 3;

  /**
   * Sépare les pistes de ces morceaux, sauf ceux qui les ont déjà ; ils passent devant le reste.
   * Sur le même fil que les paroles : la mémoire ne suffit pas pour les deux à la fois.
   */
  public void separate(List<Track> tracks) {
    Set<Long> ready = Stems.ready(store);
    synchronized (toSeparate) {
      for (Track t : tracks) if (!ready.contains(t.id())) toSeparate.putIfAbsent(t.id(), t);
      if (!toSeparate.isEmpty()) startStems();
    }
  }

  /** Sépare toute la bibliothèque : les platines et les files d'abord. */
  public void separateLibrary() {
    synchronized (toSeparate) {
      wholeLibrary = true;
      startStems();
    }
  }

  private void startStems() {
    if (separating.compareAndSet(false, true)) {
      stemsDone.set(0);
      stemsFailed.set(0);
      stemsTotal = 0;
    }
    scheduleStems();
  }

  // Une seule tâche en attente : elle sépare un morceau, puis se remet à la suite, pour laisser
  // passer les paroles demandées entre-temps.
  private void scheduleStems() {
    if (stemsScheduled.compareAndSet(false, true))
      submit(
          lyricist,
          () -> {
            stemsScheduled.set(false);
            if (!separating.get()) return;
            separateOne();
            if (separating.get()) scheduleStems();
          });
  }

  public void stopSeparation() {
    synchronized (toSeparate) {
      if (!separating.get()) return;
      stemsRound.incrementAndGet();
      endStems();
    }
    status.accept(new Progress.SeparationStopped(stemsDone.get(), stemsTotal));
    changed.run();
  }

  private void endStems() {
    separating.set(false);
    wholeLibrary = false;
    toSeparate.clear();
    StemsWorker worker = stems;
    if (worker != null) worker.close();
    stems = null;
    Stems.cleanUp();
  }

  public void deleteStems() {
    stopSeparation();
    submit(() -> Stems.deleteAll(store));
  }

  /**
   * Ce qui reste à séparer, dans l'ordre : le clic droit, puis, pour toute la bibliothèque, les
   * platines et les files, puis le reste. Les échecs ne sont repris qu'à la demande.
   */
  private List<Track> remaining() {
    Map<Long, Track> left = new LinkedHashMap<>();
    synchronized (toSeparate) {
      left.putAll(toSeparate);
    }
    if (wholeLibrary) {
      Set<Long> skip = new HashSet<>(Stems.ready(store));
      skip.addAll(store.failedStems());
      Map<Long, Track> rest = new LinkedHashMap<>();
      for (Track t : store.tracks()) if (!skip.contains(t.id())) rest.put(t.id(), t);
      for (long id : wanted) {
        Track t = rest.get(id);
        if (t != null) left.putIfAbsent(id, t);
      }
      rest.forEach(left::putIfAbsent);
    }
    return new ArrayList<>(left.values());
  }

  // Une séparation demandée au clic droit passe entre deux morceaux des paroles, qui lui rendent la
  // place. Hors du temps qu'elles mesurent pour annoncer ce qu'il reste.
  private void separateBetween(LyricsWorker words) {
    try {
      // Une retranscription demandée reprend la main avant la demande suivante.
      while (!toSeparate.isEmpty() && separating.get() && redos.isEmpty()) {
        words.rest();
        separateOne();
      }
      restStems();
    } catch (IOException e) {
      status.accept(new Progress.Failed(e));
    }
  }

  // Le modèle des pistes rend sa mémoire avant qu'on charge celui des paroles.
  private void restStems() {
    StemsWorker worker = stems;
    if (worker != null) worker.rest();
  }

  /** Sépare le morceau suivant, et clôt la série quand il n'y en a plus. */
  private void separateOne() throws IOException {
    int mine = stemsRound.get();
    BooleanSupplier go = () -> separating.get() && mine == stemsRound.get();
    List<Track> left = remaining();
    if (!go.getAsBoolean() || finishedStems(left.isEmpty())) return;
    if (left.isEmpty()) return;
    Track t = left.get(0);
    int current = stemsDone.get() + stemsFailed.get() + 1;
    int total = current - 1 + left.size();
    stemsTotal = total;
    double hours =
        stemsHeard > 0
            ? left.stream().mapToDouble(Track::duration).sum() * stemsSpent / stemsHeard / 3600
            : -1;
    String title = t.title();
    status.accept(new Progress.Separating(current, total, title, 0, hours));
    long start = System.nanoTime();
    boolean ok;
    try {
      if (stems == null || stems.isClosed()) {
        Stems.cleanUp();
        failedInARow.clear();
        stems = separators.get();
      }
      ok =
          stems.separate(
              root.resolve(t.path()),
              Stems.file(t.id()),
              t.duration(),
              f -> {
                status.accept(new Progress.Separating(current, total, title, f, hours));
                redos.forEach(r -> r.follow().waiting(f));
              });
    } catch (IOException | RuntimeException e) {
      // Arrêté à la demande, ou le script ne se lance pas : on ne note rien.
      if (!go.getAsBoolean()) return;
      endStems();
      throw e;
    }
    if (!go.getAsBoolean()) return;
    stemsSpent += (System.nanoTime() - start) / 1e9;
    stemsHeard += t.duration();
    store.saveStems(t.id(), !ok);
    toSeparate.remove(t.id());
    if (ok) {
      stemsDone.incrementAndGet();
      failedInARow.clear();
    } else {
      stemsFailed.incrementAndGet();
      failedInARow.add(t.id());
      if (failedInARow.size() >= FAILURES) {
        store.forgetStems(failedInARow);
        endStems();
        throw new UserException("stems.broken", FAILURES);
      }
    }
    finishedStems(left.size() == 1);
  }

  /** S'il ne reste rien, ni demande arrivée entre-temps : annonce la fin et rend la mémoire. */
  private boolean finishedStems(boolean nothingLeft) {
    synchronized (toSeparate) {
      if (!nothingLeft || !toSeparate.isEmpty() || !separating.get()) return false;
      endStems();
    }
    status.accept(new Progress.SeparationDone(stemsDone.get(), stemsFailed.get()));
    changed.run();
    return true;
  }

  private void runAnalysis(int mine) throws InterruptedException {
    changed.run();
    try {
      AnalysisRun.run(
          store,
          t -> AnalysisJob.analyse(root.resolve(t.path())),
          status,
          () -> analysing.get() && mine == analysisRound.get(),
          changed);
    } finally {
      if (mine == analysisRound.get()) analysing.set(false);
    }
  }

  private void runLyrics(int mine) throws IOException, InterruptedException {
    if (mine != lyricsRound.get()) return;
    restStems();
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
          () -> transcribing.get() && mine == lyricsRound.get(),
          () -> {
            changed.run();
            separateBetween(worker);
          });
    } finally {
      if (mine == lyricsRound.get()) transcribing.set(false);
    }
  }
}

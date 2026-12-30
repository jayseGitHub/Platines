package com.platines.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Progress;
import com.platines.core.Track;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Les pistes séparées, sans Python ni modèle. */
public class StemsTest {
  @TempDir Path tmp;

  private String before;

  @BeforeEach
  public void ownFolder() {
    before = System.getProperty("platines.pistes");
    System.setProperty("platines.pistes", tmp.resolve("pistes").toString());
  }

  @AfterEach
  public void giveItBack() {
    System.setProperty("platines.pistes", before);
  }

  private static BufferedReader says(String answers) {
    return new BufferedReader(new StringReader(answers));
  }

  @Test
  public void theScriptAnswersAreRead() throws IOException {
    List<Double> seen = new ArrayList<>();
    assertTrue(StemsWorker.read(says("P\t0.25\nP\t1.000\nOK\n"), seen::add));
    assertEquals(List.of(0.25, 1.0), seen);
    assertFalse(StemsWorker.read(says("ERR\taucun son\n"), seen::add));
    assertThrows(IOException.class, () -> StemsWorker.read(says("P\t0.5\n"), seen::add));
  }

  private SqliteStore store() {
    return new SqliteStore(tmp.resolve("platines.db"));
  }

  private static long put(SqliteStore s, String path, long size) {
    s.putFile(path, size, 1, "", path, "", 200);
    return s.idOf(path);
  }

  private void write(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, "x");
  }

  @Test
  public void stemsAreReadyWhileTheFileAndItsNoteAreThere() throws IOException {
    try (SqliteStore s = store()) {
      long a = put(s, "a.mp3", 10), b = put(s, "b.mp3", 10), c = put(s, "c.mp3", 10);
      s.saveStems(a, false);
      s.saveStems(b, false);
      s.saveStems(c, true);
      write(Stems.file(a));
      write(Stems.file(c));
      // b a sa note mais plus son fichier ; c a échoué.
      assertEquals(Set.of(a), Stems.ready(s));

      // Des étiquettes écrites par Platines : le son n'a pas changé.
      s.fileRewritten("a.mp3", 11, 2);
      assertEquals(Set.of(a), Stems.ready(s));
      // Un fichier remplacé : ses anciennes pistes ne valent plus.
      put(s, "a.mp3", 12);
      assertEquals(Set.of(), Stems.ready(s));
    }
  }

  @Test
  public void aFileWithoutNoteIsNotTrusted() throws IOException {
    try (SqliteStore s = store()) {
      // Une base refaite redonne les mêmes numéros à d'autres morceaux.
      long a = put(s, "a.mp3", 10);
      write(Stems.file(a));
      assertEquals(Set.of(), Stems.ready(s));
    }
  }

  @Test
  public void deletingTakesTheStemsAndLeavesTheModel() throws IOException {
    try (SqliteStore s = store()) {
      long a = put(s, "a.mp3", 10);
      s.saveStems(a, false);
      Path home = StemsWorker.home();
      Path model = home.resolve(StemsWorker.MODEL), partial = home.resolve("9.ogg.partiel");
      write(Stems.file(a));
      write(model);
      write(partial);
      write(home.resolve("chanson.ogg"));
      assertEquals(1, Stems.count());
      assertEquals(1, Stems.bytes());

      Stems.deleteAll(s);

      assertFalse(Files.exists(Stems.file(a)));
      assertFalse(Files.exists(partial));
      assertTrue(Files.exists(model));
      assertTrue(Files.exists(home.resolve("chanson.ogg")));
      assertTrue(s.stems().isEmpty());
    }
  }

  @Test
  public void withoutPythonNothingIsMarkedAsFailed() throws Exception {
    Files.createDirectories(StemsWorker.home());
    try (SqliteStore s = store()) {
      put(s, "a.mp3", 10);
      Track a = s.tracks().get(0);
      CountDownLatch failed = new CountDownLatch(1);
      Jobs jobs =
          new Jobs(
              s,
              tmp,
              p -> {
                if (p instanceof Progress.Failed) failed.countDown();
              },
              () -> {});
      jobs.separate(List.of(a));

      assertTrue(failed.await(30, TimeUnit.SECONDS));
      for (int i = 0; i < 300 && jobs.separating(); i++) Thread.sleep(10);
      assertFalse(jobs.separating());
      assertTrue(s.stems().isEmpty());
      assertFalse(jobs.analysing());
      assertFalse(jobs.transcribing());
    }
  }

  /** Une séparation qui note les morceaux reçus, sans Python. */
  private class Fake extends StemsWorker {
    final List<String> seen = new CopyOnWriteArrayList<>();
    Predicate<String> works = name -> true;
    Runnable first = () -> {};

    @Override
    boolean separate(Path source, Path target, double seconds, DoubleConsumer progress)
        throws IOException {
      String name = source.getFileName().toString();
      seen.add(name);
      if (seen.size() == 1) first.run();
      if (!works.test(name)) return false;
      write(target);
      return true;
    }
  }

  private Jobs jobs(SqliteStore s, Fake fake, List<Progress> said) {
    Jobs jobs = new Jobs(s, tmp, said::add, () -> {});
    jobs.separators = () -> fake;
    return jobs;
  }

  private static void finish(Jobs jobs) throws InterruptedException {
    for (int i = 0; i < 3000 && jobs.separating(); i++) Thread.sleep(10);
    assertFalse(jobs.separating());
    Thread.sleep(50); // le message de fin suit
  }

  @Test
  public void theWholeLibraryStartsWithWhatIsAboutToPlay() throws Exception {
    try (SqliteStore s = store()) {
      for (String name : List.of("a", "b", "c", "d")) put(s, name + ".mp3", 10);
      Fake fake = new Fake();
      List<Progress> said = new CopyOnWriteArrayList<>();
      Jobs jobs = jobs(s, fake, said);
      jobs.want(List.of(s.idOf("c.mp3")));
      // Un clic droit en cours de route passe devant.
      Track d = s.tracks().get(3);
      fake.first = () -> jobs.separate(List.of(d));

      jobs.separateLibrary();
      finish(jobs);

      assertEquals(List.of("c.mp3", "d.mp3", "a.mp3", "b.mp3"), fake.seen);
      assertEquals(4, Stems.ready(s).size());
      assertEquals(new Progress.SeparationDone(4, 0), said.getLast());
    }
  }

  @Test
  public void aFailureIsOnlyRetriedOnRequest() throws Exception {
    try (SqliteStore s = store()) {
      long a = put(s, "a.mp3", 10);
      put(s, "b.mp3", 10);
      Fake fake = new Fake();
      fake.works = name -> !name.equals("a.mp3");
      Jobs jobs = jobs(s, fake, new CopyOnWriteArrayList<>());
      jobs.separateLibrary();
      finish(jobs);
      assertEquals(Set.of(a), s.failedStems());

      jobs.separateLibrary();
      finish(jobs);
      assertEquals(List.of("a.mp3", "b.mp3"), fake.seen);

      fake.works = name -> true;
      jobs.separate(List.of(s.tracks().get(0)));
      finish(jobs);
      assertEquals(Set.of(), s.failedStems());
      assertEquals(2, Stems.ready(s).size());
    }
  }

  @Test
  public void separationStopsWhenEverythingFails() throws Exception {
    try (SqliteStore s = store()) {
      for (String name : List.of("a", "b", "c", "d", "e")) put(s, name + ".mp3", 10);
      Fake fake = new Fake();
      fake.works = name -> false;
      List<Progress> said = new CopyOnWriteArrayList<>();
      Jobs jobs = jobs(s, fake, said);
      jobs.separateLibrary();
      finish(jobs);

      assertEquals(3, fake.seen.size());
      // Rien n'est retenu contre ces morceaux : la panne n'est pas la leur.
      assertEquals(Set.of(), s.failedStems());
      assertTrue(said.getLast() instanceof Progress.Failed);
    }
  }
}

package com.platines.desktop;

import com.platines.core.Progress;
import com.platines.core.Track;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parcourt le dossier de musique et inscrit les fichiers nouveaux ou modifiés. */
final class Scanner {
  private static final Set<String> EXTENSIONS =
      Set.of("mp3", "ogg", "oga", "opus", "flac", "m4a", "aac", "wav", "wma");

  private Scanner() {}

  /** Chemin tel qu'il est enregistré : relatif au dossier Music s'il est dedans, complet sinon. */
  static String stored(Path root, Path file) {
    Path base = root.toAbsolutePath().normalize(), f = file.toAbsolutePath().normalize();
    return (f.startsWith(base) ? base.relativize(f) : f).toString().replace('\\', '/');
  }

  /** Dossiers ajoutés en plus du dossier Music. */
  static List<Path> folders(SqliteStore store) {
    return store.setting("folders", "").lines().filter(l -> !l.isBlank()).map(Path::of).toList();
  }

  /** Ajoute des dossiers (surveillés ensuite à chaque scan) et des morceaux isolés, puis scanne. */
  static void add(Path root, List<Path> paths, SqliteStore store, Consumer<Progress> status)
      throws IOException {
    List<Path> folders = new ArrayList<>(folders(store));
    List<Path> singles = new ArrayList<>();
    for (Path given : paths) {
      Path path = given.toAbsolutePath().normalize();
      if (Files.isDirectory(path)) {
        boolean covered =
            path.startsWith(root.toAbsolutePath().normalize())
                || folders.stream().anyMatch(path::startsWith);
        if (!covered) folders.add(path);
      } else if (Files.isRegularFile(path) && isAudio(path)) singles.add(path);
    }
    store.setSetting("folders", String.join("\n", folders.stream().map(Path::toString).toList()));
    scan(root, singles, store, status);
  }

  static void scan(Path root, SqliteStore store, Consumer<Progress> status) throws IOException {
    scan(root, List.of(), store, status);
  }

  private static void scan(
      Path root, List<Path> singles, SqliteStore store, Consumer<Progress> status)
      throws IOException {
    if (!Files.isDirectory(root)) throw new UserException("error.folderMissing", root);
    List<Path> found = new ArrayList<>(singles);
    // Les enregistrements de sessions Mixxx ne sont pas des morceaux.
    walk(root, root.resolve("Mixxx"), found);
    List<Path> folders = folders(store);
    for (Path folder : folders) if (Files.isDirectory(folder)) walk(folder, null, found);

    Set<String> seen = new HashSet<>();
    List<Path> todo = new ArrayList<>();
    for (Path f : found) {
      String path = stored(root, f);
      if (!seen.add(Track.key(path))) continue;
      long[] known = store.fileState(path);
      if (known == null
          || known[0] != Files.size(f)
          || known[1] != Files.getLastModifiedTime(f).toMillis()) todo.add(f);
    }
    for (String path : store.knownPaths()) {
      if (seen.contains(Track.key(path))) continue;
      Path file = root.resolve(path);
      // Un morceau ajouté seul n'est dans aucun dossier parcouru ; un disque débranché peut
      // revenir.
      boolean unplugged =
          folders.stream().anyMatch(d -> !Files.isDirectory(d) && file.startsWith(d));
      if (!Files.isRegularFile(file) && !unplugged) store.markMissing(path);
    }

    ExecutorService pool = Executors.newFixedThreadPool(4);
    int[] done = {0};
    for (Path f : todo)
      pool.execute(
          () -> {
            try {
              probe(root, f, store);
            } catch (IOException | InterruptedException | RuntimeException e) {
              System.err.println("Scan : " + f + " : " + e);
            }
            synchronized (done) {
              if (++done[0] % 25 == 0) status.accept(new Progress.Scanning(done[0], todo.size()));
            }
          });
    pool.shutdown();
    try {
      pool.awaitTermination(1, TimeUnit.HOURS);
    } catch (InterruptedException e) {
      pool.shutdownNow();
      Thread.currentThread().interrupt();
    }
    status.accept(new Progress.Scanned(seen.size(), todo.size()));
  }

  private static void walk(Path dir, Path skip, List<Path> into) throws IOException {
    Files.walkFileTree(
        dir,
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
            return d.equals(skip) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
            if (attrs.isRegularFile() && isAudio(f)) into.add(f);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path f, IOException e) {
            return FileVisitResult.CONTINUE; // dossier protégé : on passe au reste
          }
        });
  }

  private static boolean isAudio(Path file) {
    return EXTENSIONS.contains(extension(file));
  }

  record Tags(String artist, String title, String album, double duration) {}

  private static final Pattern DURATION =
      Pattern.compile("^\\s*Duration: (\\d+):(\\d\\d):(\\d\\d(?:\\.\\d+)?)");
  private static final Pattern TAG = Pattern.compile("^\\s{4,}(\\S[^:]*?)\\s*: (.*)$");

  /**
   * Lit tags et durée dans la description qu'affiche {@code ffmpeg -i}. Les tags sont au niveau du
   * fichier (mp3) ou du flux audio (ogg) ; ceux d'une pochette ou d'un chapitre sont ignorés.
   */
  static Tags parse(String description) {
    String artist = "", title = "", album = "";
    double duration = 0;
    boolean wanted = true;
    for (String line : description.split("\\R")) {
      String head = line.stripLeading();
      if (head.startsWith("Stream #")) {
        wanted = head.contains("Audio:");
        continue;
      }
      if (head.startsWith("Chapter")) {
        wanted = false;
        continue;
      }
      Matcher d = DURATION.matcher(line);
      if (d.find()) {
        duration =
            Integer.parseInt(d.group(1)) * 3600
                + Integer.parseInt(d.group(2)) * 60
                + Double.parseDouble(d.group(3));
        continue;
      }
      Matcher m = TAG.matcher(line);
      if (!wanted || !m.matches()) continue;
      String v = m.group(2).trim();
      switch (m.group(1).toLowerCase(Locale.ROOT)) {
        case "artist" -> artist = artist.isEmpty() ? v : artist;
        case "title" -> title = title.isEmpty() ? v : title;
        case "album" -> album = album.isEmpty() ? v : album;
        default -> {}
      }
    }
    return new Tags(artist, title, album, duration);
  }

  private static void probe(Path root, Path f, SqliteStore store)
      throws IOException, InterruptedException {
    // Sans fichier de sortie, ffmpeg décrit l'entrée sur sa sortie d'erreur puis s'arrête.
    Process p =
        new ProcessBuilder(
                System.getProperty("platines.ffmpeg", "ffmpeg"),
                "-nostdin",
                "-hide_banner",
                "-i",
                f.toString())
            .redirectErrorStream(true)
            .start();
    String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    p.waitFor();
    Tags t = parse(out);
    String title =
        t.title().isEmpty() ? f.getFileName().toString().replaceFirst("\\.[^.]+$", "") : t.title();
    store.putFile(
        stored(root, f),
        Files.size(f),
        Files.getLastModifiedTime(f).toMillis(),
        t.artist(),
        title,
        t.album(),
        t.duration());
  }

  private static String extension(Path p) {
    String name = p.getFileName().toString();
    return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
  }
}

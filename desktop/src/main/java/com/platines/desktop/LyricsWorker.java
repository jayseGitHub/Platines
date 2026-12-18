package com.platines.desktop;

import com.platines.core.Lyrics;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleConsumer;

/**
 * faster-whisper dans un processus Python qui garde son modèle chargé d'un morceau à l'autre. Il
 * reçoit par ligne une langue (vide : détectée) et un chemin, et répond des lignes {@code S début
 * fin texte}, puis {@code OK}, ou {@code ERR message}, avec en route des lignes {@code P fraction}.
 * Python et ses paquets sont installés à part, dans {@link #home()}.
 */
public final class LyricsWorker implements AutoCloseable {
  private static final Set<Process> running = ConcurrentHashMap.newKeySet();

  static {
    Runtime.getRuntime().addShutdownHook(new Thread(() -> running.forEach(LyricsWorker::kill)));
  }

  private Process process;
  private BufferedReader answers;
  private Writer requests;
  private boolean closed;

  static Path home() {
    String set = System.getProperty("platines.paroles");
    if (set != null) return Path.of(set);
    String local = System.getenv("LOCALAPPDATA");
    return Path.of(local == null ? System.getProperty("user.home") : local, "Platines", "paroles");
  }

  private static Path python() {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    return home().resolve(windows ? "venv/Scripts/python.exe" : "venv/bin/python");
  }

  public static boolean available() {
    return Files.isRegularFile(python());
  }

  /** Les paroles du morceau ; {@link Lyrics#FAILED} s'il ne se laisse pas transcrire. */
  Lyrics transcribe(Path file, String language, DoubleConsumer progress) throws IOException {
    start();
    try {
      requests.write(language + "\t" + file + "\n");
      requests.flush();
      return read(answers, progress);
    } catch (IOException e) {
      if (isClosed()) throw e;
      // Mort sur ce morceau (mémoire, fichier tordu) : on le marque, le suivant repart à neuf.
      stop();
      return Lyrics.FAILED;
    }
  }

  static Lyrics read(BufferedReader in, DoubleConsumer progress) throws IOException {
    List<Lyrics.Line> lines = new ArrayList<>();
    for (String row = in.readLine(); row != null; row = in.readLine()) {
      if (row.equals("OK")) return new Lyrics(false, List.copyOf(lines));
      if (row.startsWith("ERR")) return Lyrics.FAILED;
      if (row.startsWith("P\t")) {
        progress.accept(Double.parseDouble(row.substring(2)));
        continue;
      }
      String[] part = row.split("\t", 4);
      if (part.length == 4 && part[0].equals("S"))
        lines.add(
            new Lyrics.Line(Double.parseDouble(part[1]), Double.parseDouble(part[2]), part[3]));
    }
    throw new IOException("Le transcripteur s'est arrêté");
  }

  synchronized boolean isClosed() {
    return closed;
  }

  private synchronized void start() throws IOException {
    if (closed) throw new IOException("Arrêté");
    if (process != null) return;
    Path script = home().resolve("worker.py");
    try (InputStream in = LyricsWorker.class.getResourceAsStream("/paroles/worker.py")) {
      Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
    }
    ProcessBuilder builder =
        new ProcessBuilder(python().toString(), "-I", "-X", "utf8", script.toString())
            .redirectError(home().resolve("worker.log").toFile());
    builder.environment().put("PLATINES_FFMPEG", System.getProperty("platines.ffmpeg", "ffmpeg"));
    process = builder.start();
    running.add(process);
    answers =
        new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
    requests = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
  }

  private synchronized void stop() {
    if (process == null) return;
    kill(process);
    running.remove(process);
    process = null;
  }

  // Le python.exe d'un venv Windows n'est qu'un lanceur : il faut arrêter aussi ses enfants.
  private static void kill(Process p) {
    p.descendants().forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
  }

  @Override
  public synchronized void close() {
    closed = true;
    stop();
  }
}

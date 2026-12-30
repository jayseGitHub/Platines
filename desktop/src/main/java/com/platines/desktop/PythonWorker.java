package com.platines.desktop;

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
import java.util.concurrent.TimeUnit;

/**
 * Un script Python fourni avec Platines, lancé au premier besoin et gardé d'une demande à l'autre :
 * une ligne par demande, les réponses ligne à ligne. Il tourne avec le Python du transcripteur de
 * paroles, installé à part.
 */
abstract class PythonWorker implements AutoCloseable {
  private static final Set<Process> running = ConcurrentHashMap.newKeySet();

  static {
    Runtime.getRuntime().addShutdownHook(new Thread(() -> running.forEach(PythonWorker::kill)));
  }

  private final Path folder;
  private final String resource;
  private final List<String> arguments;
  private Process process;
  private BufferedReader answers;
  private Writer requests;
  private boolean closed;

  /**
   * @param folder où recopier le script et écrire son journal
   * @param resource le script, dans les ressources
   */
  PythonWorker(Path folder, String resource, String... arguments) {
    this.folder = folder;
    this.resource = resource;
    this.arguments = List.of(arguments);
  }

  static Path python() {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    return LyricsWorker.home().resolve(windows ? "venv/Scripts/python.exe" : "venv/bin/python");
  }

  /** Lance le script s'il ne tourne pas. */
  synchronized void start() throws IOException {
    if (closed) throw new IOException("Arrêté");
    if (process != null) return;
    String name = resource.substring(resource.lastIndexOf('/') + 1);
    Path script = folder.resolve(name);
    try (InputStream in = PythonWorker.class.getResourceAsStream(resource)) {
      Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
    }
    List<String> command =
        new ArrayList<>(List.of(python().toString(), "-I", "-X", "utf8", script.toString()));
    command.addAll(arguments);
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .redirectError(folder.resolve(name.replace(".py", ".log")).toFile());
    builder.environment().put("PLATINES_FFMPEG", Places.ffmpeg());
    process = builder.start();
    running.add(process);
    answers =
        new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
    requests = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
  }

  /** Envoie une demande au script lancé ; rend de quoi lire ses réponses. */
  BufferedReader send(String request) throws IOException {
    Writer to;
    BufferedReader from;
    synchronized (this) {
      if (process == null) throw new IOException("Arrêté");
      to = requests;
      from = answers;
    }
    to.write(request + "\n");
    to.flush();
    return from;
  }

  synchronized boolean isClosed() {
    return closed;
  }

  /** Arrête le processus pour rendre la mémoire ; il repartira à la prochaine demande. */
  synchronized void rest() {
    if (process == null) return;
    kill(process);
    running.remove(process);
    process = null;
  }

  // Le python.exe d'un venv Windows n'est qu'un lanceur : il faut arrêter aussi ses enfants.
  private static void kill(Process p) {
    List<ProcessHandle> children = p.descendants().toList();
    children.forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
    // On attend leur fin : sous Windows, un fichier qu'ils écrivent ne s'efface pas avant.
    children.forEach(c -> c.onExit().completeOnTimeout(c, 5, TimeUnit.SECONDS).join());
  }

  @Override
  public synchronized void close() {
    closed = true;
    rest();
  }
}

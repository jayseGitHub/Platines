package com.platines.desktop;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Les fichiers des pistes séparées : un {@code <numéro du morceau>.ogg} par morceau, hors de la
 * base et hors du dossier de musique. La base retient lesquels valent encore.
 */
public final class Stems {
  private Stems() {}

  public static Path file(long trackId) {
    return StemsWorker.home().resolve(trackId + ".ogg");
  }

  /** Les morceaux dont les pistes sont prêtes : notés dans la base, et le fichier est là. */
  public static Set<Long> ready(SqliteStore store) {
    // Le dossier n'est lu qu'une fois : la bibliothèque peut avoir des milliers de morceaux.
    Set<String> present =
        files(".ogg").stream().map(f -> f.getFileName().toString()).collect(Collectors.toSet());
    return store.stems().stream()
        .filter(id -> present.contains(id + ".ogg"))
        .collect(Collectors.toSet());
  }

  /** La place prise par les pistes, en octets. */
  public static long bytes() {
    return files(".ogg").stream().mapToLong(f -> f.toFile().length()).sum();
  }

  public static int count() {
    return files(".ogg").size();
  }

  /** Efface les pistes, et elles seules : le modèle reste. */
  static void deleteAll(SqliteStore store) throws IOException {
    // Un fichier encore en lecture reste là, sans note dans la base : il ne servira plus.
    for (Path f : files(".ogg")) f.toFile().delete();
    cleanUp();
    store.clearStems();
  }

  /** Les restes d'une séparation arrêtée en route ; un fichier encore tenu attendra. */
  static void cleanUp() {
    for (Path f : files(".ogg.partiel")) delete(f);
  }

  // Sous Windows, le fichier d'un processus arrêté reste tenu encore un instant.
  private static void delete(Path file) {
    for (int i = 0; i < 20 && !file.toFile().delete() && Files.exists(file); i++)
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
  }

  private static List<Path> files(String suffix) {
    Path home = StemsWorker.home();
    if (!Files.isDirectory(home)) return List.of();
    try (Stream<Path> all = Files.list(home)) {
      return all.filter(f -> f.getFileName().toString().matches("\\d+\\Q" + suffix + "\\E"))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

package com.platines.desktop;

import com.platines.core.tags.TagValues;
import com.platines.core.tags.TagWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Écrit les tags d'un fichier sans risquer l'original : on prépare une copie à côté, ffmpeg vérifie
 * que son audio est identique, et seulement alors elle prend sa place.
 */
final class TagFile {
  enum Outcome {
    WRITTEN,
    UNCHANGED,
    SKIPPED,
    FAILED
  }

  private TagFile() {}

  static Outcome write(Path file, TagValues values) throws InterruptedException {
    String name = file.getFileName().toString();
    if (values.isEmpty() || !TagWriter.supports(name)) return Outcome.SKIPPED;
    Path copy = null;
    try {
      long size = Files.size(file);
      var modified = Files.getLastModifiedTime(file);
      byte[] changed = TagWriter.rewrite(name, Files.readAllBytes(file), values);
      if (changed == null) return Outcome.UNCHANGED;
      // Pas d'extension audio : un scan ne doit pas prendre la copie pour un morceau.
      copy = Files.createTempFile(file.getParent(), ".platines-", ".tmp");
      Files.write(copy, changed);
      String format = name.substring(name.length() - 3).toLowerCase(java.util.Locale.ROOT);
      if (!audioHash(file, format).equals(audioHash(copy, format)))
        throw new IOException("L'audio de la copie diffère");
      if (Files.size(file) != size || !Files.getLastModifiedTime(file).equals(modified))
        throw new IOException("Le fichier a changé pendant l'écriture");
      Files.move(copy, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      copy = null;
      return Outcome.WRITTEN;
    } catch (IOException e) {
      System.err.println("Tags non écrits, " + file + " : " + e.getMessage());
      return Outcome.FAILED;
    } finally {
      if (copy != null)
        try {
          Files.deleteIfExists(copy);
        } catch (IOException e) {
          System.err.println("Copie de travail restée : " + copy);
        }
    }
  }

  /** Empreinte des paquets audio, sans les décoder. */
  static String audioHash(Path file, String format) throws IOException, InterruptedException {
    Process p =
        new ProcessBuilder(
                System.getProperty("platines.ffmpeg", "ffmpeg"),
                "-nostdin",
                "-v",
                "error",
                "-f",
                format,
                "-i",
                file.toString(),
                "-map",
                "0:a",
                "-c",
                "copy",
                "-f",
                "md5",
                "-")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
    if (p.waitFor() != 0 || !out.startsWith("MD5=")) throw new IOException("ffmpeg ne lit pas");
    return out;
  }
}

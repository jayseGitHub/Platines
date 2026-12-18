package com.platines.desktop;

import static org.junit.Assert.*;

import com.platines.core.tags.TagValues;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Écriture sur de vrais fichiers fabriqués par ffmpeg (test sauté s'il manque). */
public class TagFileTest {
  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  private Path tone(String name) throws Exception {
    Path file = tmp.getRoot().toPath().resolve(name);
    Process p;
    try {
      p =
          new ProcessBuilder(
                  "ffmpeg",
                  "-v",
                  "error",
                  "-f",
                  "lavfi",
                  "-i",
                  "sine=duration=2",
                  "-ac",
                  "2",
                  "-metadata",
                  "title=Essai",
                  "-id3v2_version",
                  "3",
                  file.toString())
              .inheritIO()
              .start();
    } catch (java.io.IOException e) {
      Assume.assumeNoException(e);
      return null;
    }
    assertEquals(0, p.waitFor());
    return file;
  }

  @Test
  public void writesOnceAndKeepsTheAudio() throws Exception {
    TagValues values = new TagValues(124, "F#m", -6.5);
    for (String name : new String[] {"a.mp3", "b.ogg"}) {
      Path file = tone(name);
      String format = name.substring(2);
      String audio = TagFile.audioHash(file, format);
      assertEquals(name, TagFile.Outcome.WRITTEN, TagFile.write(file, values));
      assertEquals(audio, TagFile.audioHash(file, format));
      assertEquals(name, TagFile.Outcome.UNCHANGED, TagFile.write(file, values));
    }
    try (var left = Files.list(tmp.getRoot().toPath())) {
      assertEquals("pas de copie de travail oubliée", 2, left.count());
    }
  }

  @Test
  public void leavesAloneWhatItCannotWrite() throws Exception {
    Path file = tmp.newFile("faux.mp3").toPath();
    Files.writeString(file, "ceci n'est pas un MP3");
    TagValues values = new TagValues(124, null, null);
    assertEquals(TagFile.Outcome.FAILED, TagFile.write(file, values));
    assertEquals("ceci n'est pas un MP3", Files.readString(file));
    assertEquals(TagFile.Outcome.SKIPPED, TagFile.write(tmp.newFile("c.flac").toPath(), values));
  }
}

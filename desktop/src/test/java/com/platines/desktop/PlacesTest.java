package com.platines.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class PlacesTest {
  @TempDir Path home;

  @Test
  public void dataFolderFollowsTheSystem() {
    Path local = home.resolve("local");
    assertEquals(
        local.resolve("Platines"),
        Places.data("Windows 11", Map.of("LOCALAPPDATA", local.toString()), home));
    assertEquals(home.resolve("Platines"), Places.data("Windows 11", Map.of(), home));
    assertEquals(
        home.resolve("Library/Application Support/Platines"),
        Places.data("Mac OS X", Map.of(), home));
    assertEquals(home.resolve(".local/share/Platines"), Places.data("Linux", Map.of(), home));
    assertEquals(
        home.resolve("xdg/Platines"),
        Places.data("Linux", Map.of("XDG_DATA_HOME", home.resolve("xdg").toString()), home));
    assertEquals(
        home.resolve(".local/share/Platines"),
        Places.data("Linux", Map.of("XDG_DATA_HOME", "relatif"), home));
  }

  @Test
  public void musicFolderMayBeTranslatedOnLinux() throws IOException {
    assertEquals(home.resolve("Music"), Places.music("Linux", Map.of(), home));
    Path config = Files.createDirectories(home.resolve(".config"));
    Files.writeString(config.resolve("user-dirs.dirs"), "XDG_MUSIC_DIR=\"$HOME/Musique\"\n");
    assertEquals(home.resolve("Musique"), Places.music("Linux", Map.of(), home));
    assertEquals(home.resolve("Music"), Places.music("Mac OS X", Map.of(), home));
    Files.writeString(config.resolve("user-dirs.dirs"), "XDG_MUSIC_DIR=\"$HOME/\"\n");
    assertEquals(home.resolve("Music"), Places.music("Linux", Map.of(), home));
  }

  @Test
  public void ffmpegIsFoundWhereHomebrewPutsItOnMac() {
    String brew = Path.of("/usr/local/bin", "ffmpeg").toString();
    assertEquals(brew, Places.ffmpeg("Mac OS X", p -> p.toString().equals(brew)));
    assertEquals("ffmpeg", Places.ffmpeg("Mac OS X", p -> false));
    assertEquals("ffmpeg", Places.ffmpeg("Linux", p -> true));
  }

  @Test
  public void mixxxDatabaseIsTheFirstOneFound() throws IOException {
    assertEquals(home.resolve(".mixxx/mixxxdb.sqlite"), Places.mixxx("Linux", Map.of(), home));
    Path flatpak = Files.createDirectories(home.resolve(".var/app/org.mixxx.Mixxx/.mixxx"));
    Files.createFile(flatpak.resolve("mixxxdb.sqlite"));
    assertEquals(flatpak.resolve("mixxxdb.sqlite"), Places.mixxx("Linux", Map.of(), home));
  }
}

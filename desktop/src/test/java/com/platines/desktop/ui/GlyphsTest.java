package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.platines.core.Decoder;
import com.platines.core.Lyrics;
import com.platines.core.PcmSource;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class GlyphsTest {
  @TempDir Path tmp;

  @Test
  public void picksAFontOnlyForWhatSegoeLacks() {
    assertNull(Glyphs.family("Été, Привет, 你好, مرحبا, שלום, 안녕"));
    assertEquals("Nirmala UI", Glyphs.family("Raga नमस्ते"));
    assertEquals("Nirmala UI", Glyphs.family("வணக்கம்"));
    assertEquals("Leelawadee UI", Glyphs.family("สวัสดี"));
    Font base = new Font("Segoe UI", Font.BOLD, 16);
    assertSame(base, Glyphs.fit(base, "Dearest"));
  }

  /** La vraie fenêtre ; avec -Pshots=&lt;dossier&gt;, l'image est gardée. */
  @Test
  public void theWindowShowsThem() throws Exception {
    try (SqliteStore store = new SqliteStore(tmp.resolve("t.db"))) {
      Method put =
          SqliteStore.class.getDeclaredMethod(
              "putFile",
              String.class,
              long.class,
              long.class,
              String.class,
              String.class,
              String.class,
              double.class);
      put.setAccessible(true);
      String[][] songs = {
        {"लता", "नमस्ते दुनिया"},
        {"இசை", "வணக்கம் உலகம்"},
        {"నమస్కారం", "సంగీతం"},
        {"เพลง", "สวัสดีชาวโลก"},
        {"坂本", "こんにちは 音楽"}
      };
      for (int i = 0; i < songs.length; i++)
        put.invoke(store, i + ".mp3", 1L, 1L, songs[i][0], songs[i][1], "Raga ভৈরবী", 120.0);
      List<Track> tracks = store.tracks();
      store.setSetting("language", "fr");
      for (Track t : tracks)
        store.saveLyrics(
            t.id(),
            new Lyrics(false, List.of(new Lyrics.Line(0, 90, t.title() + " / " + t.artist()))));
      App[] made = new App[1];
      SwingUtilities.invokeAndWait(
          () -> {
            com.formdev.flatlaf.FlatDarkLaf.setup();
            App app = new App(store, tmp, SILENCE, List.of("Enceintes"));
            made[0] = app;
            app.session().enqueue(Side.LEFT, tracks.subList(2, 4));
            app.session().load(Side.LEFT, tracks.get(0));
            app.session().load(Side.RIGHT, tracks.get(1));
            app.tick();
          });
      SwingUtilities.invokeAndWait(
          () -> {
            App app = made[0];
            app.tick();
            JTable table = find(app.library, JTable.class);
            for (int row = 0; row < table.getRowCount(); row++) {
              String title = (String) table.getValueAt(row, 1);
              Component cell = table.prepareRenderer(table.getCellRenderer(row, 1), row, 1);
              String wanted = Glyphs.family(title);
              if (wanted == null) assertEquals(table.getFont(), cell.getFont());
              // Ces polices sont celles de Windows : ailleurs, Java puise dans celles du système.
              else if (installed(wanted))
                assertTrue(cell.getFont().getFamily().startsWith(wanted), title);
            }
            String shots = System.getProperty("platines.shots");
            if (shots != null) {
              save(app.left.getParent().getParent().getParent(), 1400, 830, shots, "ecritures.png");
              LyricsEditor editor = app.lyricsEditor(tracks.get(0));
              save(editor, 760, 300, shots, "ecritures-editeur.png");
              var scene = new com.platines.core.game.Scene();
              scene.track = tracks.get(1);
              scene.score = new com.platines.core.game.Score();
              scene.lyrics = store.lyrics(tracks.get(1).id());
              scene.time = 1;
              scene.playing = true;
              GameView game = new GameView(scene);
              game.setFont(app.library.getFont());
              save(game, 900, 560, shots, "ecritures-jeu.png");
            }
          });
    }
  }

  private static boolean installed(String family) {
    return List.of(
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames())
        .contains(family);
  }

  private static void save(Container pane, int w, int h, String folder, String name) {
    pane.setSize(w, h);
    layout(pane);
    BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    pane.printAll(g);
    g.dispose();
    try {
      ImageIO.write(image, "png", new File(folder, name));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static void layout(Component c) {
    c.doLayout();
    if (c instanceof Container box) for (Component child : box.getComponents()) layout(child);
  }

  private static <T> T find(Container root, Class<T> type) {
    for (Component c : root.getComponents()) {
      if (type.isInstance(c)) return type.cast(c);
      if (c instanceof Container box) {
        T found = find(box, type);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static final Decoder SILENCE =
      (track, from) ->
          new PcmSource() {
            public int read(float[] dst, int frames) {
              return 0;
            }

            public void close() {}
          };

  /** Sur un Windows qui a ces polices, tout le texte devient lisible, à la même taille. */
  @Test
  public void theChosenFontCanWriteTheText() {
    Font base = new Font("Segoe UI", Font.PLAIN, 12);
    for (String text :
        new String[] {
          "नमस्ते", "ওহে", "ਸਤ", "નમસ્તે", "வணக்கம்", "నమస్కారం", "ನಮ", "നമ", "สวัสดี"
        }) {
      Font font = Glyphs.fit(base, text);
      assumeTrue(font.getFamily().startsWith(Glyphs.family(text)));
      assertEquals(-1, font.canDisplayUpTo(text), text);
      assertEquals(12, font.getSize());
    }
  }
}

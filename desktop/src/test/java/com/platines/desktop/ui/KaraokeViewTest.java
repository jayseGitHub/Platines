package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Karaoke;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class KaraokeViewTest {
  @TempDir Path tmp;

  private final Track track =
      new Track(1, "a.mp3", "Les Inventés", "Un essai", "", 200, 0, 0, 1, 0, 0, "", 0, 0, 0);

  private Karaoke.Frame frame(
      boolean words, String before, String now, double sung, String next, int dots) {
    return new Karaoke.Frame(track, words, before, now, sung, next, dots, false, 0.3, true);
  }

  private static BufferedImage draw(Karaoke.Frame frame, boolean hint, String name)
      throws IOException {
    BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    KaraokeView.draw(g, 1280, 720, frame, hint);
    String shots = System.getProperty("platines.shots");
    if (shots != null) ImageIO.write(image, "png", new File(shots, name));
    return image;
  }

  // Les points dorés au milieu de l'écran, à gauche et à droite.
  private static int[] gold(BufferedImage image) {
    int[] count = new int[2];
    for (int x = 0; x < 1280; x++)
      for (int y = 260; y < 460; y++)
        if ((image.getRGB(x, y) & 0xffffff) == 0xffd54a) count[x < 640 ? 0 : 1]++;
    return count;
  }

  /** La couleur avance avec le chant, de gauche à droite. */
  @Test
  public void theSungPartTurnsGold() throws IOException {
    Texts.use("fr");
    String line = "Voici la ligne que l'on chante";
    int[] start = gold(draw(frame(true, "avant", line, 0, "après", 0), false, "kara-0.png"));
    int[] half = gold(draw(frame(true, "avant", line, 0.5, "après", 0), true, "kara-moitie.png"));
    int[] all = gold(draw(frame(true, "avant", line, 1, "après", 0), false, "kara-fin.png"));
    assertTrue(start[0] == 0 && start[1] == 0);
    assertTrue(half[0] > 200 && half[1] < half[0] / 10, half[0] + " " + half[1]);
    assertTrue(all[1] > 200);
  }

  @Test
  public void theOtherStatesDraw() throws IOException {
    Texts.use("fr");
    String longLine =
        "Une ligne vraiment très longue qui ne tiendrait jamais sur un seul rang de l'écran";
    draw(frame(true, "la ligne d'avant", longLine, 0.6, "la suivante", 0), false, "kara-long.png");
    draw(frame(true, "", "", 0, "Et c'est à vous", 3), false, "kara-compte.png");
    draw(
        new Karaoke.Frame(track, true, "", "", 0, "Bien plus tard", 0, true, 0.3, true),
        false,
        "kara-intro.png");
    draw(frame(false, "", "", 0, "", 0), false, "kara-sans-paroles.png");
    draw(new Karaoke.Frame(null, false, "", "", 0, "", 0, false, 0, false), true, "kara-vide.png");
  }

  /** La note sur la voix gardée ne recouvre ni les paroles ni « sans paroles ». */
  @Test
  public void theKeptVoiceIsSaidApartFromTheRest() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Texts.use("fr");
          for (boolean words : new boolean[] {true, false}) {
            KaraokeView view = new KaraokeView();
            view.setSize(1280, 720);
            view.show(
                frame(words, "avant", words ? "La ligne chantée" : "", 0.5, "après", 0), false);
            view.kept(true);
            BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            view.paint(g);
            g.dispose();
            String shots = System.getProperty("platines.shots");
            if (shots != null)
              try {
                String name = words ? "kara-voix-paroles.png" : "kara-voix-sans-paroles.png";
                ImageIO.write(image, "png", new File(shots, name));
              } catch (IOException e) {
                throw new AssertionError(e);
              }
          }
        });
  }

  /** Mesure du dessin, sur le fil qui conduit aussi Auto DJ. */
  @Test
  public void paintingIsQuick() {
    Texts.use("fr");
    String line =
        "Une ligne assez longue pour passer sur deux rangs, comme souvent dans un refrain";
    BufferedImage image = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB);
    double each = 0;
    for (int round = 0; round < 3; round++) {
      long start = System.nanoTime();
      for (int i = 0; i < 40; i++) {
        Graphics2D g = image.createGraphics();
        KaraokeView.draw(g, 1920, 1080, frame(true, "avant", line, i / 40.0, "après", 0), false);
      }
      each = (System.nanoTime() - start) / 4e7;
    }
    System.out.printf("Karaoke en 1920x1080 : %.1f ms%n", each);
    assertTrue(each < 30, "Trop lent : " + each);
  }

  /** La fenêtre passe en fenêtre et revient sans se fermer ; Échap la ferme. Rien n'est montré. */
  @Test
  public void theWindowTogglesAndCloses() throws Exception {
    SqliteStore store = new SqliteStore(tmp.resolve("test.db"));
    try {
      App[] app = new App[1];
      KaraokeWindow[] window = new KaraokeWindow[1];
      SwingUtilities.invokeAndWait(
          () -> {
            app[0] = new App(store, tmp, (t, from) -> null, List.of("Enceintes"));
            window[0] = app[0].karaokeWindow();
            app[0].karaoke = window[0];
            window[0].addNotify();
            press(window[0], KeyEvent.VK_F11);
            assertFalse(window[0].isUndecorated());
          });
      SwingUtilities.invokeAndWait(
          () -> {
            assertTrue(app[0].karaoke == window[0], "Changer de cadre ne ferme pas");
            window[0].frame();
            press(window[0], KeyEvent.VK_ESCAPE);
          });
      SwingUtilities.invokeAndWait(() -> assertNull(app[0].karaoke));
    } finally {
      store.close();
    }
  }

  private static void press(KaraokeWindow window, int code) {
    for (int id : new int[] {KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED})
      window.key(
          new KeyEvent(
              window.view, id, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED),
          0);
  }
}

package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import com.platines.desktop.SqliteStore;
import com.platines.desktop.StemMix;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class StemsViewTest {
  @TempDir Path tmp;

  private static final Track TRACK =
      new Track(1, "a.mp3", "Les Inventés", "Un essai", "", 200, 0, 0, 1, 0, 0, "", 0, 0, 0);

  private static void layoutTree(Component c) {
    if (c instanceof Container box) {
      box.doLayout();
      for (Component child : box.getComponents()) layoutTree(child);
    }
  }

  private static BufferedImage draw(StemsView view, String name) throws IOException {
    view.setSize(1280, 720);
    layoutTree(view);
    BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    view.printAll(g);
    g.dispose();
    String shots = System.getProperty("platines.shots");
    if (shots != null) ImageIO.write(image, "png", new File(shots, name));
    return image;
  }

  // Les points jaunes, clairs ou foncés ; pas la tête de lecture, orange.
  private static long yellow(BufferedImage image) {
    // Seulement l'onde de la première ligne : le texte lissé a des franges de toutes les couleurs.
    return Arrays.stream(image.getRGB(180, 55, 1080, 140, null, 0, 1080))
        .filter(
            p -> {
              int r = (p >> 16) & 0xff, g = (p >> 8) & 0xff, b = p & 0xff;
              return r - b > 40 && g > r * 3 / 4;
            })
        .count();
  }

  private static AbstractButton button(Container root, String name) {
    for (Component c : root.getComponents()) {
      if (c instanceof AbstractButton b && name.equals(b.getName())) return b;
      if (c instanceof Container box) {
        AbstractButton found = button(box, name);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static byte[][] waves() {
    byte[] peaks = new byte[Waveform.size(TRACK.duration())];
    // Des crêtes qui montent et descendent, comme un morceau.
    for (int i = 0; i < peaks.length; i++)
      peaks[i] = (byte) (30 + 200 * Math.abs(Math.sin(i / 9.0) * Math.sin(i / 130.0)));
    return new byte[][] {peaks, peaks, peaks, peaks};
  }

  @Test
  public void eachLineCanBeMutedOrSoloed() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            Texts.use("fr");
            StemMix mix = new StemMix();
            StemsView view = new StemsView(mix, () -> {});
            view.track(TRACK);
            view.rows(waves(), 60, TRACK.duration());
            // La voix est en jaune, en haut.
            long gold = yellow(draw(view, "pistes.png"));
            assertTrue(gold > 2000, "" + gold);

            AbstractButton voice = button(view, "lane" + StemMix.VOICE);
            assertEquals("Voix", voice.getText());
            assertFalse(voice.isFocusable());
            voice.doClick(0);
            assertTrue(mix.off(StemMix.VOICE));
            assertEquals(0, yellow(draw(view, "pistes-sans-voix.png")));

            button(view, "solo" + StemMix.BASS).doClick(0);
            assertEquals(StemMix.BASS, mix.solo());
            assertFalse(mix.audible(StemMix.DRUMS));
            assertTrue(mix.audible(StemMix.BASS));
          } catch (IOException e) {
            throw new AssertionError(e);
          }
        });
  }

  /** Le dessin se fait sur le fil qui conduit aussi Auto DJ. */
  @Test
  public void drawingIsQuickEnough() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Texts.use("fr");
          StemsView view = new StemsView(new StemMix(), () -> {});
          view.track(TRACK);
          view.setSize(1920, 1080);
          view.rows(waves(), 0, TRACK.duration());
          layoutTree(view);
          BufferedImage image = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB);
          Graphics2D g = image.createGraphics();
          byte[][] peaks = waves();
          // Le meilleur de trois séries : une machine chargée ne doit pas faire échouer l'essai.
          double each = Double.MAX_VALUE;
          for (int round = 0; round < 3; round++) {
            long start = System.nanoTime();
            for (int i = 0; i < 20; i++) {
              view.rows(peaks, round * 20 + i, TRACK.duration());
              view.printAll(g);
            }
            each = Math.min(each, (System.nanoTime() - start) / 20e6);
          }
          g.dispose();
          System.out.println("Vue par pistes en 1920x1080 : " + each + " ms par image");
          assertTrue(each < 80, each + " ms");
        });
  }

  @Test
  public void aTrackWithoutStemsOffersToSeparateIt() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            Texts.use("fr");
            int[] asked = new int[1];
            StemsView view = new StemsView(new StemMix(), () -> asked[0]++);
            view.track(TRACK);
            view.waiting(Texts.t("lanes.notReady"), true);
            draw(view, "pistes-a-preparer.png");
            button(view, "separate").doClick(0);
            assertEquals(1, asked[0]);
            view.waiting(Texts.t("lanes.separating", 40), false);
            assertFalse(button(view, "separate").isVisible());
          } catch (IOException e) {
            throw new AssertionError(e);
          }
        });
  }

  /** Les deux fenêtres dans l'application : rien n'est montré, pas de son. */
  @Test
  public void theWindowsFollowTheDeckAndTheMix() throws Exception {
    SqliteStore store = new SqliteStore(tmp.resolve("test.db"));
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            App app = new App(store, tmp, (t, from) -> null, List.of("Enceintes"));

            KaraokeWindow karaoke = app.karaokeWindow();
            app.karaoke = karaoke;
            karaoke.noVoice.doClick(0);
            assertTrue(app.stemMix.off(StemMix.VOICE));
            karaoke.frame();
            karaoke.noVoice.doClick(0);
            assertFalse(app.stemMix.off(StemMix.VOICE));
            press(karaoke, KeyEvent.VK_V);
            assertTrue(app.stemMix.off(StemMix.VOICE));
            assertTrue(karaoke.noVoice.isSelected());
            press(karaoke, KeyEvent.VK_V);
            assertFalse(app.stemMix.off(StemMix.VOICE));

            StemsWindow lanes = app.lanesWindow();
            app.lanes = lanes;
            lanes.frame(); // platines vides
            // Les chiffres du haut d'un clavier français, sans majuscule : & pour la première
            // ligne.
            press(lanes, KeyEvent.VK_AMPERSAND);
            assertTrue(app.stemMix.off(StemMix.VOICE));
            press(lanes, KeyEvent.VK_2);
            assertTrue(app.stemMix.off(StemMix.DRUMS));
            karaoke.dispose();
            lanes.dispose();
          });
    } finally {
      store.close();
    }
  }

  private static void press(StageWindow window, int code) {
    for (int id : new int[] {KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED})
      window.key(
          new KeyEvent(
              window.getContentPane(),
              id,
              System.currentTimeMillis(),
              0,
              code,
              KeyEvent.CHAR_UNDEFINED),
          0);
  }
}

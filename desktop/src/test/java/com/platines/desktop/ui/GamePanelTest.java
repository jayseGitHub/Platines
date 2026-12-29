package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Decoder;
import com.platines.core.Lyrics;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.game.Game;
import com.platines.core.game.SongMap;
import com.platines.desktop.SqliteStore;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class GamePanelTest {
  @TempDir Path tmp;

  private static final Decoder SILENCE =
      (track, from) ->
          new PcmSource() {
            public int read(float[] dst, int frames) {
              java.util.Arrays.fill(dst, 0, frames * 2, 0f);
              return frames;
            }

            public void close() {}
          };

  private SqliteStore store;
  private List<Track> tracks;
  private Mixer mixer;
  private Session session;
  private GamePanel panel;
  private final List<Side> toggled = new ArrayList<>();
  private boolean closed;
  private double delay;

  /** Un temps toutes les demi-secondes, et une attaque sur chaque, d'une piste à l'autre. */
  private static SongMap map() {
    double[] beats = new double[200];
    List<SongMap.Onset> onsets = new ArrayList<>();
    for (int i = 0; i < beats.length; i++) {
      beats[i] = i * 0.5;
      onsets.add(new SongMap.Onset(i * 0.5, i % 4, 1));
    }
    float[][] levels = new float[4][2000];
    for (int b = 0; b < 4; b++)
      for (int i = 0; i < 2000; i++) levels[b][i] = (float) (0.5 + 0.4 * Math.sin(i / 9.0 + b));
    return new SongMap(120, beats, onsets, levels, 20);
  }

  @BeforeEach
  public void setUp() throws Exception {
    store = new SqliteStore(tmp.resolve("test.db"));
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
    put.invoke(store, "1.mp3", 1L, 1L, "Artiste", "Premier", "", 120.0);
    put.invoke(store, "2.mp3", 1L, 1L, "Artiste", "Second", "", 120.0);
    tracks = store.tracks();
    store.saveLyrics(
        tracks.get(0).id(),
        new Lyrics(
            false,
            List.of(
                new Lyrics.Line(9, 12, "la ligne chantée"), new Lyrics.Line(20, 23, "la suite"))));
    Texts.use("fr");
    mixer = new Mixer(SILENCE);
    session = new Session(mixer, store);
    SwingUtilities.invokeAndWait(
        () ->
            panel =
                new GamePanel(
                    mixer,
                    session,
                    store,
                    t -> map(),
                    Runnable::run,
                    Runnable::run,
                    side -> delay,
                    toggled::add,
                    () -> closed = true));
  }

  @AfterEach
  public void tearDown() {
    store.close();
  }

  private void edt(Runnable r) throws Exception {
    SwingUtilities.invokeAndWait(r);
  }

  private void key(int id, int code) {
    panel.key(
        new KeyEvent(panel, id, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED), 0);
  }

  private void tap(int code) {
    key(KeyEvent.KEY_PRESSED, code);
    key(KeyEvent.KEY_RELEASED, code);
  }

  @Test
  public void followsTheDeckThatIsHeard() throws Exception {
    edt(
        () -> {
          panel.tick();
          assertNull(panel.scene.track);
          session.load(Side.LEFT, tracks.get(0));
          session.load(Side.RIGHT, tracks.get(1));
          mixer.setCrossfader(-1);
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          assertEquals("Premier", panel.scene.track.title());
          assertNotNull(panel.scene.game);
          assertNotNull(panel.scene.lyrics);
          // Un fondu : on ne bascule que quand l'autre platine domine nettement.
          mixer.setPlaying(mixer.deck(Side.RIGHT), true);
          mixer.setCrossfader(0.03);
          panel.tick();
          assertEquals("Premier", panel.scene.track.title());
          mixer.setCrossfader(0.6);
          panel.tick();
          assertEquals("Second", panel.scene.track.title());
          assertNull(panel.scene.lyrics, "Pas de paroles pour celui-là");
        });
  }

  @Test
  public void keysScoreOnTheHeardPosition() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          // La note de 10,0 s est sur la piste 0 (D) : on se place juste avant, à l'arrêt.
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          panel.tick();
          tap(KeyEvent.VK_D);
          assertEquals(0, panel.scene.score.points(), "Rien en pause");
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          tap(KeyEvent.VK_D);
          assertEquals(100, panel.scene.score.points());
          assertEquals("Parfait", panel.scene.verdict);
          // Un saut plus loin : rien n'est compté manqué.
          mixer.seek(mixer.deck(Side.LEFT), 60);
          panel.tick();
          assertEquals(0, panel.scene.score.missed());
          assertTrue(panel.scene.game.next() > 100);
          tap(KeyEvent.VK_SPACE);
          assertEquals(List.of(Side.LEFT), toggled);
          tap(KeyEvent.VK_ESCAPE);
          assertTrue(closed);
        });
  }

  @Test
  public void aHeldKeyCountsOnce() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_D);
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_D);
          assertTrue(panel.scene.held[0]);
          assertEquals(1, panel.scene.score.hits());
          key(KeyEvent.KEY_RELEASED, KeyEvent.VK_D);
          assertFalse(panel.scene.held[0]);
        });
  }

  @Test
  public void pausingFreezesThePicture() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 30);
          panel.tick();
          double still = panel.scene.time;
          // Le retard estimé de la sortie oscille même à l'arrêt.
          for (double wobble : new double[] {0.09, 0.075, 0.085}) {
            delay = wobble;
            panel.tick();
            assertEquals(still, panel.scene.time, 0);
          }
        });
  }

  @Test
  public void keepsTheBestScoreOfEachTrack() throws Exception {
    edt(
        () -> {
          long first = tracks.get(0).id();
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          tap(KeyEvent.VK_D);
          mixer.setPlaying(mixer.deck(Side.LEFT), false);
          panel.tick();
          assertEquals(100, store.record(first, SongMap.Difficulty.NORMAL.ordinal()));
          // Un autre morceau : la manche repart de zéro et annonce la précédente.
          session.load(Side.LEFT, tracks.get(1));
          panel.tick();
          assertEquals(0, panel.scene.score.points());
          assertEquals("Premier : 100 points", panel.scene.banner);
          assertEquals(0, panel.scene.record);
          session.load(Side.LEFT, tracks.get(0));
          panel.tick();
          assertEquals(100, panel.scene.record);
        });
  }

  @Test
  public void autoplayNeverSetsARecord() throws Exception {
    edt(
        () -> {
          ((javax.swing.JCheckBox) find(panel, "auto")).setSelected(true);
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          mixer.seek(mixer.deck(Side.LEFT), 10.25);
          panel.tick();
          panel.endRun();
          assertEquals(0, store.record(tracks.get(0).id(), SongMap.Difficulty.NORMAL.ordinal()));
        });
  }

  @Test
  public void theLatencyButtonSitsOnTheSceneWithoutMovingIt() {
    assertTrue(find(panel, "apply").getParent() == panel.view);
  }

  @Test
  public void gameWindowIsApartFromTheMainShortcuts() throws Exception {
    edt(
        () -> {
          App app = new App(store, tmp, SILENCE, java.util.List.of("Enceintes"));
          GameWindow window = app.gameWindow();
          assertNull(
              window.getOwner(),
              "Sans propriétaire : D, F, J et K n'atteignent pas la fenêtre principale");
          // Hors écran, sur le plus petit écran courant : toute la barre doit tenir.
          window.setSize(1366, 768);
          window.addNotify();
          window.validate();
          var content = (java.awt.Container) window.getContentPane();
          assertTrue(window.isUndecorated(), "Plein écran, sans cadre");
          java.awt.Component reset = find(content, "reset");
          java.awt.Point right =
              javax.swing.SwingUtilities.convertPoint(reset, reset.getWidth(), 0, content);
          assertTrue(right.x > 0 && right.x <= content.getWidth(), "La barre est coupée");
          String shots = System.getProperty("platines.shots");
          if (shots != null)
            try {
              window.panel.tick();
              BufferedImage image =
                  new BufferedImage(
                      content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
              Graphics2D g = image.createGraphics();
              content.printAll(g);
              g.dispose();
              ImageIO.write(image, "png", new File(shots, "quatre-pistes-fenetre.png"));
            } catch (java.io.IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
          window.dispose();
        });
  }

  /** Fenêtre créée sans être montrée : changer de cadre ne la ferme pas, et le choix est retenu. */
  @Test
  public void theGameMovesBetweenFullScreenAndAWindow() throws Exception {
    App[] app = new App[1];
    GameWindow[] window = new GameWindow[1];
    edt(
        () -> {
          app[0] = new App(store, tmp, SILENCE, java.util.List.of("Enceintes"));
          window[0] = app[0].gameWindow();
          app[0].game = window[0];
          window[0].addNotify();
          ((javax.swing.JButton) find((java.awt.Container) window[0].getContentPane(), "screen"))
              .doClick();
          assertFalse(window[0].isUndecorated());
          assertEquals("false", store.setting("gameFullScreen", ""));
        });
    // L'évènement « fermée » de l'ancien cadre arrive ensuite : la partie doit rester.
    edt(
        () -> {
          assertTrue(app[0].game == window[0], "La fenêtre du jeu est oubliée");
          assertTrue(window[0].isDisplayable());
          window[0].dispose();
        });
    edt(
        () -> {
          assertNull(app[0].game);
          GameWindow again = app[0].gameWindow();
          assertFalse(again.isUndecorated(), "Le choix est retenu");
          again.addNotify();
          again.panel.key(
              new KeyEvent(
                  again.panel,
                  KeyEvent.KEY_RELEASED,
                  System.currentTimeMillis(),
                  0,
                  KeyEvent.VK_F11,
                  KeyEvent.CHAR_UNDEFINED),
              0);
          assertTrue(again.isUndecorated(), "F11 revient au plein écran");
          again.dispose();
        });
  }

  /** En petite fenêtre et à trois, les barres passent à la ligne au lieu d'être coupées. */
  @Test
  public void theBarsWrapInASmallWindow() throws Exception {
    store.setSetting("gamePlayers", "3");
    store.setSetting("gameFullScreen", "false");
    GameWindow[] window = new GameWindow[1];
    edt(
        () -> {
          window[0] = new App(store, tmp, SILENCE, java.util.List.of("Enceintes")).gameWindow();
          window[0].addNotify();
          window[0].setSize(780, 560);
          window[0].validate();
        });
    // La hauteur se corrige au changement de taille, qui arrive en évènement.
    edt(() -> window[0].validate());
    edt(
        () -> {
          window[0].validate();
          var content = (java.awt.Container) window[0].getContentPane();
          for (String name : new String[] {"players", "level3", "close", "screen", "reset"}) {
            java.awt.Component part = find(content, name);
            java.awt.Rectangle at =
                javax.swing.SwingUtilities.convertRectangle(
                    part.getParent(), part.getBounds(), content);
            assertTrue(
                new java.awt.Rectangle(content.getSize()).contains(at), name + " coupé : " + at);
          }
          String shots = System.getProperty("platines.shots");
          if (shots != null) {
            BufferedImage image =
                new BufferedImage(
                    content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            content.printAll(g);
            g.dispose();
            shot(image, "petite-fenetre.png");
          }
          window[0].dispose();
        });
  }

  @Test
  public void closingTheOldWindowKeepsTheNewOne() throws Exception {
    App[] app = new App[1];
    GameWindow[] second = new GameWindow[1];
    edt(
        () -> {
          app[0] = new App(store, tmp, SILENCE, java.util.List.of("Enceintes"));
          GameWindow first = app[0].gameWindow();
          app[0].game = first;
          first.addNotify();
          // Comme au changement de langue : on ferme, puis on rouvre aussitôt.
          first.dispose();
          second[0] = app[0].gameWindow();
          app[0].game = second[0];
        });
    // L'évènement de fermeture de la première n'arrive qu'ensuite.
    edt(
        () -> {
          assertTrue(app[0].game == second[0], "La nouvelle fenêtre est oubliée");
          second[0].dispose();
        });
  }

  /** Des touches fixées : celles par défaut dépendent du clavier de la machine. */
  @SuppressWarnings("unchecked")
  private void threePlayers() {
    store.setSetting(
        "gameKeys.1", keys(KeyEvent.VK_Q, KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_F));
    store.setSetting(
        "gameKeys.2", keys(KeyEvent.VK_J, KeyEvent.VK_K, KeyEvent.VK_L, KeyEvent.VK_M));
    store.setSetting(
        "gameKeys.3", keys(KeyEvent.VK_LEFT, KeyEvent.VK_DOWN, KeyEvent.VK_UP, KeyEvent.VK_RIGHT));
    ((javax.swing.JComboBox<String>) find(panel, "players")).setSelectedIndex(2);
  }

  private static String keys(int... codes) {
    return java.util.Arrays.stream(codes)
        .mapToObj(Integer::toString)
        .collect(java.util.stream.Collectors.joining(","));
  }

  @Test
  public void threePlayersShareTheKeyboard() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          threePlayers();
          assertEquals("3", store.setting("gamePlayers", ""));
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          // La note de 10,0 s est sur la première piste : J est celle du deuxième joueur.
          tap(KeyEvent.VK_J);
          assertEquals(0, panel.sceneOf(0).score.points());
          assertEquals(100, panel.sceneOf(1).score.points());
          assertEquals(0, panel.sceneOf(2).score.points());
          tap(KeyEvent.VK_LEFT);
          assertEquals(100, panel.sceneOf(2).score.points());
          // Trois joueurs tiennent chacun une touche.
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_Q);
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_K);
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_UP);
          assertTrue(panel.sceneOf(0).held[0]);
          assertTrue(panel.sceneOf(1).held[1]);
          assertTrue(panel.sceneOf(2).held[2]);
          panel.release();
          assertFalse(panel.sceneOf(1).held[1]);
        });
  }

  @Test
  public void aReleaseCountsEvenWithControlDown() throws Exception {
    edt(
        () -> {
          panel.tick();
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_D);
          assertTrue(panel.scene.held[0]);
          panel.key(
              new KeyEvent(
                  panel,
                  KeyEvent.KEY_RELEASED,
                  System.currentTimeMillis(),
                  java.awt.event.InputEvent.CTRL_DOWN_MASK,
                  KeyEvent.VK_D,
                  KeyEvent.CHAR_UNDEFINED),
              0);
          assertFalse(panel.scene.held[0]);
        });
  }

  @Test
  public void keysAreChosenByTypingThem() throws Exception {
    edt(
        () -> {
          panel.tick();
          var choose = (javax.swing.JButton) find(panel, "keys");
          choose.doClick();
          panel.tick();
          assertFalse(panel.view.prompt.isEmpty());
          // Espace et une touche déjà prise sont refusées.
          tap(KeyEvent.VK_A);
          tap(KeyEvent.VK_SPACE);
          tap(KeyEvent.VK_A);
          tap(KeyEvent.VK_Z);
          tap(KeyEvent.VK_E);
          tap(KeyEvent.VK_R);
          panel.tick();
          assertTrue(panel.view.prompt.isEmpty());
          assertTrue(toggled.isEmpty());
          assertEquals(
              keys(KeyEvent.VK_A, KeyEvent.VK_Z, KeyEvent.VK_E, KeyEvent.VK_R),
              store.setting("gameKeys.solo", ""));
          key(KeyEvent.KEY_PRESSED, KeyEvent.VK_Z);
          assertTrue(panel.scene.held[1]);
          key(KeyEvent.KEY_RELEASED, KeyEvent.VK_Z);
          // Échap renonce au choix sans fermer le jeu.
          choose.doClick();
          tap(KeyEvent.VK_ESCAPE);
          assertFalse(closed);
          assertEquals("←", GamePanel.label(KeyEvent.VK_LEFT));
          assertEquals("4", GamePanel.label(KeyEvent.VK_NUMPAD4));
        });
  }

  /** La ligne du haut, à trois joueurs, tient sur un écran de 1280 points dans les 24 langues. */
  @Test
  public void theBarFitsInEveryLanguage() throws Exception {
    store.setSetting("gamePlayers", "3");
    edt(
        () -> {
          try {
            for (String code : Texts.LANGUAGES) {
              Texts.use(code);
              GamePanel other =
                  new GamePanel(
                      mixer,
                      session,
                      store,
                      t -> map(),
                      Runnable::run,
                      Runnable::run,
                      side -> 0,
                      toggled::add,
                      () -> {});
              int wide = find(other, "close").getParent().getPreferredSize().width;
              assertTrue(wide <= 1280, code + " : " + wide);
            }
          } finally {
            Texts.use("fr");
          }
        });
  }

  /** Trois joueurs en 1920×1080 : le dessin doit rester court, Auto DJ tourne sur le même fil. */
  @Test
  public void paintsThreePlayers() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          threePlayers();
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          for (int p = 0; p < 3; p++) {
            panel.sceneOf(p).auto = true;
            for (int i = 1; i <= 35; i++) panel.sceneOf(p).game.advance(10.2 + i * 0.5, 0, true);
            panel.sceneOf(p).time = 10.2 + 35 * 0.5;
            panel.sceneOf(p).game.jump(panel.sceneOf(p).time);
            panel.sceneOf(p).playing = true;
          }
          panel.view.setSize(1920, 1080);
          BufferedImage image = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB);
          double each = 0;
          for (int round = 0; round < 3; round++) {
            long start = System.nanoTime();
            for (int i = 0; i < 30; i++) {
              for (int p = 0; p < 3; p++) panel.sceneOf(p).now += 20_000_000;
              Graphics2D g = image.createGraphics();
              panel.view.paint(g);
              g.dispose();
            }
            each = (System.nanoTime() - start) / 1e6 / 30;
          }
          System.out.printf("Dessin à trois en 1920x1080 : %.1f ms%n", each);
          shot(image, "trois-joueurs.png");
          panel.announce(new com.platines.core.Announce.Card(panel.scene.track, 1));
          panel.view.setSize(1366, 710);
          BufferedImage small = new BufferedImage(1366, 710, BufferedImage.TYPE_INT_RGB);
          panel.sceneOf(0).playing = false;
          Graphics2D g = small.createGraphics();
          panel.view.paint(g);
          g.dispose();
          shot(small, "trois-joueurs-annonce.png");
          ((javax.swing.JComboBox<?>) find(panel, "players")).setSelectedIndex(0);
          panel.tick();
          panel.announce(new com.platines.core.Announce.Card(panel.scene.track, 1));
          panel.scene.playing = true;
          panel.scene.time = 10;
          g = small.createGraphics();
          panel.view.paint(g);
          g.dispose();
          shot(small, "un-joueur-annonce.png");
        });
  }

  private static void shot(BufferedImage image, String name) {
    String folder = System.getProperty("platines.shots");
    if (folder == null) return;
    try {
      ImageIO.write(image, "png", new File(folder, name));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static java.awt.Component find(java.awt.Container root, String name) {
    for (java.awt.Component c : root.getComponents()) {
      if (name.equals(c.getName())) return c;
      if (c instanceof java.awt.Container box) {
        java.awt.Component found = find(box, name);
        if (found != null) return found;
      }
    }
    return null;
  }

  /** Dessine une partie en cours ; avec -Pshots=&lt;dossier&gt;, l'image est gardée. */
  @Test
  public void paintsAGame() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          mixer.seek(mixer.deck(Side.LEFT), 9.99);
          panel.tick();
          mixer.setPlaying(mixer.deck(Side.LEFT), true);
          panel.tick();
          assertEquals("la ligne chantée", panel.scene.lyrics.sung(panel.scene.time + 0.02)[0]);
          BufferedImage image = new BufferedImage(1400, 860, BufferedImage.TYPE_INT_RGB);
          panel.view.setSize(1400, 860);
          panel.scene.time = 10.2;
          // Deux séries : la première chauffe la machine virtuelle.
          double each = 0;
          for (int round = 0; round < 2; round++) {
            long start = System.nanoTime();
            for (int i = 0; i < 40; i++) {
              Graphics2D g = image.createGraphics();
              panel.view.paint(g);
              g.dispose();
            }
            each = (System.nanoTime() - start) / 1e6 / 40;
          }
          System.out.printf("Dessin : %.1f ms par image%n", each);
          assertTrue(panel.scene.game.verdict(20) != Game.Verdict.MISS);
          // Une bonne série : les flammes s'allument et montent image après image.
          ((javax.swing.JCheckBox) find(panel, "auto")).setSelected(true);
          panel.tick();
          panel.scene.auto = true;
          for (int i = 1; i <= 35; i++) {
            panel.scene.game.advance(10.2 + i * 0.5, 0, true);
          }
          panel.scene.time = 10.2 + 35 * 0.5;
          panel.scene.game.jump(panel.scene.time);
          panel.scene.playing = true;
          panel.scene.record = 500;
          for (int i = 0; i < 30; i++) {
            panel.scene.now += 20_000_000;
            Graphics2D g = image.createGraphics();
            panel.view.paint(g);
            g.dispose();
          }
          assertTrue(panel.view.flameCount() > 50, "Pas de flammes");
          long start = System.nanoTime();
          for (int i = 0; i < 40; i++) {
            panel.scene.now += 20_000_000;
            Graphics2D g = image.createGraphics();
            panel.view.paint(g);
            g.dispose();
          }
          System.out.printf("Dessin avec flammes : %.1f ms%n", (System.nanoTime() - start) / 4e7);
          String shots2 = System.getProperty("platines.shots");
          if (shots2 != null)
            try {
              ImageIO.write(image, "png", new File(shots2, "quatre-pistes-flammes.png"));
            } catch (java.io.IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
          String shots = System.getProperty("platines.shots");
          if (shots != null)
            try {
              ImageIO.write(image, "png", new File(shots, "quatre-pistes.png"));
            } catch (java.io.IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
        });
  }
}

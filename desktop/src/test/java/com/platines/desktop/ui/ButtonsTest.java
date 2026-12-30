package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.platines.core.Deck;
import com.platines.core.Decoder;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JList;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Clique les vrais boutons de la fenêtre, construite sans être affichée. Pas de sortie audio : le
 * mixer est avancé à la main.
 */
public class ButtonsTest {
  @TempDir Path tmp;

  private SqliteStore store;
  private App app;
  private Mixer mixer;
  private Session session;
  private List<Track> tracks;

  private static final Decoder CONSTANT =
      (track, from) ->
          new PcmSource() {
            long left = Math.round((track.duration() - from) * Mixer.RATE);

            public int read(float[] dst, int frames) {
              if (left <= 0) return -1;
              int n = (int) Math.min(frames, left);
              java.util.Arrays.fill(dst, 0, n * 2, 0.5f);
              left -= n;
              return n;
            }

            public void close() {}
          };

  @BeforeEach
  public void setUp() throws Exception {
    Path root = tmp;
    store = new SqliteStore(root.resolve("test.db"));
    // putFile est interne au paquet desktop : on remplit la base comme le ferait un scan.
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
    for (int i = 1; i <= 6; i++) put.invoke(store, i + ".mp3", 1L, 1L, "A", "t" + i, "", 120.0);
    store.setSetting("outputs", "MASTER|0|Enceintes\nCUE|0|Casque USB");
    // Les tests retrouvent les boutons par leur texte : langue fixe, quel que soit le système.
    store.setSetting("language", "fr");
    tracks = store.tracks();
    edt(this::build);
  }

  private void build() {
    app = new App(store, tmp, CONSTANT, List.of("Enceintes", "Bluetooth"));
    mixer = app.mixer();
    session = app.session();
  }

  @AfterEach
  public void tearDown() {
    store.close();
  }

  private static void edt(Runnable r) throws Exception {
    SwingUtilities.invokeAndWait(r);
  }

  private static <T> List<T> all(Component root, Class<T> type) {
    List<T> out = new ArrayList<>();
    if (type.isInstance(root)) out.add(type.cast(root));
    if (root instanceof Container c)
      for (Component child : c.getComponents()) out.addAll(all(child, type));
    return out;
  }

  // Les boutons à picto n'ont plus de texte : on les retrouve par leur nom.
  private static final java.util.Map<String, String> IDS =
      java.util.Map.ofEntries(
          java.util.Map.entry("Lecture", "play"),
          java.util.Map.entry("Monter", "up"),
          java.util.Map.entry("Descendre", "down"),
          java.util.Map.entry("Retirer", "remove"),
          java.util.Map.entry("Vider", "clear"),
          java.util.Map.entry("Pause", "play"),
          java.util.Map.entry("Début", "start"),
          java.util.Map.entry("Suivant", "next"),
          java.util.Map.entry("Éjecter", "eject"),
          java.util.Map.entry("Casque", "cue"),
          java.util.Map.entry("◀ Gauche", "toLeft"),
          java.util.Map.entry("Droite ▶", "toRight"),
          java.util.Map.entry("Scinder en deux", "split"),
          java.util.Map.entry("Préécoute", "preview"),
          java.util.Map.entry("Mélanger", "order"));

  private static AbstractButton button(Component root, String text) {
    String id = IDS.getOrDefault(text, text);
    return all(root, AbstractButton.class).stream()
        .filter(b -> text.equals(b.getText()) || id.equals(b.getName()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Pas de bouton « " + text + " »"));
  }

  private void click(Component root, String text) {
    AbstractButton b = button(root, text);
    assertTrue(b.isEnabled(), "« " + text + " » est grisé");
    b.doClick(0);
    app.tick();
  }

  private void run(double seconds) {
    float[] out = new float[4410 * 2], cue = new float[4410 * 2];
    for (int i = 0; i < Math.round(seconds * 10); i++) {
      mixer.render(out, cue, 4410);
      session.tick(0.1);
    }
    app.tick();
  }

  private DeckPanel panel(Side s) {
    return s == Side.LEFT ? app.left : app.right;
  }

  private Deck deck(Side s) {
    return mixer.deck(s);
  }

  private Deck startPlaying(Side side, boolean auto) {
    session.enqueue(side, tracks.subList(0, 2));
    session.enqueue(side.other(), tracks.subList(2, 4));
    session.loadNext(side.other());
    mixer.setCrossfader(side == Side.LEFT ? -1 : 1);
    app.tick();
    click(panel(side), "Lecture");
    if (auto) click(app.mixerPanel, "Auto DJ");
    run(5);
    return deck(side);
  }

  private void deckButtons(Side side, boolean auto) {
    Deck d = startPlaying(side, auto);
    Deck other = deck(side.other());
    assertTrue(d.playing());
    assertEquals(tracks.get(0).id(), d.track().id());
    assertFalse(other.playing());

    click(panel(side), "Suivant");
    run(2);
    assertEquals(tracks.get(1).id(), d.track().id());
    assertTrue(d.playing(), "Suivant enchaîne sur la même platine");
    assertFalse(other.playing(), "Suivant ne lance pas l'autre platine");

    click(panel(side), "Pause");
    run(2);
    assertFalse(d.playing(), "Pause tient");
    assertFalse(other.playing());

    click(panel(side), "Début");
    run(2);
    assertEquals(0, d.position(), 0.01);
    assertFalse(d.playing(), "Début ne relance pas");
    assertFalse(other.playing());

    click(panel(side), "Lecture");
    run(2);
    assertTrue(d.playing());

    click(panel(side), "Éjecter");
    run(2);
    assertNull(d.track());
    assertFalse(other.playing(), "Éjecter ne lance pas l'autre platine");
  }

  @Test
  public void leftDeck() throws Exception {
    edt(() -> deckButtons(Side.LEFT, false));
  }

  @Test
  public void leftDeckWithAutoDj() throws Exception {
    edt(() -> deckButtons(Side.LEFT, true));
  }

  @Test
  public void rightDeck() throws Exception {
    edt(() -> deckButtons(Side.RIGHT, false));
  }

  @Test
  public void rightDeckWithAutoDj() throws Exception {
    edt(() -> deckButtons(Side.RIGHT, true));
  }

  @Test
  public void nextIsGreyedOutWhenTheQueueIsEmpty() throws Exception {
    edt(
        () -> {
          app.tick();
          assertFalse(button(app.right, "Suivant").isEnabled());
          session.enqueue(Side.RIGHT, tracks.subList(0, 1));
          app.tick();
          assertTrue(button(app.right, "Suivant").isEnabled());
          assertFalse(button(app.left, "Suivant").isEnabled());
        });
  }

  @Test
  public void deckHeadphoneButtons() throws Exception {
    edt(
        () -> {
          app.tick();
          click(app.right, "Casque");
          assertTrue(deck(Side.RIGHT).pfl());
          assertFalse(deck(Side.LEFT).pfl());
          click(app.left, "Casque");
          assertTrue(deck(Side.LEFT).pfl());
        });
  }

  @Test
  public void fadeButtonAndCrossfader() throws Exception {
    edt(
        () -> {
          startPlaying(Side.LEFT, false);
          click(app.mixerPanel, "Fondu");
          assertTrue(session.fading());
          run(2);
          // L'affichage qui suit le fondu ne doit pas compter comme un geste.
          app.tick();
          assertTrue(session.fading());
          Fader fader = all(app.mixerPanel, Fader.class).get(0);
          assertEquals(mixer.crossfader(), fader.value(), 1e-9);
          fader.slideTo(-0.4);
          assertFalse(session.fading());
          assertEquals(-0.4, mixer.crossfader(), 1e-9);
        });
  }

  @Test
  public void fadeButtonKeepsTheTrackYouLeave() throws Exception {
    edt(
        () -> {
          Deck left = startPlaying(Side.LEFT, true);
          long id = left.track().id();
          click(app.mixerPanel, "Fondu");
          run(12);
          assertFalse(session.fading());
          assertEquals(1, mixer.crossfader(), 1e-6);
          assertEquals(id, left.track().id());
          click(app.left, "Pause");
          run(3);
          assertFalse(left.playing());
          assertTrue(deck(Side.RIGHT).playing());
        });
  }

  @Test
  public void outputsDialogTextStaysOnItsLinesWhenSpaceIsShort() throws Exception {
    edt(
        () -> {
          // Avec le thème de l'appli : c'est lui qui donne aux labels HTML une largeur minimale.
          com.formdev.flatlaf.FlatDarkLaf.setup();
          var form = new OutputsDialog.Form(List.of("Enceintes", "Casque"), List.of());
          java.awt.Dimension ideal = form.panel.getPreferredSize();
          List<javax.swing.JLabel> labels = all(form.panel, javax.swing.JLabel.class);
          labels.removeIf(l -> l.getParent() != form.panel);
          form.panel.setSize(ideal);
          form.panel.doLayout();
          List<Integer> heights = labels.stream().map(Component::getWidth).toList();
          // Il manque 3 px (arrondi d'un écran en 125 % par exemple) : rien ne doit se replier.
          form.panel.setSize(ideal.width - 3, ideal.height);
          form.panel.invalidate();
          form.panel.doLayout();
          for (int i = 0; i < labels.size(); i++)
            assertEquals(
                (int) heights.get(i),
                labels.get(i).getWidth(),
                "Largeur de « " + labels.get(i).getText() + " »");
          try {
            javax.swing.UIManager.setLookAndFeel(
                javax.swing.UIManager.getCrossPlatformLookAndFeelClassName());
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  @Test
  public void slidersGoToTheRightSetting() throws Exception {
    edt(
        () -> {
          List<JSlider> s = all(app.mixerPanel, JSlider.class);
          assertEquals(4, s.size());
          s.get(0).setValue(30);
          s.get(1).setValue(40);
          s.get(2).setValue(50);
          s.get(3).setValue(60);
          all(app.mixerPanel, Fader.class).get(1).slideTo(0.7);
          assertEquals(0.3, deck(Side.LEFT).volume(), 1e-9);
          assertEquals(0.4, deck(Side.RIGHT).volume(), 1e-9);
          assertEquals(0.5, mixer.master(), 1e-9);
          assertEquals(0.6, mixer.headphones(), 1e-9);
          assertEquals(0.7, mixer.headMix(), 1e-9);
        });
  }

  @Test
  public void headphoneControlsAreGreyedOutWithoutAHeadphoneOutput() throws Exception {
    store.setSetting("outputs", "MASTER|0|Enceintes\nMASTER|0|Casque Realtek");
    edt(
        () -> {
          build();
          app.tick();
          assertFalse(button(app.left, "Casque").isEnabled());
          assertFalse(button(app.right, "Casque").isEnabled());
          assertFalse(button(app.library, "Préécoute").isEnabled());
          List<JSlider> s = all(app.mixerPanel, JSlider.class);
          assertTrue(s.get(2).isEnabled());
          assertFalse(s.get(3).isEnabled());
          Fader mix = all(app.mixerPanel, Fader.class).get(1);
          assertFalse(mix.isEnabled());
          mix.slideTo(0.7);
          assertEquals(0, mixer.headMix(), 1e-9);
        });
  }

  @Test
  public void burgerMenuHoldsAllTheActions() throws Exception {
    edt(
        () ->
            assertEquals(
                List.of(
                    "Ajouter un dossier…",
                    "Ajouter des morceaux…",
                    "Chercher les nouveaux morceaux",
                    "Importer depuis Mixxx",
                    "Choisir une base Mixxx…",
                    "Analyser BPM, tonalité, volume (6)",
                    "Transcrire les paroles (6)",
                    "Séparer les pistes (6)",
                    "Supprimer les pistes séparées (0 Mo)",
                    "Sorties audio…",
                    "Quatre pistes…",
                    "Vue par pistes…",
                    "Annonces en plein écran",
                    "Karaoké",
                    "Raccourcis clavier…",
                    "Langue / Language"),
                all(app.menu, AbstractButton.class).stream()
                    .map(AbstractButton::getText)
                    .toList()));
  }

  @Test
  public void switchingToEnglishKeepsTheMusicPlaying() throws Exception {
    edt(
        () -> {
          startPlaying(Side.LEFT, false);
          language("Français").doClick(0);
          assertTrue(
              language("Français").isSelected(), "Recliquer la langue en cours la laisse cochée");
          language("English").doClick(0);
          assertTrue(language("English").isSelected());
          assertFalse(language("Français").isSelected());
          app.tick();
          assertTrue(deck(Side.LEFT).playing(), "La musique ne s'arrête pas");
          assertTrue(tip(app.left, "play").contains("<b>Pause</b>"));
          assertTrue(tip(app.right, "play").contains("<b>Play</b>"));
          assertTrue(tip(app.right, "eject").contains("<b>Eject</b>"));
          button(app.mixerPanel, "Fade");
          assertTrue(tip(app.leftQueue, "remove").contains("<b>Remove</b>"));
          assertTrue(tip(app.library, "split").contains("<b>Split in two</b>"));
          assertTrue(
              all(app.menu, AbstractButton.class).stream()
                  .anyMatch(b -> "Audio outputs…".equals(b.getText())));
          assertEquals("Artist", all(app.library, JTable.class).get(0).getModel().getColumnName(0));
          click(app.left, "Pause");
          assertFalse(deck(Side.LEFT).playing(), "Les nouveaux boutons sont branchés");
          build();
          assertTrue(tip(app.left, "eject").contains("<b>Eject</b>"));
          language("Français").doClick(0);
          assertTrue(tip(app.left, "eject").contains("<b>Éjecter</b>"));
        });
  }

  private static String tip(Component root, String id) {
    return button(root, id).getToolTipText();
  }

  private AbstractButton orderItem(String id) {
    return java.util.Arrays.stream(app.library.orderMenu.getComponents())
        .filter(c -> c instanceof AbstractButton b && id.equals(b.getName()))
        .map(c -> (AbstractButton) c)
        .findFirst()
        .orElseThrow();
  }

  private AbstractButton language(String name) {
    for (Component c : app.menu.getComponents())
      if (c instanceof javax.swing.JMenu m)
        for (Component item : m.getMenuComponents())
          if (item instanceof AbstractButton b && name.equals(b.getText())) return b;
    throw new AssertionError("Pas de langue « " + name + " »");
  }

  @Test
  public void reopeningPutsEverythingBack() throws Exception {
    edt(
        () -> {
          session.enqueue(Side.LEFT, tracks.subList(0, 3));
          session.enqueue(Side.RIGHT, tracks.subList(3, 6));
          click(app.left, "Lecture");
          session.loadNext(Side.RIGHT);
          mixer.seek(deck(Side.RIGHT), 42);
          deck(Side.RIGHT).setPfl(true);
          deck(Side.LEFT).setVolume(0.35);
          run(5);
          click(app.mixerPanel, "Auto DJ");
          mixer.setCrossfader(-0.6);
          double left = deck(Side.LEFT).position();
          app.save();
          build();
          app.tick();
          assertEquals(tracks.get(0).id(), deck(Side.LEFT).track().id());
          assertEquals(left, deck(Side.LEFT).position(), 0.1);
          assertEquals(tracks.get(3).id(), deck(Side.RIGHT).track().id());
          assertEquals(42, deck(Side.RIGHT).position(), 0.1);
          assertTrue(deck(Side.RIGHT).pfl());
          assertEquals(0.35, deck(Side.LEFT).volume(), 1e-6);
          assertEquals(-0.6, mixer.crossfader(), 1e-9);
          assertTrue(session.auto());
          assertFalse(deck(Side.LEFT).playing());
          assertEquals(2, session.queue(Side.LEFT).size());
          assertEquals(2, session.queue(Side.RIGHT).size());
          click(app.left, "Lecture");
          assertTrue(deck(Side.LEFT).playing());
        });
  }

  private List<Object> listedTitles() {
    JTable table = all(app.library, JTable.class).get(0);
    List<Object> out = new ArrayList<>();
    for (int r = 0; r < table.getRowCount(); r++) out.add(table.getValueAt(r, 1));
    return out;
  }

  @Test
  public void shuffleReordersTheListAndHolds() throws Exception {
    edt(
        () -> {
          List<Object> alphabetical = listedTitles();
          assertTrue(orderItem("alpha").isEnabled());
          JTable table = all(app.library, JTable.class).get(0);
          table.getRowSorter().toggleSortOrder(1);
          java.util.Set<List<Object>> seen = new java.util.HashSet<>();
          for (int i = 0; i < 30; i++) {
            click(app.library, "Mélanger");
            assertTrue(table.getRowSorter().getSortKeys().isEmpty());
            seen.add(listedTitles());
          }
          assertTrue(seen.size() > 10, "Les clics donnent des ordres différents");
          assertNotNull(button(app.library, "orderMenu"));

          List<Object> shuffled = listedTitles();
          table.selectAll();
          for (int i = 0; i < 90; i++) app.tick();
          assertEquals(shuffled, listedTitles(), "La relecture de la base ne défait rien");
          assertEquals(6, table.getSelectedRowCount());

          click(app.library, "Scinder en deux");
          assertEquals(
              List.of(shuffled.get(0), shuffled.get(2), shuffled.get(4)),
              session.queue(Side.LEFT).stream().map(t -> (Object) t.title()).toList());

          build();
          assertEquals(shuffled, listedTitles(), "L'ordre survit au redémarrage");
          orderItem("alpha").doClick(0);
          app.tick();
          assertEquals(alphabetical, listedTitles());
        });
  }

  private AbstractButton thumb(Side side, String name) {
    return all(panel(side), AbstractButton.class).stream()
        .filter(b -> name.equals(b.getName()))
        .findFirst()
        .orElseThrow();
  }

  @Test
  public void thumbsOnADeck() throws Exception {
    edt(
        () -> {
          app.tick();
          assertFalse(thumb(Side.LEFT, "like").isEnabled(), "Platine vide");
          session.load(Side.LEFT, tracks.get(0));
          session.load(Side.RIGHT, tracks.get(1));
          app.tick();
          thumb(Side.LEFT, "like").doClick(0);
          thumb(Side.RIGHT, "dislike").doClick(0);
          app.tick();
          assertTrue(thumb(Side.LEFT, "like").isSelected());
          assertFalse(thumb(Side.LEFT, "dislike").isSelected());
          assertTrue(thumb(Side.RIGHT, "dislike").isSelected());
          JTable table = all(app.library, JTable.class).get(0);
          assertEquals(1, table.getValueAt(0, 8));
          assertEquals(-1, table.getValueAt(1, 8));

          thumb(Side.LEFT, "dislike").doClick(0);
          app.tick();
          assertFalse(thumb(Side.LEFT, "like").isSelected(), "Un seul pouce à la fois");
          assertEquals(-1, table.getValueAt(0, 8));
          thumb(Side.LEFT, "dislike").doClick(0);
          app.tick();
          assertFalse(thumb(Side.LEFT, "dislike").isSelected(), "Recliquer retire l'avis");
          assertEquals(0, table.getValueAt(0, 8));

          app.save();
          build();
          app.tick();
          assertTrue(thumb(Side.RIGHT, "dislike").isSelected(), "L'avis survit au redémarrage");
        });
  }

  @Test
  public void aThumbDoesNotMoveAShuffledList() throws Exception {
    edt(
        () -> {
          click(app.library, "Mélanger");
          List<Object> shuffled = listedTitles();
          session.load(Side.LEFT, tracks.get(0));
          app.tick();
          thumb(Side.LEFT, "dislike").doClick(0);
          for (int i = 0; i < 60; i++) app.tick();
          assertEquals(shuffled, listedTitles());
        });
  }

  @Test
  public void filesDroppedOnTheWindowOrTheListAreTaken() throws Exception {
    edt(
        () -> {
          List<List<Path>> got = new ArrayList<>();
          javax.swing.JPanel window = new javax.swing.JPanel();
          JTable table = new JTable();
          window.add(new javax.swing.JScrollPane(table));
          FileDrop.install(window, got::add);
          java.io.File file = tmp.toFile();
          var dropped =
              new java.awt.datatransfer.Transferable() {
                public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                  return new java.awt.datatransfer.DataFlavor[] {
                    java.awt.datatransfer.DataFlavor.javaFileListFlavor
                  };
                }

                public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
                  return f.equals(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                }

                public Object getTransferData(java.awt.datatransfer.DataFlavor f) {
                  return List.of(file);
                }
              };
          for (javax.swing.JComponent target : List.of(window, table))
            assertTrue(
                target
                    .getTransferHandler()
                    .importData(new javax.swing.TransferHandler.TransferSupport(target, dropped)));
          assertEquals(List.of(List.of(file.toPath()), List.of(file.toPath())), got);
        });
  }

  @Test
  public void outputChooserPerDeck() throws Exception {
    edt(
        () -> {
          @SuppressWarnings("unchecked")
          javax.swing.JComboBox<String> right = all(app.right, javax.swing.JComboBox.class).get(0);
          right.setSelectedItem("Bluetooth");
          assertEquals("Bluetooth", deck(Side.RIGHT).route());
          assertEquals("", deck(Side.LEFT).route());
          assertEquals("Bluetooth", store.setting("output.RIGHT", ""));
          build();
          assertEquals("Bluetooth", deck(Side.RIGHT).route(), "Le choix survit au redémarrage");
        });
  }

  @Test
  public void queueButtons() throws Exception {
    edt(
        () -> {
          session.enqueue(Side.LEFT, tracks.subList(0, 3));
          session.enqueue(Side.RIGHT, tracks.subList(3, 4));
          app.tick();
          JList<?> list = all(app.leftQueue, JList.class).get(0);
          list.setSelectedIndex(2);
          click(app.leftQueue, "Monter");
          assertEquals(ids(0, 2, 1), ids(session.queue(Side.LEFT)));
          click(app.leftQueue, "Descendre");
          assertEquals(ids(0, 1, 2), ids(session.queue(Side.LEFT)));
          list.setSelectedIndex(0);
          click(app.leftQueue, "Retirer");
          assertEquals(ids(1, 2), ids(session.queue(Side.LEFT)));
          click(app.leftQueue, "Vider");
          assertTrue(session.queue(Side.LEFT).isEmpty());
          assertEquals(ids(3), ids(session.queue(Side.RIGHT)));
        });
  }

  @Test
  public void libraryButtons() throws Exception {
    edt(
        () -> {
          JTable table = all(app.library, JTable.class).get(0);
          table.setRowSelectionInterval(0, 2);
          click(app.library, "◀ Gauche");
          assertEquals(ids(0, 1, 2), ids(session.queue(Side.LEFT)));
          click(app.library, "Droite ▶");
          assertEquals(ids(0, 1, 2), ids(session.queue(Side.RIGHT)));
          session.clear(Side.LEFT);
          session.clear(Side.RIGHT);
          click(app.library, "Scinder en deux");
          assertEquals(ids(0, 2), ids(session.queue(Side.LEFT)));
          assertEquals(ids(1), ids(session.queue(Side.RIGHT)));
          click(app.library, "Préécoute");
          assertTrue(mixer.preview().playing());
          click(app.library, "Préécoute");
          assertNull(mixer.preview().track());
        });
  }

  @Test
  public void rightClickMenu() throws Exception {
    edt(
        () -> {
          JTable table = all(app.library, JTable.class).get(0);
          table.setRowSelectionInterval(4, 4);
          item("Charger sur la platine droite");
          assertEquals(tracks.get(4).id(), deck(Side.RIGHT).track().id());
          assertNull(deck(Side.LEFT).track());
          item("Charger sur la platine gauche");
          assertEquals(tracks.get(4).id(), deck(Side.LEFT).track().id());
          item("Ajouter à la file gauche");
          assertEquals(ids(4), ids(session.queue(Side.LEFT)));
          item("Ajouter à la file droite");
          assertEquals(ids(4), ids(session.queue(Side.RIGHT)));
          table.setRowSelectionInterval(0, 1);
          item("Scinder la sélection en deux");
          assertEquals(ids(4, 0), ids(session.queue(Side.LEFT)));
          assertEquals(ids(4, 1), ids(session.queue(Side.RIGHT)));
        });
  }

  @Test
  public void rightClickOnTheLibraryGivesThumbs() throws Exception {
    edt(
        () -> {
          JTable table = all(app.library, JTable.class).get(0);
          table.setRowSelectionInterval(2, 3);
          item("Pouce en haut");
          assertEquals(1, session.thumbs(tracks.get(2)));
          assertEquals(1, session.thumbs(tracks.get(3)));
          assertEquals(1, store.tracks().get(2).thumbs());
          // Le menu coche ce que toute la sélection a déjà ; recliquer retire.
          TrackMenu.show(app.library.menu, session, List.of(tracks.get(2), tracks.get(3)), false);
          assertTrue(
              ((javax.swing.JCheckBoxMenuItem) button(app.library.menu, "Pouce en haut"))
                  .isSelected());
          item("Pouce en haut");
          assertEquals(0, session.thumbs(tracks.get(2)));
          item("Pouce en bas");
          assertEquals(-1, session.thumbs(tracks.get(3)));
        });
  }

  @Test
  public void listeningHistoryHasItsOwnListWithRightClick() throws Exception {
    long first = store.playStarted(tracks.get(1).id());
    store.playFinished(first, true);
    store.playStarted(tracks.get(4).id());
    edt(
        () -> {
          // Le bouton au-dessus de la liste bascule sur l'historique, mêmes colonnes.
          JTable list = all(app.library, JTable.class).get(0);
          JTable table = all(app.history, JTable.class).get(0);
          assertEquals(list.getColumnCount(), table.getColumnCount());
          for (int c = 0; c < list.getColumnCount(); c++)
            assertEquals(list.getColumnName(c), table.getColumnName(c));
          assertFalse(app.library.showsHistory());
          button(app.library, "history").doClick(0);
          assertTrue(app.library.showsHistory());
          assertEquals(2, table.getRowCount());
          // La plus récente en haut, avec son titre.
          assertEquals("t5", table.getValueAt(0, 1));
          assertEquals("t2", table.getValueAt(1, 1));
          assertFalse(button(app.library, "order").isEnabled());
          table.setRowSelectionInterval(1, 1);
          // Les boutons de la barre agissent sur la sélection de l'historique.
          button(app.library, "toRight").doClick(0);
          assertEquals(ids(1), ids(session.queue(Side.RIGHT)));
          button(app.history.menu, "Charger sur la platine droite").doClick(0);
          assertEquals(tracks.get(1).id(), deck(Side.RIGHT).track().id());
          button(app.history.menu, "Ajouter à la file gauche").doClick(0);
          assertEquals(ids(1), ids(session.queue(Side.LEFT)));
          button(app.history.menu, "Pouce en bas").doClick(0);
          assertEquals(-1, session.thumbs(tracks.get(1)));
          assertEquals(-1, table.getValueAt(1, 8));
          assertEquals(1, table.getSelectedRowCount()); // la sélection survit
          button(app.history.menu, "Montrer dans la bibliothèque").doClick(0);
          assertFalse(app.library.showsHistory());
          assertFalse(((javax.swing.JToggleButton) button(app.library, "history")).isSelected());
          assertEquals(1, list.getSelectedRowCount());
          assertEquals("t2", list.getValueAt(list.getSelectedRow(), 1));
          assertTrue(button(app.library, "order").isEnabled());
        });
  }

  @Test
  public void historyOffersEverythingTheLibraryDoes() throws Exception {
    edt(
        () -> {
          List<String> library = entries(app.library.menu);
          List<String> history = entries(app.history.menu);
          assertEquals(library, history.subList(0, library.size()));
          assertEquals(
              List.of("Montrer dans la bibliothèque"),
              history.subList(library.size(), history.size()));
        });
  }

  /** Les textes des entrées, sans les séparateurs. */
  private static List<String> entries(javax.swing.JPopupMenu menu) {
    return java.util.Arrays.stream(menu.getComponents())
        .filter(c -> c instanceof AbstractButton)
        .map(c -> ((AbstractButton) c).getText())
        .toList();
  }

  @Test
  public void historyRowTooltipGivesTheDate() throws Exception {
    store.playFinished(store.playStarted(tracks.get(0).id()), true);
    edt(
        () -> {
          button(app.library, "history").doClick(0);
          JTable table = all(app.history, JTable.class).get(0);
          java.awt.Rectangle r = table.getCellRect(0, 1, true);
          String tip =
              table.getToolTipText(
                  new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0, r.x + 3, r.y + 3, 0, false));
          assertTrue(tip.startsWith("Écouté le 20"), tip);
          assertTrue(tip.endsWith("En entier"), tip);
        });
  }

  private void fiveListens() {
    for (int i = 0; i < 5; i++) store.playFinished(store.playStarted(tracks.get(i).id()), true);
  }

  @Test
  public void historyComesByPages() throws Exception {
    fiveListens();
    int before = HistoryPanel.pageSize;
    HistoryPanel.pageSize = 2;
    try {
      edt(
          () -> {
            app.history.reload();
            assertEquals(2, app.history.loaded());
            assertFalse(app.history.isComplete());
            app.history.loadMore();
            assertEquals(4, app.history.loaded());
            // Une écoute arrivée entre deux pages décale tout : pas de doublon pour autant.
            store.playFinished(store.playStarted(tracks.get(5).id()), true);
            app.history.loadMore();
            assertEquals(5, app.history.loaded());
            app.history.loadMore();
            assertTrue(app.history.isComplete());
            JTable table = all(app.history, JTable.class).get(0);
            assertEquals(
                5,
                java.util.stream.IntStream.range(0, table.getRowCount())
                    .mapToObj(r -> table.getValueAt(r, 1))
                    .distinct()
                    .count());
          });
    } finally {
      HistoryPanel.pageSize = before;
    }
  }

  @Test
  public void searchingTheHistoryLoadsAllOfIt() throws Exception {
    fiveListens();
    int before = HistoryPanel.pageSize;
    HistoryPanel.pageSize = 2;
    try {
      edt(
          () -> {
            app.history.reload();
            assertEquals(2, app.history.loaded());
            all(app.library, javax.swing.JTextField.class).get(0).setText("t3");
            // la recherche vaut pour la liste comme pour l'historique, qu'elle charge en entier
            assertTrue(app.history.isComplete());
            assertEquals(5, app.history.loaded());
            assertEquals(1, all(app.history, JTable.class).get(0).getRowCount());
          });
    } finally {
      HistoryPanel.pageSize = before;
    }
  }

  private boolean key(int id, int code, char c, int modifiers) {
    return app.shortcuts.dispatch(
        new java.awt.event.KeyEvent(new javax.swing.JPanel(), id, 0, modifiers, code, c), true);
  }

  private void tap(int code, char c) {
    key(java.awt.event.KeyEvent.KEY_PRESSED, code, c, 0);
    key(java.awt.event.KeyEvent.KEY_RELEASED, code, c, 0);
  }

  @Test
  public void keyboardDrivesTheDecksAndTheCrossfader() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          session.load(Side.RIGHT, tracks.get(1));
          app.tick();
          tap(java.awt.event.KeyEvent.VK_L, 'l');
          assertTrue(mixer.deck(Side.RIGHT).playing());
          assertFalse(mixer.deck(Side.LEFT).playing());
          // L'espace agit sur la platine qui joue.
          tap(java.awt.event.KeyEvent.VK_SPACE, ' ');
          assertFalse(mixer.deck(Side.RIGHT).playing());
          tap(java.awt.event.KeyEvent.VK_A, 'a');
          assertTrue(mixer.deck(Side.LEFT).playing());
          tap(java.awt.event.KeyEvent.VK_SPACE, ' ');
          assertFalse(mixer.deck(Side.LEFT).playing());
          // Crossfader : petits pas, grands pas avec Maj.
          mixer.setCrossfader(0);
          double before = mixer.crossfader();
          tap(java.awt.event.KeyEvent.VK_RIGHT, '\uffff');
          assertEquals(before + 0.05, mixer.crossfader(), 1e-9);
          key(
              java.awt.event.KeyEvent.KEY_PRESSED,
              java.awt.event.KeyEvent.VK_LEFT,
              '\uffff',
              java.awt.event.InputEvent.SHIFT_DOWN_MASK);
          assertEquals(before + 0.05 - 0.25, mixer.crossfader(), 1e-9);
          // ↑ et ↓ restent à la liste des morceaux.
          assertFalse(
              key(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.VK_UP, '\uffff', 0));
          assertFalse(
              key(
                  java.awt.event.KeyEvent.KEY_PRESSED,
                  java.awt.event.KeyEvent.VK_DOWN,
                  '\uffff',
                  0));
          // Pouces, Auto DJ.
          tap(java.awt.event.KeyEvent.VK_S, 's');
          assertEquals(1, session.thumbs(Side.LEFT));
          tap(java.awt.event.KeyEvent.VK_N, 'n');
          assertEquals(-1, session.thumbs(Side.RIGHT));
          assertFalse(session.auto());
          tap(java.awt.event.KeyEvent.VK_D, 'd');
          assertTrue(session.auto());
        });
  }

  @Test
  public void keysDoNothingWhileTypingOrWhenAnotherWindowHasFocus() throws Exception {
    edt(
        () -> {
          session.load(Side.LEFT, tracks.get(0));
          javax.swing.JTextField field = new javax.swing.JTextField();
          boolean taken =
              app.shortcuts.dispatch(
                  new java.awt.event.KeyEvent(
                      field,
                      java.awt.event.KeyEvent.KEY_PRESSED,
                      0,
                      0,
                      java.awt.event.KeyEvent.VK_A,
                      'a'),
                  true);
          assertFalse(taken);
          assertFalse(mixer.deck(Side.LEFT).playing());
          assertFalse(
              key(
                  java.awt.event.KeyEvent.KEY_PRESSED,
                  java.awt.event.KeyEvent.VK_A,
                  'a',
                  java.awt.event.InputEvent.CTRL_DOWN_MASK));
          assertFalse(
              app.shortcuts.dispatch(
                  new java.awt.event.KeyEvent(
                      new javax.swing.JPanel(),
                      java.awt.event.KeyEvent.KEY_PRESSED,
                      0,
                      0,
                      java.awt.event.KeyEvent.VK_A,
                      'a'),
                  false));
          assertFalse(mixer.deck(Side.LEFT).playing());
        });
  }

  @Test
  public void tooltipsNameTheirKey() throws Exception {
    edt(
        () -> {
          javax.swing.AbstractButton play = button(app.left, "play");
          assertTrue(play.getToolTipText().contains("Raccourci : A"));
          assertTrue(button(app.right, "eject").getToolTipText().contains("Raccourci : O"));
        });
  }

  private void item(String text) {
    button(app.library.menu, text).doClick(0);
  }

  private List<Long> ids(int... indexes) {
    List<Long> out = new ArrayList<>();
    for (int i : indexes) out.add(tracks.get(i).id());
    return out;
  }

  private static List<Long> ids(List<Track> list) {
    return list.stream().map(Track::id).toList();
  }
}

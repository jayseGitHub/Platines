package com.platines.desktop.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.platines.core.Announce;
import com.platines.core.Decoder;
import com.platines.core.Karaoke;
import com.platines.core.Levels;
import com.platines.core.Mixer;
import com.platines.core.Output;
import com.platines.core.Progress;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.AudioEngine;
import com.platines.desktop.Ffmpeg;
import com.platines.desktop.Jobs;
import com.platines.desktop.LyricsWorker;
import com.platines.desktop.MixxxImport;
import com.platines.desktop.SongMaps;
import com.platines.desktop.SqliteStore;
import com.platines.desktop.StemDecoder;
import com.platines.desktop.StemMix;
import com.platines.desktop.Stems;
import com.platines.desktop.StemsWorker;
import com.platines.desktop.Waveforms;
import com.platines.desktop.WindowsMedia;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** La fenêtre : deux platines et le mixer en haut, la liste entre les deux files en bas. */
public final class App {
  private final SqliteStore store;
  private final Path root;
  private final Mixer mixer;
  private final Session session;
  private final AudioEngine engine;
  private final ExecutorService background =
      Executors.newFixedThreadPool(
          2,
          r -> {
            Thread t = new Thread(r, "platines-fond");
            t.setDaemon(true);
            return t;
          });
  private final JFrame frame = new JFrame("Platines");

  {
    frame.setIconImages(AppIcon.all());
  }

  private final JLabel status = new JLabel(" ");
  private java.awt.Font statusFont;
  private final JLabel notice = new JLabel();
  private JMenuItem analyse;
  private JMenuItem transcribe, separate, deleteStems;
  final JPopupMenu menu = new JPopupMenu();
  DeckPanel left, right;
  MixerPanel mixerPanel;
  QueuePanel leftQueue, rightQueue;
  LibraryPanel library;
  HistoryPanel history;
  private final List<String> devices;
  private Progress lastProgress;
  // Dernière place de la fenêtre quand elle n'était ni agrandie ni réduite.
  private java.awt.Rectangle place = new java.awt.Rectangle();
  private boolean audio;
  private final Jobs jobs;
  private long lastTick = System.nanoTime();
  private int ticks;

  private App(SqliteStore store, Path root) {
    this(store, root, new Ffmpeg(root), AudioEngine.devices());
  }

  // Les lignes qu'on entend des morceaux séparés, réglées par le karaoké ou la vue par pistes.
  final StemMix stemMix = new StemMix();

  /** Construit la fenêtre sans l'afficher et sans ouvrir de sortie audio. */
  App(SqliteStore store, Path root, Decoder decoder, List<String> devices) {
    this.store = store;
    this.root = root;
    this.devices = devices;
    Texts.use(
        System.getProperty("platines.lang", store.setting("language", Texts.systemLanguage())));
    mixer = new Mixer(decoder instanceof Ffmpeg f ? new StemDecoder(f, stemMix) : decoder);
    session = new Session(mixer, store);
    Levels.restore(store, mixer, session);
    session.restoreState();
    engine = new AudioEngine(mixer);
    jobs =
        new Jobs(
            store,
            root,
            p -> SwingUtilities.invokeLater(() -> show(p)),
            () -> SwingUtilities.invokeLater(this::reload));

    build();
    Runnable unplug = shortcuts.install(frame);
    frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    frame.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            unplug.run();
            shutdown();
          }
        });
  }

  /** Ce que font les touches : les panneaux sont refaits au changement de langue, on les relit. */
  final Shortcuts shortcuts =
      new Shortcuts(
          new Shortcuts.Target() {
            public void deck(Side side, String id) {
              (side == Side.LEFT ? left : right).press(id);
            }

            public void playCurrent() {
              (session.currentSide() == Side.LEFT ? left : right).press("play");
            }

            public void auto() {
              mixerPanel.toggleAuto();
            }

            public void fade() {
              mixerPanel.fadeNow();
            }

            public void nudge(double delta) {
              mixerPanel.nudge(delta);
            }

            public void zoom(double factor) {
              WaveView.setSpan(WaveView.span() * factor);
            }
          });

  private void votesChanged() {
    library.setTracks(store.tracks());
    library.refreshHistory();
  }

  private void showShortcuts() {
    StringBuilder h =
        new StringBuilder("<html><table cellpadding='2'><tr><td></td><td><b>")
            .append(Texts.t("mixer.left"))
            .append("</b></td><td><b>")
            .append(Texts.t("mixer.right"))
            .append("</b></td></tr>");
    for (String a : Shortcuts.DECK_ACTIONS)
      h.append("<tr><td>")
          .append(Texts.title(a))
          .append("</td><td>")
          .append(Shortcuts.key(Side.LEFT, a))
          .append("</td><td>")
          .append(Shortcuts.key(Side.RIGHT, a))
          .append("</td></tr>");
    h.append("</table><br>").append(Texts.t("shortcuts.global")).append("</html>");
    JOptionPane.showMessageDialog(
        frame, h.toString(), Texts.t("menu.shortcuts"), JOptionPane.PLAIN_MESSAGE);
  }

  private void show(Progress progress) {
    lastProgress = progress;
    if (lanes != null) lanes.progress(progress);
    say(Texts.describe(progress));
  }

  /** Le message du haut peut citer un titre : il lui faut parfois une autre police. */
  private void say(String text) {
    if (statusFont == null) statusFont = status.getFont();
    status.setFont(Glyphs.fit(statusFont, text));
    status.setText(text);
  }

  /** Change la langue sans relancer : on refait les panneaux, le mixer et le son continuent. */
  void setLanguage(String language) {
    if (language.equals(Texts.language())) return;
    Texts.use(language);
    store.setSetting("language", language);
    mixer.eject(mixer.preview());
    boolean playingGame = game != null, singing = karaoke != null, mixing = lanes != null;
    closeGame();
    closeKaraoke();
    closeLanes();
    build();
    if (playingGame) openGame();
    if (singing) openKaraoke();
    if (mixing) openLanes();
    if (lastProgress != null) say(Texts.describe(lastProgress));
    if (!notice.getText().isEmpty()) notice.setText(Texts.t("outputs.skipped"));
  }

  /** Construit tout ce qui porte du texte, dans la langue en cours. */
  private void build() {
    left =
        new DeckPanel(
            Side.LEFT,
            mixer,
            session,
            store,
            () -> root,
            background,
            devices,
            device -> outputChosen(Side.LEFT, device),
            this::votesChanged);
    right =
        new DeckPanel(
            Side.RIGHT,
            mixer,
            session,
            store,
            () -> root,
            background,
            devices,
            device -> outputChosen(Side.RIGHT, device),
            this::votesChanged);
    mixerPanel = new MixerPanel(mixer, session);
    leftQueue = new QueuePanel(Side.LEFT, session);
    rightQueue = new QueuePanel(Side.RIGHT, session);
    library = new LibraryPanel(mixer, session, store);
    library.tagger = tagger;
    library.lyricsOf = this::editLyrics;
    history = library.history;

    JPanel content = new JPanel(new BorderLayout());
    content.add(toolbar(), BorderLayout.NORTH);
    JPanel top = new JPanel(new GridBagLayout());
    GridBagConstraints c = new GridBagConstraints();
    c.fill = GridBagConstraints.BOTH;
    c.weighty = 1;
    c.weightx = 1;
    top.add(left, c);
    c.weightx = 0;
    top.add(mixerPanel, c);
    c.weightx = 1;
    top.add(right, c);
    left.setPreferredSize(new Dimension(480, 310));
    right.setPreferredSize(new Dimension(480, 310));
    mixerPanel.setPreferredSize(new Dimension(300, 310));
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.add(leftQueue, BorderLayout.WEST);
    bottom.add(library, BorderLayout.CENTER);
    bottom.add(rightQueue, BorderLayout.EAST);
    JPanel body = new JPanel(new BorderLayout());
    body.add(top, BorderLayout.NORTH);
    body.add(bottom, BorderLayout.CENTER);
    content.add(body, BorderLayout.CENTER);
    frame.setContentPane(content);
    FileDrop.install(content, jobs::add);
    reload();
    refreshHeadphones();
    left.refresh();
    right.refresh();
    mixerPanel.refresh();
    leftQueue.refresh();
    rightQueue.refresh();
    frame.revalidate();
    frame.repaint();
  }

  /** Une seule ligne : le menu à gauche, les messages à sa suite. */
  private JPanel toolbar() {
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    JMenuItem folder = new JMenuItem(Texts.t("menu.addFolder"));
    folder.setToolTipText(Texts.tip("addFolder"));
    folder.addActionListener(e -> chooseMusic(JFileChooser.DIRECTORIES_ONLY));
    JMenuItem files = new JMenuItem(Texts.t("menu.addTracks"));
    files.setToolTipText(Texts.tip("addTracks"));
    files.addActionListener(e -> chooseMusic(JFileChooser.FILES_ONLY));
    JMenuItem scan = new JMenuItem(Texts.t("menu.scan"));
    scan.setToolTipText(Texts.tip("scan"));
    scan.addActionListener(e -> jobs.scan());
    JMenuItem mixxx = new JMenuItem(Texts.t("menu.importMixxx"));
    mixxx.setToolTipText(Texts.tip("importMixxx"));
    mixxx.addActionListener(
        e -> {
          Path found = MixxxImport.defaultDatabase();
          if (java.nio.file.Files.isRegularFile(found)) jobs.importMixxx(found);
          else chooseMixxx();
        });
    JMenuItem otherMixxx = new JMenuItem(Texts.t("menu.chooseMixxx"));
    otherMixxx.setToolTipText(Texts.tip("chooseMixxx"));
    otherMixxx.addActionListener(e -> chooseMixxx());
    analyse = new JMenuItem();
    analyse.setToolTipText(Texts.tip("analyse"));
    analyse.addActionListener(e -> jobs.analyse());
    transcribe = new JMenuItem();
    transcribe.setToolTipText(Texts.tip("transcribe"));
    transcribe.addActionListener(e -> jobs.transcribe());
    separate = new JMenuItem();
    separate.setToolTipText(Texts.tip("stems"));
    separate.addActionListener(
        e -> {
          if (jobs.separating()) jobs.stopSeparation();
          else jobs.separateLibrary();
          showStems();
        });
    deleteStems = new JMenuItem();
    deleteStems.setToolTipText(Texts.tip("deleteStems"));
    deleteStems.addActionListener(e -> confirmDeleteStems());
    JMenu languages = new JMenu(Texts.t("menu.language"));
    languages.setToolTipText(Texts.tip("language"));
    javax.swing.ButtonGroup oneLanguage = new javax.swing.ButtonGroup();
    for (String code : Texts.LANGUAGES) {
      JRadioButtonMenuItem choice =
          new JRadioButtonMenuItem(Texts.name(code), code.equals(Texts.language()));
      choice.addActionListener(e -> setLanguage(code));
      oneLanguage.add(choice);
      languages.add(choice);
    }
    JMenuItem outputs = new JMenuItem(Texts.t("menu.outputs"));
    outputs.setToolTipText(Texts.tip("outputs"));
    outputs.addActionListener(
        e -> {
          List<Output> chosen = OutputsDialog.ask(frame, outputs());
          if (chosen == null) return;
          store.setSetting("outputs", Output.format(chosen));
          refreshHeadphones();
          startAudio();
        });
    menu.removeAll();
    menu.add(folder);
    menu.add(files);
    menu.add(scan);
    menu.addSeparator();
    menu.add(mixxx);
    menu.add(otherMixxx);
    menu.addSeparator();
    menu.add(analyse);
    menu.add(transcribe);
    menu.add(separate);
    menu.add(deleteStems);
    menu.addSeparator();
    menu.add(outputs);
    JMenuItem play = new JMenuItem(Texts.t("menu.game"));
    play.setToolTipText(Texts.tip("game"));
    play.addActionListener(e -> openGame());
    menu.add(play);
    JMenuItem rows = new JMenuItem(Texts.t("menu.lanes"));
    rows.setToolTipText(Texts.tip("lanes"));
    rows.addActionListener(e -> openLanes());
    menu.add(rows);
    JCheckBoxMenuItem announced =
        new JCheckBoxMenuItem(
            Texts.t("menu.announce"), "true".equals(store.setting("announce", "false")));
    announced.setToolTipText(Texts.tip("announce"));
    announced.addActionListener(
        e -> store.setSetting("announce", Boolean.toString(announced.isSelected())));
    menu.add(announced);
    karaokeItem = new JCheckBoxMenuItem(Texts.t("menu.karaoke"), karaoke != null);
    karaokeItem.setToolTipText(Texts.tip("karaoke"));
    karaokeItem.addActionListener(
        e -> {
          if (karaokeItem.isSelected()) openKaraoke();
          else closeKaraoke();
        });
    menu.add(karaokeItem);

    JMenuItem keys = new JMenuItem(Texts.t("menu.shortcuts"));
    keys.setToolTipText(Texts.tip("shortcuts"));
    keys.addActionListener(e -> showShortcuts());
    menu.add(keys);
    menu.add(languages);
    JButton burger = new JButton(new BurgerIcon());
    burger.setFocusable(false);
    burger.setName("burger");
    burger.setToolTipText(Texts.tip("burger"));
    burger.addActionListener(
        e -> {
          showStems();
          menu.show(burger, 0, burger.getHeight());
        });
    bar.add(burger);
    bar.add(status);
    notice.setForeground(new java.awt.Color(0xff8c1a));
    bar.add(notice);
    return bar;
  }

  private void chooseMusic(int mode) {
    JFileChooser chooser = new JFileChooser();
    chooser.setFileSelectionMode(mode);
    chooser.setMultiSelectionEnabled(true);
    chooser.setDialogTitle(
        mode == JFileChooser.DIRECTORIES_ONLY
            ? Texts.t("chooser.folder")
            : Texts.t("chooser.tracks"));
    if (mode == JFileChooser.FILES_ONLY)
      chooser.setFileFilter(
          new javax.swing.filechooser.FileNameExtensionFilter(
              Texts.t("chooser.musicFilter"),
              "mp3",
              "ogg",
              "oga",
              "opus",
              "flac",
              "m4a",
              "aac",
              "wav",
              "wma"));
    if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
    jobs.add(java.util.Arrays.stream(chooser.getSelectedFiles()).map(File::toPath).toList());
  }

  private void chooseMixxx() {
    Path usual = MixxxImport.defaultDatabase();
    JFileChooser chooser = new JFileChooser(usual.getParent().toFile());
    chooser.setDialogTitle(Texts.t("chooser.mixxx"));
    chooser.setFileFilter(
        new javax.swing.filechooser.FileNameExtensionFilter(
            Texts.t("chooser.mixxxFilter"), "sqlite"));
    chooser.setSelectedFile(usual.toFile());
    if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION)
      jobs.importMixxx(chooser.getSelectedFile().toPath());
  }

  /** Trois traits, dessinés : le caractère ☰ manque dans certaines polices. */
  private static final class BurgerIcon implements javax.swing.Icon {
    public int getIconWidth() {
      return 16;
    }

    public int getIconHeight() {
      return 16;
    }

    public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
      g.setColor(c.getForeground());
      for (int i = 0; i < 3; i++) g.fillRect(x, y + 2 + i * 5, 16, 2);
    }
  }

  Mixer mixer() {
    return mixer;
  }

  Session session() {
    return session;
  }

  private void outputChosen(Side side, String device) {
    Levels.saveRoute(store, side, device);
    if (audio) startAudio();
  }

  private List<Output> outputs() {
    List<String> devices = AudioEngine.devices();
    String fallback =
        devices.isEmpty()
            ? ""
            : Output.format(List.of(new Output(devices.get(0), Output.Role.MASTER, 0)));
    return Output.parse(store.setting("outputs", fallback));
  }

  private void refreshHeadphones() {
    boolean available = outputs().stream().anyMatch(o -> o.role() != Output.Role.MASTER);
    mixerPanel.setHeadphonesAvailable(available);
    left.setHeadphonesAvailable(available);
    right.setHeadphonesAvailable(available);
    library.setHeadphonesAvailable(available);
  }

  private void startAudio() {
    audio = true;
    engine.start(outputs());
    left.showOutput();
    right.showOutput();
    notice.setText(engine.defaultSkipped() ? Texts.t("outputs.skipped") : "");
    if (!engine.problems().isEmpty())
      JOptionPane.showMessageDialog(
          frame,
          Texts.t("outputs.failed")
              + "\n"
              + String.join(
                  "\n",
                  engine.problems().stream()
                      .map(
                          p ->
                              p.device()
                                  + " : "
                                  + (p.detail() == null
                                      ? Texts.t("outputs.deviceMissing")
                                      : p.detail()))
                      .toList()),
          Texts.t("outputs.title"),
          JOptionPane.WARNING_MESSAGE);
  }

  private void reload() {
    List<Track> tracks = store.tracks();
    library.setTracks(tracks);
    background.execute(library::refreshLyrics);
    session.reload();
    long unanalysed = tracks.stream().filter(t -> t.analysis().isEmpty()).count();
    analyse.setText(
        jobs.analysing() ? Texts.t("menu.stopAnalysis") : Texts.t("menu.analyse", unanalysed));
    analyse.setEnabled(jobs.analysing() || unanalysed > 0);
    java.util.Set<Long> heard = store.lyricsDone();
    long unheard = tracks.stream().filter(t -> !heard.contains(t.id())).count();
    transcribe.setText(
        jobs.transcribing() ? Texts.t("menu.stopLyrics") : Texts.t("menu.lyrics", unheard));
    transcribe.setEnabled(jobs.transcribing() || (LyricsWorker.available() && unheard > 0));
    showStems();
  }

  // Recompté aussi à l'ouverture du menu : des pistes ont pu être effacées à la main.
  private void showStems() {
    java.util.Set<Long> ready = Stems.ready(store);
    stemMix.ready(ready);
    java.util.Set<Long> noted = new java.util.HashSet<>(ready);
    noted.addAll(store.failedStems());
    long todo = store.tracks().stream().filter(t -> !noted.contains(t.id())).count();
    separate.setText(jobs.separating() ? Texts.t("menu.stopStems") : Texts.t("menu.stems", todo));
    separate.setEnabled(jobs.separating() || (StemsWorker.available() && todo > 0));
    deleteStems.setText(Texts.t("menu.deleteStems", Math.ceilDiv(Stems.bytes(), 1_000_000L)));
    deleteStems.setEnabled(Stems.count() > 0);
  }

  // Comptés large : un peu plus que la durée en calcul, et 77 ko par seconde de musique.
  private void separateTracks(List<Track> tracks) {
    if (!StemsWorker.available()) {
      JOptionPane.showMessageDialog(frame, Texts.t("stems.missing"));
      return;
    }
    java.util.Set<Long> ready = Stems.ready(store);
    List<Track> todo = tracks.stream().filter(t -> !ready.contains(t.id())).toList();
    if (todo.isEmpty()) return;
    double seconds = todo.stream().mapToDouble(Track::duration).sum();
    if (seconds > 1800
        && JOptionPane.showConfirmDialog(
                frame,
                Texts.t(
                    "stems.confirm",
                    todo.size(),
                    (int) Math.ceil(seconds * 1.1 / 3600),
                    (int) Math.ceil(seconds * 77e3 / 1e9)),
                Texts.title("stems"),
                JOptionPane.OK_CANCEL_OPTION)
            != JOptionPane.OK_OPTION) return;
    jobs.separate(todo);
    showStems();
  }

  private void confirmDeleteStems() {
    int ok =
        JOptionPane.showConfirmDialog(
            frame,
            Texts.t("stems.deleteConfirm", Stems.count()),
            Texts.title("deleteStems"),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.WARNING_MESSAGE);
    if (ok != JOptionPane.OK_OPTION) return;
    // Les platines reviennent d'abord aux fichiers d'origine, et lâchent ceux qu'on efface.
    stemMix.ready(java.util.Set.of());
    for (var deck : List.of(mixer.deck(Side.LEFT), mixer.deck(Side.RIGHT), mixer.preview()))
      if (deck.track() != null && !deck.playing()) mixer.seek(deck, deck.position());
    jobs.deleteStems();
  }

  private long shownRevision = -1, shownMinute = -1;

  void tick() {
    long now = System.nanoTime();
    double elapsed = (now - lastTick) / 1e9;
    session.tick(elapsed);
    lastTick = now;
    announce(elapsed);
    left.refresh();
    right.refresh();
    mixerPanel.refresh();
    leftQueue.refresh();
    rightQueue.refresh();
    library.refresh();
    if (media != null) showMedia();
    // Les compteurs d'écoute changent rarement : on regarde une fois par seconde s'ils ont bougé.
    if (++ticks % 30 == 0) {
      long revision = store.revision(), minute = System.currentTimeMillis() / 60_000;
      if (revision != shownRevision) library.setTracks(store.tracks());
      // L'historique se relit aussi chaque minute : ses dates sont relatives au jour courant.
      if (revision != shownRevision || minute != shownMinute) {
        library.refreshHistory();
        left.reloadLyrics();
        right.reloadLyrics();
        if (game != null) game.panel.reloadLyrics();
        if (karaoke != null) karaoke.karaoke.reload();
      }
      shownRevision = revision;
      shownMinute = minute;
      jobs.want(wantedLyrics());
      // Pas seulement à la fermeture : un plantage ou un Windows qui s'éteint ne préviennent pas.
      session.saveState();
    }
  }

  private Announce announcer;
  private AnnounceWindow announceWindow;

  // Le compte du temps tourne toujours ; la fenêtre n'existe que si le menu la demande.
  private void announce(double elapsed) {
    if (announcer == null) announcer = new Announce(mixer, session);
    Announce.Card card = announcer.tick(elapsed);
    boolean wanted = "true".equals(store.setting("announce", "false"));
    // En plein écran, le jeu montre lui-même l'annonce.
    if (game != null) game.panel.announce(wanted ? card : null);
    // Jamais de fenêtre pour une capture ou un test : ils n'ouvrent pas le son.
    if (!audio || !wanted) {
      closeAnnounce();
      return;
    }
    if (announceWindow == null) announceWindow = new AnnounceWindow();
    announceWindow.update(
        card,
        frame.getGraphicsConfiguration().getDevice(),
        (frame.getExtendedState() & JFrame.ICONIFIED) != 0,
        shownScreens(game, karaoke, lanes));
  }

  // Les écrans où le jeu ou le karaoké sont à voir.
  private static java.util.Set<java.awt.GraphicsDevice> shownScreens(JFrame... windows) {
    java.util.Set<java.awt.GraphicsDevice> screens = new java.util.HashSet<>();
    for (JFrame w : windows)
      if (w != null && w.isVisible() && (w.getExtendedState() & JFrame.ICONIFIED) == 0)
        screens.add(w.getGraphicsConfiguration().getDevice());
    return screens;
  }

  KaraokeWindow karaoke;
  private JCheckBoxMenuItem karaokeItem;

  // Une seule vue à la fois : en ouvrir une ferme les deux autres.
  private void openKaraoke() {
    closeGame();
    closeLanes();
    if (karaoke == null) karaoke = karaokeWindow();
    showStems();
    karaokeItem.setSelected(true);
    karaoke.open();
  }

  /** La fenêtre du karaoké, pas encore montrée. */
  KaraokeWindow karaokeWindow() {
    return new KaraokeWindow(
        store,
        frame.getGraphicsConfiguration().getDevice(),
        new Karaoke(mixer, session, store, engine::latency),
        side -> (side == Side.LEFT ? left : right).press("play"),
        stemMix,
        // L'évènement arrive plus tard : une autre fenêtre a pu être ouverte entre-temps.
        window -> {
          if (karaoke != window) return;
          karaoke = null;
          karaokeItem.setSelected(false);
          stemMix.reset();
        });
  }

  private void closeKaraoke() {
    if (karaoke == null) return;
    karaoke.dispose();
    karaoke = null;
    karaokeItem.setSelected(false);
    stemMix.reset();
  }

  StemsWindow lanes;
  private final ExecutorService laneWaves =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-pistes-ondes");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
          });

  private void openLanes() {
    closeGame();
    closeKaraoke();
    if (lanes == null) lanes = lanesWindow();
    showStems();
    stemMix.wanted(true);
    lanes.open();
  }

  /** La fenêtre de la vue par pistes, pas encore montrée. */
  StemsWindow lanesWindow() {
    return new StemsWindow(
        store,
        frame.getGraphicsConfiguration().getDevice(),
        mixer,
        session,
        stemMix,
        t -> {
          try {
            return Waveforms.stems(Stems.file(t.id()), t.duration());
          } catch (IOException e) {
            return null; // Fichier illisible : des lignes sans onde.
          }
        },
        laneWaves,
        engine::latency,
        side -> (side == Side.LEFT ? left : right).press("play"),
        t -> separateTracks(List.of(t)),
        window -> {
          if (lanes != window) return;
          lanes = null;
          stemMix.reset();
        });
  }

  private void closeLanes() {
    if (lanes == null) return;
    lanes.dispose();
    lanes = null;
    stemMix.reset();
  }

  private void closeAnnounce() {
    if (announceWindow != null) announceWindow.dispose();
    announceWindow = null;
  }

  // La session média de Windows, seulement pour la fenêtre réellement ouverte.
  private WindowsMedia media;

  private void showMedia() {
    Track t = mixer.deck(session.currentSide()).track();
    media.show(
        mixer.deck(Side.LEFT).playing() || mixer.deck(Side.RIGHT).playing(),
        t == null ? "Platines" : t.title(),
        t == null ? "" : t.artist());
  }

  private void remote(WindowsMedia.Button button) {
    switch (button) {
      case PLAY -> session.play();
      case PAUSE -> session.pause();
      case NEXT -> session.next();
      case PREVIOUS -> session.previous();
    }
  }

  GameWindow game;

  /** Ouvre « Quatre pistes », ou ramène sa fenêtre devant. */
  private void openGame() {
    closeKaraoke();
    closeLanes();
    if (game == null) game = gameWindow();
    game.open();
  }

  /** La fenêtre du jeu, pas encore montrée. */
  GameWindow gameWindow() {
    ExecutorService worker =
        Executors.newSingleThreadExecutor(
            r -> {
              Thread t = new Thread(r, "platines-jeu");
              t.setDaemon(true);
              t.setPriority(Thread.MIN_PRIORITY);
              return t;
            });
    return new GameWindow(
        store,
        frame.getGraphicsConfiguration().getDevice(),
        worker,
        close ->
            new GamePanel(
                mixer,
                session,
                store,
                t -> SongMaps.of(store, root.resolve(t.path()), t),
                worker,
                SwingUtilities::invokeLater,
                engine::latency,
                side -> (side == Side.LEFT ? left : right).press("play"),
                close),
        // L'évènement arrive plus tard : une autre fenêtre a pu être ouverte entre-temps.
        window -> {
          if (game == window) game = null;
        });
  }

  private void closeGame() {
    if (game != null) game.dispose();
    game = null;
  }

  private javax.swing.JDialog lyricsWindow;
  private LyricsEditor lyricsEditor;

  private void editLyrics(Track t) {
    if (lyricsWindow != null && !closeLyrics()) return;
    lyricsEditor = lyricsEditor(t);
    var window =
        new javax.swing.JDialog(
            frame, Texts.t("lyrics.title", t.artist(), t.title()), false /* non modale */);
    lyricsWindow = window;
    window.setContentPane(lyricsEditor);
    window.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
    window.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent e) {
            closeLyrics();
          }
        });
    LyricsEditor shown = lyricsEditor;
    Timer follow = new Timer(100, e -> shown.tick());
    follow.start();
    window.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            follow.stop();
          }
        });
    window.setSize(760, 540);
    window.setLocationRelativeTo(frame);
    window.setVisible(true);
  }

  LyricsEditor lyricsEditor(Track t) {
    return new LyricsEditor(
        t,
        store.lyrics(t.id()),
        mixer,
        session,
        LyricsWorker.available()
            ? (language, follow, done) -> jobs.redo(t, language, follow, done)
            : null,
        lyrics -> {
          store.saveLyrics(t.id(), lyrics);
          left.lyricsChanged();
          right.lyricsChanged();
          if (game != null) game.panel.lyricsChanged();
          if (karaoke != null) karaoke.karaoke.reload();
          background.execute(library::refreshLyrics);
        },
        this::closeLyrics);
  }

  /** Ferme la fenêtre des paroles ; faux si la personne préfère garder ses modifications. */
  private boolean closeLyrics() {
    if (lyricsWindow == null) return true;
    if (lyricsEditor.dirty()
        && JOptionPane.showConfirmDialog(
                lyricsWindow,
                Texts.t("lyrics.discard"),
                lyricsWindow.getTitle(),
                JOptionPane.OK_CANCEL_OPTION)
            != JOptionPane.OK_OPTION) return false;
    lyricsEditor.closed();
    lyricsWindow.dispose();
    lyricsWindow = null;
    return true;
  }

  private final LibraryPanel.Tagger tagger =
      new LibraryPanel.Tagger() {
        @Override
        public boolean running() {
          return jobs.tagging();
        }

        @Override
        public void write(List<Track> tracks) {
          if (jobs.tagging()) {
            jobs.stopTagging();
            return;
          }
          int ok =
              JOptionPane.showConfirmDialog(
                  frame,
                  Texts.t("tags.confirm", tracks.size()),
                  Texts.t("tags.title"),
                  JOptionPane.OK_CANCEL_OPTION,
                  JOptionPane.WARNING_MESSAGE);
          if (ok == JOptionPane.OK_OPTION) jobs.writeTags(tracks, busyTracks());
        }

        @Override
        public void separate(List<Track> tracks) {
          separateTracks(tracks);
        }
      };

  /** Les morceaux qu'on est en train de jouer : on n'y touche pas. */
  private java.util.Set<Long> busyTracks() {
    java.util.Set<Long> ids = new java.util.HashSet<>();
    for (var deck : List.of(mixer.deck(Side.LEFT), mixer.deck(Side.RIGHT), mixer.preview()))
      if (deck.track() != null) ids.add(deck.track().id());
    return ids;
  }

  private List<Long> wantedLyrics() {
    List<Long> ids = new java.util.ArrayList<>();
    for (Side side : Side.values()) {
      Track t = mixer.deck(side).track();
      if (t != null) ids.add(t.id());
    }
    // Les deux files de front : la droite n'attend pas la fin de la gauche.
    List<Track> one = session.queue(Side.LEFT), other = session.queue(Side.RIGHT);
    for (int i = 0; i < Math.max(one.size(), other.size()); i++) {
      if (i < one.size()) ids.add(one.get(i).id());
      if (i < other.size()) ids.add(other.get(i).id());
    }
    return ids;
  }

  /** Tout ce qu'on doit retrouver au prochain lancement. */
  void save() {
    session.saveState();
    Levels.save(store, mixer, session);
  }

  private void shutdown() {
    closeGame();
    closeKaraoke();
    closeLanes();
    closeAnnounce();
    save();
    store.setSetting("window", WindowPlace.encode(place, frame.getExtendedState()));
    jobs.stop();
    engine.close();
    store.close();
    System.exit(0);
  }

  // Sous macOS, ⌘Q arrête Java d'un coup, sans rien enregistrer : on demande de fermer les
  // fenêtres, ce qui passe par shutdown. Les autres systèmes n'ont pas ce réglage.
  private static void closeWindowsOnQuit() {
    if (java.awt.Desktop.isDesktopSupported()
        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.APP_QUIT_STRATEGY))
      java.awt.Desktop.getDesktop()
          .setQuitStrategy(java.awt.desktop.QuitStrategy.CLOSE_ALL_WINDOWS);
  }

  public static void open(SqliteStore store, Path root) {
    FlatDarkLaf.setup();
    SwingUtilities.invokeLater(
        () -> {
          App app = new App(store, root);
          app.placeWindow();
          app.frame.setVisible(true);
          closeWindowsOnQuit();
          app.startAudio();
          app.media = WindowsMedia.open(b -> SwingUtilities.invokeLater(() -> app.remote(b)));
          new Timer(33, e -> app.tick()).start();
          // Premier lancement : import puis scan. Ensuite : on cherche juste les nouveaux fichiers.
          if (store.tracks().isEmpty()) app.jobs.firstRun();
          else app.jobs.scan();
        });
  }

  /** Remet la fenêtre où elle était, si cet écran est encore là. */
  private void placeWindow() {
    List<java.awt.Rectangle> screens =
        java.util.Arrays.stream(
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            .map(d -> d.getDefaultConfiguration().getBounds())
            .toList();
    String saved = store.setting("window", "");
    java.awt.Rectangle before = WindowPlace.bounds(saved, screens);
    if (before == null) {
      frame.setSize(1400, 860);
      frame.setLocationRelativeTo(null);
    } else frame.setBounds(before);
    place = frame.getBounds();
    frame.addComponentListener(
        new java.awt.event.ComponentAdapter() {
          @Override
          public void componentMoved(java.awt.event.ComponentEvent e) {
            remember();
          }

          @Override
          public void componentResized(java.awt.event.ComponentEvent e) {
            remember();
          }

          private void remember() {
            // Plus tard : au moment de l'agrandissement, la taille change avant l'état.
            SwingUtilities.invokeLater(
                () -> {
                  if (frame.getExtendedState() == JFrame.NORMAL) place = frame.getBounds();
                });
          }
        });
    if (WindowPlace.maximized(saved)) frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
  }

  /** Dessine la fenêtre dans un PNG sans l'afficher ni ouvrir de sortie audio. */
  public static void screenshot(SqliteStore store, Path root, File png) throws Exception {
    FlatDarkLaf.setup();
    App[] holder = new App[1];
    SwingUtilities.invokeAndWait(
        () -> {
          App app = holder[0] = new App(store, root);
          List<Track> tracks =
              store.tracks().stream()
                  .filter(t -> t.analysis().equals("mixxx") && t.duration() > 180)
                  .limit(14)
                  .toList();
          if (tracks.size() == 14) {
            app.session.split(tracks.subList(2, 14));
            app.session.load(Side.LEFT, tracks.get(0));
            app.session.load(Side.RIGHT, tracks.get(1));
          }
          if (Boolean.getBoolean("platines.history")) app.library.showHistory(true);
          app.tick();
        });
    Thread.sleep(6000); // le temps de calculer les deux formes d'onde
    SwingUtilities.invokeAndWait(
        () -> {
          App app = holder[0];
          app.tick();
          String[] size = System.getProperty("platines.size", "1400x830").split("x");
          int w = Integer.parseInt(size[0]), h = Integer.parseInt(size[1]);
          app.frame.setSize(w, h + 30);
          app.frame.addNotify();
          app.frame.validate();
          BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
          var pane = app.frame.getContentPane();
          pane.setSize(w, h);
          layoutTree(pane);
          Graphics2D g = img.createGraphics();
          pane.printAll(g);
          g.dispose();
          try {
            ImageIO.write(img, "png", png);
          } catch (IOException e) {
            throw new IllegalStateException(e);
          }
          for (var l : app.frame.getWindowListeners()) app.frame.removeWindowListener(l);
          app.frame.dispose();
        });
  }

  private static void layoutTree(java.awt.Component c) {
    c.doLayout();
    if (c instanceof java.awt.Container box)
      for (java.awt.Component child : box.getComponents()) layoutTree(child);
  }
}

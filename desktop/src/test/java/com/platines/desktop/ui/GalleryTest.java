package com.platines.desktop.ui;

import static org.junit.Assume.assumeNotNull;

import com.formdev.flatlaf.FlatDarkLaf;
import com.platines.core.Decoder;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.desktop.SqliteStore;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Dessine chaque contrôle de la vraie fenêtre, avec son infobulle réelle, et écrit une page {@code
 * galerie.html}. Ne tourne que si {@code -Pshots=<dossier>} est donné : {@code gradlew
 * :desktop:test --tests '*GalleryTest' -Pshots=C:\chemin\galerie}. Si le dossier contient {@code
 * vue.png} (capture de la fenêtre avec {@code --shot}), elle ouvre la page. Les titres et les
 * explications viennent des textes de l'application ({@code tip.*}), dans la langue {@code
 * -Dplatines.lang}.
 */
public class GalleryTest {
  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  static final double SCALE = 2;
  private static final Decoder SOUND =
      (track, from) ->
          new PcmSource() {
            public int read(float[] dst, int frames) {
              for (int f = 0; f < frames; f++) {
                dst[2 * f] = 0.5f;
                dst[2 * f + 1] = 0.35f;
              }
              return frames;
            }

            public void close() {}
          };

  /** Une carte : une ou deux images du contrôle, ses infobulles, ce qu'il fait. */
  private record Card(
      String id, String title, String info, List<BufferedImage> images, List<BufferedImage> tips) {}

  private final Map<String, List<Card>> groups = new LinkedHashMap<>();
  private App app;

  /** Contrôle décrit par les textes {@code tip.<id>.*} de l'application. */
  private void add(String group, String id, List<Component> parts, String... tooltips) {
    String info = Texts.t("tip." + id + ".info", "Enceintes");
    add(group, id, Texts.title(id), info, parts, tooltips);
  }

  private void add(
      String group,
      String id,
      String title,
      String info,
      List<Component> parts,
      String... tooltips) {
    List<BufferedImage> images = new ArrayList<>(), tips = new ArrayList<>();
    for (Component c : parts) images.add(snap(c));
    for (String t : tooltips) tips.add(tip(t));
    groups
        .computeIfAbsent(group, g -> new ArrayList<>())
        .add(new Card(id, title, info, images, tips));
  }

  private void addImages(
      String group, String id, String title, String info, List<BufferedImage> images) {
    groups
        .computeIfAbsent(group, g -> new ArrayList<>())
        .add(new Card(id, title, info, images, List.of()));
  }

  @Test
  public void gallery() throws Exception {
    String target = System.getProperty("platines.shots");
    assumeNotNull(target);
    Path out = Path.of(target);
    Files.createDirectories(out);
    SqliteStore store = new SqliteStore(tmp.getRoot().toPath().resolve("g.db"));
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
    for (int i = 1; i <= 8; i++)
      put.invoke(store, i + ".mp3", 1L, 1L, "Artiste " + i % 3, "Titre " + i, "Album", 200.0);
    store.setSetting("outputs", "MASTER|0|Enceintes\nCUE|0|Casque USB");
    store.setSetting("language", System.getProperty("platines.lang", "fr"));
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            FlatDarkLaf.setup();
            app = new App(store, tmp.getRoot().toPath(), SOUND, List.of("Enceintes", "JBL"));
            take(store);
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
    store.close();
    Files.writeString(out.resolve("galerie.html"), page(out.resolve("vue.png")));
  }

  // ---------- les captures ----------

  private void take(SqliteStore store) throws Exception {
    Session session = app.session();
    Mixer mixer = app.mixer();
    List<Track> tracks = store.tracks();
    session.enqueue(Side.LEFT, tracks.subList(2, 6));
    session.enqueue(Side.RIGHT, tracks.subList(6, 8));
    session.load(Side.LEFT, tracks.get(0));
    session.load(Side.RIGHT, tracks.get(1));
    var window = SwingUtilities.getWindowAncestor(app.left);
    window.setSize(1400, 860);
    window.addNotify();
    window.validate();
    layout(((javax.swing.JFrame) window).getContentPane());
    app.tick();
    String g;

    g = "menu";
    AbstractButton burger = named(window, "burger");
    add(g, "burger", List.of(burger), burger.getToolTipText());
    addImages(
        g, "menu", "Ce que contient le menu", Texts.t("tip.menu.info"), List.of(popup(app.menu)));

    g = "deck";
    JComponent deck = app.left;
    AbstractButton play = named(deck, "play");
    BufferedImage lecture = snap(play);
    String playTip = play.getToolTipText();
    play.doClick(0);
    for (int i = 0; i < 10; i++) mixer.render(new float[1024], new float[1024], 512);
    app.tick();
    groups
        .computeIfAbsent(g, k -> new ArrayList<>())
        .add(
            new Card(
                "play",
                Texts.title("play") + " / " + Texts.title("pause"),
                Texts.t("tip.play.info"),
                List.of(lecture, snap(play)),
                List.of(tip(playTip), tip(play.getToolTipText()))));
    for (String id : new String[] {"start", "next", "eject"}) {
      AbstractButton b = named(deck, id);
      add(g, id, List.of(b), b.getToolTipText());
    }
    AbstractButton cue = named(deck, "cue");
    BufferedImage off = snap(cue);
    cue.doClick(0);
    app.tick();
    groups
        .get(g)
        .add(
            new Card(
                "cue",
                Texts.title("cue"),
                Texts.t("tip.cue.info"),
                List.of(off, snap(cue)),
                List.of(tip(cue.getToolTipText()))));
    cue.doClick(0);
    JComboBox<?> output = find(deck, JComboBox.class, c -> true);
    add(g, "output", List.of(output), output.getToolTipText());
    for (String name : new String[] {"like", "dislike"}) {
      AbstractButton thumb = named(deck, name);
      BufferedImage before = snap(thumb);
      thumb.doClick(0);
      app.tick();
      groups
          .get(g)
          .add(
              new Card(
                  name,
                  Texts.title(name),
                  Texts.t("tip." + name + ".info"),
                  List.of(before, snap(thumb)),
                  List.of(tip(thumb.getToolTipText()))));
      thumb.doClick(0);
    }

    g = "mixer";
    for (int i = 0; i < 40; i++) mixer.render(new float[1024], new float[1024], 512);
    app.tick();
    LevelMeters meters = find(app.mixerPanel, LevelMeters.class, c -> true);
    add(g, "meters", List.of(meters), meters.getToolTipText());
    List<JSlider> sliders = all(app.mixerPanel, JSlider.class);
    add(
        g,
        "volume",
        List.of(sliders.get(0).getParent(), sliders.get(1).getParent()),
        sliders.get(0).getToolTipText());
    Fader cross = all(app.mixerPanel, Fader.class).get(0);
    add(g, "crossfader", List.of(cross), cross.getToolTipText());
    AbstractButton auto = button(app.mixerPanel, Texts.t("mixer.auto"));
    BufferedImage autoOff = snap(auto);
    auto.doClick(0);
    app.tick();
    groups
        .get(g)
        .add(
            new Card(
                "auto",
                Texts.title("auto"),
                Texts.t("tip.auto.info"),
                List.of(autoOff, snap(auto)),
                List.of(tip(auto.getToolTipText()))));
    auto.doClick(0);
    JSpinner seconds = find(app.mixerPanel, JSpinner.class, c -> true);
    add(g, "seconds", List.of(seconds), seconds.getToolTipText());
    AbstractButton fade = button(app.mixerPanel, Texts.t("mixer.fade"));
    add(g, "fade", List.of(fade), fade.getToolTipText());
    add(
        g,
        "master",
        List.of(sliders.get(2).getParent(), sliders.get(3).getParent()),
        sliders.get(2).getToolTipText());
    Fader headMix = all(app.mixerPanel, Fader.class).get(1);
    add(g, "headMix", List.of(headMix), headMix.getToolTipText());

    g = "library";
    JTextField search = find(app.library, JTextField.class, c -> true);
    add(g, "search", List.of(search), search.getToolTipText());
    for (String id : new String[] {"toLeft", "split", "toRight"}) {
      AbstractButton b = named(app.library, id);
      add(g, id, List.of(b), b.getToolTipText());
    }
    AbstractButton preview = named(app.library, "preview");
    BufferedImage previewOff = snap(preview);
    preview.setSelected(true);
    groups
        .get(g)
        .add(
            new Card(
                "preview",
                Texts.title("preview"),
                Texts.t("tip.preview.info"),
                List.of(previewOff, snap(preview)),
                List.of(tip(preview.getToolTipText()))));
    preview.setSelected(false);
    JComponent orderPanel = (JComponent) named(app.library, "order").getParent();
    BufferedImage alphabetical = snap(orderPanel);
    named(app.library, "order").doClick(0);
    layout(app.library);
    groups
        .get(g)
        .add(
            new Card(
                "order",
                Texts.title("order"),
                Texts.t("tip.order.info"),
                List.of(alphabetical, snap(orderPanel)),
                List.of(
                    tip(named(app.library, "order").getToolTipText()),
                    tip(named(app.library, "orderMenu").getToolTipText()))));
    // Le choix en cours (la liste vient d'être mélangée) est coché quand le menu s'ouvre.
    all(app.library.orderMenu, javax.swing.JRadioButtonMenuItem.class).stream()
        .filter(b -> "shuffle".equals(b.getName()))
        .forEach(b -> b.setSelected(true));
    addImages(
        g,
        "orderPopup",
        "Le menu de l'ordre",
        "Ouvert par la flèche : mélangé ou alphabétique. Le choix en cours est coché.",
        List.of(popup(app.library.orderMenu)));
    addImages(
        g,
        "libraryMenu",
        "Clic droit sur un morceau",
        "Charger sur une platine, ajouter à une file, scinder la sélection.",
        List.of(popup(app.library.menu)));

    g = "queue";
    for (String id : new String[] {"up", "down", "remove", "clear"}) {
      AbstractButton b = named(app.leftQueue, id);
      add(g, id, List.of(b), b.getToolTipText());
    }

    g = "outputs";
    var form =
        new OutputsDialog.Form(
            List.of("Enceintes", "Casque USB", "JBL"),
            List.of(
                new com.platines.core.Output(
                    "Enceintes", com.platines.core.Output.Role.MASTER, 0)));
    // Comme la vraie fenêtre : un dialogue dimensionné par pack().
    javax.swing.JDialog dialog = new javax.swing.JDialog();
    dialog.setContentPane(form.panel);
    dialog.pack();
    layout(form.panel);
    // Le texte, dessiné deux fois plus grand, déborde de quelques pixels la largeur calculée à 1x.
    for (Component k : form.panel.getComponents())
      if (k instanceof javax.swing.JLabel l && l.getText().length() > 30)
        l.setSize(l.getWidth() * 12 / 10, l.getHeight());
    addImages(
        g,
        "outputs",
        Texts.title("outputs"),
        Texts.t("tip.outputs.info"),
        List.of(snap(form.panel)));
    dialog.dispose();
  }

  // ---------- dessin ----------

  static BufferedImage snap(Component c) {
    int w = Math.max(1, c.getWidth()), h = Math.max(1, c.getHeight());
    BufferedImage img =
        new BufferedImage((int) (w * SCALE), (int) (h * SCALE), BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = img.createGraphics();
    g.setColor(new Color(0x3c3f41));
    g.fillRect(0, 0, img.getWidth(), img.getHeight());
    g.scale(SCALE, SCALE);
    c.printAll(g);
    g.dispose();
    return img;
  }

  /** Une infobulle comme Swing la dessine. */
  private static BufferedImage tip(String html) {
    JToolTip t = new javax.swing.JButton().createToolTip();
    t.setTipText(html);
    t.setSize(t.getPreferredSize());
    layout(t);
    return snap(t);
  }

  static BufferedImage popup(JPopupMenu menu) {
    menu.setSize(menu.getPreferredSize());
    layout(menu);
    BufferedImage img = snap(menu);
    Graphics2D g = img.createGraphics();
    g.setColor(new Color(0x5a5d5f));
    g.drawRect(0, 0, img.getWidth() - 1, img.getHeight() - 1);
    g.dispose();
    return img;
  }

  static void layout(Component c) {
    if (c instanceof Container box) {
      box.doLayout();
      for (Component child : box.getComponents()) layout(child);
    }
  }

  static <T extends Component> List<T> all(Component root, Class<T> type) {
    List<T> out = new ArrayList<>();
    if (type.isInstance(root)) out.add(type.cast(root));
    if (root instanceof Container c) for (Component k : c.getComponents()) out.addAll(all(k, type));
    return out;
  }

  static <T extends Component> T find(
      Component root, Class<T> type, java.util.function.Predicate<T> test) {
    return all(root, type).stream().filter(test).findFirst().orElseThrow();
  }

  static AbstractButton button(Component root, String text) {
    return find(root, AbstractButton.class, b -> text.equals(b.getText()));
  }

  static AbstractButton named(Component root, String name) {
    return find(root, AbstractButton.class, b -> name.equals(b.getName()));
  }

  // ---------- la page ----------

  private static final Map<String, String> GROUPS = new LinkedHashMap<>();

  static {
    GROUPS.put("menu", "Le menu");
    GROUPS.put("deck", "Chaque platine (gauche et droite)");
    GROUPS.put("mixer", "Le mixeur, au milieu");
    GROUPS.put("library", "La liste des morceaux");
    GROUPS.put("queue", "Les files d'attente (de chaque côté de la liste)");
    GROUPS.put("outputs", "La fenêtre Sorties audio");
  }

  private String page(Path overview) throws Exception {
    StringBuilder h = new StringBuilder();
    h.append(
        """
        <!DOCTYPE html><html lang="fr"><head><meta charset="utf-8"><title>Platines — galerie des boutons</title>
        <style>
        body{margin:0;padding:28px 36px;background:#1e1f22;color:#d6d6d6;font:15px/1.45 "Segoe UI",system-ui,sans-serif}
        h1{font-weight:600;margin:0 0 4px} h2{margin:34px 0 12px;font-size:19px;font-weight:600;color:#fff;border-bottom:1px solid #3a3b3e;padding-bottom:6px}
        .lead{color:#9a9a9a;margin-bottom:18px}
        .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(360px,1fr));gap:14px}
        .card{background:#2b2d30;border:1px solid #3a3b3e;border-radius:10px;padding:14px 16px}
        .card h3{margin:0 0 8px;font-size:15px;color:#fff}
        .shots{display:flex;flex-wrap:wrap;gap:12px;align-items:center;background:#3c3f41;border-radius:6px;padding:10px;margin-bottom:10px}
        .shots img{display:block;flex:none;max-width:100%;height:auto}
        .tips{background:#2f3133}
        .wide{grid-column:1/-1}
        .card p{margin:0;color:#b8b8b8;font-size:14px}
        img.vue{max-width:100%;border-radius:8px;border:1px solid #3a3b3e}
        </style></head><body>
        <h1>Platines — les boutons</h1>
        <div class="lead">Chaque image est dessinée par le programme lui-même. Quand un bouton a deux états, ils sont côte à côte (éteint, puis allumé). Les cadres sombres sont les infobulles, telles qu'elles s'affichent au survol.</div>
        """);
    if (Files.exists(overview))
      h.append("<img class=\"vue\" src=\"data:image/png;base64,")
          .append(Base64.getEncoder().encodeToString(Files.readAllBytes(overview)))
          .append("\">");
    for (var group : GROUPS.entrySet()) {
      List<Card> cards = groups.get(group.getKey());
      if (cards == null) continue;
      h.append("<h2>").append(esc(group.getValue())).append("</h2><div class=\"grid\">");
      for (Card s : cards) {
        int total = s.images().stream().mapToInt(i -> (int) (i.getWidth() / SCALE) + 12).sum();
        h.append(total > 300 ? "<div class=\"card wide\"><h3>" : "<div class=\"card\"><h3>")
            .append(esc(s.title()))
            .append("</h3><div class=\"shots\">");
        s.images().forEach(i -> h.append(img(i)));
        h.append("</div>");
        if (!s.tips().isEmpty()) {
          h.append("<div class=\"shots tips\">");
          s.tips().forEach(i -> h.append(img(i)));
          h.append("</div>");
        }
        h.append("<p>").append(esc(s.info())).append("</p></div>");
      }
      h.append("</div>");
    }
    return h.append("</body></html>").toString();
  }

  private static String img(BufferedImage image) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      ImageIO.write(image, "png", bytes);
      return "<img width=\""
          + (int) (image.getWidth() / SCALE)
          + "\" src=\"data:image/png;base64,"
          + Base64.getEncoder().encodeToString(bytes.toByteArray())
          + "\">";
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}

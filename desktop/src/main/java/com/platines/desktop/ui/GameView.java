package com.platines.desktop.ui;

import com.platines.core.Announce;
import com.platines.core.Track;
import com.platines.core.game.Flames;
import com.platines.core.game.Game;
import com.platines.core.game.Scene;
import com.platines.core.game.SongMap;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;
import javax.swing.JComponent;

/**
 * Dessine le jeu : un fond qui suit la musique, les paroles, et par joueur une colonne avec ses
 * quatre pistes et ses notes. La première scène donne ce qui est commun.
 */
final class GameView extends JComponent {
  private static final Color[] COLORS = {
    new Color(0x5ce1e6), new Color(0xb388ff), new Color(0xff6fae), new Color(0xffc857)
  };
  private static final String[] SOLO = {"D", "F", "J", "K"};
  private static final Color TEXT = new Color(0xe8eaf6), GOLD = new Color(0xffd54a);

  // La scène du premier joueur : morceau, temps, paroles, fond.
  private final Scene scene;
  private List<Scene> players;
  private List<String[]> labels = List.of(SOLO, SOLO, SOLO);
  // Étoiles : angle, profondeur de départ, vitesse.
  private final float[][] stars = new float[140][3];
  private BufferedImage sky;
  private final Flames[] flames = {new Flames(), new Flames(), new Flames()};
  private final Glow[] glows = {new Glow(), new Glow(), new Glow()};
  // La taille des textes suit la hauteur : en plein écran, on les lit de plus loin.
  private double unit = 1;
  private Announce.Card card;

  /** Ce que la fenêtre demande de taper pendant le choix des touches, ou vide. */
  String prompt = "";

  GameView(Scene scene) {
    this.scene = scene;
    this.players = List.of(scene);
    Random random = new Random(7);
    for (float[] star : stars) {
      star[0] = (float) (random.nextDouble() * Math.PI * 2);
      star[1] = random.nextFloat();
      star[2] = 0.4f + random.nextFloat();
    }
    setOpaque(true);
    setLayout(null);
  }

  /** Les scènes des joueurs, de gauche à droite, et le nom des touches de chacun. */
  void setPlayers(List<Scene> players, List<String[]> labels) {
    if (players.size() != this.players.size()) for (Flames f : flames) f.clear();
    this.players = List.copyOf(players);
    this.labels = List.copyOf(labels);
  }

  /** Le morceau à annoncer en grand à la place de son petit titre, ou null. */
  void announce(Announce.Card card) {
    this.card = card;
  }

  /** Le seul enfant possible, un bouton proposé par moments, se pose en haut à droite. */
  @Override
  public void doLayout() {
    for (java.awt.Component c : getComponents()) {
      java.awt.Dimension size = c.getPreferredSize();
      c.setBounds(getWidth() - size.width - 12, 12, size.width, size.height);
    }
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    int w = getWidth(), h = getHeight();
    boolean words = scene.lyrics != null && !scene.lyrics.hidden();
    words &= scene.lyrics != null && !scene.lyrics.lines().isEmpty();
    unit = Math.max(1, Math.min(1.8, h / 860.0));
    boolean solo = players.size() == 1;
    // À plusieurs, les scores passent sous les pistes : la ligne de frappe remonte.
    double horizon = h * (words ? 0.3 : 0.2), hitY = h * (solo ? 0.84 : 0.8);
    if (scene.backdrop) {
      // En grand ou à plusieurs, les anneaux et les vagues lissés coûtent un quart du dessin.
      Graphics2D far = (Graphics2D) g.create();
      if (!solo || unit > 1)
        far.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
      backdrop(far, w, h, horizon);
      far.dispose();
    } else {
      g.setColor(new Color(0x0b0d17));
      g.fillRect(0, 0, w, h);
    }
    for (int p = 0; p < players.size(); p++) {
      int left = p * w / players.size(), wide = (p + 1) * w / players.size() - left;
      Graphics2D column = (Graphics2D) g.create(left, 0, wide, h);
      highway(column, p, wide, horizon, hitY);
      if (!solo) score(column, p, wide, h);
      banner(column, players.get(p), wide, h);
      column.dispose();
    }
    head(g, w, h, words);
    message(g, w, h);
    g.dispose();
  }

  private void backdrop(Graphics2D g, int w, int h, double horizon) {
    SongMap map = scene.map;
    double[] bands = {0.15, 0.12, 0.1, 0.08};
    double beat = 0, travelled = scene.now / 4e9;
    if (map != null) {
      for (int b = 0; b < 4; b++) bands[b] = map.level(b, scene.time);
      int i = map.beatAt(scene.time);
      double phase = 0;
      if (i >= 0 && i + 1 < map.beats().length) {
        phase = (scene.time - map.beats()[i]) / (map.beats()[i + 1] - map.beats()[i]);
        beat = Math.exp(-phase * 4);
      }
      travelled = Math.max(0, i) + phase;
    }
    double energy = (bands[0] + bands[1] + bands[2] + bands[3]) / 4;
    // La teinte suit l'équilibre du son : grave vers le bleu-violet, aigu vers le rose.
    double hue = 215 + 130 * (bands[2] + bands[3]) / (energy * 4 + 0.001);
    double cx = w / 2.0, reach = Math.max(w, h);

    // Le dégradé est calculé huit fois plus petit : en grand, il coûte trop cher à chaque image.
    int sw = Math.max(1, w / 8), sh = Math.max(1, h / 8);
    if (sky == null || sky.getWidth() != sw || sky.getHeight() != sh)
      sky = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
    Graphics2D s = sky.createGraphics();
    s.setPaint(
        new RadialGradientPaint(
            sw / 2f,
            (float) (horizon / 8),
            (float) reach / 8,
            new float[] {0f, 1f},
            new Color[] {
              hsl(hue, 0.7, 0.12 + 0.16 * energy + 0.05 * beat, 1), new Color(0x070812)
            }));
    s.fillRect(0, 0, sw, sh);
    s.dispose();
    // Sans lissage : la teinte varie trop doucement pour qu'on voie les pavés, et c'est dix fois
    // moins cher.
    g.drawImage(sky, 0, 0, w, h, null);

    for (float[] star : stars) {
      double depth = (star[1] + travelled * 0.06 * star[2]) % 1;
      double radius = depth * depth * reach * 0.8;
      int size = (int) Math.round(0.5 + depth * 2.5 * (1 + bands[3]));
      g.setColor(hsl(hue + 40, 0.8, 0.85, depth));
      g.fillRect(
          (int) (cx + Math.cos(star[0]) * radius),
          (int) (horizon + Math.sin(star[0]) * radius),
          size,
          size);
    }

    // Un anneau par temps, qui vient vers le joueur.
    for (int k = 0; k < 8; k++) {
      double depth = (k + (travelled % 1)) / 8;
      double radius = 30 + depth * depth * reach * 0.75;
      Path2D ring = new Path2D.Double();
      for (int i = 0; i <= 8; i++) {
        double a = i * Math.PI / 4 + travelled * 0.08;
        double x = cx + Math.cos(a) * radius, y = horizon + Math.sin(a) * radius * 0.7;
        if (i == 0) ring.moveTo(x, y);
        else ring.lineTo(x, y);
      }
      g.setColor(hsl(hue + 20 * k, 0.9, 0.65, depth * (0.12 + 0.35 * bands[0])));
      g.setStroke(new BasicStroke((float) (1 + depth * 6 * (0.4 + bands[0]))));
      g.draw(ring);
    }

    // Vagues latérales, une par bande.
    g.setStroke(new BasicStroke(2));
    for (int b = 0; b < 4; b++) {
      g.setColor(alpha(COLORS[b], 0.12 + 0.3 * bands[b]));
      for (int side = 0; side < 2; side++) {
        Path2D wave = new Path2D.Double();
        for (int y = 0; y <= h; y += 8) {
          double swing = Math.sin(y / (60.0 - b * 11) + travelled * (1.5 + b));
          double x = 40 + b * 26 + swing * (8 + 70 * bands[b]);
          double px = side == 0 ? x : w - x;
          if (y == 0) wave.moveTo(px, y);
          else wave.lineTo(px, y);
        }
        g.draw(wave);
      }
    }
  }

  /** Les pistes en perspective : z vaut 0 sur la ligne de frappe, 1 à l'apparition. */
  private void highway(Graphics2D g, int p, int w, double horizon, double hitY) {
    Scene scene = players.get(p);
    double lane = Math.min(150 * unit, w / 5.2);
    Perspective road0 = new Perspective(w / 2.0, horizon, hitY, lane);
    Path2D road = new Path2D.Double();
    road.moveTo(road0.x(0, 1), road0.y(1));
    road.lineTo(road0.x(4, 1), road0.y(1));
    road.lineTo(road0.x(4, -0.12), road0.y(-0.12));
    road.lineTo(road0.x(0, -0.12), road0.y(-0.12));
    road.closePath();
    g.setColor(new Color(8, 10, 24, 184));
    g.fill(road);
    g.setStroke(new BasicStroke(1));
    g.setColor(new Color(160, 170, 230, 76));
    for (int i = 0; i <= 4; i++)
      line(g, road0.x(i, 1), road0.y(1), road0.x(i, -0.12), road0.y(-0.12));
    flames[p].step(scene, road0, (float) (lane / 96));
    glows[p].paint(g, flames[p], w, getHeight());

    double travel = scene.level.travel();
    if (scene.map != null && scene.game != null) {
      double[] beats = scene.map.beats();
      g.setColor(new Color(160, 170, 230, 46));
      for (int i = Math.max(0, scene.map.beatAt(scene.time)); i < beats.length; i++) {
        double z = (beats[i] - scene.time) / travel;
        if (z > 1) break;
        if (z >= -0.1) line(g, road0.x(0, z), road0.y(z), road0.x(4, z), road0.y(z));
      }
    }

    g.setFont(getFont().deriveFont(Font.BOLD, (float) (lane * 0.16)));
    for (int i = 0; i < 4; i++) {
      double cx = road0.x(i + 0.5, 0);
      g.setColor(alpha(COLORS[i], scene.held[i] ? 0.35 : 0.1));
      Ellipse2D pad = oval(cx, hitY, lane * 0.4, lane * 0.17);
      g.fill(pad);
      g.setColor(COLORS[i]);
      g.setStroke(new BasicStroke(scene.held[i] ? 6 : 3));
      g.draw(pad);
      double flash = 1 - (scene.now - scene.flashes[i]) / 220e6;
      if (scene.flashes[i] != 0 && flash > 0 && flash <= 1) {
        g.setColor(alpha(COLORS[i], flash));
        g.setStroke(new BasicStroke(3));
        g.draw(oval(cx, hitY, lane * (0.8 - 0.4 * flash), lane * (0.34 - 0.17 * flash)));
      }
      g.setColor(TEXT);
      centred(g, labels.get(p)[i], cx, hitY + lane * 0.42, lane);
    }

    Game game = scene.game;
    if (game != null) {
      tails(g, scene, road0, travel);
      var notes = game.notes();
      int end = game.next();
      while (end < notes.size() && notes.get(end).time() <= scene.time + travel) end++;
      for (int i = end - 1; i >= Math.max(0, game.next() - 8); i--) {
        Game.Verdict verdict = game.verdict(i);
        boolean kept = game.holding(notes.get(i).lane()) == i;
        if (!kept && (verdict == Game.Verdict.PERFECT || verdict == Game.Verdict.GOOD)) continue;
        // Une note sautée (on a changé de place dans le morceau) n'a pas de verdict : cachée.
        if (i < game.next() && verdict == null) continue;
        SongMap.Note n = notes.get(i);
        // La tête d'une note tenue reste sur la ligne.
        double z = kept ? 0 : (n.time() - scene.time) / travel;
        if (z < -0.12 || z > 1) continue;
        double s = road0.scale(z), cx = road0.x(n.lane() + 0.5, z), cy = road0.y(z);
        double a = verdict == Game.Verdict.MISS ? 0.3 : Math.min(1, (1 - z) * 5);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) clamp(a)));
        g.setColor(COLORS[n.lane()]);
        g.fill(oval(cx, cy, lane * 0.38 * s, lane * 0.16 * s));
        g.setColor(new Color(255, 255, 255, 217));
        g.fill(oval(cx, cy - lane * 0.02 * s, lane * 0.2 * s, lane * 0.06 * s));
        g.setComposite(AlphaComposite.SrcOver);
      }
    }
    if (!scene.verdict.isEmpty() && scene.now - scene.verdictAt < 400e6) {
      g.setFont(font(Font.BOLD, 22));
      g.setColor(TEXT);
      centred(g, scene.verdict, w / 2.0, hitY - lane * 0.55, w);
    }
  }

  /** Les traînes des notes à maintenir. */
  private void tails(Graphics2D g, Scene scene, Perspective p, double travel) {
    Game game = scene.game;
    var notes = game.notes();
    for (int i = Math.max(0, game.next() - 24); i < notes.size(); i++) {
      SongMap.Note n = notes.get(i);
      if (n.time() > scene.time + travel) break;
      if (n.length() <= 0) continue;
      Game.Verdict verdict = game.verdict(i);
      boolean kept = game.holding(n.lane()) == i;
      boolean lost = verdict == Game.Verdict.MISS || game.dropped(i);
      // Tenue jusqu'au bout, ou sautée : plus rien à montrer.
      if (!kept && !lost && (verdict != null || i < game.next())) continue;
      double z0 = Math.max(kept ? 0 : -0.12, (n.time() - scene.time) / travel);
      double z1 = Math.min(1, (n.end() - scene.time) / travel);
      if (z1 <= z0) continue;
      double a = p.scale(z0) * p.lane() * 0.14, b = p.scale(z1) * p.lane() * 0.14;
      double x0 = p.x(n.lane() + 0.5, z0), x1 = p.x(n.lane() + 0.5, z1);
      Path2D tail = new Path2D.Double();
      tail.moveTo(x0 - a, p.y(z0));
      tail.lineTo(x1 - b, p.y(z1));
      tail.lineTo(x1 + b, p.y(z1));
      tail.lineTo(x0 + a, p.y(z0));
      tail.closePath();
      g.setColor(alpha(COLORS[n.lane()], lost ? 0.18 : kept ? 0.85 : 0.5));
      g.fill(tail);
      if (kept) {
        g.setColor(new Color(255, 255, 255, 200));
        g.setStroke(new BasicStroke(2));
        g.draw(tail);
      }
    }
  }

  private Font font(int style, double size) {
    return getFont().deriveFont(style, (float) (size * unit));
  }

  /** Avancement, titre et paroles ; seul, les points en haut à gauche. */
  private void head(Graphics2D g, int w, int h, boolean words) {
    Track t = scene.track;
    if (t == null) return;
    int bar = (int) Math.round(4 * unit);
    g.setColor(new Color(255, 255, 255, 38));
    g.fillRect(0, 0, w, bar);
    if (t.duration() > 0) {
      g.setColor(COLORS[0]);
      g.fillRect(0, 0, (int) (w * clamp(scene.time / t.duration())), bar);
    }
    boolean solo = players.size() == 1;
    if (solo) {
      int x = (int) (20 * unit);
      g.setFont(font(Font.BOLD, 26));
      g.setColor(TEXT);
      g.drawString(String.valueOf(scene.score.points()), x, (int) (42 * unit));
      g.setFont(font(Font.PLAIN, 14));
      g.setColor(Scene.heat(scene.score.combo()) > 0 ? new Color(0xffa033) : TEXT);
      g.drawString(combo(scene), x, (int) (64 * unit));
      if (scene.record > 0) {
        g.setColor(beaten(scene) ? GOLD : new Color(0x9fa5c9));
        g.drawString(record(scene), x, (int) (86 * unit));
      }
    }
    String name = t.artist().isEmpty() ? t.title() : t.artist() + " — " + t.title();
    // Au plus bas que prennent le titre ou l'annonce : les paroles viennent dessous.
    double taken;
    if (card != null && card.track().id() == t.id()) {
      // Seul, on laisse la place des points à gauche.
      double room = solo ? w - 420 * unit : w - 40;
      Graphics2D big = (Graphics2D) g.create();
      big.setComposite(
          AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) clamp(card.alpha())));
      big.setFont(font(Font.BOLD, 28));
      shadowed(big, t.artist(), w / 2.0, 48 * unit, room, new Color(0xc5cae9));
      big.setFont(font(Font.BOLD, 46));
      shadowed(big, t.title(), w / 2.0, 100 * unit, room, Color.WHITE);
      big.dispose();
      taken = 122 * unit; // un peu d'air avant les paroles
    } else {
      taken = (solo ? 90 : 34) * unit;
      g.setFont(font(Font.PLAIN, solo ? 14 : 16));
      shadowed(g, name, w / 2.0, taken, w - 40, new Color(0xc5cae9));
    }
    if (!words) return;
    String[] sung = scene.lyrics.sung(scene.time);
    g.setFont(font(Font.BOLD, 30));
    // Dans une fenêtre basse, les paroles restent sous le titre.
    double line = Math.max(h * 0.17 + 14, taken + 38 * unit);
    shadowed(g, sung[0], w / 2.0, line, w - 40, Color.WHITE);
    g.setFont(font(Font.PLAIN, 17));
    shadowed(g, sung[1], w / 2.0, line + 32 * unit, w - 40, new Color(0x9fa5c9));
  }

  /** À plusieurs : nom et points de chacun, sous ses pistes. */
  private void score(Graphics2D g, int p, int w, int h) {
    Scene own = players.get(p);
    if (own.track == null) return;
    g.setFont(font(Font.BOLD, 24));
    String points = Texts.t("game.player", p + 1) + " · " + own.score.points();
    shadowed(g, points, w / 2.0, h - 32 * unit, w - 16, TEXT);
    g.setFont(font(Font.PLAIN, 14));
    String line = combo(own);
    if (own.record > 0) line += " · " + record(own);
    Color color = new Color(0x9fa5c9);
    if (Scene.heat(own.score.combo()) > 0) color = new Color(0xffa033);
    if (beaten(own)) color = GOLD;
    shadowed(g, line, w / 2.0, h - 11 * unit, w - 16, color);
  }

  private void banner(Graphics2D g, Scene own, int w, int h) {
    if (own.banner.isEmpty() || own.now - own.bannerAt >= 4e9) return;
    g.setFont(font(Font.BOLD, 20));
    shadowed(g, own.banner, w / 2.0, h * 0.66, w - 24, GOLD);
  }

  private static String combo(Scene own) {
    String combo = Texts.t("game.combo", own.score.combo(), own.score.multiplier());
    return own.auto ? combo + " · " + Texts.t("game.auto") : combo;
  }

  private static boolean beaten(Scene own) {
    return own.record > 0 && !own.auto && own.score.points() > own.record;
  }

  private static String record(Scene own) {
    return beaten(own) ? Texts.t("game.newRecord") : Texts.t("game.record", own.record);
  }

  private void message(Graphics2D g, int w, int h) {
    String key = null;
    if (scene.track == null) key = "game.empty";
    else if (scene.map == null) key = "game.loading";
    else if (scene.game != null && scene.game.notes().isEmpty()) key = "game.none";
    else if (!scene.playing) key = "game.paused";
    g.setFont(font(Font.BOLD, 24));
    if (!prompt.isEmpty()) shadowed(g, prompt, w / 2.0, h * 0.5, w - 40, GOLD);
    if (key != null) shadowed(g, Texts.t(key), w / 2.0, h * 0.58, w - 40, TEXT);
  }

  private static void shadowed(
      Graphics2D g, String text, double cx, double y, double room, Color color) {
    if (text.isEmpty()) return;
    g.setColor(new Color(0, 0, 0, 190));
    centred(g, text, cx + 2, y + 2, room);
    g.setColor(color);
    centred(g, text, cx, y, room);
  }

  /** Un texte trop large rétrécit plutôt que d'être coupé. */
  private static void centred(Graphics2D g, String text, double cx, double y, double room) {
    Font before = g.getFont(), font = Glyphs.fit(before, text);
    g.setFont(font);
    int wide = g.getFontMetrics().stringWidth(text);
    if (wide > room) {
      g.setFont(font.deriveFont((float) (font.getSize2D() * room / wide)));
      wide = g.getFontMetrics().stringWidth(text);
    }
    g.drawString(text, (float) (cx - wide / 2.0), (float) y);
    g.setFont(before);
  }

  int flameCount() {
    return flames[0].count();
  }

  private record Perspective(double cx, double horizon, double hitY, double lane)
      implements Flames.Road {
    public double scale(double z) {
      return 1 / (1 + 3 * z);
    }

    public double y(double z) {
      return horizon + (hitY - horizon) * scale(z);
    }

    public double x(double position, double z) {
      return cx + (position - 2) * lane * scale(z);
    }
  }

  private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
    g.draw(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
  }

  private static Ellipse2D oval(double cx, double cy, double rx, double ry) {
    return new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2);
  }

  private static double clamp(double v) {
    return Math.max(0, Math.min(1, v));
  }

  private static Color alpha(Color c, double a) {
    return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(clamp(a) * 255));
  }

  /** Couleur en teinte (degrés), saturation et clarté. */
  private static Color hsl(double hue, double saturation, double light, double alpha) {
    double chroma = (1 - Math.abs(2 * light - 1)) * saturation;
    double h = ((hue % 360) + 360) % 360 / 60;
    double second = chroma * (1 - Math.abs(h % 2 - 1)), base = light - chroma / 2;
    double[] rgb =
        h < 1
            ? new double[] {chroma, second, 0}
            : h < 2
                ? new double[] {second, chroma, 0}
                : h < 3
                    ? new double[] {0, chroma, second}
                    : h < 4
                        ? new double[] {0, second, chroma}
                        : h < 5
                            ? new double[] {second, 0, chroma}
                            : new double[] {chroma, 0, second};
    return new Color(
        (float) clamp(rgb[0] + base),
        (float) clamp(rgb[1] + base),
        (float) clamp(rgb[2] + base),
        (float) clamp(alpha));
  }
}

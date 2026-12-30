package com.platines.desktop.ui;

import com.platines.core.Track;
import com.platines.core.WaveStyle;
import com.platines.core.analysis.Waveform;
import com.platines.desktop.StemMix;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;

/**
 * Les quatre lignes d'un morceau séparé, à la façon d'un séquenceur : chacune son onde qui défile,
 * un bouton pour la couper et un pour n'entendre qu'elle. Ou, sans pistes, de quoi les préparer.
 */
final class StemsView extends JPanel {
  /** De haut en bas : la voix d'abord, quel que soit l'ordre des flux dans le fichier. */
  static final int[] ORDER = {StemMix.VOICE, StemMix.DRUMS, StemMix.BASS, StemMix.OTHER};

  private static final String[] NAMES = new String[StemMix.LANES];
  private static final Color[] COLORS = new Color[StemMix.LANES];

  static {
    NAMES[StemMix.VOICE] = "lanes.voice";
    NAMES[StemMix.DRUMS] = "lanes.drums";
    NAMES[StemMix.BASS] = "lanes.bass";
    NAMES[StemMix.OTHER] = "lanes.other";
    COLORS[StemMix.VOICE] = new Color(0xffd54a);
    COLORS[StemMix.DRUMS] = new Color(0xff6b6b);
    COLORS[StemMix.BASS] = new Color(0x4dabf7);
    COLORS[StemMix.OTHER] = new Color(0x69db7c);
  }

  private static final Color SILENT = new Color(0x3a3d47), DIM = new Color(0x8a8f9e);

  private final StemMix mix;
  private final JLabel title = label(22f, Color.WHITE);
  private final JLabel message = label(24f, DIM);
  private final JButton separate = new JButton(Texts.t("lanes.separate"));
  private final CardLayout cards = new CardLayout();
  private final JPanel body = new JPanel(cards);
  private final JToggleButton[] on = new JToggleButton[StemMix.LANES];
  private final JToggleButton[] solo = new JToggleButton[StemMix.LANES];
  private final Lane[] lanes = new Lane[StemMix.LANES];

  private byte[][] waves;
  private double head, duration;
  private String card = "";

  StemsView(StemMix mix, Runnable onSeparate) {
    super(new BorderLayout(0, 8));
    this.mix = mix;
    setBackground(Color.BLACK);
    setBorder(BorderFactory.createEmptyBorder(12, 12, 8, 12));
    add(title, BorderLayout.NORTH);
    add(body, BorderLayout.CENTER);
    add(label(13f, DIM, Texts.t("lanes.keys")), BorderLayout.SOUTH);
    body.setOpaque(false);

    JPanel rows = new JPanel(new GridLayout(StemMix.LANES, 1, 0, 6));
    rows.setOpaque(false);
    for (int lane : ORDER) rows.add(row(lane));
    body.add(rows, "rows");

    JPanel waiting = new JPanel(new GridBagLayout());
    waiting.setOpaque(false);
    GridBagConstraints c = new GridBagConstraints();
    c.gridx = 0;
    c.insets = new Insets(10, 10, 10, 10);
    waiting.add(message, c);
    separate.setFocusable(false);
    separate.setName("separate");
    separate.addActionListener(e -> onSeparate.run());
    waiting.add(separate, c);
    body.add(waiting, "waiting");
    show("waiting");
    refresh();
  }

  private JPanel row(int lane) {
    on[lane] = button(Texts.t(NAMES[lane]), "lane" + lane);
    on[lane].addActionListener(
        e -> {
          mix.toggle(lane);
          refresh();
        });
    solo[lane] = button(Texts.t("lanes.solo"), "solo" + lane);
    solo[lane].addActionListener(
        e -> {
          mix.toggleSolo(lane);
          refresh();
        });
    JPanel buttons = new JPanel(new GridLayout(2, 1, 0, 4));
    buttons.setOpaque(false);
    buttons.add(on[lane]);
    buttons.add(solo[lane]);
    buttons.setPreferredSize(new Dimension(150, 40));
    JPanel row = new JPanel(new BorderLayout(10, 0));
    row.setOpaque(false);
    row.add(buttons, BorderLayout.WEST);
    lanes[lane] = new Lane(lane);
    row.add(lanes[lane], BorderLayout.CENTER);
    return row;
  }

  private static JToggleButton button(String text, String name) {
    JToggleButton b = new JToggleButton(text);
    // Sans quoi Espace, qui met en pause, appuierait aussi sur le dernier bouton cliqué.
    b.setFocusable(false);
    b.setName(name);
    return b;
  }

  private static JLabel label(float size, Color color, String... text) {
    JLabel l = new JLabel(text.length > 0 ? text[0] : " ", SwingConstants.CENTER);
    l.setFont(l.getFont().deriveFont(Font.BOLD, size));
    l.setForeground(color);
    return l;
  }

  /** Les boutons suivent le mélange, qu'on l'ait changé à la souris ou au clavier. */
  void refresh() {
    for (int lane = 0; lane < StemMix.LANES; lane++) {
      on[lane].setSelected(!mix.off(lane));
      // Le nom dans la couleur de la ligne tant qu'on l'entend.
      on[lane].setForeground(mix.audible(lane) ? COLORS[lane] : DIM);
      solo[lane].setSelected(mix.solo() == lane);
      lanes[lane].repaint();
    }
  }

  void track(Track t) {
    String name =
        t == null
            ? Texts.t("game.empty")
            : t.artist().isBlank() ? t.title() : t.artist() + " — " + t.title();
    if (!name.equals(title.getText())) {
      title.setFont(Glyphs.fit(title.getFont(), name));
      title.setText(name);
    }
  }

  /** Montre les quatre lignes ; {@code waves} null tant que leurs ondes se calculent. */
  void rows(byte[][] waves, double head, double duration) {
    show("rows");
    boolean moved = waves != this.waves || head != this.head || duration != this.duration;
    this.waves = waves;
    this.head = head;
    this.duration = duration;
    if (moved) for (Lane lane : lanes) lane.repaint();
  }

  /** Pas de pistes : pourquoi, et le bouton s'il y a quelque chose à demander. */
  void waiting(String why, boolean canAsk) {
    if (!why.equals(message.getText())) message.setText(why);
    separate.setVisible(canAsk);
    show("waiting");
  }

  // Appelé à chaque image : ne changer de carte que quand elle change.
  private void show(String name) {
    if (name.equals(card)) return;
    card = name;
    cards.show(body, name);
  }

  private static Color blend(Color from, Color to, float part) {
    return new Color(
        Math.round(from.getRed() + (to.getRed() - from.getRed()) * part),
        Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * part),
        Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * part));
  }

  // Une bande d'un pixel : claire au milieu, soutenue vers les crêtes.
  private static BufferedImage band(int height, Color heart, Color edge) {
    BufferedImage image = new BufferedImage(1, height, BufferedImage.TYPE_INT_RGB);
    int mid = height / 2;
    for (int y = 0; y < height; y++) {
      float part = Math.min(1f, Math.abs(y - mid) / (float) Math.max(1, mid - 2));
      image.setRGB(0, y, blend(heart, edge, part).getRGB());
    }
    return image;
  }

  private final class Lane extends JComponent {
    private final int lane;
    // Les bandes de ce qui vient et de ce qui est passé, refaites si la taille ou l'état changent.
    private BufferedImage coming, done;
    private int shadedHeight;
    private boolean shadedAudible;

    private void shade(int h) {
      boolean audible = mix.audible(lane);
      if (coming != null && h == shadedHeight && audible == shadedAudible) return;
      shadedHeight = h;
      shadedAudible = audible;
      Color color = audible ? COLORS[lane] : SILENT;
      Color heart = blend(color, Color.WHITE, audible ? 0.4f : 0.15f);
      Color edge = blend(color, Color.BLACK, 0.45f);
      coming = band(h, heart, edge);
      // Ce qui est passé est assombri.
      done = band(h, blend(heart, Color.BLACK, 0.35f), edge.darker());
    }

    Lane(int lane) {
      this.lane = lane;
    }

    @Override
    protected void paintComponent(Graphics g) {
      int w = getWidth(), h = getHeight(), mid = h / 2;
      g.setColor(WavePainter.BACKGROUND);
      g.fillRect(0, 0, w, h);
      if (waves == null) return;
      byte[] peaks = waves[lane];
      int bins = peaks.length / Waveform.BANDS;
      double perPixel = WaveView.span() / w, start = head - WaveStyle.HEAD * WaveView.span();
      int headX = (int) Math.round(WaveStyle.HEAD * w);
      shade(h);
      for (int x = 0; x < w; x++) {
        double a = start + x * perPixel, b = a + perPixel;
        if (b < 0 || a > duration) continue;
        int from = Math.max(0, (int) (a * Waveform.PER_SECOND));
        int to = Math.min(bins, Math.max(from + 1, (int) Math.ceil(b * Waveform.PER_SECOND)));
        int peak = 0;
        for (int i = from; i < to; i++) peak = Math.max(peak, peaks[i * Waveform.BANDS] & 0xff);
        int half = peak * (mid - 2) / 255, top = mid - half, bottom = mid + half + 1;
        // Une colonne : un morceau de la bande dégradée, de la crête du haut à celle du bas.
        BufferedImage band = x < headX ? done : coming;
        g.drawImage(band, x, top, x + 1, bottom, 0, top, 1, bottom, null);
      }
      g.setColor(WavePainter.HEAD);
      g.fillRect(headX - 1, 0, 2, h);
    }
  }
}

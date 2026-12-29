package com.platines.desktop.ui;

import com.platines.core.Announce;
import com.platines.core.Track;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.UIManager;

/**
 * L'artiste et le titre en plein écran, le temps d'une annonce seulement : sur le second écran s'il
 * y en a un, sinon devant la fenêtre principale. Un clic la chasse jusqu'à l'annonce suivante. Elle
 * ne prend jamais le clavier : les raccourcis restent à la fenêtre principale.
 */
final class AnnounceWindow extends JWindow {
  private Track track;
  private double alpha;
  private boolean dismissed;

  private final JPanel panel =
      new JPanel() {
        @Override
        protected void paintComponent(Graphics g) {
          draw((Graphics2D) g, getWidth(), getHeight(), track, alpha);
        }
      };

  AnnounceWindow() {
    setContentPane(panel);
    setFocusableWindowState(false);
    setAlwaysOnTop(true);
    panel.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            dismissed = true;
            setVisible(false);
          }
        });
  }

  /**
   * @param card l'annonce du moment, ou null
   * @param home l'écran de la fenêtre principale
   * @param minimized la fenêtre principale est réduite
   * @param busy les écrans du jeu et du karaoké ouverts : on ne les couvre pas
   */
  void update(
      Announce.Card card, GraphicsDevice home, boolean minimized, Set<GraphicsDevice> busy) {
    if (card == null) dismissed = false;
    GraphicsDevice other = other(home);
    GraphicsDevice target = other != null ? other : home;
    // Réduite, la fenêtre principale ne fait plus surgir d'annonce par-dessus les autres
    // programmes.
    if (card == null || dismissed || busy.contains(target) || (other == null && minimized)) {
      setVisible(false);
      return;
    }
    Rectangle screen = target.getDefaultConfiguration().getBounds();
    if (!getBounds().equals(screen)) setBounds(screen);
    // La fenêtre entière apparaît et disparaît quand le système sait le faire, sinon le texte seul.
    double shade = card.alpha();
    if (target.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
      setOpacity((float) shade);
      shade = 1;
    }
    if (card.track() != track || shade != alpha) {
      track = card.track();
      alpha = shade;
      panel.repaint();
    }
    if (!isVisible()) setVisible(true);
  }

  /** Un autre écran que {@code home}, ou null s'il n'y en a qu'un. */
  static GraphicsDevice other(GraphicsDevice home) {
    return Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
        .filter(d -> !d.equals(home))
        .findFirst()
        .orElse(null);
  }

  /** Fond noir, l'artiste au-dessus, le titre en plus grand : lisible de loin. */
  static void draw(Graphics2D g, int width, int height, Track track, double alpha) {
    g.setColor(Color.BLACK);
    g.fillRect(0, 0, width, height);
    if (track == null) return;
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    List<Line> lines = new ArrayList<>();
    if (!track.artist().isBlank())
      lines.addAll(fit(g, track.artist(), height / 12, width * 9 / 10, new Color(0xb4bac4)));
    lines.addAll(fit(g, track.title(), height / 7, width * 9 / 10, Color.WHITE));
    int total = lines.stream().mapToInt(l -> g.getFontMetrics(l.font()).getHeight()).sum();
    int y = (height - total) / 2;
    for (Line line : lines) {
      FontMetrics m = g.getFontMetrics(line.font());
      Color c = line.color();
      g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(255 * alpha)));
      g.setFont(line.font());
      g.drawString(line.text(), (width - m.stringWidth(line.text())) / 2, y + m.getAscent());
      y += m.getHeight();
    }
  }

  record Line(String text, Font font, Color color) {}

  // Sur une ligne si possible, sinon deux ; la taille diminue tant que ça dépasse.
  static List<Line> fit(Graphics2D g, String text, int size, int width, Color color) {
    Font base = UIManager.getFont("Label.font");
    if (base == null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    for (int s = size; ; s = s * 9 / 10) {
      Font font = Glyphs.fit(base.deriveFont(Font.BOLD, (float) s), text);
      FontMetrics m = g.getFontMetrics(font);
      if (m.stringWidth(text) <= width) return List.of(new Line(text, font, color));
      // La coupure la plus proche du milieu.
      int cut = -1;
      for (int i = text.indexOf(' '); i >= 0; i = text.indexOf(' ', i + 1))
        if (cut < 0 || Math.abs(2 * i - text.length()) < Math.abs(2 * cut - text.length())) cut = i;
      if (cut > 0 && s <= size * 3 / 4) {
        String first = text.substring(0, cut), second = text.substring(cut + 1);
        if (m.stringWidth(first) <= width && m.stringWidth(second) <= width)
          return List.of(new Line(first, font, color), new Line(second, font, color));
      }
      // Un mot interminable : on le laisse dépasser plutôt que de le rendre illisible.
      if (s <= size / 3) return List.of(new Line(text, font, color));
    }
  }
}

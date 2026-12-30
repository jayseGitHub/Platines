package com.platines.desktop.ui;

import com.platines.core.Karaoke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.List;
import javax.swing.JPanel;

/**
 * Les paroles en grand sur fond noir, comme les annonces : la ligne chantée se colore à mesure, la
 * suivante attend dessous. Sans paroles, ou pendant un long passage instrumental, l'artiste et le
 * titre.
 */
final class KaraokeView extends JPanel {
  private static final Color SUNG = new Color(0xffd54a), COMING = new Color(0xc9ccd6);
  private static final Color NEXT = new Color(0x9fa5c9), DIM = new Color(0x5d6170);

  private Karaoke.Frame frame;
  private boolean hint, kept;

  /** La voix est demandée coupée, mais ce morceau n'a pas ses pistes : on le dit. */
  void kept(boolean voiceStays) {
    if (voiceStays == kept) return;
    kept = voiceStays;
    repaint();
  }

  void show(Karaoke.Frame next, boolean showHint) {
    if (next.equals(frame) && showHint == hint) return;
    frame = next;
    hint = showHint;
    repaint();
  }

  @Override
  protected void paintComponent(Graphics g) {
    int w = getWidth(), h = getHeight();
    draw((Graphics2D) g.create(), w, h, frame, hint);
    if (kept) {
      Graphics2D note = (Graphics2D) g.create();
      note.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      line(note, Texts.t("karaoke.voiceKept"), h / 40, w, h * 16 / 100, NEXT);
      note.dispose();
    }
  }

  static void draw(Graphics2D g, int w, int h, Karaoke.Frame f, boolean hint) {
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(Color.BLACK);
    g.fillRect(0, 0, w, h);
    if (f == null || f.track() == null) {
      line(g, Texts.t("game.empty"), h / 16, w, h / 2, COMING);
    } else {
      // Sans paroles, ou pendant un long silence : le titre en grand, comme une annonce.
      boolean title = !f.words() || f.title();
      if (title) {
        AnnounceWindow.draw(g, w, h, f.track(), 1);
        if (!f.words()) line(g, Texts.t("karaoke.none"), h / 30, w, h * 84 / 100, DIM);
      } else lyrics(g, w, h, f);
      g.setColor(SUNG);
      g.fillRect(0, 0, (int) (w * f.progress()), Math.max(3, h / 200));
      if (!f.playing()) line(g, Texts.t("game.paused"), h / 30, w, h * 90 / 100, NEXT);
    }
    if (hint) line(g, Texts.t("karaoke.keys"), h / 45, w, h * 97 / 100, DIM);
    g.dispose();
  }

  private static void lyrics(Graphics2D g, int w, int h, Karaoke.Frame f) {
    String name =
        f.track().artist().isBlank()
            ? f.track().title()
            : f.track().artist() + " — " + f.track().title();
    line(g, name, h / 32, w, h * 9 / 100, DIM);
    line(g, f.before(), h / 22, w, h * 26 / 100, DIM);
    if (!f.now().isEmpty()) singing(g, w, h, f.now(), f.sung());
    else if (f.dots() > 0) {
      // Trois points qui s'éteignent l'un après l'autre : à vous.
      line(g, "●  ".repeat(f.dots()).strip(), h / 14, w, h / 2, SUNG);
    }
    line(g, f.next(), h / 17, w, h * 76 / 100, NEXT);
  }

  // La ligne chantée, sur deux rangs au besoin, colorée de gauche à droite puis d'un rang à
  // l'autre.
  private static void singing(Graphics2D g, int w, int h, String text, double sung) {
    List<AnnounceWindow.Line> rows = AnnounceWindow.fit(g, text, h / 9, w * 9 / 10, COMING);
    int total = 0, height = 0;
    for (AnnounceWindow.Line row : rows) {
      total += g.getFontMetrics(row.font()).stringWidth(row.text());
      height += g.getFontMetrics(row.font()).getHeight();
    }
    double left = sung * total;
    int y = h / 2 - height / 2;
    for (AnnounceWindow.Line row : rows) {
      FontMetrics m = g.getFontMetrics(row.font());
      int wide = m.stringWidth(row.text()), x = (w - wide) / 2, base = y + m.getAscent();
      g.setFont(row.font());
      g.setColor(COMING);
      g.drawString(row.text(), x, base);
      Graphics2D done = (Graphics2D) g.create();
      done.clipRect(x, y, (int) Math.max(0, Math.min(wide, left)), m.getHeight());
      done.setColor(SUNG);
      done.drawString(row.text(), x, base);
      done.dispose();
      left -= wide;
      y += m.getHeight();
    }
  }

  // Une ligne centrée autour de y, qui rétrécit ou passe sur deux rangs si elle est longue.
  private static void line(Graphics2D g, String text, int size, int w, int y, Color color) {
    if (text.isEmpty()) return;
    List<AnnounceWindow.Line> rows =
        AnnounceWindow.fit(g, text, Math.max(12, size), w * 9 / 10, color);
    int height = 0;
    for (AnnounceWindow.Line row : rows) height += g.getFontMetrics(row.font()).getHeight();
    int top = y - height / 2;
    for (AnnounceWindow.Line row : rows) {
      Font font = row.font();
      FontMetrics m = g.getFontMetrics(font);
      g.setFont(font);
      g.setColor(row.color());
      g.drawString(row.text(), (w - m.stringWidth(row.text())) / 2, top + m.getAscent());
      top += m.getHeight();
    }
  }
}

package com.platines.desktop.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;

/**
 * Pictos, dessinés en code sur une grille de 24 (pas de police, pas de fichier). Un picto prend la
 * couleur du texte du bouton, l'orange de l'application quand un bouton à bascule est allumé, et un
 * gris éteint quand il est grisé.
 */
final class Pictos implements Icon {
  static final Color ACCENT = new Color(0xff8c1a),
      PINK = new Color(0xe0569a),
      BLUE = new Color(0x3d9bff);

  enum Kind {
    PLAY,
    PAUSE,
    START,
    NEXT,
    EJECT,
    HEADPHONES,
    PREVIEW,
    TO_LEFT,
    TO_RIGHT,
    SPLIT,
    SHUFFLE,
    SORT,
    CARET,
    HISTORY,
    UP,
    DOWN,
    REMOVE,
    CLEAR
  }

  private final Kind kind;
  private final int size;

  Pictos(Kind kind, int size) {
    this.kind = kind;
    this.size = size;
  }

  @Override
  public int getIconWidth() {
    return kind == Kind.CARET ? size / 2 + 2 : size;
  }

  @Override
  public int getIconHeight() {
    return size;
  }

  @Override
  public void paintIcon(Component c, Graphics graphics, int x, int y) {
    Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.translate(x, y);
    g.scale(size / 24.0, size / 24.0);
    if (kind == Kind.CARET) g.translate(-6, 0);
    boolean on = c instanceof AbstractButton b && b.getModel().isSelected();
    Color base = !c.isEnabled() ? new Color(0x5c5c5c) : on ? ACCENT : c.getForeground();
    g.setColor(base);
    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    switch (kind) {
      case PLAY -> g.fill(triangle(7, 4, 20, 12, 7, 20));
      case PAUSE -> {
        g.fill(new RoundRectangle2D.Double(5.5, 4, 4.5, 16, 1.5, 1.5));
        g.fill(new RoundRectangle2D.Double(14, 4, 4.5, 16, 1.5, 1.5));
      }
      case START -> {
        g.fill(new RoundRectangle2D.Double(4, 4, 3, 16, 1.2, 1.2));
        g.fill(triangle(20, 4.5, 9, 12, 20, 19.5));
      }
      case NEXT -> {
        g.fill(triangle(2.5, 5, 11.5, 12, 2.5, 19));
        g.fill(triangle(11, 5, 20, 12, 11, 19));
        g.fill(new RoundRectangle2D.Double(20.2, 5, 2.6, 14, 1.2, 1.2));
      }
      case EJECT -> {
        g.fill(triangle(12, 4, 21, 14, 3, 14));
        g.fill(new RoundRectangle2D.Double(3, 17, 18, 3.4, 1.5, 1.5));
      }
      case HEADPHONES -> headphones(g, false);
      case PREVIEW -> headphones(g, true);
      case TO_LEFT -> queue(g, c, PINK, false);
      case TO_RIGHT -> queue(g, c, BLUE, true);
      case SPLIT -> split(g, c);
      case SHUFFLE -> {
        Path2D a = new Path2D.Double();
        a.moveTo(2.5, 7);
        a.lineTo(7, 7);
        a.curveTo(12, 7, 12, 17, 17, 17);
        a.lineTo(18, 17);
        Path2D b = new Path2D.Double();
        b.moveTo(2.5, 17);
        b.lineTo(7, 17);
        b.curveTo(12, 17, 12, 7, 17, 7);
        b.lineTo(18, 7);
        g.draw(a);
        g.draw(b);
        g.fill(triangle(17.5, 13.2, 22.5, 17, 17.5, 20.8));
        g.fill(triangle(17.5, 3.2, 22.5, 7, 17.5, 10.8));
      }
      case SORT -> {
        g.setFont(g.getFont().deriveFont(java.awt.Font.BOLD, 11f));
        g.drawString("A", 2.5f, 10.5f);
        g.drawString("Z", 2.5f, 22f);
        g.drawLine(18, 3, 18, 17);
        g.fill(triangle(13.8, 15, 22.2, 15, 18, 21.5));
      }
      case CARET -> g.fill(triangle(6, 9, 18, 9, 12, 16));
      case HISTORY -> {
        // Une horloge qu'on remonte : arc ouvert en haut à gauche, flèche au bout, deux aiguilles.
        g.draw(new Arc2D.Double(4, 4, 17, 17, 135, 270, Arc2D.OPEN));
        g.fill(triangle(1.2, 5.2, 8.6, 4.4, 4.4, 11.4));
        g.draw(new java.awt.geom.Line2D.Double(12.5, 8, 12.5, 12.5));
        g.draw(new java.awt.geom.Line2D.Double(12.5, 12.5, 16, 14.5));
      }
      case UP -> {
        g.draw(new java.awt.geom.Line2D.Double(12, 20, 12, 9));
        g.fill(triangle(5.5, 11, 18.5, 11, 12, 3.5));
      }
      case DOWN -> {
        g.draw(new java.awt.geom.Line2D.Double(12, 4, 12, 15));
        g.fill(triangle(5.5, 13, 18.5, 13, 12, 20.5));
      }
      case REMOVE -> {
        g.draw(new java.awt.geom.Line2D.Double(6, 6, 18, 18));
        g.draw(new java.awt.geom.Line2D.Double(18, 6, 6, 18));
      }
      case CLEAR -> {
        g.draw(new java.awt.geom.Line2D.Double(4, 6.5, 20, 6.5));
        Path2D lid = new Path2D.Double();
        lid.moveTo(9, 6.5);
        lid.lineTo(9, 3.5);
        lid.lineTo(15, 3.5);
        lid.lineTo(15, 6.5);
        g.draw(lid);
        Path2D bin = new Path2D.Double();
        bin.moveTo(6, 6.5);
        bin.lineTo(7, 20.5);
        bin.lineTo(17, 20.5);
        bin.lineTo(18, 6.5);
        g.draw(bin);
        g.draw(new java.awt.geom.Line2D.Double(10.2, 10.5, 10.2, 16.5));
        g.draw(new java.awt.geom.Line2D.Double(13.8, 10.5, 13.8, 16.5));
      }
    }
    g.dispose();
  }

  private static void headphones(Graphics2D g, boolean play) {
    g.draw(new Arc2D.Double(3.5, 3.2, 17, 17, 0, 180, Arc2D.OPEN));
    g.fill(new RoundRectangle2D.Double(2.2, 12.5, 5.2, 8.5, 2.4, 2.4));
    g.fill(new RoundRectangle2D.Double(16.6, 12.5, 5.2, 8.5, 2.4, 2.4));
    if (play) g.fill(triangle(10, 12, 15.2, 15.6, 10, 19.2));
  }

  private static void queue(Graphics2D g, Component c, Color tone, boolean right) {
    // Une flèche qui entre dans une barre : « à la fin de cette file ».
    if (c.isEnabled()) g.setColor(tone);
    double[] xs =
        right
            ? new double[] {17.5, 10, 10, 2, 2, 10, 10}
            : new double[] {6.5, 14, 14, 22, 22, 14, 14};
    Path2D arrow = new Path2D.Double();
    arrow.moveTo(xs[0], 12);
    arrow.lineTo(xs[1], 5.5);
    arrow.lineTo(xs[2], 9.4);
    arrow.lineTo(xs[3], 9.4);
    arrow.lineTo(xs[4], 14.6);
    arrow.lineTo(xs[5], 14.6);
    arrow.lineTo(xs[6], 18.5);
    arrow.closePath();
    g.fill(arrow);
    double bar = right ? 20 : 1.5;
    g.fill(new RoundRectangle2D.Double(bar, 4.5, 2.6, 15, 1.2, 1.2));
  }

  private static void split(Graphics2D g, Component c) {
    Color stem = g.getColor();
    g.draw(new java.awt.geom.Line2D.Double(12, 21.5, 12, 13.5));
    g.draw(new java.awt.geom.Line2D.Double(12, 13.5, 6.2, 7.7));
    g.draw(new java.awt.geom.Line2D.Double(12, 13.5, 17.8, 7.7));
    if (c.isEnabled()) g.setColor(PINK);
    g.fill(triangle(2.5, 2.5, 2.5, 10, 10, 2.5));
    if (c.isEnabled()) g.setColor(BLUE);
    g.fill(triangle(21.5, 2.5, 21.5, 10, 14, 2.5));
    g.setColor(stem);
  }

  private static Path2D triangle(double x1, double y1, double x2, double y2, double x3, double y3) {
    Path2D p = new Path2D.Double();
    p.moveTo(x1, y1);
    p.lineTo(x2, y2);
    p.lineTo(x3, y3);
    p.closePath();
    return p;
  }
}

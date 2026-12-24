package com.platines.desktop.ui;

import com.platines.core.game.Flames;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/**
 * Dessine les flammes comme Android : des halos flous dont les lumières s'additionnent, jusqu'au
 * blanc là où ils se recouvrent. Java2D n'a pas ce mélange : on l'additionne soi-même dans un
 * calque, à demi-taille (un halo flou n'y perd rien).
 */
final class Glow {
  // L'intensité d'un halo selon le carré de la distance au centre : 1, puis 0,38 à 0,45, puis 0.
  private static final int[] FALLOFF = new int[257];

  static {
    for (int i = 0; i < FALLOFF.length; i++) {
      double d = Math.sqrt(i / 256.0);
      double a = d < 0.45 ? 1 - d / 0.45 * 0.62 : 0.38 * (1 - d) / 0.55;
      FALLOFF[i] = (int) Math.round(Math.max(0, a) * 256);
    }
  }

  private BufferedImage layer;
  private int[] pixels;

  void paint(Graphics2D g, Flames flames, int width, int height) {
    if (flames.count() == 0) return;
    // Le calque ne couvre que les flammes.
    float left = width, top = height, right = 0, bottom = 0;
    for (int i = 0; i < flames.count(); i++) {
      float r = flames.radius(i);
      left = Math.min(left, flames.x(i) - r);
      right = Math.max(right, flames.x(i) + r);
      top = Math.min(top, flames.y(i) - 1.8f * r);
      bottom = Math.max(bottom, flames.y(i) + 1.2f * r);
    }
    int x0 = Math.max(0, (int) left), y0 = Math.max(0, (int) top);
    int w = (Math.min(width, (int) Math.ceil(right)) - x0 + 1) / 2;
    int h = (Math.min(height, (int) Math.ceil(bottom)) - y0 + 1) / 2;
    if (w <= 0 || h <= 0) return;
    if (layer == null || layer.getWidth() < w || layer.getHeight() < h) {
      int wide = layer == null ? w : Math.max(w, layer.getWidth());
      int tall = layer == null ? h : Math.max(h, layer.getHeight());
      layer = new BufferedImage(wide, tall, BufferedImage.TYPE_INT_ARGB_PRE);
      pixels = ((DataBufferInt) layer.getRaster().getDataBuffer()).getData();
    }
    int stride = layer.getWidth();
    // Une ligne et une colonne de plus : le lissage de l'agrandissement les lit.
    int clearWidth = Math.min(stride, w + 1), clearHeight = Math.min(layer.getHeight(), h + 1);
    for (int y = 0; y < clearHeight; y++)
      Arrays.fill(pixels, y * stride, y * stride + clearWidth, 0);
    for (int i = 0; i < flames.count(); i++) {
      float r = flames.radius(i);
      splat(
          (flames.x(i) - x0) / 2,
          (flames.y(i) - 0.3f * r - y0) / 2,
          r / 2,
          1.5f * r / 2,
          flames.color(i),
          w,
          h);
    }
    Object before = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(layer, x0, y0, x0 + 2 * w, y0 + 2 * h, 0, 0, w, h, null);
    if (before != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, before);
  }

  /** Ajoute un halo ovale au calque ; l'alpha d'un point est sa composante la plus forte. */
  private void splat(float cx, float cy, float rx, float ry, int color, int w, int h) {
    if (rx < 0.5f) return;
    int alpha = color >>> 24, red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
    int stride = layer.getWidth();
    int toX = Math.min(w, (int) (cx + rx) + 1), toY = Math.min(h, (int) (cy + ry) + 1);
    for (int y = Math.max(0, (int) (cy - ry)); y < toY; y++) {
      float dy = (y + 0.5f - cy) / ry;
      for (int x = Math.max(0, (int) (cx - rx)); x < toX; x++) {
        float dx = (x + 0.5f - cx) / rx;
        float d = dx * dx + dy * dy;
        if (d >= 1) continue;
        int a = alpha * FALLOFF[(int) (d * 256)] >> 8;
        int old = pixels[y * stride + x];
        int r = Math.min(255, (old >> 16 & 255) + red * a / 255);
        int gr = Math.min(255, (old >> 8 & 255) + green * a / 255);
        int b = Math.min(255, (old & 255) + blue * a / 255);
        pixels[y * stride + x] = Math.max(r, Math.max(gr, b)) << 24 | r << 16 | gr << 8 | b;
      }
    }
  }
}

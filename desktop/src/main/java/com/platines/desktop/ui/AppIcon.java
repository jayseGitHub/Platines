package com.platines.desktop.ui;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

/** L'icône de l'application : les PNG de {@code /icon}, faits par pc-kit/tools/icons.py. */
public final class AppIcon {
  private static final int[] SIZES = {16, 20, 24, 32, 40, 48, 64, 128, 256};

  private AppIcon() {}

  /** Les tailles d'une fenêtre : Windows choisit celle qui convient. */
  public static List<Image> all() {
    return IntStream.of(SIZES).<Image>mapToObj(AppIcon::of).toList();
  }

  /** L'icône à la taille voulue, tirée du plus petit dessin qui la couvre. */
  public static BufferedImage of(int size) {
    int source = IntStream.of(SIZES).filter(s -> s >= size).findFirst().orElse(256);
    try (InputStream in = AppIcon.class.getResourceAsStream("/icon/" + source + ".png")) {
      if (in == null) throw new IOException("Icône absente : /icon/" + source + ".png");
      BufferedImage drawn = ImageIO.read(in);
      if (source == size) return drawn;
      BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = out.createGraphics();
      g.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g.drawImage(drawn, 0, 0, size, size, null);
      g.dispose();
      return out;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

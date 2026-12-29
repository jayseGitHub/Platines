package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Track;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

public class AnnounceWindowTest {
  /** Même un titre très long tient dans l'écran, avec une marge de chaque côté. */
  @Test
  public void longNamesStayInsideTheScreen() throws IOException {
    String title = "Une chanson au titre vraiment très long pour voir comment il se coupe en deux";
    Track track = new Track(1, "a.mp3", "Les Inventés", title, "", 200, 0, 0, 1, 0, 0, "", 0, 0, 0);
    BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    AnnounceWindow.draw(g, 1280, 720, track, 1);
    g.dispose();
    int drawn = 0;
    for (int x = 0; x < 1280; x++)
      for (int y = 0; y < 720; y++)
        if ((image.getRGB(x, y) & 0xffffff) != 0) {
          drawn++;
          assertTrue(x > 40 && x < 1240 && y > 40 && y < 680, x + "," + y);
        }
    assertTrue(drawn > 5000);
    String shots = System.getProperty("platines.shots");
    if (shots != null) ImageIO.write(image, "png", new File(shots, "annonce.png"));
  }
}

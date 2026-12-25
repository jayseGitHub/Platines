package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.platines.core.Deck;
import com.platines.core.Mixer;
import com.platines.core.PcmSource;
import com.platines.core.Side;
import com.platines.core.Track;
import com.platines.core.analysis.Waveform;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class WaveViewTest {
  private static final double DURATION = 200;
  private final List<Double> seeks = new ArrayList<>();
  private Deck deck;
  private WaveView view;

  @BeforeEach
  public void setUp() {
    System.setProperty("java.awt.headless", "true");
    Mixer mixer =
        new Mixer(
            (track, from) ->
                new PcmSource() {
                  public int read(float[] dst, int frames) {
                    return 0;
                  }

                  public void close() {}
                });
    deck = mixer.deck(Side.LEFT);
    mixer.load(
        deck, new Track(1, "a.mp3", "A", "T", "", DURATION, 120, 0, 1, 0, DURATION, "", 0, 0, 0));
    mixer.seek(deck, 100);
    view = new WaveView(deck, Side.LEFT, seeks::add);
    view.setSize(480, 170);
    view.doLayout();
    byte[] peaks = new byte[Waveform.size(DURATION)];
    for (int i = 0; i < peaks.length; i++) peaks[i] = (byte) 200;
    view.setPeaks(peaks);
  }

  private Component part(int index) {
    return view.getComponent(index);
  }

  private BufferedImage paint() {
    BufferedImage img = new BufferedImage(480, 170, BufferedImage.TYPE_INT_ARGB);
    view.paint(img.createGraphics());
    return img;
  }

  private static MouseEvent mouse(Component c, int id, int x) {
    return new MouseEvent(c, id, 0, 0, x, 5, 1, false, MouseEvent.BUTTON1);
  }

  @Test
  public void zoomedViewIsTallerThanOverview() {
    assertTrue(part(0).getHeight() > 2 * part(1).getHeight());
    assertEquals(170, part(0).getHeight() + part(1).getHeight() + 5);
  }

  @Test
  public void playheadSitsAtOneThirdOfZoomedView() {
    BufferedImage img = paint();
    int x = (int) Math.round(0.33 * 480);
    Color c = new Color(img.getRGB(x, 3));
    assertEquals(WavePainter.HEAD, c);
  }

  @Test
  public void clickOnOverviewSeeksProportionally() {
    Component over = part(1);
    for (var l : over.getMouseListeners())
      l.mousePressed(mouse(over, MouseEvent.MOUSE_PRESSED, 120));
    assertEquals(1, seeks.size());
    assertEquals(DURATION * 120 / 480, seeks.get(0), 0.5);
  }

  @Test
  public void draggingZoomedViewMovesBackwardsWhenPulledRight() {
    Component zoom = part(0);
    for (var l : zoom.getMouseListeners())
      l.mousePressed(mouse(zoom, MouseEvent.MOUSE_PRESSED, 200));
    for (var l : zoom.getMouseMotionListeners())
      l.mouseDragged(mouse(zoom, MouseEvent.MOUSE_DRAGGED, 240));
    // 40 px = 1 s sur 480 px pour 12 s.
    assertEquals(1, seeks.size());
    assertEquals(99, seeks.get(0), 0.05);
  }

  @Test
  public void wrongSizedPeaksAreIgnored() {
    view.setPeaks(new byte[4800]);
    BufferedImage img = paint();
    // Pas d'onde : le fond reste noir au-dessus de la ligne centrale.
    assertEquals(WavePainter.BACKGROUND, new Color(img.getRGB(10, 20)));
  }

  @Test
  public void zoomStaysWithinLimits() {
    WaveView.setSpan(1);
    assertEquals(WaveView.MIN_SPAN, WaveView.span(), 0);
    WaveView.setSpan(500);
    assertEquals(WaveView.MAX_SPAN, WaveView.span(), 0);
    WaveView.setSpan(12);
  }
}

package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Frame;
import java.awt.Rectangle;
import java.util.List;
import org.junit.jupiter.api.Test;

public class WindowPlaceTest {
  private final Rectangle laptop = new Rectangle(0, 0, 1920, 1080),
      external = new Rectangle(1920, 0, 2560, 1440);
  private final String onExternal =
      WindowPlace.encode(new Rectangle(2100, 100, 1500, 900), Frame.NORMAL);

  @Test
  public void comesBackOnTheSameScreen() {
    assertEquals(
        new Rectangle(2100, 100, 1500, 900),
        WindowPlace.bounds(onExternal, List.of(laptop, external)));
  }

  @Test
  public void forgottenWhenThatScreenIsGone() {
    assertNull(WindowPlace.bounds(onExternal, List.of(laptop)));
    assertNull(WindowPlace.bounds("", List.of(laptop)));
  }

  @Test
  public void remembersMaximized() {
    assertFalse(WindowPlace.maximized(onExternal));
    assertTrue(WindowPlace.maximized(WindowPlace.encode(laptop, Frame.MAXIMIZED_BOTH)));
  }
}

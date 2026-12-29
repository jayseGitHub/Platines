package com.platines.desktop.ui;

import com.platines.core.Karaoke;
import com.platines.core.Side;
import com.platines.desktop.SqliteStore;
import java.awt.GraphicsDevice;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Le karaoké : les paroles de la platine qu'on entend. {@code Échap} ferme, {@code F11} passe en
 * fenêtre, {@code Espace} met en pause.
 */
final class KaraokeWindow extends StageWindow {
  // Le rappel des touches reste ce temps après l'ouverture ou un mouvement de souris.
  private static final long HINT = 4_000_000_000L;

  final Karaoke karaoke;
  final KaraokeView view = new KaraokeView();
  private final Consumer<Side> playPause;
  private final Set<Integer> down = new HashSet<>();
  private long hintUntil = System.nanoTime() + HINT;

  KaraokeWindow(
      SqliteStore store,
      GraphicsDevice home,
      Karaoke karaoke,
      Consumer<Side> playPause,
      Consumer<KaraokeWindow> closed) {
    super(Texts.t("karaoke.title"), store, home, "karaoke");
    this.karaoke = karaoke;
    this.playPause = playPause;
    view.setFocusable(true);
    view.addMouseMotionListener(
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            hintUntil = System.nanoTime() + HINT;
          }
        });
    start(view, () -> closed.accept(this));
  }

  @Override
  void frame() {
    long now = System.nanoTime();
    view.show(karaoke.tick(now), now < hintUntil);
  }

  @Override
  boolean key(KeyEvent e, double age) {
    int code = e.getKeyCode();
    if (code != KeyEvent.VK_ESCAPE && code != KeyEvent.VK_SPACE && code != KeyEvent.VK_F11)
      return false;
    if (e.getID() == KeyEvent.KEY_RELEASED) {
      down.remove(code);
      // Au relâchement : une touche gardée enfoncée se répète, la fenêtre clignoterait.
      if (code == KeyEvent.VK_F11) setFullScreen(!isUndecorated());
    } else if (e.getID() == KeyEvent.KEY_PRESSED && code != KeyEvent.VK_F11 && down.add(code)) {
      if (code == KeyEvent.VK_ESCAPE) dispose();
      else playPause.accept(karaoke.follow());
    }
    return true;
  }

  @Override
  void release() {
    down.clear();
  }
}

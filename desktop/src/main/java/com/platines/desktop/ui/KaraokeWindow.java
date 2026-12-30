package com.platines.desktop.ui;

import com.platines.core.Karaoke;
import com.platines.core.Side;
import com.platines.desktop.SqliteStore;
import com.platines.desktop.StemMix;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GraphicsDevice;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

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
  private final StemMix mix;
  final JToggleButton noVoice = new JToggleButton(Texts.t("karaoke.noVoice"));
  private final Set<Integer> down = new HashSet<>();
  private long hintUntil = System.nanoTime() + HINT;

  KaraokeWindow(
      SqliteStore store,
      GraphicsDevice home,
      Karaoke karaoke,
      Consumer<Side> playPause,
      StemMix mix,
      Consumer<KaraokeWindow> closed) {
    super(Texts.t("karaoke.title"), store, home, "karaoke");
    this.karaoke = karaoke;
    this.playPause = playPause;
    this.mix = mix;
    noVoice.setName("noVoice");
    // Sans quoi Espace, qui met en pause, appuierait aussi sur le bouton cliqué.
    noVoice.setFocusable(false);
    noVoice.addActionListener(e -> voice(!noVoice.isSelected()));
    JPanel corner = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 16));
    corner.setOpaque(false);
    corner.add(noVoice);
    view.setLayout(new BorderLayout());
    view.add(corner, BorderLayout.SOUTH);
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

  /** Avec ou sans la voix : sans elle, les morceaux prêts se lisent depuis leurs pistes. */
  private void voice(boolean on) {
    if (on) mix.reset();
    else {
      mix.setOff(StemMix.VOICE, true);
      mix.wanted(true);
    }
    noVoice.setSelected(!on);
  }

  @Override
  void frame() {
    long now = System.nanoTime();
    Karaoke.Frame shown = karaoke.tick(now);
    boolean hint = now < hintUntil;
    noVoice.setVisible(hint);
    view.kept(noVoice.isSelected() && shown.track() != null && !mix.isReady(shown.track().id()));
    view.show(shown, hint);
  }

  @Override
  boolean key(KeyEvent e, double age) {
    int code = e.getKeyCode();
    if (code != KeyEvent.VK_ESCAPE
        && code != KeyEvent.VK_SPACE
        && code != KeyEvent.VK_F11
        && code != KeyEvent.VK_V) return false;
    if (e.getID() == KeyEvent.KEY_RELEASED) {
      down.remove(code);
      // Au relâchement : une touche gardée enfoncée se répète, la fenêtre clignoterait.
      if (code == KeyEvent.VK_F11) setFullScreen(!isUndecorated());
    } else if (e.getID() == KeyEvent.KEY_PRESSED && code != KeyEvent.VK_F11 && down.add(code)) {
      if (code == KeyEvent.VK_ESCAPE) dispose();
      else if (code == KeyEvent.VK_V) voice(noVoice.isSelected());
      else playPause.accept(karaoke.follow());
    }
    return true;
  }

  @Override
  void release() {
    down.clear();
  }
}

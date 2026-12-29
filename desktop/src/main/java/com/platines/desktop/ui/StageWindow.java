package com.platines.desktop.ui;

import com.platines.desktop.SqliteStore;
import java.awt.GraphicsDevice;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Une fenêtre qu'on regarde de loin (le jeu, le karaoké) : en plein écran (sur le second écran s'il
 * y en a un) ou en fenêtre, au choix, retenu. Sans propriétaire : les raccourcis de la fenêtre
 * principale ne s'y appliquent pas.
 */
abstract class StageWindow extends JFrame {
  private final SqliteStore store;
  private final GraphicsDevice home;
  // Le préfixe des réglages : « game » ou « karaoke ».
  private final String kind;
  private Timer timer;
  private KeyEventDispatcher keys;

  /**
   * @param home l'écran de la fenêtre principale
   */
  StageWindow(String title, SqliteStore store, GraphicsDevice home, String kind) {
    super(title);
    setIconImages(AppIcon.all());
    this.store = store;
    this.home = home;
    this.kind = kind;
  }

  /** Une image, toutes les 20 ms tant que la fenêtre n'est pas réduite. */
  abstract void frame();

  /** Une touche ; {@code age} : secondes depuis le geste. Vrai si elle est à la fenêtre. */
  abstract boolean key(KeyEvent e, double age);

  /** La fenêtre n'a plus le clavier : rien ne doit rester enfoncé. */
  void release() {}

  /** Le cadre vient de changer. */
  void fullScreenShown(boolean full) {}

  /** La fenêtre se ferme pour de bon. */
  void stop() {}

  /** À appeler à la fin du constructeur, une fois le contenu prêt. */
  final void start(JComponent content, Runnable closed) {
    setContentPane(content);
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    boolean full = !store.setting(kind + "FullScreen", "true").equals("false");
    setUndecorated(full);
    place(full);
    fullScreenShown(full);
    timer =
        new Timer(
            20,
            e -> {
              if ((getExtendedState() & ICONIFIED) == 0) frame();
            });
    keys =
        e -> {
          Window w =
              e.getComponent() instanceof Window own
                  ? own
                  : SwingUtilities.getWindowAncestor(e.getComponent());
          return w == this
              && key(e, Math.clamp(System.currentTimeMillis() - e.getWhen(), 0, 200) / 1e3);
        };
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
    addWindowFocusListener(
        new WindowAdapter() {
          @Override
          public void windowLostFocus(WindowEvent e) {
            release();
          }
        });
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            // Changer de cadre détruit puis recrée la fenêtre : elle n'est pas fermée pour autant.
            if (!isDisplayable()) closed.run();
          }
        });
  }

  /** Montre la fenêtre, ou la ramène devant. */
  void open() {
    if (!isVisible()) {
      setVisible(true);
      timer.start();
    }
    setExtendedState(getExtendedState() & ~ICONIFIED);
    toFront();
    getContentPane().requestFocusInWindow();
  }

  /** Passe du plein écran à la fenêtre, ou l'inverse, sans rien arrêter. */
  final void setFullScreen(boolean full) {
    if (full == isUndecorated()) return;
    boolean shown = isDisplayable(), visible = isVisible();
    keepPlace();
    release();
    // Le cadre ne se change que sur une fenêtre détruite ; super : on ne ferme rien.
    if (shown) super.dispose();
    setUndecorated(full);
    place(full);
    store.setSetting(kind + "FullScreen", Boolean.toString(full));
    fullScreenShown(full);
    if (visible) {
      setVisible(true);
      toFront();
      getContentPane().requestFocusInWindow();
    } else if (shown) addNotify();
  }

  private void place(boolean full) {
    if (full) {
      setMinimumSize(null);
      GraphicsDevice other = AnnounceWindow.other(home);
      setExtendedState(NORMAL); // une fenêtre agrandie le resterait
      setBounds((other != null ? other : home).getDefaultConfiguration().getBounds());
      return;
    }
    setMinimumSize(new java.awt.Dimension(780, 560));
    List<Rectangle> screens =
        java.util.Arrays.stream(
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            .map(d -> d.getDefaultConfiguration().getBounds())
            .toList();
    String saved = store.setting(kind + "Window", "");
    Rectangle before = WindowPlace.bounds(saved, screens);
    if (before == null) {
      setSize(900, 760);
      setLocationRelativeTo(null);
    } else setBounds(before);
    setExtendedState(WindowPlace.maximized(saved) ? MAXIMIZED_BOTH : NORMAL);
  }

  // La place de la fenêtre encadrée ; le plein écran n'en a pas à retenir.
  private void keepPlace() {
    if (!isUndecorated())
      store.setSetting(kind + "Window", WindowPlace.encode(getBounds(), getExtendedState()));
  }

  @Override
  public void dispose() {
    if (timer != null && keys != null) {
      timer.stop();
      stop();
      KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys);
      keepPlace();
      keys = null;
    }
    super.dispose();
  }
}

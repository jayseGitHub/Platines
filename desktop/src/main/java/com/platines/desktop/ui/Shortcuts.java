package com.platines.desktop.ui;

import com.platines.core.Side;
import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Raccourcis clavier. Les deux mains, une par platine : à gauche A Z E R / Q S X, à droite L M P O
 * / K J N. Les lettres sont lues telles qu'elles sont écrites sur la touche, donc sur un clavier
 * AZERTY comme sur un autre. Rien n'est pris pendant qu'on écrit dans un champ, qu'un menu est
 * ouvert ou qu'une autre fenêtre (réglages des sorties…) a la main.
 */
final class Shortcuts {
  /** Ce que les raccourcis déclenchent. */
  interface Target {
    /** Un bouton d'une platine : play, start, next, eject, cue, like, dislike. */
    void deck(Side side, String id);

    /** Lecture ou pause de la platine en cours. */
    void playCurrent();

    void auto();

    void fade();

    /** Déplace le crossfader. */
    void nudge(double delta);

    /** Multiplie la durée visible dans l'onde zoomée. */
    void zoom(double factor);
  }

  static final List<String> DECK_ACTIONS =
      List.of("play", "start", "next", "eject", "cue", "like", "dislike");
  private static final String LEFT = "azerqsx", RIGHT = "lmpokjn";
  static final double STEP = 0.05, BIG_STEP = 0.25;
  private static final Map<Character, String> GLOBAL =
      Map.of('d', "auto", 'f', "fade", '+', "zoomIn", '-', "zoomOut");

  private final Target target;
  private final Set<Integer> down = new HashSet<>();

  Shortcuts(Target target) {
    this.target = target;
  }

  /** La touche qui commande {@code action} sur cette platine, en majuscule. */
  static String key(Side side, String action) {
    int i = DECK_ACTIONS.indexOf(action);
    return i < 0 ? "" : String.valueOf((side == Side.LEFT ? LEFT : RIGHT).charAt(i)).toUpperCase();
  }

  /** Branche les raccourcis sur la fenêtre ; rend de quoi les débrancher. */
  Runnable install(JFrame frame) {
    KeyEventDispatcher dispatcher =
        e -> {
          Window w = SwingUtilities.getWindowAncestor(e.getComponent());
          if (e.getComponent() == frame) w = frame;
          return w == frame && dispatch(e, frame.isActive());
        };
    KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
    manager.addKeyEventDispatcher(dispatcher);
    frame.addWindowFocusListener(
        new java.awt.event.WindowAdapter() {
          @Override
          public void windowLostFocus(java.awt.event.WindowEvent e) {
            down.clear();
          }
        });
    return () -> manager.removeKeyEventDispatcher(dispatcher);
  }

  /** Vrai si la touche est à nous : le reste de l'interface ne la voit pas. */
  boolean dispatch(KeyEvent e, boolean active) {
    if (!active || e.isControlDown() || e.isAltDown() || e.isMetaDown() || e.isAltGraphDown())
      return false;
    if (typing(e.getComponent())) return false;
    int code = e.getKeyCode();
    char c = Character.toLowerCase(e.getKeyChar());
    if (e.getID() == KeyEvent.KEY_RELEASED) return down.remove(code) && mine(code, c);
    if (e.getID() == KeyEvent.KEY_TYPED) return mine(0, c);
    if (e.getID() != KeyEvent.KEY_PRESSED || !mine(code, c)) return false;
    boolean repeat = !down.add(code);
    double step = e.isShiftDown() ? BIG_STEP : STEP;
    switch (code) {
      case KeyEvent.VK_LEFT -> target.nudge(-step);
      case KeyEvent.VK_RIGHT -> target.nudge(step);
      // Les flèches se répètent quand on les garde enfoncées, le reste non.
      case KeyEvent.VK_SPACE -> {
        if (!repeat) target.playCurrent();
      }
      default -> {
        if (!repeat) act(c);
      }
    }
    return true;
  }

  private void act(char c) {
    String global = GLOBAL.get(c);
    if (global != null) {
      switch (global) {
        case "auto" -> target.auto();
        case "fade" -> target.fade();
        case "zoomIn" -> target.zoom(1 / 1.25);
        default -> target.zoom(1.25);
      }
      return;
    }
    for (Side side : Side.values()) {
      int i = (side == Side.LEFT ? LEFT : RIGHT).indexOf(c);
      if (i >= 0) target.deck(side, DECK_ACTIONS.get(i));
    }
  }

  private static boolean mine(int code, char c) {
    if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_SPACE)
      return true;
    return c == ' ' || GLOBAL.containsKey(c) || LEFT.indexOf(c) >= 0 || RIGHT.indexOf(c) >= 0;
  }

  /** On écrit dans un champ, une liste déroulante est ouverte ou un menu est déployé. */
  private static boolean typing(Component owner) {
    if (owner instanceof JTextComponent || owner instanceof JComboBox) return true;
    for (Component p = owner; p != null; p = p.getParent()) if (p instanceof JComboBox) return true;
    return MenuSelectionManager.defaultManager().getSelectedPath().length > 0;
  }
}

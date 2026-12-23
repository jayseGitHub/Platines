package com.platines.desktop.ui;

import java.awt.Font;
import javax.swing.text.StyleContext;

/**
 * La police de l'interface, Segoe UI, n'a ni les écritures de l'Inde ni le thaï : un texte qui en
 * contient s'afficherait en petits carrés. Windows a les polices qu'il faut, on les prend pour lui.
 */
final class Glyphs {
  private Glyphs() {}

  /** {@code base}, ou la police de Windows qui sait écrire ce texte, au même style et corps. */
  static Font fit(Font base, String text) {
    String family = family(text);
    if (family == null) return base;
    // Une police composée : ce qu'elle n'a pas (chinois, arabe…) vient encore d'ailleurs.
    return StyleContext.getDefaultStyleContext()
        .getFont(family, base.getStyle(), base.getSize())
        .deriveFont(base.getSize2D());
  }

  /** La police qu'il faut à ce texte, ou null si celle de l'interface suffit. */
  static String family(String text) {
    if (text == null) return null;
    return text.codePoints()
        .mapToObj(Character.UnicodeScript::of)
        .map(
            script ->
                switch (script) {
                  case DEVANAGARI,
                      BENGALI,
                      GURMUKHI,
                      GUJARATI,
                      ORIYA,
                      TAMIL,
                      TELUGU,
                      KANNADA,
                      MALAYALAM,
                      SINHALA ->
                      "Nirmala UI";
                  case THAI, LAO -> "Leelawadee UI";
                  default -> "";
                })
        .filter(f -> !f.isEmpty())
        .findFirst()
        .orElse(null);
  }
}

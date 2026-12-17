package com.platines.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Une sortie audio choisie : un périphérique (nom donné par la plateforme), son rôle et un retard.
 */
public record Output(String device, Role role, int delayMs) {
  public enum Role {
    /** Le mix, pour les enceintes. */
    MASTER,
    /** Le bus casque : préécoute et mix selon le réglage « Mix casque ». */
    CUE,
    /** Câble en Y : mix en mono à gauche, casque en mono à droite. */
    SPLIT;

    /** Ce que ce rôle entend : remplit {@code dst} depuis le mix {@code out} et le bus casque. */
    public void route(float[] out, float[] cue, float[] dst, int frames) {
      switch (this) {
        case MASTER -> System.arraycopy(out, 0, dst, 0, frames * 2);
        case CUE -> System.arraycopy(cue, 0, dst, 0, frames * 2);
        case SPLIT -> {
          for (int f = 0; f < frames; f++) {
            dst[2 * f] = (out[2 * f] + out[2 * f + 1]) / 2;
            dst[2 * f + 1] = (cue[2 * f] + cue[2 * f + 1]) / 2;
          }
        }
      }
    }
  }

  /**
   * Ajoute le son d'une platine à ce que joue déjà une sortie. {@code role} est null pour une
   * sortie qui ne joue que les platines qui l'ont choisie.
   */
  public static void addDeck(Role role, float[] deck, float[] dst, int frames) {
    for (int f = 0; f < frames; f++)
      if (role == Role.SPLIT) dst[2 * f] += (deck[2 * f] + deck[2 * f + 1]) / 2;
      else {
        dst[2 * f] += deck[2 * f];
        dst[2 * f + 1] += deck[2 * f + 1];
      }
  }

  /** Lit la liste enregistrée dans les réglages : une ligne {@code ROLE|retard|périphérique}. */
  public static List<Output> parse(String setting) {
    List<Output> out = new ArrayList<>();
    for (String line : setting.split("\n"))
      if (!line.isBlank()) {
        String[] p = line.split("\\|", 3);
        out.add(new Output(p[2], Role.valueOf(p[0]), Integer.parseInt(p[1])));
      }
    return out;
  }

  public static String format(List<Output> outputs) {
    return String.join(
        "\n", outputs.stream().map(o -> o.role.name() + "|" + o.delayMs + "|" + o.device).toList());
  }
}

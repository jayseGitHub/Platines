package com.platines.core;

/** Ce que l'application retrouve d'un lancement à l'autre : volumes, fondu, sortie des platines. */
public final class Levels {
  private Levels() {}

  public static void restore(Store store, Mixer mixer, Session session) {
    for (Side s : Side.values()) {
      mixer.deck(s).setRoute(store.setting(route(s), ""));
      mixer.deck(s).setVolume(number(store, "volume." + s.name(), 1));
    }
    mixer.setHeadMix(number(store, "headMix", 0));
    mixer.setMaster(number(store, "master", 0.8));
    mixer.setHeadphones(number(store, "headphones", 0.8));
    session.setFadeSeconds(number(store, "fade", 8));
  }

  public static void save(Store store, Mixer mixer, Session session) {
    store.setSetting("fade", Double.toString(session.fadeSeconds()));
    store.setSetting("master", Double.toString(mixer.master()));
    store.setSetting("headphones", Double.toString(mixer.headphones()));
    store.setSetting("headMix", Double.toString(mixer.headMix()));
    for (Side s : Side.values())
      store.setSetting("volume." + s.name(), Double.toString(mixer.deck(s).volume()));
  }

  /** Périphérique choisi pour une platine ; "" pour la sortie principale. */
  public static void saveRoute(Store store, Side side, String device) {
    store.setSetting(route(side), device);
  }

  private static String route(Side side) {
    return "output." + side.name();
  }

  private static double number(Store store, String key, double fallback) {
    return Double.parseDouble(store.setting(key, Double.toString(fallback)));
  }
}

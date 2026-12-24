package com.platines.android;

import android.app.Application;

public final class PlatinesApp extends Application {
  private Player player;

  /** Créé au premier écran : la base et la sortie son n'existent qu'à partir de là. */
  public Player player() {
    if (player == null) {
      player = new Player(this);
      player.scan();
    }
    return player;
  }

  @Override
  public void onCreate() {
    super.onCreate();
    Texts.load(this);
  }
}

package com.platines.desktop;

import java.io.IOException;

/** Une erreur à montrer à la personne : une clé de texte, que l'interface écrit dans sa langue. */
public final class UserException extends IOException {
  private final String key;
  private final String argument;

  public UserException(String key, Object argument) {
    super(key + " : " + argument);
    this.key = key;
    this.argument = String.valueOf(argument);
  }

  public String key() {
    return key;
  }

  public String argument() {
    return argument;
  }
}

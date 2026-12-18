package com.platines.core;

import java.util.List;

/**
 * Évolutions du schéma. {@code schema.sql} reste la version 0 : tout changement s'ajoute à la fin
 * de cette liste, et une base neuve les applique aussi. Ne pas recopier une colonne d'ici dans
 * {@code schema.sql}, la migration échouerait. Une base retient dans {@code PRAGMA user_version}
 * combien elle en a appliquées.
 */
public final class Schema {
  public static final List<String> MIGRATIONS =
      List.of(
          "ALTER TABLE tracks ADD COLUMN thumbs INTEGER NOT NULL DEFAULT 0",
          "CREATE TABLE lyrics (track_id INTEGER PRIMARY KEY REFERENCES tracks(id),"
              + " failed INTEGER NOT NULL, body TEXT NOT NULL)");

  private Schema() {}
}

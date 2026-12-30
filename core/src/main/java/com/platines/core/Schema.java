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
              + " failed INTEGER NOT NULL, body TEXT NOT NULL)",
          "ALTER TABLE lyrics ADD COLUMN edited INTEGER NOT NULL DEFAULT 0",
          "ALTER TABLE lyrics ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0",
          "CREATE TABLE records (track_id INTEGER NOT NULL REFERENCES tracks(id),"
              + " level INTEGER NOT NULL, points INTEGER NOT NULL, combo INTEGER NOT NULL,"
              + " day TEXT NOT NULL, PRIMARY KEY (track_id, level))",
          // Les notes du jeu ; bpm est celui qu'on connaissait au moment du calcul.
          "CREATE TABLE maps (track_id INTEGER PRIMARY KEY REFERENCES tracks(id),"
              + " bpm REAL NOT NULL, body BLOB NOT NULL)",
          // Les pistes séparées (PC) : le fichier est à côté de la base, ici on dit s'il vaut.
          "CREATE TABLE stems (track_id INTEGER PRIMARY KEY REFERENCES tracks(id),"
              + " failed INTEGER NOT NULL)");

  private Schema() {}
}

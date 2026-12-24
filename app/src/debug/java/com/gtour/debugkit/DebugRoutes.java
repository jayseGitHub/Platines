package com.gtour.debugkit;

import android.app.Activity;
import org.json.JSONObject;

/**
 * Routes propres à une application, en plus des routes communes de {@link DebugKit}. La classe est
 * nommée dans le manifeste debug ({@code debugkit.routes}) et doit avoir un constructeur sans
 * argument.
 */
public interface DebugRoutes {

  /**
   * Appelée sur le fil du serveur : passer par {@link DebugKit#onUi} pour toucher aux vues.
   *
   * @param activity l'écran courant, {@code null} si aucun n'est ouvert
   * @param path chemin avec ses paramètres éventuels ({@code /history?since=3})
   * @param in corps JSON, vide si la requête n'en a pas
   * @return la réponse, ou {@code null} si la route n'est pas connue ici
   */
  MiniHttp.Response handle(Activity activity, String method, String path, JSONObject in)
      throws Exception;
}

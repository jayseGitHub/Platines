package com.platines.desktop.ui;

import com.platines.core.Progress;
import com.platines.desktop.UserException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import javax.swing.JComponent;
import javax.swing.UIManager;

/** Tous les textes de l'interface, dans les langues de l'Union européenne ({@code i18n/*}). */
public final class Texts {
  /**
   * Les langues proposées, dans l'ordre du menu (celui des institutions européennes), chacune sous
   * son propre nom. Écrit ici : le Java embarqué dans l'exe n'a pas ces noms.
   */
  private static final Map<String, String> NAMES = new LinkedHashMap<>();

  static {
    String[] pairs = {
      "bg", "Български", "es", "Español", "cs", "Čeština", "da", "Dansk", "de", "Deutsch",
      "et", "Eesti", "el", "Ελληνικά", "en", "English", "fr", "Français", "ga", "Gaeilge",
      "hr", "Hrvatski", "it", "Italiano", "lv", "Latviešu", "lt", "Lietuvių", "hu", "Magyar",
      "mt", "Malti", "nl", "Nederlands", "pl", "Polski", "pt", "Português", "ro", "Română",
      "sk", "Slovenčina", "sl", "Slovenščina", "fi", "Suomi", "sv", "Svenska"
    };
    for (int i = 0; i < pairs.length; i += 2) NAMES.put(pairs[i], pairs[i + 1]);
  }

  public static final List<String> LANGUAGES = List.copyOf(NAMES.keySet());

  private static String language;
  private static ResourceBundle bundle;

  static {
    use(systemLanguage());
  }

  private Texts() {}

  /** Celle du système si elle est proposée, sinon l'anglais. */
  public static String systemLanguage() {
    String system = Locale.getDefault().getLanguage();
    return LANGUAGES.contains(system) ? system : "en";
  }

  /** Le nom d'une langue, écrit dans cette langue. */
  static String name(String code) {
    return NAMES.get(code);
  }

  public static String language() {
    return language;
  }

  public static void use(String wanted) {
    language = LANGUAGES.contains(wanted) ? wanted : "en";
    Locale locale = Locale.forLanguageTag(language);
    bundle = bundle(locale);
    // Les boutons des fenêtres de Swing (Annuler, Ouvrir…) : OpenJDK ne les a pas en français.
    JComponent.setDefaultLocale(locale);
    for (String key : bundle.keySet())
      if (key.startsWith("swing.")) UIManager.put(key.substring(6), bundle.getString(key));
  }

  static ResourceBundle bundle(Locale locale) {
    // Sans repli : sinon une clé absente en anglais s'afficherait dans la langue du système.
    return ResourceBundle.getBundle(
        "i18n.messages",
        locale,
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
  }

  static String t(String key, Object... args) {
    String text = bundle.getString(key);
    return args.length == 0 ? text : String.format(text, args);
  }

  /** Infobulle d'un bouton : le titre en gras, puis l'explication. */
  static String tip(String id, Object... infoArgs) {
    return html(title(id), t("tip." + id + ".info", infoArgs));
  }

  /** Comme {@link #tip}, avec une autre explication (un bouton grisé dit pourquoi). */
  static String tipInfo(String id, String info) {
    return html(title(id), info);
  }

  /** Ajoute au bas d'une infobulle la touche qui fait la même chose. */
  static String keyed(String tip, String key) {
    if (key.isEmpty()) return tip;
    return tip.replace(
        "</html>",
        "<br><span style='color:#9a9a9a'>" + esc(t("tip.shortcut", key)) + "</span></html>");
  }

  static String title(String id) {
    return t("tip." + id + ".title");
  }

  private static String html(String title, String info) {
    // Une explication longue passe à la ligne ; une courte reste sur une ligne.
    String body =
        info.length() > 46 ? "<div style='width:220px'>" + esc(info) + "</div>" : esc(info);
    return "<html><b>" + esc(title) + "</b><br>" + body + "</html>";
  }

  private static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  public static String describe(Progress progress) {
    return switch (progress) {
      case Progress.Scanning p -> t("progress.scanning", p.done(), p.total());
      case Progress.Scanned p -> t("progress.scanned", p.files(), p.changed());
      case Progress.Imported p -> t("progress.imported", p.tracks());
      case Progress.Analysing p -> t("progress.analysing", p.current(), p.total(), p.title());
      case Progress.AnalysisStopped p -> t("progress.analysisStopped", p.done(), p.total());
      case Progress.AnalysisDone p -> t("progress.analysisDone", p.done());
      case Progress.Transcribing p ->
          p.hoursLeft() < 0
              ? t("progress.lyrics", p.current(), p.total(), p.title())
              : t(
                  "progress.lyricsLeft",
                  p.current(),
                  p.total(),
                  p.title(),
                  (int) Math.ceil(p.hoursLeft()));
      case Progress.LyricsStopped p -> t("progress.lyricsStopped", p.done(), p.total());
      case Progress.Tagging p -> t("progress.tagging", p.current(), p.total(), p.title());
      case Progress.Tagged p ->
          t("progress.tagged", p.written(), p.unchanged(), p.skipped(), p.failed());
      case Progress.LyricsDone p -> t("progress.lyricsDone", p.done());
      case Progress.Separating p ->
          p.hoursLeft() < 0
              ? t("progress.stems", p.current(), p.total(), p.title(), (int) (p.fraction() * 100))
              : t(
                  "progress.stemsLeft",
                  p.current(),
                  p.total(),
                  p.title(),
                  (int) (p.fraction() * 100),
                  (int) Math.ceil(p.hoursLeft()));
      case Progress.SeparationStopped p -> t("progress.stemsStopped", p.done(), p.total());
      case Progress.SeparationDone p -> t("progress.stemsDone", p.done(), p.failed());
      case Progress.Failed p -> t("progress.failed", describe(p.error()));
    };
  }

  private static String describe(Exception error) {
    if (error instanceof UserException e) return t(e.key(), e.argument());
    return error.getMessage() == null ? error.toString() : error.getMessage();
  }
}

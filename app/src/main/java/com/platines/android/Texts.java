package com.platines.android;

import android.content.Context;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

/** Les textes du PC ({@code i18n/messages_*}), dans la langue du téléphone ou en anglais. */
public final class Texts {
  private static ResourceBundle bundle;

  private Texts() {}

  static void load(Context context) {
    String system = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
    ResourceBundle found = open(system);
    bundle = found != null ? found : open("en");
  }

  private static ResourceBundle open(String language) {
    try (InputStream in =
        Texts.class.getResourceAsStream("/i18n/messages_" + language + ".properties")) {
      if (in == null) return null;
      try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
        return new PropertyResourceBundle(reader);
      }
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String t(String key, Object... args) {
    String text = bundle.getString(key);
    return args.length == 0 ? text : String.format(text, args);
  }
}

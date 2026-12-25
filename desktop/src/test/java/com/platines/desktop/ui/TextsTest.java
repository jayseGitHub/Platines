package com.platines.desktop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class TextsTest {
  private final ResourceBundle en = Texts.bundle(Locale.ENGLISH);

  @Test
  public void everyLanguageHasTheSameKeys() {
    for (String code : Texts.LANGUAGES)
      assertEquals(new TreeSet<>(en.keySet()), new TreeSet<>(bundle(code).keySet()), code);
  }

  @Test
  public void everyLanguageExpectsTheSameArguments() {
    for (String code : Texts.LANGUAGES) {
      ResourceBundle other = bundle(code);
      for (String key : en.keySet()) {
        String text = other.getString(key);
        assertEquals(placeholders(en.getString(key)), placeholders(text), code + " " + key);
        assertFalse(text.isBlank() || text.indexOf('�') >= 0, code + " " + key);
      }
    }
  }

  private static ResourceBundle bundle(String code) {
    return Texts.bundle(Locale.forLanguageTag(code));
  }

  /** Tout ce que {@code String.format} lirait : un « % » mal écrit doit sauter aux yeux. */
  private static List<String> placeholders(String text) {
    List<String> out = new ArrayList<>();
    Matcher m = Pattern.compile("%(%|[sd]|.?)").matcher(text);
    while (m.find()) out.add(m.group());
    return out;
  }
}

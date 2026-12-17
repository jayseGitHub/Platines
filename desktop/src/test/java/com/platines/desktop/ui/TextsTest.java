package com.platines.desktop.ui;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public class TextsTest {
  private final ResourceBundle fr = Texts.bundle(Locale.FRENCH), en = Texts.bundle(Locale.ENGLISH);

  @Test
  public void bothLanguagesHaveTheSameKeys() {
    assertEquals(new TreeSet<>(fr.keySet()), new TreeSet<>(en.keySet()));
  }

  @Test
  public void bothLanguagesExpectTheSameArguments() {
    for (String key : fr.keySet())
      assertEquals(key, placeholders(fr.getString(key)), placeholders(en.getString(key)));
  }

  private static List<String> placeholders(String text) {
    List<String> out = new ArrayList<>();
    Matcher m = Pattern.compile("%[sd]").matcher(text);
    while (m.find()) out.add(m.group());
    return out;
  }
}

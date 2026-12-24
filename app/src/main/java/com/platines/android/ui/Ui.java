package com.platines.android.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;

/** Les couleurs et les briques de tous les écrans. */
final class Ui {
  static final int BACKGROUND = 0xff1e1f22,
      CARD = 0xff2b2d31,
      BUTTON = 0xff3a3d43,
      TEXT = 0xffe8eaf6,
      DIM = 0xff9a9ea8,
      ACCENT = 0xff3d7dff,
      LEFT = 0xffe0569a,
      RIGHT = 0xff3d7dff;

  private Ui() {}

  static int dp(Context c, float value) {
    return Math.round(value * c.getResources().getDisplayMetrics().density);
  }

  static RippleDrawable background(Context c, int color, float radius) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(dp(c, radius));
    return new RippleDrawable(ColorStateList.valueOf(0x40ffffff), shape, null);
  }

  static TextView label(Context c, float sp, int color) {
    TextView v = new TextView(c);
    v.setTextSize(sp);
    v.setTextColor(color);
    v.setSingleLine();
    v.setEllipsize(android.text.TextUtils.TruncateAt.END);
    return v;
  }

  static Button button(Context c, String text) {
    Button b = new Button(c);
    b.setText(text);
    b.setTextColor(TEXT);
    b.setTextSize(14);
    b.setAllCaps(false);
    b.setStateListAnimator(null);
    b.setBackground(background(c, BUTTON, 10));
    b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
    b.setMinWidth(dp(c, 48));
    b.setMinimumWidth(dp(c, 48));
    b.setGravity(Gravity.CENTER);
    return b;
  }

  /** Un bouton-picto ; sa description est le titre de l'infobulle du PC. */
  static ImageButton icon(Context c, Icon.Kind kind, String description) {
    ImageButton b = new ImageButton(c);
    b.setImageDrawable(new Icon(kind, TEXT));
    b.setBackground(background(c, BUTTON, 10));
    b.setContentDescription(description);
    b.setTooltipText(description);
    b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
    b.setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11));
    return b;
  }

  static String clock(double seconds) {
    int s = (int) Math.max(0, seconds);
    return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
  }
}

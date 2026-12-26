package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;

/** Android 17 dynamic colors shared by the screenshot and clipboard shelves. */
class ShelfPalette {
  final Context context;
  private android.content.res.Resources resources;

  android.content.res.Resources resources() {
    if (resources == null) resources = ShelfIcon.resources(context);
    return resources;
  }
  final int surface, accent, foreground;

  ShelfPalette(Context context) {
    this.context = context;
    boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    surface = context.getColor(dark ? android.R.color.system_surface_bright_dark : android.R.color.system_surface_bright_light);
    accent = context.getColor(dark ? android.R.color.system_secondary_dark : android.R.color.system_secondary_light);
    foreground = context.getColor(dark ? android.R.color.system_on_secondary_dark : android.R.color.system_on_secondary_light);
  }

  int dp(int size) { return Math.round(size * context.getResources().getDisplayMetrics().density); }

  GradientDrawable round(int color, int radius) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(dp(radius));
    return shape;
  }
}

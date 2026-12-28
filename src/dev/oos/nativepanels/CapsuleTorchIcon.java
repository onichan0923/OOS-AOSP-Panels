package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;

/** The two SystemUI FlashlightTile endpoints, cached independently of the plugin's views. */
final class CapsuleTorchIcon {
  private Configuration configuration;
  private Drawable on, off;
  private int tint;

  Drawable get(Context host, boolean active, boolean dark) {
    Configuration current = host.getResources().getConfiguration();
    if (configuration == null || !configuration.equals(current)) {
      configuration = new Configuration(current);
      on = load(host, "qs_flashlight_icon_on");
      off = load(host, "qs_flashlight_icon_off");
      tint = 0;
    }
    int color = host.getColor(LockscreenCapsuleColors.foreground(dark));
    if (tint != color) {
      if (on != null) on.setTint(color);
      if (off != null) off.setTint(color);
      tint = color;
    }
    return active ? on : off;
  }

  private static Drawable load(Context host, String name) {
    try {
      Resources res = host.getResources();
      int id = res.getIdentifier(name, "drawable", Protocol.TARGET);
      if (id == 0) id = res.getIdentifier("vd_flashlight", "drawable", Protocol.TARGET);
      if (id == 0) {
        res = ShelfIcon.resources(host);
        id = res.getIdentifier("ic_flashlight", "drawable", BuildConfig.APPLICATION_ID);
      }
      if (id == 0) return null;
      Drawable icon = res.getDrawable(id, null).mutate();
      // Both animations start from the same base vector. Settle at the
      // requested endpoint once, without replaying the tile on each draw.
      if (icon instanceof AnimatedVectorDrawable vector) {
        vector.start();
        vector.stop();
      }
      return icon;
    } catch (RuntimeException unavailable) { return null; }
  }
}

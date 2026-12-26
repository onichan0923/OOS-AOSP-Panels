package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;

/** Style the screenshot app's transient overlay in place. Never request or copy its image. */
final class ScreenshotPreview {
  static final String PACKAGE = "com.oplus.screenshot";

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> manager = Class.forName("android.view.WindowManagerImpl", false, loader);
    Method add = manager.getDeclaredMethod("addView", View.class, ViewGroup.LayoutParams.class);
    module.hook(add).setId("native-panels:screenshot-shelf")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (chain.getArg(0) instanceof ViewGroup root
              && chain.getArg(1) instanceof WindowManager.LayoutParams window
              && window.type >= WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW
              && PACKAGE.equals(root.getContext().getPackageName()) && enabled(root.getContext())) {
            // OOS can bind the floating preview just after adding its window.
            root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
              @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                  int ol, int ot, int or, int ob) {
                root.removeOnLayoutChangeListener(this);
                try { apply(root); }
                catch (RuntimeException | LinkageError ignored) { /* Leave unsupported previews to OOS. */ }
              }
            });
          }
          return result;
        });
  }

  private static boolean enabled(Context context) {
    try {
      Bundle setting = context.getContentResolver().call(CombinedQsSettings.SCREENSHOT_URI,
          CombinedQsSettings.SCREENSHOT, null, null);
      return setting != null && setting.getBoolean(CombinedQsSettings.SCREENSHOT);
    } catch (RuntimeException unavailable) { return false; }
  }

  private static String name(View view) {
    String id = "";
    if (view.getId() > 0) {
      try { id = view.getResources().getResourceEntryName(view.getId()); }
      catch (Resources.NotFoundException generated) { /* Use the host's view class. */ }
    }
    return (id + "_" + view.getClass().getSimpleName()).toLowerCase(Locale.ROOT).replace("_", "");
  }

  private static final class Parts {
    ImageView image;
    final ArrayList<View> actions = new ArrayList<>();

    void collect(View v, int depth) {
      if (depth > 12) return;
      String key = name(v);
      if (key.contains("toolbar") || key.contains("editorroot") || key.contains("settings")) return;
      if (v instanceof ImageView thumbnail && (key.contains("preview") || key.contains("thumbnail")
          || key.contains("minipic") || key.contains("shotimage") || key.contains("smallimage"))) {
        if (image == null || thumbnail.getWidth() > image.getWidth()) image = thumbnail;
      } else if ((v instanceof TextView || v instanceof ImageView || v.isClickable())
          && (key.contains("share") || key.contains("longshot") || key.contains("scrollshot")
          || key.contains("longscreen") || key.contains("scrollcapture") || key.contains("edit"))) {
        actions.add(v);
        return;
      }
      if (v instanceof ViewGroup parent)
        for (int i = 0; i < parent.getChildCount(); i++) collect(parent.getChildAt(i), depth + 1);
    }
  }

  static boolean apply(ViewGroup root) {
    Parts parts = new Parts();
    parts.collect(root, 0);
    ImageView image = parts.image;
    if (image == null || parts.actions.isEmpty() || parts.actions.size() > 5) return false;
    ShelfPalette p = new ShelfPalette(root.getContext());
    // Do not change the full screen editor or the scrolling capture canvas.
    if (image.getWidth() < p.dp(40) || image.getWidth() > p.dp(192) || image.getHeight() < p.dp(32)
        || image.getHeight() > p.dp(360)) return false;
    int edge = p.dp(4), pad = p.dp(8);
    image.setBackground(p.round(p.surface, 16));
    image.setPadding(edge, edge, edge, edge);
    image.setClipToOutline(true);
    image.setElevation(p.dp(7));
    if (parts.actions.get(0).getParent() instanceof LinearLayout rail
        && rail.getChildCount() == parts.actions.size()
        && parts.actions.stream().allMatch(action -> action.getParent() == rail)) {
      int available = root.getWidth();
      if (rail.getParent() instanceof View parent) available = Math.min(available, parent.getWidth());
      int needed = pad;
      for (View action : parts.actions) needed += Math.max(p.dp(48), action.getWidth()) + pad;
      if (needed <= available) {
        rail.setOrientation(LinearLayout.HORIZONTAL);
        rail.setGravity(Gravity.CENTER);
        rail.setBackground(p.round(p.surface, 32));
        rail.setPadding(pad, pad, pad, pad);
      }
    }
    for (View action : parts.actions) {
      action.setBackground(new RippleDrawable(ColorStateList.valueOf((p.foreground & 0xffffff) | 0x33000000),
          p.round(p.accent, 32), null));
      if (action instanceof TextView label) {
        label.setGravity(Gravity.CENTER);
        label.setTextColor(p.foreground);
        label.setCompoundDrawableTintList(ColorStateList.valueOf(p.foreground));
      } else if (action instanceof ImageView icon) {
        icon.setImageTintList(ColorStateList.valueOf(p.foreground));
      }
    }
    return true;
  }
}

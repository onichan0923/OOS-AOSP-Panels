package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.view.Display;
import android.view.View;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** The small OOS notification between the two lock screen shortcuts. */
final class LockscreenCapsuleColors {
  private static final String CAPSULE = "com.oplus.systemui.notification.lockscreen.capsule.";
  volatile boolean ready;
  private int lastForeground;
  private Paint fill, tint;
  private volatile int draws;

  // Same Android dynamic palette roles as COE's inactive lock screen shortcuts.
  static int background(boolean dark) {
    return dark ? android.R.color.system_neutral2_800 : android.R.color.system_neutral2_50;
  }

  static int foreground(boolean dark) {
    return dark ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_800;
  }

  static boolean compact(int width, int height, float density, int displayState) {
    return displayState == Display.STATE_ON && width > height && height > 0 && height <= 96 * density;
  }

  private boolean palette(Context app) {
    if (app == null) return false;
    boolean dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    int bg = app.getColor(background(dark)), fg = app.getColor(foreground(dark));
    if (bg == fg) return false;
    if (fill == null) {
      fill = new Paint(Paint.ANTI_ALIAS_FLAG);
      tint = new Paint();
    }
    fill.setColor(bg);
    if (fg != lastForeground) {
      tint.setColorFilter(new PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN));
      lastForeground = fg;
    }
    return true;
  }

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> item = runtime.type(CAPSULE + "CapsuleItemView");
    Field bg = Reflect.field(item, "bgView");
    Field front = Reflect.field(item, "flForegroundBlurView");
    Field provider = Reflect.field(item, "pathProvider");
    Method path = provider.getType().getMethod("getClipPath");
    Method bounds = provider.getType().getMethod("getClipRect");
    Method draw = item.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
    if (path.getReturnType() != Path.class || bounds.getReturnType() != Rect.class || draw.getReturnType() != boolean.class
        || !bg.getType().getName().equals(CAPSULE + "CapsuleBackgroundView")) return;
    runtime.module.hook(draw).setId("native-panels:lock-capsule-colors")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          View view = (View)c.getThisObject(), child = (View)c.getArg(1);
          boolean background = child == bg.get(view);
          if ((!background && child != front.get(view)) || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS))
            return c.proceed();
          Display display = view.getDisplay();
          Object shapeProvider = provider.get(view);
          Rect rect = shapeProvider == null ? null : (Rect)bounds.invoke(shapeProvider);
          if (display == null || rect == null || !compact(rect.width(), rect.height(),
              view.getResources().getDisplayMetrics().density, display.getState())) return c.proceed();
          View backdrop = (View)bg.get(view);
          if (backdrop == null || backdrop.getVisibility() != View.VISIBLE
              || !backdrop.getMatrix().isIdentity() || backdrop.getAlpha() != 1f) return c.proceed();
          Path shape = (Path)path.invoke(shapeProvider);
          if (shape == null || shape.isEmpty() || !palette(view.getContext().getApplicationContext()))
            return c.proceed();
          Canvas canvas = (Canvas)c.getArg(0);
          if (background) {
            // The path is in CapsuleItemView coordinates and follows its live roundness.
            canvas.drawPath(shape, fill);
            draws++;
            return false;
          }
          // Keep the original layout, alpha mask and gestures. No persistent
          // filters on views recycled into notifications or always-on display.
          int save = canvas.saveLayer(rect.left, rect.top, rect.right, rect.bottom, tint);
          try { return c.proceed(); }
          finally { canvas.restoreToCount(save); }
        });
    ready = true;
  }

  String report() { return " capsuleColors=" + ready + " capsuleDraws=" + draws; }
}

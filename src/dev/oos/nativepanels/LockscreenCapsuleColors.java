package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** The small OOS notification between the two lock screen shortcuts. */
final class LockscreenCapsuleColors {
  private static final String CAPSULE = "com.oplus.systemui.notification.lockscreen.capsule.";
  volatile boolean ready;
  private int lastForeground;
  private Paint fill;
  private volatile int draws, ears;

  // Same Android dynamic palette roles as COE's inactive lock screen shortcuts.
  static int background(boolean dark) {
    return dark ? android.R.color.system_neutral2_800 : android.R.color.system_neutral2_50;
  }

  static int foreground(boolean dark) {
    return dark ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_800;
  }

  static boolean compact(int width, int height, float density, int displayState) {
    // The next CapsuleItemView starts as a narrow handle and passes through
    // a circle on its way to full width. It still owns the same background.
    return displayState == Display.STATE_ON && width > 0 && height > 0 && height <= 96 * density;
  }

  private boolean palette(Context app) {
    if (app == null) return false;
    boolean dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    int bg = app.getColor(background(dark)), fg = app.getColor(foreground(dark));
    if (bg == fg) return false;
    if (fill == null) fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    fill.setColor(bg);
    lastForeground = fg;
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
    // Draw inside the actual background view. OOS owns its matrix, alpha
    // and slide animation, including frames where the view is not at rest.
    runtime.module.hook(bg.getType().getDeclaredMethod("onDraw", Canvas.class))
        .setId("native-panels:lock-capsule-background").setExceptionMode(ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          View backdrop = (View)c.getThisObject();
          if (!(backdrop.getParent() instanceof View parent) || !item.isInstance(parent)
              || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS) || bg.get(parent) != backdrop)
            return c.proceed();
          Object shape = provider.get(parent);
          Rect rect = shape == null ? null : (Rect)bounds.invoke(shape);
          if (!active(parent, rect)) return c.proceed();
          Path outline = (Path)path.invoke(shape);
          if (outline == null || outline.isEmpty()) return c.proceed();
          ((Canvas)c.getArg(0)).drawPath(outline, fill);
          draws++;
          return null;
        });
    runtime.module.hook(draw).setId("native-panels:lock-capsule-colors")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          View view = (View)c.getThisObject(), child = (View)c.getArg(1);
          if (child != front.get(view) || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS)) return c.proceed();
          Object shape = provider.get(view);
          Rect rect = shape == null ? null : (Rect)bounds.invoke(shape);
          View backdrop = (View)bg.get(view);
          if (backdrop == null || backdrop.getVisibility() != View.VISIBLE || !active(view, rect))
            return c.proceed();
          Canvas canvas = (Canvas)c.getArg(0);
          int save = canvas.saveLayer(rect.left, rect.top, rect.right, rect.bottom, null);
          try {
            Object result = c.proceed();
            tintLabels(canvas, child, lastForeground);
            return result;
          } finally { canvas.restoreToCount(save); }
        });
    ready = true;
  }

  private boolean active(View view, Rect rect) {
    Display display = view.getDisplay();
    return display != null && rect != null && compact(rect.width(), rect.height(),
        view.getResources().getDisplayMetrics().density, display.getState())
        && palette(view.getContext().getApplicationContext());
  }

  // Keep the original pixels of album art, avatars and badges. Only the
  // labels and icons already tinted by SystemUI are monochrome. Work on
  // the isolated foreground layer so recycled views keep their own colors.
  static void tintLabels(Canvas canvas, View view, int color) {
    if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) return;
    int save = canvas.save();
    try {
      canvas.translate(view.getLeft(), view.getTop());
      if (!view.getMatrix().isIdentity()) canvas.concat(view.getMatrix());
      if (view instanceof ViewGroup group) {
        canvas.translate(-group.getScrollX(), -group.getScrollY());
        for (int i = 0; i < group.getChildCount(); i++) tintLabels(canvas, group.getChildAt(i), color);
      } else if (view instanceof TextView || (view instanceof ImageView icon
          && icon.getColorFilter() instanceof android.graphics.PorterDuffColorFilter)) {
        if (canvas.clipRect(0, 0, view.getWidth(), view.getHeight()))
          canvas.drawColor(color, PorterDuff.Mode.SRC_IN);
      }
    } finally { canvas.restoreToCount(save); }
  }

  void installHandles(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> ear = runtime.type(CAPSULE + "CapsuleEarView");
    Field path = Reflect.field(ear, "earPath");
    if (path.getType() != Path.class) return;
    Field data = Reflect.optionalField(ear, "vectorPathData");
    Method transform;
    try { transform = ear.getDeclaredMethod("updatePathTransform", String.class); }
    catch (NoSuchMethodException unavailable) { transform = null; }
    Method preparePath = transform;
    runtime.module.hook(ear.getDeclaredMethod("onDraw", Canvas.class))
        .setId("native-panels:lock-capsule-handles").setExceptionMode(ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          View handle = (View)c.getThisObject();
          if (!ready || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS)) return c.proceed();
          Display display = handle.getDisplay();
          if (display == null || display.getState() != Display.STATE_ON) return c.proceed();
          Path shape = (Path)path.get(handle);
          // As in CapsuleEarView.onDraw, let OOS build its path on first use.
          if (shape == null && preparePath != null && data != null && data.get(handle) instanceof String vector) {
            preparePath.invoke(handle, vector);
            shape = (Path)path.get(handle);
          }
          if (shape == null || shape.isEmpty() || !palette(handle.getContext().getApplicationContext()))
            return c.proceed();
          ((Canvas)c.getArg(0)).drawPath(shape, fill);
          ears++;
          return null;
        });
  }

  String report() { return " capsuleColors=" + ready + " capsuleDraws=" + draws + " handles=" + ears; }
}

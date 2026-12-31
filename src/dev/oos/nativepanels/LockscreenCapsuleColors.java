package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** The small OOS notification between the two lock screen shortcuts. */
final class LockscreenCapsuleColors {
  private static final String CAPSULE = "com.oplus.systemui.notification.lockscreen.capsule.";
  volatile boolean ready;
  private int lastBackground, lastForeground;
  private Paint backgroundTint;
  private LockscreenCapsuleAction actions;
  private final WeakHashMap<View, Boolean> layers = new WeakHashMap<>();
  private final WeakHashMap<View, WakeTint> aodContainers = new WeakHashMap<>();
  private boolean sleeping;
  private boolean night;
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

  private boolean palette(Context app, int amount) {
    if (app == null || amount == 0) return false;
    boolean dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    int bg = app.getColor(background(dark)), fg = app.getColor(foreground(dark));
    if (bg == fg) return false;
    bg = (bg & 0xffffff) | (amount << 24);
    if (backgroundTint == null || lastBackground != bg) {
      backgroundTint = tintPaint(bg);
      lastBackground = bg;
    }
    lastForeground = (fg & 0xffffff) | (amount << 24);
    night = dark;
    return true;
  }

  static Paint tintPaint(int color) {
    Paint tint = new Paint();
    // SRC_ATOP interpolates the RGB while preserving OOS's coverage, even
    // on the translucent rim of the handle. At full tint this equals SRC_IN.
    tint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP));
    return tint;
  }

  // Let OOS draw the shared background, handle and inverse mask. Only recolor
  // the pixels it actually drew, including partially transparent edges.
  static Object drawTinted(XposedInterface.Chain chain, Paint tint) throws Throwable {
    Canvas canvas = (Canvas)chain.getArg(0);
    int save = canvas.saveLayer(null, tint);
    try {
      return chain.proceed();
    } finally { canvas.restoreToCount(save); }
  }

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> item = runtime.type(CAPSULE + "CapsuleItemView");
    Field bg = Reflect.field(item, "bgView");
    Field front = Reflect.field(item, "flForegroundBlurView");
    Field provider = Reflect.field(item, "pathProvider");
    Method bounds = provider.getType().getMethod("getClipRect");
    Method draw = item.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
    if (bounds.getReturnType() != Rect.class || draw.getReturnType() != boolean.class
        || !bg.getType().getName().equals(CAPSULE + "CapsuleBackgroundView")) return;
    actions = LockscreenCapsuleAction.create(runtime, item, provider.getType());
    runtime.module.hook(bg.getType().getDeclaredMethod("onDraw", Canvas.class))
        .setId("native-panels:lock-capsule-background").setExceptionMode(ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          View backdrop = (View)c.getThisObject();
          if (!(backdrop.getParent() instanceof View parent) || !item.isInstance(parent)
              || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS) || bg.get(parent) != backdrop)
            return c.proceed();
          Object shape = provider.get(parent);
          Rect rect = shape == null ? null : (Rect)bounds.invoke(shape);
          if (!active(parent, backdrop, rect)) return c.proceed();
          Object result = drawTinted(c, backgroundTint);
          draws++;
          return result;
        });
    runtime.module.hook(draw).setId("native-panels:lock-capsule-colors")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          View view = (View)c.getThisObject(), child = (View)c.getArg(1);
          if (child != front.get(view) || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS)) return c.proceed();
          Object shape = provider.get(view);
          Rect rect = shape == null ? null : (Rect)bounds.invoke(shape);
          View backdrop = (View)bg.get(view);
          if (backdrop == null || backdrop.getVisibility() != View.VISIBLE || !active(view, view, rect))
            return c.proceed();
          Canvas canvas = (Canvas)c.getArg(0);
          int save = canvas.saveLayer(null, null);
          try {
            Object result = c.proceed();
            tintLabels(canvas, child, lastForeground);
            if (actions != null) actions.draw(canvas, view, shape, rect.height(), night, Color.alpha(lastForeground));
            return result;
          } finally { canvas.restoreToCount(save); }
        });
    ready = true;
  }

  private boolean active(View view, View layer, Rect rect) {
    Display display = view.getDisplay();
    int amount = tintAmount(view, layer);
    return amount > 0 && display != null && rect != null && compact(rect.width(), rect.height(),
        view.getResources().getDisplayMetrics().density, display.getState())
        && palette(view.getContext().getApplicationContext(), amount);
  }

  // STATE_ON lasts into the AOD animation. Follow both the start of sleep
  // and OOS's own scrim progress, which may still be reversing after wake.
  void installSleep(PanelRuntime runtime) throws ReflectiveOperationException {
    Method wake = runtime.type("com.android.systemui.keyguard.WakefulnessLifecycle")
        .getDeclaredMethod("setWakefulness", int.class);
    runtime.module.hook(wake).setId("native-panels:lock-capsule-wakefulness")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          wakefulness((int)c.getArg(0));
          return result;
        });
  }

  void installAod(PanelRuntime runtime) throws ReflectiveOperationException {
    Method scrim = runtime.type(CAPSULE + "NotificationCapsuleContainer")
        .getDeclaredMethod("setScrimAlpha", float.class);
    runtime.module.hook(scrim).setId("native-panels:lock-capsule-aod")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          aodProgress((View)c.getThisObject(), (float)c.getArg(0));
          return result;
        });
  }

  // CapsuleAodTransition supplies the ROM's spring position, from 1 in
  // panoramic AOD to 0 on the lock screen. A wake during sleep entry can
  // start partway through the spring, while OOS still owns every pixel.
  private static final class WakeTint {
    float progress;
    float start = 1f;

    int amount() {
      return Math.round(255f * (1f - progress / start));
    }
  }

  int tintAmount(View item, View layer) {
    layers.put(layer, true);
    if (sleeping) return 0;
    WakeTint tint = aodContainers.get(item.getParent());
    return tint == null ? 255 : tint.amount();
  }

  void wakefulness(int state) {
    boolean asleep = state == 3 || state == 0; // GOING_TO_SLEEP or ASLEEP
    if (sleeping == asleep) return;
    sleeping = asleep;
    if (!asleep) {
      for (WakeTint tint : aodContainers.values()) tint.start = tint.progress;
    }
    refresh();
  }

  void aodProgress(View container, float progress) {
    if (!Float.isFinite(progress)) return;
    WakeTint tint = aodContainers.get(container);
    int before = tint == null ? 255 : tint.amount();
    if (progress <= 0f) {
      if (tint == null) return;
      aodContainers.remove(container);
      tint = null;
    } else {
      if (tint == null) {
        tint = new WakeTint();
        aodContainers.put(container, tint);
      }
      tint.progress = Math.min(1f, progress);
      tint.start = Math.max(tint.start, tint.progress);
    }
    if (sleeping || before == (tint == null ? 255 : tint.amount())) return;
    // Redraw the independent RenderNodes without restarting the action
    // corners or waking an unrelated container on another display.
    for (View layer : layers.keySet()) {
      var parent = layer.getParent();
      if (parent == container || (parent != null && parent.getParent() == container)) layer.invalidate();
    }
  }

  // RenderNodes cache the backdrop, item and ears independently. Invalidating
  // just the container can leave the previous tint visible on a static card.
  void refresh() {
    for (View layer : layers.keySet()) {
      if (actions != null) actions.reset(layer);
      layer.invalidate();
    }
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
          canvas.drawColor(color, PorterDuff.Mode.SRC_ATOP);
      }
    } finally { canvas.restoreToCount(save); }
  }

  void installHandles(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> ear = runtime.type(CAPSULE + "CapsuleEarView");
    runtime.module.hook(ear.getDeclaredMethod("onDraw", Canvas.class))
        .setId("native-panels:lock-capsule-handles").setExceptionMode(ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          View handle = (View)c.getThisObject();
          if (!ready || !runtime.enabled(Protocol.LOCK_CAPSULE_COLORS)) return c.proceed();
          Display display = handle.getDisplay();
          int amount = tintAmount(handle, handle);
          if (amount == 0 || display == null || display.getState() != Display.STATE_ON) return c.proceed();
          if (!palette(handle.getContext().getApplicationContext(), amount)) return c.proceed();
          Object result = drawTinted(c, backgroundTint);
          ears++;
          return result;
        });
  }

  String report() {
    return " capsuleColours=" + ready + " capsuleDraws=" + draws + " handles=" + ears
        + " capsuleActions=" + (actions == null ? "unavailable" : actions.report());
  }
}

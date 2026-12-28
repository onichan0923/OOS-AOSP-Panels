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
  private final WeakHashMap<View, Boolean> aodContainers = new WeakHashMap<>();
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

  private boolean palette(Context app) {
    if (app == null) return false;
    boolean dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    int bg = app.getColor(background(dark)), fg = app.getColor(foreground(dark));
    if (bg == fg) return false;
    if (backgroundTint == null || lastBackground != bg) {
      backgroundTint = tintPaint(bg);
      lastBackground = bg;
    }
    lastForeground = fg;
    night = dark;
    return true;
  }

  static Paint tintPaint(int color) {
    Paint tint = new Paint();
    tint.setColorFilter(new PorterDuffColorFilter(color | Color.BLACK, PorterDuff.Mode.SRC_IN));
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
            if (actions != null) actions.draw(canvas, view, shape, rect.height(), night);
            return result;
          } finally { canvas.restoreToCount(save); }
        });
    ready = true;
  }

  private boolean active(View view, View layer, Rect rect) {
    Display display = view.getDisplay();
    return awake(view, layer) && display != null && rect != null && compact(rect.width(), rect.height(),
        view.getResources().getDisplayMetrics().density, display.getState())
        && palette(view.getContext().getApplicationContext());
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

  boolean awake(View item, View layer) {
    layers.put(layer, true);
    return !sleeping && !aodContainers.containsKey(item.getParent());
  }

  void wakefulness(int state) {
    boolean asleep = state == 3 || state == 0; // GOING_TO_SLEEP or ASLEEP
    if (sleeping == asleep) return;
    sleeping = asleep;
    refresh();
  }

  void aodProgress(View container, float progress) {
    boolean inAod = progress > 0f;
    if (inAod == aodContainers.containsKey(container)) return;
    if (inAod) aodContainers.put(container, true);
    else aodContainers.remove(container);
    refresh();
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
          canvas.drawColor(color, PorterDuff.Mode.SRC_IN);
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
          if (!awake(handle, handle) || display == null || display.getState() != Display.STATE_ON) return c.proceed();
          if (!palette(handle.getContext().getApplicationContext())) return c.proceed();
          Object result = drawTinted(c, backgroundTint);
          ears++;
          return result;
        });
  }

  String report() {
    return " capsuleColors=" + ready + " capsuleDraws=" + draws + " handles=" + ears
        + " capsuleActions=" + (actions == null ? "unavailable" : actions.report());
  }
}

package dev.oos.nativepanels;

import android.graphics.Canvas;
import android.view.View;
import android.view.ViewParent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Restrict the normal shade's drawing to the current layout, without changing view state. */
final class NotificationBounds {
  private final Field state, height, pinned, away, launching, launchClip;

  NotificationBounds(Class<?> list) throws NoSuchFieldException {
    state = Reflect.field(list, "mStatusBarState");
    height = Reflect.field(list, "mExpandedHeight");
    pinned = Reflect.field(list, "mInHeadsUpPinnedMode");
    away = Reflect.field(list, "mHeadsUpAnimatingAway");
    launching = Reflect.field(list, "mLaunchingNotification");
    launchClip = Reflect.optionalField(list, "mLaunchingNotificationNeedsToBeClipped");
  }

  boolean ordinary(View list) throws IllegalAccessException {
    return list != null && state.getInt(list) == CombinedQsExpansion.SHADE
        && !pinned.getBoolean(list) && !away.getBoolean(list) && !launching.getBoolean(list)
        && (launchClip == null || !launchClip.getBoolean(list));
  }

  float edge(View list, float progress) throws IllegalAccessException {
    if (!Float.isFinite(progress) || progress >= 1f || !ordinary(list)) return Float.NaN;
    if (progress <= 0f) return 0f;
    float bottom = height.getFloat(list);
    return bottom >= list.getHeight() ? Float.NaN : bottom;
  }

  void installRows(PanelRuntime runtime, NotificationStackScrim surface) throws ReflectiveOperationException {
    String pkg = "com.android.systemui.statusbar.notification.row.";
    Class<?> bg = runtime.type(pkg + "NotificationBackgroundView");
    Class<?> row = runtime.type(pkg + "ExpandableView");
    Field normal = Reflect.field(runtime.type(pkg + "ActivatableNotificationView"), "mBackgroundNormal");
    Field vendor;
    try { vendor = Reflect.optionalField(runtime.type(
        "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow"), "mBackgroundNormal"); }
    catch (ClassNotFoundException missing) { vendor = null; }
    Field custom = vendor;
    Field animating = Reflect.field(bg, "mExpandAnimationRunning");
    Method actual = Reflect.method(row, "getActualHeight");
    Method above = Reflect.method(row, "getClipTopAmount");
    Method below = Reflect.method(row, "getClipBottomAmount");
    runtime.module.hook(Reflect.method(bg, "onDraw", Canvas.class)).setId("native-panels:row-bounds")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          View view = (View)chain.getThisObject();
          View list = surface.portraitStack(runtime);
          if (list == null || !runtime.combinedQs.layout.active() || !ordinary(list)
              || animating.getBoolean(view) || !(view.getParent() instanceof View parent)
              || !row.isInstance(parent)) return chain.proceed();
          Field field = normal.getDeclaringClass().isInstance(parent) ? normal : custom;
          if (field == null || !field.getDeclaringClass().isInstance(parent)
              || field.get(parent) != view) return chain.proceed();
          ViewParent ancestor = parent.getParent();
          while (ancestor instanceof View && ancestor != list) ancestor = ancestor.getParent();
          if (ancestor != list) return chain.proceed();
          float offset = view.getY() - parent.getScrollY();
          float top = Math.max(0, (int)above.invoke(parent)) - offset;
          float bottom = (int)actual.invoke(parent) - Math.max(0, (int)below.invoke(parent)) - offset;
          return draw(chain, view, top, bottom);
        });
  }

  static Object draw(XposedInterface.Chain chain, View view, float top, float bottom) throws Throwable {
    if (!Float.isFinite(bottom) || !Float.isFinite(top) || top <= 0 && bottom >= view.getHeight())
      return chain.proceed();
    if (bottom <= top || bottom <= 0 || top >= view.getHeight()) return null;
    Canvas canvas = (Canvas)chain.getArg(0);
    int save = canvas.save();
    try {
      if (!canvas.clipRect(0f, Math.max(0f, top), view.getWidth(), Math.min(bottom, view.getHeight()))) return null;
      return chain.proceed();
    } finally { canvas.restoreToCount(save); }
  }
}

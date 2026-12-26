package dev.oos.nativepanels;

import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Follow the same OOS lockscreen spring for tapping, dragging and backing out. */
final class LockscreenNotificationCenter {
  private final Field extension, controller, fraction, drag;
  private final Method expand;
  private Method collapsing;
  private float x, y;
  private int slop;
  private boolean tracking;

  LockscreenNotificationCenter(Class<?> list, Class<?> ext, Class<?> center) throws ReflectiveOperationException {
    extension = Reflect.field(list, "mExt");
    controller = Reflect.field(ext, "shadeTransitionControllerEx");
    fraction = Reflect.field(center, "rawFraction");
    drag = Reflect.field(center, "notificationDragAmount");
    expand = center.getMethod("gotoShadeLockState", boolean.class, String.class, float.class);
    try { collapsing = center.getMethod("isAnimatingToCollapse"); }
    catch (NoSuchMethodException older) { /* Fall back to the spring position. */ }
  }

  private Object controller(ViewGroup list) throws IllegalAccessException {
    Object ext = extension.get(list);
    if (!controller.getDeclaringClass().isInstance(ext)) return null;
    Object target = controller.get(ext);
    return fraction.getDeclaringClass().isInstance(target) ? target : null;
  }

  float progress(ViewGroup list) throws IllegalAccessException {
    Object target = controller(list);
    if (target == null) return 0;
    float spring = fraction.getFloat(target);
    float distance = drag.getFloat(target);
    return Math.max(spring, distance / (144f * list.getResources().getDisplayMetrics().density));
  }

  // In SHADE_LOCKED the drag distance is retained until onAnimationEnd.
  // Only rawFraction follows the return spring, including its final zero.
  float returnProgress(ViewGroup list) throws IllegalAccessException {
    Object target = controller(list);
    return target == null ? Float.NaN : Math.max(0f, fraction.getFloat(target));
  }

  boolean collapsing(ViewGroup list) throws ReflectiveOperationException {
    Object target = controller(list);
    return target != null && collapsing != null && Boolean.TRUE.equals(collapsing.invoke(target));
  }

  void open(ViewGroup list) throws ReflectiveOperationException {
    Object target = controller(list);
    if (target != null && progress(list) <= 0) expand.invoke(target, true, "LockscreenOverflow", 0f);
  }

  boolean tracking() { return tracking; }
  void cancel() { tracking = false; }

  boolean tap(ViewGroup list, MotionEvent event, LockscreenOverflow.Pill pill) {
    float px = event.getX(), py = event.getY();
    boolean inside = pill != null && px >= pill.x() && px < pill.x() + pill.width()
        && py >= pill.y() && py < pill.y() + pill.height();
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN -> {
        tracking = inside;
        if (tracking) {
          x = px; y = py;
          slop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        }
      }
      case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
        if (!tracking) return false;
        float dx = px - x, dy = py - y;
        if (pill == null || dx * dx + dy * dy > slop * slop
            || event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
          cancel();
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
          cancel();
          return inside;
        }
      }
      default -> cancel();
    }
    return false;
  }
}

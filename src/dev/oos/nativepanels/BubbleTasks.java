package dev.oos.nativepanels;

import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.PointF;
import android.graphics.Rect;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Resolve the live task again after the source menu and any Shell transitions finish. */
final class BubbleTasks {
  record Request(int id, String app, Rect start, long time) {
    boolean fresh(long now) {
      return id >= 0 && time >= 0 && time <= now && now - time <= AppBubbles.MAX_AGE;
    }
  }

  private final Field organizer, transitions, display, owner;
  private final Method running, idle, type, windowMode, getBubble, select, convert;
  private final Constructor<?> drag;

  BubbleTasks(PanelRuntime runtime, Class<?> controller) throws ReflectiveOperationException {
    Class<?> task = RunningTaskInfo.class;
    organizer = Reflect.field(controller, "mTaskOrganizer");
    transitions = Reflect.field(controller, "mTransitions");
    running = Reflect.method(organizer.getType(), "getRunningTaskInfo", int.class);
    idle = Reflect.method(transitions.getType(), "runOnIdle", Runnable.class);
    owner = Reflect.field(task, "userId");
    display = Reflect.field(task, "displayId");
    type = Reflect.method(task, "getActivityType");
    windowMode = Reflect.method(task, "getWindowingMode");
    getBubble = Reflect.method(controller, "getBubble", task);
    select = Reflect.method(controller, "expandStackAndSelectAppBubble", getBubble.getReturnType());
    Class<?> data = runtime.type("com.android.wm.shell.bubbles.transitions.BubbleTransitions$DragData");
    convert = Reflect.method(controller, "expandStackAndSelectBubble", task, data);
    drag = data.getConstructor(boolean.class, float.class, float.class, PointF.class);
  }

  void whenIdle(Object controller, Runnable action) throws ReflectiveOperationException {
    idle.invoke(transitions.get(controller), action);
  }

  static boolean matches(Request request, RunningTaskInfo info, int mode) {
    return info != null && info.taskId == request.id && info.baseActivity != null && info.topActivity != null
        && info.baseActivity.getPackageName().equals(request.app) && info.topActivity.getPackageName().equals(request.app)
        && !CombinedQsSettings.LAUNCHER_PACKAGE.equals(request.app) && !Protocol.TARGET.equals(request.app)
        && (request.start == null ? mode == 5 : mode == 1);
  }

  boolean open(Object controller, Request request, int user, int width) throws ReflectiveOperationException {
    RunningTaskInfo task = (RunningTaskInfo)running.invoke(organizer.get(controller), request.id);
    if (task == null || owner.getInt(task) != user || display.getInt(task) != 0
        || (int)type.invoke(task) != 1 || !matches(request, task, (int)windowMode.invoke(task))) return false;
    Object bubble = getBubble.invoke(controller, task);
    if (bubble != null) select.invoke(controller, bubble);
    else convert.invoke(controller, task, geometry(controller, task, request.start, width));
    return true;
  }

  // The native API accepts null for sources without reliable transition geometry.
  private Object geometry(Object controller, RunningTaskInfo info, Rect source, int width) {
    try {
      float scale, radius = 0;
      if (source == null) {
        Class<?> utils = controller.getClass().getClassLoader().loadClass("com.oplus.flexibletask.utils.FlexibleUtils");
        source = (Rect)Reflect.method(utils, "getFlexibleTaskScaleBounds", RunningTaskInfo.class).invoke(null, info);
        scale = (float)Reflect.method(utils, "getFlexibleTaskScale", RunningTaskInfo.class).invoke(null, info);
        radius = (float)Reflect.method(utils, "getFlexibleTaskCornerRadius", RunningTaskInfo.class).invoke(null, info);
      } else {
        Object config = Reflect.field(info.getClass(), "configuration").get(info);
        Object window = Reflect.field(config.getClass(), "windowConfiguration").get(config);
        Rect bounds = (Rect)Reflect.method(window.getClass(), "getBounds").invoke(window);
        if (bounds == null || bounds.isEmpty()) return null;
        scale = (float)source.width() / bounds.width();
        if (Math.abs(scale - (float)source.height() / bounds.height()) > .12f) return null;
      }
      if (source == null || source.isEmpty() || source.right <= 0 || source.left >= width || source.bottom <= 0
          || !(scale >= .05f && scale <= 1.5f) || !Float.isFinite(radius)) return null;
      return drag.newInstance(source.centerX() < width / 2, scale, radius, new PointF(source.left, source.top));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
  }
}

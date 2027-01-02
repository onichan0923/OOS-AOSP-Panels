package dev.oos.nativepanels;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.PointF;
import android.graphics.Rect;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Resolve the live task again after the source menu and any Shell transitions finish. */
final class BubbleTasks {
  // menuToken comes only from the in-process OPlus menu, never from the launcher broadcast.
  record Request(int id, String app, Rect start, long time, Object menuToken) {
    Request(int id, String app, Rect start, long time) { this(id, app, start, time, null); }

    boolean fresh(long now) {
      return id >= 0 && time >= 0 && time <= now && now - time <= AppBubbles.MAX_AGE;
    }
  }

  private final Field organizer, transitions, display, owner, helper, token;
  private final Method isBubbleTask, isApp;
  private final BubbleConversion conversion;
  private volatile String detail = "idle";

  String report() { return " task=" + detail + " conversion=" + conversion.report(); }
  private final Method running, idle, type, windowMode, getBubble, select, convert;
  private final Constructor<?> drag;

  BubbleTasks(PanelRuntime runtime, Class<?> controller) throws ReflectiveOperationException {
    Class<?> task = RunningTaskInfo.class;
    organizer = Reflect.field(controller, "mTaskOrganizer");
    transitions = Reflect.field(controller, "mTransitions");
    running = Reflect.method(organizer.getType(), "getRunningTaskInfo", int.class);
    idle = Reflect.method(transitions.getType(), "runOnIdle", Runnable.class);
    token = Reflect.field(task, "token");
    owner = Reflect.field(task, "userId");
    display = Reflect.field(task, "displayId");
    type = Reflect.method(task, "getActivityType");
    windowMode = Reflect.method(task, "getWindowingMode");
    getBubble = Reflect.method(controller, "getBubble", task);
    select = Reflect.method(controller, "expandStackAndSelectAppBubble", getBubble.getReturnType());
    isApp = Reflect.method(getBubble.getReturnType(), "isApp");
    helper = Reflect.field(controller, "mBubbleHelper");
    isBubbleTask = Reflect.method(helper.getType(), "isAppBubbleTask", task);
    Class<?> data = runtime.type("com.android.wm.shell.bubbles.transitions.BubbleTransitions$DragData");
    convert = Reflect.method(controller, "expandStackAndSelectBubble", task, data);
    drag = data.getConstructor(boolean.class, float.class, float.class, PointF.class);
    // Do not make the task conversion entry points available without the snapshot guard.
    conversion = BubbleConversion.install(runtime);
  }

  void whenIdle(Object controller, Runnable action) throws ReflectiveOperationException {
    idle.invoke(transitions.get(controller), action);
  }

  static boolean matches(Request request, RunningTaskInfo info) {
    return info != null && info.taskId == request.id && info.baseActivity != null && info.topActivity != null
        && info.baseActivity.getPackageName().equals(request.app) && info.topActivity.getPackageName().equals(request.app)
        && !CombinedQsSettings.LAUNCHER_PACKAGE.equals(request.app) && !Protocol.TARGET.equals(request.app);
  }

  static boolean acceptsMode(boolean floating, int mode, boolean flexible, boolean bubbleTask) {
    if (bubbleTask) return true;
    if (!floating) return mode == 1;
    // OPlus also hosts freeform tasks in a flexible container. Do not accept
    // ordinary split-screen tasks merely because they use MULTI_WINDOW.
    return mode == 5 || (mode == 1 || mode == 6) && flexible;
  }

  private static boolean flexible(Object controller, RunningTaskInfo task) {
    try {
      Class<?> utils = controller.getClass().getClassLoader().loadClass("com.oplus.flexibletask.utils.FlexibleUtils");
      Method caption = Reflect.optionalMethod(utils, "isFlexibleTaskAndHasCaption", RunningTaskInfo.class);
      if (caption != null && Boolean.TRUE.equals(caption.invoke(null, task))) return true;
      float scale = (float)Reflect.method(utils, "getFlexibleTaskScale", RunningTaskInfo.class).invoke(null, task);
      return scale > 0 && scale < .999f;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return false; }
  }

  private boolean reject(String reason) {
    detail = reason;
    return false;
  }

  boolean open(Object controller, Request request, int user, int width, ActivityManager manager)
      throws ReflectiveOperationException {
    detail = "lookup";
    RunningTaskInfo task = (RunningTaskInfo)running.invoke(organizer.get(controller), request.id);
    // Shell can lack a leaf entry while its organiser is being repopulated after a restart.
    if ((task == null || task.topActivity == null || task.baseActivity == null) && manager != null) {
      for (RunningTaskInfo live : manager.getRunningTasks(100)) {
        if (live.taskId == request.id) { task = live; break; }
      }
    }
    if (task == null) return reject("missing");
    if (owner.getInt(task) != user || display.getInt(task) != 0 || (int)type.invoke(task) != 1)
      return reject("user-display-type");
    if (!matches(request, task)) return reject("component-changed");
    if (request.menuToken != null && !request.menuToken.equals(token.get(task))) return reject("window-changed");
    // An already converted task no longer has the window mode it had at the menu.
    Object existing = getBubble.invoke(controller, task);
    if (existing != null) {
      if (!(boolean)isApp.invoke(existing)) return reject("not-app");
      select.invoke(controller, existing);
      detail = "reused";
      return true;
    }
    int mode = (int)windowMode.invoke(task);
    boolean owned = (boolean)isBubbleTask.invoke(helper.get(controller), task);
    boolean floating = request.start == null;
    // The task organiser may omit OPlus extras. A matching native window token
    // links this exact task to the flexible menu even when its scale is absent.
    boolean flexibleWindow = floating && (request.menuToken != null || mode != 5 && flexible(controller, task));
    if (!acceptsMode(floating, mode, flexibleWindow, owned))
      return reject("window-mode-" + mode);
    detail = (owned ? "restore-" : "convert-") + mode;
    conversion.submit(convert, controller, task, owned ? null : geometry(controller, task, request.start, width),
        floating && !owned);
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

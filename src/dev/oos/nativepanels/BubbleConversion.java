package dev.oos.nativepanels;

import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Rect;
import android.os.IBinder;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.SurfaceControl.Transaction;
import android.view.SurfaceView;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.WeakHashMap;

/**
 * On OOS 17 the menu transition may have a task leash but no snapshot. Shell's
 * startAnimation unconditionally calls show(snapshot), even without drag data.
 * Keep Shell in charge of opening the real TaskView and finishing its transaction.
 */
final class BubbleConversion {
  private static final String TAG = "OOSNativePanels";
  private final Field transition, task, token, bubble, outer, bounds, leash, finish, callback, wct;
  private final Field data, views, progress, animator;
  private final Method start, play, changes, changeTask, mode, changeLeash, snapshot, startBounds;
  private final Method notifyEntry, externalDone, ready, expand, cleanup, isBubbleTask;
  private final Field helper;
  private final Constructor<?> transaction;
  // Shell executor only. The conversion retains the exact TaskInfo supplied by BubbleTasks
  // until startAnimation replaces it. Never intercept unrelated conversions of the same app.
  private final WeakHashMap<RunningTaskInfo, Boolean> requested = new WeakHashMap<>();
  private final WeakHashMap<Object, Boolean> direct = new WeakHashMap<>();
  private volatile String last = "idle";

  String report() { return last; }

  static BubbleConversion install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> type = runtime.type("com.android.wm.shell.bubbles.transitions.BubbleTransitions$ConvertToBubble");
    var guard = new BubbleConversion(type);
    ModuleEntry module = runtime.module;
    for (Method m : runtime.type("com.android.wm.shell.transition.Transitions").getDeclaredMethods())
      if (m.getName().equals("playTransition") || m.getName().equals("dispatchTransition")) module.deoptimize(m);
    module.deoptimize(guard.expand);
    for (Method m : type.getDeclaredMethods())
      if (m.getName().contains("surfaceCreated")) module.deoptimize(m);
    var safe = XposedInterface.ExceptionMode.PROTECTIVE;
    module.hook(guard.play).setId("native-panels:bubble-direct-play").setExceptionMode(safe).intercept(guard::play);
    module.hook(guard.start).setId("native-panels:bubble-snapshot").setExceptionMode(safe).intercept(guard::start);
    return guard;
  }

  BubbleConversion(Class<?> type) throws ReflectiveOperationException {
    start = Reflect.uniqueMethod(type, m -> m.getName().equals("startAnimation")
        && m.getReturnType() == boolean.class && m.getParameterCount() == 5
        && m.getParameterTypes()[0] == IBinder.class && m.getParameterTypes()[2] == Transaction.class
        && m.getParameterTypes()[3] == Transaction.class);
    Class<?> info = start.getParameterTypes()[1];
    Class<?> change = Class.forName(info.getName() + "$Change", false, info.getClassLoader());
    changes = Reflect.method(info, "getChanges");
    changeTask = Reflect.method(change, "getTaskInfo");
    mode = Reflect.method(change, "getMode");
    changeLeash = Reflect.method(change, "getLeash");
    snapshot = Reflect.method(change, "getSnapshot");
    startBounds = Reflect.method(change, "getStartAbsBounds");
    transition = Reflect.field(type, "mTransition");
    task = Reflect.field(type, "mTaskInfo");
    token = Reflect.field(task.getType(), "token");
    bubble = Reflect.field(type, "mBubble");
    outer = Reflect.field(type, "this$0");
    bounds = Reflect.field(type, "mStartBounds");
    leash = Reflect.field(type, "mTaskLeash");
    finish = Reflect.field(type, "mFinishT");
    callback = Reflect.field(type, "mFinishCb");
    wct = Reflect.field(type, "mFinishWct");
    transaction = wct.getType().getConstructor();
    data = Reflect.field(outer.getType(), "mBubbleData");
    views = Reflect.field(outer.getType(), "mTaskViewTransitions");
    helper = Reflect.field(outer.getType(), "mBubbleHelper");
    isBubbleTask = Reflect.method(helper.getType(), "isAppBubbleTask", RunningTaskInfo.class);
    progress = Reflect.field(type, "mTransitionProgress");
    animator = Reflect.field(type, "mExpandedViewAnimator");
    notifyEntry = Reflect.method(data.getType(), "notificationEntryUpdated", bubble.getType(), boolean.class, boolean.class);
    externalDone = Reflect.method(views.getType(), "onExternalDone", IBinder.class);
    ready = Reflect.method(progress.getType(), "setTransitionReady");
    expand = Reflect.method(type, "startExpandAnim");
    cleanup = Reflect.method(type, "cleanup");
    play = Reflect.method(type, "playAnimation", boolean.class);
  }

  Object play(XposedInterface.Chain chain) throws Throwable {
    Object owner = chain.getThisObject();
    Boolean played = direct.get(owner);
    if (played == null) return chain.proceed();
    // A late surfaceCreated can arrive after the synchronous expansion already finished.
    if (played || callback.get(owner) == null) return null;
    direct.put(owner, true);
    try {
      chain.proceed(new Object[]{false});
      last = "direct";
    } catch (Exception | LinkageError failure) {
      abort(owner, failure);
      return null;
    }
    try { reveal(owner); }
    catch (Exception | LinkageError error) { Log.w(TAG, "Bubble content refresh unavailable", error); }
    return null;
  }

  Object start(XposedInterface.Chain chain) throws Throwable {
    Object owner = chain.getThisObject();
    if (transition.get(owner) != chain.getArg(0)) return chain.proceed();
    Boolean floating = requested.remove(task.get(owner));
    if (floating == null) return chain.proceed();
    try {
      if (prepare(owner, chain.getArg(1), (Transaction)chain.getArg(2),
          (Transaction)chain.getArg(3), chain.getArg(4), floating)) return true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
      // Never retry the unsafe stock path on an incomplete change. If Shell has not
      // accepted a finish callback yet, leave the transition to its default handler.
      boolean claimed = callback.get(owner) != null || direct.containsKey(owner);
      abort(owner, error);
      return claimed;
    }
    return chain.proceed();
  }

  void submit(Method convert, Object controller, RunningTaskInfo original, Object drag, boolean floating)
      throws ReflectiveOperationException {
    requested.put(original, floating);
    last = "submitted";
    try { convert.invoke(controller, original, drag); }
    catch (ReflectiveOperationException | RuntimeException failure) {
      requested.remove(original);
      throw failure;
    }
  }

  static boolean matches(int mode, Object expected, Object actual) {
    // The Shell handler considers only CHANGE and TO_FRONT, in list order.
    return (mode == 6 || mode == 3) && expected != null && expected.equals(actual);
  }

  // Shell animates the snapshot and its host, but the actual task can still have
  // the flexible window's transform. Only reset a task owned by the bubble root.
  private boolean resetTask(Object shell, RunningTaskInfo current, SurfaceControl surface,
      Transaction start, Transaction end) throws ReflectiveOperationException {
    if (!(boolean)isBubbleTask.invoke(helper.get(shell), current)) return false;
    start.setScale(surface, 1f, 1f).setCrop(surface, null);
    end.setScale(surface, 1f, 1f).setCrop(surface, null);
    return true;
  }

  private boolean prepare(Object owner, Object info, Transaction start, Transaction end, Object cb, boolean floating)
      throws ReflectiveOperationException {
    Object expected = token.get(task.get(owner));
    for (Object change : (List<?>)changes.invoke(info)) {
      if (!(changeTask.invoke(change) instanceof RunningTaskInfo current)
          || !matches((int)mode.invoke(change), expected, token.get(current))) continue;
      SurfaceControl surface = (SurfaceControl)changeLeash.invoke(change);
      if (surface == null || !surface.isValid()) throw new IllegalStateException("Missing bubble task leash");
      Object shell = outer.get(owner);
      if (snapshot.invoke(change) instanceof SurfaceControl image && image.isValid()) {
        last = "snapshot";
        if (floating) {
          try {
            last = resetTask(shell, current, surface, start, end) ? "snapshot-reset" : "snapshot-unowned";
          } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            last = "snapshot-reset-failed";
            Log.w(TAG, "Could not reset the bubble task surface", unavailable);
          }
        }
        return false;
      }
      Object binder = transition.get(owner);
      ((Rect)bounds.get(owner)).set((Rect)startBounds.invoke(change));
      wct.set(owner, transaction.newInstance());
      task.set(owner, current);
      finish.set(owner, end);
      leash.set(owner, surface);
      callback.set(owner, cb);
      direct.put(owner, false);
      last = "waiting-surface";
      notifyEntry.invoke(data.get(shell), bubble.get(owner), true, false);
      resetTask(shell, current, surface, start, end);
      start.apply();
      externalDone.invoke(views.get(shell), binder);
      transition.set(owner, null);
      ready.invoke(progress.get(owner));
      expand.invoke(owner);
      return true;
    }
    // No matching change. Shell owns its normal setTaskNotFound and cleanup path.
    last = "unmatched";
    return false;
  }

  private void abort(Object owner, Throwable error) {
    last = "failed-" + Reflect.unwrap(error).getClass().getSimpleName();
    Log.w(TAG, "Could not hand the task to its bubble", error);
    direct.put(owner, true);
    try {
      if (callback.get(owner) != null || transition.get(owner) != null) cleanup.invoke(owner);
    } catch (ReflectiveOperationException | RuntimeException failure) {
      Log.w(TAG, "Could not finish bubble transition", failure);
    }
  }

  // prepareConvertedView starts the content at alpha zero. With no animation
  // there is no animator end callback to restore this particular selected view.
  private void reveal(Object owner) throws ReflectiveOperationException {
    Object stack = animator.get(owner), item = bubble.get(owner);
    if (!(stack instanceof View) || !stack.getClass().getName().equals("com.android.wm.shell.bubbles.BubbleStackView"))
      return;
    Class<?> type = stack.getClass();
    if (!Reflect.field(type, "mIsExpanded").getBoolean(stack)
        || Reflect.field(type, "mExpandedBubble").get(stack) != item
        || Reflect.field(type, "mExpandedViewTemporarilyHidden").getBoolean(stack)
        || Reflect.field(type, "mConvertAnimator").get(stack) != null) return;
    Object expanded = Reflect.method(type, "getExpandedView").invoke(stack);
    if (expanded == null || expanded != Reflect.method(item.getClass(), "getExpandedView").invoke(item)) return;
    Class<?> view = expanded.getClass();
    if (!(Reflect.method(view, "getTaskView").invoke(expanded) instanceof SurfaceView host)
        || !host.isAttachedToWindow() || !host.getHolder().getSurface().isValid()) return;
    Object current = Reflect.method(host.getClass(), "getTaskInfo").invoke(host);
    if (current == null || !token.get(task.get(owner)).equals(token.get(current))) return;
    boolean expanding = Reflect.field(type, "mIsExpansionAnimating").getBoolean(stack);
    if (expanding) {
      Reflect.method(type, "cancelAllExpandCollapseSwitchAnimations").invoke(stack);
      ((View)Reflect.field(type, "mExpandedViewContainer").get(stack)).setVisibility(View.VISIBLE);
    }
    Reflect.field(type, "mIsBubbleSwitchAnimating").setBoolean(stack, false);
    Reflect.method(view, "setContentAlpha", float.class).invoke(expanded, 1f);
    Reflect.method(view, "setBackgroundAlpha", float.class).invoke(expanded, 1f);
    Reflect.method(view, "setSurfaceZOrderedOnTop", boolean.class).invoke(expanded, false);
    Reflect.method(view, "setAnimating", boolean.class).invoke(expanded, false);
    Reflect.method(view, "setContentVisibility", boolean.class).invoke(expanded, true);
    if (expanding) Reflect.method(type, "afterExpandedViewAnimation").invoke(stack);
  }
}

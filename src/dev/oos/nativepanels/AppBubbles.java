package dev.oos.nativepanels;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherApps;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import android.widget.Toast;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;

/** Pass a verified launcher shortcut or an existing task to WM Shell. */
final class AppBubbles extends BroadcastReceiver {
  static final String ACTION = "dev.oos.nativepanels.OPEN_APP_BUBBLE";
  static final String TASK = "taskId", START = "startBounds", TIME = "selectedAt";
  static final long MAX_AGE = 1500;
  private BubbleTasks tasks;
  private PanelRuntime runtime;
  private volatile Object controller;
  private Field feature, helper, user;
  private Method expand, supported, root, handleFor;
  private Object entry, location;
  private Executor executor;
  private Context context;
  private boolean waiting;
  private volatile String last = "idle";

  String report() {
    return "bound=" + (controller != null) + " last=" + last + (tasks == null ? " task=unavailable" : tasks.report());
  }

  static Intent launchIntent(ComponentName component) {
    // Shell looks up overflow entries by Intent.getPackage() before creating an app bubble.
    // makeMainActivity sets only the component. Keep launcher aliases intact.
    return Intent.makeMainActivity(component).setPackage(component.getPackageName());
  }

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    if (Build.VERSION.SDK_INT < 34) return;
    this.runtime = runtime;
    String shell = "com.android.wm.shell.";
    Class<?> type = runtime.type(shell + "bubbles.BubbleController");
    Class<?> source = runtime.type(shell + "shared.bubbles.logging.EntryPoint");
    Class<?> place = runtime.type(shell + "shared.bubbles.BubbleBarLocation");
    entry = source.getField("LAUNCHER_ICON_MENU").get(null);
    location = place.getField("DEFAULT").get(null);
    expand = Reflect.method(type, "expandStackAndSelectBubble", Intent.class, UserHandle.class, source, place);
    feature = Reflect.field(type, "mFeatureConfig");
    supported = Reflect.method(feature.getType(), "areAppBubblesSupported");
    handleFor = Reflect.method(UserHandle.class, "of", int.class);
    user = Reflect.field(type, "mCurrentUserId");
    helper = Reflect.field(type, "mBubbleHelper");
    root = Reflect.method(helper.getType(), "getAppBubbleRootTaskToken");
    Field main = Reflect.field(type, "mMainExecutor");
    Field owner = Reflect.field(type, "mContext");
    runtime.module.hook(Reflect.method(type, "onInit")).setId("native-panels:app-bubbles")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          Object shellController = chain.getThisObject();
          Context host = (Context)owner.get(shellController);
          Executor thread = (Executor)main.get(shellController);
          if (host != null && thread != null) runtime.main.post(() -> bind(host, shellController, thread));
          return result;
        });
    runtime.module.installPart("bubble-tasks", () -> {
      tasks = new BubbleTasks(runtime, type);
      runtime.module.installPart("floating-bubble", () -> FloatingBubbleMenu.install(runtime, this));
    });
  }

  private void bind(Context host, Object value, Executor thread) {
    try {
      if (context == null) {
        host.registerReceiver(this, new IntentFilter(ACTION), null, runtime.main, Context.RECEIVER_EXPORTED);
        context = host;
      }
      executor = thread;
      controller = value;
    } catch (RuntimeException error) { Log.w("OOSNativePanels", "Bubble receiver unavailable", error); }
  }

  static boolean trusted(String sender, int uid, int installed) {
    return uid >= 0 && uid == installed && CombinedQsSettings.LAUNCHER_PACKAGE.equals(sender)
        && Process.myUserHandle().equals(UserHandle.getUserHandleForUid(uid));
  }

  boolean enabled() {
    if (controller == null) return false;
    var setting = HostPreferences.snapshot(HostPreferences.open(runtime.module), CombinedQsSettings.APP_BUBBLES);
    if (setting == null) setting = context.getContentResolver().call(CombinedQsSettings.URI,
        CombinedQsSettings.APP_BUBBLES, null, null);
    return setting != null && setting.getBoolean(CombinedQsSettings.APP_BUBBLES);
  }

  @Override public void onReceive(Context host, Intent intent) {
    if (waiting || !ACTION.equals(intent.getAction()) || !Protocol.TARGET.equals(intent.getPackage())) return;
    try {
      if (!trusted(getSentFromPackage(), getSentFromUid(),
          host.getPackageManager().getPackageUid(CombinedQsSettings.LAUNCHER_PACKAGE, 0))) return;
      ComponentName component = intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
      if (component == null || !enabled() || host.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
      UserHandle handle = Process.myUserHandle();
      // Rebuild the entire launch intent locally. Do not accept flags, profiles, URIs or extras.
      if (host.getSystemService(LauncherApps.class).getActivityList(component.getPackageName(), handle)
          .stream().noneMatch(info -> component.equals(info.getComponentName()))) return;
      BubbleTasks.Request request = null;
      if (intent.hasExtra(TASK)) {
        Rect start = intent.getParcelableExtra(START, Rect.class);
        if (tasks == null || start == null || start.isEmpty()) return;
        request = new BubbleTasks.Request(intent.getIntExtra(TASK, -1), component.getPackageName(), start,
            intent.getLongExtra(TIME, -1));
        if (!request.fresh(SystemClock.uptimeMillis())) return;
      }
      dispatch(component, request);
    } catch (Exception | LinkageError error) {
      waiting = false;
      last = "request-" + error.getClass().getSimpleName();
      Log.w("OOSNativePanels", "Bubble request unavailable", error);
    }
  }

  void floatingClick() { last = "floating-click"; }

  void floating(int id, String name, Object menuToken) {
    last = "floating-dismissed";
    long now = SystemClock.uptimeMillis();
    runtime.main.post(() -> {
      try {
        if (!waiting && enabled()) dispatch(null, new BubbleTasks.Request(id, name, null, now, menuToken));
      } catch (RuntimeException error) {
        waiting = false;
        last = "floating-unavailable";
      }
    });
  }

  private void dispatch(ComponentName component, BubbleTasks.Request request) {
    Object target = controller;
    last = "requested";
    waiting = true;
    executor.execute(() -> open(target, component, Process.myUserHandle(), request, 0));
  }

  private boolean unlocked(Object target, UserHandle handle) throws ReflectiveOperationException {
    return target == controller && handle.equals(handleFor.invoke(null, user.getInt(target)))
        && !context.getSystemService(KeyguardManager.class).isKeyguardLocked();
  }

  private void open(Object target, ComponentName component, UserHandle handle, BubbleTasks.Request request,
      int retry) {
    boolean again = false;
    try {
      if (!unlocked(target, handle)) return;
      if (!(Boolean)supported.invoke(feature.get(target))) {
        unavailable("unsupported", R.string.bubble_system_unavailable);
        return;
      }
      if (root.invoke(helper.get(target)) == null) {
        if (retry < 4) again = runtime.main.postDelayed(() -> {
          if (controller == target) executor.execute(() -> open(target, component, handle, request, retry + 1));
          else waiting = false;
        }, 150);
        else unavailable("root-not-ready", R.string.bubble_not_ready);
        return;
      }
      if (request != null) {
        // Idle callbacks can be deferred indefinitely. Never block the receiver on one.
        tasks.whenIdle(target, () -> {
          try {
            if (!request.fresh(SystemClock.uptimeMillis())) { last = "expired"; return; }
            if (!unlocked(target, handle) || !enabled()) { last = "inactive"; return; }
            if (tasks.open(target, request, user.getInt(target), context.getResources().getDisplayMetrics().widthPixels,
                context.getSystemService(ActivityManager.class)))
              last = request.start() == null ? "floating-sent" : "recents-sent";
            else unavailable("task-changed", R.string.bubble_unavailable);
          } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Log.w("OOSNativePanels", "Task bubble request failed", Reflect.unwrap(failure));
            unavailable("task-" + Reflect.unwrap(failure).getClass().getSimpleName(), R.string.bubble_unavailable);
          }
        });
        return;
      }
      expand.invoke(target, launchIntent(component), handle, entry, location);
      last = "sent";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      Log.w("OOSNativePanels", "Shell could not show a bubble", failure);
      Throwable cause = failure.getCause() == null ? failure : failure.getCause();
      unavailable("open-" + cause.getClass().getSimpleName(), R.string.bubble_unavailable);
    } finally {
      if (!again) runtime.main.post(() -> waiting = false);
    }
  }

  private void unavailable(String reason, int message) {
    last = reason;
    runtime.main.post(() -> {
      try {
        Toast.makeText(context, runtime.text(message), Toast.LENGTH_SHORT).show();
      } catch (Exception ignored) { /* The module may be updating. */ }
    });
  }
}

package dev.oos.nativepanels;

import android.app.Notification;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** The live alert and its gestures belong to the separately loaded SystemUI plug-in. */
final class RecordingCloud {
  private static final String CONTAINER =
      "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleContainer";
  private static final String SHORT_TEXT = "android.shortCriticalText";
  private final PanelRuntime runtime;
  private HookHandle gesture;
  private Object plugin;
  private volatile String status = "unavailable";
  private volatile int taps;
  private Field smallIcon;

  RecordingCloud(PanelRuntime runtime) { this.runtime = runtime; }

  void install() throws ReflectiveOperationException {
    Class<?> controller = runtime.type("com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController");
    Class<?> service = runtime.type("com.android.systemui.plugins.statusbar.SeedlingPlugin");
    Class<?> manager = runtime.type("com.oplus.systemui.statusbar.seeding.SeedlingPluginManager");
    Field holder = Reflect.instanceField(controller, manager);
    Field available = Reflect.field(manager, "isPluginAvailable");
    Method current = manager.getDeclaredMethod("getSeedlingPlugin");
    smallIcon = Reflect.optionalField(Notification.class, "mSmallIcon");
    // The plug-in may connect either before or after the status bar attaches.
    runtime.module.hook(controller.getDeclaredMethod("onViewAttached"))
        .setId("native-panels:record-cloud-attached").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          Object source = holder.get(c.getThisObject());
          if (available.getBoolean(source)) bind(current.invoke(source));
          return result;
        });
    runtime.module.hook(controller.getDeclaredMethod("onPluginAdded", service, Context.class))
        .setId("native-panels:record-cloud-added").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          bind(c.getArg(0));
          return result;
        });
    runtime.module.hook(controller.getDeclaredMethod("onPluginRemove", service))
        .setId("native-panels:record-cloud-removed").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          if (plugin != null && plugin == c.getArg(0)) {
            unbind();
            runtime.recordingUi.cloudRemoved();
          }
          return c.proceed();
        });
    status = "waiting";
  }

  private void unbind() {
    plugin = null;
    status = "waiting";
    if (gesture != null) gesture.unhook();
    gesture = null;
  }

  private void bind(Object service) {
    if (service == null || plugin == service) return;
    try {
      unbind();
      ClassLoader loader = service.getClass().getClassLoader();
      Method dispatch = dispatcher(Class.forName(CONTAINER, false, loader));
      gesture = runtime.module.hook(dispatch).setId("native-panels:record-cloud-click")
          .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
            if (Looper.myLooper() == runtime.main.getLooper() && plugin == service
                && runtime.recordingUi.openFromCloud(c.getArg(0))) {
              taps++;
              return null;
            }
            return c.proceed();
          });
      plugin = service;
      status = "ready";
    } catch (Throwable unsupported) {
      status = Reflect.unwrap(unsupported).getClass().getSimpleName();
    }
  }

  // SystemUIPlugin 17.000.002 obfuscates both the capsule presenter and its
  // event base class. Resolve their unique bindings, never a touch coordinate.
  static Method dispatcher(Class<?> container) throws ReflectiveOperationException {
    Method bind = Reflect.uniqueMethod(container, m -> takesAbstractClass(m) && !m.getName().startsWith("set"));
    Class<?> presenter = bind.getParameterTypes()[0];
    Reflect.instanceField(container, presenter);
    return Reflect.uniqueMethod(presenter, RecordingCloud::takesAbstractClass);
  }

  private static boolean takesAbstractClass(Method method) {
    int flags = method.getModifiers();
    if (!Modifier.isPublic(flags) || !Modifier.isFinal(flags) || Modifier.isStatic(flags)
        || method.getReturnType() != void.class || method.getParameterCount() != 1) return false;
    Class<?> type = method.getParameterTypes()[0];
    return !type.isPrimitive() && !type.isArray() && !type.isInterface() && Modifier.isAbstract(type.getModifiers());
  }

  boolean ready() { return plugin != null; }

  static boolean tapped(Object event, String key) {
    if (key == null || key.isEmpty() || event == null) return false;
    // The plug-in distinguishes Click-<sbn key>-<flag> from LongClick and swipe.
    String click = "Click-" + key + "-";
    String action = event.toString();
    return (click + "false").equals(action) || (click + "true").equals(action);
  }

  static boolean recordingAlert(StatusBarNotification sbn) {
    return sbn != null && Protocol.TARGET.equals(sbn.getPackageName()) && "ScreenRecord".equals(sbn.getTag())
        && sbn.getNotification() != null && "live_alert".equals(sbn.getNotification().getChannelId());
  }

  // Only the adapter's private SBN is changed. Keep its key, live alert options,
  // expanded title and stop PendingIntent. Short text takes priority over the clock.
  boolean prepare(Notification n, long remaining, int icon) throws IllegalAccessException {
    boolean needsIcon = remaining > 0 && n.getSmallIcon() == null;
    if (needsIcon && (icon == 0 || smallIcon == null)) return false;
    if (!configureClock(n, remaining, System.currentTimeMillis())) return false;
    if (needsIcon) {
      smallIcon.set(n, Icon.createWithResource(Protocol.TARGET, icon));
      n.icon = icon;
    }
    if (remaining > 0 && !n.extras.containsKey(Notification.EXTRA_TITLE))
      n.extras.putCharSequence(Notification.EXTRA_TITLE, NativeRecording.tileLabel(runtime.systemUiContext(null)));
    return true;
  }

  static boolean configureClock(Notification n, long remaining, long now) {
    if (n.when <= 0 || !n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        || n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) != (remaining > 0)) return false;
    if (remaining > 0) {
      // SystemUI emits each countdown second. Use it directly in the capsule
      // and keep the expanded card's deadline valid on duration-based adapters.
      if (n.when == remaining * 1000L) n.when += now;
      n.extras.putString(SHORT_TEXT, Long.toString(remaining));
    } else {
      // Give the plug-in's elapsed-time chronometer priority once recording starts.
      n.extras.remove(SHORT_TEXT);
    }
    return true;
  }

  String report() { return " cloud=" + status + " cloudTaps=" + taps; }
}

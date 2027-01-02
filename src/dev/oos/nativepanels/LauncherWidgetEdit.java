package dev.oos.nativepanels;

import android.app.Activity;
import android.app.ActivityOptions;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/** Reuse the launcher's edit shortcut, widget host and existing-widget result path. */
final class LauncherWidgetEdit {
  static volatile boolean enabled;
  private static final String BASE = "com.android.launcher3.";
  private static final int REQUEST_RECONFIGURE_APPWIDGET = 13;
  private final Class<?> launcher, widget;
  private final Field pending, id, provider, restoreStatus;
  private final Constructor<?> handler;
  private final Method user, forWidget, getHost, configure, optionsFor;

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    LauncherWidgetEdit edit = new LauncherWidgetEdit(loader);
    module.installPart("widget-edit-menu", () -> edit.menu(module, loader));
    module.installPart("widget-edit-frame", () -> edit.frame(module, loader));
  }

  private LauncherWidgetEdit(ClassLoader loader) throws ReflectiveOperationException {
    launcher = loader.loadClass(BASE + "Launcher");
    Class<?> item = loader.loadClass(BASE + "model.data.ItemInfo");
    widget = loader.loadClass(BASE + "model.data.LauncherAppWidgetInfo");
    Class<?> flow = loader.loadClass(BASE + "widget.WidgetAddFlowHandler");
    pending = Reflect.field(launcher, "mPendingRequestArgs");
    handler = flow.getConstructor(AppWidgetProviderInfo.class);
    forWidget = Reflect.method(pending.getType(), "forWidgetInfo", int.class, flow, item);
    getHost = Reflect.method(launcher, "getAppWidgetHost");
    configure = Reflect.method(getHost.getReturnType(), "startConfigActivity", launcher, int.class, int.class);
    optionsFor = Reflect.optionalMethod(launcher, "getActivityLaunchOptions", View.class, item);
    id = Reflect.field(widget, "appWidgetId");
    provider = Reflect.field(widget, "providerName");
    restoreStatus = Reflect.field(widget, "restoreStatus");
    user = Reflect.method(item, "getUser");
  }

  static boolean reconfigurable(AppWidgetProviderInfo info) {
    return info != null && info.configure != null
        && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0;
  }

  // OPlus re-parents a resizable widget into WrapWidgetViewContainer before
  // performLongClick(). Use the same current view as its popup, never a cached
  // preview of a different size. Re-resolve on click in case the target changed.
  static AppWidgetHostView hostFor(Object view, int id) throws ReflectiveOperationException {
    if (id <= 0) return null;
    if (view instanceof AppWidgetHostView host) return host.getAppWidgetId() == id ? host : null;
    if (!(view instanceof ViewGroup container)) return null;
    Method current = Reflect.optionalMethod(container.getClass(), "curWidgetView");
    if (current == null) current = Reflect.optionalMethod(container.getClass(), "getTargetView");
    if (current == null || !View.class.isAssignableFrom(current.getReturnType())) return null;
    return current.invoke(container) instanceof AppWidgetHostView host
        && host.getParent() == container && host.getAppWidgetId() == id ? host : null;
  }

  private AppWidgetHostView editableHost(Object owner, Object view, Object item) {
    if (!enabled || !(owner instanceof Activity activity) || !launcher.isInstance(owner)
        || activity.isFinishing() || activity.isDestroyed() || !widget.isInstance(item)) return null;
    try {
      int appWidgetId = id.getInt(item);
      AppWidgetHostView host = hostFor(view, appWidgetId);
      if (host == null || !host.isAttachedToWindow() || restoreStatus.getInt(item) != 0
          || pending.get(owner) != null) return null;
      AppWidgetProviderInfo info = host.getAppWidgetInfo();
      if (!reconfigurable(info) || info.provider == null || !info.provider.equals(provider.get(item))
          || !info.getProfile().equals(user.invoke(item))) return null;
      return host;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return null;
    }
  }

  private void launch(Object owner, AppWidgetHostView host, Object item, int appWidgetId) {
    // The temporary wrapper can disappear during dismissal. Recheck the actual
    // widget, its owner and the pending request before starting configuration.
    if (host.getAppWidgetId() != appWidgetId || editableHost(owner, host, item) == null) return;
    try {
      AppWidgetProviderInfo info = host.getAppWidgetInfo();
      // Optional configuration is skipped by the launcher's add flow, even on an explicit edit.
      Object widgetHost = getHost.invoke(owner);
      Object args = forWidget.invoke(null, appWidgetId, handler.newInstance(info), item);
      if (widgetHost == null || args == null) return;
      pending.set(owner, args);
      try {
        ActivityOptions options = widgetHost instanceof AppWidgetHost
            ? launchOptions(optionsFor, owner, host, item) : null;
        if (options != null && widgetHost instanceof AppWidgetHost platform) {
          // Use the same widget host, configuration IntentSender and result code as
          // LauncherAppWidgetHost, with an explicit origin for the window transition.
          platform.startAppWidgetConfigureActivityForResult((Activity)owner, appWidgetId, 0,
              REQUEST_RECONFIGURE_APPWIDGET, options.toBundle());
          preload(owner, host);
        } else {
          configure.invoke(widgetHost, owner, appWidgetId, REQUEST_RECONFIGURE_APPWIDGET);
        }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
        if (pending.get(owner) == args) pending.set(owner, null);
        throw failed;
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      android.util.Log.w("OOSNativePanels", "Widget configuration unavailable", unavailable);
    }
  }

  // Ask Quickstep to build its remote transition against the live host. The
  // launcher also sets the launch cookie and registers cleanup for onResume.
  static ActivityOptions launchOptions(Method factory, Object owner, View host, Object item) {
    if (factory == null || !host.isShown() || host.getWidth() <= 0 || host.getHeight() <= 0) return null;
    try {
      Object wrapper = factory.invoke(owner, host, item);
      if (wrapper instanceof ActivityOptions options) return options;
      if (wrapper != null && Reflect.field(wrapper.getClass(), "options").get(wrapper)
          instanceof ActivityOptions options) return options;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    return null;
  }

  // Match QuickstepInteractionHandler's widget surface preparation. Never
  // preload another launcher's animation or start the provider a second time.
  static void preload(Object owner, View host) {
    try {
      Method irregular = Reflect.optionalMethod(host.getClass(), "isIrregularWidget");
      if (irregular != null && Boolean.TRUE.equals(irregular.invoke(host))) return;
      Object manager = Reflect.method(owner.getClass(), "getAppTransitionManager").invoke(owner);
      Object runner = Reflect.method(manager.getClass(), "getAppLaunchRunner").invoke(manager);
      if (runner == null) return;
      Object ref = Reflect.field(runner.getClass(), "viewRef").get(runner);
      if (ref instanceof java.lang.ref.Reference<?> source && source.get() == host)
        Reflect.method(runner.getClass(), "preLoadIcon", View.class).invoke(runner, host);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
  }

  // COUI removes its temporary drag view and restores the widget before running
  // the popup's end callbacks. A synchronous close (animations off) works too.
  static void closeMenu(Object popup, Method dismiss, Runnable launch) {
    var pending = new AtomicReference<>(launch);
    Runnable after = () -> {
      Runnable next = pending.getAndSet(null);
      if (next != null) next.run();
    };
    boolean deferred = false;
    if (popup != null) {
      try {
        Class<?> type = popup.getClass();
        Method open = Reflect.method(type, "getMIsOpen");
        if (Boolean.TRUE.equals(open.invoke(popup))) {
          Reflect.method(type, "setEndRunnable", Runnable.class).invoke(popup, after);
          deferred = true;
        }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }
    try {
      dismiss.invoke(null, true);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
      deferred = false;
    }
    if (!deferred) after.run();
  }

  private void menu(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> entry = loader.loadClass(BASE + "popup.OplusBaseSystemShortcut$CardSetting");
    Field target = Reflect.field(entry, "mTarget"), view = Reflect.field(entry, "mOriginalView");
    Field item = Reflect.field(entry, "mItemInfo");
    Class<?> manager = loader.loadClass(BASE + "popup.PopupMenuManager");
    Method dismiss = Reflect.method(manager, "closeOpenPopup", boolean.class);
    Method current = Reflect.optionalMethod(manager, "getRegisteredPopupContainer");
    Method supported = Reflect.method(entry, "isEnabled");
    module.hook(Reflect.method(entry, "onClick", View.class)).setId("native-panels:widget-edit-click")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object shortcut = chain.getThisObject();
          if (!enabled) return chain.proceed();
          Object owner = target.get(shortcut), original = view.get(shortcut), info = item.get(shortcut);
          AppWidgetHostView host = editableHost(owner, original, info);
          if (host == null) return chain.proceed();
          int selected = host.getAppWidgetId();
          Object popup = null;
          try {
            if (current != null) popup = current.invoke(null);
          } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
          closeMenu(popup, dismiss, () -> launch(owner, host, info, selected));
          return null;
        });
    module.hook(supported).setId("native-panels:widget-edit-enabled")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!enabled || Boolean.TRUE.equals(result)) return result;
          Object shortcut = chain.getThisObject();
          return editableHost(target.get(shortcut), view.get(shortcut), item.get(shortcut)) != null;
        });
  }

  // Some launchers expose the resize frame instead of the shortcut popup.
  private void frame(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> frame = loader.loadClass(BASE + "AppWidgetResizeFrame");
    Field launcher = Reflect.field(frame, "mLauncher"), widgetView = Reflect.field(frame, "mWidgetView");
    Field button = Reflect.field(frame, "mReconfigureButton");
    Method close = Reflect.method(frame, "close", boolean.class);
    module.hook(frame.getDeclaredMethod("onFinishInflate")).setId("native-panels:widget-edit-frame")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (enabled) ((View)chain.getThisObject()).addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
              v.removeOnAttachStateChangeListener(this);
              try {
                if (!(button.get(v) instanceof View action) || action.hasOnClickListeners()
                    || !(widgetView.get(v) instanceof AppWidgetHostView host)) return;
                Object owner = launcher.get(v);
                if (editableHost(owner, host, host.getTag()) == null) return;
                action.setOnClickListener(clicked -> {
                  Object info = host.getTag();
                  if (editableHost(owner, host, info) == null) return;
                  int selected = host.getAppWidgetId();
                  try { close.invoke(v, true); } catch (ReflectiveOperationException ignored) {}
                  launch(owner, host, info, selected);
                });
                action.setVisibility(View.VISIBLE);
              } catch (IllegalAccessException | RuntimeException ignored) {}
            }
            @Override public void onViewDetachedFromWindow(View v) {}
          });
          return result;
        });
  }
}

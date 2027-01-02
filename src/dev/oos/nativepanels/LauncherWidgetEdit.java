package dev.oos.nativepanels;

import android.app.Activity;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Reuse the launcher's edit shortcut, widget host and existing-widget result path. */
final class LauncherWidgetEdit {
  static volatile boolean enabled;
  private static final String BASE = "com.android.launcher3.";
  private static final int REQUEST_RECONFIGURE_APPWIDGET = 13;
  private final Class<?> launcher, widget;
  private final Field pending, id, provider, restoreStatus;
  private final Constructor<?> handler;
  private final Method user, forWidget, getHost, configure;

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

  private boolean edit(Object owner, Object view, Object item, boolean launch) {
    if (!enabled || !(owner instanceof Activity activity) || !launcher.isInstance(owner)
        || activity.isFinishing() || activity.isDestroyed() || !widget.isInstance(item)) return false;
    try {
      int appWidgetId = id.getInt(item);
      AppWidgetHostView host = hostFor(view, appWidgetId);
      if (host == null || !host.isAttachedToWindow() || restoreStatus.getInt(item) != 0
          || pending.get(owner) != null) return false;
      AppWidgetProviderInfo info = host.getAppWidgetInfo();
      if (!reconfigurable(info) || info.provider == null || !info.provider.equals(provider.get(item))
          || !info.getProfile().equals(user.invoke(item))) return false;
      if (!launch) return true;

      // Optional configuration is skipped by the launcher's add flow, even on an explicit edit.
      Object widgetHost = getHost.invoke(owner);
      Object args = forWidget.invoke(null, appWidgetId, handler.newInstance(info), item);
      if (widgetHost == null || args == null) return false;
      pending.set(owner, args);
      try {
        configure.invoke(widgetHost, owner, appWidgetId, REQUEST_RECONFIGURE_APPWIDGET);
        return true;
      } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
        if (pending.get(owner) == args) pending.set(owner, null);
        throw failed;
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      if (launch) android.util.Log.w("OOSNativePanels", "Widget configuration unavailable", unavailable);
      return false;
    }
  }

  private void menu(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> entry = loader.loadClass(BASE + "popup.OplusBaseSystemShortcut$CardSetting");
    Field target = Reflect.field(entry, "mTarget"), view = Reflect.field(entry, "mOriginalView");
    Field item = Reflect.field(entry, "mItemInfo");
    Method dismiss = Reflect.method(loader.loadClass(BASE + "popup.PopupMenuManager"), "closeOpenPopup", boolean.class);
    Method supported = Reflect.method(entry, "isEnabled");
    module.hook(Reflect.method(entry, "onClick", View.class)).setId("native-panels:widget-edit-click")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object shortcut = chain.getThisObject();
          if (!enabled || !edit(target.get(shortcut), view.get(shortcut), item.get(shortcut), true))
            return chain.proceed();
          try { dismiss.invoke(null, false); } catch (ReflectiveOperationException ignored) {}
          return null;
        });
    module.hook(supported).setId("native-panels:widget-edit-enabled")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!enabled || Boolean.TRUE.equals(result)) return result;
          Object shortcut = chain.getThisObject();
          return edit(target.get(shortcut), view.get(shortcut), item.get(shortcut), false);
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
                if (!edit(owner, host, host.getTag(), false)) return;
                action.setOnClickListener(clicked -> {
                  if (!edit(owner, host, host.getTag(), true)) return;
                  try { close.invoke(v, false); } catch (ReflectiveOperationException ignored) {}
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

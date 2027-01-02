package dev.oos.nativepanels;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.os.Process;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.concurrent.ForkJoinPool;

/** OPlus's launcher can ask AppWidgetManager to refresh an unpopulated widget.
 * Only try once per bind, after the provider has had time to deliver its first view. */
final class HubWidgetRefresh {
  volatile String last = "idle";
  private final HashMap<String, Long> requests = new HashMap<>();

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Method refresh = Reflect.optionalMethod(AppWidgetManager.class, "updateIntentLocked", String.class);
    if (refresh == null) {
      last = "unsupported";
      return;
    }
    Class<?> widget = runtime.type(LockscreenWidgets.BASE + "widgets.CommunalAppWidgetHostView");
    runtime.module.hook(Reflect.method(widget, "setAppWidget", int.class, AppWidgetProviderInfo.class))
        .setId("native-panels:hub-widget-refresh")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          AppWidgetHostView view = (AppWidgetHostView)chain.getThisObject();
          int id = view.getAppWidgetId();
          AppWidgetProviderInfo info = view.getAppWidgetInfo();
          if (id > 0 && info != null && info.provider != null) {
            ComponentName provider = info.provider;
            view.postDelayed(() -> check(view, id, provider, refresh), 2000);
          }
          return result;
        });
  }

  private void check(AppWidgetHostView view, int id, ComponentName provider, Method refresh) {
    try {
      if (!view.isAttachedToWindow() || !view.isShown() || view.getAppWidgetId() != id
          || !loading(view)) return;
      Context app = view.getContext().getApplicationContext();
      if (app == null || !allow(provider.getPackageName(), SystemClock.uptimeMillis())) return;
      ForkJoinPool.commonPool().execute(() -> {
        try {
          AppWidgetManager manager = AppWidgetManager.getInstance(app);
          AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
          if (info == null || !provider.equals(info.provider) || !Process.myUserHandle().equals(info.getProfile())
              || (info.widgetCategory & HubWidgetPicker.NOT_KEYGUARD) != 0) return;
          int category = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY);
          if (category != AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD) return;
          refresh.invoke(manager, provider.getPackageName());
          last = "requested";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
          last = "unavailable";
        }
      });
    } catch (RuntimeException | LinkageError unavailable) {
      last = "unavailable";
    }
  }

  boolean allow(String pkg, long now) {
    Long before = requests.get(pkg);
    if (before != null && now - before < 30_000) return false;
    requests.put(pkg, now);
    return true;
  }

  // Match a spinner with at most one caption, independent of the provider's
  // language. Leave clocks, progress meters and populated collections alone.
  static boolean loading(View view) {
    int[] counts = new int[3];
    return placeholder(view, counts) && counts[0] == 1;
  }

  private static boolean placeholder(View view, int[] counts) {
    if (++counts[2] > 32) return false;
    if (view.getVisibility() != View.VISIBLE) return true;
    if (view instanceof ProgressBar bar) return bar.isIndeterminate() && ++counts[0] == 1;
    if (view instanceof android.widget.TextClock || view instanceof android.widget.Chronometer) return false;
    if (view instanceof TextView) return ++counts[1] == 1;
    if (!(view instanceof ViewGroup group)) return false;
    for (int i = 0; i < group.getChildCount(); i++)
      if (!placeholder(group.getChildAt(i), counts)) return false;
    return true;
  }
}

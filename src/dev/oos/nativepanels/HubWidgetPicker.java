package dev.oos.nativepanels;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import dev.oos.nativepanels.HubWidgetList.Choice;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.Collator;
import java.util.ArrayList;
import java.util.concurrent.ForkJoinPool;

/** Fallback for launchers without the AOSP ACTION_PICK widget surface.
 * Runs inside the authenticated native editor. It alone binds and configures widgets. */
final class HubWidgetPicker {
  // C17 EditWidgetsActivity.onActivityResult uses this request code for widget picks.
  private static final int PICK_WIDGET = 200;
  private static final int NOT_KEYGUARD = 8;

  static void install(PanelRuntime runtime) throws ReflectiveOperationException {
    String name = LockscreenWidgets.BASE + "widgets.EditWidgetsActivity";
    Class<?> editor = runtime.type(name);
    Class<?> callback = runtime.type(name + "$onOpenWidgetPicker$1$$ExternalSyntheticLambda0");
    Field activity = Reflect.instanceField(callback, editor);
    Method result = Reflect.method(editor, "onActivityResult", int.class, int.class, Intent.class);
    Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
    runtime.module.hook(Reflect.method(callback, "invoke", Object.class)).setId("native-panels:hub-pick")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (!(chain.getArg(0) instanceof Intent request) || !Intent.ACTION_PICK.equals(request.getAction())
              || !"widgets_hub".equals(request.getStringExtra("ui_surface"))) return chain.proceed();
          Activity host = (Activity)activity.get(chain.getThisObject());
          if (request.getPackage() != null && request.resolveActivity(host.getPackageManager()) != null)
            return chain.proceed();
          UserHandle user = runtime.currentUser();
          if (!Process.myUserHandle().equals(user)) return unit;
          int included = request.getIntExtra("categoryFilter", AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
              | AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD);
          int allowed = request.getIntExtra("category_exclusion_filter", ~NOT_KEYGUARD);
          ForkJoinPool.commonPool().execute(() -> {
            var choices = choices(host, user, included, allowed);
            runtime.main.post(() -> show(runtime, host, result, user, choices));
          });
          return unit;
        });
  }

  static boolean eligible(int category, int included, int allowed) {
    return (category & included) != 0 && (category & ~allowed) == 0;
  }

  private static ArrayList<Choice> choices(Activity host, UserHandle user, int included, int allowed) {
    ArrayList<Choice> choices = new ArrayList<>();
    try {
      PackageManager pm = host.getPackageManager();
      for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(host).getInstalledProviders()) {
        if (!user.equals(info.getProfile()) || !eligible(info.widgetCategory, included, allowed)) continue;
        try {
          CharSequence app = pm.getApplicationLabel(pm.getApplicationInfo(info.provider.getPackageName(), 0));
          String label = info.loadLabel(pm);
          choices.add(new Choice(info, app.toString(), label == null || label.isBlank() ? app.toString() : label));
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {}
      }
      Collator order = Collator.getInstance();
      choices.sort((a, b) -> {
        int app = order.compare(a.app(), b.app());
        return app != 0 ? app : order.compare(a.name(), b.name());
      });
    } catch (RuntimeException error) { Log.w("OOSNativePanels", "Widget list unavailable", error); }
    return choices;
  }

  private static void show(PanelRuntime runtime, Activity host, Method result, UserHandle user,
      ArrayList<Choice> choices) {
    if (host.isFinishing() || host.isDestroyed() || !host.hasWindowFocus()) return;
    try {
      var dialog = new AlertDialog.Builder(host).setTitle(runtime.text(R.string.widget_picker))
          .setNegativeButton(android.R.string.cancel, null);
      HubWidgetList adapter = new HubWidgetList(choices);
      if (choices.isEmpty()) dialog.setMessage(runtime.text(R.string.widget_none));
      else dialog.setAdapter(adapter, (d, index) -> {
        try {
          if (host.isFinishing() || host.isDestroyed() || !user.equals(runtime.currentUser())) return;
          Intent selected = new Intent().putExtra(Intent.EXTRA_COMPONENT_NAME, choices.get(index).info().provider)
              .putExtra(Intent.EXTRA_USER, user);
          result.invoke(host, PICK_WIDGET, Activity.RESULT_OK, selected);
        } catch (Throwable failure) { Log.w("OOSNativePanels", "Widget selection failed", failure); }
      });
      dialog.setOnDismissListener(d -> adapter.close()).show();
    } catch (RuntimeException unavailable) { Log.w("OOSNativePanels", "Widget editor closed", unavailable); }
  }
}

package dev.oos.nativepanels;

import android.app.Activity;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.window.InputTransferToken;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Lend the launcher's widget catalogue to the editor without opening the workspace or adding a widget. */
final class LauncherWidgetPicker extends BroadcastReceiver {
  private static final String BASE = "com.android.launcher3.";
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Field provider, widgets, pkg, section, component, content, adapter;
  private final Constructor<?> row;
  private final Method clear, navigation, data, catalogue, refresh;
  private WeakReference<Activity> launcher = new WeakReference<>(null);
  private boolean registered;
  private Session session;
  private final ThreadLocal<Session> inflating = new ThreadLocal<>();

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    if (Build.VERSION.SDK_INT >= 35) new LauncherWidgetPicker(module, loader);
  }

  private LauncherWidgetPicker(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> home = loader.loadClass(CombinedQsSettings.LAUNCHER_PACKAGE + ".Launcher");
    Class<?> sheet = loader.loadClass(BASE + "views.OplusWidgetsFullSheet");
    Class<?> entry = loader.loadClass(BASE + "widget.picker.OplusWidgetListRowEntry");
    widgets = Reflect.field(entry, "mWidgets");
    pkg = Reflect.field(entry, "mPkgItem");
    section = Reflect.field(entry, "mTitleSectionName");
    row = entry.getConstructor(pkg.getType(), String.class, ArrayList.class);
    provider = Reflect.field(loader.loadClass(BASE + "model.WidgetItem"), "widgetInfo");
    component = Reflect.field(loader.loadClass(BASE + "widget.PendingAddWidgetInfo"), "componentName");
    content = Reflect.field(sheet, "mContent");
    adapter = Reflect.field(sheet, "mAdapter");
    clear = Reflect.method(adapter.getType(), "clearAsyncInflateQueues");
    navigation = Reflect.method(loader.loadClass("com.coui.appcompat.toolbar.COUIToolbar"),
        "setNavigationOnClickListener", View.OnClickListener.class);
    data = Reflect.method(home, "getPopupDataProvider");
    catalogue = Reflect.method(data.getReturnType(), "getAllWidgets");
    refresh = Reflect.method(home, "refreshAndBindWidgetsForPackageUser", loader.loadClass(BASE + "util.PackageUserKey"));
    var safe = XposedInterface.ExceptionMode.PROTECTIVE;
    module.hook(Reflect.method(data.getReturnType(), "setAllWidgets", ArrayList.class))
        .setId("native-panels:hub-catalogue-ready").setExceptionMode(safe).intercept(chain -> {
          Object result = chain.proceed();
          if (session != null && session.waitingFor == chain.getThisObject()) {
            session.waitingFor = null;
            main.post(session.showWhenReady);
          }
          return result;
        });
    module.deoptimize(Reflect.method(sheet, "onWidgetsBound"));
    module.hook(catalogue).setId("native-panels:hub-catalogue").setExceptionMode(safe).intercept(chain -> {
      Object original = chain.proceed();
      Session current = inflating.get();
      if (current == null || !(original instanceof List<?> rows)) return original;
      // The OEM sheet may remove clock entries in place. Always give it private row lists.
      List<Object> filtered = new ArrayList<>();
      for (Object group : rows) {
        var entries = new ArrayList<>();
        for (Object item : (List<?>)widgets.get(group)) {
          if (provider.get(item) instanceof AppWidgetProviderInfo info
              && Process.myUserHandle().equals(info.getProfile()) && current.allowed.contains(info.provider))
            entries.add(item);
        }
        if (!entries.isEmpty()) filtered.add(row.newInstance(pkg.get(group), section.get(group), entries));
      }
      current.populated = !filtered.isEmpty();
      return filtered;
    });
    module.hook(Reflect.method(sheet, "onClick", View.class)).setId("native-panels:hub-choose")
        .setExceptionMode(safe).intercept(chain -> {
          if (session == null || chain.getThisObject() != session.sheet) return chain.proceed();
          Object tag = ((View)chain.getArg(0)).getTag();
          if (component.getDeclaringClass().isInstance(tag) && component.get(tag) instanceof ComponentName name
              && session.allowed.contains(name)) {
            Bundle pick = new Bundle();
            pick.putParcelable(Intent.EXTRA_COMPONENT_NAME, name);
            session.reply.send(WidgetPickerSurface.CHOSEN, pick);
          }
          return null;
        });
    module.hook(Reflect.method(sheet, "onLongClick", View.class)).setId("native-panels:hub-no-drag")
        .setExceptionMode(safe).intercept(chain ->
            session != null && chain.getThisObject() == session.sheet ? true : chain.proceed());
    module.hook(Reflect.method(home, "onDestroy")).setId("native-panels:hub-unbind")
        .setExceptionMode(safe).intercept(chain -> {
          if (launcher.get() == chain.getThisObject()) {
            launcher.clear();
            if (session != null) session.fail();
          }
          return chain.proceed();
        });
    module.hook(Reflect.method(home, "onCreate", Bundle.class)).setId("native-panels:hub-bind")
        .setExceptionMode(safe).intercept(chain -> {
          Object result = chain.proceed();
          Activity activity = (Activity)chain.getThisObject();
          launcher = new WeakReference<>(activity);
          if (!registered) {
            activity.getApplicationContext().registerReceiver(this, new IntentFilter(WidgetPickerSurface.ACTION),
                null, main, Context.RECEIVER_EXPORTED);
            registered = true;
          }
          return result;
        });
  }

  @Override public void onReceive(Context context, Intent intent) {
    if (!WidgetPickerSurface.ACTION.equals(intent.getAction()) || !context.getPackageName().equals(intent.getPackage())
        || !Protocol.TARGET.equals(getSentFromPackage())) return;
    try {
      int uid = getSentFromUid();
      if (uid < 0 || uid != context.getPackageManager().getPackageUid(Protocol.TARGET, 0)
          || !Process.myUserHandle().equals(android.os.UserHandle.getUserHandleForUid(uid))) return;
      ResultReceiver reply = intent.getParcelableExtra("reply", ResultReceiver.class);
      if (reply == null) return;
      if (isOrderedBroadcast()) setResultCode(Activity.RESULT_OK);
      Activity host = launcher.get();
      InputTransferToken token = intent.getParcelableExtra("token", InputTransferToken.class);
      var names = intent.getParcelableArrayListExtra("allowed", ComponentName.class);
      int width = intent.getIntExtra("width", 0), height = intent.getIntExtra("height", 0);
      if (host == null || host.isFinishing() || host.isDestroyed() || token == null || names == null
          || names.isEmpty() || width <= 0 || height <= 0 || host.getDisplay().getDisplayId() != intent.getIntExtra("display", -1)) {
        reply.send(WidgetPickerSurface.UNAVAILABLE, null);
        return;
      }
      if (session != null) session.fail();
      session = new Session(reply, new HashSet<>(names));
      session.load(host, token, width, height);
    } catch (Exception | LinkageError error) {
      if (session != null) session.fail();
      Log.w("OOSNativePanels", "Launcher widget catalogue unavailable", error);
    }
  }

  private final class Session extends ResultReceiver {
    final ResultReceiver reply;
    final Set<ComponentName> allowed;
    final Runnable expiry = this::fail;
    Object waitingFor;
    Runnable showWhenReady;
    boolean populated;
    View sheet;
    SurfaceControlViewHost surface;

    Session(ResultReceiver reply, Set<ComponentName> allowed) {
      super(main);
      this.reply = reply;
      this.allowed = allowed;
    }

    void load(Activity host, InputTransferToken token, int width, int height) throws ReflectiveOperationException {
      Object popup = data.invoke(host);
      if (catalogue.invoke(popup) instanceof List<?> rows && !rows.isEmpty()) {
        show(host, token, width, height);
        return;
      }
      // After a launcher restart its model may not have bound the first widget list yet.
      waitingFor = popup;
      showWhenReady = () -> {
        if (session != this) return;
        main.removeCallbacks(expiry);
        try { show(host, token, width, height); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(); }
      };
      main.postDelayed(expiry, 1200);
      refresh.invoke(host, (Object)null);
    }

    void show(Activity host, InputTransferToken token, int width, int height) throws ReflectiveOperationException {
      var res = host.getResources();
      String app = host.getPackageName();
      FrameLayout root = new FrameLayout(host);
      View layout;
      inflating.set(this);
      try {
        layout = LayoutInflater.from(host).inflate(res.getIdentifier("widgets_full_sheet", "layout", app), root, false);
      } finally { inflating.remove(); }
      sheet = layout.findViewById(res.getIdentifier("widget_full_sheet", "id", app));
      if (!populated || sheet == null) { fail(); return; }
      // Keep all three parents expected by BaseRecyclerView.bindFastScrollbar(), including the toolbar.
      // Never attach the sheet itself: its normal attach path registers with the desktop drag controller.
      ViewGroup body = (ViewGroup)content.get(sheet);
      View bar = body.findViewById(res.getIdentifier("toolbar", "id", app));
      navigation.invoke(bar, (View.OnClickListener)v -> reply.send(WidgetPickerSurface.CANCEL, null));
      ((ViewGroup)body.getParent()).removeView(body);
      root.setBackground(sheet.getBackground());
      root.addView(body, -1, -1);
      surface = new SurfaceControlViewHost(host, host.getDisplay(), token);
      surface.setView(root, width, height);
      var pkg = surface.getSurfacePackage();
      if (pkg == null) { fail(); return; }
      Bundle response = new Bundle();
      response.putParcelable("surface", pkg);
      response.putParcelable("release", WidgetPickerSurface.channel(this));
      // A dead editor cannot send its dismissal callback.
      main.postDelayed(expiry, 300_000);
      try { reply.send(WidgetPickerSurface.READY, response); } finally { pkg.release(); }
    }

    void fail() {
      reply.send(WidgetPickerSurface.UNAVAILABLE, null);
      close();
    }

    @Override protected void onReceiveResult(int code, Bundle data) { close(); }

    private void close() {
      if (session != this) return;
      session = null;
      main.removeCallbacks(expiry);
      if (surface != null) {
        try { surface.release(); } catch (RuntimeException ignored) {}
      }
      try {
        if (sheet != null) clear.invoke(adapter.get(sheet));
      } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }
  }
}

package dev.oos.nativepanels;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PatternMatcher;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** One observer for the lifetime of the framework process. Never block system startup on settings. */
final class SystemIconMaskHook implements SharedPreferences.OnSharedPreferenceChangeListener {
  private static final String TAG = "ShirasagiIconMask";
  private final XposedInterface module;
  private Handler worker;
  private IconMaskOverlay overlay;
  private SharedPreferences remote;
  private final Runnable refresh = this::sync;

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> server = loader.loadClass("com.android.server.SystemServer");
    Field context = Reflect.field(server, "mSystemContext");
    SystemIconMaskHook hook = new SystemIconMaskHook(module);
    Method start = Reflect.method(server, "startOtherServices",
        loader.loadClass("com.android.server.utils.TimingsTraceAndSlog"));
    module.hook(start).setId("native-panels:framework-icon-mask")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          try {
            hook.start((Context) context.get(chain.getThisObject()));
          } catch (IllegalAccessException | RuntimeException | LinkageError error) {
            Log.w(TAG, "Cannot start icon mask observer", error);
          }
          return result;
        });
  }

  SystemIconMaskHook(XposedInterface module) { this.module = module; }

  private synchronized void start(Context context) {
    if (worker != null || context == null) return;
    HandlerThread thread = new HandlerThread(TAG, android.os.Process.THREAD_PRIORITY_BACKGROUND);
    thread.start();
    observe(context, new Handler(thread.getLooper()));
  }

  void observe(Context context, Handler handler) {
    worker = handler;
    worker.post(() -> {
      try {
        overlay = new IconMaskOverlay(context);
        watchRemoval(context);
        connect(0);
      } catch (RuntimeException | LinkageError error) {
        Log.w(TAG, "Cannot initialise icon mask", error);
      }
    });
  }

  private void connect(int attempt) {
    try {
      remote = HostPreferences.open(module);
      if (remote != null) {
        remote.registerOnSharedPreferenceChangeListener(this);
        sync();
        return;
      }
    } catch (RuntimeException | LinkageError error) {
      Log.w(TAG, "Cannot observe remote icon settings", error);
    }
    if (attempt < 3) worker.postDelayed(() -> connect(attempt + 1), 5000);
  }

  @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
    if (key == null || CombinedQsSettings.SYSTEM_ICON_MASK.equals(key)
        || CombinedQsSettings.LAUNCHER_SHAPE.equals(key)) {
      worker.removeCallbacks(refresh);
      worker.postDelayed(refresh, 100);
    }
  }

  private void sync() {
    try {
      overlay.apply(SystemIconMask.selection(remote.getAll()));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
      Log.w(TAG, "Cannot apply icon mask", error);
    }
  }

  // A framework-owned overlay can outlive the module APK. Package updates must retain it.
  private void watchRemoval(Context context) {
    IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_FULLY_REMOVED);
    filter.addAction(Intent.ACTION_PACKAGE_DATA_CLEARED);
    filter.addDataScheme("package");
    filter.addDataSchemeSpecificPart(BuildConfig.APPLICATION_ID, PatternMatcher.PATTERN_LITERAL);
    BroadcastReceiver receiver = new BroadcastReceiver() {
      @Override public void onReceive(Context ignored, Intent intent) {
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
        worker.removeCallbacks(refresh);
        try {
          overlay.apply(LauncherIconShape.SYSTEM);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
          Log.w(TAG, "Cannot remove icon mask", error);
        }
      }
    };
    if (Build.VERSION.SDK_INT >= 33)
      context.registerReceiver(receiver, filter, null, worker, Context.RECEIVER_NOT_EXPORTED);
    else context.registerReceiver(receiver, filter, null, worker);
  }
}

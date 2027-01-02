package dev.oos.nativepanels;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PatternMatcher;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Refreshes the OOS launcher cache after a mask or icon pack palette change. */
final class LauncherIconRefresh implements ComponentCallbacks {
  static final String PACKAGE = CombinedQsSettings.LAUNCHER_PACKAGE;
  // Earlier releases marked the palette applied without invalidating the source drawable.
  private static final String LAST = "applied_source_palette";
  private static final String LAST_SHAPE = "applied_icon_shape";
  private static final int[] COLORS = {
      android.R.color.system_accent1_100, android.R.color.system_accent1_500, android.R.color.system_accent1_900,
      android.R.color.system_accent2_100, android.R.color.system_accent2_500, android.R.color.system_accent2_900,
      android.R.color.system_accent3_100, android.R.color.system_accent3_500, android.R.color.system_accent3_900,
      android.R.color.system_neutral1_100, android.R.color.system_neutral1_500, android.R.color.system_neutral1_900,
      android.R.color.system_neutral2_100, android.R.color.system_neutral2_500, android.R.color.system_neutral2_900
  };

  interface Icons {
    String pack(Configuration configuration) throws ReflectiveOperationException;
    boolean reload() throws ReflectiveOperationException;
    default boolean supportsReload() { return true; }
  }

  static final class OosIcons implements Icons {
    // The launcher checks this flag before clearing its bitmap pool and updating the icon cache.
    private static final int ICON_PARAMS_CHANGED = 2;
    private final Method instance, model, hasCallbacks, resetIcons, refresh, extraConfiguration;
    private final Field uxIconConfig, iconPackName;

    private static Class<?> optionalType(ClassLoader loader, String name) {
      try { return loader.loadClass(name); }
      catch (ClassNotFoundException | LinkageError absent) { return null; }
    }

    OosIcons(ClassLoader loader) {
      this(optionalType(loader, "com.android.launcher3.LauncherAppState"),
          optionalType(loader, "com.android.launcher.theme.OplusUIEngine"), Configuration.class);
    }

    OosIcons(Class<?> state, Class<?> engine, Class<?> configuration) {
      // Cold icon loads can use the chosen mask even without a live cache
      // invalidator. Preset classification only needs the theme, not pack names.
      instance = Reflect.optionalMethod(state, "getInstanceNoCreate");
      model = Reflect.optionalMethod(state, "getModel");
      hasCallbacks = model == null ? null : Reflect.optionalMethod(model.getReturnType(), "hasCallbacks");
      resetIcons = Reflect.optionalMethod(engine, "resetAppsIconsCtrl");
      refresh = Reflect.optionalMethod(state, "refreshAndReloadLauncherCompat", int.class);
      extraConfiguration = Reflect.optionalMethod(configuration, "getOplusExtraConfiguration");
      Class<?> extra = extraConfiguration == null ? null : extraConfiguration.getReturnType();
      uxIconConfig = Reflect.optionalField(extra, "mUxIconConfig");
      iconPackName = Reflect.optionalField(extra, "mIconPackName");
    }

    boolean classic(Configuration configuration) throws ReflectiveOperationException {
      if (uxIconConfig == null) return false;
      Object extra = extraConfiguration.invoke(configuration);
      // IconConfig.THEME_RECTANGLE is the built-in Classic theme.
      return ((uxIconConfig.getLong(extra) >>> 4) & 0xf) == 2;
    }

    public String pack(Configuration configuration) throws ReflectiveOperationException {
      if (uxIconConfig == null || iconPackName == null) return null;
      // Both desktop versions read this ROM configuration. The launcher's private wrapper was
      // renamed in 17.5.5. IconConfigParser stores the icon-pack theme (5) in bits 4 through 7.
      Object extra = extraConfiguration.invoke(configuration);
      if (((uxIconConfig.getLong(extra) >>> 4) & 0xf) != 5) return null;
      String name = (String) iconPackName.get(extra);
      return name == null ? "" : name;
    }

    @Override public boolean supportsReload() {
      return instance != null && hasCallbacks != null && resetIcons != null && refresh != null;
    }

    public boolean reload() throws ReflectiveOperationException {
      if (!supportsReload()) return false;
      Object state = instance.invoke(null);
      Object currentModel = state == null ? null : model.invoke(state);
      if (currentModel == null || !Boolean.TRUE.equals(hasCallbacks.invoke(currentModel))) return false;
      resetIcons.invoke(null);
      return Boolean.TRUE.equals(refresh.invoke(state, ICON_PARAMS_CHANGED));
    }
  }

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    OosIcons icons = new OosIcons(loader);
    LauncherIconSource source = new LauncherIconSource(new File("/data/oplus/uxicons/choose"));
    // The model can start creating icons before the launcher's first onResume.
    Bundle initial = HostPreferences.snapshot(HostPreferences.open(module),
        CombinedQsSettings.LAUNCHER_SHAPE, CombinedQsSettings.LAUNCHER_PRESETS);
    if (initial != null) source.initialShape(LauncherIconShape.parse(initial.getString(CombinedQsSettings.LAUNCHER_SHAPE)),
        includePresets(initial));
    source.install(module, loader, icons);
    Method resume = loader.loadClass("com.android.launcher.Launcher").getDeclaredMethod("onResume");
    module.hook(resume).setId("native-panels:launcher-icon-refresh").intercept(new XposedInterface.Hooker() {
      private LauncherIconRefresh watcher;
      @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        try {
          if (watcher == null) {
            Context app = ((Activity) chain.getThisObject()).getApplicationContext();
            watcher = new LauncherIconRefresh(app, icons, source);
          }
          watcher.resume(module);
        } catch (RuntimeException | LinkageError unavailable) {
          // A launcher without the optional provider access keeps its normal lifecycle.
        }
        return result;
      }
    });
  }

  private final Context app;
  private final Icons icons;
  private final LauncherIconSource source;
  private final SharedPreferences prefs;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable refresh = this::refreshIfNeeded;
  private boolean enabled;
  private boolean shapeChanged;
  private boolean settingKnown;
  private boolean observing, registered;
  private int retries;
  private Bundle liveChoice;
  private final BroadcastReceiver changes = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      if (CombinedQsSettings.LAUNCHER_CHANGED.equals(intent.getAction())) receiveChoice(intent.getExtras());
    }
  };
  private SharedPreferences remote;
  // SharedPreferences keeps weak listeners. Keep this one alive with the launcher hook.
  private final SharedPreferences.OnSharedPreferenceChangeListener remoteObserver = (preferences, key) -> {
    if (key == null || CombinedQsSettings.LAUNCHER_ICONS.equals(key) || CombinedQsSettings.WIDGET_EDIT.equals(key)
        || CombinedQsSettings.APP_BUBBLES.equals(key)
        || CombinedQsSettings.LAUNCHER_SHAPE.equals(key) || CombinedQsSettings.LAUNCHER_PRESETS.equals(key))
      main.post(this::readSetting);
  };
  private final ContentObserver settingObserver = new ContentObserver(main) {
    @Override public void onChange(boolean selfChange) { readSetting(); }
  };
  private final BroadcastReceiver overlays = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) { schedule(); }
  };

  LauncherIconRefresh(Context app, Icons icons, LauncherIconSource source) {
    this.app = app;
    this.icons = icons;
    this.source = source;
    prefs = app.getSharedPreferences("dev.oos.nativepanels.launcher_icons", Context.MODE_PRIVATE);
  }

  void resume(XposedInterface framework) {
    if (!registered) {
      try {
        app.registerReceiver(changes, new IntentFilter(CombinedQsSettings.LAUNCHER_CHANGED),
            Protocol.PERMISSION, main, Context.RECEIVER_EXPORTED);
        registered = true;
      } catch (RuntimeException | LinkageError unavailable) {
        // Remote preferences or the provider still work on older hosts.
      }
    }
    if (remote == null) {
      remote = HostPreferences.open(framework);
      try {
        if (remote != null) {
          remote.registerOnSharedPreferenceChangeListener(remoteObserver);
        } else if (!observing) {
          app.getContentResolver().registerContentObserver(CombinedQsSettings.LAUNCHER_URI, false, settingObserver);
          observing = true;
        }
      } catch (RuntimeException | LinkageError unavailable) {
        // Re-read on resume if the framework does not support change listeners.
      }
    }
    if (remote == null && observing && settingKnown) schedule();
    else readSetting();
  }

  private static boolean includePresets(Bundle setting) {
    return setting.getBoolean(CombinedQsSettings.LAUNCHER_PRESETS, true);
  }

  void receiveChoice(Bundle setting) {
    if (setting == null || !(setting.get(CombinedQsSettings.LAUNCHER_ICONS) instanceof Boolean)
        || (setting.containsKey(CombinedQsSettings.WIDGET_EDIT)
            && !(setting.get(CombinedQsSettings.WIDGET_EDIT) instanceof Boolean))
        || (setting.containsKey(CombinedQsSettings.APP_BUBBLES)
            && !(setting.get(CombinedQsSettings.APP_BUBBLES) instanceof Boolean))
        || (setting.containsKey(CombinedQsSettings.LAUNCHER_PRESETS)
            && !(setting.get(CombinedQsSettings.LAUNCHER_PRESETS) instanceof Boolean))
        || !(setting.get(CombinedQsSettings.LAUNCHER_SHAPE) instanceof String name)
        || !LauncherIconShape.parse(name).name().equals(name)) return;
    liveChoice = new Bundle(setting);
    applySetting(liveChoice);
  }

  private void readSetting() {
    Bundle setting = HostPreferences.read(remote, app, CombinedQsSettings.LAUNCHER_URI,
        CombinedQsSettings.LAUNCHER_ICONS, CombinedQsSettings.LAUNCHER_SHAPE, CombinedQsSettings.LAUNCHER_PRESETS,
        CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT);
    // A delayed listener or a resume may still see the pre-broadcast values.
    if (liveChoice != null) {
      String shape = CombinedQsSettings.LAUNCHER_SHAPE, icons = CombinedQsSettings.LAUNCHER_ICONS;
      if (setting == null || !liveChoice.getString(shape).equals(setting.getString(shape))
          || liveChoice.getBoolean(icons) != setting.getBoolean(icons)
          || liveChoice.getBoolean(CombinedQsSettings.APP_BUBBLES) != setting.getBoolean(CombinedQsSettings.APP_BUBBLES)
          || liveChoice.getBoolean(CombinedQsSettings.WIDGET_EDIT) != setting.getBoolean(CombinedQsSettings.WIDGET_EDIT)
          || includePresets(liveChoice) != includePresets(setting)) {
        schedule();
        return;
      }
      liveChoice = null;
    }
    applySetting(setting);
  }

  private void applySetting(Bundle setting) {
    try {
      if (setting == null) {
        settingKnown = false;
        return;
      }
      LauncherWidgetEdit.enabled = setting.getBoolean(CombinedQsSettings.WIDGET_EDIT);
      BubbleShortcut.enabled = setting.getBoolean(CombinedQsSettings.APP_BUBBLES);
      LauncherIconShape next = LauncherIconShape.parse(setting.getString(CombinedQsSettings.LAUNCHER_SHAPE));
      // Icons can be loaded before the first onResume. Compare both the in-memory source
      // and the persistent cache, including when the user resets while the launcher is dead.
      shapeChanged |= source.setShape(next, includePresets(setting))
          || !source.bitmapKey().equals(prefs.getString(LAST_SHAPE, LauncherIconShape.SYSTEM.cacheKey()));
      setEnabled(setting.getBoolean(CombinedQsSettings.LAUNCHER_ICONS));
      settingKnown = true;
    } catch (RuntimeException | LinkageError unavailable) {
      // The observer may run outside the protected onResume hook. Retry on the next resume.
      settingKnown = false;
    }
  }

  void setEnabled(boolean next) {
    if (next != enabled) {
      if (next) {
        IntentFilter filter = new IntentFilter("android.intent.action.OVERLAY_CHANGED");
        filter.addDataScheme("package");
        filter.addDataSchemeSpecificPart("android", PatternMatcher.PATTERN_LITERAL);
        app.registerReceiver(overlays, filter, Context.RECEIVER_NOT_EXPORTED);
        app.registerComponentCallbacks(this);
      } else {
        main.removeCallbacks(refresh);
        source.setPalette(null);
        app.unregisterComponentCallbacks(this);
        app.unregisterReceiver(overlays);
        prefs.edit().remove(LAST).apply();
      }
      enabled = next;
    }
    schedule();
  }

  @Override public void onConfigurationChanged(Configuration config) { schedule(); }
  @Override public void onLowMemory() {}

  private void schedule() {
    if (!enabled && !shapeChanged) return;
    main.removeCallbacks(refresh);
    retries = 0;
    main.postDelayed(refresh, shapeChanged ? 80 : 300);
  }

  void refreshIfNeeded() {
    main.removeCallbacks(refresh);
    if (!enabled && !shapeChanged) return;
    try {
      String signature;
      try {
        signature = enabled ? palette() : null;
        source.setPalette(signature);
        if (signature == null && prefs.contains(LAST)) prefs.edit().remove(LAST).apply();
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
        if (!shapeChanged) return;
        // A failed colour lookup cannot acknowledge a new palette or block a mask change.
        signature = prefs.getString(LAST, null);
      }
      if (!shapeChanged && (signature == null || signature.equals(prefs.getString(LAST, null)))) return;
      if (icons.reload()) {
        prefs.edit().putString(LAST, signature).putString(LAST_SHAPE, source.bitmapKey()).apply();
        shapeChanged = false;
      } else if (icons.supportsReload() && retries < 2) {
        // Callbacks may be unbound while returning home. Keep the request pending.
        main.postDelayed(refresh, 400L << retries++);
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Leave the previous signature in place so a later resume can retry.
    }
  }

  private String palette() throws ReflectiveOperationException {
    Resources res = app.getResources();
    Configuration config = res.getConfiguration();
    String pack = icons.pack(config);
    if (pack == null && !source.hasEdits()) return null;
    StringBuilder key = new StringBuilder("2/").append(pack == null ? "individual" : "pack:" + pack)
        .append('/').append(config.uiMode & Configuration.UI_MODE_NIGHT_MASK);
    for (int id : COLORS) key.append('/').append(res.getColor(id, null));
    return key.toString();
  }
}

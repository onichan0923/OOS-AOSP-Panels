package dev.oos.nativepanels;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;

/** The QS factory can run before Application.onCreate returns, including before first unlock. */
final class SystemUiStartupSettings {
  private static final String CACHE = "dev.oos.nativepanels.startup";
  private static final String TAG = "OOSNativePanels";
  private static final String QS = CombinedQsSettings.QUERY;
  private static final String WIDGETS = CombinedQsSettings.LOCK_WIDGETS;
  private static final String BATTERY = CombinedQsSettings.HOME_BATTERY;

  record Setting(boolean enabled, String source) {}

  private static SharedPreferences cache(Context host) {
    return host.createDeviceProtectedStorageContext().getSharedPreferences(CACHE, Context.MODE_PRIVATE);
  }

  static Setting read(XposedInterface framework, Context host, String key) {
    Bundle remote = HostPreferences.snapshot(HostPreferences.open(framework), key);
    if (remote != null) return remember(host, key, remote.getBoolean(key), "LSPosed");
    return read(host, key, () -> host.getContentResolver().call(CombinedQsSettings.URI, key, null, null));
  }

  static Setting read(Context host, String key, java.util.function.Supplier<Bundle> query) {
    boolean enabled;
    try {
      Bundle reply = query.get();
      if (reply == null || !(reply.get(key) instanceof Boolean value))
        throw new IllegalStateException("Missing startup setting: " + key);
      enabled = value;
    } catch (RuntimeException unavailable) {
      SharedPreferences saved = cache(host);
      if (!saved.contains(key)) throw unavailable;
      return new Setting(saved.getBoolean(key, false), "SystemUI cache (" + unavailable + ")");
    }
    return remember(host, key, enabled, "provider");
  }

  private static Setting remember(Context host, String key, boolean enabled, String source) {
    try {
      cache(host).edit().putBoolean(key, enabled).apply();
    } catch (RuntimeException failure) {
      // A storage problem must not invalidate a successful live read.
      Log.w(TAG, "Could not remember " + key, failure);
    }
    return new Setting(enabled, source);
  }

  static void include(Context app, Intent status) {
    status.putExtra(SystemUiSwitches.SNAPSHOT, SystemUiSwitches.snapshot(app));
    status.putExtra(QS, CombinedQsSettings.enabled(app, QS));
    status.putExtra(WIDGETS, CombinedQsSettings.enabled(app, WIDGETS));
    status.putExtra(BATTERY, CombinedQsSettings.enabled(app, BATTERY));
    String credentials = CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER;
    status.putExtra(credentials, CombinedQsSettings.enabled(app, credentials));
  }

  // Called only from the module-signature-protected SystemUI command receiver.
  static void remember(Context host, Intent status) {
    Bundle data = status.getExtras();
    if (data == null || !(data.get(QS) instanceof Boolean qs)
        || !(data.get(BATTERY) instanceof Boolean battery)) return;
    try {
      var editor = cache(host).edit().putBoolean(QS, qs).putBoolean(BATTERY, battery);
      if (data.get(WIDGETS) instanceof Boolean widgets) editor.putBoolean(WIDGETS, widgets);
      editor.apply();
    } catch (RuntimeException failure) {
      Log.w(TAG, "Could not sync startup settings", failure);
    }
  }

  private SystemUiStartupSettings() {}
}

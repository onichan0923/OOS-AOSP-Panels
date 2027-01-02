package dev.oos.nativepanels;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.List;

/** App side only. Keep the device-protected preferences for upgrades and older hosts. */
final class SettingsPublisher implements XposedServiceHelper.OnServiceListener,
    SharedPreferences.OnSharedPreferenceChangeListener {
  private static final String TAG = "OOSNativePanels";
  // These options have known defaults even before the first SystemUI connection.
  static final List<String> KEYS = List.of(
      CombinedQsSettings.QUERY, CombinedQsSettings.HOME_BATTERY, CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER,
      CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT, CombinedQsSettings.LOCK_WIDGETS,
      CombinedQsSettings.PERMISSION_DIALOG, CombinedQsSettings.SHARE_SHEET, AppInfoOpenSettingsProvider.KEY,
      CombinedQsSettings.BLUETOOTH_DETAILS, VpnSuggestionHook.KEY,
      CombinedQsSettings.LAUNCHER_ICONS, CombinedQsSettings.LAUNCHER_PRESETS, CombinedQsSettings.SYSTEM_ICON_MASK,
      CombinedQsSettings.SCREENSHOT, CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE);
  private final SharedPreferences local;
  private final Handler main = new Handler(Looper.getMainLooper());
  private XposedService current;
  private enum State { DISCONNECTED, UNSUPPORTED, SYNCED, FAILED }
  private State state = State.DISCONNECTED;
  private final Runnable retryWrite = () -> publish(false);

  SettingsPublisher(SharedPreferences local) {
    this.local = local;
    local.registerOnSharedPreferenceChangeListener(this);
  }

  @Override public void onServiceBind(XposedService service) {
    // The service helper can deliver a cached binder or call us on a binder thread.
    main.post(() -> {
      current = service;
      publish(true);
    });
  }

  @Override public void onServiceDied(XposedService service) {
    main.post(() -> {
      if (service != current) return;
      current = null;
      state = State.DISCONNECTED;
      main.removeCallbacks(retryWrite);
    });
  }

  @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
    if (key == null || KEYS.contains(key) || CombinedQsSettings.LAUNCHER_SHAPE.equals(key)
        || (Protocol.isFeature(key) && !"ime".equals(key))) publish(true);
  }

  void retryIfNeeded() {
    if (state == State.FAILED) publish(true);
  }

  String diagnostic() {
    return "Remote settings: " + state;
  }

  private void publish(boolean allowRetry) {
    main.removeCallbacks(retryWrite);
    if (current == null) return;
    try {
      if ((current.getFrameworkProperties() & XposedService.PROP_CAP_REMOTE) == 0) {
        state = State.UNSUPPORTED;
        return;
      }
      SharedPreferences remote = current.getRemotePreferences(CombinedQsSettings.REMOTE_GROUP);
      var before = remote.getAll();
      var editor = remote.edit();
      boolean changed = false;
      // Service 101 updates its in-memory copy even when the IPC commit fails.
      for (String key : KEYS) {
        boolean value = CombinedQsSettings.read(local, key);
        if (state == State.FAILED || !Boolean.valueOf(value).equals(before.get(key))) {
          editor.putBoolean(key, value);
          changed = true;
        }
      }
      // Never initialise a missing legacy switch to false before migration.
      var settings = local.getAll();
      for (String key : SystemUiSwitches.KEYS) {
        if (settings.get(key) instanceof Boolean value && (state == State.FAILED || !value.equals(before.get(key)))) {
          editor.putBoolean(key, value);
          changed = true;
        }
      }
      String key = CombinedQsSettings.LAUNCHER_SHAPE;
      String shape = LauncherIconShape.parse(local.getString(key, null)).name();
      if (state == State.FAILED || !shape.equals(before.get(key))) {
        editor.putString(key, shape);
        changed = true;
      }
      state = !changed || editor.commit() ? State.SYNCED : State.FAILED;
      if (state == State.FAILED) Log.w(TAG, "Could not commit LSPosed settings");
    } catch (RuntimeException | LinkageError unavailable) {
      state = State.FAILED;
      Log.w(TAG, "Could not sync LSPosed settings", unavailable);
    }
    if (state == State.FAILED && allowRetry) main.postDelayed(retryWrite, 1000);
  }
}

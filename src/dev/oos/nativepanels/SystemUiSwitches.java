package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import io.github.libxposed.api.XposedInterface;
import java.util.Arrays;

/** The module owns the switches. SystemUI keeps its pre-migration file as a last-known cache. */
final class SystemUiSwitches {
  static final String SNAPSHOT = "systemUiSwitches";
  static final String DISABLED = "autoDisabled";
  // The input method selector is a Global setting. Mirror a successful read, never replay it at boot.
  static final String[] KEYS = Arrays.stream(Protocol.KEYS).filter(key -> !"ime".equals(key)).toArray(String[]::new);

  // Missing keys must not publish default false values over an older installation's choices.
  static Bundle snapshot(Context app) {
    var stored = CombinedQsSettings.settings(app).getAll();
    Bundle result = new Bundle();
    for (String key : KEYS)
      if (stored.get(key) instanceof Boolean value) result.putBoolean(key, value);
    return result;
  }

  static Bundle startup(XposedInterface framework, Context host, SharedPreferences cache) {
    Bundle remote = HostPreferences.snapshot(HostPreferences.open(framework), KEYS);
    if (remote != null && !conflicts(cache, remote)) return remote;
    // A switch can reach SystemUI over the signed broadcast while the LSPosed service is
    // reconnecting. Resolve a disagreement once against the module, without polling.
    try {
      Bundle local = host.getContentResolver().call(CombinedQsSettings.URI, SNAPSHOT, null, null);
      if (local != null && !local.isEmpty()) return local;
    } catch (RuntimeException unavailable) { /* Keep the last available snapshot. */ }
    return remote;
  }

  private static boolean conflicts(SharedPreferences cache, Bundle remote) {
    var stored = cache.getAll();
    for (String key : KEYS) {
      if (stored.get(key) instanceof Boolean value && value != remote.getBoolean(key)
          && !Boolean.TRUE.equals(stored.get(DISABLED + key))) return true;
    }
    return false;
  }

  // Called at attachment and on a signed status request, never from a hook's drawing or input path.
  static boolean apply(SharedPreferences cache, Bundle choices) {
    if (cache == null || choices == null || choices.isEmpty()) return false;
    var previous = cache.getAll();
    SharedPreferences.Editor editor = null;
    boolean changed = false;
    for (String key : KEYS) {
      if (!(choices.get(key) instanceof Boolean value) || value.equals(previous.get(key))) continue;
      // A panel that failed must stay off until the user explicitly retries it.
      if (value && Boolean.TRUE.equals(previous.get(DISABLED + key))) continue;
      if (editor == null) editor = cache.edit();
      editor.putBoolean(key, value);
      changed |= value != Boolean.TRUE.equals(previous.get(key));
    }
    if (editor != null) editor.apply();
    return changed;
  }

  static Bundle disabled(SharedPreferences cache) {
    Bundle disabled = new Bundle();
    if (cache != null) {
      for (String key : KEYS)
        if (cache.getBoolean(DISABLED + key, false)) disabled.putBoolean(key, true);
    }
    return disabled;
  }

  // Accept only a complete reply from this build. A routine status refresh can fill gaps on
  // upgrade, but a missing or stale SystemUI cache cannot undo a choice saved in the module.
  static boolean accept(Context app, Bundle state, String command, String feature, int result) {
    if (!Protocol.hasLiveState(state) || result == 0) return true;
    SharedPreferences local = CombinedQsSettings.settings(app);
    Bundle disabled = state.getBundle(DISABLED);
    boolean migrate = "status".equals(command) && result > 0;
    boolean rejected = "set".equals(command) && result < 0;
    SharedPreferences.Editor editor = null;
    for (String key : Protocol.KEYS) {
      if ("ime".equals(key)) {
        if (!state.getBundle(Protocol.AVAILABLE).getBoolean(key)) continue;
      } else {
        boolean importLegacy = migrate && !local.contains(key);
        boolean failed = disabled != null && disabled.getBoolean(key) && !state.getBoolean(key);
        if (!importLegacy && !failed && !(rejected && key.equals(feature))) continue;
      }
      boolean value = state.getBoolean(key);
      if (local.contains(key) && local.getBoolean(key, false) == value) continue;
      if (editor == null) editor = local.edit();
      editor.putBoolean(key, value);
    }
    return editor == null || editor.commit();
  }

  private SystemUiSwitches() {}
}

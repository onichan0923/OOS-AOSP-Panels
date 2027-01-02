package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import io.github.libxposed.api.XposedInterface;

/** Read-only side in the hooked process. The framework owns the live preference object. */
final class HostPreferences {
  static SharedPreferences open(XposedInterface framework) {
    try {
      if (framework != null && (framework.getFrameworkProperties() & XposedInterface.PROP_CAP_REMOTE) != 0)
        return framework.getRemotePreferences(CombinedQsSettings.REMOTE_GROUP);
    } catch (RuntimeException | LinkageError unavailable) {
      // Some embedded frameworks expose the API but don't implement remote preferences.
    }
    return null;
  }

  static Bundle snapshot(SharedPreferences remote, String... keys) {
    if (remote == null) return null;
    try {
      // Take all screenshot options from the same revision. Missing is distinct from off.
      var values = remote.getAll();
      Bundle result = new Bundle();
      for (String key : keys) {
        if (CombinedQsSettings.LAUNCHER_SHAPE.equals(key)) {
          result.putString(key, LauncherIconShape.parse(values.get(key)).name());
          continue;
        }
        if (CombinedQsSettings.LAUNCHER_PRESETS.equals(key) && !values.containsKey(key)) {
          result.putBoolean(key, true);
          continue;
        }
        // Older launcher snapshots predate launcher shortcuts. Keep their icon and shape
        // choices usable without a second provider round trip.
        if ((CombinedQsSettings.APP_BUBBLES.equals(key) || CombinedQsSettings.WIDGET_EDIT.equals(key))
            && !values.containsKey(key)) {
          result.putBoolean(key, false);
          continue;
        }
        if (!(values.get(key) instanceof Boolean value)) return null;
        result.putBoolean(key, value);
      }
      return result;
    } catch (RuntimeException | LinkageError unavailable) {
      return null;
    }
  }

  static Bundle read(SharedPreferences remote, Context host, Uri provider, String... keys) {
    Bundle result = snapshot(remote, keys);
    if (result != null) return result;
    try {
      return host.getContentResolver().call(provider, keys[0], null, null);
    } catch (RuntimeException unavailable) {
      return null;
    }
  }

  private HostPreferences() {}
}

package dev.oos.nativepanels;

import android.os.Bundle;

public final class LauncherIconSettingsProvider extends OptionalHostSettingsProvider {
  public LauncherIconSettingsProvider() {
    super(LauncherIconRefresh.PACKAGE, CombinedQsSettings.LAUNCHER_ICONS);
  }

  @Override public Bundle call(String method, String arg, Bundle extras) {
    Bundle result = super.call(method, arg, extras);
    result.putBoolean(CombinedQsSettings.LAUNCHER_PRESETS,
        CombinedQsSettings.enabled(getContext(), CombinedQsSettings.LAUNCHER_PRESETS));
    result.putBoolean(CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.enabled(getContext(), CombinedQsSettings.APP_BUBBLES));
    result.putBoolean(CombinedQsSettings.WIDGET_EDIT, CombinedQsSettings.enabled(getContext(), CombinedQsSettings.WIDGET_EDIT));
    result.putString(CombinedQsSettings.LAUNCHER_SHAPE, LauncherIconShape.read(getContext()).name());
    return result;
  }
}

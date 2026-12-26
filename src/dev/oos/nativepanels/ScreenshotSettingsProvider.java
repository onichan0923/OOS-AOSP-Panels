package dev.oos.nativepanels;

import android.os.Bundle;

public final class ScreenshotSettingsProvider extends OptionalHostSettingsProvider {
  public ScreenshotSettingsProvider() {
    super(ScreenshotPreview.PACKAGE, CombinedQsSettings.SCREENSHOT);
  }

  @Override public Bundle call(String method, String arg, Bundle extras) {
    Bundle result = super.call(method, arg, extras);
    for (String option : new String[]{CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE})
      result.putBoolean(option, CombinedQsSettings.enabled(getContext(), option));
    return result;
  }
}

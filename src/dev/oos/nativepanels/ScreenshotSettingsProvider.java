package dev.oos.nativepanels;

import android.content.Context;
import android.os.Bundle;

public final class ScreenshotSettingsProvider extends OptionalHostSettingsProvider {
  private static final String RESULT = "last_trash_result";

  static String diagnostic(Context context) {
    String last = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("screenshot", Context.MODE_PRIVATE).getString(RESULT, null);
    return last == null ? "" : "\nScreenshot bin: " + (ScreenshotTrash.Result.TRASHED.name().equals(last) ? "MOVED" : last);
  }

  public ScreenshotSettingsProvider() {
    super(ScreenshotPreview.PACKAGE, CombinedQsSettings.SCREENSHOT);
  }

  @Override public Bundle call(String method, String arg, Bundle extras) {
    Bundle result = super.call(method, arg, extras);
    // The same UID and method checks apply to reports. Keep only the enum,
    // never a URI, file name, or exception message from the host.
    if (arg != null) {
      ScreenshotTrash.Result outcome = ScreenshotTrash.Result.valueOf(arg);
      getContext().createDeviceProtectedStorageContext().getSharedPreferences("screenshot", Context.MODE_PRIVATE)
          .edit().putString(RESULT, outcome.name()).apply();
    }
    for (String option : new String[]{CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE,
        CombinedQsSettings.SHARE_SHEET})
      result.putBoolean(option, CombinedQsSettings.enabled(getContext(), option));
    return result;
  }
}

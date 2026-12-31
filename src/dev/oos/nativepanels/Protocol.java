package dev.oos.nativepanels;

import android.os.Bundle;

final class Protocol {
  // Hosts retain their receiver and compiled resource IDs until their process restarts.
  static final String ACTION = "dev.oos.nativepanels.COMMAND." + BuildConfig.SYSTEM_UI_REVISION;
  static final String PERMISSION = "dev.oos.nativepanels.permission.CONTROL";
  static final String TARGET = "com.android.systemui";
  static final String RECORD_TILE = "native_recording_tile";
  static final String QS_CLOCK_SECONDS = "qs_clock_seconds";
  static final String QS_HIDE_ESTIMATE = "qs_hide_estimate";
  static final String OPLUS_HAPTICS = "oplus_haptics";
  static final String MEDIA_OUTPUT_MYFC = "media_output_myfc";
  static final String CLIPBOARD = "clipboard_overlay";
  static final String CLIPBOARD_TOAST = "clipboard_sync_toast";
  static final String LOCK_OVERFLOW = "lock_overflow";
  static final String LOCK_CAPSULE_COLORS = "lock_capsule_colors";
  static final String LOCK_CAPSULE_TEXT = "lock_capsule_text";
  static final String PIN_AUTO_CONFIRM = "pin_auto_confirm";
  static final String PILL_TEST_CHANNEL = "lock_overflow_test";
  static final String[] KEYS = {"internet", "modes", "bluetooth", "media", "channels", "flashlight", "ime", "privacy", "users",
      QS_CLOCK_SECONDS, QS_HIDE_ESTIMATE, CLIPBOARD, CLIPBOARD_TOAST, LOCK_OVERFLOW, LOCK_CAPSULE_COLORS, LOCK_CAPSULE_TEXT,
      PIN_AUTO_CONFIRM, OPLUS_HAPTICS, MEDIA_OUTPUT_MYFC};

  static boolean qsOption(String key) {
    return QS_CLOCK_SECONDS.equals(key) || QS_HIDE_ESTIMATE.equals(key);
  }

  static final String SEPARATE_QS = "separateQs";
  static final String REVISION = "systemUiRevision";
  static final String AVAILABLE = "availableFeatures";
  static final String EFFECTIVE = "effectiveFeatures";
  static final String FOOTER = "notification_footer";
  static final String RESTORE = "restoreSettings";
  static final int PARTIAL = 2;
  static final int UNAVAILABLE = -2;

  static boolean hasLiveState(Bundle state) {
    if (state == null || !BuildConfig.SYSTEM_UI_REVISION.equals(state.getString(REVISION))
        || !(state.get("ready") instanceof Boolean)) return false;
    Bundle available = state.getBundle(AVAILABLE);
    if (available == null) return false;
    for (String key : KEYS) {
      if (!(state.get(key) instanceof Boolean) || !(available.get(key) instanceof Boolean)) return false;
    }
    return true;
  }

  static boolean oosPanel(String key) {
    return switch (key) {
      case "internet", "bluetooth", "modes", "media", "flashlight", "privacy", "users" -> true;
      default -> false;
    };
  }

  static boolean isFeature(String s) {
    for (String k : KEYS) if (k.equals(s)) return true;
    return false;
  }
}

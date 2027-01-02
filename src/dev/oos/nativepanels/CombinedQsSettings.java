package dev.oos.nativepanels;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

final class CombinedQsSettings {
  static final String REMOTE_GROUP = "shade";
  static final String AUTHORITY = "dev.oos.nativepanels.combinedqs";
  static final String QUERY = "combined_qs_enabled";
  static final String LOCK_WIDGETS = "lockscreen_widgets";
  static final String WIDGET_EDIT = "launcher_widget_edit";
  static final String APP_BUBBLES = "launcher_app_bubbles";
  // Preserve the status bar switch across upgrades from 0.6.19.
  static final String HOME_BATTERY = "native_status_icons";
  static final String AOSP_CREDENTIAL_BOUNCER = "aosp_credential_bouncer";
  static final String PERMISSION_DIALOG = "native_permission_dialog";
  static final String SHARE_SHEET = "share_sheet";
  static final String BLUETOOTH_DETAILS = "native_bluetooth_details";
  static final String ABOUT_PHONE = "about_phone_m3e";
  static final String SCREENSHOT = "screenshot_preview";
  static final String HIDE_MIND_SPACE = "screenshot_hide_mind_space";
  static final String SHOW_DELETE = "screenshot_show_delete";
  static boolean screenshotOption(String key) {
    return HIDE_MIND_SPACE.equals(key) || SHOW_DELETE.equals(key);
  }
  static final Uri SCREENSHOT_URI = Uri.parse("content://dev.oos.nativepanels.screenshot");
  static final String LAUNCHER_PACKAGE = "com.android.launcher";
  static final String LAUNCHER_ICONS = "launcher_monet_icons";
  static final String LAUNCHER_SHAPE = "launcher_icon_shape";
  static final String LAUNCHER_PRESETS = "launcher_shape_oplus_presets";
  static final String SYSTEM_ICON_MASK = "system_icon_mask";
  static boolean standalone(String key) {
    return LOCK_WIDGETS.equals(key) || APP_BUBBLES.equals(key) || WIDGET_EDIT.equals(key) || HOME_BATTERY.equals(key)
        || AOSP_CREDENTIAL_BOUNCER.equals(key) || PERMISSION_DIALOG.equals(key)
        || BLUETOOTH_DETAILS.equals(key) || ABOUT_PHONE.equals(key) || LAUNCHER_ICONS.equals(key)
        || SCREENSHOT.equals(key) || SHARE_SHEET.equals(key);
  }

  static final Uri URI = Uri.parse("content://" + AUTHORITY);
  static final Uri LAUNCHER_URI = Uri.parse("content://dev.oos.nativepanels.launchericons");

  static SharedPreferences settings(Context context) {
    return context.createDeviceProtectedStorageContext()
        .getSharedPreferences("shade", Context.MODE_PRIVATE);
  }

  static boolean enabled(Context context) {
    return enabled(context, QUERY);
  }

  static boolean enabled(Context context, String key) {
    return read(settings(context), key);
  }

  static boolean read(SharedPreferences settings, String key) {
    // Keep the negative key in existing backups and host preferences. Mind Space is opt-in.
    // Existing custom shapes already include the launcher's built-in OPlus icons.
    return settings.getBoolean(key, HIDE_MIND_SPACE.equals(key) || LAUNCHER_PRESETS.equals(key));
  }

  static boolean setEnabled(Context context, String key, boolean enabled) {
    // Persist before a host process starts or creates its next dialog.
    boolean saved = settings(context).edit().putBoolean(key, enabled).commit();
    if (saved && (LAUNCHER_ICONS.equals(key) || APP_BUBBLES.equals(key) || WIDGET_EDIT.equals(key) || LAUNCHER_PRESETS.equals(key))) {
      notifyLauncher(context);
    }
    return saved;
  }

  static final String LAUNCHER_CHANGED = "dev.oos.nativepanels.LAUNCHER_ICONS_CHANGED";

  static void notifyLauncher(Context context) {
    // Send all launcher settings together, even when LSPosed has not published its new snapshot yet.
    Intent change = new Intent(LAUNCHER_CHANGED).setPackage(LAUNCHER_PACKAGE)
        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
        .putExtra(LAUNCHER_ICONS, enabled(context, LAUNCHER_ICONS))
        .putExtra(APP_BUBBLES, enabled(context, APP_BUBBLES))
        .putExtra(WIDGET_EDIT, enabled(context, WIDGET_EDIT))
        .putExtra(LAUNCHER_PRESETS, enabled(context, LAUNCHER_PRESETS))
        .putExtra(LAUNCHER_SHAPE, LauncherIconShape.read(context).name());
    try { context.sendBroadcast(change); }
    catch (RuntimeException unavailable) { /* Older hosts listen on the provider. */ }
    context.getContentResolver().notifyChange(LAUNCHER_URI, null);
  }

  private CombinedQsSettings() {}
}

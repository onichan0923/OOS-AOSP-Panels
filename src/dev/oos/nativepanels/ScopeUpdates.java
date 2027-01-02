package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import dev.oos.nativepanels.RootRestart.Host;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** Track the code each optional process last had a chance to load. A new APK
 * or an LSPosed grant by itself isn't a reason to restart an unrelated host. */
final class ScopeUpdates {
  private static final String BOOT = "revision_boot";
  record Feature(Host host, String setting, String revision) {
    String key() { return "revision." + host.process + "." + setting; }
  }

  static final List<Feature> FEATURES = List.of(
      new Feature(Host.LAUNCHER, CombinedQsSettings.WIDGET_EDIT, BuildConfig.WIDGET_EDIT_REVISION),
      new Feature(Host.LAUNCHER, CombinedQsSettings.LOCK_WIDGETS, BuildConfig.WIDGET_PICKER_REVISION),
      new Feature(Host.LAUNCHER, CombinedQsSettings.APP_BUBBLES, BuildConfig.BUBBLES_REVISION),
      new Feature(Host.LAUNCHER, CombinedQsSettings.LAUNCHER_ICONS, BuildConfig.ICONS_REVISION),
      new Feature(Host.SCREENSHOT, CombinedQsSettings.SCREENSHOT, BuildConfig.SCREENSHOT_REVISION),
      new Feature(Host.SHARE, CombinedQsSettings.SHARE_SHEET, BuildConfig.SHARE_REVISION),
      new Feature(Host.SETTINGS, AppInfoOpenSettingsProvider.KEY, BuildConfig.APP_INFO_REVISION),
      new Feature(Host.SETTINGS, CombinedQsSettings.BLUETOOTH_DETAILS, BuildConfig.BLUETOOTH_REVISION),
      new Feature(Host.WIRELESS, CombinedQsSettings.BLUETOOTH_DETAILS, BuildConfig.BLUETOOTH_REVISION),
      new Feature(Host.GOOGLE_PERMISSION, CombinedQsSettings.PERMISSION_DIALOG, BuildConfig.PERMISSION_REVISION),
      new Feature(Host.ANDROID_PERMISSION, CombinedQsSettings.PERMISSION_DIALOG, BuildConfig.PERMISSION_REVISION),
      new Feature(Host.NETWORK, VpnSuggestionHook.KEY, BuildConfig.NETWORK_REVISION));

  private final SharedPreferences versions;
  private final Context app;

  ScopeUpdates(Context context) {
    app = context.getApplicationContext();
    versions = app.getSharedPreferences(HostRestarts.PREFS, Context.MODE_PRIVATE);
    int boot = Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    boolean first = !versions.contains(BOOT);
    boolean newBoot = versions.getInt(BOOT, boot) != boot;
    boolean loaded = (first || newBoot) && installedBeforeBoot(app);
    // Upgrades from builds without optional fingerprints include the new
    // Quickstep edit path. Seed that feature as stale only on an existing install.
    boolean legacy = first && !loaded && app.getSharedPreferences("update_restart_prompt", 0)
        .contains("seen_system_ui_revision");
    var editor = versions.edit();
    for (Feature feature : FEATURES) {
      if (!loaded && versions.contains(feature.key())) continue;
      boolean oldEdit = legacy && feature.setting.equals(CombinedQsSettings.WIDGET_EDIT)
          && enabled(feature);
      editor.putString(feature.key(), oldEdit ? "legacy" : feature.revision);
    }
    if (first || newBoot) editor.putInt(BOOT, boot);
    editor.apply();
  }

  private static boolean installedBeforeBoot(Context app) {
    try {
      long updated = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).lastUpdateTime;
      return updated <= System.currentTimeMillis() - SystemClock.elapsedRealtime();
    } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException ignored) {
      return false;
    }
  }

  private boolean enabled(Feature feature) {
    return CombinedQsSettings.enabled(app, feature.setting)
        || (feature.setting.equals(CombinedQsSettings.LAUNCHER_ICONS)
            && LauncherIconShape.read(app) != LauncherIconShape.SYSTEM);
  }

  // Merge changes with existing scope/setup reminders, then revalidate the full
  // set against the current grants, including when the user confirms a restart.
  void collectPending(Set<Host> result, Supplier<List<String>> grants, PermissionControllerHost permission) {
    for (Feature feature : FEATURES) {
      if (feature.revision.equals(versions.getString(feature.key(), null)) || !enabled(feature)) continue;
      if (feature.setting.equals(CombinedQsSettings.PERMISSION_DIALOG)
          && (permission == null || !permission.packageName.equals(feature.host.process))) continue;
      result.add(feature.host);
    }
    if (!result.isEmpty()) {
      List<String> allowed = grants.get();
      result.removeIf(host -> !allowed.contains(host.process));
    }
  }

  static void applied(SharedPreferences.Editor editor, Collection<String> hosts) {
    for (Feature feature : FEATURES)
      if (hosts.contains(feature.host.process)) editor.putString(feature.key(), feature.revision);
  }

  void applied(Collection<String> hosts) {
    var editor = versions.edit();
    applied(editor, hosts);
    editor.apply();
  }
}

package dev.oos.nativepanels;

import android.app.Application;

/** Owns the process-wide framework connection without retaining a settings Activity. */
public final class PanelApplication extends Application {
  private final ScopeServiceConnection scopeService = new ScopeServiceConnection();
  private SettingsPublisher publisher;
  private PermissionDialogScope permissionScope;
  private BluetoothDetailsScope bluetoothDetailsScope;
  private OptionalSettingsScope launcherScope, screenshotScope, frameworkScope, shareScope, appInfoScope, vpnScope;

  @Override public void onCreate() {
    super.onCreate();
    publisher = new SettingsPublisher(CombinedQsSettings.settings(this));
    scopeService.listen(publisher);
  }

  SettingsPublisher publisher() { return publisher; }

  OptionalSettingsScope vpnScope() {
    if (vpnScope == null) {
      // Changing this switch never restarts Network services. Only the manual menu can do that.
      vpnScope = new OptionalSettingsScope(this, VpnSuggestionHook.KEY,
          java.util.List.of(VpnSuggestionHook.PACKAGE), null, false);
      vpnScope.connect();
    }
    return vpnScope;
  }

  OptionalSettingsScope appInfoScope() {
    if (appInfoScope == null) {
      appInfoScope = new OptionalSettingsScope(this, AppInfoOpenSettingsProvider.KEY,
          java.util.List.of(BluetoothDetailsSettings.SETTINGS_PACKAGE),
          OptionalSettingsScope.background("AppInfoSettingsRestart", RootRestart::restartSettings), false);
      appInfoScope.connect();
    }
    return appInfoScope;
  }

  OptionalSettingsScope shareScope() {
    if (shareScope == null) {
      shareScope = new OptionalSettingsScope(this, CombinedQsSettings.SHARE_SHEET,
          java.util.List.of(ShareSheetHook.PACKAGE),
          OptionalSettingsScope.background("ShareSheetRestart", RootRestart::restartShareSheet), false);
      shareScope.connect();
    }
    return shareScope;
  }

  OptionalSettingsScope screenshotScope() {
    if (screenshotScope == null) {
      screenshotScope = new OptionalSettingsScope(this, CombinedQsSettings.SCREENSHOT,
          java.util.List.of(ScreenshotPreview.PACKAGE),
          OptionalSettingsScope.background("ScreenshotRestart", RootRestart::restartScreenshot), false);
      screenshotScope.connect();
    }
    return screenshotScope;
  }

  ScopeServiceConnection scopeService() { return scopeService; }

  OptionalSettingsScope frameworkScope() {
    if (frameworkScope == null) {
      // LSPosed names its System Framework row "system". Applying this grant needs a device reboot.
      frameworkScope = new OptionalSettingsScope(this, CombinedQsSettings.SYSTEM_ICON_MASK,
          java.util.List.of("system"), null, false);
      frameworkScope.connect();
    }
    return frameworkScope;
  }

  OptionalSettingsScope launcherScope() {
    if (launcherScope == null) {
      launcherScope = new OptionalSettingsScope(this, CombinedQsSettings.LAUNCHER_ICONS,
          java.util.List.of(LauncherIconRefresh.PACKAGE),
          OptionalSettingsScope.background("LauncherRestart", RootRestart::restartLauncher), false);
      launcherScope.connect();
    }
    return launcherScope;
  }

  BluetoothDetailsScope bluetoothDetailsScope() {
    if (bluetoothDetailsScope == null) {
      bluetoothDetailsScope = new BluetoothDetailsScope(this);
      bluetoothDetailsScope.connect();
    }
    return bluetoothDetailsScope;
  }

  PermissionDialogScope permissionScope() {
    if (permissionScope == null) {
      permissionScope = new PermissionDialogScope(this);
      permissionScope.connect();
    }
    return permissionScope;
  }
}

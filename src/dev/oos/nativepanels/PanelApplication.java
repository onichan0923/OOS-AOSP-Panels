package dev.oos.nativepanels;

import android.app.Application;

/** Owns the process-wide framework connection without retaining a settings Activity. */
public final class PanelApplication extends Application {
  private final ScopeServiceConnection scopeService = new ScopeServiceConnection();
  private PermissionDialogScope permissionScope;
  private BluetoothDetailsScope bluetoothDetailsScope;
  private OptionalSettingsScope launcherScope, screenshotScope;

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

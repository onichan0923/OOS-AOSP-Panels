package dev.oos.nativepanels;

import android.app.Application;

/** Entry points in scoped processes other than SystemUI. */
final class OptionalHostHooks {
  static void systemServer(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    SystemIconMaskHook.install(module, loader);
  }

  static void install(ModuleEntry module, String packageName, ClassLoader loader) {
    if (VpnSuggestionHook.PACKAGE.equals(packageName)) {
      module.installPart("vpn-suggestion", () -> VpnSuggestionHook.install(module, loader));
      return;
    }
    if (ShareSheetHook.PACKAGE.equals(packageName)) {
      module.installPart("sharesheet", () -> new ShareSheetHook().install(module, loader));
      return;
    }
    if (ScreenshotPreview.PACKAGE.equals(packageName)) {
      module.installPart("screenshot-preview", () -> ScreenshotPreview.install(module, loader));
      module.installPart("longshot-preview", () -> LongshotPreview.install(module, loader));
      module.installPart("screenshot-share", () -> ScreenshotShare.install(module, loader));
      return;
    }
    if (LauncherIconRefresh.PACKAGE.equals(packageName)) {
      if (LauncherIconRefresh.PACKAGE.equals(Application.getProcessName())) {
        module.installPart("launcher-widget-edit", () -> LauncherWidgetEdit.install(module, loader));
        module.installPart("launcher-widget-picker", () -> LauncherWidgetPicker.install(module, loader));
        module.installPart("launcher-bubbles", () -> BubbleShortcut.install(module, loader));
        module.installPart("launcher-icons", () -> LauncherIconRefresh.install(module, loader));
      }
      return;
    }
    PermissionControllerHost controller = PermissionControllerHost.forPackage(packageName);
    if (controller != null) {
      module.installPart("permission-dialogs", () -> new PermissionDialogHook(module, loader).install(controller));
      return;
    }
    if (BluetoothDetailsSettings.SETTINGS_PACKAGE.equals(packageName)) {
      module.installPart("app-info-open", () -> AppInfoOpenHook.install(module, loader));
      module.installPart("bluetooth-details-theme", () -> new BluetoothDetailsHook(module, loader).install());
      return;
    }
    if (BluetoothDetailsSettings.WIRELESS_PACKAGE.equals(packageName)) {
      module.installPart("wireless-bluetooth-details", () -> new WirelessBluetoothDetailsHook(module, loader).install());
      return;
    }
  }

  private OptionalHostHooks() {}
}

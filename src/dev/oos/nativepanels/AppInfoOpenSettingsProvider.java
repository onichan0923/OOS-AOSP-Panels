package dev.oos.nativepanels;

public final class AppInfoOpenSettingsProvider extends OptionalHostSettingsProvider {
  static final String KEY = "app_info_open";

  public AppInfoOpenSettingsProvider() {
    super(BluetoothDetailsSettings.SETTINGS_PACKAGE, KEY);
  }
}

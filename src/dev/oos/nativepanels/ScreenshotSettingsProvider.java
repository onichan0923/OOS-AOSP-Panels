package dev.oos.nativepanels;

public final class ScreenshotSettingsProvider extends OptionalHostSettingsProvider {
  public ScreenshotSettingsProvider() {
    super(ScreenshotPreview.PACKAGE, CombinedQsSettings.SCREENSHOT);
  }
}

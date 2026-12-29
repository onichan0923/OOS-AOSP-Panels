package dev.oos.nativepanels;

/** The settings index and the destinations it presents, in display order. */
enum SettingsPage {
  HOME(R.string.launcher_name),
  QUICK(R.string.section_quick, R.string.summary_quick, R.drawable.ic_combined_qs),
  LOCK(R.string.section_notifications, R.string.summary_notifications, R.drawable.ic_channels),
  PREVIEWS(R.string.section_previews, R.string.summary_previews, R.drawable.ic_screenshot),
  SYSTEM(R.string.section_system, R.string.summary_system, R.drawable.ic_baseline_devices_24),
  LAUNCHER(R.string.section_launcher, R.string.summary_launcher, R.drawable.ic_apps),
  ABOUT(R.string.section_about, R.string.summary_about, R.drawable.ic_app_info),
  DIAGNOSTICS(R.string.diagnostics);

  final int title, summary, icon;

  SettingsPage(int title) { this(title, 0, 0); }

  SettingsPage(int title, int summary, int icon) {
    this.title = title;
    this.summary = summary;
    this.icon = icon;
  }

  static SettingsPage restore(String name) {
    for (SettingsPage page : values()) if (page.name().equals(name)) return page;
    return HOME;
  }
}

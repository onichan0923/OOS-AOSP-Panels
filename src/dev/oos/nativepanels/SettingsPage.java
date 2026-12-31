package dev.oos.nativepanels;

/** The settings index and the destinations it presents, in display order. */
enum SettingsPage {
  HOME(R.string.launcher_name),
  QUICK(R.string.section_quick, R.string.summary_quick, R.drawable.ic_combined_qs,
      R.color.home_blue_icon, R.color.home_blue_background),
  LOCK(R.string.section_notifications, R.string.summary_notifications, R.drawable.ic_channels,
      R.color.home_pink_icon, R.color.home_pink_background),
  PREVIEWS(R.string.section_previews, R.string.summary_previews, R.drawable.ic_screenshot,
      R.color.home_green_icon, R.color.home_green_background),
  SYSTEM(R.string.section_system, R.string.summary_system, R.drawable.ic_baseline_devices_24,
      R.color.home_grey_icon, R.color.home_grey_background),
  LAUNCHER(R.string.section_launcher, R.string.summary_launcher, R.drawable.ic_apps,
      R.color.home_orange_icon, R.color.home_orange_background),
  ABOUT(R.string.section_about, R.string.summary_about, R.drawable.ic_app_info,
      R.color.home_purple_icon, R.color.home_purple_background),
  DIAGNOSTICS(R.string.diagnostics);

  final int title, summary, icon, iconColor, iconBackground;

  SettingsPage(int title) { this(title, 0, 0, 0, 0); }

  SettingsPage(int title, int summary, int icon, int iconColor, int iconBackground) {
    this.title = title;
    this.summary = summary;
    this.icon = icon;
    this.iconColor = iconColor;
    this.iconBackground = iconBackground;
  }

  static SettingsPage restore(String name) {
    for (SettingsPage page : values()) if (page.name().equals(name)) return page;
    return HOME;
  }
}

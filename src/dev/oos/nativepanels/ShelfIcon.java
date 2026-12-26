package dev.oos.nativepanels;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

/** AOSP SystemUI vectors. Only the three vendor-specific actions use Material Icons. */
enum ShelfIcon {
  SHARE(R.drawable.ic_screenshot_share), DEVICES(R.drawable.ic_baseline_devices_24),
  SCROLL(R.drawable.ic_screenshot_scroll), DELETE(R.drawable.ic_screenshot_delete),
  CLIPBOARD(R.drawable.ic_content_paste), CHEVRON(R.drawable.ic_chevron_end),
  SAVE(R.drawable.ic_bookmark_add), LOG(R.drawable.ic_bug_report), WALLET(R.drawable.ic_account_balance_wallet);

  static ApplicationInfo module;
  private final int id;
  ShelfIcon(int id) { this.id = id; }

  static Resources resources(Context host) {
    if (BuildConfig.APPLICATION_ID.equals(host.getPackageName())) return host.getResources();
    PackageManager pm = host.getPackageManager();
    try {
      // A running screenshot process can outlive an APK replacement. Its
      // original LSPosed ApplicationInfo still points to the deleted base.apk.
      return pm.getResourcesForApplication(BuildConfig.APPLICATION_ID);
    } catch (PackageManager.NameNotFoundException | SecurityException hidden) {
      // Some scoped hosts cannot look up the module by package name.
      if (module == null) throw new Resources.NotFoundException(BuildConfig.APPLICATION_ID);
    }
    try {
      return pm.getResourcesForApplication(module);
    } catch (PackageManager.NameNotFoundException missing) {
      throw new Resources.NotFoundException(BuildConfig.APPLICATION_ID);
    }
  }

  Drawable load(ShelfPalette p) {
    Drawable icon = p.resources().getDrawable(id, null).mutate();
    icon.setTint(p.foreground);
    return icon;
  }
}

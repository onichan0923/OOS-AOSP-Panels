package dev.oos.nativepanels;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/** Only these system packages can own the grant UI or be targeted by a restart. */
enum PermissionControllerHost {
  GOOGLE("com.google.android.permissioncontroller"),
  ANDROID("com.android.permissioncontroller");

  final String packageName;

  PermissionControllerHost(String packageName) {
    this.packageName = packageName;
  }

  static PermissionControllerHost forPackage(String name) {
    if (GOOGLE.packageName.equals(name)) return GOOGLE;
    if (ANDROID.packageName.equals(name)) return ANDROID;
    return null;
  }

  static boolean systemApp(ApplicationInfo app) {
    return (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
  }

  private boolean installed(PackageManager pm) {
    try {
      ApplicationInfo app = pm.getApplicationInfo(packageName, 0);
      return app.enabled && systemApp(app);
    } catch (PackageManager.NameNotFoundException | SecurityException missing) {
      return false;
    }
  }

  static PermissionControllerHost detect(PackageManager pm) {
    boolean google = GOOGLE.installed(pm);
    boolean android = ANDROID.installed(pm);
    if (google != android) return google ? GOOGLE : ANDROID;
    if (!google) return null;
    // Both are installed. Only a resolved grant activity can disambiguate them.
    try {
      ResolveInfo grant = pm.resolveActivity(new Intent("android.content.pm.action.REQUEST_PERMISSIONS"),
          PackageManager.MATCH_SYSTEM_ONLY);
      return grant == null || grant.activityInfo == null ? null : forPackage(grant.activityInfo.packageName);
    } catch (SecurityException unavailable) {
      return null;
    }
  }
}

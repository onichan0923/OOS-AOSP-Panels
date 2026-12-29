package dev.oos.nativepanels;

import static dev.oos.nativepanels.PermissionControllerHost.*;
import static org.junit.Assert.*;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PermissionControllerHostTest {
  private static PackageManager packages() {
    return RuntimeEnvironment.getApplication().getPackageManager();
  }

  static void install(PermissionControllerHost host) {
    install(host.packageName, ApplicationInfo.FLAG_SYSTEM, true);
  }

  private static ApplicationInfo install(String name, int flags, boolean enabled) {
    PackageInfo pkg = new PackageInfo();
    pkg.packageName = name;
    ApplicationInfo app = new ApplicationInfo();
    app.packageName = name;
    app.enabled = enabled;
    app.flags = flags;
    pkg.applicationInfo = app;
    Shadows.shadowOf(packages()).installPackage(pkg);
    return app;
  }

  @Test public void rejectsUnrelatedPackagesDisabledHostsAndNonSystemCopies() {
    assertNull(forPackage("com.oplus.securitypermission"));
    install("com.oplus.securitypermission", ApplicationInfo.FLAG_SYSTEM, true);
    install(GOOGLE.packageName, ApplicationInfo.FLAG_SYSTEM, false);
    install(ANDROID.packageName, 0, true);
    assertNull(detect(packages()));
    install(ANDROID.packageName, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP, true);
    assertSame(ANDROID, detect(packages()));
  }

  @Test public void selectsOneInstalledControllerWithoutConsultingLocale() {
    install(GOOGLE);
    assertSame(GOOGLE, detect(packages()));
    Shadows.shadowOf(packages()).removePackage(GOOGLE.packageName);
    install(ANDROID);
    assertSame(ANDROID, detect(packages()));
  }

  @Test public void requiresAResolvedGrantActivityWhenBothAreInstalled() {
    install(GOOGLE);
    ApplicationInfo android = install(ANDROID.packageName, ApplicationInfo.FLAG_SYSTEM, true);
    assertNull(detect(packages()));
    ResolveInfo resolved = new ResolveInfo();
    resolved.activityInfo = new ActivityInfo();
    resolved.activityInfo.applicationInfo = android;
    resolved.activityInfo.packageName = ANDROID.packageName;
    resolved.activityInfo.name = "GrantPermissionsActivity";
    Shadows.shadowOf(packages()).addResolveInfoForIntent(
        new Intent("android.content.pm.action.REQUEST_PERMISSIONS"), resolved);
    assertSame(ANDROID, detect(packages()));
  }
}

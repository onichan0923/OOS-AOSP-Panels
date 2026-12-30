package dev.oos.nativepanels;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** OPlus Network services' dedicated "Disconnect VPN and try again" suggestion. */
final class VpnSuggestionHook {
  static final String PACKAGE = "com.oplus.nas";
  static final String KEY = "hide_vpn_disconnect_suggestion";
  static final ComponentName DIALOG = new ComponentName(PACKAGE, PACKAGE + ".network.vpnmonitor.VpnMonitorDialogActivity");
  private static final Uri SETTINGS = Uri.parse("content://dev.oos.nativepanels.vpnsuggestion");

  static boolean supported(Context context) {
    try {
      var info = context.getPackageManager().getActivityInfo(DIALOG, 0);
      return !info.exported && (info.applicationInfo.flags
          & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    } catch (PackageManager.NameNotFoundException | SecurityException unavailable) {
      return false;
    }
  }

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> dialog = Class.forName(DIALOG.getClassName(), false, loader);
    if (!Activity.class.isAssignableFrom(dialog)) return;
    Method create = dialog.getDeclaredMethod("onCreate", Bundle.class);
    if (create.getReturnType() != void.class) return;
    module.hook(create).setId("native-panels:vpn-suggestion")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          afterCreate(module, (Activity)chain.getThisObject());
          return result;
        });
  }

  static void afterCreate(XposedInterface module, Activity activity) {
    if (!DIALOG.equals(activity.getComponentName()) || activity.isFinishing() || activity.isDestroyed()) return;
    Bundle state = HostPreferences.read(HostPreferences.open(module), activity, SETTINGS, KEY);
    // 17.0.20 posts the COUI dialog to the decor view and checks isFinishing()
    // before showing it. Cancel just dismisses the dialog and finishes this activity.
    if (state != null && state.getBoolean(KEY)) activity.finish();
  }

  private VpnSuggestionHook() {}
}

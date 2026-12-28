package dev.oos.nativepanels;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** ColorOS 17 Settings binds the Open label, icon and launchApplication callback in
 * displayPreference, then hides that same view in performOpenButton on global ROMs. */
final class AppInfoOpenHook {
  private static final Uri SETTINGS = Uri.parse("content://dev.oos.nativepanels.appinfo");
  private static final String KEY = AppInfoOpenSettingsProvider.KEY;

  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> feature = Class.forName("com.oplus.settings.feature.appmanager.AppInfoFeature", false, loader);
    Class<?> controller = Class.forName("com.android.settings.applications.appinfo.AppButtonsPreferenceController",
        false, loader);
    Method bind = feature.getDeclaredMethod("performOpenButton", Intent.class, controller);
    Field open = Reflect.field(feature, "mOpenButton");
    if (bind.getReturnType() != boolean.class || !TextView.class.isAssignableFrom(open.getType())) return;
    module.hook(bind).setId("native-panels:app-info-open")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(afterBind(module, open));
  }

  static XposedInterface.Hooker afterBind(XposedInterface module, Field open) {
    return chain -> {
      Object result = chain.proceed();
      // Use the controller's actual launch intent for this user. Archive and
      // Restore have a separate view and are refreshed independently afterwards.
      if (Boolean.TRUE.equals(result) && chain.getArg(0) instanceof Intent
          && open.get(chain.getThisObject()) instanceof TextView button
          && button.getVisibility() == View.GONE && button.isEnabled() && button.hasOnClickListeners()) {
        Bundle state = HostPreferences.read(HostPreferences.open(module), button.getContext(), SETTINGS, KEY);
        if (state != null && state.getBoolean(KEY)) button.setVisibility(View.VISIBLE);
      }
      return result;
    };
  }
}

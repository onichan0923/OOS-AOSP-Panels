package dev.oos.nativepanels;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** Screenshot 17.11.10 uses Gallery for some CN devices, with a built-in system chooser fallback. */
final class ScreenshotShare {
  static void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    Class<?> gallery = Class.forName(ScreenshotPreview.PACKAGE + ".brand.gallery.GalleryUtilsCommonImpl",
        false, loader);
    Method send = gallery.getDeclaredMethod("obtainSendActionIntent", Context.class);
    if (send.getReturnType() != Intent.class) return;
    module.hook(send).setId("native-panels:screenshot-share")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (!(result instanceof Intent target) || !(chain.getArg(0) instanceof Context context))
            return result;
          return select(module, context, target);
        });
  }

  static Intent select(XposedInterface module, Context context, Intent target) {
    if (!"com.coloros.gallery3d".equals(target.getPackage())
        || !("oplus.intent.action.SCREENSHOT_GALLERY_SHARE".equals(target.getAction())
          || "oplus.intent.action.GALLERY_SHARE".equals(target.getAction()))) return target;
    Bundle settings = HostPreferences.read(HostPreferences.open(module), context,
        CombinedQsSettings.SCREENSHOT_URI, CombinedQsSettings.SCREENSHOT, CombinedQsSettings.SHARE_SHEET);
    // Returning null here lets Screenshot build its own ACTION_CHOOSER, including the original
    // URI grants and post-share actions. Never start a second activity or handle the image.
    return settings != null && settings.getBoolean(CombinedQsSettings.SHARE_SHEET) ? null : target;
  }

  private ScreenshotShare() {}
}

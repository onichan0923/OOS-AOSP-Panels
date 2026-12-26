package dev.oos.nativepanels;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Rect;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/** Match only the framework's localized clipboard access notice for the two sync services. */
final class ClipboardSyncToasts {
  private static final String[] SERVICES = {"com.oplus.appplatform", "com.microsoftsdk.crossdeviceservicebroker"};
  private final AtomicInteger hidden = new AtomicInteger();
  boolean ready;

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> factory = runtime.type("com.oplus.systemui.toast.OplusToastFactory");
    Method create = factory.getDeclaredMethod("createToast", Context.class, CharSequence.class, String.class,
        int.class, int.class, runtime.type("com.oplus.systemui.common.helper.ResponsiveUIModelHelper"));
    Method view = create.getReturnType().getMethod("getView");
    if (!View.class.isAssignableFrom(view.getReturnType())) return;
    runtime.module.hook(create).setId("native-panels:clipboard-sync-toast")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object toast = chain.proceed();
          if (toast != null && runtime.enabled(Protocol.CLIPBOARD_TOAST)
              && chain.getArg(0) instanceof Context context && chain.getArg(1) instanceof CharSequence text
              && matches(context, (String) chain.getArg(2), text) && view.invoke(toast) instanceof View root && root.getParent() == null) {
            hide(root);
            hidden.incrementAndGet();
          }
          return toast;
        });
    ready = true;
  }

  static boolean matches(Context context, String sender, CharSequence text) {
    if (!"android".equals(sender) || text == null) return false;
    // ClipboardService passes a formatted label, not the reader's package.
    // Resolve it just as the service does, including package-name-only labels.
    Resources res = context.getResources();
    int id = res.getIdentifier("pasted_from_clipboard", "string", "android");
    if (id == 0) return false;
    PackageManager pm = context.getPackageManager();
    for (String pkg : SERVICES) {
      try {
        CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
        if (label != null && label.length() > 0 && res.getString(id, label).contentEquals(text)) return true;
      } catch (PackageManager.NameNotFoundException absent) {
        // The other service can still be present.
      }
    }
    return false;
  }

  static void hide(View root) {
    // Preserve the presenter's queue, callbacks and window-token cleanup. A
    // zero clip also survives OOS's visibility and alpha entrance animations.
    root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    root.setClipBounds(new Rect());
    root.setVisibility(View.INVISIBLE);
  }

  String report() { return "Clipboard sync toasts: hook=" + ready + " hidden=" + hidden.get(); }
}

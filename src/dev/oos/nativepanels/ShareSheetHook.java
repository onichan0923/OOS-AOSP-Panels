package dev.oos.nativepanels;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** ColorOS 17's ChooserActivity always inflates chooser_grid_scrollable_preview.
 * isOriginUi() only selects a theme that still inherits Theme.DeviceDefault.Chooser.Oplus.
 * Leave the activity, its launch identity, adapters and all share data with Android. */
final class ShareSheetHook {
  static final String PACKAGE = "com.android.intentresolver";
  private static final Uri SETTINGS = Uri.parse("content://dev.oos.nativepanels.sharesheet");
  private final WeakHashMap<Activity, ShareSheetStyle> sheets = new WeakHashMap<>();

  static boolean isShare(Intent request) {
    if (request == null || !Intent.ACTION_CHOOSER.equals(request.getAction())) return false;
    try {
      Intent target = Build.VERSION.SDK_INT >= 33
          ? request.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
          : request.getParcelableExtra(Intent.EXTRA_INTENT);
      return target != null && (Intent.ACTION_SEND.equals(target.getAction())
          || Intent.ACTION_SEND_MULTIPLE.equals(target.getAction()));
    } catch (RuntimeException malformed) {
      return false;
    }
  }

  private static Activity owner(Context context) {
    while (context instanceof ContextWrapper wrapper) {
      if (context instanceof Activity activity) return activity;
      Context base = wrapper.getBaseContext();
      if (base == context) break;
      context = base;
    }
    return null;
  }

  void install(ModuleEntry module, ClassLoader loader) throws ReflectiveOperationException {
    if (Build.VERSION.SDK_INT < 34) return;
    Class<?> chooser = Class.forName(PACKAGE + ".ChooserActivity", false, loader);
    Class<?> drawer = Class.forName(PACKAGE + ".widget.ResolverDrawerLayout", false, loader);
    Method inflate = drawer.getDeclaredMethod("onFinishInflate");
    Field blur = Reflect.optionalField(drawer, "mMaterialBlurEnable");
    Field content = Reflect.optionalField(drawer, "mContentLayout");
    if (!Activity.class.isAssignableFrom(chooser) || !ViewGroup.class.isAssignableFrom(drawer))
      throw new NoSuchMethodException("Unknown resolver drawer");

    module.installPart("share-preview", () -> {
      Method preview = chooser.getDeclaredMethod("updateStickyContentPreview");
      module.hook(preview).setId("native-panels:share-preview")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            Activity host = (Activity)chain.getThisObject();
            ShareSheetStyle style = sheets.get(host);
            if (style != null) style.preview(host.getWindow().getDecorView());
            return result;
          });
    });

    module.hook(inflate).setId("native-panels:share-drawer")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          ViewGroup view = (ViewGroup)chain.getThisObject();
          Activity host = owner(view.getContext());
          if (!chooser.isInstance(host) || !isShare(host.getIntent())) return result;
          Object candidate = content == null ? null : content.get(view);
          if (!(candidate instanceof LinearLayout)) candidate = ShareSheetStyle.find(view, "content_layout");
          if (!(candidate instanceof LinearLayout sheet) || sheet.getParent() != view
              || ShareSheetStyle.find(sheet, "chooser_scrollable_container") == null) return result;
          Bundle settings = HostPreferences.read(HostPreferences.open(module), host, SETTINGS, CombinedQsSettings.SHARE_SHEET);
          if (settings == null || !settings.getBoolean(CombinedQsSettings.SHARE_SHEET)) return result;
          ShareSheetStyle style = new ShareSheetStyle(host);
          // The drawer registers a blur callback on attach that replaces its background.
          // Disable that callback on this drawer only, before it is attached.
          if (blur != null && blur.getType() == boolean.class && !java.lang.reflect.Modifier.isStatic(blur.getModifiers()))
            blur.setBoolean(view, false);
          style.surface(sheet);
          sheets.put(host, style);
          return result;
        });

    module.installPart("share-labels", () -> {
      Class<?> names = Class.forName(PACKAGE + ".utils.ResolverItemNameUtil", false, loader);
      Class<?> item = Class.forName(PACKAGE + ".widget.OplusItem", false, loader);
      Method bind = names.getDeclaredMethod("updateResolverItemName", TextView.class, TextView.class,
          item, boolean.class, boolean.class, boolean.class, boolean.class);
      module.hook(bind).setId("native-panels:share-labels")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (chain.getArg(0) instanceof TextView primary) {
              ShareSheetStyle style = sheets.get(owner(primary.getContext()));
              if (style != null) style.labels(primary, (TextView)chain.getArg(1));
            }
            return result;
          });
    });
  }
}

package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Observe COE's live notification hook through the section label and follow its palette. */
final class NotificationFooterColors {
  private static final String HOOK = "one.dot.couiexpressive.hooks.systemui.NotificationHook";
  private WeakReference<Object> source = new WeakReference<>(null);
  private WeakReference<View> target = new WeakReference<>(null);
  private Method refresh;
  private Field[] buttons;
  private volatile Tint applied;

  Object notificationHook() { return source.get(); }

  void install(PanelRuntime runtime, Class<?> footer, Field... fields) throws ReflectiveOperationException {
    Class<?> header = runtime.type("com.android.systemui.statusbar.notification.stack.SectionHeaderView");
    Field label = Reflect.field(header, "mLabelView");
    Method inflate = header.getDeclaredMethod("onFinishInflate");
    Method update;
    try { update = footer.getDeclaredMethod("updateColors"); }
    catch (NoSuchMethodException renamed) { update = footer.getDeclaredMethod("updateColors$1"); }
    update.setAccessible(true);
    buttons = fields;
    runtime.module.hook(update).setId("native-panels:footer-colors")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          if (target.get() == chain.getThisObject()) apply((View)chain.getThisObject());
          return result;
        });
    runtime.module.hook(inflate).setId("native-panels:footer-palette")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          // Let all after-inflate callbacks finish, regardless of module load order.
          if (label.get(chain.getThisObject()) instanceof TextView text)
            runtime.main.post(() -> observe(text));
          return result;
        });
    refresh = update;
  }

  // COE installs a TextWatcher on the section label. Its captured owner carries the
  // current notification choices. No cross-module preference files or version checks.
  static Object findSource(TextView label) throws ReflectiveOperationException {
    Object watchers = Reflect.field(TextView.class, "mListeners").get(label);
    if (watchers instanceof Iterable<?> listeners) {
      for (Object watcher : listeners) {
        if (watcher == null || !watcher.getClass().getName().startsWith(HOOK + "$")) continue;
        for (Field field : watcher.getClass().getDeclaredFields()) {
          if (!Modifier.isStatic(field.getModifiers()) && HOOK.equals(field.getType().getName())) {
            field.setAccessible(true);
            return field.get(watcher);
          }
        }
      }
    }
    return null;
  }

  private void observe(TextView label) {
    try {
      Object hook = findSource(label);
      if (hook == null || hook == source.get()) return;
      source = new WeakReference<>(hook);
      View footer = target.get();
      if (footer != null) apply(footer);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // The original SystemUI colors are already in place.
    }
  }

  void bind(View footer) {
    if (refresh == null) return;
    View previous = target.get();
    target = new WeakReference<>(footer);
    try {
      if (previous != null && previous != footer && applied != null) refresh.invoke(previous);
      if (footer == null) applied = null;
      else if (previous == footer && applied != null) refresh.invoke(footer);
      else apply(footer);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      applied = null;
    }
  }

  record Tint(String name, int color, int alpha) {}

  static Tint resolve(Context context, Object hook) {
    if (hook == null) return null;
    try {
      boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          == Configuration.UI_MODE_NIGHT_YES;
      String prefix = night ? "notificationDark" : "notificationLight";
      Class<?> type = hook.getClass();
      boolean custom = Reflect.field(type, "enableCustomNotificationMonetBackground").getBoolean(hook);
      String name = custom ? (String)Reflect.field(type, prefix + "MonetColor").get(hook)
          : night ? "system_surface_container_dark" : "system_surface_container_light";
      if (name == null || !name.startsWith("system_")) return null;
      int id = context.getResources().getIdentifier(name, "color", "android");
      if (id == 0) return null;
      Field opacity = Reflect.optionalField(type, prefix + "SurfaceAlpha");
      int alpha = opacity == null ? -1 : Math.max(0, Math.min(255, opacity.getInt(hook)));
      return new Tint(name, context.getColor(id), alpha);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return null;
    }
  }

  private void apply(View footer) {
    applied = null;
    Tint tint = resolve(footer.getContext(), source.get());
    if (tint == null) return;
    try {
      View[] views = new View[buttons.length];
      for (int i = 0; i < buttons.length; i++) views[i] = (View)buttons[i].get(footer);
      if (tint(tint, views)) applied = tint;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Keep the system style if this ROM changed its footer layout.
    }
  }

  static boolean tint(Tint tint, View... views) {
    if (tint == null) return false;
    for (View view : views) if (view == null || view.getBackground() == null) return false;
    // Match FooterView.updateColors: preserve button shapes, ripples, text and icon tints.
    var filter = new PorterDuffColorFilter(tint.color() | Color.BLACK, PorterDuff.Mode.SRC_ATOP);
    for (View view : views) {
      Drawable background = view.getBackground().mutate();
      background.setColorFilter(filter);
      if (tint.alpha() >= 0) background.setAlpha(tint.alpha());
    }
    return true;
  }

  String status() {
    Tint tint = applied;
    return tint == null ? "system" : "COE/" + tint.name() + (tint.alpha() < 0 ? "" : "/" + tint.alpha());
  }
}

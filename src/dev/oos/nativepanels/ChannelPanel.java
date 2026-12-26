package dev.oos.nativepanels;

import android.app.Dialog;
import android.app.KeyguardManager;
import android.app.NotificationChannel;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.view.HapticFeedbackConstants;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/** Runs on the posted, policy-checked OOS row action before its popup animation starts. */
final class ChannelPanel {
  private static final String ROW = "com.android.systemui.statusbar.notification.row.";
  private static final String MENU =
      "com.oplus.systemui.notification.row.menupanel.OplusNotificationPopupMenuImpl";
  private final PanelRuntime r;
  private WeakReference<Dialog> active = new WeakReference<>(null);
  private String hook = "unavailable";
  private String last = "none";
  private int presses;

  ChannelPanel(PanelRuntime r) {
    this.r = r;
  }

  // R8 regenerates the lambda name and may renumber the completion on each SystemUI build.
  // Match only the unique posted action, downstream of tryShowPopupMenu's policy checks.
  static Method popupAction(Class<?> menu, Class<?> row) throws NoSuchMethodException {
    Method match = null;
    for (Method m : menu.getDeclaredMethods()) {
      if (!Modifier.isStatic(m.getModifiers()) || !m.getName().startsWith("$r8$lambda$")
          || m.getParameterCount() != 4) continue;
      Class<?>[] p = m.getParameterTypes();
      if (p[0] != row || p[1] != menu || p[2] != boolean.class
          || !(p[3].getName().startsWith(menu.getName() + "$$ExternalSyntheticLambda")
              || p[3].getName().equals("kotlin.jvm.functions.Function0"))) continue;
      Class<?> result = m.getReturnType();
      if (result != void.class && result != Object.class && !result.getName().equals("kotlin.Unit")) continue;
      try {
        if (Modifier.isStatic(p[3].getDeclaredMethod("invoke").getModifiers())) continue;
      } catch (NoSuchMethodException absent) { continue; }
      if (match != null) throw new NoSuchMethodException("Ambiguous notification popup actions");
      match = m;
    }
    if (match == null) throw new NoSuchMethodException("No compatible notification popup action");
    return match;
  }

  void install() throws Throwable {
    Method action = popupAction(r.type(MENU), r.type(ROW + "ExpandableNotificationRow"));
    r.module.hook(action).setId("native-panels:notification-channel")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c -> {
          if (!Boolean.TRUE.equals(c.getArg(2)) || Looper.myLooper() != Looper.getMainLooper()
              || !(c.getArg(0) instanceof View row) || c.getArg(3) == null || !tryShow(row)) return c.proceed();
          // The original completion resets the exposed swipe menu and shade overscroll.
          return Reflect.call(c.getArg(3), "invoke");
        });
    hook = action.getName();
    r.channelsHook = true;
    // ART can inline the action into the posted Function0.invoke on the original OOS layout.
    try {
      r.module.deoptimize(r.type(MENU + "$$ExternalSyntheticLambda1").getDeclaredMethod("invoke"));
    } catch (ReflectiveOperationException | LinkageError ignored) {
      // Other builds may use a different caller. The installed hook remains valid.
    }
  }

  String report() {
    return "Notification channels: hook=" + hook + " enabled=" + r.enabled("channels")
        + " presses=" + presses + " last=" + last;
  }

  boolean tryShow(View row) {
    presses++;
    if (!r.enabled("channels")) return skip("disabled");
    if (r.locked()) return skip("locked");
    try {
      return show(row);
    } catch (Throwable error) {
      // A stale row or an unavailable editor must not disable all subsequent long presses.
      last = "fallback " + error.getClass().getSimpleName();
      r.recordFailure("channels", error);
      return false;
    }
  }

  private boolean skip(String reason) {
    last = reason;
    return false;
  }

  private boolean show(View row) throws Throwable {
    if (!row.isAttachedToWindow()) return skip("detached");
    if ((Boolean) Reflect.get(row, "mShowingPublic")) return skip("redacted");
    if ((Boolean) Reflect.call(row, "isSummaryWithChildren")) return skip("summary");
    Object entry = Reflect.call(row, "getEntry");
    if (entry == null || !(Boolean) Reflect.get(entry, "mBlockable")) return skip("restricted");
    StatusBarNotification sbn = (StatusBarNotification) Reflect.call(entry, "getSbn");
    NotificationChannel channel = (NotificationChannel) Reflect.call(entry, "getChannel");
    if (sbn == null || channel == null) return skip("missing channel");
    int uid = (Integer) Reflect.call(sbn, "getUid");
    String pkg = sbn.getPackageName();
    UserHandle user = sbn.getUser();
    if (uid < 0 || !UserHandle.getUserHandleForUid(uid).equals(user)) return skip("user mismatch");
    Context context = (Context) Reflect.invoke(
        Reflect.method(Context.class, "createContextAsUser", UserHandle.class, int.class),
        row.getContext(), user, 0);
    if (context.getSystemService(KeyguardManager.class).isDeviceLocked()) return skip("profile locked");
    PackageManager pm = context.getPackageManager();
    ApplicationInfo info;
    try {
      info = pm.getApplicationInfo(pkg, 0);
    } catch (PackageManager.NameNotFoundException removed) {
      return skip("removed");
    }
    if (info.uid != uid) return skip("uid mismatch");
    Dialog previous = active.get();
    if (previous != null && previous.isShowing()) return true;
    // The ROM singleton retains proposed edits after Back. Use fresh edit state for every row.
    Object base = r.provider("channelEditorDialogControllerProvider");
    Class<?> builder = r.type(ROW + "ChannelEditorDialog$Builder");
    Object editor = base.getClass().getConstructor(
        r.type("com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor"),
        r.type("android.app.INotificationManager"), builder).newInstance(
            Reflect.get(base, "shadeDialogContextInteractor"), Reflect.get(base, "noMan"),
            builder.getConstructor().newInstance());
    Class<?> listener = r.type(ROW + "NotificationInfo$OnSettingsClickListener");
    Object guts = r.provider("notificationGutsManagerProvider");
    Method settings = Reflect.method(guts.getClass(), "startAppNotificationSettingsActivity",
        String.class, int.class, NotificationChannel.class, r.type(ROW + "ExpandableNotificationRow"));
    Object callback = Proxy.newProxyInstance(r.loader, new Class<?>[]{listener}, (proxy, method, args) -> {
      switch (method.getName()) {
        case "onClick":
          if (!r.locked() && !context.getSystemService(KeyguardManager.class).isDeviceLocked()
              && ((Integer) args[1]) == uid) {
            try {
              Reflect.invoke(settings, guts, pkg, uid, args[0], row);
            } catch (Throwable error) {
              r.recordFailure("channels", error);
            }
          }
          return null;
        case "hashCode": return System.identityHashCode(proxy);
        case "equals": return proxy == args[0];
        case "toString": return "Notification channel settings";
        default: throw new UnsupportedOperationException(method.getName());
      }
    });
    Reflect.invoke(Reflect.method(editor.getClass(), "prepareDialogForApp", String.class,
        String.class, int.class, NotificationChannel.class, Drawable.class, listener), editor,
        info.loadLabel(pm).toString(), pkg, uid, channel, info.loadIcon(pm), callback);
    Dialog dialog = (Dialog) Reflect.get(editor, "dialog");
    dialog.show();
    active = new WeakReference<>(dialog);
    last = "shown";
    // The OEM popup performs (LONG_PRESS, FLAG_IGNORE_VIEW_SETTING) on this same row.
    try {
      row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS,
          HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
    } catch (RuntimeException error) {
      r.note(R.string.haptic_error, error.getClass().getSimpleName());
    }
    r.note(R.string.channels_open);
    return true;
  }
}

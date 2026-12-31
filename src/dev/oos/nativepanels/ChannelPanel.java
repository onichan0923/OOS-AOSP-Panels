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
import java.util.Arrays;

/** Opens inline controls or, on older ROMs, the channel editor after OOS approves the menu. */
final class ChannelPanel {
  private static final int USER_ALL = -1;
  private static final String ROW = "com.android.systemui.statusbar.notification.row.";
  static final String MENUS = "com.oplus.systemui.notification.row.menupanel.";
  private static final String MENU = MENUS + "OplusNotificationPopupMenuImpl";
  private final PanelRuntime r;
  private final NotificationControls controls;
  private ChannelOverlay overlay;
  private WeakReference<Dialog> active = new WeakReference<>(null);
  private String hook = "unavailable";
  private String installError = "";
  private String last = "none";
  private int presses;

  ChannelPanel(PanelRuntime r) {
    this.r = r;
    controls = new NotificationControls(r);
  }

  interface Route {}
  record PopupAction(Method method, int row, int longPress, int completion) implements Route {}

  // Only the posted action after tryShowPopupMenu's policy checks carries all four
  // captures. Compiler-generated names and the capture order can change independently.
  static PopupAction popupAction(Class<?> menu, Class<?> row) throws NoSuchMethodException {
    PopupAction match = null;
    Method[] methods = menu.getDeclaredMethods();
    for (Method method : methods) {
      String name = method.getName();
      if (!Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 4
          || !(name.startsWith("$r8$lambda$") || name.startsWith("tryShowPopupMenu$lambda$"))) continue;
      Class<?> result = method.getReturnType();
      if (result != void.class && result != Object.class && !result.getName().equals("kotlin.Unit")) continue;
      var params = Arrays.asList(method.getParameterTypes());
      int rowIndex = params.indexOf(row), menuIndex = params.indexOf(menu), flagIndex = params.indexOf(boolean.class);
      if (rowIndex < 0 || menuIndex < 0 || flagIndex < 0) continue;
      int doneIndex = 0;
      while (doneIndex == rowIndex || doneIndex == menuIndex || doneIndex == flagIndex) doneIndex++;
      Class<?> done = params.get(doneIndex);
      if (!done.getName().startsWith(menu.getName() + "$$ExternalSyntheticLambda")
          && !done.getName().equals("kotlin.jvm.functions.Function0")) continue;
      try {
        if (Modifier.isStatic(done.getDeclaredMethod("invoke").getModifiers())) continue;
      } catch (NoSuchMethodException absent) { continue; }
      if (match != null) throw new NoSuchMethodException("Ambiguous notification pop-up actions" + signatures(methods, row));
      match = new PopupAction(method, rowIndex, flagIndex, doneIndex);
    }
    if (match == null) throw new NoSuchMethodException("No compatible notification pop-up action" + signatures(methods, row));
    return match;
  }

  // On an unfamiliar ROM, include only the menu's method shapes. No notification data is read.
  private static String signatures(Method[] methods, Class<?> row) {
    StringBuilder out = new StringBuilder();
    for (Method m : methods) {
      Class<?>[] parameters = m.getParameterTypes();
      if (!m.getName().contains("PopupMenu") && !Arrays.asList(parameters).contains(row)) continue;
      out.append(' ').append(m.getName()).append('(');
      for (int i = 0; i < parameters.length; i++) {
        if (i != 0) out.append(',');
        out.append(parameters[i].getSimpleName());
      }
      out.append(")->").append(m.getReturnType().getSimpleName());
      if (out.length() >= 1000) break;
    }
    return out.toString();
  }

  static Route route(ChannelOverlay sessions, Class<?> menu, Class<?> row) throws NoSuchMethodException {
    try {
      return sessions.resolve(menu, row);
    } catch (ReflectiveOperationException | SecurityException | LinkageError incomplete) {
      // Some releases ship a session field before switching to the new menu.
      // Only fall back to the unique posted action after OOS policy checks.
      try { return popupAction(menu, row); }
      catch (NoSuchMethodException absent) {
        absent.addSuppressed(incomplete);
        throw absent;
      }
    }
  }

  void install() throws Throwable {
    Class<?> menu = r.type(MENU), row = r.type(ROW + "ExpandableNotificationRow");
    ChannelOverlay sessions = new ChannelOverlay(r);
    Route route = route(sessions, menu, row);
    if (route instanceof ChannelOverlay.Hooks resolved) {
      sessions.install(resolved);
      overlay = sessions;
      hook = "overlay-session";
    } else {
      PopupAction action = (PopupAction)route;
      installPostedAction(action);
      hook = action.method().getName();
    }
    controls.install(menu, row);
    installError = "";
    r.channelsHook = true;
  }

  private void installPostedAction(PopupAction action) {
    r.module.hook(action.method()).setId("native-panels:notification-channel")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c -> {
          if (!Boolean.TRUE.equals(c.getArg(action.longPress())) || Looper.myLooper() != Looper.getMainLooper()
              || !(c.getArg(action.row()) instanceof View row) || c.getArg(action.completion()) == null
              || !tryShow(row)) return c.proceed();
          // The original completion resets the exposed swipe menu and shade overscroll.
          return Reflect.call(c.getArg(action.completion()), "invoke");
        });
    // ART can inline the action into the posted Function0.invoke on the original OOS layout.
    try {
      r.module.deoptimize(r.type(MENU + "$$ExternalSyntheticLambda1").getDeclaredMethod("invoke"));
    } catch (ReflectiveOperationException | LinkageError ignored) {
      // Other builds may use a different caller. The installed hook remains valid.
    }
  }

  void installFailed(Throwable failure) {
    // Installation precedes Application.onCreate. Resources and the command receiver may not exist yet.
    installError = " install=" + failure;
  }

  String report() {
    return "hook=" + hook + " enabled=" + r.enabled("channels")
        + " presses=" + presses + " last=" + last + installError
        + (overlay == null ? "" : " overlay=" + overlay.stage) + " corners=" + controls.corners();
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

  // The ROM singleton retains proposed edits after Back. Isolate each notification.
  Object newEditor() throws Throwable {
    Object base = r.provider("channelEditorDialogControllerProvider");
    Class<?> builder = r.type(ROW + "ChannelEditorDialog$Builder");
    return base.getClass().getConstructor(
        r.type("com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor"),
        r.type("android.app.INotificationManager"), builder).newInstance(
            Reflect.get(base, "shadeDialogContextInteractor"), Reflect.get(base, "noMan"),
            builder.getConstructor().newInstance());
  }

  private boolean show(View row) throws Throwable {
    if (!row.isAttachedToWindow()) return skip("detached");
    if ((Boolean) Reflect.get(row, "mShowingPublic")) return skip("redacted");
    boolean summary = (Boolean) Reflect.call(row, "isSummaryWithChildren");
    Object entry = Reflect.call(row, "getEntry");
    if (entry == null) return skip("missing entry");
    StatusBarNotification sbn = (StatusBarNotification) Reflect.call(entry, "getSbn");
    NotificationChannel channel = (NotificationChannel) Reflect.call(entry, "getChannel");
    if (sbn == null || channel == null) return skip("missing channel");
    int uid = sbn.getUid();
    String pkg = sbn.getPackageName();
    // SystemUI resolves USER_ALL posts against the system user. Keep the original
    // SBN intact so the native controls can restrict settings for secondary users.
    boolean allUsers = sbn.getUserId() == USER_ALL;
    UserHandle user = allUsers ? UserHandle.getUserHandleForUid(0) : sbn.getUser();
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
    // Request feedback once, only after the action is accepted.
    // An ordinary summary expands the group. Bundles have their own inline controls.
    if (summary && !(Boolean) Reflect.get(row, "mIsBundle")) {
      if (!(Reflect.get(row, "mExpandClickListener") instanceof View.OnClickListener expand))
        return skip("summary");
      expand.onClick(row);
      longPressFeedback(row);
      last = "expand-group";
      return true;
    }
    Object guts = r.provider("notificationGutsManagerProvider");
    NotificationControls.Request request = null;
    String fallback = "unavailable";
    try {
      request = controls.prepare(guts, row, entry);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      fallback = unavailable.getClass().getSimpleName();
    }
    // A refusal must never fall through to the less restrictive dialog.
    if (request != null) return openInline(row, request);
    if (summary) return skip("summary");
    // NotificationInfo binds isBlockable() itself. The legacy editor has no
    // equivalent restricted mode and must never edit an all-users notification.
    if (allUsers || !(Boolean) Reflect.get(entry, "mBlockable")) return skip("restricted");
    Object editor = newEditor();
    Class<?> listener = r.type(ROW + "NotificationInfo$OnSettingsClickListener");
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
    last = "editor-" + fallback;
    longPressFeedback(row);
    r.note(R.string.channels_open);
    return true;
  }

  boolean openInline(View row, NotificationControls.Request request) throws Throwable {
    if (!request.show(row)) return skip("declined");
    // openGuts requests LONG_PRESS itself on rows with View haptics enabled.
    // OPlus normally mutes the View and requests feedback when its popup opens.
    if (!row.isHapticFeedbackEnabled()) longPressFeedback(row);
    last = "inline-" + request.type();
    return true;
  }

  private void longPressFeedback(View row) {
    try {
      Context user = r.currentUserContext(row.getContext());
      if (android.provider.Settings.System.getInt(user.getContentResolver(),
          android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0) return;
      if (!r.enabled(Protocol.OPLUS_HAPTICS)) {
        try {
          // Use the same player and token as ExpandableNotificationRowController.
          var api = QsHaptics.Api.resolve(r);
          Object token = api.play().getParameterTypes()[0].getField("LONG_PRESS").get(null);
          Object player = r.provider("provideMSDLPlayerProvider");
          api.play().invoke(player, token, null);
          return;
        } catch (java.lang.reflect.InvocationTargetException alreadyInvoked) {
          throw alreadyInvoked; // Do not retry after dispatch.
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError unavailable) {
          // Older SystemUI versions still expose the view-based long press.
        }
      }
      row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS,
          HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
    } catch (Throwable error) {
      r.note(R.string.haptic_error, error.getClass().getSimpleName());
    }
  }
}

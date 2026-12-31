package dev.oos.nativepanels;

import android.os.Looper;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Predicate;

/** OOS 17.0.2 prepares notification menus asynchronously, sharing the manager with other overlays. */
final class ChannelOverlay {
  private final PanelRuntime r;
  // Main thread only. OOS owns the request until it completes or is cancelled.
  private View pressing;
  private record Pending(WeakReference<Object> session, WeakReference<Object> entry) {}
  private Pending pending;
  String stage = "idle";

  ChannelOverlay(PanelRuntime r) {
    this.r = r;
  }

  record Hooks(Method popup, Method submit, Method show, Class<?> manager) implements ChannelPanel.Route {}

  Hooks resolve(Class<?> menu, Class<?> row) throws ReflectiveOperationException {
    String session = ChannelPanel.MENUS + "session.", overlay = ChannelPanel.MENUS + "overlay.";
    Class<?> controller = r.type(session + "OverlayMenuSessionController");
    // Only select this path if the menu actually owns a session controller.
    if (Reflect.optionalField(menu, "overlayMenuSession") == null)
      Reflect.instanceField(menu, controller);
    Class<?> request = r.type(session + "OverlayMenuSessionRequest");
    Class<?> manager = r.type(overlay + "NotificationOverlayMenuViewManager");
    Class<?> ready = r.type(overlay + "OverlayMenuShowRequest");
    Method popup = menu.getDeclaredMethod("tryShowPopupMenu", row, boolean.class);
    Method submit = controller.getDeclaredMethod("requestShow", request, r.type(session + "OverlayMenuPrepare"));
    Method show = Reflect.method(manager, "show", ready);
    if (popup.getReturnType() != void.class || submit.getReturnType() != boolean.class
        || show.getReturnType() != void.class) throw new NoSuchMethodException("Unexpected overlay menu signature");
    for (String name : List.of("getTrack", "getHostHint", "getOriginView", "getOnItemClick", "getOnShown"))
      request.getMethod(name);
    for (String name : List.of("getOriginView", "getOnItemClick", "getItems", "getCanAttach", "getOnAbandoned"))
      ready.getMethod(name);
    manager.getMethod("getPhase");
    return new Hooks(popup, submit, show, manager);
  }

  void install(Hooks hooks) {
    Method popup = hooks.popup(), submit = hooks.submit(), show = hooks.show();
    Class<?> manager = hooks.manager();

    // Install the gesture hook last. A partial installation cannot capture a request.
    r.module.hook(show).setId("native-panels:channel-overlay-show")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c -> {
          if (Looper.myLooper() == Looper.getMainLooper() && manager.isInstance(c.getThisObject())
              && replace(c.getThisObject(), c.getArg(0), r.channels::tryShow)) return null;
          return c.proceed();
        });
    r.module.hook(submit).setId("native-panels:channel-overlay-request")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c ->
            Looper.myLooper() == Looper.getMainLooper() ? request(c.getArg(0), c::proceed) : c.proceed());
    r.module.hook(popup).setId("native-panels:channel-overlay-gesture")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(c ->
            Looper.myLooper() == Looper.getMainLooper()
                ? gesture((View) c.getArg(0), Boolean.TRUE.equals(c.getArg(1)), c::proceed) : c.proceed());
  }

  // Only tryShowPopupMenu knows whether this was a long press or the swipe menu gear.
  Object gesture(View row, boolean longPress, PanelRuntime.Work original) throws Throwable {
    View previous = pressing;
    pressing = longPress && r.enabled("channels") && !r.locked() ? row : null;
    if (pressing != null) stage = "gesture";
    try {
      return original.run();
    } finally {
      pressing = previous;
    }
  }

  Object request(Object session, PanelRuntime.Work original) throws Throwable {
    if (pressing == null || Reflect.call(session, "getOriginView") != pressing
        || !named(session, "getTrack", "NOTIFICATION") || !named(session, "getHostHint", "UNLOCKED"))
      return original.run();
    Object current = Reflect.call(pressing, "getEntry");
    if (current == null) return original.run();
    // Preparation can finish inside requestShow, or after the finger has lifted.
    Pending previous = pending;
    Pending next = new Pending(new WeakReference<>(session), new WeakReference<>(current));
    pending = next;
    stage = "requested";
    boolean accepted = false;
    try {
      Object result = original.run();
      accepted = Boolean.TRUE.equals(result);
      return result;
    } finally {
      if (!accepted && pending == next) {
        // A busy controller can reject a second press while still preparing the first.
        pending = previous;
        stage = "rejected";
      }
    }
  }

  boolean replace(Object manager, Object ready, Predicate<View> open) throws Throwable {
    if (pending == null) return false;
    Object session = pending.session().get();
    if (session == null || !(Reflect.call(ready, "getOriginView") instanceof View row)
        || row != Reflect.call(session, "getOriginView")) return false;
    // Each press creates a fresh click callback, forwarded unchanged to OverlayMenuShowRequest.
    // The same row may have been reused by a later gesture while preparation was pending.
    Object click = Reflect.call(session, "getOnItemClick");
    if (click == null || click != Reflect.call(ready, "getOnItemClick")) return false;
    Object expected = pending.entry().get();
    pending = null;
    stage = "policy";
    if (expected == null || expected != Reflect.call(row, "getEntry") || !named(manager, "getPhase", "IDLE")
        || !(Reflect.call(ready, "getItems") instanceof List<?> items) || items.isEmpty()
        || !Boolean.TRUE.equals(Reflect.call(Reflect.call(ready, "getCanAttach"), "invoke"))) return false;

    // Resolve both callbacks before opening anything. On failure the original show() still runs.
    Object reset = Reflect.call(session, "getOnShown");
    Object abandon = Reflect.call(ready, "getOnAbandoned");
    if (reset == null || abandon == null) return false;
    Method resetRow = Reflect.method(reset.getClass(), "invoke");
    Method cancelOverlay = Reflect.method(abandon.getClass(), "invoke");
    stage = "editor";
    if (!open.test(row)) return false;

    // Only the session's row callback resets swipe/overscroll. The view's onShown would
    // mark a nonexistent overlay visible. End the pending session as OOS does for empty items.
    stage = "replaced";
    try {
      try {
        Reflect.invoke(resetRow, reset);
      } finally {
        Reflect.invoke(cancelOverlay, abandon);
      }
    } catch (Throwable error) {
      // Never run a second popup after the editor is already visible.
      stage = "cleanup-" + error.getClass().getSimpleName();
    }
    return true;
  }

  private static boolean named(Object target, String getter, String name) throws Throwable {
    return Reflect.call(target, getter) instanceof Enum<?> value && value.name().equals(name);
  }
}

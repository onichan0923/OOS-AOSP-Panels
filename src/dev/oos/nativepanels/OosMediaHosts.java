package dev.oos.nativepanels;

import android.view.View;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/** QSFragmentCompose owns two MediaHosts. MediaHierarchyManager moves its single player between them. */
final class OosMediaHosts {
  record Visibility(boolean quick, boolean expanded) {}

  private final Object quick, expanded;
  private final boolean observedBySystem;
  private Method visible, remove;
  private Object listener;

  OosMediaHosts(Object model, View frame) throws ReflectiveOperationException {
    Class<?> type = model.getClass();
    quick = type.getMethod("getQqsMediaHost").invoke(model);
    expanded = type.getMethod("getQsMediaHost").invoke(model);
    observedBySystem = type.getField("usingMedia").getBoolean(model);
    if (quick == null || expanded == null || quick == expanded) throw new IllegalStateException("Missing QS hosts");
    Method view = quick.getClass().getMethod("getHostView");
    Method location = quick.getClass().getMethod("getLocation");
    View qqs = (View) view.invoke(quick), qs = (View) view.invoke(expanded);
    if (qqs == qs || (int) location.invoke(quick) != 1 || (int) location.invoke(expanded) != 0
        || !available(qqs, frame) || !available(qs, frame))
      throw new IllegalStateException("QS hosts not ready");
  }

  private static boolean available(View host, View frame) {
    if (host == null || frame == null) return false;
    if (host.getParent() == null) return true;
    for (View v = host; v != null; v = v.getParent() instanceof View parent ? parent : null)
      if (v == frame) return true;
    return false;
  }

  // On some ROMs the framework flag disables the two visibility flows even though
  // onActivated still initializes both hosts. Mirror only those missing flows.
  void observe(Class<?> callback, Object unit, Consumer<Visibility> publish) throws ReflectiveOperationException {
    if (observedBySystem) return;
    Class<?> host = quick.getClass();
    Method add = host.getMethod("addVisibilityChangeListener", callback);
    remove = host.getMethod("removeVisibilityChangeListener", callback);
    visible = host.getMethod("getVisible");
    listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, (proxy, method, args) ->
        switch (method.getName()) {
          case "equals" -> proxy == args[0];
          case "hashCode" -> System.identityHashCode(proxy);
          case "toString" -> "QS media host visibility";
          case "invoke" -> {
            if (proxy == listener) {
              try { publish.accept(visibility()); }
              catch (ReflectiveOperationException | RuntimeException ignored) { /* Retain the previous state. */ }
            }
            yield unit;
          }
          default -> null;
        });
    try {
      add.invoke(quick, listener);
      add.invoke(expanded, listener);
      publish.accept(visibility());
    } catch (ReflectiveOperationException | RuntimeException error) {
      close();
      throw error;
    }
  }

  private Visibility visibility() throws ReflectiveOperationException {
    return new Visibility((boolean) visible.invoke(quick), (boolean) visible.invoke(expanded));
  }

  void close() {
    Object old = listener;
    listener = null;
    if (old == null) return;
    for (Object host : new Object[]{quick, expanded}) {
      try { remove.invoke(host, old); }
      catch (ReflectiveOperationException | RuntimeException ignored) {}
    }
  }
}

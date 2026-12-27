package dev.oos.nativepanels;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collection;

/** Observe the player selected by QS without changing its media or lockscreen policy. */
final class MediaDiagnostics {
  private WeakReference<Object> player = new WeakReference<>(null);
  private String lastError = "none";
  private boolean rendered;

  boolean observing(Object model) { return player.get() == model; }

  void observe(Object model) {
    player = new WeakReference<>(model);
  }

  void clear() {
    player.clear();
    rendered = false;
    lastError = "none";
  }

  void render(Method method, Object... args) throws ReflectiveOperationException {
    try {
      method.invoke(null, args);
      rendered = true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      rendered = false;
      // Do not include exception messages, which can contain media metadata.
      lastError = Reflect.unwrap(failure).getClass().getName();
      throw failure;
    }
  }

  private static Object read(Object target, String getter) {
    if (target == null) return null;
    try { return Reflect.method(target.getClass(), getter).invoke(target); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
  }

  private static Object field(Object target, String name) {
    if (target == null) return null;
    try { return Reflect.field(target.getClass(), name).get(target); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
  }

  private static String count(Object value) {
    return value instanceof Collection<?> entries ? Integer.toString(entries.size()) : "?";
  }

  private static String flag(Object value) {
    return value instanceof Boolean ? value.toString() : "?";
  }

  private static String modelLocked(Object model) {
    Object direct = read(model, "isOnLockscreen");
    if (direct instanceof Boolean) return flag(direct);
    Object delegate = field(model, "isOnLockscreen$delegate");
    if (delegate == null || !(field(model, "$$delegatedProperties") instanceof Object[] properties)) return "?";
    // Kotlin may reorder properties between releases. Never guess an index.
    for (Object property : properties) {
      if (!"isOnLockscreen".equals(read(property, "getName"))) continue;
      try {
        Class<?> key = model.getClass().getClassLoader().loadClass("kotlin.reflect.KProperty");
        return flag(Reflect.method(delegate.getClass(), "getValue", Object.class, key).invoke(delegate, model, property));
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return "?"; }
    }
    return "?";
  }

  // Query the native model only on a diagnostic request. A missing vendor getter
  // should affect just that value, never installation of the player.
  String report(Object repository, boolean locked) {
    Object model = player.get();
    String status = " nativeRendered=" + rendered + " lastRenderError=" + lastError
        + " locked=" + locked + " current=" + count(read(repository, "getCurrentMedia"));
    if (model == null) return status + " viewModel=none";
    Object interactor = field(model, "interactor");
    Object source = read(interactor, "getRepository");
    if (source == null) source = field(interactor, "repository");
    return status + " modelCards=" + count(read(model, "getCards"))
        + " modelSessions=" + count(read(interactor, "getSessions"))
        + " sameRepo=" + (repository == null || source == null ? "?" : Boolean.toString(repository == source))
        + " carouselVisible=" + flag(read(model, "isCarouselVisible"))
        + " modelOnLockscreen=" + modelLocked(model)
        + " allowLockscreen=" + flag(read(interactor, "getAllowMediaOnLockscreen"));
  }
}

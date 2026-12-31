package dev.oos.nativepanels;

import android.media.session.MediaSession;
import android.view.View;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** Only the OEM output-picker entry. Do not intercept system routing or input switching. */
record MediaOutputEntry(Method method, int tokenIndex) {
  static MediaOutputEntry resolve(Class<?> manager) throws NoSuchMethodException {
    Method current = Reflect.optionalMethod(manager, "create", String.class, boolean.class, View.class,
        boolean.class, boolean.class, boolean.class, MediaSession.Token.class, boolean.class);
    Method target = current != null && matches(current)
        ? current : Reflect.uniqueMethod(manager, MediaOutputEntry::matches);
    return new MediaOutputEntry(target, Arrays.asList(target.getParameterTypes()).indexOf(MediaSession.Token.class));
  }

  private static boolean matches(Method method) {
    if (!method.getName().equals("create") || Modifier.isStatic(method.getModifiers())
        || method.isBridge() || Modifier.isAbstract(method.getModifiers())
        || !(method.getReturnType() == void.class || method.getReturnType() == View.class)) return false;
    Class<?>[] args = method.getParameterTypes();
    // Package, above-status-bar flag and origin are the stable prefix. Older
    // branches vary the optional flags around the token. Never infer a user,
    // route, controller or switching mode from an unknown argument.
    if (args.length < 4 || args[0] != String.class || args[1] != boolean.class || args[2] != View.class)
      return false;
    boolean token = false;
    for (int i = 3; i < args.length; i++) {
      if (args[i] == boolean.class) continue;
      if (token || args[i] != MediaSession.Token.class) return false;
      token = true;
    }
    return token;
  }
}

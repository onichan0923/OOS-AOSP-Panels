package dev.oos.nativepanels;

import java.lang.reflect.*;

final class Reflect {
  static Field field(Class<?> cls, String name) throws NoSuchFieldException {
    for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
      try {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
      } catch (NoSuchFieldException ignored) {
      }
    }
    throw new NoSuchFieldException(cls.getName() + "." + name);
  }

  static Field optionalField(Class<?> cls, String name) {
    if (cls == null) return null;
    try { return field(cls, name); }
    catch (NoSuchFieldException | SecurityException | LinkageError absent) { return null; }
  }

  static Object get(Object obj, String name) throws Exception {
    return field(obj.getClass(), name).get(obj);
  }

  static Method method(Class<?> cls, String name, Class<?>... args) throws NoSuchMethodException {
    for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
      try {
        Method m = c.getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
      } catch (NoSuchMethodException ignored) {
      }
    }
    throw new NoSuchMethodException(cls.getName() + "." + name);
  }

  static Method optionalMethod(Class<?> type, String name, Class<?>... parameters) {
    if (type == null) return null;
    try { return method(type, name, parameters); }
    catch (NoSuchMethodException | SecurityException | LinkageError absent) { return null; }
  }

  // Compiler numbering can change independently of a method's contract.
  // Do not pick the first overload returned by reflection.
  static Method uniqueMethod(Class<?> owner, java.util.function.Predicate<Method> accepts)
      throws NoSuchMethodException {
    Method match = null;
    for (Method method : owner.getDeclaredMethods()) {
      if (!accepts.test(method)) continue;
      if (match != null) throw new NoSuchMethodException("Ambiguous methods in " + owner.getName());
      match = method;
    }
    if (match == null) throw new NoSuchMethodException("No compatible method in " + owner.getName());
    match.setAccessible(true);
    return match;
  }

  static Field instanceField(Class<?> owner, Class<?> type) throws NoSuchFieldException {
    Field match = null;
    for (Field field : owner.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) continue;
      if (match != null) throw new NoSuchFieldException("Ambiguous " + type.getName() + " in " + owner.getName());
      match = field;
    }
    if (match == null) throw new NoSuchFieldException(type.getName() + " in " + owner.getName());
    match.setAccessible(true);
    return match;
  }

  // R8 may erase the type of a captured reference or add a numeric selector.
  // Two reference captures cannot be distinguished by their order.
  static Field singleCapture(Class<?> callback, Class<?> expected) {
    Field capture = null;
    for (Field field : callback.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
      if (capture != null || !(field.getType() == expected || field.getType() == Object.class)) return null;
      capture = field;
    }
    if (capture != null) capture.setAccessible(true);
    return capture;
  }

  static Object call(Object obj, String name) throws Throwable {
    return invoke(method(obj.getClass(), name), obj);
  }

  static Throwable unwrap(Throwable failure) {
    while (failure instanceof InvocationTargetException || failure instanceof UndeclaredThrowableException) {
      Throwable cause = failure.getCause();
      if (cause == null || cause == failure) break;
      failure = cause;
    }
    return failure;
  }

  static Object invoke(Method m, Object obj, Object... args) throws Throwable {
    try {
      return m.invoke(obj, args);
    } catch (InvocationTargetException e) {
      throw e.getCause();
    }
  }
}

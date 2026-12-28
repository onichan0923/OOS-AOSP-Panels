package dev.oos.nativepanels;

import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.WeakHashMap;

/** Rotate the ROM's shuffled animations in display order, independently of the input position. */
final class AospPinShapes {
  private final WeakHashMap<ViewGroup, Integer> next = new WeakHashMap<>();
  private Field adapter, shapes;

  void install(PanelRuntime runtime) {
    try {
      Class<?> row = runtime.type("com.android.keyguard.PinShapeNonHintingView");
      Class<?> type = runtime.type("com.android.keyguard.PinShapeAdapter");
      Method lookup = type.getDeclaredMethod("getShape", int.class);
      Method append = row.getDeclaredMethod("append");
      if (lookup.getReturnType() != int.class || append.getReturnType() != void.class) return;
      resolve(row, type);
      runtime.module.hook(lookup).setId("native-panels:pin-shape-order")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::lookup);
      runtime.module.deoptimize(append);
    } catch (ReflectiveOperationException | RuntimeException unavailable) {
      // An unknown layout or adapter keeps the ROM's own ordering.
    }
  }

  void resolve(Class<?> row, Class<?> type) throws NoSuchFieldException {
    Field field = Reflect.field(row, "mPinShapeAdapter");
    shapes = Reflect.field(type, "shapes");
    if (field.getType() != type || !List.class.isAssignableFrom(shapes.getType()))
      throw new NoSuchFieldException("PIN shape adapter changed");
    adapter = field;
  }

  void attach(View screen) {
    if (adapter == null) return;
    int id = screen.getResources().getIdentifier("pinEntry", "id", Protocol.TARGET);
    if (id != 0 && screen.findViewById(id) instanceof ViewGroup entry) track(entry);
  }

  void track(ViewGroup entry) { next.putIfAbsent(entry, 0); }

  Object lookup(XposedInterface.Chain chain) throws Throwable {
    Object target = chain.getThisObject();
    for (var cursor : next.entrySet()) {
      ViewGroup entry = cursor.getKey();
      if (entry == null || !entry.isShown()) continue;
      // The controller may swap in a hinting row at runtime. Only the active
      // non-hinting row's drawable lookup advances the cursor, never a deletion.
      for (int i = 0; i < entry.getChildCount(); i++) {
        View child = entry.getChildAt(i);
        if (!adapter.getDeclaringClass().isInstance(child) || adapter.get(child) != target) continue;
        if (!(shapes.get(target) instanceof List<?> list) || list.size() < 2) return chain.proceed();
        int index = cursor.getValue() % list.size();
        Object result = chain.proceed(new Object[]{index});
        cursor.setValue((index + 1) % list.size());
        return result;
      }
    }
    return chain.proceed();
  }
}

package dev.oos.nativepanels;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Set;

/** Let SystemUI move one player between the two QS scenes. The inactive
 * endpoint only reserves space. Never retain a Composer or content scope. */
final class MovableMedia {
  private static final String SCENE = "com.android.compose.animation.scene.";
  private final Object quick, full, key, expandedHeight;
  private final Method sceneKey, movable, content, then, inRow;

  private MovableMedia(PanelRuntime runtime, Class<?> modifier, Class<?> three, Class<?> composer,
      Object base) throws ReflectiveOperationException {
    Class<?> scenes = runtime.type("com.android.systemui.qs.composefragment.SceneKeys");
    Object instance = scenes.getField("INSTANCE").get(null);
    quick = scenes.getMethod("getQuickQuickSettings").invoke(instance);
    full = scenes.getMethod("getQuickSettings").invoke(instance);
    Class<?> type = runtime.type(SCENE + "MovableElementKey");
    key = carouselKey(runtime, type);
    Class<?> scope = runtime.type(SCENE + "ContentScope");
    sceneKey = scope.getMethod("getContentKey");
    inRow = runtime.type("com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel")
        .getMethod("getQqsMediaInRow");
    movable = scope.getMethod("MovableElement", type, modifier, three, composer, int.class);
    content = runtime.type(SCENE + "MovableElementScopeImpl")
        .getMethod("content", three, composer, int.class);
    then = modifier.getMethod("then", modifier);
    Class<?> media = runtime.type("com.android.systemui.media.remedia.ui.compose.Media");
    float dp = (float)media.getMethod("getDEFAULT_HEIGHT-D9Ej5fM").invoke(media.getField("INSTANCE").get(null));
    if (!Float.isFinite(dp) || dp <= 0) throw new IllegalArgumentException("Invalid QS media height");
    expandedHeight = runtime.type("androidx.compose.foundation.layout.SizeKt")
        .getMethod("height-3ABfNKs", modifier, float.class).invoke(null, base, dp);
  }

  // QuickSettingsContent fades in after the drag starts. Moving to that
  // parent on the first frame hides the player even though its position
  // is already interpolated. Stay in the unfaded QQS slot until settled.
  static Object transitionHost(Object quick, Object full, Object from, Object to, Object stock) {
    return (quick.equals(from) && full.equals(to)) || (full.equals(from) && quick.equals(to))
        ? quick : stock;
  }

  private Object carouselKey(PanelRuntime runtime, Class<?> type) throws ReflectiveOperationException {
    Set<Object> scenes = Set.of(quick, full);
    try {
      Class<?> picker = runtime.type(SCENE + "StaticElementContentPicker");
      Object stock = runtime.type(SCENE + "MovableElementContentPicker").getConstructor(Set.class)
          .newInstance(scenes);
      Class<?> transition = runtime.type(SCENE + "content.state.TransitionState$Transition");
      Method from = transition.getMethod("getFromContent"), to = transition.getMethod("getToContent");
      picker.getMethod("contentDuringTransition", runtime.type(SCENE + "ElementKey"), transition,
          long.class, long.class);
      Object pinned = Proxy.newProxyInstance(runtime.loader, new Class<?>[]{picker}, (p, method, args) -> {
        if (method.getName().equals("equals")) return p == args[0];
        if (method.getName().equals("hashCode")) return System.identityHashCode(p);
        try {
          Object choice = method.invoke(stock, args);
          if (!method.getName().equals("contentDuringTransition")) return choice;
          return transitionHost(quick, full, from.invoke(args[1]), to.invoke(args[1]), choice);
        } catch (InvocationTargetException failure) { throw failure.getCause(); }
      });
      return type.getConstructor(String.class, picker, Object.class)
          .newInstance("MediaCarousel", pinned, new Object());
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return type.getConstructor(String.class, Set.class, Object.class)
          .newInstance("MediaCarousel", scenes, new Object());
    }
  }

  static MovableMedia resolve(PanelRuntime runtime, Class<?> modifier, Class<?> three,
      Class<?> composer, Object base) {
    try { return new MovableMedia(runtime, modifier, three, composer, base); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) { return null; }
  }

  boolean supports(Object scope, boolean compact, Object model) throws ReflectiveOperationException {
    // The in-row player transitions between Compressed and Default internally.
    // Share only the stacked scenes, where both slots already use Default.
    return model != null && !(Boolean)inRow.invoke(model) && (compact ? quick : full).equals(sceneKey.invoke(scope));
  }

  Object wrap(ClassLoader loader, Class<?> three, Object player, Object unit) {
    return Proxy.newProxyInstance(loader, new Class<?>[]{three}, (p, method, args) ->
        switch (method.getName()) {
          case "invoke" -> {
            content.invoke(args[0], player, args[1], 0);
            yield unit;
          }
          case "equals" -> p == args[0];
          case "hashCode" -> System.identityHashCode(p);
          case "toString" -> "Movable SystemUI media carousel";
          default -> throw new UnsupportedOperationException(method.getName());
        });
  }

  void place(Object scope, Object placement, Object block, Object composer)
      throws ReflectiveOperationException {
    // Lookahead needs both target sizes even before the destination has ever
    // hosted the player. ElementNode supplies the interpolated size during approach.
    Object sized = then.invoke(placement, expandedHeight);
    movable.invoke(scope, key, sized, block, composer, 0);
  }
}

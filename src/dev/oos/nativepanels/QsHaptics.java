package dev.oos.nativepanels;

import android.view.HapticFeedbackConstants;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;

/** Adapt only the players of this shade's tiles and slider. */
final class QsHaptics {
  // COUIHapticFeedbackConstants. The COUI slider distinguishes steps and end stops.
  static final int SHORT = 0x12f, STEP = 0x131, EDGE = 0x132;
  private final BooleanSupplier enabled, oplus;
  private final IntPredicate feedback;
  private Object original, adapter;
  private volatile String status = "idle";
  private volatile boolean sliderHandled;

  boolean useOplus() { return enabled.getAsBoolean() && oplus.getAsBoolean(); }

  void sliderHandled(boolean handled) {
    sliderHandled = handled;
    if (handled) status = "OPlus";
  }

  QsHaptics(BooleanSupplier enabled, BooleanSupplier oplus, IntPredicate feedback) {
    this.enabled = enabled;
    this.oplus = oplus;
    this.feedback = feedback;
  }

  String status() { return status; }

  // The haptics model combines LONG_CLICKED with a launch signal. Reuse its callback
  // so SystemUI still plays (and resets) the interaction through the normal collector.
  static final class TileLaunch {
    private static final String INTENT = "$onActivityLaunchIntentStarted";
    private static final String TRANSITION = "$onActivityLaunchTransitionStart";
    private final WeakReference<Object> callback;

    TileLaunch(Object expandable) {
      callback = new WeakReference<>(findCallback(expandable));
    }

    private static Object findCallback(Object expandable) {
      if (expandable == null) return null;
      try {
        Object sources = Reflect.method(expandable.getClass(), "getTransitionSources").invoke(expandable);
        if (!(sources instanceof Iterable<?> items)) return null;
        for (Object item : items) {
          if (item == null) continue;
          Field start = Reflect.optionalField(item.getClass(), INTENT);
          if (start == null) start = Reflect.optionalField(item.getClass(), TRANSITION);
          Object action = start == null ? null : start.get(item);
          if (action != null) return action;
        }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
      return null;
    }

    // A direct launch has no controller. With a controller, only fill in the missing
    // callback on older builds when the very same tile will skip its animation.
    boolean signal(Object controller, boolean willAnimate) {
      Object action = callback.get();
      if (action == null || willAnimate) return false;
      try {
        if (controller != null && (Reflect.optionalField(controller.getClass(), INTENT) != null
            || Reflect.field(controller.getClass(), TRANSITION).get(controller) != action)) return false;
        callback.clear();
        Reflect.method(action.getClass(), "invoke").invoke(action);
        return true;
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        // The launch has already happened. A missing haptic must never retry the intent.
        return false;
      }
    }
  }

  record Api(Class<?> type, Class<?> implementation, Method play, Method level, Method minimum) {
    boolean allows(Object player, Object token) throws ReflectiveOperationException {
      return ((Enum<?>)level.invoke(player)).ordinal() >= ((Enum<?>)minimum.invoke(token)).ordinal();
    }

    static Api resolve(PanelRuntime runtime) throws ReflectiveOperationException {
      Class<?> player = runtime.type("com.google.android.msdl.domain.MSDLPlayer");
      Class<?> token = runtime.type("com.google.android.msdl.data.model.MSDLToken");
      Method play = player.getMethod("playToken", token, runtime.type("com.google.android.msdl.domain.InteractionProperties"));
      Method level = player.getMethod("getSystemFeedbackLevel");
      Method minimum = token.getMethod("getMinimumFeedbackLevel");
      if (!player.isInterface() || !token.isEnum() || play.getReturnType() != void.class
          || !level.getReturnType().isEnum() || level.getReturnType() != minimum.getReturnType())
        throw new NoSuchMethodException("Unsupported MSDL player");
      return new Api(player, runtime.type("com.google.android.msdl.domain.MSDLPlayerImpl"), play, level, minimum);
    }
  }

  static void installTiles(PanelRuntime runtime) throws Exception {
    Api api = Api.resolve(runtime);
    Class<?> model = runtime.type("com.android.systemui.haptics.msdl.qs.TileHapticsViewModel");
    Method getter = model.getDeclaredMethod("access$getMsdlPlayer$p", model);
    if (getter.getReturnType() != api.type) return;
    // Leave the collector's state resets and no-feedback branch intact.
    runtime.module.deoptimize(runtime.type(model.getName() + "$onActivated$2")
        .getDeclaredMethod("emit", Object.class, runtime.type("kotlin.coroutines.Continuation")));
    runtime.module.hook(getter).setId("native-panels:tile-haptics")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object source = chain.proceed();
          ShadeDecor owner = runtime.combinedQs.layout.hapticOwner();
          if (owner == null) return source;
          WifiToggleHaptics wifi = runtime.combinedQs.layout.wifiHaptics;
          if (wifi != null && wifi.pending())
            return wifi.player(owner.haptics, chain.getArg(0), source);
          return owner.haptics.wrap(api, source);
        });
    // Only arm the fallback if we can also recognise the native request for this tile.
    try {
      runtime.combinedQs.layout.wifiHaptics = new WifiToggleHaptics(api, model, runtime.main,
          () -> runtime.provider("provideMSDLPlayerProvider"));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      // Keep the normal SystemUI collector on other builds.
    }
  }

  synchronized Object wrap(Api api, Object source) {
    if (!api.implementation.isInstance(source)) return source; // Including EmptyMSDLPlayer.
    if (source == original) return adapter;
    adapter = createAdapter(api, source, null);
    original = source;
    return adapter;
  }

  Object createAdapter(Api api, Object source, WifiToggleHaptics.Tap tap) {
    return Proxy.newProxyInstance(api.type.getClassLoader(), new Class<?>[]{api.type},
        (proxy, method, args) -> {
          if (method.equals(api.play)) {
            if (tap != null && !tap.accept(args[0])) return null;
            if (!enabled.getAsBoolean()) {
              status = "muted";
              return null;
            }
            if (oplus.getAsBoolean() && args[0] instanceof Enum<?> token && replace(api, source, token))
              return null;
            status = "AOSP";
          }
          return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> Reflect.invoke(method, source, args);
          };
        });
  }

  private boolean replace(Api api, Object source, Enum<?> token) {
    int effect = switch (token.name()) {
      case "SWITCH_ON", "SWITCH_OFF" -> SHORT;
      case "LONG_PRESS" -> HapticFeedbackConstants.LONG_PRESS;
      case "DRAG_INDICATOR_CONTINUOUS", "DRAG_INDICATOR_DISCRETE" -> STEP;
      case "DRAG_THRESHOLD_INDICATOR_LIMIT" -> EDGE;
      default -> -1;
    };
    if (effect < 0) return false;
    try {
      if (!api.allows(source, token)) {
        status = "muted";
        return true;
      }
      // COUI has already handled the input before the AOSP tracker emits its delayed token.
      if (sliderHandled && (effect == STEP || effect == EDGE)) return true;
      if (!feedback.test(effect)) return false;
      status = "OPlus";
      return true;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
      return false; // Unsupported OEM effect, delegate once to the original player.
    }
  }
}

package dev.oos.nativepanels;

import android.animation.AnimatorSet;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Retime the existing radius, tint and glyph animators, without handling key events. */
final class AospPinMotion {
  private final Set<View> keys = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
  private Field owner, press, release;

  void install(PanelRuntime runtime) {
    try {
      Class<?> type = runtime.type("com.android.keyguard.NumPadAnimator");
      resolve(type);
      // A color change or switching the delete button's style rebuilds the sets.
      runtime.module.hook(type.getDeclaredMethod("reloadColors", Context.class))
          .setId("native-panels:pin-motion").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
          .intercept(chain -> {
            Object result = chain.proceed();
            update(chain.getThisObject());
            return result;
          });
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the ROM timings. */ }
  }

  void resolve(Class<?> type) throws NoSuchFieldException {
    owner = Reflect.field(type, "mAnimatable");
    press = Reflect.field(type, "mExpandAnimatorSet");
    release = Reflect.field(type, "mContractAnimatorSet");
  }

  void attach(View screen) {
    if (release == null || !(AospCredentialLayout.find(screen, "pin_container") instanceof ViewGroup pad)) return;
    for (int i = 0; i < pad.getChildCount(); i++) {
      View key = pad.getChildAt(i);
      if (owner.getType().isInstance(key)) track(key);
    }
  }

  void track(View key) {
    keys.add(key);
    try {
      update(Reflect.field(key.getClass(), "mAnimator").get(key));
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Unknown key type. */ }
  }

  void update(Object animator) {
    try {
      if (animator == null || !keys.contains(owner.get(animator))
          || !(press.get(animator) instanceof AnimatorSet down)
          || !(release.get(animator) instanceof AnimatorSet up) || down == up) return;
      down.setDuration(100);
      down.setInterpolator(new LinearInterpolator());
      for (var child : up.getChildAnimations()) child.setStartDelay(0);
      up.setDuration(420);
      up.setInterpolator(new PathInterpolator(.2f, 0, 0, 1));
    } catch (IllegalAccessException | RuntimeException unavailable) { /* Leave other views alone. */ }
  }
}

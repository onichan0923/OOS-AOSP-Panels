package dev.oos.nativepanels;

import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Use the existing PIN animators without handling key events. */
final class AospPinMotion {
  private final Set<View> keys = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
  private final Set<View> screens = Collections.newSetFromMap(new WeakHashMap<>());
  private Field owner, press, release, appear;

  void install(PanelRuntime runtime) {
    try {
      Class<?> pin = runtime.type("com.android.keyguard.KeyguardPINView");
      Field clock = Reflect.field(pin, "mAppearAnimator");
      var start = pin.getDeclaredMethod("startAppearAnimation");
      if (clock.getType() == ValueAnimator.class && start.getReturnType() == void.class) {
        // The legacy callback adds a staggered setProgress() per key on fast flings.
        // Drive both paths once, on the first visible frame of the PIN page.
        runtime.module.hook(start).setId("native-panels:pin-entrance")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> screens.contains(chain.getThisObject()) ? null : chain.proceed());
        appear = clock;
        runtime.module.deoptimize(runtime.type("com.android.keyguard.KeyguardInputViewController")
            .getDeclaredMethod("startAppearAnimation"));
      }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the native entry. */ }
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
    try {
      if (appear != null && !screens.contains(screen) && appear.get(screen) instanceof ValueAnimator clock
          && !clock.isStarted() && clock.getListeners() == null) {
        Entrance entrance = new Entrance(screen, clock);
        screen.addOnAttachStateChangeListener(entrance);
        if (screen.isAttachedToWindow()) entrance.onViewAttachedToWindow(screen);
        screens.add(screen);
      }
    } catch (IllegalAccessException | RuntimeException unavailable) { /* Unsupported PIN layout. */ }
    if (release == null || !(AospCredentialLayout.find(screen, "pin_container") instanceof ViewGroup pad)) return;
    for (int i = 0; i < pad.getChildCount(); i++) {
      View key = pad.getChildAt(i);
      if (owner.getType().isInstance(key)) track(key);
    }
  }

  static final class Entrance implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private final View screen;
    private final ValueAnimator clock;
    private ViewTreeObserver observer;
    private boolean visible;

    Entrance(View screen, ValueAnimator clock) {
      this.screen = screen;
      this.clock = clock;
      // ToBouncerTransition animates the content as one layer. Its background
      // stays full size and individual radii remain available for presses.
      clock.setDuration(250);
      clock.setInterpolator(new PathInterpolator(.4f, 0f, .2f, 1f));
      clock.addUpdateListener(animation -> {
        float progress = animation.getAnimatedFraction();
        screen.setAlpha(progress);
        screen.setTranslationY((1f - progress) * 48 * screen.getResources().getDisplayMetrics().density);
      });
    }

    @Override public void onViewAttachedToWindow(View view) {
      observer = view.getViewTreeObserver();
      observer.addOnPreDrawListener(this);
    }

    @Override public boolean onPreDraw() {
      boolean current = screen.isShown() && screen.getParent() instanceof ViewFlipper flipper
          && flipper.getCurrentView() == screen;
      if (current != visible) {
        visible = current;
        if (!current) finish();
        else if (ValueAnimator.areAnimatorsEnabled()) clock.start();
        else {
          screen.setTranslationY(0);
          screen.setAlpha(1);
        }
      }
      return true;
    }

    private void finish() {
      if (clock.isStarted()) clock.end();
      visible = false;
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
      observer = null;
      finish();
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

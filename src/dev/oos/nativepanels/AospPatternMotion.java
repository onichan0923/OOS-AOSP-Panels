package dev.oos.nativepanels;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.WeakHashMap;

/** Animate the existing LockPatternView drawing states. No touch or pattern data is needed. */
final class AospPatternMotion {
  private final WeakHashMap<View, WeakReference<Grid>> grids = new WeakHashMap<>();
  private boolean installed;

  void install(PanelRuntime runtime) {
    try {
      var appear = runtime.type("com.android.keyguard.KeyguardPatternView").getDeclaredMethod("startAppearAnimation");
      if (appear.getReturnType() != void.class) return;
      runtime.module.hook(appear).setId("native-panels:pattern-appear")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            var ref = grids.get(chain.getThisObject());
            Grid grid = ref == null ? null : ref.get();
            if (grid == null || !grid.appear()) return chain.proceed();
            return null;
          });
      installed = true;
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Leave SystemUI in charge. */ }
  }

  void attach(View screen) {
    if (!installed) return;
    View dots = AospCredentialLayout.find(screen, "lockPatternView");
    if (dots == null) return;
    try {
      Grid grid = new Grid(screen, dots);
      grids.put(screen, new WeakReference<>(grid));
      screen.addOnAttachStateChangeListener(grid);
      if (screen.isAttachedToWindow()) grid.onViewAttachedToWindow(screen);
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Unsupported drawing state. */ }
  }

  static final class Grid implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private static final int STAGGER = 33, ENTER = 450, SHRINK = 50, REVERT = 617;
    private final View screen, dots;
    private final Object[][] cells;
    private final Field alpha, translation, radius, mode, size;
    private final PathInterpolator fade = new PathInterpolator(0, 0, .2f, 1);
    private final PathInterpolator rise = new PathInterpolator(0, 0, 0, 1);
    private final PathInterpolator rebound = new PathInterpolator(.2f, 0, 0, 1);
    private final ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
    private ViewTreeObserver observer;
    private boolean failure, wrong, disabled;
    private float baseRadius;

    Grid(View screen, View dots) throws ReflectiveOperationException {
      this.screen = screen;
      this.dots = dots;
      Class<?> type = dots.getClass();
      mode = Reflect.field(type, "mPatternDisplayMode");
      size = Reflect.field(type, "mDotSize");
      cells = (Object[][]) Reflect.method(type, "getCellStates").invoke(dots);
      if (cells.length != 3 || size.getType() != int.class || !mode.getType().isEnum())
        throw new IllegalArgumentException();
      Class<?> cellType = cells[0][0].getClass();
      for (Object[] row : cells) {
        if (row.length != 3) throw new IllegalArgumentException();
        for (Object cell : row) if (!cellType.isInstance(cell)) throw new IllegalArgumentException();
      }
      alpha = Reflect.field(cellType, "alpha");
      translation = Reflect.field(cellType, "translationY");
      radius = Reflect.field(cellType, "radius");
      if (alpha.getType() != float.class || translation.getType() != float.class || radius.getType() != float.class)
        throw new IllegalArgumentException();
      clock.setInterpolator(new LinearInterpolator());
      clock.addUpdateListener(a -> {
        try {
          frame(a.getAnimatedFraction() * a.getDuration());
        } catch (IllegalAccessException | RuntimeException unsupported) { disable(); }
      });
    }

    @Override public void onViewAttachedToWindow(View view) {
      observer = view.getViewTreeObserver();
      observer.addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
      if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
      observer = null;
      stop();
      wrong = false;
    }

    private boolean current() {
      return screen.isShown() && screen.getParent() instanceof ViewFlipper flipper
          && flipper.getCurrentView() == screen;
    }

    boolean appear() {
      if (disabled || !current() || !ValueAnimator.areAnimatorsEnabled()) return false;
      stop();
      failure = false;
      screen.setAlpha(1f);
      screen.setTranslationY(0);
      clock.setDuration(ENTER + 2 * STAGGER);
      clock.start();
      return !disabled;
    }

    @Override public boolean onPreDraw() {
      if (disabled) return true;
      if (!current()) {
        stop();
        wrong = false;
        return true;
      }
      try {
        // Observe only the visual Wrong state, never the verification callback.
        boolean next = mode.get(dots) instanceof Enum<?> state && "Wrong".equals(state.name());
        if (next != wrong) {
          wrong = next;
          stop();
          if (wrong && ValueAnimator.areAnimatorsEnabled()) {
            baseRadius = size.getInt(dots) / 2f;
            if (baseRadius <= 0) return true;
            failure = true;
            clock.setDuration(SHRINK + REVERT + 2 * STAGGER);
            clock.start();
          }
        }
      } catch (IllegalAccessException | RuntimeException unsupported) { disable(); }
      return true;
    }

    void frame(float time) throws IllegalAccessException {
      float density = dots.getResources().getDisplayMetrics().density;
      for (int i = 0; i < cells.length; i++) {
        float local = Math.max(0, time - i * STAGGER);
        if (failure) {
          // PatternBouncer: 16dp -> 12dp -> 16dp, staggered by row.
          float scale = local < SHRINK ? 1f - .25f * local / SHRINK
              : .75f + .25f * rebound.getInterpolation(Math.min(1f, (local - SHRINK) / REVERT));
          for (Object cell : cells[i]) radius.setFloat(cell, baseRadius * scale);
        } else {
          float opacity = fade.getInterpolation(Math.min(1f, local / ENTER));
          float progress = rise.getInterpolation(Math.min(1f, time / (ENTER + i * STAGGER)));
          float y = (80 + 20 * i) * density * (1f - progress);
          for (Object cell : cells[i]) {
            alpha.setFloat(cell, opacity);
            translation.setFloat(cell, y);
          }
        }
      }
      dots.invalidate();
    }

    private void stop() {
      if (!clock.isStarted()) return;
      clock.end();
    }

    private void disable() {
      disabled = true;
      clock.cancel();
      try { frame(1000); } catch (IllegalAccessException | RuntimeException ignored) { }
    }
  }
}

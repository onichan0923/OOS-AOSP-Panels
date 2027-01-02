package dev.oos.nativepanels;

import androidx.core.graphics.ColorUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Restore the legacy AOSP shade blend after OOS prepares its own SHADE_LOCKED mask.
 * Leave the shared ScrimState enum, notification scrim, wallpaper and blur owner alone. */
final class LockedShadeTint {
  private final Field qs, full, hidden, occluded, darken, keyguard;
  private final Method interpolated, defaultAlpha, keyguardTint, keyguardAlpha;
  private final Field goingAway;
  private final Object resting;

  LockedShadeTint(Class<?> sc, Class<?> mode) throws ReflectiveOperationException {
    qs = Reflect.field(sc, "mQsExpansion");
    full = Reflect.field(sc, "mTransitionToFullShadeProgress");
    hidden = Reflect.field(sc, "mBouncerHiddenFraction");
    occluded = Reflect.field(sc, "mKeyguardOccluded");
    darken = Reflect.field(sc, "mDarkenWhileDragging");
    keyguard = Reflect.field(sc, "mKeyguardStateController");
    goingAway = Reflect.field(Class.forName(keyguard.getType().getName() + "Impl", false,
        sc.getClassLoader()), "mKeyguardGoingAway");
    interpolated = Reflect.method(sc, "getInterpolatedFraction");
    defaultAlpha = Reflect.method(sc, "getDefaultScrimAlpha");
    resting = Reflect.field(mode, "KEYGUARD").get(null);
    keyguardTint = Reflect.method(mode, "getBehindTint");
    keyguardAlpha = Reflect.method(mode, "getBehindAlpha");
  }

  // ScrimController uses two independent inputs. A resting lock screen can already
  // have mPanelExpansionFraction == 1, so that field must never start the transition.
  static float progress(boolean inShade, float qs, float full) {
    if (!Float.isFinite(qs) || !Float.isFinite(full)) return 0f;
    return inShade ? 1f : lerp(unit(qs), 1f, unit(full));
  }

  private static float unit(float v) { return Math.max(0f, Math.min(1f, v)); }
  private static float lerp(float a, float b, float p) { return a + (b - a) * p; }

  // Same order as calculateBackStateForState and applyState. OOS overwrites the
  // locked enum's tint and alpha, so use the actual shade colour as its endpoint.
  static float opacity(float full, float qs, float panel, float start, float end,
      float defaultAlpha, boolean darken) {
    float state = lerp(start, end, full);
    float base = lerp(darken ? defaultAlpha : 0f, state, unit(panel));
    return unit(lerp(base, defaultAlpha, unit(qs)));
  }

  void apply(Object target, boolean inShade, int colour, Field tint, Field alpha)
      throws ReflectiveOperationException {
    float q = qs.getFloat(target);
    float f = full.getFloat(target);
    float p = progress(inShade, q, f);
    if (p <= 0f || hidden.getFloat(target) != 1f || occluded.getBoolean(target)
        || !goingAway.getDeclaringClass().isInstance(keyguard.get(target))
        || goingAway.getBoolean(keyguard.get(target))) return;
    int from = (Integer)keyguardTint.invoke(resting);
    float a = opacity(inShade ? 1f : unit(f), q, (Float)interpolated.invoke(target),
        (Float)keyguardAlpha.invoke(resting), (colour >>> 24) / 255f,
        (Float)defaultAlpha.invoke(target), darken.getBoolean(target));
    if (!Float.isFinite(a)) return;
    tint.setInt(target, ColorUtils.blendARGB(from, colour, p));
    alpha.setFloat(target, a);
  }
}

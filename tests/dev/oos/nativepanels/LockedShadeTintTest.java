package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LockedShadeTintTest {
  interface Keyguard {}
  static class KeyguardImpl implements Keyguard { boolean mKeyguardGoingAway; }
  enum State {
    KEYGUARD;
    int getBehindTint() { return 0xff000000; }
    float getBehindAlpha() { return .2f; }
  }

  static class Controller {
    final Keyguard mKeyguardStateController = new KeyguardImpl();
    float mQsExpansion, mTransitionToFullShadeProgress, mBouncerHiddenFraction = 1f;
    boolean mKeyguardOccluded, mDarkenWhileDragging;
    float getInterpolatedFraction() { return 1f; }
    float getDefaultScrimAlpha() { return .9f; }
    int tint;
    float opacity;
  }

  private void frame(Controller target, boolean full) throws Exception {
    // Each applyState starts with SystemUI's current values.
    target.tint = 0xff112233;
    target.opacity = .1f;
    new LockedShadeTint(Controller.class, State.class).apply(target, full, 0xcc808080,
        Reflect.field(Controller.class, "tint"), Reflect.field(Controller.class, "opacity"));
  }

  @Test public void reversalUsesCurrentStateAndDoesNotColourTheRestingLockScreen() throws Exception {
    Controller sc = new Controller();
    for (float progress : new float[]{0, .5f, 1, .5f, 0}) {
      sc.mTransitionToFullShadeProgress = progress;
      frame(sc, false);
      if (progress == 0) {
        assertEquals(0xff112233, sc.tint);
        assertEquals(.1f, sc.opacity, 0f);
      } else {
        assertEquals(progress == 1 ? 0x808080 : 0x404040, sc.tint & 0xffffff);
        assertEquals(.2f + .6f * progress, sc.opacity, .0001f);
      }
    }
    sc.mQsExpansion = .5f;
    sc.mTransitionToFullShadeProgress = .5f;
    frame(sc, false);
    assertEquals(0x606060, sc.tint & 0xffffff);
    assertEquals(.7f, sc.opacity, .0001f);
    frame(sc, true);
    assertEquals(0xcc808080, sc.tint);
    assertEquals(.85f, sc.opacity, .0001f);
  }

  @Test public void occlusionBouncerAndUnlockKeepNativeValues() throws Exception {
    Controller sc = new Controller();
    sc.mKeyguardOccluded = true;
    frame(sc, true);
    assertEquals(0xff112233, sc.tint);
    sc.mKeyguardOccluded = false;
    sc.mBouncerHiddenFraction = .99f;
    frame(sc, true);
    assertEquals(.1f, sc.opacity, 0f);
    sc.mBouncerHiddenFraction = 1f;
    ((KeyguardImpl)sc.mKeyguardStateController).mKeyguardGoingAway = true;
    frame(sc, true);
    assertEquals(0xff112233, sc.tint);
    assertEquals(0f, LockedShadeTint.progress(true, Float.NaN, 1f), 0f);
  }
}

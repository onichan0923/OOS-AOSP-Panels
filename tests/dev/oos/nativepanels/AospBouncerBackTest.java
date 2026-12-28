package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.view.View;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospBouncerBackTest {
  enum Mode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINFour, PINSix }

  static final class Host {
    final Host mPrimaryBouncerInteractor = this, mPrimaryBouncerView = this;
    final Host $securityContainerController = this, mSecurityViewFlipperController = this;
    final ViewFlipper views;
    Mode mCurrentSecurityMode = Mode.Pattern;
    boolean fullyShowing = true, fullscreen;
    int hidden, updated;
    Host(Activity activity) {
      views = new ViewFlipper(activity);
      views.addView(new View(activity));
      views.addView(new View(activity));
      activity.setContentView(views);
    }
    boolean isFullyShowing() { return fullyShowing; }
    boolean needsFullscreenBouncer() { return fullscreen; }
    Host getDelegate() { return this; }
    ViewFlipper getView() { return views; }
    void hideBouncer(boolean reset) {
      assertFalse(reset);
      hidden++;
      fullyShowing = false;
    }
    void updateStates() { assertFalse(fullyShowing); updated++; }
  }

  interface Dispatch { void run() throws Throwable; }
  private final AospBouncerBack back = new AospBouncerBack();
  private Host host;
  private int presses;

  @Before public void setUp() {
    host = new Host(Robolectric.buildActivity(Activity.class).setup().visible().get());
    back.track(host.views.getCurrentView(), Mode.Pattern);
  }

  private XposedInterface.Chain event(Runnable callback, Dispatch original) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> host;
          case "getArg" -> callback;
          case "proceed" -> { original.run(); yield null; }
          default -> throw new AssertionError(method);
        });
  }

  @Test public void resetWithoutAnimationClosesOnlyTheSameInputAfterSystemDispatch() throws Throwable {
    for (Mode mode : new Mode[]{Mode.Pattern, Mode.Password, Mode.PIN, Mode.PINFour, Mode.PINSix}) {
      host.mCurrentSecurityMode = mode;
      host.fullyShowing = true;
      back.track(host.views.getCurrentView(), mode);
      back.back(event(null, () -> {
        assertEquals(presses, host.hidden);
        presses++;
      }));
      assertEquals(presses, host.hidden);
      assertEquals(presses, host.updated);
    }
  }

  @Test public void realRetractCallbackCompletesOnceWithoutInvokingTheEmptyAnimation() throws Throwable {
    back.back(event(null, () -> back.retract(event(() -> {
      host.hideBouncer(false);
      host.updateStates();
    }, () -> fail("AOSP has no OOS retract animation")))));
    assertEquals(1, host.hidden);
    assertEquals(1, host.updated);
    assertTrue(back.report().contains("retractions=1"));
    assertTrue(back.report().contains("backResets=0"));
  }

  @Test public void avoidsDuplicateCleanupOrClosingAnInputThatReplacedTheOldOne() throws Throwable {
    back.back(event(null, () -> host.fullyShowing = false));
    host.fullyShowing = true;
    back.track(host.views.getChildAt(1), Mode.Pattern);
    back.back(event(null, () -> host.views.setDisplayedChild(1)));
    back.back(event(null, () -> host.mCurrentSecurityMode = Mode.SimPin));
    assertEquals(0, host.hidden);
    assertEquals(0, host.updated);
  }

  @Test public void fullscreenSimAndVendorViewsKeepSystemHandling() throws Throwable {
    host.fullscreen = true;
    back.back(event(null, () -> presses++));
    host.fullscreen = false;
    host.mCurrentSecurityMode = Mode.SimPin;
    host.views.setDisplayedChild(1);
    back.track(host.views.getCurrentView(), Mode.SimPin);
    back.back(event(null, () -> presses++));
    back.retract(event(() -> fail("SIM callback belongs to OOS"), () -> presses++));
    host.mCurrentSecurityMode = Mode.Pattern;
    back.back(event(null, () -> presses++));
    assertEquals(4, presses);
    assertEquals(0, host.hidden);
  }
}

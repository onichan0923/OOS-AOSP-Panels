package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;
import androidx.constraintlayout.motion.widget.MotionLayout;
import androidx.constraintlayout.motion.widget.MotionScene;
import androidx.constraintlayout.widget.ConstraintSet;
import dev.oos.nativepanels.AospCredentialBouncerTest.FixedMode;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospCredentialPinShapesTest {
  private static final class Adapter {
    List<String> shapes = List.of("flower", "star", "square");
  }

  private static final class Controller {
    long mPinLength = -1;
    FixedMode mSecurityMode = FixedMode.PIN;
    Users mSelectedUserInteractor = new Users();
    View mBackspaceKey, mOkButton;
  }

  private static final class Users {
    int selected = 10;
    int getSelectedUserId() { return selected; }
  }

  private static final class QuickUnlock {
    static int reported, reads;
    static int getCurrentUser() { return 10; }
    static int getNumericPwdLength(Context context, int user) {
      reads++;
      if (context == null || user != 10 || reported == -2) throw new IllegalStateException();
      return reported;
    }
  }

  private static AospPinAutoConfirm autoConfirm() throws Exception {
    var feature = new AospPinAutoConfirm();
    Reflect.field(AospPinAutoConfirm.class, "length").set(feature, Reflect.field(Controller.class, "mPinLength"));
    feature.ready = true;
    return feature;
  }

  @Test public void autoConfirmRequiresAnOwnedControllerAndKnownEligibleLength() throws Exception {
    var feature = autoConfirm();
    Controller controller = new Controller();
    controller.mPinLength = 6;
    assertFalse(feature.eligible(controller));
    feature.track(controller, FixedMode.PIN, true);
    for (int length : new int[]{-1, 0, 4, 5, 6, 7, 8}) {
      controller.mPinLength = length;
      assertEquals(length >= 6, feature.eligible(controller));
    }
    assertFalse(feature.eligible(new Object()));
  }

  @Test public void firstUnlockRespectsTheVerifiedFixedSixModeWithoutVendorApis() throws Exception {
    var feature = autoConfirm();
    Keypad pad = new Keypad(-1);
    feature.track(pad.controller, FixedMode.PINSix, true);
    assertTrue(feature.eligible(pad.controller));
    assertEquals(6, pad.controller.mPinLength);
    for (View button : List.of(pad.delete, pad.enter)) {
      assertEquals(ConstraintSet.VISIBILITY_MODE_IGNORE, pad.portrait.getVisibilityMode(button.getId()));
      assertEquals(ConstraintSet.VISIBILITY_MODE_IGNORE, pad.landscape.getVisibilityMode(button.getId()));
    }

    // A later controller must never inherit an earlier user's fixed mode.
    for (Object mode : new Object[]{FixedMode.PIN, FixedMode.PINFour, FixedMode.SimPin, FixedMode.SimPuk,
        AospCredentialBouncerTest.SwappedFixedMode.PINSix, "PINSix", null}) {
      Controller other = new Controller();
      feature.track(other, mode, true);
      assertEquals(-1, other.mPinLength);
      assertFalse(feature.eligible(other));
    }
  }

  @Test public void fixedSixFallbackHonorsOptOutAndNeverReplacesAReportedLength() throws Exception {
    var feature = autoConfirm();
    Keypad disabled = new Keypad(-1);
    feature.track(disabled.controller, FixedMode.PINSix, false);
    assertEquals(-1, disabled.controller.mPinLength);
    assertFalse(feature.eligible(disabled.controller));
    assertEquals(ConstraintSet.VISIBILITY_MODE_NORMAL,
        disabled.portrait.getVisibilityMode(disabled.enter.getId()));
    for (long length : new long[]{-2, 0, 4, 5, 6, 7, 8}) {
      Controller controller = new Controller();
      controller.mPinLength = length;
      feature.track(controller, FixedMode.PINSix, true);
      assertEquals(length, controller.mPinLength);
      assertEquals(length >= 6, feature.eligible(controller));
    }
  }

  @Test public void customFirstUnlockUsesTheVendorLengthOnlyAtBinding() throws Exception {
    var feature = autoConfirm();
    feature.resolveQuickUnlock(QuickUnlock.class, QuickUnlock.class);
    QuickUnlock.reads = 0;
    for (int reported : new int[]{7, 8, 16, -2, -1, 0, 4, 5, 6, 17, Integer.MAX_VALUE}) {
      Keypad pad = new Keypad(-1);
      QuickUnlock.reported = reported;
      int previous = QuickUnlock.reads;
      feature.track(pad.controller, FixedMode.PIN, true);
      boolean eligible = reported >= 7 && reported <= 16;
      assertEquals(eligible ? reported : -1, pad.controller.mPinLength);
      assertEquals(eligible, feature.eligible(pad.controller));
      assertEquals(eligible ? ConstraintSet.VISIBILITY_MODE_IGNORE : ConstraintSet.VISIBILITY_MODE_NORMAL,
          pad.portrait.getVisibilityMode(pad.enter.getId()));
      assertEquals(previous + 1, QuickUnlock.reads);
    }
  }

  @Test public void vendorLookupSkipsDisabledKnownMismatchedAndOtherUsers() throws Exception {
    var feature = autoConfirm();
    feature.resolveQuickUnlock(QuickUnlock.class, QuickUnlock.class);
    QuickUnlock.reported = 8;
    QuickUnlock.reads = 0;
    Keypad pad = new Keypad(-1);
    feature.track(pad.controller, FixedMode.PIN, false);
    for (FixedMode mode : FixedMode.values()) {
      if (mode != FixedMode.PIN && mode != FixedMode.PINSix) feature.track(pad.controller, mode, true);
    }
    pad.controller.mSecurityMode = FixedMode.SimPin;
    feature.track(pad.controller, FixedMode.PIN, true);
    pad.controller.mSecurityMode = FixedMode.PIN;
    pad.controller.mSelectedUserInteractor.selected = 0;
    feature.track(pad.controller, FixedMode.PIN, true);
    assertEquals(-1, pad.controller.mPinLength);
    pad.controller.mSelectedUserInteractor.selected = 10;
    pad.controller.mPinLength = 7;
    feature.track(pad.controller, FixedMode.PIN, true);
    assertEquals(7, pad.controller.mPinLength);
    assertEquals(0, QuickUnlock.reads);
  }

  private final class Keypad {
    final MotionLayout layout = new MotionLayout(activity);
    final Controller controller = new Controller();
    final View delete = key(), zero = key(), enter = key();
    final ConstraintSet portrait = new ConstraintSet(), landscape = new ConstraintSet();

    Keypad(int length) {
      controller.mPinLength = length;
      controller.mBackspaceKey = delete;
      controller.mOkButton = enter;
      MotionScene scene = new MotionScene(layout);
      portrait.clone(layout);
      landscape.clone(layout);
      scene.setConstraintSet(1, portrait);
      scene.setConstraintSet(2, landscape);
      scene.setTransition(new MotionScene.Transition(3, scene, 1, 2));
      layout.setScene(scene);
    }

    private View key() {
      View view = new View(activity);
      view.setId(View.generateViewId());
      layout.addView(view, 100, 100);
      return view;
    }
  }

  private Keypad drawFirstFrame(boolean enabled) throws Exception {
    Keypad pad = new Keypad(6);
    activity.setContentView(pad.layout);
    autoConfirm().track(pad.controller, FixedMode.PIN, enabled);
    // SystemUI hides both keys on attach, after MotionLayout captured the visible XML.
    pad.delete.setVisibility(View.INVISIBLE);
    pad.enter.setVisibility(View.INVISIBLE);
    pad.layout.setTransition(1, 2);
    pad.layout.jumpToState(1);
    int size = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
    pad.layout.measure(size, size);
    pad.layout.layout(0, 0, 400, 400);
    pad.layout.draw(new Canvas());
    return pad;
  }

  @Test public void firstDrawPreservesThePinControllersHiddenActions() throws Exception {
    Keypad pad = drawFirstFrame(true);
    assertEquals(View.INVISIBLE, pad.delete.getVisibility());
    assertEquals(View.INVISIBLE, pad.enter.getVisibility());
    assertEquals(ConstraintSet.VISIBILITY_MODE_NORMAL, pad.portrait.getVisibilityMode(pad.zero.getId()));
  }

  @Test public void unmodifiedMotionLayoutReplaysOriginalVisibility() throws Exception {
    Keypad pad = drawFirstFrame(false);
    assertEquals(View.VISIBLE, pad.delete.getVisibility());
    assertEquals(View.VISIBLE, pad.enter.getVisibility());
  }

  @Test public void postureChangesKeepTheCurrentPinActions() throws Exception {
    Keypad pad = new Keypad(7);
    autoConfirm().track(pad.controller, FixedMode.PIN, true);
    // A digit reveals just delete. Clearing it hides delete again.
    pad.enter.setVisibility(View.INVISIBLE);
    pad.landscape.applyTo(pad.layout);
    assertEquals(View.VISIBLE, pad.delete.getVisibility());
    assertEquals(View.INVISIBLE, pad.enter.getVisibility());
    pad.delete.setVisibility(View.INVISIBLE);
    pad.portrait.applyTo(pad.layout);
    assertEquals(View.INVISIBLE, pad.delete.getVisibility());
    assertEquals(View.INVISIBLE, pad.enter.getVisibility());
    // SystemUI can still restore both actions if it suspends auto-confirm.
    pad.delete.setVisibility(View.VISIBLE);
    pad.enter.setVisibility(View.VISIBLE);
    pad.landscape.applyTo(pad.layout);
    assertEquals(View.VISIBLE, pad.delete.getVisibility());
    assertEquals(View.VISIBLE, pad.enter.getVisibility());
  }

  @Test public void manualAndIneligiblePinLayoutsKeepTheirOriginalVisibilityRules() throws Exception {
    for (int length : new int[]{-1, 4, 6}) {
      Keypad pad = new Keypad(length);
      autoConfirm().track(pad.controller, FixedMode.PIN, length != 6);
      for (View button : List.of(pad.delete, pad.enter)) {
        assertEquals(ConstraintSet.VISIBILITY_MODE_NORMAL, pad.portrait.getVisibilityMode(button.getId()));
        assertEquals(View.VISIBLE, button.getVisibility());
      }
    }
  }

  private static final class Regular extends View {
    final Adapter mPinShapeAdapter = new Adapter();
    Regular(Activity activity) { super(activity); }
  }

  private final AospPinShapes rotation = new AospPinShapes();
  private Activity activity;
  private FrameLayout entry;
  private Regular regular;

  @Before public void prepare() throws Exception {
    activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    entry = new FrameLayout(activity);
    regular = new Regular(activity);
    entry.addView(regular);
    activity.setContentView(entry);
    rotation.resolve(Regular.class, Adapter.class);
    rotation.track(entry);
  }

  private Object draw(Adapter target, int position) throws Throwable {
    return rotation.lookup((XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> target;
          case "proceed" -> {
            int index = args == null ? position : (int) ((Object[]) args[0])[0];
            yield target.shapes.get(index);
          }
          default -> throw new AssertionError(method);
        }));
  }

  @Test public void reusingAPositionAdvancesThroughTheExistingShuffleAndWraps() throws Throwable {
    Adapter adapter = regular.mPinShapeAdapter;
    assertEquals("flower", draw(adapter, 0));
    assertEquals("star", draw(adapter, 0));
    rotation.track(entry);
    assertEquals("square", draw(adapter, 1));
    assertEquals("flower", draw(adapter, 1));
    assertEquals(List.of("flower", "star", "square"), adapter.shapes);
  }

  @Test public void hintingAndOtherScreensKeepTheirPositionsWithoutConsumingAShape() throws Throwable {
    Adapter adapter = regular.mPinShapeAdapter;
    assertEquals("flower", draw(adapter, 0));
    Adapter unrelated = new Adapter();
    assertEquals("square", draw(unrelated, 2));
    entry.removeAllViews();
    entry.addView(new View(activity));
    assertEquals("flower", draw(adapter, 0));
    assertEquals("flower", draw(adapter, 0));
    entry.removeAllViews();
    entry.addView(regular);
    entry.setVisibility(View.GONE);
    assertEquals("flower", draw(adapter, 0));
    entry.setVisibility(View.VISIBLE);
    assertEquals("star", draw(adapter, 0));
  }
}

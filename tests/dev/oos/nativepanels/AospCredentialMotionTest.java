package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.ViewFlipper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port-mdpi")
public class AospCredentialMotionTest {
  Activity activity;
  ViewFlipper flipper;
  FrameLayout screen;

  @Before public void prepare() {
    activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    flipper = new ViewFlipper(activity);
    screen = new FrameLayout(activity);
    flipper.addView(screen);
    flipper.addView(new View(activity));
    activity.setContentView(flipper);
  }

  static final class Key extends View {
    final Motion mAnimator = new Motion(this);
    Key(Activity context) { super(context); }
  }

  static final class Motion {
    final View mAnimatable;
    AnimatorSet mExpandAnimatorSet = new AnimatorSet().setDuration(33);
    AnimatorSet mContractAnimatorSet = new AnimatorSet().setDuration(300);
    Motion(View key) { mAnimatable = key; }
  }

  @Test public void retimesOnlyOwnedPinButtonsIncludingRecreatedColorAnimators() throws Exception {
    var timing = new AospPinMotion();
    timing.resolve(Motion.class);
    Key key = new Key(activity), unrelated = new Key(activity);
    Motion motion = key.mAnimator;
    timing.track(key);
    assertEquals(100, motion.mExpandAnimatorSet.getDuration());
    assertEquals(.5f, motion.mExpandAnimatorSet.getInterpolator().getInterpolation(.5f), .001f);
    assertEquals(420, motion.mContractAnimatorSet.getDuration());
    assertTrue(motion.mContractAnimatorSet.getInterpolator().getInterpolation(.5f) > .8f);
    motion.mContractAnimatorSet = new AnimatorSet();
    var child = ValueAnimator.ofFloat(0, 1);
    child.setStartDelay(50);
    motion.mContractAnimatorSet.play(child);
    timing.update(motion);
    assertEquals(420, motion.mContractAnimatorSet.getDuration());
    assertEquals(0, child.getStartDelay());
    timing.update(unrelated.mAnimator);
    assertEquals(33, unrelated.mAnimator.mExpandAnimatorSet.getDuration());
    assertEquals(300, unrelated.mAnimator.mContractAnimatorSet.getDuration());
  }

  enum Mode { Correct, Wrong }

  @Test public void pinRisesAsOneLayerOnlyOnceAndEndsCleanlyOnInterruption() {
    Key key = new Key(activity);
    screen.addView(key);
    var clock = ValueAnimator.ofFloat(0, 1);
    var entrance = new AospPinMotion.Entrance(screen, clock);
    entrance.onViewAttachedToWindow(screen);
    entrance.onPreDraw();
    assertEquals(250, clock.getDuration());
    assertEquals(0, screen.getAlpha(), 0);
    assertEquals(48, screen.getTranslationY(), 0);
    clock.setCurrentPlayTime(125);
    float halfway = screen.getAlpha();
    assertTrue(halfway > 0 && halfway < 1);
    assertEquals(48 * (1 - halfway), screen.getTranslationY(), .01f);
    entrance.onPreDraw();
    assertEquals(halfway, screen.getAlpha(), 0);
    assertEquals(1, key.getAlpha(), 0);
    assertEquals(0, key.getTranslationY(), 0);
    assertFalse(key.mAnimator.mExpandAnimatorSet.isStarted());
    flipper.setDisplayedChild(1);
    entrance.onPreDraw();
    assertFalse(clock.isStarted());
    assertEquals(1, screen.getAlpha(), 0);
    assertEquals(0, screen.getTranslationY(), 0);
    flipper.setDisplayedChild(0);
    entrance.onPreDraw();
    assertTrue(clock.isStarted());
    entrance.onViewDetachedFromWindow(screen);
    assertFalse(clock.isStarted());
    assertEquals(1, screen.getAlpha(), 0);
    assertEquals(0, screen.getTranslationY(), 0);
  }

  @Test public void lockHidesBeforeInflationAndRestoresOnCancelSimSwitchOrDetach() {
    var transition = new AospBouncerSurface.EnteringLock();
    View icon = new View(activity);
    screen.addView(icon);
    icon.setTransitionAlpha(.65f);
    for (var mode : AospCredentialBouncerTest.FixedMode.values()) {
      transition.begin(icon, mode);
      transition.begin(icon, mode);
      boolean credential = switch (mode) {
        case PIN, PINFour, PINSix, Password, Pattern -> true;
        default -> false;
      };
      assertEquals(credential ? 0f : .65f, icon.getTransitionAlpha(), 0);
      transition.clear();
      assertEquals(.65f, icon.getTransitionAlpha(), 0);
    }
    transition.begin(icon, AospCredentialBouncerTest.Mode.PIN);
    transition.begin(icon, AospCredentialBouncerTest.Mode.SimPin);
    assertEquals(.65f, icon.getTransitionAlpha(), 0);
    transition.begin(icon, AospCredentialBouncerTest.Mode.Password);
    screen.removeView(icon);
    assertEquals(.65f, icon.getTransitionAlpha(), 0);
  }

  @Test public void sharedTopLockRestoresAfterTheLastPageAndKeepsOemStateChanges() {
    var icon = new FrameLayout(activity);
    icon.setClickable(true);
    icon.setLongClickable(true);
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    icon.setTransitionAlpha(.75f);
    AospBouncerSurface.HiddenControl.hide(icon);
    AospBouncerSurface.HiddenControl.hide(icon);
    icon.setAlpha(.4f);
    AospBouncerSurface.HiddenControl.release(icon);
    assertEquals(0, icon.getTransitionAlpha(), 0);
    assertFalse(icon.isClickable());
    assertFalse(icon.isLongClickable());
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, icon.getImportantForAccessibility());
    icon.setVisibility(View.INVISIBLE);
    AospBouncerSurface.HiddenControl.release(icon);
    assertEquals(View.INVISIBLE, icon.getVisibility());
    assertEquals(.4f, icon.getAlpha(), 0);
    assertEquals(.75f, icon.getTransitionAlpha(), 0);
    assertTrue(icon.isClickable());
    assertTrue(icon.isLongClickable());
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, icon.getImportantForAccessibility());
    AospBouncerSurface.HiddenControl.hide(icon);
    icon.setTransitionAlpha(.3f);
    AospBouncerSurface.HiddenControl.release(icon);
    assertEquals(.3f, icon.getTransitionAlpha(), 0);
  }

  static final class Dot {
    float alpha = 1, translationY, radius = 8;
  }
  static final class Dots extends View {
    final Dot[][] cells = new Dot[3][3];
    Mode mPatternDisplayMode = Mode.Correct;
    int mDotSize = 16;
    Dots(Activity context) {
      super(context);
      for (Dot[] row : cells) for (int i = 0; i < row.length; i++) row[i] = new Dot();
    }
    Dot[][] getCellStates() { return cells; }
  }

  @Test public void entryMovesAndFadesTheThreeRowsWithoutTranslatingTheTouchView() throws Exception {
    Dots dots = new Dots(activity);
    screen.addView(dots);
    var grid = new AospPatternMotion.Grid(screen, dots);
    assertTrue(grid.appear());
    grid.frame(0);
    for (int row = 0; row < 3; row++) {
      assertEquals(80 + 20 * row, dots.cells[row][0].translationY, 0);
      assertEquals(0, dots.cells[row][2].alpha, 0);
    }
    grid.frame(48);
    assertTrue(dots.cells[0][0].alpha > dots.cells[1][0].alpha);
    assertTrue(dots.cells[1][0].alpha > 0);
    assertEquals(0, dots.cells[2][0].alpha, 0);
    assertEquals(0, dots.getTranslationY(), 0);
    flipper.setDisplayedChild(1);
    grid.onPreDraw();
    assertFalse(grid.appear());
    for (Dot[] row : dots.cells) for (Dot dot : row) {
      assertEquals(1, dot.alpha, 0);
      assertEquals(0, dot.translationY, 0);
    }
  }

  @Test public void wrongModeStaggersEachRowAndResetsWhenTheSystemClearsIt() throws Exception {
    Dots dots = new Dots(activity);
    screen.addView(dots);
    var grid = new AospPatternMotion.Grid(screen, dots);
    grid.appear();
    grid.frame(35);
    dots.mPatternDisplayMode = Mode.Wrong;
    grid.onPreDraw();
    grid.frame(50);
    assertEquals(1, dots.cells[2][0].alpha, 0);
    assertEquals(6, dots.cells[0][0].radius, 0);
    assertEquals(7.32f, dots.cells[1][2].radius, .01f);
    assertEquals(8, dots.cells[2][0].radius, 0);
    grid.frame(116);
    assertTrue(dots.cells[0][0].radius > 6);
    assertEquals(6, dots.cells[2][0].radius, 0);
    dots.mPatternDisplayMode = Mode.Correct;
    grid.onPreDraw();
    for (Dot[] row : dots.cells) for (Dot dot : row) assertEquals(8, dot.radius, 0);
    dots.mPatternDisplayMode = Mode.Wrong;
    grid.onPreDraw();
    grid.frame(50);
    grid.onViewDetachedFromWindow(screen);
    assertEquals(8, dots.cells[0][0].radius, 0);
  }

  private XposedInterface.Chain change(TextView target, String text, boolean animate, boolean expectOriginal) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> target;
          case "getArg" -> (int) args[0] == 0 ? text : animate;
          case "proceed" -> {
            if (expectOriginal) assertNull(args);
            else assertArrayEquals(new Object[]{text, false}, (Object[]) args[0]);
            target.setText(text);
            yield null;
          }
          default -> throw new AssertionError(method);
        });
  }

  @Test public void statusCrossfadeSurvivesInterruptionsAndLeavesOtherLabelsAndEditorsAlone() throws Throwable {
    TextView status = new TextView(activity);
    status.setText("First");
    screen.addView(status);
    status.layout(0, 0, 320, 56);
    var messages = new AospBouncerMessages();
    messages.track(status, 10);
    assertEquals(10, ((FrameLayout.LayoutParams) status.getLayoutParams()).topMargin);
    messages.update(change(status, "Next", true, false));
    var labels = (Map<?, ?>) Reflect.get(messages, "labels");
    var fade = (ValueAnimator) labels.get(status);
    assertEquals(300, fade.getDuration());
    fade.setCurrentPlayTime(150);
    assertTrue(status.getAlpha() > 0 && status.getAlpha() < 1);
    assertEquals("Next", status.getText().toString());
    messages.update(change(status, "Last", false, true));
    assertFalse(fade.isStarted());
    assertEquals(1, status.getAlpha(), 0);
    assertEquals("Last", status.getText().toString());
    assertNull(labels.get(status));
    messages.track(new EditText(activity), 0);
    assertEquals(1, labels.size());
    messages.update(change(new TextView(activity), "Other", true, true));
  }
}

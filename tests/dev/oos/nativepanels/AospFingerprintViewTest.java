package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.ViewFlipper;
import java.time.Duration;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class AospFingerprintViewTest {
  private Activity activity;
  private FrameLayout outer, content;
  private Drawable originalOuter, originalContent;
  private ViewFlipper flipper;
  private RelativeLayout page;
  private LinearLayout heading;
  private TextView source, label;
  private Button shortcut;
  private AospFingerprintView view;
  private boolean biometric;
  private static final int BACKGROUND = 0xccffeef1;

  @Before public void setUp() {
    activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    outer = new FrameLayout(activity);
    content = new FrameLayout(activity);
    outer.setId(View.generateViewId());
    content.setId(View.generateViewId());
    outer.setBackgroundColor(Color.BLUE);
    content.setBackgroundColor(Color.GRAY);
    originalOuter = outer.getBackground();
    originalContent = content.getBackground();
    flipper = new ViewFlipper(activity);
    page = new RelativeLayout(activity);
    source = new TextView(activity);
    source.setText("Use fingerprint");
    source.setTransitionAlpha(.9f);
    source.setTextColor(Color.WHITE);
    shortcut = new Button(activity);
    shortcut.setClickable(true);
    shortcut.setFocusable(true);
    page.addView(source);
    page.addView(shortcut);
    flipper.addView(page);
    content.addView(flipper);
    outer.addView(content);
    activity.setContentView(outer);
    heading = new LinearLayout(activity);
    heading.setOrientation(LinearLayout.VERTICAL);
    heading.setGravity(Gravity.CENTER_HORIZONTAL);
    label = new TextView(activity);
    var textParams = new LinearLayout.LayoutParams(-2, -2);
    textParams.topMargin = 20;
    heading.addView(label, textParams);
    var params = new ViewGroup.MarginLayoutParams(-1, -1);
    params.topMargin = 94;
    heading.setLayoutParams(params);
    view = new AospFingerprintView(page, binding(page), () -> biometric);
  }

  private AospBouncerSurface.Binding binding(View screen) {
    return new AospBouncerSurface.Binding(screen, outer.getId(), content.getId(), BACKGROUND);
  }

  private void show() {
    view.installHeading(heading, label);
    view.listen(source, Color.BLACK, shortcut);
    assertTrue(view.onPreDraw());
    assertSame(originalOuter, outer.getBackground());
    biometric = true;
    assertTrue(view.onPreDraw());
  }

  @Test public void onlyBiometricGetsTheCredentialSurfaceAndNonInteractiveNativeHeading() {
    show();
    assertEquals(BACKGROUND, ((ColorDrawable) outer.getBackground()).getColor());
    assertEquals(Color.TRANSPARENT, ((ColorDrawable) content.getBackground()).getColor());
    assertEquals(View.VISIBLE, heading.getVisibility());
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, heading.getImportantForAccessibility());
    assertFalse(label.isFocusable());
    assertFalse(label.isClickable());
    assertEquals(Color.BLACK, label.getCurrentTextColor());
    assertEquals("Use fingerprint", label.getText().toString());
    assertEquals(0f, source.getTransitionAlpha(), 0f);
    assertFalse(shortcut.isClickable());
    assertFalse(shortcut.isFocusable());
    assertEquals(0f, shortcut.getTransitionAlpha(), 0f);

    source.setText("請重試");
    source.setAlpha(.4f);
    view.onPreDraw();
    assertEquals("請重試", label.getText().toString());
    assertEquals(.4f, heading.getAlpha(), .001f);
    source.setVisibility(View.INVISIBLE);
    view.onPreDraw();
    assertEquals(View.INVISIBLE, heading.getVisibility());
    biometric = false;
    view.onPreDraw();
    assertSame(originalOuter, outer.getBackground());
    assertSame(originalContent, content.getBackground());
    assertEquals(.9f, source.getTransitionAlpha(), .001f);
    assertTrue(shortcut.isClickable());
    assertTrue(shortcut.isFocusable());
  }

  @Test @Config(qualifiers = "w411dp-h905dp-560dpi")
  public void statusMessageReplacesBothXmlInsetsWithTheComposeTopSpacing() {
    source.setText("指紋認証ロック解除");
    show();
    var metrics = label.getResources().getDisplayMetrics();
    page.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(3168, View.MeasureSpec.EXACTLY));
    page.layout(0, 0, 1440, 3168);
    assertEquals(322, heading.getTop() + label.getTop());
    assertEquals(720, heading.getLeft() + label.getLeft() + label.getWidth() / 2, 1);
    assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18, metrics), label.getTextSize(), .1f);
    int line = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24, metrics));
    assertEquals(line, label.getLineHeight(), 1);
    assertTrue(label.getHeight() >= line);
    assertFalse(label.getIncludeFontPadding());
  }

  @Test public void accessibilityRetainsTheExplicitPasswordAction() {
    Shadows.shadowOf(activity.getSystemService(AccessibilityManager.class)).setEnabled(true);
    show();
    assertTrue(shortcut.isClickable());
    assertEquals(1f, shortcut.getTransitionAlpha(), 0f);
  }

  @Test public void initialDrawFollowsSystemUiModeSelectionAndUsesDarkThemeForeground() {
    view.installHeading(heading, label);
    view.listen(source, 0xffffdcea, null);
    var tree = page.getViewTreeObserver();
    tree.addOnPreDrawListener(() -> {
      biometric = true;
      return true;
    });
    tree.dispatchOnGlobalLayout();
    tree.dispatchOnPreDraw();
    assertEquals(0xffffdcea, label.getCurrentTextColor());
    assertEquals(View.VISIBLE, heading.getVisibility());
    assertEquals(BACKGROUND, ((ColorDrawable) outer.getBackground()).getColor());
    assertTrue(shortcut.isClickable());
    flipper.addView(new View(activity));
    flipper.setDisplayedChild(1);
    tree.dispatchOnPreDraw();
    assertSame(originalOuter, outer.getBackground());
    assertEquals(View.INVISIBLE, heading.getVisibility());
  }

  @Test public void noAlternateLayoutUsesOriginalLabelAndRestoresItsColorsOnDetach() {
    var colors = source.getTextColors();
    view.listen(source, Color.BLACK, shortcut);
    biometric = true;
    view.onPreDraw();
    assertEquals(Color.BLACK, source.getCurrentTextColor());
    assertEquals(.9f, source.getTransitionAlpha(), .001f);
    assertTrue(shortcut.isClickable());
    source.setTextColor(Color.WHITE);
    view.onPreDraw();
    assertEquals(Color.BLACK, source.getCurrentTextColor());
    flipper.removeAllViews();
    assertSame(colors, source.getTextColors());
    assertSame(originalOuter, outer.getBackground());
    assertSame(originalContent, content.getBackground());
  }

  @Test public void asynchronousCredentialSwitchDoesNotExposeTheWallpaperOrLeaveADoubleScrim() {
    show();
    Drawable prompt = outer.getBackground();
    view.switchingToCredentials();
    flipper.removeAllViews();
    outer.getViewTreeObserver().dispatchOnPreDraw();
    assertSame(prompt, outer.getBackground());
    View credential = new View(activity);
    flipper.addView(credential);
    binding(credential).listen();
    outer.getViewTreeObserver().dispatchOnPreDraw();
    assertNotSame(prompt, outer.getBackground());
    assertEquals(BACKGROUND, ((ColorDrawable) outer.getBackground()).getColor());
    flipper.removeAllViews();
    assertSame(originalOuter, outer.getBackground());
    assertSame(originalContent, content.getBackground());
  }

  @Test public void cancelledSwitchReleasesTheScrimIfNoPageArrives() {
    show();
    view.switchingToCredentials();
    flipper.removeAllViews();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(550));
    assertSame(originalOuter, outer.getBackground());
    assertSame(originalContent, content.getBackground());
  }

  @Test public void unrelatedIncomingPageDoesNotInheritThePrompt() {
    show();
    view.switchingToCredentials();
    flipper.removeAllViews();
    flipper.addView(new View(activity));
    outer.getViewTreeObserver().dispatchOnPreDraw();
    assertSame(originalOuter, outer.getBackground());
    assertSame(originalContent, content.getBackground());
  }
}

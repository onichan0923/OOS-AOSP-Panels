package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.os.BatteryManager;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ja-rJP")
public class ShadeDecorTest {
  @Test public void systemTouchFeedbackTracksLiveChangesAndReopensOnTheLockScreen() {
    var context = RuntimeEnvironment.getApplication();
    var resolver = context.getContentResolver();
    String key = android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED;
    var frame = new FrameLayout(context);
    var decor = new ShadeDecor(frame, null, null);
    android.provider.Settings.System.putInt(resolver, key, 0);
    decor.setOpen(true, false);
    decor.onViewAttachedToWindow(frame);
    assertFalse(decor.touchFeedbackEnabled());
    android.provider.Settings.System.putInt(resolver, key, 1);
    org.robolectric.shadows.ShadowLooper.idleMainLooper();
    assertTrue(decor.touchFeedbackEnabled());
    android.provider.Settings.System.putInt(resolver, key, 0);
    org.robolectric.shadows.ShadowLooper.idleMainLooper();
    assertFalse(decor.touchFeedbackEnabled());
    decor.onViewDetachedFromWindow(frame);
    android.provider.Settings.System.putInt(resolver, key, 1);
    org.robolectric.shadows.ShadowLooper.idleMainLooper();
    assertFalse(decor.touchFeedbackEnabled());
    decor.setOpen(true, true);
    decor.onViewAttachedToWindow(frame);
    assertTrue(decor.touchFeedbackEnabled());
    decor.onViewDetachedFromWindow(frame);
  }

  public static final class SplitFragment extends android.app.Fragment {
    public boolean isCustomizing() { return false; }
  }

  @Test @Config(qualifiers = "land")
  public void splitBrightnessMirrorKeepsTheSamePaneMarginsAndHeaderSpace() throws Exception {
    var app = RuntimeEnvironment.getApplication();
    var runtime = new PanelRuntime(null, getClass().getClassLoader());
    Reflect.field(PanelRuntime.class, "app").set(runtime, app);
    ShadeLayout layout = runtime.combinedQs.layout;
    var fragment = new SplitFragment();
    layout.select(fragment);
    Reflect.field(ShadeLayout.class, "editing").set(layout, SplitFragment.class.getMethod("isCustomizing"));
    FrameLayout panel = new FrameLayout(app);
    FrameLayout frame = new FrameLayout(app) {
      @Override public boolean isShown() { return true; }
      @Override public boolean hasWindowFocus() { return true; }
    };
    panel.setId(View.generateViewId());
    frame.setId(View.generateViewId());
    var panelId = Reflect.field(SplitShadeChrome.class, "panelId");
    var qsId = Reflect.field(SplitShadeChrome.class, "qsId");
    int oldPanel = panelId.getInt(null), oldQs = qsId.getInt(null);
    panelId.setInt(null, panel.getId());
    qsId.setInt(null, frame.getId());
    var margins = new FrameLayout.LayoutParams(640, -1);
    margins.topMargin = 120;
    margins.bottomMargin = 70;
    panel.addView(frame, margins);
    panel.layout(0, 0, 1280, 588);
    frame.layout(0, 0, 640, 588);
    var decor = new ShadeDecor(frame, layout, runtime);
    var visible = Reflect.field(BrightnessPreview.class, "visible");
    try {
      decor.install();
      FrameLayout host = decor.createHeaderHost(app);
      frame.addView(host);
      View row = host.getChildAt(0);
      decor.setOpen(true, false);
      decor.onPreDraw();
      assertSame(panel, row.getParent());
      int top = margins.topMargin;
      int spacer = decor.expandedGridHeaderHeight(true);
      assertTrue(top < 120);
      decor.expansion(1f);
      decor.scrollHeader(80);
      assertEquals(0, row.getScrollY());
      for (boolean mirror : new boolean[]{true, true, false, true, false}) {
        visible.setBoolean(decor.preview, mirror);
        decor.onPreDraw();
        assertEquals(top, margins.topMargin);
        assertEquals(0, margins.bottomMargin);
        assertEquals(spacer, decor.expandedGridHeaderHeight(true));
        assertSame(panel, row.getParent());
        assertEquals(1f, ((LinearLayout) row).getChildAt(0).getScaleX(), .001f);
        assertEquals(mirror ? View.INVISIBLE : View.VISIBLE, row.getVisibility());
      }
      decor.setOpen(false, false);
      assertSame(host, row.getParent());
      assertEquals(120, margins.topMargin);
      assertEquals(70, margins.bottomMargin);
    } finally {
      visible.setBoolean(decor.preview, false);
      panelId.setInt(null, oldPanel);
      qsId.setInt(null, oldQs);
      decor.dispose();
    }
  }

  @Test public void brightnessPreviewRestoresLayersOnUpAndCancelWithoutTakingInput() {
    Context context = RuntimeEnvironment.getApplication();
    FrameLayout frame = new FrameLayout(context);
    ShadeDecor decor = new ShadeDecor(frame, null, null);
    android.view.View layer = new android.view.View(context);
    for (int action : new int[]{android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL}) {
      android.view.MotionEvent start = android.view.MotionEvent.obtain(10, 10, android.view.MotionEvent.ACTION_DOWN, 24, 30, 0);
      android.view.MotionEvent end = android.view.MotionEvent.obtain(10, 20, action, 26, 30, 0);
      decor.preview.down(start);
      layer.setAlpha(.7f);
      layer.setTransitionAlpha(.85f);
      decor.preview.fade(layer);
      decor.preview.fade(layer);
      assertEquals(.7f, layer.getAlpha(), .001f);
      assertEquals(0f, layer.getTransitionAlpha(), .001f);
      assertEquals(android.view.View.VISIBLE, layer.getVisibility());
      decor.preview.finish(end);
      assertEquals(.85f, layer.getTransitionAlpha(), .001f);
      decor.preview.reset();
      assertEquals(.85f, layer.getTransitionAlpha(), .001f);
      start.recycle(); end.recycle();
    }
  }

  @Test public void nativeMediaBridgeOnlyReplacesItsOwnEntries() {
    Object first = new Object(), nativeUpdate = new Object();
    assertTrue(CombinedMedia.canSupply(null, null));
    assertTrue(CombinedMedia.canSupply(first, first));
    assertFalse(CombinedMedia.canSupply(nativeUpdate, null));
    assertFalse(CombinedMedia.canSupply(nativeUpdate, first));
  }

  @Test public void brightnessButtonIsBornInTheSliderAndSharesItsParentThroughoutExpansion() {
    Context context = RuntimeEnvironment.getApplication();
    FrameLayout frame = new FrameLayout(context);
    ShadeDecor decor = new ShadeDecor(frame, null, null);
    decor.install();
    FrameLayout slot = new FrameLayout(context);
    android.widget.ImageButton button = decor.createBrightnessButton(context);
    slot.addView(button);
    for (float progress : new float[]{0f, .1f, .5f, .98f, 1f, .5f, 0f}) {
      decor.expansion(progress);
      assertSame(slot, button.getParent());
      assertEquals(android.view.View.VISIBLE, button.getVisibility());
      assertEquals(0, frame.getChildCount()); // The QS frame has no header overlay.
    }
    android.widget.ImageButton replacement = decor.createBrightnessButton(context);
    assertNotSame(button, replacement);
    assertNull(replacement.getParent());
    decor.dispose();
  }

  @Test public void expandedSpacerAccountsForPanelPaddingWithoutCoveringTheHeader() {
    // Portrait keeps 8dp of the panel's 16dp padding under the date. Split only trims 2dp
    // of that padding, and honors a header already reserved by the surrounding pane.
    assertEquals(208, ShadeDecor.expandedSpacer(200, 16, 8) + 16);
    assertEquals(62, ShadeDecor.expandedSpacer(48, 16, 2) + 16);
    assertEquals(0, ShadeDecor.expandedSpacer(0, 16, 2));
    assertEquals(200, ShadeDecor.expandedSpacer(200, 4, 8) + 4);
    assertEquals(200, ShadeDecor.expandedSpacer(200, 0, 8));
  }

  @Test public void automaticModeChangesBothButtonShapeAndSelection() throws Exception {
    Context c = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(c), null, null);
    var automatic = ShadeDecor.class.getDeclaredField("automatic");
    var paint = ShadeDecor.class.getDeclaredMethod("paintButton", android.widget.ImageButton.class);
    automatic.setAccessible(true);
    paint.setAccessible(true);
    android.widget.ImageButton view = decor.createBrightnessButton(c);
    float inactive = 0;
    for (boolean selected : new boolean[]{false, true}) {
      automatic.setBoolean(decor, selected);
      paint.invoke(decor, view);
      var ripple = (android.graphics.drawable.RippleDrawable) view.getBackground();
      float radius = ((android.graphics.drawable.GradientDrawable) ripple.getDrawable(0)).getCornerRadius();
      assertEquals(selected, view.isSelected());
      if (selected) assertTrue(radius < inactive);
      else inactive = radius;
    }
  }

  @Test public void brightnessColorsFollowTheTilePaletteWhenThemeOrModeChanges() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    android.widget.ImageButton button = decor.createBrightnessButton(context);
    var state = ShadeDecor.class.getDeclaredField("automatic");
    var repaint = ShadeDecor.class.getDeclaredMethod("paintButton", android.widget.ImageButton.class);
    var style = ShadeDecor.class.getDeclaredMethod("style");
    state.setAccessible(true);
    repaint.setAccessible(true);
    style.setAccessible(true);
    state.setBoolean(decor, true);
    var light = new ShadeDecor.ButtonColors(0xff805060, 0xffffffff, 0xaaeee3e4, 0xff201a1b);
    var dark = new ShadeDecor.ButtonColors(0xffffaec9, 0xff491629, 0x99302528, 0xffeadfe1);
    for (var colors : new ShadeDecor.ButtonColors[]{light, dark, light}) {
      decor.setButtonColors(button, colors);
      style.invoke(decor); // Opening the shade must not overwrite the Compose palette.
      for (boolean active : new boolean[]{true, false, true}) {
        state.setBoolean(decor, active);
        repaint.invoke(decor, button);
        var ripple = (android.graphics.drawable.RippleDrawable) button.getBackground();
        var fill = (android.graphics.drawable.GradientDrawable) ripple.getDrawable(0);
        assertEquals(active ? colors.activeBackground() : colors.inactiveBackground(), fill.getColor().getDefaultColor());
        assertEquals(active ? colors.activeIcon() : colors.inactiveIcon(), button.getImageTintList().getDefaultColor());
      }
    }
  }

  @Test public void launcherUsesMaskedForegroundAndMonochrome() {
    Context c = RuntimeEnvironment.getApplication();
    AdaptiveIconDrawable icon = (AdaptiveIconDrawable) c.getDrawable(c.getApplicationInfo().icon);
    assertNotNull(icon.getBackground());
    assertNotNull(icon.getForeground());
    assertNotNull(icon.getMonochrome());
  }

  @Test @Config(qualifiers = "notnight")
  public void launcherBackgroundUsesTheSystemAccent() {
    assertLauncherBackground(android.R.color.system_accent1_600);
  }

  @Test @Config(qualifiers = "night")
  public void launcherBackgroundUsesADarkerAccentAtNight() {
    assertLauncherBackground(android.R.color.system_accent1_700);
  }

  private void assertLauncherBackground(int color) {
    Context c = RuntimeEnvironment.getApplication();
    AdaptiveIconDrawable icon = (AdaptiveIconDrawable) c.getDrawable(c.getApplicationInfo().icon);
    var background = (android.graphics.drawable.ColorDrawable) icon.getBackground();
    assertEquals(c.getColor(color), background.getColor());
    assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
        android.graphics.Color.WHITE, background.getColor()) >= 4.5);
  }

  @Test public void headerFollowsClosingAndReversingWithoutWaitingForQsExpansion() {
    Context c = RuntimeEnvironment.getApplication();
    FrameLayout frame = new FrameLayout(c);
    ShadeDecor decor = new ShadeDecor(frame, null, null);
    decor.install();
    decor.setOpen(true, false);
    decor.headerTranslation(-20f);
    FrameLayout host = decor.createHeaderHost(c);
    assertEquals(-20f, host.getTranslationY(), .001f);
    for (float y : new float[]{0f, -16f, -43f, -21f, -61f, 0f}) {
      decor.headerTranslation(y);
      assertEquals(y, host.getTranslationY(), .001f);
      assertEquals(decor.headerHeight(), host.getLayoutParams().height);
    }
    decor.expansion(.5f);
    assertTrue(host.getLayoutParams().height > decor.headerHeight());
    host.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(decor.expandedHeight(), View.MeasureSpec.EXACTLY));
    host.layout(0, 0, 900, decor.expandedHeight());
    for (float p : new float[]{.7f, 1f, .6f, .2f, .01f}) {
      decor.expansion(p);
      assertEquals(decor.expandedHeight(), host.getLayoutParams().height);
      assertFalse(host.isLayoutRequested());
    }
    decor.expansion(0f);
    assertEquals(decor.headerHeight(), host.getLayoutParams().height);
    android.view.View icons = host.getChildAt(0);
    FrameLayout recreated = decor.createHeaderHost(c);
    assertEquals(0, host.getChildCount());
    assertSame(icons, recreated.getChildAt(0));
    decor.dispose();
    assertEquals(0, recreated.getChildCount());
  }

  @Test public void nativeContainerOffsetIsOnlyAppliedOnce() {
    assertEquals(-45f, ShadeDecor.remainingTranslation(-60f, -15f), .001f);
    assertEquals(0f, ShadeDecor.remainingTranslation(-60f, -60f), .001f);
    assertEquals(0f, ShadeDecor.remainingTranslation(-60f, -82f), .001f);
    assertEquals(20f, ShadeDecor.remainingTranslation(35f, 15f), .001f);
    assertEquals(0f, ShadeDecor.remainingTranslation(0f, -10f), .001f);
  }

  @Test public void mapsOnlyOosStandardTransportActionsToSystemUiGlyphs() {
    assertEquals("ic_media_play_button", CombinedMedia.transportResource("qs_media_container_action_pause"));
    assertEquals("ic_media_play_button", CombinedMedia.transportResource("qs_media_container_action_play"));
    assertEquals("ic_media_prev", CombinedMedia.transportResource("qs_media_container_action_pre"));
    assertEquals("ic_media_next", CombinedMedia.transportResource("qs_media_container_action_after"));
    assertNull(CombinedMedia.transportResource("ic_media_play_button"));
    assertNull(CombinedMedia.transportResource("qs_media_container_like_song"));
    assertNull(CombinedMedia.transportResource(null));
  }

  public record Action(Drawable icon, Runnable getAction, CharSequence getContentDescription,
      Drawable getBackground, Integer getRebindId, Object getMediaActionEx) {
    public Action copy(Drawable glyph, Runnable callback, CharSequence label, Drawable bg, Integer id, Object extra) {
      return new Action(glyph, callback, label, bg, id, extra);
    }
  }

  @Test public void restoresMissingDrawableWithoutChangingTheOosActionOrInventingCallbacks() throws Exception {
    int[] clicks = {0};
    var actions = new CombinedMedia.ActionCopy(Action.class);
    var original = new Action(null, () -> clicks[0]++, "Previous", new ColorDrawable(), 71, new Object());
    Drawable glyph = new ColorDrawable();
    var supplied = (Action) actions.withIcon(original, glyph, original.getMediaActionEx());
    assertNull(original.icon());
    assertSame(glyph, supplied.icon());
    assertEquals(original, supplied.copy(null, supplied.getAction(), supplied.getContentDescription(),
        supplied.getBackground(), supplied.getRebindId(), supplied.getMediaActionEx()));
    assertEquals(0, clicks[0]);
    supplied.getAction().run();
    assertEquals(1, clicks[0]);
    assertNull(actions.withIcon(new Action(null, null, "", null, null, null), glyph, null));
    assertNull(actions.withIcon(original, null, null));
  }

  @Test public void oneClockMovesAndScalesContinuouslyThroughReversals() {
    Context c = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(c), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(c);
    assertEquals(1, host.getChildCount());
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    TextClock clock = (TextClock) row.getChildAt(0);
    View date = row.getChildAt(1);
    int extra = decor.expandedHeight() - decor.headerHeight();
    int compact = decor.headerHeight() - row.getPaddingTop();
    assertTrue(extra > 0);
    for (float p : new float[]{0f, .07f, .14f, .49f, .5f, .51f, .58f, .79f, 1f, .51f, .49f, 0f}) {
      decor.expansion(p);
      decor.positionHeader(Float.NaN, 0f);
      int height = host.getLayoutParams().height;
      host.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
      host.layout(0, 0, 900, height);
      decor.positionHeader(Float.NaN, 0f);
      assertSame(clock, row.getChildAt(0));
      assertEquals(1f, clock.getAlpha(), .001f);
      assertEquals(1f + 1.57f * p, clock.getScaleX(), .001f);
      assertEquals(clock.getScaleX(), clock.getScaleY(), .001f);
      float center = clock.getY() + clock.getHeight() * .5f;
      assertEquals(row.getPaddingTop() + (compact + (extra - compact) * p) * .5f, center, 1f);
      assertEquals(0f, clock.getPivotX(), .001f);
      if (p >= .14f && p <= .58f) assertEquals(0f, date.getAlpha(), .001f);
      if (p == 0f || p == 1f) assertEquals(1f, date.getAlpha(), .001f);
    }
    row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    decor.expansion(.5f);
    decor.positionHeader(Float.NaN, 0f);
    assertEquals(clock.getWidth(), clock.getPivotX(), .001f);
    decor.dispose();
  }

  @Test public void secondsChangeLiveInBothHourFormatsWithoutChangingTheDate() throws Exception {
    try (TestSystemUiReceiver system = new TestSystemUiReceiver()) {
      system.selectCombinedQs();
      Context context = RuntimeEnvironment.getApplication();
      ShadeLayout layout = system.runtime.combinedQs.layout;
      ShadeDecor decor = new ShadeDecor(new FrameLayout(context), layout, system.runtime);
      Reflect.field(ShadeLayout.class, "decor").set(layout, new java.lang.ref.WeakReference<>(decor));
      decor.install();
      LinearLayout row = (LinearLayout) decor.createHeaderHost(context).getChildAt(0);
      TextClock clock = (TextClock) row.getChildAt(0);
      TextClock date = (TextClock) row.getChildAt(1);
      CharSequence day = date.getFormat24Hour();
      assertFalse(clock.getFormat24Hour().toString().contains("s"));
      for (boolean enabled : new boolean[]{true, false}) {
        Intent command = new Intent().putExtra("command", "set")
            .putExtra("feature", Protocol.QS_CLOCK_SECONDS).putExtra("enabled", enabled);
        assertEquals(1, system.runtime.handleCommand(command).code());
        assertEquals(enabled, clock.getFormat12Hour().toString().contains("s"));
        assertEquals(enabled, clock.getFormat24Hour().toString().contains("s"));
        assertEquals(enabled, "tnum".equals(clock.getFontFeatureSettings()));
        assertEquals(day, date.getFormat24Hour());
      }
      decor.dispose();
    }
  }

  @Test public void headerUsesTheEmphasizedClockAndMediumDateWithoutRestylingBattery() {
    Context context = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(context);
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    TextClock clock = (TextClock) row.getChildAt(0);
    TextClock date = (TextClock) row.getChildAt(1);
    LinearLayout details = (LinearLayout) row.getChildAt(2);
    TextView battery = (TextView) details.getChildAt(0);
    Typeface family = Typeface.create("variable-body-medium-emphasized", Typeface.NORMAL);
    if (Typeface.DEFAULT.equals(family)) assertEquals(500, clock.getTypeface().getWeight());
    else assertEquals(family, clock.getTypeface());
    assertEquals(500, date.getTypeface().getWeight());
    assertEquals(0f, date.getLetterSpacing(), .001f);
    assertEquals(new TextView(context).getTypeface(), battery.getTypeface());
    decor.dispose();
  }

  @Test public void scrollingToThePlayerKeepsTheDateAndIconsAboveBrightnessAtDifferentDisplaySizes() {
    Context app = RuntimeEnvironment.getApplication();
    for (int dpi : new int[]{420, 480}) for (float font : new float[]{1f, 1.5f}) {
      Configuration config = new Configuration(app.getResources().getConfiguration());
      config.densityDpi = dpi;
      config.fontScale = font;
      config.screenWidthDp = 1080 * 160 / dpi;
      config.screenHeightDp = 2376 * 160 / dpi;
      Context context = app.createConfigurationContext(config);
      ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
      decor.install();
      FrameLayout host = decor.createHeaderHost(context);
      LinearLayout row = (LinearLayout)host.getChildAt(0);
      decor.setOpen(true, false);
      decor.expansion(1f);
      int height = decor.expandedHeight();
      host.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
      host.layout(0, 0, 1080, height);
      decor.positionHeader(Float.NaN, 0f);
      int padding = 16 * dpi / 160;
      int sliderTop = ShadeDecor.expandedSpacer(height, padding, padding / 2) + padding;
      // The scroller reports absolute pixels, including repeated values on media changes.
      int end = 40 * dpi / 160;
      for (int y : new int[]{0, end / 2, end, end, end / 3, 0}) {
        decor.scrollHeader(y);
        assertEquals(y, row.getScrollY());
        for (int child : new int[]{1, 2}) {
          View item = row.getChildAt(child);
          float bottom = item.getY() + item.getHeight() - row.getScrollY();
          assertTrue(bottom <= sliderTop - y);
        }
        assertEquals(height, decor.expandedHeight());
      }
      decor.scrollHeader(end);
      decor.expansion(0f);
      decor.scrollHeader(end);
      assertEquals(0, row.getScrollY());
      decor.expansion(1f);
      decor.scrollHeader(end);
      decor.setOpen(false, false);
      decor.scrollHeader(end);
      assertEquals(0, row.getScrollY());
      decor.dispose();
    }
  }

  @Test public void largerSystemFontsKeepTheClockScaleAndSeparateDateRow() {
    Context app = RuntimeEnvironment.getApplication();
    Configuration config = new Configuration(app.getResources().getConfiguration());
    config.fontScale = 1.5f;
    config.densityDpi = 560;
    Context context = app.createConfigurationContext(config);
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(context);
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    TextClock clock = (TextClock) row.getChildAt(0);
    TextClock date = (TextClock) row.getChildAt(1);
    row.dispatchConfigurationChanged(config);
    decor.expansion(1f);
    decor.positionHeader(Float.NaN, 0f);
    host.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(decor.expandedHeight(), View.MeasureSpec.EXACTLY));
    host.layout(0, 0, 1440, decor.expandedHeight());
    decor.positionHeader(Float.NaN, 0f);
    // View resolves the requested text direction during measurement.
    assertEquals(View.TEXT_DIRECTION_LOCALE, clock.getTextDirection());
    assertEquals(2.57f, clock.getScaleX(), .001f);
    assertEquals(500, date.getTypeface().getWeight());
    assertTrue(clock.getHeight() >= clock.getLineHeight());
    assertTrue(date.getHeight() >= date.getLineHeight());
    float clockBottom = clock.getY() + clock.getHeight() * (1f + clock.getScaleY()) * .5f;
    assertTrue(clockBottom <= date.getY());
    decor.dispose();
  }

  @Test
  @Config(qualifiers = "en-rUS-w320dp-h700dp-xhdpi")
  public void longClockScalesToFitTheAvailableWidth() {
    Context app = RuntimeEnvironment.getApplication();
    Configuration config = new Configuration(app.getResources().getConfiguration());
    config.fontScale = 1.8f;
    Context context = app.createConfigurationContext(config);
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(context);
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    TextClock clock = (TextClock) row.getChildAt(0);
    clock.setText("11:59:59 PM");
    for (float progress : new float[]{0f, .25f, .5f, .75f, 1f}) {
      decor.expansion(progress);
      decor.positionHeader(Float.NaN, 0f);
      int height = host.getLayoutParams().height;
      host.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
      host.layout(0, 0, 640, height);
      decor.positionHeader(Float.NaN, 0f);
      float end = clock.getX() + clock.getWidth() * clock.getScaleX();
      assertTrue(end <= row.getWidth() - row.getPaddingRight() + .01f);
      assertTrue(clock.getY() - (clock.getScaleY() - 1f) * clock.getHeight() * .5f >= row.getPaddingTop());
    }
    assertTrue(clock.getScaleX() > 1f && clock.getScaleX() < 2.57f);
    decor.dispose();
  }

  public static final class ClockGraph {
    int launches;
    Intent calendar;
    final ClockGraph activityStarter = this;
    public void postStartActivityDismissingKeyguard(Intent intent, int delay) { calendar = intent; }
    final ClockGraph clockInteractorProvider = this;
    public ClockGraph get() { return this; }
    public void launchClockActivity() { launches++; }
  }

  @Test public void onlyTheVisibleClockOpensTheSystemClockAction() {
    var activity = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
    var runtime = new PanelRuntime(null, getClass().getClassLoader());
    var graph = new ClockGraph();
    runtime.graph = graph;
    ShadeDecor decor = new ShadeDecor(new FrameLayout(activity), null, runtime);
    decor.install();
    FrameLayout host = decor.createHeaderHost(activity);
    activity.setContentView(host);
    LinearLayout row = (LinearLayout)host.getChildAt(0);
    View active = row.getChildAt(0), date = row.getChildAt(1);
    decor.setOpen(true, false);
    for (float progress : new float[]{0f, .3f, .49f, .51f, .7f, 1f, 0f}) {
      decor.expansion(progress);
      decor.positionHeader(Float.NaN, 0f);
      host.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(decor.expandedHeight(), View.MeasureSpec.EXACTLY));
      host.layout(0, 0, 900, decor.expandedHeight());
      decor.positionHeader(Float.NaN, 0f);
      assertTrue(active.isClickable() && active.isFocusable());
      assertEquals("android.widget.Button", active.getAccessibilityClassName());
      assertEquals(date.getAlpha() > 0f, date.isClickable());
      int[] xy = new int[2];
      active.getLocationInWindow(xy);
      assertTrue(decor.hitClock(xy[0] + 1, xy[1] + 1));
      assertFalse(decor.hitClock(899, xy[1] + 1));
      int before = graph.launches;
      graph.calendar = null;
      date.performClick();
      if (date.getAlpha() > 0f) {
        assertNotNull(graph.calendar);
        assertTrue(graph.calendar.getSelector().hasCategory(Intent.CATEGORY_APP_CALENDAR));
      } else assertNull(graph.calendar);
      assertEquals(before, graph.launches);
      int[] origin = new int[2];
      host.getLocationInWindow(origin);
      float x = xy[0] - origin[0] + 1, y = xy[1] - origin[1] + 1;
      dispatchTap(host, x, y, MotionEvent.ACTION_CANCEL);
      assertEquals(before, graph.launches);
      dispatchTap(host, x, y, MotionEvent.ACTION_UP);
      assertEquals(before + 1, graph.launches);
    }
    runtime.graph = new ClockGraph();
    decor.setOpen(true, true);
    decor.positionHeader(1f, 0f);
    active.performClick();
    assertEquals(1, ((ClockGraph)runtime.graph).launches);
    decor.setOpen(false, false);
    active.performClick();
    date.performClick();
    assertNull(((ClockGraph)runtime.graph).calendar);
    assertEquals(1, ((ClockGraph)runtime.graph).launches);
    runtime.graph = null;
    decor.positionHeader(1f, 0f);
    assertFalse(active.hasOnClickListeners());
    decor.dispose();
  }

  @Test
  @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
  public void dateReceivesTapsAtItsVisiblePositionAfterExpansion() throws Exception {
    try (var controller = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
      var activity = controller.get();
      var runtime = new PanelRuntime(null, getClass().getClassLoader());
      var graph = new ClockGraph();
      runtime.graph = graph;
      ShadeDecor decor = new ShadeDecor(new FrameLayout(activity), null, runtime);
      decor.install();
      FrameLayout host = decor.createHeaderHost(activity);
      activity.setContentView(host);
      decor.setOpen(true, false);
      TextClock date = (TextClock)Reflect.field(ShadeDecor.class, "date").get(decor);
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      record Step(float expansion, int scrollY) {}
      for (Step step : new Step[]{new Step(0, 0), new Step(1, 0), new Step(.35f, 0),
          new Step(1, 0), new Step(1, 48), new Step(0, 0)}) {
        float progress = step.expansion();
        decor.expansion(progress);
        decor.scrollHeader(step.scrollY());
        int height = decor.expandedHeight();
        host.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 900, height);
        decor.positionHeader(Float.NaN, 0f);
        int[] origin = new int[2], pos = new int[2];
        host.getLocationInWindow(origin);
        date.getLocationInWindow(pos);
        var line = date.getLayout();
        float start = pos[0] + date.getTotalPaddingLeft() - date.getScrollX() + line.getLineLeft(0);
        float x = start + line.getLineWidth(0) / 4f;
        float y = pos[1] + date.getHeight() / 2f;
        boolean visible = date.getAlpha() > 0f;
        assertEquals("hit at expansion " + progress, visible, decor.hitDate(x, y));
        if (step.scrollY() > 0) assertFalse(decor.hitDate(x, y + step.scrollY()));
        assertFalse(decor.hitDate(start + line.getLineWidth(0) + 10, y));
        graph.calendar = null;
        dispatchTap(host, x - origin[0], y - origin[1], MotionEvent.ACTION_CANCEL);
        assertNull(graph.calendar);
        dispatchTap(host, x - origin[0], y - origin[1], MotionEvent.ACTION_UP);
        assertEquals("calendar at expansion " + progress, visible, graph.calendar != null);
        assertEquals(0, graph.launches);
      }
      decor.dispose();
    }
  }

  private static void dispatchTap(View host, float x, float y, int endAction) {
    long t = android.os.SystemClock.uptimeMillis();
    for (int action : new int[]{MotionEvent.ACTION_DOWN, endAction}) {
      MotionEvent event = MotionEvent.obtain(t, action == MotionEvent.ACTION_DOWN ? t : t + 30, action, x, y, 0);
      try { host.dispatchTouchEvent(event); }
      finally { event.recycle(); }
    }
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  }

  @Test public void directLockPullMovesAndFadesTheExpandedClockWithoutMorphingFromTheSmallClock() {
    Context context = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    FrameLayout host = decor.createHeaderHost(context);
    LinearLayout row = (LinearLayout) host.getChildAt(0);
    View clock = row.getChildAt(0), date = row.getChildAt(1), status = row.getChildAt(2);
    decor.positionHeader(1f, 0f);
    float restingClock = clock.getTranslationY(), restingStatus = status.getTranslationY();
    float density = context.getResources().getDisplayMetrics().density;
    for (float p : new float[]{.25f, .58f, .79f, .93f, .79f, .25f, 1f}) {
      float inherited = -12 * (1 - p) * density;
      decor.positionHeader(p, inherited);
      assertEquals(restingClock - (1 - p) * Math.round(48 * density), clock.getTranslationY() + inherited, .001f);
      assertEquals(restingStatus - (1 - p) * Math.round(72 * density), status.getTranslationY() + inherited, .001f);
      assertEquals(status.getTranslationY(), date.getTranslationY(), .001f);
      float alpha = Math.max(0f, (p - .58f) / .42f);
      assertEquals(alpha, row.getAlpha() * p, .001f);
      assertEquals(2.57f, clock.getScaleY(), .001f);
    }
    decor.positionHeader(Float.NaN, 0);
    assertEquals(1f, clock.getScaleY(), .001f);
    assertEquals(1f, row.getAlpha(), .001f);
    decor.dispose();
  }

  @Test public void liveLocaleSwitchReformatsTheSameHeaderInBothHourModes() {
    Context context = RuntimeEnvironment.getApplication();
    ShadeDecor decor = new ShadeDecor(new FrameLayout(context), null, null);
    decor.install();
    try {
      LinearLayout header = (LinearLayout)decor.createHeaderHost(context).getChildAt(0);
      TextClock date = (TextClock)header.getChildAt(1);
      Configuration config = new Configuration(context.getResources().getConfiguration());
      for (java.util.Locale locale : new java.util.Locale[]{java.util.Locale.US, java.util.Locale.JAPAN}) {
        config.setLocale(locale);
        header.dispatchConfigurationChanged(config);
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMEd");
        assertSame(date, header.getChildAt(1));
        assertEquals(locale, date.getTextLocale());
        assertEquals(pattern, date.getFormat12Hour());
        assertEquals(pattern, date.getFormat24Hour());
      }
    } finally {
      decor.dispose();
    }
  }

  @Test public void japaneseDateAndBatteryAreBoundToTheFrameLifecycle() {
    Context c = RuntimeEnvironment.getApplication();
    FrameLayout frame = new FrameLayout(c);
    ShadeDecor decor = new ShadeDecor(frame, null, null);
    decor.install();
    FrameLayout content = decor.createHeaderHost(c);
    LinearLayout header = (LinearLayout) content.getChildAt(0);
    LinearLayout details = (LinearLayout) header.getChildAt(2);
    assertTrue(header.getLayoutParams().height >= decor.headerHeight());
    assertEquals(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.JAPAN, "MMMEd"),
        ((TextClock)header.getChildAt(1)).getFormat24Hour());
    decor.setOpen(true, false);
    decor.onViewAttachedToWindow(frame);
    c.sendBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(BatteryManager.EXTRA_LEVEL, 17).putExtra(BatteryManager.EXTRA_SCALE, 20));
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals("85%", ((TextView) details.getChildAt(0)).getText().toString());
    decor.onViewDetachedFromWindow(frame);
    c.sendBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(BatteryManager.EXTRA_LEVEL, 10).putExtra(BatteryManager.EXTRA_SCALE, 20));
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals("85%", ((TextView) details.getChildAt(0)).getText().toString());
    decor.dispose();
    assertEquals(0, frame.getChildCount());
  }
}

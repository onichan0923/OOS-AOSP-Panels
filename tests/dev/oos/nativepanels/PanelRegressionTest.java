package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.widget.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PanelRegressionTest {
  @Test public void adjacentCapsuleKeepsItsPaletteThroughBothDirectionsOfASwipe() {
    int on = android.view.Display.STATE_ON;
    int[] widths = {1, 60, 190, 191, 192, 650, 192, 191, 190, 60, 1};
    for (int width : widths) {
      assertTrue(LockscreenCapsuleColors.compact(width, 191, 3.5f, on));
      assertFalse(LockscreenCapsuleColors.compact(width, 191, 3.5f, android.view.Display.STATE_DOZE));
      assertFalse(LockscreenCapsuleColors.compact(width, 337, 3.5f, on));
    }
    assertFalse(LockscreenCapsuleColors.compact(0, 191, 3.5f, on));
    assertFalse(LockscreenCapsuleColors.compact(-1, 191, 3.5f, on));
  }

  @Test public void capsuleTintKeepsArtworkAndFollowsATranslatedLabel() {
    Context context = RuntimeEnvironment.getApplication();
    FrameLayout row = new FrameLayout(context);
    ImageView image = new ImageView(context);
    TextView title = new TextView(context);
    row.addView(image);
    row.addView(title);
    row.layout(0, 0, 100, 32);
    image.layout(0, 0, 32, 32);
    title.layout(32, 0, 80, 32);
    title.setTranslationX(10);
    Bitmap pixels = Bitmap.createBitmap(100, 32, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(pixels);
    int layer = canvas.saveLayer(0, 0, 100, 32, null);
    android.graphics.Paint paint = new android.graphics.Paint();
    paint.setColor(Color.RED);
    canvas.drawRect(0, 0, 16, 32, paint);
    paint.setColor(Color.BLUE);
    canvas.drawRect(16, 0, 32, 32, paint);
    paint.setColor(0x80ffffff);
    canvas.drawRect(42, 8, 92, 24, paint);
    LockscreenCapsuleColors.tintLabels(canvas, row, Color.BLACK);
    canvas.restoreToCount(layer);
    assertEquals(Color.RED, pixels.getPixel(8, 8));
    assertEquals(Color.BLUE, pixels.getPixel(24, 8));
    assertEquals(Color.TRANSPARENT, pixels.getPixel(64, 4));
    assertEquals(0x80000000, pixels.getPixel(88, 16));
    assertEquals(1, canvas.getSaveCount());
  }

  @Test public void recordingTileUsesRoundDotAndFullAospRing() {
    var icon = CombinedTileClicks.recordingMask(RuntimeEnvironment.getApplication());
    Bitmap pixels = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888);
    icon.setBounds(0, 0, 240, 240);
    icon.draw(new Canvas(pixels));
    assertEquals(255, Color.alpha(pixels.getPixel(120, 120)));
    assertEquals(255, Color.alpha(pixels.getPixel(120, 85)));
    assertEquals(0, Color.alpha(pixels.getPixel(85, 85))); // Outside a round dot.
    assertEquals(255, Color.alpha(pixels.getPixel(120, 24))); // At least 19dp across.
  }

  @Test public void playerRemainsInTheUnfadedParentInBothDragDirections() {
    assertEquals("quick", MovableMedia.transitionHost("quick", "full", "quick", "full", "full"));
    assertEquals("quick", MovableMedia.transitionHost("quick", "full", "full", "quick", "quick"));
    assertEquals("full", MovableMedia.transitionHost("quick", "full", "full", "edit", "full"));
    assertEquals("full", MovableMedia.transitionHost("quick", "full", "edit", "full", "full"));
    assertNull(MovableMedia.transitionHost("quick", "full", "other", "edit", null));
  }

  private final Context ctx = RuntimeEnvironment.getApplication();

  @Test public void recordingTileKeepsItsManifestLabelWhenSystemUiHasNoMatchingResource() {
    assertEquals("", NativeRecording.tileLabel(null));
    assertEquals("", NativeRecording.tileLabel(ctx));
  }

  private void activity(String pkg, String name, String action, String category) {
    ActivityInfo info = new ActivityInfo();
    info.name = name;
    info.packageName = pkg;
    info.enabled = info.exported = true;
    ComponentName component = new ComponentName(pkg, name);
    var pm = Shadows.shadowOf(ctx.getPackageManager());
    pm.addOrUpdateActivity(info);
    IntentFilter filter = new IntentFilter(action);
    filter.addCategory(category);
    pm.addIntentFilterForActivity(component, filter);
  }

  @Test public void calculatorResolvesTheInstalledLauncherClass() {
    String pkg = CalculatorLaunch.GOOGLE;
    assertNull(CalculatorLaunch.launcher(ctx.getPackageManager(), true));
    activity(pkg, pkg + ".NewLauncher", Intent.ACTION_MAIN, Intent.CATEGORY_LAUNCHER);
    Intent intent = CalculatorLaunch.launcher(ctx.getPackageManager(), true);
    assertNotNull(intent);
    assertEquals(new ComponentName(pkg, pkg + ".NewLauncher"), intent.getComponent());
    activity("com.coloros.calculator", "com.coloros.calculator.Main", CalculatorLaunch.VENDOR_ACTION, Intent.CATEGORY_DEFAULT);
    assertNull(CalculatorLaunch.launcher(ctx.getPackageManager(), true));
    assertEquals(intent.getComponent(), CalculatorLaunch.launcher(ctx.getPackageManager(), false).getComponent());
  }

  @Test public void staleExitCannotBlankTheNextOpenOrOverrideDisabledQs() {
    assertTrue(CombinedSettingsLaunch.hideAtRest(0, 99, 100));
    assertFalse(CombinedSettingsLaunch.hideAtRest(0, 100, 100));
    assertFalse(CombinedSettingsLaunch.hideAtRest(.001f, 99, 100));
    assertFalse(CombinedSettingsLaunch.hideAtRest(Float.NaN, 99, 100));
    assertTrue(CombinedQsExpansion.needsPlacement(1f, true, false, false));
    assertTrue(CombinedQsExpansion.needsPlacement(1f, true, true, false));
    assertFalse(CombinedQsExpansion.needsPlacement(1f, true, true, true));
    assertFalse(CombinedQsExpansion.needsPlacement(1f, false, false, false));
    assertFalse(CombinedQsExpansion.needsPlacement(.98f, true, false, false));
    assertFalse(CombinedQsExpansion.needsPlacement(Float.NaN, true, false, false));
  }

  @Test public void staleHostAndFirstPullAfterRecordingRecomputeOnlySettledEnabledBounds() {
    assertTrue(CombinedQsExpansion.refreshBounds(.99998f, true, true, true, false));
    assertTrue(CombinedQsExpansion.refreshBounds(1, true, false, false, false));
    assertTrue(CombinedQsExpansion.refreshBounds(1, true, false, true, true));
    assertFalse(CombinedQsExpansion.refreshBounds(1, true, false, true, false));
    assertFalse(CombinedQsExpansion.refreshBounds(1, false, true, false, true));
    assertFalse(CombinedQsExpansion.refreshBounds(.9f, true, true, true, true));
    assertFalse(CombinedQsExpansion.refreshBounds(Float.NaN, true, true, false, true));
  }

  @Test public void recordingRefreshArmsAtStartAndStopEvenWithoutAnIntermediatePull() {
    CombinedQsExpansion expansion = new CombinedQsExpansion();
    expansion.recordingChanged(true);
    assertTrue(expansion.report().contains("QS recovery: record-start pending"));
    expansion.recordingChanged(true);
    expansion.recordingChanged(false);
    assertTrue(expansion.report().contains("QS recovery: post-record pending"));
    expansion.recordingChanged(true);
    assertTrue(expansion.report().contains("QS recovery: record-start pending"));
    expansion.reset();
    assertTrue(expansion.report().contains("QS recovery: none"));
  }

  static final class HeaderHolder {
    boolean isPlaced, transparent;
    HeaderHolder getLayoutNode() { return this; }
    HeaderHolder getMeasurePassDelegate$ui() { return this; }
    HeaderHolder getOuterCoordinator$ui() { return this; }
    boolean isTransparent() { return transparent; }
  }

  @Test public void actualHeaderPlacementCanDisagreeWithTheVisibleFrame() throws Throwable {
    HeaderHolder holder = new HeaderHolder();
    assertFalse(CombinedQsExpansion.needsPlacement(1, true, true, true));
    assertEquals(QsContentPlacement.State.UNPLACED, QsContentPlacement.inspectHolder(holder));
    holder.isPlaced = true;
    holder.transparent = true;
    assertEquals(QsContentPlacement.State.TRANSPARENT, QsContentPlacement.inspectHolder(holder));
    assertTrue(CombinedQsExpansion.refreshBounds(1, true, QsContentPlacement.inspectHolder(holder).missing(), true, false));
    holder.transparent = false;
    assertEquals(QsContentPlacement.State.PLACED, QsContentPlacement.inspectHolder(holder));
    assertFalse(QsContentPlacement.inspectHolder(holder).missing());
    assertFalse(QsContentPlacement.inspect(null).missing());
  }

  @Test public void bottomCapsuleUsesShortcutPaletteAndLeavesTallCardsAndDozeAlone() {
    assertEquals(android.R.color.system_neutral2_800, LockscreenCapsuleColors.background(true));
    assertEquals(android.R.color.system_neutral1_100, LockscreenCapsuleColors.foreground(true));
    assertEquals(android.R.color.system_neutral2_50, LockscreenCapsuleColors.background(false));
    assertEquals(android.R.color.system_neutral1_800, LockscreenCapsuleColors.foreground(false));
    assertTrue(LockscreenCapsuleColors.compact(650, 191, 3.5f, android.view.Display.STATE_ON));
    assertFalse(LockscreenCapsuleColors.compact(650, 191, 3.5f, android.view.Display.STATE_DOZE));
    assertFalse(LockscreenCapsuleColors.compact(650, 375, 3.5f, android.view.Display.STATE_ON));
    assertFalse(LockscreenCapsuleColors.compact(0, 0, 3.5f, android.view.Display.STATE_ON));
  }

  @Test public void fullyExpandedTilesFollowTheClosingShadeWithoutReexpanding() {
    assertEquals(1f, CombinedSettingsLaunch.closingExpansion(1, 1), 0);
    assertEquals(.48f, CombinedSettingsLaunch.closingExpansion(1, .48f), 0);
    assertEquals(.2f, CombinedSettingsLaunch.closingExpansion(.2f, .48f), 0);
    assertEquals(0f, CombinedSettingsLaunch.closingExpansion(1, 0), 0);
    assertEquals(-1f, CombinedSettingsLaunch.closingExpansion(-1, .5f), 0);
    assertEquals(.8f, CombinedSettingsLaunch.closingExpansion(.8f, Float.NaN), 0);
  }

  @Test public void relocationPreservesTileIdentityAndDistinguishesThirdPartyComponents() {
    String wifi = CombinedEditor.itemKey("wifi");
    assertEquals(wifi, CombinedEditor.itemKey(new String("wifi")));
    assertNotEquals(wifi, CombinedEditor.itemKey("bt"));
    assertNotEquals(CombinedEditor.itemKey("custom(com.example/.A)"), CombinedEditor.itemKey("custom(com.example/.B)"));
    assertNull(CombinedEditor.itemKey(null));
    assertNull(CombinedEditor.itemKey(""));
  }

  @Test public void disclosureKeepsTheVpnLinkSpanAndClickHandler() {
    LinearLayout body = new LinearLayout(ctx);
    TextView text = new TextView(ctx);
    body.addView(text);
    SpannableString label = new SpannableString("VPN settings");
    URLSpan span = new URLSpan("test://vpn");
    label.setSpan(span, 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    text.setText(label);
    text.setOnClickListener(v -> v.setTag("clicked"));
    CombinedFooter.applyTextColors(body, ColorStateList.valueOf(0xffeeeeee), ColorStateList.valueOf(0xffabcdef));
    assertEquals(0xffeeeeee, text.getCurrentTextColor());
    assertEquals(0xffabcdef, text.getLinkTextColors().getDefaultColor());
    assertSame(span, ((Spanned)text.getText()).getSpans(0, label.length(), URLSpan.class)[0]);
    assertTrue(text.performClick());
    assertEquals("clicked", text.getTag());
  }

  @Test public void rotationGlyphFollowsTheActiveState() {
    assertEquals("qs_auto_rotate_icon_on", CombinedTileClicks.rotationDrawable(2));
    assertEquals("qs_auto_rotate_icon_off", CombinedTileClicks.rotationDrawable(1));
    assertEquals("qs_auto_rotate_icon_off", CombinedTileClicks.rotationDrawable(0));
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.widget.*;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PanelRegressionTest {
  private static XposedInterface.Chain capsuleDraw(Canvas canvas, Runnable draw) {
    return (XposedInterface.Chain)Proxy.newProxyInstance(PanelRegressionTest.class.getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getArg" -> canvas;
          case "proceed" -> { draw.run(); yield null; }
          default -> throw new AssertionError(method);
        });
  }

  @Test public void capsuleUsesOriginalHandleMaskAndOpacityThroughoutSwipeAndReversal() throws Throwable {
    Bitmap pixels = Bitmap.createBitmap(48, 20, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(pixels);
    Paint tint = LockscreenCapsuleColors.tintPaint(Color.GREEN);
    Paint source = new Paint();
    int[] frames = {1, 5, 16, 40, 12, 3, 28, 1};
    int[] calls = {0};
    for (int width : frames) {
      pixels.eraseColor(Color.TRANSPARENT);
      pixels.setPixel(1, 6, Color.BLUE);
      LockscreenCapsuleColors.drawTinted(capsuleDraw(canvas, () -> {
        calls[0]++;
        // OOS draws a moving background with a translucent edge and cuts out
        // the inverse handle path. None of those pixels belong to the parent.
        int layer = canvas.saveLayer(null, null);
        canvas.translate(4, 0);
        source.setColor(Color.RED);
        canvas.drawRect(0, 0, width, 20, source);
        source.setColor(0x80ffffff);
        canvas.drawRect(width, 0, width + 1, 20, source);
        canvas.clipRect(0, 0, width, 3);
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        canvas.restoreToCount(layer);
      }), tint);
      assertEquals(Color.BLUE, pixels.getPixel(1, 6));
      assertEquals(Color.TRANSPARENT, pixels.getPixel(4, 1));
      assertEquals(Color.GREEN, pixels.getPixel(3 + width, 6));
      assertEquals(0x8000ff00, pixels.getPixel(4 + width, 6));
      assertEquals(Color.TRANSPARENT, pixels.getPixel(5 + width, 6));
      assertEquals(1, canvas.getSaveCount());
    }
    assertEquals(frames.length, calls[0]);
  }

  @Test public void interruptedCapsuleDrawRestoresParentCanvas() {
    Canvas canvas = new Canvas(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888));
    assertThrows(IllegalStateException.class, () -> LockscreenCapsuleColors.drawTinted(capsuleDraw(canvas, () -> {
      canvas.save();
      canvas.clipRect(0, 0, 2, 2);
      throw new IllegalStateException("draw cancelled");
    }), LockscreenCapsuleColors.tintPaint(Color.RED)));
    assertEquals(1, canvas.getSaveCount());
    assertEquals(16, canvas.getClipBounds().width());
  }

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

  @Test public void capsuleYieldsOnSleepAndFollowsTheNativeSpringOnWake() {
    Context context = RuntimeEnvironment.getApplication();
    FrameLayout container = new FrameLayout(context), item = new FrameLayout(context);
    ImageView backdrop = new ImageView(context), ear = new ImageView(context);
    container.addView(item);
    container.addView(ear);
    item.addView(backdrop);
    LockscreenCapsuleColors colors = new LockscreenCapsuleColors();
    assertEquals(255, colors.tintAmount(item, backdrop));
    assertEquals(255, colors.tintAmount(item, item));
    assertEquals(255, colors.tintAmount(ear, ear));
    colors.wakefulness(3);
    assertEquals(0, colors.tintAmount(item, backdrop));
    assertEquals(0, colors.tintAmount(item, item));
    assertEquals(0, colors.tintAmount(ear, ear));
    colors.aodProgress(container, .3f);
    assertEquals(0, colors.tintAmount(item, item));
    colors.aodProgress(container, 1f);
    colors.wakefulness(0);
    colors.wakefulness(1);
    FrameLayout other = new FrameLayout(context);
    for (float progress : new float[]{1.05f, 1f, .8f, .5f, .25f, .7f, .01f, 0f, -.01f}) {
      colors.aodProgress(container, progress);
      int expected = Math.max(0, Math.min(255, Math.round(255f * (1f - progress))));
      assertEquals(expected, colors.tintAmount(item, backdrop));
      assertEquals(expected, colors.tintAmount(item, item));
      assertEquals(expected, colors.tintAmount(ear, ear));
      assertEquals(255, colors.tintAmount(other, other));
    }
    colors.wakefulness(0);
    colors.aodProgress(container, 0f);
    assertEquals(0, colors.tintAmount(item, item));
    colors.wakefulness(2);
    assertEquals(255, colors.tintAmount(item, item));
  }

  @Test public void rapidWakeStartsAtTheActualSleepPositionAndEndsWithoutASnap() {
    Context context = RuntimeEnvironment.getApplication();
    FrameLayout container = new FrameLayout(context), item = new FrameLayout(context);
    container.addView(item);
    LockscreenCapsuleColors colors = new LockscreenCapsuleColors();
    colors.wakefulness(3);
    colors.aodProgress(container, .4f);
    colors.wakefulness(1);
    assertEquals(0, colors.tintAmount(item, item));
    colors.aodProgress(container, .2f);
    assertEquals(128, colors.tintAmount(item, item));
    colors.wakefulness(2);
    assertEquals(128, colors.tintAmount(item, item));
    colors.aodProgress(container, .002f);
    assertEquals(254, colors.tintAmount(item, item));
    colors.aodProgress(container, 0f);
    assertEquals(255, colors.tintAmount(item, item));
  }

  @Test public void wakeTintPreservesBothBackgroundAndLabelOpacity() throws Throwable {
    TextView label = new TextView(RuntimeEnvironment.getApplication());
    label.layout(0, 0, 4, 4);
    Bitmap pixels = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(pixels);
    for (int amount : new int[]{0, 64, 128, 192, 255}) {
      int color = Color.argb(amount, 0, 0, 255);
      pixels.eraseColor(Color.TRANSPARENT);
      LockscreenCapsuleColors.drawTinted(capsuleDraw(canvas,
          () -> canvas.drawColor(0x80ff0000)), LockscreenCapsuleColors.tintPaint(color));
      int bg = pixels.getPixel(2, 2);
      pixels.eraseColor(0x80ff0000);
      LockscreenCapsuleColors.tintLabels(canvas, label, color);
      for (int pixel : new int[]{bg, pixels.getPixel(2, 2)}) {
        assertEquals(128, Color.alpha(pixel));
        assertEquals(255 - amount, Color.red(pixel), 2);
        assertEquals(amount, Color.blue(pixel), 2);
      }
    }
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

  @Test @Config(qualifiers = "xxxhdpi")
  public void recordingTileUsesRoundDotAndFullAospRing() {
    assertEquals(0x7f0700b4, R.drawable.ic_screenrecord);
    assertNotEquals(R.drawable.ic_refresh, R.drawable.ic_screenrecord);
    String resource = CombinedTileClicks.gridDrawable("custom(dev.oos.nativepanels/.NativeRecordingTile)", 1);
    // The test APK has no SystemUI resources, exercising the bundled AOSP fallback.
    var icon = RecordingTileIcon.load(RuntimeEnvironment.getApplication(), resource);
    for (int slot : new int[]{112, 128}) {
      int mid = slot / 2;
      Bitmap pixels = Bitmap.createBitmap(slot, slot, Bitmap.Config.ARGB_8888);
      icon.setBounds(0, 0, slot, slot);
      icon.draw(new Canvas(pixels));
      assertEquals(255, Color.alpha(pixels.getPixel(mid, mid)));
      assertEquals(255, Color.alpha(pixels.getPixel(mid, mid - 19)));
      assertEquals(0, Color.alpha(pixels.getPixel(mid - 18, mid - 18)));
      assertEquals(255, Color.alpha(pixels.getPixel(mid, mid - 51)));
      assertEquals(0, Color.alpha(pixels.getPixel(mid, mid - 55)));
      icon = icon.getConstantState().newDrawable();
    }
  }

  @Test public void playerRemainsInTheUnfadedParentInBothDragDirections() {
    assertEquals("quick", MovableMedia.transitionHost("quick", "full", "quick", "full", "full"));
    assertEquals("quick", MovableMedia.transitionHost("quick", "full", "full", "quick", "quick"));
    assertEquals("full", MovableMedia.transitionHost("quick", "full", "full", "edit", "full"));
    assertEquals("full", MovableMedia.transitionHost("quick", "full", "edit", "full", "full"));
    assertNull(MovableMedia.transitionHost("quick", "full", "other", "edit", null));
  }

  private final Context ctx = RuntimeEnvironment.getApplication();

  @Test public void mediaRippleIsLocalToTheTouchedCardAndUsesTheButtonsCenter() {
    Object node = new Object();
    var card = new android.graphics.RectF(60, 800, 1260, 1400);
    var button = new android.graphics.RectF(900, 1020, 1100, 1160);
    var target = MediaRipple.target(node, card, button, 914, 1035);
    assertSame(node, target.node());
    assertEquals(940f, target.x(), 0f);
    assertEquals(290f, target.y(), 0f);
    assertEquals(1880f, target.diameter(), 0f);
    assertNull(MediaRipple.target(node, card, button, 1290, 1035));
    assertNull(MediaRipple.target(node, new android.graphics.RectF(), button, 0, 0));
    assertTrue(MediaRipple.albumTag("com.android.systemui:id/album_art"));
    assertTrue(MediaRipple.albumTag("album_art"));
    assertFalse(MediaRipple.albumTag("com.android.systemui:id/media_carousel"));
    assertFalse(MediaRipple.albumTag(null));
  }

  @Test public void mergedCardBoundsDoNotMoveTheRippleToTheMiddleOfThePlayer() {
    var card = new android.graphics.RectF(20, 60, 320, 260);
    var tap = MediaRipple.target(new Object(), card, card, 62, 180);
    assertEquals(42f, tap.x(), 0f);
    assertEquals(120f, tap.y(), 0f);
  }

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

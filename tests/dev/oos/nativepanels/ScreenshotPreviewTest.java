package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.net.Uri;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Button;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.io.File;
import java.io.FileOutputStream;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBinder;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-mdpi")
public class ScreenshotPreviewTest {
  private final Context app = RuntimeEnvironment.getApplication();
  private final FrameLayout window = new FrameLayout(app);
  private final LinearLayout panel = new LinearLayout(app), actions = new LinearLayout(app);
  private final FrameLayout image = new FrameLayout(app);
  private final Button share = new Button(app), longer = new Button(app), collect = new Button(app);
  private final ScreenshotPreview.Buttons buttons = new ScreenshotPreview.Buttons(share, longer, collect, null, null);
  private final LinearLayout picker = new LinearLayout(app);

  @org.junit.Before public void inflateScreenshot171110() {
    var params = new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM | android.view.Gravity.START);
    params.setMarginStart(16);
    params.setMarginEnd(16);
    window.addView(panel, params);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.addView(image, new LinearLayout.LayoutParams(84, 185));
    panel.addView(actions, new LinearLayout.LayoutParams(-2, -2));
    actions.setMinimumHeight(200);
    actions.setOrientation(LinearLayout.VERTICAL);
    picker.setVisibility(View.GONE);
    actions.addView(picker, new LinearLayout.LayoutParams(-1, 40));
    for (Button button : new Button[]{collect, longer, share}) {
      var lp = new LinearLayout.LayoutParams(84, 42);
      lp.topMargin = 8;
      actions.addView(button, lp);
      button.setTextColor(0xffffffff);
    }
    share.setText("Share");
    longer.setText("Scroll");
    collect.setText("Save");
  }

  private void measure(int width) {
    window.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
    window.layout(0, 0, width, 300);
  }

  @Test public void keepsTheHostThumbnailAndClickTargetsOnOneSurface() throws Exception {
    int[] clicks = {0, 0, 0};
    ColorDrawable original = new ColorDrawable(0xff785640);
    image.setBackground(original);
    image.setOnClickListener(v -> clicks[0]++);
    share.setOnClickListener(v -> clicks[1]++);
    longer.setOnClickListener(v -> clicks[2]++);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411);
    assertNotNull(shelf);
    measure(411);
    assertSame(original, image.getBackground());
    assertFalse(image.getClipToOutline());
    assertSame(panel, image.getParent());
    assertEquals(LinearLayout.HORIZONTAL, actions.getOrientation());
    assertEquals(LinearLayout.HORIZONTAL, panel.getOrientation());
    assertEquals(185, image.getHeight());
    assertEquals(64, actions.getHeight());
    assertEquals(12, actions.getLeft() - image.getRight());
    assertEquals(8, share.getLeft() - longer.getRight());
    assertEquals(48, share.getWidth());
    assertEquals(48, share.getHeight());
    assertEquals(8, panel.getHeight() - image.getBottom());
    assertEquals("Scroll", longer.getText().toString());
    assertEquals("Share", share.getContentDescription());
    for (View v : new View[]{image, share, longer}) assertTrue(v.performClick());
    assertArrayEquals(new int[]{1, 1, 1}, clicks);
    Bitmap bitmap = Bitmap.createBitmap(411, 300, Bitmap.Config.ARGB_8888);
    window.draw(new Canvas(bitmap));
    int junction = panel.getLeft() + image.getRight() + 3;
    assertEquals(shelf.colors.surface, bitmap.getPixel(junction, 268));
    assertEquals(0, bitmap.getPixel(junction, 208));
    File dir = new File("build/screenshots");
    dir.mkdirs();
    try (var stream = new FileOutputStream(new File(dir, "screenshot-shelf.png"))) {
      bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
    }
    bitmap.recycle();
  }

  @Test @Config(qualifiers = "w411dp-h891dp-night-mdpi")
  public void allThreeIconsUseTheNightPaletteEvenAfterOosRecolorsTheText() {
    collect.setText("Mind Space");
    longer.setText("スクロール");
    share.setTextColor(0);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411);
    measure(411);
    assertEquals("Mind Space", collect.getContentDescription());
    assertEquals("スクロール", longer.getContentDescription());
    collect.setTextColor(0xffffffff);
    longer.setTextColor(0xffffffff);
    share.setText("共有");
    measure(411);
    Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
    for (Button button : new Button[]{share, longer, collect}) {
      assertEquals(48, button.getWidth());
      assertEquals(0, button.getLayout().getText().length());
      bitmap.eraseColor(0);
      button.draw(new Canvas(bitmap));
      assertEquals(shelf.colors.accent, bitmap.getPixel(8, 24));
      int pixels = 0, solid = 0;
      for (int y = 12; y < 36; y++) for (int x = 12; x < 36; x++)
        if (bitmap.getPixel(x, y) != shelf.colors.accent) {
          pixels++;
          if (bitmap.getPixel(x, y) == shelf.colors.foreground) solid++;
        }
      // The AOSP scroll vector is two thin chevrons with a clear centre.
      assertTrue(button.getText() + " " + pixels + "/" + solid, pixels > 24 && solid > 0);
    }
    // The host changes availability without measuring again.
    bitmap.eraseColor(0);
    longer.draw(new Canvas(bitmap));
    assertEquals(shelf.colors.accent, bitmap.getPixel(24, 24));
    int index = -1;
    for (int i = 12 * 48; i < 36 * 48; i++)
      if (bitmap.getPixel(i % 48, i / 48) == shelf.colors.foreground) { index = i; break; }
    assertTrue(index >= 0);
    longer.setTextColor(0x4dffffff);
    longer.draw(new Canvas(bitmap));
    assertNotEquals(shelf.colors.accent, bitmap.getPixel(index % 48, index / 48));
    assertNotEquals(shelf.colors.foreground, bitmap.getPixel(index % 48, index / 48));
    bitmap.recycle();
  }

  @Test public void rebindingRespectsOosAvailabilityAndFitsLargeLabels() {
    collect.setText("Save to collection");
    longer.setText("Capture more content");
    longer.setTextColor(0x4dffffff);
    longer.setEnabled(false);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 320);
    assertNotNull(shelf);
    measure(320);
    assertTrue(panel.getRight() <= 304);
    assertEquals(48, share.getWidth());
    assertEquals(0x4d, longer.getCurrentTextColor() >>> 24);
    assertFalse(longer.isEnabled());
    collect.setVisibility(View.GONE);
    actions.setMinimumHeight(200);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 320));
    measure(320);
    assertEquals(0, longer.getLeft());
    assertEquals(64, actions.getHeight());
    assertEquals(View.GONE, collect.getVisibility());
    assertEquals(4, actions.getChildCount());
  }

  @Test public void landscapeKeepsTheNativeAspectRatioAndRightAnchor() {
    ((FrameLayout.LayoutParams) panel.getLayoutParams()).gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
    image.setLayoutParams(new LinearLayout.LayoutParams(164, 76));
    longer.setVisibility(View.GONE);
    assertNotNull(ScreenshotPreview.apply(panel, image, actions, buttons, 891));
    measure(891);
    assertEquals(875, panel.getRight());
    assertEquals(164, image.getWidth());
    assertEquals(76, image.getHeight());
    assertEquals(View.GONE, longer.getVisibility());
    assertEquals(48, share.getWidth());
  }

  @Test public void narrowWindowsPickersAndUnboundPreviewsKeepOosLayout() {
    assertNull(ScreenshotPreview.apply(panel, image, actions, buttons, 200));
    picker.setVisibility(View.VISIBLE);
    assertNull(ScreenshotPreview.apply(panel, image, actions, buttons, 411));
    picker.setVisibility(View.GONE);
    image.getLayoutParams().height = -2;
    assertNull(ScreenshotPreview.apply(panel, image, actions, buttons, 411));
    assertNull(panel.getBackground());
    assertEquals(LinearLayout.VERTICAL, panel.getOrientation());
    assertEquals(LinearLayout.VERTICAL, actions.getOrientation());
    assertEquals(200, actions.getMinimumHeight());
  }

  public static class Layer { public Request n; }
  public static class Request { public Bitmap d; public Capture g; }
  public static class Capture { public Bitmap a; public android.graphics.Rect b; public Uri o; }

  @Test public void screenshotOptionsAreIndependentAndNeverDuplicateOrReserveEmptySpace() {
    var binding = ScreenshotTrash.Binding.resolve(Layer.class);
    assertNotNull(binding);
    assertNull(ScreenshotTrash.Binding.resolve(View.class));
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411, binding, true);
    measure(411);
    assertNotNull(shelf.trash);
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
    assertEquals(View.VISIBLE, collect.getVisibility());
    assertTrue(panel.getRight() <= 395);
    assertEquals(48, shelf.trash.getWidth());
    assertEquals(share.getRight() + 8, shelf.trash.getLeft());
    ScreenshotPreview.apply(panel, image, actions, buttons, 411, binding, false);
    measure(411);
    assertEquals(5, actions.getChildCount());
    assertEquals(View.GONE, collect.getVisibility());
    assertEquals(0, longer.getLeft());
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
    ScreenshotPreview.apply(panel, image, actions, buttons, 411, null, false);
    measure(411);
    assertEquals(View.GONE, shelf.trash.getVisibility());
    assertEquals(share.getRight(), actions.getWidth());
  }

  @Test public void trashAcceptsOnlySpecificExternalImages() {
    assertTrue(ScreenshotTrash.imageItem(Uri.parse("content://media/external/images/media/12")));
    assertTrue(ScreenshotTrash.imageItem(Uri.parse("content://media/external_primary/images/media/3")));
    assertFalse(ScreenshotTrash.imageItem(null));
    for (String bad : new String[]{"content://media/external/images/media", "content://media/internal/images/media/2",
        "content://media/external/images/media/0", "content://media/external/images/media/3?x=y",
        "content://media/external/video/media/1", "file:///Pictures/1", "content://other/external/images/media/1"})
      assertFalse(bad, ScreenshotTrash.imageItem(Uri.parse(bad)));
  }

  @Test public void dismissalMovesTheWholeShelfOffscreenAndFadesItWithTheThumbnail() {
    ScreenshotPreview.apply(panel, image, actions, buttons, 411);
    measure(411);
    var host = Robolectric.buildActivity(android.app.Activity.class).setup();
    host.get().setContentView(window);
    measure(411);
    var exit = ObjectAnimator.ofPropertyValuesHolder(panel,
        PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0, -image.getWidth()));
    exit.setDuration(200);
    exit.start();
    ScreenshotMotion.fitExit(panel, exit, true);
    exit.setCurrentPlayTime(100);
    assertEquals(.5f, panel.getAlpha(), .01f);
    assertEquals(-panel.getRight() / 2f, panel.getTranslationX(), 1f);
    exit.end();
    assertEquals(0f, panel.getAlpha(), .01f);
    assertTrue(panel.getRight() + panel.getTranslationX() <= 0);
    host.pause().stop().destroy();
  }

  @Test public void optionalSystemProcessCanReadOnlyItsOwnSwitch() {
    var provider = Robolectric.setupContentProvider(ScreenshotSettingsProvider.class);
    String key = CombinedQsSettings.SCREENSHOT;
    assertFalse(CombinedQsSettings.enabled(app, key));
    assertTrue(CombinedQsSettings.setEnabled(app, key, true));
    PackageInfo info = new PackageInfo();
    info.packageName = ScreenshotPreview.PACKAGE;
    info.applicationInfo = new ApplicationInfo();
    info.applicationInfo.packageName = info.packageName;
    info.applicationInfo.uid = 10611;
    info.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
    shadowOf(app.getPackageManager()).installPackage(info);
    try {
      ShadowBinder.setCallingUid(info.applicationInfo.uid);
      var settings = app.getContentResolver().call(CombinedQsSettings.SCREENSHOT_URI, key, null, null);
      assertTrue(settings.getBoolean(key));
      assertFalse(settings.getBoolean(CombinedQsSettings.SHOW_DELETE, true));
      assertFalse(settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true));
      assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.SHOW_DELETE, true));
      assertTrue(provider.call(key, null, null).getBoolean(CombinedQsSettings.SHOW_DELETE));
      assertFalse(provider.call(key, null, null).getBoolean(CombinedQsSettings.HIDE_MIND_SPACE));
      assertThrows(IllegalArgumentException.class, () -> provider.call(CombinedQsSettings.LAUNCHER_ICONS, null, null));
      ShadowBinder.setCallingUid(10612);
      assertThrows(SecurityException.class, () -> provider.call(key, null, null));
    } finally { ShadowBinder.reset(); }
  }
}

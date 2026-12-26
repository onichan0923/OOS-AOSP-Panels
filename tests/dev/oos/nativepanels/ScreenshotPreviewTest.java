package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
  private final LinearLayout actions = new LinearLayout(app);
  private final class Thumbnail extends ImageView { Thumbnail() { super(app); } }
  private final class Share extends ImageView { Share() { super(app); } }
  private final class Longshot extends TextView { Longshot() { super(app); } }
  private final Thumbnail image = new Thumbnail();
  private final Share share = new Share();
  private final Longshot longer = new Longshot();

  private void arrange(int width, int imageWidth, int imageHeight) {
    window.addView(image);
    window.addView(actions);
    actions.setOrientation(LinearLayout.VERTICAL);
    actions.addView(share);
    actions.addView(longer);
    window.layout(0, 0, width, 891);
    image.layout(16, 80, 16 + imageWidth, 80 + imageHeight);
    share.layout(0, 0, 48, 48);
    longer.layout(0, 48, 104, 96);
  }

  @Test public void changesThePreviewInPlaceAndKeepsTheOriginalActions() {
    arrange(411, 80, 160);
    int[] clicks = {0, 0, 0};
    ColorDrawable original = new ColorDrawable(0xff785640);
    image.setImageDrawable(original);
    image.setOnClickListener(v -> clicks[0]++);
    share.setOnClickListener(v -> clicks[1]++);
    longer.setOnClickListener(v -> clicks[2]++);
    longer.setText("Scroll");
    assertTrue(ScreenshotPreview.apply(window));
    assertSame(original, image.getDrawable());
    assertTrue(image.getClipToOutline());
    assertSame(window, image.getParent());
    assertEquals(LinearLayout.HORIZONTAL, actions.getOrientation());
    assertEquals("Scroll", longer.getText().toString());
    for (View v : new View[]{image, share, longer}) assertTrue(v.performClick());
    assertArrayEquals(new int[]{1, 1, 1}, clicks);
  }

  @Test public void narrowOverlayDoesNotClipTheScrollAction() {
    arrange(120, 80, 160);
    longer.setVisibility(View.GONE);
    assertTrue(ScreenshotPreview.apply(window));
    assertEquals(LinearLayout.VERTICAL, actions.getOrientation());
    assertEquals(View.GONE, longer.getVisibility());
  }

  @Test public void ignoresEditorsAndIncompleteOverlays() {
    arrange(411, 410, 720);
    assertFalse(ScreenshotPreview.apply(window));
    image.layout(16, 80, 96, 240);
    actions.removeAllViews();
    assertFalse(ScreenshotPreview.apply(window));
    assertNull(image.getBackground());
    assertFalse(image.getClipToOutline());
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
      assertTrue(app.getContentResolver().call(CombinedQsSettings.SCREENSHOT_URI, key, null, null).getBoolean(key));
      assertThrows(IllegalArgumentException.class, () -> provider.call(CombinedQsSettings.LAUNCHER_ICONS, null, null));
      ShadowBinder.setCallingUid(10612);
      assertThrows(SecurityException.class, () -> provider.call(key, null, null));
    } finally { ShadowBinder.reset(); }
  }
}

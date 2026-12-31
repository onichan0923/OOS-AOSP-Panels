package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-mdpi")
public class LongshotPreviewTest {
  private final Context app = RuntimeEnvironment.getApplication();
  private final FrameLayout root = new FrameLayout(app);
  private final View photo = new View(app);
  private final LinearLayout rail = new LinearLayout(app);
  private final Button collect = new Button(app), share = new Button(app);
  private final LongshotPreview.Controls controls = new LongshotPreview.Controls(rail, collect, share);
  private final Paint border = new Paint();
  private final Rect thumb = new Rect(24, 310, 108, 495);

  private void layout(int width) {
    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, width, 640);
  }

  @Before public void inflateLongshotDoneFloat() {
    root.addView(photo, new FrameLayout.LayoutParams(-1, -1));
    root.addView(rail, new FrameLayout.LayoutParams(-2, -2));
    rail.setOrientation(LinearLayout.VERTICAL);
    share.setText("Share");
    collect.setText("Save");
    for (Button action : new Button[]{collect, share})
      rail.addView(action, new LinearLayout.LayoutParams(84, 42));
    layout(411);
  }

  @Test public void actionRowSharesTheBackgroundAndLeavesThePhotoTouchable() {
    int[] taps = new int[3];
    photo.setOnClickListener(v -> taps[0]++);
    collect.setOnClickListener(v -> taps[1]++);
    share.setOnClickListener(v -> taps[2]++);
    assertTrue(LongshotPreview.apply(photo, controls, thumb, border, true));
    layout(411);
    assertEquals(2, root.getChildCount());
    assertEquals(411, photo.getWidth());
    assertEquals(LinearLayout.HORIZONTAL, rail.getOrientation());
    assertEquals(thumb.bottom, rail.getBottom());
    assertEquals(thumb.right + 12, rail.getLeft());
    assertEquals(48, share.getWidth());
    assertEquals(48, collect.getHeight());
    assertEquals(8, share.getLeft() - collect.getRight());
    assertEquals("Share", share.getContentDescription());
    assertEquals("Save", collect.getContentDescription());
    assertEquals(new ShelfPalette(app).surface, border.getColor());
    Bitmap bitmap = Bitmap.createBitmap(411, 640, Bitmap.Config.ARGB_8888);
    root.draw(new Canvas(bitmap));
    assertEquals(border.getColor(), bitmap.getPixel(thumb.right + 3, thumb.bottom - 24));
    assertEquals(0, bitmap.getPixel(thumb.right + 3, thumb.bottom - 64));
    for (View view : new View[]{photo, collect, share}) assertTrue(view.performClick());
    assertArrayEquals(new int[]{1, 1, 1}, taps);
    root.setTranslationX(-108);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(0f, rail.getAlpha(), 0f);
    assertEquals(0, photo.getBackground().getAlpha());
    root.setTranslationX(0);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(1f, rail.getAlpha(), 0f);
  }

  @Test @Config(qualifiers = "w411dp-h891dp-night-mdpi")
  public void rightDockKeepsShareAndHonorsHiddenMindSpace() {
    thumb.offsetTo(303, thumb.top);
    assertTrue(LongshotPreview.apply(photo, controls, thumb, border, false));
    layout(411);
    assertEquals(thumb.left - 12, rail.getRight());
    assertEquals(48, rail.getWidth());
    assertEquals(48, share.getWidth());
    assertEquals(View.GONE, collect.getVisibility());
    assertEquals(new ShelfPalette(app).surface, border.getColor());
  }

  @Test public void narrowWindowKeepsOemActionsAndNeverInventsMissingButtons() {
    layout(190);
    assertFalse(LongshotPreview.apply(photo, controls, thumb, border, true));
    assertNull(photo.getBackground());
    assertEquals(LinearLayout.VERTICAL, rail.getOrientation());
    assertEquals(View.VISIBLE, collect.getVisibility());
    collect.setVisibility(View.GONE);
    assertTrue(LongshotPreview.apply(photo, controls, thumb, border, true));
    layout(190);
    assertEquals(48, rail.getWidth());
    assertEquals(View.GONE, collect.getVisibility());
  }
}

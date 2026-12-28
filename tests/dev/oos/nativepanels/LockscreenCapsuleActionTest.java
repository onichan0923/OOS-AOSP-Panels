package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LockscreenCapsuleActionTest {
  static final class Item extends FrameLayout {
    final FrameLayout card;
    final ImageView cover, action;
    final Path clip = new Path();
    String service;
    Item(Context context) {
      super(context);
      addView(card = new FrameLayout(context));
      card.addView(cover = new ImageView(context));
      card.addView(action = new ImageView(context));
      layout(0, 0, 144, 48);
      card.layout(0, 0, 144, 48);
      cover.layout(8, 8, 40, 40);
      action.layout(104, 8, 136, 40);
      clip.addRoundRect(0, 0, 144, 48, 24, 24, Path.Direction.CW);
    }
    public Item getEntry() { return this; }
    public Item getCustomRowEntry() { return this; }
    public String getServiceId() { return service; }
    public View getMiniCardView() { return card; }
    public Path getClipPath() { return clip; }
  }

  private Item item;
  private LockscreenCapsuleAction renderer;
  private PanelRuntime runtime;
  final LockscreenCapsuleActionTest flashlightControllerImplProvider = this;
  private boolean torchOn = true;
  private int lookups;

  public LockscreenCapsuleActionTest get() { lookups++; return this; }
  public boolean isEnabled() { return torchOn; }

  @Before public void setup() throws Exception {
    item = new Item(RuntimeEnvironment.getApplication());
    runtime = new PanelRuntime(null, getClass().getClassLoader());
    runtime.graph = this;
    renderer = new LockscreenCapsuleAction(Item.class, Item.class, Item.class, runtime.flashlight::isTorchOn);
  }

  private Bitmap render(boolean dark) {
    Bitmap bitmap = Bitmap.createBitmap(144, 48, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    Paint paint = new Paint();
    paint.setColor(Color.RED);
    canvas.drawRect(8, 8, 40, 40, paint);
    paint.setColor(Color.WHITE);
    canvas.drawRect(114, 18, 118, 30, paint);
    canvas.drawRect(122, 18, 126, 30, paint);
    renderer.draw(canvas, item, item, dark);
    assertEquals(1, canvas.getSaveCount());
    assertEquals(Color.RED, bitmap.getPixel(24, 24));
    return bitmap;
  }

  @Test public void keepsTheCurrentMediaFrameAndUsesRoundThemeColorsInBothModes() {
    item.service = "268452006";
    for (boolean dark : new boolean[]{false, true}) {
      Bitmap frame = render(dark);
      int bg = item.getContext().getColor(dark ? android.R.color.system_primary_dark : android.R.color.system_primary_light);
      int fg = item.getContext().getColor(dark ? android.R.color.system_on_primary_dark : android.R.color.system_on_primary_light);
      assertNotEquals(bg, fg);
      assertEquals(bg, frame.getPixel(120, 24));
      assertEquals(fg, frame.getPixel(116, 24));
      assertEquals(fg, frame.getPixel(124, 24));
      assertEquals(Color.TRANSPARENT, frame.getPixel(105, 9));
      assertEquals(bg, frame.getPixel(120, 10));
    }
  }

  @Test public void localMediaTemplateRecolorsWhiteGlyphsOnCustomActionViews() {
    item.service = "default_com.android.systemui_268452006";
    item.card.removeView(item.action);
    View button = new View(item.getContext());
    button.setClickable(true);
    item.card.addView(button);
    button.layout(104, 8, 136, 40);
    torchOn = false;
    Bitmap frame = render(false);
    assertEquals(item.getContext().getColor(android.R.color.system_primary_light), frame.getPixel(120, 24));
    assertEquals(item.getContext().getColor(android.R.color.system_on_primary_light), frame.getPixel(116, 24));
    assertEquals("1/0 mediaCardFrames=1", renderer.report());
    assertEquals(0, lookups);
    item.service = "different_268452006";
    assertEquals(Color.TRANSPARENT, render(false).getPixel(120, 24));
  }

  @Test public void torchFollowsTheActualStateWhileTheSameCardRemainsVisible() {
    item.service = "268451919";
    runtime.graph = null;
    assertEquals(item.getContext().getColor(android.R.color.system_surface_variant_light), render(false).getPixel(120, 36));
    runtime.graph = this;
    for (boolean dark : new boolean[]{false, true}) {
      int active = item.getContext().getColor(dark ? android.R.color.system_primary_dark : android.R.color.system_primary_light);
      int inactive = item.getContext().getColor(dark ? android.R.color.system_surface_variant_dark : android.R.color.system_surface_variant_light);
      assertNotEquals(active, inactive);
      for (boolean on : new boolean[]{true, false, true}) {
        torchOn = on;
        Bitmap frame = render(dark);
        assertEquals(on ? active : inactive, frame.getPixel(120, 36));
        assertEquals(Color.TRANSPARENT, frame.getPixel(105, 9));
      }
    }
    assertEquals(1, lookups);
  }

  @Test public void powerButtonFollowsTheNativeClipAndNeverChangesItsView() {
    item.service = "268451919";
    item.action.setTranslationX(-4);
    item.clip.reset();
    item.clip.addRect(0, 0, 121, 48, Path.Direction.CW);
    Bitmap frame = render(false);
    assertEquals(item.getContext().getColor(android.R.color.system_primary_light), frame.getPixel(102, 24));
    // At this density the antialiased stem is 1.76px wide.
    assertTrue(Color.luminance(frame.getPixel(116, 20)) > Color.luminance(frame.getPixel(102, 24)) + .5f);
    assertEquals(Color.TRANSPARENT, frame.getPixel(128, 24));
    assertEquals(-4f, item.action.getTranslationX(), 0f);
    assertNull(item.action.getBackground());
  }

  @Test public void pressingMediaDoesNotChangeTheCircularFootprint() {
    item.service = "268452006";
    Bitmap before = render(false);
    item.action.setPressed(true);
    item.action.setSelected(true);
    assertTrue(before.sameAs(render(false)));
  }

  @Test public void leavesUnknownCardsAndMissingOrHiddenActionsAlone() {
    item.service = "another-service";
    assertEquals(Color.TRANSPARENT, render(false).getPixel(120, 24));
    item.service = "268452006";
    item.action.setVisibility(View.GONE);
    assertEquals(Color.TRANSPARENT, render(false).getPixel(120, 24));
    item.card.removeView(item.action);
    assertEquals(Color.RED, render(false).getPixel(24, 24));
    assertEquals("0/0 mediaCardFrames=2", renderer.report());
  }
}

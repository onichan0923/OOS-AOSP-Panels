package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.os.Bundle;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LockscreenCapsuleActionTest {
  // Reproduce the translucent OOS disk and 90%-opaque Lottie frame.
  private static void drawOosAction(Canvas canvas) {
    Paint paint = new Paint();
    paint.setColor(0x26ffffff);
    canvas.drawCircle(16, 16, 16, paint);
    paint.setColor(0xe6ffffff);
    canvas.drawRect(10, 10, 14, 22, paint);
    canvas.drawRect(18, 10, 22, 22, paint);
  }

  static final class Item extends FrameLayout {
    final FrameLayout card;
    final ImageView cover, action;
    final Path clip = new Path();
    String service;
    final Bundle extras = new Bundle();
    public Bundle getExtras() { return extras; }
    public String getPackageName() { return "local.player"; }
    Item(Context context) {
      super(context);
      addView(card = new FrameLayout(context));
      card.addView(cover = new ImageView(context));
      card.addView(action = new ImageView(context) {
        @Override protected void onDraw(Canvas canvas) { drawOosAction(canvas); }
      });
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
    renderer = new LockscreenCapsuleAction(Item.class, Item.class, Item.class, runtime.flashlight::isTorchOn, new CapsulePlayback(runtime));
  }

  private Bitmap render(boolean dark) {
    return render(dark, 255);
  }

  private Bitmap render(boolean dark, int amount) {
    Bitmap bitmap = Bitmap.createBitmap(144, 48, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    Paint paint = new Paint();
    paint.setColor(Color.RED);
    canvas.drawRect(8, 8, 40, 40, paint);
    canvas.save();
    canvas.clipPath(item.clip);
    item.card.draw(canvas);
    canvas.restore();
    renderer.draw(canvas, item, item, 48, dark, amount);
    assertEquals(1, canvas.getSaveCount());
    if (!LockscreenCapsuleAction.FLASHLIGHT.equals(item.service))
      assertEquals(Color.RED, bitmap.getPixel(24, 24));
    return bitmap;
  }

  @Test public void wakeCrossfadesBothTorchSlotsAndTheMediaButtonWithoutDimmingTwice() {
    for (String service : new String[]{LockscreenCapsuleAction.FLASHLIGHT, LockscreenCapsuleAction.MEDIA}) {
      item.service = service;
      for (boolean dark : new boolean[]{false, true}) {
        for (float alpha : new float[]{1f, .5f}) {
          item.card.setAlpha(alpha);
          Bitmap original = render(dark, 0), themed = render(dark, 255);
          for (int amount : new int[]{1, 64, 128, 192, 254, 128, 0}) {
            Bitmap frame = render(dark, amount);
            for (int x : new int[]{10, 24, 116, 120, 124}) {
              for (int y : new int[]{20, 24, 30}) {
                assertMix(original.getPixel(x, y), themed.getPixel(x, y), amount, frame.getPixel(x, y));
              }
            }
          }
        }
      }
    }
  }

  private static void assertMix(int from, int to, int amount, int actual) {
    float t = amount / 255f;
    assertEquals((1f - t) * Color.alpha(from) + t * Color.alpha(to), Color.alpha(actual), 2f);
    for (int shift : new int[]{16, 8, 0}) {
      float a = ((from >> shift) & 255) * Color.alpha(from) / 255f;
      float b = ((to >> shift) & 255) * Color.alpha(to) / 255f;
      float out = ((actual >> shift) & 255) * Color.alpha(actual) / 255f;
      assertEquals((1f - t) * a + t * b, out, 2f);
    }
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
    View button = new View(item.getContext()) {
      @Override protected void onDraw(Canvas canvas) { drawOosAction(canvas); }
    };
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
    assertEquals(0x26ffffff, render(false).getPixel(120, 24));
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
        assertLeftCorners(frame, on ? active : Color.TRANSPARENT);
        assertEquals(Color.TRANSPARENT, frame.getPixel(133, 13));
        assertEquals(Color.TRANSPARENT, frame.getPixel(133, 34));
      }
    }
    assertEquals(1, lookups);
  }

  @Test public void torchIgnoresOutgoingCopyAlphaButStillFadesWithTheCard() {
    item.service = LockscreenCapsuleAction.FLASHLIGHT;
    // Stack two copies as OOS does while rebinding the torch status.
    FrameLayout outgoing = new FrameLayout(item.getContext());
    item.card.addView(outgoing);
    outgoing.layout(0, 0, 144, 48);
    for (int x : new int[]{8, 104}) {
      ImageView copy = new ImageView(item.getContext());
      outgoing.addView(copy);
      copy.layout(x, 8, x + 32, 40);
      copy.setBackgroundColor(Color.WHITE);
    }
    for (boolean on : new boolean[]{true, false, true}) {
      torchOn = on;
      int fill = item.getContext().getColor(on
          ? android.R.color.system_primary_dark : android.R.color.system_surface_variant_dark);
      for (float alpha : new float[]{1f, .75f, .5f, .02f, 0f}) {
        outgoing.setAlpha(alpha);
        item.action.setAlpha(1f - alpha);
        Bitmap frame = render(true);
        assertEquals(fill, frame.getPixel(120, 36));
        assertEquals(Color.TRANSPARENT, frame.getPixel(135, 8));
        assertEquals(item.getContext().getColor(LockscreenCapsuleColors.foreground(true)),
            frame.getPixel(24, 30));
      }
    }
    item.card.setAlpha(.5f);
    Bitmap fading = render(true);
    assertEquals(128, Color.alpha(fading.getPixel(120, 36)), 1);
    assertEquals(128, Color.alpha(fading.getPixel(24, 30)), 1);
  }

  @Test public void torchReplacesOnlyTheLeadingArtworkAndLeavesTheNativeViewsIntact() {
    item.service = LockscreenCapsuleAction.FLASHLIGHT;
    item.cover.setAlpha(.05f);
    item.action.setAlpha(0f);
    item.action.setClickable(true);
    for (boolean dark : new boolean[]{false, true}) {
      Bitmap frame = render(dark);
      assertEquals(Color.TRANSPARENT, frame.getPixel(10, 24));
      assertEquals(item.getContext().getColor(LockscreenCapsuleColors.foreground(dark)),
          frame.getPixel(24, 30));
      assertEquals(255, Color.alpha(frame.getPixel(120, 36)));
    }
    assertTrue(item.action.isClickable());
    assertEquals(0f, item.action.getAlpha(), 0f);
    assertEquals(.05f, item.cover.getAlpha(), 0f);
    assertNull(item.cover.getDrawable());
    item.action.setVisibility(View.GONE);
    assertEquals(Color.RED, render(false).getPixel(24, 24));
  }

  @Test public void torchArtRespectsTheHandleClipAndKeepsAdjacentText() {
    item.service = LockscreenCapsuleAction.FLASHLIGHT;
    item.clip.reset();
    item.clip.addRect(24, 0, 144, 48, Path.Direction.CW);
    View label = new View(item.getContext());
    label.setBackgroundColor(Color.GREEN);
    item.card.addView(label);
    label.layout(44, 10, 100, 38);
    Bitmap frame = render(false);
    assertEquals(Color.RED, frame.getPixel(22, 30));
    assertEquals(item.getContext().getColor(LockscreenCapsuleColors.foreground(false)),
        frame.getPixel(26, 30));
    assertEquals(Color.GREEN, frame.getPixel(44, 24));
  }

  private static void assertLeftCorners(Bitmap frame, int shoulder) {
    // The tips stay clear. These two samples lie inside a 12px corner
    // and outside the 16px circle in the 32px test button.
    assertEquals(Color.TRANSPARENT, frame.getPixel(105, 9));
    assertEquals(Color.TRANSPARENT, frame.getPixel(105, 38));
    for (int y : new int[]{13, 34}) {
      // The clip is antialiased over part of the sampled pixel.
      assertEquals(Color.alpha(shoulder), Color.alpha(frame.getPixel(106, y)), 16);
    }
  }

  @Test public void leftCornersAnimateOnlyOnStateChangeAndCanReverseInPlace() {
    // AndroidX caches a Choreographer that Robolectric replaces between tests.
    ThreadLocal<?> handlers = ReflectionHelpers.getStaticField(
        androidx.dynamicanimation.animation.AnimationHandler.class, "sAnimatorHandler");
    handlers.remove();
    boolean paused = ShadowChoreographer.isPaused();
    Duration delay = ShadowChoreographer.getFrameDelay();
    try (var activity = Robolectric.buildActivity(Activity.class).setup()) {
      activity.get().setContentView(item);
      ShadowChoreographer.setPaused(true);
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(12));
      assertEquals(0f, renderer.selection(item, true, false), 0f);
      assertEquals(0f, renderer.selection(item, true, true), 0f);
      var clock = Shadows.shadowOf(Looper.getMainLooper());
      for (int i = 0; i < 4; i++) clock.idleFor(Duration.ofMillis(12));
      float midway = renderer.selection(item, true, true);
      assertTrue("selection progress " + midway, midway > 0f && midway < 1f);
      assertEquals(midway, renderer.selection(item, true, false), 0f);
      for (int i = 0; i < 60; i++) clock.idleFor(Duration.ofMillis(12));
      assertEquals(0f, renderer.selection(item, true, false), 0f);
      assertEquals(1f, renderer.selection(item, false, true), 0f);
      assertEquals(1f, renderer.selection(item, false, false), 0f);
      renderer.reset(item);
      assertEquals(0f, renderer.selection(item, false, false), 0f);
    } finally {
      handlers.remove();
      ShadowChoreographer.setFrameDelay(delay);
      ShadowChoreographer.setPaused(paused);
    }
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

  private static Bundle player(String pkg, boolean active) {
    Bundle primary = new Bundle(), card = new Bundle(), player = new Bundle();
    primary.putBoolean("active", active);
    primary.putString("pkg", pkg);
    card.putBundle("primaryData", primary);
    player.putBundle("oplus.livealert.card", card);
    return player;
  }

  @Test public void selectedPlayerControlsTheShapeAndBothSizesMatchTheTorch() {
    item.service = "default_com.android.systemui_268452006";
    item.action.layout(108, 10, 136, 38);
    ArrayList<Bundle> players = new ArrayList<>();
    players.add(player("other.player", false));
    players.add(player("local.player", true));
    Bundle media = new Bundle();
    media.putParcelableArrayList("playerArr", players);
    item.extras.putBundle("oplus.mediaData", media);
    Bitmap playing = render(false);
    int primary = item.getContext().getColor(android.R.color.system_primary_light);
    assertLeftCorners(playing, primary);
    assertEquals(Color.TRANSPARENT, playing.getPixel(134, 9));
    players.set(1, player("local.player", false));
    Bitmap paused = render(false);
    assertLeftCorners(paused, Color.TRANSPARENT);
    assertEquals(primary, paused.getPixel(105, 24));
    assertEquals(primary, paused.getPixel(120, 9));
    assertEquals(28, item.action.getWidth());
    assertEquals(108, item.action.getLeft());
  }

  @Test public void pressingMediaDoesNotChangeTheCircularFootprint() {
    item.service = "268452006";
    Bitmap before = render(false);
    item.action.setPressed(true);
    item.action.setSelected(true);
    assertTrue(before.sameAs(render(false)));
  }

  @Test public void mediaBackgroundAndGlyphFollowTheHostFadeTogether() {
    item.service = "268452006";
    item.action.setAlpha(.5f);
    Bitmap frame = render(false);
    assertEquals(128, Color.alpha(frame.getPixel(120, 24)), 1);
    assertEquals(128, Color.alpha(frame.getPixel(116, 24)), 1);
  }

  @Test public void leavesUnknownCardsAndMissingOrHiddenActionsAlone() {
    item.service = "another-service";
    assertEquals(0x26ffffff, render(false).getPixel(120, 24));
    item.service = "268452006";
    item.action.setVisibility(View.GONE);
    assertEquals(Color.TRANSPARENT, render(false).getPixel(120, 24));
    item.card.removeView(item.action);
    assertEquals(Color.RED, render(false).getPixel(24, 24));
    assertEquals("0/0 mediaCardFrames=2", renderer.report());
  }
}

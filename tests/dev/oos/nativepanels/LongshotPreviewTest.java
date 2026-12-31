package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.time.Duration;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-mdpi")
public class LongshotPreviewTest {
  enum Mode { SCREENSHOT, LONGSHOT }
  static class Saved { Mode a; Uri g; }
  static class Stitched { Bitmap c; Saved e; }
  static class Request { final Stitched h = new Stitched(); final Saved g = new Saved(); }
  static class Scale { AnimatorSet c = new AnimatorSet(); float i = 14; }
  static class Controller {
    Photo j;
    boolean dismissed;
    public void o0(boolean animate) { dismissed = animate; }
  }
  static class Photo extends View {
    final Request request = new Request();
    final Scale scale = new Scale();
    final Controller controller = new Controller();
    final Paint z = new Paint(), A = new Paint(), q = new Paint();
    final Path y = new Path();
    final RectF t = new RectF(), u = new RectF();
    final Rect dragPhoto = new Rect(), dragWidget = new Rect();
    boolean e = true;
    int E = Color.BLACK;

    Photo(Context context) { super(context); controller.j = this; }
    public Request getScreenshotRequest() { return request; }
    public Controller getLongshotDoneActions() { return controller; }
    public Scale getAnimScale$app() { return scale; }
    public RectF getInitRect() { return new RectF(30, 0, 381, 1800); }
    public Rect getFillPhotoRect() { return dragPhoto; }
    public Rect getFillWidgetRect() { return dragWidget; }
  }

  private final Context app = RuntimeEnvironment.getApplication();
  private final FrameLayout root = new FrameLayout(app);
  private final Photo photo = new Photo(app);
  private final LinearLayout rail = new LinearLayout(app);
  private final Button collect = new Button(app), share = new Button(app);
  private final LongshotPreview.Controls controls = new LongshotPreview.Controls(rail, collect, share);
  private final ScreenshotTrash.Longshot trash = ScreenshotTrash.Longshot.resolve(Photo.class, Controller.class);
  private final Rect thumb = new Rect(24, 669, 108, 851);

  private void layout(int width) {
    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(891, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, width, 891);
  }

  @Before public void inflateLongshotDoneFloat() {
    root.addView(photo, new FrameLayout.LayoutParams(-1, -1));
    root.addView(rail, new FrameLayout.LayoutParams(-2, -2));
    rail.setOrientation(LinearLayout.VERTICAL);
    share.setText("Share");
    collect.setText("Save");
    for (Button action : new Button[]{collect, share})
      rail.addView(action, new LinearLayout.LayoutParams(84, 42));
  }

  private void enter(boolean showCollect, boolean showDelete) throws Exception {
    var frame = LongshotPreview.Frame.resolve(photo);
    assertNotNull(frame);
    LongshotPreview.prepare(photo, controls, frame, showCollect, showDelete ? trash : null);
    layout(411);
    assertTrue(photo.getViewTreeObserver().dispatchOnPreDraw());
    layout(411);
    assertFalse(root.getViewTreeObserver().dispatchOnPreDraw());
  }

  @Test public void actionRowSharesTheBackgroundAndLeavesThePhotoTouchable() throws Exception {
    int[] taps = new int[3];
    photo.setOnClickListener(v -> taps[0]++);
    collect.setOnClickListener(v -> taps[1]++);
    share.setOnClickListener(v -> taps[2]++);
    enter(true, false);
    assertEquals(2, root.getChildCount());
    assertEquals(411, photo.getWidth());
    assertEquals(LinearLayout.HORIZONTAL, rail.getOrientation());
    assertEquals(thumb.bottom + 8, rail.getBottom());
    assertEquals(thumb.right + 12, rail.getLeft());
    assertEquals(48, share.getWidth());
    assertEquals(48, collect.getHeight());
    assertEquals(8, share.getLeft() - collect.getRight());
    assertEquals("Share", share.getContentDescription());
    assertEquals("Save", collect.getContentDescription());
    assertEquals(new ShelfPalette(app).surface, photo.z.getColor());
    Bitmap bitmap = Bitmap.createBitmap(411, 891, Bitmap.Config.ARGB_8888);
    root.draw(new Canvas(bitmap));
    assertEquals(photo.z.getColor(), bitmap.getPixel(thumb.right + 3, thumb.bottom - 24));
    assertEquals(0, bitmap.getPixel(thumb.right + 3, thumb.bottom - 64));
    for (View view : new View[]{photo, collect, share}) assertTrue(view.performClick());
    assertArrayEquals(new int[]{1, 1, 1}, taps);
    root.setTranslationX(-108);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(0f, rail.getAlpha(), 0f);
    assertEquals(0f, photo.getAlpha(), 0f);
    root.setTranslationX(0);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(1f, rail.getAlpha(), 0f);
  }

  @Test public void firstDrawUsesTheOrdinaryShelfEvenWithAnimationScaleZero() throws Exception {
    enter(false, true);
    var shelf = (ScreenshotPreview.Shelf) photo.getBackground();
    assertNotNull(shelf.motion);
    assertEquals(Color.TRANSPARENT, photo.E);
    assertEquals(4f, photo.z.getStrokeWidth(), 0f);
    assertEquals(new RectF(thumb), photo.u);
    assertEquals(thumb, photo.dragPhoto);
    assertTrue(photo.dragWidget.contains(rail.getLeft(), rail.getTop()));
    assertTrue(photo.t.top > thumb.top);
    assertTrue(photo.t.bottom > thumb.bottom);
    assertEquals(View.GONE, collect.getVisibility());
    assertEquals(3, rail.getChildCount());
    assertSame(share, rail.getChildAt(1));
    assertSame(shelf.trash, rail.getChildAt(2));
    assertEquals(share.getRight() + 8, shelf.trash.getLeft());
    assertEquals(48, shelf.trash.getWidth());
    assertEquals(104, rail.getWidth());
    assertEquals(64, rail.getHeight());
    assertEquals(891 - 32, rail.getBottom());
    rail.setTranslationY(100);
    root.getViewTreeObserver().dispatchOnPreDraw();
    Bitmap bitmap = Bitmap.createBitmap(411, 891, Bitmap.Config.ARGB_8888);
    root.draw(new Canvas(bitmap));
    assertEquals(0, bitmap.getPixel(thumb.right + 3, thumb.bottom - 24));
  }

  @Test public void attachedWindowSettlesOnTheSameRowAfterHostAnimation() throws Exception {
    try (var host = Robolectric.buildActivity(Activity.class).setup().visible()) {
      var frame = LongshotPreview.Frame.resolve(photo);
      var animator = ValueAnimator.ofFloat(0f, 1f).setDuration(600);
      animator.addUpdateListener(a -> {
        photo.E = Color.BLACK;
        photo.z.setColor(Color.BLACK);
        photo.u.set(16, 400, 100, 580);
        photo.invalidate();
      });
      photo.scale.c.play(animator);
      photo.scale.c.start();
      LongshotPreview.prepare(photo, controls, frame, true, trash);
      host.get().setContentView(root);
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(950));
      assertTrue(photo.isAttachedToWindow());
      assertEquals(Color.TRANSPARENT, photo.E);
      assertEquals(new RectF(LongshotPreview.destination(photo, new ShelfPalette(app), true)), photo.u);
      assertEquals(0f, rail.getTranslationY(), .01f);
      assertEquals(photo.u.bottom + 8, rail.getBottom(), 0f);
      assertEquals(3, rail.getChildCount());
      assertEquals(48, rail.getChildAt(2).getWidth());
    }
  }

  @Test public void earlyFramesUseDynamicBorderAndMoveHitBoundsWithTheOutline() throws Exception {
    var p = new ShelfPalette(app);
    var frame = LongshotPreview.Frame.resolve(photo);
    for (float fraction : new float[]{0f, .25f, .75f, 1f}) {
      photo.z.setColor(Color.BLACK);
      photo.q.setAlpha(0);
      frame.position(thumb, 891, fraction, p);
      assertEquals(p.surface, photo.z.getColor());
      assertEquals(255, photo.q.getAlpha());
      RectF clip = new RectF();
      photo.y.computeBounds(clip, true);
      assertTrue(photo.u.contains(clip));
      assertEquals(thumb.top * fraction, photo.u.top, .01f);
      assertEquals(clip.top, photo.t.top, .01f);
      assertEquals(2.5f * fraction, clip.left - photo.u.left, .01f);
      assertEquals(4f * fraction, photo.z.getStrokeWidth(), 0f);
    }
  }

  @Test @Config(qualifiers = "w411dp-h891dp-night-mdpi")
  public void rightDockKeepsShareAndHonorsHiddenMindSpace() throws Exception {
    photo.e = false;
    thumb.offsetTo(303, thumb.top);
    enter(false, false);
    assertEquals(new RectF(thumb), photo.u);
    assertEquals(thumb.left - 12, rail.getRight());
    assertEquals(48, rail.getWidth());
    assertEquals(48, share.getWidth());
    assertEquals(View.GONE, collect.getVisibility());
    assertEquals(new ShelfPalette(app).surface, photo.z.getColor());
  }

  @Test public void narrowWindowKeepsOemActionsAndNeverInventsMissingButtons() throws Exception {
    layout(200);
    var frame = LongshotPreview.Frame.resolve(photo);
    assertFalse(LongshotPreview.apply(photo, controls, frame, true, trash));
    assertNull(photo.getBackground());
    assertEquals(LinearLayout.VERTICAL, rail.getOrientation());
    assertEquals(View.VISIBLE, collect.getVisibility());
    collect.setVisibility(View.GONE);
    assertTrue(LongshotPreview.apply(photo, controls, frame, true, trash));
    layout(200);
    assertEquals(48, rail.getWidth());
    assertEquals(View.GONE, collect.getVisibility());
  }

  @Test public void landscapeReservesAllActionsBeforeGrowingToNormalPreviewHeight() throws Exception {
    int width = View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY);
    int height = View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY);
    root.measure(width, height);
    root.layout(0, 0, 960, 411);
    assertTrue(LongshotPreview.apply(photo, controls, LongshotPreview.Frame.resolve(photo), true, trash));
    root.measure(width, height);
    root.layout(0, 0, 960, 411);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(80f, photo.u.height(), 0f);
    assertEquals(960, photo.getWidth());
    assertEquals(411 - 8, rail.getBottom());
    assertEquals(160, rail.getWidth());
    assertEquals(photo.u.right + 12f, rail.getLeft(), 0f);
  }

  @Test public void reorderedButtonsAndVendorActionsKeepTheirOwnListeners() throws Exception {
    root.addView(new View(app), 0, new FrameLayout.LayoutParams(1, 1));
    rail.removeView(collect);
    rail.addView(collect);
    Button extra = new Button(app);
    extra.setText("More");
    int[] taps = {0};
    extra.setOnClickListener(v -> taps[0]++);
    rail.addView(extra, 1, new LinearLayout.LayoutParams(72, 42));
    assertEquals(controls, LongshotPreview.controls(photo, share, collect));
    enter(true, false);
    assertEquals(48 + 8 + 72 + 8 + 48, rail.getWidth());
    assertEquals(72, extra.getWidth());
    assertEquals("More", extra.getText().toString());
    assertTrue(extra.performClick());
    assertEquals(1, taps[0]);
    assertEquals("Share", share.getContentDescription());
    assertEquals("Save", collect.getContentDescription());
  }

  @Test public void alternate171110UsesTheNewOutlineAndMovesTheImageAndTouchBoundsTogether() {
    class OtherBuild extends Photo {
      final RectF y = new RectF(), z = new RectF();
      final Path B0 = new Path();
      final Paint C0 = new Paint(), D0 = new Paint(), v = new Paint();
      int H0 = Color.BLACK;
      OtherBuild() { super(app); }
    }
    var alternate = new OtherBuild();
    root.removeView(photo);
    root.addView(alternate, 0, new FrameLayout.LayoutParams(-1, -1));
    var frame = LongshotPreview.animation(alternate);
    assertNotNull(frame);
    assertSame(alternate.B0, frame.outline());
    assertSame(alternate.y, frame.bitmap());
    assertSame(alternate.z, frame.touch());
    assertSame(alternate.C0, frame.border());
    assertSame(alternate.D0, frame.fill());
    assertSame(alternate.v, frame.image());
    LongshotPreview.prepare(alternate, controls, frame, false, null);
    layout(411);
    alternate.getViewTreeObserver().dispatchOnPreDraw();
    layout(411);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(Color.TRANSPARENT, alternate.H0);
    assertEquals(new RectF(thumb), alternate.z);
    assertFalse(LongshotPreview.settledBounds(alternate).isEmpty());
    assertEquals(LinearLayout.HORIZONTAL, rail.getOrientation());
    assertEquals(View.VISIBLE, share.getVisibility());
    assertEquals(View.GONE, collect.getVisibility());
  }

  @Test public void missingOptionalActionsAndAnimationUseTheFinalHostBounds() {
    class RegionalPhoto extends View {
      final Rect bounds = new Rect(24, 520, 108, 702);
      RegionalPhoto() { super(app); }
      public Rect getFillPhotoRect() { return bounds; }
    }
    var regional = new RegionalPhoto();
    root.removeView(photo);
    root.addView(regional, 0, new FrameLayout.LayoutParams(-1, -1));
    rail.removeView(collect);
    var row = LongshotPreview.controls(regional, share, null);
    assertNotNull(row);
    assertNull(LongshotPreview.animation(regional));
    assertNull(LongshotPreview.trash(regional));
    layout(411);
    assertTrue(LongshotPreview.apply(regional, row, null, true, null));
    layout(411);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(120, rail.getLeft());
    assertEquals(710, rail.getBottom());
    assertEquals(48, rail.getWidth());
    assertEquals(new Rect(24, 520, 108, 702), regional.bounds);
    assertFalse(LongshotPreview.apply(regional, row, null, true, null));
  }

  @Test public void named17710LayoutUsesPrivateAnimationFieldsAndOnlyTheStitchedFile() throws Exception {
    class Data {
      private final Stitched g = new Stitched();
      private final android.content.ComponentName h = null;
    }
    class Clock {
      private final AnimatorSet animatorSet = new AnimatorSet();
      private final float mDstRound = 19f;
    }
    class NamedPhoto extends View {
      private final Data data = new Data();
      private final Clock animScale = new Clock();
      private final RectF animDisplayRect = new RectF(), animFloatRect = new RectF();
      private final Paint roundPaint = new Paint(), roundBgPaint = new Paint(), animPaint = new Paint();
      private final Path saveRadiusPath = new Path();
      private boolean isWidgetInScreenLeft = true;
      private int maskColor = Color.BLACK;
      private Object owner;
      NamedPhoto() { super(app); }
      public Data getScreenshotRequest() { return data; }
      public Object getLongshotDoneActions() { return owner; }
      public RectF getInitRect() { return new RectF(30, 0, 381, 1800); }
      public Rect getFillPhotoRect() { return new Rect(); }
      public Rect getFillWidgetRect() { return new Rect(); }
    }
    class Actions {
      private NamedPhoto previewContainer;
      boolean dismissed;
      public void dismissFloat(boolean exit) { dismissed = exit; }
    }
    var named = new NamedPhoto();
    var actions = new Actions();
    named.owner = actions;
    actions.previewContainer = named;
    root.removeView(photo);
    root.addView(named, 0, new FrameLayout.LayoutParams(-1, -1));
    var frame = LongshotPreview.animation(named);
    assertNotNull(frame);
    assertSame(named.animScale.animatorSet, frame.clock());
    assertEquals(19f, frame.radius(), 0f);
    assertSame(named.animDisplayRect, frame.bitmap());
    assertSame(named.roundPaint, frame.border());
    assertSame(named.roundBgPaint, frame.fill());
    assertSame(named.animPaint, frame.image());
    LongshotPreview.prepare(named, controls, frame, false, null);
    layout(411);
    named.getViewTreeObserver().dispatchOnPreDraw();
    layout(411);
    root.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(new RectF(thumb), named.animFloatRect);
    assertFalse(named.saveRadiusPath.isEmpty());
    assertEquals(Color.TRANSPARENT, named.maskColor);
    assertEquals(LinearLayout.HORIZONTAL, rail.getOrientation());
    var binding = ScreenshotTrash.Longshot.resolve(named.getClass(), actions.getClass());
    assertNotNull(binding);
    assertNull(binding.item(named.data));
    named.data.g.e = new Saved();
    named.data.g.e.g = Uri.parse("content://media/external/images/media/58");
    named.data.g.e.a = Mode.SCREENSHOT;
    assertThrows(IllegalStateException.class, () -> binding.item(named.data));
    named.data.g.e.a = Mode.LONGSHOT;
    assertEquals(named.data.g.e.g, binding.item(binding.request(named)));
    binding.dismiss(named);
    assertTrue(actions.dismissed);
  }

  @Test public void kotlinSuffixAndClockNameCanChangeIndependentlyOfTheDrawingLayout() {
    class RenamedClock { AnimatorSet timer = new AnimatorSet(); float i = 16; }
    class Flavour extends View {
      final RenamedClock scale = new RenamedClock();
      final Paint z = new Paint(), A = new Paint(), q = new Paint();
      final Path y = new Path();
      final RectF t = new RectF(), u = new RectF();
      boolean e;
      int E;
      Flavour() { super(app); }
      public RenamedClock getAnimScale$otherRelease() { return scale; }
      public RectF getInitRect() { return photo.getInitRect(); }
      public Rect getFillPhotoRect() { return photo.dragPhoto; }
      public Rect getFillWidgetRect() { return photo.dragWidget; }
    }
    var variant = new Flavour();
    var frame = LongshotPreview.animation(variant);
    assertNotNull(frame);
    assertSame(variant.scale.timer, frame.clock());
    assertFalse(frame.left());
  }

  @Test public void unknownDrawingLayoutsCanReadASingleClipButNeverGuessBetweenTwo() {
    class Renamed extends View {
      private final Path clip = new Path();
      Renamed() { super(app); }
    }
    var renamed = new Renamed();
    renamed.clip.addRect(new RectF(thumb), Path.Direction.CW);
    assertNull(LongshotPreview.animation(renamed));
    assertEquals(thumb, LongshotPreview.settledBounds(renamed));
    class Multiple extends View {
      final Path one = new Path(renamed.clip), two = new Path(renamed.clip);
      Multiple() { super(app); }
    }
    assertTrue(LongshotPreview.settledBounds(new Multiple()).isEmpty());
  }

  @Test public void missingGeometryOrUnrelatedControlsLeaveTheHostAlone() {
    layout(411);
    assertFalse(LongshotPreview.apply(photo, controls, null, false, null));
    assertEquals(View.VISIBLE, collect.getVisibility());
    assertEquals(LinearLayout.VERTICAL, rail.getOrientation());
    assertNull(LongshotPreview.controls(photo, new Button(app), collect));
    photo.y.addRoundRect(new RectF(thumb), 4, 4, Path.Direction.CW);
    assertEquals(thumb, LongshotPreview.settledBounds(photo));
    assertTrue(LongshotPreview.apply(photo, controls, null, false, null));
    assertEquals(View.GONE, collect.getVisibility());
  }

  @Test public void trashOnlyUsesThisRequestsFinishedLongshot() throws Exception {
    assertNotNull(trash);
    assertNull(ScreenshotTrash.Longshot.resolve(Photo.class, Object.class));
    var request = (Request) trash.request(photo);
    request.g.g = Uri.parse("content://media/external/images/media/41");
    assertNull(trash.item(request));
    request.h.e = request.g;
    request.h.e.a = Mode.SCREENSHOT;
    assertThrows(IllegalStateException.class, () -> trash.item(request));
    request.h.e = new Saved();
    request.h.e.a = Mode.LONGSHOT;
    request.h.e.g = Uri.parse("content://media/external/images/media/42");
    assertEquals(request.h.e.g, trash.item(request));
    photo.controller.j = new Photo(app);
    assertThrows(IllegalStateException.class, () -> trash.dismiss(photo));
    assertFalse(photo.controller.dismissed);
    photo.controller.j = photo;
    trash.dismiss(photo);
    assertTrue(photo.controller.dismissed);
  }
}
